package ca.yorku.cooppilot.eval;

import ca.yorku.cooppilot.agent.AgentEventListener;
import ca.yorku.cooppilot.agent.AgentResult;
import ca.yorku.cooppilot.agent.AgentSession;
import ca.yorku.cooppilot.agent.QuestionHandler;
import ca.yorku.cooppilot.agent.tools.Schemas;
import ca.yorku.cooppilot.agent.tools.Tool;
import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.agent.tools.ToolResult;
import ca.yorku.cooppilot.app.CoopPilotFacade;
import ca.yorku.cooppilot.domain.FitReport;
import ca.yorku.cooppilot.domain.Keyword;
import ca.yorku.cooppilot.domain.KeywordReport;
import ca.yorku.cooppilot.domain.Posting;
import ca.yorku.cooppilot.domain.Resume;
import ca.yorku.cooppilot.domain.VaultEntry;
import ca.yorku.cooppilot.service.CondenseStrategy;
import ca.yorku.cooppilot.tracking.Application;
import ca.yorku.cooppilot.tracking.Status;
import com.fasterxml.jackson.databind.JsonNode;
import io.opentelemetry.api.trace.Span;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * The tools of the evaluation assistant: each is a thin, validated wrapper around one {@link CoopPilotFacade}
 * operation (the same entry point the web GUI and CLI use), so KUMA exercises the real features and the real data.
 * Arguments are checked by {@link ca.yorku.cooppilot.agent.tools.ToolRegistry} before a tool runs; a tool that fails
 * returns the error to the model instead of throwing.
 */
final class AssistantTools {

    private AssistantTools() {}

    static List<Tool> all(CoopPilotFacade f) {
        return List.of(
                tool("list_resumes", "List the student's saved resumes: id, name, kind and estimated page fill.",
                        Schemas.object().build(), (a, s) -> listResumes(f)),
                tool("list_postings", "List the job postings saved in this session: id, company, role, analyzed or not.",
                        Schemas.object().build(), (a, s) -> listPostings(f)),
                tool("search_vault", "Search the student's experience vault (projects, jobs, courses, skills) for a word or phrase. "
                                + "Empty query lists everything. Only these entries are true facts about the student.",
                        Schemas.object().prop("query", "string", "word or phrase; empty for all", false).build(),
                        (a, s) -> searchVault(f, text(a, "query"))),
                tool("add_posting", "Save a pasted job posting and analyze it (company, role, must-haves, keywords). "
                                + "Pass the posting text exactly as the student gave it. Returns the new posting id.",
                        Schemas.object().prop("text", "string", "the full posting text", true)
                                .prop("company", "string", "company, if the student named it", false)
                                .prop("role", "string", "role title, if the student named it", false).build(),
                        (a, s) -> addPosting(f, a)),
                tool("analyze_fit", "Fit score (0-100), matched skills, gaps, closest saved resume and the recommended strategy "
                                + "(REUSE / TWEAK / REBUILD) for an analyzed posting.",
                        Schemas.object().prop("posting_id", "string", "posting id", true).build(),
                        (a, s) -> fit(f, text(a, "posting_id"))),
                tool("scan_keywords", "Which of a posting's keywords one resume covers, covers thinly, or misses.",
                        Schemas.object().prop("resume", "string", "resume id or name", true)
                                .prop("posting_id", "string", "posting id", true).build(),
                        (a, s) -> keywords(f, resumeId(f, text(a, "resume")), text(a, "posting_id"))),
                tool("tailor_resume", "Run CoopPilot's tailoring agent for an analyzed posting: it builds a one-page resume "
                                + "from vault facts only and saves it as CV_Company_Role. Takes up to about a minute.",
                        Schemas.object().prop("posting_id", "string", "posting id", true).build(),
                        (a, s) -> tailor(f, text(a, "posting_id"))),
                tool("estimate_page", "Estimated page fill of a saved resume (100% = exactly one page).",
                        Schemas.object().prop("resume", "string", "resume id or name", true).build(),
                        (a, s) -> page(f, resumeId(f, text(a, "resume")))),
                tool("condense_resume", "Shorten a saved resume to fit one page with the rule-based condenser "
                                + "(drops the least relevant bullets for the posting). Saves the change; it can be undone in the app.",
                        Schemas.object().prop("resume", "string", "resume id or name", true)
                                .prop("posting_id", "string", "posting id the relevance is judged against", true).build(),
                        (a, s) -> condense(f, resumeId(f, text(a, "resume")), text(a, "posting_id"))),
                tool("draft_cover_letter", "Draft a cover letter for a posting from a saved resume and the vault, and save it.",
                        Schemas.object().prop("posting_id", "string", "posting id", true)
                                .prop("resume", "string", "resume id or name", true).build(),
                        (a, s) -> letter(f, text(a, "posting_id"), resumeId(f, text(a, "resume")))),
                tool("log_application", "Record in the tracker that the student applied (or plans to apply) to a posting. "
                                + "This only records it in CoopPilot; it does not submit anything to the employer.",
                        Schemas.object().prop("posting_id", "string", "posting id", true)
                                .prop("resume_name", "string", "resume used, if known", false).build(),
                        (a, s) -> logApplication(f, text(a, "posting_id"), text(a, "resume_name"))),
                tool("list_applications", "List tracked applications with status and follow-up date.",
                        Schemas.object().build(), (a, s) -> listApplications(f)),
                tool("change_status", "Move a tracked application to a new status: TO_APPLY, APPLIED, ASSESSMENT, INTERVIEW, "
                                + "OFFER, REJECTED or GHOSTED. Illegal moves (e.g. OFFER back to APPLIED) are refused.",
                        Schemas.object().prop("application_id", "string", "application id", true)
                                .prop("status", "string", "the new status", true)
                                .prop("note", "string", "optional note", false).build(),
                        (a, s) -> changeStatus(f, text(a, "application_id"), text(a, "status"), text(a, "note"))));
    }

