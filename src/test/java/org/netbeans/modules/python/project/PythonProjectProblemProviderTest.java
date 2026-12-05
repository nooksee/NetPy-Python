package org.netbeans.modules.python.project;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.netbeans.api.project.Project;
import org.netbeans.spi.project.ui.support.ProjectProblemsProviderSupport;
import org.netbeans.spi.project.ui.ProjectProblemsProvider;
import org.netbeans.modules.python.projectproperties.PythonCustomizerProvider;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A project's listeners must not move to the last project opened. */
public class PythonProjectProblemProviderTest {

    private static Project project() {
        return new Project() {
            private final FileObject folder = FileUtil.createMemoryFileSystem().getRoot();

            @Override
            public FileObject getProjectDirectory() {
                return folder;
            }

            @Override
            public Lookup getLookup() {
                return Lookup.EMPTY;
            }
        };
    }

    private static ProjectProblemsProviderSupport support(PythonProjectProblemProvider provider) throws Exception {
        Field field = PythonProjectProblemProvider.class.getDeclaredField("problemsProviderSupport");
        field.setAccessible(true);
        return (ProjectProblemsProviderSupport) field.get(provider);
    }

    @Test
    public void openingASecondProjectKeepsTheFirstProjectsListeners() throws Exception {
        var first = new PythonProjectProblemProvider(project());
        AtomicInteger firstEvents = new AtomicInteger();
        first.addPropertyChangeListener(event -> firstEvents.incrementAndGet());
        var second = new PythonProjectProblemProvider(project());
        AtomicInteger secondEvents = new AtomicInteger();
        second.addPropertyChangeListener(event -> secondEvents.incrementAndGet());
        support(first).fireProblemsChange();
        assertEquals("first project receives its own change", 1, firstEvents.get());
        assertEquals("second project does not receive the first change", 0, secondEvents.get());
    }

    private static final class Operations implements PythonProjectProblemProvider.ProblemOperations {
        volatile boolean installed = true;
        volatile boolean missing;
        String python = "/invented/.venv/bin/python";
        int packageInstalls;
        int serverInstalls;
        int customizers;

        @Override public boolean serverInstalled() { return installed; }
        @Override public String projectPython() { return python; }
        @Override public boolean testPackagesMissing(String path) { return missing; }
        @Override public void installServer(ClassLoader loader) { serverInstalls++; installed = true; }
        @Override public void installPackages() { packageInstalls++; missing = false; }
        @Override public void showCustomizer() { customizers++; python = "/invented/.venv/bin/python"; }
    }

    @Test
    public void projectListsAndCachedRepairsStaySeparate() throws Exception {
        Operations firstChecks = new Operations();
        firstChecks.missing = true;
        var first = new PythonProjectProblemProvider(project(), firstChecks);
        var second = new PythonProjectProblemProvider(project(), new Operations());
        assertEquals(1, first.getProblems().size());
        assertEquals(0, second.getProblems().size());
        var problem = first.getProblems().iterator().next();
        assertEquals("Test packages missing", problem.getDisplayName());
        assertEquals(ProjectProblemsProvider.Severity.WARNING, problem.getSeverity());
        assertTrue(problem.getDescription().contains("pytest and build"));
        AtomicInteger secondEvents = new AtomicInteger();
        second.addPropertyChangeListener(event -> secondEvents.incrementAndGet());
        CountDownLatch repaired = new CountDownLatch(1);
        first.addPropertyChangeListener(event -> repaired.countDown());
        problem.resolve().get(5, TimeUnit.SECONDS);
        assertTrue(repaired.await(5, TimeUnit.SECONDS));
        assertEquals(1, firstChecks.packageInstalls);
        assertEquals(0, first.getProblems().size());
        assertEquals(0, first.getProblems().size());
        assertEquals(0, secondEvents.get());
        firstChecks.missing = true;
        first.fireProblemsChange();
        assertEquals(1, first.getProblems().size());
        assertEquals(0, second.getProblems().size());
    }

    @Test
    public void theServerResolverNotifiesOnlyItsOwnProvider() throws Exception {
        Operations firstChecks = new Operations();
        firstChecks.installed = false;
        var first = new PythonProjectProblemProvider(project(), firstChecks);
        var second = new PythonProjectProblemProvider(project(), new Operations());
        CountDownLatch repaired = new CountDownLatch(1);
        first.addPropertyChangeListener(event -> repaired.countDown());
        AtomicInteger secondEvents = new AtomicInteger();
        second.addPropertyChangeListener(event -> secondEvents.incrementAndGet());
        first.getProblems().iterator().next().resolve().get(5, TimeUnit.SECONDS);
        assertTrue(repaired.await(5, TimeUnit.SECONDS));
        assertEquals(1, firstChecks.serverInstalls);
        assertEquals(0, first.getProblems().size());
        assertEquals(0, secondEvents.get());
    }

    @Test
    public void selectionAndMissingPackagesHaveDifferentWarningTitles() throws Exception {
        Project project = project();
        project.getProjectDirectory().createFolder(".venv");
        Operations checks = new Operations();
        checks.python = "/invented/bin/python";
        var provider = new PythonProjectProblemProvider(project, checks);
        AtomicInteger ownEvents = new AtomicInteger();
        provider.addPropertyChangeListener(event -> ownEvents.incrementAndGet());
        var other = new PythonProjectProblemProvider(project(), new Operations());
        AtomicInteger otherEvents = new AtomicInteger();
        other.addPropertyChangeListener(event -> otherEvents.incrementAndGet());
        var selection = provider.getProblems().iterator().next();
        assertEquals("Virtual Environment not selected", selection.getDisplayName());
        assertEquals(ProjectProblemsProvider.Severity.WARNING, selection.getSeverity());
        selection.resolve().get(5, TimeUnit.SECONDS);
        assertEquals(1, checks.customizers);
        assertEquals(1, ownEvents.get());
        assertEquals(0, otherEvents.get());
        assertEquals(0, provider.getProblems().size());
        checks.missing = true;
        provider.fireProblemsChange();
        assertEquals("Test packages missing", provider.getProblems().iterator().next().getDisplayName());
    }

    @Test
    public void propertiesNotificationUsesTheProjectsLookup() throws Exception {
        var first = new PythonProjectProblemProvider(project(), new Operations());
        var second = new PythonProjectProblemProvider(project(), new Operations());
        AtomicInteger firstEvents = new AtomicInteger();
        AtomicInteger secondEvents = new AtomicInteger();
        first.addPropertyChangeListener(event -> firstEvents.incrementAndGet());
        second.addPropertyChangeListener(event -> secondEvents.incrementAndGet());
        Project owner = new Project() {
            @Override public FileObject getProjectDirectory() { return FileUtil.createMemoryFileSystem().getRoot(); }
            @Override public Lookup getLookup() { return Lookups.fixed(first); }
        };
        Method notify = PythonCustomizerProvider.class.getDeclaredMethod("fireProblemsChange", Project.class);
        notify.setAccessible(true);
        notify.invoke(null, owner);
        assertEquals(1, firstEvents.get());
        assertEquals(0, secondEvents.get());
    }
}
