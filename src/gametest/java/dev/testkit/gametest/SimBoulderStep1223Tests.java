package dev.testkit.gametest;

import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Auto Boulder with the Autostep Talisman (killer560 2026-12-23: "the step up talisman stepping up by the chest"). The sim's
 * talisman sets step height 1.0, so the log under the bars lifted him out of Secret Aura's reach and the auto gave up. Every
 * case plays with his 40 ms round trip and prints one BOULDERSTEP line of ticks. {@code -PsolveRepeat=N} takes another speed,
 * rotation and aura cooldown each run.
 */
public final class SimBoulderStep1223Tests {

    private static final String LOADOUT = "com.killer560.hub.roomsim.SimLoadout";
    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final int PING_MS = 40;
    private static final int[] SPEEDS = {600, 315, 100, 500, 200, 400, 585, 330, 550, 300, 450, 250};
    /** Secret Aura's reach on a chest. */
    private static final double REACH = 4.48;

    private SimBoulderStep1223Tests() {
    }

    private static void wear(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(LOADOUT, "setAutostep", new Class<?>[]{boolean.class}, new Object[]{on});
            Latency.install(PING_MS);
        });
        float want = on ? 1.0f : 0.6f;
        ctx.waitFor(mc -> Math.abs(mc.player.maxUpStep() - want) < 1e-3, 100);
        ctx.waitTicks(5);
    }

    /** Every case leaves the saved loadout and cooldown as the next one expects them. */
    private abstract static class StepBase extends SimPuzzleSpeedTests.BoulderSpeedBase {
        boolean ran;

        StepBase(String slug) {
            super(slug);
        }

        @Override
        int simSpeed() {
            return SPEEDS[(runNo - 1) % SPEEDS.length];
        }

        @Override
        public void runTest(ClientGameTestContext ctx) {
            try {
                super.runTest(ctx);
            } finally {
                if (ran) {
                    ctx.runOnClient(mc -> {
                        ModUnderTest.staticCall(LOADOUT, "setAutostep", new Class<?>[]{boolean.class}, new Object[]{false});
                        ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraCooldownMs", 150);
                    });
                }
            }
        }
    }

    /** The run to the bars and back out with Secret Aura on, sampled every tick. */
    private static class AuraRun extends SimPuzzleSpeedTests.Timed {
        final boolean talisman;
        final boolean onLog;
        final int speed;
        final int cooldownMs;
        BlockPos log;
        BlockPos dir;
        BlockPos chest;
        int startTick = -1;
        int reachTick = -1;
        int chestTick = -1;
        String chestWhy = "";
        String gaveUp;
        String openedHimself;
        double top = -1e9;
        double nearest = 1e9;
        boolean stoodOnLog;
        final StringBuilder keys = new StringBuilder();
        final List<String> trace = new ArrayList<>();

        AuraRun(boolean talisman, boolean onLog, int speed, int cooldownMs) {
            this.talisman = talisman;
            this.onLog = onLog;
            this.speed = speed;
            this.cooldownMs = cooldownMs;
        }

        @Override
        void configure(Object auto, Object cheat) {
            ModUnderTest.set(cheat, "setAuraCooldownMs", cooldownMs);
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            wear(ctx, talisman);
            ctx.runOnClient(mc -> {
                // He stands outside the doorway here, in no room of the live map: the build's one room, by its list.
                int[] room = (int[]) ((List<?>) ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel",
                        "identifiedRoomsWithRotation")).get(0);
                int[] cr = {room[1], room[2], room[3]};
                log = real(15, 69, 27, cr);
                dir = log.subtract(real(15, 69, 26, cr));
                chest = real(15, 66, 29, cr);
            });
            if (onLog) {
                double x = log.getX() + 0.5 - 0.36 * dir.getX();
                double z = log.getZ() + 0.5 - 0.36 * dir.getZ();
                double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> server.getCommands().performPrefixedCommand(
                            server.createCommandSourceStack().withSuppressedOutput(),
                            String.format(Locale.ROOT, "tp @p %.3f %d %.3f %.1f 20", x, log.getY() + 1, z, yaw)));
                });
                ctx.waitFor(mc -> mc.player.onGround() && Math.abs(mc.player.getY() - log.getY() - 1) < 1e-3, 100);
                ctx.waitTicks(10);
            }
        }

        private static BlockPos real(int x, int y, int z, int[] cr) {
            return (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                    new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{x, y, z, cr});
        }

        /** Feet above the roof, room to the log, eye to the chest's box; and the keys. */
        private Object[] sample(Minecraft mc) {
            var p = mc.player;
            double toLog = (log.getX() + 0.5 - p.getX()) * dir.getX() + (log.getZ() + 0.5 - p.getZ()) * dir.getZ() - 0.8;
            String key = mc.options.keyDown.isDown() ? "S" : !mc.options.keyUp.isDown() ? "." : p.isSprinting() ? "W" : "w";
            return new Object[]{p.getY() - log.getY(), toLog, Math.sqrt(new AABB(chest).distanceToSqr(p.getEyePosition())),
                    mc.options.keyShift.isDown() ? key + "^" : key, p.maxUpStep(), p.getYRot(), p.getXRot()};
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            super.tick(ctx, t, solvedAt, container);
            if (startTick < 0 || endTick >= 0 || gaveUp != null) {
                return;
            }
            Object[] s = ctx.computeOnClient(this::sample);
            double up = (Double) s[0];
            double toLog = (Double) s[1];
            double dist = (Double) s[2];
            top = Math.max(top, up);
            stoodOnLog |= up > 0.9;
            nearest = Math.min(nearest, toLog);
            if (reachTick < 0 && dist <= REACH) {
                reachTick = t;
            }
            keys.append(s[3]);
            if (trace.size() < 300) {
                trace.add(String.format(Locale.ROOT, "t=%d up %.3f log %.3f chest %.3f key %s step %.1f look %.1f/%.1f", t, up, toLog,
                        dist, s[3], (Float) s[4], (Float) s[5], (Float) s[6]));
            }
        }

        @Override
        void line(int t, String l) {
            int at = l.indexOf("Boulder:");
            if (at < 0 || !l.contains("[AutoPuzzles]")) {
                return;
            }
            if (startTick < 0 && l.contains("Boulder: started")) {
                startTick = t;
            }
            if (chestTick < 0 && l.contains("Boulder: chest ") && l.contains(" taken ")) {
                chestTick = t;
                chestWhy = l.substring(at);
            }
            if (l.contains("opening it by looking at it")) {
                openedHimself = l.substring(at);
            }
            if (gaveUp == null && l.contains("stopped for this room")) {
                gaveUp = l.substring(at);
            }
            if (endTick < 0 && l.contains("Boulder: finished")) {
                endTick = t;
            }
        }

        @Override
        boolean endsWhenSatisfied() {
            return true; // judged here: the older watch wants forward held all the way into the bars
        }

        @Override
        boolean satisfied() {
            return gaveUp != null || super.satisfied();
        }

        @Override
        String summary() {
            return String.format(Locale.ROOT, "speed %d, talisman %s, aura cooldown %d ms, %d ms ping: start->in reach %d, "
                            + "->chest %d, ->finished %d ticks; highest %.2f over the roof, nearest the log %.3f; keys %s", speed,
                    talisman ? "on" : "off", cooldownMs, PING_MS, reachTick - startTick, chestTick - startTick,
                    endTick - startTick, top, nearest, keys);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            if (startTick < 0) {
                bad.add("Auto Boulder never started - nothing was tested");
            }
            if (gaveUp != null) {
                bad.add("it gave the room up: " + gaveUp);
            }
            if (chestTick < 0) {
                bad.add("the chest was never taken");
            } else if (openedHimself != null || !chestWhy.contains("Secret Aura took the chest")) {
                bad.add("Secret Aura did not take the chest: " + (openedHimself != null ? openedHimself : chestWhy));
            }
            if (endTick < 0) {
                bad.add("it never finished");
            }
            if (onLog && !stoodOnLog) {
                bad.add("he never stood on the log - the recovery was not tested");
            }
            if (!onLog && top > 0.01) {
                bad.add(String.format(Locale.ROOT, "he was lifted %.2f over the roof", top));
            }
            System.out.println("[" + name + "] BOULDERSTEP " + summary());
            if (bad.isEmpty()) {
                return null;
            }
            for (String s : trace) {
                System.out.println("[" + name + "] BOULDERSTEP " + s);
            }
            return String.join("; ", bad) + " (" + summary() + ")";
        }
    }

    /** The talisman on: the chest is taken from in front of the log, his feet never off the roof. */
    public static class StepUp extends StepBase {
        public StepUp() {
            this("boulder-stepup-1223");
        }

        StepUp(String slug) {
            super(slug);
        }

        @Override
        boolean secretAura() {
            return true;
        }

        @Override
        SolveExtra extra() {
            ran = true;
            return new AuraRun(talisman(), onLog(), simSpeed(), runNo % 2 == 1 ? 50 : 150);
        }

        boolean talisman() {
            return true;
        }

        boolean onLog() {
            return false;
        }
    }

    /** The same at his own speed (315), the run a lane plays beside the 600 one. */
    public static final class StepUpHisSpeed extends StepUp {
        public StepUpHisSpeed() {
            super("boulder-stepup315-1223");
        }

        @Override
        int simSpeed() {
            return SPEEDS[runNo % SPEEDS.length];
        }
    }

    /** No talisman: the same line of ticks, to hold against an older jar's. */
    public static final class StepOff extends StepUp {
        public StepOff() {
            super("boulder-stepoff-1223");
        }

        @Override
        boolean talisman() {
            return false;
        }
    }

    /** Already lifted onto the log, against the bars, as he was: down again, and the chest is still taken. */
    public static final class Lifted extends StepUp {
        public Lifted() {
            super("boulder-lifted-1223");
        }

        @Override
        int simSpeed() {
            return SPEEDS[runNo % SPEEDS.length];
        }

        @Override
        boolean onLog() {
            return true;
        }
    }

    /** Secret Aura off with the talisman on: the stairs, the buttons, the chest and the way out, with no step-up out of a
     *  standstill (GrimAC flags one on the first moving tick). A second dozen of repeats goes without the talisman, to hold
     *  the pushes, falls off the stair and corrections against. */
    public static class Buttons extends StepBase {
        public Buttons() {
            this("boulder-stepup-buttons-1223");
        }

        Buttons(String slug) {
            super(slug);
        }

        boolean talisman() {
            return runNo <= SPEEDS.length;
        }

        /** The board to play, as the sim's 42-cell key; null plays the random one it laid. */
        String board() {
            return null;
        }

        /** Where he starts from, once the solver has read the board: the doorway. @return a note for the summary. */
        String place(ClientGameTestContext ctx) {
            return "";
        }

        @Override
        SolveExtra extra() {
            ran = true;
            int speed = simSpeed();
            SimPuzzleSpeedTests.BoulderTimed inner = new SimPuzzleSpeedTests.BoulderTimed();
            return new SolveExtra() {
                double[] last;
                double lastMoved = 1;
                int climbs;
                int falls;
                double airFrom;
                int corrections;
                String placed = "";
                final boolean talisman = talisman();
                final List<String> fromRest = new ArrayList<>();

                @Override
                void begin(String name, long mark) {
                    super.begin(name, mark);
                    inner.begin(name, mark);
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    wear(ctx, talisman);
                    if (board() != null) {
                        lay(ctx, board());
                    }
                    inner.beforeAutoOn(ctx); // makes the solver read the board anew
                    placed = place(ctx);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    long from = inner.seen;
                    inner.tick(ctx, t, solvedAt, container);
                    corrections += (int) LogTap.since(from).stream().filter(l -> l.contains("Boulder: server correction of ")).count();
                    double[] p = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                            mc.player.onGround() ? 1 : 0});
                    if (last != null && inner.startTick >= 0 && inner.endTick < 0) {
                        double moved = Math.hypot(p[0] - last[0], p[2] - last[2]);
                        if (p[1] - last[1] > 0.6 && p[3] == 1 && last[3] == 1) {
                            climbs++;
                            if (lastMoved < 1e-4) {
                                fromRest.add(String.format(Locale.ROOT, "t=%d %.2f,%.2f,%.2f up %.2f", t, p[0], p[1], p[2], p[1] - last[1]));
                            }
                        }
                        lastMoved = moved;
                        if (last[3] == 1 && p[3] == 0) {
                            airFrom = last[1];
                        } else if (last[3] == 0 && p[3] == 1 && airFrom - p[1] > 1.6) {
                            falls++; // a step of the stair is at most 1.5 at speed
                        }
                    }
                    last = p;
                }

                @Override
                boolean satisfied() {
                    return inner.satisfied();
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    System.out.println("[" + name + "] BOULDERSTEP " + summary());
                    List<String> bad = new ArrayList<>();
                    if (!fromRest.isEmpty()) {
                        bad.add("stepped up out of a standstill: " + fromRest);
                    }
                    if (inner.gaveUp != null) {
                        bad.add("it gave the room up: " + inner.gaveUp);
                    }
                    if (inner.startTick < 0 || inner.chestTick < 0 || inner.endTick < 0) {
                        bad.add("it did not start, take the chest and get out");
                    }
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + summary() + ")";
                }

                @Override
                String summary() {
                    return "speed " + speed + ", talisman " + (talisman ? "on" : "off") + placed + ", start->chest "
                            + (inner.chestTick - inner.startTick) + ", ->finished " + (inner.endTick - inner.startTick) + " ticks, "
                            + climbs + " full-block climb(s), " + falls + " fall(s), " + corrections + " server correction(s), "
                            + inner.pushed + " push(es) off the path; " + inner.summary();
                }
            };
        }
    }

    private static void lay(ClientGameTestContext ctx, String board) {
        var laid = ctx.computeOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            return server.submit(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBoulderPuzzle", "generate",
                    new Class<?>[]{ServerLevel.class, String.class}, new Object[]{server.overworld(), board}));
        });
        ctx.waitFor(mc -> laid.isDone(), 100);
        laid.join(); // an error in it fails the case, not the server
        ctx.waitTicks(5);
    }

    /** No talisman, and he starts where the first button's block is in reach but the button, on the block's far face, is past
     *  the crosshair's: the auto has to walk nearer (it turned on such a spot for 60 ticks and gave the room up). */
    public static final class FarButton extends Buttons {
        public FarButton() {
            super("boulder-stepoff-1223-farbutton");
        }

        /** Two open rows in front of the first button. On half of the boards a wall or a box leaves no such spot. */
        @Override
        String board() {
            return "110001110111011010001100111111100011000001";
        }

        @Override
        boolean talisman() {
            return false;
        }

        @Override
        String place(ClientGameTestContext ctx) {
            ctx.waitFor(mc -> !SimBoulderReread1206Tests.clicks().isEmpty(), 400);
            double[] at = ctx.computeOnClient(mc -> farSpot(mc, SimBoulderReread1206Tests.clicks().get(0)));
            if (at == null) {
                throw new AssertionError("no floor spot has the first button's block in reach and the button out of it");
            }
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(),
                        String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f 0 0", at[0], at[1], at[2])));
            });
            ctx.waitFor(mc -> mc.player.onGround() && mc.player.position().distanceTo(new Vec3(at[0], at[1], at[2])) < 0.05, 100);
            ctx.waitTicks(10);
            return String.format(Locale.ROOT, ", from %.2f of the button's block and %.2f of the button", at[3], at[4]);
        }

        /** {x, y, z, eye to the block, eye to the button}: the standing spot with the button farthest off, in plain sight. */
        private static double[] farSpot(Minecraft mc, BlockPos button) {
            Vec3 mid = mc.level.getBlockState(button).getShape(mc.level, button).bounds().getCenter()
                    .add(button.getX(), button.getY(), button.getZ());
            double[] best = null;
            for (double y = button.getY() - 1; y < button.getY() - 0.4; y += 0.5) {
                for (double x = button.getX() - 4; x <= button.getX() + 5; x += 0.25) {
                    for (double z = button.getZ() - 4; z <= button.getZ() + 5; z += 0.25) {
                        AABB body = new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
                        Vec3 eye = new Vec3(x, y + 1.62, z);
                        double block = Math.sqrt(new AABB(button).distanceToSqr(eye));
                        if (block > 3.9 || !mc.level.noCollision(mc.player, body)
                                || mc.level.noCollision(mc.player, body.move(0, -0.05, 0))) {
                            continue;
                        }
                        var hit = mc.level.clip(new ClipContext(eye, mid.add(mid.subtract(eye).normalize().scale(0.3)),
                                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
                        double off = hit.getLocation().distanceTo(eye);
                        if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(button) && off > 4.6
                                && (best == null || off > best[4])) {
                            best = new double[]{x, y, z, block, off};
                        }
                    }
                }
            }
            return best;
        }
    }
}
