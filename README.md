<div align="center">

# 🎓 NCKU Academic FAQ Chatbot

**成大教務 FAQ 智慧問答系統（RAG：BM25 + BGE-M3 + Ollama）**

[![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot 3.3](https://img.shields.io/badge/Spring_Boot-3.3.5-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![LangChain4j](https://img.shields.io/badge/LangChain4j-0.35-1C3C3C?style=for-the-badge)](https://docs.langchain4j.dev/)
[![Ollama](https://img.shields.io/badge/Ollama-Local_LLM-000000?style=for-the-badge&logo=ollama&logoColor=white)](https://ollama.com/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](https://www.docker.com/)

</div>

---

> ⚠️ **原型驗證聲明**：本專案為研究與原型驗證系統，**並非**正式核准之校園公開服務。目前資料集共包含 **137 筆**教務 FAQ（含 32 筆「大一全校不分系／大學學者」相關條目）。正式部署說明與稽核細節請見 [docs/faq-review.md](docs/faq-review.md) 與 [docs/pilot-deployment.md](docs/pilot-deployment.md)。

## ✨ 功能特色

- **混合式檢索架構（Hybrid RAG）**：結合自訂 **BM25 關鍵字檢索** 與 **LangChain4j + BGE-M3 語意向量檢索**，涵蓋彈性學制辦公室、註冊組、課務組、體育室與綜合業務組等教務資料。
- **本地端 LLM 生成與意圖分類**：預設使用本地 Ollama（`llama3.2` 生成回答、`bge-m3` 產生向量），搭配獨立的 `intent-service` 與可選的查詢改寫（Query Rewrite）。
- **保守拒答與政策衝突保護**：
  - 在進入 LLM 生成前即拒絕未知來源類別、缺乏足夠 FAQ 證據或檢索為空的提問。
  - 針對已知有條文衝突的特定雙主修／輔系問題保留人工複核提示。
- **受控網站爬蟲與資料清理管線**：內建單一主機受控爬蟲（略過外部連結與 PDF／Office／媒體附件）與 Ollama 語料清理流程。
- **人工複核評測工具**：提供 100 題評測匯出腳本（產出 Markdown、CSV 與延遲／拒答統計）及人工評分統計工具。

## 📁 專案結構

```text
academic-faq-chatbot-dev/
├── src/                        # Java 21 / Spring Boot 3 主應用與測試
├── intent-service/             # 意圖分類微服務
├── scripts/                    # FAQ 稽核、100 題評測與評分腳本
├── docs/                       # FAQ 稽核報告與試行部署手冊
│   ├── faq-review.md
│   └── pilot-deployment.md
├── Dockerfile                  # 主應用容器建置檔
├── Dockerfile.crawler          # 受控爬蟲容器建置檔
├── docker-compose.yml          # 標準 CPU 模式編排
├── docker-compose.gpu.yml      # NVIDIA GPU 模式編排
├── docker-compose.host-ollama.yml # 連線主機 Ollama 編排（推薦 Apple Silicon）
├── Makefile                    # 常用啟動、爬蟲與清理指令
└── pom.xml                     # Maven 相依與建置設定
```

## 🚀 快速開始

### 1. 啟動服務（Docker Compose）

```bash
# 方式 A：標準 CPU 模式（Ollama 執行於容器內）
make up-cpu
# 或直接執行：docker compose up -d --build

# 方式 B：NVIDIA GPU 模式（需 Linux + NVIDIA Container Toolkit）
make up-gpu

# 方式 C：使用本機 Ollama（推薦 Apple Silicon 或自行管理 Ollama 時使用）
ollama serve
make up-host

# 停止服務
make down
```

Docker Compose 啟動後，瀏覽器開啟 `http://localhost:28081`；若於 Docker 外直接啟動 Spring Boot，預設監聽 `http://localhost:8081`。

### 2. 本機資料稽核與單元測試

```bash
python3 scripts/faq_audit.py
./mvnw test
```

### 3. 受控網站爬取與清理（範例：成大課務組）

```bash
make crawler-install          # 首次建置爬蟲容器
make crawl-cid-acad           # 輸出原始文字至 data/crawled/cid-acad.raw.json
make clean-cid-acad           # 以 Ollama 清理為 data/crawled/cid-acad.clean.json
# 或一次執行：make crawl-clean-cid-acad
```

### 4. 人工複核品質評測

```bash
python3 scripts/make100.py --url http://localhost:28081 --source 彈性學制辦公室 --questions scripts/questions/flexible.txt --out review_flexible.md
python3 scripts/score_review.py review_flexible.csv --require-complete
```

## ⚙️ 主要環境變數

| 變數名稱 | 預設值 | 說明 |
| --- | --- | --- |
| `OLLAMA_MODEL` | `llama3.2` | 回答生成與意圖分類使用的 LLM |
| `OLLAMA_EMBEDDING_MODEL` | `bge-m3` | 語意檢索向量模型 |
| `OLLAMA_BASE_URL` | 本機 `http://localhost:11434`／Docker 自動設定 | Ollama 服務位址 |
| `OLLAMA_CONTEXT_LENGTH` | GPU: `8192` | 傳遞給 Ollama 的 `num_ctx` |
| `OLLAMA_ANSWER_MAX_TOKENS` | `256` | 最大輸出 token 數（`num_predict`） |
| `INTENT_SERVICE_URL` | 本機 `http://localhost:8001`／Docker `http://intent-service:8001` | 意圖分類服務位址 |
| `CHATBOT_QUERY_REWRITE_ENABLED` | 本機 `false`／Docker `true` | 是否啟用檢索前查詢改寫 |
| `CHATBOT_QUERY_REWRITE_MIN_CHARS` | `12` | 短於此字數時略過查詢改寫 |
| `CHATBOT_RATE_LIMIT_ENABLED` | `true` | 是否啟用 `/chat` 速率限制 |
| `CHATBOT_RATE_LIMIT_MAX_REQUESTS` | `30` | 單一來源於時間窗內允許的請求數 |
| `CHATBOT_RATE_LIMIT_WINDOW_SECONDS` | `60` | 速率限制時間窗（秒） |
