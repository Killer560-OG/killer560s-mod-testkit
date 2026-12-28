package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.GhostMobKit;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch mapinfo-slow-1225 (killer560, 2026-12-25: "the info under my map is not updating fasts enough when i am full auto
 * clearing"). Hypixel changes its tab list once a second: the changed rows in one packet, " Time: " last, the sidebar beside them
 * (his 12-25 recordings). The mod read both twice a second, and he takes up to three secrets in one.
 * <ul>
 *   <li>1225-hx-mapinfo-read: a refresh is drawn on the tick after it comes, at each of the old poll's ten phases; one whose sidebar
 *       half comes a tick later never pairs the new rooms with the old cleared percentage; a row changed behind the client's back
 *       is not read for 15 ticks (no poll) and is by the slow fallback.</li>
 *   <li>1225-hx-mapinfo-early: an item pickup, a chest whose lid opens, Wither Essence, a secret bat and a crypt's undead are drawn on
 *       the tick after the server gives them, before any refresh, on Hypixel's own figures untouched, and the refresh changes nothing.
 *       A locked chest, a click alone, a teammate's pickup and a room with no secret left add nothing; a secret Hypixel refuses goes
 *       at its next refresh; a teammate's in the same second and a refresh that already had it are not counted twice.</li>
 *   <li>1225-hx-mapinfo-alerts: 300 drawn early; the 300 alert, the party message and Party Interop wait for Hypixel's refresh.</li>
 *   <li>1225-hx-mapinfo-rooms: a room the dungeon's map shows cleared raises the drawn score, the refresh confirms it without a jump,
 *       and one that is never confirmed goes after three seconds.</li>
 *   <li>1225-hx-mapinfo-puzzles: Puzzle HUD and Milestone Display take a changed row on the next tick at each of the ten phases.</li>
 * </ul>
 */
final class HxMapInfo1225Cases {

    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String CFG = "scorecalc.ScoreCalculatorConfig";
    private static final String EARLY = "scorecalc.EarlyCounts";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final String SCAN = "livemap.DungeonMapScanner";
    private static final String DB = "roomdatabase.RoomDatabase";

    /** The floor's secrets and rooms: at 40 on Floor 7 a secret is one point. */
    private static final int SECRETS = 40;
    private static final int ROOMS = 36;
    /** The room he stands in, another with many secrets, and one with a single secret (grid cells). */
    private static final int HERE = 8 + 8 * 11;
    private static final int THERE = 8 + 6 * 11;
    private static final int ONE = 6 + 8 * 11;
    private static final Vec3 IN_HERE = new Vec3(-57.5, 100.2, -57.5);
    private static final Vec3 IN_THERE = new Vec3(-57.5, 100.2, -89.5);
    private static final Vec3 IN_ONE = new Vec3(-89.5, 100.2, -57.5);
    private static final BlockPos CHEST = new BlockPos(-60, 100, -63);
    private static final BlockPos LOCKED = new BlockPos(-57, 100, -62);
    private static final BlockPos SKULL = new BlockPos(-63, 100, -60);
    private static final String[] PUZZLES = {"Water Board", "Boulder", "Ice Fill", "Teleport Maze", "Creeper Beams", "Three Weirdos",
            "Tic Tac Toe", "Quiz", "Ice Path", "Higher Blaze"};

    /** The tab list's rows by name. */
    private static final Map<String, UUID> ROWS = new HashMap<>();
    private static int clock;
    private static int nextId = 912_250_000;

    private HxMapInfo1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-mapinfo-read", c -> floor(c, 10, 0, 30, HxMapInfo1225Cases::read));
        s.test("1225-hx-mapinfo-early", c -> cheatFloor(c, 10, 0, 30, HxMapInfo1225Cases::early));
        s.test("1225-hx-mapinfo-alerts", c -> cheatFloor(c, SECRETS - 1, 0, ROOMS, HxMapInfo1225Cases::alerts));
        s.test("1225-hx-mapinfo-rooms", c -> cheatFloor(c, 10, 0, 30, HxMapInfo1225Cases::rooms));
        s.test("1225-hx-mapinfo-puzzles", c -> floor(c, 10, 0, 30, HxMapInfo1225Cases::puzzles));
    }

    // ---- the floor ---------------------------------------------------------------------------------------------------

    private static void cheatFloor(Session c, int secrets, int crypts, int rooms, Consumer<Session> body) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the case draws the map without a map item (Funny Map, cheat-only)");
            return;
        }
        floor(c, secrets, crypts, rooms, body);
    }

    /** A Floor 7 run with its tab list, sidebar and map; he stands on a pad inside room {@link #HERE}. */
    private static void floor(Session c, int secrets, int crypts, int rooms, Consumer<Session> body) {
        // The test's own teleports land him on a pad whose chunk the client may not have yet; nothing here moves him.
        Scenario.acceptedFlag = l -> l.contains("GroundSpoof");
        Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "PaulMode", Mod.enumValue(CFG + "$PaulMode", "FORCE_OFF"))
                .with(CFG, "ShowSecretsNeeded", true).with(CFG, "ShowCrypts", true)
                .with(CFG, "Title270", false).with(CFG, "Party270", false).with(CFG, "Party300", true)
                .with("livemap.LiveMapConfig", "Enabled", true).with("mapping.MappingConfig", "ExtraInfoEnabled", true)
                .with("puzzlehud.PuzzleHudConfig", "Enabled", true).with("milestone.MilestoneConfig", "Enabled", true);
        if (Mod.isCheat()) {
            set.with("livemap.LiveMapConfig", "FunnyMap", true);
        }
        try (set) {
            c.check(Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            c.server().command("forceload add -95 -95 -50 -50");
            c.ctx().waitTicks(10);
            c.server().command("fill -64 100 -64 -54 104 -54 minecraft:air");
            c.server().command("fill -64 99 -64 -54 99 -54 minecraft:stone");
            c.server().command("setblock " + at(CHEST) + " minecraft:chest");
            c.server().command("setblock " + at(LOCKED) + " minecraft:chest");
            c.server().command("setblock " + at(LOCKED.above()) + " minecraft:stone"); // a chest that cannot open answers a click with nothing
            c.server().command("setblock " + at(SKULL) + " minecraft:player_head");
            c.server().command("clear @a");
            built(c);
            c.server().command("tp @a -59.5 100 -59.5");
            c.waitUntil("on the pad, its blocks loaded", mc -> mc.player.position().distanceTo(new Vec3(-59.5, 100, -59.5)) < 1
                    && !mc.level.getBlockState(CHEST).isAir() && !mc.level.getBlockState(SKULL).isAir(), 200);
            dungeon(c);
            run(c, HxBatCases::newRunNow);
            c.ctx().waitTicks(4);
            List<Map<String, String>> open = new ArrayList<>();
            for (String p : PUZZLES) {
                open.add(Map.of("name", p, "state", "§r§e✦"));
            }
            // Puzzles count against the score: only the puzzle case lists them.
            List<Object> kv = new ArrayList<>(List.of("template", "dungeon", "players", List.of(player("HxMateA", "Mage", "[MVP+]"),
                            player("HxMateB", "Berserk", null), player(self(c), "Archer", null)), "secrets", secrets, "secretsPercent",
                    percent(secrets), "crypts", crypts, "rooms", rooms, "deaths", 0));
            if (c.name().endsWith("puzzles")) {
                kv.addAll(List.of("puzzles", open));
            }
            JsonObject tab = c.hx().call("surface.tab", Hx.args(kv.toArray())).getAsJsonObject();
            JsonArray entries = tab.getAsJsonArray("entries");
            clock = 84;
            entries.get(38).getAsJsonObject().addProperty("text", " Your Milestone: §r§e☠❶");
            entries.get(39).getAsJsonObject().addProperty("text", " Time: §r§6" + time());
            c.hx().call("tab.set", tab);
            sidebar(c, "template", "dungeon", "floor", "F7", "time", time(), "cleared", cleared(rooms), "score", 31);
            c.waitUntil("the tab list's rows on the client", HxMapInfo1225Cases::findRows, 100);
            run(c, () -> {
                Mod.setField(MAP, "bossLatched", false); // an earlier case can leave the boss on: nothing is counted early there
                Mod.setField("secrets.DungeonState", "bossPhaseActive", false);
                Mod.setField(MAP, "lastScanAtMs", Long.MAX_VALUE); // the world scan must not rewrite the cells
                List<Object> many = new ArrayList<>(((Map<?, ?>) Mod.field(DB, "byName")).values());
                many.sort((a, b) -> Integer.compare(secretsOf(b), secretsOf(a)));
                Object one = many.stream().filter(e -> secretsOf(e) == 1).findFirst().orElseThrow();
                for (int i = 0; i < 121; i++) {
                    cell("grid", i, tile(i % 11 % 2 == 0 && i / 11 % 2 == 0 ? "ROOM" : "UNKNOWN"));
                    cell("roomEntryGrid", i, i == HERE ? many.get(0) : i == THERE ? many.get(1) : i == ONE ? one : null);
                }
                Mod.setField(MAP, "groupsDirty", true);
                Mod.forgetChestClicks();
            });
            c.waitUntil("Hypixel's figures read", mc -> Mod.staticCall(SCF, "currentInputs") != null
                    && pair().equals(rooms + "/" + cleared(rooms)) && hypixel().secrets() == secrets && shown().equals(hypixel()), 200);
            pass(c, 200); // what comes right behind a refresh counts as in it, and the first read is one
            body.accept(c);
        } finally {
            run(c, () -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.closeContainer();
                }
                for (int id = 912_250_000; id <= nextId; id++) {
                    GhostMobKit.remove(mc, id);
                }
                for (int i = 0; i < 121; i++) {
                    cell("grid", i, tile("UNKNOWN"));
                    cell("roomEntryGrid", i, null);
                }
                Mod.staticCall(SCAN, "reset");
                Mod.setField(MAP, "groupsDirty", true);
                Mod.setField(MAP, "lastScanAtMs", 0L);
            });
            c.server().command("fill -64 100 -64 -54 104 -54 minecraft:air");
            c.server().command("tp @a -419.5 151 -419.5");
            hub(c);
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            c.ctx().waitTicks(20);
            Scenario.acceptedFlag = null;
        }
    }

    private static String at(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static int secretsOf(Object room) {
        return ((Number) Mod.field(room, "secrets")).intValue();
    }

    private static void cell(String field, int idx, Object value) {
        Array.set(Mod.field(MAP, field), idx, value);
    }

    private static Object tile(String name) {
        return Mod.enumValue(MAP + "$Tile", name);
    }

    // ---- Hypixel's refresh -------------------------------------------------------------------------------------------

    private static String plain(Component text) {
        return text == null ? "" : text.getString().replaceAll("§.", "");
    }

    private static String time() {
        return String.format(Locale.ROOT, "%02dm %02ds", clock / 60, clock % 60);
    }

    private static String percent(int secrets) {
        return String.format(Locale.ROOT, "%.1f", Math.round(1000.0 * secrets / SECRETS) / 10.0);
    }

    private static int cleared(int rooms) {
        return Math.round(100f * rooms / ROOMS);
    }

    private static boolean findRows(Minecraft mc) {
        ROWS.clear();
        for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
            String text = plain(info.getTabListDisplayName());
            if (text.startsWith(" ") && text.contains(":")) {
                String name = text.substring(1, text.indexOf(':'));
                ROWS.put(text.endsWith("%") ? "Percent" : name, info.getProfile().id());
            }
        }
        return ROWS.keySet().containsAll(List.of("Secrets Found", "Percent", "Crypts", "Completed Rooms", "Your Milestone", "Time"));
    }

    /** The rows of {@code texts} that change, in one packet of display names. */
    private static void rows(Minecraft mc, Map<String, String> texts) {
        List<ClientboundPlayerInfoUpdatePacket.Entry> entries = new ArrayList<>();
        texts.forEach((row, text) -> {
            UUID id = ROWS.get(row);
            if (!plain(mc.getConnection().getPlayerInfo(id).getTabListDisplayName()).equals(text.replaceAll("§.", ""))) {
                entries.add(new ClientboundPlayerInfoUpdatePacket.Entry(id, null, true, 0, GameType.SURVIVAL, Component.literal(text), true, 0,
                        null));
            }
        });
        ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), List.of());
        setInstanceField(packet, "entries", entries);
        mc.getConnection().handlePlayerInfoUpdate(packet);
    }

    private static void tabHalf(Minecraft mc, int secrets, int crypts, int rooms) {
        clock++;
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("Secrets Found", " Secrets Found: §r§b" + secrets);
        texts.put("Percent", " Secrets Found: §r§b" + percent(secrets) + "%");
        texts.put("Crypts", " Crypts: §r§6" + crypts);
        texts.put("Completed Rooms", " Completed Rooms: §r§d" + rooms);
        texts.put("Time", " Time: §r§6" + time());
        rows(mc, texts);
    }

    private static void sideHalf(Minecraft mc, int rooms) {
        side(mc, "Time Elapsed", "Time Elapsed: §a" + time());
        side(mc, "Cleared", "Cleared: §c" + cleared(rooms) + "% §8(31)");
    }

    private static void side(Minecraft mc, String starts, String line) {
        for (PlayerTeam team : mc.level.getScoreboard().getPlayerTeams()) {
            if (plain(team.getPlayerPrefix()).startsWith(starts)) {
                team.setPlayerPrefix(Component.literal(line));
                return;
            }
        }
        throw new AssertionError("no sidebar line starts with " + starts);
    }

    private static void refresh(Session c, int secrets, int crypts, int rooms) {
        on(c, mc -> {
            tabHalf(mc, secrets, crypts, rooms);
            sideHalf(mc, rooms);
        });
    }

    /** Ticks until {@code ms} are over: the early figures go by the clock, and a test client's ticks need not last 50 ms. */
    private static void pass(Session c, long ms) {
        long until = System.currentTimeMillis() + ms;
        do {
            c.ctx().waitTick();
        } while (System.currentTimeMillis() < until);
    }

    private static void on(Session c, Consumer<Minecraft> what) {
        c.ctx().runOnClient(what::accept);
    }

    // ---- readings (client thread) ------------------------------------------------------------------------------------

    private record Shown(int secrets, int crypts, int score) {
    }

    private static Shown parse(String text, String secrets) {
        String t = text.replaceAll("§.", "");
        return new Shown(num(t, secrets), num(t, "Crypts: (\\d+)"), num(t, "Score: (\\d+)"));
    }

    private static int num(String text, String pattern) {
        Matcher m = Pattern.compile(pattern).matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** What the map draws under itself. */
    private static Shown shown() {
        return parse(String.valueOf(Mod.staticCall("livemap.LiveMapHudElement", "extraInfoLines")), "Secrets: (\\d+)");
    }

    /** What the Score Calculator's own HUD draws. */
    private static Shown hud() {
        StringBuilder sb = new StringBuilder();
        for (Object line : (List<?>) Mod.staticCall(SCF, "lines", Mod.cfg(CFG), false)) {
            for (Object segment : (List<?>) line) {
                sb.append(Mod.call(segment, "text"));
            }
            sb.append('\n');
        }
        return parse(sb.toString(), "S\\+ Secrets: [^\\n]*\\((\\d+)/");
    }

    /** Hypixel's own figures, what alerts and automation go by. */
    private static Shown hypixel() {
        Object in = Mod.staticCall(SCF, "currentInputs");
        return new Shown(((Number) Mod.call(in, "secretsFound")).intValue(), ((Number) Mod.call(in, "crypts")).intValue(),
                ((Number) Mod.call(Mod.staticCall(SCF, "currentResult"), "total")).intValue());
    }

    /** Completed Rooms (tab list) and Cleared % (sidebar) of the last estimate: one refresh's or a mix. */
    private static String pair() {
        Object in = Mod.staticCall(SCF, "currentInputs");
        return Mod.call(in, "completedRooms") + "/" + Mod.call(in, "clearedPercent");
    }

    // ---- 1225-hx-mapinfo-read ----------------------------------------------------------------------------------------

    private static void read(Session c) {
        // Its cost with nothing new, for the log: the old and the new jar run the same loop.
        long nanos = c.onClient(mc -> {
            long t = 0;
            for (int i = 0; i < 6000; i++) {
                long from = System.nanoTime();
                Mod.staticCall(SCF, "tick", mc);
                t += i < 2000 ? 0 : System.nanoTime() - from;
            }
            return t;
        });
        c.note("one tick of the calculator with nothing new: " + nanos / 4000 + " ns on average");

        StringBuilder late = new StringBuilder();
        for (int i = 1; i <= 10; i++) {
            int secrets = 10 + i;
            int rooms = 30 + i / 3;
            refresh(c, secrets, i / 4, rooms);
            int drawn = -1;
            for (int t = 1; t <= 11; t++) { // eleven ticks a round: each round is one phase further on a ten tick poll
                c.ctx().waitTick();
                Shown now = c.onClient(mc -> shown());
                if (drawn < 0 && now.secrets() == secrets && now.crypts() == i / 4) {
                    drawn = t;
                }
            }
            late.append(drawn).append(' ');
            Shown end = c.onClient(mc -> shown());
            c.check(end.equals(c.onClient(mc -> hypixel())) && end.secrets() == secrets, "refresh " + i + " drawn as " + end);
            c.check(c.onClient(mc -> pair()).equals(rooms + "/" + cleared(rooms)), "refresh " + i + " read as " + c.onClient(mc -> pair()));
        }
        c.note("ticks from a refresh to its figures on the map, at ten phases: " + late);
        c.check(late.toString().equals("1 ".repeat(10)), "a refresh was drawn this many ticks after it came: " + late + "(want 1 each)");

        // Its two halves a tick apart: held for the second, never a mix.
        String was = c.onClient(mc -> pair());
        on(c, mc -> tabHalf(mc, 21, 2, 34));
        c.ctx().waitTick();
        String half = c.onClient(mc -> pair());
        on(c, mc -> sideHalf(mc, 34));
        c.ctx().waitTick();
        String whole = c.onClient(mc -> pair());
        c.check(half.equals(was) && whole.equals("34/" + cleared(34)), "split refresh: rooms/cleared " + was + " -> " + half + " -> " + whole);
        c.check(c.onClient(mc -> shown()).secrets() == 21, "split refresh drawn as " + c.onClient(mc -> shown()));
        // ... and only one tick for a second half that does not come.
        on(c, mc -> tabHalf(mc, 22, 2, 34));
        c.ctx().waitTicks(2);
        c.check(c.onClient(mc -> shown()).secrets() == 22, "a refresh without its sidebar half: " + c.onClient(mc -> shown()) + " after 2 ticks");

        // No poll: a row whose text changes without the client being told is left alone, until the slow fallback.
        on(c, mc -> setInstanceField(mc.getConnection().getPlayerInfo(ROWS.get("Secrets Found")), "tabListDisplayName",
                Component.literal(" Secrets Found: §r§b25")));
        int read = -1;
        for (int t = 1; t <= 60 && read < 0; t++) {
            c.ctx().waitTick();
            if (c.onClient(mc -> shown()).secrets() == 25) {
                read = t;
            }
        }
        c.note("a row changed behind the client's back was read after " + read + " ticks");
        c.check(read > 15 && read <= 45, "a row changed behind the client's back was read after " + read
                + " ticks: before 15 the list is still polled, after 45 the fallback is gone");
    }

    // ---- 1225-hx-mapinfo-early ---------------------------------------------------------------------------------------

    private static int drop(Minecraft mc, Vec3 at) {
        Mod.forgetChestClicks(); // an item beside a chest he clicked is its loot
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Decoy"));
        ItemEntity item = new ItemEntity(mc.level, at.x, at.y, at.z, stack);
        item.setId(++nextId);
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        mc.level.addEntity(item);
        return item.getId();
    }

    private static void take(Minecraft mc, int item, int by) {
        mc.getConnection().handleTakeItemEntity(new ClientboundTakeItemEntityPacket(item, by, 1));
    }

    private static void pickup(Minecraft mc, Vec3 at) {
        take(mc, drop(mc, at), mc.player.getId());
    }

    private static void click(Session c, BlockPos pos) {
        // An earlier case can leave the yaw past a full turn. lookAt wraps it back, a jump no mouse makes (GrimAC AimModulo360):
        // turn there the short way from where he faces.
        on(c, mc -> {
            float from = mc.player.getYRot();
            mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos).add(0, 0.25, 0));
            mc.player.setYRot(from + Mth.wrapDegrees(mc.player.getYRot() - from));
        });
        c.ctx().waitTicks(5);
        on(c, mc -> {
            if (!(mc.player.pick(6.0, 1.0f, false) instanceof BlockHitResult hit) || !hit.getBlockPos().equals(pos)) {
                throw new AssertionError("the look is not on " + pos + ": " + mc.player.pick(6.0, 1.0f, false).getLocation());
            }
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        });
    }

    /** {@code event} is drawn on the next tick over Hypixel's untouched figures; the refresh that has it changes nothing. */
    private static void counted(Session c, String what, int secrets, int crypts, Consumer<Minecraft> event) {
        Shown was = c.onClient(mc -> hypixel());
        c.check(c.onClient(mc -> shown()).equals(was), what + ": something was ahead of Hypixel already");
        on(c, event);
        c.ctx().waitTick();
        settles(c, what, was, secrets, crypts);
    }

    private static void settles(Session c, String what, Shown was, int secrets, int crypts) {
        Shown want = new Shown(was.secrets() + secrets, was.crypts() + crypts, was.score() + secrets + crypts);
        Shown now = c.onClient(mc -> shown());
        c.check(now.equals(want), what + ": drawn " + now + " on the next tick, want " + want);
        c.check(c.onClient(mc -> hud()).equals(want), what + ": the Score Calculator HUD shows " + c.onClient(mc -> hud()) + ", want " + want);
        c.check(c.onClient(mc -> hypixel()).equals(was), what + ": Hypixel's own figures moved to " + c.onClient(mc -> hypixel()));
        pass(c, 200);
        refresh(c, want.secrets(), want.crypts(), 30);
        steady(c, what + ", after its refresh", want);
        c.check(c.onClient(mc -> hypixel()).equals(want), what + ": the refresh was not read");
    }

    private static void steady(Session c, String what, Shown want) {
        for (int i = 1; i <= 6; i++) {
            c.ctx().waitTick();
            Shown now = c.onClient(mc -> shown());
            c.check(now.equals(want), what + ": drawn " + now + " at tick " + i + ", want " + want);
        }
    }

    private static void early(Session c) {
        counted(c, "item pickup", 1, 0, mc -> pickup(mc, IN_HERE));
        counted(c, "crypt undead", 0, 1, mc -> {
            int id = nextId += 2;
            GhostMobKit.mob(mc, "zombie", id - 1, IN_HERE, 1, "⚔ Crypt Undead 512.6k❤");
            GhostMobKit.sound(mc, "entity.zombie.death", IN_HERE, 1f);
        });
        counted(c, "secret bat", 1, 0, mc -> {
            GhostMobKit.mob(mc, "bat", ++nextId, IN_HERE, 1, null);
            ((LivingEntity) mc.level.getEntity(nextId)).getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            GhostMobKit.sound(mc, "entity.bat.death", IN_HERE, 1f);
        });

        // The undead's name tag still stands there: a starred mob that dies inside it is no crypt, and neither was the bat.
        Shown was = c.onClient(mc -> hypixel());
        on(c, mc -> {
            int id = nextId += 2;
            GhostMobKit.mob(mc, "zombie", id - 1, IN_HERE, 1, "\u272f Skeleton Master 1.2M\u2764");
            GhostMobKit.sound(mc, "entity.zombie.death", IN_HERE, 1f);
            c.check(!(Boolean) Mod.staticCall("autoroutes.CryptMobs", "heardDead", id - 1), "a starred mob was heard as a crypt's");
        });
        steady(c, "a starred mob that died in the crypt undead's name tag", was);

        // Wither Essence: the click alone is nothing yet, the server's harp note at the skull is.
        was = c.onClient(mc -> hypixel());
        click(c, SKULL);
        steady(c, "Wither Essence clicked, not answered", was);
        counted(c, "Wither Essence", 1, 0, mc -> GhostMobKit.sound(mc, "block.note_block.harp", Vec3.atCenterOf(SKULL), 1f));

        // A chest, on the wire both ways: the server opens it and its lid comes back.
        Shown before = c.onClient(mc -> hypixel());
        click(c, CHEST);
        int opened = -1;
        int drawn = -1;
        for (int t = 1; t <= 60 && (drawn < 0 || opened < 0) && (opened < 0 || t <= opened + 2); t++) {
            c.ctx().waitTick();
            if (opened < 0 && c.onClient(mc -> (Boolean) Mod.staticCall("util.ChestWindows", "lidOpen", mc.level, CHEST))) {
                opened = t;
            }
            if (drawn < 0 && c.onClient(mc -> shown()).secrets() == before.secrets() + 1) {
                drawn = t;
            }
        }
        c.check(opened > 0, "the server never opened the chest - nothing tested");
        c.check(drawn >= opened && drawn <= opened + 1, "the chest's lid opened at tick " + opened + ", its secret was drawn at " + drawn);
        settles(c, "chest", before, 1, 0);
        on(c, mc -> mc.player.closeContainer());

        // A chest that does not open: nothing, and nothing is left waiting.
        was = c.onClient(mc -> hypixel());
        click(c, LOCKED);
        long shut = System.currentTimeMillis() + 3300;
        for (int i = 1; System.currentTimeMillis() < shut; i++) {
            c.ctx().waitTick();
            Shown now = c.onClient(mc -> shown());
            c.check(now.equals(was), "a chest that stayed shut: drawn " + now + " at tick " + i + ", want " + was);
        }
        c.check(((Map<?, ?>) c.onClient(mc -> Mod.field(EARLY, "CLICKS"))).isEmpty(), "a click is still waiting: " + Mod.field(EARLY, "CLICKS"));

        // A teammate picks it up: Hypixel's to tell.
        on(c, mc -> take(mc, drop(mc, IN_THERE), mc.player.getId() + 1000));
        steady(c, "a teammate's pickup", was);

        // One Hypixel does not count: gone at its next refresh.
        on(c, mc -> pickup(mc, IN_THERE));
        c.ctx().waitTick();
        c.check(c.onClient(mc -> shown()).secrets() == was.secrets() + 1, "refused secret: never drawn, nothing tested");
        pass(c, 200);
        refresh(c, was.secrets(), was.crypts(), 30);
        steady(c, "a secret Hypixel refused", was);

        // His and a teammate's in one refresh.
        on(c, mc -> pickup(mc, IN_THERE));
        pass(c, 200);
        refresh(c, was.secrets() + 2, was.crypts(), 30);
        steady(c, "his and a teammate's in one refresh", new Shown(was.secrets() + 2, was.crypts(), was.score() + 2));

        // The refresh that has it comes just before its own packet.
        long gap = 999;
        for (int i = 0; i < 6 && gap > 140; i++) {
            was = c.onClient(mc -> hypixel());
            refresh(c, was.secrets() + 1, was.crypts(), 30);
            c.ctx().waitTick();
            gap = c.onClient(mc -> {
                long since = System.currentTimeMillis() - (Long) Mod.field(Mod.field(EARLY, "SECRETS"), "spareAt");
                pickup(mc, IN_THERE);
                return since;
            });
            if (gap <= 140) {
                steady(c, "a refresh " + gap + " ms before the secret's packet", new Shown(was.secrets() + 1, was.crypts(), was.score() + 1));
            } else { // a slow client: too late to be taken for that refresh's own
                pass(c, 200);
                refresh(c, was.secrets() + 1, was.crypts(), 30);
                c.ctx().waitTicks(2);
            }
        }
        c.check(gap <= 140, "the client was too slow to put a pickup within 140 ms of a refresh");

        // A room with one secret has no second (a puzzle's reward chest).
        counted(c, "the room's one secret", 1, 0, mc -> pickup(mc, IN_ONE));
        was = c.onClient(mc -> hypixel());
        on(c, mc -> pickup(mc, IN_ONE));
        steady(c, "a second one in a room with one", was);
        c.check(((java.util.Set<?>) c.onClient(mc -> Mod.field(EARLY, "GOT"))).contains(nextId), "the second pickup was not looked at - nothing tested");
        c.note("item, crypt, bat, essence, chest (lid at tick " + opened + ") drawn on the next tick; refused, shut chest, teammate's, same refresh ("
                + gap + " ms) and full room settled at " + was);
    }

    // ---- 1225-hx-mapinfo-alerts --------------------------------------------------------------------------------------

    private static void alerts(Session c) {
        Object counter = Mod.enumValue("interop.PartyInteropState$Counter", "SECRETS_FOUND");
        Shown was = c.onClient(mc -> hypixel());
        c.check(was.score() == 299, "the floor should stand at 299 by Hypixel's figures, is " + was);
        on(c, mc -> pickup(mc, IN_HERE));
        long until = System.currentTimeMillis() + 1300; // longer than Hypixel ever leaves between two refreshes
        for (int i = 1; System.currentTimeMillis() < until; i++) {
            c.ctx().waitTick();
            Shown now = c.onClient(mc -> shown());
            c.check(now.score() == 300, "drawn score " + now + " at tick " + i + ", want 300");
            c.check(c.onClient(mc -> hypixel()).equals(was), "Hypixel's figures moved with the early one: " + c.onClient(mc -> hypixel()));
            c.check(!(Boolean) c.onClient(mc -> Mod.field(SCF, "said300")), "300 was announced " + i + " ticks after the pickup, before Hypixel's refresh");
            c.check((Integer) c.onClient(mc -> Mod.staticCall("interop.PartyInteropState", "counter", counter)) == SECRETS - 1,
                    "Party Interop was told the early figure");
        }
        c.check(commandsStarting(c, "pc ").isEmpty(), "a party message before Hypixel's refresh: " + commandsStarting(c, "pc "));
        refresh(c, SECRETS, 0, ROOMS);
        c.ctx().waitTick();
        c.check((Boolean) c.onClient(mc -> Mod.field(SCF, "said300")), "300 not announced on the refresh's own tick");
        c.check((Integer) c.onClient(mc -> Mod.staticCall("interop.PartyInteropState", "counter", counter)) == SECRETS, "Party Interop did not follow the refresh");
        c.note("300 drawn 1.3 s before the refresh, announced with it: " + awaitCommand(c, "pc ", 100));
    }

    // ---- 1225-hx-mapinfo-rooms ---------------------------------------------------------------------------------------

    /** The dungeon's map shows the first {@code n} rooms cleared. */
    private static void mapCleared(Minecraft mc, int n) {
        int[] states = (int[]) Mod.field(SCAN, "states");
        int done = 0;
        for (int i = 0; i < 121; i++) {
            boolean room = i % 11 % 2 == 0 && i / 11 % 2 == 0;
            states[i] = (Integer) Mod.field(SCAN, room && done++ < n ? "STATE_CLEARED" : "STATE_UNDISCOVERED");
        }
        Mod.setField(SCAN, "calibrated", true);
        Mod.setField(SCAN, "calibratedLevel", mc.level);
        Mod.setField(SCAN, "version", (Integer) Mod.field(SCAN, "version") + 1);
    }

    private static void rooms(Session c) {
        Shown was = c.onClient(mc -> hypixel());
        on(c, mc -> mapCleared(mc, 30));
        steady(c, "the map as the tab list has it", was);
        on(c, mc -> mapCleared(mc, 31));
        c.ctx().waitTick();
        Shown now = c.onClient(mc -> shown());
        c.check(now.score() > was.score(), "a room cleared on the map: drawn " + now + ", was " + was);
        c.check(c.onClient(mc -> hud()).equals(now), "the Score Calculator HUD shows " + c.onClient(mc -> hud()) + ", the map " + now);
        c.check(c.onClient(mc -> hypixel()).equals(was), "Hypixel's figures moved: " + c.onClient(mc -> hypixel()));
        pass(c, 200);
        refresh(c, 10, 0, 31);
        steady(c, "the refresh that has the room", now);
        c.check(c.onClient(mc -> hypixel()).equals(now), "the refresh was not read");

        // Never confirmed: refreshes go by without it, and after three seconds it is gone.
        long from = System.currentTimeMillis();
        on(c, mc -> mapCleared(mc, 32));
        c.ctx().waitTick();
        c.check(c.onClient(mc -> shown()).score() > now.score(), "the second room was never drawn, nothing tested");
        refresh(c, 10, 0, 31);
        long gone = -1;
        while (gone < 0 && System.currentTimeMillis() < from + 6000) {
            c.ctx().waitTick();
            if (c.onClient(mc -> shown()).equals(now)) {
                gone = System.currentTimeMillis() - from;
            }
        }
        c.check(gone >= 2500 && gone <= 4000, "a room Hypixel never counted was drawn for " + gone + " ms, want about 3000");
        steady(c, "after it", now);
        c.note("a cleared room drawn as " + was.score() + " -> " + now.score() + " before the refresh, no jump with it; an unconfirmed one gone after "
                + gone + " ms");
    }

    // ---- 1225-hx-mapinfo-puzzles -------------------------------------------------------------------------------------

    private static void puzzles(Session c) {
        c.waitUntil("ten open puzzles and Milestone 1", mc -> num(String.valueOf(Mod.staticCall("puzzlehud.PuzzleHudFeature", "headerForTest")),
                "Puzzles (\\d+)/10") == 0 && (Integer) Mod.staticCall("milestone.MilestoneFeature", "count") == 1, 100);
        StringBuilder late = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            int done = i + 1;
            int milestone = Math.min(9, i + 2);
            String puzzle = PUZZLES[i];
            on(c, mc -> {
                clock++;
                Map<String, String> texts = new LinkedHashMap<>();
                texts.put(puzzle, " " + puzzle + ": §r§7[§r§a✔§r§7]");
                texts.put("Your Milestone", " Your Milestone: §r§e☠" + (char) ('❶' + milestone - 1));
                texts.put("Time", " Time: §r§6" + time());
                rows(mc, texts);
                sideHalf(mc, 30);
            });
            int[] at = {-1, -1};
            for (int t = 1; t <= 11; t++) {
                c.ctx().waitTick();
                String header = c.onClient(mc -> (String) Mod.staticCall("puzzlehud.PuzzleHudFeature", "headerForTest"));
                if (at[0] < 0 && num(header, "Puzzles (\\d+)/10") == done) {
                    at[0] = t;
                }
                if (at[1] < 0 && c.onClient(mc -> (Integer) Mod.staticCall("milestone.MilestoneFeature", "count")) == milestone) {
                    at[1] = t;
                }
            }
            late.append(at[0]).append('/').append(at[1]).append(' ');
        }
        c.note("ticks from a changed row to the Puzzle HUD / Milestone Display, at ten phases: " + late);
        c.check(late.toString().equals("1/1 ".repeat(10)), "a changed row was read this many ticks after it came (puzzles/milestone): " + late
                + "(want 1/1 each)");
    }
}
