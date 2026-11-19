# Campus pilot deployment runbook (not production approval)

This runbook prepares a **local or campus-restricted prototype**. It does not
authorize public exposure or prove policy correctness. The official NCKU
IT / policy owner must approve each release and operational control.

## Prerequisites

- Linux machine with Docker Engine and Compose, or a supported development host.
- For NVIDIA acceleration on Linux: a working NVIDIA driver and NVIDIA Container Toolkit.
- Stable network access for initially pulling container images and Ollama models.
- Local administrator responsible for OS updates, model data, logs and recovery.
- Confirm policy review hold for FAQ Q4/Q10 before involving student users.

## Bring up a local pilot

~~~bash
docker compose up -d --build
docker compose ps
curl --fail --silent http://127.0.0.1:28081/health/ollama
~~~

The application HTTP port is bound only to **127.0.0.1:28081** by default.
The health endpoint verifies Ollama HTTP reachability; it does **not** prove
the embedding model is indexed, responses are accurate, or capacity is adequate.
To test GPU acceleration on a Linux/NVIDIA host:

~~~bash
docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
docker exec ollama ollama ps
~~~

Do not put this HTTP endpoint directly on the public internet. External
student access requires an institution-approved HTTPS reverse proxy with
authentication or an approved access policy and request limiting.

## Quality and latency acceptance

Run the full evaluation instructions in [faq-review.md](faq-review.md).
Keep two kinds of result separate:

1. Automated signals: request success, abstention, source IDs, p50/p95 latency.
2. **Human verified**: factual correctness, source support, safe refusal,
   and alignment with current official university regulations.

No response-time or accuracy percentage is presently certified for GPU/CPU.
Capture test host CPU/GPU/RAM, model names, runtime configuration, concurrency
level, dataset checksum/commit SHA, date and model versions with each report.
After a successful baseline, increase --workers carefully and measure again.
Evaluate timeout/failure behavior while restarting Ollama in a controlled test.

## Operating controls required before campus service

- [ ] Office owner approves the current 32 school-bachelor FAQ entries and resolves Q4/Q10.
- [ ] Missing direct official links are reviewed or entries are held.
- [ ] 100-question review plus out-of-scope/policy probes are fully human graded.
- [ ] Campus IT documents HTTPS, authorization, request limiting and firewall rules.
- [ ] Administrator sets CPU/GPU utilization alerting and health monitoring.
- [ ] Application and model logs follow a campus-approved retention/privacy policy.
- [ ] OS, images and application dependencies are patched and scanned.
- [ ] Backup and restore of vetted FAQ data/config are tested.
- [ ] Rollback to last approved commit and outage contact are documented.

## Stop or roll back the prototype

~~~bash
docker compose down
~~~

Do not remove named Docker volumes casually: Ollama model data persists there.
Revert to an approved Git commit and rebuild containers after a controlled
change review; verify health and question tests before re-opening access.

## Embedding-service degradation

The application attempts hybrid retrieval when the embedding index is available.
If query-time embeddings fail, or no semantic matches exist for the selected
office, retrieval falls back to **BM25** and reports `retrievalMethod=BM25`.
This is a degraded service mode, not proof that the generated answer is correct.
The final answer model still requires Ollama; if that model is down, the API
returns a service-unavailable response.

Check both normal and degraded behavior with the question review scripts, and
review the retrieval-method column to detect shifts in the response mix.
