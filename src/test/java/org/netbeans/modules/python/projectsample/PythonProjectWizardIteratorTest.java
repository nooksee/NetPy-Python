package org.netbeans.modules.python.projectsample;

import java.nio.file.Files;
import java.util.Properties;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.netbeans.api.project.Project;
import org.netbeans.modules.python.testrunner.TestRuntime;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import static org.junit.Assert.assertEquals;

public class PythonProjectWizardIteratorTest {
    // Install the same synthetic services before PythonUtility caches preferences.
    @Rule public final TestRule syntheticServices = new TestRuntime.IsolatedServices();

    @Test public void createdEnvironmentSelectionPreservesOtherProjectProperties() throws Exception {
        var directory = Files.createTempDirectory("python-wizard-selection-");
        Files.createDirectories(directory.resolve("nbproject"));
        Files.writeString(directory.resolve("nbproject/project.properties"), "custom.setting=keep\nnbproject.virtualmanager=venv\n");
        FileUtil.refreshFor(directory.toFile());
        FileObject folder = FileUtil.toFileObject(directory.toFile());
        Project project = new Project() {
            @Override public FileObject getProjectDirectory() { return folder; }
            @Override public Lookup getLookup() { return Lookup.EMPTY; }
        };
        PythonProjectWizardIterator.selectCreatedEnvironment(project);
        Properties saved = new Properties();
        try (var input = Files.newInputStream(directory.resolve("nbproject/project.properties"))) { saved.load(input); }
        assertEquals("keep", saved.getProperty("custom.setting"));
        assertEquals("venv", saved.getProperty("nbproject.virtualmanager"));
        String expected = org.openide.util.Utilities.isWindows()
                ? directory.resolve(".venv\\Scripts\\python.exe").toString()
                : directory.resolve(".venv/bin/python").toString();
        assertEquals(expected, saved.getProperty("nbproject.python_path"));
    }
}
