package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * modsplit-d34-1213: a jar built from a pick of modules (D3 Auto Update, D4 Change Features).
 *
 * <pre>
 * 1213-logic-picked-update        FULL jar: this jar served as the signed release; a picked request stages a small jar of
 *                                 exactly the pick (never the full jar), offers only modules newer than its build, drops
 *                                 and names a module the release lacks, is not fetched twice, and adds and removes
 *                                 modules from the kept release jar and from a picked jar with no download
 * 1213-logic-picked-full-jar      FULL jar: no pick, no Add More Modules row, the update request carries no picks
 * 1213-logic-picked-boot          PICKED jar: holds exactly the closure of its picks, each picked module registered,
 *                                 an unpicked one absent
 * 1213-ui-picked-change-features  PICKED jar with Zoom: the Auto Update card shows Add More Modules and Tell Me About New
 *                                 Features; the screen lists Zoom ticked; unticking it stages a jar without Zoom (no
 *                                 download); adding a feature downloads the release and stages a jar with it
 * 1213-logic-jar-has-updater      ANY jar: holds the updater and shows its card; the smallest jar it can cut (and, on a
 *                                 picked jar given build/k560-full-source.jar, the jar its update stages) holds it too
 * </pre>
 * The staged jars are copied to the testkit's {@code build/k560-picked-out/} so a second run can boot them ("after a
 * restart"); 1213-ui-picked-change-features serves {@code build/k560-full-source.jar} as the release.
 */
final class PickedJarCases {

    static final String UPDATE = "1213-logic-picked-update";
    static final String FULL = "1213-logic-picked-full-jar";
    static final String BOOT = "1213-logic-picked-boot";
    static final String SCREEN = "1213-ui-picked-change-features";
    static final String UPDATER = "1213-logic-jar-has-updater";
    static final String MARKER = "1214-ui-picked-ignores-marker";
    /** What a jar needs to update itself: without any one of these, a player's build is stuck on the day it was made. */
    private static final List<String> UPDATER_FILES = List.of("com/killer560/hub/autoupdate/AutoUpdateFeature.class",
            "com/killer560/hub/autoupdate/AutoUpdater.class", "com/killer560/hub/autoupdate/SwapHelper.class",
            "com/killer560/hub/autoupdate/BuildInfo.class", "com/killer560/hub/gui/tab/AutoUpdateTab.class",
            "killer560smod-build.properties");
    private static final String UPD = "autoupdate.AutoUpdater";
    static final String FOLLOWS = "1224-logic-picked-follows-beta";

    private PickedJarCases() {
    }

    static void run(ClientGameTestContext ctx) {
        LogicCase.runOffClient(ctx, UPDATER, c -> updater(ctx, c));
        boolean full = !Mod.has("modules.Modules") || (Boolean) Mod.staticCall("modules.Modules", "full");
        if (full) {
            skipped(BOOT, "needs a jar built from a pick of modules");
            skipped(SCREEN, "needs a jar built from a pick of modules with Zoom (mod build -Pmodules=zoom)");
            skipped(MARKER, "needs a jar built from a pick of modules with Zoom (mod build -Pmodules=zoom)");
            skipped(FOLLOWS, "needs a jar built from a pick of modules");
            LogicCase.runOffClient(ctx, UPDATE, PickedJarCases::update);
            LogicCase.run(ctx, FULL, PickedJarCases::fullJar);
            return;
        }
        skipped(UPDATE, "needs the full jar");
        skipped(FULL, "needs the full jar");
        LogicCase.run(ctx, BOOT, PickedJarCases::boot);
        LogicCase.runOffClient(ctx, FOLLOWS, PickedJarCases::follows);
        if (!pickedZoom()) {
            skipped(SCREEN, "needs a jar built from Zoom alone (mod build -Pmodules=zoom)");
            skipped(MARKER, "needs a jar built from Zoom alone (mod build -Pmodules=zoom)");
            return;
        }
        LogicCase.runOffClient(ctx, SCREEN, c -> screen(ctx, c));
        LogicCase.runOffClient(ctx, MARKER, c -> marker(ctx, c));
    }

