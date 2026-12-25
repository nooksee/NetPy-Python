package org.netbeans.modules.python;

import com.electronwill.nightconfig.core.file.FileConfig;
import com.google.common.collect.Maps;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.ImageIcon;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.text.StringTokenizer;
import org.apache.commons.text.matcher.StringMatcherFactory;
import org.json.JSONObject;
import org.netbeans.api.annotations.common.NonNull;
import org.netbeans.api.extexecution.ExecutionDescriptor;
import org.netbeans.api.extexecution.ExecutionService;
import org.netbeans.api.extexecution.print.LineConvertor;
import org.netbeans.api.extexecution.print.LineConvertors;
import org.netbeans.api.extexecution.print.ConvertedLine;
import org.netbeans.api.project.FileOwnerQuery;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ui.OpenProjects;
import org.netbeans.modules.python.options.PythonPlatformManager;
import static org.netbeans.modules.python.options.PythonPlatformManager.getPathFile;
import org.netbeans.modules.python.project.PythonProject;
import org.openide.awt.NotificationDisplayer;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Exceptions;
import org.openide.util.EditableProperties;
import org.openide.util.ImageUtilities;
import org.openide.util.NbBundle;
import org.openide.util.NbPreferences;
import org.openide.util.Pair;
import org.openide.util.RequestProcessor;
import org.openide.util.Utilities;

/**
 *
 * @author albilu
 */
public class PythonUtility {

    public static final Logger LOG = Logger.getLogger(PythonUtility.class.getName());

    public static final StringTokenizer STRING_TOKENIZER = new StringTokenizer();

    static {
        STRING_TOKENIZER.setDelimiterMatcher(StringMatcherFactory.INSTANCE.spaceMatcher());
        STRING_TOKENIZER.setQuoteMatcher(StringMatcherFactory.INSTANCE.quoteMatcher());
    }

    public static final RequestProcessor RP = new RequestProcessor("Retry RP", 2);
    public static final String PYTHON_MIME_TYPE = "text/x-python";
    /**
     * Where the language server's environment and the plugin's helper files live: the folder named by the
     * system property {@code netbeans.python.lsp.dir} when it is set (an install can carry a server it built
     * once, so a fresh user folder needs no download), otherwise {@code .pythonlsp} in the user folder.
     * See {@link PythonFiles}.
     */
    public static final File PYLSP_VENV_DIR = PythonFiles.serverFolder(System.getProperty("netbeans.python.lsp.dir"),
            System.getProperty("netbeans.user")).toFile();

    /**
     * Where the user's own files live (server settings, package repositories, platforms, environments, the
     * server's log): always {@code .pythonlsp} in the user folder, so they survive a new install.
     */
    public static final File PYLSP_USER_DIR = PythonFiles.userFolder(System.getProperty("netbeans.user")).toFile();

    /** The language server's log. */
    public static final File LSP_LOG = PYLSP_USER_DIR.toPath().resolve(PythonFiles.LOG_FILE).toFile();

    public static final Pattern HOME_PAGE = Pattern.compile(".*Home-page:\\s+(.*)");
    public static final Pattern PAC_VERSIONS = Pattern.compile(".*Available versions:\\s+(.*)");
    public static final Pattern NO_MODULE_PATTERN = Pattern.compile("(.*):\\s+No module named\\s([\\w.-]+)(?=\\s|$)", Pattern.UNICODE_CHARACTER_CLASS);
    public static final Pattern POETRY_PYTHON_PATH = Pattern.compile("(.*)\\s+\\(Activated\\)");
    static final Pattern PYTHON_STACKTRACE_PATTERN = Pattern.compile("^  File \"(.+\\.py)\", line (\\d+).*");

    public static final LineConvertor HTTP_CONVERTOR = LineConvertors.httpUrl();

    public static LineConvertors.FileLocator FILE_LOCATOR = (String filename) -> {
        FileObject toFileObject = FileUtil.toFileObject(new File(filename.replaceAll("\"", "")
                .strip()));
        return toFileObject != null ? toFileObject : null;
    };

