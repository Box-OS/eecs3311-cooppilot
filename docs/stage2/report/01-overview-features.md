---
title: "CoopPilot — Stage 2 Implementation Report"
subtitle: "EECS 3311 Software Design · Fall 2026 · AI–Human Collaborative Implementation"
author: "Sina Akhavan Safar · solo project · github.com/Box-OS/eecs3311-cooppilot"
---

# 1. Project overview and implementation status

**CoopPilot** is an AI agent that helps a co-op student apply for jobs. The student keeps their real experience in an *experience vault* (imported from their LaTeX resume and extended by hand). For each job posting, an LLM extracts the requirements and keywords, deterministic code scores the student's fit, and a tool-using agent builds a **one-page, tailored LaTeX resume** from the student's own material, asking the student when a fact is missing instead of guessing. The student can then revise the resume in plain English (with undo/redo), draft a cover letter, export the files for Overleaf, and track every application through its lifecycle on a progress dashboard.

**Users.** University co-op students (the author first) who apply to many postings each term and need each resume to fit the posting, stay truthful, and fit on one page.

**AI / LLM integration.** Anthropic Claude (default model `claude-haiku-4-5`) through the Messages API with native tool use, behind the `LLMClient` interface. The LLM is used in two ways:

* **Agent (F05–F07):** a reason–act–observe loop (`AgentController`) in which the model chooses among 9 tools (find similar resume, search vault, keyword scan, compose, estimate page, condense, ask user, save). This covers the required agent behaviours: *planning and multi-step execution* (the loop, up to 15 steps), *tool use* (validated by `ToolRegistry`), *retrieval* (vault and resume library search), *memory* (answers are filed in the vault and never asked again), and *decision making* (reuse vs. rewrite, what to cut to fit one page).
* **Single-shot tasks (F02, F08, F09, smart F07):** posting analysis, natural-language revision, cover letters and smart condensing, each through the `LlmTask<T>` template, which validates the reply and retries with the problems listed.

Deterministic Java code enforces every rule the LLM could break: only facts from the vault (new numbers in rewritten text are rejected by `FactGuard`), reverse-chronological Experience, no bold words in Education/Skills, one page maximum, and `CV_Company_Role` / `CL_Company_Role` naming.

**Current working functionality.** All 12 Stage 1 features are implemented and reachable from **both** interfaces:

