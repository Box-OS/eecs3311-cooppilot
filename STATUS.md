# eecs3311-cooppilot
Deadline: 2026-12-15 (Stage 3: JUnit + KUMA); extension requested?
How to run: `.\mvnw.cmd package -DskipTests`, then `java -jar target\cooppilot-0.1.0.jar` → http://localhost:8080
  (CLI: `java -jar target\cooppilot-0.1.0.jar --llm claude-cli --input samples\task.txt` runs the whole agent on a task; `--cli --help` lists every command; AI settings in application-local.properties, git-ignored)

## Left
- [ ] Push before Nov 24 (code-sync pushes; check GitHub shows the screenshots and the new README CLI section)
- [x] 2026-11-15 Recorded and uploaded both demo videos (GUI and CLI); links in Section 7 and the README, PDF rebuilt
- [ ] Stage 3 (you): install Docker Desktop; KUMA key at defuzex.ai (SDK access, Generate cases, Run evaluations); a model credential for the container (working ANTHROPIC_API_KEY, or `claude setup-token` + image built with WITH_CLAUDE_CLI=1)
- [ ] Stage 3: `kuma strategies list --output catalog.json`, put the real Strategy Group id/version in kuma/requirement.md
- [ ] Stage 3: Docker preflight (README Stage 3 section), then 10 official Cases (distinct run IDs), copy shareable files to docs/stage3/evidence/official/
- [ ] Stage 3: report Section 4 (10 Case reviews), Section 5 (fix + retest), Section 2 review notes, evaluated commit; export docs/stage3/stage3-report.md to stage3-report.pdf

## Done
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
