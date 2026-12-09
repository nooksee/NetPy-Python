package org.netbeans.modules.python.options;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class PythonHintsSettingsTest {
    @Test public void defaultSeverityEditsPreserveSpecificRulesAndOtherValues() throws Exception {
        var base = PythonEditorSettings.parse("{\"plugins\":{\"ruff\":{\"enabled\":true,\"severities\":{\"F821\":\"E\"},\"unknown\":23},\"other\":{\"answer\":42}}}");
        for (String code : List.of("E", "W", "I", "H")) {
            var next = PythonHintsSettings.edit(base, Map.of(), code);
            assertEquals(code, next.at("/plugins/ruff/severities/").asText());
            assertEquals("E", next.at("/plugins/ruff/severities/F821").asText());
            assertEquals(23, next.at("/plugins/ruff/unknown").asInt());
            assertEquals(42, next.at("/plugins/other/answer").asInt());
            var snapshot = PythonEditorSettings.parse(PythonEditorSettings.text(next));
            assertEquals(code, PythonHintsSettings.severity(PythonFormattingSettings.effective(snapshot)));
            var reset = PythonHintsSettings.edit(snapshot, Map.of(), "default");
            assertFalse(reset.at("/plugins/ruff/severities").has(""));
            assertEquals(base.values(), reset);
        }
    }

    @Test public void legacySeverityChoicePreservesEveryEffectiveEnableDefault() throws Exception {
        var base = PythonEditorSettings.parse("{\"plugins\":{\"pyflakes\":{\"enabled\":false}}}");
        var before = PythonFormattingSettings.effective(base);
        var changed = PythonHintsSettings.edit(base, Map.of(), "I");
        var after = PythonFormattingSettings.effective(PythonEditorSettings.parse(PythonEditorSettings.text(changed)));
        for (String tool : PythonHintsSettings.TOOLS) {
            assertEquals(tool, PythonFormattingSettings.enabled(before, tool, "pylsp_mypy".equals(tool)),
                    PythonFormattingSettings.enabled(after, tool, "pylsp_mypy".equals(tool)));
        }
        assertFalse(changed.at("/plugins/ruff/formatEnabled").asBoolean(true));
    }

    @Test public void enableEditsDoNotAlterSeverityOrRuffFormatterChoice() throws Exception {
        var base = PythonEditorSettings.parse("{\"plugins\":{\"ruff\":{\"enabled\":true,\"formatEnabled\":true,\"severities\":{\"\":\"W\",\"F\":\"E\"}},\"black\":{\"enabled\":false},\"pyflakes\":{\"enabled\":false}}}");
        var changed = PythonHintsSettings.edit(base, Map.of("pyflakes", true, "ruff", false), null);
        assertTrue(changed.at("/plugins/pyflakes/enabled").asBoolean());
        assertFalse(changed.at("/plugins/ruff/enabled").asBoolean());
        assertTrue(changed.at("/plugins/ruff/formatEnabled").asBoolean());
        assertEquals(base.values().at("/plugins/ruff/severities"), changed.at("/plugins/ruff/severities"));
        assertEquals("none", PythonFormattingSettings.formatter(PythonFormattingSettings.effective(
                PythonEditorSettings.parse(PythonEditorSettings.text(changed)))));
    }

    @Test public void opaqueValuesStayInConfigsAndScalarParentsRefuseEdits() throws Exception {
        var custom = PythonEditorSettings.parse("{\"plugins\":{\"ruff\":{\"severities\":{\"\":\"other\"}}}}");
        assertEquals("custom", PythonHintsSettings.severity(PythonFormattingSettings.effective(custom)));
        assertEquals(custom.values(), PythonHintsSettings.edit(custom, Map.of(), "custom"));
        var malformed = PythonEditorSettings.parse("{\"plugins\":{\"ruff\":{\"severities\":23}}}");
        assertEquals("custom", PythonHintsSettings.severity(PythonFormattingSettings.effective(malformed)));
        try { PythonHintsSettings.edit(malformed, Map.of(), "I"); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("severities")); }
        assertEquals(23, malformed.values().at("/plugins/ruff/severities").asInt());
    }
}
