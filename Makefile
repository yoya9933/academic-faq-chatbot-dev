.PHONY: up up-cpu up-gpu up-host down deliver 100 100-reg crawler-install crawl-cid-acad clean-cid-acad crawl-clean-cid-acad

CHATBOT_URL     ?= http://localhost:8081
REVIEW_OUT      ?= review_100.md
REVIEW_OUT_REG  ?= review_100_reg.md
CID_ACAD_URL    ?= https://cid-acad.ncku.edu.tw/index.php?Lang=zh-tw
CRAWL_RAW_OUT   ?= data/crawled/cid-acad.raw.json
CRAWL_CLEAN_OUT ?= data/crawled/cid-acad.clean.json
CRAWL_MAX_PAGES ?= 40
CRAWL_MAX_DEPTH ?= 2
OLLAMA_CLEAN_MODEL ?= llama3.2
OLLAMA_CLEAN_URL ?= http://ollama:11434

DELIVER_DIR := dist
DELIVER_FILE := $(DELIVER_DIR)/in-the-house-deliver.tar.gz

up:
	@if [ "$$(uname -s)" = "Darwin" ]; then \
		echo "GPU mode via Docker Compose is not supported on macOS Docker Desktop."; \
		echo "Use 'make up-host' instead to run Ollama natively with Metal acceleration."; \
		exit 1; \
	fi
	docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build

up-cpu:
	docker compose up -d --build

up-gpu: up

up-host:
	@echo "Starting app and intent-service — expects Ollama running on host at port 11434"
	@echo "If Ollama is not running, start it with: ollama serve"
	docker compose -f docker-compose.host-ollama.yml up -d --build

down:
	docker compose down
	docker compose -f docker-compose.host-ollama.yml down 2>/dev/null || true

100:
	@echo "送出 100 道問題（彈性學制）→ $(CHATBOT_URL)"
	@python3 scripts/make100.py --url $(CHATBOT_URL) --out $(REVIEW_OUT) \
		--source 彈性學制辦公室 --questions scripts/questions/flexible.txt
	@echo "Review 檔案：$(REVIEW_OUT)"

100-reg:
	@echo "送出 100 道問題（註冊組）→ $(CHATBOT_URL)"
	@python3 scripts/make100.py --url $(CHATBOT_URL) --out $(REVIEW_OUT_REG) \
		--source 註冊組 --questions scripts/questions/reg.txt
	@echo "Review 檔案：$(REVIEW_OUT_REG)"

crawler-install:
	docker compose build crawler

crawl-cid-acad:
	docker compose run --rm --no-deps crawler node scripts/crawl_site.mjs \
		--url $(CID_ACAD_URL) \
		--source-id cid-acad \
		--source-name 教務處課務組 \
		--out $(CRAWL_RAW_OUT) \
		--max-pages $(CRAWL_MAX_PAGES) \
		--max-depth $(CRAWL_MAX_DEPTH)

clean-cid-acad:
	docker compose run --rm --no-deps \
		-e OLLAMA_CLEAN_MODEL=$(OLLAMA_CLEAN_MODEL) \
		crawler python3 scripts/clean_crawl_with_ollama.py \
		--in $(CRAWL_RAW_OUT) \
		--out $(CRAWL_CLEAN_OUT) \
		--ollama-url $(OLLAMA_CLEAN_URL) \
		--fallback-on-error

crawl-clean-cid-acad: crawl-cid-acad clean-cid-acad

deliver:
	@mkdir -p $(DELIVER_DIR)
	@rm -f $(DELIVER_FILE)
	tar -czf $(DELIVER_FILE) \
		--exclude='./$(DELIVER_DIR)' \
		--exclude='./.git' \
		--exclude='./.gitignore' \
		--exclude='./.codex' \
		--exclude='./.idea' \
		--exclude='./.vscode' \
		--exclude='./target' \
		--exclude='./.DS_Store' \
		.
	@echo "Created $(DELIVER_FILE)"
