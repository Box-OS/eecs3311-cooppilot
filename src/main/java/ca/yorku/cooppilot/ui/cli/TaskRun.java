package ca.yorku.cooppilot.ui.cli;

import ca.yorku.cooppilot.agent.AgentResult;
import ca.yorku.cooppilot.app.CoopPilotFacade;
import ca.yorku.cooppilot.domain.FitReport;
import ca.yorku.cooppilot.domain.Posting;
import ca.yorku.cooppilot.domain.Resume;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * {@code --input task.txt}: runs the agent end to end on one task, through the facade only:
 * import the resume (if named) → import and analyze the posting (F02) → fit and strategy (F03) →
 * agent tailoring (F05, F06) → export the .tex (F10) → optional cover letter (F09).
 * Text mode prints each stage; --json prints one JSON object at the end. Exit code 0 when a resume was saved.
 */
class TaskRun implements Callable<Integer> {

    private final CliCommands root;
    private final CoopPilotFacade facade;
    private final TaskFile task;
    private final boolean fromStdin;
    private final Map<String, Object> result = new LinkedHashMap<>();

    TaskRun(CliCommands root, TaskFile task, boolean fromStdin) {
        this.root = root;
        this.facade = root.facade;
        this.task = task;
        this.fromStdin = fromStdin;
    }

    @Override
    public Integer call() throws IOException {
        // 1. resume → vault (F01)
        if (!task.get("resume").isEmpty()) {
            Path file = task.resumePath();
            String name = task.get("resume-name").isEmpty() ? "CV_General" : task.get("resume-name");
            var outcome = facade.importResume(Files.readString(file), name);
            if (outcome.resume() == null) throw new IllegalArgumentException("No resume blocks found in " + file);
            result.put("resume", Map.of("name", outcome.resume().getName(), "id", outcome.resume().getId(),
                    "newVaultEntries", outcome.newVaultEntries()));
            stage("Resume", "imported " + file.getFileName() + " as " + outcome.resume().getName() + "; "
                    + outcome.newVaultEntries() + " new vault entries");
        }
        if (facade.vaultEntries("").isEmpty()) {
            throw new IllegalStateException("The vault is empty: add 'resume: your-resume.tex' to the task, "
                    + "or run 'vault import FILE' first.");
        }

        // 2. posting → analysis (F02)
        Posting p = facade.importPosting(task.posting(), blankToNull(task.get("company")), blankToNull(task.get("role")));
        stage("Posting", "saved (id " + p.getId() + "), analyzing with " + root.facade.llmName() + "…");
        p = facade.analyzePosting(p.getId());
        var a = p.getAnalysis().orElseThrow();
        result.put("posting", Map.of("id", p.getId(), "company", p.getCompany(), "role", p.getRole(),
                "mustHaves", a.mustHaves(), "keywords", a.keywords().stream().map(k -> k.term()).toList()));
        stage("Analysis", p.getCompany() + " — " + p.getRole() + "; " + a.mustHaves().size() + " must-haves, "
                + a.keywords().size() + " keywords");

        // 3. fit (F03)
        FitReport f = facade.analyzeFit(p.getId());
        result.put("fit", Map.of("score", f.score(), "strategy", f.strategy(), "gaps", f.gaps()));
        stage("Fit", f.score() + "/100, strategy " + f.strategy()
                + (f.gaps().isEmpty() ? "" : "; gaps: " + String.join(", ", f.gaps())));

        // 4. agent (F05, F06)
        boolean ask = !root.noQuestions && !fromStdin && task.flag("questions", true);
        stage("Agent", "tailoring" + (ask ? " (answer its questions below, or press Enter to skip)" : ", no questions"));
        List<Map<String, Object>> steps = new ArrayList<>();
        AgentResult r = facade.tailorResume(p.getId(), root.questionHandler(!ask), root.agentPrinter(steps));
        result.put("agent", CliCommands.tailorView(r, steps));
        if (!root.json) root.out.println("\n" + CliCommands.tailorText(r));

        // 5. export (F10) and letter (F09)
        Resume saved = r.resumeSaved() ? r.resumeOpt().orElse(null) : null;
        if (saved != null) {
            Path tex = facade.exportResume(saved.getId());
            result.put("export", tex.toAbsolutePath().toString());
            stage("Export", "wrote " + tex.toAbsolutePath());
            if (task.flag("letter", false)) {
                var letter = facade.draftCoverLetter(p.getId(), saved.getId());
                Path lp = facade.exportCoverLetter(letter.letter().name());
                result.put("letter", Map.of("name", letter.letter().name(), "path", lp.toAbsolutePath().toString(),
                        "problems", letter.problems()));
                stage("Letter", letter.letter().name() + " (" + letter.letter().wordCount() + " words), wrote " + lp.toAbsolutePath());
            }
        }
        if (root.json) root.print(result, "");
        return saved != null ? 0 : 2;
    }

    private void stage(String name, String text) {
        if (root.json) return;
        root.out.println("[" + name + "] " + text);
        root.out.flush();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
