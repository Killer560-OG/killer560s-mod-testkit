package dev.testkit.server.hx.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.testkit.server.hx.HxChestMenu;
import dev.testkit.server.hx.HxEvents;
import dev.testkit.server.hx.HxPrimitives;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Floor 7 terminals with Hypixel's click mechanics, server side.
 *
 * <p>Every rule here is ported from the mod's own sources at f40ec89 (paths under
 * {@code src/main/java/com/killer560/hub/}), never invented:
 * <ul>
 *   <li>titles: {@code terminals/TerminalType.java:12-17} (regexes) and {@code termism/TermismPracticeScreen.java:776-786}
 *       (the concrete "What starts with: 'X'?" / "Select all the RED items!" / SILVER for light gray);</li>
 *   <li>grid shapes and click results: {@code termism/TermismPracticeScreen.java} generators (Panes 5x3 :384, Rubix
 *       3x3 :407, Numbers 2x7 counts 1-14 :420, Starts With 3x7 :435, Select 4x7 :496, Melody 9x6 :270-330) and
 *       {@code handleCellClick} :533-614 (Rubix left = forward / right = backward through ORANGE YELLOW GREEN BLUE RED
 *       :60; Numbers only the lowest count; Melody only column 7 of the current row while the lime marker sits on
 *       the magenta column, every 500 ms :75);</li>
 *   <li>Panes TOGGLES (a re-click turns a correct pane back to wrong): {@code terminals/TerminalSolverFeature.java:193}
 *       and :245;</li>
 *   <li>a correct Starts With / Select pick GLINTS rather than vanishing: {@code TerminalSolverFeature.java:1538}
 *       (solveStartsWith) and :1570 (solveSelect);</li>
 *   <li>filler: a black pane with an empty name, {@code experiments/ExperimentSolver.java:566};</li>
 *   <li>Melody's slot model: buttons 16/25/34/43 ({@code TerminalSolverFeature.java:215}), marker row = slot/9 - 1.</li>
 * </ul>
 * Both layouts of Hypixel's 2026-10-06 update (killer560: Melody 3 rows instead of 4, "Click in order!" 10 numbers
 * instead of 14): {@code bandRows} (Melody, default 4) and {@code count} (Numbers, default 14). The NEW boards' exact
 * shape is not known yet - this builds a 3-row Melody as the same board one band row shorter (a 5-row chest, buttons
 * 16/25/34, markers in rows 0 and 4) and 10 numbers as a centered 2x5. Change them here once the real ones are seen.
 * Where the grid sits inside the chest (one border row/column of filler) is the testkit's choice - nothing in the mod
 * pins it, and the mod's solver is position-independent (it reads every slot but the player's 36).
 */
final class HxTerminals {

    static final String SCRIPT = "hx.terminal";

    enum Type { PANES, RUBIX, NUMBERS, STARTS_WITH, SELECT, MELODY }

    /** TermismPracticeScreen.java:60 - Rubix cycle order. */
    private static final String[] RUBIX = {"orange", "yellow", "green", "blue", "red"};

    /** TermismPracticeScreen.java:178-187 - one display name + wool per color (the solver's SELECT_PREFIXES,
     *  TerminalSolverFeature.java:95-104, accepts these names). Key = the title color word. */
    private static final Map<String, String[]> SELECT = new LinkedHashMap<>();

    static {
        SELECT.put("RED", new String[]{"Rose", "minecraft:red_wool"});
        SELECT.put("GREEN", new String[]{"Cactus", "minecraft:green_wool"});
        SELECT.put("BLUE", new String[]{"Lapis", "minecraft:blue_wool"});
        SELECT.put("BROWN", new String[]{"Cocoa", "minecraft:brown_wool"});
        SELECT.put("WHITE", new String[]{"Bone", "minecraft:white_wool"});
        SELECT.put("BLACK", new String[]{"Ink", "minecraft:black_wool"});
        SELECT.put("YELLOW", new String[]{"Dandelion", "minecraft:yellow_wool"});
        SELECT.put("SILVER", new String[]{"Silver", "minecraft:light_gray_wool"});
    }

    /** A subset of TermismPracticeScreen.java:89-170 STARTS_WITH_POOL (name, item). That pool is the mod's own practice
     *  set ("Not Hypixel's exact real item pool", :86) - the solver only reads the name's first letter. */
    private static final String[][] STARTS_WITH_POOL = {
            {"Stick", "minecraft:stick"}, {"String", "minecraft:string"}, {"Saddle", "minecraft:saddle"},
            {"Snowball", "minecraft:snowball"}, {"Sponge", "minecraft:sponge"}, {"Slimeball", "minecraft:slime_ball"},
            {"Shears", "minecraft:shears"}, {"Sugar", "minecraft:sugar"}, {"Shield", "minecraft:shield"},
            {"Salmon", "minecraft:salmon"}, {"Spider Eye", "minecraft:spider_eye"},
            {"Feather", "minecraft:feather"}, {"Flint", "minecraft:flint"}, {"Egg", "minecraft:egg"},
            {"Emerald", "minecraft:emerald"}, {"Torch", "minecraft:torch"}, {"Ladder", "minecraft:ladder"},
            {"Bucket", "minecraft:bucket"}, {"Bread", "minecraft:bread"}, {"Bone", "minecraft:bone"},
            {"Coal", "minecraft:coal"}, {"Compass", "minecraft:compass"}, {"Clock", "minecraft:clock"},
            {"Diamond", "minecraft:diamond"}, {"Redstone", "minecraft:redstone"}, {"Paper", "minecraft:paper"},
            {"Pumpkin", "minecraft:pumpkin"}, {"Melon", "minecraft:melon"}, {"Apple", "minecraft:apple"},
            {"Arrow", "minecraft:arrow"}, {"Gunpowder", "minecraft:gunpowder"}, {"Book", "minecraft:book"},
            {"Golden Apple", "minecraft:golden_apple"}, {"Wheat", "minecraft:wheat"}, {"Obsidian", "minecraft:obsidian"},
    };

