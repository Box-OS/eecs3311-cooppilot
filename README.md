# CoopPilot — EECS 3311 Course Project

An AI agent that tailors one-page LaTeX resumes and cover letters to co-op job postings, using only the student's real experience, and tracks applications.

- **Stage 1 — Design:** [docs/stage1/Stage1-Design-Report.md](docs/stage1/Stage1-Design-Report.md)
- **Stage 2 — Implementation report:** [stage2-report.pdf](stage2-report.pdf) (source: [docs/stage2/report/](docs/stage2/report/))
- Stage 3 — Testing (JUnit + KUMA): *coming*

**Stack:** Java 21 · Spring Boot 3 + Thymeleaf (web GUI) · picocli (CLI) · SQLite (Spring JDBC) · Anthropic Claude (Messages API with tool use) · Maven

## Prerequisites

- **Java 21** (`java -version`). Maven does **not** need to be installed: the included Maven Wrapper (`./mvnw` on macOS/Linux, `mvnw.cmd` on Windows) downloads it on first use. On macOS: `brew install openjdk@21`.
- An **Anthropic API key** (console.anthropic.com → API Keys) for the AI features. Without a key the app still runs, using a mock LLM: deterministic features work fully; AI features return a fixed "no key" reply. With a Claude subscription instead of a key, use `--llm claude-cli` (needs the Claude Code CLI, `claude`, signed in).

## Install and configure

```
git clone https://github.com/Box-OS/eecs3311-cooppilot.git
cd eecs3311-cooppilot
cp application-local.properties.example application-local.properties
```

Edit `application-local.properties` (it is **git-ignored**, so your key is never committed):

```
cooppilot.llm.provider=claude
cooppilot.llm.api-key=YOUR_LOCAL_API_KEY_HERE
cooppilot.llm.model=claude-haiku-4-5
```

The key can also come from the `ANTHROPIC_API_KEY` environment variable. Optional settings in `src/main/resources/application.properties`: `cooppilot.student-name` (signs cover letters), `cooppilot.agent.max-steps` (15), `cooppilot.export-dir` (`exports`).

Maven downloads all dependencies on the first build. Run the tests (no key needed):

```
mvn test
```

### On Windows (PowerShell)

```
winget install Microsoft.OpenJDK.21
winget install Git.Git
# close and reopen PowerShell, then:
git clone https://github.com/Box-OS/eecs3311-cooppilot.git
cd eecs3311-cooppilot
copy application-local.properties.example application-local.properties
notepad application-local.properties          # set provider=claude and your key, save
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run                    # then open http://localhost:8080
.\mvnw.cmd package -DskipTests
java -jar target\cooppilot-0.1.0.jar --cli --help
```

For the CLI's ✓/→ symbols to display correctly, use Windows Terminal or run `chcp 65001` first.
On macOS/Linux, use `./mvnw` wherever this README says `mvn`.

## Run the web GUI

```
mvn spring-boot:run
```

Open **http://localhost:8080**.

| Page | Features |
|---|---|
| `/vault` | F01 import a LaTeX resume, add/search vault entries |
| `/postings`, `/postings/{id}` | F02 import + analyze, F03 fit and strategy, F04 keyword scan, F10 use as-is |
| `/tailor/{run}` | F05 live agent steps (Server-Sent Events), F06 answer the agent's questions |
| `/resumes`, `/resumes/{id}` | F07 page meter + Quick/Smart condense, F08 revise + undo/redo, F09 cover letter, F10 `.tex` download |
| `/tracker` | F11 log applications, move them through their statuses |
| `/dashboard` | F12 goals, today/this week, response rate, streak, last 7 days |

## Run the CLI (standalone agent)

Build the jar once, then run the agent straight from a terminal. No web server starts.

```
./mvnw package -DskipTests                      # Windows: .\mvnw.cmd package -DskipTests
java -jar target/cooppilot-0.1.0.jar --llm claude --input samples/task.txt
```

That one command runs the **whole agent on the task in `samples/task.txt`**: it imports the resume the task names (F01), analyzes the posting with the LLM (F02), scores the fit (F03), lets the agent plan and tailor a resume with its tools while asking you about missing facts (F04–F07), saves it as `CV_Company_Role` and writes the `.tex` to `exports/` (F10). Add `letter: yes` to the task to also draft a cover letter (F09). The exit code is 0 when a resume was saved.

### Options

| Option | Meaning |
|---|---|
| `-i FILE`, `--input FILE` | Run the agent on the task in `FILE`. `-` reads the task from **standard input**. Implies the CLI (no `--cli` needed). |
| `--llm PROVIDER` | LLM for this run: `claude` (Anthropic Messages API, key from `ANTHROPIC_API_KEY` or `cooppilot.llm.api-key`), `claude-cli` (the Claude Code CLI signed in to a Claude subscription, no key) or `mock` (offline, no AI answers). Default: `cooppilot.llm.provider`. |
| `--model MODEL` | Model name, e.g. `claude-haiku-4-5` (default). |
| `--no-questions` | With `--input`: the agent never asks; unknown details are left out. (Questions are also off when the task comes from standard input.) |
| `--json` | Machine-readable output: one JSON object per command (with `--input`, one object for the whole run). |
| `--db FILE` | SQLite database file (default `cooppilot.db`). |
| `--cli COMMAND …` | Run one command for a single feature (list below), or `shell` for an interactive session. |
| `-h`, `--help` · `-V`, `--version` | Help (also for every command: `--cli fit --help`) and version. |

