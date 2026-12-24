package dev.testkit.gametest.logic;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 1206-core-menu (mod modsplit-coremenu-1206): the mod menu is built from supplied cards. In a jar without the legacy
 * module it opens with Home (core's own cards plus Modules), only the categories an installed module fills, and Profiles,
 * and every page of it opens. In a full jar (or an older one with legacy) the categories are the usual ones. Home's
 * cards keep their order, a module's card only with its module, and there is no Modules card unless the jar is a pick. SKIP on a jar without the module assembler.
 */
final class CoreMenuCases {

    static final String NAME = "1206-core-menu";
    private static final List<String> CATEGORIES = List.of("Dungeons", "Mining", "Foraging", "HUD", "Chat", "Items",
            "Social", "Cosmetics", "Misc");
    private static final List<String> BAD = List.of("NoClassDefFoundError", "ClassNotFoundException: com.killer560");

    private CoreMenuCases() {
    }

    static void run(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.has("modules.pack.ModulePack")) {
            Scenario.skipped(NAME, "needs a jar with the module assembler");
            return;
        }
        LogicCase.runOffClient(ctx, NAME, c -> menu(ctx, c));
    }

    private static void menu(ClientGameTestContext ctx, LogicCase c) throws Exception {
        ctx.waitTicks(40);
        boolean full = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow()
                .findPath("killer560smod/installed-modules.json")
                .map(p -> {
                    try {
                        return Files.readString(p, StandardCharsets.UTF_8).contains("\"full\":true");
                    } catch (Exception e) {
                        return true;
                    }
                }).orElse(true);
        // Before ms1210-final a split jar could carry the whole old menu in the legacy module.
        boolean legacy = full || (Boolean) Mod.staticCall("modules.Modules", "installed", "legacy");
        // From ms1210-final on core puts Fingerprint Scramble in Misc and, beside lib-social, its Interop card in Dungeons.
        List<String> coreFills = !Mod.has("FeatureHooks") ? List.of()
                : installed("lib-social") ? List.of("Dungeons", "Misc") : List.of("Misc");

        String built = ctx.computeOnClient(mc -> threw(() -> Mod.staticCall("gui.tab.MenuCategories", "build")));
        if (!c.check("the menu's tab list builds", built == null, built)) {
            return;
        }
        List<String> top = new ArrayList<>();
        List<String> home = new ArrayList<>();
        List<String> modRows = new ArrayList<>();
        List<String> moduleLines = new ArrayList<>();
        List<String> empty = new ArrayList<>();
        List<String> want = new ArrayList<>(List.of("Home"));
        ctx.runOnClient(mc -> {
            for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
                String name = (String) Mod.field(t, "name");
                top.add(name);
                if (CATEGORIES.contains(name) && ((List<?>) Mod.call(t, "subTabs")).isEmpty()) {
                    empty.add(name);
                }
                if (name.equals("Home")) {
                    for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                        String cls = leaf.getClass().getSimpleName();
                        home.add(cls);
                        if (cls.equals("HomeMainTab")) {
                            modRows.addAll(labels(leaf));
                        } else if (cls.equals("ModulesTab")) {
                            moduleLines.addAll(labels(leaf));
                        }
                    }
                }
            }
            for (String cat : CATEGORIES) {
                boolean fromModule = !((List<?>) Mod.staticCall("modules.Modules", "cards", cat)).isEmpty();
                if (fromModule || coreFills.contains(cat) || (legacy && !cat.equals("Mining") && !cat.equals("Foraging"))) {
                    want.add(cat);
                }
            }
        });
        want.add("Profiles");
        // A testing jar puts Untested / Bugged in too: compare only the fixed names.
        List<String> fixed = top.stream().filter(n -> want.contains(n) || CATEGORIES.contains(n)).toList();
        c.eq("top-level tabs: Home, each category something fills, Profiles", want, fixed);
        c.check("no category is shown empty", empty.isEmpty(), empty.toString());

        if (legacy) {
            c.check("Home starts Mod & HUD, Click Sounds, Descriptions, Discord Rich Presence, Auto Update, Menu Theme",
                    home.size() >= 6 && home.subList(0, 6).equals(List.of("HomeMainTab", "ClickSoundsTab", "DescriptionsTab",
                            "DiscordRpcTab", "AutoUpdateTab", "MenuThemeTab")), home.toString());
            c.check("Ban Reports, Crash Reports, Discord Link, Share To Website follow in that order",
                    home.indexOf("BanReportTab") == 6 && home.indexOf("CrashReportTab") == 7
                            && home.indexOf("DiscordLinkTab") == 8 && home.indexOf("ShareToWebsiteTab") == 9, home.toString());
            int notify = index(modRows, "Notify Me Of Updates");
            int skyblock = index(modRows, "Skyblock Only");
            int openKey = index(modRows, "Open Menu Key");
            int intro = index(modRows, "Replay Intro");
            int news = index(modRows, "What's New");
            c.check("Mod rows keep their order: Notify Me Of Updates, Skyblock Only, one row, Open Menu Key ... Replay Intro, What's New",
                    notify >= 0 && skyblock == notify + 1 && openKey == skyblock + 2 && intro == openKey + 2 && news == intro + 1,
                    modRows.toString());
        } else {
            List<String> wantHome = new ArrayList<>(List.of("HomeMainTab"));
            if (installed("clicksound")) {
                wantHome.add("ClickSoundsTab");
            }
            if (installed("descriptions")) {
                wantHome.add("DescriptionsTab");
            }
            if (installed("discordrpc")) {
                wantHome.add("DiscordRpcTab");
            }
            wantHome.addAll(List.of("AutoUpdateTab", "MenuThemeTab", "BanReportTab", "CrashReportTab", "DiscordLinkTab",
                    "ShareToWebsiteTab"));
            if (Mod.isCheat()) {
                if (installed("correctionalarm")) {
                    wantHome.add("CorrectionAlarmTab");
                }
                if (installed("streamer")) {
                    wantHome.add("StreamerModeTab");
                }
                if (installed("streamsafe")) {
                    wantHome.add("StreamSafeTab");
                }
            }
            wantHome.add("ModulesTab");
            c.eq("Home holds core's own cards, its modules' cards and Modules", wantHome, home);
            c.check("Mod & HUD keeps core's rows", index(modRows, "Skyblock Only") >= 0 && index(modRows, "Open Menu Key") >= 0
                    && index(modRows, "Emergency Cancel Key") >= 0 && index(modRows, "HUD Scale") >= 0
                    && index(modRows, "Notify Me Of Updates") >= 0 && index(modRows, "Replay Intro") >= 0, modRows.toString());
        }
        c.eq("a Modules card only in a jar that is a pick of modules", !full, home.contains("ModulesTab"));
        if (!full) {
            for (String id : (java.util.Set<String>) Mod.staticCall("modules.Modules", "installedIds")) {
                c.check("the Modules card lists " + id, moduleLines.stream().anyMatch(l -> l.endsWith(" " + id)),
                        moduleLines.toString());
            }
        }

        // The real screen: open it, then every Home page (with legacy only Mod & HUD: the others are other cases' job), then Profiles.
        // build() above re-keyed the category map to its own tabs: drop the screen's older list so it builds a matching one.
        ctx.runOnClient(mc -> Mod.staticCall("gui.ModScreen", "reloadTabs"));
        Screen before = ctx.computeOnClient(McCompat::screen);
        String opened = ctx.computeOnClient(mc -> threw(() -> McCompat.setScreen(mc,
                (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class).newInstance((Object) null))));
        c.check("the menu screen opens", opened == null, opened);
        ctx.waitTicks(10);
        c.eq("the menu is the screen after 10 ticks", "ModScreen", ctx.computeOnClient(mc -> simple(McCompat.screen(mc))));
        int pages = 0;
        for (String cls : home) {
            if (cls.equals("MenuThemeTab") || (legacy && !cls.equals("HomeMainTab"))) {
                continue;
            }
            String why = ctx.computeOnClient(mc -> threw(() -> {
                Screen s = McCompat.screen(mc);
                for (Object t : (List<?>) Mod.field("gui.ModScreen", "tabs")) {
                    if ("Home".equals(Mod.field(t, "name"))) {
                        for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                            if (leaf.getClass().getSimpleName().equals(cls)) {
                                Mod.call(s, "openFeature", leaf);
                            }
                        }
                    }
                }
            }));
            ctx.waitTicks(5);
            String now = ctx.computeOnClient(mc -> simple(McCompat.screen(mc)) + " open "
                    + simple(McCompat.screen(mc) == null ? null : Mod.call(McCompat.screen(mc), "openFeature")));
            c.check("Home's " + cls + " opens and draws", why == null && now.equals("ModScreen open " + cls), why + " / " + now);
            pages++;
        }
        c.check("at least Mod & HUD was opened", pages > 0);
        String profiles = ctx.computeOnClient(mc -> threw(() -> McCompat.setScreen(mc,
                (Screen) Mod.staticCall("gui.ModScreen", "atTab", null, "Profiles"))));
        ctx.waitTicks(10);
        c.check("the Profiles page opens and draws", profiles == null
                && "ModScreen".equals(ctx.computeOnClient(mc -> simple(McCompat.screen(mc)))), profiles);
        String key = ctx.computeOnClient(mc -> threw(() -> Mod.staticCall("gui.ModScreen", "checkOpenKey", mc)));
        c.check("the Open Menu key poll runs", key == null, key);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, before));
        ctx.waitTicks(5);

        List<String> log = Files.readAllLines(FabricLoader.getInstance().getGameDir().resolve("logs/latest.log"), StandardCharsets.UTF_8);
        List<String> bad = log.stream().filter(l -> BAD.stream().anyMatch(l::contains)).toList();
        c.check("no missing class in the log", bad.isEmpty(), bad.size() + " line(s), first: " + bad.stream().limit(3).toList());
        c.note((legacy ? "usual" : "split") + " menu, full " + full + ": tabs " + top + ", Home " + home + ", " + pages + " Home pages opened");
    }

    /** The texts of a tab's rows, top to bottom as built. */
    private static List<String> labels(Object tab) {
        List<String> out = new ArrayList<>();
        Runnable none = () -> { };
        for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 300, none)) {
            out.add(((AbstractWidget) w).getMessage().getString().replaceAll("§.", ""));
        }
        return out;
    }

    private static int index(List<String> rows, String start) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).startsWith(start)) {
                return i;
            }
        }
        return -1;
    }

    private static String simple(Object o) {
        return o == null ? "null" : o.getClass().getSimpleName();
    }

    private interface Step {
        void run() throws Throwable;
    }

    /** Null when the step ran, else what it threw (with its first cause). */
    private static String threw(Step step) {
        try {
            step.run();
            return null;
        } catch (Throwable t) {
            Throwable root = t;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            return t.getClass().getSimpleName() + " <- " + root;
        }
    }

    private static boolean installed(String id) {
        return (Boolean) Mod.staticCall("modules.Modules", "installed", id);
    }
}