    /** One open terminal. */
    static final class Terminal implements HxMenus.Ticking {
        final Type type;
        final int rows;
        final int[] grid;
        final Random rng;
        final String title;
        /** What the window is opened with: {@link #title}, or it wrapped in {@code titlePrefix}/{@code titleSuffix} (a
         *  resource-pack GUI title carries private-use glyphs and color codes round the text). */
        String displayTitle;
        final boolean closeOnSolve;
        final int melodyInterval;
        String letter;
        String colorWord;
        int containerId = -1;
        boolean solved;
        int clicks;
        int wrong;
        /** The next this-many clicks are dropped with no answer (the board unchanged, nothing re-sent). */
        int dropClicks;
        /** Drops the click that would solve the board (the last wrong slot), once (1108 last-pane case). */
        boolean dropFinal;
        boolean dropReopen;
        /** clickorder-1116 "invSync": every taken click is first answered with a full update of the player's OWN inventory
         *  (window 0), then the board's slot change (window N), the way a server keeps the hotbar items current while a
         *  terminal is open: two windows' packets interleave. */
        boolean invSync;
        /** How many times the final click is dropped (dropFinal; 1 unless "dropFinalTimes"). */
        int dropFinalTimes = 1;
        /** Answers the click that solves the board, then puts that slot back as it was two ticks later, once (1108). */
        boolean revertFinal;
        int reverted;
        int dropped;
        long openedTick;
        long firstTick = -1;
        long lastTick = -1;
        long solvedTick = -1;
        final Map<Long, Integer> perTick = new LinkedHashMap<>();
        // Melody (TermismPracticeScreen.java:270-330)
        int melodyRow = 1;
        /** Melody's band rows: 4 (old) or 3 (2026-10-06 update); the chest is bandRows + 2 rows. */
        int melodyBandRows = 4;
        int melodyTarget;
        int melodyLime = 1;
        int melodyDir = 1;
        long melodyLastMove;
        /** Wall time of the last pane step, and the wall time between the last two steps: a step gap far under
         *  interval x 50 ms is the server running ticks back to back to catch up after a stall ("Can't keep up"). */
        long melodyLastMoveNanos;
        long melodyPrevStepGapMs = -1;
        /** The longest wall time between two pane steps of this board (a server stall shows here; melody-1126d). */
        long melodyMaxStepGapMs = -1;
        /** {@code keepDone}: a finished row keeps its lime pane where it was clicked and its lime terracotta, the
         *  board shape Odin's MelodyHandler copes with by taking the LAST lime pane / lime terracotta (indexOfLast,
         *  javap Odin 0.3.1). Off = every row is redrawn (TermismPracticeScreen / Odin's MelodySim). */
        boolean melodyKeepDone;
        /** {@code freeze}: the marker stops moving on its own, so a test can put it exactly where it wants. */
        boolean melodyFrozen;
        /** {@code keepTarget}: the target column stays the same for every row (no re-roll after a correct click), so a
         *  lookahead burst - which gambles on exactly that - lands correct (testkit 275-277). */
        boolean melodyKeepTarget;
        /** Per band row (index row - 1), the target a row gets when it starts ("targets", melody-1111); null = random. */
        int[] melodyTargets;
        /** Steps where the pane left the current row's target with no correct click: a pass the player missed. */
        int melodyMissedPasses;
        /** Real Hypixel shows the next row about 400 ms after the click that finished the row ("rowDelay", ticks; the
         *  owner's 2026-11-23 F7 log: rows showed ~500 ms after the click at 75-120 ms ping). A click before it is ignored.
         *  0 = the next row at once. {@code melodyAdvanceAt} is -1 when no advance is pending. */
        int melodyRowDelay;
        long melodyAdvanceAt = -1;
        /** "rowAtStep" (melody-edges-missed-1126, his Hypixel logs 11-23..25): Hypixel starts the next row only at the pane's
         *  next step, ~500 ms after the click, with the pane already one column on (a row clicked on column 5 shows the next
         *  row with the pane on 4). {@code melodyAdvanceAt} is {@link #AT_STEP} while that advance is pending. */
        boolean melodyRowAtStep;
        /** "rowBlind" (melody-edge-skip-1128, his Hypixel logs 11-10..19 and his own play): the next row is the active one
         *  AT the click that finished a row, with its target, and the board only draws it at the pane's next step. A click
         *  on its button before that is taken when the pane is on its target (the edge burst), else just a wrong click.
         *  {@code melodyUndrawn} is true from such a click until that step. */
        boolean melodyRowBlind;
        boolean melodyUndrawn;
        static final long AT_STEP = Long.MAX_VALUE;
        /** Server tick the active row's pane last arrived on its target (-1 = not on it), and per correct click how many
         *  ticks after that arrival it came: the wire-side "how fast was each row taken". */
        long melodyOnTargetSince = -1;
        final JsonArray melodyOnTargetLags = new JsonArray();

