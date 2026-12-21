package org.netbeans.modules.python.debugger.pdb;

import java.awt.Color;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.netbeans.modules.python.debugger.PythonDebugger;
import org.netbeans.modules.python.debugger.PythonDebuggerCallStack;
import org.netbeans.modules.python.debugger.PythonDebuggerUtils;
import org.netbeans.modules.python.debugger.models.PythonDebuggerBreakpointsListener;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.text.Annotatable;
import org.openide.text.Line;
import org.openide.util.Exceptions;
import org.openide.util.RequestProcessor;
import org.openide.windows.IOColorPrint;
import org.netbeans.modules.python.debugger.breakpoints.PythonBreakpoint;
import org.openide.util.Utilities;
import java.util.concurrent.CompletableFuture;
import java.util.Collections;
import org.openide.windows.InputOutput;

/**
 *
 * @author albilu
 */
public class PdbClient {

    Pattern CALL_STACK = Pattern.compile("^(\\s+|>\\s)(.+\\.py)\\((\\d+)\\)(.*)\\(", Pattern.MULTILINE);
    Pattern CURRENT_PATTERN = Pattern.compile(".*>\\s+(.+\\.py)\\((\\d+)\\)");
    Pattern BREAKPOINT_PATTERN = Pattern.compile(".*(Breakpoint|Disabled breakpoint|Enabled breakpoint|Deleted breakpoint)\\s+(\\d+)\\s+at\\s+(.+\\.py):(\\d+)");

    private static final long REPLY_MILLIS = 10000;
    private final PdbChannel channel;
    private final InputOutput io;
    private final PythonDebugger debugger;
    private volatile List<PythonDebuggerCallStack> stacks = List.of();
    private volatile boolean isStopped;

    public PdbClient(Process process, InputOutput io, PythonDebugger debugger) {
        this.debugger = debugger;
        this.io = io;
        channel = new PdbChannel(process, REPLY_MILLIS, this::print);
    }

