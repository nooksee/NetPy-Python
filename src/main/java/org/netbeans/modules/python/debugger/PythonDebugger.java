package org.netbeans.modules.python.debugger;

import java.awt.Color;
import java.io.IOException;
import java.util.Arrays;
import java.util.EventListener;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.netbeans.api.debugger.Breakpoint;
import org.netbeans.api.debugger.DebuggerEngine;
import org.netbeans.api.debugger.DebuggerInfo;
import org.openide.util.RequestProcessor;
import org.netbeans.api.debugger.DebuggerManager;
import org.netbeans.api.debugger.Session;
import org.netbeans.api.progress.ProgressHandle;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.actions.PythonRun;
import org.netbeans.modules.python.debugger.breakpoints.PythonBreakpoint;
import org.netbeans.modules.python.debugger.pdb.PdbClient;
import org.netbeans.spi.debugger.ContextProvider;
import org.netbeans.spi.debugger.DebuggerEngineProvider;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.util.Exceptions;
import org.openide.util.NbBundle;
import org.openide.windows.IOColorLines;
import org.openide.windows.IOProvider;
import org.openide.windows.InputOutput;

/**
 * The Python Debugger is mostly inspire from the CPPLiteDebugger & the
 * JavascriptV8 debugger
 *
 * @author albilu
 */
public class PythonDebugger {

    public static final String PYTHON_DEBUGGER_INFO = "PYthonDebuggerInfo";
    public static final String PYTHON_SESSION = "PYthonSession";
    public static final String PYTHON_DEBUGGER_LANGUAGE = "Python";

    private final PythonDebuggerProvider engineProvider;
    private static final RequestProcessor START = new RequestProcessor(PythonDebugger.class);
    private volatile PdbClient pdbClient;
    private volatile boolean stopping;
    private ProgressHandle handle;
    private InputOutput io;

    private final List<StateListener> stateListeners = new CopyOnWriteArrayList<>();
    public volatile Object currentLine;

    public PythonDebugger(ContextProvider contextProvider) {
        // init engineProvider
        engineProvider = (PythonDebuggerProvider) contextProvider
                .lookupFirst(null, DebuggerEngineProvider.class);
    }

    @NbBundle.Messages({"CTL_MultiSession=There is already a session running. Multiple debug sessions"
        + " not supported at the moment",
        "CTL_SessionName=PDB Session"
    })
    public static void startDebugger(Project owner, DataObject dob, boolean singleFile) {
        START.post(() -> launch(owner, dob, singleFile));
    }

