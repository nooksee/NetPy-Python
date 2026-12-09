package org.netbeans.modules.python.project;

import java.beans.PropertyChangeListener;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import org.apache.commons.lang3.StringUtils;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.projectproperties.PythonCustomizerProvider;
import org.netbeans.spi.project.ui.ProjectProblemResolver;
import org.netbeans.spi.project.ui.ProjectProblemsProvider;
import org.netbeans.spi.project.ui.support.ProjectProblemsProviderSupport;
import org.openide.util.Exceptions;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

/**
 *
 * @author albilu
 */
public class PythonProjectProblemProvider implements ProjectProblemsProvider {

    private final Project project;
    private final ProjectProblemsProviderSupport problemsProviderSupport;
    private final ProblemOperations operations;
    private final ProjectProblemResolver serverResolver = new LSPServerProblemResolverImpl();
    private final ProjectProblemResolver packagesResolver = new VENVProblemResolverImpl();
    private final ProjectProblemResolver selectionResolver = new VENVSelectionProblemResolverImpl();

    public PythonProjectProblemProvider(Project project) {
        this(project, new ProblemOperations() {
            @Override
            public boolean serverInstalled() throws IOException {
                return PythonUtility.isServerVersionLine(PythonUtility.getServerVersion());
            }

            @Override
            public String projectPython() throws IOException {
                return PythonUtility.getProjectPythonExe(project.getProjectDirectory());
            }

            @Override
            public boolean testPackagesMissing(String python) throws IOException {
                return !StringUtils.containsAny(PythonUtility.getPipList(python), PythonUtility.VENV_DEPS);
            }

            @Override
            public boolean hasTests() throws IOException {
                String configured = PythonUtility.getProperties(project, false).getProperty("nbproject.test.dir", "");
                FileObject folder = configured.isBlank() ? project.getProjectDirectory().getFileObject("tests")
                        : new java.io.File(configured).isAbsolute()
                                ? FileUtil.toFileObject(FileUtil.normalizeFile(new java.io.File(configured)))
                                : project.getProjectDirectory().getFileObject(configured);
                return hasPythonTests(folder);
            }

            @Override public boolean customizerNotifiesProblems() { return true; }

            @Override
            public void installServer(ClassLoader loader) {
                PythonUtility.installLsp(loader);
            }

            @Override
            public void installPackages() {
                PythonUtility.venvPackageInstaller(project.getProjectDirectory());
            }

            @Override
            public void showCustomizer() {
                project.getLookup().lookup(PythonCustomizerProvider.class).showCustomizer();
            }
        });
    }

    /** Keep each project's checks and repair actions with its own notification support. */
    PythonProjectProblemProvider(Project project, ProblemOperations operations) {
        assert project != null;
        this.project = project;
        this.problemsProviderSupport = new ProjectProblemsProviderSupport(project);
        this.operations = operations;

    }

    interface ProblemOperations {
        boolean serverInstalled() throws IOException;
        String projectPython() throws IOException;
        boolean testPackagesMissing(String python) throws IOException;
        void installServer(ClassLoader loader);
        void installPackages();
        void showCustomizer();
        default boolean hasTests() throws IOException { return true; }
        default boolean customizerNotifiesProblems() { return false; }
    }

    public void fireProblemsChange() {
        problemsProviderSupport.fireProblemsChange();
    }

    /** The server is shared, but each open project keeps its own cached problems. */
    private void fireServerProblemsChange() {
        for (Project openProject : OpenProjects.getDefault().getOpenProjects()) {
            PythonProjectProblemProvider provider = openProject.getLookup().lookup(PythonProjectProblemProvider.class);
            if (provider != null && provider != this) {
                provider.fireProblemsChange();
            }
        }
        fireProblemsChange();
    }

    @Override
    public void addPropertyChangeListener(PropertyChangeListener listener) {
        problemsProviderSupport.addPropertyChangeListener(listener);
    }

    @Override
    public void removePropertyChangeListener(PropertyChangeListener listener) {
        problemsProviderSupport.removePropertyChangeListener(listener);
    }

