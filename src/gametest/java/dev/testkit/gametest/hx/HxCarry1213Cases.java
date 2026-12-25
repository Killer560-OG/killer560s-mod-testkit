package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch carry-tracker-redo-1213: /carry is the only command and opens the Carry Tracker menu. Each case drives the
 * menu's own boxes and buttons with clicks and asserts the carry list, the counts, the payments due or the run page moved.
 */
final class HxCarry1213Cases {

    private static final String CT = "carrytracker.CarryTracker";
    private static final String CFG = "carrytracker.CarryTrackerConfig";
    private static final String SCREEN = "carrytracker.CarryScreen";
    private static final String HUD = "carrytracker.CarryHud";

    private HxCarry1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-carry-command", HxCarry1213Cases::command);
        s.test("1213-carry-add", HxCarry1213Cases::add);
        s.test("1213-carry-run", HxCarry1213Cases::realRun);
        s.test("1213-carry-lowscore", HxCarry1213Cases::lowScore);
        s.test("1213-carry-payment", HxCarry1213Cases::payment);
        s.test("1213-carry-detail", HxCarry1213Cases::detail);
        s.test("1213-carry-persist", HxCarry1213Cases::persist);
        s.test("1213-carry-migrate", HxCarry1213Cases::migrate);
        s.test("1215-carry-dropdowns", HxCarry1213Cases::dropdowns);
    }

    // ---- the mod ----

    static void drain(Session c) {
        run(c, () -> Mod.staticCall(CT, "drainForTest"));
        c.ctx().waitTicks(3);
    }

    static Object carry(Session c, String name) {
        return c.onClient(mc -> ((List<?>) Mod.staticCall(CT, "carries")).stream()
                .filter(x -> name.equalsIgnoreCase((String) Mod.call(x, "name"))).findFirst().orElse(null));
    }

    static long num(Object carry, String field) {
        return ((Number) Mod.call(carry, field)).longValue();
    }

    static void record(Session c, String floor, String... party) {
        run(c, () -> Mod.staticCall(CT, "recordForTest", floor, 302_000L, 301, List.of(party), true));
        drain(c);
    }

    static String lastAlert(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(CT, "lastAlertForTest"));
    }

    static int alerts(Session c) {
        return ((Number) c.onClient(mc -> Mod.staticCall(CT, "alertsForTest"))).intValue();
    }

    static void clear(Session c) {
        run(c, () -> {
            McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), null);
            for (Object x : (List<?>) Mod.staticCall(CT, "carries")) {
                Mod.staticCall(CT, "remove", Mod.call(x, "name"), null);
            }
        });
        drain(c);
    }

    // ---- the menu ----

    static void openMenu(Session c) {
        run(c, () -> net.minecraft.client.Minecraft.getInstance().player.connection.sendCommand("carry"));
        c.waitUntil("the /carry menu is open", mc -> McCompat.screen(mc) != null
                && McCompat.screen(mc).getClass().getName().endsWith(SCREEN), 100);
        drain(c);
    }

    private static AbstractWidget widget(Screen screen, String label) {
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget w && w.getMessage().getString().equals(label)) {
                return w;
            }
        }
        throw new AssertionError("no widget '" + label + "' on the carry menu: " + screen.children().stream()
                .map(x -> x instanceof AbstractWidget w ? w.getMessage().getString() : x.toString()).toList());
    }

    private static void fill(Session c, String label, String value) {
        run(c, () -> ((EditBox) widget(McCompat.screen(net.minecraft.client.Minecraft.getInstance()), label)).setValue(value));
    }

    static void clickAt(Session c, double x, double y) {
        run(c, () -> McCompat.screen(net.minecraft.client.Minecraft.getInstance())
                .mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(McKeys.mouse(0), 0)), false));
        c.ctx().waitTicks(2);
        drain(c);
    }

    private static void press(Session c, String label) {
        int[] at = c.onClient(mc -> {
            AbstractWidget w = widget(McCompat.screen(mc), label);
            c.check(w.active, "'" + label + "' is grayed out");
            return new int[]{w.getX() + w.getWidth() / 2, w.getY() + w.getHeight() / 2};
        });
        clickAt(c, at[0], at[1]);
    }

    static void openRow(Session c, int row) {
        int[] at = c.onClient(mc -> (int[]) Mod.call(McCompat.screen(mc), "rowPointForTest", row));
        clickAt(c, at[0], at[1]);
    }

    static String status(Session c) {
        return c.onClient(mc -> (String) Mod.call(McCompat.screen(mc), "statusForTest"));
    }

    static String page(Session c) {
        return c.onClient(mc -> String.join("\n", ((List<?>) Mod.call(McCompat.screen(mc), "pageForTest")).stream()
                .map(String::valueOf).toList()).replaceAll("§.", ""));
    }

    /** Types the fields and presses Add. */
    static void addInMenu(Session c, String name, String runs, String every, String amount) {
        fill(c, "Player Name", name);
        fill(c, "Runs", runs);
        fill(c, "Pay Every", every);
        fill(c, "Amount", amount);
        press(c, "Add");
    }

    static void shot(Session c, String tag) {
        c.ctx().waitTicks(5);
        Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-" + tag));
        c.note("screenshot " + p);
    }

    // ---- cases ----

    private static void command(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            String tree = c.onClient(mc -> {
                var root = net.fabricmc.fabric.impl.command.client.ClientCommandInternals.getActiveDispatcher().getRoot();
                var node = root.getChild("carry");
                List<String> others = root.getChildren().stream().map(n -> n.getName())
                        .filter(n -> n.contains("carry") && !n.equals("carry")).toList();
                return node == null ? "no /carry" : "children=" + node.getChildren().size() + " runs="
                        + (node.getCommand() != null) + " others=" + others;
            });
            c.check(tree.equals("children=0 runs=true others=[]"), "carry commands: " + tree);
            openMenu(c);
            c.note("/carry opens the menu; " + tree);
            clear(c);
        }
    }

    private static void add(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            clear(c);
            openMenu(c);
            addInMenu(c, "bad name!", "5", "", "");
            c.check(carry(c, "bad name!") == null && status(c).startsWith("Type the player's name"), "bad name: " + status(c));
            addInMenu(c, "HxCarryA", "10", "3", "");
            c.check(carry(c, "HxCarryA") == null && status(c).contains("Pay Every and Amount"), "no amount: " + status(c));
            addInMenu(c, "HxCarryA", "10", "3", "5m");
            Object a = carry(c, "HxCarryA");
            c.check(a != null && num(a, "runs") == 10 && num(a, "every") == 3 && num(a, "amount") == 5_000_000L
                    && "F7".equals(Mod.call(a, "floor")) && num(a, "done") == 0, "added: " + a + " / " + status(c));
            addInMenu(c, "hxcarrya", "4", "", "");
            c.check(status(c).contains("already on the list"), "duplicate: " + status(c));
            addInMenu(c, "HxCarryB", "4", "", "");
            c.check(carry(c, "HxCarryB") != null, "second carry: " + status(c));
            shot(c, "list");
            c.note("added " + a);
            clear(c);
        }
    }

    /** The carry menu's drop-downs, left to right (rebuilt with the screen, so looked up fresh each time). */
    private static List<AbstractWidget> dropdownWidgets(Session c) {
        return c.onClient(mc -> McCompat.screen(mc).children().stream()
                .filter(x -> x.getClass().getName().endsWith("gui.DropdownWidget")).map(x -> (AbstractWidget) x)
                .sorted(java.util.Comparator.comparingInt(AbstractWidget::getX)).toList());
    }

    /** Opens a drop-down by a real click and returns its choices. */
    @SuppressWarnings("unchecked")
    private static List<String> openList(Session c, AbstractWidget dd) {
        clickAt(c, dd.getX() + dd.getWidth() / 2.0, dd.getY() + dd.getHeight() / 2.0);
        c.check(c.onClient(mc -> (Boolean) Mod.call(dd, "isOpen")), "a click did not open the drop-down");
        return c.onClient(mc -> (List<String>) Mod.call(dd, "optionLabels"));
    }

    /** A real click on choice {@code index} of the open drop-down. */
    private static void pick(Session c, AbstractWidget dd, int index) {
        int[] at = c.onClient(mc -> (int[]) Mod.call(dd, "optionBounds", index));
        c.check(at != null, "choice " + index + " is not in view");
        if (at != null) {
            clickAt(c, at[0] + at[2] / 2.0, at[1] + at[3] / 2.0);
        }
    }

    private static String nameBox(Session c) {
        return c.onClient(mc -> ((EditBox) widget(McCompat.screen(mc), "Player Name")).getValue());
    }

    /**
     * Mod branch carry-dropdown-1215: beside the Player Name box a drop-down lists the party (not you; "No party" when
     * alone; read again each time it opens) and a pick fills the box, which stays typeable; Floor is a drop-down too.
     */
    private static void dropdowns(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            clear(c);
            hub(c); // the run cases leave their dungeon up, and its tab list fills the party again within 10 ticks
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
            openMenu(c);
            List<AbstractWidget> dds = dropdownWidgets(c);
            c.check(dds.size() == 2, "the add form does not have a party drop-down and a Floor drop-down: " + dds.size());
            if (dds.size() != 2) {
                return;
            }
            AbstractWidget party = dds.get(0);
            List<String> alone = openList(c, party);
            c.check(alone.equals(List.of("No party")), "alone, the party list is not 'No party': " + alone);
            pick(c, party, 0);
            c.check(nameBox(c).isEmpty() && !c.onClient(mc -> (Boolean) Mod.call(party, "isOpen")),
                    "picking 'No party' changed the name box or left the list open: '" + nameBox(c) + "'");

            // A party arrives while the menu is open: the SAME widget lists it on its next open.
            String self = c.onClient(mc -> mc.getUser().getName());
            c.hx().chat("Party Members (4)");
            c.hx().chat("Party Leader: [MVP+] HxLead \u25cf");
            c.hx().chat("Party Moderators: HxMateA \u25cf");
            c.hx().chat("Party Members: [VIP] HxMateB \u25cf " + self + " \u25cf ");
            c.waitUntil("the party is known", mc -> ((List<?>) Mod.staticCall("leapmenu.PartyTracker", "teammates")).size() == 3, 60);
            List<String> listed = openList(c, party);
            c.check(listed.size() == 4 && listed.get(0).equals("Party members")
                    && new java.util.HashSet<>(listed).containsAll(List.of("HxLead", "HxMateA", "HxMateB"))
                    && !listed.contains(self), "the party list is not the three teammates without " + self + ": " + listed);
            int mate = listed.indexOf("HxMateB");
            if (mate < 0) {
                return;
            }
            shot(c, "party-open");
            pick(c, party, mate);
            c.check("HxMateB".equals(nameBox(c)), "picking HxMateB did not fill the name box: '" + nameBox(c) + "'");

            // Floor: a pick by click is what the carry is added with.
            AbstractWidget floor = dropdownWidgets(c).get(1);
            List<String> floors = openList(c, floor);
            c.check(floors.size() >= 14 && floors.contains("F7"), "the Floor choices: " + floors);
            int next = floors.indexOf(floor.getMessage().getString()) + 1;
            pick(c, floor, next);
            fill(c, "Runs", "4");
            press(c, "Add");
            Object b = carry(c, "HxMateB");
            String saved = b == null ? null : (String) Mod.call(b, "floor");
            c.check(b != null && num(b, "runs") == 4 && !"F7".equals(saved)
                            && floors.get(next).equals(Mod.staticCall(CT, "floorName", saved)),
                    "HxMateB was not added on " + floors.get(next) + ": " + b + " / " + status(c));

            // The box still takes anyone typed.
            addInMenu(c, "HxTyped", "2", "", "");
            c.check(carry(c, "HxTyped") != null, "a typed name was not added: " + status(c));

            // A carry's page: no name box, so no party list; Floor shows the saved floor.
            int row = c.onClient(mc -> {
                List<?> all = (List<?>) Mod.staticCall(CT, "carries");
                for (int i = 0; i < all.size(); i++) {
                    if ("HxMateB".equals(Mod.call(all.get(i), "name"))) {
                        return i;
                    }
                }
                return -1;
            });
            openRow(c, row);
            List<AbstractWidget> page = dropdownWidgets(c);
            c.check(page.size() == 1 && page.get(0).getMessage().getString().equals(floors.get(next)),
                    "the carry's page Floor drop-down: " + page.stream().map(w -> w.getMessage().getString()).toList());
            c.note("party list " + listed + ", floor " + saved);
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
            clear(c);
        }
    }

    private static void playRun(Session c) {
        playRun(c, 300, true);
    }

    /** One real run end from chat; {@code cleared} false leaves out the Defeated line, as a failed floor does. */
    private static void playRun(Session c, int score, boolean cleared) {
        run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        send(c, "chat.run-start");
        if ((Boolean) Mod.staticCall(CT, "tracking")) {
            c.waitUntil("a run is tracked", mc -> (Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 40);
        }
        c.ctx().waitTicks(5);
        send(c, "chat.extra-stats");
        if (cleared) {
            c.hx().chat("            ☠ Defeated Necron in 05m 02s");
        }
        c.hx().chat("             Team Score: " + score + " (S)");
        c.waitUntil("the run was assembled", mc -> !(Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 400);
        drain(c);
    }

    /** A real finished run, Run Summary OFF: it counts for the carry on this floor only, and only while tracking is on. */
    private static void realRun(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Hud", true).with(CFG, "FinishedAlert", true)
                .with("runsummary.RunSummaryConfig", "Enabled", false)) {
            clear(c);
            dungeon(c);
            run(c, () -> {
                Mod.staticCall(CT, "warm", (Object) null);
                Mod.staticCall(CT, "drainForTest");
                Mod.staticCall(CT, "add", "HxMateA", 2, "F7", 270, 0, 0L, null);
                Mod.staticCall(CT, "add", "HxMateB", 2, "M7", 270, 0, 0L, null);
                Mod.staticCall(CT, "add", "HxAbsent", 2, "F7", 270, 0, 0L, null);
            });
            drain(c);
            playRun(c);
            c.check(num(carry(c, "HxMateA"), "done") == 1, "F7 carry in an F7 party: " + carry(c, "HxMateA"));
            c.check(num(carry(c, "HxMateB"), "done") == 0, "M7 carry counted an F7 run: " + carry(c, "HxMateB"));
            c.check(num(carry(c, "HxAbsent"), "done") == 0, "a player not in the party was counted");
            run(c, () -> Mod.set(CFG, "setEnabled", false));
            playRun(c);
            c.check(num(carry(c, "HxMateA"), "done") == 1, "tracking OFF still counted: " + carry(c, "HxMateA"));
            run(c, () -> Mod.set(CFG, "setEnabled", true));
            playRun(c);
            c.waitUntil("the HUD row", mc -> ((List<?>) Mod.staticCall(HUD, "lastLinesForTest")).contains("HxMateA F7  2/2 done"), 100);
            c.check(lastAlert(c).equals("HxMateA is finished: 2/2 runs done."), "finished alert: " + lastAlert(c));
            c.note("real runs counted HxMateA 2/2, HxMateB (M7) 0; " + lastAlert(c));
            clear(c);
            run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        }
    }

    /** A run below the required score, and a failed one, do not count and say why; +1 / -1 fix the count by hand. */
    private static void lowScore(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with("runsummary.RunSummaryConfig", "Enabled", false)) {
            clear(c);
            dungeon(c);
            openMenu(c);
            addInMenu(c, "HxMateA", "5", "", "");
            c.check(num(carry(c, "HxMateA"), "minScore") == 270, "default score: " + carry(c, "HxMateA"));
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), null));
            playRun(c, 250, true);
            c.check(num(carry(c, "HxMateA"), "done") == 0, "a 250 run counted for S 270: " + carry(c, "HxMateA"));
            playRun(c, 300, false);
            c.check(num(carry(c, "HxMateA"), "done") == 0, "a failed run counted: " + carry(c, "HxMateA"));
            playRun(c, 280, true);
            c.check(num(carry(c, "HxMateA"), "done") == 1, "a 280 run did not count: " + carry(c, "HxMateA"));
            record(c, "F7", "Someone");
            openMenu(c);
            openRow(c, 0);
            String text = page(c);
            c.check(text.contains("S 270+") && text.contains("Not counted: score 250, needs 270")
                    && text.contains("Not counted: failed run") && text.contains("Not counted: not in the run"), "page: " + text);
            shot(c, "not-counted");
            press(c, "+1 Run");
            c.check(num(carry(c, "HxMateA"), "done") == 2 && page(c).contains("One run added by you"), "+1: " + page(c));
            press(c, "-1 Run");
            c.check(num(carry(c, "HxMateA"), "done") == 1 && page(c).contains("One run removed by you"), "-1: " + page(c));
            c.note("250 and a failed run not counted, 280 counted, +1/-1 by hand");
            clear(c);
            run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
        }
    }

    private static void payment(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            clear(c);
            openMenu(c);
            addInMenu(c, "HxPayer", "5", "2", "5m");
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), null));
            int before = alerts(c);
            record(c, "F7", "HxPayer");
            c.check(num(carry(c, "HxPayer"), "owed") == 0 && alerts(c) == before, "due after 1 of 2");
            record(c, "F7", "HxPayer");
            c.check(num(carry(c, "HxPayer"), "owed") == 5_000_000L && alerts(c) == before + 1
                    && lastAlert(c).equals("HxPayer owes you 5.00M (2/5 runs)"), "due at 2: " + carry(c, "HxPayer") + " " + lastAlert(c));
            record(c, "F7", "HxPayer");
            record(c, "F7", "HxPayer");
            c.check(num(carry(c, "HxPayer"), "owed") == 10_000_000L, "two payments unpaid: " + carry(c, "HxPayer"));
            openMenu(c);
            openRow(c, 0);
            c.check(page(c).contains("Due now: 10.00M"), "page: " + page(c));
            shot(c, "due");
            press(c, "Mark Paid");
            c.check(num(carry(c, "HxPayer"), "owed") == 5_000_000L, "after Mark Paid: " + carry(c, "HxPayer"));
            press(c, "Mark Paid");
            c.check(num(carry(c, "HxPayer"), "owed") == 0 && page(c).contains("Nothing due"), "after both: " + page(c));
            press(c, "Undo Paid");
            c.check(num(carry(c, "HxPayer"), "owed") == 5_000_000L, "after Undo Paid: " + carry(c, "HxPayer"));
            c.note("5.00M due at 2/5, 10.00M at 4/5, paid and undone from the page");
            clear(c);
        }
    }

    private static void detail(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            clear(c);
            openMenu(c);
            addInMenu(c, "HxDetail", "5", "", "");
            record(c, "F7", "HxDetail");
            record(c, "F7", "HxDetail");
            openRow(c, 0);
            String text = page(c);
            c.check(text.contains("HxDetail") && text.contains("2/5 runs") && text.contains("score 301")
                    && text.contains("average score 301"), "run page: " + text);
            c.check(text.lines().filter(l -> l.startsWith("Deaths: team")).count() == 2, "two runs expected: " + text);
            shot(c, "page");
            fill(c, "Runs", "8");
            press(c, "Save");
            c.check(num(carry(c, "HxDetail"), "runs") == 8 && num(carry(c, "HxDetail"), "done") == 2 && page(c).contains("2/8 runs"),
                    "edit kept the runs: " + carry(c, "HxDetail") + " " + status(c));
            press(c, "Remove");
            c.check(carry(c, "HxDetail") == null, "Remove left the carry");
            c.note("page listed 2 runs, edit to 8 kept them, Remove dropped the carry");
            clear(c);
        }
    }

    private static void persist(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            clear(c);
            openMenu(c);
            addInMenu(c, "HxKeep", "6", "2", "500k");
            record(c, "F7", "HxKeep");
            record(c, "F7", "HxKeep");
            run(c, () -> Mod.staticCall(CT, "pay", "HxKeep", 1, null));
            drain(c);
            run(c, () -> Mod.staticCall(CT, "reloadForTest"));
            c.ctx().waitTicks(3);
            Object k = carry(c, "HxKeep");
            c.check(k != null && num(k, "runs") == 6 && num(k, "done") == 2 && num(k, "paid") == 500_000L && num(k, "amount") == 500_000L,
                    "after a restart: " + k);
            int history = ((List<?>) c.onClient(mc -> Mod.staticCall(CT, "history", k))).size();
            c.check(history == 2, "history after a restart: " + history);
            run(c, () -> Mod.staticCall(CT, "remove", "HxKeep", null));
            drain(c);
            run(c, () -> Mod.staticCall(CT, "add", "HxKeep", 3, "F7", 270, 0, 0L, null));
            drain(c);
            Object again = carry(c, "HxKeep");
            c.check(num(again, "done") == 0 && num(again, "paid") == 0 && ((List<?>) c.onClient(mc -> Mod.staticCall(CT, "history", again))).isEmpty(),
                    "a re-added carry kept old runs or coins: " + again);
            c.note("restart kept " + k + " and 2 runs; re-add started empty");
            clear(c);
        }
    }

    /**
     * A client list saved by the older tracker moves into the records once, as Any Floor; payments it only counted become coins;
     * its HUD and alert, which came with the tracker, stay on.
     */
    private static void migrate(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "Hud", false).with(CFG, "FinishedAlert", false)) {
            clear(c);
            run(c, () -> {
                Mod.staticCall(CT, "add", "HxMarks", 4, "F7", 270, 1, 2_000_000L, null);
                Mod.staticCall(CT, "drainForTest");
                com.google.gson.JsonObject marks = new com.google.gson.JsonObject();
                marks.addProperty("hxmarks", 3);
                ((com.google.gson.JsonObject) Mod.field(CT, "root")).add("paid", marks);
            });
            run(c, () -> {
                Path p = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-carrytracker.json");
                try {
                    Files.createDirectories(p.getParent());
                    Files.writeString(p, "{\"enabled\":true,\"tracked\":[{\"name\":\"HxOld\",\"runs\":7}]}");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                Mod.staticCall(CFG, "load");
                Mod.staticCall(CT, "refresh", (Object) null);
            });
            drain(c);
            Object old = carry(c, "HxOld");
            c.check(old != null && num(old, "runs") == 7 && "Any".equals(Mod.call(old, "floor")), "migrated: " + old);
            record(c, "M3", "HxOld");
            c.check(num(carry(c, "HxOld"), "done") == 1, "an Any Floor carry did not count M3: " + carry(c, "HxOld"));
            String file = c.onClient(mc -> {
                try {
                    return Files.readString((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-carrytracker.json"));
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            c.check(!file.contains("HxOld"), "the old list is still in the settings file: " + file);
            c.check((Boolean) c.onClient(mc -> Mod.get(CFG, "isHud")) && (Boolean) c.onClient(mc -> Mod.get(CFG, "isFinishedAlert")),
                    "an older settings file with the tracker on lost its HUD or its finished alert");
            run(c, () -> Mod.staticCall(CT, "reloadForTest"));
            c.check(num(carry(c, "HxMarks"), "paid") == 6_000_000L, "three payments of 2.00M marked paid before: " + carry(c, "HxMarks"));
            c.note("HxOld moved to the records as Any Floor, 7 runs; HxMarks 6.00M paid; HUD and alert stayed on");
            // load() made a new config object, so the settings above restore the old one only.
            run(c, () -> {
                for (String s : List.of("setEnabled", "setHud", "setFinishedAlert")) {
                    Mod.set(CFG, s, false);
                }
                Mod.call(Mod.cfg(CFG), "save");
            });
            clear(c);
        }
    }
}
