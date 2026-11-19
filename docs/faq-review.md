# FAQ policy and source review (prototype)

This application is **not** an authority for academic decisions. Changes to university
rules must be confirmed by the responsible NCKU office before official deployment.

## Data inventory (2026-11-20)

| Source | Records |
| --- | ---: |
| 彈性學制辦公室 / University Scholar | 32 |
| 註冊組 | 41 |
| 課務組 | 25 |
| 體育室 | 21 |
| 綜合業務組 | 18 |
| **Total** | **137** |

Run `python3 scripts/faq_audit.py` for a schema check and list of missing reference
links. This is not policy accuracy validation.

## Q4 and Q10: conflicting rules, held for manual review

- **Q4**: A student who already has a double major can apply, indicating whether to
  give it up; otherwise, they must show they can fulfill both degree requirements.
- **Q10**: A student must abandon an existing double major/minor before applying.

The current official [NCKU Flexible Learning Office FAQ](https://sop.ctld.ncku.edu.tw/)
has language supporting Q4. The local `docs/faq-source.md` contains Q10's
more restrictive wording. We cannot determine whether the difference is a case
distinction, policy revision, or erroneous entry.

Until a campus policy owner resolves this in writing:

1. Exclude Q4 and Q10 from the model's retrieved context.
2. Refuse to decide whether both statuses can be held or applied for together.
3. Keep both records for audit; do not silently choose one.
4. Once confirmed, correct both records, link exact official sources, add regression
   tests, and remove the hold from `ChatService.java`.

This review hold does not guarantee that other contradictory policies are absent.

## Before public release

- Replace missing direct FAQ citations and review two Registration Division HTTP links.
- Check changes to admission eligibility, academic requirements and deadlines against
  the latest official NCKU announcement, not just local snapshots.
- Run Java tests, data audit, and the 100-question review sets; have an office owner
  grade answers, unsafe answers and refusals. Markdown output is not an accuracy score.
- Test out-of-scope queries, ambiguity, prompt injection, concurrent users and failure
  of Ollama. The lexical precheck is a heuristic and may reject valid paraphrases.
- Benchmark real CPU/GPU latency (including p50/p95 and load) before claiming a target.
- Use a campus-approved HTTPS reverse proxy, access control, rate limiting, monitoring
  and backup/recovery process before making the service publicly accessible.
