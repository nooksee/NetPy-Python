package org.netbeans.modules.python.debugger.pdb;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** One serial conversation per child. Only the channel worker consumes replies. */
final class PdbChannel {

    interface Request<T> {
        T execute() throws IOException;
    }

    private static final Pattern LOCATION = Pattern.compile("> .+\\(\\d+\\).*");
    private final ExecutorService commands = Executors.newSingleThreadExecutor(
            r -> daemon(r, "Python debugger commands"));
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            r -> daemon(r, "Python debugger deadline"));
    private final Process process;
    private final BufferedReader reader;
    private final BufferedWriter writer;
    private final long timeout;
    private final Consumer<String> output;
    private final Object input = new Object();
    private final CompletableFuture<Boolean> finished = new CompletableFuture<>();
    private volatile boolean closed;
    private boolean running;
    private boolean skipSpace;
    private boolean repeatRuns;

    PdbChannel(Process process, long timeout, Consumer<String> output) {
        this.process = process;
        this.timeout = timeout;
        this.output = output;
        reader = process.inputReader();
        writer = process.outputWriter();
        process.onExit().thenRun(() -> stop(false));
    }

    private static Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    synchronized <T> CompletableFuture<T> submit(Request<T> request) {
        if (closed) {
            return CompletableFuture.failedFuture(new EOFException());
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        commands.execute(() -> {
            try {
                if (closed) {
                    throw new EOFException();
                }
                result.complete(request.execute());
            } catch (IOException ex) {
                stop(false);
                result.completeExceptionally(ex);
            } catch (RuntimeException ex) {
                result.completeExceptionally(ex);
            }
        });
        return result;
    }

    CompletableFuture<Boolean> finished() {
        return finished;
    }

    boolean isClosed() {
        return closed;
    }

    // Worker only. Track the execution class of the command on the wire,
    // including commands from the IDE. A blank or program input does not
    // replace it. History before our first command is not visible here.
    boolean repeatsRun() {
        return repeatRuns;
    }

    // Never wait for a stream lock on the event thread. Killing the process,
    // not cancelling a Future, releases a worker blocked in a pipe read.
    synchronized void stop(boolean timedOut) {
        if (closed) {
            return;
        }
        closed = true;
        timer.execute(() -> {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        });
        timer.shutdown();
        commands.execute(() -> {
            try (reader; writer) {
                process.getErrorStream().close();
            } catch (IOException ex) {
                // The process may already have closed its end.
            } finally {
                finished.complete(timedOut);
            }
        });
        commands.shutdown();
    }

    private void write(String command) throws IOException {
        writer.write(command);
        writer.newLine();
        writer.flush();
    }

    // input() shares stdin. Only a console line, never a queued debugger
    // command, may be written during execution. It has no reply of its own.
    boolean programInput(String line) throws IOException {
        synchronized (input) {
            if (closed || !running) {
                return false;
            }
            write(line);
            return true;
        }
    }

    private synchronized ScheduledFuture<?> deadline(AtomicBoolean pending) throws IOException {
        if (closed) {
            throw new EOFException();
        }
        return timer.schedule(() -> {
            if (pending.compareAndSet(true, false)) {
                stop(process.isAlive());
            }
        }, timeout, TimeUnit.MILLISECONDS);
    }

    // PDB prints source, current/caller locations and breakpoint reports as
    // whole lines. A marker inside those records is data, even in a path.
    // Outside them, Python repr quotes delimit data (including nested values).
    // Plain output may still end immediately beside a prompt. Unframed output
    // indistinguishable from a real prompt cannot be resolved by waiting.
    private static final class ReplyLine {
        private static final Pattern RECORD = Pattern.compile(
                "(?:-> |> |  |\\*\\*\\* |Breakpoint |(?:Deleted|Enabled|Disabled) breakpoint )");
        private int scanned;
        private char quote;

        boolean boundary(StringBuilder reply, int start, int marker) {
            if (marker == start) {
                return true;
            }
            if (RECORD.matcher(reply).region(start, marker).lookingAt()) {
                return false;
            }
            if (scanned < start) {
                scanned = start;
                quote = 0;
            }
            for (int i = scanned; i < marker; i++) {
                char ch = reply.charAt(i);
                if (quote != 0) {
                    if (ch == '\\') {
                        i++;
                    } else if (ch == quote) {
                        quote = 0;
                    }
                } else if ((ch == '\'' || ch == '"') && (i == start
                        || !Character.isJavaIdentifierPart(reply.charAt(i - 1))
                        || (reply.charAt(i - 1) == 'b' && (i == start + 1
                        || !Character.isJavaIdentifierPart(reply.charAt(i - 2)))))) {
                    quote = ch;
                }
            }
            scanned = marker + 5;
            return quote == 0;
        }
    }

    // Worker only. Null reads the initial prompt. The deadline covers a
    // stopped exchange, not the time spent running user code or in input().
    String exchange(String command, boolean run) throws IOException {
        AtomicBoolean pending = new AtomicBoolean(true);
        ScheduledFuture<?> alarm = deadline(pending);
        try {
            synchronized (input) {
                if (command != null) {
                    write(command);
                }
                running = run;
            }
            if (run) {
                alarm.cancel(false);
                alarm = null;
            }
            StringBuilder reply = new StringBuilder();
            int printed = 0;
            int start = 0;
            ReplyLine lineState = new ReplyLine();
            int blanks = 0;
            for (int ch; (ch = reader.read()) != -1;) {
                if (skipSpace) {
                    // A where reply starts its caller frame with exactly two
                    // blanks. Keep that indent after a bare OR spaced prompt.
                    // Decide only while consuming this reply, never by reading
                    // past the prompt of the previous one.
                    if ("where".equals(command) && ch == ' ' && ++blanks < 3) {
                        continue;
                    }
                    skipSpace = false;
                    if (blanks >= 2) {
                        reply.append("  ");
                    }
                    if (ch == ' ') {
                        continue;
                    }
                }
                reply.append((char) ch);
                int n = reply.length();
                if (ch == ')' && n >= 5 && reply.substring(n - 5).equals("(Pdb)")
                        && lineState.boundary(reply, start, n - 5)) {
                    if (command != null && !command.isBlank()) {
                        repeatRuns = run;
                    }
                    // Accept a bare prompt. Consume its optional blank only
                    // when the next read is due, never read ahead here.
                    skipSpace = true;
                    output.accept(reply.substring(printed));
                    return reply.substring(0, n - 5);
                }
                if (ch == '\n' || !reader.ready()) {
                    if (alarm == null) {
                        String line = reply.substring(start).stripTrailing();
                        if (LOCATION.matcher(line).matches() || line.startsWith("-> ")
                                || line.matches("\\(P(?:d(?:b)?)?")) {
                            synchronized (input) {
                                running = false;
                            }
                            alarm = deadline(pending);
                        }
                    }
                    if (ch == '\n') {
                        start = n;
                    }
                    if (run) {
                        output.accept(reply.substring(printed));
                        printed = n;
                    }
                }
            }
            if (reply.length() > printed) {
                output.accept(reply.substring(printed));
            }
            throw new EOFException();
        } finally {
            pending.set(false);
            if (alarm != null) {
                alarm.cancel(false);
            }
            synchronized (input) {
                running = false;
            }
        }
    }
}
