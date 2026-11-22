package ca.yorku.cooppilot.ui.cli;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A task for {@code --input}: the job posting to tailor a resume for, optionally preceded by settings.
 *
 * <pre>
 * company: Northwind Labs          (optional; taken from the analysis when left out)
 * role: Software Developer Co-op   (optional)
 * resume: sample-resume.tex        (optional; imported into the vault first, path relative to this file)
 * questions: no                    (optional; yes lets the agent ask on the terminal)
 * letter: yes                      (optional; also draft a cover letter)
 * ---
 * the posting text ...
 * </pre>
 *
 * Without a {@code ---} line the whole file is the posting. Lines starting with {@code #} above it are comments.
 */
record TaskFile(Map<String, String> settings, String posting, Path baseDir) {

    static final List<String> KEYS = List.of("company", "role", "resume", "resume-name", "questions", "letter");

    static TaskFile parse(String text, Path baseDir) {
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        int sep = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].strip().equals("---")) { sep = i; break; }
        }
        Map<String, String> settings = new LinkedHashMap<>();
        int bodyStart = 0;
        if (sep >= 0) {
            for (int i = 0; i < sep; i++) {
                String l = lines[i].strip();
                if (l.isEmpty() || l.startsWith("#")) continue;
                int colon = l.indexOf(':');
                if (colon <= 0) throw new IllegalArgumentException("Task file line " + (i + 1) + ": expected 'key: value', got: " + l);
                String key = l.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                if (!KEYS.contains(key)) {
                    throw new IllegalArgumentException("Task file line " + (i + 1) + ": unknown setting '" + key + "' (known: "
                            + String.join(", ", KEYS) + ")");
                }
                settings.put(key, l.substring(colon + 1).strip());
            }
            bodyStart = sep + 1;
        }
        String posting = String.join("\n", List.of(lines).subList(bodyStart, lines.length)).strip();
        if (posting.isEmpty()) throw new IllegalArgumentException("The task has no posting text.");
        return new TaskFile(settings, posting, baseDir);
    }

    String get(String key) {
        return settings.getOrDefault(key, "");
    }

    boolean flag(String key, boolean dflt) {
        String v = get(key).toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return dflt;
        return v.equals("yes") || v.equals("true") || v.equals("y") || v.equals("1");
    }

    /** The resume path resolved against the task file's folder (or the working folder for stdin). */
    Path resumePath() {
        Path p = Path.of(get("resume"));
        return p.isAbsolute() || baseDir == null ? p : baseDir.resolve(p);
    }
}
