package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * builder-add-modules-1224: Home's Modules card and the Add More Modules page of a jar built from a pick of modules.
 *
 * <pre>
 * 1224-ui-feature-page   full jar: every feature has a one-line text. PICKED jar (any): that, and Home has the Modules card with Add More Modules first and the installed features
 *                        by name; the button opens the page; every feature has a one-line text; a real click adds and takes
 *                        out, keeping search and scroll; searching finds by name, text, synonym and typo over all
 *                        categories; a failed download says why and stages nothing; with build/k560-full-source.jar as the
 *                        Beta release and a numbered release that has no jar for this Minecraft version, Apply stages a jar of the old picks plus two more (kept for a second boot as
 *                        build/k560-picked-out/page-&lt;variant&gt;.jar). On a legit jar the cheat features ask for the Cheat
 *                        Build switch.
 * 1224-ui-feature-shots  PICKED jar: the page in three themes, at four window and GUI sizes, searching and with changes;
 *                        no text leaves the panel
 * </pre>
 */
final class FeaturePage1224Cases {

    static final String PAGE = "1224-ui-feature-page";
    static final String SHOTS = "1224-ui-feature-shots";

    private FeaturePage1224Cases() {
    }

    static void run(ClientGameTestContext ctx) {
        boolean full = !Mod.has("modules.Modules") || Mod.staticCall("autoupdate.FeaturePicks", "active").equals(false);
        for (String name : List.of(PAGE, SHOTS)) {
            if (full && name.equals(PAGE) && Mod.has("modules.Modules")) {
                LogicCase.runOffClient(ctx, name, c -> texts(c, PickedJarCases.json(PickedJarCases.ownJar(), "killer560smod/module-catalog.json")));
            } else if (full) {
                if (!Scenario.skip(name)) {
                    Scenario.skipped(name, "needs a jar built from a pick of modules");
                }
            } else {
                LogicCase.runOffClient(ctx, name, name.equals(PAGE) ? c -> {
                    try {
                        page(ctx, c);
                    } finally {
                        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                    }
                } : c -> shots(ctx, c));
            }
        }
    }

    // ---- 1224-ui-feature-page -------------------------------------------------------------------------------------