    public static StringTokenizer getParamsTokenizer() {
        return STRING_TOKENIZER;
    }

    public static LineConvertor FILE_CONVERTOR = LineConvertors.filePattern(FILE_LOCATOR,
            PYTHON_STACKTRACE_PATTERN,
            null, 1, 2);

    public static final String[] IMPORTANT_FILES = {
        "Dockerfile",
        "Jenkinsfile",
        "LICENSE",
        "md",
        "setup.py",
        "pyproject.toml"
    };

    public static String[] EXCLUDED_DIRS = new String[]{
        ".venv",
        "venv",
        "build",
        "dist",
        "nbproject",
        "py_tests",
        "pynguin-report",
        "pycache",
        ".ropeproject",
        "__pycache__",
        "poetry.lock",
        ".coverage.json"
    };

    public static String[] VENV_DEPS = new String[]{
        "pytest",
        //"pynguin",
        "build"
    };

    public static String[] LSP_DEPS = new String[]{
        "python-lsp-server[all]",
        "python-lsp-isort",
        "python-lsp-ruff",
        "pylsp-mypy",
        "pylsp-rope",
        "black",
        "python-lsp-black",
        "isort",
        "pyls-memestra",
        "ptpython",
        "ipython",
        "pytest",
        //"pynguin",
        "build",
        "pdoc",
        "poetry"
    };

    public static final File SETTINGS = PythonUtility.PYLSP_USER_DIR.toPath().resolve("settings.json").toFile();
    public static final File SETTINGS_SCHEMA = PythonUtility.PYLSP_VENV_DIR.toPath().resolve("schema.json").toFile();
    public static final File REPOS = PythonUtility.PYLSP_USER_DIR.toPath().resolve("repos.json").toFile();
    public static final File PLATFORMS = PythonUtility.PYLSP_USER_DIR.toPath().resolve("platforms.json").toFile();
    public static final File ENVS = PythonUtility.PYLSP_USER_DIR.toPath().resolve("envs.json").toFile();
    public static final File TEST_RUNNER = PythonUtility.PYLSP_VENV_DIR.toPath().resolve("nb_test_runner.py").toFile();
    public static final File TOML_HANDLER = PythonUtility.PYLSP_VENV_DIR.toPath().resolve("toml_handler.py").toFile();

    public static Preferences TERMINAL_PREFS = NbPreferences.root()
            .node("org/netbeans/modules/terminal/nb");

    public static int getTermFontSize() {
        return TERMINAL_PREFS.getInt("term.fontSize", 18);
    }

    public static int geTermFontSt() {
        return TERMINAL_PREFS.getInt("term.fontStyle", 0);
    }

    public static String getTermFontFam() {
        return TERMINAL_PREFS.get("term.fontFamily", "DejaVu Sans Mono");
    }

    /** Whether the output of {@code python -m pylsp --version} names an installed server; see {@link ServerVersionLine}. */
    public static boolean isServerVersionLine(String commandOutput) {
        return ServerVersionLine.names(commandOutput);
    }

    /** Whether the language server's own environment exists and its version line names a server. */
    /**
     * The server counts as installed when its interpreter runs, the server answers its version, and every
     * package of LSP_DEPS is there; a half-finished install is so repaired. Python runs with -I, so no file in
     * the working folder can shadow a module the server imports.
     */
    public static boolean isServerInstalled() {
        try {
            return new File(getLspPythonExe()).canExecute()
                    && isServerVersionLine(getCommandOutput(new String[]{getLspPythonExe(), "-I", "-m", "pylsp", "--version"}, null))
                    && ServerPackages.missing(getCommandOutput(ServerPackages.command(getLspPythonExe(), LSP_DEPS), null)).isEmpty();
        } catch (IOException ex) {
            return false;
        }
    }