        void noteMelodyOnTarget(long now) {
            boolean on = melodyAdvanceAt < 0 && melodyLime == melodyTarget && melodyRow <= melodyBandRows;
            melodyOnTargetSince = on ? (melodyOnTargetSince >= 0 ? melodyOnTargetSince : now) : -1;
        }
        final Map<Integer, Integer> melodyDoneCol = new LinkedHashMap<>();

        Terminal(Type type, long seed, String title, int rows, int[] grid, boolean closeOnSolve, int melodyInterval) {
            this.type = type;
            this.rng = new Random(seed);
            this.title = title;
            this.displayTitle = title;
            this.rows = rows;
            this.grid = grid;
            this.closeOnSolve = closeOnSolve;
            this.melodyInterval = melodyInterval;
        }

        /** termplus-1112 "parts": the open carries an EMPTY window; slot i goes out with part i % parts, part p at 3 + partGap * p
         *  server ticks after the open (one ContainerSetSlot per slot, like Hypixel describing a board slot by slot). */
        final List<Map<Integer, ItemStack>> heldParts = new ArrayList<>();
        int partGap = 30;
        int partsSent;

        @Override
        public void tick(MinecraftServer server, HxChestMenu menu, ServerPlayer player) {
            if (partsSent < heldParts.size() && server.getTickCount() - openedTick >= 3L + (long) partGap * partsSent) {
                heldParts.get(partsSent++).forEach((slot, stack) -> menu.items().setItem(slot, stack));
                menu.broadcastChanges();
                JsonObject d = new JsonObject();
                d.addProperty("tick", server.getTickCount());
                d.addProperty("part", partsSent);
                d.addProperty("last", partsSent == heldParts.size());
                HxEvents.custom("terminal.part", player, d);
            }
            if (type != Type.MELODY || solved || melodyFrozen) {
                return;
            }
            long now = server.getTickCount();
            if (melodyAdvanceAt >= 0 && now >= melodyAdvanceAt) {
                melodyAdvanceAt = -1;
                melodyRow++;
                noteMelodyOnTarget(now);
                drawMelody(server, menu);
                menu.broadcastChanges();
            }
            if (now - melodyLastMove < melodyInterval) {
                return;
            }
            melodyLastMove = now;
            if (melodyLime == melodyTarget && melodyAdvanceAt < 0 && !melodyUndrawn) {
                melodyMissedPasses++;
            }
            long wall = System.nanoTime();
            melodyPrevStepGapMs = melodyLastMoveNanos == 0 ? -1 : (wall - melodyLastMoveNanos) / 1_000_000L;
            melodyMaxStepGapMs = Math.max(melodyMaxStepGapMs, melodyPrevStepGapMs);
            melodyLastMoveNanos = wall;
            melodyLime += melodyDir;
            if (melodyLime == 1 || melodyLime == 5) {
                melodyDir *= -1;
            }
            melodyUndrawn = false;
            if (melodyAdvanceAt == AT_STEP) {
                melodyAdvanceAt = -1;
                melodyRow++;
            }
            noteMelodyOnTarget(now);
            drawMelody(server, menu);
            menu.broadcastChanges();
        }

        void drawMelody(MinecraftServer server, HxChestMenu menu) {
            for (int i = 0; i < rows * 9; i++) {
                menu.items().setItem(i, melodyItem(server, i % 9, i / 9));
            }
        }

        /** TermismPracticeScreen.java:289-313, melodyItemFor. */
        ItemStack melodyItem(MinecraftServer server, int col, int row) {
            boolean inBand = row >= 1 && row <= melodyBandRows;
            if (col == melodyTarget && !inBand) {
                return HxMenus.stack(server, "minecraft:magenta_stained_glass_pane", 1);
            }
            if (col == melodyLime && row == melodyRow) {
                return HxMenus.stack(server, "minecraft:lime_stained_glass_pane", 1);
            }
            if (col >= 1 && col < 6 && row == melodyRow) {
                return HxMenus.stack(server, "minecraft:red_stained_glass_pane", 1);
            }
            if (col == 7 && row == melodyRow) {
                return HxMenus.stack(server, "minecraft:lime_terracotta", 1);
            }
            if (melodyKeepDone && inBand && row < melodyRow && melodyDoneCol.containsKey(row)) {
                if (col == melodyDoneCol.get(row)) {
                    return HxMenus.stack(server, "minecraft:lime_stained_glass_pane", 1);
                }
                if (col == 7) {
                    return HxMenus.stack(server, "minecraft:lime_terracotta", 1);
                }
            }
            if (col == 7 && inBand) {
                return HxMenus.stack(server, "minecraft:red_terracotta", 1);
            }
            if (col >= 1 && col < 6 && inBand) {
                return HxMenus.stack(server, "minecraft:white_stained_glass_pane", 1);
            }
            return ItemStack.EMPTY;
        }

