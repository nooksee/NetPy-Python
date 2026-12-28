package org.netbeans.modules.python.options;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import org.netbeans.modules.python.PythonLspSettings;
import org.netbeans.modules.python.PythonUtility;
import org.openide.util.NbBundle.Messages;
import org.openide.util.NbPreferences;

/** One transactional store for the raw editor and the Editor options pages. */
@Messages({
    "CTL_PythonSettingsObject=Python language server settings must be a JSON object.",
    "CTL_PythonCompletionInCheckbox=Use the checkbox to change automatic completion.",
    "# {0} - conflicting JSON path",
    "CTL_PythonSettingsConflict=Settings changed elsewhere at {0}. Reopen the page or merge the raw text before applying.",
    "# {0} - JSON path with a non-object parent",
    "CTL_PythonSettingsPath=Cannot edit {0}: its parent is not a JSON object. Use Configs to resolve the custom value."
})
public final class PythonEditorSettings {
    private static final Object LOCK = new Object();
    private static final String AUTO_COMPLETION = "auto_pop_completion";
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final Path file;
    private final Preferences preferences;
    private final Consumer<String> publisher;
    private volatile Boolean automaticCompletion;

    private static final class DefaultStore {
        static final PythonEditorSettings INSTANCE = new PythonEditorSettings(
                PythonUtility.SETTINGS.toPath(), NbPreferences.root(), PythonSettingsPublisher::publish);
    }

    public static PythonEditorSettings getDefault() {
        return DefaultStore.INSTANCE;
    }

    PythonEditorSettings(Path file, Preferences preferences, Consumer<String> publisher) {
        this.file = file;
        this.preferences = preferences;
        this.publisher = publisher;
    }

    public static final class Snapshot {
        private final String text;
        private final ObjectNode values;

        private Snapshot(String text, ObjectNode values) {
            this.text = text;
            this.values = values;
        }

        public String text() { return text; }
        public ObjectNode values() { return values.deepCopy(); }
    }

    /** Raw Configs must display a damaged profile so the user can repair it. */
    public static final class RawSnapshot {
        private final String text;

        private RawSnapshot(String text) { this.text = text; }
        public String text() { return text; }
    }

    /** Configs edits the JSON and the checkbox as one draft of the same file. */
    record ConfigsDraft(RawSnapshot raw, String editorText, Boolean configured, boolean editable) {
        boolean completionSelected() {
            return configured == null || configured;
        }

        String textToSave(String edited, boolean selected) throws IOException {
            if (!editable) { return edited; } // Keep damaged text available for repair.
            if (editorText.equals(edited) && selected == completionSelected()) { return raw.text(); }
            ObjectNode values = object(edited);
            if (values.has(AUTO_COMPLETION)) {
                throw new IOException(Bundle.CTL_PythonCompletionInCheckbox());
            }
            if (configured != null || selected != completionSelected()) {
                values.put(AUTO_COMPLETION, selected);
            }
            return text(values);
        }
    }

    static ConfigsDraft configsDraft(RawSnapshot raw) {
        try {
            ObjectNode visible = object(raw.text());
            JsonNode value = visible.remove(AUTO_COMPLETION);
            if (value == null) { return new ConfigsDraft(raw, raw.text(), null, true); }
            if (value.isBoolean()) {
                return new ConfigsDraft(raw, text(visible), value.booleanValue(), true);
            }
        } catch (IOException ex) {
            // The raw editor must still expose malformed input for repair.
        }
        return new ConfigsDraft(raw, raw.text(), null, false);
    }

    /** Read the saved switch on first use; keep typing off the settings I/O path thereafter. */
    public boolean automaticCompletion() {
        Boolean current = automaticCompletion;
        if (current != null) { return current; }
        synchronized (LOCK) {
            if (automaticCompletion == null) {
                try {
                    JsonNode value = object(Files.readString(file)).path(AUTO_COMPLETION);
                    automaticCompletion = value.isMissingNode() ? true
                            : value.isBoolean() ? value.booleanValue() : preferences.getBoolean(AUTO_COMPLETION, true);
                } catch (IOException ex) {
                    automaticCompletion = preferences.getBoolean(AUTO_COMPLETION, true);
                }
            }
            return automaticCompletion;
        }
    }

    public RawSnapshot readRaw() throws IOException {
        synchronized (LOCK) {
            return new RawSnapshot(Files.readString(file));
        }
    }

    /** Repair invalid input only if the exact raw disk text is still the one loaded. */
    public RawSnapshot applyRaw(RawSnapshot base, String edited) throws IOException {
        Snapshot wanted = parse(edited); // Invalid corrections never mutate either store.
        synchronized (LOCK) {
            Snapshot validBase;
            try {
                validBase = parse(base.text);
            } catch (IOException invalidBase) {
                if (!Files.readString(file).equals(base.text)) {
                    throw new IOException(Bundle.CTL_PythonSettingsConflict("$"));
                }
                write(wanted);
                return new RawSnapshot(wanted.text);
            }
            // Valid profiles retain the same scoped, three-way merge as Editor pages.
            return new RawSnapshot(apply(validBase, edited).text);
        }
    }

    public Snapshot read() throws IOException {
        synchronized (LOCK) {
            return parse(Files.readString(file));
        }
    }