    private void print(String text) {
        try {
            boolean error = StringUtils.containsAnyIgnoreCase(text, "***", "error", "Traceback");
            IOColorPrint.print(io, text, error ? Color.RED : Color.BLACK);
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    public void start() {
        channel.submit(() -> {
            String response = channel.exchange(null, false);
            if (!CURRENT_PATTERN.matcher(response).find()) {
                // A silent startup stop can inherit an unseen PDB command.
                // Set a known stopped repeat before accepting console commands.
                stacks = whereResponse(channel.exchange("where", false));
            }
            processResponse(response);
            return null;
        });
        RequestProcessor.getDefault().post(this::handleIoInput);
    }

    public CompletableFuture<Boolean> finished() {
        return channel.finished();
    }

    public void stop() {
        channel.stop(false);
    }

    public CompletableFuture<Void> resume(String command) {
        return channel.submit(() -> {
            resumeOnWorker(command);
            return null;
        });
    }

    private void resumeOnWorker(String command) throws IOException {
        isStopped = false;
        stacks = List.of();
        PythonDebuggerUtils.unmarkCurrent();
        PythonDebuggerUtils.unmarkStacks();
        debugger.currentLine = null;
        debugger.fireSessionState();
        debugger.fireCurrentThread();
        processResponse(channel.exchange(command, true));
    }

    public CompletableFuture<Boolean> breakpoint(PythonBreakpoint point, String action, String command) {
        return channel.submit(() -> apply(point, action, command));
    }

    public CompletableFuture<Boolean> replace(PythonBreakpoint oldPoint, String clear,
            PythonBreakpoint replacement, String add) {
        return channel.submit(() -> {
            if (clear != null && !apply(oldPoint, "remove", clear)) {
                return false;
            }
            org.netbeans.api.debugger.DebuggerManager.getDebuggerManager().removeBreakpoint(oldPoint);
            return replacement != null && apply(replacement, "add", add);
        });
    }

    private boolean apply(PythonBreakpoint point, String action, String command) throws IOException {
        // A pending initial add may assign the id before this request.
        String request = command != null ? command : action + " " + point.getID();
        String response = channel.exchange(request, false);
        if ("remove".equals(action) && Utilities.isWindows() && response.isBlank()) {
            return true;
        }
        MatchResult match = BREAKPOINT_PATTERN.matcher(response).results()
                .reduce((first, second) -> second).orElse(null);
        if (match == null) {
            return false;
        }
        point.setID(NumberUtils.toInt(match.group(2)));
        if ("add".equals(action) && !point.isEnabled()) {
            return BREAKPOINT_PATTERN.matcher(channel.exchange("disable " + point.getID(), false)).find();
        }
        return true;
    }

    public CompletableFuture<String> evaluate(String expression) {
        return channel.submit(() -> isStopped
                ? channel.exchange("whatis " + expression + " ;; p " + expression, false).trim() : "");
    }

    private void processResponse(String response) throws IOException {
        MatchResult current = CURRENT_PATTERN.matcher(response).results()
                .reduce((first, second) -> second).orElse(null);
        if (current != null) {
            // Refresh as part of this stop, before any queued resume. A
            // model read (including an EDT read) only sees the snapshot.
            stacks = whereResponse(channel.exchange("where", false));
            if (isFinished()) {
                return;
            }
            Line line = getLine(current.group(1), NumberUtils.toInt(current.group(2)) - 1);
            if (line != null) {
                PythonDebuggerUtils.markCurrent(new Annotatable[]{line});
            }
            PythonDebuggerUtils.markStacks(stacks);
            PythonDebuggerBreakpointsListener.firePropertiesChange();
        }
        isStopped = true;
        debugger.fireSessionState();
        debugger.fireCurrentThread();
    }

    public List<PythonDebuggerCallStack> getCallStacks() {
        return stacks;
    }

    public List<PythonDebuggerCallStack> whereResponse(String response) {

        List<PythonDebuggerCallStack> stacks = new ArrayList();
        CALL_STACK.matcher(response).results()
                .forEach((t) -> {
                    String filePath = t.group(2);
                    int lineNumber = NumberUtils.toInt(t.group(3));
                    String method = t.group(4);
                    stacks.add(new PythonDebuggerCallStack(filePath, lineNumber, method));
                });

        Collections.reverse(stacks);
        if (!stacks.isEmpty()) {
            stacks.get(0).makeCurrent();
        }
        return List.copyOf(stacks);

    }

    private Line getLine(String filePath, int lineNumber) {
        FileObject fobj = FileUtil.toFileObject(Paths.get(filePath).toFile());
        if (fobj == null || lineNumber < 0) {
            return null;
        }
        DataObject dobj = null;
        try {
            dobj = DataObject.find(fobj);
        } catch (DataObjectNotFoundException ex) {
        }
        if (dobj != null) {
            LineCookie lc = (LineCookie) dobj.getLookup().lookup(LineCookie.class);
            if (lc == null) {
                /* cannot do it */ return null;
            }
            try {
                return lc.getLineSet().getOriginal(lineNumber);
            } catch (IndexOutOfBoundsException ex) {
                return null;
            }
        }
        return null;
    }

    public boolean isFinished() {
        return channel.isClosed();
    }

    public boolean isSuspended() {
        return isStopped;
    }

    private boolean resumesFromConsole(String command) {
        String trimmed = command.strip();
        if (trimmed.isEmpty()) {
            // Send the blank unchanged. PDB performs the repeat, which may
            // be an IDE stack refresh, not the last thing the user typed.
            return channel.repeatsRun();
        }
        if (trimmed.contains(";;")) {
            return false;
        }
        String[] parts = trimmed.split("\\s+", 2);
        return switch (parts[0]) {
            case "c", "cont", "continue", "s", "step", "n", "next", "r", "return" -> parts.length == 1;
            case "unt", "until" -> parts.length == 1 || parts[1].matches("[+-]?\\d+(?:_\\d+)*");
            case "run", "restart" -> true;
            // jump changes the current location without executing code.
            default -> false;
        };
    }

    private void handleIoInput() {
        try (BufferedReader console = new BufferedReader(io.getIn())) {
            for (String line; !isFinished() && (line = console.readLine()) != null;) {
                if (!channel.programInput(line)) {
                    String command = line;
                    channel.submit(() -> {
                        if (resumesFromConsole(command)) {
                            resumeOnWorker(command);
                        } else {
                            String response = channel.exchange(command, false);
                            if (CURRENT_PATTERN.matcher(response).find()) {
                                processResponse(response);
                            }
                        }
                        return null;
                    });
                }
            }
        } catch (IOException ex) {
            if (!isFinished()) {
                Exceptions.printStackTrace(ex);
            }
        }
    }
}
