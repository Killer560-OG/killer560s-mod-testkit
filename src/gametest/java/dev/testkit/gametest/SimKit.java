package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.coop.CoopSync;
import dev.testkit.gametest.hx.Session;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Helpers that were copied into many test classes; each class takes the ones it uses by static import. */
final class SimKit {

    private SimKit() {
    }

    static Object call(ClientGameTestContext ctx, Object target, String method) {
        return ctx.computeOnClient(mc -> ModUnderTest.call(target, method, new Class<?>[]{}, new Object[]{}));
    }

    /** Every etherwarp trip inside a room costs Auto Clear {@code ticks} (0: its own prices), and what its run learned is gone. */
    static void pinTripPrice(ClientGameTestContext ctx, int ticks) {
        ctx.runOnClient(mc -> {
            if (dev.testkit.gametest.mod.Mod.has("livemap.autoclear.TripPrice")) {
                dev.testkit.gametest.mod.Mod.staticCall("livemap.autoclear.TripPrice", "newRun");
                dev.testkit.gametest.mod.Mod.staticCall("livemap.autoclear.TripPrice", "testTicks", ticks);
                return;
            }
            for (String f : new String[]{"tripMean", "tripMeanAt"}) {   // a jar before ac-tripcost-1223
                java.util.Arrays.fill((double[]) dev.testkit.gametest.mod.Mod.field("autoclear.AutoClearFeature", f), ticks);
            }
            for (String f : new String[]{"tripSeen", "tripSeenAt"}) {
                java.util.Arrays.fill((int[]) dev.testkit.gametest.mod.Mod.field("autoclear.AutoClearFeature", f), ticks > 0 ? 1 : 0);
            }
        });
    }

    static boolean chatSeen(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains("[CHAT]") && l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    static boolean cheat() {
        try {
            return Class.forName("com.killer560.hub.BuildVariant").getField("CHEAT_FEATURES_ENABLED").getBoolean(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no BuildVariant in the mod under test", e);
        }
    }

    static void cmd(ClientGameTestContext ctx, String line) {
        ctx.runOnClient(mc -> {
            net.minecraft.client.gui.screens.ChatScreen screen = new net.minecraft.client.gui.screens.ChatScreen("", false);
            McCompat.setScreen(mc, screen);
            screen.handleChatInput(line, true);
            if (McCompat.screen(mc) == screen) {
                McCompat.setScreen(mc, null);
            }
        });
        ctx.waitTicks(2);
    }

    static int copyDir(String from, String into, String suffix) {
        try {
            Path source = Path.of(from);
            if (!Files.isDirectory(source)) {
                return 0;
            }
            Path target = ModUnderTest.modConfig(into);
            Files.createDirectories(target);
            int n = 0;
            try (var s = Files.list(source)) {
                for (Path f : s.toList()) {
                    if (Files.isRegularFile(f) && f.toString().endsWith(suffix)) {
                        Files.copy(f, target.resolve(f.getFileName()),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        n++;
                    }
                }
            }
            return n;
        } catch (Exception e) {
            return 0;
        }
    }

    static void creativeFlying(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    sp.setGameMode(GameType.CREATIVE);
                    sp.getAbilities().mayfly = true;
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                }
            });
        });
        ctx.waitFor(mc -> mc.player.getAbilities().flying, 200);
    }

    static float[] direction(LocalPlayer p, Vec3 to, double eyeHeight) {
        double dx = to.x - p.getX();
        double dy = to.y - (p.getY() + eyeHeight);
        double dz = to.z - p.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[]{yaw, pitch};
    }

    static Class<?> enumClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("no class " + name, e);
        }
    }

    static void expect(List<String> f, List<String> facts, String what, Object got, Object want) {
        boolean ok = String.valueOf(want).equals(String.valueOf(got));
        facts.add(what + ": " + got + (ok ? "" : " (want " + want + ")"));
        if (!ok) {
            f.add(what + ": " + got + ", want " + want);
        }
    }

    static Object inv(Object target, String method, Object... args) {
        try {
            for (Method m : target.getClass().getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterCount() == args.length) {
                    m.setAccessible(true);
                    return m.invoke(target, args);
                }
            }
            throw new AssertionError("no method " + method + "/" + args.length + " on " + target.getClass().getName());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not call " + method, e);
        }
    }

    static boolean logHas(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    static boolean logSeen(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    static List<String> logSince(long mark, String needle) {
        List<String> out = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            if (l.contains(needle)) {
                out.add(l);
            }
        }
        return out;
    }

    static boolean paceUntil(ClientGameTestContext ctx, java.util.function.BooleanSupplier p, int ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (p.getAsBoolean()) {
                return true;
            }
            CoopSync.pace(ctx, 50);
        }
        return p.getAsBoolean();
    }

    static int princeBlocks(ClientGameTestContext ctx) {
        return tombBlocks(ctx, "PRINCE");
    }

    /** Blocks of every tomb of {@code type} (PRINCE or CRYPT) the mod's own CryptScanner reads within 40 blocks of him. */
    static int tombBlocks(ClientGameTestContext ctx, String type) {
        return ctx.computeOnClient(mc -> {
            int x = mc.player.getBlockX();
            int z = mc.player.getBlockZ();
            List<?> found = (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int[].class},
                    new Object[]{mc.level, new int[]{x - 40, z - 40, x + 40, z + 40}});
            int n = 0;
            for (Object f : found) {
                if (type.equals(String.valueOf(ModUnderTest.call(f, "type", new Class<?>[]{}, new Object[]{})))) {
                    n += ((List<?>) ModUnderTest.call(f, "blocks", new Class<?>[]{}, new Object[]{})).size();
                }
            }
            return n;
        });
    }

    static boolean solid(ServerLevel level, BlockPos p) {
        return !level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    static void speed(Session c, double v) {
        c.server().command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.2f", v));
        c.server().sync(20);
    }

    static int starred(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature",
                "starredMobs", new Class<?>[]{Minecraft.class}, new Object[]{mc})).size());
    }

    static String strip(String s) {
        String t = net.minecraft.ChatFormatting.stripFormatting(s);
        return t == null ? s : t;
    }

    static boolean waitFor(ClientGameTestContext ctx, int ticks, Supplier<Boolean> cond) {
        for (int i = 0; i < ticks; i++) {
            if (cond.get()) {
                return true;
            }
            ctx.waitTicks(1);
        }
        return cond.get();
    }
}
