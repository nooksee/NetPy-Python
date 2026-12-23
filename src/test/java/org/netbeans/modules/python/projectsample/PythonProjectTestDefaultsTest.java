package org.netbeans.modules.python.projectsample;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Properties;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.project.Project;
import org.netbeans.modules.python.PythonUtility;
import org.netbeans.modules.python.testrunner.PythonTestManager;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import static org.junit.Assert.*;

public class PythonProjectTestDefaultsTest {
    @Rule public final TestRuntime.IsolatedServices services = new TestRuntime.IsolatedServices();
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    private Project project(Path root) {
        FileUtil.refreshFor(root.toFile());
        FileObject folder = FileUtil.toFileObject(root.toFile());
        assertNotNull(folder);
        return new Project() {
            @Override public FileObject getProjectDirectory() { return folder; }
            @Override public Lookup getLookup() { return Lookup.EMPTY; }
        };
    }

    @Test public void aNewSettingsFileNamesPytestWithoutADiscoveryOverride() throws Exception {
        Path root = tmp.newFolder().toPath();
        Project owner = project(root);
        PythonUtility.createNewProjectTestProperties(owner.getProjectDirectory(), new Properties());
        Properties properties = PythonUtility.getProperties(owner, true);
        assertEquals("pytest", PythonTestManager.getRunner(properties));
        assertEquals("", PythonTestManager.getParameters(properties));
        assertFalse(properties.containsKey("nbproject.test.params"));
        assertFalse(properties.containsKey("nbproject.test.generator.runner"));
    }

    @Test public void anExplicitOrEmptyExistingFileAtEitherLocationIsNeverSeeded() throws Exception {
        for (String name : new String[]{"nbproject", "npproject"}) {
            for (String content : new String[]{"", "nbproject.test.runner=\nnbproject.test.params=\n"
                    + "nbproject.test.dir=\nnbproject.test.generator.runner=\n"}) {
                Path root = tmp.newFolder().toPath();
                Path file = Files.createDirectories(root.resolve(name)).resolve("project.properties");
                Files.writeString(file, content);
                PythonUtility.createNewProjectTestProperties(project(root).getProjectDirectory(), new Properties());
                assertEquals(content, Files.readString(file));
                if ("npproject".equals(name)) {
                    assertFalse(Files.exists(root.resolve("nbproject")));
                }
            }
        }
    }

    @Test public void aPropertiesUpdatePreservesUntouchedGeneratorSpellingAndEmptyValues() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path file = Files.createDirectory(root.resolve("nbproject")).resolve("project.properties");
        String preserved = "# generator settings\nnbproject.test.generator.runner : \n"
                + "nbproject.test.generator.params=--option\\ value\nnbproject.test.dir=\n";
        Files.writeString(file, preserved);
        Project owner = project(root);
        PythonUtility.updateProjectProperties(owner, Map.of("nbproject.test.params", "-p *Spec.py"));
        assertTrue(Files.readString(file).contains(preserved));
        assertEquals("-p *Spec.py", PythonUtility.getProperties(owner,true).getProperty("nbproject.test.params"));
    }

    @Test public void replacingTheEffectiveRecordPreservesMixedTerminatorsAndOtherRecords() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path file = Files.createDirectory(root.resolve("nbproject")).resolve("project.properties");
        String prefix = "# retained heading\r\n"
                + "nbproject.test.generator.params : --seed\\ 2\\\r\n  --label=\\u0041\r\n"
                + "nbproject.test.generator.runner : \r\n"
                + "nbproject.test.runner=earlier\n"
                + "! comment with a trailing \\\r";
        String tail = "nbproject.test.dir=\ncustom.value=caf\u00e9\\:tail";
        Files.writeString(file, prefix + "nbproject.test.run\\\r\n  ner : unittest\r\n" + tail,
                StandardCharsets.ISO_8859_1);
        Project owner = project(root);
        Properties expected = PythonUtility.getProperties(owner, true);
        expected.setProperty("nbproject.test.runner", "pytest");
        PythonUtility.updateProjectProperties(owner, Map.of("nbproject.test.runner", "pytest"));
        assertEquals(prefix + "nbproject.test.runner=pytest\r\n" + tail,
                Files.readString(file, StandardCharsets.ISO_8859_1));
        assertEquals(expected, PythonUtility.getProperties(owner, true));
    }

    @Test public void addingAnEmptyOverrideDoesNotTerminateTheOldFinalRecordOrRewriteANoOp() throws Exception {
        Path root = tmp.newFolder().toPath();
        Path file = Files.createDirectory(root.resolve("nbproject")).resolve("project.properties");
        String before = "# retained\r\nnbproject.test.generator.dir=folder\\ with\\ spaces";
        Files.writeString(file, before, StandardCharsets.ISO_8859_1);
        Project owner = project(root);
        PythonUtility.updateProjectProperties(owner, Map.of("nbproject.test.params", ""));
        String result = "nbproject.test.params=\r\n" + before;
        assertEquals(result, Files.readString(file, StandardCharsets.ISO_8859_1));
        assertEquals("", PythonUtility.getProperties(owner, true).getProperty("nbproject.test.params"));
        assertEquals("folder with spaces",
                PythonUtility.getProperties(owner, true).getProperty("nbproject.test.generator.dir"));
        Files.setLastModifiedTime(file, FileTime.fromMillis(1000));
        FileTime marker = Files.getLastModifiedTime(file);
        PythonUtility.updateProjectProperties(owner, Map.of("nbproject.test.params", ""));
        assertEquals(result, Files.readString(file, StandardCharsets.ISO_8859_1));
        assertEquals(marker, Files.getLastModifiedTime(file));
    }

    @Test public void theFallbackUsesUnittestAndDoesNotTreatEmptyAsMissing() {
        Properties saved = new Properties();
        assertEquals("unittest", PythonTestManager.getRunner(saved));
        assertEquals("*Test.py", PythonTestManager.getParameters(saved));
        saved.setProperty("nbproject.test.params", "");
        assertEquals("", PythonTestManager.getParameters(saved));
        saved.setProperty("nbproject.test.runner", "");
        assertEquals("", PythonTestManager.getRunner(saved));
    }
}