    private static void page(ClientGameTestContext ctx, LogicCase c) throws Exception {
        boolean legit = PickedJarCases.variant().equals("legit");
        Set<String> had = PickedJarCases.ids(PickedJarCases.json(PickedJarCases.ownJar(), "killer560smod/installed-modules.json"));
        // the card
        Object card = ctx.computeOnClient(mc -> homeCard());
        c.check("Home has the Modules card", card != null);
        if (card == null) {
            return;
        }
        ctx.computeOnClient(mc -> widgets(card));
        ctx.waitTicks(20);
        List<AbstractWidget> rows = ctx.computeOnClient(mc -> widgets(card));
        List<String> texts = rows.stream().map(w -> plain(w.getMessage().getString())).toList();
        c.eq("its first row is Add More Modules", "Add More Modules", texts.get(0));
        JsonObject catalog = PickedJarCases.json(PickedJarCases.ownJar(), "killer560smod/module-catalog.json");
        for (JsonElement e : catalog.getAsJsonArray("modules")) {
            JsonObject m = e.getAsJsonObject();
            String id = m.get("id").getAsString();
            boolean feature = m.get("kind").getAsString().equals("feature");
            String first = m.get("name").getAsString().split(" ")[0];
            if (feature && had.contains(id) && !(legit && cheatOnly(m))) {
                c.check("the card names " + id, texts.stream().anyMatch(t -> t.startsWith(first)), texts.toString());
            }
            if (!feature) {
                c.check("the card does not list " + id, !texts.contains(id) && !texts.contains(m.get("name").getAsString()), texts.toString());
            }
        }
        texts(c, catalog);

        // the page
        ctx.runOnClient(mc -> press(rows.get(0)));
        ctx.waitTicks(10);
        Screen page = ctx.computeOnClient(McCompat::screen);
        c.eq("the button opens the page", "ChangeFeaturesScreen", page == null ? "none" : page.getClass().getSimpleName());
        if (page == null || !page.getClass().getSimpleName().equals("ChangeFeaturesScreen")) {
            return;
        }
        String all = (String) Mod.call(page, "rowsForTest");
        c.check("it lists every category's features", all.split(",").length > 150, all);
        c.check("but none held back until after 2.0", !(("," + all + ",").matches(".*,\\+?(mining|foraging|gardenplotmenu|antimacro|routes),.*")), all);
        c.eq("nothing to apply yet", false, Mod.call(page, "canApplyForTest"));
        c.eq("and it says so", "No changes", Mod.call(page, "countForTest"));
        // two features this jar does not have, with what a player would type for them
        List<String[]> missing = java.util.stream.Stream.of(new String[]{"wikilookup", "wiki lookup"}, new String[]{"dvd", "dvd"},
                new String[]{"crosshair", "custom crosshair"}, new String[]{"scoreboard", "custom scoreboard"}, new String[]{"arrowalign", "arrow align"})
                .filter(m -> !had.contains(m[0])).toList();
        String fresh = missing.get(0)[0];
        String second = missing.get(1)[0];
        c.eq(fresh + " is not installed", "", Mod.call(page, "stateForTest", fresh));
        int[] at = (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", fresh));
        int scrolled = (Integer) Mod.call(page, "scrollForTest");
        c.check("its row is far down the list", scrolled > 0, String.valueOf(scrolled));
        click(ctx, page, at);
        c.eq("a click on the row adds it", "Will be added", Mod.call(page, "stateForTest", fresh));
        c.check("the count follows", ((String) Mod.call(page, "countForTest")).matches("[1-9] to add"), (String) Mod.call(page, "countForTest"));
        c.eq("Apply is on", true, Mod.call(page, "canApplyForTest"));
        c.eq("the list stays where it was", scrolled, Mod.call(page, "scrollForTest"));
        click(ctx, page, at);
        c.eq("a second click takes it back", "", Mod.call(page, "stateForTest", fresh));
        c.eq("and Apply is off again", false, Mod.call(page, "canApplyForTest"));
        if (had.contains("zoom")) {
            c.eq("Zoom is installed", "Installed", Mod.call(page, "stateForTest", "zoom"));
            click(ctx, page, (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", "zoom")));
            c.eq("a click takes it out", "Will be removed", Mod.call(page, "stateForTest", "zoom"));
            c.eq("the count says so", "1 to remove", Mod.call(page, "countForTest"));
            click(ctx, page, (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", "zoom")));
        }

        // search, typed into the focused box
        for (String[] q : new String[][]{{"zoom", "zoom"}, {"fps", "lagdisplay"}, {"wiki page", "wikilookup"}, {"etherwarp", "etherwarpoverlay"},
                {"boulder solver", "puzzlesolvers"}, {"scorebord", "scoreboard"}, {"lyrics", "spotify"}}) {
            type(ctx, page, q[0]);
            List<?> shown = (List<?>) Mod.call(page, "shownForTest");
            c.check("searching " + q[0] + " finds " + q[1], shown.contains(q[1]), shown.toString());
            c.check("and not everything", shown.size() < 40, String.valueOf(shown.size()));
        }
        type(ctx, page, "zoom");
        c.eq("an exact name comes first", "zoom", ((List<?>) Mod.call(page, "shownForTest")).get(0));
        type(ctx, page, "qqqq");
        c.eq("nonsense finds nothing", List.of(), Mod.call(page, "shownForTest"));
        type(ctx, page, missing.get(1)[1]);
        click(ctx, page, (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", second)));
        c.eq("a found row is added by a click", "Will be added", Mod.call(page, "stateForTest", second));
        c.eq("and the search stays", second, ((List<?>) Mod.call(page, "shownForTest")).get(0));
        type(ctx, page, "");

        if (legit) {
            c.eq("a cheat feature asks for the cheat build", "Cheat Build only", Mod.call(page, "stateForTest", "autoroutes"));
            c.eq("also one the legit jar's build has no module of", "Cheat Build only", Mod.call(page, "stateForTest", "freecam"));
            click(ctx, page, (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", "autoroutes")));
            c.check("a click on it says what to do", String.valueOf(Mod.call(page, "statusForTest")).contains("Turn on Cheat Build"),
                    String.valueOf(Mod.call(page, "statusForTest")));
            AbstractWidget cheat = button(ctx, page, "Cheat Build");
            ctx.runOnClient(mc -> press(cheat));
            c.eq("with the switch on it can be added", "", Mod.call(page, "stateForTest", "autoroutes"));
            ctx.runOnClient(mc -> press(cheat));
        } else {
            c.eq("a cheat jar offers cheat features as they are", had.contains("autoroutes") ? "Installed" : "", Mod.call(page, "stateForTest", "autoroutes"));
        }

        // Apply
        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        AutoUpdateCases.deleteTree(staging);
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            AbstractWidget apply = button(ctx, page, "Apply");
            c.check("Apply can be pressed", apply != null && apply.active);
            ctx.runOnClient(mc -> press(apply));
            String status = PickedJarCases.waitStatus(ctx, page);
            c.check("a download that fails says so", status.startsWith("Could not"), status);
            c.check("and stages nothing", staged(staging) == null);
            c.eq("Apply can be tried again", true, Mod.call(page, "canApplyForTest"));
            Path full = PickedJarCases.buildDir().resolve("k560-full-source.jar");
            c.check("the full jar to serve as the release is there", Files.isRegularFile(full), String.valueOf(full));
            if (!Files.isRegularFile(full)) {
                return;
            }
            // as published: the newest numbered release has no jar for this Minecraft version, only Beta does
            AutoUpdateCases.Release old = new AutoUpdateCases.Release("v1.1.0", false, 11);
            old.jars.clear();
            old.jars.put("killer560smod-1.1.0-cheat.jar", AutoUpdateCases.Release.bytes(new java.util.Random(11)));
            old.publish(f);
            AutoUpdateCases.Release rel = new AutoUpdateCases.Release("dev-latest", true, 1224);
            rel.jars.put(AutoUpdateCases.jarName(PickedJarCases.mc(), PickedJarCases.variant()), Files.readAllBytes(full));
            rel.publish(f);
            f.reset();
            click(ctx, page, (int[]) ctx.computeOnClient(mc -> Mod.call(page, "rowForTest", fresh)));
            c.eq("a retry can carry one more feature", "Will be added", Mod.call(page, "stateForTest", fresh));
            ctx.runOnClient(mc -> press(apply));
            status = PickedJarCases.waitStatus(ctx, page);
            c.eq("with the release there it is ready", "Ready: restart the game to get your features.", status);
            c.eq("and Apply has nothing left to do", false, Mod.call(page, "canApplyForTest"));
        }
        Screen again = ctx.computeOnClient(mc -> {
            Screen s = (Screen) Mod.staticCall("autoupdate.ChangeFeaturesScreen", "open", (Object) null);
            McCompat.setScreen(mc, s);
            return s;
        });
        ctx.waitTicks(5);
        c.eq("opened again it still shows the pick", "Will be added", Mod.call(again, "stateForTest", fresh));
        c.eq("with nothing left to apply", false, Mod.call(again, "canApplyForTest"));
        Path staged = staged(staging);
        c.check("a jar is staged", staged != null);
        if (staged == null) {
            return;
        }
        Set<String> now = PickedJarCases.ids(PickedJarCases.json(staged, "killer560smod/installed-modules.json"));
        c.check("it holds everything the running jar has", now.containsAll(had), "had " + had + ", now " + now);
        c.check("plus the two picked", now.containsAll(Set.of(fresh, second)), fresh + ", " + second + ": " + now);
        c.check("and still not the rest", !now.contains("sim"), now.toString());
        Files.copy(staged, PickedJarCases.out().resolve("page-" + PickedJarCases.variant() + ".jar"), StandardCopyOption.REPLACE_EXISTING);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
    }

    private static void texts(LogicCase c, JsonObject catalog) {
        int features = 0;
        for (JsonElement e : catalog.getAsJsonArray("modules")) {
            JsonObject m = e.getAsJsonObject();
            if (m.get("kind").getAsString().equals("feature")) {
                features++;
                String blurb = m.has("blurb") ? m.get("blurb").getAsString() : "";
                c.check(m.get("id").getAsString() + " has a one-line text",
                        m.get("id").getAsString().equals("cosmetics") || !blurb.isEmpty() && blurb.length() <= 64, blurb);
            }
        }
        c.check("the catalog lists the features", features > 150, String.valueOf(features));
    }

    private static Path staged(Path staging) throws Exception {
        return Files.isDirectory(staging) ? PickedJarCases.stagedJar(staging) : null;
    }

    private static boolean cheatOnly(JsonObject m) {
        return m.has("cheatParts") && !m.has("parts");
    }

    private static Object homeCard() {
        for (Object tab : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (tab.getClass().getSimpleName().equals("HomeTab")) {
                for (Object leaf : (List<?>) Mod.call(tab, "subTabs")) {
                    if (leaf.getClass().getSimpleName().equals("ModulesTab")) {
                        return leaf;
                    }
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> widgets(Object tab) {
        return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
    }

    private static String plain(String s) {
        return s.replaceAll("§.", "").trim();
    }

    private static MouseButtonEvent at(double x, double y) {
        return new MouseButtonEvent(x, y, new MouseButtonInfo(McKeys.mouse(0), 0));
    }

    private static void press(AbstractWidget w) {
        MouseButtonEvent e = at(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
        w.mouseClicked(e, false);
        w.mouseReleased(e);
    }

    private static void click(ClientGameTestContext ctx, Screen page, int[] at) {
        ctx.runOnClient(mc -> {
            page.mouseClicked(at(at[0], at[1]), false);
            page.mouseReleased(at(at[0], at[1]));
        });
        ctx.waitTicks(1);
    }

    private static AbstractWidget button(ClientGameTestContext ctx, Screen page, String label) {
        return ctx.computeOnClient(mc -> {
            for (Object child : page.children()) {
                if (child instanceof AbstractWidget w && plain(w.getMessage().getString()).startsWith(label)) {
                    return w;
                }
            }
            return null;
        });
    }

    /** Types into whatever has the focus, which must be the search box. */
    private static void type(ClientGameTestContext ctx, Screen page, String text) {
        ctx.runOnClient(mc -> {
            net.minecraft.client.gui.components.EditBox box = (net.minecraft.client.gui.components.EditBox) page.getFocused();
            box.setValue("");
            text.codePoints().forEach(cp -> page.charTyped(new net.minecraft.client.input.CharacterEvent((char) cp)));
        });
        ctx.waitTicks(1);
    }

    // ---- 1224-ui-feature-shots ------------------------------------------------------------------------------------

    private static void shots(ClientGameTestContext ctx, LogicCase c) throws Exception {
        int oldGui = ctx.computeOnClient(mc -> mc.options.guiScale().get());
        int[] oldWindow = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        Object oldTheme = ctx.computeOnClient(mc -> Mod.call(Mod.cfg("gui.MenuConfig"), "getTheme"));
        try {
            ctx.getInput().resizeWindow(1920, 1080);
            ctx.getInput().setCursorPos(2, 2);
            ctx.waitTicks(10);
            Screen page = ctx.computeOnClient(mc -> {
                Screen s = (Screen) Mod.staticCall("autoupdate.ChangeFeaturesScreen", "open", (Object) null);
                McCompat.setScreen(mc, s);
                return s;
            });
            ctx.waitTicks(10);
            shot(ctx, c, page, "amber-1920-gui2", "AMBER", 1920, 1080, 2);
            shot(ctx, c, page, "amber-1920-gui4", "AMBER", 1920, 1080, 4);
            shot(ctx, c, page, "amber-1920-gui1", "AMBER", 1920, 1080, 1);
            shot(ctx, c, page, "amber-small-gui2", "AMBER", 854, 480, 2);
            shot(ctx, c, page, "amber-tiny", "AMBER", 480, 300, 2);
            shot(ctx, c, page, "amber-1920-gui3", "AMBER", 1920, 1080, 3);
            side(ctx, page, 3);
            shot(ctx, c, page, "amber-dungeons", "AMBER", 1920, 1080, 3);
            List<?> dungeons = (List<?>) Mod.call(page, "shownForTest");
            c.check("a click on Dungeons lists only that category", dungeons.size() > 20 && dungeons.size() < 100 && !dungeons.contains("zoom"),
                    dungeons.toString());
            String firstCheat = null;
            for (JsonElement e : PickedJarCases.json(PickedJarCases.ownJar(), "killer560smod/module-catalog.json").getAsJsonArray("modules")) {
                String id = e.getAsJsonObject().get("id").getAsString();
                if (cheatOnly(e.getAsJsonObject()) && dungeons.contains(id)
                        && (firstCheat == null || dungeons.indexOf(id) < dungeons.indexOf(firstCheat))) {
                    firstCheat = id;
                }
            }
            String shown = firstCheat;
            ctx.runOnClient(mc -> Mod.call(page, "rowForTest", shown));
            shot(ctx, c, page, "amber-cheat-block", "AMBER", 1920, 1080, 3);
            type(ctx, page, "etherwarp");
            shot(ctx, c, page, "amber-search", "AMBER", 1920, 1080, 3);
            shot(ctx, c, page, "ocean-search", "OCEAN", 1920, 1080, 3);
            type(ctx, page, "");
            side(ctx, page, 0);
            ctx.runOnClient(mc -> {
                Mod.call(page, "setForTest", "dvd", true);
                Mod.call(page, "setForTest", "crosshair", true);
                Mod.call(page, "setForTest", "lagdisplay", !installed("lagdisplay"));
                Mod.call(page, "setForTest", "zoom", false);
                Mod.call(page, "rowForTest", "dvd");
            });
            shot(ctx, c, page, "amber-changes", "AMBER", 1920, 1080, 3);
            shot(ctx, c, page, "light-changes", "LIGHT", 1920, 1080, 3);
            shot(ctx, c, page, "ocean-changes", "OCEAN", 1920, 1080, 3);
            shot(ctx, c, page, "light-small", "LIGHT", 854, 480, 2);
            side(ctx, page, 2);
            shot(ctx, c, page, "amber-changes-list", "AMBER", 1920, 1080, 3);
            c.check("the changes list holds what was picked", ((List<?>) Mod.call(page, "shownForTest")).contains("dvd"));
            // the card itself
            ctx.runOnClient(mc -> {
                try {
                    Screen menu = (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class).newInstance((Object) null);
                    McCompat.setScreen(mc, menu);
                    for (Object leaf : (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")) {
                        if (leaf.getClass().getSimpleName().equals("ModulesTab")) {
                            Mod.call(menu, "openFeature", leaf);
                        }
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            ctx.waitTicks(30);
            copy(ctx, "amber-card");
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", oldTheme);
                mc.options.guiScale().set(oldGui);
            });
            ctx.getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> mc.resizeGui());
        }
    }

    private static boolean installed(String id) {
        return (Boolean) Mod.staticCall("modules.Modules", "installed", id);
    }

    /** Clicks the {@code i}th line of the category list. */
    private static void side(ClientGameTestContext ctx, Screen page, int i) {
        int[] box = ctx.computeOnClient(mc -> new int[]{(Integer) Mod.field(page, "sideY"), (Integer) Mod.field(page, "sideRow"), (Integer) Mod.field(page, "panelX")});
        click(ctx, page, new int[]{box[2] + 20, box[0] + i * box[1] + box[1] / 2});
    }

    private static void shot(ClientGameTestContext ctx, LogicCase c, Screen page, String name, String theme, int w, int h, int gui) throws Exception {
        int[] now = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        if (now[0] != w || now[1] != h) {
            ctx.getInput().resizeWindow(w, h);
            ctx.waitTicks(5);
        }
        ctx.getInput().setCursorPos(2, 2); // a hovered row or its tooltip would cover others
        ctx.runOnClient(mc -> {
            Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
            mc.options.guiScale().set(gui);
            mc.resizeGui();
        });
        ctx.waitTicks(5);
        int[] panel = (int[]) Mod.call(page, "themedPanelBounds");
        c.check(name + ": the page fits the window", panel[0] >= 0 && panel[1] >= 0 && panel[0] + panel[2] <= page.width
                && panel[1] + panel[3] <= page.height && panel[2] >= 200, java.util.Arrays.toString(panel));
        copy(ctx, name);
    }

    private static void copy(ClientGameTestContext ctx, String name) throws Exception {
        Path taken = ctx.takeScreenshot(Report.fileName(SHOTS + "-" + name));
        Path dir = PickedJarCases.buildDir().resolve("k560-shots");
        Files.createDirectories(dir);
        Files.copy(taken, dir.resolve(name + ".png"), StandardCopyOption.REPLACE_EXISTING);
    }
}
