package org.netbeans.modules.python.options;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.netbeans.modules.python.PythonLspSettings;

/** Maps explicit UI edits to the installed pylsp backends' actual keys. */
final class PythonFormattingSettings {
    private PythonFormattingSettings() { }

    static ObjectNode effective(PythonEditorSettings.Snapshot settings) {
        return new ObjectMapper().valueToTree(PythonLspSettings.payload(settings.text()).get("pylsp"));
    }

    static boolean enabled(JsonNode settings, String plugin, boolean fallback) {
        return settings.path("plugins").path(plugin).path("enabled").asBoolean(fallback);
    }

    static String formatter(JsonNode settings) {
        boolean ruff = enabled(settings, "ruff", true)
                && settings.path("plugins").path("ruff").path("formatEnabled").asBoolean(true);
        boolean black = enabled(settings, "black", true);
        if (enabled(settings, "autopep8", false) || enabled(settings, "yapf", false) || (ruff && black)) {
            return "custom";
        }
        return ruff ? "ruff" : black ? "black" : "none";
    }

    static int lineLength(JsonNode settings, String formatter) {
        return settings.path("plugins").path(formatter).path("black".equals(formatter) ? "line_length" : "lineLength")
                .asInt(88);
    }

    static boolean sort(JsonNode settings, String formatter) {
        if (enabled(settings, "isort", true)) { return true; }
        if ("ruff".equals(formatter)) {
            for (JsonNode rule : settings.path("plugins").path("ruff").path("format")) {
                if (rule.asText().startsWith("I")) { return true; }
            }
        }
        return false;
    }

    static ObjectNode edit(PythonEditorSettings.Snapshot base, String formatter, Integer line,
            Integer indent, Boolean sort) throws IOException {
        ObjectNode values = base.values();
        if (formatter != null && !"custom".equals(formatter)) {
            PythonEditorSettings.set(values, "black".equals(formatter), "plugins", "black", "enabled");
            PythonEditorSettings.set(values, "ruff".equals(formatter), "plugins", "ruff", "formatEnabled");
            if ("ruff".equals(formatter)) {
                // Ruff's plugin switch also controls linting. This is an explicit
                // formatter choice; the UI explains the shared switch.
                PythonEditorSettings.set(values, true, "plugins", "ruff", "enabled");
            } else if (!values.path("plugins").has("ruff") || !base.values().path("plugins").has("ruff")) {
                // Creating formatEnabled in a legacy profile must not opt into Ruff lint.
                PythonEditorSettings.set(values, false, "plugins", "ruff", "enabled");
            }
            PythonEditorSettings.set(values, false, "plugins", "autopep8", "enabled");
            PythonEditorSettings.set(values, false, "plugins", "yapf", "enabled");
        }
        String active = formatter == null ? formatter(effective(base)) : formatter;
        if (line != null && ("ruff".equals(active) || "black".equals(active))) {
            PythonEditorSettings.set(values, line, "plugins", active, "black".equals(active) ? "line_length" : "lineLength");
        }
        if (indent != null) {
            PythonEditorSettings.set(values, indent, "plugins", "pycodestyle", "indentSize");
        }
        if (sort != null && !"custom".equals(active)) {
            PythonEditorSettings.set(values, sort && !"ruff".equals(active), "plugins", "isort", "enabled");
            if ("ruff".equals(active)) {
                List<String> rules = new ArrayList<>();
                for (JsonNode rule : values.path("plugins").path("ruff").path("format")) {
                    if (!rule.asText().startsWith("I")) { rules.add(rule.asText()); }
                }
                if (sort) { rules.add("I"); }
                PythonEditorSettings.set(values, rules, "plugins", "ruff", "format");
            }
        }
        return values;
    }
}
