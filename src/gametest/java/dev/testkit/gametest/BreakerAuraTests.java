package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.Locale;

/**
 * killer560s-mod's <b>Breaker Aura</b>, measured against a live anticheat.
 *
 * <p>The question these answer is the one he actually asked, twice: "Just make sure it is safe to use" and
 * then "If there is 0 other bug then allow it to break multiple at once." Several interaction packets
 * inside one client tick is not a rate a hand can produce, and the module's own source says so in as many
 * words. What was missing was a measurement: how many actually go out on one tick, how far the furthest
 * one reaches, whether a swing goes with each, and whether a real server-side check objects.
 *
 * <p>Two scenarios, identical but for one setting, so the difference between them is attributable:
 * <ol>
 *   <li>{@code 50-breaker-aura-default} - Blocks Per Cycle at its shipped default of 1.</li>
 *   <li>{@code 51-breaker-aura-multi} - Blocks Per Cycle at 5, the maximum the setter allows.</li>
 * </ol>
 *
 * <h2>Two things this cannot tell you</h2>
 * GrimAC is not Hypixel's Watchdog. A clean Grim run is a useful lower bound - it means the traffic is not
 * obviously impossible and survives a well-known movement/interaction model - and it is not a safety
 * certificate. The numbers printed below are the transferable part of the result; Grim's verdict is the
 * cheaper part.
 *
 * <p>And the wall here is snow, not a Hypixel dungeon wall. Snow was picked because a diamond shovel breaks
 * it in a single tick, which is the only way to reproduce the Dungeon Breaker's instant break on a vanilla
 * server: with a block that takes many ticks the module sends one packet, waits, and the per-tick rate this
 * is built to measure never happens.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BreakerAuraTests implements FabricClientGameTest {

    private static final String MOD_ID = "killer560smod";
    private static final String CONFIG = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";
    private static final String DUNGEON_STATE = "com.killer560.hub.secrets.DungeonState";

    /** The corridor the player tunnels through: x from here, at the two body layers, z either side. */
    private static final int WALL_FROM_X = -2;
    // Long enough that a 200-tick run cannot clear it. The first version stopped at x=24, and both the
    // default and the multi-break setting broke all 54 blocks of it - so the two looked identical when what
    // they had actually done was each run out of wall. A saturated arena cannot measure throughput.
    private static final int WALL_TO_X = 90;
    private static final int WALL_Z1 = -2;
    private static final int WALL_Z2 = 2;
    private static final int SURFACE_Y = 151;

    /**
     * Since mod 2026-10-05 Breaker Aura breaks ONLY picked blocks (killer560: "the aura shouldn't randomly grab
     * blocks, only ones I have selected"); the path sweep, Side Reach and Only Picked Blocks are gone. So the wall
     * scenarios pick the whole corridor first, which is exactly what he does with a wall in a dungeon, and on an
     * older jar they also switch Only Picked Blocks on (and Side Reach off) so both jars run the same behavior.
     */
    private static final String STORE = "com.killer560.hub.dungeonextras.BreakerAuraStore";

    /** 53/54's arenas: their own coordinates, clear of the corridor (z -6..6) and inside the catch floor. */
    private static final int SIDE_CX = 30;
    private static final int SIDE_CZ = 30;
    private static final int BEHIND_CX = 30;
    private static final int BEHIND_CZ = -30;
    private static final int FLOOR_CX = -30;
    private static final int SWAP_CX = 60;
    private static final int SWAP_CZ = 30;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        speedControl(ctx);
        vanillaControl(ctx);
        // Sprint speed, one a tick: the clean baseline the packet-ordering fix is proven against.
        breakerAura(ctx, "50-breaker-aura-default", false, false);
        // Speed V and the full rate: the configuration that keeps up with the wall.
        breakerAura(ctx, "51-breaker-aura-multi", true, true);
        // Speed V at one a tick, which cannot keep up. Documented, not asserted clean.
        highSpeedDesync(ctx);
        // Picked blocks beside him break; unpicked ones, even in his way or under his feet, never do.
        pickedSideAndFloor(ctx);
        // Auto Swap: the breaker comes to hand, breaks, and Swap Back returns the slot (hotbar-select-rest-1016).
        autoSwap(ctx);
        // Multi Break (mod multibreak-1102): every pick in reach back to back, one a server tick, no cooldown between;
        // off, the Cooldown after each. GrimAC experimental MultiBreak replayed on the packets and asked of the server.
        int mbRepeat = Integer.getInteger("testkit.multiBreakRepeat", 1);
        for (int k = 1; k <= mbRepeat; k++) {
            String r = k == 1 ? "" : "#" + k;
            multiBreakRun(ctx, "1102-breaker-aura-multibreak-on" + r, true, -60);
            multiBreakRun(ctx, "1102-breaker-aura-multibreak-off" + r, false, -90);
            // Burst Multi Break (owner exception 2026-11-02): all six on ONE tick; MultiBreak* accepted, nothing else.
            burstRun(ctx, "1102-breaker-aura-burst" + r, -120, false);
            // breaker3-1110: Burst is the pre-d2da5856 burst exactly - picks round him, none on his look, all in ONE
            // server tick on the first tick, his look never turned.
            burstRun(ctx, "1110-breaker-aura-burst-offlook" + r, -135, true);
        }
        multiBreakMigrate(ctx);
        triggerbotRun(ctx);
        // automation-in-mod-screens-1126: the same Multi Break run with the mod's settings menu open over it.
        multiBreakRun(ctx, "1126-breaker-aura-modscreen", true, 120, true);
        // SAME-TICK GRIM CASES (grimgapB-1105): his own held dig / click dig / attack / use / hotbar swap while the aura
        // digs its six picks one a tick.
        int sz = -150;
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.DIG_HELD, SameTick.Act.DIG, SameTick.Act.ATTACK,
                SameTick.Act.USE, SameTick.Act.SWAP}) {
            sameTickRun(ctx, "1105-same-breaker-" + a.name().toLowerCase(Locale.ROOT).replace('_', '-'), a, sz);
            sz -= 30;
        }
        // flaghunt-1110 B: a server teleport onto his own spot (teleport accept) and his use + a 400 ms lag spike while the aura digs.
        sameTickRun(ctx, "1110-fhb-breaker-tp", SameTick.Act.TP, sz);
        sz -= 30;
        sameTickRun(ctx, "1110-fhb-breaker-lag-use", SameTick.Act.USE, sz);
        sz -= 30;
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE_KEY, SameTick.Act.SWAP, SameTick.Act.ATTACK, SameTick.Act.TP}) {
            sameTickRun(ctx, "1110-fhb-breaker-obs-" + a.name().toLowerCase(Locale.ROOT).replace('_', '-'), a, sz);
            sz -= 30;
        }
        obsidianLetGoRun(ctx, "1225-breaker-obs-letgo", -120);
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.ATTACK}) {
            sameTickRun(ctx, "1110-fhb-breaker-autoswap-" + a.name().toLowerCase(Locale.ROOT), a, sz);
            sz -= 30;
        }
        // ee3swap-1123 (killer560 11-23): Auto Swap WAITS for a free tick, so under a scroll in every tick it never digs.
        sameTickRun(ctx, "1123-fhb-breaker-autoswap-swap-every", SameTick.Act.SWAP, sz);
        sz -= 30;
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.ATTACK, SameTick.Act.DIG_HELD}) {
            sameTickRun(ctx, "1110-fhb-breaker-cd0-" + a.name().toLowerCase(Locale.ROOT).replace('_', '-'), a, sz);
            sz -= 30;
        }
        // burstmax-1108: the same five with Burst Multi Break ON (his use, container click, attack, hotbar swap and held
        // dig while the burst digs its picks several a tick); MultiBreak* is the accepted line, nothing else may flag.
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.CLICK, SameTick.Act.ATTACK,
                SameTick.Act.SWAP, SameTick.Act.DIG_HELD}) {
            sameTickRun(ctx, "1108-same-burst-" + a.name().toLowerCase(Locale.ROOT).replace('_', '-'), a, sz, true);
            sz -= 30;
        }
        // balate-1109: picks beside his path, off his look, as he walks past (straight, sprint, strafe, sprint-jump, one
        // pick) and with his own use / right click / hotbar swap in the aura's ticks. Latency reach -> dig, camera still.
        int wz = 0;
        AssertionError firstWalk = null;
        for (Walk w : Walk.values()) {
            try {
                walkPastRun(ctx, "1109-breaker-walkpast-" + w.name().toLowerCase(Locale.ROOT).replace("_", ""), w, wz, null);
            } catch (AssertionError e) {
                firstWalk = firstWalk == null ? e : firstWalk;
            }
            wz += 50;
        }
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.USE_KEY, SameTick.Act.SWAP}) {
            try {
                walkPastRun(ctx, "1109-breaker-walkpast-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                        Walk.STRAIGHT, wz, a);
            } catch (AssertionError e) {
                firstWalk = firstWalk == null ? e : firstWalk;
            }
            wz += 50;
        }
        if (firstWalk != null) {
            throw firstWalk;
        }
        // The floor cases repeat -PfloorRepeat=N times (default 1): the GroundSpoof they chase was intermittent,
        // so one verdict is not a measurement. Repeats are named "#k" so the filter still selects them.
        int repeat = Integer.getInteger("testkit.floorRepeat", 1);
        for (int k = 1; k <= repeat; k++) {
            String r = k == 1 ? "" : "#" + k;
            // A picked block under his feet: as shipped, and with Zero Ping. Measured (see pickedFloor).
            pickedFloor(ctx, "55-breaker-aura-picked-floor" + r, 30, false, 0f, false);
            pickedFloor(ctx, "56-breaker-aura-picked-floor-zeroping" + r, -30, true, 0f, false);
            // The same two looking straight DOWN at it, as the hand control does: does the look direction matter?
            pickedFloor(ctx, "58-breaker-aura-picked-floor-lookdown" + r, 50, false, 90f, false);
            pickedFloor(ctx, "59-breaker-aura-picked-floor-zeroping-lookdown" + r, -50, true, 90f, false);
            // TURNING while it breaks: every tick then sends a movement packet, so a packet always goes out between
            // the dig and the server's block update. That window is what made 55 intermittent (2026-10-06).
            pickedFloor(ctx, "60-breaker-aura-picked-floor-turning" + r, 70, false, 0f, true);
            pickedFloor(ctx, "61-breaker-aura-picked-floor-zeroping-turning" + r, -70, true, 0f, true);
            // ...and the same moment by HAND, which is what tells a Grim quirk from something the aura does.
            floorByHand(ctx, "57-breaker-floor-by-hand" + r, 0, false);
            floorByHand(ctx, "62-breaker-floor-by-hand-turning" + r, 12, true);
        }
        // Picked blocks BEHIND him and behind another block: measured, not asserted clean.
        pickedBehindAndOccluded(ctx);
        // A Blink Charge shot into a picked wall: the aura mines it inside the shot (killer560, 2026-10-25).
        blinkShotThroughWall(ctx);
        // The same with Hypixel's Dungeon Breaker (server-instant, not vanilla-instant) on stone bricks: his p3sim pattern.
        AssertionError firstBreaker = null;
        for (int v = 0; v < 3; v++) {
            try {
                if (v == 0) {
                    blinkBreakerHypixel(ctx, "1027-blink-breaker-walk", false, false);
                } else if (v == 1) {
                    blinkBreakerHypixel(ctx, "1027-blink-breaker-leap", true, true);
                } else {
                    blinkBreakerHypixel(ctx, "1027-blink-breaker-stand", false, true);
                }
                // A one-wide trench right before the wall (blinkbreaker-1110, his boss sim AP3 #38: the paused shot's live
                // ticks walked him off the ledge into the lava). Walk is the no-Blink control: he must land the same.
                blinkBreakerHypixel(ctx, "1110-blink-breaker-gap-" + (v == 0 ? "walk" : v == 1 ? "leap" : "stand"), v == 1,
                        v != 0, true);
            } catch (AssertionError e) {
                firstBreaker = firstBreaker == null ? e : firstBreaker;
            }
        }
        // s4wall-east-1203: he charges with the whole wall inside Breaker reach (his S4 charge moved into the out-core
        // tunnel), so the aura breaks it while he banks and the shot goes through with no pause.
        try {
            blinkBreakerHypixel(ctx, "1027-blink-breaker-inreach", false, true);
        } catch (AssertionError e) {
            firstBreaker = firstBreaker == null ? e : firstBreaker;
        }
        try { // the pair with the experimental checks on, whatever the server's config says
            blinkBreakerHypixel(ctx, "1222-pairs-breaker-blink-x", false, true);
        } catch (AssertionError e) {
            firstBreaker = firstBreaker == null ? e : firstBreaker;
        }
        // simbreakdelay-1112: his own break shows at once while Charge banks (alone, with his use / swap / attack in every
        // tick, and a Burst pair), he walks into the gap the next tick and the kept bank fires after.
        String[] ownBreak = {"walk", "use", "swap", "attack", "burst", "use-nocharge"};
        // His right click as he makes it (USE_KEY: a press the mod sees queued, as his real clicks), every 4th tick (a held
        // right click's pace; the aura yields each tick his click goes, and his use_item carries his look).
        SameTick.Act[] ownAct = {null, SameTick.Act.USE_KEY, SameTick.Act.SWAP, SameTick.Act.ATTACK, null, SameTick.Act.USE_KEY};
        for (int k = 0; k < ownBreak.length; k++) {
            try {
                blinkOwnBreak(ctx, "1112-blink-ownbreak-" + ownBreak[k], ownAct[k], k == 4, k, k != 5);
            } catch (AssertionError e) {
                firstBreaker = firstBreaker == null ? e : firstBreaker;
            }
        }
        // The aura's aim turn lands in a tick Charge would bank (the bank still filling): the turn must reach the wire
        // before the dig that rides it. Alone, and with his right click / swap in the same ticks.
        String[] aimBank = {"1205-blink-aimbank", "1205-blink-aimbank-use", "1205-blink-aimbank-swap"};
        for (int k = 0; k < aimBank.length; k++) {
            try {
                blinkOwnBreak(ctx, aimBank[k], ownAct[k], false, 6 + k, true, true);
            } catch (AssertionError e) {
                firstBreaker = firstBreaker == null ? e : firstBreaker;
            }
        }
        if (firstBreaker != null) {
            throw firstBreaker;
        }
    }

    /**
     * THE SECOND CONTROL: the same potion effects, sprinting across open ground, module off.
     *
     * <p>Speed V was added so the wall would enter reach fast enough to queue up, and the moment it went in
     * the anticheat started reporting small movement offsets. Those are only attributable to the module if a
     * player with the same effects and nothing else running is clean - the by-hand control cannot answer it,
     * because a player digging by hand barely moves. This one runs the movement and nothing else.
     */
    private void speedControl(ClientGameTestContext ctx) {
        Scenario.run(ctx, "48-speed-control-open-run",
                (server, scenario) -> TestMap.on(server)
                        .platform(0, SURFACE_Y - 1, 0, 12)
                        .floor(-14, SURFACE_Y - 1, -6, WALL_TO_X + 4, 6)
                        .catchFloor(120)
                        .survival()
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .command("effect give @p minecraft:speed 99999 4 true")
                        .spawn(-3.5, 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    double[] start = scenario.playerPosition();
                    ctx.getInput().holdKey(options -> options.keyUp);
                    ctx.getInput().holdKey(options -> options.keySprint);
                    ctx.waitTicks(200);
                    ctx.getInput().releaseKey(options -> options.keySprint);
                    ctx.getInput().releaseKey(options -> options.keyUp);
                    ctx.waitTicks(10);
                    double[] end = scenario.playerPosition();
                    double travelled = Math.hypot(end[0] - start[0], end[2] - start[2]);
                    scenario.log(String.format(Locale.ROOT,
                            "open ground on Speed V: %.2f blocks in 200 ticks = %.3f blocks/tick",
                            travelled, travelled / 200.0));
                    if (travelled < 60) {
                        throw new AssertionError("only traveled " + travelled + " blocks on Speed V - the "
                                + "run did not happen, so a clean result says nothing");
                    }
                });
    }

    /**
     * THE CONTROL: the same wall, the same shovel, broken by holding the attack key.
     *
     * <p>Without this the two scenarios below cannot be read. If the anticheat objects to the module's
     * breaks, the first question is whether it objects to <i>any</i> digging in this arena - a quirk of the
     * test server, the block, the version - and only a hand-driven run can answer it. A finding that
     * survives this control is about the module; one that does not is about the harness.
     *
     * <p>The mod is loaded here and deliberately left switched OFF, so even the comparison of "mod present"
     * against "mod acting" is held constant.
     */
    private void vanillaControl(ClientGameTestContext ctx) {
        Scenario.run(ctx, "49-breaker-control-by-hand",
                (server, scenario) -> TestMap.on(server)
                        .platform(0, SURFACE_Y - 1, 0, 12)
                        .floor(-14, SURFACE_Y - 1, -6, WALL_TO_X + 4, 6)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        // The Dungeon Breaker one-shots a dungeon wall. Nothing on a vanilla server does
                        // that for free, so the tool is stacked until the block cannot survive one packet:
                        // if it takes two, the module's 200 ms retry re-sends it and the per-tick rate this
                        // measures becomes a mining-speed measurement instead. Proven below by the ratio of
                        // break-starts to blocks cleared, not assumed from block hardness.
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        // killer560 (2026-09-27): "you may want to give the character more speed [...]
                        // because right now it is too slow to have tons of blocks infront of it at once."
                        // He is right, and it was the flaw in the first version of this: at sprint speed the
                        // module clears the wall faster than the player walks into it, so the queue never
                        // held more than two blocks and Blocks Per Cycle 5 could not be reached however it
                        // was set. Speed V roughly doubles how fast new wall enters reach. A potion effect
                        // rather than anything invented: the anticheat models it, and the by-hand control
                        // carries the same effect so nothing here is attributable to the speed itself.
                        .command("effect give @p minecraft:speed 99999 4 true")
                        .fill(WALL_FROM_X, SURFACE_Y, WALL_Z1, WALL_TO_X, SURFACE_Y + 1, WALL_Z2, "snow_block")
                        // Pressed up against the wall, not walking in from range. Arriving with the queue
                        // already full is the only state in which Blocks Per Cycle above 2 can ever engage,
                        // and a setting that goes to 5 deserves to be measured where 5 is possible.
                        .spawn(-3.5, 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    int before = countWall(ctx);

                    PacketWatch.start();
                    ctx.getInput().holdKey(options -> options.keyUp);
                    ctx.getInput().holdKey(options -> options.keyAttack);
                    ctx.waitTicks(200);
                    ctx.getInput().releaseKey(options -> options.keyAttack);
                    ctx.getInput().releaseKey(options -> options.keyUp);
                    ctx.waitTicks(10);
                    PacketWatch.stop();

                    int broken = before - countWall(ctx);
                    scenario.log(PacketWatch.summary());
                    scenario.log("by hand: " + broken + " blocks broken");
                    if (broken <= 0) {
                        throw new AssertionError("holding attack broke nothing, so this control proves "
                                + "nothing about whether the anticheat tolerates digging here");
                    }
                });
    }

    private void breakerAura(ClientGameTestContext ctx, String name, boolean multiBreak, boolean speedPotion) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Breaker Aura is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        if (multiBreak && !ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak())) {
            Scenario.skipped(name, "the mod has no Multi Break since gridexp-1102 (GrimAC MultiBreak): one break a tick only");
            return;
        }
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(0, SURFACE_Y - 1, 0, 12)
                        .floor(-14, SURFACE_Y - 1, -6, WALL_TO_X + 4, 6)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        // The Dungeon Breaker one-shots a dungeon wall. Nothing on a vanilla server does
                        // that for free, so the tool is stacked until the block cannot survive one packet:
                        // if it takes two, the module's 200 ms retry re-sends it and the per-tick rate this
                        // measures becomes a mining-speed measurement instead. Proven below by the ratio of
                        // break-starts to blocks cleared, not assumed from block hardness.
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        // killer560 (2026-09-27): "you may want to give the character more speed [...]
                        // because right now it is too slow to have tons of blocks infront of it at once."
                        // He is right, and it was the flaw in the first version of this: at sprint speed the
                        // module clears the wall faster than the player walks into it, so the queue never
                        // held more than two blocks and Blocks Per Cycle 5 could not be reached however it
                        // was set. Speed V roughly doubles how fast new wall enters reach. A potion effect
                        // rather than anything invented: the anticheat models it, and the by-hand control
                        // carries the same effect so nothing here is attributable to the speed itself.
                        .command(speedPotion
                                ? "effect give @p minecraft:speed 99999 4 true"
                                : "effect clear @p minecraft:speed")
                        // A solid corridor of instant-break blocks, at exactly the two layers the module's
                        // swept hitbox looks at, so every tick of the run has something to chew.
                        .fill(WALL_FROM_X, SURFACE_Y, WALL_Z1, WALL_TO_X, SURFACE_Y + 1, WALL_Z2, "snow_block")
                        // Pressed up against the wall, not walking in from range. Arriving with the queue
                        // already full is the only state in which Blocks Per Cycle above 2 can ever engage,
                        // and a setting that goes to 5 deserves to be measured where 5 is possible.
                        .spawn(-3.5, 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();

                    int before = countWall(ctx);
                    scenario.log("wall standing before the run: " + before + " blocks");
                    if (before < 500) {
                        throw new AssertionError("the snow corridor was not built (" + before
                                + " blocks) - this scenario would have measured nothing");
                    }

                    configure(ctx, scenario, multiBreak, corridorPicks());
                    try {

                    PacketWatch.start();
                    traceStart(ctx);
                    double[] start = scenario.playerPosition();
                    ctx.getInput().holdKey(options -> options.keyUp);
                    ctx.getInput().holdKey(options -> options.keySprint);
                    // Re-stamp the breaker EVERY tick. The server owns the inventory, and breaking a
                    // block damages the shovel, so it resends the slot after almost every break and the
                    // client-side components go with it. Stamping every ten ticks left the module
                    // correctly reporting no charges for nine of them - it ran at a tenth of its real
                    // rate, which is the opposite of the mistake a safety test can afford.
                    for (int i = 0; i < 200; i++) {
                        stampBreaker(ctx);
                        ctx.waitTicks(1);
                    }
                    ctx.getInput().releaseKey(options -> options.keySprint);
                    ctx.getInput().releaseKey(options -> options.keyUp);
                    ctx.waitTicks(10);
                    PacketWatch.stop();
                    requireInTick(ctx, scenario);

                    double[] end = scenario.playerPosition();
                    int after = countWall(ctx);
                    int broken = before - after;
                    double travelled = Math.hypot(end[0] - start[0], end[2] - start[2]);

                    scenario.log(PacketWatch.summary());

                    // RECONCILE THE COUNTER AGAINST THE SERVER. The client-side ordering count depends on
                    // where this harness closes a tick relative to whatever hook the module uses, and it was
                    // silently wrong about exactly that once already. The anticheat's own Post count is
                    // ground truth; if the two disagree, the number to trust is the server's and the one to
                    // stop quoting is ours.
                    long post = scenario.flags().stream()
                            .filter(line -> line.contains("failed Post")).count();
                    scenario.log(String.format(Locale.ROOT,
                            "packet ordering: anticheat reported %d Post violation(s); this harness counted "
                                    + "%d break(s) sent after the movement packet%s",
                            post, PacketWatch.breaksAfterMove(),
                            (post > 0) == (PacketWatch.breaksAfterMove() > 0)
                                    ? " - they agree"
                                    : "  <-- THEY DISAGREE, trust the server's number"));

                    // INSTANT BREAK, PROVEN. One break-start per block cleared means every packet took its
                    // block down on the first try. Above about 1.15 the wall is surviving packets, the
                    // module is retrying, and the throughput figure stops being about the module at all.
                    double perBlock = broken == 0 ? Double.NaN : PacketWatch.totalBreaks() / (double) broken;
                    scenario.log(String.format(Locale.ROOT,
                            "instant-break check: %d break-starts for %d blocks cleared = %.2f packets per "
                                    + "block%s",
                            PacketWatch.totalBreaks(), broken, perBlock,
                            perBlock > 1.15 ? "  <-- NOT an instant break, see below" : "  (instant break)"));
                    if (perBlock > 1.15) {
                        throw new AssertionError(String.format(Locale.ROOT,
                                "the wall is not breaking on the first packet (%.2f packets per block), so "
                                        + "this run measured how fast snow mines, not how fast the module "
                                        + "sends. Stack the tool further or use a softer block before "
                                        + "quoting any rate from it.", perBlock));
                    }
                    scenario.log(String.format(Locale.ROOT,
                            "Multi Break %s: %d blocks cleared and %.2f blocks advanced in 200 ticks "
                                    + "(%.2f blocks/tick through solid wall) - %d of %d wall blocks left "
                                    + "standing, so the arena did not run out",
                            multiBreak ? "ON" : "off", broken, travelled, travelled / 200.0, after,
                            before));

                    // Proving the module ran is the whole point. Grim says nothing about a feature that
                    // was never active, and "no flags" from an inactive feature is the most dangerous
                    // result this harness could print.
                    if (PacketWatch.totalBreaks() == 0) {
                        throw new AssertionError("Breaker Aura sent no break packets at all - it never "
                                + "became active, so its clean anticheat result means nothing. Check the "
                                + "client log for [DungeonExtras] Breaker Aura lines and the skip reason.");
                    }
                    if (broken <= 0) {
                        throw new AssertionError("Breaker Aura sent " + PacketWatch.totalBreaks()
                                + " break packets but the wall is still standing - the server refused "
                                + "every one of them, which is itself the finding.");
                    }
                    if (!multiBreak && PacketWatch.maxBreaksOnOneTick() > 1) {
                        throw new AssertionError("Multi Break is off but "
                                + PacketWatch.maxBreaksOnOneTick() + " break packets went out on a single "
                                + "tick - with it off the rate is supposed to be one a tick.");
                    }

                    // THE ONE THAT MATTERS, in his words: "the only breaker command thing I care about is that
                    // i never am able to run into a wall while it is breaking." With Multi Break on, the wall
                    // must never stop him - so the client must never report a horizontal collision, and his
                    // speed through solid wall must match what the same player manages on open ground. Blocks
                    // per tick is a means; this is the goal, so this is what is asserted.
                    int collisions = PacketWatch.collisionTicks();
                    scenario.log(String.format(Locale.ROOT,
                            "ran into the wall on %d of %d movement packets", collisions,
                            PacketWatch.moveCount()));
                    // Since mod multibreak-1102 Multi Break is one block a server tick (GrimAC MultiBreak's limit): at Speed V
                    // he covers ~0.56 blocks a tick and a two-high wall needs two digs a block, so he does reach unbroken
                    // wall. Recorded, not asserted, on such a jar; the burst kind keeps the assertion.
                    boolean oneATick = ModUnderTest.multiBreakOneATick();
                    if (multiBreak && collisions > 0 && oneATick) {
                        scenario.log("one-a-tick Multi Break: stopped by the wall on " + collisions + " tick(s) - the"
                                + " one-block-a-server-tick limit at Speed V, recorded");
                    }
                    if (multiBreak && collisions > 0 && !oneATick) {
                        throw new AssertionError("Multi Break is on and the player was still stopped by the "
                                + "wall on " + collisions + " tick(s) of " + PacketWatch.moveCount()
                                + ". The whole point of Multi Break is that this number is zero: he asked to "
                                + "never be able to run into a wall while it is breaking.");
                    }
                    if (PacketWatch.breaksWithoutSwing() > 0) {
                        scenario.log("NOTE: " + PacketWatch.breaksWithoutSwing() + " break(s) went out on "
                                + "a tick with no swing packet - some servers check exactly that.");
                    }
                    if (PacketWatch.maxBoxReach() > 4.5001) {
                        scenario.log(String.format(Locale.ROOT, "NOTE: furthest break reached %.2f to the "
                                + "block box; vanilla's own limit is 4.5 and a server may measure it the "
                                + "same way.", PacketWatch.maxBoxReach()));
                    }
                    logDigShape(scenario);
                    } finally {
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * The shipped defaults at high speed, which DO flag - recorded rather than asserted clean.
     *
     * <p>Every other scenario here comes back clean, and that made this easy to miss. The anticheat's
     * movement prediction objects, with sub-half-block offsets, once the player is fast enough that the wall
     * is not cleared ahead of them. At one block a tick (Multi Break off) most
     * ticks are spent walking into a block being removed on that same tick, and client and server briefly
     * disagree about whether it was still there. Turn the rate up so the path is already clear on arrival and
     * the flags vanish: the faster configuration is the cleaner one, which is the opposite of the guess.
     *
     * <p>This matters more in a real dungeon than here, not less. Skyblock speed goes far past Speed V, and
     * the effect only appears once you move faster than the aura clears.
     */
    private void highSpeedDesync(ClientGameTestContext ctx) {
        String name = "52-breaker-aura-highspeed-desync";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        Scenario.runExpectingFlags(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(0, SURFACE_Y - 1, 0, 12)
                        .floor(-14, SURFACE_Y - 1, -6, WALL_TO_X + 4, 6)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .command("effect give @p minecraft:speed 99999 4 true")
                        .fill(WALL_FROM_X, SURFACE_Y, WALL_Z1, WALL_TO_X, SURFACE_Y + 1, WALL_Z2, "snow_block")
                        .spawn(-3.5, 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    configure(ctx, scenario, false, corridorPicks());
                    try {
                    PacketWatch.start();
                    ctx.getInput().holdKey(options -> options.keyUp);
                    ctx.getInput().holdKey(options -> options.keySprint);
                    for (int i = 0; i < 200; i++) {
                        stampBreaker(ctx);
                        ctx.waitTicks(1);
                    }
                    ctx.getInput().releaseKey(options -> options.keySprint);
                    ctx.getInput().releaseKey(options -> options.keyUp);
                    ctx.waitTicks(20);
                    PacketWatch.stop();

                    long sim = scenario.flags().stream()
                            .filter(line -> line.contains("failed Simulation")).count();
                    long post = scenario.flags().stream()
                            .filter(line -> line.contains("failed Post")).count();
                    scenario.log(PacketWatch.summary());
                    scenario.log("shipped defaults on Speed V: " + sim + " movement (Simulation) flag(s), "
                            + post + " ordering (Post) flag(s)");
                    if (post > 0) {
                        throw new AssertionError("the packet-ordering fix has regressed: " + post
                                + " Post violation(s). Breaker Aura must tick on START_CLIENT_TICK.");
                    }
                    if (sim == 0) {
                        scenario.log("NOTE: the movement desync did NOT reproduce this run - either it has "
                                + "been fixed or this arena no longer provokes it. Worth re-checking before "
                                + "quoting the finding.");
                    }
                    } finally {
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1025-blink-shot-breaker (killer560, 2026-10-25: "If a blink goes off and runs me into breaker blocks it should mine
     * those as well"; "make it do stuff while it is actively blinking forward"). A two-high picked wall 6.5 blocks ahead,
     * out of Breaker Aura's reach while he charges. A sprinting Charge shot with Speed II would stop at it; the aura gets
     * its turn in every tick of the shot, mines it as he comes into reach, and he goes through - on his screen and on the
     * server - with GrimAC silent.
     */
    private void blinkShotThroughWall(ClientGameTestContext ctx) {
        String name = "1025-blink-shot-breaker";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = -6400;
        int cz = -1200;
        int fy = SURFACE_Y - 1;
        List<BlockPos> wall = List.of(new BlockPos(cx + 7, SURFACE_Y, cz), new BlockPos(cx + 7, SURFACE_Y + 1, cz));
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(cx + 6, fy, cz, 10)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .fill(cx + 7, SURFACE_Y, cz, cx + 7, SURFACE_Y + 1, cz, "snow_block")
                        .spawn(cx + 0.5, cz + 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos p : wall) {
                        if (isAir(ctx, p)) {
                            throw new AssertionError("wall block " + xyz(p) + " was never built");
                        }
                    }
                    String player = ctx.computeOnClient(mc -> mc.player.getName().getString());
                    configure(ctx, scenario, true, wall);
                    boolean gate = ctx.computeOnClient(mc -> {
                        boolean g = (Boolean) dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "isEnabled");
                        dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeMode",
                                dev.testkit.gametest.mod.Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                        return g;
                    });
                    try {
                        server.command("effect give " + player + " minecraft:speed 60 1 true");
                        // Charge on (a Toggle press of the Charge key).
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
                        ctx.waitTicks(1);
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                        ctx.waitTicks(40);
                        boolean wallBefore = !isAir(ctx, wall.get(0)) && !isAir(ctx, wall.get(1));
                        long bank = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "banked")).longValue());
                        long acts0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shotTickActions")).longValue());
                        double x0 = ctx.computeOnClient(mc -> mc.player.getX());
                        ctx.getInput().holdKey(o -> o.keySprint);
                        ctx.getInput().holdKey(o -> o.keyUp);
                        // Fire: the Charge key pressed with a movement key down (since the rework nothing fires on a move alone).
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
                        ctx.waitTicks(2);
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                        double x1 = ctx.computeOnClient(mc -> mc.player.getX());
                        ctx.getInput().releaseKey(o -> o.keyUp);
                        ctx.getInput().releaseKey(o -> o.keySprint);
                        long acts = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shotTickActions")).longValue()) - acts0;
                        ctx.waitTicks(20);
                        server.command("execute if block " + (cx + 7) + " " + SURFACE_Y + " " + cz + " minecraft:air if block "
                                + (cx + 7) + " " + (SURFACE_Y + 1) + " " + cz + " minecraft:air run say WALL_GONE");
                        ctx.waitTicks(10);
                        boolean wallGone = server.tail(60).contains("WALL_GONE");
                        double[] client = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                        scenario.log(String.format(Locale.ROOT, "blink-shot-breaker: wall there before %s, bank %d; shot moved %.2f "
                                        + "blocks over 2 ticks (x %.2f -> %.2f, wall at %d); %d shot tick(s) sent an action; wall gone "
                                        + "(server) %s; client x %.2f", wallBefore, bank, x1 - x0, x0, x1, cx + 7, acts, wallGone,
                                client[0]));
                        if (!wallBefore || bank < 20) {
                            throw new AssertionError("nothing was tested: the wall went before the shot or the bank never filled");
                        }
                        if (!wallGone || acts < 1) {
                            throw new AssertionError("the shot did not mine the wall (" + acts + " action tick(s), gone " + wallGone + ")");
                        }
                        if (client[0] < cx + 7.8) {
                            throw new AssertionError("he did not go through the wall: x " + client[0]);
                        }
                    } finally {
                        ctx.getInput().releaseKey(o -> o.keyUp);
                        ctx.getInput().releaseKey(o -> o.keySprint);
                        ctx.runOnClient(mc -> {
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test teardown");
                            dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
                            dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                        });
                        server.command("effect clear " + player + " minecraft:speed");
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1027-blink-breaker-leap / -stand (owner's p3sim log 2026-10-27 16:54:51 and 16:55:05): a full Blink Charge shot,
     * sprinting at Speed II, into a picked stone-brick wall 3 wide, 3 deep and 2 high, with Hypixel's Dungeon Breaker -
     * the server breaks each block on its first dig (hx/dungeon/HxAbilities), which GrimAC does not predict. -leap: he
     * charges elsewhere and a server teleport puts him in front of the wall (his leap), the shot one tick later; -stand: he
     * charges in front of it. Three times each. He must end past the wall, the server must have broken it, and GrimAC must
     * say nothing.
     */
    private void blinkBreakerHypixel(ClientGameTestContext ctx, String name, boolean leap, boolean blink) {
        blinkBreakerHypixel(ctx, name, leap, blink, false);
    }

    private void blinkBreakerHypixel(ClientGameTestContext ctx, String name, boolean leap, boolean blink, boolean gap) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = (!blink ? -6520 : leap ? -6400 : -6460) + (gap ? 320 : 0);
        int cz = -1300;
        int fy = SURFACE_Y - 1;
        java.util.List<BlockPos> wall = new java.util.ArrayList<>();
        for (int x = cx + 6; x <= cx + 8; x++) {
            for (int y = SURFACE_Y; y <= SURFACE_Y + 1; y++) {
                for (int z = cz - 1; z <= cz + 1; z++) {
                    wall.add(new BlockPos(x, y, z));
                }
            }
        }
        String fill = (cx + 6) + " " + SURFACE_Y + " " + (cz - 1) + " " + (cx + 8) + " " + (SURFACE_Y + 1) + " " + (cz + 1);
        String air = (cx + 6) + " " + (SURFACE_Y + 40) + " " + (cz - 1);
        String path = (cx + 6) + " " + SURFACE_Y + " " + cz + " " + (cx + 8) + " " + (SURFACE_Y + 1) + " " + cz;
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(cx + 4, fy, cz, 26)
                        // gapstand-1203: a stand shot plus 20 live ticks ends him ~31 blocks on, at the pad's far edge
                        // (cx + 30): reps that held 2 paused ticks instead of 4 walked off it and read as a trench fall.
                        .floor(cx + 31, fy, cz - 3, cx + 50, cz + 3)
                        .fill(cx + 31, fy + 1, cz - 3, cx + 50, fy + 4, cz + 3, "air")
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .command("item replace entity @p hotbar.0 with minecraft:diamond_pickaxe[minecraft:custom_data={id:\"DUNGEONBREAKER\"}] 1")
                        .command("fill " + fill + " minecraft:stone_bricks")
                        .command(gap ? "fill " + (cx + 5) + " " + (fy - 8) + " " + (cz - 3) + " " + (cx + 5) + " " + fy + " "
                                + (cz + 3) + " minecraft:air" : "say no trench")
                        .spawn(cx + 0.5, cz + 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    String player = ctx.computeOnClient(mc -> mc.player.getName().getString());
                    int ms = Integer.getInteger("testkit.blinkCampaignLatency", 0);
                    dev.testkit.gametest.hx.Hx hx = dev.testkit.gametest.hx.Hx.connect();
                    hx.call("dungeon.abilities", "enabled", true);
                    if (name.endsWith("-x")) {
                        scenario.log("experimental checks on, were " + hx.call("boss.grim.experimental", "on", true));
                    }
                    configure(ctx, scenario, true, wall);
                    boolean gate = ctx.computeOnClient(mc -> {
                        boolean g = (Boolean) dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "isEnabled");
                        dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeMode", dev.testkit.gametest.mod.Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                        return g;
                    });
                    try {
                        ctx.runOnClient(mc -> {
                            dev.testkit.harness.Latency.remove();
                            if (ms > 0) {
                                dev.testkit.harness.Latency.install(ms);
                            }
                        });
                        scenario.log("latency " + ms + " ms");
                        server.command("effect give " + player + " minecraft:speed 600 1 true");
                        for (int rep = 0; rep < 3; rep++) {
                            final int r = rep;
                            server.command("fill " + fill + " minecraft:stone_bricks");
                            boolean inreach = name.endsWith("-inreach");
                            double startX = cx + (inreach ? 4.0 : 0.5); // -inreach: the far face (x cx+9) 5 from the eye, every block of it in 4.5
                            double chargeX = leap ? cx - 18.5 : startX;
                            server.command(String.format(Locale.ROOT, "tp %s %.2f %d %.2f -90 0", player, chargeX, SURFACE_Y,
                                    cz + 0.5));
                            if (inreach) { // the aura sleeps until he banks, so it breaks the wall DURING the charge, as in his S4
                                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraEnabled", false));
                            }
                            ctx.waitTicks(10 + ms / 25);
                            boolean wallAtStart = !isAir(ctx, wall.get(0)) && !isAir(ctx, wall.get(wall.size() - 1));
                            if (blink) {
                                ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
                                ctx.waitTicks(1);
                                ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                                if (inreach) {
                                    ctx.waitTicks(5);
                                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraEnabled", true));
                                    // each break that comes back sends the held answers, so the bank refills once the wall is down
                                    for (int i = 0; i < 120 && ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "banked")).longValue()) < 20; i++) {
                                        ctx.waitTicks(1);
                                    }
                                } else {
                                    ctx.waitTicks(40);
                                }
                            }
                            long bank = blink ? ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "banked")).longValue()) : 20;
                            if (leap) {
                                long tps0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "movingTeleports")).longValue());
                                server.command(String.format(Locale.ROOT, "tp %s %.2f %d %.2f -90 0", player, startX, SURFACE_Y,
                                        cz + 0.5));
                                for (int i = 0; i < 40 && ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "movingTeleports")).longValue()) == tps0; i++) {
                                    ctx.waitTicks(1);
                                }
                                ctx.waitTicks(1);
                            }
                            boolean wallBefore = !isAir(ctx, wall.get(0)) && !isAir(ctx, wall.get(wall.size() - 1));
                            long shots0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shots")).longValue());
                            long pauses0 = gapCount(ctx, "shotPauses");
                            long held0 = gapCount(ctx, "pauseHeldTicks");
                            ctx.getInput().holdKey(o -> o.keySprint);
                            ctx.getInput().holdKey(o -> o.keyUp);
                            if (blink) {
                                ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
                            }
                            ctx.waitTicks(2);
                            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                            ctx.waitTicks(40);
                            // A paused shot waits ~1 s for the server per wall and holds him still meanwhile: let it finish (at
                            // most 4 s more), then he walks on 20 live ticks, as the 40 ticks above did before the pause froze him.
                            for (int i = 0; blink && i < 80 && ctx.computeOnClient(mc -> (Boolean) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shotPending")); i++) {
                                ctx.waitTicks(1);
                            }
                            ctx.waitTicks(blink ? 20 : 0);
                            ctx.getInput().releaseKey(o -> o.keyUp);
                            ctx.getInput().releaseKey(o -> o.keySprint);
                            ctx.waitTicks(20);
                            long shots = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shots")).longValue()) - shots0;
                            // Judge his own lane (z = cz): Breaker Aura may leave the side columns, which he never touches (the no-Blink walk does too).
                            server.command("execute if blocks " + path + " " + air + " all run say WALL_GONE");
                            ctx.waitTicks(5);
                            boolean wallGone = server.tail(40).contains("WALL_GONE");
                            double clientX = ctx.computeOnClient(mc -> mc.player.getX());
                            scenario.log(String.format(Locale.ROOT, "rep %d: bank %d, wall there before %s, %d shot part(s), wall "
                                    + "gone (server) %s, client x %.2f (wall ends at %d)", r, bank, wallBefore, shots, wallGone,
                                    clientX, cx + 9));
                            if (inreach && wallBefore) {
                                throw new AssertionError("rep " + r + ": the aura did not break the in-reach wall while he banked");
                            }
                            if (bank < 20 || !(inreach ? wallAtStart : wallBefore)) {
                                throw new AssertionError("nothing was tested on rep " + r + ": bank " + bank + ", wall before "
                                        + wallBefore);
                            }
                            if (gap) {
                                double clientY = ctx.computeOnClient(mc -> mc.player.getY());
                                long pauses = gapCount(ctx, "shotPauses") - pauses0;
                                long held = gapCount(ctx, "pauseHeldTicks") - held0;
                                scenario.log(String.format(Locale.ROOT, "rep %d gap: client y %.2f (floor %d), shot pauses %d, "
                                        + "paused ticks held %d", r, clientY, SURFACE_Y, pauses, held));
                                if (clientY < SURFACE_Y - 0.1) {
                                    throw new AssertionError("rep " + r + ": he fell " + (clientX < cx + 6.3
                                            ? "into the trench before the wall" : "off the floor past the wall") + " (y " + clientY
                                            + ", x " + clientX + ")");
                                }
                            }
                            if (inreach) {
                                long pauses = gapCount(ctx, "shotPauses") - pauses0;
                                scenario.log("rep " + r + " in reach: shot pauses " + pauses + ", wall gone before the shot " + !wallBefore);
                                if (pauses != 0) {
                                    throw new AssertionError("rep " + r + ": the wall was in reach the whole charge, yet the shot paused " + pauses + " time(s)");
                                }
                            }
                            if (!wallGone || clientX < cx + 9.5) {
                                throw new AssertionError("rep " + r + ": he did not get through the wall (gone " + wallGone
                                        + ", x " + clientX + ")");
                            }
                            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test rep"));
                            ctx.waitTicks(20);
                        }
                    } finally {
                        ctx.getInput().releaseKey(o -> o.keyUp);
                        ctx.getInput().releaseKey(o -> o.keySprint);
                        ctx.runOnClient(mc -> {
                            dev.testkit.harness.Latency.remove();
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test teardown");
                            dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
                            dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                        });
                        server.command("effect clear " + player + " minecraft:speed");
                        hx.call("dungeon.abilities", "enabled", false);
                        hx.close();
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1112-blink-ownbreak-* (simbreakdelay-1112, killer560 2026-11-12: "it needs to instantly break when i break the block or
     * it is useless having blink held"). Blink Charge banks its full 20 ticks standing still (answers held ~1 s), then
     * Breaker Aura digs a two-high stone-brick column right beside him with Hypixel's Dungeon Breaker (the server breaks it
     * on the first dig; GrimAC does not predict that, so the client keeps the block until the server's update). Before the
     * fix that update waited for its held answer, ~21 ticks. Now his own break sends every held answer back to back and
     * applies at once (BlinkCharge.catchUpForOwnBreak). Asserted: the gap is open on the client within 2 ticks of its last
     * dig leaving, the catch-up ran and its answers reached the wire, he walks into the gap from the next tick on (client and
     * the moves he sends), the bank is kept and then fires as a shot, and GrimAC says nothing. {@code act}: his own use,
     * hotbar swap or attack in every tick (SAME-TICK GRIM CASES); {@code burst}: Burst Multi Break digs the pair in one
     * tick (MultiBreak* is that switch's accepted line, nothing else).
     */
    private void blinkOwnBreak(ClientGameTestContext ctx, String name, SameTick.Act act, boolean burst, int k) {
        blinkOwnBreak(ctx, name, act, burst, k, true);
    }

    /** {@code charge} false: the same without Blink Charge (the control: what the aura and his action do on their own). */
    private void blinkOwnBreak(ClientGameTestContext ctx, String name, SameTick.Act act, boolean burst, int k, boolean charge) {
        blinkOwnBreak(ctx, name, act, burst, k, charge, false);
    }

    /** {@code banking}: the picks are set 5 ticks into the charge, so the aura aims and digs while the bank still fills. */
    private void blinkOwnBreak(ClientGameTestContext ctx, String name, SameTick.Act act, boolean burst, int k, boolean charge,
            boolean banking) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Blink and Breaker Aura are cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = -6800;
        int cz = -1700 - 60 * k;
        int fy = SURFACE_Y - 1;
        List<BlockPos> picks = List.of(new BlockPos(cx + 1, SURFACE_Y, cz), new BlockPos(cx + 1, SURFACE_Y + 1, cz));
        String breaker = "item replace entity @p hotbar.%d with minecraft:diamond_pickaxe[minecraft:custom_data={id:\"DUNGEONBREAKER\"}] 1";
        runMaybeFlags(burst, ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform(cx, fy, cz, 26)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .command(String.format(Locale.ROOT, breaker, 0))
                            .command(String.format(Locale.ROOT, breaker, 1))
                            .command("fill " + (cx + 1) + " " + SURFACE_Y + " " + cz + " " + (cx + 1) + " " + (SURFACE_Y + 1)
                                    + " " + cz + " minecraft:stone_bricks");
                    if (act == SameTick.Act.ATTACK) {
                        m = m.command("summon zombie " + (cx + 0.5) + " " + SURFACE_Y + " " + (cz + 2.3)
                                + " {NoAI:1b,Invulnerable:1b,Silent:1b}");
                    }
                    m.spawn(cx + 0.5, cz + 0.5, 0f, act == SameTick.Act.ATTACK ? 15f : 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    String player = ctx.computeOnClient(mc -> mc.player.getName().getString());
                    dev.testkit.gametest.hx.Hx hx = dev.testkit.gametest.hx.Hx.connect();
                    hx.call("dungeon.abilities", "enabled", true);
                    configure(ctx, scenario, true, List.of());
                    if (burst) {
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraBurstMultiBreak", true));
                    }
                    boolean gate = ctx.computeOnClient(mc -> {
                        boolean g = (Boolean) dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "isEnabled");
                        dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeMode", dev.testkit.gametest.mod.Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                        dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                        return g;
                    });
                    // Wire: client tick of each dig on a pick, the answers sent, the furthest x his moves told the server.
                    java.util.Map<BlockPos, Integer> digTick = new java.util.concurrent.ConcurrentHashMap<>();
                    java.util.Map<BlockPos, Integer> digFirst = new java.util.concurrent.ConcurrentHashMap<>();
                    java.util.Map<BlockPos, Long> digBank = new java.util.concurrent.ConcurrentHashMap<>();
                    java.util.List<Integer> pongTicks = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
                    double[] sentX = {Double.NEGATIVE_INFINITY};
                    java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>>[] prevTap = new java.util.function.Consumer[1];
                    SameTick[] st = {null};
                    try {
                        ctx.runOnClient(mc -> {
                            dev.testkit.harness.Latency.remove();
                            prevTap[0] = PacketTrace.tap;
                            PacketTrace.tap = p -> {
                                java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = prevTap[0];
                                if (prev != null) prev.accept(p);
                                var me = net.minecraft.client.Minecraft.getInstance().player;
                                int t = me == null ? -1 : me.tickCount;
                                if (p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a
                                        && picks.contains(a.getPos())) {
                                    digTick.put(a.getPos(), t); // the last dig: a dig the server never answered is dug again
                                    if (digFirst.putIfAbsent(a.getPos(), t) == null && banking) {
                                        digBank.put(a.getPos(), ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "banked")).longValue());
                                    }
                                } else if (p instanceof net.minecraft.network.protocol.common.ServerboundPongPacket) {
                                    pongTicks.add(t);
                                } else if (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp
                                        && mp.hasPosition()) {
                                    synchronized (sentX) {
                                        sentX[0] = Math.max(sentX[0], mp.getX(Double.NEGATIVE_INFINITY));
                                    }
                                }
                            };
                        });
                        // Charge: toggle on, stand still until the bank is full and the answers are held.
                        if (charge) {
                            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
                            ctx.waitTicks(1);
                            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                        }
                        ctx.waitTicks(banking ? 5 : 45);
                        long bank0 = blinkLong(ctx, "banked");
                        long held0 = blinkLong(ctx, "answersHeld");
                        long ups0 = gapCount(ctx, "ownBreakCatchUps");
                        scenario.log(String.format(Locale.ROOT, "charged: bank %d, answers held %d", bank0, held0));
                        if (banking && (bank0 < 1 || bank0 > 12)) {
                            throw new AssertionError("Charge is not in the middle of banking - nothing tested (bank " + bank0 + ")");
                        }
                        long aimMark = LogTap.mark();
                        if (banking) {
                            ctx.runOnClient(mc -> {
                                dev.testkit.harness.WireCapture.describe = o -> o instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp
                                        ? (mp.hasRotation() ? "rot " + mp.getYRot(0f) : "move")
                                        : o instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a
                                        ? "dig " + a.getPos().asLong() : "other";
                                dev.testkit.harness.WireCapture.start();
                            });
                        }
                        if (charge && !banking && (bank0 < 20 || held0 < 10)) {
                            throw new AssertionError("Charge did not bank and hold - nothing tested (bank " + bank0
                                    + ", answers held " + held0 + ")");
                        }
                        if (act != null) {
                            // His attack or right click every tick holds the aura every tick (ActionGate, PacketOrderI/J):
                            // every 3rd / 2nd, as 1105-same-breaker-attack.
                            st[0] = ctx.computeOnClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3
                                    : act == SameTick.Act.USE_KEY ? 4 : 1, p ->
                                    p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a
                                            && picks.contains(a.getPos()), 0, 1));
                        }
                        int pongs0 = pongTicks.size();
                        ctx.runOnClient(mc -> setPicks(picks));
                        int[] airTick = new int[picks.size()];
                        java.util.Arrays.fill(airTick, -1);
                        int bothAt = -1;
                        for (int i = 0; i < 60 && bothAt < 0; i++) {
                            ctx.waitTicks(1);
                            int now = ctx.computeOnClient(mc -> mc.player.tickCount);
                            for (int j = 0; j < picks.size(); j++) {
                                if (airTick[j] < 0 && isAir(ctx, picks.get(j))) {
                                    airTick[j] = now;
                                }
                            }
                            if (java.util.Arrays.stream(airTick).allMatch(a -> a >= 0)) {
                                bothAt = now;
                                // He walks into the gap from the next tick on.
                                ctx.getInput().holdKey(o -> o.keyLeft);
                            }
                        }
                        double x0 = ctx.computeOnClient(mc -> mc.player.getX());
                        ctx.waitTicks(2);
                        double x2 = ctx.computeOnClient(mc -> mc.player.getX());
                        ctx.waitTicks(13);
                        double x15 = ctx.computeOnClient(mc -> mc.player.getX());
                        long ups = gapCount(ctx, "ownBreakCatchUps") - ups0;
                        int[] bankEdge = ctx.computeOnClient(mc -> (int[]) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "lastOwnBreakBank"));
                        long bankAfterWalk = blinkLong(ctx, "banked");
                        int firstDig = digTick.values().stream().mapToInt(Integer::intValue).min().orElse(-1);
                        int pongsBurst = 0;
                        synchronized (pongTicks) {
                            for (int t : pongTicks.subList(pongs0, pongTicks.size())) {
                                if (firstDig >= 0 && bothAt >= 0 && t >= firstDig && t <= bothAt) {
                                    pongsBurst++;
                                }
                            }
                        }
                        StringBuilder per = new StringBuilder();
                        int worst = 0;
                        for (int j = 0; j < picks.size(); j++) {
                            Integer d = digTick.get(picks.get(j));
                            int lag = d == null || airTick[j] < 0 ? 999 : airTick[j] - d;
                            worst = Math.max(worst, lag);
                            per.append(xyz(picks.get(j))).append(" dug@").append(d).append(" air@").append(airTick[j])
                                    .append(" (").append(lag).append(" tick(s)) ");
                        }
                        double sx;
                        synchronized (sentX) {
                            sx = sentX[0];
                        }
                        scenario.log(String.format(Locale.ROOT, "%s: %s; catch-ups %d, answers sent dig..air %d, bank at the "
                                        + "break %d -> %d, bank after walking %d; x when clear %.2f, +2 ticks %.2f, +15 ticks %.2f, "
                                        + "furthest x sent %.2f (gap column %d..%d)", name, per, ups, pongsBurst, bankEdge[0],
                                bankEdge[1], bankAfterWalk, x0, x2, x15, sx, cx + 1, cx + 2));
                        if (digTick.size() < picks.size()) {
                            throw new AssertionError("the aura did not dig every pick: " + per);
                        }
                        if (burst && dev.testkit.gametest.boss.AaFastCases.experimentalChecks()) {
                            // Experimental MultiBreak and RotationBreak (the owner's Burst exception) cancel the burst's extra dig, so that pick stays (as in
                            // 1108-same-burst-*): only the one-tick burst and the MultiBreak-only verdict are checked.
                            List<String> other = scenario.flags().stream().filter(f -> !f.contains("MultiBreak") && !f.contains("RotationBreak")).toList();
                            if (digFirst.values().stream().distinct().count() != 1 || !other.isEmpty()) {
                                throw new AssertionError("burst not in one tick or other Grim lines: " + per + " " + other);
                            }
                            return;
                        }
                        // The gap is open when its last block goes: that must be within 2 ticks of the last dig. A pick
                        // whose break came back while the aura still had the other to dig waits for it (one batch keeps
                        // the bank), so it may show later than its own dig + 2.
                        int lastDig = digTick.values().stream().mapToInt(Integer::intValue).max().orElse(-1);
                        if (bothAt - lastDig > 2) {
                            throw new AssertionError("the gap took more than 2 ticks after the last dig to open: " + per);
                        }
                        if (banking) {
                            // On the wire: the last look sent before each pick's first dig is the aura's turn to it (the
                            // picks are due east, yaw -90; he faces south), sent in a tick the bank was still filling.
                            long aims = LogTap.since(aimMark).stream().filter(l -> l.contains("[BreakerAura] aim:")).count();
                            java.util.Set<Long> seen = new java.util.HashSet<>();
                            float yaw = Float.NaN;
                            StringBuilder wire = new StringBuilder();
                            boolean bad = false;
                            for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                                if (w.text().startsWith("rot ")) {
                                    yaw = Float.parseFloat(w.text().substring(4));
                                } else if (w.text().startsWith("dig ") && seen.add(Long.parseLong(w.text().substring(4)))
                                        && picks.contains(BlockPos.of(Long.parseLong(w.text().substring(4))))) {
                                    wire.append(xyz(BlockPos.of(Long.parseLong(w.text().substring(4))))).append(" dug on wire look yaw ").append(yaw).append("; ");
                                    bad |= Float.isNaN(yaw) || Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw + 90f)) > 30f;
                                }
                            }
                            scenario.log(name + ": " + aims + " aim turn(s); " + wire + "bank at each first dig " + digBank.values());
                            if (aims < 1 || digBank.size() < picks.size() || digBank.values().stream().anyMatch(b -> b >= 20)) {
                                throw new AssertionError("no aim turn while the bank was filling - nothing tested (aims " + aims
                                        + ", bank at the digs " + digBank.values() + ")");
                            }
                            if (bad || seen.size() < picks.size()) {
                                throw new AssertionError("a dig went out before the aura's turn to it reached the wire: " + wire);
                            }
                        }
                        if (charge && !banking && (ups < 1 || pongsBurst < 10)) {
                            throw new AssertionError("the break did not send the held answers (catch-ups " + ups
                                    + ", answers on the wire " + pongsBurst + ")");
                        }
                        if (x2 <= x0 + 0.05 || x15 < cx + 1.6 || sx < cx + 1.6) {
                            throw new AssertionError(String.format(Locale.ROOT, "he did not walk into the gap (x %.2f -> %.2f -> "
                                    + "%.2f, sent %.2f)", x0, x2, x15, sx));
                        }
                        if (charge && !banking && bankEdge[1] < 20) {
                            throw new AssertionError("the break cut the bank: " + bankEdge[0] + " -> " + bankEdge[1]);
                        }
                        if (banking) { // the bank fills standing in the gap, then he walks on and fires it
                            ctx.getInput().releaseKey(o -> o.keyLeft);
                            for (int i = 0; i < 200 && blinkLong(ctx, "banked") < 20; i++) {
                                ctx.waitTicks(1);
                            }
                            if (blinkLong(ctx, "banked") < 20) {
                                throw new AssertionError("the bank did not fill after the digs (bank " + blinkLong(ctx, "banked") + ")");
                            }
                            ctx.waitTicks(25); // the answers a full bank needs are held again
                            ctx.getInput().holdKey(o -> o.keyLeft);
                            ctx.waitTicks(2);
                            x15 = ctx.computeOnClient(mc -> mc.player.getX());
                        }
                        // The bank is his to spend: fire it.
                        long shots0 = blinkLong(ctx, "shots");
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", charge));
                        ctx.waitTicks(2);
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
                        for (int i = 0; i < 80 && ctx.computeOnClient(mc -> (Boolean) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "shotPending")); i++) {
                            ctx.waitTicks(1);
                        }
                        ctx.getInput().releaseKey(o -> o.keyLeft);
                        ctx.waitTicks(20);
                        long shots = blinkLong(ctx, "shots") - shots0;
                        double xEnd = ctx.computeOnClient(mc -> mc.player.getX());
                        scenario.log(String.format(Locale.ROOT, "%s: shot parts %d, x after the shot %.2f", name, shots, xEnd));
                        if (charge && (shots < 1 || xEnd < x15 + 2)) {
                            throw new AssertionError("the kept bank did not fire (shots " + shots + ", x " + x15 + " -> " + xEnd + ")");
                        }
                        if (st[0] != null) {
                            SameTick s = st[0];
                            ctx.runOnClient(mc -> s.close());
                            st[0] = null;
                            scenario.log(name + ": " + s.report());
                            if (s.done() == 0 || s.playerWindows() == 0 || s.featureWindows() == 0) {
                                throw new AssertionError("his " + act + " or the aura's dig never reached the wire ("
                                        + s.report() + ")");
                            }
                            if (act == SameTick.Act.SWAP && s.both() == 0) {
                                throw new AssertionError("no server tick carried both his " + act + " and the dig ("
                                        + s.report() + ")");
                            }
                        }
                        if (burst) {
                            List<String> other = scenario.flags().stream().filter(f -> !f.contains("MultiBreak")).toList();
                            if (!other.isEmpty()) {
                                throw new AssertionError("GrimAC flagged something other than MultiBreak: " + other);
                            }
                            if (digFirst.values().stream().distinct().count() != 1) {
                                throw new AssertionError("Burst did not dig the pair in one tick: " + per);
                            }
                        }
                    } finally {
                        ctx.getInput().releaseKey(o -> o.keyLeft);
                        if (st[0] != null) {
                            SameTick s = st[0];
                            ctx.runOnClient(mc -> s.close());
                        }
                        ctx.runOnClient(mc -> {
                            PacketTrace.tap = prevTap[0];
                            if (banking) {
                                dev.testkit.harness.WireCapture.stop();
                                dev.testkit.harness.WireCapture.describe = null;
                            }
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", null);
                            dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test teardown");
                            dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
                            dev.testkit.gametest.mod.Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                            ModUnderTest.setIfPresent(ModUnderTest.config(CONFIG), "setBreakerAuraBurstMultiBreak", false);
                        });
                        hx.call("dungeon.abilities", "enabled", false);
                        hx.close();
                        unconfigure(ctx);
                    }
                });
    }

    private static long blinkLong(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", method)).longValue());
    }

    /** A BlinkCharge counter, or -1 on a jar without it (the before-the-fix run). */
    private static long gapCount(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", method)).longValue();
            } catch (RuntimeException | AssertionError e) {
                return -1L;
            }
        });
    }

    private static boolean autoSwapNext;

    /** Turn the module on exactly the way his own menu does, and nothing else. */
    private void configure(ClientGameTestContext ctx, Scenario scenario, boolean multiBreak,
                           List<BlockPos> picks) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setBreakerAuraEnabled", true);
            // An older jar still has the path sweep behind "Only Picked Blocks" and a Side Reach slider. Put it
            // in picked-only mode with no side corridor, which is the only behavior the current jar has, so the
            // two jars run the same thing. On a current jar these setters do not exist and nothing happens.
            boolean legacyPicked = setIfPresent(cfg, "setBreakerAuraSelectedOnly", boolean.class, true);
            boolean legacySide = setIfPresent(cfg, "setBreakerAuraSideReach", double.class, 0.0);
            scenario.log("jar has Only Picked Blocks: " + legacyPicked + ", Side Reach: " + legacySide
                    + (legacyPicked || legacySide ? " (older jar, forced to picked-only)" : " (picked-only build)"));
            ModUnderTest.set(cfg, "setBreakerAuraAutoSwap", autoSwapNext); // before the aura's first tick, or it digs with the stick in hand
            ModUnderTest.setIfPresent(cfg, "setBreakerAuraMultiBreak", multiBreak);
            // Burst Multi Break (owner exception, flags newest Grim) stays OFF in every case but 1102-breaker-aura-burst.
            ModUnderTest.setIfPresent(cfg, "setBreakerAuraBurstMultiBreak", false);
            setPicks(picks);
            // Everything else is left at whatever ships, so what gets measured is the shipped behavior.
            if (ModUnderTest.hasMultiBreak() && ModUnderTest.getBoolean(cfg, "isBreakerAuraMultiBreak") != multiBreak) {
                throw new AssertionError("Multi Break did not take the value it was set to, so this scenario "
                        + "is not testing what it says it is");
            }
            // The module is gated on being in a dungeon, which no local server can be. This is the mod's
            // F7 sim override (it was the /killer560 sim command until mod cmdclean-1101 removed the command).
            Object active = ModUnderTest.staticCall(DUNGEON_STATE, "toggleSimOverride");
            if (!Boolean.TRUE.equals(active)) {
                throw new AssertionError("toggleSimOverride() turned the dungeon override OFF - the gate "
                        + "is shut, so Breaker Aura would stay asleep for the whole run");
            }
        });
        stampBreaker(ctx);
        ctx.waitTicks(5);
        boolean live = ctx.computeOnClient(mc ->
                ModUnderTest.getBoolean(ModUnderTest.config(CONFIG), "isBreakerAuraEnabled"));
        if (!live) {
            throw new AssertionError("isBreakerAuraEnabled() is still false after turning it on - one of "
                    + "the gates it AND-s in (cheat build, Skyblock Only) is shut. A legit-build jar "
                    + "cannot run this scenario; build with -PcheatBuild=true.");
        }
        int picked = ctx.computeOnClient(mc -> pickCount());
        if (picked != picks.size()) {
            throw new AssertionError("asked for " + picks.size() + " picks and the store holds " + picked
                    + " - the scenario would not be testing the blocks it names");
        }
        scenario.log("Breaker Aura on, " + picked + " block(s) picked, Multi Break " + (multiBreak ? "ON" : "off")
                + ", dungeon override forced");
    }

    /** Leave the mod as found: no picks (they live in a file that outlives the scenario) and the aura off. */
    private void unconfigure(ClientGameTestContext ctx) {
        try {
            ctx.runOnClient(mc -> {
                setPicks(List.of());
                ModUnderTest.turnOff(CONFIG, "setBreakerAuraEnabled");
            });
        } catch (Throwable ignored) {
            // cleanup must not become the failure
        }
    }

    /** Replaces the active Breaker Aura config's picks with exactly these (client thread). */
    private static void setPicks(List<BlockPos> picks) {
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        ModUnderTest.call(store, "clear", new Class<?>[0], new Object[0]);
        for (BlockPos p : picks) {
            ModUnderTest.call(store, "addPick", new Class<?>[]{String.class},
                    new Object[]{p.getX() + "," + p.getY() + "," + p.getZ()});
        }
        ModUnderTest.call(store, "save", new Class<?>[0], new Object[0]);
    }

    @SuppressWarnings("unchecked")
    private static int pickCount() {
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        return ((java.util.Set<String>) ModUnderTest.call(store, "pickedKeys", new Class<?>[0], new Object[0])).size();
    }

    private static boolean setIfPresent(Object cfg, String setter, Class<?> type, Object value) {
        try {
            cfg.getClass().getMethod(setter, type).invoke(cfg, value);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not call " + setter, e);
        }
    }

    /** The whole snow corridor of 49-52, both layers - what he would pick to tunnel through that wall. */
    private static List<BlockPos> corridorPicks() {
        List<BlockPos> out = new java.util.ArrayList<>();
        for (int x = WALL_FROM_X; x <= WALL_TO_X; x++) {
            for (int y = SURFACE_Y; y <= SURFACE_Y + 1; y++) {
                for (int z = WALL_Z1; z <= WALL_Z2; z++) {
                    out.add(new BlockPos(x, y, z));
                }
            }
        }
        return out;
    }

    /** The shape of the digs from his own eyes, which GrimAC may not check and another anticheat could. */
    private static void logDigShape(Scenario scenario) {
        scenario.log(String.format(Locale.ROOT,
                "dig shape: %d dig(s), up to %d on one tick, %d whose eye-to-center line crossed another block "
                        + "first (dug through something), widest angle off his view %.1f deg, furthest %.2f to box",
                PacketWatch.totalBreaks(), PacketWatch.maxBreaksOnOneTick(), PacketWatch.occludedDigs(),
                PacketWatch.maxDigLookAngle(), PacketWatch.maxBoxReach()));
    }

    private static boolean isAir(ClientGameTestContext ctx, BlockPos pos) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(pos).isAir());
    }

    private static String xyz(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }

    /**
     * 53: PICKED blocks beside him break; UNPICKED blocks, even the wall he walks into and the floor he stands on,
     * never do. (A picked block under his feet is 55/56.)
     *
     * <p>killer560, 2026-10-05: "the aura shouldn't randomly grab blocks, only ones I have selected". Two phases on
     * one small pad:
     * <ol>
     *   <li>Standing still facing +x: five picked snow blocks to his left and right at body height (one near the edge
     *       of reach) and one picked block OUT of reach. The five must go, the far one must stay, and so must the
     *       unpicked snow right beside them and the unpicked snow floor he stands on.</li>
     *   <li>He walks into a wall of UNPICKED snow for 20 ticks. It must stop him and stay standing.</li>
     * </ol>
     * Every dig the aura sends must name a picked block. Multi Break ON (the shipped default), so the side picks go
     * out together on one tick, at right angles to where he is looking - the shape worth having Grim look at.
     */
    private void pickedSideAndFloor(ClientGameTestContext ctx) {
        String name = "53-breaker-aura-picked-side";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int fy = SURFACE_Y - 1; // floor layer; he stands at SURFACE_Y
        BlockPos underSpawn = new BlockPos(SIDE_CX, fy, SIDE_CZ);
        List<BlockPos> sidePicks = List.of(
                new BlockPos(SIDE_CX, SURFACE_Y, SIDE_CZ + 2), new BlockPos(SIDE_CX, SURFACE_Y + 1, SIDE_CZ + 2),
                new BlockPos(SIDE_CX + 1, SURFACE_Y, SIDE_CZ - 2), new BlockPos(SIDE_CX + 1, SURFACE_Y + 1, SIDE_CZ - 2),
                new BlockPos(SIDE_CX - 1, SURFACE_Y, SIDE_CZ + 4)); // ~3.6 from his eye: near the edge of 4.5
        BlockPos farPick = new BlockPos(SIDE_CX, SURFACE_Y, SIDE_CZ + 6); // 5.5 away: out of reach
        List<BlockPos> unpickedBeside = List.of(new BlockPos(SIDE_CX - 1, SURFACE_Y, SIDE_CZ + 2),
                new BlockPos(SIDE_CX - 1, SURFACE_Y + 1, SIDE_CZ - 2));
        List<BlockPos> unpickedWall = List.of(new BlockPos(SIDE_CX + 2, SURFACE_Y, SIDE_CZ),
                new BlockPos(SIDE_CX + 2, SURFACE_Y + 1, SIDE_CZ));
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap map = TestMap.on(server)
                            .platform(SIDE_CX, fy, SIDE_CZ, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .give("diamond_shovel", 1)
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed")
                            // Snow floor from his spawn to the wall (instant-break, so a dig on it would show),
                            // stone a block below so a broken floor drops him one block, not thirty.
                            .fill(SIDE_CX, fy - 1, SIDE_CZ, SIDE_CX + 1, fy - 1, SIDE_CZ, "stone")
                            .fill(SIDE_CX, fy, SIDE_CZ, SIDE_CX + 1, fy, SIDE_CZ, "snow_block");
                    for (BlockPos p : sidePicks) {
                        map.fill(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), "snow_block");
                    }
                    for (BlockPos p : unpickedBeside) {
                        map.fill(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), "snow_block");
                    }
                    for (BlockPos p : unpickedWall) {
                        map.fill(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), "snow_block");
                    }
                    map.fill(farPick.getX(), farPick.getY(), farPick.getZ(), farPick.getX(), farPick.getY(),
                                    farPick.getZ(), "snow_block")
                            .spawn(SIDE_CX + 0.5, SIDE_CZ + 0.5, -90f)
                            .build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    List<BlockPos> all = new java.util.ArrayList<>(sidePicks);
                    all.add(farPick);
                    all.add(underSpawn);
                    all.addAll(unpickedBeside);
                    all.addAll(unpickedWall);
                    for (BlockPos p : all) {
                        if (isAir(ctx, p)) {
                            throw new AssertionError("block " + xyz(p) + " was never built - the scenario would "
                                    + "measure nothing");
                        }
                    }
                    List<BlockPos> picks = new java.util.ArrayList<>(sidePicks);
                    picks.add(farPick);
                    // Watching BEFORE the aura is switched on: configure() waits a few ticks with it live, and
                    // the first run of this scenario saw all five picks go during that wait, uncounted.
                    PacketWatch.start();
                    traceStart(ctx);
                    configure(ctx, scenario, true, picks);
                    try {
                        // ---- 1: standing still, picks to either side
                        for (int i = 0; i < 40; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                        }
                        PacketWatch.stop();
                        scenario.log("phase 1 (standing): " + PacketWatch.summary());
                        logDigShape(scenario);
                        List<BlockPos> dug1 = PacketWatch.digPositions();
                        int sideGone = 0;
                        StringBuilder standing = new StringBuilder();
                        for (BlockPos p : sidePicks) {
                            if (isAir(ctx, p)) {
                                sideGone++;
                            } else {
                                standing.append(' ').append(xyz(p));
                            }
                        }
                        scenario.log("phase 1: " + sideGone + " of " + sidePicks.size() + " side picks broken"
                                + (standing.length() > 0 ? ", still standing:" + standing : "")
                                + "; digs named " + dug1.size() + " block(s): " + dug1.stream().map(BreakerAuraTests::xyz).toList());
                        if (PacketWatch.totalBreaks() == 0) {
                            throw new AssertionError("no dig went out at all - Breaker Aura never acted, so a clean "
                                    + "anticheat result here means nothing");
                        }
                        if (sideGone != sidePicks.size()) {
                            throw new AssertionError("picked blocks beside him within reach were not all broken:"
                                    + standing);
                        }
                        if (isAir(ctx, farPick) || dug1.contains(farPick)) {
                            throw new AssertionError("the pick at " + xyz(farPick) + " is 5.5 blocks away, past "
                                    + "Reach, and was dug anyway");
                        }
                        // ---- 2: walk into a wall nobody picked
                        PacketWatch.start();
                        ctx.getInput().holdKey(options -> options.keyUp);
                        for (int i = 0; i < 20; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                        }
                        ctx.getInput().releaseKey(options -> options.keyUp);
                        for (int i = 0; i < 5; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                        }
                        PacketWatch.stop();
                        requireInTick(ctx, scenario);
                        int bumps = PacketWatch.collisionTicks();
                        List<BlockPos> dug2 = PacketWatch.digPositions();
                        double[] pos = scenario.playerPosition();
                        scenario.log(String.format(Locale.ROOT, "phase 2 (walking into unpicked snow): %d dig(s), "
                                + "collided on %d of %d movement packets, stopped at x %.2f", dug2.size(), bumps,
                                PacketWatch.moveCount(), pos[0]));
                        if (bumps == 0) {
                            throw new AssertionError("he never touched the unpicked wall, so phase 2 proves nothing "
                                    + "about it being left alone");
                        }
                        // ---- nothing unpicked, ever
                        java.util.Set<BlockPos> allowed = new java.util.HashSet<>(picks);
                        List<BlockPos> stray = new java.util.ArrayList<>();
                        for (List<BlockPos> dug : List.of(dug1, dug2)) {
                            for (BlockPos p : dug) {
                                if (!allowed.contains(p)) {
                                    stray.add(p);
                                }
                            }
                        }
                        List<BlockPos> lost = new java.util.ArrayList<>();
                        for (List<BlockPos> group : List.of(unpickedBeside, unpickedWall, List.of(underSpawn,
                                underSpawn.east()))) {
                            for (BlockPos p : group) {
                                if (isAir(ctx, p)) {
                                    lost.add(p);
                                }
                            }
                        }
                        if (!stray.isEmpty() || !lost.isEmpty()) {
                            throw new AssertionError("Breaker Aura touched UNPICKED blocks: dug "
                                    + stray.stream().map(BreakerAuraTests::xyz).toList() + ", gone "
                                    + lost.stream().map(BreakerAuraTests::xyz).toList());
                        }
                        scenario.log("53 PASS: " + sidePicks.size() + " side picks broken, the out-of-reach pick and "
                                + "every unpicked block (wall walked into, the snow floor under him, neighbors) left "
                                + "alone, every dig named a picked block");
                    } finally {
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 55 / 56: a PICKED block under his feet breaks and he drops; the UNPICKED snow beside it stays. Measured, not
     * asserted clean.
     *
     * <p>killer560, 2026-10-05: "If it is selected for breaker aura it should break." Split out of 53 because GrimAC
     * flagged this one moment intermittently (GroundSpoof "claimed true" plus a 0.0784 Simulation offset, which is
     * exactly one tick of gravity: the client still stood on a block the server had already removed) - 1 in 2 runs
     * on the old jar and 1 in 5 on the new one, with the same code path in both. 55 runs it as shipped (Zero Ping
     * off: the client keeps the block until the server says otherwise); 56 runs it with Zero Ping on, where the
     * client drops the block the moment it sends. Both record what Grim said; neither fails on a flag. The
     * assertions are that it happened at all.
     */
    private void pickedFloor(ClientGameTestContext ctx, String name, int cz, boolean zeroPing, float pitch,
                             boolean turn) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int fy = SURFACE_Y - 1;
        BlockPos under = new BlockPos(FLOOR_CX, fy, cz);
        BlockPos beside = under.east();
        Scenario.runExpectingFlags(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(FLOOR_CX, fy, cz, 3)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .command("effect clear @p minecraft:speed")
                        .fill(FLOOR_CX, fy - 1, cz, FLOOR_CX + 1, fy - 1, cz, "stone")
                        .fill(FLOOR_CX, fy, cz, FLOOR_CX + 1, fy, cz, "snow_block")
                        .spawn(FLOOR_CX + 0.5, cz + 0.5, -90f, pitch)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    if (isAir(ctx, under) || isAir(ctx, beside)) {
                        throw new AssertionError("the snow floor was never built");
                    }
                    double[] pos = scenario.playerPosition();
                    PacketWatch.start(); // before the aura goes live, see 53
                    traceStart(ctx);
                    // Zero Ping BEFORE the aura goes live, and the pick only once it is running. Until 2026-10-06 Zero
                    // Ping was set after configure(), whose 5-tick wait already broke the block - so 56 and 59 broke it
                    // with Zero Ping OFF and never measured Zero Ping at all.
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraZeroPing",
                            zeroPing));
                    configure(ctx, scenario, true, List.of());
                    try {
                        for (int i = 0; i < 30; i++) {
                            stampBreaker(ctx);
                            final int tick = i;
                            ctx.runOnClient(mc -> {
                                if (turn) {
                                    mc.player.setYRot(mc.player.getYRot() + 3f);
                                }
                                if (tick == 3) {
                                    setPicks(List.of(under));
                                }
                            });
                            ctx.waitTicks(1);
                        }
                        PacketWatch.stop();
                        requireInTick(ctx, scenario);
                        ctx.waitTicks(20);
                        List<BlockPos> dug = PacketWatch.digPositions();
                        double[] after = scenario.playerPosition();
                        List<String> flags = scenario.flags();
                        scenario.log(String.format(Locale.ROOT, "%s: Zero Ping %s, pitch %.0f, %d dig(s) %s, feet y %.2f -> %.2f; "
                                        + "GrimAC said %d line(s)%s", name, zeroPing ? "ON" : "off", pitch, dug.size(),
                                dug.stream().map(BreakerAuraTests::xyz).toList(), pos[1], after[1], flags.size(),
                                flags.isEmpty() ? "" : ": " + flags));
                        logDigShape(scenario);
                        scenario.log(name + " timeline: " + PacketWatch.digTimeline());
                        if (dug.isEmpty()) {
                            throw new AssertionError("no dig went out - nothing was measured");
                        }
                        if (!isAir(ctx, under) || !dug.contains(under)) {
                            throw new AssertionError("the PICKED block under his feet (" + xyz(under) + ") was not "
                                    + "broken - killer560: \"If it is selected for breaker aura it should break.\"");
                        }
                        if (pos[1] - after[1] < 0.9) {
                            throw new AssertionError("the block under him is gone but he did not drop ("
                                    + pos[1] + " -> " + after[1] + ")");
                        }
                        if (isAir(ctx, beside) || dug.contains(beside)) {
                            throw new AssertionError("the UNPICKED snow beside it (" + xyz(beside) + ") was dug");
                        }
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraZeroPing",
                                false));
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 57: THE CONTROL for 55/56 - the block under his feet broken by HAND (look straight down, hold attack), aura off.
     *
     * <p>55 and 56 draw GroundSpoof + a one-tick-of-gravity Simulation offset on some runs and not others. If a vanilla
     * dig of the same block does the same, that is GrimAC's handling of a floor vanishing under a player, not
     * something the aura adds. Measured, not asserted clean; the assertion is that the block went and he dropped.
     */
    private void floorByHand(ClientGameTestContext ctx, String name, int cz, boolean turn) {
        if (Scenario.skip(name)) {
            return;
        }
        int fy = SURFACE_Y - 1;
        int cx = -30;
        BlockPos under = new BlockPos(cx, fy, cz);
        Scenario.runExpectingFlags(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(cx, fy, cz, 3)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .command("effect clear @p minecraft:speed")
                        .fill(cx, fy - 1, cz, cx, fy - 1, cz, "stone")
                        .fill(cx, fy, cz, cx, fy, cz, "snow_block")
                        .spawn(cx + 0.5, cz + 0.5, -90f, 90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    if (isAir(ctx, under)) {
                        throw new AssertionError("the snow floor was never built");
                    }
                    double[] pos = scenario.playerPosition();
                    PacketWatch.start();
                    if (turn) {
                        // Turning sideways only (yaw), so he keeps looking straight down at the block.
                        for (int i = 0; i < 4; i++) {
                            ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3f));
                            ctx.waitTicks(1);
                        }
                    }
                    ctx.getInput().holdKey(options -> options.keyAttack);
                    for (int i = 0; i < 3; i++) {
                        if (turn) {
                            ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3f));
                        }
                        ctx.waitTicks(1);
                    }
                    ctx.getInput().releaseKey(options -> options.keyAttack);
                    for (int i = 0; i < 30; i++) {
                        if (turn) {
                            ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3f));
                        }
                        ctx.waitTicks(1);
                    }
                    PacketWatch.stop();
                    scenario.log(name + " timeline: " + PacketWatch.digTimeline());
                    double[] after = scenario.playerPosition();
                    List<String> flags = scenario.flags();
                    scenario.log(String.format(Locale.ROOT, "%s: by hand, %d dig(s) %s, feet y %.2f -> %.2f; GrimAC said "
                                    + "%d line(s)%s", name, PacketWatch.totalBreaks(),
                            PacketWatch.digPositions().stream().map(BreakerAuraTests::xyz).toList(), pos[1], after[1],
                            flags.size(), flags.isEmpty() ? "" : ": " + flags));
                    if (!isAir(ctx, under) || pos[1] - after[1] < 0.9) {
                        throw new AssertionError("the hand did not break the block under him and drop him ("
                                + pos[1] + " -> " + after[1] + ") - the control measured nothing");
                    }
                });
    }

    /**
     * 54: picks BEHIND him and picks hidden BEHIND another block. Measured, not asserted clean.
     *
     * <p>He picks a block by looking at it, but a pick list outlives that moment: walk past a picked wall and it is
     * behind you; pick two layers of a wall and the back layer is dug through the front one. The aura does not turn
     * him or check line of sight (it never has: the face comes from clipping the block's own shape), so both go out
     * as they are. GrimAC's verdict on that shape is recorded here, with the numbers, for the risk write-up.
     */
    private void pickedBehindAndOccluded(ClientGameTestContext ctx) {
        String name = "54-breaker-aura-picked-behind-occluded";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int fy = SURFACE_Y - 1;
        List<BlockPos> behind = List.of(new BlockPos(BEHIND_CX - 2, SURFACE_Y, BEHIND_CZ),
                new BlockPos(BEHIND_CX - 2, SURFACE_Y + 1, BEHIND_CZ));
        // Two-layer wall ahead: the FRONT layer is unpicked, the BACK layer is picked and in reach through it.
        List<BlockPos> front = List.of(new BlockPos(BEHIND_CX + 2, SURFACE_Y, BEHIND_CZ),
                new BlockPos(BEHIND_CX + 2, SURFACE_Y + 1, BEHIND_CZ));
        List<BlockPos> hidden = List.of(new BlockPos(BEHIND_CX + 3, SURFACE_Y, BEHIND_CZ),
                new BlockPos(BEHIND_CX + 3, SURFACE_Y + 1, BEHIND_CZ));
        Scenario.runExpectingFlags(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(BEHIND_CX, fy, BEHIND_CZ, 6)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .give("diamond_shovel", 1)
                        .command("enchant @p minecraft:efficiency 5")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .command("effect clear @p minecraft:speed")
                        .fill(BEHIND_CX - 2, SURFACE_Y, BEHIND_CZ, BEHIND_CX - 2, SURFACE_Y + 1, BEHIND_CZ, "snow_block")
                        .fill(BEHIND_CX + 2, SURFACE_Y, BEHIND_CZ, BEHIND_CX + 3, SURFACE_Y + 1, BEHIND_CZ, "snow_block")
                        .spawn(BEHIND_CX + 0.5, BEHIND_CZ + 0.5, -90f)
                        .build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    List<BlockPos> picks = new java.util.ArrayList<>(behind);
                    picks.addAll(hidden);
                    for (BlockPos p : picks) {
                        if (isAir(ctx, p)) {
                            throw new AssertionError("block " + xyz(p) + " was never built");
                        }
                    }
                    PacketWatch.start(); // before the aura goes live, see 53
                    configure(ctx, scenario, true, picks);
                    try {
                        for (int i = 0; i < 40; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                        }
                        PacketWatch.stop();
                        ctx.waitTicks(20);
                        scenario.log(PacketWatch.summary());
                        logDigShape(scenario);
                        int gone = 0;
                        for (BlockPos p : picks) {
                            gone += isAir(ctx, p) ? 1 : 0;
                        }
                        int frontGone = 0;
                        for (BlockPos p : front) {
                            frontGone += isAir(ctx, p) ? 1 : 0;
                        }
                        List<String> flags = scenario.flags();
                        scenario.log("54: " + gone + " of " + picks.size() + " picks broken (2 behind him, 2 through "
                                + "an unpicked wall), unpicked front layer broken: " + frontGone + "; GrimAC said "
                                + flags.size() + " line(s)" + (flags.isEmpty() ? "" : ": " + flags));
                        if (PacketWatch.totalBreaks() == 0) {
                            throw new AssertionError("no dig went out - nothing was measured");
                        }
                        if (frontGone > 0) {
                            throw new AssertionError("the UNPICKED front layer was broken");
                        }
                    } finally {
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1105-same-breaker-&lt;act&gt; (grimgapB-1105, SAME-TICK GRIM CASES). The six picks of 1102-breaker-aura-multibreak, Multi
     * Break ON, while HIS own action goes into every tick ({@link SameTick}), looking away from the picks (yaw 180):
     * <ul>
     *   <li>dig-held: his left click HELD on snow in front of his feet, refilled by the server, so vanilla digs one block
     *       after another from handleKeybinds - after the aura's START dig. Two blocks in one server tick is GrimAC
     *       MultiBreak (experimental); the aura must give his dig the tick (mod DigWindow.handDigsThisTick).</li>
     *   <li>dig: the same with a fresh click each tick (ActionGate holds world actors for his queued click).</li>
     *   <li>attack: a NoAI zombie under his crosshair; an attack after the aura's dig in one tick is PacketOrderI.</li>
     *   <li>use / swap: his right click into the air, his hotbar swap between two breakers (slots 0 and 1).</li>
     * </ul>
     * Passes only when every pick broke (the aura acted), his action reached the wire, MultiBreakWatch replays clean,
     * GrimAC is silent, and for dig / attack his packet and the aura's never shared a server tick (for use / swap: at least
     * one did, or nothing was tested).
     */
    private void sameTickRun(ClientGameTestContext ctx, String name, SameTick.Act act, int cz) {
        sameTickRun(ctx, name, act, cz, false);
    }

    private static void runMaybeFlags(boolean flags, ClientGameTestContext ctx, String name,
                                      java.util.function.BiConsumer<TestServer, Scenario> build,
                                      java.util.function.BiConsumer<TestServer, Scenario> body) {
        if (flags) {
            Scenario.runExpectingFlags(ctx, name, build, body);
        } else {
            Scenario.run(ctx, name, build, body);
        }
    }

    /**
     * Three times he scrolls off the breaker in the middle of an obsidian dig and right clicks with the new item. The aura
     * lets the dig go at the next tick's START (ABORT_DESTROY_BLOCK), so his click must not follow it in that server tick
     * (GrimAC PacketOrderI); it still has to reach the server each time.
     */
    private void obsidianLetGoRun(ClientGameTestContext ctx, String name, int cz) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Breaker Aura is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = -60;
        int rounds = 3;
        BlockPos pick = new BlockPos(cx, SURFACE_Y + 2, cz - 2);
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server)
                        .platform(cx, SURFACE_Y - 1, cz, 6)
                        .catchFloor(120)
                        .survival()
                        .clearInventory()
                        .command("item replace entity @p hotbar.0 with minecraft:netherite_pickaxe[enchantments={\"minecraft:efficiency\":5},"
                                + "custom_data={id:\"DUNGEONBREAKER\"},unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]]")
                        .command("item replace entity @p hotbar.1 with stick")
                        .command("effect give @p minecraft:haste 99999 4 true")
                        .fill(pick.getX(), pick.getY(), pick.getZ(), pick.getX(), pick.getY(), pick.getZ(), "obsidian")
                        .spawn(cx + 0.5, cz + 0.5, 90f, 0f).build(),
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                    ctx.waitTicks(5);
                    boolean[] started = {false};
                    int[] ticks = {0};
                    int[] round = {0};
                    java.util.function.Predicate<net.minecraft.network.protocol.Packet<?>> letGo = p -> {
                        if (!(p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a) || !pick.equals(a.getPos())) {
                            return false;
                        }
                        started[0] |= a.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
                        return a.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK;
                    };
                    SameTick st = ctx.computeOnClient(mc -> SameTick.start(SameTick.Act.USE_KEY, Integer.MAX_VALUE, letGo, 1, 1).forceWhen(() -> {
                        if (!started[0]) {
                            return false;
                        }
                        ticks[0]++;
                        if (ticks[0] == 14 && round[0] < rounds) { // the breaker back in hand: the aura starts the dig again
                            started[0] = false;
                            ticks[0] = 0;
                            net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(0);
                        }
                        if (ticks[0] != 4) {
                            return false;
                        }
                        round[0]++;
                        net.minecraft.client.Minecraft.getInstance().player.getInventory().setSelectedSlot(1);
                        return true;
                    }));
                    try {
                        configure(ctx, scenario, true, List.of(pick));
                        for (int i = 0; i < 200 && !(round[0] == rounds && ticks[0] > 10); i++) {
                            ctx.waitTicks(1);
                        }
                    } finally {
                        ctx.runOnClient(mc -> st.close());
                        unconfigure(ctx);
                    }
                    scenario.log(name + ": " + round[0] + " let-go(s) of the dig, " + st.report());
                    if (round[0] < rounds || st.featureWindows() < rounds) {
                        throw new AssertionError("the aura let its obsidian dig go " + st.featureWindows() + " time(s) of " + rounds
                                + " - nothing tested (" + st.report() + ")");
                    }
                    if (st.both() != 0) {
                        throw new AssertionError("his right click followed the ABORT in one server tick " + st.both() + " time(s) ("
                                + st.report() + ")");
                    }
                    if (st.playerWindows() < rounds) {
                        throw new AssertionError("only " + st.playerWindows() + " of his " + rounds + " right clicks reached the server ("
                                + st.report() + ")");
                    }
                });
    }

    private void sameTickRun(ClientGameTestContext ctx, String name, SameTick.Act act, int cz, boolean burst) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Breaker Aura is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = -60;
        int fy = SURFACE_Y - 1;
        double dx = -Math.sin(Math.toRadians(MB_YAW));
        double dz = Math.cos(Math.toRadians(MB_YAW));
        java.util.LinkedHashSet<BlockPos> line = new java.util.LinkedHashSet<>();
        for (double t = 0.05; t <= 4.4; t += 0.01) {
            BlockPos b = BlockPos.containing(cx + 0.5 + dx * t, SURFACE_Y + 1.62, cz + 0.5 + dz * t);
            if (b.getX() != cx || b.getZ() != cz) {
                line.add(b);
            }
        }
        boolean dig = act == SameTick.Act.DIG || act == SameTick.Act.DIG_HELD;
        // His glass: the floor cell his crosshair is on (yaw 180, pitch 60), refilled while he digs. Glass with a shovel
        // and Haste V takes him five ticks (START, STOP five ticks on, then vanilla's five-tick destroy delay), so his held
        // dig leaves the aura ticks. With his attack key down the aura never turns his body (BreakerAim.handsBusy), so for
        // dig / dig-held its picks are the cells BEHIND his glass on his own look: the look the server heard strikes them
        // (DigAim has no occlusion) and the aura digs them without a turn, in the ticks his hand digs the glass.
        String snow = cx + " " + fy + " " + (cz - 1) + " " + cx + " " + fy + " " + (cz - 1);
        if (dig) {
            double py = -Math.sin(Math.toRadians(60));
            double pz = -Math.cos(Math.toRadians(60));
            line.clear();
            for (double t = 0.05; t <= 4.4; t += 0.01) {
                BlockPos b = BlockPos.containing(cx + 0.5, SURFACE_Y + 1.62 + py * t, cz + 0.5 + pz * t);
                if (b.getY() < fy && b.getY() >= fy - 3) {
                    line.add(b);
                }
            }
        }
        boolean obs = name.contains("-obs"); // OBSIDIAN picks (dug over time: START, a swing a tick, STOP), three of them
        boolean every = name.endsWith("-every"); // his scroll in EVERY tick: the aura finds no free tick and must not dig
        boolean asw = name.contains("-autoswap");// Auto Swap (1-tick delay, swap back) picks the breaker out of his stick slot
        List<BlockPos> picks = obs ? List.copyOf(line).subList(0, 3) : List.copyOf(line);
        float pitch = dig ? 60f : act == SameTick.Act.ATTACK ? 15f : 0f;
        String breaker = "give @p minecraft:" + (obs ? "netherite_pickaxe[enchantments={\"minecraft:efficiency\":5}," : "diamond_shovel[") + "custom_data={id:\"DUNGEONBREAKER\"},"
                + "unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]] 1";
        runMaybeFlags(burst, ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform(cx, fy, cz, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .command(asw ? "item replace entity @p hotbar.0 with stick" : breaker)
                            .command(breaker)
                            .command(asw ? "item replace entity @p hotbar.3 with stick" : "effect clear @p minecraft:glowing")
                            .command(asw ? "item replace entity @p hotbar.4 with stick" : "effect clear @p minecraft:glowing")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos b : picks) {
                        m = m.fill(b.getX(), b.getY(), b.getZ(), b.getX(), b.getY(), b.getZ(), obs ? "obsidian" : "snow_block");
                    }
                    if (dig) {
                        m = m.command("fill " + snow + " minecraft:glass");
                    }
                    if (act == SameTick.Act.ATTACK) {
                        m = m.command("summon zombie " + (cx + 0.5) + " " + SURFACE_Y + " " + (cz - 1.5)
                                + " {NoAI:1b,Invulnerable:1b,Silent:1b}");
                    }
                    m.spawn(cx + 0.5, cz + 0.5, 180f, pitch).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos b : picks) {
                        if (isAir(ctx, b)) {
                            throw new AssertionError("pick " + xyz(b) + " was never built");
                        }
                    }
                    ctx.waitTicks(5);
                    boolean onIt = ctx.computeOnClient(mc -> dig
                            ? mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh
                            && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && !picks.contains(bh.getBlockPos())
                            : act != SameTick.Act.ATTACK || mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult);
                    if (!onIt) {
                        throw new AssertionError("his crosshair is not on his own target: " + ctx.computeOnClient(mc ->
                                String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType())));
                    }
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraCooldownTicks",
                            name.contains("-cd0") ? 0 : MB_COOLDOWN));
                    ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
                    java.util.function.Predicate<net.minecraft.network.protocol.Packet<?>> feature = p ->
                            p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a
                                    && picks.contains(a.getPos());
                    SameTick st = ctx.computeOnClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK || act == SameTick.Act.USE_KEY ? 3 : asw && act == SameTick.Act.USE ? 4 : asw && act == SameTick.Act.SWAP && !every ? 2 : act == SameTick.Act.DIG ? 2 : 1,
                            feature, asw ? 3 : 0, asw ? 4 : 1));
                    boolean[] closed = {false};
                    boolean click = act == SameTick.Act.CLICK;
                    try {
                        if (click) {
                            // The aura is idle under a container screen (BreakerAuraFeature, containerScreenOpen), so his
                            // click comes in the last tick his inventory is open and the burst the tick after he closes it.
                            ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc,
                                    new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
                        }
                        // configure turns Burst off, so with Burst the picks go in after it (as burstRun does).
                        autoSwapNext = asw;
                        configure(ctx, scenario, true, burst ? List.of() : picks);
                        autoSwapNext = false;
                        if (asw) {
                            ctx.runOnClient(mc -> {
                                ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraAutoSwap", true);
                                ModUnderTest.call(ModUnderTest.config(CONFIG), "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{1});
                            });
                        }
                        if (burst) {
                            ctx.runOnClient(mc -> {
                                ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraBurstMultiBreak", true);
                                setPicks(picks);
                            });
                        }
                        boolean gone = false;
                        for (int i = 0; i < (obs ? 500 : 80) && !gone; i++) {
                            if (click && i == 3) {
                                ctx.runOnClient(mc -> mc.player.closeContainer());
                            }
                            // flaghunt-1110 B: a server teleport onto his own spot (the client answers with a teleport accept)
                            // every fourth tick, or a 400 ms lag spike, in the aura's ticks.
                            if (act == SameTick.Act.TP && i % (obs ? 30 : 4) == 2) {
                                server.command("tp @p " + (cx + 0.5) + " " + SURFACE_Y + " " + (cz + 0.5) + " ~ ~"); // absolute y: ~ is the console's
                            }
                            if (name.contains("-lag") && i == 6) {
                                ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(400L));
                            }
                            ctx.waitTicks(1);
                            if (dig && i % 3 == 0) {
                                server.command("fill " + snow + " minecraft:glass replace minecraft:air");
                            }
                            gone = picks.stream().allMatch(b -> isAir(ctx, b));
                        }
                        ctx.waitTicks(20);
                        ctx.runOnClient(mc -> {
                            st.close();
                            dev.testkit.harness.MultiBreakWatch.stop();
                        });
                        closed[0] = true;
                        gone = picks.stream().allMatch(b -> isAir(ctx, b));
                        List<String> replay = dev.testkit.harness.MultiBreakWatch.violations();
                        scenario.log(name + ": " + st.report() + "; all picks gone " + gone + ", MultiBreak replay "
                                + (replay.isEmpty() ? "clean" : replay) + ", digs "
                                + dev.testkit.harness.MultiBreakWatch.digs().size());
                        // Burst flags newest Grim by design (owner exception): experimental MultiBreak cancels the extra digs of
                        // a burst that shares its tick with his action, so the picks stay; the dig reaching the wire is checked below.
                        if (every) {
                            // The decided behavior: no free tick, so no dig and no swap+dig tick; the harness fails any Grim flag.
                            if (st.done() == 0 || st.both() != 0) {
                                throw new AssertionError("scroll every tick: his swap never went in, or shared a server tick with a dig ("
                                        + st.report() + ")");
                            }
                            scenario.log(name + ": " + st.report() + "; the aura dug " + st.featureWindows() + " tick(s), picks gone " + gone);
                            return;
                        }
                        if (!gone && !(burst && dev.testkit.gametest.boss.AaFastCases.experimentalChecks())) {
                            throw new AssertionError("not every pick broke - the aura did not act");
                        }
                        if (act == SameTick.Act.TP ? st.featureWindows() == 0
                                : st.done() == 0 || st.playerWindows() == 0 || st.featureWindows() == 0) {
                            throw new AssertionError("his action or the aura's dig never reached the wire - nothing tested ("
                                    + st.report() + ")");
                        }
                        if (burst) {
                            java.util.Map<Integer, java.util.Set<BlockPos>> perWindow = new java.util.TreeMap<>();
                            for (var d : dev.testkit.harness.MultiBreakWatch.digs()) {
                                if (picks.contains(d.pos())) {
                                    perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos());
                                }
                            }
                            int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
                            List<String> other = scenario.flags().stream().filter(f -> !f.contains("MultiBreak") && !(dev.testkit.gametest.boss.AaFastCases.experimentalChecks() && f.contains("RotationBreak"))).toList();
                            scenario.log(name + ": burst most picks in one server tick " + most + " of " + picks.size()
                                    + ", per tick " + perWindow.values().stream().map(java.util.Set::size).toList()
                                    + ", other Grim lines " + other.size() + (other.isEmpty() ? "" : ": " + other));
                            if (most < 2) {
                                throw new AssertionError("Burst never put two picks in one server tick - the burst did not act");
                            }
                            if (!other.isEmpty()) {
                                throw new AssertionError("GrimAC flagged something other than MultiBreak: " + other);
                            }
                            if (act == SameTick.Act.USE || act == SameTick.Act.SWAP) {
                                if (st.both() == 0) {
                                    throw new AssertionError("no server tick carried both his " + act
                                            + " and the burst - nothing tested (" + st.report() + ")");
                                }
                            } else if (act != SameTick.Act.CLICK && st.both() != 0) {
                                throw new AssertionError("his " + act + " and the burst shared a server tick ("
                                        + st.report() + ")");
                            }
                            return;
                        }
                        if (!replay.isEmpty()) {
                            throw new AssertionError("two blocks dug in one server tick (GrimAC MultiBreak): " + replay);
                        }
                        if (dig || act == SameTick.Act.ATTACK) {
                            if (st.both() != 0) {
                                throw new AssertionError("his " + act + " and the aura's dig shared a server tick ("
                                        + st.report() + ")");
                            }
                        } else if (act != SameTick.Act.TP && !obs && !(asw && act == SameTick.Act.SWAP) && st.both() == 0) {
                            throw new AssertionError("no server tick carried both his " + act + " and the aura's dig - "
                                    + "nothing tested (" + st.report() + ")");
                        }
                    } finally {
                        if (!closed[0]) {
                            ctx.runOnClient(mc -> {
                                st.close();
                                dev.testkit.harness.MultiBreakWatch.stop();
                            });
                        }
                        ctx.runOnClient(mc -> {
                            ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraCooldownTicks", 0);
                            ModUnderTest.setIfPresent(ModUnderTest.config(CONFIG), "setBreakerAuraBurstMultiBreak", false);
                            if (dev.testkit.compat.McCompat.screen(mc) != null) {
                                mc.player.closeContainer();
                            }
                        });
                        unconfigure(ctx);
                    }
                });
    }

    /** balate-1109 walk-past cases: his keys (yaw 0 faces +z; STRAFE is W+D, so he goes +z and -x). */
    /** INTO (balatefix-1109, killer560 2026-11-09 "i still run into breaker blocks"): a two-high column straight in his sprint
     *  path, 0.75 off his line (clipped by his hitbox, missed by every walk-keeping look until too late), at sim speed 600
     *  (movement_speed 0.6), his AP3 run's geometry at 55,132-133,141. */
    private enum Walk { STRAIGHT, SPRINT, STRAFE, SPRINT_JUMP, ONE, INTO }

    /**
     * 1109-breaker-walkpast-* (balate-1109, killer560 2026-11-09: "it was very late to break the blocks"): he walks past
     * picks beside his path and off his look (two blocks to each side, at and above head height), with nothing in his
     * way. The old aura turned the body's yaw only while no movement key was down, so these waited until he stopped, and
     * most never broke. Measured per pick on the wire: the client tick it came into reach (eye to box 4.5) against its
     * first dig on MultiBreakWatch's clock; that latency is the headline. Asserted: every pick broke while he walked; his
     * path is the one his keys make (no drift off the line his keys walk); the CAMERA (getViewYRot/XRot, what he sees) never
     * moved more than 0.5 degrees in a tick (the S1 "look angle snap"); the body did turn (the aura acted); the MultiBreak
     * replay is clean; nothing was sent outside a tick; GrimAC was silent. With {@code act}, his own use, right click or
     * hotbar swap lands in the aura's ticks (SAME-TICK GRIM CASES).
     */
    private void walkPastRun(ClientGameTestContext ctx, String name, Walk walk, int cz, SameTick.Act act) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Breaker Aura is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = 120;
        int fy = SURFACE_Y - 1;
        double dx = walk == Walk.STRAFE ? -Math.sqrt(0.5) : 0;
        double dz = walk == Walk.STRAFE ? Math.sqrt(0.5) : 1;
        double nx = dz;
        double nz = -dx;
        int[] along = walk == Walk.ONE || walk == Walk.INTO ? new int[]{9} : new int[]{6, 9, 12, 15, 18};
        boolean into = walk == Walk.INTO;
        double sx = into ? 0.75 : 0.5;
        java.util.LinkedHashSet<BlockPos> set = new java.util.LinkedHashSet<>();
        if (into) {
            set.add(new BlockPos(cx + 1, SURFACE_Y + 1, cz + 9));
            set.add(new BlockPos(cx + 1, SURFACE_Y + 2, cz + 9));
        }
        for (int i = 0; i < along.length && !into; i++) {
            int side = i % 2 == 0 ? 2 : -2;
            int y = SURFACE_Y + 1 + (i % 3 == 2 ? 1 : 0);
            set.add(BlockPos.containing(cx + 0.5 + dx * along[i] + nx * side, y, cz + 0.5 + dz * along[i] + nz * side));
        }
        List<BlockPos> picks = List.copyOf(set);
        double endAlong = along[along.length - 1] + 6;
        String breaker = "give @p minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},"
                + "unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]] 1";
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform((int) Math.floor(cx + dx * 12), fy, (int) Math.floor(cz + dz * 12), 16)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .command(breaker)
                            .command(breaker)
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos b : picks) {
                        m = m.fill(b.getX(), b.getY(), b.getZ(), b.getX(), b.getY(), b.getZ(), "snow_block");
                    }
                    // Off the ground a vanilla server mines at a fifth of the speed, so snow is no longer one tick and a
                    // dig in a jump never breaks (the Dungeon Breaker breaks server-side on Hypixel either way).
                    m = m.command("attribute @p minecraft:block_break_speed base set "
                            + (walk == Walk.SPRINT_JUMP ? 6 : 1));
                    m = m.command("attribute @p minecraft:movement_speed base set " + (into ? "0.6" : "0.10"));
                    m.spawn(cx + sx, cz + 0.5, 0f, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos b : picks) {
                        if (isAir(ctx, b)) {
                            throw new AssertionError("pick " + xyz(b) + " was never built");
                        }
                    }
                    PacketWatch.start();
                    traceStart(ctx);
                    ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
                    configure(ctx, scenario, true, picks);
                    java.util.function.Predicate<net.minecraft.network.protocol.Packet<?>> feature = p ->
                            p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a
                                    && picks.contains(a.getPos());
                    SameTick st = act == null ? null : ctx.computeOnClient(mc -> SameTick.start(act,
                            act == SameTick.Act.USE_KEY ? 4 : 2, feature, 0, 1)); // right click at the held pace (4), as 1112-blink-ownbreak
                    double[] s0 = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
                    java.util.Map<BlockPos, Integer> reach = new java.util.HashMap<>();
                    float maxCamYaw = 0f;
                    float maxCamPitch = 0f;
                    double drift = 0;
                    int bumped = 0;
                    long offWalk0 = offWalkAims(ctx);
                    int turned = 0;
                    int walkEnd = 0;
                    float[] lastCam = null;
                    ctx.getInput().holdKey(options -> options.keyUp);
                    if (walk == Walk.STRAFE) {
                        ctx.getInput().holdKey(options -> options.keyRight);
                    }
                    if (walk == Walk.SPRINT || walk == Walk.SPRINT_JUMP || into) {
                        ctx.getInput().holdKey(options -> options.keySprint);
                    }
                    if (walk == Walk.SPRINT_JUMP) {
                        ctx.getInput().holdKey(options -> options.keyJump);
                    }
                    try {
                        for (int i = 0; i < 200; i++) {
                            stampBreakerAt(ctx, 0);
                            stampBreakerAt(ctx, 1);
                            ctx.waitTicks(1);
                            double[] t = ctx.computeOnClient(mc -> {
                                var p = mc.player;
                                var eye = p.getEyePosition();
                                return new double[]{dev.testkit.harness.MultiBreakWatch.ticks(), eye.x, eye.y, eye.z,
                                        p.getViewYRot(1f), p.getViewXRot(1f), p.getYRot(), p.getX(), p.getZ(),
                                        p.horizontalCollision ? 1 : 0};
                            });
                            int tick = (int) t[0];
                            for (BlockPos b : picks) {
                                if (!reach.containsKey(b)) {
                                    double ex = Math.max(Math.max(b.getX() - t[1], 0), t[1] - (b.getX() + 1));
                                    double ey = Math.max(Math.max(b.getY() - t[2], 0), t[2] - (b.getY() + 1));
                                    double ez = Math.max(Math.max(b.getZ() - t[3], 0), t[3] - (b.getZ() + 1));
                                    if (ex * ex + ey * ey + ez * ez <= 4.5 * 4.5) {
                                        reach.put(b, tick);
                                    }
                                }
                            }
                            float[] cam = {(float) t[4], (float) t[5]};
                            if (lastCam != null) {
                                maxCamYaw = Math.max(maxCamYaw, Math.abs(cam[0] - lastCam[0]));
                                maxCamPitch = Math.max(maxCamPitch, Math.abs(cam[1] - lastCam[1]));
                            }
                            lastCam = cam;
                            if (Math.abs(net.minecraft.util.Mth.wrapDegrees((float) (t[6] - t[4]))) > 1f) {
                                turned++;
                            }
                            double ox = t[7] - s0[0];
                            double oz = t[8] - s0[1];
                            drift = Math.max(drift, Math.abs(ox * nx + oz * nz));
                            if (t[9] != 0) {
                                bumped++;
                            }
                            walkEnd = tick;
                            if (ox * dx + oz * dz > endAlong) {
                                break;
                            }
                        }
                    } finally {
                        ctx.getInput().releaseKey(options -> options.keyJump);
                        ctx.getInput().releaseKey(options -> options.keySprint);
                        ctx.getInput().releaseKey(options -> options.keyRight);
                        ctx.getInput().releaseKey(options -> options.keyUp);
                        ctx.waitTicks(10);
                        ctx.runOnClient(mc -> {
                            if (st != null) {
                                st.close();
                            }
                            dev.testkit.harness.MultiBreakWatch.stop();
                        });
                        PacketWatch.stop();
                    }
                    try {
                        requireInTick(ctx, scenario);
                        java.util.Map<BlockPos, Integer> firstDig = new java.util.HashMap<>();
                        for (var d : dev.testkit.harness.MultiBreakWatch.digs()) {
                            firstDig.putIfAbsent(d.pos(), d.tick());
                        }
                        List<Integer> lat = new java.util.ArrayList<>();
                        StringBuilder per = new StringBuilder();
                        for (BlockPos b : picks) {
                            Integer r = reach.get(b);
                            Integer d = firstDig.get(b);
                            per.append(' ').append(xyz(b)).append(" reach ").append(r).append(" dig ").append(d);
                            if (r != null && d != null) {
                                lat.add(d - r);
                            }
                        }
                        List<Integer> sorted = lat.stream().sorted().toList();
                        int walked = walkEnd;
                        boolean allGone = picks.stream().allMatch(b -> isAir(ctx, b));
                        List<String> replay = dev.testkit.harness.MultiBreakWatch.violations();
                        scenario.log(String.format(Locale.ROOT, "%s: %s walk, %d pick(s), %d dug while walking (walk "
                                        + "ended tick %d), latency reach->first dig (ticks) %s, median %s, max %s; camera "
                                        + "max step yaw %.2f pitch %.2f deg; body off the view on %d tick(s); drift off "
                                        + "his line %.4f; MultiBreak replay %s; all gone %s;%s%s", name, walk, picks.size(),
                                firstDig.values().stream().filter(d -> d <= walked).count(), walkEnd, lat,
                                sorted.isEmpty() ? "-" : sorted.get(sorted.size() / 2),
                                sorted.isEmpty() ? "-" : sorted.get(sorted.size() - 1), maxCamYaw, maxCamPitch, turned,
                                drift, replay.isEmpty() ? "clean" : replay, allGone, per,
                                st == null ? "" : "; same tick: " + st.report()));
                        System.out.println("[walkpast] " + name + " latency=" + lat + " cam=" + maxCamYaw + "/"
                                + maxCamPitch + " drift=" + drift);
                        if (!allGone || lat.size() != picks.size()) {
                            throw new AssertionError("not every pick was dug as he walked past (" + lat.size() + " of "
                                    + picks.size() + ", latencies " + lat + ")");
                        }
                        if (firstDig.values().stream().anyMatch(d -> d > walked)) {
                            throw new AssertionError("a pick was dug only after he stopped walking");
                        }
                        if (sorted.get(sorted.size() - 1) > 20) {
                            throw new AssertionError("a pick waited " + sorted.get(sorted.size() - 1)
                                    + " ticks after it came into reach");
                        }
                        if (maxCamYaw > 0.5f || maxCamPitch > 0.5f) {
                            throw new AssertionError(String.format(Locale.ROOT, "the camera jumped %.2f yaw / %.2f pitch "
                                    + "in one tick while he never moved his mouse", maxCamYaw, maxCamPitch));
                        }
                        if (turned == 0) {
                            throw new AssertionError("the body never left his view - the aura never aimed");
                        }
                        long offWalk = offWalkAims(ctx) - offWalk0;
                        scenario.log(name + ": ticks against a block " + bumped + ", looks off his walk " + offWalk);
                        if (bumped > 0) {
                            throw new AssertionError("he walked into a pick on " + bumped + " tick(s) - it was in reach and "
                                    + "not broken before he reached it");
                        }
                        if (into && offWalk == 0) {
                            throw new AssertionError("no look off his walk was taken - the in-his-way rule never acted");
                        }
                        if (drift > (into ? 0.25 : 0.02)) {
                            throw new AssertionError(String.format(Locale.ROOT, "his path left the line his keys walk "
                                    + "by %.4f blocks - the aim changed his walk", drift));
                        }
                        if (!replay.isEmpty()) {
                            throw new AssertionError("two blocks dug in one server tick (GrimAC MultiBreak): " + replay);
                        }
                        if (st != null && (st.done() == 0 || st.featureWindows() == 0
                                || (act != SameTick.Act.USE_KEY && st.both() == 0))) {
                            throw new AssertionError("his " + act + " and the aura's digs never shared a server tick - "
                                    + "nothing tested (" + st.report() + ")");
                        }
                    } finally {
                        server.command("attribute @p minecraft:block_break_speed base set 1");
                        server.command("attribute @p minecraft:movement_speed base set 0.10");
                        unconfigure(ctx);
                    }
                });
    }

    /** BreakerAim's count of looks turned off his walk for a pick in his way (0 on a jar without it). */
    private static long offWalkAims(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var m = Class.forName("com.killer560.hub.dungeonextras.BreakerAim").getDeclaredMethod("offWalkAims");
                m.setAccessible(true);
                return (Long) m.invoke(null);
            } catch (ReflectiveOperationException e) {
                return 0L;
            }
        });
    }

    /** The relative yaw of 1102-breaker-aura-multibreak's look: +x by 2, +z by 1, so the ray crosses six blocks. */
    private static final float MB_YAW = (float) -Math.toDegrees(Math.atan2(2, 1));
    private static final int MB_COOLDOWN = 5;

    /**
     * 1102-breaker-aura-multibreak-on / -off (mod multibreak-1102). He stands still, looking along a flat ray that crosses
     * six blocks at eye height within 4.4 (each block's box is on the look GrimAC's RotationBreak traces, so the digs are
     * aimed without a turn), every one of them picked; Breaker Aura Cooldown {@value #MB_COOLDOWN} ticks. Multi Break ON
     * must break all six back to back - one dig per server tick (GrimAC 2.3.74 MultiBreak, replayed by
     * {@link dev.testkit.harness.MultiBreakWatch}: no two blocks between two tick packets) in six consecutive server
     * ticks, no cooldown between them; OFF the same six one per cooldown. Every block gone on the server, GrimAC silent
     * (experimental checks on in this checkout), the mod's own DigWindow counted no conflict.
     */
    private void multiBreakRun(ClientGameTestContext ctx, String name, boolean multiBreak, int cz) {
        multiBreakRun(ctx, name, multiBreak, cz, false);
    }

    /**
     * {@code menu} (automation-in-mod-screens-1126, killer560 2026-11-26: "make sure that everything related to automation
     * keeps working in our custom menus"): the mod's settings menu is opened the tick the aura is configured and stays open
     * for the whole run; every pick must still break, one a server tick, GrimAC silent, and the menu must still be up.
     */
    private void multiBreakRun(ClientGameTestContext ctx, String name, boolean multiBreak, int cz, boolean menu) {
        if (Scenario.skip(name)) {
            return;
        }
        if (menu && !dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Breaker Aura is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        boolean has = ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak());
        if (!has) {
            Scenario.skipped(name, "the mod has no Multi Break setting (gridexp-1102 removed it)");
            return;
        }
        int cx = -60;
        int fy = SURFACE_Y - 1;
        // The cells a flat ray from his eye (cx + 0.5, cz + 0.5) crosses within 4.4, at eye height (SURFACE_Y + 1).
        double dx = -Math.sin(Math.toRadians(MB_YAW));
        double dz = Math.cos(Math.toRadians(MB_YAW));
        java.util.LinkedHashSet<BlockPos> line = new java.util.LinkedHashSet<>();
        for (double t = 0.05; t <= 4.4; t += 0.01) {
            BlockPos b = BlockPos.containing(cx + 0.5 + dx * t, SURFACE_Y + 1.62, cz + 0.5 + dz * t);
            if (b.getX() != cx || b.getZ() != cz) {
                line.add(b);
            }
        }
        List<BlockPos> picks = List.copyOf(line);
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform(cx, fy, cz, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            // The breaker as the SERVER has it too (unbreakable, id and charges): a damaged shovel made
                            // the server resend the slot and the client stamp vanished for two ticks mid-run (first run).
                            .command("give @p minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},"
                                    + "unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]] 1")
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos b : picks) {
                        m = m.fill(b.getX(), b.getY(), b.getZ(), b.getX(), b.getY(), b.getZ(), "snow_block");
                    }
                    m.spawn(cx + 0.5, cz + 0.5, MB_YAW, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos b : picks) {
                        if (isAir(ctx, b)) {
                            throw new AssertionError("pick " + xyz(b) + " was never built");
                        }
                    }
                    long conflictsBefore = ctx.computeOnClient(mc -> digWindow("conflicts"));
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraCooldownTicks",
                            MB_COOLDOWN));
                    PacketWatch.start();
                    traceStart(ctx);
                    ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
                    configure(ctx, scenario, multiBreak, picks);
                    if (menu) {
                        ctx.runOnClient(mc -> ModScreenOpen.open(mc, ModScreenOpen.Which.MENU));
                    }
                    try {
                        boolean gone = false;
                        for (int i = 0; i < 80 && !gone; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                            gone = picks.stream().allMatch(b -> isAir(ctx, b));
                        }
                        ctx.waitTicks(10);
                        ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
                        PacketWatch.stop();
                        requireInTick(ctx, scenario);
                        List<dev.testkit.harness.MultiBreakWatch.Dig> digs = dev.testkit.harness.MultiBreakWatch.digs();
                        List<String> replay = dev.testkit.harness.MultiBreakWatch.violations();
                        long conflicts = ctx.computeOnClient(mc -> digWindow("conflicts")) - conflictsBefore;
                        java.util.Set<BlockPos> dug = new java.util.HashSet<>();
                        java.util.Map<Integer, java.util.Set<BlockPos>> perWindow = new java.util.TreeMap<>();
                        for (var d : digs) {
                            dug.add(d.pos());
                            perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos());
                        }
                        int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
                        // Each block's FIRST dig (a re-dig of one a loaded server had not broken yet is not the run).
                        int lastNewTick = -1;
                        int lastNewWindow = -1;
                        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
                        for (var d : digs) {
                            if (seen.add(d.pos())) {
                                lastNewTick = d.tick();
                                lastNewWindow = d.window();
                            }
                        }
                        int ticks = digs.isEmpty() ? 0 : lastNewTick - digs.get(0).tick() + 1;
                        int windows = digs.isEmpty() ? 0 : lastNewWindow - digs.get(0).window() + 1;
                        scenario.log(String.format(Locale.ROOT, "%s: Multi Break %s, cooldown %d: %d pick(s) %s, %d dig(s) "
                                        + "on %d block(s), all gone %s, first to last dig %d client tick(s) / %d server "
                                        + "tick(s), most blocks in one server tick %d, MultiBreak replay %s, mod DigWindow "
                                        + "conflicts %d, digs (tick/window) %s", name, multiBreak ? "ON" : "off",
                                MB_COOLDOWN, picks.size(), picks.stream().map(BreakerAuraTests::xyz).toList(),
                                digs.size(), dug.size(), gone, ticks, windows, most, replay.isEmpty() ? "clean" : replay,
                                conflicts, digs.stream().map(d -> d.tick() + "/" + d.window()).toList()));
                        System.out.println("[multibreak] " + name + " blocks=" + dug.size() + " ticks=" + ticks
                                + " windows=" + windows + " most=" + most);
                        if (picks.size() < 5) {
                            throw new AssertionError("the ray crossed only " + picks.size() + " blocks - not a run");
                        }
                        if (menu) {
                            String shown = ctx.computeOnClient(ModScreenOpen::shown);
                            scenario.log(name + ": screen at the end " + shown);
                            if (!"ModScreen".equals(shown)) {
                                throw new AssertionError("the settings menu did not stay open: " + shown);
                            }
                        }
                        if (!gone || !dug.containsAll(picks)) {
                            throw new AssertionError("not every pick broke (gone " + gone + ", dug " + dug.size() + " of "
                                    + picks.size() + ")");
                        }
                        if (!replay.isEmpty() || most > 1) {
                            throw new AssertionError("two blocks dug in one server tick (GrimAC MultiBreak): " + replay);
                        }
                        if (conflicts != 0) {
                            throw new AssertionError("the mod's DigWindow counted " + conflicts + " conflict(s)");
                        }
                        if (multiBreak && windows != picks.size()) {
                            throw new AssertionError("Multi Break ON: " + picks.size() + " blocks took " + windows
                                    + " server ticks (want one a tick, back to back)");
                        }
                        if (!multiBreak && windows < (picks.size() - 1) * MB_COOLDOWN) {
                            throw new AssertionError("Multi Break off: " + picks.size() + " blocks in " + windows
                                    + " server ticks - the cooldown of " + MB_COOLDOWN + " was not kept");
                        }
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraCooldownTicks",
                                0));
                        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(CONFIG),
                                "setBreakerAuraMultiBreak", true));
                        unconfigure(ctx);
                        if (menu) {
                            ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
                        }
                    }
                });
    }

    /**
     * 1102-breaker-aura-burst (mod multibreak-1102 Burst Multi Break, owner exception 2026-11-02, default OFF, labeled
     * "flags newest Grim"): the same six picks on his look ray as 1102-breaker-aura-multibreak, Multi Break and Burst Multi
     * Break ON. All six must be dug in ONE server tick (MultiBreakWatch) and all gone. GrimAC lines are accepted only from
     * MultiBreak* (the check the setting's label names) - at least one, proving the anticheat saw the burst - and none from
     * any other check. {@code offLook} (breaker3-1110, owner 2026-11-10: "that burst should be the old one that was
     * perfect"): six picks round him, behind and beside, none on his look - the old burst digs them all on the first tick
     * without turning him; experimental GrimAC's RotationBreak (an unaimed dig) is accepted there too, nothing else.
     */
    private void burstRun(ClientGameTestContext ctx, String name, int cz, boolean offLook) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        boolean has = ctx.computeOnClient(mc -> {
            try {
                ModUnderTest.config(CONFIG).getClass().getDeclaredMethod("setBreakerAuraBurstMultiBreak", boolean.class);
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            }
        });
        if (!has) {
            Scenario.skipped(name, "the mod has no Burst Multi Break setting");
            return;
        }
        int cx = -60;
        int fy = SURFACE_Y - 1;
        double dx = -Math.sin(Math.toRadians(MB_YAW));
        double dz = Math.cos(Math.toRadians(MB_YAW));
        java.util.LinkedHashSet<BlockPos> line = new java.util.LinkedHashSet<>();
        for (double t = 0.05; t <= 4.4; t += 0.01) {
            BlockPos b = BlockPos.containing(cx + 0.5 + dx * t, SURFACE_Y + 1.62, cz + 0.5 + dz * t);
            if (b.getX() != cx || b.getZ() != cz) {
                line.add(b);
            }
        }
        List<BlockPos> picks = offLook ? List.of(new BlockPos(cx - 2, SURFACE_Y, cz), new BlockPos(cx - 2, SURFACE_Y + 1, cz + 1),
                new BlockPos(cx - 1, SURFACE_Y + 1, cz - 2), new BlockPos(cx + 1, SURFACE_Y, cz - 2),
                new BlockPos(cx, SURFACE_Y + 2, cz - 2), new BlockPos(cx - 1, SURFACE_Y, cz + 2)) : List.copyOf(line);
        Scenario.runExpectingFlags(ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform(cx, fy, cz, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .command("give @p minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},"
                                    + "unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]] 1")
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos b : picks) {
                        m = m.fill(b.getX(), b.getY(), b.getZ(), b.getX(), b.getY(), b.getZ(), "snow_block");
                    }
                    m.spawn(cx + 0.5, cz + 0.5, MB_YAW, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos b : picks) {
                        if (isAir(ctx, b)) {
                            throw new AssertionError("pick " + xyz(b) + " was never built");
                        }
                    }
                    PacketWatch.start();
                    traceStart(ctx);
                    ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
                    // Picks go in once the aura runs (configure's own wait would otherwise break them unwatched).
                    configure(ctx, scenario, true, List.of());
                    float[] look0 = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                    ctx.runOnClient(mc -> {
                        ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraBurstMultiBreak", true);
                        setPicks(picks);
                    });
                    try {
                        if (ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(CONFIG),
                                "isBreakerAuraMultiBreak"))) {
                            throw new AssertionError("Burst on left Legit Multi Break on: the two must be one or the other");
                        }
                        boolean gone = false;
                        float turned = 0f;
                        long conf0 = ctx.computeOnClient(mc -> digWindow("conflicts"));
                        long burst0 = ctx.computeOnClient(mc -> digWindow("burstConflicts"));
                        for (int i = 0; i < 200 && !gone; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                            float[] l = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                            turned = Math.max(turned, Math.max(Math.abs(l[0] - look0[0]), Math.abs(l[1] - look0[1])));
                            gone = picks.stream().allMatch(b -> isAir(ctx, b));
                        }
                        ctx.waitTicks(10);
                        ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
                        PacketWatch.stop();
                        requireInTick(ctx, scenario);
                        List<dev.testkit.harness.MultiBreakWatch.Dig> digs = dev.testkit.harness.MultiBreakWatch.digs();
                        java.util.Map<Integer, java.util.Set<BlockPos>> perWindow = new java.util.TreeMap<>();
                        for (var d : digs) {
                            perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos());
                        }
                        int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
                        List<String> flags = scenario.flags();
                        boolean exp = dev.testkit.gametest.boss.AaFastCases.experimentalChecks();
                        List<String> other = flags.stream().filter(f -> !f.contains("MultiBreak")
                                && !(offLook && exp && f.contains("RotationBreak"))).toList();
                        long multi = flags.stream().filter(f -> f.contains("MultiBreak")).count();
                        scenario.log(String.format(Locale.ROOT, "%s: Burst Multi Break ON: %d dig(s), most blocks in one"
                                        + " server tick %d of %d picks, all gone %s; GrimAC MultiBreak lines %d (accepted),"
                                        + " other lines %d%s; body turned at most %.1f deg", name, digs.size(), most, picks.size(), gone,
                                multi, other.size(), other.isEmpty() ? "" : ": " + other, turned));
                        System.out.println("[multibreak] " + name + " blocks=" + picks.size() + " mostInOneTick=" + most
                                + " multiBreakLines=" + multi + " otherLines=" + other.size());
                        if (!gone && !(offLook && exp)) { // the unaimed burst: experimental Grim may cancel digs (flags by design)
                            throw new AssertionError("not every pick broke");
                        }
                        if (most != picks.size()) {
                            throw new AssertionError("the burst put " + most + " of " + picks.size()
                                    + " blocks in one server tick, want all");
                        }
                        // la-digwindow-1126: the burst is the owner's choice, so DigWindow counts it as burst and never
                        // warns ("two digs in one server tick" filled his 11-24..26 logs, 379 lines, all Burst).
                        long conf = ctx.computeOnClient(mc -> digWindow("conflicts")) - conf0;
                        long burstConf = ctx.computeOnClient(mc -> digWindow("burstConflicts")) - burst0;
                        scenario.log(name + ": DigWindow real conflicts " + conf + " (each one a WARN), burst " + burstConf);
                        if (conf != 0 || burstConf < 1) {
                            throw new AssertionError("DigWindow counted " + conf + " real conflict(s) and " + burstConf
                                    + " burst one(s) for a burst of " + most + " in one tick (want 0 and at least 1)");
                        }
                        if (offLook && turned > 0.01f) {
                            throw new AssertionError("the burst turned his body " + turned + " deg; the old burst never aims");
                        }
                        if (!other.isEmpty()) {
                            throw new AssertionError("GrimAC flagged something other than MultiBreak: " + other);
                        }
                        if (multi == 0 && dev.testkit.gametest.boss.AaFastCases.experimentalChecks()) {
                            throw new AssertionError("no MultiBreak line - is this checkout's experimental-checks on?");
                        }
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(CONFIG),
                                "setBreakerAuraBurstMultiBreak", false));
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1206-breaker-triggerbot: Triggerbot ON breaks a picked block only while the crosshair is on it. One pick on the look ray,
     * one in reach beside him: only the first goes, the look never turns, the other stays; OFF, the other breaks as before.
     * The switch also survives a save and a load.
     */
    private void triggerbotRun(ClientGameTestContext ctx) {
        String name = "1206-breaker-triggerbot";
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Triggerbot is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        int cx = -60;
        int cz = 150;
        double dx = -Math.sin(Math.toRadians(MB_YAW));
        double dz = Math.cos(Math.toRadians(MB_YAW));
        BlockPos looked = null;
        for (double t = 1.5; t <= 4.4 && looked == null; t += 0.01) {
            BlockPos b = BlockPos.containing(cx + 0.5 + dx * t, SURFACE_Y + 1.62, cz + 0.5 + dz * t);
            if (b.getX() != cx || b.getZ() != cz) {
                looked = b;
            }
        }
        BlockPos beside = new BlockPos(cx - 2, SURFACE_Y, cz);
        BlockPos pickLooked = looked;
        List<BlockPos> picks = List.of(pickLooked, beside);
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap m = TestMap.on(server)
                            .platform(cx, SURFACE_Y - 1, cz, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .command("give @p minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},"
                                    + "unbreakable={},lore=[{text:\"Charges: 5000/5000\",italic:false}]] 1")
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos b : picks) {
                        m = m.fill(b.getX(), b.getY(), b.getZ(), b.getX(), b.getY(), b.getZ(), "snow_block");
                    }
                    m.spawn(cx + 0.5, cz + 0.5, MB_YAW, 0f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    PacketWatch.start();
                    configure(ctx, scenario, false, List.of());
                    float[] look0 = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                    ctx.runOnClient(mc -> {
                        ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraTriggerbot", true);
                        setPicks(picks);
                    });
                    try {
                        float turned = 0f;
                        boolean gone = false;
                        for (int i = 0; i < 120 && !gone; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                            float[] l = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
                            turned = Math.max(turned, Math.max(Math.abs(l[0] - look0[0]), Math.abs(l[1] - look0[1])));
                            gone = isAir(ctx, pickLooked);
                        }
                        for (int i = 0; i < 40; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                        }
                        boolean besideKept = !isAir(ctx, beside);
                        scenario.log(name + ": ON: looked pick gone " + gone + ", side pick kept " + besideKept
                                + ", body turned at most " + turned + " deg");
                        if (!gone) {
                            throw new AssertionError("the pick under the crosshair was not broken");
                        }
                        if (!besideKept) {
                            throw new AssertionError("Triggerbot broke a pick the crosshair was not on");
                        }
                        if (turned > 0.01f) {
                            throw new AssertionError("Triggerbot turned the body " + turned + " deg");
                        }
                        String saved = ctx.computeOnClient(mc -> {
                            try {
                                Object cfg = ModUnderTest.config(CONFIG);
                                cfg.getClass().getMethod("save").invoke(cfg);
                                Class.forName(CONFIG).getMethod("load").invoke(null);
                                return ModUnderTest.getBoolean(ModUnderTest.config(CONFIG), "isBreakerAuraTriggerbotRaw")
                                        ? "" : "Triggerbot did not survive save + load";
                            } catch (ReflectiveOperationException e) {
                                return "reflection failed: " + e;
                            }
                        });
                        if (!saved.isEmpty()) {
                            throw new AssertionError(saved);
                        }
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraTriggerbot", false));
                        boolean offGone = false;
                        for (int i = 0; i < 200 && !offGone; i++) {
                            stampBreaker(ctx);
                            ctx.waitTicks(1);
                            offGone = isAir(ctx, beside);
                        }
                        PacketWatch.stop();
                        if (!offGone) {
                            throw new AssertionError("Triggerbot OFF: the side pick was never broken (old behavior lost)");
                        }
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(CONFIG),
                                "setBreakerAuraTriggerbot", false));
                        unconfigure(ctx);
                    }
                });
    }

    /**
     * 1110-breaker-multibreak-migrate (breaker3-1110): Legit Multi Break and Burst are one or the other. A saved file from
     * before with both on loads as Burst only, Multi Break alone as Legit, and each setter turns the other off; both keys
     * save and load. His real file is put back afterwards.
     */
    private void multiBreakMigrate(ClientGameTestContext ctx) {
        String name = "1110-breaker-multibreak-migrate";
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "legit jar (Burst Multi Break is cheat-only)");
            return;
        }
        ModUnderTest.require(MOD_ID);
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server).platform(-60, SURFACE_Y - 1, -170, 3).survival()
                        .spawn(-59.5, -169.5, 0f).build(),
                (server, scenario) -> {
                    String r = ctx.computeOnClient(mc -> {
                        try {
                            Class<?> type = Class.forName(CONFIG);
                            java.lang.reflect.Field f = type.getDeclaredField("CONFIG_PATH");
                            f.setAccessible(true);
                            java.nio.file.Path path = (java.nio.file.Path) f.get(null);
                            byte[] keep = java.nio.file.Files.exists(path) ? java.nio.file.Files.readAllBytes(path) : null;
                            StringBuilder out = new StringBuilder();
                            try {
                                String[][] rows = {
                                        {"{\"breakerAuraMultiBreak\":true,\"breakerAuraMultiBreakDefaulted\":true,\"breakerAuraBurstMultiBreak\":true}", "false", "true"},
                                        {"{\"breakerAuraMultiBreak\":true,\"breakerAuraMultiBreakDefaulted\":true,\"breakerAuraBurstMultiBreak\":false}", "true", "false"},
                                        {"{\"breakerAuraMultiBreak\":false,\"breakerAuraMultiBreakDefaulted\":true,\"breakerAuraBurstMultiBreak\":true}", "false", "true"}};
                                java.nio.file.Files.createDirectories(path.getParent());
                                for (String[] row : rows) {
                                    java.nio.file.Files.writeString(path, row[0]);
                                    type.getMethod("load").invoke(null);
                                    Object cfg = ModUnderTest.config(CONFIG);
                                    String got = ModUnderTest.getBoolean(cfg, "isBreakerAuraMultiBreak") + ","
                                            + ModUnderTest.getBoolean(cfg, "isBreakerAuraBurstMultiBreakRaw");
                                    if (!got.equals(row[1] + "," + row[2])) {
                                        out.append("file ").append(row[0]).append(" loaded legit,burst=").append(got)
                                                .append(" want ").append(row[1]).append(",").append(row[2]).append("; ");
                                    }
                                }
                                Object cfg = ModUnderTest.config(CONFIG);
                                ModUnderTest.set(cfg, "setBreakerAuraMultiBreak", true);
                                if (ModUnderTest.getBoolean(cfg, "isBreakerAuraBurstMultiBreakRaw")) {
                                    out.append("Legit on left Burst on; ");
                                }
                                ModUnderTest.set(cfg, "setBreakerAuraBurstMultiBreak", true);
                                if (ModUnderTest.getBoolean(cfg, "isBreakerAuraMultiBreak")) {
                                    out.append("Burst on left Legit on; ");
                                }
                                cfg.getClass().getMethod("save").invoke(cfg);
                                type.getMethod("load").invoke(null);
                                cfg = ModUnderTest.config(CONFIG);
                                if (ModUnderTest.getBoolean(cfg, "isBreakerAuraMultiBreak")
                                        || !ModUnderTest.getBoolean(cfg, "isBreakerAuraBurstMultiBreakRaw")) {
                                    out.append("Burst did not survive save + load; ");
                                }
                            } finally {
                                if (keep != null) {
                                    java.nio.file.Files.write(path, keep);
                                } else {
                                    java.nio.file.Files.deleteIfExists(path);
                                }
                                type.getMethod("load").invoke(null);
                            }
                            return out.toString();
                        } catch (ReflectiveOperationException | java.io.IOException e) {
                            return "reflection/IO failed: " + e;
                        }
                    });
                    scenario.log(name + ": " + (r.isEmpty() ? "3 saved files load as wanted, setters exclusive, Burst saves"
                            : r));
                    if (!r.isEmpty()) {
                        throw new AssertionError(r);
                    }
                });
    }

    /** The mod's util/DigWindow counter, or 0 on a jar without it. */
    private static long digWindow(String counter) {
        try {
            return ((Number) ModUnderTest.staticCall("com.killer560.hub.util.DigWindow", counter)).longValue();
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Starts {@link PacketTrace} on the client thread, beside {@code PacketWatch.start()}. */
    private static void traceStart(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> PacketTrace.start());
    }

    /**
     * Stops the trace and requires that nothing went out between a tick's {@code client_tick_end} and the next tick
     * (hotbar-select-rest-1016). A held-item change, dig or swing there is GrimAC "Post" whenever a transaction answer
     * happens to follow it, so a clean Grim run alone does not prove the order.
     */
    private static void requireInTick(ClientGameTestContext ctx, Scenario scenario) {
        ctx.runOnClient(mc -> PacketTrace.stop());
        List<String> outside = PacketTrace.sentOutsideTick();
        scenario.log("sent outside a tick: " + (outside.isEmpty() ? "nothing" : outside));
        if (!outside.isEmpty()) {
            throw new AssertionError("sent outside a tick (after its client_tick_end, before the next tick): " + outside);
        }
    }

    /**
     * 63 (hotbar-select-rest-1016): AUTO SWAP. The breaker in slot 2, a stick in his hand (slot 0), Auto Swap and Swap
     * Back on, two picks beside him in reach. The aura must swap to slot 2 (util/HotbarSelect, inside the tick), break
     * both picks no earlier than a tick after the swap, and once nothing is left in reach for the Swap Back idle time
     * swap back to slot 0. Proven by the trace: one set_carried_item to the breaker before any dig, none in a dig's
     * tick, at most one per tick (BadPacketsA), the slot back on 0 at the end, nothing sent outside a tick. GrimAC silent.
     */
    private void autoSwap(ClientGameTestContext ctx) {
        String name = "63-breaker-aura-autoswap";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        int fy = SURFACE_Y - 1;
        List<BlockPos> picks = List.of(new BlockPos(SWAP_CX, SURFACE_Y, SWAP_CZ + 2),
                new BlockPos(SWAP_CX + 1, SURFACE_Y + 1, SWAP_CZ - 2));
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap map = TestMap.on(server)
                            .platform(SWAP_CX, fy, SWAP_CZ, 6)
                            .catchFloor(120)
                            .survival()
                            .clearInventory()
                            .give("stick", 1)
                            .command("item replace entity @p hotbar.2 with minecraft:diamond_shovel")
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos p : picks) {
                        map.fill(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), "snow_block");
                    }
                    map.spawn(SWAP_CX + 0.5, SWAP_CZ + 0.5, -90f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    for (BlockPos p : picks) {
                        if (isAir(ctx, p)) {
                            throw new AssertionError("block " + xyz(p) + " was never built - nothing to measure");
                        }
                    }
                    boolean ready = ctx.computeOnClient(mc -> mc.player.getInventory().getItem(2).getItem()
                            == net.minecraft.world.item.Items.DIAMOND_SHOVEL
                            && mc.player.getInventory().getItem(0).getItem() == net.minecraft.world.item.Items.STICK);
                    if (!ready) {
                        throw new AssertionError("the stick (slot 0) and the shovel (slot 2) never reached the client");
                    }
                    ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                    ctx.waitTicks(3);
                    // Picks only once the aura is running (configure would otherwise break them in its 5-tick wait).
                    configure(ctx, scenario, true, List.of());
                    ctx.runOnClient(mc -> {
                        // configure() stamped the stick in slot 0 as a breaker; it is the thing he holds, not one.
                        ItemStack stick = mc.player.getInventory().getItem(0);
                        stick.remove(DataComponents.CUSTOM_DATA);
                        stick.remove(DataComponents.LORE);
                        mc.player.getInventory().setSelectedSlot(0);
                        Object cfg = ModUnderTest.config(CONFIG);
                        ModUnderTest.set(cfg, "setBreakerAuraAutoSwap", true);
                        ModUnderTest.set(cfg, "setBreakerAuraSwapBack", true);
                        ModUnderTest.call(cfg, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{4});
                        ModUnderTest.call(cfg, "setBreakerAuraSwapBackIdleTicks", new Class<?>[]{int.class},
                                new Object[]{20});
                    });
                    PacketWatch.start();
                    traceStart(ctx);
                    try {
                        stampBreakerAt(ctx, 2);
                        ctx.runOnClient(mc -> setPicks(picks));
                        for (int i = 0; i < 60; i++) {
                            stampBreakerAt(ctx, 2);
                            ctx.waitTicks(1);
                        }
                        PacketWatch.stop();
                        int finalSlot = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
                        requireInTick(ctx, scenario);
                        int gone = 0;
                        for (BlockPos p : picks) {
                            if (isAir(ctx, p)) {
                                gone++;
                            }
                        }
                        int swaps = PacketTrace.sent("set_carried_item");
                        int firstSwap = -1;
                        int firstDig = -1;
                        List<Integer> shared = new java.util.ArrayList<>();
                        for (int t = 0; t < PacketTrace.tickCount(); t++) {
                            List<String> out = PacketTrace.sentOn(t);
                            boolean swap = out.contains("set_carried_item");
                            boolean dig = out.contains("player_action");
                            if (swap && firstSwap < 0) {
                                firstSwap = t;
                            }
                            if (dig && firstDig < 0) {
                                firstDig = t;
                            }
                            if (swap && dig) {
                                shared.add(t);
                            }
                        }
                        scenario.log(String.format(Locale.ROOT, "auto swap: %d set_carried_item (first in bucket %d), "
                                        + "first dig in bucket %d, %d of %d picks broken, %d dig(s), slot at the end %d",
                                swaps, firstSwap, firstDig, gone, picks.size(), PacketWatch.totalBreaks(), finalSlot));
                        if (PacketWatch.totalBreaks() == 0 || gone != picks.size()) {
                            throw new AssertionError("the picks were not broken (" + gone + " of " + picks.size()
                                    + ", " + PacketWatch.totalBreaks() + " dig(s)) - nothing measured");
                        }
                        if (swaps < 2 || firstSwap < 0 || firstSwap >= firstDig) {
                            throw new AssertionError("want the swap to the breaker before the first dig and the swap "
                                    + "back after: " + swaps + " set_carried_item, first in bucket " + firstSwap
                                    + ", first dig in bucket " + firstDig);
                        }
                        if (!shared.isEmpty()) {
                            throw new AssertionError("a dig went out in the same tick as a swap, buckets " + shared);
                        }
                        if (PacketTrace.maxPerTick("set_carried_item") > 1) {
                            throw new AssertionError("a slot went out twice in one tick (BadPacketsA)");
                        }
                        if (finalSlot != 0) {
                            throw new AssertionError("Swap Back left him on slot " + finalSlot + ", want 0");
                        }
                        scenario.log("63 PASS: swapped to the breaker, broke both picks, swapped back to slot 0");
                    } finally {
                        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setBreakerAuraAutoSwap",
                                false));
                        unconfigure(ctx);
                    }
                });
    }

    /** {@link #stampBreaker} for the item in {@code slot}, leaving the held slot alone. */
    private void stampBreakerAt(ClientGameTestContext ctx, int slot) {
        ctx.runOnClient(mc -> {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (stack.isEmpty()) {
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("id", "DUNGEONBREAKER");
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            stack.set(DataComponents.LORE, new ItemLore(
                    List.of(Component.literal("Charges: 5000/5000"))));
        });
    }

    /**
     * Make the held shovel look like a Hypixel Dungeon Breaker <b>to the client</b>.
     *
     * <p>The module reads the item off the client's own inventory to decide whether it holds a breaker and
     * how many charges are left, so stamping the components client-side is enough and needs no guesses
     * about command-syntax for components. The server neither needs nor gets them: it only ever sees the
     * break packets, which is exactly the traffic under test.
     */
    private void stampBreaker(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            ItemStack stack = mc.player.getInventory().getItem(0);
            if (stack.isEmpty() || autoSwapNext) { // Auto Swap: slot 0 stays his plain stick; the real breaker (slot 1) carries its own components
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("id", "DUNGEONBREAKER");
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            stack.set(DataComponents.LORE, new ItemLore(
                    List.of(Component.literal("Charges: 5000/5000"))));
        });
    }

    /** How much of the corridor is still there, counted client-side - so it counts confirmed breaks. */
    private int countWall(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int standing = 0;
            for (int x = WALL_FROM_X; x <= WALL_TO_X; x++) {
                for (int y = SURFACE_Y; y <= SURFACE_Y + 1; y++) {
                    for (int z = WALL_Z1; z <= WALL_Z2; z++) {
                        if (!mc.level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                            standing++;
                        }
                    }
                }
            }
            return standing;
        });
    }
}