    public static String getServerVersion() throws IOException {
        String commandOutput = getCommandOutput(new String[]{getLspPythonExe(), "-I", "-m", "pylsp", "--version"}, null);
        if (!isServerVersionLine(commandOutput)) {
            LOG.log(Level.SEVERE, commandOutput);
            return "UNKNOW";
        }
        return commandOutput;

    }

    public static String getCommandOutput(String[] cmd, FileObject projectDir) throws IOException {
        ProcessBuilder p = new ProcessBuilder(cmd);
        if (projectDir != null) {
            p.directory(FileUtil.toFile(projectDir));
        }
        return IOUtils.toString(p.redirectErrorStream(true).start().getInputStream(),
                StandardCharsets.UTF_8).strip();
    }

    public static String getPythonStdLibPath(String path) throws IOException {
        return getCommandOutput(new String[]{path, "-c",
            "import sysconfig; print(sysconfig.get_paths()['stdlib'])"}, null);

    }

    public static String getLspPythonExe() {
        return normalizeVenvPath(PYLSP_VENV_DIR.toPath());
    }

    /** Resolve in the owning project, not the IDE's working directory. */
    public static Path resolveProjectPath(FileObject projectDirectory, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(value);
            if (path.isAbsolute()) {
                return path;
            }
            File root = FileUtil.toFile(projectDirectory);
            // A Windows drive-relative path is not a project-relative path.
            return root == null || path.getRoot() != null ? null : root.toPath().resolve(path);
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    /** Use lexical containment; a venv launcher can itself link outside the project. */
    public static String projectPathValue(FileObject projectDirectory, String value) {
        Path path = resolveProjectPath(projectDirectory, value);
        File rootFolder = FileUtil.toFile(projectDirectory);
        if (path == null || rootFolder == null) {
            return value;
        }
        Path root = rootFolder.toPath().normalize();
        Path normalized = path.normalize();
        if (!normalized.startsWith(root)) {
            return stableOutsidePath(root, path).toString();
        }
        // Do not collapse ".." across a link. Keep the original path segments
        // when simplifying might change what the user chose.
        if (!path.equals(normalized) && !samePath(path, normalized)) {
            return path.startsWith(root) && path.getNameCount() > root.getNameCount()
                    ? path.subpath(root.getNameCount(), path.getNameCount()).toString().replace(File.separatorChar, '/')
                    : path.toString();
        }
        Path relative = root.relativize(normalized);
        return relative.toString().isEmpty() ? "." : relative.toString().replace(File.separatorChar, '/');
    }

    private static Path stableOutsidePath(Path root, Path path) {
        int end = path.getNameCount();
        while (end > 0 && !path.getName(end - 1).toString().equals("..")) {
            end--;
        }
        if (end == 0) {
            return path;
        }
        // Resolve only through the last parent traversal. The remaining names can
        // include a launcher link and must keep their original spelling.
        Path prefix = path.getRoot().resolve(path.subpath(0, end));
        try {
            Path real = prefix.toRealPath();
            if (real.startsWith(root.toRealPath())) {
                return path;
            }
            return end == path.getNameCount() ? real : real.resolve(path.subpath(end, path.getNameCount()));
        } catch (IOException ex) {
            // There is no verified shorter spelling for this path.
            return path;
        }
    }

    private static boolean samePath(Path path, Path normalized) {
        try {
            return Files.isSameFile(path, normalized);
        } catch (IOException ex) {
            return false;
        }
    }

    public static FileObject projectPathObject(FileObject projectDirectory, String value) {
        Path path = resolveProjectPath(projectDirectory, value);
        if (path == null) {
            return null;
        }
        Path normalized = path.normalize();
        if (!path.equals(normalized) && !samePath(path, normalized)) {
            try {
                normalized = path.toRealPath();
            } catch (IOException ex) {
                return null;
            }
        }
        return FileUtil.toFileObject(FileUtil.normalizeFile(normalized.toFile()));
    }

    public static FileObject projectTestsFolder(FileObject projectDirectory, String value) {
        FileObject folder = value == null || value.isBlank()
                ? projectDirectory.getFileObject("tests") : projectPathObject(projectDirectory, value);
        return folder != null && folder.isFolder() ? folder : null;
    }

    public static String getProjectPythonExe(FileObject fileObject)
            throws IOException {
        if (fileObject != null) {
            Project owner = FileOwnerQuery.getOwner(fileObject);
            if (owner != null) {
                FileObject fileObject1 = owner.getProjectDirectory()
                        .getFileObject("nbproject/project.properties");
                if (fileObject1 != null) {
                    File toFile = FileUtil.toFile(fileObject1);
                    Properties appProps = new Properties();
                    if (toFile != null) {
                        try (var input = new FileInputStream(toFile)) {
                            appProps.load(input);
                        }
                        String property = appProps.getProperty("nbproject.python_path");
                        if (property == null || property.isBlank()) {
                            return PythonUtility.isPoetry((PythonProject) owner)
                                    ? PythonUtility.getPoetryPythonPath(PythonUtility.getLspPythonExe(),
                                            owner.getProjectDirectory()) : getPlatformPythonExe();
                        }
                        Path path = resolveProjectPath(owner.getProjectDirectory(), property);
                        if (path == null) {
                            throw new IOException("Invalid project interpreter path: " + property);
                        }
                        return path.toString();
                    }
                }
            }
        }
        return getPlatformPythonExe();
    }

    public static List<Pair<String, String>> getPythonExes() throws IOException {
        List<Pair<String, String>> versions = new ArrayList<>();
        for (String python : new String[]{"python", "python3", "py"}) {
            getCommandOutput(new String[]{Utilities.isWindows()
                ? "where" : "which", python}, null).lines().forEach(exe -> {
                try {
                    String striped = exe.strip();
                    if (isValidFilePath(striped)) {
                        String vers = getVersion(striped);
                        if (!vers.isEmpty()) {
                            versions.add(Pair.of(vers, striped));
                        }
                    }
                } catch (Exception ex) {
                    Exceptions.printStackTrace(ex);
                }
            });

        }

        return versions;
    }

    private static boolean isValidFilePath(String filePath) {
        try {
            // Attempt to create a Path object from the provided string
            Path path = Paths.get(filePath);

            // Check if the path is absolute and exists
            return path.isAbsolute() && path.toFile().exists() && Files.isExecutable(path);
        } catch (Exception e) {
            // An exception was thrown when parsing the path
            return false;
        }
    }

    public static String[] getOsShell() {
        if (Utilities.isWindows()) {
            return new String[]{"cmd.exe", "/c"};
        } else if (Utilities.isMac() || Utilities.isUnix()) {
            return new String[]{getEnvs().getOrDefault("SHELL", "/bin/bash"), "-c"};
        }
        return null;
    }

    public static Map<String, String> getEnvs() {
        Map<String, String> envs = Maps.newHashMap(System.getenv());
        return envs;
    }

    public static String getPlatformPythonExe() throws IOException {
        return PythonPlatformManager.getDefault();
    }

    public static ImageIcon getPythonIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/python-2.png", false);

    }

