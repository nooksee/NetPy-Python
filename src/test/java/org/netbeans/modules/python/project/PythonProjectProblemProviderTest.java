package org.netbeans.modules.python.project;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.spi.project.ui.support.ProjectProblemsProviderSupport;
import org.netbeans.spi.project.ui.ProjectProblemsProvider;
import org.netbeans.modules.python.projectproperties.PythonCustomizerProvider;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.AbstractLookup;
import org.openide.util.lookup.InstanceContent;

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
        AtomicBoolean sharedServer;
        volatile boolean missing;
        boolean testsExist = true;
        public boolean hasTests() { return testsExist; }
        String python = "/invented/.venv/bin/python";
        int packageInstalls;
        int serverInstalls;
        int customizers;

        @Override public boolean serverInstalled() { return sharedServer == null ? installed : sharedServer.get(); }
        @Override public String projectPython() { return python; }
        @Override public boolean testPackagesMissing(String path) { return missing; }
        @Override public void installServer(ClassLoader loader) {
            serverInstalls++;
            installed = true;
            if (sharedServer != null) { sharedServer.set(true); }
        }
        @Override public void installPackages() { packageInstalls++; missing = false; }
        @Override public void showCustomizer() { customizers++; python = "/invented/.venv/bin/python"; }
    }

    private static final class OpenProject implements Project {
        final FileObject folder = FileUtil.createMemoryFileSystem().getRoot();
        final InstanceContent content = new InstanceContent();
        final Lookup lookup = new AbstractLookup(content);
        @Override public FileObject getProjectDirectory() { return folder; }
        @Override public Lookup getLookup() { return lookup; }
    }

    @Test
    public void sharedServerRepairRefreshesBothOpenProjectsAndKeepsTheirWarnings() throws Exception {
        // The API fallback is an in-memory list, not the IDE's persisted project service.
        assertEquals(null, Lookup.getDefault().lookup(
                Class.forName("org.netbeans.modules.project.uiapi.OpenProjectsTrampoline")));
        AtomicBoolean server = new AtomicBoolean(false);
        OpenProject firstProject = new OpenProject();
        OpenProject secondProject = new OpenProject();
        secondProject.folder.createFolder(".venv");
        Operations firstChecks = new Operations();
        firstChecks.sharedServer = server;
        firstChecks.missing = true;
        Operations secondChecks = new Operations();
        secondChecks.sharedServer = server;
        secondChecks.python = "/invented/bin/python";
        var first = new PythonProjectProblemProvider(firstProject, firstChecks);
        var second = new PythonProjectProblemProvider(secondProject, secondChecks);
        firstProject.content.add(first);
        secondProject.content.add(second);
        OpenProjects open = OpenProjects.getDefault();
        Project[] projects = {firstProject, secondProject};
        open.open(projects, false);
        try {
            assertEquals(2, first.getProblems().size());
            assertEquals(2, second.getProblems().size());
            CountDownLatch repaired = new CountDownLatch(1);
            first.addPropertyChangeListener(event -> repaired.countDown());
            first.getProblems().stream().filter(problem -> problem.getDisplayName().equals("LSP Server"))
                    .findFirst().get().resolve().get(5, TimeUnit.SECONDS);
            assertTrue(repaired.await(5, TimeUnit.SECONDS));
            assertEquals(1, firstChecks.serverInstalls);
            assertEquals(0, secondChecks.serverInstalls);
            assertEquals(1, first.getProblems().size());
            assertEquals("Test packages missing", first.getProblems().iterator().next().getDisplayName());
            assertEquals("second project's cached server problem is cleared", 1, second.getProblems().size());
            assertEquals("Virtual Environment not selected", second.getProblems().iterator().next().getDisplayName());
            AtomicInteger firstEvents = new AtomicInteger();
            AtomicInteger secondEvents = new AtomicInteger();
            first.addPropertyChangeListener(event -> firstEvents.incrementAndGet());
            second.addPropertyChangeListener(event -> secondEvents.incrementAndGet());
            CountDownLatch packagesRepaired = new CountDownLatch(1);
            first.addPropertyChangeListener(event -> packagesRepaired.countDown());
            first.getProblems().iterator().next().resolve().get(5, TimeUnit.SECONDS);
            assertTrue(packagesRepaired.await(5, TimeUnit.SECONDS));
            assertEquals(1, firstChecks.packageInstalls);
            assertEquals(0, first.getProblems().size());
            assertEquals(0, secondEvents.get());
            assertEquals(1, second.getProblems().size());
            int firstEventsBeforeSelection = firstEvents.get();
            second.getProblems().iterator().next().resolve().get(5, TimeUnit.SECONDS);
            assertEquals(1, secondChecks.customizers);
            assertEquals(0, second.getProblems().size());
            assertEquals(1, secondEvents.get());
            assertEquals(firstEventsBeforeSelection, firstEvents.get());
        } finally {
            open.close(projects);
        }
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

    @Test public void emptyProjectDoesNotRequestTestPackages() throws Exception {
        Operations checks = new Operations();
        checks.missing = true;
        checks.testsExist = false;
        var provider = new PythonProjectProblemProvider(project(), checks);
        assertEquals("no tests means no test-package warning", 0, provider.getProblems().size());
    }

    @Test public void unresolvedProblemKeepsItsIdentityAcrossRefreshes() throws Exception {
        Project project = project();
        project.getProjectDirectory().createFolder(".venv");
        Operations checks = new Operations();
        checks.python = "/invented/bin/python";
        var provider = new PythonProjectProblemProvider(project, checks);
        var before = provider.getProblems().iterator().next();
        provider.fireProblemsChange();
        var after = provider.getProblems().iterator().next();
        assertEquals("the same unresolved selection must not create a second problem row", before, after);
        assertEquals(before.hashCode(), after.hashCode());
    }

    @Test public void emptyTestPackageAndRealTestsAreDistinguished() throws Exception {
        var detect = PythonProjectProblemProvider.class.getDeclaredMethod("hasPythonTests", FileObject.class);
        detect.setAccessible(true);
        FileObject tests = FileUtil.createMemoryFileSystem().getRoot().createFolder("tests");
        tests.createData("__init__.py");
        assertEquals(false, detect.invoke(null, tests));
        tests.createFolder("nested").createData("test_sample.py");
        assertEquals(true, detect.invoke(null, tests));
    }
}
