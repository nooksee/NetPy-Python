package org.netbeans.modules.python.actions;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Logger;
import org.apache.commons.io.FilenameUtils;
import org.netbeans.api.extexecution.ExecutionService;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectUtils;
import org.netbeans.api.project.SourceGroup;
import org.netbeans.modules.python.PythonOutputLine;
import org.netbeans.modules.python.PythonUtility;
import org.openide.LifecycleManager;
import org.openide.awt.StatusDisplayer;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;
import org.openide.loaders.DataObjectNotFoundException;
import org.openide.util.Exceptions;
import org.openide.util.RequestProcessor;

/**
 *
 * @author albilu
 */
public class PythonGenerateTest {

    public static final Logger LOG = Logger.getLogger(PythonGenerateTest.class.getName());
    private static final RequestProcessor CHECKS = new RequestProcessor("Pynguin availability", 2);
    private static final long FRESH = TimeUnit.SECONDS.toNanos(15);
    private static final Map<Project, Availability> AVAILABILITY = new WeakHashMap<>();

    private record Availability(long time, CompletableFuture<Boolean> result) {
    }

    private static synchronized CompletableFuture<Boolean> availability(Project project) {
        Availability old = AVAILABILITY.get(project);
        long now = System.nanoTime();
        if (old != null && (!old.result().isDone() || now - old.time() < FRESH)) {
            return old.result();
        }
        CompletableFuture<Boolean> result = CompletableFuture.supplyAsync(
                () -> Bundle.CTL_PynguinInstalled().equals(pynguinStatus(project)), CHECKS)
                .exceptionally(error -> false);
        AVAILABILITY.put(project, new Availability(now, result));
        return result;
    }

    public static void checkPynguin(Project project, Consumer<Boolean> callback) {
        availability(project).handle((available, error) -> {
            callback.accept(error == null && Boolean.TRUE.equals(available));
            return null;
        });
    }

    /** The Create Tests chooser asks on the event thread. An unknown check is not availability. */
    public static boolean isPynguinAvailable(Project project) {
        return availability(project).getNow(false);
    }

    public static void runAction(DataObject context) {
        FileObject primaryFile = context.getPrimaryFile();
        FileObject primaryFileParent = primaryFile.getParent();

        ProcessBuilder pb = new ProcessBuilder();
        pb.directory(FileUtil.toFile(primaryFileParent));

        PythonUtility.manageRunEnvs(pb);

        String[] params = {};
        List<String> argList = new ArrayList<>();
        try {
            Project owner = FileOwnerQuery.getOwner(primaryFile);
            if (owner != null) {
                String status = pynguinStatus(owner);
                if (!status.equals(Bundle.CTL_PynguinInstalled())) {
                    org.openide.DialogDisplayer.getDefault().notify(new org.openide.NotifyDescriptor.Message(
                            status, org.openide.NotifyDescriptor.INFORMATION_MESSAGE));
                    return;
                }
                Properties prop = PythonUtility.getProperties(owner, false);
                if (!prop.getProperty("nbproject.test.generator.params", "")
                        .isEmpty()) {
                    params = prop.getProperty("nbproject.test.generator.params", "")
                            .split(" ");
                }

                SourceGroup[] testSourceGroups = ProjectUtils.getSources(owner).getSourceGroups("testsources");
                if (testSourceGroups.length == 0) {
                    return;
                }
                String testClassName = FilenameUtils
                        .removeExtension(FileUtil
                                .getRelativePath(owner.getProjectDirectory(), primaryFile)) + "Test.py";
                Path generatedTestFile = Paths.get(testSourceGroups[0].getRootFolder().getPath())
                        .resolve(testClassName);
                String outputPath = prop.getProperty("nbproject.test.generator.dir", testSourceGroups.length > 0
                        ? generatedTestFile.getParent().toFile().toPath().toString()
                        : Paths.get(primaryFileParent.getPath()).toString());

                argList.addAll(Arrays.asList(PythonUtility
                        .getProjectPythonExe(context
                                .getPrimaryFile()),
                        "-m",
                        "pynguin",
                        "--project-path",
                        Paths.get(primaryFileParent.getPath()).toString(),
                        "--module-name",
                        primaryFile.getName(),
                        "--output-path",
                        outputPath,
                        "-v"
                ));
                argList.addAll(Arrays.asList(params));
                pb.command(argList);

                LOG.info(() -> Arrays.toString(argList.toArray()));
                ExecutionService service = ExecutionService.newService(() -> pb.start(),
                        PythonUtility.getExecutorDescriptor(
                                new PythonOutputLine(), () -> {
                                    StatusDisplayer.getDefault()
                                            .setStatusText("Pynguin Generation");
                                    LifecycleManager.getDefault().saveAll();
                                }, () -> {
                                    File generated = generatedTestFile.getParent().resolve("test_" + primaryFile.getNameExt()).toFile();
                                    if (generated != null) {
                                        generated.renameTo(generatedTestFile.toFile());
                                        try {
                                            DataObject.find(FileUtil.toFileObject(generatedTestFile.toFile())).getLookup().lookup(EditorCookie.class)
                                                    .open();
                                        } catch (DataObjectNotFoundException ex) {
                                            Exceptions.printStackTrace(ex);
                                        }

                                    }
                                },
                                true, true
                        ),
                        String.format("%s%s%s", "Generating (", generatedTestFile.toFile().getName(), ")"));

                service.run();
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    @org.openide.util.NbBundle.Messages({
        "CTL_PynguinInstalled=Pynguin is installed in the selected project interpreter.",
        "CTL_PynguinMissing=Pynguin is not installed in the selected project interpreter.",
        "CTL_PynguinUnknown=Pynguin availability could not be checked in the selected project interpreter."
    })
    public static String pynguinStatus(Project project) {
        try {
            return pynguinInstalled(PythonUtility.getProjectPythonExe(project.getProjectDirectory()))
                    ? Bundle.CTL_PynguinInstalled()
                    : Bundle.CTL_PynguinMissing();
        } catch (IOException ex) {
            return Bundle.CTL_PynguinUnknown();
        }
    }

    static boolean pynguinInstalled(String python) throws IOException {
        Process process = new ProcessBuilder(python, "-I", "-c",
                "import importlib.util, sys; sys.exit(0 if importlib.util.find_spec('pynguin') else 1)")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Pynguin availability check timed out");
            }
            if (process.exitValue() > 1) { throw new IOException("Pynguin availability check failed"); }
            return process.exitValue() == 0;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException(ex);
        }
    }
}