    public static ImageIcon getClassIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/Classes.png", false);

    }

    public static ImageIcon getMethodIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/methodPublic.png", false);

    }

    public static ImageIcon getPytestIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/pytest.png", false);

    }

    public static ImageIcon getPackageIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/package16.png", false);

    }

    public static ImageIcon getPynguinIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/pynguin.png", false);

    }

    public static Properties getProperties(@NonNull Project project, boolean isCreating) throws IOException {

        Properties prop = new Properties();
        if (OpenProjects.getDefault().isProjectOpen(project) || isCreating) {
            File file = createProperties(project);
            prop.load(new FileInputStream(file));
        }
        return prop;

    }

    /**
     * A Finish action may seed test settings before the opened hook creates
     * its empty file. An existing file, even empty, belongs to the project.
     */
    public static void createNewProjectTestProperties(FileObject folder, Properties initial) throws IOException {
        Path root = FileUtil.toFile(folder).toPath();
        Path directory = root.resolve("nbproject");
        Path file = directory.resolve("project.properties");
        LinkOption noFollow = LinkOption.NOFOLLOW_LINKS;
        if (!Files.notExists(file, noFollow)
                || !Files.notExists(root.resolve("npproject/project.properties"), noFollow)) {
            return;
        }
        if (Files.notExists(directory, noFollow)) {
            Files.createDirectory(directory);
        }
        if (!Files.isDirectory(directory, noFollow)) {
            throw new IOException(directory.toString());
        }
        Properties settings = new Properties();
        settings.putAll(initial);
        settings.setProperty("nbproject.test.runner", "pytest");
        try (var out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            settings.store(out, null);
        }
        folder.refresh();
    }

    /** Change only named properties; keep every byte of untouched records. */
    public static void updateProjectProperties(Project project, Map<String, String> changed)
            throws IOException {
        if (changed.isEmpty()) {
            return;
        }
        Path file = createProperties(project).toPath();
        String before = Files.readString(file, StandardCharsets.ISO_8859_1);
        String after = updatePropertyRecords(before, changed);
        if (!before.equals(after)) {
            Files.writeString(file, after, StandardCharsets.ISO_8859_1);
        }
    }

    private static final Pattern PROPERTY_LINES = Pattern.compile("[^\r\n]*(\r\n|[\r\n]|\\z)");

    private record PropertyRecord(int start, int end) {
    }

    private static String updatePropertyRecords(String before, Map<String, String> changes) throws IOException {
        Properties original = readPropertyRecords(before);
        Map<String, String> pending = new TreeMap<>(changes);
        pending.entrySet().removeIf(e -> e.getValue().equals(original.getProperty(e.getKey())));
        if (pending.isEmpty()) {
            return before;
        }
        Map<String, PropertyRecord> records = new HashMap<>();
        Matcher line = PROPERTY_LINES.matcher(before);
        String newline = "\n";
        int start = 0;
        int length = 0;
        while (line.find() && line.start() < line.end()) {
            if (line.start() == 0 && !line.group(1).isEmpty()) {
                newline = line.group(1);
            }
            int end = line.start(1);
            int first = line.start();
            while (first < end && " \t\f".indexOf(before.charAt(first)) >= 0) {
                first++;
            }
            if (length == 0) {
                start = line.start();
                if (first == end || before.charAt(first) == '#' || before.charAt(first) == '!') {
                    continue;
                }
            }
            int last = end;
            while (last > first && before.charAt(last - 1) == '\\') {
                last--;
            }
            length += end - first;
            if ((end - last) % 2 != 0 && line.end() < before.length()) {
                length--; // This backslash joins the next natural line.
                continue;
            }
            for (String name : readPropertyRecords(before.substring(start, end)).stringPropertyNames()) {
                if (pending.containsKey(name)) {
                    // As in Properties.load, the last occurrence supplies the value.
                    records.put(name, new PropertyRecord(start, end));
                }
            }
            length = 0;
        }

        StringBuilder result = new StringBuilder(before);
        List<String> present = new ArrayList<>(records.keySet());
        present.sort(Comparator.comparingInt((String name) -> records.get(name).start()).reversed());
        for (String name : present) {
            PropertyRecord record = records.get(name);
            result.replace(record.start(), record.end(), formatProperty(name, pending.remove(name)));
        }
        // Insert new keys before the old text. Even a final line without a
        // terminator (or ending in a continuation) can then stay as it was.
        StringBuilder prefix = new StringBuilder();
        for (var entry : pending.entrySet()) {
            prefix.append(formatProperty(entry.getKey(), entry.getValue())).append(newline);
        }
        String after = prefix.append(result).toString();
        original.putAll(changes);
        if (!original.equals(readPropertyRecords(after))) {
            throw new IOException("Project properties update would change an unrelated value");
        }
        return after;
    }

    private static Properties readPropertyRecords(String text) throws IOException {
        Properties settings = new Properties();
        settings.load(new StringReader(text));
        return settings;
    }

    private static String formatProperty(String name, String value) throws IOException {
        EditableProperties property = new EditableProperties(false);
        property.setProperty(name, value);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        property.store(bytes);
        return bytes.toString(StandardCharsets.ISO_8859_1).replaceFirst("(?:\r\n|[\r\n])\\z", "");
    }

    public static String getVersion(String projectPythonExe) throws IOException {
        String stripedPath = projectPythonExe.strip();
        if (!isValidFilePath(stripedPath)) {
            LOG.log(Level.SEVERE, stripedPath);
            return "";
        }
        String commandOutput = getCommandOutput(new String[]{stripedPath, "--version"}, null);
        if (!commandOutput.startsWith("Py")) {
            LOG.log(Level.SEVERE, commandOutput);
            return "";
        }
        return commandOutput;
    }

    public static ImageIcon getErrorIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/error-badge.png", false);

    }

    public static ImageIcon getPythonPackageIcon() {
        return ImageUtilities.loadImageIcon("org/netbeans/modules/python/libraries.png", false);

    }

    public static int venvPackageInstaller(FileObject projectDirectory) {
        String[] cmd = {
            normalizeVenvPath(FileUtil.toFile(projectDirectory).toPath()),
            "-m",
            "pip",
            "install"
        };
        return processExecutor(ArrayUtils.addAll(cmd, VENV_DEPS), "Installing packages");
    }

    public static String normalizeVenvPath(Path base) {
        return Utilities.isWindows() ? base.resolve(".venv\\Scripts\\python.exe").toString()
                : base.resolve(".venv/bin/python").toString();

    }

    @NbBundle.Messages("CTL_Install=Installing packages")
    public static void packageInstaller(String errorLline) {
        Matcher matcher = NO_MODULE_PATTERN.matcher(errorLline);
        while (matcher.find()) {
            String[] cmd = {
                matcher.group(1),
                "-m",
                "pip",
                "install",
                matcher.group(2)
            };

            if ("pytest".equals(matcher.group(2))) {
                AtomicBoolean shown = new AtomicBoolean();
                processExecutor(cmd, Bundle.CTL_Install(), () -> pytestInstallOutput(shown));
            } else {
                processExecutor(cmd, Bundle.CTL_Install());
            }
        }
    }

    static LineConvertor pytestInstallOutput(AtomicBoolean shown) {
        LineConvertor output = new PythonOutputLine().newLineConvertor();
        return line -> {
            if (line.strip().equals("error: externally-managed-environment") && shown.compareAndSet(false, true)) {
                return List.of(ConvertedLine.forText(line, null),
                        ConvertedLine.forText(Bundle.CTL_UseProjectVenv(), null));
            }
            return output.convert(line);
        };
    }

    public static int processExecutor(String[] cmd, String message) {
        return processExecutor(cmd, message, new PythonOutputLine());
    }

    private static int processExecutor(String[] cmd, String message,
            ExecutionDescriptor.LineConvertorFactory output) {
        try {
            ProcessBuilder pb = new ProcessBuilder();
            pb.command(cmd);
            LOG.info(() -> Arrays.toString(cmd));

            ExecutionDescriptor execDescriptor = new ExecutionDescriptor()
                    .frontWindowOnError(true)
                    .showProgress(true)
                    .outConvertorFactory(output)
                    .errConvertorFactory(output);

            ExecutionService service = ExecutionService
                    .newService(() -> pb.start(), execDescriptor, message);

            int waitFor = service.run().get();

            return waitFor;
        } catch (InterruptedException | ExecutionException ex) {
            Exceptions.printStackTrace(ex);
        }
        return 1;
    }

    @NbBundle.Messages({
        "CTL_CreatePylsp=Creating pylsp environment",
        "CTL_PylspInstallIssue=Issue when creating Pylsp environment.",
        "CTL_PylspRetry=Retry"
    })
    /**
     * Writes each of the user's files that the user folder lacks and each helper file that the server folder
     * lacks, from the copies inside the plugin. A file that exists is never written.
     */
    public static void writeMissingFiles(ClassLoader cl) throws IOException {
        PythonFiles.Content plugin = name -> IOUtils.resourceToString("org/netbeans/modules/python/" + name,
                StandardCharsets.UTF_8, cl);
        PythonFiles.writeUserFiles(PYLSP_USER_DIR.toPath(), plugin);
        PythonFiles.writeMissing(PYLSP_VENV_DIR.toPath(), PythonFiles.SERVER_FILES, plugin);
    }

    public static int installLsp(ClassLoader cl) {
        try {
            // the server folder may be configured (netbeans.python.lsp.dir), so its parents may be missing too
            writeMissingFiles(cl);
            // A server environment whose interpreter no longer runs (its base Python was removed or
            // upgraded) cannot be repaired in place; --clear makes venv build it afresh.
            boolean broken = PythonUtility.PYLSP_VENV_DIR.toPath().resolve(".venv").toFile().exists()
                    && !new File(getLspPythonExe()).canExecute();
            String[] cmd = broken
                    ? new String[]{PythonUtility.getPlatformPythonExe(), "-I", "-m", "venv", "--clear",
                        PythonUtility.PYLSP_VENV_DIR.toPath().resolve(".venv").toString()}
                    : new String[]{PythonUtility.getPlatformPythonExe(), "-I", "-m", "venv",
                        PythonUtility.PYLSP_VENV_DIR.toPath().resolve(".venv").toString()};

            int processExecutor = PythonUtility.processExecutor(cmd, Bundle.CTL_CreatePylsp());
            if (processExecutor != 0) {

                NotificationDisplayer.getDefault().notify(Bundle.CTL_PylspInstallIssue(),
                        PythonUtility.getErrorIcon(),
                        Bundle.CTL_PylspRetry(),
                        (ActionEvent e) -> {
                            RP.post(() -> {
                                PythonUtility.processExecutor(cmd, Bundle.CTL_CreatePylsp());
                                finish();
                            });
                        },
                        NotificationDisplayer.Priority.HIGH,
                        NotificationDisplayer.Category.ERROR);
            }

        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }

        return finish();
    }

    public static String getPipList(String exe) throws IOException {
        return getCommandOutput(new String[]{exe, "-m", "pip", "list"}, null);
    }

    @NbBundle.Messages({
        "CTL_InstallDeps=Installing pylsp dependencies",
        "CTL_MissingDeps=Missing dependency:"
    })
    public static int finish() {
        // isolated (-I), like the completeness check: a package on the IDE's PYTHONPATH must not count as installed
        String[] cmd = {PythonUtility.getLspPythonExe(), "-I", "-m", "pip", "install", "--upgrade"};
        return processExecutor(ArrayUtils.addAll(cmd, LSP_DEPS), Bundle.CTL_InstallDeps());
    }

    @NbBundle.Messages({
        "CTL_MissingPip=pip is missing for {0}",
        "CTL_UseProjectVenv=Use the project's .venv."
    })
    public static void noModuleInstalledHandler(String line) {
        Matcher matcher = PythonUtility.NO_MODULE_PATTERN.matcher(line);
        if (matcher.find()) {
            String pyPackage = matcher.group(2);
            if ("pip".equals(pyPackage)) {
                NotificationDisplayer.getDefault().notify(Bundle.CTL_MissingPip(matcher.group(1)),
                        PythonUtility.getPythonPackageIcon(), Bundle.CTL_UseProjectVenv(), null,
                        NotificationDisplayer.Priority.NORMAL, NotificationDisplayer.Category.WARNING);
                return;
            }
            NotificationDisplayer.getDefault().notify(String.format("%s %s", Bundle.CTL_MissingDeps(), pyPackage),
                    PythonUtility.getPythonPackageIcon(),
                    String.format("Install %s", pyPackage),
                    (ActionEvent e) -> {
                        RP.post(() -> {
                            PythonUtility.packageInstaller(line);
                        });
                    },
                    NotificationDisplayer.Priority.NORMAL,
                    NotificationDisplayer.Category.WARNING);
        }
    }

    public static Map getUserEnvs() throws IOException {
        File envsFile = PythonPlatformManager.getPathFile();
        JSONObject jsonObject = new JSONObject(Files.readString(envsFile.toPath()));
        return jsonObject.toMap();
    }

    public static void insertUserEnvs(String toString) throws IOException {
        Files.writeString(getPathFile().toPath(), toString);
    }

    public static ExecutionDescriptor getExecutorDescriptor(ExecutionDescriptor.LineConvertorFactory convertorFactory,
            Runnable preExeRunnable, Runnable postRunnable, boolean controllable, boolean select) {
        ExecutionDescriptor execDescriptor = new ExecutionDescriptor()
                .frontWindow(select)
                .frontWindowOnError(select)
                .controllable(controllable)
                .showProgress(true)
                .inputVisible(true)
                .outConvertorFactory(convertorFactory)
                .errConvertorFactory(convertorFactory)
                .preExecution(preExeRunnable)
                .postExecution(postRunnable);

        return execDescriptor;
    }

    public static boolean isRunWithSysEnvs() {
        return NbPreferences.root().getBoolean("sysEnv", true);
    }

    public static void manageRunEnvs(ProcessBuilder pb) {
        try {
            Map<String, String> environment = pb.environment();
            if (!PythonUtility.isRunWithSysEnvs()) {
                environment.clear();
            }
            Map userEnvs = getUserEnvs();
            environment.putAll(userEnvs);
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }

    }

    public static String getVenv(PythonProject get) {
        try {
            return getProperties(get, false).getProperty("nbproject.virtualmanager", "venv");
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
        return "venv";
    }

    public static String getProjectType(File toFile) {
        try (FileConfig conf = FileConfig.of(toFile)) {
            conf.load();
            Object get = conf.get("tool.poetry");
            return get == null ? PythonProject.PYTHON : PythonProject.POETRY;
        }
    }

    public static boolean isPoetry(PythonProject project) {
        FileObject fileObject = project.getProjectDirectory().getFileObject("pyproject.toml");

        return (fileObject != null && PythonUtility.getProjectType(FileUtil.toFile(fileObject))
                .equals(PythonProject.POETRY)) || project.getProjectDirectory().getFileObject("poetry.lock") != null;

    }

    public static String getPoetryPythonPath(String defaultPython, FileObject projectDir) {
        try {
            String[] cmd = {defaultPython, "-m", "poetry", "env", "list", "--full-path"};

            Matcher matcher = PythonUtility.POETRY_PYTHON_PATH.matcher(PythonUtility.getCommandOutput(cmd, projectDir));
            if (matcher.find()) {
                String endPath;
                if (Utilities.isWindows()) {
                    endPath = "\\Scripts\\python.exe";
                } else {
                    endPath = "/bin/python";
                }
                return String.format("%s%s", matcher.group(1), endPath);
            }
        } catch (IOException ex) {
            Exceptions.printStackTrace(ex);
        }
        return defaultPython;
    }

    public static File createProperties(Project project) {
        File toFile = Paths.get(project.getProjectDirectory().getPath())
                .resolve("nbproject").resolve("project.properties").toFile();
        if (!toFile.exists()) {
            try {
                FileUtils.createParentDirectories(toFile);
                toFile.createNewFile();
                return toFile;
            } catch (IOException ex) {
                Exceptions.printStackTrace(ex);
            }

        }
        return toFile;
    }

}
