package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * {@code 1229-sim-impact-gap}: the sim takes a Wither Impact only from 2 server ticks after the last accepted one, as
 * Hypixel does (alpha: 16 of 16 refused at 1). The casts are made on the sim's own server ticks: a refused one kills
 * nothing, plays no blast and says nothing, the next one 2 ticks after the ACCEPTED one is taken, and the dash still goes.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimImpactGapTests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-impact-gap";
    private static final String ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final int Y = 230;

    private static volatile Consumer<MinecraftServer> script;
    private static boolean hooked;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        if (!hooked) {
            hooked = true;
            ServerTickEvents.END_SERVER_TICK.register(s -> {
                Consumer<MinecraftServer> now = script;
                if (now != null) {
                    now.accept(s);
                }
            });
        }
        ctx.waitTicks(20);
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildFlatTest", new Class<?>[]{Minecraft.class}, new Object[]{mc})));
        ctx.waitFor(mc -> mc.level != null, 2000);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(40);
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        List<String> fails = new ArrayList<>();
        try {
            command(ctx, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", (int) home.x - 15, Y,
                    (int) home.z - 15, (int) home.x + 15, Y, (int) home.z + 30));
            command(ctx, "gamemode survival @p");
            command(ctx, String.format(Locale.ROOT, "tp @p %.2f %d %.2f 0 90", home.x, Y + 1, home.z));
            onServer(ctx, sp -> sp.setItemInHand(InteractionHand.MAIN_HAND, (ItemStack) ModUnderTest.staticCall(ITEMS,
                    "build", new Class<?>[]{String.class}, new Object[]{"HYPERION"})));
            ctx.waitTicks(20);
            blasts(ctx, fails);
            dashes(ctx, fails);
        } finally {
            script = null;
            leave(ctx);
        }
        if (fails.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", fails));
            throw new AssertionError(NAME + ": " + String.join("; ", fails));
        }
    }

    /** Straight down: casts at ticks 0, 1, 2, 3, 6 with a zombie standing by; taken: 0, 2, 6. */
    private static void blasts(ClientGameTestContext ctx, List<String> fails) {
        int[] sounds = {0};
        SoundEventListener ear = new SoundEventListener() {
            @Override
            public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
                if (sound.getIdentifier().getPath().equals("entity.generic.explode")) {
                    sounds[0]++;
                }
            }
        };
        ctx.runOnClient(mc -> mc.getSoundManager().addListener(ear));
        long mark = LogTap.mark();
        List<String> seen = run(ctx, new int[]{0, 1, 2, 3, 6}, (sp, at) -> {
            sp.setXRot(90f);
            // A zombie for every cast that finds none left.
            if (mobs(sp).isEmpty()) {
                MinecraftServer s = sp.level().getServer();
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), String.format(Locale.ROOT,
                        "summon minecraft:zombie %.2f %.2f %.2f {NoAI:1b,PersistenceRequired:1b}",
                        sp.getX() + 2, sp.getY(), sp.getZ()));
            }
            int had = mobs(sp).size();
            cast(sp);
            return "tick " + at + ": " + had + "->" + mobs(sp).size();
        });
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> mc.getSoundManager().removeListener(ear));
        long said = LogTap.since(mark).stream().filter(l -> l.contains("There are blocks in the way!")).count();
        System.out.println("[" + NAME + "] mobs " + seen + ", blast sounds " + sounds[0] + ", 'blocks' lines " + said);
        List<String> want = List.of("tick 0: 1->0", "tick 1: 1->1", "tick 2: 1->0", "tick 3: 1->1", "tick 6: 1->0");
        if (!seen.equals(want)) {
            fails.add("mobs before->after each cast " + seen + ", want " + want);
        }
        if (sounds[0] != 3) {
            fails.add(sounds[0] + " blast sounds, want 3 (one per accepted cast)");
        }
        if (said != 3) {
            fails.add(said + " 'blocks in the way' lines, want 3");
        }
    }

    /** Level: a refused cast still dashes (unmeasured on Hypixel, so left as it was). */
    private static void dashes(ClientGameTestContext ctx, List<String> fails) {
        List<String> seen = run(ctx, new int[]{0, 1}, (sp, at) -> {
            sp.setYRot(0f);
            sp.setXRot(0f);
            double z = sp.getZ();
            cast(sp);
            return String.valueOf(Math.round(sp.getZ() - z));
        });
        System.out.println("[" + NAME + "] dashed " + seen);
        if (!seen.equals(List.of("10", "10"))) {
            fails.add("two casts a tick apart dashed " + seen + " blocks, want 10 and 10");
        }
    }

    private interface Step {
        String at(ServerPlayer sp, int offset);
    }

    /** Runs {@code step} on the server at the end of each of these ticks, counted from the first. */
    private static List<String> run(ClientGameTestContext ctx, int[] offsets, Step step) {
        List<String> out = java.util.Collections.synchronizedList(new ArrayList<>());
        int[] first = {-1};
        script = s -> {
            if (first[0] < 0) {
                first[0] = s.getTickCount();
            }
            int at = s.getTickCount() - first[0];
            for (int o : offsets) {
                if (o == at) {
                    out.add(step.at(s.getPlayerList().getPlayers().get(0), at));
                }
            }
        };
        for (int i = 0; i < 100 && out.size() < offsets.length; i++) {
            ctx.waitTick();
        }
        script = null;
        ctx.waitTicks(10);
        return new ArrayList<>(out);
    }

    private static List<LivingEntity> mobs(ServerPlayer sp) {
        return sp.level().getEntitiesOfClass(LivingEntity.class, AABB.ofSize(sp.position(), 12, 8, 12),
                e -> e.isAlive() && e != sp && !(e instanceof ArmorStand));
    }

    private static void cast(ServerPlayer sp) {
        sp.gameMode.useItem(sp, sp.level(), sp.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    private static void onServer(ClientGameTestContext ctx, Consumer<ServerPlayer> body) {
        boolean[] done = {false};
        ctx.runOnClient(mc -> {
            MinecraftServer s = mc.getSingleplayerServer();
            s.execute(() -> {
                try {
                    body.accept(s.getPlayerList().getPlayers().get(0));
                } finally {
                    done[0] = true;
                }
            });
        });
        for (int i = 0; i < 100 && !done[0]; i++) {
            ctx.waitTick();
        }
        if (!done[0]) {
            throw new AssertionError("the sim server never ran the step");
        }
    }

    private static void command(ClientGameTestContext ctx, String cmd) {
        onServer(ctx, sp -> {
            MinecraftServer s = sp.level().getServer();
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), cmd);
        });
    }

    private static void leave(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2000);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
    }
}
