package org.netbeans.modules.python.options;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;
import java.util.prefs.AbstractPreferences;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.python.PythonLspSettings;
import static org.junit.Assert.*;

public class PythonEditorSettingsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Path file;
    private Preferences prefs;
    private final List<String> sent = new ArrayList<>();
    private PythonEditorSettings store;

    @Before public void setup() throws Exception {
        file = tmp.newFile("settings.json").toPath();
        prefs = new Memory(null, "").node("settings");
        store = new PythonEditorSettings(file, prefs, sent::add);
        Files.writeString(file, "{\"auto_pop_completion\":false,\"plugins\":{\"unknown\":{\"answer\":42},\"ruff\":{\"enabled\":true,\"formatEnabled\":true}}}");
    }
    @After public void cleanup() throws Exception { prefs.removeNode(); }

    private PythonEditorSettings.Snapshot edit(PythonEditorSettings.Snapshot base, Object value, String... path) throws Exception {
        ObjectNode values = base.values(); PythonEditorSettings.set(values, value, path);
        return store.apply(base, PythonEditorSettings.text(values));
    }

    @Test public void disjointStalePagesMergeUnknownKeysAndInterpreterValues() throws Exception {
        Files.writeString(file, "{\"plugins\":{\"jedi\":{\"environment\":\"/synthetic/project/.venv\"},\"unknown\":{\"path\":\"untouched\"}}}");
        var a = store.read(); var b = store.read();
        edit(a, 99, "plugins", "black", "line_length");
        edit(b, true, "plugins", "pyflakes", "enabled");
        var result = store.read().values();
        assertEquals(99, result.at("/plugins/black/line_length").intValue());
        assertTrue(result.at("/plugins/pyflakes/enabled").booleanValue());
        assertEquals("/synthetic/project/.venv", result.at("/plugins/jedi/environment").textValue());
        assertEquals("untouched", result.at("/plugins/unknown/path").textValue());
        assertEquals(2, sent.size());
    }

    @Test public void staleRawTextMergesAnUnrelatedPageEdit() throws Exception {
        var raw = store.read();
        edit(store.read(), 92, "plugins", "ruff", "lineLength");
        String text = raw.text().replace("42", "43");
        var merged = store.apply(raw, text);
        assertEquals(92, merged.values().at("/plugins/ruff/lineLength").intValue());
        assertEquals(43, merged.values().at("/plugins/unknown/answer").intValue());
    }

    @Test public void conflictingRawTextIsRefusedWithoutAnyMutationOrPublication() throws Exception {
        var raw = store.read();
        edit(store.read(), 7, "plugins", "unknown", "answer");
        String disk = Files.readString(file); int count = sent.size();
        try { store.apply(raw, raw.text().replace("42", "43")); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("plugins.unknown.answer")); }
        assertEquals(disk, Files.readString(file)); assertEquals(count, sent.size());
        assertTrue(raw.text().contains("42"));
    }

    @Test public void aParentDeletionConflictsWithAnInterveningChildEdit() throws Exception {
        var raw = store.read(); ObjectNode remove = raw.values(); ((ObjectNode) remove.get("plugins")).remove("unknown");
        edit(store.read(), 8, "plugins", "unknown", "answer");
        try { store.apply(raw, PythonEditorSettings.text(remove)); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("plugins.unknown")); }
        assertEquals(8, store.read().values().at("/plugins/unknown/answer").intValue());
    }

    @Test public void duplicateOrMalformedOrWrongTypedInputChangesNoStore() throws Exception {
        String before = Files.readString(file); prefs.putBoolean("auto_pop_completion", false);
        for (String invalid : List.of("{", "[]", "null", "{} {}", "{\"plugins\":null}",
                "{\"auto_pop_completion\":\"yes\"}", "{\"plugins\":{\"black\":{\"line_length\":\"wide\"}}}",
                "{\"auto_pop_completion\":true,\"auto_pop_completion\":false}")) {
            try { store.apply(store.read(), invalid); fail(invalid); } catch (IOException expected) { }
            assertEquals(before, Files.readString(file)); assertFalse(prefs.getBoolean("auto_pop_completion", true));
            assertTrue(sent.isEmpty());
        }
    }

    @Test public void explicitTrueAndFalseSynchronizeOnlyTheExistingPreference() throws Exception {
        for (boolean value : List.of(true, false)) {
            var saved = edit(store.read(), value, "auto_pop_completion");
            assertEquals(value, prefs.getBoolean("auto_pop_completion", !value));
            assertEquals(value, saved.values().get("auto_pop_completion").booleanValue());
            assertFalse(((Map<?, ?>) PythonLspSettings.payload(saved.text()).get("pylsp")).containsKey("auto_pop_completion"));
        }
    }

    @Test public void omittedCompletionRetainsRawConfigsTrueFallbackWithoutInventingAJsonKey() throws Exception {
        Files.writeString(file, "{}"); prefs.putBoolean("auto_pop_completion", false);
        var result = edit(store.read(), false, "plugins", "black", "enabled");
        assertTrue(prefs.getBoolean("auto_pop_completion", false));
        assertFalse(result.values().has("auto_pop_completion"));
    }

    @Test public void freshBundledAndAbsentSettingsDefaultToAutomaticCompletion() throws Exception {
        var json = new ObjectMapper();
        try (var settings = getClass().getResourceAsStream("/org/netbeans/modules/python/settings.json");
                var schema = getClass().getResourceAsStream("/org/netbeans/modules/python/schema.json")) {
            assertTrue(json.readTree(settings).path("auto_pop_completion").booleanValue());
            assertTrue(json.readTree(schema).at("/properties/auto_pop_completion/default").booleanValue());
        }
        Files.writeString(file, "{}");
        prefs.putBoolean("auto_pop_completion", false);
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        assertTrue(draft.completionSelected());
        assertTrue(store.automaticCompletion());
        assertFalse(store.read().values().has("auto_pop_completion"));
        assertTrue(sent.isEmpty());
    }

    @Test public void savedBooleansWinOverTheOldPreferenceWithoutWritingOnOpen() throws Exception {
        for (boolean value : List.of(false, true)) {
            String saved = "{\"auto_pop_completion\":" + value + "}";
            Files.writeString(file, saved);
            prefs.putBoolean("auto_pop_completion", !value);
            var reopened = new PythonEditorSettings(file, prefs, sent::add);
            assertEquals(value, reopened.automaticCompletion());
            assertEquals(value, PythonEditorSettings.configsDraft(reopened.readRaw()).completionSelected());
            assertEquals(saved, Files.readString(file));
            assertEquals(!value, prefs.getBoolean("auto_pop_completion", value));
        }
        assertTrue(sent.isEmpty());
    }

    @Test public void checkboxAndRawEditsUseTheSameTransactionAndKeepProviderPayload() throws Exception {
        assertFalse(store.automaticCompletion());
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        assertFalse(draft.editorText().contains("auto_pop_completion"));
        String before = Files.readString(file);
        String staged = draft.textToSave(draft.editorText(), true);
        assertEquals(before, Files.readString(file));
        assertFalse(store.automaticCompletion());
        assertTrue(sent.isEmpty());
        store.applyRaw(draft.raw(), staged);
        assertTrue(store.automaticCompletion());
        assertEquals(PythonLspSettings.payload(before), PythonLspSettings.payload(Files.readString(file)));
        assertEquals(1, sent.size());
        var reopened = new PythonEditorSettings(file, prefs, sent::add);
        assertTrue(reopened.automaticCompletion());
        draft = PythonEditorSettings.configsDraft(reopened.readRaw());
        reopened.applyRaw(draft.raw(), draft.textToSave(draft.editorText().replace("42", "43"), false));
        assertFalse(reopened.automaticCompletion());
        assertEquals(43, reopened.read().values().at("/plugins/unknown/answer").intValue());
    }

    @Test public void uncheckedChangeCannotBeSmuggledThroughProjectedJson() throws Exception {
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        try { draft.textToSave("{\"auto_pop_completion\":true}", false); fail(); }
        catch (IOException ex) { assertTrue(ex.getMessage().contains("checkbox")); }
        assertFalse(store.automaticCompletion());
        assertTrue(sent.isEmpty());
    }

    @Test public void unchangedCheckboxDoesNotOverwriteACompetingSave() throws Exception {
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        edit(store.read(), true, "auto_pop_completion");
        store.applyRaw(draft.raw(), draft.textToSave(draft.editorText().replace("42", "43"), false));
        assertTrue(store.automaticCompletion());
        assertEquals(43, store.read().values().at("/plugins/unknown/answer").intValue());
    }

    @Test public void configsProjectionLeavesTheMissingValueMissingWhenRawTextChanges() throws Exception {
        Files.writeString(file, "{\"unknown\":2}");
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        assertTrue(draft.completionSelected());
        store.applyRaw(draft.raw(), draft.textToSave("{\"unknown\":3}", true));
        assertTrue(store.automaticCompletion());
        assertFalse(store.read().values().has("auto_pop_completion"));
    }

    @Test public void damagedCompletionValueCanStillBeRepairedAsRawText() throws Exception {
        String malformed = "{\"auto_pop_completion\":\"bad\",\"unknown\":17}";
        Files.writeString(file, malformed);
        var draft = PythonEditorSettings.configsDraft(store.readRaw());
        assertFalse(draft.editable());
        assertEquals(malformed, draft.editorText());
        var fixed = store.applyRaw(draft.raw(), draft.textToSave(malformed.replace("\"bad\"", "false"), true));
        assertTrue(PythonEditorSettings.configsDraft(fixed).editable());
        assertFalse(store.automaticCompletion());
        assertEquals(17, store.read().values().get("unknown").intValue());
    }

    @Test public void readingAndPreparingAnEditDoNotApplyIt() throws Exception {
        var base = store.read(); String before = Files.readString(file);
        PythonFormattingSettings.edit(base, "black", 100, 2, true);
        assertEquals(before, Files.readString(file)); assertTrue(sent.isEmpty());
        assertNull(prefs.get("auto_pop_completion", null));
    }

    @Test public void twoConcurrentDisjointAppliesAreSerialized() throws Exception {
        var a = store.read(); var b = store.read(); var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { gate.await(); edit(a, 91, "plugins", "ruff", "lineLength"); return null; });
            var second = pool.submit(() -> { gate.await(); edit(b, true, "plugins", "pyflakes", "enabled"); return null; });
            gate.countDown(); first.get(5, TimeUnit.SECONDS); second.get(5, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        assertEquals(91, store.read().values().at("/plugins/ruff/lineLength").intValue());
        assertTrue(store.read().values().at("/plugins/pyflakes/enabled").booleanValue());
        assertEquals(2, sent.size());
    }

    @Test public void anUneditedRawApplyCannotEraseNewerValuesOrPublishThemAgain() throws Exception {
        var old = store.read(); edit(store.read(), 5, "plugins", "unknown", "answer");
        assertEquals(5, store.apply(old, old.text()).values().at("/plugins/unknown/answer").intValue());
        assertEquals(1, sent.size());
    }

    @Test public void explicitBlackDisablesOtherFormattersAndPreservesRuffLint() throws Exception {
        var base = store.read(); var values = PythonFormattingSettings.edit(base, "black", 97, 2, true);
        store.apply(base, PythonEditorSettings.text(values)); var result = store.read().values();
        assertTrue(result.at("/plugins/black/enabled").booleanValue());
        assertEquals(97, result.at("/plugins/black/line_length").intValue());
        assertEquals(2, result.at("/plugins/pycodestyle/indentSize").intValue());
        assertTrue(result.at("/plugins/ruff/enabled").booleanValue());
        assertFalse(result.at("/plugins/ruff/formatEnabled").booleanValue());
        for (String name : List.of("autopep8", "yapf")) { assertFalse(result.at("/plugins/" + name + "/enabled").booleanValue()); }
        assertTrue(result.at("/plugins/isort/enabled").booleanValue());
        assertEquals(42, result.at("/plugins/unknown/answer").intValue());
    }

    @Test public void ruffSortingUsesItsFormatHookAndPreservesOtherFixRules() throws Exception {
        Files.writeString(file, "{\"plugins\":{\"ruff\":{\"enabled\":false,\"format\":[\"UP\",\"I001\"]}}}");
        var base = store.read(); var values = PythonFormattingSettings.edit(base, "ruff", 78, null, true);
        assertEquals("[\"UP\",\"I\"]", values.at("/plugins/ruff/format").toString());
        assertTrue(values.at("/plugins/ruff/enabled").booleanValue());
        assertFalse(values.at("/plugins/isort/enabled").booleanValue());
        assertEquals(78, values.at("/plugins/ruff/lineLength").intValue());
        var applied = store.apply(base, PythonEditorSettings.text(values));
        var off = PythonFormattingSettings.edit(applied, null, null, null, false);
        assertEquals("[\"UP\"]", off.at("/plugins/ruff/format").toString());
    }

    @Test public void legacyBlackChoiceDoesNotEnableRuffLintAndCustomValuesRemainHonest() throws Exception {
        var legacy = PythonEditorSettings.parse("{\"plugins\":{\"black\":{\"enabled\":true}}}");
        assertEquals("black", PythonFormattingSettings.formatter(PythonFormattingSettings.effective(legacy)));
        var selected = PythonFormattingSettings.edit(legacy, "black", null, null, null);
        assertFalse(selected.at("/plugins/ruff/enabled").booleanValue());
        var custom = PythonEditorSettings.parse("{\"plugins\":{\"autopep8\":{\"enabled\":true}}}");
        assertEquals("custom", PythonFormattingSettings.formatter(PythonFormattingSettings.effective(custom)));
        assertEquals(custom.values(), PythonFormattingSettings.edit(custom, null, null, null, null));
    }

    @Test public void reloadingTheSameCanonicalFileRecoversAppliedValues() throws Exception {
        edit(store.read(), 123, "plugins", "black", "line_length");
        var reopened = new PythonEditorSettings(file, prefs, sent::add);
        assertEquals(123, reopened.read().values().at("/plugins/black/line_length").intValue());
        try (var siblings = Files.list(file.getParent())) {
            assertEquals(List.of("settings.json"), siblings.map(path -> path.getFileName().toString()).sorted().toList());
        }
    }
    @Test public void rawConfigsCanReadAndRepairAnUnchangedMalformedProfile() throws Exception {
        for (String broken : List.of("{", "{\"plugins\":null}", "{\"auto_pop_completion\":\"yes\"}")) {
            Files.writeString(file, broken); sent.clear(); prefs.putBoolean("auto_pop_completion", false);
            var raw = store.readRaw();
            assertEquals(broken, raw.text());
            assertEquals(broken, Files.readString(file)); assertTrue(sent.isEmpty());
            String repaired = "{\"auto_pop_completion\":true,\"unknown\":{\"preserved\":23}}";
            assertEquals(repaired, store.applyRaw(raw, repaired).text());
            assertEquals(repaired, Files.readString(file));
            assertTrue(prefs.getBoolean("auto_pop_completion", false)); assertEquals(List.of(repaired), sent);
            assertEquals(23, store.read().values().at("/unknown/preserved").intValue());
        }
    }

    @Test public void rawRepairRefusesAnyInterveningWriteAndPublishesNothing() throws Exception {
        for (String competing : List.of("{ ", "{\"different\":true}", "{}")) {
            Files.writeString(file, "{"); var raw = store.readRaw();
            Files.writeString(file, competing); prefs.putBoolean("auto_pop_completion", false);
            try { store.applyRaw(raw, "{\"auto_pop_completion\":true}"); fail(); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("$")); }
            assertEquals(competing, Files.readString(file)); assertTrue(sent.isEmpty());
            assertFalse(prefs.getBoolean("auto_pop_completion", true));
        }
    }

    @Test public void anInvalidRawCorrectionLeavesMalformedDiskAndPreferencesUntouched() throws Exception {
        Files.writeString(file, "{\"broken\":"); var raw = store.readRaw();
        for (String correction : List.of("{", "null", "{\"auto_pop_completion\":\"yes\"}")) {
            try { store.applyRaw(raw, correction); fail(correction); } catch (IOException expected) { }
            assertEquals(raw.text(), Files.readString(file)); assertTrue(sent.isEmpty());
            assertNull(prefs.get("auto_pop_completion", null));
        }
    }

    @Test public void validRawSnapshotsStillMergeOnlyExplicitEdits() throws Exception {
        var raw = store.readRaw(); edit(store.read(), 92, "plugins", "ruff", "lineLength");
        var saved = store.applyRaw(raw, raw.text().replace("42", "43"));
        assertEquals(92, PythonEditorSettings.parse(saved.text()).values().at("/plugins/ruff/lineLength").intValue());
        assertEquals(43, store.read().values().at("/plugins/unknown/answer").intValue());
        int count = sent.size(); store.applyRaw(store.readRaw(), saved.text()); assertEquals(count, sent.size());
    }

    /** Each test owns its entire preference tree; JVM and NetBeans roots are never used. */
    private static final class Memory extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<>();
        private final Map<String, Memory> children = new HashMap<>();

        Memory(Memory parent, String name) { super(parent, name); }
        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { values.clear(); }
        @Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
        @Override protected String[] childrenNamesSpi() { return children.keySet().toArray(String[]::new); }
        @Override protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, child -> new Memory(this, child));
        }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }

}
