package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 62-argrim-1230-manaswap[-same-*] (mod manahold-slot-1230): the tick a feature changes the slot in hand without using
 * it, ahead of the second's mana read, still ends with the server holding the Hyperion. Every second the Aspect and a
 * Dungeonbreaker are swapped at the tick's start and the server reads the hand at that tick's end. {@code act}: his own
 * input, or another feature's packets, behind the hold's slot packet in that same tick, where the slot in hand must be
 * back ahead of it.
 */
final class GrimManaSwap1230Cases {

    private static final int AOTV = 2, HYPE = 4, BREAKER = 6, LOW = 7526, HIGH = 9494, PULSES = 10;
    private static boolean hooked;
    private static volatile Runnable start, end;

    private GrimManaSwap1230Cases() {
    }

    static void register(Session s) {
        s.test("62-argrim-1230-manaswap", c -> run(c, null));
        for (String act : new String[] {"use", "attack", "dig", "swap", "openclick", "tp", "second"}) {
            s.test("62-argrim-1230-manaswap-same-" + act, c -> run(c, act));
        }
    }

    private static void run(Session c, String act) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.server().command("gamemode survival @p");
        c.server().command("clear @p");
        c.server().command("item replace entity @p hotbar." + AOTV
                + " with minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},unbreakable={}]");
        c.server().command("item replace entity @p hotbar." + HYPE
                + " with minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        c.server().command("item replace entity @p hotbar." + BREAKER
                + " with minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={}]");
        c.server().command("item replace entity @p hotbar.7 with minecraft:stick");
        GrimAutoRoutesTests.tpRel(ctx, 12.5, 15.5, -90f, 90f);
        if ("attack".equals(act)) {
            c.server().command("execute at @p run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,Tags:[\"idlehit\"]}");
        }
        ctx.waitTicks(10);
        Object wasRunning = ctx.computeOnClient(mc -> Mod.field("autoclear.ClearHooks", "secretRunning"));
        int[] server = {AOTV};
        int[] model = {0, LOW, 1000};            // tick, maximum at the read, mana
        int[] reads = {0, 0, 0};                 // swap ticks, read with the Hyperion, uses with another slot at the server
        List<String> wire = new ArrayList<>();   // one entry a wire tick
        StringBuilder now = new StringBuilder();
        boolean[] swapped = {false};
        List<String> swapTicks = new ArrayList<>();
        boolean[] secondHeld = {false};
        Consumer<Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
        try {
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(AOTV);
                Mod.setField("autoclear.ClearHooks", "secretRunning", (java.util.function.BooleanSupplier) () -> true);
                if (!hooked) {
                    hooked = true;
                    ClientTickEvents.START_CLIENT_TICK.register(m -> {
                        Runnable r = start;
                        if (r != null) r.run();
                    });
                    ClientTickEvents.END_CLIENT_TICK.register(m -> {
                        Runnable r = end;
                        if (r != null) r.run();
                    });
                }
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    String name = p.type().id().getPath();
                    if (p instanceof ServerboundSetCarriedItemPacket s) {
                        server[0] = s.getSlot();
                        now.append("slot").append(s.getSlot()).append(' ');
                    } else if (name.equals("client_tick_end")) {
                        wire.add(now.toString());
                        if (swapped[0]) swapTicks.add(now.toString());
                        swapped[0] = false;
                        now.setLength(0);
                    } else {
                        if (name.equals("use_item") && server[0] != Minecraft.getInstance().player.getInventory().getSelectedSlot()) reads[2]++;
                        now.append(name).append(' ');
                    }
                };
            });
            ctx.waitTicks(3);
            Minecraft client = ctx.computeOnClient(mc -> mc);
            start = () -> {
                if (client.player == null || model[0] % 20 != 12 || model[0] < 20) return;
                int to = client.player.getInventory().getSelectedSlot() == AOTV ? BREAKER : AOTV;
                ModUnderTest.staticCall("com.killer560.hub.util.HotbarSelect", "select",
                        new Class<?>[]{Minecraft.class, net.minecraft.client.player.LocalPlayer.class, int.class},
                        new Object[]{client, client.player, to});
                swapped[0] = true;
                reads[0]++;
                if (act != null && !act.equals("tp")) {
                    // Head of handleKeybinds: behind gameMode.tick, so the hold's slot packet of this tick is already out.
                    dev.testkit.harness.KeybindHook.at = mc -> {
                        dev.testkit.harness.KeybindHook.at = null;
                        GrimAutoRoutesTests.idleAct(mc, act, secondHeld);
                    };
                }
            };
            end = () -> {
                if (client.player == null) return;
                dev.testkit.gametest.hx.HxManaBar.lore(client);
                int at = model[0]++ % 20;
                if (at == 12) {   // the server sizes the next pulse by what it holds now
                    model[1] = server[0] == HYPE ? HIGH : LOW;
                    if (model[0] > 20 && server[0] == HYPE) reads[1]++;
                }
                if (at == 0) {
                    if (model[0] > 1) model[2] += (int) Math.round(model[1] * 0.022);
                    ModUnderTest.staticCall("com.killer560.hub.playerstats.PlayerStatsFeature", "onActionBar",
                            new Class<?>[]{net.minecraft.network.chat.Component.class}, new Object[]{
                                    net.minecraft.network.chat.Component.literal(String.format(java.util.Locale.ROOT,
                                            "\u00a7c900/900\u2764     \u00a7b%,d/%,d\u270e Mana", model[2],
                                            server[0] == HYPE ? HIGH : LOW))});
                }
            };
            for (int i = 0; i < (PULSES + 1) * 20; i++) {
                ctx.waitTick();
                if ("tp".equals(act) && model[0] % 20 == 11) {
                    c.server().command("execute as @p at @s run tp @s ~ ~ ~");
                }
            }
            start = null;
            end = null;
            ctx.waitTicks(3);
            int told = 0, acted = 0;
            String want = act == null ? null : switch (act) {
                case "use", "second" -> "use_item ";
                case "attack" -> "attack ";
                case "dig" -> "player_action ";
                case "openclick" -> "container_click ";
                case "tp" -> "accept_teleportation ";
                default -> null;
            };
            for (String tick : swapTicks) {
                int sword = tick.indexOf("slot" + HYPE + " ");
                if (sword > 0) told++;
                if (want != null && sword >= 0 && tick.contains(want)) acted++;
            }
            c.note("swap ticks " + swapTicks.size() + ", sword told in " + told + ", read with the Hyperion " + reads[1]
                    + ", with his action " + acted + ", uses with another slot " + reads[2]
                    + ", first: " + (swapTicks.isEmpty() ? "" : swapTicks.get(0)));
            c.check(swapTicks.size() >= PULSES - 1, "only " + swapTicks.size() + " swaps went: nothing tested");
            c.check(told >= swapTicks.size() - 1, "the sword was told in only " + told + " of " + swapTicks.size() + " swap ticks");
            c.check(reads[2] == 0, reads[2] + " use(s) went without the slot in hand at the server");
            if (act == null) {
                c.check(reads[1] >= swapTicks.size() - 1,
                        "the server read the Hyperion for only " + reads[1] + " of " + swapTicks.size() + " pulses");
            } else if (act.equals("tp")) {
                c.check(acted >= 1, "no teleport accept shared a swap tick");
            } else if (want != null) {
                c.check(acted >= swapTicks.size() - 2, "his action shared only " + acted + " of " + swapTicks.size() + " swap ticks");
            }
            List<String> flags = c.scenario().flags();
            c.check(flags.isEmpty(), "GrimAC: " + flags);
        } finally {
            start = null;
            end = null;
            ctx.runOnClient(mc -> {
                dev.testkit.harness.KeybindHook.at = null;
                dev.testkit.harness.PacketTrace.tap = prev;
                Mod.setField("autoclear.ClearHooks", "secretRunning", wasRunning);
                Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
            });
            c.server().command("kill @e[tag=idlehit]");
            c.server().command("clear @p");
            ctx.waitTicks(5);
            GrimAutoRoutesTests.giveHotbar(ctx, c.hx(), c);
        }
    }
}
