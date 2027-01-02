package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McPackets;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Auto Debuff over whole M7 P5 spawns. He stands where a debuffer stacks (2.5 blocks from the spawn on each axis, his floor 8
 * below it), the flame burst starts the 100-tick countdown, and a still ender dragon is put in a few ticks after its end, as
 * Hypixel's comes. The bow is a real one: only a drawn shot makes an arrow.
 * <ul>
 *   <li>1222-autodebuff-sight: the wand is used once, on the dragon, never before it is there.</li>
 *   <li>1222-autodebuff-draw: three or more shots drawn 8 ticks or longer, and their arrows are where the dragon appears.</li>
 *   <li>1222-autodebuff-mage-fight: both, then left clicks with a Hyperion and Wither Impact between them.</li>
 *   <li>1222-autodebuff-early: the dragon is there before the countdown ends.</li>
 *   <li>837-boss-grim-autodebuff-swap (Wither Dragons on, Mage Melee After off: nothing after the spray), 1213-boss-autodebuff-wdoff
 *   (Wither Dragons off, a Dark Claymore: left clicks only), 1222-autodebuff-healer-flay (the whip every 10 ticks).</li>
 *   <li>1222-autodebuff-walk: 44 blocks from the spot at Speed 400, a step on the way: there with time for two shots, then as ever.
 *   -walk-round: lava lies across the straight line. -walk-keys: his own key takes over in the middle of it.</li>
 *   <li>1222-autodebuff-ping-40 / -100 / -200 / -spike: -walk with that much more round trip (the spike: 40 ms, and 300 ms from 12
 *   ticks before the spawn on). The wand's use reaches the server a round trip and a tick or two after the dragon.</li>
 *   <li>1222-autodebuff-walk-next: Red lives on; he hits it, leaves in time and is at Orange first.</li>
 *   <li>1222-autodebuff-two-dragons: Orange counts down beside Red, the split pair: he stays until Red is dead, then runs over and
 *   sprays Orange late.</li>
 *   <li>1223-autodebuff-split-change: he is the solo Healer and half way through his first shot at Red when Orange's burst makes that
 *   one his: he lets go, runs over and does Orange; Red appears behind him and gets nothing.</li>
 *   <li>1223-autodebuff-no-show: Red never comes; he waits for it a moment, then goes to Orange and is there first.</li>
 *   <li>1223-autodebuff-knockback: something hits him on the way and again 12 ticks before the spawn: he goes on, or back to the spot.</li>
 *   <li>1222-autodebuff-respawn: Red is gone without a death the client saw and counts down again: a second jump and spray.</li>
 *   <li>1222-autodebuff-no-wand: shots, no jump, nothing used in the wand's place, and the hits.</li>
 *   <li>1222-autodebuff-keys: W walks him where his camera looks while his body is held on the shots.</li>
 *   <li>1222-same-autodebuff-use / -attack: his click every third tick, and in the very tick each thing the feature does is due (see
 *   {@link #aim}). Never in one server tick with the feature's, his own uses keep his look, and the spray goes in the first
 *   tick he leaves it. -swap: his number key in the tick of a release, of the spray and of a hit; his slot stays for a while.</li>
 *   <li>1222-same-autodebuff-click: his inventory opened a tick behind a shot, then again over the spawn: nothing of the feature
 *   goes out while it is open, and the spray goes once it is closed.</li>
 *   <li>1222-same-autodebuff-tp: server teleports all through it, in every tick until two things of the feature's were due beside an answer
 *   (its gate lets only a swap go in such a tick), and one just before the spawn.</li>
 *   <li>1222-same-autodebuff-walk-use / -attack / -swap / -click / -tp: the same on the way there.</li>
 *   <li>1223-autodebuff-no-mana: the server refuses the first spray for want of mana: another half a second later.</li>
 *   <li>1223-autodebuff-cooldown: the only Mage, his wand ready again after 31 ticks. The server refuses the first spray on cooldown for
 *   2 s: the second goes half a second before those are over, the third as soon as the wand is ready.</li>
 *   <li>1223-autodebuff-ragnarock: he picks his Ragnarock Axe and clicks it twice in the middle of the shots. The first click is refused,
 *   and the bow is back half a second after his pick; the second casts, and the axe stays in hand for its 66 ticks, past the spawn.</li>
 *   <li>1223-autodebuff-no-weapon / -no-whip: a Mage and a Healer with nothing to hit with: the spray, one chat line, and his look is his.</li>
 *   <li>1223-autodebuff-his-slot: a hotbar key of his at the dragon keeps his slot in hand for half a second, and he has it back
 *   once the dragon is dead.</li>
 *   <li>1223-autodebuff-dead: he dies in the middle of the shots: nothing goes out and his look is his until he is revived.</li>
 *   <li>1223-autodebuff-human / -next / -mage / -healer and 1223-same-autodebuff-human-...: the same with Human Mode on. Every look goes
 *   out as a hand turns it, in whole mouse counts, he sets off once he faces the way, and he stands beside the spot, never on it.</li>
 *   <li>1223-autodebuff-players: four players stand on his straight way, the last right in front of the spot, and he runs through them
 *       in time; 1223-same-autodebuff-rod: Mask Swap throws its Phoenix rod in the middle of a draw, and once with 12 ticks between
 *       its steps during the hits, and the debuff goes on after both</li>
 *   <li>1223-autodebuff-draw-ping-40, -200: 1222-autodebuff-draw with ping: the server's answer to a shot comes behind the next draw's
 *       use, and that draw goes on all the same.</li>
 *   <li>1223-autodebuff-iced: Orange is there already, iced by somebody else, and he is 55 blocks off: a Mage goes to it and hits it.</li>
 *   <li>1223-autodebuff-high: the dragon's feet are out of the wand's reach by less than a jump: he jumps again and sprays.</li>
 *   <li>1223-autodebuff-leap: he arrives by teleport in the dragon's own tick: the spray a tick or two later, not after the gate's six.</li>
 *   <li>1223-autodebuff-late: his run ends in the last ticks before the spawn: the jump the run took from him still comes.</li>
 *   <li>1223-autodebuff-own-menu: the mod's own menu is open from the start: the run, the shots, the spray and the hits as without it.</li>
 *   <li>1223-autodebuff-chat: the chat open from 14 ticks before the spawn: nothing goes out until it is closed.</li>
 *   <li>1223-autodebuff-menu-dead: the dragon dies under his open inventory: his look is let go after he has closed it.</li>
 *   <li>1223-autodebuff-charge: the same with Blink Charge banking his ticks: the look at the dragon goes out all the same.</li>
 *   <li>1223-autodebuff-follow, -human-follow: Red flies 12 blocks through its box: he stays under it in one run, hitting all the way.</li>
 * </ul>
 * GrimAC silent in all of them (the session's verdict), on default and on experimental checks.
 */
final class AutoDebuff1222Cases {
    private static boolean wall;
    private static volatile int blockClicks;

    private static final String AD = "autodebuff.AutoDebuffConfig";
    private static final String AD_FEATURE = "autodebuff.AutoDebuffFeature";
    private static final String WD = "witherdragons.WitherDragonsConfig";
    private static final String WD_FEATURE = "witherdragons.WitherDragonsFeature";

    private enum Kind {
        SIGHT, DRAW, MAGE, EARLY, SPRAY_ONLY, CLAYMORE, HEALER, TWO_DRAGONS, RESPAWN, NO_WAND, NO_MANA, HIS_SLOT, DEAD, KEYS, WALK, WALK_ROUND, WALK_KEYS, KNOCKED, PLAYERS, WALK_NEXT, SPLIT, NO_SHOW, ROD,
        COOLDOWN, RAG, NO_WEAPON, NO_WHIP, ICED, HIGH, LEAP, LATE, OWN_MENU, CHAT, MENU_DEAD, CHARGE, FOLLOW, GOES, OTHER;

        /** He starts away from the spot. */
        boolean way() { return this == WALK || this == WALK_ROUND || this == WALK_KEYS || this == KNOCKED || this == PLAYERS || this == LATE || this == OWN_MENU; }

        /** In the room with the way, whether he starts at its other end or not. */
        boolean hall() { return way() || leaps() || this == FOLLOW; }

        /** He comes to the spot by teleport, with the dragon. */
        boolean leaps() { return this == LEAP || this == CHARGE; }

        /** Walk To Dragon starts off. */
        boolean still() { return this == ICED || leaps() || this == LATE || goes(); }

        /** Walk To Dragon stays off, and he goes to Orange himself while the split's dragon is Red: from living Red, or from the start. */
        boolean goes() { return this == GOES || this == OTHER; }

        boolean two() { return this == TWO_DRAGONS || this == WALK_NEXT || this == GOES || toOrange(); }

        /** Orange is the only dragon he does. */
        boolean toOrange() { return this == SPLIT || this == NO_SHOW || this == ICED || this == OTHER; }

        /** Both spawn, Orange a while behind Red, and he does only Orange. */
        boolean pair() { return this == SPLIT || this == OTHER; }

        boolean healer() { return this == HEALER || pair() || this == NO_WHIP || this == FOLLOW; }

        /** Shots are part of it. */
        boolean shoots() { return this != SIGHT && this != DEAD && this != RAG && this != ICED && !leaps() && this != LATE && this != CHAT; }

        /** Nothing to hit the dragon with. */
        boolean bare() { return this == NO_WEAPON || this == NO_WHIP; }

        /** Its dragon stays this long. */
        int ticks() { return this == RAG || this == COOLDOWN ? 75 : this == FOLLOW ? 60 : this == CHARGE ? 30 : 45; } // Blink Charge's banked ticks are not counted
    }

    /** What the feature is about to do in a client tick. A swap to the bow or the weapon shares its tick with the first use. */
    private enum Due { BOW, DRAW, RELEASE, JUMP, WAND, SPRAY, WEAPON, HIT }

    private static final Identifier AHEAD = Identifier.parse("testkit:autodebuff_ahead");
    private static boolean hooked;
    /** START_CLIENT_TICK ahead of every mod's handler, while a case with an aimed click runs. */
    private static volatile Consumer<Minecraft> ahead;

    /** Red's and Orange's: his block's x, z, and the dragon's spawn x, z. */
    private static final int[][] SPOTS = {{27, 57, 27, 59}, {82, 58, 85, 56}};
    private static final int FLOOR = 6;
    /** Where the others stand on his straight way to Red's spot, the last one right in front of it: x, feet, z. */
    private static final double[][] CROWD = {{25.38, 5, 25.7}, {26.11, 5, 36.7}, {26.83, 5, 47.5}, {27.35, 6, 55.3}};
    private static final String MASK = "maskinvincibility.MaskInvincibilityConfig";
    private static final String PARTY = "leapmenu.PartyTracker";
    private static final String BLINK = "blink.BlinkConfig";
    private static final String CHARGE = "blink.BlinkCharge";
    private static final String DRAGON = "witherdragons.WitherDragon";

    private AutoDebuff1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1222-autodebuff-sight", c -> run(c, Kind.SIGHT, null));
        s.test("1222-autodebuff-draw", c -> run(c, Kind.DRAW, null));
        s.test("1222-autodebuff-mage-fight", c -> run(c, Kind.MAGE, null));
        s.test("1222-autodebuff-early", c -> run(c, Kind.EARLY, null));
        s.test("837-boss-grim-autodebuff-swap", c -> run(c, Kind.SPRAY_ONLY, null));
        s.test("1213-boss-autodebuff-wdoff", c -> run(c, Kind.CLAYMORE, null));
        s.test("1222-autodebuff-healer-flay", c -> run(c, Kind.HEALER, null));
        s.test("1222-autodebuff-two-dragons", c -> run(c, Kind.TWO_DRAGONS, null));
        s.test("1222-autodebuff-respawn", c -> run(c, Kind.RESPAWN, null));
        s.test("1222-autodebuff-no-wand", c -> run(c, Kind.NO_WAND, null));
        s.test("1222-autodebuff-keys", c -> run(c, Kind.KEYS, null));
        s.test("1222-same-autodebuff-use", c -> run(c, Kind.MAGE, SameTick.Act.USE_KEY));
        // A wall under his view and a click every third tick, each one a block click: the shots still have to go.
        s.test("0101-same-autodebuff-blockuse", c -> {
            wall = true;
            blockClicks = 0;
            try {
                run(c, Kind.MAGE, SameTick.Act.USE_KEY);
            } finally {
                wall = false;
            }
            c.check(blockClicks >= 5, "only " + blockClicks + " of his clicks were at a block (nothing tested)");
        });
        s.test("1222-same-autodebuff-attack", c -> run(c, Kind.MAGE, SameTick.Act.ATTACK));
        s.test("1222-same-autodebuff-swap", c -> run(c, Kind.MAGE, SameTick.Act.SWAP));
        s.test("1222-same-autodebuff-click", c -> run(c, Kind.MAGE, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1222-same-autodebuff-tp", c -> run(c, Kind.MAGE, SameTick.Act.TP));
        s.test("1222-autodebuff-walk", c -> run(c, Kind.WALK, null));
        for (int ms : new int[]{40, 100, 200}) {
            s.test("1222-autodebuff-ping-" + ms, c -> lagged(c, Kind.WALK, ms, 0));
        }
        s.test("1231-autodebuff-slow-mana", c -> lagged(c, Kind.NO_MANA, 600, 0));
        s.test("1222-autodebuff-ping-spike", c -> lagged(c, Kind.WALK, 40, 300));
        s.test("1223-autodebuff-draw-ping-40", c -> lagged(c, Kind.DRAW, 40, 0));
        s.test("1223-autodebuff-draw-ping-200", c -> lagged(c, Kind.DRAW, 200, 0));
        s.test("1222-autodebuff-walk-round", c -> run(c, Kind.WALK_ROUND, null));
        s.test("1222-autodebuff-walk-keys", c -> run(c, Kind.WALK_KEYS, null));
        s.test("1222-autodebuff-walk-next", c -> run(c, Kind.WALK_NEXT, null));
        s.test("1222-same-autodebuff-walk-use", c -> run(c, Kind.WALK, SameTick.Act.USE_KEY));
        s.test("1222-same-autodebuff-walk-attack", c -> run(c, Kind.WALK, SameTick.Act.ATTACK));
        s.test("1222-same-autodebuff-walk-swap", c -> run(c, Kind.WALK, SameTick.Act.SWAP));
        s.test("1222-same-autodebuff-walk-click", c -> run(c, Kind.WALK, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1222-same-autodebuff-walk-tp", c -> run(c, Kind.WALK, SameTick.Act.TP));
        s.test("1223-autodebuff-no-mana", c -> run(c, Kind.NO_MANA, null));
        s.test("1223-autodebuff-cooldown", c -> run(c, Kind.COOLDOWN, null));
        s.test("1223-autodebuff-ragnarock", c -> run(c, Kind.RAG, null));
        s.test("1223-autodebuff-no-weapon", c -> run(c, Kind.NO_WEAPON, null));
        s.test("1223-autodebuff-no-whip", c -> run(c, Kind.NO_WHIP, null));
        s.test("1223-autodebuff-his-slot", c -> run(c, Kind.HIS_SLOT, null));
        s.test("1223-autodebuff-dead", c -> run(c, Kind.DEAD, null));
        s.test("1223-autodebuff-split-change", c -> run(c, Kind.SPLIT, null));
        s.test("1223-autodebuff-no-show", c -> run(c, Kind.NO_SHOW, null));
        s.test("1223-autodebuff-knockback", c -> run(c, Kind.KNOCKED, null));
        s.test("1223-autodebuff-players", c -> run(c, Kind.PLAYERS, null));
        s.test("1223-same-autodebuff-rod", c -> run(c, Kind.ROD, null));
        s.test("1223-autodebuff-iced", c -> run(c, Kind.ICED, null));
        s.test("1223-autodebuff-high", c -> run(c, Kind.HIGH, null));
        s.test("1223-autodebuff-leap", c -> run(c, Kind.LEAP, null));
        s.test("1223-autodebuff-late", c -> run(c, Kind.LATE, null));
        s.test("1223-autodebuff-own-menu", c -> run(c, Kind.OWN_MENU, null));
        s.test("1223-autodebuff-chat", c -> run(c, Kind.CHAT, null));
        s.test("1223-autodebuff-menu-dead", c -> run(c, Kind.MENU_DEAD, null));
        s.test("1223-autodebuff-charge", c -> run(c, Kind.CHARGE, null));
        s.test("1223-autodebuff-follow", c -> run(c, Kind.FOLLOW, null));
        s.test("1223-autodebuff-goes", c -> run(c, Kind.GOES, null));
        s.test("1223-autodebuff-his-dragon", c -> run(c, Kind.OTHER, null));
        s.test("1223-autodebuff-human-goes", c -> human(c, Kind.GOES, null));
        s.test("1223-autodebuff-human-follow", c -> human(c, Kind.FOLLOW, null));
        s.test("1223-autodebuff-human-ragnarock", c -> human(c, Kind.RAG, null));
        s.test("1223-autodebuff-human-keys", c -> human(c, Kind.KEYS, null));
        s.test("1223-autodebuff-human-walk-keys", c -> human(c, Kind.WALK_KEYS, null));
        s.test("1223-autodebuff-human", c -> human(c, Kind.WALK, null));
        s.test("1223-autodebuff-human-next", c -> human(c, Kind.WALK_NEXT, null));
        s.test("1223-autodebuff-human-mage", c -> human(c, Kind.MAGE, null));
        s.test("1223-autodebuff-human-healer", c -> human(c, Kind.HEALER, null));
        s.test("1223-same-autodebuff-human-use", c -> human(c, Kind.MAGE, SameTick.Act.USE_KEY));
        s.test("1223-same-autodebuff-human-attack", c -> human(c, Kind.MAGE, SameTick.Act.ATTACK));
        s.test("1223-same-autodebuff-human-swap", c -> human(c, Kind.MAGE, SameTick.Act.SWAP));
        s.test("1223-same-autodebuff-human-click", c -> human(c, Kind.MAGE, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1223-same-autodebuff-human-tp", c -> human(c, Kind.MAGE, SameTick.Act.TP));
        s.test("1223-same-autodebuff-human-walk-use", c -> human(c, Kind.WALK, SameTick.Act.USE_KEY));
        s.test("1223-same-autodebuff-human-walk-attack", c -> human(c, Kind.WALK, SameTick.Act.ATTACK));
        s.test("1223-same-autodebuff-human-walk-swap", c -> human(c, Kind.WALK, SameTick.Act.SWAP));
        s.test("1223-same-autodebuff-human-walk-click", c -> human(c, Kind.WALK, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1223-same-autodebuff-human-walk-tp", c -> human(c, Kind.WALK, SameTick.Act.TP));
    }

    private static final String HAND = "autodebuff.DebuffHand";

    private static int num(String cls, String field) {
        return (Integer) Mod.staticField(cls, field);
    }

    /** Human Mode is on for this case. */
    private static boolean human;

    private static void human(Session c, Kind kind, SameTick.Act act) throws Exception {
        human = true;
        try {
            run(c, kind, act);
        } finally {
            human = false;
        }
    }

    /** One use of the feature's: ticks the dragon has been there (-1: it is not), and how the server's look and his eye are to it. */
    private record Use(int left, int age, double angle, double blocks) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s, %.0f deg, %.2f blocks", age >= 0 ? "age " + age : "no dragon, " + left + " to go",
                    angle, blocks);
        }
    }

    /** What went out, read as each packet is handed to the connection, split into the feature's and his by who called. */
    private static final class Wire {
        private final List<String> log = new ArrayList<>();
        private final List<Use> sprays = new ArrayList<>();
        private final List<Use> hits = new ArrayList<>();
        private final List<Integer> draws = new ArrayList<>();
        private final List<Integer> weaponAt = new ArrayList<>();
        private final List<String> whileOpen = new ArrayList<>();
        private final List<String> shared = new ArrayList<>();
        /** His uses that carried another look than his camera's. */
        private final List<String> strayLooks = new ArrayList<>();
        private int bowUses, weaponUses, swings, jumps, hisTicks;
        private final int shots0 = shots();
        private int releases;
        private int now;
        private int drawFrom = -1;
        /** The dragon he is on: ticks since the client had it, and the arrows in its body's place right then. */
        private int dragonId = -1;
        private int age = -1;
        private int arrows;
        private int arrowsBefore;
        /** Ticks that were left when he was first at each spot, and how he got there. */
        private final int[] thereAt = {-99, -99};
        private int releasedAt = -1;
        /** The client's game time ran on while the server's stood still: the most ticks its next time packet took back. */
        private long clock, stall;
        /** Ticks the server is behind the client since the start, and the most of them either way. */
        private long behind, outOfStep;
        /** Human Mode: the stand it drew for each spot, as blocks off the spot's middle. */
        private final Vec3[] stands = new Vec3[2];
        /** How far from it he was when each dragon came. */
        private final List<Double> offStand = new ArrayList<>();
        /** Of the looks between two ticks, his own acts and teleports apart: the largest turns, and those off the mouse's grid. */
        private float yawMost, pitchMost;
        private int turns, offGrid;
        private final List<String> offTurns = new ArrayList<>();
        /** The body's yaw when the first walking key went out. */
        private float setOff = Float.NaN;
        /** His hotbar key's (or his axe's click's) tick, the ticks his slot stayed in hand after it, and those after the refused click. */
        private int hisKey = -1, hisKept, refusedKept;
        /** Late ticks of a dragon he has nothing to hit with, or of his own way between the two, and those his look was held in. */
        private int late, lateHeld;
        /** Hits from the second dragon's spawn on. */
        private int hitsLater;
        /** Where the client's log was at the start. */
        private long log0;
        private int walked, sprinted, inLava;
        /** The spot whose spawning dragon the arrows are for, and the hits he took with their red flash still on. */
        private int place, knocks, hurt;
        /** The others whose bodies he ran through. */
        private final java.util.Set<String> touched = new java.util.TreeSet<>();
        /** The mask swaps' rods, and the hits there had been by the second. */
        private int rods, hitsByRod;
        /** Client ticks one of his screens has been open for, and the looks that went out behind the first of them. */
        private int openFor, lookOpen;
        /** From him to the dragon, flat, by now; the runs there had been at the start; the most ticks Blink Charge had banked. */
        private double flat = -1;
        private int runs0, banked;
        /** The tick the second dragon is put in, 0 before its burst: while Red lives the priority dragon's countdown is not Orange's. */
        private int secondAt;
        /** The most slot changes one client tick sent. Not PacketTrace's count: its tick starts behind the mod's START handlers. */
        private int slots, slotsInTick;
        /** The server's tick right behind each summon. */
        private final List<Integer> cameAt = new ArrayList<>();
        private float yaw, pitch;
        /** His camera, which stays where it was at the start. */
        private float camYaw, camPitch;
        /** His click in the inventory, in ticks behind the last shot. */
        private int clickAfter = -1;
        private final List<String> window = new ArrayList<>();
        private boolean winHis, winOurs, movedSinceEnd, echoNext, jump;
        /** What was due at the running client tick's START (aimed clicks only), whether his click was queued then, and who acted in it. */
        private Due due;
        private boolean pressed, tickHis, tickOurs, swaps;
        /** Per Due, the ticks his click was in while it was due. */
        private final int[] met = new int[Due.values().length];
        /** Ticks the spray was due in with neither his click nor the spray. */
        private int idle;
        /** Ticks with a teleport's answer, those of them something of the feature's was due in, and those with his acts, clicks and answers on the way to the spot. */
        private int answers, answersDue, onWay;
        private boolean winAnswer, tickAnswer;
        private Consumer<Packet<?>> was;
        private boolean installed;

        void install() {
            camYaw = yaw = Minecraft.getInstance().player.getYRot();
            camPitch = pitch = Minecraft.getInstance().player.getXRot();
            was = PacketTrace.tap;
            installed = true;
            PacketTrace.tap = p -> {
                if (was != null) was.accept(p);
                any(p);
            };
        }

        void uninstall() {
            if (!installed) return;
            installed = false;
            PacketTrace.tap = was;
        }

        /** SameTick's question; it marks his own injections itself, and asks before {@link #any} has seen the packet. */
        synchronized boolean ours(Packet<?> p) {
            if (p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM
                    && shots() - shots0 > releases) {
                return true; // vanilla sends it, later in the tick the feature let the key go
            }
            return action(p) && StackWalker.getInstance().walk(s -> s.anyMatch(f -> f.getClassName().equals(Mod.ROOT + AD_FEATURE)));
        }

        private static boolean action(Packet<?> p) {
            String id = p.type().id().getPath();
            return p instanceof ServerboundUseItemPacket || p instanceof ServerboundSetCarriedItemPacket || McPackets.isSwing(p)
                    || p instanceof ServerboundPlayerActionPacket || id.equals("use_item_on") || id.equals("attack") || id.equals("interact");
        }

        private synchronized void any(Packet<?> p) {
            boolean echo = echoNext && p instanceof ServerboundMovePlayerPacket;
            echoNext = p instanceof ServerboundAcceptTeleportationPacket;
            winAnswer |= echoNext;
            tickAnswer |= echoNext;
            window.add(p.type().id().getPath());
            if (p instanceof ServerboundSetCarriedItemPacket) slotsInTick = Math.max(slotsInTick, ++slots);
            if (p instanceof ServerboundUseItemPacket && Minecraft.getInstance().player.getInventory().getSelectedSlot() == 6 && ++rods == 2) hitsByRod = hits.size();
            if (p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket) {
                if (clickAfter < 0 && releasedAt >= 0) clickAfter = now - releasedAt;
                onWay += thereAt[0] == -99 ? 1 : 0;
            }
            boolean vanillaRelease = p instanceof ServerboundPlayerActionPacket a
                    && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM && !ours(p); // the draw a menu of his ended
            if (vanillaRelease) drawFrom = -1;
            if (action(p) && !vanillaRelease) {
                boolean ours = ours(p);
                winOurs |= ours;
                winHis |= !ours;
                tickOurs |= ours;
                tickHis |= !ours;
                window.set(window.size() - 1, window.get(window.size() - 1) + (ours ? "(F)" : "(P)"));
                if (ours) feature(p);
                else if (p instanceof ServerboundUseItemPacket u && (Math.abs(Mth.wrapDegrees(McPackets.useItemYRot(u) - camYaw)) > 1f || Math.abs(McPackets.useItemXRot(u) - camPitch) > 1f)) {
                    strayLooks.add(String.format(Locale.ROOT, "%.1f/%.1f", McPackets.useItemYRot(u), McPackets.useItemXRot(u)));
                }
            }
            if (p instanceof ServerboundPlayerInputPacket in && Float.isNaN(setOff)
                    && (in.input().forward() || in.input().backward() || in.input().left() || in.input().right())) {
                setOff = Minecraft.getInstance().player.getYRot();
            }
            if (p instanceof ServerboundPlayerInputPacket in && in.input().jump() && !jump) {
                jump = true;
                jumps++;
            } else if (p instanceof ServerboundPlayerInputPacket in && !in.input().jump()) {
                jump = false;
            }
            if (p instanceof ServerboundMovePlayerPacket m) {
                if (!echo && !winHis) turned(Mth.wrapDegrees(m.getYRot(yaw) - yaw), m.getXRot(pitch) - pitch);
                lookOpen += !echo && openFor > 0 && containerUp(Minecraft.getInstance()) && (m.getYRot(yaw) != yaw || m.getXRot(pitch) != pitch) ? 1 : 0;
                yaw = m.getYRot(yaw);
                pitch = m.getXRot(pitch);
                if (!echo) movedSinceEnd = true;
            }
            if (p instanceof ServerboundMovePlayerPacket && !echo || p instanceof ServerboundClientTickEndPacket && !movedSinceEnd) {
                hisTicks += winHis ? 1 : 0;
                if (winHis && winOurs) shared.add(String.join(" ", window));
                onWay += (winHis || winAnswer) && thereAt[0] == -99 && left() <= 100 ? 1 : 0;
                winHis = winOurs = winAnswer = false;
                window.clear();
            }
            if (p instanceof ServerboundClientTickEndPacket) {
                movedSinceEnd = false;
                slots = 0;
                now++;
                if (due != null) {
                    // With a bow drawn vanilla drops his click, and a slot he picks goes out a tick later: there it only has to have been pressed.
                    if (due == Due.JUMP || due == Due.RELEASE || swaps ? pressed : tickHis) met[due.ordinal()]++;
                    else if (due == Due.SPRAY && !tickOurs) idle++;
                }
                answers += tickAnswer ? 1 : 0;
                answersDue += tickAnswer && due != null ? 1 : 0;
                due = null;
                pressed = tickHis = tickOurs = tickAnswer = false;
                Minecraft mc = Minecraft.getInstance();
                long late = clock == 0 ? 0 : clock - mc.level.getGameTime();
                stall = Math.max(stall, late);
                behind += late;
                outOfStep = Math.max(outOfStep, Math.abs(behind));
                clock = mc.level.getGameTime() + 1;
                EnderDragon d = dragon(mc);
                openFor = containerUp(mc) ? openFor + 1 : 0;
                flat = d == null ? flat : Math.hypot(d.getX() - mc.player.getX(), d.getZ() - mc.player.getZ());
                if (d == null) {
                    age = -1;
                    arrowsBefore = left() <= 1 ? Math.max(arrowsBefore, arrows(mc)) : arrows(mc); // the test's dragon may come late
                } else if (d.getId() != dragonId) {
                    dragonId = d.getId();
                    age = 0;
                    arrows = Math.max(arrows, Math.max(arrowsBefore, arrows(mc))); // the server takes the ones that hit it at once
                } else {
                    age++;
                    if (place == 1 && secondAt > 0) arrowsBefore = now < secondAt ? arrows(mc) : Math.max(arrowsBefore, arrows(mc)); // Red lives on till then
                }
                for (int i = 0; i < thereAt.length; i++) {
                    if (thereAt[i] == -99 && Math.hypot(mc.player.getX() - SPOTS[i][0] - 0.5, mc.player.getZ() - SPOTS[i][1] - 0.5) < (human ? 1.7 : 1)) {
                        thereAt[i] = i == 1 && secondAt > 0 ? secondAt - now : left();
                    }
                }
                if (human) {
                    Vec3 stand = (Vec3) Mod.staticCall(HAND, "stand");
                    for (int i = 0; i < stands.length; i++) {
                        Vec3 off = stand.subtract(SPOTS[i][0] + 0.5, FLOOR, SPOTS[i][1] + 0.5);
                        if (off.length() < 2 && (i == 0 || secondAt > 0)) stands[i] = off;
                    }
                    if (age == 0) offStand.add(Math.hypot(mc.player.getX() - stand.x, mc.player.getZ() - stand.z));
                }
                if (hisKey >= 0 && hisKept == now - hisKey - 1 && mc.player.getInventory().getSelectedSlot() == 4) hisKept++;
                inLava += mc.player.isInLava() ? 1 : 0;
            }
        }

        private void turned(float dYaw, float dPitch) {
            yawMost = Math.max(yawMost, Math.abs(dYaw));
            pitchMost = Math.max(pitchMost, Math.abs(dPitch));
            double count = mouseCount();
            if (dYaw == 0 && dPitch == 0) return;
            turns++;
            // straight up his mouse stops in the middle of a count, as vanilla has it
            if (Math.abs(dYaw / count - Math.rint(dYaw / count)) > 0.02 || Math.abs(dPitch / count - Math.rint(dPitch / count)) > 0.02 && Math.abs(pitch + dPitch) < 90) {
                offGrid++;
                offTurns.add(String.format(Locale.ROOT, "%d: %.3f/%.3f by %.3f/%.3f counts", now, yaw, pitch, dYaw / count, dPitch / count));
            }
        }

        /** Arrows in the place the dragon's body takes. */
        private int arrows(Minecraft mc) {
            int x = SPOTS[place][2];
            int z = SPOTS[place][3];
            return mc.level.getEntitiesOfClass(AbstractArrow.class, new AABB(x - 8, 13, z - 8, x + 8, 23, z + 8)).size();
        }

        private void feature(Packet<?> p) {
            Minecraft mc = Minecraft.getInstance();
            int slot = mc.player.getInventory().getSelectedSlot();
            String what;
            if (p instanceof ServerboundSetCarriedItemPacket s) {
                what = "slot " + s.getSlot();
            } else if (p instanceof ServerboundPlayerActionPacket) {
                releases++;
                releasedAt = now;
                what = "release";
                if (drawFrom >= 0) draws.add(now - drawFrom);
                drawFrom = -1;
            } else if (p instanceof ServerboundUseItemPacket) {
                what = "use " + slot;
                if (slot == 1) {
                    bowUses++;
                    drawFrom = now;
                } else if (slot == 2) {
                    sprays.add(use(mc));
                } else {
                    weaponUses++;
                    weaponAt.add(now);
                    hits.add(use(mc));
                }
            } else {
                swings++;
                what = "swing " + slot;
                hits.add(use(mc));
            }
            hitsLater += secondAt > 0 && now >= secondAt && slot == 3 ? 1 : 0;
            if (log.size() < 400) log.add(now + " " + what);
            if (containerUp(mc)) whileOpen.add(what);
        }

        private Use use(Minecraft mc) {
            EnderDragon d = dragon(mc);
            Vec3 feet = d == null ? null : d.position();
            Vec3 to = d == null ? Vec3.ZERO : feet.add(0, 1.5, 0).subtract(mc.player.getEyePosition()).normalize();
            return new Use(left(), d == null ? -1 : Math.max(0, d.getId() == dragonId ? age + 1 : 0),
                    Math.toDegrees(Math.acos(Mth.clamp(Vec3.directionFromRotation(pitch, yaw).dot(to), -1, 1))),
                    d == null ? -1 : mc.player.getEyePosition().distanceTo(feet));
        }

        synchronized int sent() {
            return log.size();
        }

        synchronized String last() {
            return String.join(", ", log.subList(Math.max(0, log.size() - 30), log.size()));
        }
    }

    /** The feature's own count of shots; a jar from before it had one has none. */
    private static int shots() {
        try {
            return (Integer) Mod.staticCall(AD_FEATURE, "shots");
        } catch (AssertionError | RuntimeException e) {
            return 0;
        }
    }

    /** The living dragon, the newest of two. */
    private static EnderDragon dragon(Minecraft mc) {
        EnderDragon newest = null;
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof EnderDragon d && !d.isRemoved() && !d.isDeadOrDying() && (newest == null || d.getId() > newest.getId())) newest = d;
        }
        return newest;
    }

    private static boolean containerUp(Minecraft mc) {
        return McCompat.screen(mc) instanceof AbstractContainerScreen<?> || McCompat.screen(mc) instanceof ChatScreen
                || mc.player.containerMenu != mc.player.inventoryMenu;
    }

    /** Ticks until the priority dragon spawns, -1 once its countdown is over, 999 with none. */
    private static int left() {
        Object d = Mod.staticCall(WD_FEATURE, "priorityDragon");
        String state = d == null ? "" : String.valueOf(Mod.call(d, "state"));
        return state.equals("SPAWNING") ? (Integer) Mod.call(d, "timeToSpawn") : state.equals("ALIVE") ? -1 : 999;
    }

    /** What the feature does in the tick that starts now unless his click holds it, in its own order (AutoDebuffFeature.tick). */
    private static Due due(Minecraft mc, Wire w) {
        int to = Math.max(0, left());
        int slot = mc.player.getInventory().getSelectedSlot();
        int tick = num(AD_FEATURE, "ticks") + 1;
        boolean drawing = (Boolean) Mod.staticField(AD_FEATURE, "drawing");
        Object red = Mod.staticCall(WD_FEATURE, "priorityDragon");
        EnderDragon d = red == null ? null : (EnderDragon) Mod.staticCall(WD_FEATURE, "entityOf", red);
        if (to > (human ? num(HAND, "prefireFrom") : 48) || !drawing && mc.player.isUsingItem()) return null;
        // Once his click was in the jump's tick, what is due beside the jump counts.
        if (d == null && to <= (human ? num(HAND, "jumpLead") : 6) && !(Boolean) Mod.staticField(AD_FEATURE, "jumped") && mc.player.onGround()
                && w.met[Due.JUMP.ordinal()] == 0) return Due.JUMP;
        if (drawing) return d != null || to <= num(AD_FEATURE, "releaseAt") ? Due.RELEASE : null;
        if (human && tick < num(HAND, "freeAt")) return null;
        if (d == null) {
            int shots = to - (human ? num(HAND, "lastRelease") : 4);
            return shots >= 8 ? nextDraw(shots) <= 0 ? null : slot == 1 ? Due.DRAW : Due.BOW : slot == 2 ? null : Due.WAND;
        }
        if (w.sprays.isEmpty()) {
            boolean reacted = !human || num(AD_FEATURE, "entityId") == d.getId() && tick - num(AD_FEATURE, "seenTick") >= num(HAND, "reaction");
            return slot != 2 ? Due.WAND : reacted && heardOn(mc, d) ? Due.SPRAY : null;
        }
        return slot != 3 ? Due.WEAPON : heardOn(mc, d) && tick >= Math.min(num(AD_FEATURE, "nextSwing"), num(AD_FEATURE, "nextUse")) ? Due.HIT : null;
    }

    private static int nextDraw(int left) {
        try {
            return (Integer) Mod.staticCall(AD_FEATURE, "nextDraw", left, Mod.staticCall(HAND, "gap"));
        } catch (AssertionError | RuntimeException e) {
            return (Integer) Mod.staticCall(AD_FEATURE, "nextDraw", left); // a jar without Human Mode
        }
    }

    /** The look the server has is as near to the dragon as the feature wants it before it clicks. */
    private static boolean heardOn(Minecraft mc, EnderDragon d) {
        float[] heard = (float[]) Mod.staticCall("util.RightClick", "heardLook");
        Vec3 at = d.position().add(0, ((Number) Mod.staticField(AD_FEATURE, "AIM_UP")).doubleValue(), 0);
        if (human) at = (Vec3) Mod.staticCall(HAND, "aim", at);
        double slack = ((Number) (human ? Mod.staticCall(HAND, "slack") : Mod.staticField(AD_FEATURE, "LOOK_SLACK"))).doubleValue();
        return heard != null && Vec3.directionFromRotation(heard[1], heard[0]).dot(at.subtract(mc.player.getEyePosition()).normalize())
                >= Math.cos(Math.toRadians(slack));
    }

    /** His number key only where a packet of the feature's would go out ahead of it; each one keeps his slot in hand for 10 ticks. */
    private static boolean meets(SameTick.Act act, Due due) {
        return act != SameTick.Act.SWAP || due == Due.RELEASE || due == Due.SPRAY || due == Due.HIT;
    }

    /**
     * His click in the first tick each {@link Due} comes up in: pressed at that tick's START ahead of the mod, which sees it queued as
     * it sees a press between two ticks. Not foretold at the END before: a countdown value that comes twice or never makes it miss.
     */
    private static void aim(SameTick st, SameTick.Act act, Wire w) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(AHEAD, Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(AHEAD, mc -> {
                Consumer<Minecraft> a = ahead;
                if (a != null && mc.player != null) a.accept(mc);
            });
        }
        boolean[] now = {false};
        st.forceWhen(() -> now[0]);
        w.swaps = act == SameTick.Act.SWAP;
        ahead = mc -> {
            KeyMapping key = act == SameTick.Act.ATTACK ? mc.options.keyAttack : mc.options.keyUse;
            w.due = due(mc, w);
            if (wall) { // his own rhythm alone: a click put into each due tick would move the ticks the stall lives in
                if ((Boolean) Mod.staticCall("util.ActionGate", "hisClickQueued", key) && mc.hitResult != null
                        && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) blockClicks++;
                return;
            }
            if (act == SameTick.Act.TP) return;
            if (w.swaps) {
                if (w.due != null && meets(act, w.due) && w.met[w.due.ordinal()] == 0) {
                    KeyMapping.click(mc.options.keyHotbarSlots[mc.player.getInventory().getSelectedSlot() == 4 ? 5 : 4].getDefaultKey());
                }
                w.pressed = (Boolean) Mod.staticCall("util.ActionGate", "hisAttackOrSwapQueued", mc);
                return;
            }
            // One of his every-third clicks may be queued for this tick already: it is the aimed one then.
            if (w.due != null && w.met[w.due.ordinal()] == 0 && !(Boolean) Mod.staticCall("util.ActionGate", "hisClickQueued", key)) {
                now[0] = true;
                st.injectNow(mc);
                now[0] = false;
            }
            w.pressed = (Boolean) Mod.staticCall("util.ActionGate", "hisClickQueued", key);
        };
    }

    private static String room(int[] spot) {
        return "fill " + (spot[0] - 7) + " " + (FLOOR - 1) + " " + (spot[1] - 7) + " " + (spot[0] + 7) + " " + (FLOOR + 28) + " " + (spot[1] + 7) + " ";
    }

    /** The way to Red's spot (its floor one lower until a step 8 blocks before it), or the one from there to Orange's, cut out
     *  of a block of stone set first: the test world is a sea floor, and its water would run in. */
    private static void way(Session c, Kind kind, boolean back) {
        String with = back ? " stone" : " air";
        if (kind.two()) {
            c.server().command("fill 21 3 49 57 34 66 stone");
            c.server().command("fill 58 3 49 93 34 66 stone");
        } else {
            c.server().command("fill 21 3 7 37 34 64 stone");
        }
        if (kind.two()) {
            c.server().command("fill 22 6 50 92 33 65" + with);
            c.server().command("fill 38 5 50 74 5 65" + with);
        } else {
            c.server().command("fill 22 6 8 36 33 63" + with);
            c.server().command("fill 22 5 8 36 5 48" + with);
            c.server().command("fill 22 4 28 32 4 32" + (kind == Kind.WALK_ROUND && !back ? " lava" : " stone"));
        }
    }

    private static String chunks(Kind kind, int[] spot) {
        return kind.two() ? "21 49 93 66" : kind.hall() ? "21 7 37 64" : chunks(spot);
    }

    private static String chunks(int[] spot) {
        return (spot[0] - 8) + " " + (spot[1] - 8) + " " + (spot[0] + 8) + " " + (spot[1] + 8);
    }

    private static void stand(Session c, int[] spot) {
        SameTickGapCases.onPlatform(c, spot[0] + 0.5, FLOOR, spot[1] + 0.5, new BlockPos(spot[0], FLOOR - 1, spot[1]));
    }

    /** M7 P5 as the mod reads it, him as {@code cls} (tab list) on the floor of a high room around each stack spot: the test world
     *  is solid rock down here, and a shot climbs 14 blocks. Bow in slot 1, wand in 2, weapon in 3, sticks in 4 and 5. */
    private static void arena(Session c, Kind kind, String cls, String weapon, int[][] spots) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(M7)");
        c.waitUntil("DungeonState M7", mc -> "M7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        HxKit.selfClass(c, cls);
        c.server().command("forceload add " + chunks(kind, spots[0]));
        c.server().sync(20);
        if (kind.two() || kind.hall()) {
            way(c, kind, false);
            c.server().command("attribute @p minecraft:movement_speed base set 0.40");
        } else {
            c.server().command(room(spots[0]) + "stone hollow");
        }
        c.server().command("kill @e[type=minecraft:ender_dragon]"); // an earlier case's would be taken for this one's
        c.server().command("clear @a");
        for (String e : new String[]{"resistance 120 4", "instant_health 1 10", "saturation 120 0", "night_vision 120 0"}) {
            c.server().command("effect give @a minecraft:" + e + " true");
        }
        c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
        c.server().command("item replace entity @a hotbar.2 with blaze_rod[custom_data={id:\"ICE_SPRAY_WAND\"}]");
        c.server().command("item replace entity @a hotbar.3 with iron_sword[custom_data={id:\"" + weapon + "\"}]");
        c.server().command("item replace entity @a inventory.0 with arrow 64");
        HxKit.built(c);
        if (kind.way() || kind.leaps()) {
            SameTickGapCases.onPlatform(c, 24.5, 5, 12.5, new BlockPos(24, 4, 12));
        } else {
            stand(c, spots[kind == Kind.OTHER ? 1 : 0]);
        }
        SameTickCases.sticks(c);
        c.waitUntil("in P5 with the bow, the wand and arrows", mc -> mc.player.getInventory().getItem(1).is(net.minecraft.world.item.Items.BOW)
                && mc.player.getInventory().getItem(2).is(net.minecraft.world.item.Items.BLAZE_ROD)
                && mc.player.getInventory().getItem(9).is(net.minecraft.world.item.Items.ARROW)
                && (Boolean) Mod.staticCall("witherdragons.P5State", "inP5") && dragon(mc) == null, 200);
    }

    private static void burst(Session c, int[] spot) {
        c.server().command("particle minecraft:flame " + spot[2] + ".0 19.0 " + spot[3] + ".0 2 3 2 0 20 force @a");
    }

    private static void summon(Session c, Wire w, int[] spot) { summon(c, w, spot, 14.0); }

    private static void summon(Session c, Wire w, int[] spot, double y) {
        c.server().command("summon minecraft:ender_dragon " + spot[2] + ".0 " + y + " " + spot[3] + ".0 {NoAI:1b,Silent:1b,Tags:[\"tkdebuff\"]}");
        w.cameAt.add(c.hx().call("server.tick").getAsInt());
    }

    /** Milliseconds of round trip added for this case, and from 12 ticks before the spawn on. */
    private static int lagMs, spikeMs;

    private static void lagged(Session c, Kind kind, int ms, int spike) throws Exception {
        lagMs = ms;
        spikeMs = spike;
        c.onClient(mc -> {
            Latency.install(ms);
            return null;
        });
        try {
            run(c, kind, null);
        } finally {
            lagMs = spikeMs = 0;
            c.onClient(mc -> {
                Latency.remove();
                return null;
            });
            c.ctx().waitTicks(10);
        }
    }

    /** Ticks the test server stood still in the last try, and whether this run had a dragon yet. */
    private static long stalled, outOfStep;
    private static boolean warm;

    /** Again when the test server stood still in it, at most twice: the PC was busy, and the anticheat's clock and the arrows'
     *  flight then say nothing about the feature. */
    private static void run(Session c, Kind kind, SameTick.Act act) throws Exception {
        for (int tries = 1; ; tries++) {
            stalled = outOfStep = 0;
            AssertionError red = null;
            try {
                once(c, kind, act);
            } catch (AssertionError e) {
                red = e;
            }
            // The server counts a draw, a cooldown and a trip in its own ticks, and moves the arrows in them.
            List<String> said = red == null ? List.of() : List.of(red.getMessage().split("; "));
            boolean shots = !said.isEmpty() && said.stream().allMatch(m -> m.contains("want more shots") || m.contains("arrows where the dragon appears"));
            boolean times = !said.isEmpty() && said.stream().allMatch(m -> java.util.stream.Stream.of("want more shots", "arrows where the dragon appears",
                    " spray(s), got ", "a spray later than ", "the wand reached the server late").anyMatch(m::contains));
            if (stalled <= 8 && !(shots && outOfStep > 0 || times && outOfStep > 2) || tries == 3) {
                if (red != null) throw red;
                return;
            }
            c.note("try " + tries + " does not count, the test server stood still for " + stalled + " ticks in it and was " + outOfStep + " out of step" + (red == null ? "" : "; it said " + red.getMessage()));
        }
    }

    private static void once(Session c, Kind kind, SameTick.Act act) throws Exception {
        boolean two = kind.two();
        boolean menu = act == SameTick.Act.KEY_OPEN_CLICK;
        boolean aimed = !kind.way() && act != null && !menu;
        int[][] spots = two ? SPOTS : new int[][]{SPOTS[0]};
        Wire w = new Wire();
        w.place = kind.toOrange() || kind.goes() ? 1 : 0;
        int cut = c.onClient(mc -> (Integer) Mod.staticField(PARTY, "mageCut"));
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AD, "OnMage", true).with(AD, "OnHealer", true)
                     .with(AD, "MeleeAfter", kind != Kind.SPRAY_ONLY)
                     .with(WD, "Enabled", kind == Kind.SPRAY_ONLY).with(WD, "RelicsEnabled", false).with(WD, "DragonPriority", kind == Kind.SPLIT)
                     .with(WD, "SoloDebuff", Mod.enumValue(WD + "$SoloDebuff", "HEALER"))
                     .with("splittimers.SplitTimersConfig", "Enabled", false).with(AD, "Enabled", false)) {
            arena(c, kind, kind.healer() ? "Healer" : "Mage", kind.healer() ? "FLAMING_FLAY"
                    : kind == Kind.CLAYMORE ? "DARK_CLAYMORE" : "HYPERION", spots);
            if (wall) { // a block of stone 1 to 3 blocks ahead of his view, up to over his head
                double[] at = c.onClient(mc -> {
                    Vec3 ahead = Vec3.directionFromRotation(0f, mc.player.getYRot()).scale(2.0);
                    return new double[]{mc.player.getX() + ahead.x, mc.player.getZ() + ahead.z};
                });
                int x = (int) Math.floor(at[0]), z = (int) Math.floor(at[1]);
                c.server().command("fill " + (x - 1) + " " + FLOOR + " " + (z - 1) + " " + (x + 1) + " " + (FLOOR + 2) + " " + (z + 1) + " stone");
                c.server().sync(20);
            }
            if (kind == Kind.NO_WAND) c.server().command("item replace entity @a hotbar.2 with air");
            if (kind.bare()) c.server().command("item replace entity @a hotbar.3 with air");
            if (kind == Kind.RAG) c.server().command("item replace entity @a hotbar.4 with golden_axe[custom_data={id:\"RAGNAROCK_AXE\"}]");
            if (kind == Kind.COOLDOWN) {
                c.onClient(mc -> {
                    Mod.setField(PARTY, "mageCut", 69); // the only Mage, at his level
                    return null;
                });
            }
            if (kind == Kind.ROD) {
                c.server().command("item replace entity @a hotbar.6 with fishing_rod");
                on.with(MASK, "SwapStepDelayTicks", 0).with(MASK, "RodReturnToPreviousSlot", true);
            }
            if (kind.still()) on.with(AD, "Walk", false);
            if (kind == Kind.CHARGE) {
                on.with(BLINK, "Enabled", true).with(BLINK, "ChargeMode", Mod.enumValue(BLINK + "$Mode", "TOGGLE")).with(BLINK, "ChargeTicks", 20)
                        .with(BLINK, "ChargeKeyCode", -1).with(BLINK, "ChatMessages", false);
            }
            if (human && kind == Kind.MAGE && act == null) spread(c);
            if (human) {
                on.with(AD, "Human", true);
                if (kind.way()) { // his back to the way
                    c.server().command("tp @a 24.5 5 12.5 170 10");
                    c.ctx().waitTicks(5);
                }
            }
            if (act == SameTick.Act.ATTACK && !kind.way()) {
                SameTickGapCases.zombie(c, spots[0][0] + 0.5, FLOOR + 1.15, spots[0][1] + 2.6);
            }
            if (!warm) { // the first dragon of a run has the server load the chunks of its nodes: seconds of standing still
                warm = true;
                summon(c, w, spots[0]);
                w.cameAt.clear();
                c.ctx().waitTicks(10);
                c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]");
                c.ctx().waitTicks(20);
            }
            for (int i = 0; kind == Kind.PLAYERS && i < CROWD.length; i++) {
                c.server().command(String.format(Locale.ROOT, "testkit spawn Crowd%d %.2f %.2f %.2f", i, CROWD[i][0], CROWD[i][1], CROWD[i][2]));
                c.server().command("testkit frozen Crowd" + i + " true");
            }
            if (kind == Kind.PLAYERS) c.waitUntil("the others on his way", mc -> mc.level.players().size() > CROWD.length, 100);
            // A body still turning back from the setup would take a second step in the tick reset() below runs in, and an open screen eats his keys.
            c.waitUntil("his look his own", mc -> !(Boolean) Mod.staticCall("util.ViewFreeze", "isHeld"), 100);
            c.check(c.onClient(mc -> McCompat.screen(mc) == null), "a screen is open from before (nothing tested)");
            c.server().sync(20);
            c.server().mark(); // the feature is still off: what the setup did is not its doing
            long mark = c.hx().head();
            w.log0 = dev.testkit.gametest.LogTap.mark();
            c.onClient(mc -> {
                PacketTrace.start();
                w.install();
                if (kind == Kind.FOLLOW) w.runs0 = (Integer) Mod.staticCall("pathfinding.ShortWalk", "walksStarted");
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                Mod.staticCall(AD_FEATURE, "reset");
                Mod.set(AD, "setEnabled", true);
                return null;
            });
            if (act != null) {
                st = c.onClient(mc -> {
                    SameTick t = SameTick.start(act, act != SameTick.Act.SWAP ? 3 : aimed ? 10_000 : 16, w::ours, 4, 5); // a slot he picks stays his for 10
                    if (aimed) aim(t, act, w);
                    if (act == SameTick.Act.ATTACK) t.digAnywhereWhen(() -> true);
                    // at the bow: in the tick its next draw is due
                    if (menu) t.pressFirst().armedBy(() -> kind.way() ? left() <= 88 && left() > 60 : left() <= 40 && w.releasedAt >= 0
                            && (human ? w.drawFrom < 0 && num(HAND, "freeAt") <= num(AD_FEATURE, "ticks") + 1 : w.now - w.releasedAt == 1));
                    return t;
                });
            }
            burst(c, spots[0]);
            c.waitUntil("Red spawning, the priority", mc -> left() <= 100, 60);

            int came = 0;       // dragons put in
            int over = 0;       // ticks since the countdown's end
            boolean opened = false;
            boolean nearTp = false;
            boolean spiked = false;
            boolean refused = false;
            boolean mana = false;
            int redAt = -1;     // Red's own time, once Orange is his
            int hit = 0;
            int asked = 0;      // mask swaps
            double top = FLOOR;
            // His use key and scrolls take ticks of the hand Human Mode locks: the same hits need the dragon longer.
            boolean longer = human && kind == Kind.WALK && (act == SameTick.Act.USE_KEY || act == SameTick.Act.SWAP);
            int stay = kind.ticks() + (longer ? 30 : 0);
            for (int i = 0; i < 420 && !(!two && came == 1 && w.age >= stay); i++) {
                int left = c.onClient(mc -> left());
                if (act == SameTick.Act.TP) {
                    boolean near = !nearTp && left <= 5;
                    nearTp |= near;
                    boolean shot = aimed && left <= 42 && left > 10 && w.answersDue < 2;
                    // on the way: to where he is, a block back; not at the step, which takes a run and a jump
                    if (near || shot || i % (human && kind.way() ? 20 : 12) == 0 && !(kind.way() && c.onClient(mc -> Math.abs(mc.player.getZ() - 48) < 4))) {
                        c.server().command(kind.way() && w.thereAt[0] == -99 ? "execute as @a at @s run tp @s ~ ~ ~-1 0 0"
                                : "tp @a " + (spots[0][0] + 0.5) + " " + FLOOR + " " + (spots[0][1] + 0.5) + " 0 0");
                    }
                }
                c.ctx().waitTicks(1);
                top = Math.max(top, c.onClient(mc -> {
                    Mod.staticCall("util.PerTickServerClock", "untrustForTest"); // Grim's transactions are no server ticks
                    try {
                        w.walked = Math.max(w.walked, (Integer) Mod.staticCall("pathfinding.ShortWalk", "walkedTicks"));
                        w.sprinted = Math.max(w.sprinted, (Integer) Mod.staticCall("pathfinding.ShortWalk", "sprintTicks"));
                    } catch (AssertionError e) {
                        // a jar without them
                    }
                    for (var o : mc.level.players()) {
                        if (o != mc.player && o.getBoundingBox().intersects(mc.player.getBoundingBox())) w.touched.add(o.getScoreboardName());
                    }
                    if (kind == Kind.GOES && w.secondAt > 0) goes(mc, w);
                    if (kind.bare() && w.age >= 10) {
                        w.late++;
                        w.lateHeld += (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld") ? 1 : 0;
                    }
                    if (kind == Kind.CHARGE) w.banked = Math.max(w.banked, ((Number) Mod.staticCall(CHARGE, "banked")).intValue());
                    w.knocks += mc.player.hurtTime > w.hurt ? 1 : 0;
                    w.hurt = mc.player.hurtTime;
                    return mc.player.getY();
                }));
                if (spikeMs > 0 && left <= 12 && !spiked) {
                    spiked = true;
                    c.onClient(mc -> {
                        Latency.install(spikeMs);
                        return null;
                    });
                }
                if (kind == Kind.KEYS && left <= 30) {
                    keys(c);
                    return;
                }
                if (kind == Kind.WALK_KEYS && !opened && left <= 82) {
                    opened = true;
                    hisWay(c);
                }
                if (kind == Kind.OWN_MENU && !opened) {
                    opened = true;
                    c.onClient(mc -> {
                        try {
                            McCompat.setScreen(mc, (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class).newInstance((Object) null));
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(e);
                        }
                        return null;
                    });
                }
                if (kind == Kind.LATE && !opened && left <= 55 || kind == Kind.ICED && !opened && came == 3) {
                    opened = c.onClient(mc -> {
                        if (kind == Kind.ICED) { // somebody else's ice
                            Object orange = Mod.enumValue(DRAGON, "ORANGE");
                            if (!"ALIVE".equals(String.valueOf(Mod.call(orange, "state")))) return false;
                            Mod.setField(orange, "sprayed", true);
                            Mod.staticCall(WD_FEATURE, "setDead", Mod.enumValue(DRAGON, "RED"), false); // the one that never came
                        }
                        Mod.set(AD, "setWalk", true);
                        return true;
                    });
                }
                if (kind == Kind.CHARGE && left <= 6 && asked < 2) { // his Charge key, for a tick: the bank is not full when he arrives
                    boolean down = asked++ == 0;
                    c.onClient(mc -> {
                        Mod.setField(CHARGE, "keyHeldForTest", down);
                        return null;
                    });
                }
                if (kind == Kind.FOLLOW && w.age >= 6 && hit < 40) {
                    hit++;
                    c.server().command("execute as @e[type=minecraft:ender_dragon,tag=tkdebuff] at @s run tp @s ~ ~ ~-0.3");
                }
                if (kind == Kind.MENU_DEAD && w.age >= 10) {
                    menuDead(c);
                    break;
                }
                if (w.secondAt == 0 && (kind == Kind.TWO_DRAGONS || kind.pair() ? left <= 40 : kind == Kind.NO_SHOW || kind == Kind.ICED ? left <= 10 : (two || kind == Kind.RESPAWN) && w.age >= 20)) {
                    if (kind == Kind.RESPAWN) {
                        came = 2;
                        c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]"); // removes it: no death for the client
                    }
                    if (kind.toOrange()) {
                        came = 1;
                        redAt = kind.pair() ? c.onClient(mc -> w.now) + left + 3 : -1;
                    }
                    burst(c, spots[spots.length - 1]);
                    w.secondAt = c.onClient(mc -> w.now) + 103;
                }
                // The ice Hypixel's spray leaves: without it the wand goes again off cooldown, inside the longer stay.
                if (longer && !w.sprays.isEmpty()) {
                    c.onClient(mc -> {
                        Mod.setField(Mod.enumValue(DRAGON, "RED"), "sprayed", true);
                        return null;
                    });
                }
                if (redAt > 0 && w.now >= redAt) {
                    redAt = -1;
                    summon(c, w, spots[0]);
                }
                if (kind == Kind.KNOCKED && (hit == 0 && left <= 82 || hit == 1 && left <= 12)) {
                    knocked(c, hit++ == 0 ? "~ ~ ~2" : "~-1.4 ~ ~1.4"); // back along the way, then off the spot and away from the spawn
                }
                if (kind == Kind.TWO_DRAGONS && came == 1 && w.age >= 40) { // Red dies, and he goes on to Orange
                    c.server().command("data merge entity @e[type=minecraft:ender_dragon,tag=tkdebuff,limit=1] {Health:0f}");
                    came = 2;
                }
                if (w.secondAt > 0 && came >= 1 && came < 3 && w.now >= w.secondAt) {
                    came = 3;
                    summon(c, w, spots[spots.length - 1]);
                }
                if (came == 3 && (w.sprays.size() >= (kind.toOrange() ? 1 : 2) && w.now > w.secondAt + 45 || w.now > w.secondAt + 110)) break; // before the wand is ready again
                boolean chat = kind == Kind.CHAT;
                if ((menu && !kind.way() || chat) && !opened && left <= 14) { // open over the wand's swap, the jump and the spawn
                    opened = true;
                    c.onClient(mc -> {
                        if (chat) McCompat.setScreen(mc, new ChatScreen("", false));
                        else KeyMapping.click(mc.options.keyInventory.getDefaultKey());
                        return null;
                    });
                    c.waitUntil("his screen open", AutoDebuff1222Cases::containerUp, 20);
                }
                if ((menu && !kind.way() || chat) && w.age == 5) {
                    c.onClient(mc -> {
                        if (chat) McCompat.setScreen(mc, null);
                        else mc.player.closeContainer();
                        return null;
                    });
                }
                if (kind == Kind.NO_MANA && !refused && !w.sprays.isEmpty()) {
                    refused = true;
                    c.hx().call("actionbar.packet", "text", "\u00a7c1000/1000\u2764     \u00a7c\u00a7lNOT ENOUGH MANA");
                } else if (kind == Kind.NO_MANA && w.sprays.size() > 1 && !mana) {
                    mana = true;
                    c.hx().call("actionbar.packet", "text", "\u00a7c1000/1000\u2764     \u00a7b1000/1000\u270e Mana");
                }
                if (kind == Kind.COOLDOWN && !refused && !w.sprays.isEmpty()) {
                    refused = true;
                    c.hx().chat("This ability is on cooldown for 2s.");
                }
                if (kind == Kind.RAG && (asked == 0 && left <= 46 || asked == 1 && left <= 26)) {
                    w.refusedKept = w.hisKept;
                    rag(c, w, asked++ == 0);
                }
                if (kind == Kind.DEAD && !refused && left <= 40 && w.bowUses > 0) {
                    refused = true;
                    dead(c, w);
                }
                if (kind == Kind.ROD && (asked == 0 && left <= 30 || asked == 1 && w.age >= 6)) {
                    boolean slow = asked++ == 1; // the second one keeps the rod in hand for 24 ticks
                    c.check(c.onClient(mc -> {
                        if (slow) Mod.set(MASK, "setSwapStepDelayTicks", 12);
                        return (Boolean) Mod.staticCall("maskinvincibility.MaskSwapper", "request",
                                Mod.enumValue("maskinvincibility.MaskSwapper$Target", "PHOENIX"), "testkit");
                    }), "the mask swap did not start");
                }
                if (kind == Kind.HIS_SLOT && w.age >= 8 && w.hisKey < 0) {
                    c.onClient(mc -> {
                        KeyMapping.click(mc.options.keyHotbarSlots[4].getDefaultKey());
                        w.hisKey = w.now;
                        return null;
                    });
                }
                over += left == -1 ? 1 : 0;
                boolean due = kind == Kind.EARLY ? left <= 4 : over == (kind == Kind.HIGH ? 14 : 3);
                if (due && came == 0) {
                    came = 1;
                    summon(c, w, spots[0], kind == Kind.HIGH ? 15.8 : 14.0); // out of reach from the ground, not from a jump
                    if (kind.leaps()) c.server().command("tp @a " + (spots[0][0] + 0.5) + " " + FLOOR + " " + (spots[0][1] + 0.5) + " 0 0");
                }
            }
            if (kind == Kind.HIS_SLOT) {
                int busy = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                c.server().command("data merge entity @e[type=minecraft:ender_dragon,tag=tkdebuff,limit=1] {Health:0f}");
                c.ctx().waitTicks(12);
                int back = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
                c.note("his slot stayed " + w.hisKept + " tick(s) after his key, then slot " + busy + "; with the dragon dead slot " + back);
                c.check(w.hisKept >= 9 && w.hisKept <= 13, "want his own slot in hand for about 10 ticks, got " + w.hisKept);
                c.check(busy == 3 && back == 4, "want the weapon back in hand after that and his slot at the end, got " + busy + " and " + back);
            }
            c.ctx().waitTicks(3);
            SameTick t = st;
            st = null;
            c.onClient(mc -> {
                if (t != null) t.close();
                w.uninstall();
                PacketTrace.stop();
                return null;
            });
            judge(c, kind, act, w, t, mark, top);
        } finally {
            stalled = w.stall;
            outOfStep = w.outOfStep;
            SameTick t = st;
            c.onClient(mc -> {
                ahead = null;
                Mod.setField(PARTY, "mageCut", cut);
                if (kind == Kind.CHARGE) {
                    Mod.setField(CHARGE, "keyHeldForTest", null);
                    Mod.staticCall("blink.BlinkFeature", "end", "test over");
                    Mod.staticCall(CHARGE, "reset", "test over");
                }
                if (t != null) t.close();
                w.uninstall();
                PacketTrace.stop();
                Mod.set(AD, "setEnabled", false);
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                if (McCompat.screen(mc) != null) mc.player.closeContainer();
                if (McCompat.screen(mc) != null) McCompat.setScreen(mc, null); // the mod's own menu stays through closeContainer
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.keyJump.setDown(false);
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
                return null;
            });
            c.ctx().waitTicks(2);
            c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]");
            c.server().command("kill @e[type=minecraft:arrow]");
            c.server().command("kill @e[tag=sametick]");
            if (kind == Kind.PLAYERS) c.server().command("testkit clear");
            c.server().command("clear @a");
            c.server().command("effect clear @a");
            c.server().command("attribute @p minecraft:movement_speed base set 0.10");
            GrimTickCases.home(c);
            if (two || kind.hall()) {
                way(c, kind, true);
            } else {
                c.server().command(room(spots[0]) + "stone");
            }
            c.server().command("forceload remove " + chunks(kind, spots[0]));
        }
    }

    /** His axe's number key, his click two ticks later, and the server's refusal of it. */
    private static void rag(Session c, Wire w, boolean refused) {
        c.onClient(mc -> {
            KeyMapping.click(mc.options.keyHotbarSlots[4].getDefaultKey());
            return null;
        });
        c.ctx().waitTicks(2);
        c.onClient(mc -> {
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            w.hisKey = w.now;
            w.hisKept = 0;
            return null;
        });
        c.ctx().waitTicks(3);
        if (refused) c.hx().chat("This ability is on cooldown for 3s.");
    }

    /** His inventory opens in the middle of the hits, the dragon dies under it, and he closes it half a second later. */
    private static void menuDead(Session c) {
        c.onClient(mc -> {
            KeyMapping.click(mc.options.keyInventory.getDefaultKey());
            return null;
        });
        c.waitUntil("his inventory open", AutoDebuff1222Cases::containerUp, 20);
        c.ctx().waitTicks(2);
        boolean held = c.onClient(mc -> (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld"));
        c.server().command("data merge entity @e[type=minecraft:ender_dragon,tag=tkdebuff,limit=1] {Health:0f}");
        c.waitUntil("the dragon dead", mc -> dragon(mc) == null, 40);
        c.ctx().waitTicks(10);
        boolean still = c.onClient(mc -> (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld"));
        c.onClient(mc -> {
            mc.player.closeContainer();
            return null;
        });
        c.ctx().waitTicks(6);
        boolean after = c.onClient(mc -> (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld"));
        c.note("his look held under the open inventory: " + held + ", with the dragon dead: " + still + ", 6 ticks after he closed it: " + after);
        c.check(held && still && !after, "his look was not kept until he closed the inventory, or not let go then");
    }

    /** Human Mode's draws over 2000 dragons each: most reactions 2 to 4 ticks, some much later, and he is always up in his jump when his hand is ready. */
    private static void spread(Session c) {
        int[][] n = c.onClient(mc -> {
            int[][] got = new int[2][10];
            for (int d = 0; d < 2; d++) {
                BlockPos spot = new BlockPos(SPOTS[d][0], FLOOR, SPOTS[d][1]);
                for (int i = 0; i < 2000; i++) {
                    Mod.staticCall(HAND, "nextDragon", mc.player, spot, true, 0);
                    got[d][num(HAND, "reaction")]++;
                    int up = num(HAND, "jumpLead") + num(HAND, "reaction"); // ticks since he left the ground: 0.8 blocks or more from the 3rd to the 9th
                    if (up < 5 || up > 9) got[d][9]++;
                }
                Mod.staticCall(HAND, "nextDragon", mc.player, spot, false, 0);
            }
            return got;
        });
        c.note("reactions of 0, 1, .. 8 ticks at Red and at Orange (last: clicks with him not up in his jump): " + java.util.Arrays.deepToString(n));
        for (int[] r : n) {
            c.check(r[0] == 0 && r[2] + r[3] + r[4] > 1200, "want most reactions at 2 to 4 ticks");
            c.check(r[6] + r[7] + r[8] > 40, "want some late reactions");
            c.check(r[9] == 0, "he is back on the ground when his hand is ready: " + r[9] + " of 2000");
        }
    }

    /** Something at {@code where} hits him, with its knockback. */
    private static void knocked(Session c, String where) {
        c.server().command("execute as @p at @s run summon minecraft:zombie " + where + " {NoAI:1b,Silent:1b,Tags:[\"sametick\"]}");
        c.server().command("damage @p 1 minecraft:mob_attack by @e[tag=sametick,limit=1]");
        c.server().command("kill @e[tag=sametick]");
    }

    /** S for 8 ticks in the middle of the run (W with his back to the way): it is his from the first of them, and goes on by itself 10 ticks after the last. */
    private static void hisWay(Session c) {
        double[] a = c.onClient(mc -> {
            (human ? mc.options.keyUp : mc.options.keyDown).setDown(true); // as a held key reads; the press itself, MacroStop's cue, is the line below
            Mod.staticCall("macrostop.MacroStop", "onPress", human ? 87 : 83, human ? "W" : "S", true, false);
            return new double[]{mc.player.getZ(), 0};
        });
        c.ctx().waitTicks(human ? 4 : 8);
        double[] b = c.onClient(mc -> {
            (human ? mc.options.keyUp : mc.options.keyDown).setDown(false);
            return new double[]{mc.player.getZ(), (Boolean) Mod.staticCall("pathfinding.ShortWalk", "isActive") ? 1 : 0};
        });
        c.ctx().waitTicks(4);
        double still = c.onClient(mc -> mc.player.getZ());
        c.ctx().waitTicks(human ? 26 : 14);
        double on = c.onClient(mc -> mc.player.getZ());
        c.note(String.format(Locale.ROOT, "his key at z %.2f: when he let go z %.2f, 4 ticks after that %.2f, a while later %.2f", a[0], b[0], still, on));
        c.check(b[1] == 0 && still < a[0] + 1.5, "his key did not take over from the run");
        c.check(on > still + 3, "the run did not go on after his key");
    }

    /** Degrees his mouse turns him by at least. */
    private static double mouseCount() {
        double s = Minecraft.getInstance().options.sensitivity().get() * 0.6 + 0.2;
        return s * s * s * 8 * 0.15;
    }

    /** A tick of his own way from Red to Orange's spot: W, sprint and jump held (a step up at x 75), his mouse kept on the spot. */
    private static void goes(Minecraft mc, Wire w) {
        double x = mc.player.getX();
        boolean held = (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld");
        // Aimed until he is there: with his look held the keys move him to the nearest 45 degrees only, so a hand steers on.
        if (w.thereAt[1] == -99) {
            float at = held ? (Float) Mod.staticCall("util.ViewFreeze", "viewYaw") : mc.player.getYRot();
            double off = Mth.wrapDegrees(Math.toDegrees(Math.atan2(SPOTS[1][1] + 0.5 - mc.player.getZ(), SPOTS[1][0] + 0.5 - x)) - 90 - at);
            float to = at + (float) (Math.rint(off / mouseCount()) * mouseCount());
            if (held) Mod.staticCall("util.ViewFreeze", "look", to, 0f);
            else mc.player.setYRot(to);
        }
        boolean going = w.thereAt[1] == -99 && x < 85;
        mc.options.keyUp.setDown(going);
        mc.options.keySprint.setDown(going);
        if (x < 80) mc.options.keyJump.setDown(x > 72 && x < 76); // only for the step: in the air he is far slower; after it the jump is the feature's
        if (x > (human ? 55 : 41) && x < 71) { // a hand takes that long to turn back
            w.late++;
            w.lateHeld += held ? 1 : 0;
        }
    }

    /** The tab list has him dead for a while. */
    private static void dead(Session c, Wire w) {
        String me = HxKit.self(c);
        HxKit.tab(c, "template", "dungeon", "players", List.of(HxKit.player("HxMateA", "Mage", "[MVP+]"), HxKit.player("HxMateB", "Berserk", null),
                HxKit.player(me, "DEAD", null)));
        c.waitUntil("his tab line to read DEAD", mc -> (Boolean) Mod.staticCall("leapmenu.PartyTracker", "isDead", me), 100);
        c.ctx().waitTicks(2);
        int from = w.sent();
        c.ctx().waitTicks(10);
        int sent = w.sent() - from;
        boolean ours = c.onClient(mc -> (Boolean) Mod.staticCall("util.ViewFreeze", "isHeld") || mc.options.keyUse.isDown());
        HxKit.selfClass(c, "Mage");
        c.waitUntil("him alive again", mc -> !(Boolean) Mod.staticCall("leapmenu.PartyTracker", "isDead", me), 100);
        c.note("dead: " + sent + " packet(s) of the feature in 10 ticks, his look or his use key held: " + ours);
        c.check(sent == 0 && !ours, "it went on while he was dead");
    }

    /** His camera looks east, his body up at the spawn south-west of him: W still walks him east. */
    private static void keys(Session c) {
        c.onClient(mc -> {
            Mod.staticCall("util.ViewFreeze", "look", -90f, 0f);
            return null;
        });
        c.ctx().waitTicks(2);
        double[] from = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getYRot(),
                (Float) Mod.staticCall("util.ViewFreeze", "viewYaw")});
        c.onClient(mc -> {
            mc.options.keyUp.setDown(true);
            return null;
        });
        c.ctx().waitTicks(12);
        double[] to = c.onClient(mc -> {
            mc.options.keyUp.setDown(false);
            return new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getXRot()};
        });
        double dx = to[0] - from[0];
        double dz = to[1] - from[1];
        c.note(String.format(Locale.ROOT, "body yaw %.1f pitch %.1f, camera yaw %.1f: 12 ticks of W moved him %.2f east, %.2f south",
                from[2], to[2], from[3], dx, dz));
        c.check(Math.abs(Mth.wrapDegrees(from[2] - from[3])) > 60 && to[2] < -60, "his body was not held up at the spawn (nothing tested)");
        c.check(dx > 1.0 && Math.abs(dz) < 0.45 * dx, "W did not walk him where his camera looks");
    }

    /** Every failure of the parts this kind is about, in one message: the parts are the spray, the shots, the hits, and the wire. */
    private static void judge(Session c, Kind kind, SameTick.Act act, Wire w, SameTick t, long mark, double top) {
        List<JsonObject> server = c.hx().events(mark, "use_item");
        java.util.function.ToLongFunction<String> seen = item -> server.stream()
                .filter(e -> ("minecraft:" + item).equals(e.get("item").getAsString())).count();
        List<Integer> held = c.hx().events(mark, "held").stream().map(e -> e.get("slot").getAsInt()).toList();
        c.note(String.format(Locale.ROOT, "sprays %s; draws of %s ticks, %d arrow(s) up there when it came; %d swing(s), %d weapon use(s);"
                        + " %d jump(s) to y %.2f; the server saw %d bow, %d wand, %d weapon use(s) and slots %s",
                w.sprays, w.draws, w.arrows, w.swings, w.weaponUses, w.jumps, top,
                seen.applyAsLong("bow"), seen.applyAsLong("blaze_rod"), seen.applyAsLong("iron_sword"), held));
        c.note("last packets: " + w.last() + (t == null ? "" : "; " + t.report()));
        c.note("the server was up to " + w.outOfStep + " tick(s) out of step with the client");
        List<String> bad = new ArrayList<>();
        boolean menu = act == SameTick.Act.KEY_OPEN_CLICK;
        boolean two = kind.two();
        int sprays = kind == Kind.NO_WAND || kind == Kind.ICED ? 0 : two && !kind.toOrange() || kind == Kind.RESPAWN || kind == Kind.NO_MANA ? 2 : kind == Kind.COOLDOWN ? 3 : 1;
        if (human) {
            c.note(String.format(Locale.ROOT, "HUMAN: spray %s tick(s) after it came, first hit at %d; stands %s, %s blocks from them then; %d turns, at most %.1f / %.1f degrees a tick,"
                            + " %d off the mouse's grid; set off with the body at yaw %.1f", w.sprays.stream().map(u -> u.age).toList(),
                    w.hits.isEmpty() ? -1 : w.hits.get(0).age, java.util.Arrays.toString(w.stands), w.offStand, w.turns, w.yawMost, w.pitchMost, w.offGrid, w.setOff));
            for (Vec3 s : w.stands) {
                want(bad, s == null || s.horizontalDistance() > 0.29 && s.horizontalDistance() < 0.91, "no stand of its own beside the spot: " + s);
            }
            want(bad, w.stands[0] != null && (kind.goes() || w.offStand.stream().allMatch(b -> b < 1.7)), "not at his stand when the dragon came: " + w.offStand);
            want(bad, w.stands[1] == null || w.stands[0] == null || w.stands[0].distanceTo(w.stands[1]) > 0.01, "the same stand at both dragons");
            if (act == null) {
                want(bad, w.turns > 20 && w.yawMost <= 43 && w.pitchMost <= 27, "no hand turns that fast: " + w.yawMost + " / " + w.pitchMost + " in a tick");
                want(bad, w.offGrid == 0, w.offGrid + " of " + w.turns + " turns are no whole number of mouse counts: " + w.offTurns);
                want(bad, !kind.way() || w.yawMost > 5 && Math.abs(Mth.wrapDegrees(w.setOff + 3.8f)) <= 63, "he set off before he faced the way: yaw " + w.setOff);
            }
        }
        c.note(String.format(Locale.ROOT, "at the spots with %s ticks left (-99: never); last run %d ticks, %d of them sprinting; %d tick(s) in lava",
                java.util.Arrays.toString(w.thereAt), w.walked, w.sprinted, w.inLava));
        want(bad, w.inLava == 0, "he ran into lava");
        if (kind.bare() || kind == Kind.NO_WAND) {
            long said = ClickGuardCases.chatLines(w.log0, "in your hotbar.");
            want(bad, said == 1, "want one chat line about the missing item, got " + said);
            want(bad, !kind.bare() || w.late > 20 && w.lateHeld == 0, "his look was held in " + w.lateHeld + " of " + w.late + " ticks with nothing to do for it");
        }
        if (kind == Kind.RAG) {
            c.note("the axe stayed in hand for " + w.refusedKept + " tick(s) after the refused click, for " + w.hisKept + " after the cast");
            want(bad, seen.applyAsLong("golden_axe") == 2 && w.strayLooks.isEmpty(), "want his two axe clicks with his own look on the server, got "
                    + seen.applyAsLong("golden_axe") + ", other looks " + w.strayLooks);
            want(bad, w.refusedKept >= 5 && w.refusedKept <= (human ? 20 : 14), "the bow was not back after the refused click: " + w.refusedKept);
            want(bad, w.hisKept >= 62 && w.hisKept <= (human ? 78 : 70), "want the axe in hand for the 66 ticks of its cast, got " + w.hisKept);
        }
        List<Integer> wand = server.stream().filter(e -> "minecraft:blaze_rod".equals(e.get("item").getAsString())).map(e -> e.get("tick").getAsInt()).toList();
        List<Integer> behind = new ArrayList<>();
        for (int i = 0; i < Math.min(wand.size(), w.cameAt.size()); i++) behind.add(wand.get(i) - w.cameAt.get(i));
        c.note("server ticks from each dragon to the wand's use: " + behind + (lagMs > 0 ? " with " + lagMs + (spikeMs > 0 ? ", then " + spikeMs : "")
                + " ms more round trip" : ""));
        int trip = (Math.max(lagMs, spikeMs) + 49) / 50;
        want(bad, kind != Kind.WALK || act != null || behind.stream().allMatch(b -> b <= trip + (human ? 9 : 3)), "the wand reached the server late: " + behind);
        want(bad, !kind.way() || w.thereAt[0] >= (kind == Kind.LATE ? -3 : act != null ? human ? 0 : 8 : kind == Kind.WALK_KEYS ? human ? 0 : 14 : kind == Kind.KNOCKED ? 24 : kind == Kind.PLAYERS ? 32 : human ? 20 : 38),
                "he was at the spot too late (" + w.thereAt[0] + " ticks left)");
        want(bad, kind != Kind.LATE || w.thereAt[0] <= 12 && top > FLOOR + 0.9, "want him there in the last ticks and a jump on the spot, got " + w.thereAt[0] + " ticks left and y " + top);
        want(bad, kind != Kind.KNOCKED || w.knocks >= 2, "want him hit twice, got " + w.knocks);
        want(bad, kind != Kind.PLAYERS || w.touched.size() >= 3, "he did not run through the others on his way, only " + w.touched);
        want(bad, kind != Kind.ROD || w.rods == 2 && seen.applyAsLong("fishing_rod") == 2 && w.hits.size() > w.hitsByRod,
                "want the rod thrown by both mask swaps and hits after them, got " + w.rods + " and " + w.hits.size() + " hit(s), " + w.hitsByRod + " of them before");
        want(bad, w.lookOpen == 0, w.lookOpen + " look(s) went out while a screen of his was open");
        if (kind == Kind.ICED || kind == Kind.FOLLOW) {
            int runs = kind == Kind.FOLLOW ? c.onClient(mc -> (Integer) Mod.staticCall("pathfinding.ShortWalk", "walksStarted")) - w.runs0 : 0;
            c.note(String.format(Locale.ROOT, "%.1f blocks from the dragon at the end, flat; %d run(s)", w.flat, runs));
            want(bad, w.flat >= 0 && w.flat <= (kind == Kind.ICED ? 7 : 6), "he did not stay with the dragon: " + w.flat + " blocks from it");
            want(bad, kind != Kind.FOLLOW || runs >= 1 && runs <= 5, "want him to stay under it in a few runs, got " + runs);
        }
        if (kind == Kind.GOES) {
            c.note(w.late + " ticks between the two dragons, his look held in " + w.lateHeld + " of them; " + w.hitsLater + " hit(s) after Orange's spawn");
            want(bad, w.late >= 8 && w.lateHeld == 0, "his look was held in " + w.lateHeld + " of " + w.late + " ticks of his way to Orange");
            want(bad, w.hitsLater >= 3, "want 3 or more hits after Orange's spawn, got " + w.hitsLater);
        }
        want(bad, kind != Kind.CHARGE || w.banked >= 3, "Blink Charge banked nothing (nothing tested): " + w.banked);
        want(bad, kind != Kind.WALK_NEXT && kind != Kind.GOES && !kind.toOrange() || kind == Kind.ICED || w.thereAt[1] >= 16, "he was at Orange's spot too late (" + w.thereAt[1] + " ticks left)");
        want(bad, kind != Kind.DRAW && kind != Kind.WALK || act != null || human || w.bowUses == w.draws.size(),
                "want every use of the bow to end in a shot, got " + w.bowUses + " for " + w.draws.size());
        if (kind != Kind.DRAW) {
            want(bad, w.sprays.stream().allMatch(u -> u.age >= 0), "the wand was used before the dragon was there: " + w.sprays);
            want(bad, w.sprays.size() == sprays && (act == SameTick.Act.USE_KEY || seen.applyAsLong("blaze_rod") == sprays),
                    "want " + sprays + " spray(s), got " + w.sprays);
            // of two 60 ticks apart he sprays both, 53 blocks between them; Human reacts 1-4 ticks late and may still be busy with the bow
            int late = kind == Kind.HIGH ? 10 : kind.leaps() || kind == Kind.LATE ? 4 : kind == Kind.CHAT ? 14 : kind == Kind.NO_MANA ? 18 + (Math.max(lagMs, spikeMs) + 49) / 50 : kind == Kind.COOLDOWN ? 70 : kind == Kind.RAG ? human ? 55 : 45 : kind == Kind.DEAD ? 6 : kind == Kind.KNOCKED ? 4 : (kind == Kind.TWO_DRAGONS ? 10 : act == null ? 1 : 14) + (human ? 8 : 0);
            want(bad, kind != Kind.NO_MANA || w.sprays.size() == 2 && w.sprays.get(0).age <= 1 && w.sprays.get(1).age >= 10, "want the refused spray"
                    + " tried again after 10 ticks: " + w.sprays);
            if (kind == Kind.COOLDOWN && w.sprays.size() == 3) {
                int[] at = w.sprays.stream().mapToInt(Use::age).toArray();
                want(bad, at[0] <= 1 && at[1] >= 28 && at[1] <= 36 && at[2] - at[1] >= 31 && at[2] - at[1] <= 33,
                        "want the refused spray again after 30 ticks and the next one 31 later: " + java.util.Arrays.toString(at));
            }
            want(bad, w.sprays.stream().allMatch(u -> u.age <= late && u.angle <= 30 && u.blocks < 8),
                    "a spray later than " + late + " tick(s), off the dragon or out of reach: " + w.sprays);
            int jumps = menu && !kind.way() || kind == Kind.CHAT ? 0 : kind == Kind.HIGH ? 2 : kind == Kind.NO_MANA || kind == Kind.COOLDOWN ? 1 : sprays;
            want(bad, act == SameTick.Act.TP || two || kind.hall() || kind == Kind.DEAD || w.jumps == jumps && (jumps == 0 || top > FLOOR + 0.9),
                    "want " + jumps + " jump(s), got " + w.jumps + " (top y " + top + ")");
        }
        if (kind.shoots() && act == null && !(human && kind == Kind.WALK_KEYS)) {
            want(bad, w.draws.size() >= (kind.way() ? kind == Kind.WALK_KEYS || kind == Kind.KNOCKED || human ? 1 : 2 : human || kind == Kind.ROD ? 2 : 3) && w.draws.stream().allMatch(d -> d >= 8 && d <= 12), "want more shots, or drawn 8-12 ticks, got "
                    + w.draws + " from " + w.bowUses + " use(s)");
            want(bad, w.arrows >= (kind == Kind.HIGH ? 0 : 1), "want arrows where the dragon appears, got " + w.arrows);
        }
        if (kind != Kind.SIGHT && kind != Kind.DRAW) {
            boolean swings = !kind.healer() && kind != Kind.SPRAY_ONLY && !kind.bare();
            boolean uses = kind != Kind.CLAYMORE && kind != Kind.SPRAY_ONLY && !kind.bare();
            // his slot stays his for 10 of the 16 ticks between two scrolls, and after a teleport a hand turns to the dragon anew
            boolean few = act == SameTick.Act.TP && human;
            int least = few ? 0 : act == SameTick.Act.SWAP || kind == Kind.ICED || kind == Kind.MENU_DEAD || human && kind == Kind.RAG ? 1 : 3;
            want(bad, !few || w.swings + w.weaponUses > 0, "no hit at all");
            want(bad, swings ? w.swings >= least : w.swings == 0, "want " + (swings ? least + " or more" : "no") + " left clicks, got " + w.swings);
            want(bad, uses ? w.weaponUses >= least && seen.applyAsLong("iron_sword") >= least : w.weaponUses == 0,
                    "want " + (uses ? least + " or more" : "no") + " weapon uses, got " + w.weaponUses);
            want(bad, w.hits.stream().allMatch(u -> u.age >= 0 && u.angle <= 30), "hits off the dragon: " + w.hits);
            for (int i = 1; kind.healer() && i < w.weaponAt.size(); i++) {
                want(bad, w.weaponAt.get(i) - w.weaponAt.get(i - 1) >= 10, "Flay faster than its cooldown: " + w.weaponAt);
            }
        }
        want(bad, w.whileOpen.isEmpty(), "sent while his inventory was open: " + w.whileOpen);
        // Blink sends a held slot change on through this same tap: with it the server says whether one came twice
        want(bad, kind == Kind.CHARGE || w.slotsInTick <= 1, w.slotsInTick + " slot changes in one tick (BadPacketsA)");
        for (int i = 1; i < held.size(); i++) want(bad, !held.get(i).equals(held.get(i - 1)), "a slot told twice (BadPacketsA): " + held);
        List<String> outside = PacketTrace.sentOutsideTick().stream().filter(o -> !o.endsWith(" container_click")).toList();
        want(bad, outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
        want(bad, server.stream().noneMatch(e -> e.get("item").getAsString().isEmpty()), "a use with an empty hand on the server");
        if (act != null) {
            want(bad, act == SameTick.Act.TP || w.hisTicks > 0 || menu, "his action never reached the wire (nothing tested)");
            c.note(w.onWay + " tick(s) with his action or an answer on the way; " + w.answers + " with a teleport's answer, something of the feature's due in " + w.answersDue + " of them");
            want(bad, !kind.way() || w.onWay > 0, "nothing of his fell on the way (nothing tested)");
            want(bad, act != SameTick.Act.TP || kind.way() || w.answersDue > 0, "nothing of the feature's was due in the tick of a teleport's answer (nothing tested)");
            // At a block his click waits where the feature acts, so no due tick need hold both: the shots above are the proof.
            if (!wall && !kind.way() && !menu && act != SameTick.Act.TP) {
                String met = java.util.Arrays.stream(Due.values()).map(d -> d + " " + w.met[d.ordinal()]).collect(java.util.stream.Collectors.joining(", "));
                c.note("ticks with his click while it was due: " + met + "; ticks the spray was due in with neither: " + w.idle);
                want(bad, java.util.Arrays.stream(Due.values()).allMatch(d -> w.met[d.ordinal()] > 0 || !meets(act, d)), "his action was not in a tick with each thing due (nothing tested): " + met);
                want(bad, w.swaps || w.idle == 0, "the spray was due in " + w.idle + " tick(s) without his click and did not go");
            }
            want(bad, act == SameTick.Act.TP || w.shared.isEmpty(), "his action and the feature's in one server tick: " + w.shared);
            want(bad, w.strayLooks.isEmpty(), "his own uses went with another look than his camera's: " + w.strayLooks);
            // his key goes in where the next draw is due, a tick behind the shot (a hand pauses 2-4 ticks there); his click two ticks after the key
            want(bad, !menu || kind.way() || w.clickAfter >= 0 && w.clickAfter <= (human ? 9 : 4), "his inventory click was not next to the feature's packets: " + w.clickAfter
                    + " ticks behind the shot");
        }
        c.check(bad.isEmpty(), String.join("; ", bad));
    }

    private static void want(List<String> bad, boolean ok, String message) {
        if (!ok) bad.add(message);
    }
}
