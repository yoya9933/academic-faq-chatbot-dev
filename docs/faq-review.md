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


## Reproducible evaluation (no production data)

From a local checkout, start the app and Ollama as described in README.
Run the existing 100-question sets with only Python standard-library packages.
The default is one concurrent request to avoid stressing a shared Ollama host.

~~~bash
python3 scripts/make100.py --url http://localhost:28081 --source 彈性學制辦公室 --questions scripts/questions/flexible.txt --out review_flexible.md
python3 scripts/make100.py --url http://localhost:28081 --source 註冊組 --questions scripts/questions/reg.txt --out review_registration.md
python3 scripts/make100.py --url http://localhost:28081 --source 彈性學制辦公室 --questions scripts/questions/out-of-scope.txt --out review_out_of_scope.md
python3 scripts/make100.py --url http://localhost:28081 --source 彈性學制辦公室 --questions scripts/questions/policy-review.txt --out review_policy.md
~~~

For each output stem, the script writes:

- `review_*.md`: reviewable question/answer transcript.
- `review_*.csv`: per-question latency, cited FAQ IDs, and **blank** human scoring fields.
- `review_*.json`: response/error/refusal/reference counts and p50/p95 latency.

The reviewer must mark both `human_correct` and `human_grounded` as `yes` or
`no` after checking the official source and whether the answer fits the question.
Then, to compute accuracy from actual human ratings:

~~~bash
python3 scripts/score_review.py review_flexible.csv --require-complete
~~~

The scorer reports accuracy **among graded rows only**; `--require-complete`
fails when any question is ungraded or the API returned an error.
No accuracy, performance, or concurrent-load figures are claimed until the
app is run, its results are reviewed, and the target hardware is benchmarked.

Generated review files are ignored by Git and may contain sensitive material.
Only use the bundled non-personal example questions at this stage.
Keep the Q4/Q10 manual review hold until the university confirms the rules.

### Primary policy source

The public NCKU Flexible Learning Office FAQ
(https://sop.ctld.ncku.edu.tw/) describes Q4 as allowing an application with
a double major, conditional on declaring whether it will be abandoned and
showing the feasibility of completing both requirements. The local Q10
entry conflicts with that language, so it remains blocked pending written
confirmation from the responsible office.
