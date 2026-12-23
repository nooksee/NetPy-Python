package org.netbeans.modules.python.testrunner;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.netbeans.api.extexecution.print.ConvertedLine;
import org.netbeans.api.extexecution.print.LineConvertor;
import org.netbeans.api.extexecution.print.LineConvertors;
import org.netbeans.modules.gsf.testrunner.api.Status;
import org.netbeans.modules.gsf.testrunner.api.TestSession;
import org.netbeans.modules.gsf.testrunner.api.TestSuite;
import org.netbeans.modules.gsf.testrunner.api.Trouble;
import org.netbeans.modules.gsf.testrunner.ui.api.Manager;
import org.netbeans.modules.python.PythonUtility;
import org.openide.util.NbBundle;

/** A reader belongs to one process, one token and one Test Results session. */
@NbBundle.Messages({
    "PytestCaptureOff=pytest capture is disabled; test output is in the Output window only.",
    "PytestVersion=nb_pytest_runner.py: unsupported pytest results protocol version {0}.",
    "PytestMalformed=pytest results: {0} marked record(s) could not be read.",
    "PytestCounts=pytest results are incomplete: end counts {0} do not match received counts {1}.",
    "PytestEmpty=pytest: no tests were collected.",
    "PytestEarly=pytest run ended early (exit {0}).",
    "PytestUnfinished=Test did not finish.",
    "PytestExit=pytest exit {0}",
    "PytestRun=pytest run",
    "PytestProtocol=pytest results protocol"
})
final class PythonPytestResults {

    private static final Gson GSON = new Gson();
    private static final Set<String> COUNT_KEYS = Set.of("passed", "failed", "skipped", "error", "collect_error");
    private final String marker;
    private final TestSession session;
    private final Manager manager;
    private final Consumer<String> diagnostic;
    private final Map<String, String> pending = new LinkedHashMap<>();
    private final Map<String, Integer> received = new TreeMap<>();
    private final Deque<String> tail = new ArrayDeque<>();
    private TestSuite suite;
    private long duration;
    private int malformed;
    private boolean started;
    private boolean finished;
    private Integer end;
    private Map<String, Integer> declared;
    private String unsupported;

    PythonPytestResults(String token, TestSession session, Manager manager, Consumer<String> diagnostic) {
        this.marker = "%PYTEST-" + token + "% ";
        this.session = session;
        this.manager = manager;
        this.diagnostic = diagnostic;
    }

    LineConvertor lineConvertor() {
        return LineConvertors.proxy(this::convert, PythonUtility.FILE_CONVERTOR, PythonUtility.HTTP_CONVERTOR);
    }

    synchronized List<ConvertedLine> convert(String line) {
        diagnostic.accept(line);
        if (!line.startsWith(marker)) {
            if (!line.isBlank()) {
                if (tail.size() == 40) {
                    tail.removeFirst();
                }
                tail.addLast(line.length() > 4096 ? line.substring(0, 4096) : line);
            }
            return null;
        }
        if (unsupported != null) {
            return Collections.singletonList(ConvertedLine.forText(line, null));
        }
        try (JsonReader input = new JsonReader(new StringReader(line.substring(marker.length())))) {
            JsonObject record = GSON.getAdapter(JsonElement.class).read(input).getAsJsonObject();
            if (input.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException("trailing JSON");
            }
            accept(record);
            // A valid record belongs to Test Results, not the Output window.
            return Collections.emptyList();
        } catch (IOException | RuntimeException ex) {
            malformed++;
            return Collections.singletonList(ConvertedLine.forText(line, null));
        }
    }

    private void accept(JsonObject event) {
        String type = text(event, "type");
        if (end != null || finished || (!started && !"start".equals(type))) {
            throw new IllegalArgumentException("record out of order");
        }
        switch (type) {
            case "start":
                if (started) {
                    throw new IllegalArgumentException("duplicate start");
                }
                int version = integer(event, "version");
                if (version != 1) {
                    unsupported = Bundle.PytestVersion(version);
                    manager.displayOutput(session, unsupported, true);
                    return;
                }
                text(event, "pytest");
                text(event, "interpreter");
                JsonPrimitive capture = event.getAsJsonPrimitive("capture");
                if (!capture.isBoolean()) {
                    throw new IllegalArgumentException("invalid capture field");
                }
                started = true;
                if (!capture.getAsBoolean()) {
                    manager.displayOutput(session, Bundle.PytestCaptureOff(), false);
                }
                break;
            case "begin":
                String id = text(event, "nodeid");
                String at = location(event);
                if (pending.putIfAbsent(id, at) != null) {
                    throw new IllegalArgumentException("duplicate begin");
                }
                break;
            case "result":
                result(event);
                break;
            case "collect_error":
                text(event, "nodeid");
                String file = text(event, "file");
                String issue = text(event, "message");
                at = location(event.getAsJsonObject("location"));
                add(file, Path.of(file).getFileName().toString(), Path.of(file).getFileName().toString(),
                        null, at, Status.ERROR, 0, issue, List.of(issue, at), "");
                received.merge("collect_error", 1, Integer::sum);
                break;
            case "end":
                int code = integer(event, "exit");
                JsonObject counts = event.getAsJsonObject("counts");
                Map<String, Integer> parsed = new TreeMap<>();
                for (String key : counts.keySet()) {
                    int count = integer(counts, key);
                    if (!COUNT_KEYS.contains(key) || count < 0) {
                        throw new IllegalArgumentException("invalid result count");
                    }
                    if (count > 0) {
                        parsed.put(key, count);
                    }
                }
                declared = parsed;
                end = code;
                if (pending.isEmpty()) {
                    finishSuite();
                }
                break;
            default:
                throw new IllegalArgumentException("unknown marked record");
        }
    }

