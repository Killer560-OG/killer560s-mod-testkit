package dev.testkit.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code 1129-grim-acdefend} (mod ac-defend-1129): Auto Clear's melee on a mob hitting him while an auto puzzle waits,
 * against a real GrimAC (the same-tick rule, killer560 2026-11-05). A no-AI husk (no sunburn) stands 2 blocks behind him, the server
 * hurts him "by" it, and the case stands in for a waiting puzzle under Dungeon Autopilot ({@code AutoPuzzleActivity.note}
 * every tick, {@code DefendMelee.setStandInForTest}). Each round arms the melee at the end of a tick, so its turn + hit
 * comes at the START of the next one, and puts one of his own inputs in that same tick: none, his right click (use_item),
 * his attack key, his hotbar key, an inventory click, a server teleport, and a second hit of the melee right after its
 * cooldown. The "after" rounds put his key in the tick right behind the hit, the one that gives the body back.
 * <p>
 * Asserted on the wire (WireCapture, ticks cut at each END_CLIENT_TICK): the idle and teleport rounds' hit is an
 * attack interact in the armed tick; in the use / attack / hotbar rounds his packet went in the armed tick and no attack
 * interact did (the hit waits a tick: PacketOrderJ / PacketOrderE), and the hit came 1-3 ticks later; the inventory click
 * round's hit shares the armed tick with his container click; in the "after" rounds his packet is in the very next tick; every hit carried a
 * swing; and GrimAC said nothing (the scenario's own check, default or experimental config by the checkout).
 */
public class GrimDefend1129Tests implements FabricClientGameTest {

    private static final String NAME = "1129-grim-acdefend";
    private static final String DEFEND = "com.killer560.hub.autoclear.DefendMelee";
    private static final String ACTIVITY = "com.killer560.hub.autopuzzles.AutoPuzzleActivity";
    private static final String DUNGEON_LABEL = "localhost.p3sim.net:25565";
    private static final int Y = 151;
    private static final int BX = -640;
    private static final int BZ = -380;

    private record Round(String what, String his) {
    }

    private static final List<Round> ROUNDS = List.of(
            new Round("idle hit", null),
            new Round("his right click in the hit tick", "use"),
            new Round("his attack in the hit tick", "attack"),
            new Round("his hotbar key in the hit tick", "swap"),
            new Round("his inventory click in the hit tick", "click"),
            new Round("his right click in the tick after the hit", "use-after"),
            new Round("his attack in the tick after the hit", "attack-after"),
            new Round("his hotbar key in the tick after the hit", "swap-after"),
            new Round("a server teleport in the hit tick", "tp"),
            new Round("a second hit right after the cooldown", "again"));

    private static volatile boolean hooked;
    private static volatile boolean noting;
    /** Set by the case: at this END tick the melee is armed and his input goes down. */
    private static volatile String armHis;
    private static volatile boolean armNow;
    private static volatile int armedTick = -1;
    /** An "after" round: his key, pressed at the END of the tick in which the melee's hit count passes {@code hitsBefore}. */
    private static volatile String hisAfter;
    private static volatile int hitsBefore;
    private static volatile int afterTick = -1;
    private static int endTicks;
    /** nanoTime of every END_CLIENT_TICK: tick k's packets lie between END k-1 and END k. */
    private static final List<Long> ENDS = new ArrayList<>();

    private static void onEnd(Minecraft mc) {
        synchronized (ENDS) {
            ENDS.add(System.nanoTime());
            endTicks = ENDS.size();
        }
        if (mc.player == null) {
            return;
        }
        if (noting) {
            ModUnderTest.staticCall(ACTIVITY, "note", new Class<?>[]{String.class}, new Object[]{"Tic Tac Toe"});
        }
        if (armNow) {
            armNow = false;
            String his = armHis;
            standIn(true);
            if (his != null && his.endsWith("-after")) {
                hitsBefore = puzzleHits();
                hisAfter = his.substring(0, his.indexOf('-'));
            } else if (his != null) {
                press(mc, his);
            }
            armedTick = endTicks + 1; // the next tick
        } else if (hisAfter != null && puzzleHits() > hitsBefore) {
            press(mc, hisAfter);
            hisAfter = null;
            afterTick = endTicks + 1;
        }
    }

    private static int puzzleHits() {
        return (Integer) ModUnderTest.staticCall(DEFEND, "puzzleHits");
    }

    private static void press(Minecraft mc, String his) {
        switch (his) {
            case "use" -> KeyMapping.click((InputConstants.Key) dev.testkit.gametest.mod.Mod.field(mc.options.keyUse, "key"));
            case "attack" -> KeyMapping.click((InputConstants.Key) dev.testkit.gametest.mod.Mod.field(mc.options.keyAttack, "key"));
            case "swap" -> KeyMapping.click((InputConstants.Key) dev.testkit.gametest.mod.Mod.field(mc.options.keyHotbarSlots[1], "key"));
            case "click" -> {
                // his inventory opened, a click on its empty last slot, and closed again between two ticks
                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                var menu = mc.player.containerMenu;
                mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                        net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                dev.testkit.compat.McCompat.setScreen(mc, null);
            }
            default -> {
            }
        }
    }

    /** What his key puts on the wire, as {@link #packetsOf} names it. */
    private static boolean hisPacket(List<String> ps, String his) {
        return switch (his) {
            case "use" -> has(ps, "useitem");
            case "swap" -> has(ps, "setcarrieditem");
            case "click" -> has(ps, "containerclick");
            default -> has(ps, "punch") || has(ps, "swing");
        };
    }

    private static void standIn(boolean on) {
        ModUnderTest.staticCall(DEFEND, "setStandInForTest", new Class<?>[]{boolean.class}, new Object[]{on});
    }

    /** The client tick (1-based count of END ticks seen) a packet encoded at {@code nanos} belongs to. */
    private static int tickOf(long nanos) {
        synchronized (ENDS) {
            for (int i = 0; i < ENDS.size(); i++) {
                if (nanos <= ENDS.get(i)) {
                    return i + 1;
                }
            }
            return ENDS.size() + 1;
        }
    }

    /** The play packets of client tick {@code k}, as short names. */
    private static List<String> packetsOf(int k) {
        List<String> out = new ArrayList<>();
        for (var x : dev.testkit.harness.WireCapture.snapshot()) {
            if ("play".equalsIgnoreCase(x.phase()) && tickOf(x.nanos()) == k) {
                out.add((x.type() + " " + x.className()).toLowerCase(Locale.ROOT).replace("_", ""));
            }
        }
        return out;
    }

    private static boolean has(List<String> ps, String want) {
        return ps.stream().anyMatch(s -> s.contains(want));
    }

    private static int hitsOf(List<String> ps) {
        // 26.3: ServerboundAttackPacket (its swing is ServerboundPunchPacket); 26.2: the interact and the swing
        return (int) ps.stream().filter(s -> s.contains("attackpacket") || s.contains("interactpacket")).count();
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear's melee is cheat build only
            System.out.println("[" + NAME + "] SKIP - cheat build only");
            return;
        }
        Scenario.labelServerAs(DUNGEON_LABEL);
        Scenario.run(ctx, NAME,
                (server, scenario) -> TestMap.on(server)
                        .platform(BX, Y - 1, BZ, 8)
                        .walls(4)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("stick", 2)
                        .skyblockSidebar("F7")
                        .command("effect give @p minecraft:regeneration infinite 4 true")
                        .command("effect give @p minecraft:resistance infinite 2 true")
                        // behind him: he faces +z (yaw 0), the zombie stands at -z
                        .command(String.format(Locale.ROOT, "summon minecraft:husk %.1f %d %.1f {NoAI:1b,Silent:1b,"
                                + "PersistenceRequired:1b,Health:1000f,attributes:[{id:\"minecraft:max_health\","
                                + "base:1000}],Tags:[\"acdef\"]}", BX + 0.5, Y, BZ - 1.5))
                        .spawn(BX + 0.5, BZ + 0.5, 0f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.waitTicks(30);
                    boolean hasDefend = ctx.computeOnClient(mc -> {
                        try {
                            ModUnderTest.staticCall(DEFEND, "puzzleHits");
                            return true;
                        } catch (RuntimeException | Error e) {
                            return false;
                        }
                    });
                    if (!hasDefend) {
                        throw new AssertionError("no melee: this jar has no DefendMelee");
                    }
                    if (!hooked) {
                        hooked = true;
                        ClientTickEvents.END_CLIENT_TICK.register(GrimDefend1129Tests::onEnd);
                    }
                    ctx.runOnClient(mc -> {
                        mc.player.getInventory().setSelectedSlot(0);
                        standIn(false);
                    });
                    boolean mob = ctx.computeOnClient(mc -> {
                        for (var e : mc.level.entitiesForRendering()) {
                            if (e.getType().getDescriptionId().equals("entity.minecraft.husk") && e.isAlive()
                                    && e.distanceTo(mc.player) < 4.0) {
                                return true;
                            }
                        }
                        return false;
                    });
                    if (!mob) {
                        throw new AssertionError("setup: no husk within 4 blocks of him on the client");
                    }
                    noting = true;
                    ctx.waitTicks(5);
                    dev.testkit.harness.PacketWatch.start();
                    dev.testkit.harness.WireCapture.start();
                    List<String> bad = new ArrayList<>();
                    List<String> steps = new ArrayList<>();
                    int lastHitTick = -1000;
                    for (int i = 0; i < ROUNDS.size(); i++) {
                        Round r = ROUNDS.get(i);
                        // turn him back off the husk, let the cooldown pass (not before the second run), then have it hurt him
                        {
                            ctx.runOnClient(mc -> {
                                standIn(false);
                                mc.player.getInventory().setSelectedSlot(0);
                            });
                            server.command("execute as @p at @s run tp @s ~ ~ ~ 0 0");
                        }
                        if (!"again".equals(r.his())) {
                            ctx.waitTicks(20); // past the melee cooldown (20 ticks at Hypixel attack speed 0)
                        }
                        server.command("damage @p 1 minecraft:mob_attack by @e[type=minecraft:husk,tag=acdef,limit=1]");
                        ctx.waitFor(mc -> mc.player.hurtTime > 0, 60);
                        // its knockback moves him (the melee waits while he moves): back on the spot, standing still
                        server.command(String.format(Locale.ROOT, "tp @p %.1f %d %.1f 0 0", BX + 0.5, Y, BZ + 0.5));
                        ctx.waitTicks(3);
                        ctx.waitFor(mc -> mc.player.onGround() && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4,
                                40);
                        int hits0 = ctx.computeOnClient(mc -> puzzleHits());
                        hisAfter = null;
                        afterTick = -1;
                        armHis = "again".equals(r.his()) ? null : r.his();
                        armedTick = -1;
                        armNow = true;
                        if ("tp".equals(r.his())) {
                            server.command("execute as @p at @s run tp @s ~ ~ ~");
                        }
                        ctx.waitFor(mc -> armedTick > 0, 40);
                        // before the second run of the melee only 2 ticks: it is armed inside its own cooldown
                        boolean nextAgain = i + 1 < ROUNDS.size() && "again".equals(ROUNDS.get(i + 1).his());
                        ctx.waitTicks(nextAgain ? 2 : "again".equals(r.his()) ? 26 : 8);
                        int armed = armedTick;
                        int hits = ctx.computeOnClient(mc -> puzzleHits()) - hits0;
                        int hitTick = -1;
                        for (int k = armed; k <= armed + 26; k++) {
                            if (hitsOf(packetsOf(k)) > 0) {
                                hitTick = k;
                                break;
                            }
                        }
                        List<String> inArmed = packetsOf(armed);
                        String line = String.format(Locale.ROOT, "round %d (%s): melee hits %d, armed tick %d, hit on the "
                                        + "wire in tick %d (+%d), armed tick packets %s", i + 1, r.what(), hits, armed,
                                hitTick, hitTick - armed, inArmed.stream().map(s -> s.replaceAll(".*[.$]", "")).toList());
                        steps.add(line);
                        if (hits < 1) {
                            bad.add(line + ": " + hits + " melee hits, at least 1 expected");
                        }
                        String his = r.his();
                        if ("click".equals(his) || his != null && his.endsWith("-after")) {
                            String key = his.replace("-after", "");
                            // vanilla sends a hotbar key's slot change at the start of the next tick
                            int k = "click".equals(his) ? armed : afterTick;
                            line += ", his " + key + " in tick " + k + " " + packetsOf(k).stream().map(s -> s.replaceAll(".*[.$]", "")).toList();
                            if (hitTick != armed) {
                                bad.add(line + ": the hit did not go in the armed tick");
                            }
                            if (!"click".equals(his) && afterTick != hitTick + 1) {
                                bad.add(line + ": his key did not go in right behind the hit (the round did not test)");
                            }
                            if (!hisPacket(packetsOf(k), key) && !("swap".equals(key) && hisPacket(packetsOf(k + 1), key))) {
                                bad.add(line + ": his " + key + " never reached the wire (the round did not test)");
                            }
                        } else if (his == null || "tp".equals(his)) {
                            if (hitTick != armed && !("tp".equals(his) && hitTick == armed + 1)) {
                                bad.add(line + ": the hit did not go in the armed tick" + ("tp".equals(his) ? " or the next" : ""));
                            }
                        } else if ("again".equals(his)) {
                            int interval = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                                    "com.killer560.hub.util.AttackCooldown", "intervalTicks",
                                    new Class<?>[]{Minecraft.class}, new Object[]{mc}));
                            if (hitTick < 0 || hitTick - lastHitTick < interval) {
                                bad.add(line + ": the second hit came " + (hitTick - lastHitTick)
                                        + " tick(s) after the last, cooldown " + interval);
                            }
                        } else {
                            String want = switch (his) {
                                case "use" -> "useitem";
                                case "swap" -> "setcarrieditem";
                                default -> "punch";
                            };
                            boolean swapBeforeHit = false;
                            if ("swap".equals(his) && hitTick > 0) {
                                for (String x : packetsOf(hitTick)) {
                                    if (x.contains("attackpacket") || x.contains("interactpacket")) {
                                        break;
                                    }
                                    swapBeforeHit |= x.contains("setcarrieditem");
                                }
                            }
                            if (!has(inArmed, want) && !("punch".equals(want) && has(inArmed, "swing")) && !swapBeforeHit) {
                                bad.add(line + ": his " + want + " was not in the armed tick (the round did not test)");
                            }
                            if (hitsOf(inArmed) > 0) {
                                bad.add(line + ": the melee hit went in the tick of his " + his);
                            }
                            if (hitTick < armed + 1 || hitTick > armed + 3) {
                                bad.add(line + ": the hit did not come 1-3 ticks after his " + his);
                            }
                        }
                        if (hitTick > 0) {
                            List<String> ps = packetsOf(hitTick);
                            if (!has(ps, "swing") && !has(ps, "punch")) {
                                bad.add(line + ": no swing in the hit tick");
                            }
                            lastHitTick = hitTick;
                        }
                    }
                    noting = false;
                    ctx.runOnClient(mc -> standIn(false));
                    ctx.waitTicks(10);
                    dev.testkit.harness.PacketWatch.stop();
                    dev.testkit.harness.WireCapture.stop();
                    for (String s : steps) {
                        scenario.log(s);
                    }
                    scenario.log(String.format(Locale.ROOT, "RESULT %d round(s), %d problem(s), GrimAC %d line(s)",
                            ROUNDS.size(), bad.size(), scenario.flags().size()));
                    if (!bad.isEmpty()) {
                        throw new AssertionError(String.join("; ", bad));
                    }
                });
    }
}