### Task file format

```
resume: sample-resume.tex        # optional: imported into the vault first (path relative to the task file)
company: Northwind Labs          # optional: otherwise taken from the analysis
role: Software Developer Co-op   # optional
questions: yes                   # optional: no = the agent never asks
letter: no                       # optional: yes = also draft a cover letter
---
<the job posting text>
```

Settings go above the `---` line; everything below it is the posting. A file with no `---` line is just the posting (the vault must already have your experience then). Other input methods:

```
cat posting.txt | java -jar target/cooppilot-0.1.0.jar --llm claude --input -      # posting from standard input
java -jar target/cooppilot-0.1.0.jar --llm claude --input samples/task.txt --json  # JSON for scripts / tests
```

### Working example (output abridged, real run with Claude Haiku 4.5)

```
$ java -jar target/cooppilot-0.1.0.jar --llm claude-cli --input samples/task.txt
[Resume] imported sample-resume.tex as CV_General; 16 new vault entries
[Posting] saved (id 7ed394a0-…), analyzing with claude-haiku-4-5…
[Analysis] Northwind Labs — Software Developer Co-op; 5 must-haves, 12 keywords
[Fit] 58/100, strategy GENERATE; gaps: REST APIs, Object-oriented programming, Relational databases, CI/CD, GitHub Actions
[Agent] tailoring (answer its questions below, or press Enter to skip)
→ find_similar_resume {}
  ✓ No placeholder-free resume to reuse. Saved resumes: CV_General (id 4cf7e73a-…)
→ keyword_scan {"resume_id":"4cf7e73a-…"}
  ✓ coverage 67%
→ ask_user {"question":"Have you worked with relational databases (e.g., SQL, PostgreSQL, MySQL)? …"}
? Have you worked with relational databases (e.g., SQL, PostgreSQL, MySQL)? If so, which project or job?
> 
→ compose_resume {"base_resume_id":"4cf7e73a-…","skills_first":["Java","SQL","Git","PostgreSQL"], …}
  ✓ Draft composed from CV_General: 6 blocks.
→ estimate_page {}
  ✓ Draft fills 50% of a page (fits).
→ keyword_scan {}
  ✓ coverage 75%
→ save_resume {"family":"backend"}
  ✓ Saved as CV_NorthwindLabs_SoftwareDeveloper

COMPLETED after 10 steps: CV_NorthwindLabs_SoftwareDeveloper (id cb40f300-…)
Tokens: 40027 in / 2038 out
[Export] wrote …/exports/CV_NorthwindLabs_SoftwareDeveloper.tex
```

The full run is in [docs/stage2/screenshots/cli-f00-task.png](docs/stage2/screenshots/cli-f00-task.png).

### One command per feature

`--cli` runs one command without starting the web server (`--json` works with every one):

```
J="java -jar target/cooppilot-0.1.0.jar --cli"
$J vault import samples/sample-resume.tex --name CV_General      # F01
$J vault import-backup samples/sample-backup.json                # F01 (JSON backup)
$J posting add samples/sample-posting.txt --analyze              # F02 (prints the posting id)
$J fit <postingId>                                               # F03
$J library                                                       # resume ids
$J scan <resumeId> <postingId>                                   # F04
$J tailor <postingId>                                            # F05 + F06 (answer '?' questions)
$J condense <resumeId> <postingId> --mode RULES                  # F07 (SMART uses the LLM)
$J letter <postingId> <resumeId>                                 # F09
$J export <resumeId>                                             # F10 -> exports/CV_....tex
$J reuse <postingId> <resumeId>                                  # F10 use as-is
$J app add --posting <postingId> --resume CV_General             # F11
$J app status <appId> APPLIED                                    # F11
$J dashboard                                                     # F12
$J goals 2 10                                                    # F12
$J shell                                                         # interactive: revise / undo / redo (F08)
```

The shell also reads commands from a file or pipe, one per line (`$J shell < commands.txt`), and keeps undo/redo history between them.

## Stage 3: testing and KUMA evaluation

Report draft: [docs/stage3/stage3-report.md](docs/stage3/stage3-report.md); screenshots and evidence in `docs/stage3/`.

**Tests** (JUnit 5, 148 tests, JaCoCo coverage report in `target/site/jacoco/index.html`):

```powershell
.\mvnw.cmd test
```

**Evaluation entry point.** `java -jar target\cooppilot-0.1.0.jar --eval-session` reads one JSON line per input
(`{"id","input","otlp"}`) on stdin and writes one JSON line per input (`{"id","output","telemetry_export_ok"}`) on
stdout, keeping one conversation and one database for the whole session (code: `src/main/java/ca/yorku/cooppilot/eval`).
Every session starts from the fictional sample resume and vault. The model comes from environment variables: the
image defaults to `COOPPILOT_LLM_PROVIDER=claude-cli` (the Claude Code CLI inside the container, signed in with a
`CLAUDE_CODE_OAUTH_TOKEN` from `claude setup-token`); for the API use `-e COOPPILOT_LLM_PROVIDER=claude -e ANTHROPIC_API_KEY`.