    private void result(JsonObject event) {
        String id = text(event, "nodeid");
        if (!pending.containsKey(id)) {
            throw new IllegalArgumentException("no begin for result");
        }
        String file = text(event, "file");
        String at = location(event);
        String name = text(event, "name");
        String className = event.get("class").isJsonNull() ? null : text(event, "class");
        String message = text(event, "message");
        String output = text(event, "output");
        JsonPrimitive seconds = event.getAsJsonPrimitive("duration");
        if (!seconds.isNumber() || !Double.isFinite(seconds.getAsDouble()) || seconds.getAsDouble() < 0) {
            throw new IllegalArgumentException("invalid duration");
        }
        String outcome = text(event, "outcome");
        Status status = switch (outcome) {
            case "passed" -> Status.PASSED;
            case "failed" -> Status.FAILED;
            case "skipped" -> Status.SKIPPED;
            case "error" -> Status.ERROR;
            default -> throw new IllegalArgumentException("invalid outcome");
        };
        List<String> stack = new ArrayList<>();
        for (JsonElement raw : event.getAsJsonArray("failures")) {
            JsonObject failure = raw.getAsJsonObject();
            stack.add("--- " + text(failure, "phase") + " ---");
            Collections.addAll(stack, text(failure, "message").split("\\R", -1));
            for (JsonElement entry : failure.getAsJsonArray("frames")) {
                var frame = entry.getAsJsonObject();
                stack.add(text(frame, "function") + " (" + location(frame) + ")");
            }
        }
        add(file, id, name, className, at, status, Math.round(seconds.getAsDouble() * 1000),
                stack.isEmpty() ? message : "", stack, output);
        pending.remove(id);
        received.merge(outcome, 1, Integer::sum);
    }

    private void add(String file, String id, String display, String className, String at, Status status,
            long millis, String message, List<String> stack, String output) {
        if (suite == null || !suite.getName().equals(file)) {
            finishSuite();
            suite = new TestSuite(file);
            session.addSuite(suite);
            manager.displaySuiteRunning(session, suite);
        }
        PythonTestCase test = new PythonTestCase(id, display, "", session);
        test.setClassName(className);
        test.setLocation(at);
        test.setStatus(status);
        test.setTimeMillis(millis);
        if (!message.isEmpty()) {
            test.addOutputLines(List.of(message.split("\\R", -1)));
        }
        if (!output.isEmpty()) {
            test.addOutputLines(List.of(output.split("\\R", -1)));
        }
        if (status == Status.FAILED || status == Status.ERROR) {
            Trouble trouble = new Trouble(status == Status.ERROR);
            trouble.setStackTrace(stack.isEmpty() ? message.split("\\R", -1) : stack.toArray(String[]::new));
            test.setTrouble(trouble);
        }
        suite.addTestcase(test);
        duration += millis;
    }

    private void finishSuite() {
        if (suite != null) {
            manager.displayReport(session, session.getReport(duration), true);
            session.finishSuite(suite);
            suite = null;
            duration = 0;
        }
    }

    synchronized void finish(Integer processExit) {
        if (finished) {
            return;
        }
        finished = true;
        String code = String.valueOf(processExit == null ? "unknown" : processExit);
        if (unsupported != null) {
            error(Bundle.PytestProtocol(), unsupported);
        } else {
            pending.forEach((id, at) -> add(at.substring(0, at.lastIndexOf("##")), id, id, null, at,
                    Status.ERROR, 0, Bundle.PytestUnfinished(), List.of(), ""));
            if (end == null || !end.equals(processExit)) {
                error(Bundle.PytestRun(), Bundle.PytestEarly(code) + "\n" + String.join("\n", tail));
            } else if (end != 0 && end != 1 && end != 5) {
                error(Bundle.PytestExit(end), String.join("\n", tail));
            } else if (!pending.isEmpty()) {
                error(Bundle.PytestRun(), Bundle.PytestEarly(code) + "\n" + String.join("\n", tail));
            } else if (end == 5 && received.isEmpty() && declared.isEmpty()) {
                manager.emptyTestRun(session);
                manager.displayOutput(session, Bundle.PytestEmpty(), false);
            }
            if (end != null && !declared.equals(received)) {
                error(Bundle.PytestProtocol(), Bundle.PytestCounts(declared, received));
            }
        }
        if (malformed != 0) {
            error(Bundle.PytestProtocol(), Bundle.PytestMalformed(malformed));
        }
        finishSuite();
        manager.sessionFinished(session);
    }

    private void error(String title, String message) {
        manager.displayOutput(session, message, true);
        add(Bundle.PytestRun(), title, title, null, null, Status.ERROR, 0, message, List.of(), "");
    }

    private static String text(JsonObject fields, String name) {
        JsonPrimitive value = fields.getAsJsonPrimitive(name);
        if (!value.isString()) {
            throw new IllegalArgumentException(name);
        }
        return value.getAsString();
    }

    private static int integer(JsonObject fields, String name) {
        JsonPrimitive value = fields.getAsJsonPrimitive(name);
        if (!value.isNumber()) {
            throw new IllegalArgumentException(name);
        }
        return Integer.parseInt(value.getAsString());
    }

    private static String location(JsonObject fields) {
        String file = text(fields, "file");
        int line = integer(fields, "line");
        if (line < 1 || !Path.of(file).isAbsolute()) {
            throw new IllegalArgumentException("invalid test location");
        }
        return file + "##" + line;
    }
}
