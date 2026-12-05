package org.netbeans.modules.python;

import com.google.common.reflect.TypeToken;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.ToNumberPolicy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.openide.util.NbBundle;

/** The two configuration senders share a payload, never a second saved settings file. */
public final class PythonLspSettings {

    private PythonLspSettings() {
    }

    /** Keep pre-Ruff defaults for a saved profile with no Ruff entry. Explicit choices win. */
    public static Map<String, Object> payload(String json) {
        Gson gson = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.BIG_DECIMAL).create();
        Map<String, Object> settings = gson.fromJson(json, new TypeToken<HashMap<String, Object>>() { }.getType());
        if (settings == null) {
            return null;
        }
        Map<String, Object> plugins = object(settings, "plugins");
        if (!plugins.containsKey("ruff")) {
            plugins.put("ruff", Map.of("enabled", false));
            for (String name : List.of("pyflakes", "pycodestyle", "mccabe")) {
                Map<String, Object> plugin = object(plugins, name);
                if (!plugin.containsKey("enabled")) {
                    plugin.put("enabled", true);
                }
            }
        }
        settings.remove("auto_pop_completion");
        return Map.of("pylsp", settings);
    }

    @NbBundle.Messages("CTL_InvalidPluginSettings=Language server plugin settings must be JSON objects.")
    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Map<String, Object> parent, String name) {
        if (!parent.containsKey(name)) {
            Map<String, Object> value = new HashMap<>();
            parent.put(name, value);
            return value;
        }
        Object value = parent.get(name);
        if (!(value instanceof Map)) {
            throw new JsonParseException(Bundle.CTL_InvalidPluginSettings());
        }
        return (Map<String, Object>) value;
    }
}
