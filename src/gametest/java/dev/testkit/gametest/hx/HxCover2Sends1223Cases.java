package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;

import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Behavior of features that shipped with no case of their own (tkcover2-1222): each sends a command or a packet, so each
 * case first shows the server got it (or the packet went out), then the ways it must stay silent.
 * <ul>
 *   <li>1223-hx-gfs-refill: Legit GFS. {@code /k gfs pearl} with 3 pearls held asks the sack for 13, each other item for
 *       its own full stack, the item's key asks once per press; a full stack, an unknown word, a request still out and
 *       the switch off send nothing.</li>
 *   <li>1223-hx-identity-invite: Name Changer. {@code /p}, {@code /party invite} and {@code /f add} with a name the
 *       player gave someone go out with the real one; other lines go out as typed; a name that is also a real account
 *       sends nothing and offers both.</li>
 *   <li>1223-hx-abilitykeys: Ability Keybinds. The Ability key sends one drop-stack and the Ultimate key one drop-item
 *       per press, in a dungeon with no screen open only; a key still held when a screen closes is not a press.</li>
 *   <li>1223-same-abilitykeys-&lt;use|attack|swap|tp|both&gt;: the same two keys with his own action (or the other key) in
 *       the same tick, on the wire together; the anticheat stays silent on default and experimental checks.</li>
 *   <li>1223-hx-kill-alerts: Score Calculator's Prince, Bat and Mimic party lines: one each per run, from the real line or
 *       the baby zombie's death; a mate's announcement holds the Prince and Mimic back but never the bat.</li>
 *   <li>1223-hx-runstats-party: Run Stats' party line after EXTRA STATS, once, with the deaths; none with it off.</li>
 *   <li>1223-hx-ah-override: {@code /ah} opens the mod's Auction House with Override on and reaches the server with it
 *       off; {@code /ah <text>} always reaches the server; the key opens it, not over another screen.</li>
 *   <li>1223-hx-scoreboard-lines: Clickable Lines. A left click on the Cookie Buff line with chat open sends its command;
 *       a right click, a click beside the board and the switch off send nothing.</li>
 *   <li>1223-hx-watcher-party: Watcher Helper's party line with the speak time and grade; none with nobody else there.</li>
 *   <li>1223-hx-m5-loadout: Auto Livid's Armor Swap sends /loadouts once, clicks the chosen loadout and closes the menu;
 *       with the switch off it does neither.</li>
 *   <li>1223-hx-thorn-overkill: the Spirit Bear's overkill count goes to the party when the ring empties; own chat only
 *       with the party switch off.</li>
 * </ul>
 */
final class HxCover2Sends1223Cases {

    /** GLFW keypad 7, 8 and 9: nothing in vanilla or the mod's defaults is on them. */
    private static final int K1 = 327;
    private static final int K2 = 328;
    private static final int K3 = 329;