    private static ObjectNode object(String text) throws IOException {
        JsonNode node = JSON.readTree(text);
        if (!(node instanceof ObjectNode values)) {
            throw new IOException(Bundle.CTL_PythonSettingsObject());
        }
        return values;
    }

    public static Snapshot parse(String text) throws IOException {
        ObjectNode node = object(text);
        // pylsp accepts partial profiles. Validate supplied values without requiring
        // every sample/default key from the raw editor's historical schema.
        JsonNode schema;
        try (var input = PythonEditorSettings.class.getResourceAsStream("/org/netbeans/modules/python/schema.json")) {
            schema = JSON.readTree(input);
        }
        optional(schema);
        JsonSchema validator = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7).getSchema(schema);
        var errors = validator.validate(node);
        if (!errors.isEmpty()) {
            throw new IOException(errors.iterator().next().getMessage());
        }
        try {
            PythonLspSettings.payload(text); // Reject malformed plugin objects before any mutation.
        } catch (RuntimeException ex) {
            throw new IOException(ex.getMessage(), ex);
        }
        return new Snapshot(text, node);
    }

    private static void optional(JsonNode schema) {
        if (schema.isObject()) {
            ((ObjectNode) schema).remove("required");
        }
        schema.forEach(PythonEditorSettings::optional);
    }

    /** Change one supplied leaf, preserving every other value including unknown plugins. */
    static void set(ObjectNode values, Object value, String... path) throws IOException {
        ObjectNode parent = values;
        for (int i = 0; i < path.length - 1; i++) {
            JsonNode next = parent.get(path[i]);
            if (next == null) {
                next = parent.putObject(path[i]);
            }
            if (!(next instanceof ObjectNode)) {
                throw new IOException(Bundle.CTL_PythonSettingsPath(String.join(".", path)));
            }
            parent = (ObjectNode) next;
        }
        parent.set(path[path.length - 1], JSON.valueToTree(value));
    }

    static String text(ObjectNode values) throws IOException {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(values) + "\n";
    }

    /** Three-way leaf merge. A stale page cannot overwrite a competing edit to its keys. */
    public Snapshot apply(Snapshot base, String edited) throws IOException {
        Snapshot wanted = parse(edited);
        synchronized (LOCK) {
            Snapshot disk = read();
            List<List<String>> changes = new ArrayList<>();
            changes(base.values, wanted.values, List.of(), changes);
            ObjectNode merged = disk.values();
            for (List<String> path : changes) {
                JsonNode old = at(base.values, path), now = at(disk.values, path), next = at(wanted.values, path);
                if (!Objects.equals(old, now) && !Objects.equals(next, now)) {
                    throw new IOException(Bundle.CTL_PythonSettingsConflict(String.join(".", path)));
                }
                put(merged, path, next);
            }
            String saved = merged.equals(wanted.values) ? edited : text(merged);
            Snapshot result = parse(saved);
            if (!disk.values.equals(result.values)) {
                write(result);
            } else {
                // An explicit raw Apply can also repair the existing preference's agreement.
                rememberCompletion(result.values);
            }
            return result;
        }
    }

    /** Called under LOCK after validation and the applicable stale-input check. */
    private void write(Snapshot result) throws IOException {
        Path temporary = Files.createTempFile(file.toAbsolutePath().getParent(), "settings-", ".json.tmp");
        try {
            if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(temporary, Files.getPosixFilePermissions(file));
            }
            Files.writeString(temporary, result.text, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        rememberCompletion(result.values);
        publisher.accept(result.text);
    }

    private void rememberCompletion(ObjectNode values) {
        boolean enabled = values.path(AUTO_COMPLETION).asBoolean(true);
        preferences.putBoolean(AUTO_COMPLETION, enabled);
        automaticCompletion = enabled;
    }

    private static void changes(JsonNode before, JsonNode after, List<String> path, List<List<String>> result) {
        if (Objects.equals(before, after)) { return; }
        if (before != null && after != null && before.isObject() && after.isObject()) {
            var names = new LinkedHashSet<String>();
            before.fieldNames().forEachRemaining(names::add);
            after.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                var child = new ArrayList<>(path); child.add(name);
                changes(before.get(name), after.get(name), child, result);
            }
        } else if (before == null && after != null && after.isObject() && !after.isEmpty()) {
            after.fields().forEachRemaining(field -> {
                var child = new ArrayList<>(path); child.add(field.getKey());
                changes(null, field.getValue(), child, result);
            });
        } else {
            result.add(path);
        }
    }

    private static JsonNode at(JsonNode node, List<String> path) {
        for (String name : path) {
            if (node == null || !node.isObject()) { return null; }
            node = node.get(name);
        }
        return node;
    }

    private static void put(ObjectNode root, List<String> path, JsonNode value) throws IOException {
        ObjectNode parent = root;
        for (int i = 0; i < path.size() - 1; i++) {
            JsonNode next = parent.get(path.get(i));
            if (next == null) { next = parent.putObject(path.get(i)); }
            if (!(next instanceof ObjectNode)) {
                throw new IOException(Bundle.CTL_PythonSettingsConflict(String.join(".", path)));
            }
            parent = (ObjectNode) next;
        }
        String name = path.get(path.size() - 1);
        if (value == null) { parent.remove(name); } else { parent.set(name, value.deepCopy()); }
    }
}