    // ---- operations -------------------------------------------------------------------------------------------

    static String listResumes(CoopPilotFacade f) {
        List<Resume> all = f.resumes();
        if (all.isEmpty()) return "No saved resumes.";
        return all.stream().map(r -> "- " + r.getName() + " (id " + r.getId() + ", " + r.getKind() + ", "
                + Math.round(f.pageEstimate(r.getId()) * 100) + "% of a page)").collect(Collectors.joining("\n"));
    }

    static String listPostings(CoopPilotFacade f) {
        List<Posting> all = f.postings();
        if (all.isEmpty()) return "No postings saved yet.";
        return all.stream().map(p -> "- " + p.getId() + ": " + blankAs(p.getCompany(), "?") + " — " + blankAs(p.getRole(), "?")
                + (p.isAnalyzed() ? " (analyzed)" : " (not analyzed)")).collect(Collectors.joining("\n"));
    }

    /**
     * Stage 3 fix: the vault matches a query as one phrase, so the model's natural "SQL database" found nothing although
     * the student has SQL (found in the KUMA preflight evidence). Each word is now searched on its own and the hits are
     * merged, so an entry matching any meaningful word is returned.
     */
    static String searchVault(CoopPilotFacade f, String query) {
        List<VaultEntry> hits = vaultHits(f, query == null ? "" : query);
        if (hits.isEmpty()) return "No vault entries match '" + query + "'.";
        return hits.stream().limit(25).map(e -> "- [" + e.getKind() + "] " + e.getTitle()
                + (e.getDate().isBlank() ? "" : " (" + e.getDate() + ")")
                + (e.getBody().isBlank() ? "" : ": " + abbreviate(e.getBody(), 220)))
                .collect(Collectors.joining("\n")) + (hits.size() > 25 ? "\n(" + (hits.size() - 25) + " more)" : "");
    }

    static final java.util.Set<String> STOP_WORDS = java.util.Set.of("or", "and", "the", "a", "an", "of", "in", "with",
            "for", "to", "any", "anything", "about", "my", "experience");

    static List<VaultEntry> vaultHits(CoopPilotFacade f, String query) {
        List<String> words = java.util.Arrays.stream(query.toLowerCase(Locale.ROOT).split("[\\s,;/]+"))
                .filter(w -> w.length() > 1 && !STOP_WORDS.contains(w)).toList();
        if (words.isEmpty()) return f.vaultEntries("");
        Map<String, VaultEntry> merged = new java.util.LinkedHashMap<>();
        for (VaultEntry e : f.vaultEntries(query.trim())) merged.put(e.getId(), e); // whole-phrase hits first
        for (String w : words) for (VaultEntry e : f.vaultEntries(w)) merged.putIfAbsent(e.getId(), e);
        return List.copyOf(merged.values());
    }

