package ca.yorku.cooppilot.llm;

import ca.yorku.cooppilot.domain.Posting;
import ca.yorku.cooppilot.domain.Resume;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Stage 3 regression (KUMA Case run_3ae641e1): no invented availability when the posting names no term. */
class CoverLetterAvailabilityTest {

    static CoverLetterTask task(String term) {
        Posting p = new Posting("p1", "Acme Robotics", "Software Co-op", "We build robots in Java.", term, null);
        Resume r = new Resume("r1", "CV_General", "", Resume.Kind.ORIGINAL, List.of(), "Java tutor");
        return new CoverLetterTask(new MockLlmClient(), p, r, "", "Alex Chen");
    }

    @Test
    void inventedAvailabilityIsAProblemWithoutATerm() {
        String letter = "Dear Hiring Manager, I would love to join Acme Robotics and I am available to begin immediately.";
        assertTrue(task("").validate(letter).stream().anyMatch(p -> p.startsWith("states availability")));
    }

    @Test
    void phrasesThatAreNotAvailabilityClaimsPass() {
        for (String ok : List.of("I began working on Java tools at Acme Robotics.",
                "I want to start contributing to Acme Robotics' testing work.",
                "Dear Hiring Manager, Acme Robotics' automation work is why I applied.")) {
            assertTrue(task("").validate(ok).stream().noneMatch(p -> p.startsWith("states availability")), ok);
        }
    }

    @Test
    void availabilityForTheNamedTermIsAllowed() {
        String letter = "Dear Hiring Manager, Acme Robotics: I am available to start for the Winter 2027 term.";
        assertTrue(task("Winter 2027").validate(letter).stream().noneMatch(p -> p.startsWith("states availability")));
    }

    @Test
    void patternMatchesTheCommonForms() {
        for (String s : List.of("available to start", "available immediately", "I can start immediately",
                "beginning right away", "my start date is flexible", "available anytime")) {
            assertTrue(CoverLetterTask.AVAILABILITY.matcher(s).find(), s);
        }
    }
}
