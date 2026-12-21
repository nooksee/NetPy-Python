package org.netbeans.modules.python.debugger.pdb;

import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedReader;
import java.io.PipedWriter;
import java.io.Reader;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.python.debugger.PythonDebugger;
import org.netbeans.spi.debugger.ContextProvider;
import org.openide.windows.InputOutput;
import static org.junit.Assert.*;

public class PdbConsoleTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test(timeout = 18000)
    public void untilWithLineDeliversConsoleInput() throws Exception {
        runToLineThree("until 3");
    }

    @Test(timeout = 18000)
    public void untilAliasWithLineDeliversConsoleInput() throws Exception {
        runToLineThree("unt\t3");
    }

    @Test(timeout = 18000)
    public void nextStillDeliversConsoleInput() throws Exception {
        runToLineThree("next");
    }

    private void runToLineThree(String command) throws Exception {
        try (Session session = real("-c", "break 2", "-c", "continue")) {
            session.awaitStoppedAt(2);
            session.send(command);
            session.answer();
            session.checkAnswerAndFollowingReplies(List.of("where", command, "hello", "where"));
        }
    }

    @Test(timeout = 18000)
    public void enterRepeatsPresetContinueSentThroughConsole() throws Exception {
        try (Session session = real("-c", "break 2", "-c", "break 3", "-c", "commands 1",
                "-c", "silent", "-c", "end")) {
            session.awaitStoppedAt(1);
            int prompts = session.prompts();
            session.send("continue");
            session.await(() -> session.prompts() > prompts && session.client.isSuspended());
            assertEquals(List.of("where", "continue"), session.commands());
            session.send("");
            session.answer();
            session.checkAnswerAndFollowingReplies(List.of("where", "continue", "", "hello", "where"));
        }
    }

    @Test(timeout = 18000)
    public void enterUsesActualStackAndEvaluationHistory() throws Exception {
        try (Session session = real("-c", "break 2", "-c", "continue")) {
            session.awaitStoppedAt(2);
            int prompts = session.prompts();
            session.send("");
            session.await(() -> session.prompts() >= prompts + 2); // repeated where and refresh
            assertFalse(session.received().contains("(Pdb) answer? "));
            assertEquals(List.of("where", "", "where"), session.commands());
            assertEquals("<class 'int'>\n42", session.client.evaluate("7*6").get(3, TimeUnit.SECONDS));
            int afterEvaluation = session.prompts();
            session.send("");
            session.await(() -> session.prompts() == afterEvaluation + 1);
            assertTrue(session.received(), session.received().endsWith("42\n(Pdb) "));
            assertEquals(List.of("where", "", "where", "whatis 7*6 ;; p 7*6", ""),
                    session.commands());
            session.send("next");
            session.answer();
            session.checkAnswerAndFollowingReplies(List.of("where", "", "where",
                    "whatis 7*6 ;; p 7*6", "", "next", "hello", "where"));
        }
    }

    @Test(timeout = 18000)
    public void silentProjectStartupRefreshesOnceBeforeConsoleEnter() throws Exception {
        Files.writeString(folder.getRoot().toPath().resolve(".pdbrc"), """
                break 2
                break 3
                commands 1
                silent
                end
                continue
                """);
        try (Session session = real()) {
            session.await(() -> session.client.isSuspended());
            assertEquals(List.of("where"), session.commands());
            assertEquals(2, session.client.getCallStacks().get(0).getLine());
            assertTrue(session.received().contains("nested.py:2\n"));
            assertTrue(session.received().contains("nested.py:3\n"));
            assertEquals(2, session.prompts()); // silent prompt, then one stack
            assertNoInputPromptAfterEnter(session, 2);
            session.send("continue");
            session.answer();
            session.checkAnswerAndFollowingReplies(List.of("where", "", "where", "continue", "hello", "where"));
        }
    }

    @Test(timeout = 18000)
    public void ordinaryStartupKeepsItsLocationOutputAndFirstEnter() throws Exception {
        try (Session session = real()) {
            session.awaitStoppedAt(1);
            assertEquals(List.of("where"), session.commands());
            assertTrue(session.received(), session.received().startsWith("> ")
                    && session.received().contains("nested.py(1)<module>()\n-> def inner(value):"));
            assertEquals(2, session.prompts());
            assertNoInputPromptAfterEnter(session, 1);
        }
    }

    private void assertNoInputPromptAfterEnter(Session session, int line) throws Exception {
        int prompts = session.prompts();
        session.send("");
        session.await(() -> session.prompts() >= prompts + 2);
        assertEquals(List.of("where", "", "where"), session.commands());
        assertFalse(session.received(), session.received().contains("(Pdb) answer? "));
        session.awaitStoppedAt(line);
    }

    @Test(timeout = 17000)
    public void incompleteStartupPromptTimesOutWithoutSendingWhere() throws Exception {
        try (Session session = start(List.of("-c", """
                import time
                print('(Pd', end='', flush=True)
                time.sleep(30)
                """))) {
            var queued = session.client.evaluate("7*6");
            assertTrue(session.client.finished().get(13, TimeUnit.SECONDS));
            assertTrue(queued.isCompletedExceptionally());
            assertTrue(session.child.waitFor(2, TimeUnit.SECONDS));
            assertEquals(List.of(), session.commands());
        }
    }

    @Test(timeout = 17000)
    public void stoppedCommandHasADeadlineAndDoesNotTakeProgramInput() throws Exception {
        stalled(false);
    }

    @Test(timeout = 17000)
    public void repeatedStoppedCommandHasADeadlineAndDoesNotTakeProgramInput() throws Exception {
        stalled(true);
    }

    private void stalled(boolean repeat) throws Exception {
        try (Session session = start(List.of("-c", """
                import sys,time
                print('(Pdb)', end=' ')
                assert input() == 'where'
                print('(Pdb)', end=' ')
                assert input() == 'p value'
                if sys.argv[1] == 'true':
                    print('42')
                    print('(Pdb)', end=' ')
                    assert input() == ''
                print('withheld', flush=True)
                time.sleep(30)
                """, Boolean.toString(repeat)))) {
            session.await(() -> session.client.isSuspended());
            session.send("p value");
            if (repeat) {
                session.await(() -> session.received().contains("42\n(Pdb) "));
                session.send("");
            }
            session.await(() -> session.received().contains("withheld") || session.client.isFinished()
                    || session.commands().size() >= (repeat ? 2 : 1));
            session.send("hello");
            var queued = session.client.evaluate("7*6");
            assertTrue(session.client.finished().get(13, TimeUnit.SECONDS));
            assertTrue(queued.isCompletedExceptionally());
            assertTrue(session.child.waitFor(2, TimeUnit.SECONDS));
            assertEquals(repeat ? List.of("where", "p value", "") : List.of("where", "p value"),
                    session.commands());
        }
    }

    private Session real(String... options) throws Exception {
        Path dir = folder.getRoot().toPath();
        Files.writeString(dir.resolve("nested.py"), """
                def inner(value):
                    answer = input('answer? ')
                    print(value, answer)
                def outer():
                    inner(42)
                outer()
                """);
        var args = new ArrayList<>(List.of("-m", "pdb"));
        args.addAll(List.of(options));
        args.add("nested.py");
        return start(args);
    }

    private Session start(List<String> args) throws Exception {
        var command = new ArrayList<>(List.of("/usr/bin/python3", "-I", "-B", "-u"));
        command.addAll(args);
        var builder = new ProcessBuilder(command).directory(folder.getRoot()).redirectErrorStream(true);
        builder.environment().clear();
        Path home = Files.createDirectory(folder.getRoot().toPath().resolve("home"));
        builder.environment().putAll(java.util.Map.of("HOME", home.toString(),
                "TMPDIR", folder.getRoot().getAbsolutePath(), "PATH", "/usr/bin:/bin", "LANG", "C.UTF-8"));
        return new Session(builder.start());
    }

    private static <T> T stub(Class<T> type, Reader reader) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> method.getName().equals("getIn") ? reader : null));
    }

    private static final class Session implements AutoCloseable {
        private final Process child;
        private final Wire wire;
        private final PipedReader input = new PipedReader();
        private final PipedWriter user = new PipedWriter(input);
        private final PdbClient client;

        Session(Process child) throws IOException {
            this.child = child;
            wire = new Wire(child);
            client = new PdbClient(wire, stub(InputOutput.class, input),
                    new PythonDebugger(stub(ContextProvider.class, null)));
            client.start();
        }

        void send(String line) throws IOException {
            user.write(line + "\n");
            user.flush();
        }

        void await(BooleanSupplier condition) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            while (!condition.getAsBoolean() && !client.isFinished() && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertTrue("wire=" + commands() + " reply=" + received(), condition.getAsBoolean());
        }

        void awaitStoppedAt(int line) throws InterruptedException {
            await(() -> client.isSuspended() && !client.getCallStacks().isEmpty()
                    && client.getCallStacks().get(0).getLine() == line);
        }

        void answer() throws Exception {
            await(() -> received().contains("(Pdb) answer? "));
            send("hello");
            awaitStoppedAt(3);
        }

        String received() {
            return wire.read.toString();
        }

        int prompts() {
            return received().split("\\(Pdb\\)", -1).length - 1;
        }

        List<String> commands() {
            return wire.written.toString().lines().toList();
        }

        void checkAnswerAndFollowingReplies(List<String> prefix) throws Exception {
            assertEquals("<class 'str'>\n'hello'", client.evaluate("answer").get(3, TimeUnit.SECONDS));
            assertEquals("<class 'int'>\n42", client.evaluate("7*6").get(3, TimeUnit.SECONDS));
            assertEquals(3, client.getCallStacks().get(0).getLine());
            var expected = new ArrayList<>(prefix);
            expected.add("whatis answer ;; p answer");
            expected.add("whatis 7*6 ;; p 7*6");
            assertEquals(expected, commands());
            System.out.println("wire=" + commands() + " reply=" + received().replace("\n", "\\n"));
        }

        @Override
        public void close() throws Exception {
            try {
                user.close();
                client.stop();
                assertTrue(child.waitFor(2, TimeUnit.SECONDS));
                client.finished().get(2, TimeUnit.SECONDS);
            } finally {
                if (child.isAlive()) {
                    child.destroyForcibly();
                    assertTrue(child.waitFor(2, TimeUnit.SECONDS));
                }
            }
        }
    }

    private static final class Wire extends Process {
        private final Process process;
        private final StringBuffer read = new StringBuffer();
        private final StringBuffer written = new StringBuffer();

        Wire(Process process) {
            this.process = process;
        }

        @Override
        public InputStream getInputStream() {
            return new FilterInputStream(process.getInputStream()) {
                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int n = super.read(b, off, len);
                    if (n > 0) read.append(new String(b, off, n, java.nio.charset.StandardCharsets.UTF_8));
                    return n;
                }
            };
        }

        @Override
        public OutputStream getOutputStream() {
            return new FilterOutputStream(process.getOutputStream()) {
                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    written.append(new String(b, off, len, java.nio.charset.StandardCharsets.UTF_8));
                    out.write(b, off, len);
                }
            };
        }

        @Override
        public InputStream getErrorStream() {
            return process.getErrorStream();
        }

        @Override
        public int waitFor() throws InterruptedException {
            return process.waitFor();
        }

        @Override
        public int exitValue() {
            return process.exitValue();
        }

        @Override
        public void destroy() {
            process.destroy();
        }

        @Override
        public Process destroyForcibly() {
            process.destroyForcibly();
            return this;
        }

        @Override
        public CompletableFuture<Process> onExit() {
            return process.onExit();
        }
    }
}