        /** Slots that still need a click (for Numbers, in order; for Rubix, with the signed count). */
        JsonArray remaining(HxChestMenu menu) {
            JsonArray out = new JsonArray();
            if (type == Type.MELODY) {
                out.add(16 + (melodyRow - 1) * 9);
                return out;
            }
            List<int[]> nums = new ArrayList<>();
            for (int slot : grid) {
                ItemStack s = menu.items().getItem(slot);
                switch (type) {
                    case PANES -> {
                        if (id(s).equals("minecraft:red_stained_glass_pane")) {
                            out.add(slot);
                        }
                    }
                    case NUMBERS -> {
                        if (id(s).equals("minecraft:red_stained_glass_pane")) {
                            nums.add(new int[]{s.getCount(), slot});
                        }
                    }
                    case RUBIX -> {
                        // filled in below
                    }
                    case STARTS_WITH -> {
                        if (!s.isEmpty() && !s.hasFoil() && s.getHoverName().getString().toUpperCase(Locale.ROOT)
                                .startsWith(letter)) {
                            out.add(slot);
                        }
                    }
                    case SELECT -> {
                        if (!s.isEmpty() && !s.hasFoil() && s.getHoverName().getString()
                                .equalsIgnoreCase(SELECT.get(colorWord)[0])) {
                            out.add(slot);
                        }
                    }
                    default -> {
                    }
                }
            }
            if (type == Type.NUMBERS) {
                nums.sort((a, b) -> Integer.compare(a[0], b[0]));
                nums.forEach(n -> out.add(n[1]));
            }
            if (type == Type.RUBIX) {
                // Not "a solution" (any common color solves it) - the slots NOT of the majority color.
                Map<String, Integer> counts = new LinkedHashMap<>();
                for (int slot : grid) {
                    counts.merge(id(menu.items().getItem(slot)), 1, Integer::sum);
                }
                String major = counts.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
                for (int slot : grid) {
                    if (!id(menu.items().getItem(slot)).equals(major)) {
                        out.add(slot);
                    }
                }
            }
            return out;
        }

        JsonObject describe(HxChestMenu menu) {
            JsonObject o = new JsonObject();
            o.addProperty("terminal", type.name());   // not "type": HxEvents.custom would overwrite the event type
            o.addProperty("title", displayTitle);
            o.addProperty("plainTitle", title);
            o.addProperty("containerId", containerId);
            o.addProperty("rows", rows);
            if (type == Type.MELODY) {
                o.addProperty("bandRows", melodyBandRows);
                o.addProperty("missedPasses", melodyMissedPasses);
                o.addProperty("maxStepGapMs", melodyMaxStepGapMs);
                o.add("onTargetLags", melodyOnTargetLags.deepCopy());
            }
            o.addProperty("solved", solved);
            o.addProperty("clicks", clicks);
            o.addProperty("wrong", wrong);
            o.addProperty("openedTick", openedTick);
            o.addProperty("firstTick", firstTick);
            o.addProperty("lastTick", lastTick);
            o.addProperty("solvedTick", solvedTick);
            o.addProperty("maxClicksPerTick", perTick.values().stream().mapToInt(Integer::intValue).max().orElse(0));
            JsonArray g = new JsonArray();
            for (int slot : grid) {
                g.add(slot);
            }
            o.add("grid", g);
            if (menu != null) {
                o.add("remaining", remaining(menu));
                JsonObject board = new JsonObject();
                for (int slot : grid) {
                    ItemStack s = menu.items().getItem(slot);
                    board.addProperty(String.valueOf(slot), s.isEmpty() ? "" : id(s) + "x" + s.getCount()
                            + (s.hasFoil() ? "*" : "") + "|" + s.getHoverName().getString());
                }
                o.add("board", board);
            }
            return o;
        }
    }

    private static Terminal last;
    private static HxChestMenu lastMenu;

    private HxTerminals() {
    }

    static void register() {
        HxChestMenu.registerScript(SCRIPT, HxTerminals::onClick);
    }

