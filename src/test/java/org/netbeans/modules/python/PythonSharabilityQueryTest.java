package org.netbeans.modules.python;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.netbeans.api.queries.SharabilityQuery.Sharability.MIXED;
import static org.netbeans.api.queries.SharabilityQuery.Sharability.NOT_SHARABLE;
import static org.netbeans.api.queries.SharabilityQuery.Sharability.SHARABLE;
import static org.netbeans.api.queries.SharabilityQuery.Sharability.UNKNOWN;

public class PythonSharabilityQueryTest {

    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void onlyExactSettingsFileIsSharable() throws Exception {
        Path root = temp.newFolder("project with spaces").toPath();
        Path metadata = Files.createDirectory(root.resolve("nbproject"));
        Path settings = Files.createFile(metadata.resolve("project.properties"));
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(MIXED, query.getSharability(metadata.toUri()));
        assertEquals(SHARABLE, query.getSharability(settings.toUri()));
        for (String name : List.of("private/private.properties", "other.txt", "project.properties.bak",
                "nested/project.properties", "nested/nbproject", ".gitignore")) {
            assertEquals(name, NOT_SHARABLE, query.getSharability(metadata.resolve(name).toUri()));
        }
    }

    @Test public void onlyTheOwningProjectGetsItsException() throws Exception {
        Path outer = temp.newFolder("outer").toPath();
        Path nested = Files.createDirectory(outer.resolve("nested"));
        Path sibling = temp.newFolder("outer-sibling").toPath();
        var query = new PythonSharabilityQuery(outer.toUri());
        for (Path other : List.of(nested, sibling)) {
            Path metadata = Files.createDirectory(other.resolve("nbproject"));
            Path settings = Files.createFile(metadata.resolve("project.properties"));
            var owner = new PythonSharabilityQuery(other.toUri());
            assertEquals(MIXED, owner.getSharability(metadata.toUri()));
            assertEquals(SHARABLE, owner.getSharability(settings.toUri()));
            assertEquals(NOT_SHARABLE, query.getSharability(metadata.toUri()));
            assertEquals(UNKNOWN, query.getSharability(settings.toUri()));
        }
    }

    @Test public void keepsTheExistingPolicyOutsideTheExactSubtree() throws Exception {
        Path root = temp.newFolder("project").toPath();
        var query = new PythonSharabilityQuery(root.toUri());
        for (String name : List.of(".venv", "venv", "build", "dist", "__pycache__", ".ropeproject",
                "custom-project.properties", "not-nbproject", "nested/nbproject")) {
            assertEquals(name, NOT_SHARABLE, query.getSharability(root.resolve(name).toUri()));
        }
        for (String name : List.of(".git", "raw.pyc", "main.py", "nbproject-similar/project.properties",
                "not-nbproject/project.properties", "portable/project.properties")) {
            assertEquals(name, UNKNOWN, query.getSharability(root.resolve(name).toUri()));
        }
    }

    @Test public void aDirectoryNamedProjectPropertiesDoesNotBypassChildQueries() throws Exception {
        Path root = temp.newFolder("project").toPath();
        Path bogus = Files.createDirectories(root.resolve("nbproject/project.properties"));
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(NOT_SHARABLE, query.getSharability(bogus.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(bogus.resolve("private.txt").toUri()));
    }

    @Test public void fifoMetadataParentRejectsBothDirectoryAndDirectChild() throws Exception {
        Path root = temp.newFolder("fifo-parent").toPath();
        Path metadata = root.resolve("nbproject");
        createFifo(metadata);
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(NOT_SHARABLE, query.getSharability(metadata.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(metadata.resolve("project.properties").toUri()));
    }

    @Test public void fifoSettingsFileIsNotSharable() throws Exception {
        Path root = temp.newFolder("fifo-leaf").toPath();
        Path metadata = Files.createDirectory(root.resolve("nbproject"));
        Path file = metadata.resolve("project.properties");
        createFifo(file);
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(MIXED, query.getSharability(metadata.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(file.toUri()));
    }

    @Test public void aRegularFileCannotBeTheMetadataParent() throws Exception {
        Path root = temp.newFolder("file-parent").toPath();
        Path metadata = Files.createFile(root.resolve("nbproject"));
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(NOT_SHARABLE, query.getSharability(metadata.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(metadata.resolve("project.properties").toUri()));
    }

    @Test public void metadataParentAndLeafLinksAreNotFollowed() throws Exception {
        Path root = temp.newFolder("links").toPath();
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"));
        Path other = temp.newFolder("ordinary-target").toPath();
        Files.createFile(other.resolve("project.properties"));
        Path metadata = Files.createSymbolicLink(root.resolve("nbproject"),other);
        Path file = metadata.resolve("project.properties");
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(NOT_SHARABLE, query.getSharability(metadata.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(file.toUri()));
        Files.delete(metadata);
        Files.createDirectory(metadata);
        Files.createSymbolicLink(file,other.resolve("project.properties"));
        assertEquals(MIXED, query.getSharability(metadata.toUri()));
        assertEquals(NOT_SHARABLE, query.getSharability(file.toUri()));
    }

    @Test public void missingMetadataPathsKeepTheirProspectiveAnswers() throws Exception {
        Path root = temp.newFolder("prospective").toPath();
        Path metadata = root.resolve("nbproject");
        var query = new PythonSharabilityQuery(root.toUri());
        assertEquals(MIXED, query.getSharability(metadata.toUri()));
        assertEquals(SHARABLE, query.getSharability(metadata.resolve("project.properties").toUri()));
        Files.createDirectory(metadata);
        assertEquals(MIXED, query.getSharability(metadata.toUri()));
        assertEquals(SHARABLE, query.getSharability(metadata.resolve("project.properties").toUri()));
    }

    @Test public void inaccessibleMetadataIsNotAProspectiveFile() throws Exception {
        Path root = temp.newFolder("denied").toPath();
        assumeTrue(Files.getFileStore(root).supportsFileAttributeView("posix"));
        Path metadata = Files.createDirectory(root.resolve("nbproject"));
        Path file = Files.createFile(metadata.resolve("project.properties"));
        var query = new PythonSharabilityQuery(root.toUri());
        var accessible = PosixFilePermissions.fromString("rwx------");
        var denied = PosixFilePermissions.fromString("---------");
        Files.setPosixFilePermissions(root,denied);
        try {
            assumeTrue(!Files.isExecutable(root));
            assertEquals(NOT_SHARABLE, query.getSharability(metadata.toUri()));
            assertEquals(NOT_SHARABLE, query.getSharability(file.toUri()));
        } finally {
            Files.setPosixFilePermissions(root,accessible);
        }
        Files.setPosixFilePermissions(metadata,denied);
        try {
            assertEquals(MIXED, query.getSharability(metadata.toUri()));
            assertEquals(NOT_SHARABLE, query.getSharability(file.toUri()));
        } finally {
            Files.setPosixFilePermissions(metadata,accessible);
        }
    }

    private static void createFifo(Path path) throws Exception {
        Path mkfifo = Path.of("/usr/bin/mkfifo");
        assumeTrue(System.getProperty("os.name").equals("Linux") && Files.isExecutable(mkfifo));
        Process proc = new ProcessBuilder(mkfifo.toString(),path.toString()).start();
        if (!proc.waitFor(5,TimeUnit.SECONDS)) {
            proc.destroyForcibly();
            throw new AssertionError("mkfifo did not finish");
        }
        assertEquals(0,proc.exitValue());
        assertTrue(Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS).isOther());
    }
}