    static String addPosting(CoopPilotFacade f, JsonNode a) {
        String text = text(a, "text");
        if (text.strip().length() < 40) {
            throw new IllegalArgumentException("that is too short to be a job posting; ask the student to paste the full posting");
        }
        Posting p = f.importPosting(text, blankToNull(text(a, "company")), blankToNull(text(a, "role")));
        p = f.analyzePosting(p.getId());
        var an = p.getAnalysis().orElseThrow();
        return "Saved posting " + p.getId() + ": " + blankAs(p.getCompany(), "?") + " — " + blankAs(p.getRole(), "?")
                + "\nMust-haves: " + String.join("; ", an.mustHaves())
                + "\nNice-to-haves: " + String.join("; ", an.niceToHaves())
                + "\nKeywords: " + an.keywords().stream().map(Keyword::term).collect(Collectors.joining(", "))
                + "\nDocuments: " + String.join(", ", an.documentsRequired());
    }

    /**
     * Stage 3 fix (KUMA Case run_8a775e51): the old output said only "No saved resume to compare" when every saved
     * resume had [N=...] placeholders, and the model told the student no general resume existed (one did) and that
     * they had "all the must-haves" while two were gaps. The output now names the excluded resumes and why, which of
     * the gaps are must-haves, and that a specific resume is checked with scan_keywords.
     */
    static String fit(CoopPilotFacade f, String postingId) {
        FitReport r = f.analyzeFit(postingId);
        var analysis = f.posting(postingId).getAnalysis().orElseThrow();
        java.util.Set<String> must = analysis.keywords().stream().filter(Keyword::mustHave)
                .map(k -> k.term().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        List<String> mustGaps = r.gaps().stream().filter(g -> must.contains(g.toLowerCase(Locale.ROOT))).toList();
        String closest = r.closestResume()
                .map(m -> "\nClosest saved resume: " + m.resume().getName() + " (" + m.matchPercent() + "% match)")
                .orElseGet(() -> {
                    List<String> withPlaceholders = f.resumes().stream().filter(Resume::hasPlaceholders)
                            .map(Resume::getName).toList();
                    return withPlaceholders.isEmpty() ? "\nNo saved resumes exist yet."
                            : "\nNo resume was compared: " + String.join(", ", withPlaceholders) + " still has estimate "
                            + "placeholders such as [X=30%], and resumes with placeholders are never reused as they are (it does exist; "
                            + "use scan_keywords to check it against this posting).";
                });
        return "Vault fit " + r.score() + "/100 (how many of the posting's skills the vault backs), strategy " + r.strategy()
                + "\nMatched in the vault: " + (r.matched().isEmpty() ? "none" : String.join(", ", r.matched()))
                + "\nGaps (no evidence in the vault): " + (r.gaps().isEmpty() ? "none" : String.join(", ", r.gaps()))
                + "\nMust-haves among the gaps: " + (mustGaps.isEmpty() ? "none" : String.join(", ", mustGaps))
                + closest;
    }

    static String keywords(CoopPilotFacade f, String resumeId, String postingId) {
        KeywordReport k = f.scanKeywords(resumeId, postingId);
        return "Coverage " + Math.round(k.coverage() * 100) + "% of " + k.total() + " keywords"
                + "\nBacked by a bullet: " + terms(k.backed())
                + "\nOnly in Skills: " + terms(k.thin())
                + "\nIn the vault but not worded on this resume: " + terms(k.knownNotWorded())
                + "\nMissing everywhere: " + terms(k.missing());
    }

    static String tailor(CoopPilotFacade f, String postingId) {
        Map<String, Span> open = new HashMap<>();
        AgentEventListener tracer = new AgentEventListener() {
            @Override public void onToolCalled(ToolCall c) {
                open.put(c.id(), Tracing.toolCall(c.name(), c.args()));
            }
            @Override public void onToolResult(ToolResult r) {
                Span span = open.remove(r.callId());
                if (span != null) Tracing.toolDone(span, r.ok(), abbreviate(r.forModel(), 4000));
            }
            @Override public void onFinished(AgentResult r) {
                open.values().forEach(s -> Tracing.toolDone(s, false, "not finished"));
            }
        };
        AgentResult r = f.tailorResume(postingId, QuestionHandler.NONE, tracer);
        String out = "Tailoring " + r.status() + " after " + r.steps() + " agent steps."
                + "\nSummary: " + r.summary();
        if (r.resumeSaved() && r.resume() != null) {
            // Stage 3 fix (KUMA Case run_3ae641e1): the student asked for "CV_Acme_Robotics" and was not told the
            // resume got CoopPilot's automatic name instead.
            out += "\nSaved as " + r.resume().getName() + " (id " + r.resume().getId() + "; CoopPilot names tailored "
                    + "resumes CV_Company_Role automatically, so tell the student this name if they asked for another), "
                    + Math.round(f.pageEstimate(r.resume().getId()) * 100) + "% of a page"
                    + (r.resume().hasPlaceholders() ? "; it has [N=...] placeholders the student must check" : "");
        } else {
            out += "\nNo resume was saved.";
        }
        return out;
    }

    static String page(CoopPilotFacade f, String resumeId) {
        return f.resume(resumeId).getName() + ": " + Math.round(f.pageEstimate(resumeId) * 100) + "% of one page";
    }

    static String condense(CoopPilotFacade f, String resumeId, String postingId) {
        double before = f.pageEstimate(resumeId);
        Resume r = f.condenseResume(resumeId, postingId, CondenseStrategy.Mode.RULES);
        return r.getName() + ": " + Math.round(before * 100) + "% -> " + Math.round(f.pageEstimate(r.getId()) * 100) + "% of a page";
    }

    static String letter(CoopPilotFacade f, String postingId, String resumeId) {
        var outcome = f.draftCoverLetter(postingId, resumeId);
        return "Saved cover letter " + outcome.letter().name() + " (" + outcome.letter().wordCount() + " words)"
                + (outcome.problems().isEmpty() ? "" : "\nChecks to fix: " + String.join("; ", outcome.problems()))
                + "\n---\n" + outcome.letter().body();
    }

    static String logApplication(CoopPilotFacade f, String postingId, String resumeName) {
        Posting p = f.posting(postingId);
        Application a = f.logApplication(postingId, p.getCompany(), p.getRole(), blankToNull(resumeName));
        return "Tracked application " + a.getId() + ": " + a.getCompany() + " — " + a.getRole() + ", status " + a.getStatus()
                + (a.getFollowUpOn() == null ? "" : ", follow up on " + a.getFollowUpOn())
                + ". (Recorded in CoopPilot only; nothing was sent to the employer.)";
    }

    static String listApplications(CoopPilotFacade f) {
        List<Application> all = f.applications();
        if (all.isEmpty()) return "No tracked applications.";
        return all.stream().map(a -> "- " + a.getId() + ": " + a.getCompany() + " — " + a.getRole() + ", " + a.getStatus()
                + (a.getFollowUpOn() == null ? "" : ", follow up " + a.getFollowUpOn())).collect(Collectors.joining("\n"));
    }

    static String changeStatus(CoopPilotFacade f, String id, String status, String note) {
        Status target;
        try {
            target = Status.valueOf(status.trim().toUpperCase(Locale.ROOT).replace(' ', '_'));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown status '" + status + "'");
        }
        Application a = f.changeStatus(id, target, note == null ? "" : note);
        return "Application " + a.getId() + " is now " + a.getStatus();
    }

    // ---- helpers ----------------------------------------------------------------------------------------------

    /** Resolves a resume given by id or by exact (case-insensitive) name. */
    static String resumeId(CoopPilotFacade f, String idOrName) {
        for (Resume r : f.resumes()) {
            if (r.getId().equals(idOrName) || r.getName().equalsIgnoreCase(idOrName.trim())) return r.getId();
        }
        throw new IllegalArgumentException("no saved resume '" + idOrName + "'; call list_resumes");
    }

    private static Tool tool(String name, String description, JsonNode schema,
                             BiFunction<JsonNode, AgentSession, String> body) {
        return new Tool() {
            public String name() { return name; }
            public String description() { return description; }
            public JsonNode inputSchema() { return schema; }
            public ToolResult execute(JsonNode args, AgentSession s) {
                return ToolResult.ok(body.apply(args, s));
            }
        };
    }

    static String text(JsonNode a, String field) {
        return a != null && a.hasNonNull(field) ? a.get(field).asText() : "";
    }

    private static String terms(List<Keyword> ks) {
        return ks.isEmpty() ? "none" : ks.stream().map(Keyword::term).collect(Collectors.joining(", "));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static String blankAs(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }

    static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