    static String id(ItemStack s) {
        return s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    private static int[] gridOf(int rowStart, int rowCount, int colStart, int colCount) {
        int[] g = new int[rowCount * colCount];
        int k = 0;
        for (int r = rowStart; r < rowStart + rowCount; r++) {
            for (int c = colStart; c < colStart + colCount; c++) {
                g[k++] = r * 9 + c;
            }
        }
        return g;
    }

    /** menu.terminal {type, seed=1, count?, letter?, color?, interval=10, closeOnSolve=true, wrongFirst?, titlePrefix?,
     *  titleSuffix?} */
    static JsonElement open(MinecraftServer server, JsonObject a) {
        ServerPlayer player = HxPrimitives.player(server, a);
        Type type = Type.valueOf(a.get("type").getAsString().toUpperCase(Locale.ROOT));
        long seed = a.has("seed") ? a.get("seed").getAsLong() : 1;
        boolean close = !a.has("closeOnSolve") || a.get("closeOnSolve").getAsBoolean();
        int interval = a.has("interval") ? a.get("interval").getAsInt() : 10;
        Random rng = new Random(seed);
        Terminal t;
        List<ItemStack> items;
        switch (type) {
            case PANES -> {
                t = new Terminal(type, seed, "Correct all the panes!", 5, gridOf(1, 3, 2, 5), close, interval);
                items = HxMenus.filled(server, t.rows);
                int count = a.has("count") ? a.get("count").getAsInt() : 4 + rng.nextInt(12);
                List<Integer> idx = shuffled(t.grid.length, rng);
                for (int i = 0; i < t.grid.length; i++) {
                    items.set(t.grid[i], HxMenus.stack(server, idx.indexOf(i) < count
                            ? "minecraft:red_stained_glass_pane" : "minecraft:lime_stained_glass_pane", 1));
                }
            }
            case RUBIX -> {
                t = new Terminal(type, seed, "Change all to same color!", 5, gridOf(1, 3, 3, 3), close, interval);
                items = HxMenus.filled(server, t.rows);
                for (int slot : t.grid) {
                    items.set(slot, HxMenus.stack(server, "minecraft:" + RUBIX[rng.nextInt(5)] + "_stained_glass_pane", 1));
                }
                // never hand out an already-solved board
                if (items.stream().filter(s -> id(s).contains("stained_glass_pane") && !id(s).contains("black"))
                        .map(HxTerminals::id).distinct().count() == 1) {
                    items.set(t.grid[0], HxMenus.stack(server, "minecraft:" + RUBIX[(indexOf(id(items.get(t.grid[0]))) + 2) % 5]
                            + "_stained_glass_pane", 1));
                }
            }
            case NUMBERS -> {
                // 14 numbers (old, 2x7) or 10 (2026-10-06 update; 2x5 is a guess at the shape), centered in row 1-2.
                int count = a.has("count") ? a.get("count").getAsInt() : 14;
                if (count < 2 || count > 14 || count % 2 != 0) {
                    throw new IllegalArgumentException("Numbers count must be even, 2-14, got " + count);
                }
                int cols = count / 2;
                t = new Terminal(type, seed, "Click in order!", 4, gridOf(1, 2, (9 - cols) / 2, cols), close, interval);
                items = HxMenus.filled(server, t.rows);
                List<Integer> order = shuffled(count, rng);
                for (int i = 0; i < count; i++) {
                    items.set(t.grid[i], HxMenus.stack(server, "minecraft:red_stained_glass_pane", order.get(i) + 1));
                }
            }
            case STARTS_WITH -> {
                String letter = a.has("letter") ? a.get("letter").getAsString().toUpperCase(Locale.ROOT) : "S";
                t = new Terminal(type, seed, "What starts with: '" + letter + "'?", 5, gridOf(1, 3, 1, 7), close, interval);
                t.letter = letter;
                items = HxMenus.filled(server, t.rows);
                List<String[]> match = new ArrayList<>();
                List<String[]> other = new ArrayList<>();
                for (String[] e : STARTS_WITH_POOL) {
                    (e[0].toUpperCase(Locale.ROOT).startsWith(letter) ? match : other).add(e);
                }
                Collections.shuffle(match, rng);
                Collections.shuffle(other, rng);
                int count = Math.min(a.has("count") ? a.get("count").getAsInt() : 2 + rng.nextInt(Math.max(1, match.size() - 1)),
                        match.size());
                List<String[]> chosen = new ArrayList<>(match.subList(0, count));
                for (int i = 0; chosen.size() < t.grid.length && i < other.size(); i++) {
                    chosen.add(other.get(i));
                }
                Collections.shuffle(chosen, rng);
                for (int i = 0; i < t.grid.length; i++) {
                    items.set(t.grid[i], i < chosen.size() ? HxMenus.named(server, chosen.get(i)[1], chosen.get(i)[0])
                            : ItemStack.EMPTY);
                }
            }
            case SELECT -> {
                String color = a.has("color") ? a.get("color").getAsString().toUpperCase(Locale.ROOT) : "RED";
                if (!SELECT.containsKey(color)) {
                    throw new IllegalArgumentException("Select color must be one of " + SELECT.keySet());
                }
                t = new Terminal(type, seed, "Select all the " + color + " items!", 6, gridOf(1, 4, 1, 7), close, interval);
                t.colorWord = color;
                items = HxMenus.filled(server, t.rows);
                int count = a.has("count") ? a.get("count").getAsInt() : 2 + Math.min(rng.nextInt(27), rng.nextInt(27));
                List<String> others = new ArrayList<>(SELECT.keySet());
                others.remove(color);
                List<Integer> idx = shuffled(t.grid.length, rng);
                for (int i = 0; i < t.grid.length; i++) {
                    String key = idx.indexOf(i) < count ? color : others.get(i % others.size());
                    items.set(t.grid[i], HxMenus.named(server, SELECT.get(key)[1], SELECT.get(key)[0]));
                }
            }
            case MELODY -> {
                int bandRows = a.has("bandRows") ? a.get("bandRows").getAsInt() : 4;
                if (bandRows < 1 || bandRows > 4) {
                    throw new IllegalArgumentException("Melody bandRows must be 1-4, got " + bandRows);
                }
                int[] buttons = new int[bandRows];
                for (int r = 0; r < bandRows; r++) {
                    buttons[r] = 16 + r * 9;
                }
                t = new Terminal(type, seed, "Click the button on time!", bandRows + 2, buttons, close, interval);
                t.melodyBandRows = bandRows;
                t.melodyTarget = a.has("target") ? a.get("target").getAsInt() : 1 + rng.nextInt(5);
                t.melodyRowDelay = a.has("rowDelay") ? a.get("rowDelay").getAsInt() : 0;
                t.melodyRowAtStep = a.has("rowAtStep") && a.get("rowAtStep").getAsBoolean();
                t.melodyRowBlind = a.has("rowBlind") && a.get("rowBlind").getAsBoolean();
                t.melodyKeepDone = a.has("keepDone") && a.get("keepDone").getAsBoolean();
                t.melodyFrozen = a.has("freeze") && a.get("freeze").getAsBoolean();
                t.melodyKeepTarget = a.has("keepTarget") && a.get("keepTarget").getAsBoolean();
                if (a.has("targets")) {
                    JsonArray ts = a.getAsJsonArray("targets");
                    t.melodyTargets = new int[ts.size()];
                    for (int i = 0; i < ts.size(); i++) {
                        t.melodyTargets[i] = ts.get(i).getAsInt();
                    }
                    t.melodyTarget = t.melodyTargets[0];
                }
                t.melodyLastMove = server.getTickCount();
                t.noteMelodyOnTarget(t.melodyLastMove);
                items = new ArrayList<>();
                for (int i = 0; i < t.rows * 9; i++) {
                    items.add(t.melodyItem(server, i % 9, i / 9));
                }
            }
            default -> throw new IllegalArgumentException("unknown terminal type " + type);
        }
        t.openedTick = server.getTickCount();
        t.dropClicks = a.has("dropClicks") ? a.get("dropClicks").getAsInt() : 0;
        t.dropFinal = a.has("dropFinal") && a.get("dropFinal").getAsBoolean();
        t.dropReopen = a.has("dropReopen") && a.get("dropReopen").getAsBoolean();
        t.invSync = a.has("invSync") && a.get("invSync").getAsBoolean();
        t.dropFinalTimes = a.has("dropFinalTimes") ? a.get("dropFinalTimes").getAsInt() : 1;
        t.revertFinal = a.has("revertFinal") && a.get("revertFinal").getAsBoolean();
        t.displayTitle = (a.has("titlePrefix") ? a.get("titlePrefix").getAsString() : "") + t.title
                + (a.has("titleSuffix") ? a.get("titleSuffix").getAsString() : "");
        int parts = a.has("parts") ? a.get("parts").getAsInt() : 1;
        if (parts > 1) {
            t.partGap = a.has("partGap") ? a.get("partGap").getAsInt() : 30;
            for (int p = 0; p < parts; p++) {
                t.heldParts.add(new LinkedHashMap<>());
            }
            for (int i = 0; i < t.rows * 9 && i < items.size(); i++) {
                if (items.get(i) != null && !items.get(i).isEmpty()) {
                    t.heldParts.get(i % parts).put(i, items.get(i));
                    items.set(i, ItemStack.EMPTY);
                }
            }
        }
        HxChestMenu menu = HxMenus.open(player, t.rows, Component.literal(t.displayTitle), items, SCRIPT, t);
        t.containerId = menu.containerId;
        last = t;
        lastMenu = menu;
        JsonObject out = t.describe(menu);
        HxEvents.custom("terminal.opened", player, out.deepCopy());
        return out;
    }

    /**
     * menu.terminal.melody {row, lime, target?, via} - moves the open Melody terminal straight to row/lime, the way a
     * fast auto terminal (NoammAddons' skip) makes the board jump several rows between two updates the client sees.
     * Rows passed on the way count as done in their current target column. {@code via}:
     * <ul>
     *   <li>{@code slots} - one ContainerSetSlot per changed slot, all in this one server tick (broadcastChanges);</li>
     *   <li>{@code content} - the whole board as one ContainerSetContent (broadcastFullState);</li>
     *   <li>{@code resend} - as content, and then the same full content a second time;</li>
     *   <li>{@code reopen} - the same terminal opened again under a NEW container id (Hypixel's re-send).</li>
     * </ul>
     * Returns the terminal's describe() plus {@code movingSlot}, the slot the lime marker of the current row is in.
     */
    static JsonElement melody(MinecraftServer server, JsonObject a) {
        ServerPlayer player = HxPrimitives.player(server, a);
        HxChestMenu menu = HxMenus.current(player);
        Terminal t = menu == null ? null : HxMenus.state(menu.containerId, Terminal.class);
        if (t == null || t.type != Type.MELODY) {
            throw new IllegalStateException("no Hx Melody terminal open");
        }
        int row = a.get("row").getAsInt();
        int lime = a.get("lime").getAsInt();
        if (row < 1 || row > t.melodyBandRows || lime < 1 || lime > 5) {
            throw new IllegalArgumentException("row must be 1-" + t.melodyBandRows + " and lime 1-5, got row " + row
                    + " lime " + lime);
        }
        for (int r = t.melodyRow; r < row; r++) {
            t.melodyDoneCol.put(r, t.melodyTarget);
        }
        t.melodyRow = row;
        t.melodyLime = lime;
        if (a.has("target")) {
            t.melodyTarget = a.get("target").getAsInt();
        }
        t.melodyLastMove = server.getTickCount();
        String via = a.has("via") ? a.get("via").getAsString() : "slots";
        switch (via) {
            case "slots" -> {
                t.drawMelody(server, menu);
                menu.broadcastChanges();
            }
            case "content" -> {
                t.drawMelody(server, menu);
                menu.broadcastFullState();
            }
            case "resend" -> {
                t.drawMelody(server, menu);
                menu.broadcastFullState();
                menu.broadcastFullState();
            }
            case "reopen" -> {
                List<ItemStack> items = new ArrayList<>();
                for (int i = 0; i < t.rows * 9; i++) {
                    items.add(t.melodyItem(server, i % 9, i / 9));
                }
                menu = HxMenus.open(player, t.rows, Component.literal(t.displayTitle), items, SCRIPT, t);
                t.containerId = menu.containerId;
                lastMenu = menu;
            }
            default -> throw new IllegalArgumentException("via must be slots, content, resend or reopen, got " + via);
        }
        JsonObject out = t.describe(menu);
        out.addProperty("movingSlot", row * 9 + lime);
        out.addProperty("via", via);
        return out;
    }

    /** menu.terminal.drop {count} - the open terminal drops its next {@code count} clicks silently (no answer, board unchanged). */
    static JsonElement drop(MinecraftServer server, JsonObject a) {
        if (last == null) {
            return new JsonObject();
        }
        last.dropClicks = a.has("count") ? a.get("count").getAsInt() : 1;
        return last.describe(lastMenu);
    }

    static JsonElement state(MinecraftServer server, JsonObject a) {
        if (last == null) {
            return new JsonObject();
        }
        return last.describe(lastMenu);
    }

    private static int indexOf(String paneId) {
        for (int i = 0; i < RUBIX.length; i++) {
            if (paneId.equals("minecraft:" + RUBIX[i] + "_stained_glass_pane")) {
                return i;
            }
        }
        return -1;
    }

    private static List<Integer> shuffled(int n, Random rng) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            l.add(i);
        }
        Collections.shuffle(l, rng);
        return l;
    }

    private static boolean inGrid(Terminal t, int slot) {
        for (int g : t.grid) {
            if (g == slot) {
                return true;
            }
        }
        return false;
    }

    /** TermismPracticeScreen.java:533-614 handleCellClick, server side. */
    private static void onClick(HxChestMenu menu, ServerPlayer player, int slot, int button, ContainerInput input) {
        Terminal t = HxMenus.state(menu.containerId, Terminal.class);
        if (t == null || t.solved) {
            return;
        }
        MinecraftServer server = player.level().getServer();
        long tick = server.getTickCount();
        boolean dropFinalNow = t.dropFinal && t.type != Type.MELODY && t.remaining(menu).size() == 1;
        if (dropFinalNow && --t.dropFinalTimes <= 0) {
            t.dropFinal = false;
        }
        if (dropFinalNow || t.dropClicks > 0) {
            if (!dropFinalNow) {
                t.dropClicks--;
            }
            t.dropped++;
            menu.silentNext = true;
            JsonObject d = new JsonObject();
            d.addProperty("slot", slot);
            d.addProperty("button", button);
            d.addProperty("input", input.name());
            d.addProperty("dropped", t.dropped);
            HxEvents.custom("terminal.dropped", player, d);
            if (dropFinalNow && t.dropReopen) {
                // Hypixel's re-send: the unanswered final pane comes back in the same terminal under a NEW container id.
                HxMenus.later(() -> {
                    List<ItemStack> now = new ArrayList<>();
                    for (int i = 0; i < t.rows * 9; i++) {
                        now.add(menu.items().getItem(i).copy());
                    }
                    HxChestMenu again = HxMenus.open(player, t.rows, Component.literal(t.displayTitle), now, SCRIPT, t);
                    t.containerId = again.containerId;
                    lastMenu = again;
                });
            }
            return;
        }
        t.clicks++;
        if (t.invSync) {
            player.inventoryMenu.broadcastFullState();
            menu.slotAnswerNext = true;
        }
        if (t.firstTick < 0) {
            t.firstTick = tick;
        }
        t.lastTick = tick;
        t.perTick.merge(tick, 1, Integer::sum);
        boolean correct = false;
        boolean melodyEarly = false;
        String before = slot >= 0 && slot < menu.items().getContainerSize() ? id(menu.items().getItem(slot)) : "";
        ItemStack beforeStack = slot >= 0 && slot < menu.items().getContainerSize() ? menu.items().getItem(slot).copy() : ItemStack.EMPTY;
        if (slot >= 0 && slot < t.rows * 9 && (t.type == Type.MELODY || inGrid(t, slot))) {
            ItemStack s = menu.items().getItem(slot);
            String id = id(s);
            switch (t.type) {
                case PANES -> {
                    // TerminalSolverFeature.java:193/245 - a re-click flips a correct pane back to wrong.
                    if (id.equals("minecraft:red_stained_glass_pane")) {
                        menu.items().setItem(slot, HxMenus.stack(server, "minecraft:lime_stained_glass_pane", 1));
                        correct = true;
                    } else if (id.equals("minecraft:lime_stained_glass_pane")) {
                        menu.items().setItem(slot, HxMenus.stack(server, "minecraft:red_stained_glass_pane", 1));
                    }
                }
                case RUBIX -> {
                    int idx = indexOf(id);
                    if (idx >= 0) {
                        int next = Math.floorMod(idx + (button == 1 ? -1 : 1), 5);
                        menu.items().setItem(slot, HxMenus.stack(server, "minecraft:" + RUBIX[next] + "_stained_glass_pane", 1));
                        correct = true;   // every Rubix click is legal; "wrong" = moved away from the solution
                    }
                }
                case NUMBERS -> {
                    if (id.equals("minecraft:red_stained_glass_pane")) {
                        int min = Integer.MAX_VALUE;
                        for (int g : t.grid) {
                            ItemStack o = menu.items().getItem(g);
                            if (id(o).equals("minecraft:red_stained_glass_pane")) {
                                min = Math.min(min, o.getCount());
                            }
                        }
                        if (s.getCount() == min) {
                            menu.items().setItem(slot, HxMenus.stack(server, "minecraft:lime_stained_glass_pane", s.getCount()));
                            correct = true;
                        }
                    }
                }
                case STARTS_WITH -> {
                    if (!s.isEmpty() && !s.hasFoil()
                            && s.getHoverName().getString().toUpperCase(Locale.ROOT).startsWith(t.letter)) {
                        menu.items().setItem(slot, HxMenus.glint(s.copy()));
                        correct = true;
                    }
                }
                case SELECT -> {
                    if (!s.isEmpty() && !s.hasFoil()
                            && s.getHoverName().getString().equalsIgnoreCase(SELECT.get(t.colorWord)[0])) {
                        menu.items().setItem(slot, HxMenus.glint(s.copy()));
                        correct = true;
                    }
                }
                case MELODY -> {
                    int col = slot % 9;
                    int row = slot / 9;
                    melodyEarly = t.melodyUndrawn;
                    if (col == 7 && row == t.melodyRow && t.melodyLime == t.melodyTarget && t.melodyAdvanceAt < 0) {
                        t.melodyDoneCol.put(t.melodyRow, t.melodyLime);
                        if (t.melodyTargets != null && t.melodyRow < t.melodyTargets.length) {
                            t.melodyTarget = t.melodyTargets[t.melodyRow];
                        } else if (!t.melodyKeepTarget) {
                            t.melodyTarget = 1 + t.rng.nextInt(5);
                        }
                        correct = true;
                        if (t.melodyOnTargetSince >= 0) {
                            t.melodyOnTargetLags.add(tick - t.melodyOnTargetSince);
                        }
                        t.melodyOnTargetSince = -1;
                        if (t.melodyRowBlind && t.melodyRow < t.melodyBandRows) {
                            t.melodyRow++; // active now, drawn at the pane's next step
                            t.melodyUndrawn = true;
                            t.noteMelodyOnTarget(tick);
                        } else if (t.melodyRowAtStep && t.melodyRow < t.melodyBandRows) {
                            t.melodyAdvanceAt = Terminal.AT_STEP;
                        } else if (t.melodyRowDelay > 0 && t.melodyRow < t.melodyBandRows) {
                            t.melodyAdvanceAt = tick + t.melodyRowDelay;
                        } else {
                            t.melodyRow++;
                            t.noteMelodyOnTarget(tick);
                            if (t.melodyRow <= t.melodyBandRows) {
                                t.drawMelody(server, menu);
                            }
                        }
                    }
                }
                default -> {
                }
            }
        }
        if (!correct) {
            t.wrong++;
        }
        JsonObject e = new JsonObject();
        e.addProperty("containerId", menu.containerId);
        e.addProperty("terminal", t.type.name());
        e.addProperty("slot", slot);
        e.addProperty("button", button);
        e.addProperty("input", input.name());
        e.addProperty("before", before);
        e.addProperty("correct", correct);
        if (t.type == Type.MELODY) {
            // The server's own view at the click, so a wrong Melody click can be told from a server stall.
            e.addProperty("lime", t.melodyLime);
            e.addProperty("early", melodyEarly); // the click came before the board drew the row it went to
            e.addProperty("target", t.melodyTarget);
            e.addProperty("melodyRow", t.melodyRow);
            e.addProperty("msSinceStep", t.melodyLastMoveNanos == 0 ? -1 : (System.nanoTime() - t.melodyLastMoveNanos) / 1_000_000L);
            e.addProperty("prevStepGapMs", t.melodyPrevStepGapMs);
        }
        HxEvents.custom("terminal.click", player, e);
        if (t.revertFinal && correct && t.type != Type.MELODY && isSolved(t, menu)) {
            // The answer arrives (lime / glint / the target color), then the server takes it back: the last slot reappears.
            t.revertFinal = false;
            t.reverted++;
            ItemStack old = beforeStack;
            int id = menu.containerId;
            HxMenus.later(() -> HxMenus.later(() -> {
                if (player.containerMenu.containerId == id) {
                    menu.items().setItem(slot, old);
                    JsonObject r = new JsonObject();
                    r.addProperty("slot", slot);
                    HxEvents.custom("terminal.reverted", player, r);
                }
            }));
            return;
        }
        if (isSolved(t, menu)) {
            t.solved = true;
            t.solvedTick = tick;
            HxEvents.custom("terminal.solved", player, t.describe(menu));
            System.out.println("[hx] terminal " + t.type + " solved: " + t.clicks + " click(s), " + t.wrong + " wrong, "
                    + (t.solvedTick - t.openedTick) + " tick(s) after opening");
            if (t.closeOnSolve) {
                int id = menu.containerId;
                HxMenus.later(() -> {
                    if (player.containerMenu.containerId == id) {
                        player.closeContainer();
                    }
                });
            }
        }
    }

    private static boolean isSolved(Terminal t, HxChestMenu menu) {
        return t.partsSent >= t.heldParts.size() && switch (t.type) {
            case MELODY -> t.melodyRow > t.melodyBandRows;
            case RUBIX -> {
                String first = null;
                for (int g : t.grid) {
                    String id = id(menu.items().getItem(g));
                    if (first == null) {
                        first = id;
                    } else if (!first.equals(id)) {
                        yield false;
                    }
                }
                yield true;
            }
            default -> t.remaining(menu).isEmpty();
        };
    }
}
