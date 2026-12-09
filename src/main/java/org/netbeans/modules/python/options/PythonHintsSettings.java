package org.netbeans.modules.python.options;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Explicit hint edits share the same guarded store as Configs and Formatting. */
final class PythonHintsSettings {
    static final List<String> TOOLS = List.of("ruff", "pyflakes", "pycodestyle", "mccabe",
            "flake8", "pydocstyle", "pylint", "pylsp_mypy");
    static final List<String> SEVERITIES = List.of("default", "E", "W", "I", "H", "custom");

    private PythonHintsSettings() { }

    static String severity(JsonNode settings) {
        JsonNode rules = settings.path("plugins").path("ruff").get("severities");
        if (rules != null && !rules.isObject()) { return "custom"; }
        JsonNode value = rules == null ? null : rules.get("");
        if (value == null) { return "default"; }
        String code = value.asText();
        return value.isTextual() && List.of("E", "W", "I", "H").contains(code) ? code : "custom";
    }

    static ObjectNode edit(PythonEditorSettings.Snapshot base, Map<String, Boolean> enabled,
            String severity) throws IOException {
        ObjectNode values = base.values();
        JsonNode effective = PythonFormattingSettings.effective(base);
        if (!values.path("plugins").has("ruff") && (enabled.containsKey("ruff")
                || severity != null && List.of("E", "W", "I", "H").contains(severity))) {
            // Adding a Ruff object must not replace the legacy profile's defaults.
            PythonEditorSettings.set(values, false, "plugins", "ruff", "enabled");
            PythonEditorSettings.set(values, false, "plugins", "ruff", "formatEnabled");
            for (String tool : List.of("pyflakes", "pycodestyle", "mccabe")) {
                if (!values.path("plugins").path(tool).has("enabled")) {
                    PythonEditorSettings.set(values, PythonFormattingSettings.enabled(effective, tool, true),
                            "plugins", tool, "enabled");
                }
            }
        }
        for (var entry : enabled.entrySet()) {
            if (!TOOLS.contains(entry.getKey())) { throw new IOException("Unknown Python hint tool"); }
            if (PythonFormattingSettings.enabled(effective, entry.getKey(),
                    "pylsp_mypy".equals(entry.getKey())) != entry.getValue()) {
                // A first explicit Ruff choice retains the legacy format=false boundary.
                if ("ruff".equals(entry.getKey()) && !values.path("plugins").has("ruff")) {
                    PythonEditorSettings.set(values, false, "plugins", "ruff", "formatEnabled");
                }
                PythonEditorSettings.set(values, entry.getValue(), "plugins", entry.getKey(), "enabled");
            }
        }
        if (severity != null && !"custom".equals(severity)
                && !Objects.equals(severity(effective), severity)) {
            if (!SEVERITIES.contains(severity)) { throw new IOException("Unknown Ruff severity"); }
            if ("default".equals(severity)) {
                JsonNode rules = values.path("plugins").path("ruff").path("severities");
                if (!(rules instanceof ObjectNode)) {
                    throw new IOException("Use Configs to repair Ruff severities.");
                }
                ((ObjectNode) rules).remove("");
            } else {
                // An empty prefix supplies the default; more-specific rule prefixes win.
                PythonEditorSettings.set(values, severity, "plugins", "ruff", "severities", "");
            }
        }
        return values;
    }
}
