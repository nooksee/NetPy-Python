package org.netbeans.modules.python.projectproperties;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.TestRule;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Utilities;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

public class ProjectRelativePathsTest {
    @Rule public final TestRule syntheticServices = new TestRuntime.IsolatedServices();
    @Rule public final TemporaryFolder fixtures = new TemporaryFolder();

    private FileObject folder(Path path) {
        FileUtil.refreshFor(path.toFile());
        FileObject folder = FileUtil.toFileObject(path.toFile());
        assertNotNull(folder);
        return folder;
    }

    @Test public void configuredPathsRoundTripAndResolveInTheCopiedProject() throws Exception {
        Path original = fixtures.newFolder("project with spaces").toPath();
        Path copied = fixtures.newFolder("copied project").toPath();
        String launcher = Utilities.isWindows() ? ".venv/Scripts/python.exe" : ".venv/bin/python";
        FileObject first = folder(original);
        FileObject second = folder(copied);
        for (String expected : new String[]{launcher, "run files/start here.py", "my tests"}) {
            String stored = PythonUtility.projectPathValue(first, original.resolve(expected).toString());
            assertEquals(expected, stored);
            assertEquals(original.resolve(expected), PythonUtility.resolveProjectPath(first, stored));
            assertEquals(copied.resolve(expected), PythonUtility.resolveProjectPath(second, stored));
            assertEquals(original.resolve(expected), PythonUtility.resolveProjectPath(second, original.resolve(expected).toString()));
        }
    }

    @Test public void samePrefixSiblingAndRelativeEscapeRemainAbsolute() throws Exception {
        Path root = fixtures.newFolder("project").toPath();
        Path other = fixtures.newFolder("project separate").toPath();
        Path script = Files.createFile(other.resolve("outside.py"));
        FileObject folder = folder(root);
        for (String value : new String[]{script.toString(), "../project separate/outside.py"}) {
            String stored = PythonUtility.projectPathValue(folder, value);
            assertTrue(Path.of(stored).isAbsolute());
            assertEquals(script, PythonUtility.resolveProjectPath(folder, stored).normalize());
            assertEquals(script.toRealPath(), FileUtil.toFile(PythonUtility.projectPathObject(folder, stored)).toPath().toRealPath());
        }
    }

    @Test public void outsideScriptAndTestsKeepTheirIdentityAfterTheOldRootIsGone() throws Exception {
        Path parent = fixtures.newFolder("original parent").toPath();
        Path root = Files.createDirectory(parent.resolve("project"));
        Path outside = fixtures.newFolder("project sibling").toPath();
        Path script = Files.createFile(outside.resolve("outside.py"));
        Path tests = Files.createDirectory(outside.resolve("tests out"));
        FileObject project = folder(root);
        String savedScript = PythonUtility.projectPathValue(project, "../../project sibling/outside.py");
        String savedTests = PythonUtility.projectPathValue(project, "../../project sibling/tests out");
        Path moved = Files.move(root, fixtures.getRoot().toPath().resolve("moved project"));
        assertFalse(Files.exists(root));
        assertEquals(script.toString(), savedScript);
        assertEquals(tests.toString(), savedTests);
        assertTrue(Files.isSameFile(script, PythonUtility.resolveProjectPath(folder(moved), savedScript)));
        assertEquals(tests, FileUtil.toFile(PythonUtility.projectTestsFolder(folder(moved), savedTests)).toPath());
        Path withMissingSegment = moved.resolve("missing/../../moved project/../../project sibling/outside.py");
        assertEquals(withMissingSegment.toString(), PythonUtility.projectPathValue(folder(moved), withMissingSegment.toString()));
    }