    private static void launch(Project owner, DataObject dob, boolean singleFile) {
        try {
            List<String> runArgs = PythonRun.getRunArgs(owner, dob, true);

            if (runArgs == null || runArgs.isEmpty()) {
                return;
            }
            if (PythonUtility.getVersion(runArgs.get(0)).contains("Python 2")) {
                DialogDisplayer.getDefault().notify(
                        new NotifyDescriptor.Message("Python 2 Debugging not supported at the moment",
                                NotifyDescriptor.INFORMATION_MESSAGE));
                return;
            }

            String sessionName = owner != null && !singleFile ? ProjectUtils
                    .getInformation(owner).getDisplayName()
                    : dob.getPrimaryFile().getNameExt();

            DebuggerManager manager = DebuggerManager.getDebuggerManager();

            boolean isRunning = false;
            Session[] sessions = manager.getSessions();
            for (Session session : sessions) {
                if (session.getCurrentLanguage().equals(PYTHON_DEBUGGER_LANGUAGE)) {
                    //already running
                    isRunning = true;
                }

            }
            //TODO Support multi session
            if (isRunning) {
                DialogDisplayer.getDefault().notify(new NotifyDescriptor.Message(
                        Bundle.CTL_MultiSession(), NotifyDescriptor.INFORMATION_MESSAGE));
                return;
            }

            DebuggerInfo info = DebuggerInfo.create(PYTHON_DEBUGGER_INFO,
                    new Object[]{new PythonDebuggerName(sessionName)});
            runArgs.addAll(1, Arrays.asList("-m", "pdb"));
            ProcessBuilder pb = new ProcessBuilder();
            pb.command(runArgs)
                    .directory(owner != null ? FileUtil.toFile(owner.getProjectDirectory())
                            : FileUtil.toFile(dob.getPrimaryFile().getParent()));
            PythonUtility.manageRunEnvs(pb);

            Process process = pb.redirectErrorStream(true).start();
            PythonDebugger debugger = null;
            try {
                DebuggerEngine[] engines = manager.startDebugging(info);
                if (engines.length == 0) {
                    return;
                }
                debugger = engines[0].lookupFirst(null, PythonDebugger.class);
                debugger.attach(process, sessionName);
            } finally {
                if (debugger == null || debugger.getPdbClient() == null) {
                    process.destroyForcibly();
                    if (debugger != null) {
                        debugger.finish(false);
                    }
                }
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    private void attach(Process process, String sessionName) throws IOException {
        String name = String.format("%s (%s)", Bundle.CTL_SessionName(), sessionName);
        handle = ProgressHandle.createHandle(name);
        handle.start();
        handle.suspend("Running");
        io = IOProvider.getDefault().getIO(name, false);
        io.setInputVisible(true);
        io.select();
        IOColorLines.println(io, "[LOG]PythonDebugger: Starting new Debugging Session using PDB...", Color.BLUE);
        IOColorLines.println(io, "[LOG]This is a Lite wrapper around the built in Python debugger", Color.BLUE);
        IOColorLines.println(io, "[LOG]Please do not file bugs about this debugger, which is scheduled to be replaced.", Color.BLUE);

        PdbClient client = new PdbClient(process, io, this);
        client.start();
        for (Breakpoint breakpoint : DebuggerManager.getDebuggerManager().getBreakpoints()) {
            if (breakpoint instanceof PythonBreakpoint point) {
                PythonDebuggerUtils.changeBreakpoint(client, point, "add").thenAccept(added -> {
                    if (!added) {
                        point.setBreakPointValidity(Breakpoint.VALIDITY.INVALID, "Invalid");
                    }
                });
            }
        }
        pdbClient = client;
        client.finished().thenAcceptAsync(this::finish, RequestProcessor.getDefault());
        if (stopping) {
            client.stop();
        }
    }

    void kill() {
        stopping = true;
        PdbClient client = pdbClient;
        if (client != null) {
            client.stop();
        }
    }

    @NbBundle.Messages("MSG_PdbTimeout=Python debugger stopped because it did not respond.")
    private void finish(boolean timeout) {
        currentLine = null;
        PythonDebuggerUtils.unmarkCurrent();
        PythonDebuggerUtils.unmarkStacks();
        if (io != null) {
            io.closeInputOutput();
        }
        if (handle != null) {
            handle.finish();
        }
        engineProvider.getDestructor().killEngine();
        if (timeout) {
            DialogDisplayer.getDefault().notifyLater(new NotifyDescriptor.Message(
                    Bundle.MSG_PdbTimeout(), NotifyDescriptor.WARNING_MESSAGE));
        }
    }

    public PdbClient getPdbClient() {
        return pdbClient;
    }

    public Object getCurrentLine() {
        return currentLine;
    }

    public boolean isFinished() {
        return stopping || (pdbClient != null && pdbClient.isFinished());
    }

    public boolean isSuspended() {
        return pdbClient != null && !isFinished() && pdbClient.isSuspended();
    }

    public List<PythonDebuggerCallStack> getCallStacks() {
        return isSuspended() ? pdbClient.getCallStacks() : List.of();
    }

    public interface StateListener extends EventListener {

        void currentThread();

        void currentFrame();

        void suspended(boolean suspended);

        void finished();

    }

    public void addStateListener(StateListener sl) {
        stateListeners.add(sl);
    }

    public void removeStateListener(StateListener sl) {
        stateListeners.remove(sl);
    }

    public void fireSessionState() {
        for (StateListener sl : stateListeners) {
            sl.suspended(isSuspended());
        }
    }

    public void fireCurrentThread() {
        for (StateListener sl : stateListeners) {
            sl.currentThread();
        }
    }
}
