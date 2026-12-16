package ca.yorku.cooppilot.eval;

import ca.yorku.cooppilot.app.CoopPilotApplication;
import ca.yorku.cooppilot.app.CoopPilotFacade;
import ca.yorku.cooppilot.llm.LLMClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Map;

/**
 * Stage 3 evaluation entry point: {@code java -jar my-agent.jar --eval-session}.
 *
 * <p>KUMA's Python runner starts one JVM per Case and sends one UTF-8 JSON line per Input,
 * {@code {"id", "input", "otlp"}}. For each line this replies with exactly one JSON line on stdout,
 * {@code {"id", "output", "telemetry_export_ok"}}, using the same {@link EvalAssistant} (same conversation,
 * same database) for every Input of the Case. stdout carries only these lines: Spring's logs and every
 * diagnostic go to stderr. EOF ends the Case (exit 0); a failure of the agent itself exits 1.
 *
 * <p>Each Case starts from the same state: a fresh temporary database seeded with the fictional sample
 * resume and vault backup ({@code samples/}), no postings and no applications.
 */
public final class EvalMain {

    public static final String FLAG = "--eval-session";
    private static final ObjectMapper JSON = new ObjectMapper();

    private EvalMain() {}

    public static boolean isEvalMode(String[] args) {
        return Arrays.asList(args).contains(FLAG);
    }

    public static void main(String[] args) {
        // stdout is the protocol channel: keep the real one for JSON, send everything else to stderr.
        PrintStream protocol = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        System.setOut(System.err);
        int code;
        try {
            code = run(new InputStreamReader(System.in, StandardCharsets.UTF_8), protocol, args);
        } catch (Exception e) {
            System.err.println("Evaluation failed: " + e);
            code = 1;
        }
        protocol.flush();
        System.exit(code);
    }

    static int run(Reader input, PrintStream protocol, String[] args) throws IOException {
        Path work = Files.createTempDirectory("cooppilot-eval");
        SpringApplication app = new SpringApplication(CoopPilotApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setBannerMode(Banner.Mode.OFF);
        app.setDefaultProperties(Map.of(
                "logging.level.root", "WARN",
                "cooppilot.agent.time-budget-seconds", "60",
                "cooppilot.eval.max-steps", "8",
                "cooppilot.eval.budget-seconds", "100"));
        String[] springArgs = {
                "--cooppilot.db-file=" + work.resolve("eval.db").toString().replace('\\', '/'),
                "--cooppilot.export-dir=" + work.resolve("exports").toString().replace('\\', '/'),
                "--cooppilot.eval.trace=true"};
        try (ConfigurableApplicationContext ctx = app.run(springArgs)) {
            CoopPilotFacade facade = ctx.getBean(CoopPilotFacade.class);
            LLMClient llm = ctx.getBean(LLMClient.class);
            var env = ctx.getEnvironment();
            System.err.println("CoopPilot eval session: model " + llm.modelName() + ", work dir " + work);
            if ("mock".equals(llm.modelName())) {
                System.err.println("WARNING: the mock LLM is configured; set COOPPILOT_LLM_PROVIDER for real answers.");
            }
            seed(facade);
            EvalAssistant assistant = new EvalAssistant(llm, facade,
                    env.getProperty("cooppilot.eval.max-steps", Integer.class, 8),
                    env.getProperty("cooppilot.eval.budget-seconds", Integer.class, 100) * 1000L,
                    env.getProperty("cooppilot.llm.max-tokens", Integer.class, 2048),
                    Clock.systemUTC());
            return loop(new BufferedReader(input), protocol, assistant);
        }
    }

    /** Reads Inputs until EOF; one JSON reply per Input, same id. */
    static int loop(BufferedReader in, PrintStream out, EvalAssistant assistant) throws IOException {
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) continue;
            JsonNode request = JSON.readTree(line);
            String id = request.path("id").asText();
            String answer;
            boolean exported = false;
            EvalTrace trace = null;
            try {
                trace = EvalTrace.fromSettings(request.path("otlp"));
                Tracing.use(trace.tracer());
            } catch (RuntimeException e) {
                System.err.println("No usable OTLP settings for input " + id + "; answering without a trace.");
            }
            try {
                Span invocation = Tracing.tracer().spanBuilder("invoke_agent CoopPilot").startSpan();
                invocation.setAttribute("gen_ai.operation.name", "invoke_agent");
                invocation.setAttribute("gen_ai.agent.name", "CoopPilot");
                try (Scope ignored = invocation.makeCurrent()) {
                    answer = assistant.answer(request.path("input").asText(""));
                    invocation.setStatus(StatusCode.OK);
                } catch (RuntimeException e) {
                    invocation.recordException(e);
                    invocation.setStatus(StatusCode.ERROR);
                    throw e;
                } finally {
                    invocation.end();
                }
                if (trace != null) {
                    try {
                        trace.requireDelivered();
                        exported = true;
                    } catch (RuntimeException e) {
                        System.err.println("Trace export incomplete for input " + id + "; returning the actual answer.");
                    }
                }
            } finally {
                Tracing.use(null);
                if (trace != null) trace.close();
            }
            ObjectNode reply = JSON.createObjectNode().put("id", id).put("output", answer)
                    .put("telemetry_export_ok", exported);
            out.println(JSON.writeValueAsString(reply));
            if (out.checkError()) throw new IOException("Response pipe closed");
        }
        return 0;
    }

    /** The fixed initial state of every Case: the fictional sample resume and vault (Alex Chen). */
    static void seed(CoopPilotFacade facade) throws IOException {
        facade.importResume(resource("eval-seed/sample-resume.tex"), "CV_General");
        facade.importBackup(resource("eval-seed/sample-backup.json"));
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = EvalMain.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IOException("missing resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
