package ca.yorku.cooppilot.ui.cli;

import ca.yorku.cooppilot.app.CoopPilotFacade;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Runs the picocli CLI when the app is started with --cli (the web server is not started then). */
@Component
public class CliRunner implements CommandLineRunner, ExitCodeGenerator {

    private final CoopPilotFacade facade;
    private int exitCode;

    public CliRunner(CoopPilotFacade facade) {
        this.facade = facade;
    }

    /** --cli, or --input / -i (running a task file implies the CLI). */
    public static boolean isCliMode(String[] args) {
        return Arrays.stream(args).anyMatch(a -> a.equals("--cli") || a.equals("-i") || a.equals("--input")
                || a.startsWith("--input="));
    }

    private static final Map<String, String> STARTUP = Map.of(
            "--llm", "cooppilot.llm.provider", "--model", "cooppilot.llm.model", "--db", "cooppilot.db-file");

    /**
     * Spring arguments for a CLI run: --llm, --model and --db (as "--llm X" or "--llm=X") also become
     * cooppilot.* properties, so they pick the LLM client and the database before any bean is created.
     */
    public static String[] springArgs(String[] args) {
        List<String> out = new ArrayList<>(Arrays.asList(args));
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            for (var e : STARTUP.entrySet()) {
                if (a.equals(e.getKey()) && i + 1 < args.length) out.add("--" + e.getValue() + "=" + args[i + 1]);
                else if (a.startsWith(e.getKey() + "=")) out.add("--" + e.getValue() + "=" + a.substring(e.getKey().length() + 1));
            }
        }
        return out.toArray(String[]::new);
    }

    @Override
    public void run(String... args) {
        if (!isCliMode(args)) return;
        PrintWriter out = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        exitCode = new CliCommands(facade, in).commandLine(out).execute(CliCommands.withoutCliFlag(args));
        out.flush();
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