    private HxCover2Sends1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-gfs-refill", HxCover2Sends1223Cases::gfs);
        s.test("1223-hx-identity-invite", HxCover2Sends1223Cases::identity);
        s.test("1223-hx-abilitykeys", HxCover2Sends1223Cases::abilityKeys);
        for (String a : new String[]{"use", "attack", "swap", "tp", "both"}) {
            s.test("1223-same-abilitykeys-" + a, c -> abilitySame(c, a));
        }
        s.test("1223-hx-kill-alerts", HxCover2Sends1223Cases::killAlerts);
        s.test("1223-hx-runstats-party", HxCover2Sends1223Cases::runStatsParty);
        s.test("1223-hx-ah-override", HxCover2Sends1223Cases::ahOverride);
        s.test("1223-hx-scoreboard-lines", HxCover2Sends1223Cases::scoreboardLines);
        s.test("1223-hx-watcher-party", HxCover2Sends1223Cases::watcherParty);
        s.test("1223-hx-m5-loadout", HxCover2Sends1223Cases::m5Loadout);
        s.test("1223-hx-thorn-overkill", HxCover2Sends1223Cases::thornOverkill);
    }

    // ---- shared -----------------------------------------------------------------------------------------------------

    private static void press(Session c, int glfw) {
        c.ctx().getInput().holdKeyFor(McKeys.nat(glfw), 3);
        c.ctx().waitTicks(3);
    }

    /** The mod's own chat lines and the server's, newest first. */
    @SuppressWarnings("unchecked")
    private static List<GuiMessage> chat(Session c) {
        return c.onClient(mc -> new ArrayList<>((List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")));
    }

    private static void awaitChat(Session c, String part) {
        c.waitUntil("a chat line with \"" + part + "\"", mc -> chatHas(part), 60);
    }

    @SuppressWarnings("unchecked")
    private static boolean chatHas(String part) {
        return ((List<GuiMessage>) Mod.field(McCompat.chat(net.minecraft.client.Minecraft.getInstance()), "allMessages"))
                .stream().anyMatch(g -> g.content().getString().contains(part));
    }

    private static void clearChat(Session c) {
        run(c, () -> McCompat.chat(net.minecraft.client.Minecraft.getInstance()).clearMessages(true));
    }

    /** Fails unless exactly {@code n} commands starting with {@code prefix} reached the server this case. */
    private static void sent(Session c, String prefix, int n, String when) {
        List<String> got = commandsStarting(c, prefix);
        c.check(got.size() == n, when + ": want " + n + " of /" + prefix + ", the server saw " + got + " in " + c.commands());
    }

    /** A client-side player beside him, so the mod sees somebody else in the world. */
    private static void mate(Session c, int id, String name) {
        run(c, () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), name));
            p.setId(id);
            p.setPos(mc.player.getX() + 2, mc.player.getY(), mc.player.getZ() + 2);
            mc.level.addEntity(p);
        });
    }

    private static void unmate(Session c, int id) {
        run(c, () -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.level != null && mc.level.getEntity(id) != null) {
                mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
            }
        });
    }

    // ---- Legit GFS --------------------------------------------------------------------------------------------------

    private static final String GFS = "gfs.LegitGfs";
    private static final String SACKS = "util.SackCommands";

    private static void gfs(Session c) {
        Object pearl = c.onClient(mc -> Mod.enumValue(GFS + "$Item", "PEARL"));
        boolean was = c.onClient(mc -> (Boolean) Mod.staticCall(GFS, "isEnabled"));
        int keyWas = c.onClient(mc -> (Integer) Mod.staticCall(GFS, "keyFor", pearl));
        try {
            hub(c);
            c.hx().stub(null, "gfs");
            c.hx().call("give", "slot", 4, "stack", "minecraft:ender_pearl", "count", 3);
            c.waitUntil("3 pearls in the hotbar", mc -> mc.player.getInventory().getItem(4).getCount() == 3, 60);
            run(c, () -> {
                Mod.staticCall(GFS, "setEnabled", false);
                Mod.staticCall(GFS, "setKey", pearl, K1);
                Mod.staticCall(SACKS, "answered");
            });
            type(c, "/k gfs pearl");
            press(c, K1);
            assertNoCommand(c, 10, "gfs");

            run(c, () -> Mod.staticCall(GFS, "setEnabled", true));
            c.ctx().waitTicks(5);
            type(c, "/k gfs pearl");
            String first = awaitCommand(c, "gfs", 40);
            c.check(first.equals("gfs ender_pearl 13"), "3 pearls held: /k gfs pearl sent /" + first + ", want /gfs ender_pearl 13");
            awaitChat(c, "Refilling Ender Pearl");
            // One request at a time: the sack has not answered, so the key asks for nothing and says why.
            press(c, K1);
            sent(c, "gfs", 1, "with a request still out");
            awaitChat(c, "Can't refill Ender Pearl here");
            c.hx().chat("Moved 13 Ender Pearl from your Sacks to your inventory.");
            c.ctx().waitTicks(5);

            String[][] rest = {{"boom", "gfs superboom_tnt 64"}, {"leap", "gfs spirit_leap 16"}, {"jerry", "gfs inflatable_jerry 64"}};
            for (String[] r : rest) {
                run(c, () -> Mod.staticCall(SACKS, "answered"));
                type(c, "/k gfs " + r[0]);
                awaitCommand(c, r[1], 40);
            }
            run(c, () -> Mod.staticCall(SACKS, "answered"));
            c.hx().call("give", "slot", 4, "stack", "minecraft:ender_pearl", "count", 5);
            c.waitUntil("5 pearls in the hotbar", mc -> mc.player.getInventory().getItem(4).getCount() == 5, 60);
            press(c, K1);
            awaitCommand(c, "gfs ender_pearl 11", 40);
            sent(c, "gfs", 5, "after the key (once per press)");

            // Nothing to ask for, and a word that is no item.
            run(c, () -> Mod.staticCall(SACKS, "answered"));
            c.hx().call("give", "slot", 4, "stack", "minecraft:ender_pearl", "count", 16);
            c.waitUntil("16 pearls in the hotbar", mc -> mc.player.getInventory().getItem(4).getCount() == 16, 60);
            press(c, K1);
            awaitChat(c, "Ender Pearl is already full");
            type(c, "/k gfs cake");
            awaitChat(c, "Unknown item. Use pearl, boom, leap or jerry.");
            c.ctx().waitTicks(10);
            sent(c, "gfs", 5, "with a full stack and an unknown word");
            c.note("server saw " + commandsStarting(c, "gfs"));
        } finally {
            run(c, () -> {
                Mod.staticCall(GFS, "setKey", pearl, keyWas);
                Mod.staticCall(GFS, "setEnabled", was);
                Mod.staticCall(SACKS, "answered");
            });
            c.hx().give(4, "minecraft:air");
        }
    }

    // ---- Name Changer: the names he types ---------------------------------------------------------------------------

    private static final String NC = "namechanger.NameChangerConfig";

    @SuppressWarnings("unchecked")
    private static void identity(Session c) {
        List<Object> added = new ArrayList<>();
        try (Settings set = new Settings(c).with(NC, "Enabled", true).with(NC, "MappingsEnabled", true)) {
            hub(c);
            c.hx().stub(null, "p", "party", "f", "friend");
            run(c, () -> {
                try {
                    var made = Mod.cls(NC + "$Mapping").getConstructor(String.class, String.class);
                    added.add(made.newInstance("HxRealOne", "&bSweatyPal"));
                    added.add(made.newInstance("HxRealTwo", "HxTwinName"));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                ((List<Object>) Mod.call(Mod.cfg(NC), "mappings")).addAll(added);
            });
            String[][] rewrites = {{"/p SweatyPal", "party invite HxRealOne"}, {"/party invite sweatypal", "party invite HxRealOne"},
                    {"/f add SweatyPal", "friend add HxRealOne"}};
            for (String[] r : rewrites) {
                int before = c.commands().size();
                type(c, r[0]);
                c.waitUntil(r[0] + " to reach the server", mc -> c.commands().size() > before, 40);
                c.ctx().waitTicks(5);
                List<String> got = c.commands().subList(before, c.commands().size());
                c.check(got.equals(List.of(r[1])), r[0] + " sent " + got + ", want only /" + r[1]);
            }
            for (String line : new String[]{"/p list", "/p kick SweatyPal", "/p HxNobody", "/f accept SweatyPal"}) {
                int before = c.commands().size();
                type(c, line);
                c.waitUntil(line + " to reach the server", mc -> c.commands().size() > before, 40);
                List<String> got = c.commands().subList(before, c.commands().size());
                c.check(got.equals(List.of(line.substring(1))), line + " went out as " + got);
            }
            // A real account has that very name: ask, send nothing.
            run(c, () -> Mod.staticCall("players.PlayerNames", "noteKnown", UUID.randomUUID(), "HxTwinName"));
            clearChat(c);
            int before = c.commands().size();
            type(c, "/p HxTwinName");
            awaitChat(c, "Two players are named"); // the name in it is colored
            c.ctx().waitTicks(10);
            c.check(c.commands().size() == before, "a name two players have was sent anyway: "
                    + c.commands().subList(before, c.commands().size()));
            List<String> offers = new ArrayList<>();
            for (GuiMessage g : chat(c)) {
                if (g.content().getString().contains("Two players are named")) {
                    g.content().getSiblings().forEach(p -> {
                        if (p.getStyle().getClickEvent() instanceof ClickEvent.RunCommand rc) {
                            offers.add(rc.command());
                        }
                    });
                }
            }
            c.check(offers.equals(List.of("/party invite HxRealTwo", "/party invite HxTwinName")), "the prompt offers " + offers);
            // Off: his line goes out as typed.
            run(c, () -> Mod.set(NC, "setEnabled", false));
            type(c, "/p SweatyPal");
            awaitCommand(c, "p SweatyPal", 40);
            c.note("server saw " + c.commands() + "; prompt offers " + offers);
        } finally {
            run(c, () -> ((List<Object>) Mod.call(Mod.cfg(NC), "mappings")).removeAll(added));
        }
    }

    // ---- Ability Keybinds -------------------------------------------------------------------------------------------

    private static final String AK = "abilitykeybinds.AbilityKeybindsConfig";

    private static boolean drop(Packet<?> p, Action action) {
        return p instanceof ServerboundPlayerActionPacket a && a.getAction() == action;
    }

    private static Settings abilitySettings(Session c) {
        return new Settings(c).with(AK, "Enabled", true).with(AK, "AbilityKeyCode", K1).with(AK, "UltimateKeyCode", K2);
    }

    private static void sticks(Session c) {
        c.hx().call("give", "slot", 4, "stack", "minecraft:stick", "count", 64);
        c.hx().call("give", "slot", 5, "stack", "minecraft:stick", "count", 64);
        c.waitUntil("sticks in slots 5 and 6", mc -> mc.player.getInventory().getItem(4).getCount() == 64
                && mc.player.getInventory().getItem(5).getCount() == 64, 60);
        c.server().command("kill @e[type=item]");
    }

    private static void unstick(Session c) {
        c.server().command("kill @e[type=item]");
        c.hx().give(4, "minecraft:air");
        c.hx().give(5, "minecraft:air");
    }

    private static void abilityKeys(Session c) {
        Consumer<Packet<?>> prev = PacketTrace.tap;
        int[] wire = new int[2]; // [drop stack, drop item]
        try (Settings set = abilitySettings(c)) {
            dungeon(c);
            sticks(c);
            run(c, () -> {
                net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(4);
                PacketTrace.tap = p -> {
                    if (prev != null) {
                        prev.accept(p);
                    }
                    if (drop(p, Action.DROP_ALL_ITEMS)) wire[0]++;
                    if (drop(p, Action.DROP_ITEM)) wire[1]++;
                };
            });
            press(c, K2);
            c.check(wire[1] == 1 && wire[0] == 0, "the Ultimate key sent " + wire[1] + " drop-item and " + wire[0] + " drop-stack");
            press(c, K1);
            c.check(wire[1] == 1 && wire[0] == 1, "the Ability key sent " + wire[0] + " drop-stack (drop-item now " + wire[1] + ")");
            // The server acted on both: one stick, then the other 63.
            c.server().command("clear @p minecraft:stick 0");
            c.server().sync(20);
            boolean left64 = c.server().since().stream().anyMatch(l -> l.contains("Found 64 matching item"));
            c.check(left64, "the server still holds more than slot 6's 64 sticks after both drops: " + c.server().tail(5));
            // A screen open: nothing, and the key still held when it closes is not a new press.
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ChatScreen("", false)));
            c.ctx().waitTicks(2);
            c.ctx().getInput().holdKey(McKeys.nat(K1));
            c.ctx().waitTicks(3);
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), null));
            c.ctx().waitTicks(4);
            c.ctx().getInput().releaseKey(McKeys.nat(K1));
            c.ctx().waitTicks(2);
            c.check(wire[0] == 1 && wire[1] == 1, "a key held through a closing screen cast (" + wire[0] + ", " + wire[1] + ")");
            press(c, K1);
            c.check(wire[0] == 2, "the next real press after the screen did not cast");
            // Out of a dungeon a drop would throw the held item away.
            hub(c);
            press(c, K1);
            press(c, K2);
            c.check(wire[0] == 2 && wire[1] == 1, "a key acted outside a dungeon (" + wire[0] + ", " + wire[1] + ")");
            dungeon(c);
            run(c, () -> Mod.set(AK, "setEnabled", false));
            press(c, K1);
            press(c, K2);
            c.check(wire[0] == 2 && wire[1] == 1, "a key acted with the switch off (" + wire[0] + ", " + wire[1] + ")");
            c.note("Ultimate key -> 1 DROP_ITEM, Ability key -> 1 DROP_ALL_ITEMS; screen, hub and OFF -> none");
        } finally {
            run(c, () -> PacketTrace.tap = prev);
            unstick(c);
            hub(c);
        }
    }

    private static void abilitySame(Session c, String a) {
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        Consumer<Packet<?>> prev = PacketTrace.tap;
        int[] wire = new int[3]; // [drop stack, drop item, ticks with both]
        long[] at = {-1, -2};
        try (Settings set = abilitySettings(c)) {
            dungeon(c);
            sticks(c);
            run(c, () -> net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(4));
            if (act == SameTick.Act.ATTACK) {
                HxSameTick1105Cases.zombie(c);
            }
            if (act == null) {
                run(c, () -> PacketTrace.tap = p -> {
                    if (prev != null) {
                        prev.accept(p);
                    }
                    long tick = net.minecraft.client.Minecraft.getInstance().player.tickCount;
                    if (drop(p, Action.DROP_ALL_ITEMS)) {
                        wire[0]++;
                        at[0] = tick;
                    }
                    if (drop(p, Action.DROP_ITEM)) {
                        wire[1]++;
                        at[1] = tick;
                    }
                    if (at[0] == at[1] && (drop(p, Action.DROP_ALL_ITEMS) || drop(p, Action.DROP_ITEM))) {
                        wire[2]++;
                    }
                });
            } else {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 2 : 1,
                        p -> drop(p, Action.DROP_ALL_ITEMS) || drop(p, Action.DROP_ITEM), 4, 5));
            }
            SameTick live = st;
            int rounds = act == SameTick.Act.TP ? 40 : 10;
            for (int i = 0; i < rounds; i++) {
                if (act == SameTick.Act.TP) {
                    if (live.both() > 1) {
                        break;
                    }
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    c.ctx().waitTicks(i % 3);
                }
                c.ctx().getInput().holdKey(McKeys.nat(i % 2 == 0 ? K1 : K2));
                if (act == null) {
                    c.ctx().getInput().holdKey(McKeys.nat(i % 2 == 0 ? K2 : K1));
                }
                c.ctx().waitTicks(2);
                c.ctx().getInput().releaseKey(McKeys.nat(K1));
                c.ctx().getInput().releaseKey(McKeys.nat(K2));
                // An even round length kept every key press on the ticks between his every-other-tick attack.
                c.ctx().waitTicks(4 + i % 2);
                if (i % 2 == 1) {
                    sticks(c);
                }
            }
            c.ctx().waitTicks(5);
            if (act == null) {
                c.note("drop-stack " + wire[0] + ", drop-item " + wire[1] + ", both in one tick " + wire[2]);
                c.check(wire[0] == rounds && wire[1] == rounds, "want " + rounds + " of each, sent " + wire[0] + " drop-stack and "
                        + wire[1] + " drop-item");
                c.check(wire[2] >= rounds / 2, "the two keys met in only " + wire[2] + " ticks");
            } else {
                SameTick.judge(c, st, "ability keys", SameTick.Expect.SHARE);
                st = null;
            }
        } finally {
            SameTick s2 = st;
            run(c, () -> {
                if (s2 != null) {
                    s2.close();
                }
                PacketTrace.tap = prev;
                net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(0);
            });
            c.server().command("kill @e[tag=sametick]");
            unstick(c);
            hub(c);
        }
    }

    // ---- Score Calculator: the bonus kills' party lines -------------------------------------------------------------

    private static final String SC = "scorecalc.ScoreCalculatorConfig";
    private static final String SCF = "scorecalc.ScoreCalculatorFeature";
    private static final String PRINCE = "A Prince falls. +1 Bonus Score";

    private static void newRun(Session c) {
        run(c, () -> {
            HxBatCases.newRunNow();
            Mod.staticCall("interop.PartyInteropState", "reset");
        });
        c.waitUntil("a new run (no Prince, no bat)", mc -> !(Boolean) Mod.staticCall(SCF, "isPrinceKilled")
                && !(Boolean) Mod.staticCall(SCF, "isBatKilled") && !(Boolean) Mod.staticField(SCF, "mimicKilled"), 60);
    }

    /** A Mimic as Hypixel makes it, a baby zombie, that the client then sees die. */
    private static void mimicDies(Session c) {
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        c.server().command(String.format(java.util.Locale.ROOT, "summon zombie %.2f %.2f %.2f "
                + "{IsBaby:1b,NoAI:1b,Silent:1b,Tags:[\"hxmimic\"]}", at[0], at[1], at[2] + 3));
        c.waitUntil("the client sees the baby zombie", mc -> {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof Zombie z && z.isBaby() && z.isAlive()) {
                    return true;
                }
            }
            return false;
        }, 100);
        c.server().command("kill @e[tag=hxmimic]");
        c.waitUntil("the mod to see the Mimic die", mc -> (Boolean) Mod.staticField(SCF, "mimicKilled"), 60);
        c.ctx().waitTicks(30);
    }

    private static void killAlerts(Session c) {
        try (Settings set = new Settings(c).with(SC, "Enabled", true)
                .with(SC, "PrinceAlertEnabled", true).with(SC, "PrinceAlertMessage", "hxprince down")
                .with(SC, "BatAlertEnabled", true).with(SC, "BatAlertMessage", "hxbat down")
                .with(SC, "MimicAlertEnabled", true).with(SC, "MimicAlertMessage", "hxmimic down")
                .with("interop.InteropConfig", "Enabled", true).with("interop.InteropConfig", "ChatParsing", true)) {
            dungeon(c);
            c.hx().stub(null, "pc");
            newRun(c);
            c.hx().chat("§7[VIP] HxEvil§f: " + PRINCE);
            assertNoCommand(c, 10, "pc");
            c.hx().chat(PRINCE);
            awaitCommand(c, "pc hxprince down", 40);
            c.hx().chat(HxBatCases.BAT_LINE);
            awaitCommand(c, "pc hxbat down", 40);
            mimicDies(c);
            awaitCommand(c, "pc hxmimic down", 40);
            // Once a run each: the same lines again and a second baby zombie say nothing more.
            c.hx().chat("§e" + PRINCE);
            c.hx().chat("§e" + HxBatCases.BAT_LINE);
            c.ctx().waitTicks(20);
            sent(c, "pc hx", 3, "one run");

            // A mate said it first: his own Prince and Mimic lines would be the second; the bat is one per player.
            newRun(c);
            c.hx().chat("§9Party §8> §b[MVP§c+§b] HxMateA§f: Prince Killed!");
            c.hx().chat("§9Party §8> §b[MVP§c+§b] HxMateA§f: Mimic Killed!");
            c.hx().chat("§9Party §8> §b[MVP§c+§b] HxMateA§f: Bat Killed!");
            c.waitUntil("the mates' lines are read", mc -> (Boolean) Mod.staticCall(SCF, "isPrinceKilled")
                    && (Boolean) Mod.staticField(SCF, "mimicKilled")
                    && ((Number) Mod.staticCall(SCF, "batBonus")).intValue() == 1, 60);
            c.hx().chat("§a" + PRINCE);
            c.hx().chat("§a" + HxBatCases.BAT_LINE);
            c.waitUntil("the second bat line", mc -> commandsStarting(c, "pc hxbat down").size() == 2, 40);
            mimicDies(c);
            sent(c, "pc hxprince", 1, "after a mate's Prince line");
            sent(c, "pc hxmimic", 1, "after a mate's Mimic line");

            // Each switch off.
            newRun(c);
            run(c, () -> {
                Mod.set(SC, "setPrinceAlertEnabled", false);
                Mod.set(SC, "setBatAlertEnabled", false);
                Mod.set(SC, "setMimicAlertEnabled", false);
            });
            c.hx().chat("§b" + PRINCE);
            c.hx().chat("§b" + HxBatCases.BAT_LINE);
            mimicDies(c);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(SCF, "isPrinceKilled") && (Boolean) Mod.staticCall(SCF, "isBatKilled")),
                    "the kills were not counted with the alerts off");
            sent(c, "pc hx", 4, "with the alerts off");
            c.note("server saw " + commandsStarting(c, "pc"));
        } finally {
            c.server().command("kill @e[tag=hxmimic]");
            newRun(c);
            hub(c);
        }
    }

    // ---- Run Stats: the party line ----------------------------------------------------------------------------------

    private static final String RS = "runstats.RunStatsConfig";

    /** A run with one death that ends: HxMateA dies, then Hypixel's EXTRA STATS line. */
    private static void endRun(Session c) {
        run(c, () -> {
            Mod.staticCall("runstats.RunStatsTracker", "resetRun");
            Mod.setField("runstats.RunStatsFeature", "summarisedThisRun", false);
            Mod.setField("runstats.RunStatsFeature", "pendingTicks", -1);
        });
        c.ctx().waitTicks(8); // past ChatObserver's 250 ms de-dupe of a repeated line
        send(c, "chat.death-teammate");
        c.waitUntil("the death is counted", mc -> ((java.util.Map<?, ?>) Mod.field("runstats.RunStatsTracker", "DEATHS"))
                .containsKey("hxmatea"), 60);
        send(c, "chat.extra-stats");
        c.waitUntil("the run is summed up", mc -> (Boolean) Mod.staticField("runstats.RunStatsFeature", "summarisedThisRun"), 60);
    }

    private static void runStatsParty(Session c) {
        try (Settings set = new Settings(c).with(RS, "Enabled", true).with(RS, "AnnounceToParty", true).with(RS, "ShowDeaths", true)
                .with(RS, "AutoShowExtraStats", false).with(RS, "FetchSecrets", false).with(RS, "DelaySeconds", 0)) {
            dungeon(c);
            c.hx().stub(null, "pc", "showextrastats");
            clearChat(c);
            endRun(c);
            String line = awaitCommand(c, "pc Run stats (est):", 100);
            awaitChat(c, "Run summary");
            for (String who : new String[]{"HxMateA", "HxMateB", self(c)}) {
                c.check(line.contains(" " + who + " "), "no " + who + " in /" + line);
            }
            String mateA = line.substring(line.indexOf("HxMateA")).split(" \\| ")[0];
            c.check(mateA.endsWith(" 1d"), "HxMateA's death is not in his part: \"" + mateA + "\"");
            c.check(line.indexOf(" 1d") == line.lastIndexOf(" 1d"), "a death on somebody who did not die: /" + line);
            send(c, "chat.extra-stats");
            c.ctx().waitTicks(20);
            sent(c, "pc", 1, "one run");
            // Deaths off, then the whole line off.
            run(c, () -> Mod.set(RS, "setShowDeaths", false));
            endRun(c);
            c.waitUntil("the second run's line", mc -> commandsStarting(c, "pc Run stats").size() == 2, 100);
            c.check(!commandsStarting(c, "pc").get(1).contains(" 1d"), "deaths sent with Show Deaths off: " + commandsStarting(c, "pc").get(1));
            run(c, () -> Mod.set(RS, "setAnnounceToParty", false));
            clearChat(c);
            endRun(c);
            awaitChat(c, "Run summary");
            c.ctx().waitTicks(20);
            sent(c, "pc", 2, "with Announce To Party off");
            c.note("server saw /" + line);
        } finally {
            run(c, () -> Mod.setField("runstats.RunStatsFeature", "pendingTicks", -1));
            hub(c);
        }
    }

    // ---- Auction House: /ah and the key -----------------------------------------------------------------------------

    private static final String AH = "auction.AuctionConfig";

    private static boolean browserOpen(net.minecraft.client.Minecraft mc) {
        return McCompat.screen(mc) != null && McCompat.screen(mc).getClass().getSimpleName().equals("AuctionHouseScreen");
    }

    private static void close(Session c) {
        run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), null));
        c.ctx().waitTicks(2);
    }

    /** A command the way the client sends one (the mod's own /ah is a client command of that dispatcher). */
    private static void command(Session c, String line) {
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(line));
    }

    private static void ahOverride(Session c) {
        boolean ahWas = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(AH), "isAhEnabledRaw"));
        try (Settings set = new Settings(c).with(AH, "OverrideAhCommand", true).with(AH, "OpenAhKeyCode", K3)) {
            hub(c);
            c.hx().stub(null, "ah");
            run(c, () -> Mod.set(AH, "setAhEnabled", true));
            close(c);
            command(c, "ah");
            c.waitUntil("/ah opens the mod's Auction House", HxCover2Sends1223Cases::browserOpen, 60);
            c.ctx().waitTicks(10);
            sent(c, "ah", 0, "Override on");
            close(c);
            command(c, "ah hyperion");
            c.check(awaitCommand(c, "ah", 40).equals("ah hyperion"), "/ah hyperion reached the server as " + c.commands());
            c.ctx().waitTicks(5);
            c.check(!c.onClient(HxCover2Sends1223Cases::browserOpen), "/ah hyperion opened the mod's browser");
            press(c, K3);
            c.waitUntil("the key opens the mod's Auction House", HxCover2Sends1223Cases::browserOpen, 40);
            close(c);
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ChatScreen("", false)));
            c.ctx().waitTicks(2);
            press(c, K3);
            c.check(!c.onClient(HxCover2Sends1223Cases::browserOpen), "the key opened the browser over an open chat");
            close(c);
            // Override off: Hypixel's own menu again; the key still works.
            run(c, () -> Mod.set(AH, "setOverrideAhCommand", false));
            command(c, "ah");
            c.waitUntil("/ah at the server with Override off", mc -> c.commands().contains("ah"), 40);
            c.ctx().waitTicks(10);
            c.check(!c.onClient(HxCover2Sends1223Cases::browserOpen), "/ah opened the browser with Override off");
            // The whole feature off: neither.
            run(c, () -> {
                Mod.set(AH, "setOverrideAhCommand", true);
                Mod.set(AH, "setAhEnabled", false);
            });
            c.ctx().waitTicks(5);
            command(c, "ah");
            c.waitUntil("/ah at the server with the feature off", mc -> commandsStarting(c, "ah").size() == 3, 40);
            press(c, K3);
            c.check(!c.onClient(HxCover2Sends1223Cases::browserOpen), "the browser opened with the feature off");
            c.note("server saw " + c.commands());
        } finally {
            run(c, () -> Mod.set(AH, "setAhEnabled", ahWas));
            close(c);
        }
    }

    // ---- Custom Scoreboard: Clickable Lines -------------------------------------------------------------------------

    private static final String SB = "scoreboard.CustomScoreboardConfig";
    private static final String SBF = "scoreboard.CustomScoreboardFeature";

    private static void moveTo(Session c, double x, double y) {
        double[] a = c.onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", McCompat.screen(mc))).floatValue();
            var w = mc.getWindow();
            return new double[]{x * f * w.getScreenWidth() / w.getGuiScaledWidth(), y * f * w.getScreenHeight() / w.getGuiScaledHeight()};
        });
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ctx().waitTicks(2);
    }

    private static double num(Object layout, String part) {
        return ((Number) Mod.call(layout, part)).doubleValue();
    }

    private static void scoreboardLines(Session c) {
        try (HxScoreboardCases.Saved saved = new HxScoreboardCases.Saved(c)) {
            HxScoreboardCases.skyblock(c);
            c.hx().stub(null, "boostercookiemenu");
            HxScoreboardCases.enable(c);
            run(c, () -> {
                Object cfg = Mod.cfg(SB);
                Mod.call(cfg, "setLineOrder", List.of(Mod.enumValue("scoreboard.ScoreboardEntry", "COOKIE")));
                Mod.call(cfg, "setHideEmptyLines", false);
                Mod.call(cfg, "setLineActions", true);
            });
            HxScoreboardCases.waitDrawn(c, "chat closed");
            run(c, () -> McCompat.setScreen(net.minecraft.client.Minecraft.getInstance(), new ChatScreen("", false)));
            c.ctx().waitTicks(8);
            Object layout = c.onClient(mc -> Mod.staticField(SBF, "lastLayout"));
            c.check(layout != null, "no board layout with chat open");
            List<?> lines = c.onClient(mc -> (List<?>) Mod.call(layout, "lines"));
            int row = -1;
            for (int i = 0; i < lines.size(); i++) {
                if ("boostercookiemenu".equals(Mod.call(lines.get(i), "command"))) {
                    row = i;
                    break;
                }
            }
            c.check(row >= 0, "no Cookie Buff line with its command on the board: " + c.onClient(mc -> Mod.staticCall(SBF, "currentTexts")));
            double scale = num(layout, "scale");
            double x = num(layout, "x") + scale * (num(layout, "contentX") + num(layout, "contentW") / 2);
            double y = num(layout, "y") + scale * (num(layout, "contentY") + row * num(layout, "lineStep") + num(layout, "lineHeight") / 2);
            moveTo(c, x, y);
            c.ctx().getInput().pressMouse(McKeys.mouse(1));
            c.ctx().waitTicks(5);
            sent(c, "boostercookiemenu", 0, "a right click on the line");
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            awaitCommand(c, "boostercookiemenu", 40);
            c.ctx().waitTicks(5);
            sent(c, "boostercookiemenu", 1, "one left click");
            c.check(c.onClient(mc -> McCompat.screen(mc) instanceof ChatScreen), "the click closed the chat");
            moveTo(c, 40, 40);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            c.ctx().waitTicks(5);
            sent(c, "boostercookiemenu", 1, "a click beside the board");
            run(c, () -> Mod.set(SB, "setLineActions", false));
            moveTo(c, x, y);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            c.ctx().waitTicks(10);
            sent(c, "boostercookiemenu", 1, "Clickable Lines off");
            c.note("row " + row + " of " + lines.size() + " clicked at " + (int) x + "," + (int) y + " -> /boostercookiemenu once");
        } finally {
            hub(c);
        }
    }

    // ---- Watcher Helper: the party line -----------------------------------------------------------------------------

    private static final String WH = "splittimers.WatcherHelper";
    private static final String WH_CFG = "splittimers.WatcherHelperConfig";
    private static final int MATE_ID = 772_900;

    /** One blood room by its chat lines: the door, the speaking line {@code speakMs} later, the end line. */
    private static void watcher(Session c, long speakMs) {
        long t0 = 1_000_000L;
        run(c, () -> {
            Mod.staticCall(WH, "onLine", "Starting in 1 second.", t0 - 1000L);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Ah, we meet again. As I foresaw...", t0);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: Let's see how you can handle this.", t0 + speakMs);
            Mod.staticCall(WH, "onLine", "[BOSS] The Watcher: You have proven yourself. You may pass.", t0 + speakMs + 30_000L);
        });
        c.ctx().waitTicks(8);
    }

    private static void watcherParty(Session c) {
        try (Settings set = new Settings(c).with(WH_CFG, "Enabled", true).with(WH_CFG, "SendToParty", true)
                .with(WH_CFG, "BreakdownChat", false).with(WH_CFG, "SpeedTitle", false)) {
            dungeon(c);
            c.hx().stub(null, "pc");
            // Alone in the world: nobody to tell.
            watcher(c, 11_708L);
            sent(c, "pc", 0, "with nobody else in the world");
            mate(c, MATE_ID, "HxMateA");
            c.waitUntil("a mate in the world", mc -> !((List<?>) Mod.staticCall("leapmenu.PartyTracker", "playersHere")).isEmpty(), 20);
            Object[][] rooms = {{11_708L, "11.71s (Vroom)"}, {14_960L, "14.96s (Watcher)"}, {15_944L, "15.94s (Yawn)"}, {18_358L, "18.36s (Zzz)"}};
            for (int i = 0; i < rooms.length; i++) {
                watcher(c, (Long) rooms[i][0]);
                List<String> got = commandsStarting(c, "pc");
                c.check(got.size() == i + 1 && got.get(i).equals("pc Watcher spoke in " + rooms[i][1]),
                        "room " + (i + 1) + " sent " + got + ", want pc Watcher spoke in " + rooms[i][1] + " once");
            }
            run(c, () -> Mod.set(WH_CFG, "setSendToParty", false));
            watcher(c, 12_000L);
            sent(c, "pc", 4, "with Send To Party off");
            c.note("server saw " + commandsStarting(c, "pc"));
        } finally {
            unmate(c, MATE_ID);
            hub(c);
        }
    }

    // ---- Auto Livid: Armor Swap -------------------------------------------------------------------------------------

    private static final String M5 = "boss.AutoM5Feature";

    private static int m5(Session c, String count) {
        return c.onClient(mc -> ((Number) Mod.staticCall(M5, count)).intValue());
    }

    /** The fight's welcome line with Livid's invulnerability over, and the run's phases up to the fight. */
    private static void livid(Session c, String welcome) {
        int runs = m5(c, "runs");
        run(c, () -> Mod.setField(HxAlerts1025Cases.LIVID, "invulnTicks", 0));
        c.ctx().waitTicks(4);
        c.hx().chat(welcome);
        c.waitUntil("Auto Livid started", mc -> ((Number) Mod.staticCall(M5, "runs")).intValue() > runs, 40);
        c.waitUntil("Auto Livid is at the fight", mc -> List.of("FIGHT", "DONE").contains((String) Mod.staticCall(M5, "phaseName")), 300);
        c.ctx().waitTicks(10);
    }

    private static void m5Loadout(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Livid is cheat-only");
            return;
        }
        String cfg = HxAlerts1025Cases.LIVID_CFG;
        int id = HxAlerts1025Cases.LIVID_ID_BASE;
        try (Settings set = new Settings(c).with(cfg, "Enabled", true).with(cfg, "AutoM5", true)
                .with(cfg, "M5Mid", false).with(cfg, "M5ArmorSwap", true).with(cfg, "M5Loadout", 5).with(cfg, "M5Buff", false)
                .with(cfg, "M5Aim", false).with(cfg, "M5Kill", false).with(cfg, "M5Spray", false)
                .with(cfg, "M5Mode", Mod.enumValue(cfg + "$M5Mode", "FULL_AUTO"))) {
            c.server().command("forceload add -4 28 17 52");
            c.server().command("fill -3 63 28 16 78 52 minecraft:air");
            c.server().command("fill 1 69 32 12 69 48 minecraft:stone");
            c.server().command("setblock 5 108 43 minecraft:red_wool");
            built(c);
            c.server().command("tp @a 5.5 70 42.5 0 0");
            dungeon(c);
            sidebar(c, "template", "dungeon", "floor", "M5");
            c.waitUntil("in M5", mc -> "M5".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.waitUntil("standing in the arena, the red wool in sight", mc -> mc.player.onGround() && mc.level != null
                    && mc.level.getBlockState(new BlockPos(5, 108, 43)).getBlock().getDescriptionId().endsWith("red_wool"), 200);
            c.ctx().waitTicks(10);
            run(c, () -> {
                var mc = net.minecraft.client.Minecraft.getInstance();
                RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Hockey Livid"));
                p.setId(id);
                p.setPos(8.5, 70, 38.5);
                mc.level.addEntity(p);
            });
            c.hx().call("menu.onCommand", "name", "loadouts", "menu", Fixtures.byId("menus.loadout").payload().getAsJsonObject().deepCopy());
            int asked = m5(c, "loadouts");
            livid(c, "[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.");
            c.check(m5(c, "loadouts") == asked + 1, "Auto Livid asked for " + (m5(c, "loadouts") - asked) + " loadouts");
            sent(c, "loadouts", 1, "Armor Swap on");
            List<JsonObject> clicks = c.events("container.click");
            c.check(clicks.size() == 1 && clicks.get(0).get("slot").getAsInt() == 24 && clicks.get(0).get("button").getAsInt() == 0,
                    "want one left click on loadout 5 (slot 24), the server saw " + clicks);
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("loadoutkeybinds.LoadoutSwapper", "lastSwapped")),
                    "the loadout swap did not finish");
            c.check(c.onClient(mc -> McCompat.screen(mc) == null), "the loadout menu was left open");
            // Off: straight to the fight. A run only starts from idle, so the first one ends here.
            run(c, () -> {
                Mod.set(cfg, "setM5ArmorSwap", false);
                Mod.set(cfg, "setAutoM5", false);
            });
            c.waitUntil("the first run to end", mc -> "IDLE".equals(Mod.staticCall(M5, "phaseName")), 40);
            run(c, () -> Mod.set(cfg, "setAutoM5", true));
            livid(c, "§r[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.");
            sent(c, "loadouts", 1, "Armor Swap off");
            c.check(c.events("container.click").size() == 1, "a menu click with Armor Swap off: " + c.events("container.click"));
            c.note("/loadouts once, click " + clicks.get(0) + "; off: none");
        } finally {
            c.hx().call("menu.onCommand", Hx.args("name", "loadouts", "menu", JsonNull.INSTANCE));
            unmate(c, id);
            c.server().command("setblock 5 108 43 minecraft:air");
            c.server().command("tp @a -419.5 151 -419.5");
            c.server().command("forceload remove -4 28 17 52");
            run(c, () -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
            dungeon(c);
        }
    }

    // ---- Thorn: overkill to the party -------------------------------------------------------------------------------

    private static final String TH = "thorn.ThornConfig";
    private static final String BEAR = "thorn.SpiritBearTracker";

    private static BlockPos[] ring(Session c) {
        return c.onClient(mc -> (BlockPos[]) Mod.staticField(BEAR, "F4_RING"));
    }

    /** Every ring block to {@code block} on the server, then on the client. */
    private static void ring(Session c, BlockPos[] ring, Block block, String name) {
        for (BlockPos p : ring) {
            c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + name);
        }
        c.waitUntil("the whole ring as " + name, mc -> {
            for (BlockPos p : ring) {
                if (!mc.level.getBlockState(p).is(block)) {
                    return false;
                }
            }
            return true;
        }, 200);
    }

    /** One bear cycle: the ring fills, {@code extra} more animals die, the ring's last block goes out. */
    static void bearCycle(Session c, BlockPos[] ring, int extra) {
        ring(c, ring, Blocks.COAL_BLOCK, "coal_block");
        c.ctx().waitTicks(5);
        ring(c, ring, Blocks.SEA_LANTERN, "sea_lantern");
        c.ctx().waitTicks(45); // the lit blocks no longer wait for the deaths that lit them
        for (int i = 0; i < extra; i++) {
            c.server().command("summon chicken " + (3.5 + i) + " 76 8.5 {NoAI:1b,Silent:1b,Tags:[\"hxbear\"]}");
        }
        c.waitUntil(extra + " spirit animals in sight", mc -> {
            int n = 0;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof Chicken k && k.isAlive()) {
                    n++;
                }
            }
            return n == extra;
        }, 100);
        c.server().command("kill @e[tag=hxbear]");
        c.waitUntil("the overkill to read " + extra, mc -> ((Number) Mod.staticField(BEAR, "overkill")).intValue() == extra, 60);
        c.server().command("setblock 7 77 34 minecraft:coal_block");
        c.waitUntil("the bear cycle to end", mc -> ((Number) Mod.staticField(BEAR, "lastOverkill")).intValue() == extra
                && ((Number) Mod.staticField(BEAR, "overkill")).intValue() == 0, 60);
        c.ctx().waitTicks(10);
    }

    /** The F4 boss room around the ring's middle, him on a floor in it, in the fight. */
    static BlockPos[] thornStage(Session c) {
        c.server().command("forceload add -32 -32 47 47");
        c.server().command("fill 0 75 0 11 80 11 minecraft:air");
        c.server().command("fill 0 75 0 11 75 11 minecraft:stone");
        built(c);
        c.server().command("tp @a 5.5 76 3.5 0 0");
        dungeon(c);
        sidebar(c, "template", "dungeon", "floor", "F4");
        c.waitUntil("in F4", mc -> "F4".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        c.waitUntil("standing in the arena", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 76) < 0.01, 200);
        c.hx().chat("[BOSS] Thorn: Welcome Adventurers! I am Thorn, the Spirit! And host of the Vegan Trials!");
        c.waitUntil("in the Thorn fight", mc -> (Boolean) Mod.staticCall("thorn.ThornFeature", "inThornBoss"), 100);
        return ring(c);
    }

    static void thornEnd(Session c, BlockPos[] ring) {
        c.server().command("kill @e[tag=hxbear]");
        c.server().command("kill @e[type=item]");
        if (ring != null) {
            for (BlockPos p : ring) {
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:air");
            }
        }
        c.server().command("tp @a -419.5 151 -419.5");
        c.server().command("forceload remove -32 -32 47 47");
        hub(c);
    }

    private static void thornOverkill(Session c) {
        BlockPos[] ring = null;
        try (Settings set = new Settings(c).custom(() -> {
            Mod.set(TH, "setOverkillChat", true);
            Mod.set(TH, "setOverkillToParty", true);
        }, () -> {
            Mod.set(TH, "setOverkillChat", false);
            Mod.set(TH, "setOverkillToParty", false);
        })) {
            c.hx().stub(null, "pc");
            ring = thornStage(c);
            clearChat(c);
            bearCycle(c, ring, 3);
            c.check(awaitCommand(c, "pc", 40).equals("pc Spirit Bear #1 overkill: 3"), "the party line reads " + commandsStarting(c, "pc"));
            awaitChat(c, "Spirit Bear #1 overkill: 3");
            sent(c, "pc", 1, "one bear");
            run(c, () -> Mod.set(TH, "setOverkillToParty", false));
            bearCycle(c, ring, 1);
            awaitChat(c, "Spirit Bear #2 overkill: 1");
            sent(c, "pc", 1, "with Overkill To Party off");
            c.note("25 ring blocks lit, 3 more animals died -> /pc Spirit Bear #1 overkill: 3; party switch off -> own chat only");
        } finally {
            thornEnd(c, ring);
        }
    }
}