* **Web GUI** (Spring Boot 3 + Thymeleaf, `mvn spring-boot:run`, http://localhost:8080): Vault, Postings, live Tailoring page (agent steps streamed over Server-Sent Events, questions answered in the page), Resumes (revise/undo/redo, one-page meter and condense, cover letter, `.tex` download), Tracker, Dashboard.
* **CLI** (picocli), usable as a **standalone agent**: `java -jar target/cooppilot-0.1.0.jar --llm claude --input task.txt` runs the whole agent on the task in a file (or `--input -` from standard input): it imports the resume the task names, analyzes the posting, scores the fit, tailors and saves a one-page resume (asking about missing facts on the terminal) and exports the `.tex`. Options: `--llm` (claude, claude-cli, mock), `--model`, `--no-questions`, `--json`, `--db`; documented with a working example in the README. `--cli <command>` runs one command for every feature, `--json` output for scripting (used by the Stage 3 KUMA tests), and an interactive `shell` in which undo/redo history persists between commands.
* **Storage:** SQLite (`cooppilot.db`, git-ignored). **Build:** Maven (wrapper included: `mvnw`/`mvnw.cmd`), Java 21; runs on Windows, macOS and Linux. **Tests:** 121 automated tests (JUnit 5, Spring Boot Test, MockMvc) pass.
* **Real use:** the agent was run end-to-end against Claude Haiku 4.5, and the author's real vault (65 entries) and resume library (50 resumes) were imported from his earlier tracker through the JSON backup import.

**Limitations and incomplete functionality (honest list).**

1. **Real-LLM behaviour is verified by manual runs, not by automated tests.** Automated tests drive the agent with a scripted `MockLlmClient`; the real model's tool use was checked manually (Section 6). Systematic agent evaluation is Stage 3 (KUMA).
2. **Only invented numbers are blocked deterministically.** `FactGuard` rejects new numbers, but a reworded bullet can still add small non-numeric embellishments (in one real run the model added "algorithms" to a tutoring bullet). The student reviews the "What changed" diff; deeper fact checking is Stage 3 work.
3. **Undo/redo history lives in memory**: it is lost when the application restarts, and in the CLI it only spans one process (hence the `shell` command).
4. **The page estimate is a heuristic** (line-cost model calibrated on 50 real one-page resumes), not a compiled PDF; the in-app preview approximates the layout and the student compiles the `.tex` in Overleaf.
5. **Single user, no authentication**; the app is meant to run locally.
6. The second LLM adapter is `ClaudeCliAdapter` (Claude through the Claude Code CLI on a subscription, no API key) instead of the planned `OpenAiCompatibleAdapter`; no OpenAI-compatible provider is supported. See C07.
7. Without an API key the app runs with the mock LLM: deterministic features work fully, LLM features return a fixed "no key" reply.

# 2. Feature-to-implementation mapping

Every Stage 1 feature (F01–F12) is accounted for below. No feature was removed or replaced; several were modified (details in Section 4). There are no new features beyond F01–F12; the CLI `shell` and `--json` mode are interface additions, not features. Type: **D** deterministic, **AI** LLM-based, **H** hybrid. Package prefix `ca.yorku.cooppilot` is omitted. Video links are in Section 7.

For each feature the table gives the **original Stage 1 requirement** and **how the implementation differs** (with the reason, and the change ID in Section 4), followed by **how it is implemented** and **screenshots** of it running in the web GUI and the CLI. The screenshots come from one session on 2026-11-21 with Claude Haiku 4.5 and fictional data only (the sample resume and backup, two fictional postings), so no personal information appears.

## F01 — Experience Vault and Resume Import (D)

| Field | Entry |
|---|---|
| Stage 1 reference | F01, UC01, SD08 |
| Original requirement (Stage 1) | Store the student's experience as structured vault entries (kind, tags, usage scope `ALL`/`LETTERS_ONLY`/`CONTEXT_ONLY`) and import an existing Jake's-template LaTeX resume, split into reusable blocks; the vault is the agent's long-term memory. Malformed entries are skipped with a warning; a duplicate skill is rejected. |
| Difference from the requirement | Meets the requirement. Added a JSON backup import of vault entries and resumes (C21). Duplicates found during an import are merged silently instead of rejected, so re-importing is harmless; a duplicate added by hand is still refused (C14). |
| Status | Implemented + extended (JSON backup import; see C21) |
| Classes / files | `service.LatexResumeParser` (splits a Jake's-template `.tex` into blocks), `service.LatexText` (brace-balanced argument reader, LaTeX→text, date ranges), `service.VaultService` (vault rules: dedupe, search, tag filter, skills, import), `service.BackupImporter` (JSON backup of vault entries and resumes), `vault-edit.html` (edit an entry), `domain.VaultEntry`/`EntryKind`/`EntryUse`, `domain.ResumeBlock`/`Resume`/`Section`, `persistence.SqliteVaultRepository`, `persistence.SqliteResumeRepository`, `app.CoopPilotFacade`, `ui.web.VaultController` + `vault.html`, `ui.cli.CliCommands.VaultCmd` |
| Key methods | `LatexResumeParser.parse(latex)`, `VaultService.importFromResume(parse)`, `VaultService.addEntry(e)`, `VaultService.search(q, tags)`, `CoopPilotFacade.importResume(latex, name)`, `importBackup(json)`, `updateVaultEntry/deleteVaultEntry` |
| Design patterns | Facade; Repository (not counted) |
| Video | V01 |

**How it is implemented.** The Vault page uploads the `.tex` file (CLI: `vault import FILE`) → `VaultController` calls `CoopPilotFacade.importResume` → `LatexResumeParser` finds each `\section`, reads `\resumeSubheading` (detecting the education vs. experience argument order), `\resumeProjectHeading` (tech stack → tags), `\resumeItem` bullets and skill lines, and returns blocks plus warnings → the facade saves an `ORIGINAL` resume and `VaultService` creates one vault entry per experience and one skill entry per skill, merging duplicates → the page shows counts and warnings. Re-importing the same resume adds nothing. Entries can be edited (✎) or deleted (×), filtered by clicking a tag, and a duplicate added by hand (e.g. the same skill with different case or spacing) is refused with a message. **Import backup** (Vault page or `vault import-backup FILE`) loads a JSON file of vault entries and resumes, so a student can start from an existing vault; it was used to import the author's real data from his earlier tracker.

**Screenshots.**

![Figure F01a. GUI: Vault page after importing the sample resume and backup: import form, add-entry form, searchable entries with tags and edit/delete](docs/stage2/screenshots/f01-vault.png)

![Figure F01b. CLI: `vault list`](docs/stage2/screenshots/cli-f01.png)


## F02 — Job Posting Import and Analysis (H)

| Field | Entry |
|---|---|
| Stage 1 reference | F02, UC02, SD03 |
| Original requirement (Stage 1) | Turn raw posting text into a structured analysis: company, role, term, deadline, must-haves, nice-to-haves, ATS keywords with aliases, required documents and a soft-skill-focus flag. Invalid JSON is retried up to 2 times, then the student can fill the fields by hand. |
| Difference from the requirement | Meets the requirement. The soft-skill-focus flag is recomputed by code instead of trusting the model, and blank company/role/term/deadline are filled from the analysis. A posting can also be given as a text file (`posting add FILE`) or inside a task file (`--input`, C25). |
| Status | Implemented |
| Classes / files | `llm.PostingAnalysisTask` (prompt, JSON parsing, validation, soft-skill rule), `llm.LlmTask` (retry template), `llm.JsonReply` (extracts JSON from chatty replies), `domain.Posting`/`PostingAnalysis`/`Keyword`, `persistence.SqlitePostingRepository`, `CoopPilotFacade`, `ui.web.PostingController` + `postings.html`/`posting.html`, `CliCommands.PostingCmd` |
| Key methods | `CoopPilotFacade.importPosting(text, company, role)`, `CoopPilotFacade.analyzePosting(id)`, `CoopPilotFacade.saveAnalysis(...)`, `LlmTask.run()`, `PostingAnalysisTask.parse/validate`, `PostingAnalysisTask.softSkillFocus(mustHaves)` |
| Design patterns | Template Method, Adapter, Facade |
| Video | V02 |

**How it is implemented.** The student pastes a posting (CLI: `posting add FILE --analyze`) → the facade saves it → `PostingAnalysisTask.run()` (template) builds a strict-JSON prompt, calls `LLMClient`, parses must-haves, nice-to-haves, keywords with aliases and required documents, and validates (keywords non-empty, requirements present); invalid replies are retried with the problems listed. The **soft-skill focus** flag is then recomputed deterministically (2+ or 40%+ of must-haves are soft skills). Blank company/role/term/deadline are filled from the analysis. The student can **edit the analysis** (company, role, term, deadline, requirements, keywords as `term | aliases | must`, documents), or fill it in by hand when the LLM analysis fails (UC02 3a).

**Screenshots.**

![Figure F02a. GUI: requirements extracted by Claude for the Maple Analytics posting (must-haves, nice-to-haves, documents), with Edit the analysis](docs/stage2/screenshots/f02-analysis.png)

![Figure F02b. CLI: `posting analyze`](docs/stage2/screenshots/cli-f02.png)


## F03 — Fit Analysis and Skill-Gap Detection (H)

| Field | Entry |
|---|---|
| Stage 1 reference | F03, UC03, SD03 |
| Original requirement (Stage 1) | Score the student's fit (0–100), list matched requirements and gaps, find the closest saved resume and recommend REUSE (≥ 75% match), TWEAK or GENERATE. |
| Difference from the requirement | TWEAK was given a defined band (≥ 45%, C09). The closest-resume match counts the share of all posting keywords the resume shows (must-haves ×2) instead of skill overlap + role family (C08): the earlier formula gave the resume the vault came from 100% on every posting. |
| Status | Implemented (TWEAK threshold added, see C-F03) |
| Classes / files | `service.FitScorer` (weighted score, gaps, strategy thresholds), `service.ResumeLibrary.findClosest` (closest saved resume), `domain.FitReport`/`ResumeMatch`/`TailorStrategy`, `CoopPilotFacade.analyzeFit`, `posting.html`, `CliCommands.FitCmd` |
| Key methods | `FitScorer.score(analysis, skills, closest)`, `ResumeLibrary.findClosest(analysis)`, `FitScorer.strategy(closest)` |
| Design patterns | Facade |
| Video | V03 |

**How it is implemented.** After analysis, the posting page (CLI: `fit POSTING_ID`) calls `CoopPilotFacade.analyzeFit` → `FitScorer` matches each keyword (must-haves weigh 2) against the vault's skills and lists the gaps, must-haves first → `ResumeLibrary.findClosest` scores every saved resume that has no `[placeholders]` by the share of all the posting's keywords it shows (must-haves weigh 2) → the strategy is **REUSE** at ≥ 75% match, **TWEAK** at ≥ 45%, else **GENERATE**. The LLM's part is the analysis from F02; the scoring is deterministic.

**Screenshots.**

![Figure F03a. GUI: fit score, recommended strategy and gaps, with the Tailor with the agent button](docs/stage2/screenshots/f03-fit.png)

![Figure F03b. CLI: `fit` for both postings](docs/stage2/screenshots/cli-f03.png)


## F04 — ATS Keyword Coverage Scan (D)

| Field | Entry |
|---|---|
| Stage 1 reference | F04, UC03, SD03 |
| Original requirement (Stage 1) | Check which posting keywords appear in a resume, as an ATS would, and classify each as backed, thin, known but not worded, or missing. |
| Difference from the requirement | Meets the requirement (word-boundary matching, so Java does not match JavaScript). The chips also appear on the resume page and refresh after every edit. |
| Status | Implemented |
| Classes / files | `service.KeywordScanner`, `service.ResumeText` (plain-text views of a resume; "evidence" text excludes the skills line), `domain.Keyword.appearsIn` (word-boundary matching: Java ≠ JavaScript, C++ handled), `domain.KeywordReport`, `agent.tools.KeywordScanTool`, chips on `posting.html` and `resume.html`, `CliCommands.ScanCmd` |
| Key methods | `KeywordScanner.scan(resume, analysis)`, `Keyword.appearsIn(text)`, `KeywordReport.coverage()` |
| Design patterns | N/A (used as an agent tool) |
| Video | V04 |

**How it is implemented.** For a chosen resume, `KeywordScanner` strips LaTeX, then classifies each posting keyword as **backed** (in experience/project text), **thin** (only in the skills line), **known but not worded** (the vault supports it) or **missing**. The posting page and the resume page show coloured chips (on the resume page they refresh after every edit, for any chosen posting); the agent calls the same scanner through `keyword_scan`.

**Screenshots.**

![Figure F04a. GUI: keyword scan of a resume against the posting (green backed, amber skills line only, grey no evidence)](docs/stage2/screenshots/f04-keyword-scan.png)

![Figure F04b. CLI: `scan`](docs/stage2/screenshots/cli-f04.png)


## F05 — Agentic Resume Tailoring (AI)

| Field | Entry |
|---|---|
| Stage 1 reference | F05, UC04, SD01, SD09 |
| Original requirement (Stage 1) | The core agent: given the goal "tailor a resume for posting P", the LLM plans and executes tool calls (find similar resume, keyword scan, search vault, compose, estimate page, condense, ask user, save) until it produces a one-page tailored resume. |
| Difference from the requirement | Meets the requirement. The adapter calls the Messages API over HTTP instead of the SDK (C01) and `Message` carries tool calls (C02). Added: nudges when the model stops without saving (C20), partial drafts saved as `CV_Company_Role_Draft` (C22), and a standalone CLI run of the whole agent on a task file or standard input (C25). |
| Status | Implemented (direct HTTP adapter instead of the SDK; richer `Message`; autonomy nudges; see C01, C02, C20) |
| Classes / files | `agent.AgentController` (loop, step limit, LLM retry), `agent.AgentSession` (conversation, draft, listeners), `agent.PromptBuilder` (goal + hard rules), `agent.tools.ToolRegistry` (argument validation), tools `FindSimilarResumeTool`, `SearchVaultTool`, `KeywordScanTool`, `ComposeResumeTool`, `EstimatePageTool`, `CondenseTool`, `AskUserTool`, `SaveResumeTool`; `service.LatexAssembler`, `service.FactGuard`, `service.ExportService.fileName`; `llm.ClaudeAdapter`; `ui.web.AgentSessionManager`, `SseProgressPublisher`, `TailorController` + `tailor.html`; `CliCommands.TailorCmd` |
| Key methods | `CoopPilotFacade.tailorResume(postingId, q, listener)`, `AgentController.run/loop/completeWithRetry`, `ToolRegistry.execute/validateArgs`, `ComposeResumeTool.execute`, `LatexAssembler.assemble`, `SaveResumeTool.execute` |
| Design patterns | Observer, Adapter, Facade (+ Strategy through `CondenseTool`) |
| Video | V05 |

**How it is implemented.** "Tailor with the agent" (CLI: `tailor POSTING_ID`) → `AgentSessionManager` starts the run on a background thread → `AgentController` sends the system prompt (goal + rules) and tool schemas to Claude → each tool call the model makes is validated by `ToolRegistry` (unknown tools, missing or mistyped arguments and tool exceptions go back to the model as errors) and executed; results return to the conversation → typical plan: `find_similar_resume` → `search_vault` → `compose_resume` (keep/reorder blocks, front-load skills, reword bullets; rewrites with invented numbers are rejected) → `keyword_scan` → `estimate_page` → `condense` if needed → `save_resume` (refused over one page; named `CV_Company_Role`). `SseProgressPublisher` (observer) streams every step to the browser. The run ends when `save_resume` has succeeded and the model stops (`COMPLETED`), at 15 steps (`STEP_LIMIT`), or on a non-retryable LLM error (`FAILED`); 429/5xx errors are retried with backoff. If the model stops to chat without saving (seen in the first real run), the loop tells it to finish and save, at most twice. When a run stops early, the partial draft is kept as `CV_Company_Role_Draft` (UC04 5a).

**Screenshots.**

![Figure F05a. GUI: a completed live run (11 steps) streamed over Server-Sent Events; step 16 shows save_resume refused until the agent asked about the missing must-have](docs/stage2/screenshots/f05-agent-run.png)

![Figure F05b. CLI: the standalone agent on `samples/task.txt` (import, analysis, fit, agent, export)](docs/stage2/screenshots/cli-f00-task.png)


## F06 — Clarifying Questions and Vault Learning (H)

| Field | Entry |
|---|---|
| Stage 1 reference | F06, UC06, SD02 |
| Original requirement (Stage 1) | When the agent needs a fact that is not in the vault, it calls `ask_user` instead of guessing; the answer is rewritten by the LLM into a clean vault entry so the agent never has to ask again. |
| Difference from the requirement | The answer is filed by code as a fact line on the matching entry (no LLM rewrite, so nothing is lost or changed) and repeats are answered from the vault (C10). Asking is now enforced: with the full vault the model never asked on its own, so `save_resume` refuses until the agent has asked about up to two must-haves with no evidence; a "no" is stored as context only (C24). |
| Status | Modified (answers filed as fact lines; repeats answered from the vault; see C-F06) |
| Classes / files | `agent.tools.AskUserTool`, `agent.QuestionHandler` (interface), `ui.web.WebQuestionHandler` (waits ≤ 5 min for the browser's answer), CLI stdin handler in `CliCommands.TailorCmd`, `service.VaultService.fileAnswer/knownAnswer/answeredAbout`, `agent.tools.SaveResumeTool.unasked` |
| Key methods | `AskUserTool.execute`, `QuestionHandler.ask(question)`, `AgentSessionManager.answer(runId, answer)`, `VaultService.fileAnswer(q, a, topic, kind)`, `VaultService.knownAnswer(q)` |
| Design patterns | Interface polymorphism (`QuestionHandler`) |
| Video | V06 |

**How it is implemented.** When a non-numeric fact is missing, the model calls `ask_user` → `AskUserTool` first checks the vault for an earlier answer to the same question → otherwise `QuestionHandler.ask` shows the question (web: an SSE `question` event and an answer box; CLI: a `?` prompt) → the answer is added to the vault entry it is about (or a new entry) → the tool result goes back to the model. An empty answer or a timeout tells the model not to guess. Asking is enforced, not left to the model: `keyword_scan` lists the must-haves with no evidence, and `SaveResumeTool` refuses to save until the agent has asked about up to two of them (soft skills and broad abilities like "software development" are skipped). A "no" is filed in one context-only entry, so it is remembered but never counts as evidence of the skill.

**Screenshots.**

![Figure F06a. GUI: the agent asks about MySQL (a must-have with no evidence) and waits for the answer](docs/stage2/screenshots/f06-question.png)

![Figure F06b. CLI: the same questions appear as `?` prompts in the terminal (see the F05 screenshot)](docs/stage2/screenshots/cli-f00-task.png)


## F07 — One-Page Fitting (Estimate and Condense) (H)

| Field | Entry |
|---|---|
| Stage 1 reference | F07, UC05, SD01 |
| Original requirement (Stage 1) | Estimate how much of a page a resume uses and shrink it to fit. Quick condense (rules, free) removes the least relevant content in a fixed order, irrelevant projects first and jobs last; Smart condense (1 LLM call) tightens wording. |
| Difference from the requirement | The estimate was calibrated on 50 real one-page resumes (63 lines per page, C19). Condensing from the GUI/CLI is an undoable command and Smart condense falls back to the rules when its plan fails validation (C03). Added "Add entry" on the resume page, since every real resume already fit and there was nothing to condense. |
| Status | Implemented (+ undoable `CondenseCommand`; see C03, C19) |
| Classes / files | `service.PageEstimator`, `service.CondenseStrategy` (interface), `service.RuleBasedCondense`, `service.LlmCondense` + `llm.SmartCondenseTask`, `service.edit.CondenseCommand`, `agent.tools.EstimatePageTool`/`CondenseTool`, `AppConfig.condenseStrategies`, `resume.html` (page meter, Quick/Smart condense), `CliCommands.CondenseCmd` |
| Key methods | `PageEstimator.estimate(resume)`, `CondenseStrategy.condense(resume, analysis, pages)`, `CoopPilotFacade.condenseResume(resumeId, postingId, mode)`, `ResumeEditor.condense` |
| Design patterns | Strategy, Command, Template Method (smart) |
| Video | V07 |

**How it is implemented.** `PageEstimator` sums each block's heading and wrapped-bullet lines into a fraction of a page (shown as a meter, red when over 100%). **Quick condense** (`RuleBasedCondense`, free) removes the least relevant content in a fixed order: irrelevant projects (keeping 2) → projects, then jobs, to 2 bullets → weakest extra project → projects, then jobs, to 1 bullet. Jobs give way last and one project always stays. **Smart condense** (`LlmCondense`) asks the model what to cut or shorten (validated: no unknown bullets, no new numbers); if its plan keeps failing validation it falls back to Quick condense (UC05 2a), and it finishes with the rules if still over. Condensing aims at ≤ 98% of a page; saving requires ≤ 100%. From the GUI/CLI the condense runs as a `CondenseCommand`, so it can be undone; inside the agent it runs through `CondenseTool`.

**Screenshots.**

![Figure F07a. GUI: a resume at 104% of a page (red meter)](docs/stage2/screenshots/f07-over-one-page.png)

![Figure F07b. GUI: after Quick condense: 97%, with What changed (the least relevant project was dropped)](docs/stage2/screenshots/f07-condensed.png)

![Figure F07c. CLI shell: `condense`, `undo`, then `revise`, `undo`, `redo`](docs/stage2/screenshots/cli-f07-f08.png)


## F08 — Natural-Language Revision with Version History (H)

| Field | Entry |
|---|---|
| Stage 1 reference | F08, UC07, SD04 |
| Original requirement (Stage 1) | The student types a change in plain English; the LLM rewrites the resume using only vault facts. Every change, AI or manual, is a command that can be undone and redone, with a "What changed" diff. |
| Difference from the requirement | Meets the requirement. Redo reapplies the stored result without calling the LLM again. History is kept in memory (lost on restart; in the CLI it spans one `shell` session). |
| Status | Implemented |
| Classes / files | `service.edit.ResumeEditor` (one `RevisionHistory` per resume; reassembles and saves after each step; records the last diff), `service.edit.ResumeDiff` ("What changed"), `RevisionHistory` (invoker), `ResumeEditCommand` + `AiRevisionCommand`, `ReplaceBulletCommand`, `RemoveBlockCommand`, `AddBlockCommand` (Add entry: one from another saved resume; `CoopPilotFacade.addableBlocks`), `CondenseCommand`; `llm.RevisionTask`; `service.FactGuard`; `resume.html`; `CliCommands.ReviseCmd/EditBulletCmd/UndoCmd/RedoCmd` |
| Key methods | `CoopPilotFacade.reviseResume/replaceBullet/removeBlock/undo/redo/revisionLog`, `RevisionHistory.run/undo/redo`, `AiRevisionCommand.execute/undo` |
| Design patterns | Command, Template Method |
| Video | V08 |

**How it is implemented.** The student types a request (CLI: `revise ID "..."`) → `ResumeEditor` creates an `AiRevisionCommand` and runs it through the resume's `RevisionHistory` → the command snapshots the blocks and runs `RevisionTask` (bullet rewrites/removals as JSON; validation rejects unknown bullets and numbers not in the vault or resume) → the LaTeX is reassembled and saved. Undo restores the snapshot; redo reapplies the stored result **without calling the LLM again**. A new edit clears the redo branch. After every edit, undo or redo the page shows **What changed** (added, removed and reworded bullets, old text struck through, new text in green). Bullets can also be edited by hand (✎) and entries removed (×), both undoable.

**Screenshots.**

![Figure F08a. GUI: a plain-English revision applied, with Undo/Redo and What changed (old text struck through, new text in green)](docs/stage2/screenshots/f08-revision.png)

![Figure F08b. CLI shell: revise, undo and redo (see F07)](docs/stage2/screenshots/cli-f07-f08.png)


## F09 — Cover Letter Drafting (AI)

| Field | Entry |
|---|---|
| Stage 1 reference | F09, UC08, SD05 |
| Original requirement (Stage 1) | Write a cover letter for the posting, grounded in the tailored resume and the vault entries marked `ALL` or `LETTERS_ONLY`, stating the term the posting asks for. |
| Difference from the requirement | The validation window is 180–450 words (the prompt asks for 250–350) to avoid needless retries (C12). A draft that still fails validation is saved and shown with its problems (UC08 3a). |
| Status | Implemented (validation window 180–450 words; see C12) |
| Classes / files | `llm.CoverLetterTask`, `persistence.CoverLetterRepository`, `domain.CoverLetter`, `CoopPilotFacade.writeCoverLetter`, `ui.web.ResumeController` + `letter.html`, `CliCommands.LetterCmd` |
| Key methods | `CoopPilotFacade.draftCoverLetter(postingId, resumeId)`, `saveCoverLetter(name, body)`, `CoverLetterTask.buildRequest/parse/validate` |
| Design patterns | Template Method |
| Video | V09 |

**How it is implemented.** From a resume page (CLI: `letter POSTING_ID RESUME_ID`) → the facade collects only vault entries allowed in letters (`ALL`, `LETTERS_ONLY`; never `CONTEXT_ONLY`) → `CoverLetterTask` asks for a 250–350-word plain-text letter that states the posting's term and connects 2–3 real experiences to the must-haves → validation rejects bad length, letters that don't name the company, `[placeholders]` and invented numbers, with retries → saved as `CL_Company_Role` and shown in an editable text area (Save, Download .txt). If the draft still fails validation after the retries, it is saved anyway and shown with the problems listed (UC08 3a).

**Screenshots.**

![Figure F09a. GUI: the drafted letter (297 words), editable, with Download .txt](docs/stage2/screenshots/f09-cover-letter.png)

![Figure F09b. CLI: `letter`](docs/stage2/screenshots/cli-f09.png)


## F10 — Resume Library, Reuse and Export (D)

| Field | Entry |
|---|---|
| Stage 1 reference | F10, UC09, SD06 |
| Original requirement (Stage 1) | Keep saved resumes grouped by role family, suggest the closest saved resume (skill overlap 65% + role-family similarity 35%) with "Use as-is" at ≥ 75%, and export `.tex` files named `CV_Company_Role` / `CL_Company_Role`. |
| Difference from the requirement | The match is the share of posting keywords the resume shows (C08); there is no reliable role-family classifier. Thresholds and naming are unchanged. |
| Status | Modified (match formula; see C-F10) |
| Classes / files | `service.ResumeLibrary` (closest match, `reuseAs`, grouping, rename, family, delete), `service.ExportService` (naming, `.tex`/`.txt` export with sanitized names), `resumes.html`/`resume.html`/`posting.html` ("Use as-is", download), `CliCommands.LibraryCmd/ReuseCmd/ExportCmd` |
| Key methods | `CoopPilotFacade.reuseResume(postingId, resumeId)`, `ResumeLibrary.reuseAs`, `ResumeLibrary.groupByFamily`, `ExportService.fileName/writeTex/writeLetter` |
| Design patterns | Facade |
| Video | V10 |

**How it is implemented.** When F03 recommends REUSE, "Use as-is" copies the saved resume unchanged as `CV_Company_Role` (the original is kept; resumes with placeholders are refused; repeating replaces the copy). The library groups resumes by role family; any resume downloads as `.tex` (GUI) or is written to `exports/` (CLI `export`), with names sanitized so they cannot leave that folder.

**Screenshots.**

![Figure F10a. GUI: resume library grouped by role family, with cover letters](docs/stage2/screenshots/f10-library.png)

![Figure F10b. CLI: `library` and `export`](docs/stage2/screenshots/cli-f10.png)


## F11 — Application Tracking with Status Lifecycle (D)

| Field | Entry |
|---|---|
| Stage 1 reference | F11, UC10, SD07 |
| Original requirement (Stage 1) | Log each application and move it through To apply, Applied, Assessment, Interview, Offer / Rejected / Ghosted; illegal transitions are blocked and Applied schedules a follow-up (+10 days). |
| Difference from the requirement | Meets the requirement. The seven states are shared state objects selected by target status rather than seven classes handling events (C06). |
| Status | Modified (state objects as constants; exception type; see C-State) |
| Classes / files | `tracking.Application` (context), `tracking.ApplicationState` (state; seven concrete states), `tracking.Status`, `tracking.StatusEvent`, `tracking.ApplicationTracker` (subject), `tracking.SqliteApplicationRepository`, `ui.web.TrackerController` + `tracker.html`, `CliCommands.AppCmd` |
| Key methods | `CoopPilotFacade.logApplication/changeStatus`, `ApplicationTracker.transition(id, target, note)`, `Application.transitionTo`, `ApplicationState.moveTo/onEnter/allowedNext` |
| Design patterns | State, Observer |
| Video | V11 |

**How it is implemented.** An application starts in **To apply** → moving it (GUI dropdown shows only legal next states; CLI `app status ID STATUS`) calls `ApplicationTracker.transition` → `Application` delegates to its current state, which refuses illegal moves (e.g. Rejected → Offer) and runs entry actions (**Applied** stamps the date and a +10-day follow-up; final states clear it; **Ghosted** can still be revived by a late reply) → the history event is saved and listeners are notified. An application can also be logged straight from a resume page ("Log application"), linking that resume.

**Screenshots.**

![Figure F11a. GUI: tracker with applications in different states; each dropdown offers only the legal next states](docs/stage2/screenshots/f11-tracker.png)

![Figure F11b. CLI: an illegal move (To apply to Offer) refused, then a legal one with its follow-up date](docs/stage2/screenshots/cli-f11.png)


## F12 — Progress Dashboard and Goals (D)

| Field | Entry |
|---|---|
| Stage 1 reference | F12, UC11, SD07 |
| Original requirement (Stage 1) | Show daily and weekly application goals and progress, total applied, response rate, interviews, follow-ups due and the daily-goal streak, always reflecting the latest application changes. |
| Difference from the requirement | Meets the requirement. The weekly chart shows the last 7 days. |
| Status | Implemented (weekly chart = last 7 days) |
| Classes / files | `tracking.DashboardService` (observer with cached stats), `tracking.DashboardStats`, `tracking.Goals`, `settings` table, `ui.web.TrackerController.dashboard` + `dashboard.html`, `CliCommands.DashboardCmd/GoalsCmd` |
| Key methods | `DashboardService.stats()`, `DashboardService.compute(apps, goals, today)`, `DashboardService.streak(...)`, `CoopPilotFacade.dashboard/setGoals` |
| Design patterns | Observer |
| Video | V12 |

**How it is implemented.** `DashboardService` registers with `ApplicationTracker` and drops its cached statistics whenever an application changes (or the goals change); `stats()` recomputes only then (and when the date changes): today and this week vs. goals (with "Goal met"), total applied, response rate, interviews, offers, follow-ups due, daily-goal streak and a last-7-days bar chart, plus the list of follow-ups due and an empty state when there are no applications. Goals are stored in SQLite and must be at least 1 (UC11 3a).

**Screenshots.**

![Figure F12a. GUI: dashboard with goals, response rate, interviews, streak and the last-7-days chart](docs/stage2/screenshots/f12-dashboard.png)

![Figure F12b. CLI: `goals` and `dashboard`](docs/stage2/screenshots/cli-f12.png)