    /** By the jar's own list, else its file name: a jar from before picks were recorded must still run (and fail) the screen case. */
    private static boolean pickedZoom() {
        try {
            JsonObject inst = json(ownJar(), "killer560smod/installed-modules.json");
            return inst.has("picked") ? "[\"zoom\"]".equals(String.valueOf(inst.get("picked")))
                    : ownJar().getFileName().toString().contains("-only-zoom");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void skipped(String name, String why) {
        if (!Scenario.skip(name)) {
            Scenario.skipped(name, why);
        }
    }

    static Path ownJar() {
        return FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow().getOrigin().getPaths().get(0);
    }

    static JsonObject json(Path jar, String name) throws Exception {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            ZipEntry e = z.getEntry(name);
            return e == null ? null
                    : JsonParser.parseString(new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static boolean has(Path jar, String name) throws Exception {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            return z.getEntry(name) != null;
        }
    }

    static Set<String> ids(JsonObject installed) {
        return new TreeSet<>(installed.getAsJsonObject("modules").keySet());
    }

    static String mc() {
        return (String) Mod.staticCall("autoupdate.BuildInfo", "minecraft");
    }

    static String variant() {
        return (String) Mod.staticCall("autoupdate.BuildInfo", "variant");
    }

    static Path stagedJar(Path staging) throws Exception {
        try (var s = Files.list(staging)) {
            return s.filter(p -> p.getFileName().toString().contains("-picked-") && p.toString().endsWith(".jar"))
                    .findFirst().orElse(null);
        }
    }

    /** The testkit's build folder (the game folder build/run/clientGameTest is wiped at every start). */
    static Path buildDir() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().getParent().getParent();
    }

    static Path out() throws Exception {
        Path dir = buildDir().resolve("k560-picked-out");
        Files.createDirectories(dir);
        return dir;
    }

    /** The entrypoints and mixin configs a jar's fabric.mod.json names all exist in it. */
    static void sound(LogicCase c, String what, Path jar) throws Exception {
        JsonObject mod = json(jar, "fabric.mod.json");
        List<String> missing = new ArrayList<>();
        JsonElement eps = mod.getAsJsonObject("entrypoints").get("killer560smod:module");
        if (eps instanceof JsonArray a) {
            for (JsonElement e : a) {
                String cls = e.getAsString().replace('.', '/') + ".class";
                if (!has(jar, cls)) {
                    missing.add(cls);
                }
            }
        }
        for (JsonElement e : mod.getAsJsonArray("mixins")) {
            String cfg = e.isJsonObject() ? e.getAsJsonObject().get("config").getAsString() : e.getAsString();
            if (!has(jar, cfg)) {
                missing.add(cfg);
            }
        }
        c.eq(what + ": every module entrypoint and mixin config it names is in it", List.of(), missing);
    }

    // ---- 1224-logic-picked-follows-beta ---------------------------------------------------------------------------

    /** The launch check's own request, against releases as published; build/k560-full-source.jar is what they serve. */
    private static void follows(LogicCase c) throws Exception {
        Path source = buildDir().resolve("k560-full-source.jar");
        c.check("the full jar to serve as the releases is there", Files.isRegularFile(source), String.valueOf(source));
        if (!Files.isRegularFile(source)) {
            return;
        }
        byte[] full = Files.readAllBytes(source);
        String asset = AutoUpdateCases.jarName(mc(), variant());
        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        Path config = staging.resolveSibling("killer560smod-autoupdate.json");
        byte[] saved = Files.exists(config) ? Files.readAllBytes(config) : null;
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            AutoUpdateCases.Release old = new AutoUpdateCases.Release("v1.1.0", false, 21);
            old.jars.clear();
            old.jars.put("killer560smod-1.1.0-cheat.jar", AutoUpdateCases.Release.bytes(new java.util.Random(21)));
            old.publish(f);
            AutoUpdateCases.Release beta = new AutoUpdateCases.Release("dev-latest", true, 22);
            beta.jars.put(asset, full);
            beta.publish(f);

            Object cfg = freshConfig(config);
            AutoUpdateCases.deleteTree(staging);
            String out = launchCheck();
            c.check("a jar with the settings it came with finds Beta", out.startsWith("STAGED")
                    && out.contains(AutoUpdateCases.REMOTE), out);
            Path next = Files.isDirectory(staging) ? stagedJar(staging) : null;
            c.check("and stages its own pick, not the full jar", next != null
                    && !json(next, "killer560smod/installed-modules.json").get("full").getAsBoolean(), out);

            Class<?> type = Class.forName(AutoUpdateCases.CFG + "$Channel");
            ModUnderTest.call(cfg, "setChannel", new Class<?>[]{type},
                    new Object[]{ModUnderTest.enumValue(AutoUpdateCases.CFG + "$Channel", "FULL_RELEASE")});
            ModUnderTest.call(cfg, "save", new Class<?>[0], new Object[0]);
            ModUnderTest.staticCall(AutoUpdateCases.CFG, "load");
            f.reset();
            out = launchCheck();
            c.check("Full Release the player chose stays, also after a restart", out.startsWith("NO_ASSET"), out);
            c.eq("and downloads nothing", 0, f.jarHits());

            cfg = freshConfig(config);
            ModUnderTest.call(cfg, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            f.reset();
            out = launchCheck();
            c.check("Auto Update off stays off", out.startsWith("BLOCKED") && out.contains("Off"), out);
            c.eq("and asks nothing", 0, f.total());

            AutoUpdateCases.Release numbered = new AutoUpdateCases.Release("v9.9.9", false, 23);
            numbered.commit = "d".repeat(40);
            numbered.jars.put(asset, full);
            numbered.publish(f);
            freshConfig(config);
            AutoUpdateCases.deleteTree(staging);
            out = launchCheck();
            c.check("a numbered release with a jar for this version wins", out.startsWith("STAGED")
                    && out.contains(numbered.commit), out);
        } finally {
            if (saved == null) {
                Files.deleteIfExists(config);
            } else {
                Files.write(config, saved);
            }
            ModUnderTest.staticCall(AutoUpdateCases.CFG, "load");
            AutoUpdateCases.deleteTree(staging);
        }
    }

    private static Object freshConfig(Path config) throws Exception {
        Files.deleteIfExists(config);
        ModUnderTest.staticCall(AutoUpdateCases.CFG, "load");
        return ModUnderTest.config(AutoUpdateCases.CFG);
    }

    /** What AutoUpdateFeature does on launch, past the gate that refuses a test client's mods folder. */
    private static String launchCheck() throws Exception {
        Object request = ModUnderTest.staticCall(AutoUpdateCases.FEAT, "currentRequest", new Class<?>[0], new Object[0]);
        return String.valueOf(ModUnderTest.staticCall(AutoUpdateCases.UPD, "check",
                new Class<?>[]{request.getClass()}, new Object[]{request}));
    }

    // ---- 1213-logic-picked-update ---------------------------------------------------------------------------------

    static void update(LogicCase c) throws Exception {
        Path own = ownJar();
        JsonObject catalog = json(own, "killer560smod/module-catalog.json");
        c.check("the full jar carries its module catalog", catalog != null);
        if (catalog == null) {
            return;
        }
        List<String> features = new ArrayList<>();
        for (JsonElement e : catalog.getAsJsonArray("modules")) {
            JsonObject m = e.getAsJsonObject();
            if ("feature".equals(m.get("kind").getAsString()) && !(m.has("always") && m.get("always").getAsBoolean())
                    && !"zoom".equals(m.get("id").getAsString())) {
                features.add(m.get("id").getAsString());
            }
        }
        List<String> newer = features.subList(0, 2);
        List<String> known = new ArrayList<>();
        catalog.getAsJsonArray("modules").forEach(e -> {
            String id = e.getAsJsonObject().get("id").getAsString();
            if (!newer.contains(id)) {
                known.add(id);
            }
        });
        String mc = mc();
        String variant = variant();
        byte[] fullBytes = Files.readAllBytes(own);
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            Path staging = AutoUpdateCases.tempDir("picked");
            try {
                AutoUpdateCases.Release rel = new AutoUpdateCases.Release("dev-latest", true, 1213);
                rel.jars.put(AutoUpdateCases.jarName(mc, variant), fullBytes);
                rel.publish(f);
                f.reset();
                String out = picks(mc, variant, staging, "zoom", false, String.join(",", known));
                c.check("a picked jar's update stages", out.startsWith("STAGED"), out);
                c.eq("the release jar was fetched once", 1, f.jarHits());
                c.check("only the two modules newer than this build are offered", out.endsWith("new=" + String.join(",", newer) + " dropped="), out);
                Path picked = stagedJar(staging);
                c.check("the staged jar is a picked jar, not the release asset", picked != null, String.valueOf(AutoUpdateCases.list(staging)));
                if (picked == null) {
                    return;
                }
                JsonObject inst = json(picked, "killer560smod/installed-modules.json");
                c.eq("the staged jar is not a full jar", false, inst.get("full").getAsBoolean());
                c.eq("it keeps the pick", "[\"zoom\"]", String.valueOf(inst.get("picked")));
                c.check("it holds Zoom and core", ids(inst).containsAll(Set.of("core", "zoom")), String.valueOf(ids(inst)));
                c.check("it holds none of the offered new modules", newer.stream().noneMatch(ids(inst)::contains), String.valueOf(ids(inst)));
                long size = Files.size(picked);
                c.check("it is under half the full jar (" + size + " of " + fullBytes.length + " bytes)", size * 2 < fullBytes.length);
                c.check("Zoom's code is in it and the sim's is not", has(picked, "com/killer560/hub/zoom/ZoomModule.class")
                        && !has(picked, "com/killer560/hub/roomsim/SimState.class"));
                c.check("it carries the module catalog for later changes", json(picked, "killer560smod/module-catalog.json") != null);
                sound(c, "the picked jar", picked);
                c.eq("the verified release jar is kept for adding features", AutoUpdateCases.sha(fullBytes),
                        AutoUpdateCases.sha(Files.readAllBytes(staging.resolve("source-full.jar"))));
                Files.copy(picked, out().resolve("update-zoom.jar"), StandardCopyOption.REPLACE_EXISTING);

                f.reset();
                String again = picks(mc, variant, staging, "zoom", false, String.join(",", known));
                c.check("the same pick again is already staged", again.startsWith("ALREADY_STAGED"), again);
                c.eq("and fetches no jar", 0, f.jarHits());

                String gone = picks(mc, variant, staging, "zoom,nosuchmodule", false, null);
                c.check("a picked module the release lacks is dropped and named", gone.startsWith("STAGED")
                        && gone.endsWith("new= dropped=nosuchmodule"), gone);
                c.eq("and the jar stays a pick", false, json(stagedJar(staging), "killer560smod/installed-modules.json").get("full").getAsBoolean());

                Object channel = Mod.enumValue("autoupdate.AutoUpdateConfig$Channel", "BETA");
                Object add = Mod.staticCall(UPD, "stageLocalPick", staging.resolve("source-full.jar"), mc, variant, channel,
                        List.of("zoom", newer.get(0)), staging);
                c.check("adding a module from the kept release jar stages without a download", String.valueOf(add).startsWith("STAGED"), String.valueOf(add));
                Path added = stagedJar(staging);
                c.check("the added module is in the new jar", ids(json(added, "killer560smod/installed-modules.json")).containsAll(Set.of("zoom", newer.get(0))));
                sound(c, "the jar with the added module", added);
                Object otherVariant = Mod.staticCall(UPD, "stageLocalPick", staging.resolve("source-full.jar"), mc,
                        variant.equals("cheat") ? "legit" : "cheat", channel, List.of("zoom"), staging);
                c.eq("the other variant is never cut from this one", null, otherVariant);
                Path addCopy = out().resolve("add-" + newer.get(0) + ".jar");
                Files.copy(added, addCopy, StandardCopyOption.REPLACE_EXISTING);

                Object remove = Mod.staticCall(UPD, "stageLocalPick", addCopy, mc, variant, channel, List.of("zoom"), staging);
                c.check("removing a module cuts a picked jar again", String.valueOf(remove).startsWith("STAGED"), String.valueOf(remove));
                JsonObject removed = json(stagedJar(staging), "killer560smod/installed-modules.json");
                c.check("the removed module is gone and Zoom stays", ids(removed).contains("zoom") && !ids(removed).contains(newer.get(0)), String.valueOf(ids(removed)));
                sound(c, "the jar after the removal", stagedJar(staging));
                Object notThere = Mod.staticCall(UPD, "stageLocalPick", addCopy, mc, variant, channel, List.of("zoom", newer.get(1)), staging);
                c.eq("a picked jar cannot add a module it does not hold (that needs a download)", null, notThere);
            } finally {
                AutoUpdateCases.deleteTree(staging);
            }
        }
    }

    static String picks(String mc, String variant, Path staging, String picks, boolean changed, String known) {
        return (String) dev.testkit.gametest.ModUnderTest.staticCall(Mod.ROOT + UPD, "checkPicksForTest",
                new Class<?>[]{String.class, String.class, String.class, String.class, String.class, String.class,
                        String.class, boolean.class, String.class},
                new Object[]{"BETA", null, mc, variant, AutoUpdateCases.CUR, staging.toString(), picks, changed, known});
    }

    // ---- 1213-logic-jar-has-updater -------------------------------------------------------------------------------

    static List<String> lacking(Path jar) throws Exception {
        List<String> out = new ArrayList<>();
        for (String f : UPDATER_FILES) {
            if (!has(jar, f)) {
                out.add(f);
            }
        }
        return out;
    }

    static void updater(ClientGameTestContext ctx, LogicCase c) throws Exception {
        Path own = ownJar();
        c.eq("this jar holds the whole updater", List.of(), lacking(own));
        String labels = ctx.computeOnClient(mc -> cardText());
        c.check("its menu has the Auto Update switch", labels.contains("Auto Update"), labels);
        Path staging = AutoUpdateCases.tempDir("updater");
        try {
            // The check must be able to fail: the same jar with the updater taken out.
            Path stripped = staging.resolve("stripped.zip");
            try (ZipFile z = new ZipFile(own.toFile());
                 var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(stripped))) {
                for (var e : java.util.Collections.list(z.entries())) {
                    if (!e.getName().startsWith("com/killer560/hub/autoupdate/")) {
                        out.putNextEntry(new ZipEntry(e.getName()));
                        z.getInputStream(e).transferTo(out);
                    }
                }
            }
            c.check("a jar without the updater is reported", lacking(stripped).contains(UPDATER_FILES.get(0)), String.valueOf(lacking(stripped)));
            Object channel = Mod.enumValue("autoupdate.AutoUpdateConfig$Channel", "BETA");
            Object cut = Mod.staticCall(UPD, "stageLocalPick", own, mc(), variant(), channel, List.of(), staging);
            c.check("the smallest jar (no feature picked) is cut", String.valueOf(cut).startsWith("STAGED"), String.valueOf(cut));
            Path small = stagedJar(staging);
            c.eq("and holds the whole updater", List.of(), small == null ? UPDATER_FILES : lacking(small));
            Path release = buildDir().resolve("k560-full-source.jar");
            if (!(Boolean) Mod.staticCall("modules.Modules", "full") && Files.isRegularFile(release)) {
                Path dir = staging.resolve("update");
                try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
                    AutoUpdateCases.Release rel = new AutoUpdateCases.Release("dev-latest", true, 1215);
                    rel.jars.put(AutoUpdateCases.jarName(mc(), variant()), Files.readAllBytes(release));
                    rel.publish(f);
                    f.reset();
                    @SuppressWarnings("unchecked")
                    List<String> picked = (List<String>) Mod.staticCall("modules.Modules", "picked");
                    String out = picks(mc(), variant(), dir, String.join(",", picked), false, null);
                    c.check("this picked jar's update stages", out.startsWith("STAGED"), out);
                    Path next = stagedJar(dir);
                    c.check("the updated jar is still a pick", next != null
                            && !json(next, "killer560smod/installed-modules.json").get("full").getAsBoolean(), out);
                    c.eq("and can update again", List.of(), next == null ? UPDATER_FILES : lacking(next));
                }
            }
        } finally {
            AutoUpdateCases.deleteTree(staging);
        }
    }

    // ---- 1213-logic-picked-full-jar -------------------------------------------------------------------------------

    static void fullJar(LogicCase c) throws Exception {
        JsonObject inst = json(ownJar(), "killer560smod/installed-modules.json");
        c.check("the full jar says full", inst != null && inst.get("full").getAsBoolean());
        c.check("and lists no pick", inst != null && !inst.has("picked"));
        c.eq("Change Features is off in a full jar", false, Mod.staticCall("autoupdate.FeaturePicks", "active"));
        Object req = dev.testkit.gametest.ModUnderTest.staticCall(Mod.ROOT + "autoupdate.AutoUpdateFeature", "currentRequest",
                new Class<?>[0], new Object[0]);
        c.eq("its update request carries no picks (the whole-jar asset, as before)", null, Mod.call(req, "picks"));
        c.eq("and asks for this jar's own variant", variant(), Mod.call(req, "variant"));
        String labels = cardText();
        c.check("the Auto Update card has no Add More Modules row", !labels.contains("Add More Modules")
                && !labels.contains("New Features"), labels);
    }

    // ---- 1213-logic-picked-boot -----------------------------------------------------------------------------------

    static void boot(LogicCase c) throws Exception {
        JsonObject inst = json(ownJar(), "killer560smod/installed-modules.json");
        JsonObject catalog = json(ownJar(), "killer560smod/module-catalog.json");
        c.check("the picked jar carries its catalog", catalog != null);
        List<String> picked = new ArrayList<>();
        inst.getAsJsonArray("picked").forEach(e -> picked.add(e.getAsString()));
        c.check("it lists a pick", !picked.isEmpty() || inst.has("picked"), String.valueOf(inst));
        c.eq("Modules.picked() is the pick", picked.toString(), Mod.staticCall("modules.Modules", "picked").toString());
        List<String> notRegistered = new ArrayList<>();
        for (String id : picked) {
            JsonObject row = null;
            for (JsonElement e : catalog.getAsJsonArray("modules")) {
                if (e.getAsJsonObject().get("id").getAsString().equals(id)) {
                    row = e.getAsJsonObject();
                }
            }
            if (row != null && row.has("entry") && !row.get("entry").getAsString().isEmpty()
                    && !(Boolean) Mod.staticCall("modules.Modules", "present", id)) {
                notRegistered.add(id);
            }
        }
        c.eq("every picked module with an entry registered", List.of(), notRegistered);
        c.eq("an unpicked module is absent", false, Mod.staticCall("modules.Modules", "present", "sim"));
        c.eq("Change Features is on in a picked jar", true, Mod.staticCall("autoupdate.FeaturePicks", "active"));
    }

    // ---- 1213-ui-picked-change-features ---------------------------------------------------------------------------

    static void screen(ClientGameTestContext ctx, LogicCase c) throws Exception {
        String labels = ctx.computeOnClient(mc -> cardText());
        c.check("the Auto Update card shows Add More Modules", labels.contains("Add More Modules"), labels);
        c.check("and Tell Me About New Features, on by default", labels.contains("Tell Me About New Features: §aON"), labels);
        Object screen = ctx.computeOnClient(mc -> Mod.staticCall("autoupdate.ChangeFeaturesScreen", "open", (Object) null));
        String rows = (String) ctx.computeOnClient(mc -> Mod.call(screen, "rowsForTest"));
        c.check("the screen lists Zoom ticked", ("," + rows + ",").contains(",+zoom,"), rows);
        c.check("and other features unticked", ("," + rows + ",").contains(",dvd,"), rows);
        c.check("but no Remove for 2.0 feature", !("," + rows + ",").contains(",mining,"), rows);

        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        ctx.runOnClient(mc -> Mod.call(screen, "setForTest", "zoom", false));
        ctx.runOnClient(mc -> Mod.call(screen, "applyForTest"));
        String status = waitStatus(ctx, screen);
        c.check("removing Zoom stages at once, no download", status.startsWith("Ready"), status);
        Path removed = stagedJar(staging);
        c.check("a jar is staged", removed != null);
        if (removed == null) {
            return;
        }
        c.check("it has no Zoom", !ids(json(removed, "killer560smod/installed-modules.json")).contains("zoom")
                && !has(removed, "com/killer560/hub/zoom/ZoomModule.class"));
        c.eq("its pick is empty", "[]", String.valueOf(json(removed, "killer560smod/installed-modules.json").get("picked")));
        c.eq("the change waits for a restart", true, Mod.staticCall("autoupdate.FeaturePicks", "changed"));
        sound(c, "the jar without Zoom", removed);
        Files.copy(removed, out().resolve("remove-zoom.jar"), StandardCopyOption.REPLACE_EXISTING);

        Path full = buildDir().resolve("k560-full-source.jar");
        c.check("the full jar to serve as the release is in the game folder", Files.isRegularFile(full), String.valueOf(full));
        if (!Files.isRegularFile(full)) {
            return;
        }
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            AutoUpdateCases.Release rel = new AutoUpdateCases.Release("v9.9.9", false, 1214);
            rel.jars.put(AutoUpdateCases.jarName(mc(), variant()), Files.readAllBytes(full));
            rel.publish(f);
            f.reset();
            ctx.runOnClient(mc -> Mod.call(screen, "setForTest", "zoom", true));
            ctx.runOnClient(mc -> Mod.call(screen, "setForTest", "dvd", true));
            ctx.runOnClient(mc -> Mod.call(screen, "applyForTest"));
            status = waitStatus(ctx, screen);
            c.check("adding DVD downloads the release and stages", status.startsWith("Ready"), status);
            c.eq("the release jar was fetched once", 1, f.jarHits());
        }
        Path added = stagedJar(staging);
        JsonObject inst = json(added, "killer560smod/installed-modules.json");
        c.check("the new jar holds Zoom and DVD and is still a pick", ids(inst).containsAll(Set.of("zoom", "dvd"))
                && !inst.get("full").getAsBoolean(), String.valueOf(ids(inst)));
        sound(c, "the jar with DVD", added);
        Files.copy(added, out().resolve("add-dvd.jar"), StandardCopyOption.REPLACE_EXISTING);
    }

    // ---- 1214-ui-picked-ignores-marker ----------------------------------------------------------------------------

    /** A custom jar in an instance a deploy once marked: its update and Change Features still work (customupdate-1214). */
    static void marker(ClientGameTestContext ctx, LogicCase c) throws Exception {
        Path full = buildDir().resolve("k560-full-source.jar");
        c.check("the full jar to serve as the release is in the game folder", Files.isRegularFile(full), String.valueOf(full));
        if (!Files.isRegularFile(full)) {
            return;
        }
        Path marker = FabricLoader.getInstance().getGameDir().resolve("killer560smod-no-auto-update");
        boolean existed = Files.exists(marker);
        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        Path scratch = AutoUpdateCases.tempDir("marker");
        Object cfg = Mod.staticCall("autoupdate.AutoUpdateConfig", "getInstance");
        try {
            Files.writeString(marker, "Written by killer560s-mod's deploy-to-instances.py: Auto Update never runs in this instance.\n");
            String fullOut = AutoUpdateCases.check("BETA", false, marker.getParent(), mc(), variant(), AutoUpdateCases.CUR, scratch);
            c.check("control: the marker blocks a full jar's check", fullOut.startsWith("BLOCKED") && fullOut.contains("no-auto-update"), fullOut);
            Object req = dev.testkit.gametest.ModUnderTest.staticCall(Mod.ROOT + "autoupdate.AutoUpdateFeature", "currentRequest",
                    new Class<?>[0], new Object[0]);
            c.check("this jar's request carries its picks", Mod.call(req, "picks") != null);
            Object reason = Mod.staticCall(UPD, "blockedReason", req);
            c.check("the marker does not block this picked jar", reason == null || !String.valueOf(reason).contains("no-auto-update"),
                    String.valueOf(reason));

            // nothing kept: adding DVD must go through the update check, with the marker there and Auto Update off
            AutoUpdateCases.deleteTree(staging);
            Files.deleteIfExists(staging.resolveSibling("feature-picks.json"));
            Mod.call(cfg, "setEnabled", false);
            try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
                AutoUpdateCases.Release rel = new AutoUpdateCases.Release("v9.9.9", false, 1216);
                rel.jars.put(AutoUpdateCases.jarName(mc(), variant()), Files.readAllBytes(full));
                rel.publish(f);
                f.reset();
                Object screen = ctx.computeOnClient(mc -> Mod.staticCall("autoupdate.ChangeFeaturesScreen", "open", (Object) null));
                String rows = (String) ctx.computeOnClient(mc -> Mod.call(screen, "rowsForTest"));
                c.check("Change Features lists Zoom ticked and DVD to add", ("," + rows + ",").contains(",+zoom,")
                        && ("," + rows + ",").contains(",dvd,"), rows);
                ctx.runOnClient(mc -> Mod.call(screen, "setForTest", "dvd", true));
                ctx.runOnClient(mc -> Mod.call(screen, "applyForTest"));
                String status = waitStatus(ctx, screen);
                c.check("adding DVD stages with the marker there and Auto Update off", status.startsWith("Ready"), status);
                c.check("no deploy wording reaches the player", !status.contains("deploy"), status);
                c.eq("the release jar was fetched once", 1, f.jarHits());
            }
            Path added = stagedJar(staging);
            c.check("a jar is staged", added != null, String.valueOf(AutoUpdateCases.list(staging)));
            if (added != null) {
                JsonObject inst = json(added, "killer560smod/installed-modules.json");
                c.check("it holds exactly Zoom and DVD and is still a pick", ids(inst).containsAll(Set.of("zoom", "dvd"))
                        && !ids(inst).contains("sim") && !inst.get("full").getAsBoolean(), String.valueOf(ids(inst)));
            }
        } finally {
            Mod.call(cfg, "setEnabled", true);
            if (!existed) {
                Files.deleteIfExists(marker);
            }
            AutoUpdateCases.deleteTree(scratch);
        }
    }

    static String cardText() {
        try {
            Object t = Mod.cls("gui.tab.AutoUpdateTab").getConstructor().newInstance();
            Object widgets = Mod.call(t, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
            StringBuilder sb = new StringBuilder();
            for (Object w : (List<?>) widgets) {
                sb.append(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).append(" | ");
            }
            return sb.toString();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static String waitStatus(ClientGameTestContext ctx, Object screen) {
        for (int i = 0; i < 600; i++) {
            String s = (String) Mod.call(screen, "statusForTest");
            if (!s.startsWith("Building")) {
                return s;
            }
            ctx.waitTicks(5);
        }
        return "timed out: " + Mod.call(screen, "statusForTest");
    }
}
