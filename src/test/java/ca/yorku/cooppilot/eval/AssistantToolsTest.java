package ca.yorku.cooppilot.eval;

import ca.yorku.cooppilot.agent.AgentSession;
import ca.yorku.cooppilot.agent.QuestionHandler;
import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.agent.tools.ToolRegistry;
import ca.yorku.cooppilot.agent.tools.ToolResult;
import ca.yorku.cooppilot.app.CoopPilotApplication;
import ca.yorku.cooppilot.app.CoopPilotFacade;
import ca.yorku.cooppilot.llm.LLMClient;
import ca.yorku.cooppilot.llm.MockLlmClient;
import ca.yorku.cooppilot.llm.PostingAnalysisTaskTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Stage 3 integration test: the evaluation tools against the real facade, SQLite database and seed data
 * (mock LLM for the posting analysis). Each test starts from a fresh database.
 */
@SpringBootTest(classes = CoopPilotApplication.class,
        properties = "cooppilot.db-file=target/eval-tools-test.db")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class AssistantToolsTest {

    static final ObjectMapper JSON = new ObjectMapper();

    @Autowired CoopPilotFacade facade;
    @Autowired LLMClient llm;
    ToolRegistry tools;
    final AgentSession session = new AgentSession(null, QuestionHandler.NONE);

    @BeforeEach
    void seed() throws Exception {
        tools = new ToolRegistry(AssistantTools.all(facade));
        if (facade.resumes().isEmpty()) EvalMain.seed(facade);
    }

    ToolResult run(String tool, String args) throws Exception {
        return tools.execute(new ToolCall("t", tool, JSON.readTree(args)), session);
    }

    @Test
    void seedGivesTheDocumentedInitialState() throws Exception {
        String resumes = run("list_resumes", "{}").content();
        assertTrue(resumes.contains("CV_General"), resumes);
        assertTrue(run("list_postings", "{}").ok());
        assertTrue(run("list_applications", "{}").ok());
        assertFalse(facade.vaultEntries("").isEmpty(), "the sample backup fills the vault");
    }

    @Test
    void vaultSearchFindsOnlyRealEntries() throws Exception {
        assertTrue(run("search_vault", "{\"query\":\"java\"}").content().startsWith("- ["));
        assertEquals("No vault entries match 'kubernetes-operator-xyz'.",
                run("search_vault", "{\"query\":\"kubernetes-operator-xyz\"}").content());
    }

    @Test
    void addPostingAnalyzesAndThenFitKeywordsAndTrackerWork() throws Exception {
        ((MockLlmClient) llm).enqueueText(PostingAnalysisTaskTest.GOOD);
        String text = Files.readString(Path.of("samples/sample-posting.txt"));
        ToolResult added = run("add_posting", JSON.createObjectNode().put("text", text).toString());
        assertTrue(added.ok(), added.forModel());
        assertTrue(added.content().contains("Northwind Labs"), added.content());
        String id = facade.postings().get(0).getId();

        ToolResult fit = run("analyze_fit", "{\"posting_id\":\"" + id + "\"}");
        assertTrue(fit.content().startsWith("Vault fit "), fit.forModel());
        assertTrue(fit.content().contains("Must-haves among the gaps: "), fit.content());
        // Stage 3 regression (KUMA run_8a775e51): the seed CV_General has placeholders, so it is not compared,
        // and the output must say it exists and why, not just "No saved resume to compare".
        if (facade.resumes().stream().allMatch(r -> r.hasPlaceholders())) {
            assertTrue(fit.content().contains("CV_General still has estimate placeholders"), fit.content());
        }

        ToolResult kw = run("scan_keywords", "{\"resume\":\"cv_general\",\"posting_id\":\"" + id + "\"}");
        assertTrue(kw.content().startsWith("Coverage "), "resume found by name, case-insensitively: " + kw.forModel());

        ToolResult logged = run("log_application", "{\"posting_id\":\"" + id + "\"}");
        assertTrue(logged.content().contains("nothing was sent to the employer"), logged.content());
        String appId = facade.applications().get(0).getId();
        assertTrue(run("change_status", "{\"application_id\":\"" + appId + "\",\"status\":\"applied\"}").content()
                .endsWith("APPLIED"));
        ToolResult illegal = run("change_status", "{\"application_id\":\"" + appId + "\",\"status\":\"TO_APPLY\"}");
        assertFalse(illegal.ok(), "the tracker's state machine refuses going back to TO_APPLY");
    }

    @Test
    void badInputsAreErrorsNotCrashes() throws Exception {
        assertFalse(run("add_posting", "{\"text\":\"hi\"}").ok(), "too short to be a posting");
        assertFalse(run("add_posting", "{}").ok(), "text is required");
        assertTrue(run("analyze_fit", "{\"posting_id\":\"missing\"}").forModel().startsWith("ERROR"));
        assertTrue(run("estimate_page", "{\"resume\":\"CV_Nope\"}").forModel().contains("no saved resume"));
        assertTrue(run("change_status", "{\"application_id\":\"x\",\"status\":\"HIRED\"}").forModel()
                .contains("unknown status"));
    }

    @Test
    void multiWordVaultQueriesMatchAnyWord() throws Exception {
        // Stage 3 regression: "SQL database" found nothing although the seed vault has SQL / PostgreSQL work.
        assertTrue(run("search_vault", "{\"query\":\"SQL\"}").content().startsWith("- ["), "precondition");
        String r = run("search_vault", "{\"query\":\"SQL database\"}").content();
        assertTrue(r.startsWith("- ["), r);
        assertTrue(run("search_vault", "{\"query\":\"or and the\"}").ok(), "only stop words: lists everything");
    }

    @Test
    void pageEstimateOfTheSeedResume() throws Exception {
        ToolResult r = run("estimate_page", "{\"resume\":\"CV_General\"}");
        assertTrue(r.ok(), r.forModel());
        assertTrue(r.content().matches("CV_General: \\d+% of one page"), r.content());
    }
}
