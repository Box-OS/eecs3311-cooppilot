package ca.yorku.cooppilot.ui.cli;

import ca.yorku.cooppilot.agent.tools.ToolCall;
import ca.yorku.cooppilot.app.CoopPilotApplication;
import ca.yorku.cooppilot.app.CoopPilotFacade;
import ca.yorku.cooppilot.llm.LLMClient;
import ca.yorku.cooppilot.llm.LlmResponse;
import ca.yorku.cooppilot.llm.MockLlmClient;
import ca.yorku.cooppilot.llm.PostingAnalysisTaskTest;
import ca.yorku.cooppilot.persistence.ResumeRepository;
import ca.yorku.cooppilot.persistence.VaultRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.BufferedReader;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** --input runs the whole agent on a task file (or standard input); the startup options reach Spring. */
@SpringBootTest(classes = CoopPilotApplication.class, properties = "cooppilot.export-dir=target/test-exports")
class TaskInputTest {

    @Autowired CoopPilotFacade facade;
    @Autowired LLMClient llm;
    @Autowired ResumeRepository resumeRepo;
    @Autowired VaultRepository vaultRepo;

    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void clean() {
        vaultRepo.findAll().forEach(e -> vaultRepo.delete(e.getId()));
        resumeRepo.findAll().forEach(r -> resumeRepo.delete(r.getId()));
    }

    private String run(String stdin, int expectedCode, String... args) {
        StringWriter sw = new StringWriter();
        int code = new CliCommands(facade, new BufferedReader(new StringReader(stdin))).commandLine(new PrintWriter(sw)).execute(args);
        assertEquals(expectedCode, code, sw.toString());
        return sw.toString();
    }

    private LlmResponse call(String id, String name, String args) throws Exception {
        return new LlmResponse("", List.of(new ToolCall(id, name, json.readTree(args))), "tool_use", 0, 0);
    }

    /** Analysis reply, then an agent that composes from the imported resume and saves. */
    private void scriptAgent() throws Exception {
        MockLlmClient mock = (MockLlmClient) llm;
        mock.enqueueText(PostingAnalysisTaskTest.GOOD);
        mock.enqueue(call("1", "find_similar_resume", "{}"))
            .enqueue(call("2", "compose_resume", "{\"base_resume_id\":\"%s\"}"
                    .formatted(resumeRepo.findByName("CV_General").orElseThrow().getId())))
            .enqueue(call("3", "keyword_scan", "{}"))
            .enqueue(call("4", "save_resume", "{\"family\":\"backend\"}"))
            .enqueueText("Saved the tailored resume.");
    }

    @Test
    void sampleTaskFileRunsEndToEnd() throws Exception {
        run("", 0, "vault", "import", "samples/sample-resume.tex");   // so the script can name the base resume
        scriptAgent();

        JsonNode out = json.readTree(run("", 0, "--input", "samples/task.txt", "--json"));

        assertEquals("Northwind Labs", out.at("/posting/company").asText());
        assertTrue(out.at("/fit/score").asInt() > 0);
        assertEquals("COMPLETED", out.at("/agent/status").asText());
        assertEquals("CV_NorthwindLabs_SoftwareDeveloper", out.at("/agent/resume/name").asText());
        assertTrue(Files.exists(Path.of(out.at("/export").asText())), "the .tex was exported");
    }

    @Test
    void postingFromStandardInputPrintsEachStage() throws Exception {
        run("", 0, "vault", "import", "samples/sample-resume.tex");
        scriptAgent();

        String out = run(Files.readString(Path.of("samples/sample-posting.txt")), 0, "-i", "-");

        for (String stage : List.of("[Posting]", "[Analysis] Northwind Labs", "[Fit]", "[Agent] tailoring, no questions", "[Export]")) {
            assertTrue(out.contains(stage), stage + " missing in:\n" + out);
        }
        assertTrue(out.contains("→ save_resume"), "agent steps are printed");
    }

    @Test
    void emptyVaultIsExplained() {
        String out = run("Some posting text", 1, "--input", "-");
        assertTrue(out.contains("The vault is empty"), out);
    }

    @Test
    void taskFileSettingsAndErrors() {
        TaskFile t = TaskFile.parse("# comment\ncompany: Acme\nletter: yes\n---\nPosting body", Path.of("/tmp/x"));
        assertEquals("Acme", t.get("company"));
        assertTrue(t.flag("letter", false));
        assertTrue(t.flag("questions", true));
        assertEquals("Posting body", t.posting());
        assertEquals("Whole file", TaskFile.parse("Whole file", null).posting());
        assertThrows(IllegalArgumentException.class, () -> TaskFile.parse("colour: red\n---\nx", null));
        assertThrows(IllegalArgumentException.class, () -> TaskFile.parse("company: A\n---\n", null));
    }

    @Test
    void startupOptionsBecomeSpringProperties() {
        String[] a = CliRunner.springArgs(new String[]{"--input", "t.txt", "--llm", "claude-cli", "--model=claude-haiku-4-5"});
        assertTrue(List.of(a).contains("--cooppilot.llm.provider=claude-cli"));
        assertTrue(List.of(a).contains("--cooppilot.llm.model=claude-haiku-4-5"));
        assertTrue(CliRunner.isCliMode(new String[]{"--input", "t.txt"}));
        assertArrayEquals(new String[]{"--input", "t.txt"},
                CliCommands.withoutCliFlag(new String[]{"--cli", "--input", "t.txt", "--cooppilot.llm.provider=mock"}));
    }
}