**Local build, preflight and official evaluation** (Docker Desktop running; from the repository root):

```powershell
.\mvnw.cmd package
Copy-Item target\cooppilot-0.1.0.jar kuma\my-agent.jar
cd kuma
New-Item -ItemType Directory -Path results -Force | Out-Null
docker build -t cooppilot-eval:stage3 .
# Model: your Claude subscription token from `claude setup-token` (prompted, never typed into a file)
$tokSecure = Read-Host 'Claude token' -AsSecureString
$env:CLAUDE_CODE_OAUTH_TOKEN = [System.Net.NetworkCredential]::new('', $tokSecure).Password
# Preflight: no KUMA credits; uses your model token
$env:PREFLIGHT_INPUTS = '["Which resumes do I have saved, and how full is the page on each?","Search my vault for anything about SQL or databases.","Based on what you just found, do I have any Docker experience? Do not guess."]'
docker run --rm -e PREFLIGHT_INPUTS -e CLAUDE_CODE_OAUTH_TOKEN --mount "type=bind,source=$($PWD.Path)/results,target=/results" cooppilot-eval:stage3 python preflight.py
# Official: one KUMA Case per run (uses credits); repeat for 10 run IDs
$kumaSecure = Read-Host 'KUMA API key' -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new('', $kumaSecure).Password
$env:KUMA_MAX_STEPS = '3'
docker run --rm -e KUMA_API_KEY -e CLAUDE_CODE_OAUTH_TOKEN -e KUMA_MAX_STEPS --mount "type=bind,source=$($PWD.Path)/results,target=/results" cooppilot-eval:stage3
Remove-Item Env:KUMA_API_KEY
Remove-Item Env:CLAUDE_CODE_OAUTH_TOKEN   # when you are done with all runs
```

**On Windows, use the helper scripts in `kuma/`** (they ask for the KUMA key and the Claude token once and keep them
encrypted with DPAPI in `%USERPROFILE%\.cooppilot-kuma`; `forget-keys.ps1` deletes them):
`preflight.ps1` (local check), `strategies.ps1` (Strategy Group catalog), `run-cases.ps1 -Count 10` (official Cases)
and `retest.ps1` (replays failing Cases locally). `run-cases.ps1` keeps `/results` in a Docker volume and copies it to
`kuma/results/` after each Case, because KUMA's request ledger refuses a Windows folder mounted into Docker
("The request record could not be saved").

Report: [stage3-report.pdf](stage3-report.pdf) (rebuild with `python docs/stage3/build_report.py`); evidence for the
ten official Cases in `docs/stage3/evidence/official/`.

The agent profile KUMA generates Cases from is `kuma/requirement.md`. Results land in `kuma/results/` (git-ignored);
copy the shareable Case and report files to `docs/stage3/evidence/official/`.

## Sample data

`samples/sample-resume.tex` (a fictional student's Jake's-template resume), `samples/sample-posting.txt` (a fictional posting) and `samples/task.txt` (the same posting as a task for `--input`) reproduce every feature without personal data. The local database is `cooppilot.db` and exports go to `exports/`; both are git-ignored. Delete `cooppilot.db` to start fresh.

## Demonstration videos

Demo videos: [web GUI, F01–F12](https://youtu.be/w0dNXOU_amM) · [CLI](https://youtu.be/yw9VERzqGzc). The feature-by-feature index is in the report's **Section 7 — Demonstration index**.

## Project layout

```
src/main/java/ca/yorku/cooppilot/
  agent/          agent loop, session (observer subject), prompt builder
  agent/tools/    the 8 agent tools + ToolRegistry (argument validation)
  llm/            LLMClient (adapter target), ClaudeAdapter, mock, LlmTask template + 4 tasks
  domain/         vault entries, resumes, postings, keywords, reports
  service/        parser, assembler, fit, keyword scan, library, export, page estimate, condense strategies
  service/edit/   undo/redo commands and RevisionHistory
  tracking/       application states (State), tracker, dashboard (Observer)
  persistence/    Repository<T>, SqliteRepository<T> and repositories
  ui/web/         Spring MVC controllers, SSE agent sessions
  ui/cli/         picocli commands; TaskFile + TaskRun (--input: the whole agent on one task)
  app/            CoopPilotFacade, configuration, entry point
docs/stage1/      Stage 1 design report and UMLet diagrams
docs/stage2/      Stage 2 report sources, UMLet class diagrams, demo script, report build script
```

## Diagrams

All UML diagrams are made with [UMLet](https://www.umlet.com): `.uxf` sources with PNG exports beside them, in `docs/stage1/diagrams/` and `docs/stage2/diagrams/`.

## Rebuilding the report

`python3 docs/stage2/build_report.py` (needs pandoc and wkhtmltopdf) regenerates `stage2-report.md` and `stage2-report.pdf`, including the weekly commit table with links.