    @Test public void outsideTraversalUsesTheRealParentButKeepsTheLauncherLinkName() throws Exception {
        assumeFalse(Utilities.isWindows());
        Path root = fixtures.newFolder("project").toPath();
        Path outside = fixtures.newFolder("outside").toPath();
        Files.createSymbolicLink(root.resolve("alias"), Files.createDirectories(outside.resolve("deep/nested")));
        Path decoy = fixtures.newFile("start.py").toPath();
        Path chosen = Files.createFile(outside.resolve("start.py"));
        Path executable = fixtures.newFile("shared-python").toPath();
        Path outsideLauncher = Files.createDirectories(outside.resolve("tools/bin")).resolve("python");
        Path decoyLauncher = Files.createDirectories(decoy.getParent().resolve("tools/bin")).resolve("python");
        Files.createSymbolicLink(outsideLauncher, executable);
        Files.createSymbolicLink(decoyLauncher, executable);
        Files.createSymbolicLink(root.resolve("return"), outside);
        Files.createSymbolicLink(decoy.getParent().resolve("bridge"), root);
        FileObject project = folder(root);
        assertFalse(Files.isSameFile(root.resolve("alias/../../start.py"), decoy));
        assertTrue(Files.isSameFile(root.resolve("alias/../../tools/bin/python"), decoyLauncher));
        String throughProjectLink = "../bridge/return/deep/../start.py";
        assertTrue(Files.isSameFile(root.resolve(throughProjectLink).normalize(), chosen));
        String savedScript = PythonUtility.projectPathValue(project, "alias/../../start.py");
        String savedLauncher = PythonUtility.projectPathValue(project, "alias/../../tools/bin/python");
        String savedThroughProjectLink = PythonUtility.projectPathValue(project, throughProjectLink);
        Path moved = Files.move(root, fixtures.getRoot().toPath().resolve("moved project"));
        assertFalse(Files.exists(root.resolve(throughProjectLink).normalize()));
        assertEquals(chosen, PythonUtility.resolveProjectPath(folder(moved), savedScript));
        assertEquals(chosen, PythonUtility.resolveProjectPath(folder(moved), savedThroughProjectLink));
        assertEquals(outsideLauncher, PythonUtility.resolveProjectPath(folder(moved), savedLauncher));
        assertEquals(executable, Path.of(savedLauncher).toRealPath());
    }

    @Test public void testsReadersUseTheSameDefaultAndConfiguredFolderTypes() throws Exception {
        Path root = fixtures.newFolder("project").toPath();
        Path defaultTests = Files.createDirectory(root.resolve("tests"));
        Path custom = Files.createDirectory(root.resolve("test space"));
        Files.createFile(root.resolve("not a folder"));
        FileObject project = folder(root);
        for (String value : new String[]{null, "", "tests"}) {
            assertEquals(defaultTests, FileUtil.toFile(PythonUtility.projectTestsFolder(project, value)).toPath());
        }
        for (String value : new String[]{"test space", custom.toString()}) {
            assertEquals(custom, FileUtil.toFile(PythonUtility.projectTestsFolder(project, value)).toPath());
        }
        assertNull(PythonUtility.projectTestsFolder(project, "not a folder"));
        assertNull(PythonUtility.projectTestsFolder(project, "missing tests"));
        assertEquals(".", PythonUtility.projectPathValue(project, root.toString()));
        assertEquals("", PythonUtility.projectPathValue(project, ""));
        assertNull(PythonUtility.resolveProjectPath(project, ""));
    }

    @Test public void launcherSymlinkRemainsInsideTheVenvInBothDirections() throws Exception {
        assumeFalse(Utilities.isWindows()); // This fixture needs an unprivileged symlink.
        Path root = fixtures.newFolder("project").toPath();
        Path external = fixtures.newFile("outside-python").toPath();
        Path launcher = Files.createDirectories(root.resolve(".venv/bin")).resolve("python");
        Files.createSymbolicLink(launcher, external);
        FileObject project = folder(root);
        assertEquals(".venv/bin/python", PythonUtility.projectPathValue(project, launcher.toString()));
        assertEquals(launcher, PythonUtility.resolveProjectPath(project, ".venv/bin/python"));
        assertEquals(external, launcher.toRealPath());
    }

    @Test public void parentTraversalAcrossAnAliasKeepsTheChosenFile() throws Exception {
        assumeFalse(Utilities.isWindows());
        Path root = fixtures.newFolder("project").toPath();
        Path elsewhere = fixtures.newFolder("outside").toPath();
        Path nested = Files.createDirectory(elsewhere.resolve("nested"));
        Files.createSymbolicLink(root.resolve("alias"), nested);
        Files.createFile(root.resolve("start.py"));
        Path chosen = Files.createFile(elsewhere.resolve("start.py"));
        FileObject project = folder(root);
        String stored = PythonUtility.projectPathValue(project, root.resolve("alias/../start.py").toString());
        assertEquals("alias/../start.py", stored);
        for (String value : new String[]{stored, root.resolve(stored).toString()}) {
            assertEquals(chosen, FileUtil.toFile(PythonUtility.projectPathObject(project, value)).toPath());
        }
    }
}
