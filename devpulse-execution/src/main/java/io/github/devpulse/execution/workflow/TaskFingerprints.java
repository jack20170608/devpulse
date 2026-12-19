package io.github.devpulse.execution.workflow;

import com.typesafe.config.ConfigObject;
import com.typesafe.config.ConfigRenderOptions;
import com.typesafe.config.ConfigValueFactory;
import io.github.devpulse.storage.jdbi.ContentHash;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class TaskFingerprints {
    private TaskFingerprints() {}

    static String of(
            ConfigObject source,
            Map<String, Object> globals,
            Map<String, Object> locals,
            Set<String> references) {
        var vars = new LinkedHashMap<String, Object>();
        for (var key : references) {
            var scope = locals.containsKey(key) ? locals : globals;
            if (scope.containsKey(key)) vars.put(key, scope.get(key));
        }
        // Hash the validated definition, without presentation or shadowed/unused variables.
        var definition = source.withoutKey("name").withoutKey("tags");
        definition = sortedList(definition, "needs");
        definition = sortedList(definition, "outputs");
        definition = definition.withValue("vars", ConfigValueFactory.fromMap(vars));
        var text = "L2:" + definition.render(ConfigRenderOptions.concise());
        return ContentHash.sha256(text);
    }

    /** Declaration order of edges and outputs is scheduling metadata, not execution identity. */
    private static ConfigObject sortedList(ConfigObject source, String key) {
        if (!source.containsKey(key)) return source;
        var values = source.toConfig().getStringList(key);
        return source.withValue(
                key, ConfigValueFactory.fromIterable(values.stream().distinct().sorted().toList()));
    }
}
