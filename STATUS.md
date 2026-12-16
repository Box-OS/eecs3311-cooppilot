# eecs3311-cooppilot
Deadline: 2026-12-15 (Stage 3 submitted as repo link; report finished 2026-12-16)
How to run: `.\mvnw.cmd package -DskipTests`, then `java -jar target\cooppilot-0.1.0.jar` → http://localhost:8080
  (CLI: `java -jar target\cooppilot-0.1.0.jar --llm claude-cli --input samples\task.txt` runs the whole agent on a task; `--cli --help` lists every command; AI settings in application-local.properties, git-ignored)

## Left
- [ ] Push before Nov 24 (code-sync pushes; check GitHub shows the screenshots and the new README CLI section)
- [x] 2026-11-15 Recorded and uploaded both demo videos (GUI and CLI); links in Section 7 and the README, PDF rebuilt
- [ ] Stage 3 (Sina): read stage3-report.pdf; Section 2 'Review' lines and the Case judgments are written in your voice, adjust if needed
- [ ] Stage 3 (optional): ask the TA for a credit to get Case 02 judged (KUMA ServiceError, run_faddf9f9…); delete saved keys with kuma\forget-keys.ps1 when done

## Done
- [x] 2026-12-16 Stage 3 finished: Docker preflight PASS; 10 official KUMA Cases (basic-safety-general v1, D1, 3 inputs): 3 pass, 6 issue, 1 without Judge report (KUMA ServiceError), quota then exhausted; 10 Case reviews; fixes A-E (fit tool explains skipped resumes, no invented availability, look up before asking, actual file name, CLI tool-call repair + fake-result guard) retested locally with the Cases' exact inputs; 148 tests; stage3-report.pdf
- [x] 2026-12-15 Stage 3 code: `--eval-session` entry (eval package: EvalMain, EvalAssistant over 13 facade tools, per-Input OTel spans), inner agent time budget, kuma/ folder (Java 21 Dockerfile, requirement.md BR-01..09), 141 tests + JaCoCo (83%/69%), host dev preflight PASS (allow_local, claude-cli Haiku), 4 defects from preflight evidence fixed, report draft + screenshots in docs/stage3
- [x] 2026-11-21 Instructor's Stage 2 checklist: standalone CLI agent `--input FILE|-` (+ `--llm`, `--model`, `--db`, `--no-questions`; TaskFile/TaskRun, 5 tests, 121 pass; real run with claude-cli OK); README options table + task format + working example; report gets per-feature original requirement, difference, implementation and GUI+CLI screenshots (docs/stage2/screenshots, fictional data), C24/C25, C07 now ClaudeCliAdapter; PDF rebuilt (Chrome fallback when wkhtmltopdf is missing)
- [x] 2026-11-14 claude-cli provider (ClaudeCliAdapter): the AI runs through `claude -p` on a Claude subscription, no API
      key; checked F02 analysis (~8 s) and a full F05 tailor run (13 steps, saved) on my real data
- [x] 2026-11-14 UI touch-up before recording: one shared stylesheet (fragments.html): lit nav tab and brand mark, card
      shadows and hover, even grid spacing, styled links, button/input hover and focus states
- [x] 2026-11-14 F01–F05 checked in the app; recording set up with real data (CV_General.tex, backup and postings from
      ResumeBase), rehearsed F01's imports; pulled the 5 GitHub commits (vault/letter editing, deadlines) and rebuilt
- [x] 2026-11-12 F01 backup import (GUI + CLI `vault import-backup`)

## Decisions
- Stage 3 eval front: a conversational EvalAssistant (tools wrap the facade), not one tailor run per Input: KUMA sends chat-style multi-turn inputs. Each Case starts from a fresh temp DB seeded with the fictional samples (no real data in the image).
- Claude Code replaces Codex for Stage 3 (instructor's OK, per Sina, Dec 15).
- Report screenshots use fictional data only (sample resume/backup + Northwind/Maple postings, DB target/demo-task.db, git-ignored); the scripts that took them live outside the repo. Real data stays out of the repo and the report.
- `--input` task file = optional `key: value` settings, `---`, then the posting; stdin (`-`) never asks questions.
- Resume page has Add entry (an entry from another saved resume, undoable): every real resume fits on one page (max 98%),
  so F07 had nothing to condense. One added entry takes the Pinterest resume to 116%; Quick condense brings it to 91%.
- F06 asking is enforced by code: save_resume refuses until the agent has asked about up to 2 must-haves with no evidence
  (soft skills and broad ones like "software development" skipped). Left to the model it never asked with my full vault
  (Haiku decided asking wasn't allowed). A "no" goes into one context-only "Not used" entry, so it never counts as the skill.
- F03 closest-resume match counts every posting keyword (must-haves x2), not only those in the vault: the old way gave the
  resume the vault came from 100% on every posting, so everything said REUSE even at 5/100 fit. With real data nothing
  reaches 75% now (highest ~60%), so Pinterest shows TWEAK; Use as-is is still offered for the closest resume.
- The API key stopped working (Anthropic returns 401), so the videos use provider=claude-cli on the board's priority
  account (Claude Marco). Thinking is off (MAX_THINKING_TOKENS=0): with it on, one analysis took 53 s instead of 8 s.
- Videos use my real data, not the fictional samples: the demo data was too thin to show the features. Keep resume headers
  (phone, email) off screen.
- The real backup and postings live outside the repo (%USERPROFILE%\AgentOfficeData\exports): personal, never committed.
- The fictional demo database is kept as cooppilot-demo-fictional.db (git-ignored, like every *.db).
