package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * m7dragons-fix-1204 (killer560's six M7 P5s of 12-04, audit killer560s-mod-logs/m7dragons-1204-state.md):
 * <ul>
 *   <li>{@code 1204-boss-relics-prestart}: Hypixel hands the relics out in Necron's phase and they stand on the cauldrons
 *   BEFORE the Wither King's first line. The case sends the five "X picked the Corrupted Y Relic!" lines, summons five relic
 *   head armor stands on the five cauldron spots, then the Wither King's line, and asserts the placed summary printed once
 *   with every carrier's name and times counted from the first pickup (not negative, not from the King line), and that the
 *   King's line neither starts the relic countdown nor calls the cauldron heads a relic spawn.</li>
 *   <li>{@code 1205-boss-relics-necron-bar}: M7 has no Necron death line. Necron's boss bar going (after reading under 10%)
 *   starts the relic countdown at the Relic Spawn Ticks setting, and a relic head off the cauldrons is the spawn line.</li>
 *   <li>{@code 1204-boss-dragon-noburst}: a dragon entity that appears with no flame burst (0.27.2 immediate spawn) gets its
 *   title and the priority, and a death seen only through the King's line prints its "alive for ... arrows hit" line.</li>
 * </ul>
 */
final class M7Dragons1204Cases {

    private static final String CFG = "witherdragons.WitherDragonsConfig";
    private static final String RELICS = "witherdragons.KingRelicsFeature";

    private M7Dragons1204Cases() {
    }

    static void register(Session s) {
        s.test("1205-boss-relics-necron-bar", M7Dragons1204Cases::necronBar);
        s.test("1204-boss-relics-prestart", M7Dragons1204Cases::relics);
        s.test("1204-boss-dragon-noburst", M7Dragons1204Cases::noBurst);
        s.test("1223-boss-dragon-lines", M7Dragons1204Cases::lines);
    }

    private static List<String> plain(List<String> lines) {
        return lines.stream().map(l -> l.replaceAll("§.", "")).toList();
    }

    @SuppressWarnings("unchecked")
    private static int chatSize(Session c) {
        return c.onClient(mc -> ((List<GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")).size());
    }

    private static void bossPhase(Session c) {
        c.hx().call("boss.relic.build");
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(M7)");
        c.waitUntil("DungeonState M7", mc -> "M7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        RelicCases.tp(c, RelicCases.PX, RelicCases.PY, RelicCases.PZ, 45f, 0f);
        c.hx().chat("Starting in 1 second.");
        c.ctx().waitTicks(5);
        for (String line : new String[]{"[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!", "[BOSS] Storm: Pathetic Maxor, just like expected.",
                "[BOSS] Goldor: Who dares trespass into my domain?", "The Core entrance is opening!",
                "[BOSS] Necron: Finally, I heard so much about you. The Eye likes you very much."}) {
            c.hx().chat(line);
            c.ctx().waitTicks(5);
        }
        c.waitUntil("the boss phase", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isBossPhaseActive")), 60);
    }

    private static void relics(Session c) throws Exception {
        try (HxKit.Settings set = new HxKit.Settings(c).with(CFG, "RelicsEnabled", true).with(CFG, "RelicSummary", true)
                .with(CFG, "RelicSpawnTimer", true)) {
            bossPhase(c);
            int before = chatSize(c);
            String[][] relics = {{"Green", "Alpha", "50", "45"}, {"Red", "Bravo", "52", "43"}, {"Purple", "Charlie", "55", "42"},
                    {"Orange", "Delta", "58", "43"}, {"Blue", "Echo", "60", "45"}};
            for (String[] r : relics) {
                c.hx().chat(r[1] + " picked the Corrupted " + r[0] + " Relic!");
                c.ctx().waitTicks(4);
            }
            for (String[] r : relics) {
                c.server().command("summon minecraft:armor_stand " + r[2] + ".5 8 " + r[3] + ".5 {NoGravity:1b,Invulnerable:1b,Tags:[\"tk1204relic\"]}");
            }
            c.ctx().waitTicks(2);
            c.server().command("item replace entity @e[type=minecraft:armor_stand,tag=tk1204relic] armor.head with "
                    + "minecraft:player_head[custom_name=\"Corrupted Relic\"]");
            c.ctx().waitTicks(30);
            c.hx().chat("[BOSS] Wither King: You... again?");
            c.ctx().waitTicks(10);
            List<String> chat = plain(WitherDragonsP5Cases.chatSince(c, before));
            c.note("chat: " + chat);
            long placed = chat.stream().filter(s -> s.startsWith("[King Relics]") && s.contains("Relic placed in")).count();
            c.check(placed == 5, "the placed summary has " + placed + " lines, wanted 5");
            for (String[] r : relics) {
                c.check(chat.stream().anyMatch(s -> s.contains(r[0] + " Relic placed in") && s.endsWith("(" + r[1] + ")")),
                        r[0] + " relic summary line with its carrier " + r[1] + " missing");
            }
            c.check(chat.stream().filter(s -> s.contains("Relic placed in")).allMatch(s -> {
                String t = s.substring(s.indexOf("placed in ") + 10, s.indexOf("s."));
                double v = Double.parseDouble(t);
                return v >= 0.3 && v < 15;
            }), "a placed time is not counted from the first pickup");
            int left = (Integer) c.onClient(mc -> Mod.field(RELICS, "relicTicksToSpawn"));
            c.note("countdown left after the King's line " + left);
            c.check(left == 0, "the Wither King's line started the relic countdown: " + left);
            c.check(chat.stream().noneMatch(s -> s.contains("relic spawned")), "a cauldron head or the King's line was called a relic spawn");
        } finally {
            c.server().command("kill @e[type=minecraft:armor_stand,tag=tk1204relic]");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
        }
    }

    private static int ticksLeft(Session c) {
        return (Integer) c.onClient(mc -> Mod.field(RELICS, "relicTicksToSpawn"));
    }

    private static void necronBar(Session c) throws Exception {
        try (HxKit.Settings set = new HxKit.Settings(c).with(CFG, "RelicsEnabled", true).with(CFG, "RelicSpawnTimer", true)
                .with(CFG, "RelicSpawnTicks", 60)) {
            bossPhase(c);
            int before = chatSize(c);
            c.server().command("bossbar add tk1205:necron \"Necron\"");
            c.server().command("bossbar set tk1205:necron players @a");
            c.server().command("bossbar set tk1205:necron value 40");
            c.ctx().waitTicks(10);
            c.check(ticksLeft(c) == 0, "the relic countdown started while Necron's bar read 40%");
            c.server().command("bossbar set tk1205:necron value 5");
            c.ctx().waitTicks(5);
            c.server().command("bossbar remove tk1205:necron");
            c.waitUntil("the relic countdown", mc -> (Integer) Mod.field(RELICS, "relicTicksToSpawn") > 0, 40);
            int left = ticksLeft(c);
            c.note("countdown left after Necron's bar went " + left);
            c.check(left > 40 && left <= 60, "the relic countdown did not start from the 60-tick setting: " + left);
            c.server().command("summon minecraft:armor_stand 53.5 8 51.5 {NoGravity:1b,Invulnerable:1b,Tags:[\"tk1205relic\"]}");
            c.ctx().waitTicks(2);
            c.server().command("item replace entity @e[type=minecraft:armor_stand,tag=tk1205relic] armor.head with "
                    + "minecraft:player_head[custom_name=\"Corrupted Green Relic\"]");
            c.ctx().waitTicks(10);
            c.hx().chat("[BOSS] Wither King: You... again?");
            c.ctx().waitTicks(5);
            List<String> chat = plain(WitherDragonsP5Cases.chatSince(c, before));
            c.note("chat: " + chat);
            c.check(chat.stream().filter(s -> s.startsWith("[King Relics]") && s.contains("Green relic spawned in")).count() == 1,
                    "no single 'Green relic spawned in' line for the relic head off the cauldrons");
            c.check(ticksLeft(c) == 0, "the countdown still runs after the relics spawned, or the King's line restarted it");
        } finally {
            c.server().command("kill @e[type=minecraft:armor_stand,tag=tk1205relic]");
            c.server().command("bossbar remove tk1205:necron");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
        }
    }

    /** Each Send switch says its own event once for Red; with all of them off the same four events of Orange say nothing. */
    private static void lines(Session c) throws Exception {
        try (HxKit.Settings set = new HxKit.Settings(c).with(CFG, "Enabled", true).with(CFG, "DragonTitle", false)
                .with(CFG, "SendArrows", false).with(CFG, "SendSpawned", true).with(CFG, "SendSpray", true)
                .with(CFG, "SendTime", true).with(CFG, "SendConfirmation", true)) {
            c.onClient(mc -> Mod.staticCall("witherdragons.WitherDragon", "resetAll"));
            bossPhase(c);
            c.hx().chat("[BOSS] Wither King: You... again?");
            c.ctx().waitTicks(3);
            c.hx().sidebar("SKYBLOCK", "§707/11/26 §8m123AB", " ", "§fTime Elapsed: §a04m 30s", "§fCleared: §c100%", " ", "§ewww.hypixel.net");
            c.ctx().waitTicks(10);
            List<String> red = dragonLife(c, "RED", 27, 59);
            c.check(red.stream().filter(s -> s.contains("Red dragon spawned (1)")).count() == 1, "spawn line: " + red);
            c.check(red.stream().filter(s -> s.matches(".*Red dragon was sprayed in \\d+ ticks?\\.")).count() == 1, "spray line: " + red);
            c.check(red.stream().filter(s -> s.contains("Red dragon counts.")).count() == 1, "counts line: " + red);
            c.check(red.stream().filter(s -> s.matches(".*Red alive for ~?\\d+\\.\\d\\ds.*")).count() == 1, "time alive line: " + red);
            c.onClient(mc -> {
                for (String line : new String[]{"SendSpawned", "SendSpray", "SendTime", "SendConfirmation"}) {
                    Mod.set(CFG, "set" + line, false);
                }
                return null;
            });
            List<String> orange = dragonLife(c, "ORANGE", 85, 56);
            c.check(orange.stream().noneMatch(s -> s.contains("Orange")), "every Send switch is off: " + orange);
        } finally {
            c.server().command("kill @e[tag=tk1223dragon]");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
        }
    }

    /** One dragon spawned, sprayed with an ice stand and counted by the King's line; the chat it made. */
    private static List<String> dragonLife(Session c, String dragon, int x, int z) {
        c.onClient(mc -> {
            dev.testkit.compat.McCompat.clearChatAndToasts(mc);
            return null;
        });
        int before = chatSize(c);
        c.server().command("summon minecraft:ender_dragon " + x + " 18 " + z + " {NoAI:1b,Silent:1b,Tags:[\"tk1223dragon\"]}");
        c.waitUntil(dragon + " alive", mc -> "ALIVE".equals(WitherDragonsP5Cases.state(dragon)), 60);
        String stand = "tk1223ice" + x;
        c.server().command("summon minecraft:armor_stand " + x + " 18 " + (z + 2) + " {NoGravity:1b,Tags:[\"tk1223dragon\",\"" + stand + "\"]}");
        c.ctx().waitTicks(10);
        c.server().command("item replace entity @e[tag=" + stand + ",limit=1] armor.head with minecraft:packed_ice");
        c.waitUntil(dragon + " sprayed", mc -> (Boolean) Mod.field(Mod.enumValue("witherdragons.WitherDragon", dragon), "sprayed"), 60);
        c.hx().chat("[BOSS] Wither King: Oh, this one hurts!");
        c.waitUntil(dragon + " dead", mc -> "DEAD".equals(WitherDragonsP5Cases.state(dragon)), 60);
        c.ctx().waitTicks(10);
        List<String> chat = plain(WitherDragonsP5Cases.chatSince(c, before));
        c.note(dragon + ": " + chat);
        return chat;
    }

    private static void noBurst(Session c) throws Exception {
        Object priorityMode = c.onClient(mc -> Mod.enumValue(CFG + "$TitleMode", "PRIORITY"));
        try (HxKit.Settings set = new HxKit.Settings(c).with(CFG, "Enabled", true).with(CFG, "DragonTitle", true)
                .with(CFG, "TitleMode", priorityMode).with(CFG, "DragonPriority", false).with(CFG, "SendTime", true)
                .with(CFG, "SendArrows", true)) {
            c.onClient(mc -> Mod.staticCall("witherdragons.WitherDragon", "resetAll"));  // an earlier case may have left Red ALIVE
            bossPhase(c);
            c.hx().chat("[BOSS] Wither King: You... again?");
            c.ctx().waitTicks(3);
            c.hx().sidebar("SKYBLOCK", "§707/11/26 §8m123AB", " ", "§fTime Elapsed: §a04m 30s", "§fCleared: §c100%", " ", "§ewww.hypixel.net");
            c.ctx().waitTicks(10);
            int before = chatSize(c);
            // No flame burst at all: only the entity (the box of Red at 27, 59).
            c.server().command("summon minecraft:ender_dragon 27 18 59 {NoAI:1b,Silent:1b,Tags:[\"tk1204dragon\"]}");
            c.waitUntil("Red ALIVE on its entity", mc -> "ALIVE".equals(WitherDragonsP5Cases.state("RED")), 60);
            // The title lasts 25 ticks: catch it the tick it shows.
            String[] titleBox = {""};
            c.waitUntil("the no-burst title", mc -> {
                Object t = Mod.field(dev.testkit.compat.McCompat.hud(mc), "title");
                titleBox[0] = t == null ? "" : net.minecraft.ChatFormatting.stripFormatting(((Component) t).getString());
                return !titleBox[0].isEmpty();
            }, 40);
            String title = titleBox[0];
            String priority = c.onClient(mc -> String.valueOf(Mod.staticCall(WitherDragonsP5Cases.FEATURE, "priorityDragon")));
            c.note("priority " + priority + ", title '" + title + "'");
            c.check("RED".equals(priority), "no priority for a dragon that spawned with no burst: " + priority);
            c.check(title.equals("RED DRAGON IS SPAWNING"), "no title for the no-burst dragon: '" + title + "'");
            c.hx().chat("[BOSS] Wither King: Oh, this one hurts!");
            c.ctx().waitTicks(10);
            List<String> chat = plain(WitherDragonsP5Cases.chatSince(c, before));
            c.note("chat: " + chat);
            c.check(chat.stream().anyMatch(s -> s.contains("alive for") && s.contains("arrows hit")),
                    "no 'alive for ... arrows hit' line for the no-burst dragon's death");
        } finally {
            c.server().command("kill @e[type=minecraft:ender_dragon,tag=tk1204dragon]");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
        }
    }
}
