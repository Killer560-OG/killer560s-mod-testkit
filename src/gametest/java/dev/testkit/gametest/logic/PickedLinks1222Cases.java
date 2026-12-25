package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.classfile.ClassFile;
import java.lang.classfile.MethodModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 1222-logic-picked-links: every class of the mod links with only what its own module requires in the jar.
 *
 * <p>The JVM verifies a whole class when it links it, and where that class hands an X over as another type (a lambda that
 * returns {@code new XScreen(..)} as a Screen) it loads X for that. In a jar picked without X's module such a class is dead,
 * whatever it asks Modules.installed. So each module's classes are linked in a {@link PickedLoader} that holds that module
 * alone with what it requires. Static initializers are taken out first: nothing of the copies runs.
 */
final class PickedLinks1222Cases {

    static final String NAME = "1222-logic-picked-links";
    /** Core classes FeatureHooks only loads when that library is in the jar. */
    private static final Map<String, String> BEHIND = Map.of("FeatureDungeonHooks", "lib-dungeon", "FeatureSimHost", "lib-dungeon");

    private PickedLinks1222Cases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (PickedLoader.cannot() != null) {
            Scenario.skipped(NAME, PickedLoader.cannot());
            return;
        }
        LogicCase.runOffClient(ctx, NAME, PickedLinks1222Cases::links);
    }

    private static void links(LogicCase c) throws Exception {
        List<JsonObject> rows = new ArrayList<>();
        PickedJarCases.json(PickedJarCases.ownJar(), "killer560smod/module-catalog.json").getAsJsonArray("modules")
                .forEach(e -> rows.add(e.getAsJsonObject()));
        List<String> always = rows.stream().filter(r -> r.has("always") && r.get("always").getAsBoolean())
                .map(r -> r.get("id").getAsString()).toList();
        Object modules = Mod.staticCall("modules.pack.ModuleSet", "of", rows);
        Map<String, Map<String, byte[]>> own = new TreeMap<>();
        PickedLoader.read(PickedJarCases.ownJar()).forEach((name, bytes) -> {
            if (name.endsWith(".class")) {
                String rel = name.substring(PickedLoader.CLASSES.length(), name.length() - 6);
                String behind = BEHIND.get(rel.split("\\$")[0]);
                String id = behind != null ? behind : (String) Mod.call(modules, "ownerOfClass", rel);
                own.computeIfAbsent(id, k -> new TreeMap<>()).put(name, still(bytes));
            }
        });
        List<String> bad = new ArrayList<>();
        int linked = 0;
        for (var module : own.entrySet()) {
            List<String> pick = new ArrayList<>(always);
            pick.add(module.getKey());
            Map<String, byte[]> files = new HashMap<>();
            for (Object id : (List<?>) Mod.call(modules, "closure", pick, new ArrayList<String>())) {
                files.putAll(own.getOrDefault(id, Map.of()));
            }
            PickedLoader loader = new PickedLoader(files);
            for (String name : module.getValue().keySet()) {
                if (name.contains("/mixin/")) {
                    continue;
                }
                try {
                    Class.forName(name.substring(0, name.length() - 6).replace('/', '.'), true, loader);
                    linked++;
                } catch (LinkageError | ClassNotFoundException e) {
                    String why = LogicCase.rootCause(e);
                    if (why.contains(Mod.ROOT)) {
                        bad.add(name.substring(PickedLoader.CLASSES.length(), name.length() - 6) + " in a jar of " + module.getKey() + ": " + why);
                    }
                }
            }
        }
        c.check("every class links without the modules its own does not require", bad.isEmpty(), bad.size() + ", " + bad.stream().limit(8).toList());
        c.check("the classes were linked", own.size() > 100 && linked > 4000, own.size() + " modules, " + linked + " classes");
        c.note(linked + " classes of " + own.size() + " modules linked");
    }

    private static byte[] still(byte[] b) {
        ClassFile cf = ClassFile.of();
        return cf.transformClass(cf.parse(b), (out, e) -> {
            if (!(e instanceof MethodModel m && m.methodName().equalsString("<clinit>"))) {
                out.with(e);
            }
        });
    }
}