    @Override
    public Collection<? extends ProjectProblem> getProblems() {
        return problemsProviderSupport.getProblems(new ProjectProblemsProviderSupport.ProblemsCollector() {
            Collection<ProjectProblemsProvider.ProjectProblem> currentProblems = new ArrayList<>(3);

            @Override
            public Collection<? extends ProjectProblem> collectProblems() {
                isLspServerInstalled(currentProblems);
                selectVenv(currentProblems);
                isVenvDependenciesInstalled(currentProblems);
                return currentProblems;

            }

        });

    }

    @NbBundle.Messages({
        "CTL_ServerNotInstalled=LSP Server not installed",
        "CTL_Server=LSP Server"
    })
    private void isLspServerInstalled(Collection<ProjectProblem> currentProblems) {
        try {
            if (!operations.serverInstalled()) {
                currentProblems.add(ProjectProblem.createError(Bundle.CTL_Server(),
                        Bundle.CTL_ServerNotInstalled(),
                        serverResolver));
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    @NbBundle.Messages({
        "CTL_VenvSelection=Recommended to select the Virtual Environment for this Project",
        "CTL_Venv=Virtual Environment not selected"
    })
    private void selectVenv(Collection<ProjectProblem> currentProblems) {
        try {
            String projectPythonExe = operations.projectPython();
            if ((project.getProjectDirectory().getFileObject(".venv") != null
                    || project.getProjectDirectory().getFileObject("venv") != null)
                    && !projectPythonExe.contains(".venv")) {
                currentProblems.add(ProjectProblem.createWarning(Bundle.CTL_Venv(), Bundle.CTL_VenvSelection(),
                        selectionResolver));
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    @NbBundle.Messages({
        "CTL_VenvMissingDeps=Test packages missing",
        "CTL_VenvTestPackages=Install pytest and build in this virtual environment."
    })
    private void isVenvDependenciesInstalled(Collection<ProjectProblem> currentProblems) {
        try {
            if (!operations.hasTests()) { return; }
            String projectPythonExe = operations.projectPython();
            if (!projectPythonExe.contains(".venv")) {
                return;
            }

            if (operations.testPackagesMissing(projectPythonExe)) {
                currentProblems.add(ProjectProblem.createWarning(Bundle.CTL_VenvMissingDeps(), Bundle.CTL_VenvTestPackages(),
                        packagesResolver));
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
    }

    static boolean hasPythonTests(FileObject folder) {
        if (folder == null || !folder.isFolder()) { return false; }
        java.util.Enumeration<? extends FileObject> files = folder.getChildren(true);
        while (files.hasMoreElements()) {
            FileObject file = files.nextElement();
            if (file.isData() && file.getExt().equals("py") && !file.getName().equals("__init__")) { return true; }
        }
        return false;
    }

    private class LSPServerProblemResolverImpl implements ProjectProblemResolver {

        @Override
        public Future<Result> resolve() {
            FutureTask<Result> toRet = new FutureTask<>(() -> {
                new RequestProcessor().post(() -> {
                    operations.installServer(this.getClass().getClassLoader());
                    fireServerProblemsChange();
                });
                return Result.create(Status.RESOLVED);
            });
            toRet.run();
            return toRet;
        }

    }

    private class VENVProblemResolverImpl implements ProjectProblemResolver {

        @Override
        public Future<Result> resolve() {
            FutureTask<Result> toRet = new FutureTask<>(() -> {
                new RequestProcessor().post(() -> {
                    operations.installPackages();
                    problemsProviderSupport.fireProblemsChange();
                });
                return Result.create(Status.RESOLVED);
            });
            toRet.run();
            return toRet;
        }

    }

    private class VENVSelectionProblemResolverImpl implements ProjectProblemResolver {

        @Override
        public Future<Result> resolve() {
            FutureTask<Result> toRet = new FutureTask<>(() -> {
                try {
                    operations.showCustomizer();
                    if (!operations.customizerNotifiesProblems()) {
                        problemsProviderSupport.fireProblemsChange();
                    }
                } catch (Exception e) {
                    return Result.create(Status.UNRESOLVED);
                }
                return Result.create(Status.RESOLVED);
            });
            toRet.run();
            return toRet;
        }

    }

}
