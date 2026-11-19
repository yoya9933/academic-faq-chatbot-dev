# NCKU Academic FAQ Chatbot

A FAQ chatbot for NCKU academic services, including the Flexible Learning Office, Registration Division, Curriculum Division, Physical Education Office, and General Academic Affairs Division. Retrieves relevant entries from curated FAQ datasets using BM25 keyword search plus LangChain4j embedding-based semantic search, then generates an answer via a local Ollama model.

## Prototype verification and known limitations

This is a prototype, **not** an officially approved campus service. The current
datasets contain **137** records, including **32** University Scholar FAQs.
The default answer model is `llama3.2`, with embeddings from `bge-m3`;
Phi-3 and specific latency claims have not been verified against this code.

The system now refuses unknown source categories, inputs without recognizable FAQ
evidence, and empty retrieval results **before generating an answer**.
University Scholar questions about retaining or applying for a double major/minor
are held for human review because FAQ records Q4 and Q10 conflict. The lexical
relevance check is conservative, can reject valid paraphrases, and does **not**
establish policy correctness. Read [the FAQ audit](docs/faq-review.md).

Run the schema check and Java tests locally:

```bash
python3 scripts/faq_audit.py
./mvnw test
```

The existing 100-question scripts generate Markdown for **human review**, not a
calibrated accuracy metric. Docker Compose binds the demo to
`127.0.0.1:28081`. Formal campus deployment still requires TLS,
access control, rate limiting, monitoring and a policy owner.

## Stack

- Java 21 / Spring Boot 3
- Ollama (local LLM, default `llama3.2`)
- LangChain4j 0.35 (semantic retrieval, default `bge-m3`)
- BM25 (keyword retrieval, custom implementation)

## Start

**CPU / standard Docker** — Ollama runs inside Docker without GPU settings

```bash
make up-cpu
```

Equivalent direct Docker Compose command:

```bash
docker compose up -d --build
```

**GPU** — Ollama runs inside Docker with NVIDIA GPU settings; requires Linux + NVIDIA Container Toolkit

```bash
make up
# or
make up-gpu
```

**Host Ollama** — Spring Boot app and intent-service run in Docker; Ollama runs on the host at port 11434. This is recommended for Apple Silicon and also useful when managing Ollama directly on the host.

```bash
ollama serve
make up-host
```

**Stop**

```bash
make down
```

Once running with Docker Compose, open [http://localhost:28081](http://localhost:28081). If you run Spring Boot directly outside Docker, the app listens on [http://localhost:8081](http://localhost:8081).

## Environment Variables

| Variable | Default | Description |
|---|---|---|
| `OLLAMA_MODEL` | `llama3.2` | LLM for answer generation and intent classification |
| `OLLAMA_EMBEDDING_MODEL` | `bge-m3` | Model for embedding-based retrieval |
| `OLLAMA_BASE_URL` | Direct app run: `http://localhost:11434`; Docker: compose-managed | Ollama service URL. Standard Docker uses `http://ollama:11434`; host-Ollama mode uses `http://host.docker.internal:11434` |
| `OLLAMA_KEEP_ALIVE` | GPU: `24h` | How long Ollama keeps the model loaded after a request |
| `OLLAMA_CONTEXT_LENGTH` | GPU: `8192` | Ollama context window passed as `num_ctx`; set `0` to use the model default |
| `OLLAMA_BATCH_SIZE` | GPU: `512` | Ollama prompt processing batch size passed as `num_batch`; set `0` to use the model default |
| `OLLAMA_ANSWER_MAX_TOKENS` | `256` | Maximum answer tokens passed as `num_predict` |
| `OLLAMA_CONNECT_TIMEOUT` | `3s` | Connection timeout for Ollama calls |
| `OLLAMA_READ_TIMEOUT` | `60s` | Read timeout for Ollama calls |
| `INTENT_SERVICE_URL` | Direct app run: `http://localhost:8001`; Docker: `http://intent-service:8001` | Intent classification service URL |
| `CHATBOT_QUERY_REWRITE_ENABLED` | Direct app run: `false`; Docker: `true` | Enables an LLM query-rewrite step before retrieval |
| `CHATBOT_QUERY_REWRITE_MIN_CHARS` | `12` | Shorter questions skip the query-rewrite LLM call |

Example:

```bash
OLLAMA_MODEL=llama3.2 make up-host
```

RTX 5060 Ti examples:

```bash
# Default smaller model, GPU-backed Ollama in Docker.
make up-gpu

# Try a larger model on the 5060 Ti when you want to compare answer quality.
OLLAMA_MODEL=deepseek-r1:14b OLLAMA_CONTEXT_LENGTH=8192 OLLAMA_BATCH_SIZE=512 make up-gpu
```

Check whether the model is fully loaded on the GPU:

```bash
docker exec ollama ollama ps
```

## Controlled Website Crawl

The crawler MVP targets public pages and stays inside one allowed host. It does not follow external links and skips common attachment/media URLs such as PDF, Office files, ZIPs, and images.

Build the crawler container once:

```bash
make crawler-install
```

Crawl the NCKU Curriculum Division site:

```bash
make crawl-cid-acad
```

This writes raw page text to `data/crawled/cid-acad.raw.json`.

Clean the crawled pages with Ollama on the Compose network:

```bash
make clean-cid-acad
```

This writes retrieval-friendly JSON to `data/crawled/cid-acad.clean.json`. To use a larger cleaning model:

```bash
OLLAMA_CLEAN_MODEL=deepseek-r1:14b make clean-cid-acad
```

If Ollama is not running as the Compose `ollama` service, override `OLLAMA_CLEAN_URL`.

Run both steps:

```bash
make crawl-clean-cid-acad
```


### Human-reviewed quality evaluation

Run the official-scope 100-question script after starting Docker:

~~~bash
python3 scripts/make100.py --url http://localhost:28081 --source 彈性學制辦公室 --questions scripts/questions/flexible.txt --out review_flexible.md
python3 scripts/score_review.py review_flexible.csv --require-complete
~~~

The first command exports Markdown, CSV with blank human rating fields, and
machine-readable response/refusal/latency metrics. The second requires
**actual human grading** and does not infer accuracy from HTTP success.
See [FAQ evaluation guide](docs/faq-review.md) for out-of-scope and policy probes.

For campus-restricted pilot infrastructure and operational requirements, see
[deployment runbook](docs/pilot-deployment.md). This is **not** a public launch approval.
