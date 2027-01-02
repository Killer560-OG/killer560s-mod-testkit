package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.SuiteVerdict;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import static dev.testkit.gametest.SimKit.strip;
import static dev.testkit.gametest.SimKit.waitFor;

/**
 * 96-ar-*: Auto Routes in the dungeon sim, judged on what HAPPENED - where he ended up, the packets that went out on
 * which tick, the sneak each input packet carried, the blocks that broke, and the routes file on disk.
 *
 * <p>One room (the first 1x1 room of his library with secrets that is not a puzzle, trap, blood, entrance or fairy
 * room) is loaded through a real map code at rotation 0, and the scenario carves its own arena into it at fixed
 * ROOM-RELATIVE coordinates: a cleared 23 x 23 floor with walls, so every warp and walk has one known answer. The
 * same arena goes into the same room rebuilt at rotation 90 for the rotation case, through the mod's own
 * room-relative transform. His settings as in his instances: obvious mode, start-node-only, node height 1.0,
 * interact delay 2.
 *
 * <p>Cases (each selectable: -Pscenario=96-ar-play etc.; -Pscenario=96-ar runs all):
 * add, play, interact (empty-hand use nodes), await (what counts as YOUR secret), mimic (Kill Mimic), crypt (crypt
 * nodes and the two await counters), breaker, breakerwait (a node short of charges waits, then one burst), pingpong, charges (a secret gives the sim breaker 2 charges), museum (his
 * exact Museum route: stacked booms into a crypt node), edit, mapopen, mapopen-aim (aim and land with the map open,
 * on the node and after Go + Secret, legit and obvious), 398-offnode / 398-regrow / 398-startawait (his 2026-10-07
 * Museum log: off-center warps, a rebuilt room's stale regrow, the start await after a map warp), path, screen, rotate.
 * GrimAC does not apply
 * here: the sim is an integrated server.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoRoutesTests implements FabricClientGameTest {

    private static final String NAME = "96-ar";

    /** An item a dungeon secret drops: since mod 8a39696d (doc-dhud, 2026-11-01) a pickup counts for an await only when
     *  the item's name is one of the dungeon secret drops (SecretSound.isDungeonItemDrop), so a plain bone or paper is
     *  "no secret" and satisfies nothing. "Decoy" is on that list. */
    static ItemStack secretDrop(net.minecraft.world.item.Item item) {
        ItemStack s = new ItemStack(item);
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Decoy"));
        return s;
    }

    /** {@link dev.testkit.gametest.mod.Mod#forgetChestClicks}: a chest an EARLIER case clicked at the same frame spot made this
     *  case's item "come out of the chest" (uifix-1102, 96-ar-await: "'Decoy' came out of the chest at -122, -60, -118"). */
    static void forgetChestClicks(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.forgetChestClicks());
    }

    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String MAP_CODE = "com.killer560.hub.roomsim.MapCode";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String PLANNER = "com.killer560.hub.autoroutes.RoutePathPlanner";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String EDIT_SCREEN = "com.killer560.hub.autoroutes.AutoRoutesEditScreen";
    private static final String CLEAR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String DX_CONFIG = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";

    // Order matters once: the editor's Go To is an Interactive Map warp, and after one only a START node may arm until
    // he has been through one (the map-arrival interlock), so the cases that arm non-start nodes run before it.
    private static final String[] CASES = {"96-ar-add", "96-ar-play", "96-ar-interact", "96-ar-await",
            "96-ar-awaitskip", "96-ar-leverwp", "96-ar-complete", "96-ar-mimic",
            "96-ar-crypt", "96-ar-breaker", "96-ar-breakerwait", "96-ar-vanillabreak", "96-ar-pingpong", "96-ar-chain", "96-ar-1229-chainlag", "96-ar-1231-nightmare-well", "96-ar-1225-heldpace", "96-ar-stackorder", "96-ar-crypthold",
            "96-ar-1128-cryptnokill", "96-ar-1202-cryptlever", "96-ar-1223-crypthold", "96-ar-1223-bathold", "96-ar-1223-cryptsecond",
            "96-ar-1225-princecast", "96-ar-1225-princeline",
            "96-ar-1223-lowblock", "96-ar-1223-usetoggle",
            // sim-crypt-prince-1129: One Try / Skip Kills act only on a Master Mode floor, never the sim's F7 clear
            "96-ar-1129-simskipkills",
            "96-ar-charges", "96-ar-museum",
            // boom-eye-1020: a stack's booms aim at the block they were recorded on, whatever eye the warp's sneak leaves
            "96-ar-1020-boomsneak",
            // sarcophagus-boom-nochange-1126: a boom the server drops while its cracked wall stands is sent again; one with nothing to blow is not
            "96-ar-1126-boomdrop", "96-ar-1126-boomgone", "96-ar-1203-waterfallbrick", "96-ar-1231-goneblock",
            "96-ar-1223-boomcool", "96-ar-1223-boomempty",
            "96-ar-398-offnode", "96-ar-398-regrow",
            // ar-nodes block (mod ar-nodes, 2026-10-11): run before 96-ar-edit's Go To, like the cases above.
            "96-ar-656-dbaddbreak", "96-ar-657-dbeditattack", "96-ar-658-dbreach", "96-ar-659-ewblockwait",
            "96-ar-662-jump",
            // ar-jump-n (2026-10-12)
            "96-ar-870-jumpn",
            // ar-jump-key (2026-10-12)
            "96-ar-872-jumpkey",
            // ar-jump-cooldown (2026-10-14)
            "96-ar-1014-jumpcd",
            // ac-route-memory (2026-10-14): run memory of secrets/bats/routed rooms, and the auto-puzzle hold
            "96-ar-1014-awaitmem", "96-ar-1014-batmem", "96-ar-1014-routedroom", "96-ar-1014-puzzlehold",
            // bat-crypt-reroute-1126: a crypt node remembers its kill, a dead bat is skipped, a bat goal is capped at the room's bats
            "96-ar-1126-cryptmem", "96-ar-1126-batdead", "96-ar-1126-batgoal",
            // ar-mainserver (2026-10-15): Hypixel's pickup-with-the-landing order; left click skips in flight / under Kill Mimic
            "96-ar-1015-landpickup", "96-ar-1015-earlyskip", "96-ar-1015-mimicskip",
            // doc-etable-1101: the Emergency Cancel Key stops a route and Mimic Killer, and its hold starts no route
            "96-ar-1101-ecancel",
            // phone-app-link-1225: Stop Everything on a paired phone stops a route and lets go of its keys
            "96-ar-1225-phonestop",
            // arwrong-1118: a node chain turns in the landing's teleport answer (96-ar-1118-freshsneak is on arwrong-1118-tk-sneak)
            "96-ar-1118-nodechain",
            "96-ar-1229-lookform",
            // secretfade-1102: a taken secret's waypoint goes within 2 ticks, and Secret Clicked leaves no gold box
            "96-ar-1102-secrettaken",
            // evestalls-1202: a breaker stacked on a pair's destination tile fires after it arrives, so its blocks are not planned as gone
            "96-ar-1202-breakerdest",
            // ar-warp-after-click (2026-10-15): Hypixel ignores a use right after a block click with the same item
            "96-ar-1015-warpclick",
            // clickitem-1223: Secret Aura clicks a waiting node's lever with the Dungeon Breaker, so the warp goes a tick sooner
            "96-ar-1223-clickitem",
            // click-gap-all (2026-10-15): the Auto Puzzles' shared use (AutoPuzzleUtil.useItemRotated) waits like the route's
            "96-ar-1015-puzzleclick",
            // server-lag-1015: a server stall during an etherwarp is not a missed landing (util/ServerLag)
            "96-ar-1015-serverlag",
            // sim-corrections-1015: a path's warps land on their planned blocks after a chest click with the AOTV held
            "96-ar-1015-pathland",
            // arwarp20-1202: a path's hops chain a tick apart with a chest click unpaired; a heard look that meets a block holds one
            "96-ar-1202-unpaired",
            // warpack-1223: a refused node warp with the next node already waiting for its landing goes again (his Lots Of Floors, 225 ticks)
            "96-ar-1223-refused-next",
            // stalerefire-1229: after a chain break a node waits for the teleport of a warp sent before it
            "96-ar-1229-stale-refire",
            // rightclick-reaim-1015: a warp whose server ray meets a block the client cannot click is re-aimed, one tick
            "96-ar-1015-reaim",
            // small-dungeon (2026-10-15): a secret bat already alive when the bat node arms is killed and counted
            "96-ar-1015-batpresent", "96-ar-1015-batseek",
            // batnode-nobat-1129: a secret bat Hypixel removes alive after our hit is the kill; a counted, gone bat is no wait
            "96-ar-1129-batvanish", "96-ar-1129-batgone",
            // batdead-1231: a secret bat the client loses for a few ticks and gets back is not dead
            "96-ar-1231-batalive",
            // batdead-sim-1231: the sim holds a secret bat or item back until the player has its chunk
            "96-ar-1231-batchunk",
            // awaitbat-1202: a bat meeting an await does not leave a chest Secret Aura picked; no wait when none is pending
            "96-ar-1202-awaitbat-race", "96-ar-1202-awaitbat-batonly", "96-ar-1202-awaitbat-nopending",
            "96-ar-1231-spentbat",
            // crypt-aim (2026-10-15): a Spirit Sceptre crypt node aims at each crypt mob, two uses each
            "96-ar-1015-cryptaim",
            // crypt-again: a crypt node run a second time after its kill holds nothing; his Crypt room's undead is reachable
            "96-ar-1225-cryptagain", "96-ar-1225-cryptunder",
            // arweapon-both-1201: Crypt Weapon Both picks the Hyperion in its blast, the sceptre outside it or at low mana
            "96-ar-1201-both-hype", "96-ar-1201-both-sceptre-out", "96-ar-1201-both-lowmana",
            "96-ar-edit", "96-ar-dbedit", "96-ar-mapopen", "96-ar-mapopen-aim", "96-ar-398-startawait",
            "96-ar-405-crypt-mapopen", "96-ar-405-startwarp", "96-ar-path", "96-ar-screen", "96-ar-rotate",
            // sim-world (2026-10-11)
            "96-ar-644-mimic-warp",
            // mimic-fix (2026-10-11)
            "96-ar-651-mimic-legit-pitch",
            // path-wait (2026-10-11): legit warps land exactly where obvious ones do
            "96-ar-639-legit-warp-exact",
            // hype-down (2026-10-11)
            "96-ar-653-crypt-straight-down", "96-ar-1013-bat", "96-ar-1013-breakerfall", "96-ar-1201-spider-burst", "96-ar-1229-crouchpick", "96-ar-1201-breaker-regrow", "96-ar-1202-burst-looks", "96-ar-1202-onetick",
            // arnoback-1115: a bat node the route gave up on is never fired again; a bat killed in time is not given up
            "96-ar-1115-arnoback-giveup", "96-ar-1115-arnoback-control",
            // ar-obvious-only (2026-10-11): legit mode exists only in -PtestingBuild jars
            "96-ar-786-obvious-only",
            // ar-startguard (2026-10-12): a map arrival's start-only hold on a route with no start node
            "96-ar-920-nostart-mapwarp",
            // ar-redo (2026-10-12): /ar redo restores deletes and clears
            "96-ar-960-redo-restore",
            // ar-render-1016: the node renderer draws the executor's active node in the active color on every frame
            "96-ar-1016-activeframe",
            // fullclear-1016: a path hop the server takes as an unpaired chest click's second half is sent again
            "96-ar-1016-eaten",
            // fullclear-1016: a secret got under an await-less node counts for the next await
            "96-ar-1016-carry",
            // fullclear-1016: a secret clicked far from the start node just before it arms is not its await's
            "96-ar-1016-farstart",
            // fullclear-1016: a warp the server refused is aimed again and sent once more, not waited 61 ticks
            "96-ar-1016-refused",
            // ac-tick-audit-1129pm: a refused warp of a node with NO recorded landing goes again (his Water #2, 198 ticks)
            "96-ar-1129-refused-nolanding",
            // aura-skull-place-1016: the Redstone Key counts for an await on its PLACING, by hand or by Secret Aura
            "96-ar-1016-keyawait", "96-ar-1016-keyaura", "96-ar-1016-keyreach",
            "96-ar-1016-auranoawait", "96-ar-1016-auraawait",
            // ar-bridges-bat-1017: his Bridges route runs to the end (no warp eaten after the breaker); Kill Mimic aims
            "96-ar-1017-bridges", "96-ar-1017-mimicaim",
            // arstack-1115: a stack is only a run of CONSECUTIVE same-tile nodes; a later return to the tile is a new stack
            "96-ar-1115-stack-return",
            // autoroutes-node-number-skip-1126: a node on the tile he is left standing on fires whatever its number
            "1203-ar-stack-late-node", "1126-ar-node-number-jump-later", "1126-ar-node-number-jump-skipped", "1126-ar-node-number-jump-control",
            // sim-secrets-1018: an await beside a Redstone Key spot the key never spawned at starts one secret on
            "1018-ar-keyspot-empty", "1122-ar-steporder",
            // ar-range-1026: a saved path warp longer than his etherwarp reaches is planned again (no setting)
            "96-ar-1026-range-savedoff", "96-ar-1026-range-on", "96-ar-1026-range-noitem",
            // simbreakrules-1112: the sim breaker leaves smooth granite, pistons and blocks with a torch, button or fire
            "96-ar-1112-breakrules",
            // simfire-1201: fire protects only the two blocks under it, not its sides, the block above it or the third below
            "1201-simfire-column", "1201-simfire-punch",
            // acslow-1115: a saved path hop that cannot go from here (a block in its line, its landing gone) plans the rest
            "1115-acslow-blocked", "1115-acslow-gone", "1231-acslow-nothingbehind",
            // arholds-1123: a held hop's replan flies the floor graph's plan with no exact proof first
            "1123-arholds-graphfirst",
            // routeaim-1223: an etherwarp node that cannot warp as saved plans the way onto its landing again, as a path hop does
            "1223-ewplan-reach", "1223-ewplan-covered", "0101-ewplan-covered-onward", "0101-ewplan-covered-beside", "1223-ewplan-noland", "1223-ewplan-refused", "1223-ewplan-race",
            // arstuck-1125: a warp held after both replans gave up lets a fresh movement key take over and a left click send it
            "1125-arstuck-hold",
            // autoroutes-stuck-1126: the Dungeon Breaker use that pairs a chest click goes once, then the warp
            "1126-arstuck-spendloop",
            // la-warpmiss-1126: a path pair on one block finishes in place, or flies from where he stands - never stops
            "1126-ar-sameblock-pair", "1126-im-failreason",
            // answers-acchat-1212: while Auto Clear runs the map's "Failed" line goes to the log only; warp pace is per run
            "1212-im-failreason-acquiet",
            // acslow2-1115: an await Auto Secret drives with nothing in reach lets go after 40 ticks (his log: 243)
            "1115-acslow2-await",
            // ap-item-await-1130: an await by an item secret out of pickup reach goes at once, by one that never appears after 15 ticks
            "96-ar-1231-item-coming", "96-ar-1231-item-gone", "96-ar-1231-item-stays", "96-ar-1231-item-full", "96-ar-1231-item-fullfloat",
            "1130-ar-item-below", "96-ar-1202-awaitfar", "1130-ar-item-absent", "1228-ar-item-full",
            // awaitletgo-1203: an await with nothing countable in reach lets go in the same tick; an item by him still waits
            "1203-ar-awaitletgo", "1205-ar-pit-chest-await", "1225-ar-essence-await", "0101-ar-essence-skin", "0101-ar-await-batsoon", "1225-ar-standeye-await",
            "1231-ar-stall-await", "1231-ar-hidden-chest",
            "0101-ar-keyawait-item",
            // ap-roomtimes-1223: a secret bat out of the range an await counts holds none
            "1224-ar-await-batfar", "1230-ar-await-batseen",
            // ar-unsneak-node-1223: /ar add unsneak; a node in the middle of a route; his Chains and Pit routes with one at the end
            "1223-ar-unsneak-add", "1223-ar-unsneak-mid", "1224-ar-unsneak-slab", "1223-ar-unsneak-chains", "1223-ar-unsneak-pit",
            // awaitbat-latehealth-1225: a secret bat whose health comes after the bat is counted, and gone it holds no BAT node
            "1225-ar-latehealth-bat",
            // nolook-1225: a saved warp no look can land is replaced before the node fires
            "1225-ar-nolook-archway", "1225-ar-nolook-spider", "1225-ar-nolook-unloaded",
            // ac-worse-1227: the search for the replacement holds up no trip
            "1227-ar-repair-aside",
            // warp-held-replan-1228: his Slime pair behind a BOOM, no way round until the wall is blown
            "1228-ar-nolook-boom", "1229-ar-crusher-replan",
            "0101-ar-ownfloor-stairs", "0101-ar-ownfloor-wizard", "0101-ar-ownfloor-railtrack",
            "0101-ar-ownfloor-cathedral", "0101-ar-ownfloor-burst",
            "1230-ar-cryptreach-path", "1230-ar-cryptreach-leave"};

    /** Relative feet height of the arena floor's top (the room's own spawn height). */
    static int F;
    static String room;
    private static final List<String> RESULTS = new ArrayList<>();

    // ============================================================================================ per-tick sampler

    /**
     * One client tick, sampled at its END. {@code out} is PacketTrace's bucket for the tick, read after the run: the
     * trace opens a bucket at START_CLIENT_TICK after the mod's own START handlers have run, so a route's use sent at
     * the start of tick n+1 lands in bucket n - right after bucket n's input packet, which is exactly the sneak state
     * the server applies to that use. So {@code shift} here is the sneak the server had for every use in {@code out}.
     */
    private record Sample(int tick, boolean shift, boolean sprint, Vec3 pos, List<String> out) {
    }

    private static final List<Sample> SAMPLES = new ArrayList<>();
    private static volatile boolean sampling;
    private static int sampleTick;
    private static boolean hooked;

    private static void startSampling(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.register(c -> {
                    if (!sampling || c.player == null) {
                        return;
                    }
                    synchronized (SAMPLES) {
                        sampleTick++;
                        SAMPLES.add(new Sample(PacketTrace.tickCount() - 1, c.player.getLastSentInput().shift(),
                                c.player.isSprinting(), c.player.position(), List.of()));
                    }
                });
            }
            synchronized (SAMPLES) {
                SAMPLES.clear();
                sampleTick = 0;
            }
            PacketTrace.start();
            // Bucket 0 is the part-tick before the first sampled tick starts: a route's START_CLIENT_TICK packets on
            // that first tick land in it, judged against the input packet already sent - the state right now.
            synchronized (SAMPLES) {
                SAMPLES.add(new Sample(0, mc.player.getLastSentInput().shift(), mc.player.isSprinting(),
                        mc.player.position(), List.of()));
            }
            sampling = true;
        });
    }

    private static List<Sample> stopSampling(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            sampling = false;
            PacketTrace.stop();
        });
        List<Sample> out = new ArrayList<>();
        synchronized (SAMPLES) {
            for (Sample x : SAMPLES) {
                out.add(new Sample(x.tick(), x.shift(), x.sprint(), x.pos(), PacketTrace.sentOn(x.tick())));
            }
        }
        return out;
    }

    private static List<Sample> useTicks(List<Sample> s) {
        List<Sample> out = new ArrayList<>();
        for (Sample x : s) {
            if (x.out().contains("use_item")) {
                out.add(x);
            }
        }
        return out;
    }

    // ============================================================================================ test

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> selected = new ArrayList<>();
        for (String c : CASES) {
            if (!Scenario.skip(c)) {
                selected.add(c);
            }
        }
        if (selected.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        room = pickRoom(ctx);
        println("room under test: " + room);
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.set(ar, "setInteractDelayTicks", 2);
            ModUnderTest.set(ar, "setChatFeedback", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{0.1f});
            Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            ModUnderTest.set(ModUnderTest.config(DX_CONFIG), "setBreakerAuraEnabled", false);
            ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true);
            // Default OFF, and every case that wants it turns it on and off itself; a scenario earlier in the client can
            // leave it on (147-sim-autosecret-lastsecret did, 2026-10-16), and then it clicks the cases' own chests.
            ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
        });
        try {
            buildRoom(ctx, 0);
            for (String c : selected) {
                long mark = LogTap.mark();
                try {
                    println("---- " + c + " ----");
                    switch (c) {
                        case "96-ar-add" -> caseAdd(ctx);
                        case "96-ar-play" -> casePlay(ctx);
                        case "96-ar-interact" -> caseInteract(ctx);
                        case "96-ar-await" -> caseAwait(ctx);
                        case "96-ar-awaitskip" -> caseAwaitSkip(ctx);
                        case "96-ar-leverwp" -> caseLeverWaypoint(ctx);
                        case "96-ar-complete" -> caseComplete(ctx);
                        case "96-ar-mimic" -> caseMimic(ctx);
                        case "96-ar-crypt" -> caseCrypt(ctx);
                        case "96-ar-breaker" -> caseBreaker(ctx);
                        case "96-ar-breakerwait" -> caseBreakerWait(ctx);
                        case "96-ar-vanillabreak" -> caseVanillaBreak(ctx);
                        case "96-ar-pingpong" -> casePingPong(ctx);
                        case "96-ar-chain" -> caseChain(ctx);
                        case "96-ar-1229-chainlag" -> SimArChainLag1229.run(ctx);
                        case "96-ar-1231-nightmare-well" -> SimNightmare1231Well.run(ctx);
                        case "96-ar-1231-item-coming" -> SimArItemLetGo1231.coming(ctx);
                        case "96-ar-1231-item-gone" -> SimArItemLetGo1231.gone(ctx);
                        case "96-ar-1231-item-stays" -> SimArItemLetGo1231.stays(ctx);
                        case "96-ar-1231-item-full" -> SimArItemLetGo1231.full(ctx);
                        case "96-ar-1231-item-fullfloat" -> SimArItemFull1231.floats(ctx);
                        case "96-ar-1225-heldpace" -> caseHeldPace(ctx);
                        case "96-ar-stackorder" -> caseStackOrder(ctx);
                        case "96-ar-1115-stack-return" -> caseStackReturn(ctx);
                        case "1203-ar-stack-late-node" -> caseNodeNumberJump(ctx, "lateend");
                        case "1126-ar-node-number-jump-later" -> caseNodeNumberJump(ctx, "later");
                        case "1126-ar-node-number-jump-skipped" -> caseNodeNumberJump(ctx, "skipped");
                        case "1126-ar-node-number-jump-control" -> caseNodeNumberJump(ctx, "control");
                        case "96-ar-crypthold" -> caseCryptHold(ctx);
                        case "96-ar-charges" -> caseCharges(ctx);
                        case "96-ar-1112-breakrules" -> caseBreakRules(ctx);
                        case "1201-simfire-column" -> caseFireColumn(ctx);
                        case "1201-simfire-punch" -> caseFirePunch(ctx);
                        case "96-ar-museum" -> caseMuseum(ctx);
                        case "96-ar-1020-boomsneak" -> caseBoomSneak(ctx);
                        case "96-ar-1126-boomdrop" -> caseBoomDrop(ctx, "drop");
                        case "96-ar-1126-boomgone" -> caseBoomDrop(ctx, "gone");
                        case "96-ar-1223-boomcool" -> caseBoomDrop(ctx, "cool");
                        case "96-ar-1223-boomempty" -> caseBoomDrop(ctx, "empty");
                        case "96-ar-1203-waterfallbrick" -> caseWaterfallBrick(ctx);
                        case "96-ar-1231-goneblock" -> caseGoneBlock(ctx);
                        case "96-ar-1016-eaten" -> caseEatenHop(ctx);
                        case "1126-arstuck-spendloop" -> caseSpendLoop(ctx);
                        case "96-ar-1016-carry" -> ArMainServerCases.carryPastAwaitless(ctx);
                        case "96-ar-1016-farstart" -> ArMainServerCases.farBeforeStart(ctx);
                        case "96-ar-1016-refused" -> ArMainServerCases.refusedWarp(ctx, true);
                        case "96-ar-1129-refused-nolanding" -> ArMainServerCases.refusedWarp(ctx, false);
                        case "96-ar-398-offnode" -> caseOffNode(ctx);
                        case "96-ar-398-regrow" -> caseRegrow(ctx);
                        case "96-ar-398-startawait" -> caseStartAwait(ctx);
                        case "96-ar-405-crypt-mapopen" -> caseCryptMapOpen(ctx);
                        case "96-ar-405-startwarp" -> caseStartWarp(ctx);
                        case "96-ar-edit" -> caseEdit(ctx);
                        case "96-ar-656-dbaddbreak" -> ArNodesCases.addBreak(ctx);
                        case "96-ar-657-dbeditattack" -> ArNodesCases.editAttack(ctx);
                        case "96-ar-658-dbreach" -> ArNodesCases.reach(ctx);
                        case "96-ar-659-ewblockwait" -> ArNodesCases.ewBlockWait(ctx);
                        case "96-ar-662-jump" -> ArNodesCases.jump(ctx);
                        case "96-ar-870-jumpn" -> ArNodesCases.jumpCount(ctx);
                        case "96-ar-872-jumpkey" -> ArNodesCases.jumpKey(ctx);
                        case "96-ar-1014-jumpcd" -> ArJumpCooldownCases.jumpCooldown(ctx);
                        case "96-ar-1014-awaitmem" -> ArRouteMemoryCases.awaitMemory(ctx);
                        case "96-ar-1014-batmem" -> ArRouteMemoryCases.batMemory(ctx);
                        case "96-ar-1126-cryptmem" -> ArRouteMemoryCases.cryptMemory(ctx);
                        case "96-ar-1126-batdead" -> ArRouteMemoryCases.batDead(ctx);
                        case "96-ar-1126-batgoal" -> ArRouteMemoryCases.batGoal(ctx);
                        case "96-ar-1014-routedroom" -> ArRouteMemoryCases.routedRoom(ctx);
                        case "96-ar-1014-puzzlehold" -> ArRouteMemoryCases.puzzleHold(ctx);
                        case "96-ar-1015-landpickup" -> ArMainServerCases.landPickup(ctx);
                        case "96-ar-1015-earlyskip" -> ArMainServerCases.earlySkip(ctx);
                        case "96-ar-1015-mimicskip" -> ArMainServerCases.mimicSkip(ctx);
                        case "96-ar-1101-ecancel" -> caseEmergencyCancel(ctx);
                        case "96-ar-1225-phonestop" -> casePhoneStop(ctx);
                        case "96-ar-1118-nodechain" -> Ar1118Cases.nodeChain(ctx);
                        case "96-ar-1229-lookform" -> caseLookForm(ctx);
                        case "96-ar-1102-secrettaken" -> caseSecretTaken(ctx);
                        case "96-ar-1202-breakerdest" -> caseBreakerDest(ctx);
                        case "96-ar-1015-warpclick" -> ArMainServerCases.warpAfterClick(ctx);
                        case "96-ar-1223-clickitem" -> ArMainServerCases.clickItem(ctx);
                        case "96-ar-1015-puzzleclick" -> ArMainServerCases.puzzleWarpAfterClick(ctx);
                        case "96-ar-1015-serverlag" -> ArServerLagCases.serverLag(ctx);
                        case "96-ar-1015-pathland" -> ArPathLandCases.pathLand(ctx);
                        case "96-ar-1202-unpaired" -> ArPathLandCases.unpairedChain(ctx);
                        case "96-ar-1223-refused-next" -> ArPathLandCases.refusedNext(ctx);
                        case "96-ar-1229-stale-refire" -> ArPathLandCases.staleRefire(ctx);
                        case "96-ar-1015-reaim" -> ArReaimCases.reaim(ctx);
                        case "96-ar-1016-activeframe" -> ArRenderCases.activeFrame(ctx);
                        case "96-ar-1016-keyawait" -> ArRedstoneKeyCases.keyAwait(ctx);
                        case "96-ar-1016-keyaura" -> ArRedstoneKeyCases.keyAura(ctx);
                        case "96-ar-1016-keyreach" -> ArRedstoneKeyCases.keyReach(ctx);
                        case "96-ar-1016-auranoawait" -> ArAuraAwaitCases.noAwait(ctx);
                        case "96-ar-1016-auraawait" -> ArAuraAwaitCases.await(ctx);
                        case "96-ar-dbedit" -> caseDbEdit(ctx);
                        case "96-ar-mapopen" -> caseMapOpen(ctx);
                        case "96-ar-mapopen-aim" -> caseMapOpenAim(ctx);
                        case "96-ar-screen" -> caseScreen(ctx);
                        case "96-ar-path" -> casePath(ctx);
                        case "96-ar-rotate" -> caseRotate(ctx);
                        case "96-ar-644-mimic-warp" -> caseMimicWarp(ctx, MIMIC_MODES);
                        case "96-ar-651-mimic-legit-pitch" -> caseMimicWarp(ctx, LEGIT_AURA_HYPE);
                        case "96-ar-639-legit-warp-exact" -> caseLegitWarpExact(ctx);
                        case "96-ar-653-crypt-straight-down" -> caseCryptStraightDown(ctx);
                        case "96-ar-1013-bat" -> caseBatNode(ctx);
                        case "96-ar-1115-arnoback-giveup" -> caseArNoBack(ctx, false);
                        case "96-ar-1115-arnoback-control" -> caseArNoBack(ctx, true);
                        case "96-ar-1015-batpresent" -> caseBatPresent(ctx);
                        case "96-ar-1015-batseek" -> caseBatSeek(ctx);
                        case "96-ar-1129-batvanish" -> caseBatVanish(ctx, true);
                        case "96-ar-1129-batgone" -> caseBatVanish(ctx, false);
                        case "96-ar-1231-batalive" -> ArBatAliveCases.batAlive(ctx);
                        case "96-ar-1231-batchunk" -> SimBatChunkCases.batChunk(ctx);
                        case "96-ar-1202-awaitbat-race" -> caseAwaitBat(ctx, true);
                        case "96-ar-1202-awaitbat-batonly", "96-ar-1202-awaitbat-nopending" -> caseAwaitBat(ctx, false);
                        case "96-ar-1231-spentbat" -> ArSpentBat1231Cases.spentBat(ctx);
                        case "96-ar-1017-bridges" -> caseBridges(ctx);
                        case "1018-ar-keyspot-empty" -> caseKeySpotEmpty(ctx);
                        case "1122-ar-steporder" -> caseStepOrder(ctx);
                        case "96-ar-1026-range-savedoff" -> ArRangeCases.savedOff(ctx);
                        case "96-ar-1026-range-on" -> ArRangeCases.on(ctx);
                        case "96-ar-1026-range-noitem" -> ArRangeCases.noItem(ctx);
                        case "1115-acslow-blocked" -> ArRangeCases.acslowBlocked(ctx);
                        case "1115-acslow-gone" -> ArRangeCases.acslowGone(ctx);
                        case "1231-acslow-nothingbehind" -> ArRangeCases.nothingBehind(ctx);
                        case "1126-ar-sameblock-pair" -> ArRangeCases.sameBlockPair(ctx);
                        case "1126-im-failreason" -> ArRangeCases.imFailReason(ctx);
                        case "1212-im-failreason-acquiet" -> ArRangeCases.imFailQuietUnderAutoClear(ctx);
                        case "1123-arholds-graphfirst" -> ArRangeCases.graphFirst(ctx);
                        case "1223-ewplan-reach" -> ArRangeCases.ewReach(ctx);
                        case "1223-ewplan-covered" -> ArRangeCases.ewCovered(ctx);
                        case "0101-ewplan-covered-onward" -> ArRangeCases.ewCoveredOnward(ctx);
                        case "0101-ewplan-covered-beside" -> ArRangeCases.ewCoveredBeside(ctx);
                        case "1223-ewplan-noland" -> ArRangeCases.ewNoLanding(ctx);
                        case "1223-ewplan-refused" -> ArMainServerCases.refusedForGood(ctx);
                        case "1223-ewplan-race" -> ArRangeCases.ewRace(ctx);
                        case "1125-arstuck-hold" -> ArNodesCases.stuckHold(ctx);
                        case "1115-acslow2-await" -> ArMainServerCases.acslow2AwaitNothing(ctx);
                        case "1130-ar-item-below" -> ArMainServerCases.itemBelow(ctx);
                        case "1130-ar-item-absent" -> ArMainServerCases.itemAbsent(ctx);
                        case "1228-ar-item-full" -> ArMainServerCases.itemFull(ctx);
                        case "96-ar-1202-awaitfar" -> ArMainServerCases.awaitFar(ctx);
                        case "1203-ar-awaitletgo" -> ArMainServerCases.awaitLetGo(ctx);
                        case "1205-ar-pit-chest-await" -> ArMainServerCases.secretAwait(ctx, new int[]{11, F, 6}, false, 5, 0);
                        case "0101-ar-essence-skin" -> {
                            plainHeadFirst = true;
                            try {
                                ArMainServerCases.secretAwait(ctx, new int[]{11, F, 9}, true, 3, 0);
                            } finally {
                                plainHeadFirst = false;
                            }
                        }
                        case "0101-ar-await-batsoon" -> ArMainServerCases.awaitBatSoon(ctx);
                        case "1225-ar-essence-await" -> ArMainServerCases.secretAwait(ctx, new int[]{11, F, 9}, true, 2, 0);
                        case "1225-ar-standeye-await" -> ArMainServerCases.secretAwait(ctx, new int[]{17, F + 5, 7}, false, 0, 0);
                        case "0101-ar-keyawait-item" -> ArKeyItem0101Cases.run(ctx);
                        case "1231-ar-hidden-chest" -> ArMainServerCases.hiddenChest(ctx);
                        case "1231-ar-stall-await" -> ArMainServerCases.secretAwait(ctx, new int[]{11, F, 6}, false, 5, 3000);
                        case "1224-ar-await-batfar" -> ArMainServerCases.awaitBatFar(ctx);
                        case "1230-ar-await-batseen" -> ArMainServerCases.awaitBatSeen(ctx);
                        case "1223-ar-unsneak-add" -> ArUnsneakCases.add(ctx);
                        case "1223-ar-unsneak-mid" -> ArUnsneakCases.mid(ctx);
                        case "1224-ar-unsneak-slab" -> ArUnsneakCases.slab(ctx);
                        case "1223-ar-unsneak-chains" -> ArUnsneakCases.route(ctx, "Chains", ArUnsneakCases.CHAINS_ROUTE, new int[]{17, 86, 14});
                        case "1223-ar-unsneak-pit" -> ArUnsneakCases.route(ctx, "Pit", ArUnsneakCases.PIT_ROUTE, new int[]{113, 92, 28});
                        case "1225-ar-latehealth-bat" -> ArMainServerCases.lateHealthBat(ctx);
                        case "1225-ar-nolook-archway" -> caseNoLook(ctx, "Archway", NOLOOK_ARCHWAY, null);
                        case "1227-ar-repair-aside" -> caseRepairAside(ctx);
                        case "1228-ar-nolook-boom" -> caseNoLookBoom(ctx);
                        case "1230-ar-cryptreach-path" -> SimArCryptReach1230.run(ctx, true);
                        case "1230-ar-cryptreach-leave" -> SimArCryptReach1230.run(ctx, false);
                        case "1229-ar-crusher-replan" -> caseCrusherReplan(ctx);
                        case "0101-ar-ownfloor-stairs" -> SimArOwnFloor0101.run(ctx, "stairs");
                        case "0101-ar-ownfloor-wizard" -> SimArOwnFloor0101.run(ctx, "wizard");
                        case "0101-ar-ownfloor-railtrack" -> SimArOwnFloor0101.run(ctx, "railtrack");
                        case "0101-ar-ownfloor-cathedral" -> SimArOwnFloor0101.run(ctx, "cathedral");
                        case "0101-ar-ownfloor-burst" -> SimArOwnFloor0101.run(ctx, "burst");
                        case "1225-ar-nolook-spider" -> caseNoLook(ctx, "Spider", NOLOOK_SPIDER, null);
                        case "1225-ar-nolook-unloaded" -> caseNoLook(ctx, "Archway", NOLOOK_ARCHWAY, new int[]{55, 82, 16});
                        case "96-ar-1017-mimicaim" -> caseMimicAim(ctx);
                        case "96-ar-1015-cryptaim" -> caseCryptAim(ctx);
                        case "96-ar-1225-cryptagain" -> caseCryptRoom(ctx, "Buttons", 41.5, 83.688, 57.5, 131.686f,
                                51.205f, 103.147f, 89.094f, true);
                        case "96-ar-1225-cryptunder" -> caseCryptRoom(ctx, "Crypt", 36.5, 67.0, 15.5, 90.144f,
                                79.193f, 90.144f, 79.193f, false);
                        case "96-ar-1201-both-hype" -> caseWeaponBoth(ctx, "hype", 18, "Hyperion", "Wither Impact", false);
                        case "96-ar-1201-both-sceptre-out" -> caseWeaponBoth(ctx, "sceptre-out", 23, "Spirit Sceptre", "Spirit Sceptre", false);
                        case "96-ar-1201-both-lowmana" -> caseWeaponBoth(ctx, "lowmana", 18, "Spirit Sceptre", "Spirit Sceptre", true);
                        case "96-ar-1128-cryptnokill" -> caseCryptNoKill(ctx);
                        case "96-ar-1202-cryptlever" -> caseCryptLever(ctx);
                        case "96-ar-1223-crypthold" -> caseCryptQuick(ctx, false, false);
                        case "96-ar-1223-bathold" -> caseCryptQuick(ctx, true, false);
                        case "96-ar-1223-cryptsecond" -> caseCryptSecond(ctx, false);
                        case "96-ar-1225-princecast" -> caseCryptQuick(ctx, false, true);
                        case "96-ar-1225-princeline" -> caseCryptSecond(ctx, true);
                        case "96-ar-1223-lowblock" -> caseLowBlock(ctx);
                        case "96-ar-1223-usetoggle" -> caseUseToggle(ctx);
                        case "96-ar-1129-simskipkills" -> caseSimSkipKills(ctx);
                        case "96-ar-1013-breakerfall" -> caseBreakerFall(ctx);
                        case "96-ar-1201-spider-burst" -> caseBreakerSpiderBurst(ctx);
                        case "96-ar-1229-crouchpick" -> caseCrouchPick(ctx);
                        case "96-ar-1201-breaker-regrow" -> caseBreakerRegrow(ctx);
                        case "96-ar-1202-burst-looks" -> caseBurstLooks(ctx);
                        case "96-ar-1202-onetick" -> caseOneTickBreaker(ctx);
                        case "96-ar-786-obvious-only" -> caseObviousOnly(ctx);
                        case "96-ar-920-nostart-mapwarp" -> caseNoStartMapWarp(ctx);
                        case "96-ar-960-redo-restore" -> caseRedoRestore(ctx);
                        default -> {
                        }
                    }
                    if (caseSkip != null) {
                        RESULTS.add(c + " SKIP - " + caseSkip);
                        System.out.println("[" + c + "] SKIP - " + caseSkip);
                        caseSkip = null;
                        continue;
                    }
                    RESULTS.add(c + " PASS");
                    System.out.println("[" + c + "] PASS");
                } catch (Throwable t) {
                    RESULTS.add(c + " FAIL: " + t.getMessage());
                    System.out.println("[" + c + "] FAIL: " + t);
                    for (String l : tail(LogTap.since(mark), 60)) {
                        System.out.println("[" + c + "]   log: " + l);
                    }
                    SuiteVerdict.failCase(c, t);
                    // A case that threw can leave a route running or a screen open; the next starts clean.
                    ctx.runOnClient(mc -> {
                        McCompat.setScreen(mc, null);
                        ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                    });
                    if (ctx.computeOnClient(mc -> mc.level == null)) {
                        break;
                    }
                }
            }
        } finally {
            teardown(ctx);
        }
        System.out.println("[" + NAME + "] SUMMARY");
        for (String r : RESULTS) {
            System.out.println("[" + NAME + "]   " + r);
        }
    }

    // ============================================================================================ cases

    /** /ar add of every type through the chat command: snapping, numbering, the file, and each firing on add. */
    private void caseAdd(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        // ---- ew start: aimed from S (6,6) at the floor at T (14,6) ----
        tpRel(ctx, 6.3, 6.7, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
        startSampling(ctx);
        cmd(ctx, "/ar add ew start");
        Vec3 landed = waitLanded(ctx, 14, 6, 60);
        List<Sample> s = stopSampling(ctx);
        check(landed != null, "/ar add ew start did not warp him to (14,6) - fire on add; he is at " + relPos(ctx));
        check(useTicks(s).size() == 1, "fire on add sent " + useTicks(s).size() + " use_item packet(s), expected 1");
        JsonArray nodes = fileNodes(ctx);
        check(nodes.size() == 1, "file has " + nodes.size() + " node(s) after the first add");
        JsonObject n1 = nodes.get(0).getAsJsonObject();
        check("ETHERWARP".equals(n1.get("type").getAsString()) && n1.has("start"), "node 1 is not an ETHERWARP start: " + n1);
        checkSnapped(n1, 6, 6);
        check(n1.has("landing"), "the etherwarp node saved no landing: " + n1);

        // ---- walk at T facing +Z: sprints until the wall at z 27 ----
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        ctx.waitTicks(5);
        startSampling(ctx);
        cmd(ctx, "/ar add walk");
        ctx.waitTicks(80);
        s = stopSampling(ctx);
        Vec3 after = relPos(ctx);
        boolean sprinted = s.stream().anyMatch(Sample::sprint);
        check(after.z > 20, "/ar add walk did not sprint him toward +z (he is at " + after + ")");
        check(sprinted, "the walk never sprinted");
        check(s.stream().noneMatch(Sample::shift), "the walk sent shift down");
        // The walk may still be held against the wall. Until mod no-stop-corrections the placing tp below stopped it
        // ("you moved the camera"); a server move never stops a route now, so the held walk turned him back to its yaw
        // after the tp and the boom was recorded facing the wall. End it the way he would.
        cmd(ctx, "/ar stop");
        ctx.waitTicks(2);

        // ---- boom at (20,20) facing +X at cracked bricks at (22,F..F+1,20) ----
        crackedWall(ctx, 22, 20);
        tpRel(ctx, 20.5, 20.5, -90f, 0f);
        ctx.waitTicks(5);
        println("before /ar add boom: at " + relPos(ctx) + ", yaw " + ctx.computeOnClient(mc -> mc.player.getYRot())
                + ", bricks " + blockState(ctx, 22, F + 1, 20) + " / " + blockState(ctx, 22, F, 20));
        cmd(ctx, "/ar add boom");
        boolean broke = waitFor(ctx, 60, () -> blockAir(ctx, 22, F + 1, 20) && blockAir(ctx, 22, F, 20));
        check(broke, "/ar add boom did not blow the cracked bricks in front of him");

        // ---- breaker at (20,10): fires with no blocks, then /ar edit db picks two, then it breaks them ----
        setBlocks(ctx, Map.of(new int[]{22, F, 10}, Blocks.STONE.defaultBlockState(),
                new int[]{22, F + 1, 10}, Blocks.STONE.defaultBlockState()));
        tpRel(ctx, 20.5, 10.5, -90f, 0f);
        ctx.waitTicks(5);
        long m = LogTap.mark();
        cmd(ctx, "/ar add breaker start");
        ctx.waitTicks(10);
        check(logHas(m, "DUNGEON_BREAKER acted 0 tick(s) after firing") || logHas(m, "DUNGEON_BREAKER acted"),
                "the breaker node did not fire on add");
        cmd(ctx, "/ar edit db");
        ctx.waitTicks(3);
        // Edit mode picks only with the Dungeon Breaker in hand (mod ar-breaker-wait); any other item clicks normally.
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(2);
        long mPick = LogTap.mark();
        startSampling(ctx);
        rightClick(ctx, 22, F, 10, Direction.WEST);
        ctx.waitTicks(3);
        rightClick(ctx, 22, F + 1, 10, Direction.WEST);
        ctx.waitTicks(3);
        cmd(ctx, "/ar edit db");
        // Long enough for the breaker re-fire to have acted: on main it read the two picks as blocks grown back on the
        // node he stands on and broke them the tick edit mode closed (2026-10-15).
        ctx.waitTicks(20);
        s = stopSampling(ctx);
        int pickDigs = 0;
        for (Sample x : s) {
            pickDigs += (int) x.out().stream().filter("player_action"::equals).count();
        }
        boolean refiredOnPick = logHas(mPick, "standing while he is on it");
        println("picks: " + pickDigs + " player_action packet(s) from the picks to 20 ticks after edit mode closed,"
                + " re-fire logged " + refiredOnPick);
        check(pickDigs == 0, "picking (and closing edit mode) sent " + pickDigs + " dig packet(s)");
        check(!refiredOnPick, "closing edit mode re-fired the breaker node on the blocks he had just picked");
        nodes = fileNodes(ctx);
        JsonObject br = nodes.get(3).getAsJsonObject();
        check("DUNGEON_BREAKER".equals(br.get("type").getAsString()) && br.has("blocks")
                && br.getAsJsonArray("blocks").size() == 2, "the breaker did not save its two picked blocks: " + br);
        // Picking breaks nothing (killer560, 2026-10-11; 96-ar-656-dbaddbreak).
        check(!blockAir(ctx, 22, F, 10) && !blockAir(ctx, 22, F + 1, 10), "edit mode broke a block it should only have picked");
        // Step off and back on: the start node arms and breaks both.
        tpRel(ctx, 20.5, 14.5, -90f, 0f);
        ctx.waitTicks(10);
        startSampling(ctx);
        tpRel(ctx, 20.5, 10.5, -90f, 0f);
        boolean broken = waitFor(ctx, 60, () -> blockAir(ctx, 22, F, 10) && blockAir(ctx, 22, F + 1, 10));
        s = stopSampling(ctx);
        check(broken, "the breaker node did not break its two blocks when he stepped back on");
        int digs = 0;
        for (Sample x : s) {
            digs += (int) x.out().stream().filter("player_action"::equals).count();
        }
        check(digs >= 2, "only " + digs + " player_action packet(s) for two breaker blocks");

        // ---- use at (10,20) facing -Z with the AOTV in hand (Instant Transmission) ----
        // The breaker's route is still running, and a node added under a running route is only latched.
        cmd(ctx, "/ar stop");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        tpRel(ctx, 10.5, 20.5, 180f, 0f);
        ctx.waitTicks(5);
        startSampling(ctx);
        cmd(ctx, "/ar add use");
        ctx.waitTicks(30);
        s = stopSampling(ctx);
        Vec3 u = relPos(ctx);
        check(u.z < 16, "/ar add use did not transmit him toward -z (at " + u + ")");
        List<Sample> uses = useTicks(s);
        StringBuilder trace = new StringBuilder();
        for (Sample x : s) {
            trace.append(String.format(" | t%d shift=%s %s", x.tick(), x.shift(), x.out()));
        }
        check(!uses.isEmpty() && !uses.get(0).shift(), "the use node's use went out while shift was down:" + trace);

        nodes = fileNodes(ctx);
        String[] types = {"ETHERWARP", "WALK", "BOOM", "DUNGEON_BREAKER", "USE_ITEM"};
        check(nodes.size() == 5, "expected 5 nodes in the file, found " + nodes.size());
        for (int i = 0; i < 5; i++) {
            check(types[i].equals(nodes.get(i).getAsJsonObject().get("type").getAsString()),
                    "node " + (i + 1) + " is " + nodes.get(i) + ", expected " + types[i]);
        }
        checkSnapped(nodes.get(2).getAsJsonObject(), 20, 20);
        // Only one start: the breaker took it from the ew.
        int starts = 0;
        for (JsonElement e : nodes) {
            starts += e.getAsJsonObject().has("start") ? 1 : 0;
        }
        check(starts == 1 && nodes.get(3).getAsJsonObject().has("start"), "start was not moved to the breaker");
        check(nodes.get(4).getAsJsonObject().has("item"), "the use node saved no item");
        // Refusals: await:x and an unknown type add nothing.
        cmd(ctx, "/ar add ew await:x");
        // "jump" was the unknown word here until mod ar-nodes made it a node type (96-ar-662-jump).
        cmd(ctx, "/ar add hop");
        ctx.waitTicks(5);
        check(fileNodes(ctx).size() == 5, "a refused /ar add still added a node");
        // A bare "await:" (what tab completion leaves) means await:1 (killer560, 2026-10-06). The node waits for its
        // secret, so adding it does not warp.
        cmd(ctx, "/ar add ew await:");
        ctx.waitTicks(5);
        nodes = fileNodes(ctx);
        check(nodes.size() == 6, "/ar add ew await: added no node (file has " + nodes.size() + ")");
        if (nodes.size() == 6) {
            JsonObject bare = nodes.get(5).getAsJsonObject();
            check(bare.has("awaitEnabled") && bare.get("awaitEnabled").getAsBoolean()
                    && bare.has("amount") && bare.get("amount").getAsInt() == 1,
                    "/ar add ew await: saved " + bare + ", expected await enabled with amount 1");
        }
        cmd(ctx, "/ar stop");
    }

    /**
     * Playback of a hand-written path-less route: S --ew--> T, where a stack of boom / ew / breaker (added in that
     * order) must fire breaker, boom, ew; T --ew--> U; walk at U sprints to (22,26); an await:1 etherwarp there
     * waits for a chest secret (whose screen does not stop it) and then warps to (14,26); a use node there sends its
     * use with shift up.
     */
    private void casePlay(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        crackedWall(ctx, 14, 3);
        setBlocks(ctx, Map.of(new int[]{15, F, 8}, Blocks.STONE.defaultBlockState(),
                new int[]{16, F, 8}, Blocks.STONE.defaultBlockState(),
                new int[]{24, F, 24}, Blocks.CHEST.defaultBlockState()));
        List<JsonObject> n = new ArrayList<>();
        n.add(ew(6, 6, 14, 6, true));                        // #1
        JsonObject boom = node("BOOM", 14, 6, 180f, 0f);      // #2
        n.add(boom);
        n.add(ew(14, 6, 22, 6, false));                      // #3
        JsonObject br = node("DUNGEON_BREAKER", 14, 6, 0f, 0f); // #4
        JsonArray blocks = new JsonArray();
        blocks.add("15 " + (F) + " 8");
        blocks.add("16 " + (F) + " 8");
        br.add("blocks", blocks);
        n.add(br);
        n.add(node("WALK", 22, 6, 0f, 0f));                  // #5
        JsonObject w = ew(22, 26, 14, 26, false);             // #6
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        n.add(w);
        JsonObject use = node("USE_ITEM", 14, 26, 180f, 0f);  // #7
        use.addProperty("item", "ASPECT_OF_THE_VOID");
        n.add(use);
        writeRoute(ctx, n);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        tpRel(ctx, 4.5, 6.5, 0f, 0f);
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        startSampling(ctx);
        tpRel(ctx, 6.5, 6.5, -90f, 0f);
        // Through T's stack, to U, the walk, and into the await.
        boolean atAwait = waitFor(ctx, 200, () -> logHas(mark, "Node #6 ETHERWARP begins"));
        check(atAwait, "the route never reached the await node #6 (at " + relPos(ctx) + ")");
        ctx.waitTicks(60);
        List<Sample> before = stopSampling(ctx);
        // ---- the stack order at T ----
        int i4 = logIndex(mark, "Node #4 DUNGEON_BREAKER acted");
        int i2 = logIndex(mark, "Node #2 BOOM acted");
        int i3 = logIndex(mark, "Node #3 ETHERWARP acted");
        check(i4 >= 0 && i2 > i4 && i3 > i2, "T's stack did not fire breaker, boom, ew (log order " + i4 + ", " + i2
                + ", " + i3 + ")");
        check(blockAir(ctx, 14, F + 1, 4), "the stacked boom broke nothing");
        check(blockAir(ctx, 15, F, 8) && blockAir(ctx, 16, F, 8), "the stacked breaker did not break both blocks");
        // ---- each action on the tick it fired ----
        // A breaker or boom whose first block the look the server has does not strike turns first: one tick (mod
        // multibreak-1102, killer560 2026-11-02 "Spend the extra tick").
        for (String t : new String[]{"Node #4 DUNGEON_BREAKER acted 1 tick", "Node #2 BOOM acted 1 tick"}) {
            String zero = t.replace("acted 1 tick", "acted 0 tick");
            check(logHas(mark, zero) || logHas(mark, t), "missing \"" + zero + "\" or one tick later");
        }
        for (String t : new String[]{"Node #3 ETHERWARP acted 0 tick", "Node #5 WALK acted 0 tick"}) {
            check(logHas(mark, t), "missing \"" + t + "\" - an action took longer than its firing tick");
        }
        // No look lands this floor block from both eye heights, so #1's use waits until the sneak is 3 ticks old: sooner,
        // Hypixel may cast from the standing eye and overshoot. A tick-start use lands in the bucket of the tick before
        // (see the sampler), so that is 2 buckets after the sneak's.
        int sneakTick = before.stream().filter(Sample::shift).mapToInt(Sample::tick).findFirst().orElse(-1);
        int useTick = useTicks(before).stream().mapToInt(Sample::tick).findFirst().orElse(-1);
        println("first etherwarp: sneak on tick " + sneakTick + ", use on tick " + useTick);
        check(sneakTick >= 0 && useTick - sneakTick == 2, "the first etherwarp's use went " + (useTick - sneakTick)
                + " tick(s) after its sneak (sneak " + sneakTick + ", use " + useTick + "), expected 2");
        check(logHas(mark, "from both the standing and the crouched eye"), "the first etherwarp waited for another reason");
        check(logHasAll(mark, "Node #3 ETHERWARP acted 0 tick(s)", "sneak already held"),
                "the sneak was not held from #1 through the stack into #3");
        // ---- sneak: down every tick from #1's use to #3's use, up for the walk ----
        List<Sample> uses = useTicks(before);
        check(uses.size() >= 2, "expected the two etherwarp uses before the await, saw " + uses.size());
        if (uses.size() >= 2) {
            for (Sample x : before) {
                if (x.tick() >= uses.get(0).tick() && x.tick() <= uses.get(1).tick()) {
                    check(x.shift(), "shift was up on tick " + x.tick() + " between the #1 and #3 etherwarps");
                }
            }
        }
        check(logHas(mark, "Sneak released after node #3: next is #5 WALK"), "the sneak was not released for the walk");
        check(before.stream().anyMatch(Sample::sprint), "the walk never sprinted");
        // ---- the await: nothing sent while it waits ----
        check(uses.size() == 2, "a use went out while #6 was awaiting a secret (" + uses.size() + " uses)");
        check(relPos(ctx).distanceTo(new Vec3(22.5, F, 26.5)) < 1.5, "he is not on the await node: " + relPos(ctx));
        // ---- click the chest: the click is the secret ----
        // killer560 (2026-10-05): the await is met "once it detects I actually click something". On Hypixel the server
        // credits a chest on the click packet itself and the window is only its view, arriving a round trip later; so
        // the route may warp before the window, and the secret is not lost. The window can arrive either side of the
        // warp - here, before it on 26.1.2 and not at all before it on 26.2 (measured 2026-10-05, 3/3) - and both
        // orders are right, as long as the click was credited and a window that arrives late does not end the route.
        int found0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound"));
        startSampling(ctx);
        rightClick(ctx, 24, F, 24, Direction.UP);
        boolean met = waitFor(ctx, 60, () -> awaitMet(mark));
        check(met, "the await never saw the chest click");
        check(logHas(mark, "await secret 1: chest at"), "the await was not met by the chest click");
        check(waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE,
                "secretsFound")) > found0), "the sim did not credit the chest secret for the click");
        // Which came first: the chest's window, or #6's warp.
        check(waitFor(ctx, 40, () -> logHas(mark, "Node #6 ETHERWARP acted")
                        || ctx.computeOnClient(mc -> McCompat.screen(mc) != null)),
                "after the click neither the chest window opened nor #6 acted");
        boolean windowFirst = !logHas(mark, "Node #6 ETHERWARP acted");
        println("96-ar-play: " + (windowFirst ? "the chest window came before the warp"
                : "the warp went out before any window"));
        Vec3 l6;
        if (windowFirst) {
            // The window came first: the route waits under it, sends nothing, and warps once it is closed.
            check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")),
                    "the chest's screen stopped the route");
            check(useTicks(stopSampling(ctx)).isEmpty(), "the etherwarp went out while the chest screen was open");
            startSampling(ctx);
            ctx.runOnClient(mc -> mc.player.closeContainer());
            l6 = waitLanded(ctx, 14, 26, 60);
            check(l6 != null, "#6 did not warp after the screen closed (at " + relPos(ctx) + ")");
        } else {
            // The click met the await before any window: #6 warps at once. Hypixel's window then arrives a round trip
            // late, after the warp - emulated here as a container the server opens once #6 has acted (a chest GUI with
            // no distance check, as Hypixel's are). It must hold the route like the chest's own window, not stop it.
            check(waitFor(ctx, 20, () -> logHas(mark, "Node #6 ETHERWARP acted")), "#6 did not act after the click");
            openLateWindow(ctx);
            check(waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null)),
                    "the late chest window never opened");
            ctx.waitTicks(10);
            check(!logHas(mark, "Stopped: a screen opened"), "the chest window arriving after the warp stopped the route");
            check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")),
                    "the route is not running under the late chest window");
            check(!logHas(mark, "Node #7 USE_ITEM acted"), "#7 fired under the late chest window");
            l6 = waitLanded(ctx, 14, 26, 5);
            check(l6 != null, "#6's warp did not land (at " + relPos(ctx) + ")");
            ctx.runOnClient(mc -> mc.player.closeContainer());
        }
        ctx.waitTicks(30);
        List<Sample> afterChest = stopSampling(ctx);
        List<Sample> uses2 = useTicks(afterChest);
        check(uses2.size() == 2, "expected #6's etherwarp and #7's use after the chest, saw " + uses2.size());
        if (uses2.size() == 2) {
            check(uses2.get(0).shift(), "#6's etherwarp went out without shift");
            check(!uses2.get(1).shift(), "#7's use went out with shift down");
        }
        check(relPos(ctx).z < 22, "#7's Instant Transmission did not move him toward -z (" + relPos(ctx) + ")");
        check(logHas(mark, "complete"), "the route did not complete");
    }

    /**
     * A breaker node of six blocks: with Breaker Aura's Multi Break on every START_DESTROY_BLOCK goes on the firing
     * tick; off, one per interact-delay tick; and with fewer charges than blocks (after a real 17-block node) it waits
     * and sends all six in one burst.
     */
    private void caseBreaker(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] six = {{12, 0}, {13, 0}, {14, 0}, {12, 1}, {13, 1}, {14, 1}};
        // Mod gridexp-1102 removed Multi Break (GrimAC MultiBreak): one dig a tick, the first after a tick of turn at most.
        boolean hasMulti = ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak());
        // Mod multibreak-1102 restored Multi Break at one block a server tick (GrimAC MultiBreak): no burst on any value.
        boolean burst = hasMulti && !ctx.computeOnClient(mc -> ModUnderTest.multiBreakOneATick());
        try {
            for (boolean multi : hasMulti ? new boolean[]{true, false} : new boolean[]{false}) {
                ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", multi));
                Map<int[], BlockState> put = new HashMap<>();
                JsonArray blocks = new JsonArray();
                for (int[] b : six) {
                    put.put(new int[]{b[0], F + b[1], 12}, Blocks.STONE.defaultBlockState());
                    blocks.add(b[0] + " " + (F + b[1]) + " 12");
                }
                setBlocks(ctx, put);
                JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
                br.add("blocks", blocks);
                br.addProperty("start", true);
                writeRoute(ctx, List.of(br));
                tpRel(ctx, 13.5, 8.5, 0f, 0f);
                ctx.waitTicks(40);   // charges back up
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 13.5, 10.5, 0f, 0f);
                boolean gone = waitFor(ctx, 60, () -> {
                    for (int[] b : six) {
                        if (!blockAir(ctx, b[0], F + b[1], 12)) {
                            return false;
                        }
                    }
                    return true;
                });
                List<Sample> s = stopSampling(ctx);
                int most = 0;
                int total = 0;
                for (Sample x : s) {
                    int c = (int) x.out().stream().filter("player_action"::equals).count();
                    most = Math.max(most, c);
                    total += c;
                }
                println("breaker, multi break " + (multi ? "ON" : "OFF") + ": " + total + " dig(s), at most " + most
                        + " on one tick, all gone " + gone);
                check(gone, "multi break " + multi + ": not all six blocks broke");
                check(total == 6, "multi break " + multi + ": " + total + " dig packets for six blocks");
                check(multi && burst ? most == 6 : most == 1, "multi break " + multi + ": " + most + " digs on one tick");
                // Mod multibreak-1102 digs only on a look the server has already processed: an unaimed first block costs a tick.
                check(logHas(m, "DUNGEON_BREAKER acted 0 tick(s)") || logHas(m, "DUNGEON_BREAKER acted 1 tick(s)"),
                        "the breaker did not act within a tick of firing");
                tpRel(ctx, 13.5, 6.5, 0f, 0f);
                ctx.waitTicks(5);
            }
            // ---- fewer charges than blocks: a 17-block node first, then the six at once ----
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
            Map<int[], BlockState> put = new HashMap<>();
            JsonArray big = new JsonArray();
            for (int i = 0; i < 17; i++) {
                int x = 8 + (i % 9);
                int y = F + (i / 9);
                put.put(new int[]{x, y, 18}, Blocks.STONE.defaultBlockState());
                big.add(x + " " + y + " 18");
            }
            JsonArray blocks = new JsonArray();
            for (int[] b : six) {
                put.put(new int[]{b[0], F + b[1], 12}, Blocks.STONE.defaultBlockState());
                blocks.add(b[0] + " " + (F + b[1]) + " 12");
            }
            setBlocks(ctx, put);
            JsonObject drain = node("DUNGEON_BREAKER", 12, 16, 0f, 0f);
            drain.add("blocks", big);
            drain.addProperty("start", true);
            JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
            br.add("blocks", blocks);
            writeRoute(ctx, List.of(drain, br));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
            tpRel(ctx, 12.5, 14.5, 0f, 0f);
            ctx.waitTicks(40);
            long m = LogTap.mark();
            tpRel(ctx, 12.5, 16.5, 0f, 0f);
            // One a tick (no Multi Break, mod gridexp-1102) the 17-block drain takes 17 ticks, not one: let it finish, or
            // its last digs land in the sampled window (7 digs for six blocks, 96-ar-breaker 2026-11-02).
            ctx.waitTicks(burst ? 4 : 24);
            startSampling(ctx);
            tpRel(ctx, 13.5, 10.5, 0f, 0f);
            // Since mod ar-breaker-wait a node short of charges waits for them (2 a second) and then breaks all six
            // at once - never a partial burst. 96-ar-breakerwait measures the wait itself.
            waitFor(ctx, 160, () -> {
                for (int[] b : six) {
                    if (!blockAir(ctx, b[0], F + b[1], 12)) {
                        return false;
                    }
                }
                return true;
            });
            List<Sample> s = stopSampling(ctx);
            int total = 0;
            int most = 0;
            for (Sample x : s) {
                int c = (int) x.out().stream().filter("player_action"::equals).count();
                total += c;
                most = Math.max(most, c);
            }
            int charges = -1;
            java.util.regex.Pattern cp = java.util.regex.Pattern.compile("Breaker: 6 block\\(s\\) queued, (\\d+) charge");
            for (String l : LogTap.since(m)) {
                java.util.regex.Matcher mm = cp.matcher(l);
                if (mm.find()) {
                    charges = Integer.parseInt(mm.group(1));
                }
            }
            println("drained breaker: " + charges + " charge(s) read, " + total + " dig(s) sent for 6 blocks, at most "
                    + most + " on one tick");
            check(charges >= 0, "the second breaker node never fired");
            check(total == 6 && most == (burst ? 6 : 1), "charges " + charges + ": " + total + " digs, " + most
                    + " on one tick - expected the six " + (burst ? "in one burst" : "one a tick"));
            if (charges < 6) {
                check(logHas(m, "breaker charges (have"), "with " + charges + " charges there was no wait line");
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
        }
    }

    // ============================================================================================ ar-startguard

    /**
     * 96-ar-920-nostart-mapwarp (killer560, 2026-10-12: "dungeon breaker nodes are not working in ar. they do not break
     * blocks"). His Mod Only Test log: an Interactive Map warp set Auto Routes' map-arrival hold (start node only), his
     * Museum route has NO start node, and every check after said "start only, no start node" - nothing in the room armed
     * again. Start Node Only is OFF here, so the map's hold is the only thing asking for a start node.
     * <p>
     * The hold is set the way the map sets it: the Go + Secret bind with the cursor off the map
     * ({@code InteractiveMapFeature.pathToCurrentRoomStartNode}, which goes through the map's goal queue and
     * {@code AutoRoutesFeature.cancelForInteractiveMap}), and then whatever pathing the map did to the room. The hold is
     * only READ by reflection, to prove it was on before he stepped on.
     * <p>
     * A: a route of one DUNGEON_BREAKER node, no start node, six stone blocks. After the press he stands on it: it must
     * arm and all six must break. B (control): a start breaker node and a non-start breaker node. After the press the
     * non-start one must NOT arm (its blocks stand); once he has been through the start node, it breaks its blocks.
     */
    private void caseNoStartMapWarp(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false);
            ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true);
        });
        // Own rows, clear of every other breaker case's regrowing blocks (z 12, 18, 22).
        int[][] rowA = {{19, 0, 25}, {20, 0, 25}, {21, 0, 25}, {19, 1, 25}, {20, 1, 25}, {21, 1, 25}};
        int[][] rowS = {{7, 0, 25}, {8, 0, 25}, {9, 0, 25}};
        int[][] rowB = {{19, 0, 5}, {20, 0, 5}, {21, 0, 5}, {19, 1, 5}, {20, 1, 5}, {21, 1, 5}};
        try {
            // ---- A: no start node, after the Go + Secret press sets the hold. (A2, the map opened and closed, set it
            // too until automation-in-mod-screens-1126: routes now run under the open map, so closing it sets nothing.)
            mapOpenClose(ctx, "A2");
            check(!arrivalGuard(ctx), "A2: opening and closing the Interactive Map still set the map-arrival hold");
            for (int pass = 1; pass <= 1; pass++) {
                String part = "A" + pass;
                placeStone(ctx, rowA);
                JsonObject a = node("DUNGEON_BREAKER", 20, 23, 0f, 0f);
                a.add("blocks", blockList(rowA));
                writeRoute(ctx, List.of(a));
                mapPressAndSettle(ctx, part);
                check(arrivalGuard(ctx), part + ": the map did not set the map-arrival hold - the case would prove nothing");
                awaitCharges(ctx, 6);
                long m = LogTap.mark();
                tpRel(ctx, 20.5, 23.5, 0f, 0f);
                boolean gone = waitFor(ctx, 80, () -> allAir(ctx, rowA));
                int standing = standingCount(ctx, rowA);
                println("nostart-mapwarp " + part + ": " + (6 - standing) + " of 6 block(s) broke, armed "
                        + logHas(m, "armed node #1 (DUNGEON_BREAKER)") + ", hold after " + arrivalGuard(ctx));
                if (!gone) {
                    for (String l : LogTap.since(m)) {
                        if (l.contains("[AutoRoutes] Arming")) {
                            println("nostart-mapwarp " + part + ":   " + l);
                        }
                    }
                }
                check(logHas(m, "armed node #1 (DUNGEON_BREAKER)"), part + ": the breaker node (no start node in the "
                        + "route) did not arm after a map arrival");
                check(gone, part + ": " + standing + " of the six blocks still stand after the breaker node armed");
                check(!arrivalGuard(ctx), part + ": the map-arrival hold outlived arming a node of a route with no start node");
                tpRel(ctx, 14.5, 15.5, 0f, 0f);
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
            }

            // ---- B (control): a start node exists, so the map arrival still means start node first. The hold is set as
            // a map warp's arrival sets it (a Go + Secret press would warp him straight onto the start node, and closing
            // the map no longer sets it). ----
            placeStone(ctx, rowS);
            placeStone(ctx, rowB);
            JsonObject s = node("DUNGEON_BREAKER", 8, 23, 0f, 0f);
            s.add("blocks", blockList(rowS));
            s.addProperty("start", true);
            JsonObject b = node("DUNGEON_BREAKER", 20, 7, 0f, 0f);
            b.add("blocks", blockList(rowB));
            writeRoute(ctx, List.of(s, b));
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("autoroutes.AutoRoutesFeature", "mapArrivalGuard", true));
            check(arrivalGuard(ctx), "B: the map-arrival hold could not be set");
            awaitCharges(ctx, 9);
            long m = LogTap.mark();
            tpRel(ctx, 20.5, 7.5, 0f, 0f);
            ctx.waitTicks(40);
            int bStanding = standingCount(ctx, rowB);
            println("nostart-mapwarp B: on the non-start node after the map: " + bStanding + " of 6 standing, armed "
                    + logHas(m, "armed node") + ", hold " + arrivalGuard(ctx));
            check(!logHas(m, "armed node"), "B: a non-start node armed after a map arrival on a route with a start node");
            check(bStanding == 6, "B: " + (6 - bStanding) + " of the non-start node's blocks broke before the start node");
            check(arrivalGuard(ctx), "B: the hold went away without him passing the start node");
            // Through the start node: it arms and breaks its three, and the hold is over.
            tpRel(ctx, 14.5, 15.5, 0f, 0f);
            ctx.waitTicks(5);
            m = LogTap.mark();
            tpRel(ctx, 8.5, 23.5, 0f, 0f);
            boolean sGone = waitFor(ctx, 80, () -> allAir(ctx, rowS));
            println("nostart-mapwarp B: start node armed " + logHas(m, "armed node #1 (DUNGEON_BREAKER, start)")
                    + ", its blocks gone " + sGone + ", hold " + arrivalGuard(ctx));
            check(logHas(m, "armed node #1 (DUNGEON_BREAKER, start)"), "B: the start node did not arm after the map press");
            check(sGone, "B: the start node's blocks did not break");
            check(!arrivalGuard(ctx), "B: the hold outlived the start node");
            awaitCharges(ctx, 6);
            tpRel(ctx, 20.5, 7.5, 0f, 0f);
            boolean bGone = waitFor(ctx, 80, () -> allAir(ctx, rowB));
            println("nostart-mapwarp B: after the start node, the non-start node's blocks gone " + bGone + " ("
                    + standingCount(ctx, rowB) + " standing)");
            check(bGone, "B: after the start node the non-start breaker node did not break its blocks");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
        }
    }

    private static void placeStone(ClientGameTestContext ctx, int[][] row) {
        Map<int[], BlockState> put = new HashMap<>();
        for (int[] p : row) {
            put.put(new int[]{p[0], F + p[1], p[2]}, Blocks.STONE.defaultBlockState());
        }
        setBlocks(ctx, put);
    }

    private static JsonArray blockList(int[][] row) {
        JsonArray arr = new JsonArray();
        for (int[] p : row) {
            arr.add(p[0] + " " + (F + p[1]) + " " + p[2]);
        }
        return arr;
    }

    private static int standingCount(ClientGameTestContext ctx, int[][] row) {
        int n = 0;
        for (int[] p : row) {
            if (!blockAir(ctx, p[0], F + p[1], p[2])) {
                n++;
            }
        }
        return n;
    }

    private static boolean allAir(ClientGameTestContext ctx, int[][] row) {
        return standingCount(ctx, row) == 0;
    }

    /** Auto Routes' map-arrival hold, READ only (it is set by the map press, never here). */
    private static boolean arrivalGuard(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                java.lang.reflect.Field f = Class.forName(FEATURE).getDeclaredField("mapArrivalGuard");
                f.setAccessible(true);
                return f.getBoolean(null);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The Interactive Map opened and closed from the arena's middle (Auto Routes' old interlock 3+4, gone since 1126). */
    private static void mapOpenClose(ClientGameTestContext ctx, String part) {
        tpRel(ctx, 14.5, 15.5, 0f, 0f);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            try {
                McCompat.setScreen(mc, (Screen) Class.forName("com.killer560.hub.livemap.InteractiveMapScreen")
                        .getConstructor(boolean.class).newInstance(true));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(10);
        String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        ctx.waitTicks(10);
        println("nostart-mapwarp " + part + ": map was open (" + screen + ") and closed");
        check(screen.contains("InteractiveMapScreen"), part + ": the Interactive Map did not open: " + screen);
    }

    /** Waits (up to 15 s) until the sim breaker holds at least {@code n} charges. */
    private static void awaitCharges(ClientGameTestContext ctx, int n) {
        check(waitFor(ctx, 300, () -> simCharges(ctx) >= n), "the sim breaker never got back to " + n + " charges ("
                + simCharges(ctx) + ")");
    }

    /**
     * From the arena's middle, clear of every node: the Go + Secret bind with the cursor off the map, as he presses it
     * ({@code InteractiveMapFeature.pathToCurrentRoomStartNode}), then waits for whatever path the map started to end.
     */
    private static void mapPressAndSettle(ClientGameTestContext ctx, String part) {
        tpRel(ctx, 14.5, 15.5, 0f, 0f);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        ctx.runOnClient(mc -> {
            try {
                java.lang.reflect.Method press = Class.forName("com.killer560.hub.livemap.InteractiveMapFeature")
                        .getDeclaredMethod("pathToCurrentRoomStartNode");
                press.setAccessible(true);
                press.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(5);
        boolean settled = waitFor(ctx, 200, () -> ctx.computeOnClient(mc ->
                !(Boolean) ModUnderTest.staticCall(CLEAR, "isBusy")
                        && !(Boolean) ModUnderTest.staticCall("com.killer560.hub.livemap.InteractiveMapFeature", "isSteering")));
        ctx.waitTicks(20);
        Vec3 at = relPos(ctx);
        println(String.format(Locale.US, "nostart-mapwarp %s: map press settled %s, he is at relative (%.2f, %.2f, %.2f)",
                part, settled, at.x, at.y, at.z));
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoRoutes]") || l.contains("[Path]") || l.contains("start node")) {
                println("nostart-mapwarp " + part + ":   " + l);
            }
        }
        check(settled, part + ": the map's path never finished");
    }

    /**
     * simbreak-1109: the sim's PlayerBlockBreakEvents.BEFORE gate compared the SERVER player with client.player, never
     * equal, so it never blocked. A vanilla break (ServerPlayerGameMode.destroyBlock, which fires that event) of a stone
     * block in the sim must return false and leave the block standing, and the sim must be active while it does.
     */
    private void caseVanillaBreak(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        Map<int[], BlockState> put = new HashMap<>();
        put.put(new int[]{10, F, 10}, Blocks.STONE.defaultBlockState());
        setBlocks(ctx, put);
        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_STATE, "isActive")), "the sim is not active");
        check(blockState(ctx, 10, F, 10).is(Blocks.STONE), "the test block was not placed");
        AtomicReference<Boolean> result = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), 10, F, 10);
            server.execute(() -> result.set(server.getPlayerList().getPlayer(uuid).gameMode.destroyBlock(pos)));
        });
        ctx.waitFor(mc -> result.get() != null, 100);
        ctx.waitTicks(5);
        boolean stands = blockState(ctx, 10, F, 10).is(Blocks.STONE);
        println("vanillabreak: destroyBlock returned " + result.get() + ", block still stone " + stands);
        check(result.get() != null && !result.get(), "the vanilla break attempt was not refused (returned " + result.get() + ")");
        check(stands, "the vanilla break removed the block in the sim");
    }

    /** Spends sim breaker charges on the server until {@code left} remain, and returns the count it read after. */
    private static int drainCharges(ClientGameTestContext ctx, int left) {
        AtomicReference<Integer> after = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                String st = "com.killer560.hub.roomsim.SimBreakerState";
                while ((Integer) ModUnderTest.staticCall(st, "charges") > left) {
                    ModUnderTest.staticCall(st, "trySpend");
                }
                after.set((Integer) ModUnderTest.staticCall(st, "charges"));
            });
        });
        ctx.waitFor(mc -> after.get() != null, 100);
        return after.get();
    }

    /**
     * killer560 (2026-10-06): "if it steps on an ar breaker node and it doesn't have enough charges then it should wait
     * to break until it does." A start breaker node of eight picked blocks, six standing and two already air (air needs no
     * charge), with an etherwarp stacked on its tile. The sim breaker is drained to 0 just before he steps on; the sim,
     * at its party rate, gives back 6 a second. While short: no dig packet, one chat line, the route still running. Once the
     * item shows 6: all six digs on ONE tick, every block broken, and the stacked etherwarp goes after it (the route
     * carries on). Second pass: drained again, a fresh strafe key while it waits stops the route with nothing sent.
     */
    private void caseBreakerWait(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
        int[][] six = {{12, 0}, {13, 0}, {14, 0}, {12, 1}, {13, 1}, {14, 1}};
        Map<int[], BlockState> put = new HashMap<>();
        JsonArray blocks = new JsonArray();
        for (int[] b : six) {
            put.put(new int[]{b[0], F + b[1], 22}, Blocks.STONE.defaultBlockState());
            blocks.add(b[0] + " " + (F + b[1]) + " 22");
        }
        blocks.add("12 " + (F + 2) + " 22");   // picked, but air: needs no charge
        blocks.add("13 " + (F + 2) + " 22");
        setBlocks(ctx, put);
        JsonObject br = node("DUNGEON_BREAKER", 13, 20, 0f, 0f);
        br.add("blocks", blocks);
        br.addProperty("start", true);
        // West along z 20: 96-ar-breaker's broken rows at z 12 and z 18 regrow 10 s later (SimBreakerState), straight
        // across a warp to the south (the first full run's etherwarp hit the z 18 row and landed 6.3 short).
        JsonObject warp = ew(13, 20, 6, 20, false);
        writeRoute(ctx, List.of(br, warp));
        Supplier<Boolean> allGone = () -> {
            for (int[] b : six) {
                if (!blockAir(ctx, b[0], F + b[1], 22)) {
                    return false;
                }
            }
            return true;
        };

        // ---- pass 1: short of charges, waits, then one burst and the route carries on ----
        tpRel(ctx, 13.5, 17.5, 0f, 0f);
        check(waitFor(ctx, 400, () -> simCharges(ctx) == 20), "the sim breaker never refilled (at " + simCharges(ctx) + ")");
        long m = LogTap.mark();
        startSampling(ctx);
        int drained = drainCharges(ctx, 0);
        // The client's lore is what the node reads, and it follows the server a tick later: step on only once the item
        // in his hand says so (the first run stepped on a tick early, read 20 and the server refused all six).
        int loreDrained = waitFor(ctx, 20, () -> loreCharges(ctx) >= 0 && loreCharges(ctx) <= 1) ? loreCharges(ctx) : -1;
        tpRel(ctx, 13.5, 20.5, 0f, 0f);
        boolean gone = waitFor(ctx, 200, allGone);
        Vec3 landed = waitLanded(ctx, 6, 20, 60);
        ctx.waitTicks(3);
        List<Sample> s = stopSampling(ctx);
        int firstDig = -1;
        int digsOnFirst = 0;
        int total = 0;
        int firstUse = -1;
        for (int i = 0; i < s.size(); i++) {
            int c = (int) s.get(i).out().stream().filter("player_action"::equals).count();
            if (c > 0 && firstDig < 0) {
                firstDig = i;
                digsOnFirst = c;
            }
            if (firstUse < 0 && s.get(i).out().contains("use_item")) {
                firstUse = i;
            }
            total += c;
        }
        int fired = logIndex(m, "Breaker: 8 block(s) queued");
        int waitLine = logIndex(m, "breaker charges (have");
        int readyLine = logIndex(m, "after waiting");
        String ready = readyLine >= 0 ? LogTap.since(m).get(readyLine) : "none";
        println("breaker wait: drained to " + drained + ", " + s.size() + " tick(s) sampled, first dig on sample "
                + firstDig + " (" + digsOnFirst + " dig(s) that tick, " + total + " in all), etherwarp use on sample "
                + firstUse + ", all six gone " + gone + ", landed " + landed);
        println("breaker wait: ready line: " + ready);
        println("breaker wait: client lore read " + loreDrained + " when he stepped on");
        check(drained == 0 && loreDrained >= 0, "could not drain the sim breaker (server " + drained + ", lore "
                + loreDrained + ")");
        check(waitLine >= 0, "no 'waiting for N breaker charges (have M)' chat line");
        check(logHas(m, "6 block(s) standing in reach"), "the wait did not count six standing blocks (two picks are air)");
        // 6 charges are three recharges of 2, three a second: 14 ticks at the soonest from empty, and sampling starts
        // before the drain. A node that sends what it has at once digs within a few ticks.
        check(firstDig >= 14, "the first dig went out on sample " + firstDig + " - it did not wait for charges");
        // Mod gridexp-1102 removed Multi Break (GrimAC MultiBreak): then the six go one a tick from the ready tick.
        boolean hasMulti = ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak())
                && !ctx.computeOnClient(mc -> ModUnderTest.multiBreakOneATick()); // the old burst kind only
        check(digsOnFirst == (hasMulti ? 6 : 1) && total == 6, digsOnFirst + " dig(s) on the burst tick, " + total
                + " in all - expected " + (hasMulti ? "all six on one tick" : "one on the first tick, six one a tick")
                + " and nothing else");
        check(gone, "not all six blocks broke after the burst");
        java.util.regex.Matcher rm = java.util.regex.Pattern.compile("Breaker: (\\d+) charge\\(s\\) after waiting").matcher(ready);
        check(rm.find() && Integer.parseInt(rm.group(1)) >= 6, "the burst went before the item showed 6 charges: " + ready);
        check(firstUse > firstDig && landed != null, "the stacked etherwarp did not follow the burst (use on sample "
                + firstUse + ", landed " + landed + ")");
        check(fired >= 0 && waitLine > fired && readyLine > waitLine, "log order: fired " + fired + ", wait line "
                + waitLine + ", ready line " + readyLine);
        check(!logHas(m, "out of charges"), "the two air picks were reported as blocks not sent for want of charges");

        // ---- pass 2: a fresh movement key while it waits stops the route, nothing sent ----
        resetRoutes(ctx);
        setBlocks(ctx, put);
        writeRoute(ctx, List.of(br));
        tpRel(ctx, 13.5, 17.5, 0f, 0f);
        ctx.waitTicks(5);
        long m2 = LogTap.mark();
        startSampling(ctx);
        drainCharges(ctx, 0);
        waitFor(ctx, 20, () -> loreCharges(ctx) >= 0 && loreCharges(ctx) <= 1);
        tpRel(ctx, 13.5, 20.5, 0f, 0f);
        ctx.waitTicks(3);
        int atKey = simCharges(ctx);
        check(atKey < 6, "pass 2: already " + atKey + " charges when the key was to go down");
        boolean waiting = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        ctx.getInput().holdKey(options -> options.keyLeft);
        ctx.waitTicks(3);
        ctx.getInput().releaseKey(options -> options.keyLeft);
        ctx.waitTicks(3);
        boolean stillRunning = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        List<Sample> s2 = stopSampling(ctx);
        int digs2 = 0;
        for (Sample x : s2) {
            digs2 += (int) x.out().stream().filter("player_action"::equals).count();
        }
        println("breaker wait, movement key: running while short " + waiting + ", after the key " + stillRunning
                + ", digs " + digs2);
        check(waiting && logHas(m2, "breaker charges (have"), "pass 2: the node was not waiting for charges");
        check(!stillRunning && logHas(m2, "you moved"), "a movement key did not end the breaker's wait");
        check(digs2 == 0, digs2 + " dig(s) went out in pass 2");
    }

    /**
     * 96-ar-mapopen (automation-in-mod-screens-1126, killer560 2026-11-26: "make sure that everything related to automation
     * keeps working in our custom menus. so things like auto routes work in our interactive map or even in our mod
     * settings"): a two-warp route, (6,6) start to (14,6) then on to (6,22), played with the Interactive Map open, then with
     * the mod's settings menu open, for the whole run; both warps must land on the server and the screen must still be up.
     * A chest's screen (a real server container) still holds the route back.
     */
    private void caseMapOpen(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), ew(14, 6, 6, 22, false)));
        setBlocks(ctx, Map.of(new int[]{4, F, 8}, Blocks.CHEST.defaultBlockState()));
        for (int pass = 0; pass < 3; pass++) {
            ModScreenOpen.Which which = pass == 0 ? ModScreenOpen.Which.MAP : ModScreenOpen.Which.MENU;
            boolean chest = pass == 2;
            tpRel(ctx, 4.5, 6.5, 0f, 0f);
            ctx.waitTicks(10);
            if (chest) {
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                rightClick(ctx, 4, F, 8, Direction.UP);
            } else {
                ctx.runOnClient(mc -> ModScreenOpen.open(mc, which));
            }
            ctx.waitTicks(5);
            String screen = ctx.computeOnClient(ModScreenOpen::shown);
            check(!"none".equals(screen), "pass " + pass + ": no screen opened");
            startSampling(ctx);
            tpRel(ctx, 6.5, 6.5, -90f, 0f);
            Vec3 landed = waitLanded(ctx, chest ? 14 : 6, chest ? 6 : 22, chest ? 60 : 120);
            List<Sample> s = stopSampling(ctx);
            String still = ctx.computeOnClient(ModScreenOpen::shown);
            String label = chest ? "chest screen" : which.name();
            println("mod screen " + label + ": " + useTicks(s).size() + " warp(s), landed " + (landed != null)
                    + ", screen " + still);
            if (!chest) {
                check(landed != null && useTicks(s).size() == 2, label + ": the two-warp route did not run under the "
                        + "screen (" + useTicks(s).size() + " warp(s), landed " + (landed != null) + ")");
                check(ctx.computeOnClient(mc -> ModScreenOpen.stillOpen(mc, which)), label + ": the screen closed: " + still);
            } else {
                check(landed == null && useTicks(s).isEmpty(), "a chest screen did not hold the route back");
            }
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                McCompat.setScreen(mc, null);
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
        }
    }

    /**
     * killer560, 2026-10-07: "for auto routes if i have interactive map open it doesnt seem to adjust my angle". Run While
     * Map Open ON (his setting), the Interactive Map's screen open exactly as his open key opens it
     * ({@code new InteractiveMapScreen(true)}) for the whole run, and a route of two etherwarps: (6,6) start to (14,6),
     * then (14,6) to (6,22) - each one a turn from where he looks.
     * <p>
     * Flows: "tp" stands him on the start node facing away (looking up), "go" is his Go + Secret press on the open map
     * ({@code InteractiveMapFeature.onMapSecretPress}, the map's own warp to the start node) from across the arena.
     * Legit mode with no screen is the control. Judged on the server's answer (he stands on (6,22): both warps landed,
     * which a warp sent along his own look cannot do) and, in legit mode, on the CAMERA - the view yaw he sees,
     * {@code getViewYRot} - ending on the last warp's direction, which is what "adjust my angle" means to him.
     */
    private void caseMapOpenAim(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), ew(14, 6, 6, 22, false)));
        float lastRel = relYawTo(14, 6, 6, 22);
        float awayRel = relYawTo(6, 6, 14, 6) + 180f;
        // {legit, map, go}
        boolean[][] passes = {
                {true, false, false}, {true, true, false}, {false, false, false}, {false, true, false},
                {true, false, true}, {true, true, true}, {false, false, true}, {false, true, true}};
        List<String> failures = new ArrayList<>();
        try {
                        for (boolean[] p : passes) {
                boolean legit = p[0];
                boolean map = p[1];
                boolean go = p[2];
                String label = (go ? "Go + Secret" : "on the node") + ", " + (legit ? "legit" : "obvious")
                        + (map ? ", map open" : ", no screen (control)");
                if (legit && !legitSelectable()) {
                    println("map-open aim, " + label + ": not run - " + LEGIT_ONLY_TESTING);
                    continue;
                }
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", legit));
                // Off any node first: from (20,14) looking up and away, the Go + Secret press has a warp to make.
                tpRel(ctx, go ? 20.5 : 4.5, go ? 14.5 : 6.5, awayRel, -20f);
                ctx.waitTicks(10);
                if (map) {
                    ctx.runOnClient(mc -> {
                        try {
                            McCompat.setScreen(mc, (Screen) Class.forName("com.killer560.hub.livemap.InteractiveMapScreen")
                                    .getConstructor(boolean.class).newInstance(true));
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                    });
                    ctx.waitTicks(5);
                    String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
                    check(screen.contains("InteractiveMapScreen"), label + ": the map screen did not open: " + screen);
                }
                long m = LogTap.mark();
                float view0 = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
                if (go) {
                    ctx.runOnClient(mc -> {
                        try {
                            java.lang.reflect.Method press = Class.forName("com.killer560.hub.livemap.InteractiveMapFeature")
                                    .getDeclaredMethod("onMapSecretPress", int.class);
                            press.setAccessible(true);
                            press.invoke(null, -1);
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                    });
                } else {
                    tpRel(ctx, 6.5, 6.5, awayRel, -20f);
                }
                // Every tick: where he stands and the camera he sees, so a turn that happened and was undone shows.
                Vec3 landed = null;
                float maxSwing = 0f;
                for (int i = 0; i < 300 && landed == null; i++) {
                    float v = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
                    maxSwing = Math.max(maxSwing, Math.abs(net.minecraft.util.Mth.wrapDegrees(v - view0)));
                    Vec3 at = relPos(ctx);
                    if (Math.abs(at.x - 6.5) < 1.6 && Math.abs(at.z - 22.5) < 1.6 && Math.abs(at.y - F) < 0.2) {
                        landed = at;
                    } else {
                        ctx.waitTicks(1);
                    }
                }
                ctx.waitTicks(10);
                float view1 = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
                float body1 = ctx.computeOnClient(mc -> mc.player.getYRot());
                float lastYaw = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(),
                            float.class}, new Object[]{frame, lastRel});
                });
                float viewOff = Math.abs(net.minecraft.util.Mth.wrapDegrees(view1 - lastYaw));
                String still = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
                boolean started = logHas(m, "Started \"");
                int acted = 0;
                for (String l : LogTap.since(m)) {
                    if (l.contains("ETHERWARP acted")) {
                        acted++;
                    }
                }
                println("map-open aim, " + label + ": started " + started + ", " + acted + " etherwarp(s) acted, landed on"
                        + " (6,22) " + (landed != null) + ", view yaw " + view0 + " -> " + view1 + " (body " + body1
                        + "), " + viewOff + " off the last warp's direction, camera swung up to " + maxSwing + ", screen " + still);
                if (landed == null) {
                    failures.add(label + ": the route did not land him within a block of (6,22) - he is at " + relPos(ctx) + ", "
                            + acted + " etherwarp(s) acted");
                }
                if (legit && viewOff > 10f) {
                    failures.add(label + ": the camera did not turn - view yaw " + view1 + " is " + viewOff
                            + " degrees off the last warp's direction");
                }
                if (map && !still.contains("InteractiveMapScreen")) {
                    failures.add(label + ": the map screen closed during the run: " + still);
                }
                ctx.runOnClient(mc -> {
                    McCompat.setScreen(mc, null);
                    ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                });
                ctx.waitTicks(10);
            }
        } finally {
            ctx.runOnClient(mc -> {
                // (Run While Map Open is gone: routes always run under the mod's screens)
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", false);
            });
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }
    /** Two etherwarps aimed at each other bounce until /ar stop, sneak held throughout; then the missing-block wait. */
    private void casePingPong(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        writeRoute(ctx, List.of(ew(6, 14, 14, 14, true), ew(14, 14, 6, 14, false)));
        tpRel(ctx, 4.5, 14.5, 0f, 0f);
        ctx.waitTicks(10);
        startSampling(ctx);
        tpRel(ctx, 6.5, 14.5, -90f, 0f);
        ctx.waitTicks(80);
        cmd(ctx, "/ar stop");
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        List<Sample> uses = useTicks(s);
        println("ping-pong: " + uses.size() + " warp(s) in 80 ticks");
        check(uses.size() >= 6, "only " + uses.size() + " warps in 80 ticks of ping-pong");
        for (Sample x : s) {
            if (!uses.isEmpty() && x.tick() >= uses.get(0).tick() && x.tick() <= uses.get(uses.size() - 1).tick()) {
                check(x.shift(), "shift released on tick " + x.tick() + " between two etherwarps");
            }
        }
        check(!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")),
                "/ar stop did not stop the ping-pong");
        int warpsAfter = useTicks(s.subList(Math.max(0, s.size() - 5), s.size())).size();
        check(warpsAfter == 0, "a warp went out after /ar stop");

        // ---- the landing block is gone: no warp until it is back ----
        resetRoutes(ctx);
        writeRoute(ctx, List.of(ew(6, 14, 14, 14, true)));
        tpRel(ctx, 4.5, 14.5, 0f, 0f);
        ctx.waitTicks(10);
        setBlocks(ctx, Map.of(new int[]{14, F - 1, 14}, Blocks.AIR.defaultBlockState()));
        long mark = LogTap.mark();
        startSampling(ctx);
        tpRel(ctx, 6.5, 14.5, -90f, 0f);
        ctx.waitTicks(60);
        List<Sample> waiting = stopSampling(ctx);
        check(useTicks(waiting).isEmpty(), "an etherwarp went out at a missing block");
        check(logHas(mark, "is not there") && logHas(mark, "Waiting for the block"), "no wait message for the missing block");
        check(waiting.size() > 10 && waiting.get(waiting.size() - 1).shift(), "sneak was not held while waiting");
        startSampling(ctx);
        setBlocks(ctx, Map.of(new int[]{14, F - 1, 14}, Blocks.STONE.defaultBlockState()));
        Vec3 l = waitLanded(ctx, 14, 14, 60);
        check(l != null, "the warp did not happen once the block was back (at " + relPos(ctx) + ")");
        check(useTicks(stopSampling(ctx)).size() == 1, "not exactly one warp once the block came back");
    }

    /**
     * A long unconditional etherwarp chain (killer560, 2026-10-06: "in theory I should be able to teleport 20 times a
     * second if there is no waiting"): twelve etherwarps round the arena, each landing in the next node, the last on no
     * node. Measures ticks per warp, and that every use went out only after the previous landing's teleport accept (the
     * server had moved him before the next warp aimed). One warp per tick is the target at the sim's zero ping.
     */
    private void caseChain(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        // archain-1115: 96-ar-play opens a chest holding the Aspect of the Void and leaves RightClick's unpaired block click
        // set, so every chain warp then waits a tick for the server to hear its look; and the sim's server keeps that chest
        // click's verdict for 100 ticks, dropping the first warp at the first turn (a second use, 13 for 12 nodes). The
        // chain measures a fresh state on both sides.
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "reset");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities", "forgetStoredClicks");
        });
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        List<String> results = new ArrayList<>();
        try {
            // Etherwarps Per Second (killer560, 2026-10-06): a pace of 20/rate ticks between warps, never ahead of the
            // landing. 20 is the sim's round trip (two ticks: its server answers a tick later than the dedicated one).
            // 3/s is the fractional pace: 6.67 ticks on average, the fraction carried (7, 7, 6).
            for (int rate : new int[]{20, 10, 4, 3}) {
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                        new Class<?>[]{int.class}, new Object[]{rate}));
                stopRoute(ctx);
                tpRel(ctx, 4.5, 6.5, 0f, 0f);
                ctx.waitTicks(10);
                long mark = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 6.5, 6.5, -90f, 0f);
                Vec3 landed = waitLanded(ctx, end[0], end[1], 400);
                ctx.waitTicks(10);
                stopSampling(ctx);
                ArChainMeasure.Chain chain = ArChainMeasure.chain(0);
                println("chain at " + rate + "/s: " + chain.describe());
                results.add(String.format(Locale.ROOT, "%d/s: %.2f", rate, chain.ticksPerWarp()));
                int acted = 0;
                for (String l : LogTap.since(mark)) {
                    acted += l.contains("ETHERWARP acted") ? 1 : 0;
                }
                check(landed != null, rate + "/s: the chain did not reach its end at " + end[0] + "," + end[1] + " (at "
                        + relPos(ctx) + ")");
                check(acted == pts.length && chain.warps() == pts.length, rate + "/s: expected " + pts.length
                        + " etherwarps, the log says " + acted + " acted and the trace has " + chain.warps() + " use(s)");
                // Since routes-chain-always-1127pm a warp never waits for the landing before it: the rate alone paces.
                double want = 20.0 / rate;
                check(Math.abs(chain.ticksPerWarp() - want) <= 0.3, String.format(Locale.ROOT, "%d/s: %.2f ticks per "
                        + "warp (gaps %s), expected %.2f", rate, chain.ticksPerWarp(), chain.gaps(), want));
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                    new Class<?>[]{int.class}, new Object[]{20}));
            println("chain ticks per warp: " + results);
        }
    }

    /**
     * The same chain at 2 warps a second (10 ticks apart) while Inventory Walk holds a container close for two ticks each time
     * a warp comes due: the warp goes as soon as the hold is over. A held tick that uses up the paced slot costs a whole one.
     */
    private void caseHeldPace(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        Object heldWas = ctx.computeOnClient(mc -> dev.testkit.gametest.mod.Mod.field("pathfinding.MoveHooks", "invWalkHeld"));
        int[] holds = {0};
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "reset");
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities", "forgetStoredClicks");
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond", new Class<?>[]{int.class}, new Object[]{2});
            });
            stopRoute(ctx);
            tpRel(ctx, 4.5, 6.5, 0f, 0f);
            ctx.waitTicks(10);
            startSampling(ctx);
            int[] seen = {0};      // the warps already out when last asked (a driven route asks every tick)
            double[] due = {0};    // the tick the next one comes due, read once after each: a held tick must not move it
            long[] from = {-1};    // the tick its hold began, -1 before that
            java.util.function.IntSupplier hold = () -> {
                int out = PacketTrace.sent("use_item");
                long now = (Long) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "execTicks");
                if (out > seen[0]) {
                    seen[0] = out;
                    due[0] = (Double) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "nextWarpAt");
                    from[0] = -1;
                }
                if (out == 0 || now < due[0]) {
                    return 0;
                }
                if (from[0] < 0) {
                    from[0] = now;
                    holds[0]++;
                }
                return now < from[0] + 2 ? 1 : 0;
            };
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("pathfinding.MoveHooks", "invWalkHeld", hold));
            tpRel(ctx, 6.5, 6.5, -90f, 0f);
            Vec3 landed = waitLanded(ctx, end[0], end[1], 600);
            ctx.waitTicks(5);
            stopSampling(ctx);
            ArChainMeasure.Chain chain = ArChainMeasure.chain(0);
            println("chain at 2/s with " + holds[0] + " held closes: " + chain.describe());
            check(landed != null, "the chain did not reach its end at " + end[0] + "," + end[1] + " (at " + relPos(ctx) + ")");
            check(chain.warps() == pts.length, "expected " + pts.length + " etherwarps, the trace has " + chain.warps());
            check(holds[0] >= pts.length - 1, "only " + holds[0] + " warps met a held close");
            check(chain.gaps().stream().allMatch(g -> g >= 12 && g <= 15), "gaps " + chain.gaps()
                    + ": wanted the 10 ticks of the pace, the 2 held ones and the sneak heard again (12 to 15)");
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.gametest.mod.Mod.setField("pathfinding.MoveHooks", "invWalkHeld", heldWas);
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond", new Class<?>[]{int.class}, new Object[]{20});
            });
        }
    }

    /**
     * Stacked nodes of the same type keep the order they were added (killer560, 2026-10-06: "if i make a boom a crypt
     * then a boom, it should do the first boom then the second then the crypt"): #1 boom, #2 crypt, #3 boom on one tile
     * fire #1, #3, #2 - with the start flag on #1, and on #3 (which used to put #3 first).
     */
    private void caseStackOrder(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                new Class<?>[]{int.class}, new Object[]{10}));
        try {
            for (int startOn : new int[]{1, 3}) {
                // Each pass rebuilds both walls, so it is a new run: forget the last one. Since mod 1c6f4a28 (2026-10-20,
                // his Slime stack) a boom that blew its wall this run is not sent again ("nothing left to blow"), so the
                // second pass found both booms remembered from the first and broke nothing.
                forgetRunMemory(ctx);
                crackedWall(ctx, 11, 14);
                crackedWall(ctx, 17, 14);
                JsonObject b1 = node("BOOM", 14, 14, 90f, 0f);
                JsonObject cr = cryptNode(14, 14, 0f, 0f, false, 0);
                JsonObject b3 = node("BOOM", 14, 14, -90f, 0f);
                (startOn == 1 ? b1 : b3).addProperty("start", true);
                writeRoute(ctx, List.of(b1, cr, b3));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, 14.5, 10.5, 0f, 0f);
                ctx.waitTicks(10);
                long m = LogTap.mark();
                tpRel(ctx, 14.5, 14.5, 0f, 0f);
                boolean done = waitFor(ctx, 160, () -> logHas(m, "complete") || logHas(m, "Stopped"));
                int i1 = logIndex(m, "Node #1 BOOM acted");
                int i3 = logIndex(m, "Node #3 BOOM acted");
                int i2 = logIndex(m, "Node #2 CRYPT acted");
                String order = "";
                for (String l : LogTap.since(m)) {
                    if (l.contains("firing in order")) {
                        order = l.substring(l.indexOf("firing in order"));
                    }
                }
                println("stack order, start on #" + startOn + ": " + order + " (acted at log lines #1 boom " + i1
                        + ", #3 boom " + i3 + ", #2 crypt " + i2 + ")");
                check(done && logHas(m, "complete"), "start on #" + startOn + ": the stack did not complete");
                check(i1 >= 0 && i3 > i1 && i2 > i3, "start on #" + startOn + ": fired #1 boom@" + i1 + ", #3 boom@" + i3
                        + ", #2 crypt@" + i2 + " - expected #1, #3, #2");
                check(blockAir(ctx, 12, F + 1, 14) && blockAir(ctx, 17, F + 1, 14), "start on #" + startOn
                        + ": a boom broke nothing");
                stopRoute(ctx);
                tpRel(ctx, 14.5, 10.5, 0f, 0f);
                ctx.waitTicks(5);
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
        }
    }

    /**
     * arstack-1115 (route finder, Altar room: #14 was taken as stacked with #12): a route that comes back to a tile it
     * used earlier fires its nodes in path order, the later node is a NEW stack. A(X->Y) B(Y->X) C(X->Z) D(Z->W): all
     * four warps act in order #1..#4 and he ends on W (the old rule stacked C with A and fired C before A). Control: a
     * boom and a warp that are consecutive on one tile still fire together as one stack, boom first.
     */
    private void caseStackReturn(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        writeRoute(ctx, List.of(ew(6, 6, 12, 6, true), ew(12, 6, 6, 6, false), ew(6, 6, 12, 12, false),
                ew(12, 12, 18, 6, false)));
        tpRel(ctx, 4.5, 6.5, 0f, 0f);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        tpRel(ctx, 6.5, 6.5, -90f, 0f);
        Vec3 landed = waitLanded(ctx, 18, 6, 400);
        ctx.waitTicks(5);
        int acted = 0;
        for (String l : LogTap.since(m)) {
            acted += l.contains("ETHERWARP acted") ? 1 : 0;
        }
        int[] at = new int[5];
        for (int k = 1; k <= 4; k++) {
            at[k] = logIndex(m, "Node #" + k + " ETHERWARP acted");
        }
        println("stack return: acted " + acted + ", log lines #1 " + at[1] + " #2 " + at[2] + " #3 " + at[3] + " #4 " + at[4]
                + ", at " + relPos(ctx));
        check(acted == 4, "expected 4 etherwarps acted, the log says " + acted);
        check(at[1] >= 0 && at[2] > at[1] && at[3] > at[2] && at[4] > at[3], "nodes did not fire in path order: #1@" + at[1]
                + " #2@" + at[2] + " #3@" + at[3] + " #4@" + at[4]);
        check(landed != null, "the route did not end on its last landing (at " + relPos(ctx) + ")");
        stopRoute(ctx);

        // control: consecutive same-tile nodes are still one stack
        forgetRunMemory(ctx);
        crackedWall(ctx, 11, 14);
        JsonObject boom = node("BOOM", 14, 14, 90f, 0f);
        boom.addProperty("start", true);
        writeRoute(ctx, List.of(boom, ew(14, 14, 20, 14, false)));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        tpRel(ctx, 14.5, 10.5, 0f, 0f);
        ctx.waitTicks(10);
        long m2 = LogTap.mark();
        tpRel(ctx, 14.5, 14.5, 0f, 0f);
        Vec3 landed2 = waitLanded(ctx, 20, 14, 300);
        int b = logIndex(m2, "Node #1 BOOM acted");
        int e = logIndex(m2, "Node #2 ETHERWARP acted");
        println("stack control: boom@" + b + " warp@" + e + " at " + relPos(ctx));
        check(b >= 0 && e > b, "stack control: boom@" + b + " warp@" + e + " - expected the boom, then the warp");
        check(blockAir(ctx, 12, F + 1, 14), "stack control: the boom broke nothing");
        check(landed2 != null, "stack control: the warp did not land (at " + relPos(ctx) + ")");
        stopRoute(ctx);
        tpRel(ctx, 14.5, 10.5, 0f, 0f);
        ctx.waitTicks(5);
    }

    /**
     * autoroutes-node-number-skip-1126 (killer560 11-26: "if i make a node nubmer 7 but the node that goes onto it is 4
     * then it just wont fire number 7"; his Raccoon and Supertall routes). A node on the tile he is left standing on fires
     * whatever its number: "later" - #2 (a rotate, nothing that moves him) is the next in order where #1 lands, #3 and
     * #4 are elsewhere, #5 on the same tile must warp him on; "skipped" - #1 lands on #3 out of order, #3 lands on #4,
     * and #2, on #4's tile and never reached in order, must fire there; "control" - the same tile's nodes consecutive
     * (5 and 6 absent) fire as one stack, as before. Each asserts the earlier node acted first, the late one acted and
     * the server put him on its landing, and that no idle wait came between. On a legit jar nothing starts at all.
     */
    private void caseNodeNumberJump(ClientGameTestContext ctx, String variant) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        List<JsonObject> nodes;
        int first;
        int late;
        int[] goal;
        switch (variant) {
            case "later" -> {
                nodes = List.of(ew(6, 6, 12, 6, true), node("ROTATE", 12, 6, 0f, 0f), ew(18, 6, 18, 12, false),
                        ew(18, 12, 6, 12, false), ew(12, 6, 12, 12, false));
                first = 2;
                late = 5;
                goal = new int[]{12, 12};
            }
            case "lateend" -> { // arstackbat-1203: #4 appended last on #2's tile, whose stack moves him off it (his Pipes #23 BAT)
                nodes = List.of(ew(6, 6, 12, 6, true), ew(12, 6, 12, 12, false), ew(12, 12, 18, 12, false),
                        node("ROTATE", 12, 6, 0f, 0f));
                first = 2;
                late = 4;
                goal = new int[]{18, 12};
            }
            case "skipped" -> {
                nodes = List.of(ew(6, 6, 18, 6, true), ew(12, 12, 6, 12, false), ew(18, 6, 12, 12, false),
                        node("ROTATE", 12, 12, 0f, 0f));
                first = 3;
                late = 2;
                goal = new int[]{6, 12};
            }
            default -> {
                nodes = List.of(ew(6, 6, 12, 6, true), node("ROTATE", 12, 6, 0f, 0f), ew(12, 6, 12, 12, false));
                first = 2;
                late = 3;
                goal = new int[]{12, 12};
            }
        }
        writeRoute(ctx, nodes);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        tpRel(ctx, 4.5, 6.5, 0f, 0f);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        tpRel(ctx, 6.5, 6.5, -90f, 0f);
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            ctx.waitTicks(60);
            boolean ran = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            println("node number jump " + variant + " (legit): running " + ran + ", acted " + logHas(m, "ETHERWARP acted"));
            check(!ran && !logHas(m, "ETHERWARP acted"), "legit: Auto Routes ran a route");
            return;
        }
        Vec3 landed = waitLanded(ctx, goal[0], goal[1], 200);
        ctx.waitTicks(3);
        int a = logIndex(m, "Node #1 ETHERWARP acted");
        int b = logIndex(m, "Node #" + first + " ");
        int c = logIndex(m, "Node #" + late + (variant.equals("lateend") ? " ROTATE" : " ETHERWARP") + " acted");
        println("node number jump " + variant + ": #1@" + a + " #" + first + "@" + b + " #" + late + "@" + c + " at " + relPos(ctx)
                + " | " + LogTap.since(m).stream().filter(l -> l.contains("Stack of") || l.contains("trace idle")
                || l.contains("Landed in")).limit(8).toList());
        check(a >= 0 && b > a, "premise: #1 did not warp him onto #" + first + " first (#1@" + a + " #" + first + "@" + b + ")");
        check(variant.equals("lateend") ? c >= 0 && logHas(m, "Stack of 2 on node #2's tile") : c > b, "node #" + late + " on the tile he stood on never fired (#" + first + "@" + b + " #" + late + "@" + c + ")");
        check(landed != null, "node #" + late + "'s warp did not put him on " + goal[0] + ", " + goal[1] + " (at " + relPos(ctx) + ")");
        check(!logHas(m, "trace idle"), "the route sat idle before node #" + late);
        if (!variant.equals("control")) {
            int on = variant.equals("later") || variant.equals("lateend") ? 2 : 4;
            check(logHas(m, "Stack of 2 on node #" + on + "'s tile"), "node #" + late + " did not fire in #" + on + "'s stack");
        }
        stopRoute(ctx);
    }

    // ============================================================================================ breaker charges

    private static int simCharges(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState",
                "charges"));
    }

    private static int simSecrets(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound"));
    }

    /** The "Charges: N/M" line of the breaker in hotbar slot 2 as the CLIENT has it (what the mod reads), or -1. */
    private static int loreCharges(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            var lore = mc.player.getInventory().getItem(2).get(net.minecraft.core.component.DataComponents.LORE);
            if (lore == null) {
                return -1;
            }
            for (var line : lore.lines()) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Charges: (\\d+)/(\\d+)").matcher(line.getString());
                if (m.find()) {
                    return Integer.parseInt(m.group(1));
                }
            }
            return -1;
        });
    }

    /**
     * killer560 (2026-10-06): "on gaining any secret you gain 2 breaker charges back", then "the regaining charges should
     * be an optional slider or setting" - the Wither Essence Shop perk Echoes of the Lost, a Sim Settings level 0-5.
     * In the sim: at the cap a secret changes nothing; after eight real breaker digs a chest secret gives exactly the
     * configured number back (default 5), the server says so and the item's lore on the client follows; at setting 0 a
     * secret gives nothing; at setting 3, exactly 3; and the total never passes 20.
     */
    private void caseCharges(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        BlockState chest = Blocks.CHEST.defaultBlockState();
        setBlocks(ctx, Map.of(new int[]{6, F, 12}, chest, new int[]{6, F, 15}, chest, new int[]{4, F, 12}, chest,
                new int[]{4, F, 15}, chest));
        tpRel(ctx, 4.5, 8.5, 90f, 0f);
        // The per-secret restore is the Dungeon Sim setting "Echoes of the Lost" (Wither Essence Shop, levels 1-5 = 1-5
        // charges, 0 = off); the test config is fresh, so what it reads here is the shipped default - the maxed perk.
        int original = secretSetting(ctx);
        check(original == 5, "the default Echoes of the Lost level is " + original + ", expected 5 (the wiki's maximum)");
        try {
            caseChargesBody(ctx);
        } finally {
            setSecretSetting(ctx, original);
        }
    }

    private static int secretSetting(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "secretCharges"));
    }

    private static void setSecretSetting(ClientGameTestContext ctx, int level) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "setSecretCharges", new Class<?>[]{int.class},
                new Object[]{level}));
    }

    /** The real direction pointing from relative x=3 to x=2 (the arena frame may be rotated). */
    private static Direction outward(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            BlockPos a = real(frame, 3, F, 8);
            BlockPos b = real(frame, 2, F, 8);
            return Direction.getApproximateNearest(b.getX() - a.getX(), 0, b.getZ() - a.getZ());
        });
    }

    /**
     * simbreakrules-1112 (killer560 11-12): the sim's Dungeon Breaker cannot break smooth granite, a piston, a block
     * with a torch or a button on it, or a block with fire on it, or a dispenser; a plain block breaks, and only that one spends a
     * charge. Real START_DESTROY_BLOCK digs, answered by the sim server.
     */
    private void caseBreakRules(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        BlockState stone = Blocks.STONE.defaultBlockState();
        Map<int[], BlockState> set = new LinkedHashMap<>();
        for (int z = 5; z <= 11; z++) {
            set.put(new int[]{3, F, z}, stone);
            set.put(new int[]{3, F + 1, z}, Blocks.AIR.defaultBlockState());
        }
        set.put(new int[]{3, F, 5}, Blocks.POLISHED_GRANITE.defaultBlockState());
        set.put(new int[]{3, F, 6}, Blocks.PISTON.defaultBlockState());
        set.put(new int[]{3, F + 1, 7}, Blocks.TORCH.defaultBlockState());
        set.put(new int[]{2, F, 8}, Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.WALL)
                .setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, outward(ctx)));
        set.put(new int[]{3, F, 9}, Blocks.NETHERRACK.defaultBlockState());
        set.put(new int[]{3, F + 1, 9}, Blocks.FIRE.defaultBlockState());
        set.put(new int[]{3, F, 11}, Blocks.DISPENSER.defaultBlockState());
        setBlocks(ctx, set);
        tpRel(ctx, 4.5, 8.5, 90f, 0f);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(3);
        check(waitFor(ctx, 400, () -> simCharges(ctx) == 20), "the sim breaker never filled to 20");
        // granite, piston, torch block, button block, fire block, dispenser, then the plain block
        int[] zs = {5, 6, 7, 8, 9, 11, 10};
        for (int z : zs) {
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), 3, F, z);
                mc.gameMode.startDestroyBlock(pos, Direction.EAST);
                mc.gameMode.stopDestroyBlock();
            });
            ctx.waitTicks(4);
        }
        ctx.waitTicks(4);
        String[] what = {"smooth granite", "piston", "torch block", "button block", "fire block", "dispenser"};
        int stayed = 0;
        for (int i = 0; i < 6; i++) {
            boolean gone = blockAir(ctx, 3, F, zs[i]);
            if (!gone) {
                stayed++;
            }
            check(!gone, what[i] + " was broken by the sim breaker");
        }
        boolean plain = blockAir(ctx, 3, F, 10);
        int c = simCharges(ctx);
        println("breakrules: " + stayed + " of 6 refused, plain block broken=" + plain + ", charges 20 -> " + c);
        check(stayed == 6, "only " + stayed + " of 6 protected blocks stayed");
        check(plain, "the plain block did not break, so the breaker never acted");
        check(c >= 17, "refused breaks must spend nothing (only the plain one costs a charge), charges are " + c);
    }

    /** simfire-1201: fire at Y refuses the blocks at Y-1 and Y-2 only; its sides, the block above and Y-3 break. */
    private void caseFireColumn(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        BlockState stone = Blocks.STONE.defaultBlockState();
        Map<int[], BlockState> set = new LinkedHashMap<>();
        int[][] stones = {{3, F + 2, 9}, {3, F + 1, 9}, {3, F, 9}, {3, F + 3, 8}, {3, F + 3, 10}, {3, F + 4, 9}};
        for (int[] b : stones) {
            set.put(b, stone);
        }
        set.put(new int[]{3, F + 3, 9}, Blocks.FIRE.defaultBlockState());
        setBlocks(ctx, set);
        tpRel(ctx, 4.5, 8.5, 90f, 0f);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(3);
        check(waitFor(ctx, 400, () -> simCharges(ctx) == 20), "the sim breaker never filled to 20");
        for (int[] b : stones) {
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), b[0], b[1], b[2]);
                mc.gameMode.startDestroyBlock(pos, Direction.EAST);
                mc.gameMode.stopDestroyBlock();
            });
            ctx.waitTicks(4);
        }
        ctx.waitTicks(4);
        check(!blockAir(ctx, 3, F + 2, 9), "the block right under the fire was broken");
        check(!blockAir(ctx, 3, F + 1, 9), "the second block under the fire was broken");
        check(blockAir(ctx, 3, F, 9), "the third block under the fire stayed (the breaker never acted?)");
        check(blockAir(ctx, 3, F + 3, 8) && blockAir(ctx, 3, F + 3, 10), "a block beside the fire stayed");
        check(blockAir(ctx, 3, F + 4, 9), "the block above the fire stayed");
    }

    /** simfire2-1201: punching the fire with the breaker leaves it standing, so the two blocks under it still refuse; the third breaks. */
    private void caseFirePunch(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        BlockState stone = Blocks.STONE.defaultBlockState();
        Map<int[], BlockState> set = new LinkedHashMap<>();
        int[][] punches = {{3, F + 3, 9}, {3, F + 2, 9}, {3, F + 1, 9}, {3, F, 9}};
        for (int i = 1; i < punches.length; i++) {
            set.put(punches[i], stone);
        }
        set.put(punches[0], Blocks.FIRE.defaultBlockState());
        setBlocks(ctx, set);
        tpRel(ctx, 4.5, 8.5, 90f, 0f);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(3);
        check(waitFor(ctx, 400, () -> simCharges(ctx) == 20), "the sim breaker never filled to 20");
        for (int[] b : punches) {
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), b[0], b[1], b[2]);
                mc.gameMode.startDestroyBlock(pos, Direction.EAST);
                mc.gameMode.stopDestroyBlock();
            });
            ctx.waitTicks(4);
        }
        ctx.waitTicks(4);
        check(blockState(ctx, 3, F + 3, 9).is(Blocks.FIRE), "the punched fire was put out");
        check(!blockAir(ctx, 3, F + 2, 9), "the block right under the punched fire was broken");
        check(!blockAir(ctx, 3, F + 1, 9), "the second block under the punched fire was broken");
        check(blockAir(ctx, 3, F, 9), "the third block under the fire stayed (the breaker never acted?)");
    }

    private void caseChargesBody(ClientGameTestContext ctx) {
        boolean full = waitFor(ctx, 400, () -> simCharges(ctx) == 20);
        check(full, "the sim breaker never refilled to 20 (at " + simCharges(ctx) + ")");

        // ---- at the cap: the secret counts, the charges stay 20 ----
        int s0 = simSecrets(ctx);
        long mCap = LogTap.mark();
        rightClick(ctx, 6, F, 12, Direction.UP);
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(3);
        int cCap = simCharges(ctx);
        int s1 = simSecrets(ctx);
        println("charges at the cap: secrets " + s0 + " -> " + s1 + ", charges " + cCap);
        check(s1 == s0 + 1, "the first chest was not counted as a secret (" + s0 + " -> " + s1 + ")");
        check(cCap == 20, "a secret at the cap left " + cCap + " charges");
        check(!logHas(mCap, "secret found, charges"), "a secret at the cap reported a charge change");

        // ---- spend eight with real digs ----
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(3);
        int[][] wall = new int[8][];
        for (int i = 0; i < 8; i++) {
            wall[i] = new int[]{3, F + (i / 4), 5 + (i % 4)};
        }
        startSampling(ctx);
        for (int[] b : wall) {
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), b[0], b[1], b[2]);
                mc.gameMode.startDestroyBlock(pos, Direction.EAST);
                mc.gameMode.stopDestroyBlock();
            });
            ctx.waitTicks(1);
        }
        ctx.waitTicks(2);
        List<Sample> digs = stopSampling(ctx);
        int digPackets = 0;
        for (Sample x : digs) {
            digPackets += (int) x.out().stream().filter("player_action"::equals).count();
        }
        int broken = 0;
        for (int[] b : wall) {
            if (blockAir(ctx, b[0], b[1], b[2])) {
                broken++;
            }
        }
        int c1 = simCharges(ctx);
        println("spent: " + digPackets + " dig packet(s), " + broken + " of 8 wall blocks broken, charges 20 -> " + c1);
        check(broken == 8, "only " + broken + " of the 8 blocks broke");
        check(c1 <= 14, "eight breaks left " + c1 + " charges - the breaker did not spend");

        // ---- a secret at the default level (5): +5 ----
        // Within reach of the last three chests: the sim counts a chest when the SERVER accepts the click (since
        // sim-world, 2026-10-11), and (6,15) / (4,15) are 7 blocks from (4.5, 8.5) - a click Hypixel refuses too.
        tpRel(ctx, 5.5, 13.5, 90f, 0f);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        ctx.waitTicks(1);
        int cBefore = simCharges(ctx);
        long m = LogTap.mark();
        rightClick(ctx, 6, F, 15, Direction.UP);
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(2);
        int c2 = simCharges(ctx);
        int[] ft = restoreFromLog(m);
        int from = ft[0];
        int to = ft[1];
        int target = c2;
        waitFor(ctx, 40, () -> loreCharges(ctx) >= target);
        int lore = loreCharges(ctx);
        println("secret at the default: server " + from + " -> " + to + ", charges read " + cBefore + " -> " + c2
                + ", client lore " + lore + ", secrets " + simSecrets(ctx));
        check(from >= 0, "no charge restore on the second chest");
        check(to == from + 5, "a secret at the default level restored " + (to - from) + " charges, not 5");
        check(c2 >= cBefore + 5, "charges went " + cBefore + " -> " + c2 + " over a secret");
        check(lore >= c2, "the client's breaker lore says " + lore + " after the server had " + c2);

        // ---- setting 0 (perk off): the secret counts, no charge comes back ----
        setSecretSetting(ctx, 0);
        int sOff0 = simSecrets(ctx);
        int cOff0 = simCharges(ctx);
        long mOff = LogTap.mark();
        rightClick(ctx, 4, F, 12, Direction.UP);
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(2);
        int sOff1 = simSecrets(ctx);
        int cOff1 = simCharges(ctx);
        println("setting 0: secrets " + sOff0 + " -> " + sOff1 + ", charges " + cOff0 + " -> " + cOff1);
        check(sOff1 == sOff0 + 1, "the chest at setting 0 was not counted as a secret (" + sOff0 + " -> " + sOff1 + ")");
        check(!logHas(mOff, "secret found, charges"), "a secret at setting 0 restored charges");
        check(cOff1 <= cOff0 + 1, "setting 0: charges went " + cOff0 + " -> " + cOff1 + " over a secret (2 ticks of regen is 1)");

        // ---- setting 3: exactly 3 ----
        // Make room under the cap first (the earlier steps left it at 18), so the restore is not clamped.
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 8; i++) {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "trySpend");
            }
        });
        setSecretSetting(ctx, 3);
        long m3 = LogTap.mark();
        rightClick(ctx, 4, F, 15, Direction.UP);
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(2);
        int[] f3 = restoreFromLog(m3);
        println("setting 3: server " + f3[0] + " -> " + f3[1]);
        check(f3[0] >= 0, "no charge restore at setting 3");
        check(f3[1] == f3[0] + 3, "a secret at setting 3 restored " + (f3[1] - f3[0]) + " charges, not 3");

        // ---- the cap: at level 5 and 18 charges a secret leaves 20, not 23 ----
        setSecretSetting(ctx, 5);
        waitFor(ctx, 400, () -> simCharges(ctx) == 20);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "trySpend");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "trySpend");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBreakerState", "secretFound");
        });
        int capped = simCharges(ctx);
        println("cap: 18 charges plus a level-5 secret read " + capped);
        check(capped == 20, "a level-5 secret at 18 charges left " + capped + ", the cap is 20");
    }

    /** The last "secret found, charges A -> B" line since {@code mark}, as {A, B}; {-1, -1} when there is none. */
    private static int[] restoreFromLog(long mark) {
        int from = -1;
        int to = -1;
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("secret found, charges (\\d+) -> (\\d+)");
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher mm = p.matcher(l);
            if (mm.find()) {
                from = Integer.parseInt(mm.group(1));
                to = Integer.parseInt(mm.group(2));
            }
        }
        return new int[]{from, to};
    }

    // ============================================================================================ 398: node proc

    /*
     * killer560, 2026-10-07 ~01:17, his own sim on Map Logger, his Museum route: "on occasion it wouldn't proc nodes
     * properly, some just wouldn't proc at all or only partway". Three things in his log, one case each:
     *  - 96-ar-398-offnode: #10 armed with him 0.6 off its center and 0.27 up (mid-jump), fired the RECORDED look, landed a
     *    block wide of #11 and the route stood still. The look must be worked out from where he really is.
     *  - 96-ar-398-startawait: after the Interactive Map took him to the start node, #1's await (the chest beside it) sat
     *    at 0/1 until he skipped it, three runs of four. Secret Aura and Auto Routes are let go on the same tick after a
     *    map warp, and the aura's click landed one tick before the route's first window opened.
     *  - 96-ar-398-regrow: the room rebuilt (his single-room load) 6 s after a run, and on the next run the wall #5's
     *    breaker had just opened was put back by the PREVIOUS run's 10-second regrow: #7's etherwarp refused four times.
     */

    private static List<JsonObject> museumNodes() {
        List<JsonObject> nodes = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(MUSEUM_ROUTE).getAsJsonArray()) {
            nodes.add(e.getAsJsonObject());
        }
        return nodes;
    }

    private static final String TELEPORT_UTILS = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    /** The block an etherwarp from relative feet (x, y, z) along the relative look would stop at (a sneaking eye, a
     *  61-block client clip on colliders), relative; null when the ray hits nothing. */
    private static BlockPos warpHit(ClientGameTestContext ctx, double x, double y, double z, float relYaw, float pitch) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 feet = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, y, z});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, relYaw});
            Vec3 look = (Vec3) ModUnderTest.staticCall(TELEPORT_UTILS, "getLook", new Class<?>[]{float.class, float.class},
                    new Object[]{yaw, pitch});
            Vec3 eye = feet.add(0, 1.27, 0);
            var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(61.0)),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
                return null;
            }
            return (BlockPos) ModUnderTest.staticCall(COORDS, "toRelativeBlock", new Class<?>[]{frame.getClass(),
                    BlockPos.class}, new Object[]{frame, ((BlockHitResult) hit).getBlockPos()});
        });
    }

    /** Whether the mod's own etherwarp aim ({@code TeleportUtils.getEtherwarpDirection}, the Interactive Map's) finds a
     *  ray from a sneaking eye over relative feet (x, y, z) that lands on relative block {@code b}. */
    private static boolean modRay(ClientGameTestContext ctx, double x, double y, double z, BlockPos b) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 feet = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, y, z});
            double range = (Double) ModUnderTest.staticCall(CLEAR, "hopRange") + 1.0;
            return ModUnderTest.staticCall(TELEPORT_UTILS, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                    BlockPos.class, double.class}, new Object[]{feet.add(0, 1.27, 0), real(frame, b.getX(), b.getY(), b.getZ()),
                    range}) != null;
        });
    }

    /** Whether a sneaking eye over relative feet (x, y, z) has a clear line to a point on the top of relative block
     *  {@code b} (center or 0.3 in from a corner), by a client clip on colliders. */
    private static boolean visible(ClientGameTestContext ctx, double x, double y, double z, BlockPos b) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 feet = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, y, z});
            BlockPos real = real(frame, b.getX(), b.getY(), b.getZ());
            Vec3 eye = feet.add(0, 1.27, 0);
            double[][] pts = {{0.5, 0.5}, {0.2, 0.2}, {0.8, 0.2}, {0.2, 0.8}, {0.8, 0.8}};
            for (double[] p : pts) {
                Vec3 to = new Vec3(real.getX() + p[0], real.getY() + 0.97, real.getZ() + p[1]);
                var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, to,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
                if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                        && real.equals(((BlockHitResult) hit).getBlockPos())) {
                    return true;
                }
            }
            return false;
        });
    }

    /** Waits for one of the texts in the log since {@code mark}; the index of the one seen, or -1. */
    static int waitLog(ClientGameTestContext ctx, long mark, int ticks, String... texts) {
        for (int i = 0; i <= ticks; i++) {
            for (int k = 0; k < texts.length; k++) {
                if (logHas(mark, texts[k])) {
                    return k;
                }
            }
            ctx.waitTicks(1);
        }
        return -1;
    }

    private static long serverTime(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.getSingleplayerServer().overworld().getGameTime());
    }

    /**
     * 96-ar-398-offnode. His Museum #10 (28.5, 69, 10.5) etherwarps onto #11 (31.5, 69.05, 5.5). He is put inside #10's
     * ring but OFF its center, at a spot from which the recorded look - checked here with a client clip first - does
     * NOT stop on #11's block, so firing it from there misses (the premise, asserted). Twice: standing still there,
     * and dropped in from 0.6 above it, still falling when it fires (his 01:16:43, y 0.27 over the node). Each time the
     * warp must land on #11.
     */
    private void caseOffNode(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "BAT_WAND");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
            List<JsonObject> nodes = museumNodes();
            writeRoute(ctx, nodes);
            JsonObject n10 = nodes.get(9);
            float yaw = n10.get("yaw").getAsFloat();
            float pitch = n10.get("pitch").getAsFloat();
            BlockPos target = new BlockPos(31, 68, 5);
            BlockPos fromCentre = warpHit(ctx, 28.5, 69.0, 10.5, yaw, pitch);
            println("offnode: the recorded look from #10's center stops at " + fromCentre + " (#11 stands on " + target + ")");
            check(target.equals(fromCentre), "premise: #10's recorded look does not even land on #11 from its own center ("
                    + fromCentre + ")");
            // Spots in #10's ring from which the recorded look MISSES #11's block, nearest his own 01:16:43 offset
            // (0.47, 0.41) first: one from which a ray to the block exists (the mod's etherwarp aim finds one - the
            // re-aim), and one from which none does (a pillar hides it - he must step back onto the node first).
            double[] withRay = null;
            double[] noRay = null;
            List<double[]> spots = new ArrayList<>();
            double[] steps = {0.75, -0.75, 0.6, -0.6, 0.45, -0.45, 0.3, -0.3, 0.15, -0.15, 0.0};
            for (double dx : steps) {
                for (double dz : steps) {
                    if (dx != 0.0 || dz != 0.0) {
                        spots.add(new double[]{dx, dz});
                    }
                }
            }
            spots.sort(java.util.Comparator.comparingDouble(s -> Math.hypot(Math.abs(s[0]) - 0.47, Math.abs(s[1]) - 0.41)));
            for (double[] s : spots) {
                BlockPos hit = warpHit(ctx, 28.5 + s[0], 69.0, 10.5 + s[1], yaw, pitch);
                if (target.equals(hit)) {
                    continue;
                }
                boolean ray = modRay(ctx, 28.5 + s[0], 69.0, 10.5 + s[1], target);
                if (ray && withRay == null) {
                    withRay = s;
                    println(String.format(Locale.US, "offnode: from (%+.2f, %+.2f) the recorded look stops at %s; a ray to #11's"
                            + " block exists", s[0], s[1], hit));
                } else if (!ray && noRay == null) {
                    noRay = s;
                    println(String.format(Locale.US, "offnode: from (%+.2f, %+.2f) the recorded look stops at %s; NO ray reaches"
                            + " #11's block", s[0], s[1], hit));
                }
            }
            check(withRay != null || noRay != null, "premise: no spot in #10's ring where the recorded look misses #11");
            List<double[]> runs = new ArrayList<>();   // {dx, dz, up}
            if (withRay != null) {
                runs.add(new double[]{withRay[0], withRay[1], 0.0});
                runs.add(new double[]{withRay[0], withRay[1], 0.6});
            }
            if (noRay != null) {
                runs.add(new double[]{noRay[0], noRay[1], 0.0});
                runs.add(new double[]{noRay[0], noRay[1], 0.6});
            }
            List<String> failures = new ArrayList<>();
            for (double[] run : runs) {
                double up = run[2];
                String label = String.format(Locale.US, "%s at (%+.2f, %+.2f)%s", up == 0.0 ? "standing" : "falling in",
                        run[0], run[1], (withRay != null && run[0] == withRay[0] && run[1] == withRay[1]) ? " (ray)" : " (no ray)");
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
                stopRoute(ctx);
                forgetRunMemory(ctx); // else the booms behind #11 are passed over and #14 warps him off it
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                long m = LogTap.mark();
                double fx = 28.5 + run[0];
                double fz = 10.5 + run[1];
                // Off every node first with Auto Routes on, so the last run's latch on #10 is let go.
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
                tpRelY(ctx, 7.67, 69.0, 47.46, 0f, 0f);
                ctx.waitTicks(10);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
                if (up == 0.0) {
                    tpRelY(ctx, fx, 69.0, fz, 0f, 0f);
                    ctx.waitTicks(5);
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
                } else {
                    tpRelY(ctx, fx, 69.0 + up, fz, 0f, 0f);
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
                }
                // #10's use, then the landing (a round trip in the sim); booms on #11 do not move him.
                int seen = waitLog(ctx, m, 160, "Node #10 ETHERWARP acted");
                ctx.waitTicks(8);
                Vec3 at = relPos(ctx);
                String begins = null;
                for (String l : LogTap.since(m)) {
                    if (l.contains("Node #10 ETHERWARP") || l.contains("Etherwarp") || l.contains("re-aimed")
                            || l.contains("[Sim] etherwarp")) {
                        println("offnode " + label + " log: " + l);
                        if (begins == null && l.contains("Node #10 ETHERWARP begins")) {
                            begins = l;
                        }
                    }
                }
                boolean onEleven = Math.abs(at.x - 31.5) < 0.35 && Math.abs(at.z - 5.5) < 0.35 && Math.abs(at.y - 69.0) < 0.2;
                println(String.format(Locale.US, "offnode %s: #10 fired %s, he ended at (%.2f, %.2f, %.2f), on #11 %s",
                        label, begins == null ? "NEVER" : "yes", at.x, at.y, at.z, onEleven));
                if (begins == null) {
                    failures.add(label + ": #10 never fired");
                } else if (!onEleven) {
                    failures.add(String.format(Locale.US, "%s: the warp from #10 left him at (%.2f, %.2f, %.2f), not on #11"
                            + " (31.5, 69, 5.5)%s", label, at.x, at.y, at.z, seen < 0 ? " (nothing logged)" : ""));
                }
            }
            check(failures.isEmpty(), String.join("; ", failures));
        } finally {
            try {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /**
     * 96-ar-398-startawait. His settings: Secret Aura on (chests, range 4.5, pause while sneaking), Auto Close Chest on.
     * Museum's #1 awaits one secret, the chest beside it. He stands where he stood at 01:16:30 and presses Go + Secret
     * (the Interactive Map's warp to the start node). The aura must open that chest (the premise: its done-set says so),
     * and #1's await must count it: "await 1/1 secrets met", not a wait that only his left click ends.
     */
    private void caseStartAwait(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        BlockPos chest = null;
        // The premise reads #1's chest as a block right after the build, before he is near it; since mod
        // sim-secrets-1018 a sim chest appears only once he has been within 10 blocks, so put them in at the build.
        SimChestHook.placeAtBuild(ctx);
        try {
            for (int attempt = 0; attempt < 6 && chest == null; attempt++) {
                buildRoom(ctx, 0);
                // #1's chest: the chest within the aura's reach of #1's eye. A TRAPPED chest is the mimic (its click
                // is not the secret, its death is), so the floor is rebuilt until it is a plain one.
                BlockPos found = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 feet = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(),
                            double.class, double.class, double.class}, new Object[]{frame, 31.5, 69.0, 56.5});
                    Vec3 eye = feet.add(0, 1.62, 0);
                    BlockPos best = null;
                    for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(eye).offset(-5, -3, -5),
                            BlockPos.containing(eye).offset(5, 3, 5))) {
                        var st = mc.level.getBlockState(p);
                        if ((st.is(Blocks.CHEST) || st.is(Blocks.TRAPPED_CHEST)) && Vec3.atCenterOf(p).distanceTo(eye) <= 4.6) {
                            best = st.is(Blocks.CHEST) ? p.immutable() : new BlockPos(0, -1000, 0);
                        }
                    }
                    return best;
                });
                println("startawait build " + (attempt + 1) + ": chest beside #1: " + found);
                if (found != null && found.getY() != -1000) {
                    chest = found;
                }
            }
            check(chest != null, "premise: no plain chest within reach of #1 in six builds of Museum");
            final BlockPos chestPos = chest;
            giveHotbar(ctx);
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setEnabled", true);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);   // his setting; the map warp guards anyway
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraEssence", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"),
                        "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);   // the cheat Auto (was the default mode)
            });
            writeRoute(ctx, museumNodes());
            // Where he stood before his 01:16:30 press: real (-120.46, -128.33) in his frame (clay -74,-136, rotation 90).
            Vec3 his = ctx.computeOnClient(mc -> {
                try {
                    Object hisFrame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                            .newInstance("Museum", -74, -136, 90);
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{hisFrame.getClass(),
                            Vec3.class}, new Object[]{hisFrame, new Vec3(-120.46, -52.0, -128.33)});
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            println(String.format(Locale.US, "startawait: his 01:16:30 spot is relative (%.2f, %.2f)", his.x, his.z));
            tpRelY(ctx, his.x, 69.0, his.z, 0f, 0f);
            ctx.waitTicks(20);
            // The full floor graph, as his was ("floor graph warm" 9 s before his press).
            ctx.waitTicks(100);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> {
                try {
                    java.lang.reflect.Method press = Class.forName("com.killer560.hub.livemap.InteractiveMapFeature")
                            .getDeclaredMethod("onMapSecretPress", int.class);
                    press.setAccessible(true);
                    press.invoke(null, -1);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            // Every tick from the press: what Secret Aura's own gates read, printed when it changes.
            String lastState = "";
            int started = -1;
            int met = -1;
            for (int i = 0; i < 380 && met < 0; i++) {
                String st = auraState(ctx, chestPos);
                if (!st.equals(lastState)) {
                    println("startawait tick " + i + ": " + st);
                    lastState = st;
                }
                if (started < 0 && logHas(m, "Started \"Museum\"")) {
                    started = i;
                }
                if (logHas(m, "Node #1 ETHERWARP: await 1/1 secrets met")) {
                    met = i;
                }
                if (started >= 0 && i - started > 80) {
                    break;
                }
                ctx.waitTicks(1);
            }
            boolean clicked = logHasAll(m, "chest at " + chestPos.toShortString(), "clicked by you")
                    || ctx.computeOnClient(mc -> auraTouched(chestPos));
            for (String l : LogTap.since(m)) {
                if (l.contains("Warping") || l.contains("Found path") || l.contains("Arming") || l.contains("Started")
                        || l.contains("Node #1 ") || l.contains("await") || l.contains("Stopped")) {
                    println("startawait log: " + l);
                }
            }
            println("startawait: route started " + (started >= 0) + ", Secret Aura opened the chest at " + chestPos.toShortString()
                    + " " + clicked + ", #1's await met " + (met >= 0));
            check(started >= 0, "the Go + Secret press never started the route on #1");
            check(clicked, "premise: Secret Aura never opened #1's chest at " + chestPos.toShortString());
            check(met >= 0, "#1's await never counted the chest Secret Aura opened beside it (0/1 - he had to skip it)");
            // Secret Aura's FIRST click on the chest comes the tick the map warp lets go, one tick before the route starts.
            // In his game that click opened the chest and there was nothing left to click: 0/1 for good. In the sim the
            // first click does not always open it, and the aura's retry a second later (RETRY_AFTER_MS) is counted - which
            // is luck, not the fix. So the await must be met by the first click: within half a second of the start.
            check(met - started <= 10, "#1's await was met only " + (met - started) + " ticks after the route started - by "
                    + "Secret Aura's retry, not its first click on the chest (which came before the start and was not counted)");
        } finally {
            SimChestHook.restore(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /**
     * 96-ar-405-crypt-mapopen (killer560, 2026-10-07: "the crypt node is not working while I have the interactive map
     * menu open"). His Museum route from #10, so #11 BOOM, #12 BOOM, #13 CRYPT (await 2, Spirit Sceptre), #14 fire as
     * one stack, twice: with no screen (the control) and with the Interactive Map's screen open for the whole run, Run
     * While Map Open on (his setting). The crypt node holds the use key, and vanilla turns a held key into a use only in
     * {@code handleKeybinds}, which {@code Minecraft.tick} skips while any screen is open (javap 26.1.2 and 26.2). Both
     * passes must get the two kills, the map pass within one held-use period (4 ticks) of the control, with uses every
     * 4 ticks, and the map must still be open at the end.
     */
    private void caseCryptMapOpen(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        List<String> failures = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);
                // (Run While Map Open is gone: routes always run under the mod's screens)
                ModUnderTest.call(ar, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{100});
            });
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            List<JsonObject> nodes = museumNodes();
            // #10 is where the run starts; a start node, so the map-arrival guard of the cases before cannot hold it.
            nodes.get(9).addProperty("start", true);
            int[] held = new int[2];
            for (int pass = 0; pass < 2; pass++) {
                boolean map = pass == 1;
                String label = map ? "map open" : "no screen (control)";
                buildRoom(ctx, 0);
                giveHotbar(ctx);
                giveSlot(ctx, 4, "BAT_WAND");
                writeRoute(ctx, nodes);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                if (map) {
                    ctx.runOnClient(mc -> {
                        try {
                            McCompat.setScreen(mc, (Screen) Class.forName("com.killer560.hub.livemap.InteractiveMapScreen")
                                    .getConstructor(boolean.class).newInstance(true));
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                    });
                    ctx.waitTicks(5);
                    String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
                    check(screen.contains("InteractiveMapScreen"), "the map screen did not open: " + screen);
                }
                int c0 = cryptsBlown(ctx);
                long m = LogTap.mark();
                startSampling(ctx);
                tpRelY(ctx, 28.5, 69.0, 10.5, -150.342102f, 12.861895f);
                boolean acted = waitFor(ctx, 200, () -> logHas(m, "Node #13 CRYPT acted") || logHas(m, "Stopped"));
                int cryptTick = ctx.computeOnClient(mc -> PacketTrace.tickCount());
                // Since crypt-aim-1015 a Spirit Sceptre crypt node also ends the tick it sees every crypt mob it was
                // tracking dead (2 seen, 2 dead meets await 2), without the tab list's count a second later.
                boolean ended = waitFor(ctx, 160, () -> logHas(m, "CRYPT: 2 kill(s)") || logHas(m, "up, moving on")
                        || logHas(m, "skipped the kill wait") || logHas(m, "Stopped")
                        || logHas(m, "CRYPT: every crypt mob dead or given its"));
                int endTick = ctx.computeOnClient(mc -> PacketTrace.tickCount());
                ctx.waitTicks(2);
                List<Sample> s = stopSampling(ctx);
                ArChainMeasure.Held uses = ArChainMeasure.held(Math.max(0, cryptTick - 2));
                String still = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
                int c1 = cryptsBlown(ctx);
                String line = null;
                for (String l : LogTap.since(m)) {
                    if (l.contains("CRYPT") || l.contains("BOOM acted") || l.contains("Stopped") || l.contains("Crypt Undead")) {
                        println("crypt-mapopen " + label + " log: " + l);
                    }
                    if (l.contains("CRYPT: ") && l.contains("after holding use")) {
                        line = l;
                    }
                }
                int ticks = -1;
                if (line != null) {
                    java.util.regex.Matcher mt = java.util.regex.Pattern.compile("holding use (\\d+) tick").matcher(line);
                    if (mt.find()) {
                        ticks = Integer.parseInt(mt.group(1));
                    }
                }
                held[pass] = ticks;
                boolean killed = logHas(m, "CRYPT: 2 kill(s) after") || logHas(m, "(2 seen, 2 dead,");
                println(String.format(Locale.US, "crypt-mapopen %s: crypt acted %s, ended %s, 2 kills %s after holding use %d "
                                + "tick(s), crypt undead dead %d -> %d, uses from the crypt node on: %s, screen at the end %s",
                        label, acted, ended, killed, ticks, c0, c1, uses.describe(), still));
                if (!acted || !logHas(m, "holding use")) {
                    failures.add(label + ": the crypt node never held use");
                } else if (!killed) {
                    failures.add(label + ": the crypt node got no 2 kills (" + (line == null ? "no kill line" : line) + ")");
                }
                // The first use tick is #10's etherwarp, landed a few ticks before the stack; the crypt's held uses follow.
                // Only the crypt node's own uses: up to the tick it ended (#14 goes after it).
                List<Integer> cryptTicks = uses.ticks().stream().filter(t -> t <= endTick).toList();
                List<Integer> cryptGaps = new ArrayList<>();
                for (int k = 2; k < cryptTicks.size(); k++) {
                    cryptGaps.add(cryptTicks.get(k) - cryptTicks.get(k - 1));
                }
                if (cryptGaps.stream().anyMatch(g -> g != 4)) {
                    failures.add(label + ": the crypt node's uses are not 4 ticks apart: " + uses.describe());
                }
                if (map && !still.contains("InteractiveMapScreen")) {
                    failures.add(label + ": the map screen closed during the run: " + still);
                }
                ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                stopRoute(ctx);
                ctx.waitTicks(5);
            }
            println("crypt-mapopen: held use " + held[0] + " tick(s) with no screen, " + held[1] + " with the map open");
            if (held[0] >= 0 && held[1] >= 0 && held[1] > held[0] + 4) {
                failures.add("the map-open crypt node took " + held[1] + " ticks to its kills against " + held[0]
                        + " with no screen");
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
                // (Run While Map Open is gone: routes always run under the mod's screens)
            });
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /**
     * 96-ar-405-startwarp (killer560, 2026-10-07: "I had 1 test out of about 5 where the interactive map was off when it
     * tried to take me to the start node"). His Museum with his route, Kill Mimic on the Spirit Sceptre, Secret Aura and
     * Auto Close Chest on, and the mimic in the trapped chest beside #1 where his was (real -134, -51, -105 in his frame).
     * Ten times from where he stood: Go + Secret on the map (the warp to the start node), and each time he must land on
     * #1's exact block, #1 must arm and act, and he must land in #2 - the route may not stall on #1. Between tries the
     * route is stopped after #2 has begun, as his third run was stopped mid-route, so the next try starts with an old
     * warp's landing still in the executor. Every server-side move of him after the arming is printed with the tick.
     */
    private void caseStartWarp(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        List<String> failures = new ArrayList<>();
        int tries = Integer.getInteger("testkit.startwarpTries", 10);
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            giveSlot(ctx, 2, "BAT_WAND");   // his slot 3 ("Spirit Sceptre from slot 3")
            setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
            // His sim speed (killer560smod-sim-speed.txt: 600; "[Sim] Speed set to 600" in his log).
            simSpeed(ctx, 600);
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                // (Run While Map Open is gone: routes always run under the mod's screens)
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);   // his setting; the map warp guards anyway
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraEssence", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"),
                        "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);   // the cheat Auto (was the default mode)
            });
            writeRoute(ctx, museumNodes());
            // His frame (clay -74,-136, rotation 90): where he pressed from, and his mimic chest.
            Vec3[] his = ctx.computeOnClient(mc -> {
                try {
                    Object hisFrame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                            .newInstance("Museum", -74, -136, 90);
                    Class<?>[] sig = {hisFrame.getClass(), Vec3.class};
                    return new Vec3[]{
                            (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", sig, new Object[]{hisFrame,
                                    new Vec3(-120.5, -52.0, -133.5)}),
                            (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", sig, new Object[]{hisFrame,
                                    new Vec3(-133.5, -51.0, -104.5)})};
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            int mx = (int) Math.floor(his[1].x);
            int mz = (int) Math.floor(his[1].z);
            println(String.format(Locale.US, "startwarp: his press spot relative (%.2f, %.2f), his mimic chest relative (%d, 70, %d)",
                    his[0].x, his[0].z, mx, mz));
            BlockPos nodeBlock = realNow(ctx, 31, 68, 56);
            tpRelY(ctx, his[0].x, 69.0, his[0].z, 0f, 0f);
            ctx.waitTicks(120);   // the full floor graph, as his was
            int good = 0;
            for (int t = 0; t < 2 * tries; t++) {
                // The first half with no screen, the second with the Interactive Map open from before the press to the
                // end, as he plays (Run While Map Open on; his Go + Secret is pressed on the open map).
                boolean map = t >= tries;
                // Auto Routes off while he is put back: stopped on #2 he would re-arm there at once.
                ctx.runOnClient(mc -> {
                    McCompat.setScreen(mc, null);
                    ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                    ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
                });
                ctx.waitTicks(3);
                forgetRunMemory(ctx);
                // The mimic back in its chest, and Secret Aura's memory of the room cleared, as a rebuild would.
                setBlocks(ctx, Map.of(new int[]{mx, 70, mz}, Blocks.TRAPPED_CHEST.defaultBlockState()));
                BlockPos chest = realNow(ctx, mx, 70, mz);
                ctx.runOnClient(mc -> {
                    try {
                        Class<?> c = Class.forName(SIM_MIMIC);
                        var f = c.getDeclaredField("mimic");
                        f.setAccessible(true);
                        f.set(null, chest);
                        var found = c.getDeclaredField("found");
                        found.setAccessible(true);
                        found.set(null, false);
                        Class<?> aura = Class.forName("com.killer560.hub.cheatutils.SecretAuraFeature");
                        for (String fn : new String[]{"firstSeenMs", "attempts", "done"}) {
                            java.lang.reflect.Field af = aura.getDeclaredField(fn);
                            af.setAccessible(true);
                            Object o = af.get(null);
                            if (o instanceof java.util.Map<?, ?> mm) {
                                mm.clear();
                            } else if (o instanceof java.util.Collection<?> cc) {
                                cc.clear();
                            }
                        }
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                });
                tpRelY(ctx, his[0].x, 69.0, his[0].z, 0f, 0f);
                ctx.waitTicks(20);
                ctx.runOnClient(mc -> {
                    ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
                    mc.player.getInventory().setSelectedSlot(3);
                });
                if (map) {
                    ctx.runOnClient(mc -> {
                        try {
                            McCompat.setScreen(mc, (Screen) Class.forName("com.killer560.hub.livemap.InteractiveMapScreen")
                                    .getConstructor(boolean.class).newInstance(true));
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                    });
                }
                ctx.waitTicks(5);
                long m = LogTap.mark();
                ctx.runOnClient(mc -> {
                    try {
                        java.lang.reflect.Method press = Class.forName("com.killer560.hub.livemap.InteractiveMapFeature")
                                .getDeclaredMethod("onMapSecretPress", int.class);
                        press.setAccessible(true);
                        press.invoke(null, -1);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                });
                int armed = -1;
                long mArm = Long.MAX_VALUE;
                Vec3 armedAt = null;
                int acted = -1;
                int landed2 = -1;
                Vec3 lastServer = null;
                List<String> moves = new ArrayList<>();
                for (int i = 0; i < 400; i++) {
                    Vec3[] pos = ctx.computeOnClient(mc -> {
                        var sp = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                        return new Vec3[]{mc.player.position(), sp == null ? null : sp.position()};
                    });
                    if (armed < 0 && logHas(m, "armed node #1")) {
                        armed = i;
                        armedAt = pos[0];
                        mArm = LogTap.mark();
                    }
                    if (armed >= 0 && pos[1] != null && lastServer != null && pos[1].distanceTo(lastServer) >= 0.3
                            && acted < 0) {
                        moves.add(String.format(Locale.US, "+%d server (%.2f, %.2f, %.2f) -> (%.2f, %.2f, %.2f) client "
                                        + "(%.2f, %.2f, %.2f)", i - armed, lastServer.x, lastServer.y, lastServer.z, pos[1].x,
                                pos[1].y, pos[1].z, pos[0].x, pos[0].y, pos[0].z));
                    }
                    lastServer = pos[1];
                    if (acted < 0 && logHas(m, "Node #1 ETHERWARP acted")) {
                        acted = i;
                    }
                    if (logHas(m, "trace #2 ETHERWARP landed")) {
                        landed2 = i;
                        break;
                    }
                    if ((armed >= 0 && logHas(mArm, "Stopped")) || (armed >= 0 && i - armed > 200)
                            || (armed < 0 && i > 300)) {
                        break;
                    }
                    ctx.waitTicks(1);
                }
                String still = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
                boolean exact = armedAt != null && BlockPos.containing(armedAt.x, armedAt.y - 0.5, armedAt.z).equals(nodeBlock);
                boolean letGo = logHas(m, "carrying on from here");
                List<String> lines = new ArrayList<>();
                for (String l : LogTap.since(m)) {
                    if (l.contains("[Path] running") || l.contains("Arming: armed") || l.contains("Node #1 ")
                            || l.contains("Kill Mimic") || l.contains("Correction") || l.contains("Mimic of")
                            || l.contains("no ray from") || l.contains("trace #2 ETHERWARP landed") || l.contains("Stopped")
                            || l.contains("await secret")) {
                        lines.add(strip(l));
                    }
                }
                boolean screenOk = !map || still.contains("InteractiveMapScreen");
                boolean ok = armed >= 0 && exact && acted >= 0 && landed2 >= 0 && screenOk;
                if (ok) {
                    good++;
                }
                String label = "try " + (t + 1) + (map ? " (map open)" : " (no screen)");
                println(String.format(Locale.US, "startwarp %s: armed %s at %s (on #1's block %s), #1 acted %s, landed in #2 "
                                + "%s, let go after a correction %s, screen %s -> %s", label, armed >= 0, armedAt == null ? "-"
                                : String.format(Locale.US, "(%.2f, %.2f, %.2f)", armedAt.x, armedAt.y, armedAt.z), exact,
                        acted >= 0 ? "+" + (acted - armed) : "never", landed2 >= 0 ? "+" + (landed2 - armed) : "never", letGo,
                        still, ok ? "OK" : "BAD"));
                for (String mv : moves) {
                    println("startwarp " + label + " move: " + mv);
                }
                if (!ok || !moves.isEmpty()) {
                    for (String l : lines) {
                        println("startwarp " + label + " log: " + l);
                    }
                }
                if (!ok) {
                    failures.add(label + ": " + (armed < 0 ? "#1 never armed" : !exact ? "armed off #1's block at "
                            + armedAt : acted < 0 ? "#1 never acted (the route stalled on the start node)"
                            : landed2 < 0 ? "never landed in #2" : "the map screen closed: " + still));
                }
            }
            println("startwarp: " + good + " of " + 2 * tries + " tries landed on #1, armed it and went on to #2");

            // ---- his shift, made deterministic ----
            // In his log a server packet moved him 1.00 block (+z) while #1 waited on its await, and with a warp of an
            // earlier, stopped run still in the executor (his #6, 47.4 blocks off) the route let #1 go and stood there.
            // The sim does not make that move by itself (the tries above), so the server makes it here: #1's await is
            // a 600 ms DELAY, and 3 ticks after the arming he is moved one block, as his was. #1 must still warp him to
            // #2 (from where he is, or after stepping back onto its spot), and nothing may let it go.
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            List<JsonObject> delayed = museumNodes();
            delayed.get(0).addProperty("await", "DELAY");
            delayed.get(0).addProperty("amount", 600);
            writeRoute(ctx, delayed);
            int shiftedGood = 0;
            int shifted = Math.max(4, tries / 2);
            for (int t = 0; t < 2 * shifted; t++) {
                boolean map = t >= shifted;
                String label = "shifted try " + (t + 1) + (map ? " (map open)" : " (no screen)");
                ctx.runOnClient(mc -> {
                    McCompat.setScreen(mc, null);
                    ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                    ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
                });
                ctx.waitTicks(3);
                forgetRunMemory(ctx);
                tpRelY(ctx, his[0].x, 69.0, his[0].z, 0f, 0f);
                ctx.waitTicks(20);
                ctx.runOnClient(mc -> {
                    ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
                    mc.player.getInventory().setSelectedSlot(3);
                });
                if (map) {
                    ctx.runOnClient(mc -> {
                        try {
                            McCompat.setScreen(mc, (Screen) Class.forName("com.killer560.hub.livemap.InteractiveMapScreen")
                                    .getConstructor(boolean.class).newInstance(true));
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                    });
                }
                ctx.waitTicks(5);
                long m = LogTap.mark();
                ctx.runOnClient(mc -> {
                    try {
                        java.lang.reflect.Method press = Class.forName("com.killer560.hub.livemap.InteractiveMapFeature")
                                .getDeclaredMethod("onMapSecretPress", int.class);
                        press.setAccessible(true);
                        press.invoke(null, -1);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                });
                boolean armedOk = waitFor(ctx, 300, () -> logHas(m, "armed node #1"));
                ctx.waitTicks(3);
                boolean waiting = logHas(m, "Node #1 ETHERWARP begins") && !logHas(m, "Node #1 ETHERWARP acted");
                Vec3 before = ctx.computeOnClient(mc -> mc.player.position());
                serverRun(ctx, (server, sp) -> sp.teleportTo(server.overworld(), before.x, before.y, before.z + 1.0,
                        java.util.Set.<net.minecraft.world.entity.Relative>of(), sp.getYRot(), sp.getXRot(), false));
                boolean landed = waitFor(ctx, 120, () -> logHas(m, "trace #2 ETHERWARP landed") || logHas(m, "carrying on from here")
                        || logHas(m, "Stopped"));
                boolean ok = armedOk && waiting && logHas(m, "trace #2 ETHERWARP landed") && !logHas(m, "carrying on from here");
                if (ok) {
                    shiftedGood++;
                }
                println(String.format(Locale.US, "startwarp %s: armed %s, #1 still waiting when moved %s, moved from (%.2f, %.2f, "
                                + "%.2f), landed in #2 %s, let go after a correction %s -> %s", label, armedOk, waiting,
                        before.x, before.y, before.z, logHas(m, "trace #2 ETHERWARP landed"), logHas(m, "carrying on from here"),
                        ok ? "OK" : "BAD"));
                if (!ok) {
                    for (String l : LogTap.since(m)) {
                        if (l.contains("Node #1 ") || l.contains("Correction") || l.contains("no ray from")
                                || l.contains("Landed in") || l.contains("Stopped") || l.contains("Arming: armed")) {
                            println("startwarp " + label + " log: " + strip(l));
                        }
                    }
                    failures.add(label + ": " + (!armedOk ? "#1 never armed" : !waiting ? "setup: #1 was not waiting on its "
                            + "await when he was moved" : logHas(m, "carrying on from here") ? "a move during #1's await let #1 "
                            + "go and the route stood on the start node" : "#1 never got him to #2 after the move"));
                }
            }
            println("startwarp: " + shiftedGood + " of " + 2 * shifted + " shifted tries went on to #2");
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setEnabled", true);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
                // (Run While Map Open is gone: routes always run under the mod's screens)
            });
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
            simSpeed(ctx, 100);
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /** The sim's /speed (SimSpeed.set: the server player's movement speed, Hypixel units; 100 is a walk). */
    private static void simSpeed(ClientGameTestContext ctx, int speed) {
        ctx.runOnClient(mc -> {
            try {
                java.lang.reflect.Method set = Class.forName("com.killer560.hub.roomsim.SimSpeed")
                        .getDeclaredMethod("set", Minecraft.class, int.class);
                set.setAccessible(true);
                set.invoke(null, mc, speed);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(3);
    }

    /** Secret Aura's view of one secret: its own gate inputs and what it remembers about the block. */
    private static String auraState(ClientGameTestContext ctx, BlockPos pos) {
        return ctx.computeOnClient(mc -> {
            try {
                Class<?> aura = Class.forName("com.killer560.hub.cheatutils.SecretAuraFeature");
                long key = pos.asLong();
                java.lang.reflect.Field fs = aura.getDeclaredField("firstSeenMs");
                java.lang.reflect.Field at = aura.getDeclaredField("attempts");
                java.lang.reflect.Field dn = aura.getDeclaredField("done");
                fs.setAccessible(true);
                at.setAccessible(true);
                dn.setAccessible(true);
                boolean busy = (Boolean) ModUnderTest.staticCall(CLEAR, "isBusy");
                boolean gateScreen = (Boolean) ModUnderTest.staticCall("com.killer560.hub.util.ActionGate",
                        "containerScreenOpen", new Class<?>[]{Minecraft.class}, new Object[]{mc});
                double d = Math.sqrt((Double) ModUnderTest.staticCall("com.killer560.hub.util.BlockHits", "boxDistanceSq",
                        new Class<?>[]{Vec3.class, BlockPos.class}, new Object[]{mc.player.getEyePosition(), pos}));
                return String.format(Locale.US, "mapBusy=%s shift=%s sentShift=%s containerScreen=%s screen=%s box=%.2f "
                                + "firstSeen=%s attempt=%s done=%s block=%s", busy, mc.player.isShiftKeyDown(),
                        mc.player.getLastSentInput().shift(), gateScreen, McCompat.screen(mc) != null, d,
                        ((java.util.Map<?, ?>) fs.get(null)).containsKey(key), ((java.util.Map<?, ?>) at.get(null)).get(key),
                        ((java.util.Set<?>) dn.get(null)).contains(key), mc.level.getBlockState(pos).getBlock().getName().getString());
            } catch (ReflectiveOperationException e) {
                return "unreadable: " + e;
            }
        });
    }

    private static boolean auraTouched(BlockPos pos) {
        try {
            Class<?> aura = Class.forName("com.killer560.hub.cheatutils.SecretAuraFeature");
            java.lang.reflect.Field at = aura.getDeclaredField("attempts");
            at.setAccessible(true);
            return ((java.util.Map<?, ?>) at.get(null)).containsKey(pos.asLong())
                    || (Boolean) ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "isDone",
                    new Class<?>[]{BlockPos.class}, new Object[]{pos});
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** {@code SimBuilder.buildSingleRoom} - his way of loading Museum (the menu's room picker, "Built Museum"). */
    private static void buildSingleMuseum(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Museum"})));
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> {
            Object f = ModUnderTest.staticCall(FRAME, "current");
            return f != null && String.valueOf(f).contains("Museum") && mc.player.onGround();
        }, 1200);
    }

    /**
     * 96-ar-398-regrow. Museum loaded his way (single room). A route of his #5 breaker (only the blocks #6's and #7's
     * warps fly through, so the charges never decide the timing), #6 and #7. Run 1 breaks them and lands on #7's
     * landing (the control). The room is rebuilt. Run 2 breaks the same blocks again some seconds later, and #7 waits
     * (a DELAY await) until well past ten seconds after RUN 1's break - the moment run 1's regrow is due - before it
     * warps through the hole. It must land: run 1's regrow belongs to a room that has since been rebuilt.
     */
    private void caseRegrow(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        try {
            buildSingleMuseum(ctx);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
            List<JsonObject> all = museumNodes();
            JsonObject n5 = all.get(4);
            JsonObject n6 = all.get(5);
            JsonObject n7 = all.get(6);
            // The breaker's blocks that #6's or #7's warp ray passes through, sampled every 0.05 from a sneaking eye.
            java.util.Set<String> listed = new java.util.LinkedHashSet<>();
            for (JsonElement e : n5.getAsJsonArray("blocks")) {
                listed.add(e.getAsString());
            }
            java.util.Set<String> crossed = new java.util.LinkedHashSet<>();
            for (JsonObject w : List.of(n6, n7)) {
                double x0 = w.get("x").getAsDouble();
                double y0 = w.get("y").getAsDouble() + 1.27;
                double z0 = w.get("z").getAsDouble();
                double yr = Math.toRadians(w.get("yaw").getAsDouble());
                double pr = Math.toRadians(w.get("pitch").getAsDouble());
                double dx = -Math.sin(yr) * Math.cos(pr);
                double dy = -Math.sin(pr);
                double dz = Math.cos(yr) * Math.cos(pr);
                String[] land = w.get("landing").getAsString().split(" ");
                double lx = Double.parseDouble(land[0]) - x0;
                double ly = Double.parseDouble(land[1]) - y0;
                double lz = Double.parseDouble(land[2]) - z0;
                double len = Math.sqrt(lx * lx + ly * ly + lz * lz) + 2.0;
                for (double t = 0; t <= len; t += 0.05) {
                    String b = (int) Math.floor(x0 + dx * t) + " " + (int) Math.floor(y0 + dy * t) + " "
                            + (int) Math.floor(z0 + dz * t);
                    if (listed.contains(b)) {
                        crossed.add(b);
                    }
                }
            }
            println("regrow: #5's blocks on #6's and #7's rays: " + crossed);
            check(!crossed.isEmpty(), "premise: no breaker block lies on #6's or #7's ray");
            JsonObject br = n5.deepCopy();
            JsonArray blocks = new JsonArray();
            crossed.forEach(blocks::add);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            JsonObject w7 = n7.deepCopy();
            w7.remove("awaitEnabled");
            w7.remove("await");
            w7.remove("amount");
            writeRoute(ctx, List.of(br, n6.deepCopy(), w7));

            // ---- run 1: the control ----
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            long m1 = LogTap.mark();
            tpRelY(ctx, 30.5, 82.0, 15.5, 0f, 0f);
            int broke1 = waitLog(ctx, m1, 100, "Breaker: all ");
            long t1 = serverTime(ctx);
            int done1 = waitLog(ctx, m1, 200, "Route \"Museum\" complete", "Stopped");
            Vec3 at1 = relPos(ctx);
            boolean landed1 = Math.abs(at1.x - 34.5) < 0.35 && Math.abs(at1.z - 12.5) < 0.35;
            println(String.format(Locale.US, "regrow run 1: broke %s at server tick %d, route %s, he ended at (%.2f, %.2f, %.2f)"
                    + " - on #7's landing %s", broke1 >= 0, t1, done1 == 0 ? "complete" : done1 == 1 ? "stopped" : "still going",
                    at1.x, at1.y, at1.z, landed1));
            check(broke1 >= 0 && landed1, "control: run 1 did not break #5's blocks and land on #7's landing");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
            stopRoute(ctx);

            // ---- the rebuild, his way ----
            buildSingleMuseum(ctx);
            giveHotbar(ctx);
            long rebuilt = serverTime(ctx) - t1;
            println("regrow: rebuilt " + rebuilt + " server tick(s) after run 1's break");
            check(rebuilt < 170, "setup: the rebuild took until " + rebuilt + " ticks after run 1's break - too late to break"
                    + " again before run 1's regrow is due at 200");
            // Run 2 breaks at ~t1+breakAt; #7 then waits until ~45 ticks past t1+200.
            long breakAt = Math.max(rebuilt + 10, 120);
            long waitMs = (200 + 45 - breakAt) * 50;
            w7.addProperty("awaitEnabled", true);
            w7.addProperty("await", "DELAY");
            w7.addProperty("amount", (int) waitMs);
            writeRoute(ctx, List.of(br, n6.deepCopy(), w7));
            while (serverTime(ctx) - t1 < breakAt) {
                ctx.waitTicks(1);
            }

            // ---- run 2 ----
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
            });
            long m2 = LogTap.mark();
            tpRelY(ctx, 30.5, 82.0, 15.5, 0f, 0f);
            int broke2 = waitLog(ctx, m2, 100, "Breaker: all ");
            long t2 = serverTime(ctx);
            int fired7 = waitLog(ctx, m2, 300, "Node #3 ETHERWARP acted");
            long t7 = serverTime(ctx);
            int end2 = waitLog(ctx, m2, 80, "Route \"Museum\" complete", "Etherwarp: no landing", "Stopped");
            Vec3 at2 = relPos(ctx);
            boolean landed2 = Math.abs(at2.x - 34.5) < 0.35 && Math.abs(at2.z - 12.5) < 0.35;
            boolean refused = logHas(m2, "[Sim] etherwarp refused");
            for (String l : LogTap.since(m2)) {
                if (l.contains("Breaker") || l.contains("Node #3") || l.contains("[Sim] etherwarp") || l.contains("Etherwarp:")
                        || l.contains("Correction")) {
                    println("regrow run 2 log: " + l);
                }
            }
            println(String.format(Locale.US, "regrow run 2: broke %s at +%d, #7 fired %s at +%d (run 1's regrow due at +200),"
                    + " sim refused it %s, end %d, he ended at (%.2f, %.2f, %.2f) - on #7's landing %s", broke2 >= 0, t2 - t1,
                    fired7 >= 0, t7 - t1, refused, end2, at2.x, at2.y, at2.z, landed2));
            check(broke2 >= 0 && fired7 >= 0, "run 2 did not break and fire #7");
            check(t2 - t1 < 200 && t7 - t1 > 200, "setup: run 2 broke at +" + (t2 - t1) + " and fired #7 at +" + (t7 - t1)
                    + " - not either side of run 1's regrow at +200");
            check(landed2 && !refused, "#7's etherwarp through the hole #5 had just opened " + (refused
                    ? "was refused by the sim" : "did not land") + " - run 1's regrow put the block back after the rebuild");
        } finally {
            try {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /** His Museum route exactly as his Map Logger instance had it on 2026-10-06 (killer560smod-autoroutes.json). */
    private static final String MUSEUM_ROUTE = """
            [
            {"type":"ETHERWARP","x":31.5,"y":69.0,"z":56.5,"yaw":-122.669197,"pitch":-48.907085,"at":0,"start":true,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"39.500000 82.050000 51.500000"},
            {"type":"ETHERWARP","x":39.5,"y":82.0,"z":51.5,"yaw":-96.989906,"pitch":-59.229813,"at":0,"landing":"44.500000 93.050000 50.500000"},
            {"type":"ETHERWARP","x":44.5,"y":93.0,"z":50.5,"yaw":159.467621,"pitch":65.926178,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"42.500000 82.050000 45.500000"},
            {"type":"ETHERWARP","x":42.5,"y":82.0,"z":45.5,"yaw":157.720352,"pitch":2.248079,"at":0,"landing":"30.500000 82.050000 15.500000"},
            {"type":"DUNGEON_BREAKER","x":30.5,"y":82.0,"z":15.5,"yaw":157.332077,"pitch":2.118652,"at":0,"blocks":["30 83 14","29 83 14","28 83 14","29 83 13","28 83 12","28 83 13","33 84 12","33 83 12","32 83 12","32 84 12","31 84 12","30 84 12","28 83 11","28 84 11","29 84 11","29 83 11","29 83 12","29 84 12","31 83 12","30 83 12"]},
            {"type":"ETHERWARP","x":30.5,"y":82.0,"z":15.5,"yaw":140.424835,"pitch":3.21848,"at":0,"landing":"27.500000 83.050000 11.500000"},
            {"type":"ETHERWARP","x":27.5,"y":83.0,"z":11.5,"yaw":-78.251343,"pitch":10.466819,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"34.500000 83.050000 12.500000"},
            {"type":"DUNGEON_BREAKER","x":34.5,"y":83.0,"z":12.5,"yaw":78.483276,"pitch":74.015701,"at":0,"blocks":["33 82 12","33 81 12"]},
            {"type":"ETHERWARP","x":34.5,"y":83.0,"z":12.5,"yaw":108.252403,"pitch":66.509209,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"28.500000 69.050000 10.500000"},
            {"type":"ETHERWARP","x":28.5,"y":69.0,"z":10.5,"yaw":-150.342102,"pitch":12.861895,"at":0,"landing":"31.500000 69.050000 5.500000"},
            {"type":"BOOM","x":31.5,"y":69.0,"z":5.5,"yaw":88.836853,"pitch":26.840017,"at":0},
            {"type":"BOOM","x":31.5,"y":69.0,"z":5.5,"yaw":-89.771271,"pitch":28.004892,"at":0},
            {"type":"CRYPT","x":31.5,"y":69.0,"z":5.5,"yaw":-80.972778,"pitch":25.027544,"at":0,"awaitEnabled":true,"await":"SECRET","amount":2},
            {"type":"ETHERWARP","x":31.5,"y":69.0,"z":5.5,"yaw":-82.851318,"pitch":8.849249,"at":0,"landing":"39.500000 69.050000 6.500000"},
            {"type":"DUNGEON_BREAKER","x":39.5,"y":69.0,"z":6.5,"yaw":-96.437561,"pitch":60.490627,"at":0,"blocks":["40 69 6","40 68 6","41 68 6","41 67 6","41 66 6","43 68 8"]},
            {"type":"ETHERWARP","x":39.5,"y":69.0,"z":6.5,"yaw":-88.535522,"pitch":53.340508,"at":0,"landing":"46.500000 61.050000 6.500000"},
            {"type":"ETHERWARP","x":46.5,"y":61.0,"z":6.5,"yaw":54.934692,"pitch":-53.372124,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1}
            ]
            """;

    /** Server teleport to relative feet (x, y, z) - {@link #tpRel} at a height of the caller's choosing. */
    static void tpRelY(ClientGameTestContext ctx, double x, double y, double z, float relYaw, float pitch) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 p = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, y, z});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, relYaw});
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                sp.teleportTo(server.overworld(), p.x, p.y, p.z, java.util.Set.<net.minecraft.world.entity.Relative>of(),
                        yaw, pitch, false);
                done.set(true);
            });
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        });
        ctx.waitFor(mc -> done.get() != null, 100);
        ctx.waitTicks(2);
    }

    /**
     * autoroutes-stuck-1126 (killer560 2026-11-26: "my auto routes keep getting stuck"; his Banners #5 ETHERWARP 01:07:31,
     * Mines #6, Cathedral #3, Purple Flags #12): the route paired the click with a bare Dungeon Breaker use before the warp,
     * and spent it again every tick (153 breaker uses in 154 ticks in his log), the warp never sent. Here 96-ar-1016-eaten's
     * plate with a lever clicked with the Dungeon Breaker, whose use no block half can pair (only the server's 1.54 ray meets
     * the plate). The warp waits for its sneak, and by then the click is three ticks old and takes no use: the warp goes alone.
     * A breaker use may pair a click still younger than that, once.
     */
    private void caseSpendLoop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
        forgetRunMemory(ctx);
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx); // AOTV 1, Superboom 2, Dungeon Breaker 3
        int[] lever = {8, F, 23};
        Map<int[], BlockState> put = new LinkedHashMap<>();
        put.put(new int[]{7, F + 2, 20}, Blocks.STONE.defaultBlockState());
        put.put(new int[]{16, F + 5, 20}, Blocks.STONE.defaultBlockState());
        put.put(lever, ArPathLandCases.FLOOR_LEVER);
        setBlocks(ctx, put);
        float yaw = relYawTo(6, 20, 16, 20);
        float pitch = (float) -Math.toDegrees(Math.atan2(5.5 - 1.27, 16.0 - 6.5));
        JsonObject n = node("ETHERWARP", 6, 20, yaw, pitch);
        n.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 16.5, F + 6.05, 20.5));
        n.addProperty("start", true);
        n.addProperty("awaitEnabled", true);
        n.addProperty("await", "SECRET");
        n.addProperty("amount", 1);
        writeRoute(ctx, List.of(n));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2)); // the Dungeon Breaker clicks the lever
        tpRel(ctx, 6.5, 20.5, yaw, pitch);
        ctx.waitTicks(10);
        Vec3 top = ctx.computeOnClient(mc -> ArPathLandCases.toRealPublic(16.5, F + 6, 20.5));
        int dropped0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                "usesTakenAsClickHalf"));
        long m = LogTap.mark();
        boolean met;
        boolean landed;
        int landTick = -1;
        try {
            rightClick(ctx, lever[0], lever[1], lever[2], Direction.UP);
            met = waitFor(ctx, 40, () -> awaitMet(m));
            landed = false;
            for (int t = 1; t <= 60 && !landed; t++) {
                ctx.waitTick();
                landed = ctx.computeOnClient(mc -> mc.player.position().distanceTo(top) < 0.4);
                if (landed) landTick = t;
            }
            ctx.waitTicks(5);
        } finally {
            stopRoute(ctx);
        }
        long spends = 0;
        long warpUses = 0;
        long breakerUses = 0;
        java.util.regex.Pattern breakerUse = java.util.regex.Pattern.compile("\\[RightClick\\] use seq \\d+ with DUNGEONBREAKER\\b");
        boolean stored = false; // the warp's use went with the lever click unpaired and the plate in the server's ray
        for (String l : LogTap.since(m)) {
            stored |= l.contains("[RightClick] use seq") && l.contains("| unpaired block click at")
                    && l.contains("server ray meets ") && !l.contains("server ray meets nothing");
            if (l.contains("paired it with a Dungeon Breaker use")) spends++;
            if (l.contains("Etherwarp use sent (#1 ETHERWARP)")) warpUses++;
            // The item used: a warp's own line names the lever click's item, the breaker, further on.
            if (breakerUse.matcher(l).find()) breakerUses++;
            if (l.contains("RightClick") || l.contains("Etherwarp") || l.contains("ETHERWARP")) println("spendloop log: " + l);
        }
        int dropped = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                "usesTakenAsClickHalf")) - dropped0;
        println(String.format(Locale.US, "spendloop: await met %s, breaker spends %d (breaker uses on the wire %d), warp uses "
                + "%d, uses the sim took as the click's second half %d, landed on the target %s %d tick(s) after the await "
                + "was met", met, spends, breakerUses, warpUses, dropped, landed, landTick));
        resetRoutes(ctx);
        forgetRunMemory(ctx);
        check(met, "the lever click never met the await - nothing flew");
        check(stored || spends == 1, "no use went with the lever click unpaired and the plate in the server's ray - nothing tested");
        check(spends <= 1 && breakerUses == spends, "the breaker use that pairs the lever click went " + spends + " time(s) ("
                + breakerUses + " on the wire), expected once at most");
        check(warpUses == 1 && dropped == spends, "expected one warp use, and none but the breaker's taken as the lever click's "
                + "second half (" + warpUses + " sent, " + dropped + " taken)");
        check(landed && landTick <= 10, "he did not land on the target within 10 ticks of the await (landed " + landed
                + ", tick " + landTick + ")");
    }

    /**
     * fullclear-1016 (his sim run 2026-10-16 16:59:25 Cathedral #15 and 17:00:10 Crypt #5, the first full-clear run's Crypt
     * #5): a chest opened with the Aspect of the Void in hand stays unpaired on the server, and a later warp looks up past a
     * block the 1.8 server's ray (1.54 eye) meets within 4.5 while this client's look (1.27 eye) passes under it - so no
     * block half can be sent, and no other look onto the target has rays that agree: the use goes out to be taken as the
     * chest click's second half and dropped. Built here: a stone plate at head height just in front of him (7, F+2, 20), a
     * target block high across the arena (16, F+5, 20) whose west face every look reaches only under the plate. Main: "no
     * landing after 61 ticks" and the route lets the node go off its ring. Fixed then: the warp goes again a round trip
     * later (the click is paired by then) and lands on the target.
     * <p>
     * use-halfclick-turntick-1223: the warp waits three ticks after a click made with its own item, and from then on a click
     * takes no use on Hypixel (nor in the sim), whatever the server's ray meets: the use goes alone, with no click on the
     * plate and no resend, and lands within 10 ticks of the chest window closing.
     */
    private void caseEatenHop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
        forgetRunMemory(ctx);
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[] chest = {8, F, 23};
        Map<int[], BlockState> put = new LinkedHashMap<>();
        put.put(new int[]{7, F + 2, 20}, Blocks.STONE.defaultBlockState());
        put.put(new int[]{16, F + 5, 20}, Blocks.STONE.defaultBlockState());
        put.put(chest, Blocks.CHEST.defaultBlockState());
        setBlocks(ctx, put);
        // The west face's middle of the target, from the sneaking eye at (6.5, F, 20.5): slope 4.23 / 9.5, so the 1.27 ray
        // is at 1.94 under the plate's far edge (x 1.5 out) and the 1.54 ray meets its underside at 1.03 out.
        float yaw = relYawTo(6, 20, 16, 20);
        float pitch = (float) -Math.toDegrees(Math.atan2(5.5 - 1.27, 16.0 - 6.5));
        JsonObject n = node("ETHERWARP", 6, 20, yaw, pitch);
        n.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 16.5, F + 6.05, 20.5));
        n.addProperty("start", true);
        n.addProperty("awaitEnabled", true);
        n.addProperty("await", "SECRET");
        n.addProperty("amount", 1);
        writeRoute(ctx, List.of(n));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        tpRel(ctx, 6.5, 20.5, yaw, pitch);
        ctx.waitTicks(10);
        Vec3 top = ctx.computeOnClient(mc -> ArPathLandCases.toRealPublic(16.5, F + 6, 20.5));
        long m = LogTap.mark();
        BlockPos plate = ctx.computeOnClient(mc -> BlockPos.containing(ArPathLandCases.toRealPublic(7.5, F + 2.5, 20.5)));
        boolean met;
        boolean landed = false;
        int landTick = -1;
        try {
            rightClick(ctx, chest[0], chest[1], chest[2], Direction.UP);
            met = waitFor(ctx, 40, () -> awaitMet(m));
            ctx.runOnClient(mc -> mc.player.closeContainer());
            for (int t = 1; t <= 120 && !landed; t++) {
                ctx.waitTick();
                landed = ctx.computeOnClient(mc -> mc.player.position().distanceTo(top) < 0.4);
                if (landed) landTick = t;
            }
            ctx.waitTicks(10);
        } finally {
            stopRoute(ctx);
        }
        int dropped = 0;
        int uses = 0;
        int plateClicks = 0;
        boolean oldClick = false;
        String plateAt = plate.getX() + ", " + plate.getY() + ", " + plate.getZ();
        for (String l : LogTap.since(m)) {
            if (l.contains("dropped, as on Hypixel")) {
                dropped++;
            }
            if (l.contains("[RightClick] use seq")) {
                uses++;
                oldClick |= l.contains("| unpaired block click at") && l.contains("server ray meets ")
                        && !l.contains("server ray meets nothing");
            }
            if (l.contains("[RightClick] block click seq") && l.contains(" at " + plateAt + " ")) {
                plateClicks++;
            }
            if (l.contains("RightClick") || l.contains("Etherwarp") || l.contains("ETHERWARP") || l.contains("dropped")) {
                println("eaten log: " + l);
            }
        }
        boolean resent = logHas(m, "sending the warp again");
        boolean timedOut = logHas(m, "no landing after");
        println(String.format(Locale.US, "eaten: await met %s, uses %d, plate block clicks %d, the server's "
                + "ray met a block with the click stored %s, dropped by the sim %d, resent %s, timed out %s, landed on the target "
                + "%s %d tick(s) after the window closed", met, uses, plateClicks, oldClick, dropped, resent, timedOut,
                landed, landTick));
        resetRoutes(ctx);
        forgetRunMemory(ctx);
        check(met, "the chest click never met the await - nothing flew");
        check(uses == 1 && plateClicks == 0, "the click is three ticks old, so the use must go alone (" + uses + " use(s), "
                + plateClicks + " block click(s) at " + plateAt + ")");
        check(oldClick, "the server's ray met no block at the use, or no click was stored - nothing tested");
        check(dropped == 0, "a use was dropped as the chest click's second half (" + dropped + ")");
        check(!resent && !timedOut, "the warp was sent again (" + resent + ") or timed out (" + timedOut + ")");
        check(landed && landTick <= 10, "he did not land on the target within 10 ticks of the window closing (landed "
                + landed + ", tick " + landTick + ")");
    }

    /**
     * killer560 (2026-10-06): "having those multiple boom nodes on the same spot are not working to then go into the
     * crypt killer". His Museum route, exact, in the sim's Museum: armed on node #10 (the etherwarp onto the stack
     * tile), so the stack #11 BOOM, #12 BOOM, #13 CRYPT (await 2), #14 ETHERWARP fires as it does for him. Each boom
     * must act and complete (blew something, or nothing left to blow), the crypt node must then hold use with his
     * Spirit Sceptre, a crypt undead must die, and the route must carry on to #14. On main before the fix the first
     * boom opened its crypt (the sim broke 30 blocks) but watched only the hit block and its six neighbors, saw no
     * change, and stopped the route with "superboom didn't break anything".
     */
    private void caseMuseum(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        room = "Museum";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "BAT_WAND");   // the Spirit Sceptre's SkyBlock id
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);
                ModUnderTest.call(ar, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{100});
            });
            List<JsonObject> nodes = new ArrayList<>();
            for (JsonElement e : JsonParser.parseString(MUSEUM_ROUTE).getAsJsonArray()) {
                nodes.add(e.getAsJsonObject());
            }
            writeRoute(ctx, nodes);
            int c0 = cryptsBlown(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            long m = LogTap.mark();
            startSampling(ctx);
            // Onto node #10, his etherwarp that lands on the stack tile.
            tpRelY(ctx, 28.5, 69.0, 10.5, -150.342102f, 12.861895f);
            boolean ended = waitFor(ctx, 400, () -> logHas(m, "Node #14 ETHERWARP acted") || logHas(m, "Stopped"));
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            Map<String, Integer> packets = new java.util.TreeMap<>();
            for (Sample x : s) {
                for (String pk : x.out()) {
                    packets.merge(pk, 1, Integer::sum);
                }
            }
            int c1 = cryptsBlown(ctx);
            List<String> log = LogTap.since(m);
            int booms = 0;
            String cryptLine = null;
            for (String l : log) {
                if (l.contains("Sim superboom at") || l.contains("Boom: ") || l.contains("BOOM acted")
                        || l.contains("CRYPT") || l.contains("Stack of") || l.contains("Stopped")
                        || l.contains("ETHERWARP acted")) {
                    println("museum log: " + l);
                }
                if (l.contains("Boom: blocks changed") || l.contains("nothing left to blow")) {
                    booms++;
                }
                if (l.contains("CRYPT: ") && l.contains("kill(s)")) {
                    cryptLine = l;
                }
            }
            int i11 = logIndex(m, "Node #11 BOOM acted");
            int i12 = logIndex(m, "Node #12 BOOM acted");
            int i13 = logIndex(m, "Node #13 CRYPT acted");
            int i14 = logIndex(m, "Node #14 ETHERWARP acted");
            println("museum: ended " + ended + ", boom #11@" + i11 + " #12@" + i12 + " crypt #13@" + i13 + " ew #14@" + i14
                    + ", booms completed " + booms + ", crypt undead dead " + c0 + " -> " + c1 + ", packets " + packets);
            check(!logHas(m, "superboom didn't break anything"), "a boom stopped the route: superboom didn't break anything");
            check(i11 >= 0, "boom #11 never acted");
            check(i12 > i11, "boom #12 did not act after #11 (" + i11 + ", " + i12 + ")");
            check(booms >= 2, "only " + booms + " boom(s) completed");
            check(i13 > i12, "the crypt node did not fire after the booms (" + i12 + ", " + i13 + ")");
            check(logHas(m, "holding use"), "the crypt node did not hold use");
            check(c1 > c0, "no crypt undead died (" + c0 + " -> " + c1 + ")");
            check(cryptLine != null, "the crypt node never reported its kills");
            check(i14 > i13, "the route did not carry on to #14 after the crypt node (" + i13 + ", " + i14 + ")");

            // ---- again on the same tile: both crypts are already open, so both booms have nothing left to blow ----
            // Auto Routes off while he is moved: stopped where he stands (on #15's tile) it re-arms at once.
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
            stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{20}));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRelY(ctx, 31.5, 69.0, 5.5, -82.851318f, 8.849249f);
            ctx.waitTicks(10);
            long m2 = LogTap.mark();
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
            boolean ended2 = waitFor(ctx, 200, () -> logHas(m2, "Node #14 ETHERWARP acted") || logHas(m2, "Stopped"));
            int nothing = 0;
            for (String l : LogTap.since(m2)) {
                if (l.contains("Sim superboom at") || l.contains("Boom: ") || l.contains("CRYPT") || l.contains("Stopped")
                        || l.contains("Node #14")) {
                    println("museum again log: " + l);
                }
                if (l.contains("nothing left to blow")) {
                    nothing++;
                }
            }
            int j11 = logIndex(m2, "Node #11 BOOM acted");
            int j12 = logIndex(m2, "Node #12 BOOM acted");
            int j13 = logIndex(m2, "Node #13 CRYPT acted");
            int j14 = logIndex(m2, "Node #14 ETHERWARP acted");
            println("museum again: ended " + ended2 + ", boom #11@" + j11 + " #12@" + j12 + " crypt #13@" + j13 + " ew #14@"
                    + j14 + ", nothing-left booms " + nothing);
            check(!logHas(m2, "superboom didn't break anything"), "again: a boom with nothing left to blow stopped the route");
            check(j11 >= 0 && j12 > j11 && nothing >= 2, "again: the booms did not both complete with nothing left to blow ("
                    + j11 + ", " + j12 + ", " + nothing + ")");
            check(j13 > j12 && j14 > j13, "again: the crypt node and #14 did not follow the empty booms (" + j13 + ", " + j14
                    + ")");
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", new Class<?>[]{int.class},
                        new Object[]{100});
            });
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /**
     * boom-eye-1020 (killer560, 2026-10-20: "it struggles when two superbooms land on one spot ... look at the Slime room";
     * his Mod Only Test log 09:55:55 Museum #11 and 09:56:37 Slime #7). His current stacks, exact: an etherwarp onto the
     * tile (its sneak still held when the stack fires, as after his warps and path hops), then BOOM, BOOM, CRYPT. On Hypixel
     * the second boom of each changed nothing; the Museum one fired standing 20 s later blew 30 blocks. The boom aimed its
     * recorded look from the LIVE eye, 0.35 lower while sneaking, so a shallow look met the floor a block short of where
     * it was recorded. Each room: both booms must act, the first pass must not end in "nothing left to blow" for a boom
     * whose recorded block the sim blows, and the line saying which block the node's standing eye meets is printed.
     */
    private void caseBoomSneak(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        List<String> problems = new ArrayList<>();
        try {
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", false);
                ModUnderTest.call(ar, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{20});
            });
            problems.addAll(boomSneakRoom(ctx, "Museum", """
                    [
                    {"type":"ETHERWARP","x":28.5,"y":69.0,"z":10.5,"yaw":-149.797974,"pitch":13.055761,"at":0,"start":true,"landing":"31.500000 69.050000 5.500000","placeEye":"28.500000 70.270000 10.500000"},
                    {"type":"BOOM","x":31.5,"y":69.0,"z":5.5,"yaw":88.540649,"pitch":27.09864,"at":0},
                    {"type":"BOOM","x":31.5,"y":69.0,"z":5.5,"yaw":-87.284668,"pitch":27.098658,"at":0},
                    {"type":"CRYPT","x":31.5,"y":69.0,"z":5.5,"yaw":-174.453796,"pitch":86.699799,"at":0}
                    ]
                    """, 28.5, 69.0, 10.5, -149.797974f, 13.055761f));
            problems.addAll(boomSneakRoom(ctx, "Slime", """
                    [
                    {"type":"ETHERWARP","x":27.5,"y":69.0,"z":15.5,"yaw":98.972626,"pitch":4.014616,"at":0,"start":true,"landing":"8.500000 69.050000 12.500000"},
                    {"type":"BOOM","x":8.5,"y":69.0,"z":12.5,"yaw":72.881744,"pitch":90.0,"at":0},
                    {"type":"BOOM","x":8.5,"y":69.0,"z":12.5,"yaw":160.309799,"pitch":12.473152,"at":0},
                    {"type":"CRYPT","x":8.5,"y":69.0,"z":12.5,"yaw":130.671112,"pitch":89.805862,"at":0}
                    ]
                    """, 27.5, 69.0, 15.5, 98.972626f, 4.014616f));
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", new Class<?>[]{int.class},
                        new Object[]{100});
            });
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
        check(problems.isEmpty(), String.join("; ", problems));
    }

    /**
     * sarcophagus-boom-nochange-1126 (his 2026-11-26 Sarcophagus: #2 BOOM went 5 ticks after #1, changed nothing, the cracked
     * wall stood and #4 waited 7 s) and boomanswer-1223: Hypixel takes no Superboom within 400 ms of the last one it took, and
     * one it takes explodes before its ack. Two booms on one tile at two walls, the sim's cooldown moved (SimItems.testBoomGap).
     * boomcool (7 ticks): #2 goes 8 ticks behind #1 and blows its cracked wall at once. boomdrop (11 ticks): #2 is refused
     * until those are over, goes again at each answer and blows it. boomgone: wall 2 is plain stone, so #2 is over at its answer
     * and never sent again. boomempty: the same for a single boom.
     */
    private void caseBoomDrop(ClientGameTestContext ctx, String how) {
        boolean stone = how.equals("gone") || how.equals("empty");
        boolean single = how.equals("empty");
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        forgetRunMemory(ctx);
        crackedWall(ctx, 11, 14);
        if (stone) {
            setBlocks(ctx, Map.of(new int[]{17, F, 14}, Blocks.STONE.defaultBlockState(),
                    new int[]{17, F + 1, 14}, Blocks.STONE.defaultBlockState()));
        } else {
            crackedWall(ctx, 17, 14);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "testBoomGap",
                new Class<?>[]{int.class}, new Object[]{how.equals("drop") ? 11 : 7}));
        try {
            JsonObject b1 = node("BOOM", 14, 14, single ? -90f : 90f, 0f);
            b1.addProperty("start", true);
            writeRoute(ctx, single ? List.of(b1) : List.of(b1, node("BOOM", 14, 14, -90f, 0f)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 14.5, 10.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            tpRel(ctx, 14.5, 14.5, 0f, 0f);
            boolean done = waitFor(ctx, 200, () -> logHas(m, "complete") || logHas(m, "Stopped"));
            ctx.waitTicks(5);
            long again = LogTap.since(m).stream().filter(l -> l.contains("sending it again") || l.contains("sending it once more"))
                    .count();
            List<Integer> sent = new ArrayList<>(); // the route's tick of every tap
            int waited = -1; // ticks from the last tap to "nothing left to blow"
            for (String l : LogTap.since(m)) {
                if (l.contains("BOOM: START+ABORT dig sent")) {
                    sent.add(Integer.parseInt(l.replaceAll("^.* at tick (\\d+) - .*$", "$1").trim()));
                }
                if (l.contains("Boom: nothing changed within")) {
                    waited = Integer.parseInt(l.replaceAll("^.*nothing changed within (\\d+) tick.*$", "$1").trim());
                }
            }
            int sends = sent.size();
            int span = sends == 0 ? -1 : sent.get(sends - 1) - sent.get(0);
            println("boom" + how + ": done " + done + ", sent at ticks " + sent + ", resent " + again + ", nothing left after " + waited
                    + " tick(s), wall 1 air " + blockAir(ctx, 12, F + 1, 14) + ", wall 2 air " + blockAir(ctx, 17, F + 1, 14));
            check(done && logHas(m, "\" complete"), "the route did not complete");
            check(single || blockAir(ctx, 12, F + 1, 14) && blockAir(ctx, 12, F, 14), "boom #1 did not blow its wall");
            if (stone) {
                check(!blockAir(ctx, 17, F + 1, 14), "the plain stone wall was blown");
                check(again == 0 && sends == (single ? 1 : 2), "a boom with nothing to blow was sent again (" + sends + " sends, "
                        + again + " resends)");
                check(waited >= 0 && waited <= 3, "the boom the server had answered was waited on for " + waited + " tick(s)");
            } else {
                check(blockAir(ctx, 17, F + 1, 14) && blockAir(ctx, 17, F, 14), "boom #2 did not blow wall 2");
                if (how.equals("cool")) {
                    check(sends == 2 && again == 0 && span <= 9, "boom #2 did not go once, 8 ticks behind #1 (" + sent + ")");
                } else {
                    check(again >= 1 && sends == again + 2, "boom #2 was not refused and sent again (" + sent + ", " + again
                            + " resends)");
                    check(span <= 14, "the refused boom waited until " + span + " ticks behind #1 to go again");
                }
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "testBoomGap",
                    new Class<?>[]{int.class}, new Object[]{0}));
            stopRoute(ctx);
        }
    }

    /**
     * waterfall-brick-1202 (his teammate's Waterfall log, 12-02), on the REAL Waterfall room. A BOOM on its 16-block cracked
     * wall (rel x47-48, y44-47, z27-28): the wall goes and the cracked brick at rel (48,44,26), which the log proves stood
     * after the boom, stays (the sim took it with the chain); one boom click, no resend. The same boom again with the wall
     * open and the brick standing nearby: the origin jar sent it again because "cracked brick stands in the watched cube",
     * the fix sends no resend (the block it hit is no wall). A dropped boom with its wall standing is resent: 96-ar-1126-boomdrop.
     */
    private void caseWaterfallBrick(ClientGameTestContext ctx) {
        String saved = room;
        List<String> problems = new ArrayList<>();
        String boom = "{\"type\":\"BOOM\",\"x\":44.5,\"y\":44.0,\"z\":27.5,\"yaw\":-99.48,\"pitch\":14.21,\"at\":0%s}";
        int[][] wall = new int[16][];
        for (int i = 0; i < 16; i++) {
            wall[i] = new int[]{47 + (i & 1), 44 + ((i >> 1) & 3), 27 + (i >> 3)};
        }
        try {
            room = "Waterfall";
            buildRoom(ctx, 0);
            resetRoutes(ctx);
            giveHotbar(ctx);
            int standing = 0;
            for (int[] w : wall) {
                standing += blockState(ctx, w[0], w[1], w[2]).is(Blocks.CRACKED_STONE_BRICKS) ? 1 : 0;
            }
            if (standing != 16 || !blockState(ctx, 48, 44, 26).is(Blocks.CRACKED_STONE_BRICKS)) {
                problems.add("the room is not as captured: " + standing + "/16 wall bricks, brick (48,44,26) "
                        + blockState(ctx, 48, 44, 26));
            }
            // ---- 1: the first boom, then the same route again with the wall open ----
            for (int run = 1; run <= 2; run++) {
                List<String> l = waterfallRun(ctx, List.of(String.format(boom, ",\"start\":true")));
                long sends = l.stream().filter(x -> x.contains("BOOM: START+ABORT dig sent")).count();
                long again = l.stream().filter(x -> x.contains("sending it again")).count();
                int gone = 0;
                for (int[] w : wall) {
                    gone += blockAir(ctx, w[0], w[1], w[2]) ? 1 : 0;
                }
                boolean brick = blockState(ctx, 48, 44, 26).is(Blocks.CRACKED_STONE_BRICKS);
                println("waterfallbrick run " + run + ": wall gone " + gone + "/16, brick (48,44,26) stands " + brick + ", boom clicks "
                        + sends + ", resends " + again);
                if (run == 1 && gone != 16) {
                    problems.add("run 1: " + gone + "/16 wall blocks went");
                }
                if (!brick) {
                    problems.add("run " + run + ": the cracked brick Hypixel left at rel (48,44,26) was broken");
                }
                if (sends > 2 || again != 0) {
                    problems.add("run " + run + ": " + sends + " boom click(s), " + again + " resend(s); no resend expected");
                }
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            room = saved;
            buildRoom(ctx, 0);
        }
        check(problems.isEmpty(), String.join("; ", problems));
    }

    /**
     * Another player opened Waterfall's wall before he came: the BOOM and the DUNGEON_BREAKER node for it are both done in the tick the
     * route starts, with no boom sent and no breaker charge asked for (it has none). With the wall standing the same boom still goes out.
     */
    private void caseGoneBlock(ClientGameTestContext ctx) {
        String saved = room;
        List<String> problems = new ArrayList<>();
        String boom = "{\"type\":\"BOOM\",\"x\":44.5,\"y\":44.0,\"z\":27.5,\"yaw\":-99.48,\"pitch\":14.21,\"at\":0,\"start\":true}";
        String dig = "{\"type\":\"DUNGEON_BREAKER\",\"x\":44.5,\"y\":44.0,\"z\":27.5,\"yaw\":-99.48,\"pitch\":14.21,\"at\":0,"
                + "\"blocks\":[\"47 44 27\",\"47 45 27\",\"47 44 28\",\"47 45 28\"]}";
        try {
            for (boolean open : new boolean[]{true, false}) {
                room = "Waterfall";
                buildRoom(ctx, 0);
                resetRoutes(ctx);
                giveHotbar(ctx);
                if (open) {
                    Map<int[], BlockState> air = new HashMap<>();
                    for (int i = 0; i < 16; i++) {
                        air.put(new int[]{47 + (i & 1), 44 + ((i >> 1) & 3), 27 + (i >> 3)}, Blocks.AIR.defaultBlockState());
                    }
                    setBlocks(ctx, air);
                    ctx.waitTicks(5);
                }
                List<String> l = waterfallRun(ctx, open ? List.of(boom, dig) : List.of(boom));
                long sends = l.stream().filter(x -> x.contains("BOOM: START+ABORT dig sent")).count();
                List<String> at = new ArrayList<>();
                for (String x : l) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("Node #(\\d) (BOOM|DUNGEON_BREAKER) (?:begins:.*run tick (\\d+)|acted (\\d+) tick)")
                            .matcher(x);
                    if (m.find()) {
                        at.add("#" + m.group(1) + (m.group(3) != null ? " begins at " + m.group(3) : " acted after " + m.group(4)));
                    }
                }
                println("goneblock wall " + (open ? "open" : "standing") + ": boom clicks " + sends + ", " + at);
                if (sends != (open ? 0 : 1)) {
                    problems.add((open ? "open" : "standing") + " wall: " + sends + " boom click(s)");
                }
                // The stack's own order decides which goes first; both must begin and act in tick 0.
                if (open && !at.stream().sorted().toList()
                        .equals(List.of("#1 acted after 0", "#1 begins at 0", "#2 acted after 0", "#2 begins at 0"))) {
                    problems.add("open wall: the two nodes were not both done in the first tick: " + at);
                }
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            room = saved;
            buildRoom(ctx, 0);
        }
        check(problems.isEmpty(), String.join("; ", problems));
    }

    /** One Waterfall route run from a tile beside its first node; returns the mod's log lines of the run. */
    private List<String> waterfallRun(ClientGameTestContext ctx, List<String> nodeJson) {
        List<JsonObject> nodes = new ArrayList<>();
        nodeJson.forEach(j -> nodes.add(JsonParser.parseString(j).getAsJsonObject()));
        writeRoute(ctx, nodes);
        forgetRunMemory(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        tpRelY(ctx, 43.5, 44.0, 28.5, 0f, 0f);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        tpRelY(ctx, 44.5, 44.0, 27.5, 0f, 0f);
        waitFor(ctx, 300, () -> logHas(m, "\" complete") || logHas(m, "Stopped"));
        ctx.waitTicks(5);
        List<String> out = new ArrayList<>(LogTap.since(m));
        for (String x : out) {
            if (x.contains("Sim superboom at") || x.contains("Boom") || x.contains("BOOM: START")) {
                println("waterfallbrick log: " + x);
            }
        }
        stopRoute(ctx);
        return out;
    }

    /** One room of {@link #caseBoomSneak}: @return what went wrong (empty on a pass). */
    private List<String> boomSneakRoom(ClientGameTestContext ctx, String name, String routeJson, double x, double y,
                                       double z, float relYaw, float pitch) {
        List<String> problems = new ArrayList<>();
        room = name;
        buildRoom(ctx, 0);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "BAT_WAND");
        List<JsonObject> nodes = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(routeJson).getAsJsonArray()) {
            nodes.add(e.getAsJsonObject());
        }
        writeRoute(ctx, nodes);
        forgetRunMemory(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        // The block each boom was recorded on: its look from the node's STANDING eye (/ar add is typed standing), walls
        // still up. Worked out here, independently of the mod.
        String[] expected = new String[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            JsonObject n = nodes.get(i);
            if (!"BOOM".equals(n.get("type").getAsString())) {
                continue;
            }
            double nx = n.get("x").getAsDouble();
            double ny = n.get("y").getAsDouble();
            double nz = n.get("z").getAsDouble();
            float ry = n.get("yaw").getAsFloat();
            float rp = n.get("pitch").getAsFloat();
            expected[i] = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 at = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, nx, ny, nz});
                float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(),
                        float.class}, new Object[]{frame, ry});
                Vec3 eye = at.add(0, 1.62, 0);
                Vec3 look = Vec3.directionFromRotation(rp, yaw).scale(4.5);
                var hit = mc.level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look),
                        net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE,
                        mc.player));
                return hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                        ? ((net.minecraft.world.phys.BlockHitResult) hit).getBlockPos().toShortString() : "nothing";
            });
        }
        long m = LogTap.mark();
        tpRelY(ctx, x, y, z, relYaw, pitch);
        boolean ended = waitFor(ctx, 300, () -> logHas(m, "Node #4 CRYPT acted") || logHas(m, "Stopped"));
        ctx.waitTicks(10);
        stopRoute(ctx);
        int changed = 0;
        int nothing = 0;
        List<String> detonations = new ArrayList<>();
        for (String l : LogTap.since(m)) {
            if (l.contains("Sim superboom at") || l.contains("Boom") || l.contains("BOOM: START") || l.contains("standing eye")
                    || l.contains("Stopped") || l.contains("ETHERWARP acted") || l.contains("sneak held")) {
                println("boomsneak " + name + " log: " + l);
            }
            if (l.contains("Sim superboom at")) {
                detonations.add(l.substring(l.indexOf("Sim superboom at")));
            }
            if (l.contains("Boom: blocks changed")) {
                changed++;
            }
            if (l.contains("nothing left to blow")) {
                nothing++;
            }
        }
        int i2 = logIndex(m, "Node #2 BOOM acted");
        int i3 = logIndex(m, "Node #3 BOOM acted");
        int i4 = logIndex(m, "Node #4 CRYPT acted");
        println(String.format(Locale.ROOT, "boomsneak %s: ended %s, boom #2@%d #3@%d crypt #4@%d, booms that changed blocks %d,"
                + " nothing left to blow %d, detonations %s", name, ended, i2, i3, i4, changed, nothing, detonations));
        if (i2 < 0 || i3 <= i2) {
            problems.add(name + ": the two booms did not both act (" + i2 + ", " + i3 + ")");
        }
        if (changed < 2) {
            problems.add(name + ": only " + changed + " of the stack's 2 booms blew anything (" + nothing
                    + " said nothing left to blow)");
        }
        if (i4 <= i3) {
            problems.add(name + ": the crypt node did not follow the booms");
        }
        for (int i = 0; i < expected.length; i++) {
            if (expected[i] == null) {
                continue;
            }
            String dug = null;
            String prefix = "Node #" + (i + 1) + " BOOM: START+ABORT dig sent at ";
            for (String l : LogTap.since(m)) {
                int at = l.indexOf(prefix);
                if (at >= 0) {
                    dug = l.substring(at + prefix.length(), l.indexOf(" (", at + prefix.length()));
                    break;
                }
            }
            println("boomsneak " + name + " #" + (i + 1) + ": recorded on " + expected[i] + " (standing eye), dug " + dug);
            if (!expected[i].equals(dug)) {
                problems.add(name + " #" + (i + 1) + ": dug " + dug + ", not the block it was recorded on (" + expected[i]
                        + ")");
            }
        }
        int stack1 = stackTicks(m);
        // ---- the same stack again this run (his 09:56:46 / 09:56:51 Slime re-runs): its walls are open, and a boom that
        // blew this run is not sent again - main sent each again and waited a round trip, twice on the landing tick ----
        // As caseMuseum's second pass: Auto Routes off while he is moved, on again on the start node.
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
        stopRoute(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
        // Four blocks over the start node (in no node, which clears the latch the stop left), then he drops onto it.
        long m2 = LogTap.mark();
        tpRelY(ctx, x, y + 4, z, relYaw, pitch);
        boolean ended2 = waitFor(ctx, 300, () -> logHas(m2, "Node #4 CRYPT acted") || logHas(m2, "Stopped"));
        ctx.waitTicks(10);
        stopRoute(ctx);
        int skipped = 0;
        int sent = 0;
        for (String l : LogTap.since(m2)) {
            if (l.contains("blew its wall earlier this run") || l.contains("Boom") || l.contains("BOOM: START")) {
                println("boomsneak " + name + " again log: " + l);
            }
            skipped += l.contains("blew its wall earlier this run") ? 1 : 0;
            sent += l.contains("BOOM: START+ABORT dig sent") ? 1 : 0;
        }
        int stack2 = stackTicks(m2);
        println(String.format(Locale.ROOT, "boomsneak %s again: ended %s, booms skipped %d, digs sent %d, ticks from the "
                + "first boom to the crypt node: first pass %d, again %d", name, ended2, skipped, sent, stack1, stack2));
        if (skipped < changed) {
            problems.add(name + " again: only " + skipped + " of the " + changed + " booms that blew were skipped");
        }
        return problems;
    }

    /** Run ticks from "Node #2 BOOM begins" to "Node #4 CRYPT begins" since {@code mark}, or -1. */
    private static int stackTicks(long mark) {
        int a = -1;
        int b = -1;
        java.util.regex.Pattern tick = java.util.regex.Pattern.compile("run tick (\\d+)");
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher mt = tick.matcher(l);
            if (!mt.find()) {
                continue;
            }
            if (a < 0 && l.contains("Node #2 BOOM begins")) {
                a = Integer.parseInt(mt.group(1));
            }
            if (b < 0 && l.contains("Node #4 CRYPT begins")) {
                b = Integer.parseInt(mt.group(1));
            }
        }
        return a < 0 || b < 0 ? -1 : b - a;
    }

    /**
     * The crypt node HOLDS right click (killer560, 2026-10-06: "only have the crypt node hold right click for its
     * equivalent of attacking do not have it spam click"). Control first: the harness holds the real use key with a
     * Hyperion, looking straight down - vanilla's held cadence. Then a crypt node with nothing to kill sends one use of its
     * own as it starts and holds the key for its Crypt Attack Time: the use ticks after the first must be the control's
     * cadence, packet for packet, and stop when it lets go.
     */
    private void caseCryptHold(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        try {
            // ---- control: vanilla, the use key held by the harness ----
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
            tpRel(ctx, 20.5, 20.5, 0f, 90f);
            ctx.waitTicks(10);
            startSampling(ctx);
            ctx.getInput().holdKey(o -> o.keyUse);
            ctx.waitTicks(30);
            ctx.getInput().releaseKey(o -> o.keyUse);
            ctx.waitTicks(3);
            stopSampling(ctx);
            ArChainMeasure.Held control = ArChainMeasure.held(0);
            println("crypt hold, vanilla control: " + control.describe());

            // ---- the crypt node, 30 ticks of Crypt Attack Time, nothing to kill ----
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{30}));
            writeRoute(ctx, List.of(cryptNode(10, 10, 0f, 0f, true, 0)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 10.5, 6.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            startSampling(ctx);
            tpRel(ctx, 10.5, 10.5, 0f, 0f);
            boolean movedOn = waitFor(ctx, 100, () -> logHas(m, "up, moving on"));
            ctx.waitTicks(20);
            stopSampling(ctx);
            ArChainMeasure.Held all = ArChainMeasure.held(0);
            ArChainMeasure.Held node = all.afterFirst();
            boolean keyUp = ctx.computeOnClient(mc -> !mc.options.keyUse.isDown());
            println("crypt hold, crypt node: " + all.describe() + ", use key up after: " + keyUp);
            check(all.firstIsBare(), "the crypt node's first use is not one bare use a held key's pace before the next: " + all.describe());
            check(control.every(4), "the vanilla control did not use every 4 ticks: " + control.describe());
            check(movedOn, "the crypt node did not hold for its attack time and move on");
            check(logHas(m, "holding use"), "the crypt node did not say it was holding use");
            check(node.ticks().size() >= 6, "the crypt node used " + node.ticks().size() + " time(s) in 30 ticks");
            check(node.every(4), "the crypt node's uses are not vanilla's held cadence: " + node.describe());
            check(node.perUse().stream().distinct().toList().equals(control.perUse().stream().distinct().toList()),
                    "the crypt node's packets per use " + node.perUse() + " differ from the held key's " + control.perUse());
            check(keyUp, "the use key was left held after the crypt node");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
        }
    }

    /** delete / remove / undo / redo / clear over many steps, through both /ar and /autoroutes, checked on disk. */
    private void caseEdit(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] at = {{6, 22}, {10, 22}, {14, 22}, {18, 22}};
        for (int[] p : at) {
            tpRel(ctx, p[0] + 0.5, p[1] + 0.5, 0f, 0f);
            ctx.waitTicks(4);
            cmd(ctx, "/ar add breaker");
            ctx.waitTicks(4);
        }
        tpRel(ctx, 22.5, 14.5, 0f, 0f);
        ctx.waitTicks(4);
        expectXs(ctx, "after four adds", 6, 10, 14, 18);
        cmd(ctx, "/ar delete 2");
        expectXs(ctx, "/ar delete 2", 6, 14, 18);
        cmd(ctx, "/autoroutes remove 1");
        expectXs(ctx, "/autoroutes remove 1", 14, 18);
        cmd(ctx, "/ar undo");
        expectXs(ctx, "undo of the remove", 6, 14, 18);
        cmd(ctx, "/autoroutes undo");
        expectXs(ctx, "undo of the delete", 6, 10, 14, 18);
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo of the delete", 6, 14, 18);
        cmd(ctx, "/autoroutes redo");
        expectXs(ctx, "redo of the remove", 14, 18);
        cmd(ctx, "/ar undo");
        cmd(ctx, "/ar undo");
        expectXs(ctx, "two undos", 6, 10, 14, 18);
        cmd(ctx, "/ar clear");
        expectXs(ctx, "/ar clear");
        cmd(ctx, "/ar undo");
        expectXs(ctx, "undo of the clear", 6, 10, 14, 18);
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo of the clear");
        cmd(ctx, "/ar undo");
        expectXs(ctx, "undo of the redone clear", 6, 10, 14, 18);
        // A new change empties redo.
        cmd(ctx, "/ar delete 4");
        cmd(ctx, "/ar undo");
        tpRel(ctx, 22.5, 22.5, 0f, 0f);
        ctx.waitTicks(4);
        cmd(ctx, "/ar add breaker");
        ctx.waitTicks(4);
        long m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo after a new add", 6, 10, 14, 18, 22);
        check(logHas(m, "Nothing to redo"), "redo after a new change did not say there was nothing to redo");
        // Delete nearest: standing on #3 (x 14).
        tpRel(ctx, 14.5, 22.5, 0f, 0f);
        ctx.waitTicks(4);
        cmd(ctx, "/autoroutes delete");
        expectXs(ctx, "/autoroutes delete (nearest)", 6, 10, 18, 22);
        // Undo with an empty history deletes the room's last node (AP3), and redo puts it back.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(STORE, "reload"));  // reload clears the history
        cmd(ctx, "/ar undo");
        expectXs(ctx, "undo with no history", 6, 10, 18);
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo of the fallback delete", 6, 10, 18, 22);
        // Numbers in the labels and /ar list follow the list: "/ar list" says 4 nodes.
        m = LogTap.mark();
        cmd(ctx, "/autoroutes list");
        ctx.waitTicks(3);
        check(logHas(m, ": 4 nodes"), "/autoroutes list did not report 4 nodes");

        // ---- six decimals: a node placed at an awkward look holds, in memory, exactly what /ar reload gives back ----
        tpRel(ctx, 10.5, 14.5, -83.123456789f, 7.987654321f);
        ctx.waitTicks(4);
        cmd(ctx, "/ar add ew");
        ctx.waitTicks(30);
        String before = ctx.computeOnClient(SimAutoRoutesTests::nodeBits);
        cmd(ctx, "/ar reload");
        ctx.waitTicks(3);
        String after = ctx.computeOnClient(SimAutoRoutesTests::nodeBits);
        println("six decimals: " + before);
        check(before.equals(after), "a node is not the same after /ar reload: before " + before + " after " + after);
        JsonObject last = fileNodes(ctx).get(fileNodes(ctx).size() - 1).getAsJsonObject();
        String yawText = last.get("yaw").getAsString();
        check(yawText.contains(".") && yawText.substring(yawText.indexOf('.') + 1).length() <= 6,
                "the saved yaw has more than six decimals: " + yawText);
    }

    // ============================================================================================ ar-redo (960)

    /**
     * killer560 (2026-10-12): "if i do /ar delete or /ar remove and then do /ar redo then it should bring them back. Same
     * if i do /clear /ar redo should bring them all back." Four nodes; /ar delete 2 then /ar remove 2 (two deletes, one
     * at a time); /ar redo twice brings both back at their old numbers, and the routes file is then the original one
     * field for field. A third redo has nothing left. /ar undo after a restore deletes it again and /ar redo puts it back.
     * /ar clear then /ar redo: the whole route back, identical; /ar undo clears it again. Undo/redo of an add is
     * unchanged. Every step through a real ChatScreen, checked on disk.
     */
    private void caseRedoRestore(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] at = {{6, 22}, {10, 22}, {14, 22}, {18, 22}};
        for (int[] p : at) {
            tpRel(ctx, p[0] + 0.5, p[1] + 0.5, 0f, 0f);
            ctx.waitTicks(4);
            cmd(ctx, "/ar add breaker");
            ctx.waitTicks(4);
        }
        tpRel(ctx, 22.5, 14.5, 0f, 0f);
        ctx.waitTicks(4);
        expectXs(ctx, "redo-restore: after four adds", 6, 10, 14, 18);
        String original = fileNodes(ctx).toString();
        // Reload: the four adds are no longer history, so nothing but the deletes below can be restored.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(STORE, "reload"));

        // ---- two deletes one by one, two redos ----
        cmd(ctx, "/ar delete 2");
        expectXs(ctx, "redo-restore: /ar delete 2", 6, 14, 18);
        cmd(ctx, "/ar remove 2");
        expectXs(ctx, "redo-restore: /ar remove 2", 6, 18);
        long m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: first redo", 6, 14, 18);
        check(logHas(m, "Restored #2"), "the first redo did not say it restored #2");
        m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: second redo", 6, 10, 14, 18);
        check(logHas(m, "Restored #2"), "the second redo did not say it restored #2");
        String afterDeletes = fileNodes(ctx).toString();
        check(afterDeletes.equals(original), "the restored route differs from the original: was " + original
                + " now " + afterDeletes);
        m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: third redo (nothing left)", 6, 10, 14, 18);
        check(logHas(m, "Nothing to redo"), "a third redo did not say there was nothing to redo");

        // ---- /ar undo after a restore deletes it again; /ar redo puts it back ----
        cmd(ctx, "/ar undo");
        expectXs(ctx, "redo-restore: undo of the newest restore", 6, 14, 18);
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: redo of that undo", 6, 10, 14, 18);
        cmd(ctx, "/ar undo");
        cmd(ctx, "/ar undo");
        expectXs(ctx, "redo-restore: both restores undone", 6, 18);
        cmd(ctx, "/ar redo");
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: both redone", 6, 10, 14, 18);

        // ---- /ar clear, /ar redo: the whole route back ----
        cmd(ctx, "/ar clear");
        expectXs(ctx, "redo-restore: /ar clear");
        m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: redo after the clear", 6, 10, 14, 18);
        check(!logHas(m, "Nothing to redo"), "the redo after /ar clear said there was nothing to redo");
        String afterClear = fileNodes(ctx).toString();
        check(afterClear.equals(original), "the route restored after /ar clear differs from the original: was "
                + original + " now " + afterClear);
        cmd(ctx, "/ar undo");
        expectXs(ctx, "redo-restore: undo of the restored clear");
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: redo of that undo", 6, 10, 14, 18);

        // ---- unchanged: undo an add, redo it; a new change leaves nothing to restore ----
        tpRel(ctx, 22.5, 22.5, 0f, 0f);
        ctx.waitTicks(4);
        cmd(ctx, "/ar add breaker");
        ctx.waitTicks(4);
        tpRel(ctx, 22.5, 14.5, 0f, 0f);
        ctx.waitTicks(4);
        expectXs(ctx, "redo-restore: a fifth add", 6, 10, 14, 18, 22);
        cmd(ctx, "/ar undo");
        expectXs(ctx, "redo-restore: undo of the add", 6, 10, 14, 18);
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: redo of the add", 6, 10, 14, 18, 22);
        m = LogTap.mark();
        cmd(ctx, "/ar redo");
        expectXs(ctx, "redo-restore: redo with the add newest", 6, 10, 14, 18, 22);
        check(logHas(m, "Nothing to redo"), "a redo with an add as the newest change did not say nothing to redo");
    }

    private static final String EDIT_INPUT = "com.killer560.hub.autoroutes.AutoRoutesEditInput";
    private static final String AR_RENDERER = "com.killer560.hub.autoroutes.AutoRoutesRenderer";
    private static final String DX_ENUMS = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";

    /**
     * Breaker edit mode (killer560, 2026-10-06: "when in edit mode it shouldnt be able to break blocks if i right click a
     * block it adds it if i shift right click it removes it have an option under auto routes for it to be waypoints or
     * highlights"). /ar add dungeonbreaker makes a DUNGEON_BREAKER node and is offered in completion. Control: with the
     * Dungeon Breaker in hand and edit mode off, a real left click on stone sends a swing/dig. In edit mode the same
     * click breaks the stone too (killer560, 2026-10-09 - it was swallowed from 2026-10-06 until mod ar-nodes); right
     * click adds (and breaks the block once), shift-right-click removes, and the saved blocks follow. Every Breaker Block Display x Style combination is drawn by its own path. After edit mode,
     * a left click swings again.
     */
    private void caseDbEdit(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        // ---- /ar add dungeonbreaker: offered in completion, and the node it makes is a DUNGEON_BREAKER ----
        List<String> typeWords = ctx.computeOnClient(mc -> suggest(mc, "ar add "));
        List<String> partial = ctx.computeOnClient(mc -> suggest(mc, "ar add dungeon"));
        println("dbedit complete: 'ar add ' -> " + typeWords + ", 'ar add dungeon' -> " + partial);
        check(typeWords.contains("dungeonbreaker") && typeWords.contains("breaker"),
                "'ar add ' does not offer both breaker and dungeonbreaker: " + typeWords);
        check(partial.contains("dungeonbreaker"), "'ar add dungeon' does not complete dungeonbreaker: " + partial);
        setBlocks(ctx, Map.of(new int[]{22, F, 10}, Blocks.STONE.defaultBlockState(),
                new int[]{22, F + 1, 10}, Blocks.STONE.defaultBlockState(),
                new int[]{22, F + 1, 14}, Blocks.STONE.defaultBlockState()));
        tpRel(ctx, 20.5, 10.5, -90f, 0f);
        ctx.waitTicks(5);
        cmd(ctx, "/ar add dungeonbreaker");
        ctx.waitTicks(10);
        JsonArray nodes = fileNodes(ctx);
        check(nodes.size() == 1 && "DUNGEON_BREAKER".equals(nodes.get(0).getAsJsonObject().get("type").getAsString()),
                "/ar add dungeonbreaker did not make one DUNGEON_BREAKER node: " + nodes);
        cmd(ctx, "/ar add breaker");
        ctx.waitTicks(10);
        nodes = fileNodes(ctx);
        check(nodes.size() == 2 && "DUNGEON_BREAKER".equals(nodes.get(1).getAsJsonObject().get("type").getAsString()),
                "/ar add breaker did not make the same node type as dungeonbreaker: " + nodes);
        cmd(ctx, "/ar delete 2");
        ctx.waitTicks(3);
        check(fileNodes(ctx).size() == 1, "/ar delete 2 left " + fileNodes(ctx).size() + " node(s)");

        // ---- control: edit mode off, Dungeon Breaker in hand, a real left click on stone at (22,F+1,14) ----
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        tpRel(ctx, 20.5, 14.5, -90f, 0f);
        ctx.waitTicks(5);
        check(aimedAt(ctx, 22, F + 1, 14), "the control is not aimed at its stone");
        startSampling(ctx);
        leftClick(ctx, 3);
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        int ctrlSwing = countOut(s, dev.testkit.compat.McPackets.swingId());
        int ctrlDig = countOut(s, "player_action");
        println("dbedit control (edit mode off): " + ctrlSwing + " swing, " + ctrlDig + " player_action");
        check(ctrlSwing + ctrlDig >= 1, "the control left click sent nothing - the edit-mode check below would prove nothing");

        // ---- edit mode on: since mod ar-nodes (killer560, 2026-10-09: "I cannot break blocks while in the edit breaker
        // mode") his left click with the breaker in hand is a normal left click again - it swings, digs and breaks.
        // Item 1b's own case is 96-ar-657-dbeditattack; this keeps the old window's shape as its control. ----
        long m = LogTap.mark();
        cmd(ctx, "/ar edit db");
        ctx.waitTicks(3);
        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")),
                "/ar edit db did not turn edit mode on");
        tpRel(ctx, 20.5, 10.5, -90f, 0f);
        ctx.waitTicks(5);
        check(aimedAt(ctx, 22, F + 1, 10), "edit mode's left click is not aimed at its stone");
        startSampling(ctx);
        leftClick(ctx, 2);
        ctx.waitTicks(5);
        s = stopSampling(ctx);
        println("dbedit edit-mode left click: " + countOut(s, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(s, "player_action")
                + " player_action, stone broken " + blockAir(ctx, 22, F + 1, 10));
        check(countOut(s, dev.testkit.compat.McPackets.swingId()) >= 1 && countOut(s, "player_action") >= 1, "a left click in edit mode sent no swing/dig");
        check(blockAir(ctx, 22, F + 1, 10), "a left click in edit mode did not break the stone");
        // The sim regrows it in 10 s; put it back now for the picks below.
        setBlocks(ctx, Map.of(new int[]{22, F + 1, 10}, Blocks.STONE.defaultBlockState()));

        // ---- right click adds, shift-right-click removes ----
        rightClick(ctx, 22, F, 10, Direction.WEST);
        ctx.waitTicks(3);
        rightClick(ctx, 22, F + 1, 10, Direction.WEST);
        ctx.waitTicks(5);
        JsonArray two = fileNodes(ctx).get(0).getAsJsonObject().getAsJsonArray("blocks");
        println("dbedit after two right clicks: " + two);
        check(two != null && two.size() == 2, "two right clicks saved " + two + ", expected 2 blocks");
        ctx.getInput().holdKey(options -> options.keyShift);
        boolean sneaking = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> mc.player.isShiftKeyDown()));
        rightClick(ctx, 22, F + 1, 10, Direction.WEST);
        ctx.waitTicks(3);
        ctx.getInput().releaseKey(options -> options.keyShift);
        ctx.waitTicks(5);
        check(sneaking, "shift never registered on the player - the remove check would prove nothing");
        JsonArray one = fileNodes(ctx).get(0).getAsJsonObject().getAsJsonArray("blocks");
        println("dbedit after shift-right-click: " + one);
        check(one != null && one.size() == 1 && one.get(0).equals(two.get(0)),
                "shift-right-click left " + one + ", expected only the first pick " + two.get(0));
        // Picking and removing break nothing (killer560, 2026-10-11; 96-ar-656-dbaddbreak).
        check(!blockAir(ctx, 22, F, 10) && !blockAir(ctx, 22, F + 1, 10), "edit mode broke a picked block");

        // ---- edit mode, AOTV in hand (killer560, 2026-10-06): a real sneaking right click on the floor three blocks
        // away is a normal etherwarp - use_item goes out, the server moves him, and nothing is picked ----
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        tpRel(ctx, 20.5, 14.5, relYawTo(20, 14, 17, 14), pitchTo(20, 14, 17, 14));
        ctx.waitTicks(5);
        long mA = LogTap.mark();
        startSampling(ctx);
        ctx.getInput().holdKey(options -> options.keyShift);
        boolean aotvSneak = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift()));
        boolean aimsBlock = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK);
        ctx.getInput().holdKey(options -> options.keyUse);
        ctx.waitTicks(2);
        ctx.getInput().releaseKey(options -> options.keyUse);
        Vec3 warped = waitLanded(ctx, 17, 14, 40);
        ctx.getInput().releaseKey(options -> options.keyShift);
        ctx.waitTicks(3);
        s = stopSampling(ctx);
        JsonArray afterAotv = fileNodes(ctx).get(0).getAsJsonObject().getAsJsonArray("blocks");
        println("dbedit AOTV in edit mode: sneak " + aotvSneak + ", crosshair on a block " + aimsBlock + ", "
                + countOut(s, "use_item") + " use_item, " + countOut(s, "use_item_on") + " use_item_on, landed " + warped
                + ", blocks " + afterAotv);
        check(aotvSneak, "shift never reached the server - the etherwarp check would prove nothing");
        check(aimsBlock, "the AOTV click was not aimed at a block in reach - it would not pass edit mode's block hook");
        // Aimed at a block in reach the click goes out as use_item_on (the sim etherwarps on it, as Hypixel does) and/or
        // use_item; before this change edit mode's block hook answered FAIL and neither left the client.
        check(countOut(s, "use_item") + countOut(s, "use_item_on") >= 1,
                "edit mode swallowed the AOTV right click (no use_item / use_item_on)");
        check(warped != null, "the AOTV right click in edit mode did not etherwarp him to (17,14) (at " + relPos(ctx) + ")");
        check(afterAotv != null && afterAotv.size() == 1, "the AOTV right click picked a block: " + afterAotv);

        // ---- edit mode, Hyperion in hand: a left click is a normal left click (swings) ----
        giveSlot(ctx, 4, "HYPERION");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
        // The control's breaker click above broke this stone (the sim puts it back only after 10 s).
        setBlocks(ctx, Map.of(new int[]{22, F + 1, 14}, Blocks.STONE.defaultBlockState()));
        tpRel(ctx, 20.5, 14.5, -90f, 0f);
        ctx.waitTicks(5);
        check(aimedAt(ctx, 22, F + 1, 14), "the Hyperion left click is not aimed at its stone");
        startSampling(ctx);
        leftClick(ctx, 3);
        ctx.waitTicks(5);
        s = stopSampling(ctx);
        println("dbedit Hyperion in edit mode: " + countOut(s, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(s, "player_action")
                + " player_action");
        check(countOut(s, dev.testkit.compat.McPackets.swingId()) >= 1, "a Hyperion left click in edit mode did not swing");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        tpRel(ctx, 20.5, 10.5, -90f, 0f);
        ctx.waitTicks(5);

        // ---- Breaker Block Display x Style: each combination takes its own draw path ----
        try {
            for (String display : new String[]{"HIGHLIGHT", "WAYPOINT"}) {
                for (String style : new String[]{"OUTLINE", "FILL", "FILLED_OUTLINE"}) {
                    setBreakerDisplay(ctx, display, style);
                    String want = display.toLowerCase(java.util.Locale.ROOT) + "/" + style + " 1 drawn";
                    boolean drew = waitFor(ctx, 40, () -> want.equals(ctx.computeOnClient(mc ->
                            (String) ModUnderTest.staticCall(AR_RENDERER, "lastBreakerDraw"))));
                    String got = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AR_RENDERER, "lastBreakerDraw"));
                    println("dbedit draw " + display + "/" + style + ": " + got);
                    check(drew, "Breaker Block Display " + display + " / " + style + " drew '" + got + "', expected '"
                            + want + "'");
                }
            }
        } finally {
            setBreakerDisplay(ctx, "HIGHLIGHT", "FILLED_OUTLINE");
        }

        // ---- edit mode off: left click swings again (the key was let go, not left stuck) ----
        cmd(ctx, "/ar edit db");
        ctx.waitTicks(3);
        check(!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")),
                "edit mode did not turn off");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        tpRel(ctx, 20.5, 14.5, -90f, 0f);
        ctx.waitTicks(5);
        startSampling(ctx);
        leftClick(ctx, 3);
        ctx.waitTicks(5);
        s = stopSampling(ctx);
        println("dbedit after edit mode: " + countOut(s, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(s, "player_action")
                + " player_action");
        check(countOut(s, dev.testkit.compat.McPackets.swingId()) + countOut(s, "player_action") >= 1, "a left click after edit mode sent nothing");
    }

    private static boolean aimedAt(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                && b.getBlockPos().equals(real(ModUnderTest.staticCall(FRAME, "current"), x, y, z)));
    }

    private static void setBreakerDisplay(ClientGameTestContext ctx, String display, String style) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.call(cfg, "setBreakerDisplay", new Class<?>[]{enumClass(DX_ENUMS + "$BreakerDisplay")},
                    new Object[]{ModUnderTest.enumValue(DX_ENUMS + "$BreakerDisplay", display)});
            ModUnderTest.call(cfg, "setBreakerStyle", new Class<?>[]{enumClass(DX_ENUMS + "$BreakerStyle")},
                    new Object[]{ModUnderTest.enumValue(DX_ENUMS + "$BreakerStyle", style)});
        });
    }

    /** Every node of the room, as the exact bits of x, y, z, yaw, pitch and landing. Client thread. */
    @SuppressWarnings("unchecked")
    private static String nodeBits(Minecraft mc) {
        StringBuilder sb = new StringBuilder();
        for (Object n : (List<Object>) ModUnderTest.staticCall(FEATURE, "currentRouteNodes")) {
            try {
                Class<?> c = n.getClass();
                sb.append(String.format("[%s %s %s %s/%08x %s/%08x %s %s %s]", c.getField("x").getDouble(n),
                        c.getField("y").getDouble(n), c.getField("z").getDouble(n), c.getField("yaw").getFloat(n),
                        Float.floatToIntBits(c.getField("yaw").getFloat(n)), c.getField("pitch").getFloat(n),
                        Float.floatToIntBits(c.getField("pitch").getFloat(n)), c.getField("landingX").getDouble(n),
                        c.getField("landingY").getDouble(n), c.getField("landingZ").getDouble(n)));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }
        return sb.toString();
    }

    /** /ar edit n: every control on screen and clickable where drawn, await + start through the real buttons, Go To. */
    private static void editorShot(ClientGameTestContext ctx, String what) {
        String name = "node-editor-" + what;
        dev.testkit.harness.Report.screenshot(name, ctx.takeScreenshot(dev.testkit.harness.Report.fileName(name)));
    }

    private void caseScreen(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), node("DUNGEON_BREAKER", 24, 24, 0f, 0f)));
        tpRel(ctx, 4.5, 4.5, 0f, 0f);
        ctx.waitTicks(5);
        openEditor(ctx, 1);
        checkLayout(ctx);
        editorShot(ctx, "etherwarp");
        press(ctx, "Await Secrets");
        ctx.waitTicks(2);
        check(labels(ctx).containsAll(List.of("None", "1", "2", "3", "4")), "the await dropdown did not open 0-4: "
                + labels(ctx));
        checkLayout(ctx);
        editorShot(ctx, "await-open");
        press(ctx, "2");
        ctx.waitTicks(2);
        check(labels(ctx).stream().anyMatch(l -> l.startsWith("Await Secrets: 2")), "the await label did not change");
        press(ctx, "Start Node");
        ctx.waitTicks(2);
        press(ctx, "Back");
        ctx.waitTicks(3);
        check(ctx.computeOnClient(mc -> McCompat.screen(mc) == null), "Back did not close the editor");
        JsonObject n1 = fileNodes(ctx).get(0).getAsJsonObject();
        check(!n1.has("start") && n1.has("awaitEnabled") && n1.get("amount").getAsInt() == 2,
                "node 1 after Save: " + n1);
        check(!n1.has("start") && n1.has("awaitEnabled"), "start and await were not saved as they were clicked: " + n1);
        cmd(ctx, "/ar undo");
        cmd(ctx, "/ar undo");
        n1 = fileNodes(ctx).get(0).getAsJsonObject();
        check(n1.has("start") && !n1.has("awaitEnabled"), "/ar undo twice did not revert both edits: " + n1);
        // Go To node #2 across the arena: the Interactive Map's warp, then edit mode, nothing fired.
        openEditor(ctx, 2);
        editorShot(ctx, "breaker");
        press(ctx, "Start Node");
        long m = LogTap.mark();
        Vec3 from = relPos(ctx);
        press(ctx, "Go To");
        boolean edit = waitFor(ctx, 400, () -> ctx.computeOnClient(mc ->
                (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")));
        Vec3 to = relPos(ctx);
        println("Go To: " + from + " -> " + to);
        check(edit, "Go To never turned edit mode on (at " + to + ")");
        check(to.distanceTo(new Vec3(24.5, F, 24.5)) < 2.0, "Go To did not bring him to node #2: " + to);
        check(logHas(m, "[Path]"), "Go To did not use the Interactive Map's planner");
        check(!logHas(m, "Node #2 DUNGEON_BREAKER acted"), "node #2 fired under him on arrival");
        check(fileNodes(ctx).get(1).getAsJsonObject().has("start"), "Go To's Save did not save the start toggle");
        cmd(ctx, "/ar edit db");
        ctx.waitTicks(3);
        check(!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")),
                "edit mode did not turn off");
        ctx.waitTicks(20);
        check(!logHas(m, "Node #2 DUNGEON_BREAKER acted"), "node #2 fired once edit mode went off while he stood in it");
    }

    /**
     * Path nodes: two added by command, planned ONCE by the floor planner and saved; replays do not plan; the
     * landing is the second node's block; await + start on #1 through the editor; a boom stacked on #1's tile fires
     * before the path; editing #2 re-plans; a missing hop block holds the warp.
     */
    private void casePath(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, true);   // with the dividing wall, so the path needs more than one warp
        giveHotbar(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        try {
            int plans0 = plans(ctx);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(4);
            long m = LogTap.mark();
            cmd(ctx, "/ar add path");
            ctx.waitTicks(5);
            check(logHas(m, "has no later path node"), "a lone path node did not say it has no partner");
            tpRel(ctx, 24.5, 10.5, 0f, 0f);
            ctx.waitTicks(4);
            cmd(ctx, "/ar add path");
            boolean planned = waitFor(ctx, 400, () -> logHas(m, "planned by the floor planner"));
            check(planned, "adding the second path node did not plan the pair");
            check(logHas(m, "[Path]"), "the pair was not planned by the Interactive Map's floor planner");
            check(plans(ctx) == plans0 + 1, "planned " + (plans(ctx) - plans0) + " times, expected once");
            JsonObject p1 = fileNodes(ctx).get(0).getAsJsonObject();
            check(p1.has("hops") && p1.getAsJsonArray("hops").size() >= 2,
                    "the saved path has no / one warp across the wall: " + p1);
            int hops = p1.has("hops") ? p1.getAsJsonArray("hops").size() : 0;
            println("path: " + hops + " warp(s) saved");
            // ---- two replays, no planning ----
            for (int run = 1; run <= 2; run++) {
                tpRel(ctx, 4.5, 20.5, 0f, 0f);
                ctx.waitTicks(10);
                startSampling(ctx);
                long mr = LogTap.mark();
                tpRel(ctx, 6.5, 20.5, 0f, 0f);
                Vec3 l = waitLanded(ctx, 24, 10, 200);
                List<Sample> s = stopSampling(ctx);
                check(l != null, "replay " + run + " did not land on path #2's block (at " + relPos(ctx) + ")");
                check(useTicks(s).size() == hops, "replay " + run + " sent " + useTicks(s).size() + " warps, saved " + hops);
                check(!logHas(mr, "planning with the Interactive Map"), "replay " + run + " planned again");
                check(logHas(mr, "flying " + hops + " saved warp(s)"), "replay " + run + " did not fly the saved warps");
                for (Sample x : s) {
                    if (!useTicks(s).isEmpty() && x.tick() >= useTicks(s).get(0).tick()
                            && x.tick() <= useTicks(s).get(useTicks(s).size() - 1).tick()) {
                        check(x.shift(), "shift up between two path warps on tick " + x.tick());
                    }
                }
                check(waitFor(ctx, 40, () -> logHas(mr, "(path arrival)")), "the arrival node #2 did not fire");
            }
            check(plans(ctx) == plans0 + 1, "a replay ran the planner");
            // ---- await:1 and start on #1 through the editor ----
            tpRel(ctx, 4.5, 20.5, 0f, 0f);
            ctx.waitTicks(4);
            openEditor(ctx, 1);
            check(labels(ctx).stream().anyMatch(l -> l.startsWith("Re-plan Path")), "no Re-plan Path button");
            press(ctx, "Await Secrets");
            ctx.waitTicks(2);
            press(ctx, "1");
            ctx.waitTicks(2);
            press(ctx, "Start Node");
            ctx.waitTicks(2);
            press(ctx, "Back");
            ctx.waitTicks(5);
            check(plans(ctx) == plans0 + 1, "saving await/start re-planned an unmoved pair");
            setBlocks(ctx, Map.of(new int[]{4, F, 22}, Blocks.CHEST.defaultBlockState()));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
            startSampling(ctx);
            long ma = LogTap.mark();
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(40);
            check(useTicks(stopSampling(ctx)).isEmpty(), "the path flew before its await:1 was met");
            check(logHas(ma, "armed node #1 (PATH, start)"), "the start path node did not arm");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));   // an empty hand opens the chest
            ctx.waitTicks(2);
            rightClick(ctx, 4, F, 22, Direction.UP);
            waitFor(ctx, 40, () -> awaitMet(ma));
            ctx.runOnClient(mc -> mc.player.closeContainer());
            check(waitLanded(ctx, 24, 10, 200) != null, "the path did not fly after its await was met");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
            // ---- a boom on #1's tile fires before the path (stack order: boom 2, path 7) ----
            crackedWall(ctx, 6, 17);
            tpRel(ctx, 6.5, 20.5, 180f, 0f);
            ctx.waitTicks(4);
            long mb = LogTap.mark();
            cmd(ctx, "/ar add boom");   // fires the tile's stack: boom, then the path (await 1 again: a chest)
            ctx.waitTicks(10);
            // A NEW chest: the sim counts each chest once, as Hypixel does.
            setBlocks(ctx, Map.of(new int[]{4, F, 18}, Blocks.CHEST.defaultBlockState()));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            ctx.waitTicks(2);
            check(!ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift()), "sneak is held while the await waits");
            rightClick(ctx, 4, F, 18, Direction.UP);
            waitFor(ctx, 40, () -> awaitMet(mb));
            ctx.runOnClient(mc -> mc.player.closeContainer());
            check(waitLanded(ctx, 24, 10, 200) != null, "the boom + path stack did not end on path #2");
            int iBoom = logIndex(mb, "BOOM acted");
            int iPath = logIndex(mb, "PATH: flying");
            check(iBoom >= 0 && iPath > iBoom, "the stack did not fire boom before the path (" + iBoom + ", " + iPath + ")");
            check(blockAir(ctx, 6, F + 1, 18), "the stacked boom broke nothing");
            cmd(ctx, "/ar delete 3");
            ctx.waitTicks(3);
            // Await off again for the rest.
            openEditor(ctx, 1);
            press(ctx, "Await Secrets");
            ctx.waitTicks(2);
            press(ctx, "None");
            ctx.waitTicks(2);
            press(ctx, "Back");
            ctx.waitTicks(3);
            // ---- editing #2 (one block east) re-plans, and the replay lands on the new block ----
            int plansBefore = plans(ctx);
            long me = LogTap.mark();
            openEditor(ctx, 2);
            press(ctx, "X +1");
            ctx.waitTicks(1);
            press(ctx, "Back");
            boolean replanned = waitFor(ctx, 400, () -> logHas(me, "planned by the floor planner"));
            check(replanned && plans(ctx) == plansBefore + 1, "moving path #2 did not re-plan exactly once");
            // Which way is "east" in room terms depends on the rotation; find #2's new relative spot from the file.
            JsonObject p2 = fileNodes(ctx).get(1).getAsJsonObject();
            int nx = (int) Math.floor(p2.get("x").getAsDouble());
            int nz = (int) Math.floor(p2.get("z").getAsDouble());
            tpRel(ctx, 4.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            check(waitLanded(ctx, nx, nz, 200) != null, "after the edit the path did not land on #2's new block ("
                    + nx + "," + nz + "), at " + relPos(ctx));
            check(plans(ctx) == plansBefore + 1, "the replay after the edit planned again");
            waitFor(ctx, 60, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
            // ---- a saved hop's landing block is missing: the path holds ----
            JsonArray hopsArr = fileNodes(ctx).get(0).getAsJsonObject().getAsJsonArray("hops");
            String[] h0 = hopsArr.get(0).getAsString().trim().split("\\s+");
            int bx = Integer.parseInt(h0[5]);
            int by = Integer.parseInt(h0[6]);
            int bz = Integer.parseInt(h0[7]);
            BlockState was = blockState(ctx, bx, by, bz);
            tpRel(ctx, 4.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            setBlocks(ctx, Map.of(new int[]{bx, by, bz}, Blocks.AIR.defaultBlockState()));
            long mw = LogTap.mark();
            startSampling(ctx);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            // Planned round at once since arwarp20-1202 (a second's hold before): never a warp at the missing block itself.
            check(waitLanded(ctx, nx, nz, 200) != null, "the path was not flown round the missing hop block");
            stopSampling(ctx);
            check(logHas(mw, "Waiting for the block"), "no wait message for the missing hop block");
            check(logHas(mw, "missing for"), "the pair was not planned round the missing hop block");
            List<String> lw = LogTap.since(mw);
            int missingAt = -1;
            int firstUse = -1;
            for (int i = 0; i < lw.size(); i++) {
                missingAt = missingAt < 0 && lw.get(i).contains("missing for") ? i : missingAt;
                firstUse = firstUse < 0 && lw.get(i).contains("use sent (#1 PATH") ? i : firstUse;
            }
            check(firstUse > missingAt, "a path warp went out before the pair was planned round the missing block (line "
                    + firstUse + ", planned at line " + missingAt + ")");
            check(lw.stream().noneMatch(l -> l.contains("did not land where it was recorded")),
                    "a path warp of the new plan did not land where it was planned");
            setBlocks(ctx, Map.of(new int[]{bx, by, bz}, was));
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
        }
    }

    /** Record at rotation 0 (commands + a path pair), rebuild the room at 90, and replay onto the same relative blocks. */
    private void caseRotate(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, true);
        giveHotbar(ctx);
        tpRel(ctx, 6.5, 6.5, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
        ctx.waitTicks(4);
        cmd(ctx, "/ar add ew start");
        check(waitLanded(ctx, 14, 6, 60) != null, "recording: the start ew did not land at (14,6)");
        tpRel(ctx, 14.5, 6.5, relYawTo(14, 6, 6, 22), pitchTo(14, 6, 6, 22));
        ctx.waitTicks(4);
        cmd(ctx, "/ar add ew");
        check(waitLanded(ctx, 6, 22, 60) != null, "recording: the second ew did not land at (6,22)");
        tpRel(ctx, 6.5, 20.5, 0f, 0f);
        ctx.waitTicks(4);
        cmd(ctx, "/ar add path");
        tpRel(ctx, 24.5, 10.5, 0f, 0f);
        ctx.waitTicks(4);
        long m = LogTap.mark();
        cmd(ctx, "/ar add path");
        check(waitFor(ctx, 400, () -> logHas(m, "planned by the floor planner")), "recording: the path was not planned");
        int plans = plans(ctx);
        int rot0 = frameRotation(ctx);

        buildRoom(ctx, 90);
        int rot1 = frameRotation(ctx);
        println("frame rotation " + rot0 + " -> " + rot1);
        check(rot0 != rot1, "the rebuilt room has the same rotation - the case tests nothing");
        arena(ctx, true);
        giveHotbar(ctx);
        check(fileNodes(ctx).size() == 4, "the route did not survive the rebuild");
        tpRel(ctx, 4.5, 6.5, 0f, 0f);
        ctx.waitTicks(10);
        tpRel(ctx, 6.5, 6.5, 0f, 0f);
        check(waitLanded(ctx, 14, 6, 80) != null, "rotated: the start ew did not land on relative (14,6), at " + relPos(ctx));
        check(waitLanded(ctx, 6, 22, 80) != null, "rotated: the second ew did not land on relative (6,22), at " + relPos(ctx));
        // The second ew lands on (6,22), one block from path #1 at (6,20) - walk is not ours; place him on it.
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        try {
            tpRel(ctx, 4.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            check(waitLanded(ctx, 24, 10, 200) != null, "rotated: the saved path did not land on relative (24,10), at "
                    + relPos(ctx));
            check(plans(ctx) == plans, "rotated: the saved path was planned again");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
        }
    }

    // ============================================================================================ world

    /** The first 1x1 room in library order with secrets that is not a puzzle/trap/blood/entrance/fairy room. */
    @SuppressWarnings("unchecked")
    // ============================================================================================ 2026-10-05 cases

    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String SIM_MIMIC = "com.killer560.hub.roomsim.SimMimic";

    /** A floor lever (face FLOOR), off. */
    private static BlockState floorLever() {
        return Blocks.LEVER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LeverBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.FLOOR)
                .setValue(net.minecraft.world.level.block.LeverBlock.POWERED, false);
    }

    private static boolean leverOn(ClientGameTestContext ctx, int x, int y, int z) {
        BlockState s = blockState(ctx, x, y, z);
        return s.is(Blocks.LEVER) && s.getValue(net.minecraft.world.level.block.LeverBlock.POWERED);
    }

    /** Pitch from a STANDING eye over block (fx,fz) to a point {@code h} above the floor top at (tx,tz)'s center. */
    private static float standPitch(int fx, int fz, int tx, int tz, double h) {
        double horiz = Math.hypot(tx - fx, tz - fz);
        return (float) Math.toDegrees(Math.atan2(1.62 - h, horiz));
    }

    private static JsonObject handUse(int x, int z, float yaw, float pitch, boolean start, int await) {
        JsonObject o = node("USE_ITEM", x, z, yaw, pitch);
        if (start) {
            o.addProperty("start", true);
        }
        if (await > 0) {
            o.addProperty("awaitEnabled", true);
            o.addProperty("await", "SECRET");
            o.addProperty("amount", await);
        }
        return o;
    }

    static void giveSlot(ClientGameTestContext ctx, int slot, String id) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                sp.getInventory().setItem(slot, id == null ? ItemStack.EMPTY : (ItemStack) ModUnderTest.staticCall(SIM_ITEMS,
                        "build", new Class<?>[]{String.class}, new Object[]{id}));
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(5);
    }

    /** The server opens a three-row "Chest" window on him (a plain container: no distance check, like Hypixel's). */
    private static void openLateWindow(ClientGameTestContext ctx) {
        AtomicReference<Boolean> opened = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                opened.set(sp.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, p) ->
                        net.minecraft.world.inventory.ChestMenu.threeRows(id, inv),
                        net.minecraft.network.chat.Component.literal("Chest"))).isPresent());
            });
        });
        ctx.waitFor(mc -> opened.get() != null, 200);
        check(Boolean.TRUE.equals(opened.get()), "the server could not open the late chest window");
    }

    /** Steps off (2 blocks -z), then onto the start node at (x,z): true once the route has started. */
    static boolean arm(ClientGameTestContext ctx, int x, int z, float yaw, float pitch) {
        if (!keepRunMemory) {
            // Each arm is its own run unless a run-memory case says otherwise: the mod remembers a met await for the rest
            // of a run (RouteRunMemory), and the cases re-arm one node with a different secret each time.
            forgetRunMemory(ctx);
        }
        tpRel(ctx, x + 0.5, z - 1.5, yaw, pitch);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        tpRel(ctx, x + 0.5, z + 0.5, yaw, pitch);
        return waitFor(ctx, 40, () -> logHas(m, "Started \""));
    }

    /** No secret bat - pending or alive - from an earlier case: one hit beside his made run 1 read "2 kill(s)" (1015a). */
    static void clearSecretBats(ClientGameTestContext ctx) {
        serverRun(ctx, (server, sp) -> {
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSecretItems", "reset");
            List<net.minecraft.world.entity.Entity> bats = new java.util.ArrayList<>();
            for (var e : server.overworld().getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.ambient.Bat) {
                    bats.add(e);
                }
            }
            bats.forEach(net.minecraft.world.entity.Entity::discard);
        });
        ctx.waitTicks(2);
    }

    static boolean running(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
    }

    static void stopRoute(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
        });
        ctx.waitTicks(3);
    }

    static void serverRun(ClientGameTestContext ctx, java.util.function.BiConsumer<net.minecraft.server.MinecraftServer,
            net.minecraft.server.level.ServerPlayer> task) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                try {
                    task.accept(server, server.getPlayerList().getPlayer(uuid));
                } finally {
                    done.set(true);
                }
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(2);
    }

    static BlockPos realNow(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), x, y, z));
    }

    static void spawnBatAt(ClientGameTestContext ctx, int x, int y, int z) {
        BlockPos p = realNow(ctx, x, y, z);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "spawn",
                new Class<?>[]{Minecraft.class, BlockPos.class, enumClass(SIM_MOBS + "$Kind")},
                new Object[]{mc, p, ModUnderTest.enumValue(SIM_MOBS + "$Kind", "BAT")}));
    }

    private static Class<?> enumClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    static void setArEnum(ClientGameTestContext ctx, String setter, String enumName, String constant) {
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), setter,
                new Class<?>[]{enumClass(AR_CONFIG + "$" + enumName)},
                new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$" + enumName, constant)}));
    }

    private static int countOut(List<Sample> s, String packet) {
        int n = 0;
        for (Sample x : s) {
            n += (int) x.out().stream().filter(packet::equals).count();
        }
        return n;
    }

    /**
     * Empty-hand use nodes: a start node aimed at a floor lever flips it on its firing tick (an empty slot selected,
     * use_item_on and no use_item); one aimed at a secret chest opens it and the sim counts the secret; one with
     * nothing in reach stops with "nothing to click"; recording an empty-hand lever click makes such a node.
     */
    private void caseInteract(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        // ---- the lever ----
        setBlocks(ctx, Map.of(new int[]{10, F, 12}, floorLever()));
        check(!leverOn(ctx, 10, F, 12), "the test lever did not start off: " + blockState(ctx, 10, F, 12));
        float lp = standPitch(10, 10, 10, 12, 0.1);
        writeRoute(ctx, List.of(handUse(10, 10, 0f, lp, true, 0)));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));   // the AOTV: the node must pick slot 4 (empty)
        ctx.waitTicks(3);
        tpRel(ctx, 10.5, 8.5, 0f, lp);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        startSampling(ctx);
        tpRel(ctx, 10.5, 10.5, 0f, lp);
        boolean flipped = waitFor(ctx, 30, () -> leverOn(ctx, 10, F, 12));
        List<Sample> s = stopSampling(ctx);
        check(flipped, "the empty-hand start node did not flip the lever (" + blockState(ctx, 10, F, 12) + ")");
        check(logHas(m, "USE_ITEM acted 0 tick(s) after firing") && logHas(m, "empty hand: clicked"),
                "the empty-hand use did not act on its firing tick");
        check(countOut(s, "use_item") == 0, "an empty-hand use sent " + countOut(s, "use_item") + " use_item packet(s)");
        check(countOut(s, "use_item_on") >= 1, "an empty-hand use sent no use_item_on");
        int sel = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
        check(sel == 3, "the empty-hand use clicked from slot " + (sel + 1) + ", not the empty slot 4");
        println("lever flipped by the empty-hand node; slot " + (sel + 1));

        // ---- a secret chest, no await ----
        setBlocks(ctx, Map.of(new int[]{16, F, 12}, Blocks.CHEST.defaultBlockState()));
        float cp = standPitch(16, 10, 16, 12, 0.44);
        writeRoute(ctx, List.of(handUse(16, 10, 0f, cp, true, 0)));
        int before = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound"));
        check(arm(ctx, 16, 10, 0f, cp), "the chest node's route did not start");
        boolean counted = waitFor(ctx, 40, () -> ctx.computeOnClient(mc ->
                (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound")) > before);
        check(counted, "the empty-hand node's chest click was not counted as a secret by the sim");
        ctx.runOnClient(mc -> mc.player.closeContainer());
        ctx.waitTicks(5);

        // ---- nothing in reach ----
        writeRoute(ctx, List.of(handUse(10, 20, 0f, -80f, true, 0)));
        long m3 = LogTap.mark();
        check(arm(ctx, 10, 20, 0f, -80f), "the no-target node's route did not start");
        check(waitFor(ctx, 20, () -> logHas(m3, "nothing to click")), "a use node with no block in sight did not stop "
                + "with \"nothing to click\"");

        // ---- recording an empty-hand lever click ----
        resetRoutes(ctx);
        setBlocks(ctx, Map.of(new int[]{10, F, 12}, floorLever()));
        tpRel(ctx, 10.5, 10.5, 0f, lp);
        ctx.waitTicks(5);
        cmd(ctx, "/ar start record");
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            mc.player.setYRot(lookYaw);
            mc.player.setXRot(lookPitch);
            mc.player.getInventory().setSelectedSlot(3);
        });
        ctx.waitTicks(2);
        ctx.getInput().holdKey(options -> options.keyUse);
        ctx.waitTicks(2);
        ctx.getInput().releaseKey(options -> options.keyUse);
        ctx.waitTicks(5);
        boolean recFlip = leverOn(ctx, 10, F, 12);
        cmd(ctx, "/ar stop record");
        ctx.waitTicks(5);
        JsonArray nodes = fileNodes(ctx);
        JsonObject use = null;
        for (JsonElement e : nodes) {
            if ("USE_ITEM".equals(e.getAsJsonObject().get("type").getAsString())) {
                use = e.getAsJsonObject();
            }
        }
        check(recFlip, "the recorded right click did not flip the lever (" + blockState(ctx, 10, F, 12) + ")");
        check(use != null, "recording an empty-hand lever click made no use node: " + nodes);
        check(!use.has("item") || use.get("item").getAsString().isEmpty(), "the recorded use node has an item: " + use);
        println("recorded: " + use);
    }

    /**
     * awaitbat-1202 (his Pipes #13, 2026-12-02): an await:1 on a node whose secret Secret Aura has picked (its click held
     * while the body turns) was met by a bat spawning the tick after, and the route warped off before the click went.
     * race: the aura has the chest picked but sneak-paused when the bat meets the await; the chest's click must be
     * counted BEFORE the await is met. Otherwise (bat only / nothing pending): no chest in the room, the bat meets the
     * await within 3 ticks - no wait is added when nothing is pending.
     */
    private void caseAwaitBat(ClientGameTestContext ctx, boolean race) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        clearSecretBats(ctx);
        try {
            writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            check(arm(ctx, 12, 12, 0f, 80f), "the route did not start");
            ctx.waitTicks(5);
            // The aura goes on and the chest appears only now, behind the stand, so its click is not answered before the
            // route starts and has to turn the body first (the aura's "click held" line).
            long m = LogTap.mark();
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setAuraCooldownMs", 100);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);
            });
            boolean spawned = false;
            if (race) {
                // Sneak-paused (not seen before 'active': a gated aura logs nothing): the aura keeps the chest picked and in
                // reach while its click waits, so the bat always meets the await first. No tick race in the test.
                for (int i = 0; i < 60 && !logHas(m, "[SecretAura] active"); i++) {
                    ctx.waitTicks(1);
                }
                check(logHas(m, "[SecretAura] active"), "premise: Secret Aura never became active");
                ctx.runOnClient(mc -> {
                    Object cfg = ModUnderTest.config(CHEAT_CFG);
                    ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", true);
                    ModUnderTest.set(cfg, "setAuraNoRotate", true);
                });
                ctx.getInput().holdKey(o -> o.keyShift);
                ctx.waitTicks(3);
                setBlocks(ctx, Map.of(new int[]{12, F, 11}, Blocks.CHEST.defaultBlockState()));
                ctx.waitTicks(3);
                check(!logHas(m, "secret signal: chest"), "premise: the sneak-paused aura clicked the chest");
                check(!logHas(m, "secrets met"), "premise: the await was met before the bat");
                Object taking = ctx.computeOnClient(mc -> {
                    String aura = "com.killer560.hub.cheatutils.SecretAuraFeature";
                    try {
                        return ModUnderTest.staticCall(aura, "takingInReach", new Class<?>[]{Minecraft.class},
                                new Object[]{mc});
                    } catch (AssertionError before1223) {
                        return ModUnderTest.staticCall(aura, "takingInReach", new Class<?>[]{Minecraft.class, boolean.class},
                                new Object[]{mc, false});
                    }
                });
                check(taking != null, "premise: Secret Aura has no secret picked in reach while sneak-paused");
                spawnBatAt(ctx, 12, F - 1, 17);
                spawned = true;
            }
            boolean sneaking = race;
            int sinceBat = -1;
            for (int i = 0; i < 80 && !logHas(m, "secrets met"); i++) {
                if (sneaking && logHas(m, "holding up to")) {
                    // The hold began: let the aura's click go inside it.
                    ctx.getInput().releaseKey(o -> o.keyShift);
                    sneaking = false;
                }
                if (!spawned && (race || i >= 6)) {
                    spawnBatAt(ctx, 12, F - 1, 17);
                    spawned = true;
                }
                if (spawned) {
                    sinceBat++;
                }
                ctx.waitTicks(1);
            }
            ctx.waitTicks(3);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") || l.contains("[SecretAura]") || l.contains("click held")) {
                    println("awaitbat log: " + l);
                }
            }
            check(spawned, race ? "premise: Secret Aura never held a click on the chest (no 'click held' line)"
                    : "the bat was never spawned");
            int met = logIndex(m, "secrets met");
            check(met >= 0, "the await was never met");
            if (race) {
                int chest = logIndex(m, "secret signal: chest");
                check(chest >= 0 && chest < met, "the await was met before the aura's chest click was counted (chest line "
                        + chest + ", met line " + met + ") - the route would have left the chest");
            } else {
                println("awaitbat: met " + sinceBat + " tick(s) after the bat spawned");
                check(sinceBat <= 3, "a bat-only await with nothing pending took " + sinceBat + " ticks to be met");
                check(!logHas(m, "holding up to"), "the await held with no secret pending");
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraCooldownMs", 150);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraPauseWhileSneaking", true);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraNoRotate", false);
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
            });
            ctx.getInput().releaseKey(o -> o.keyShift);
            stopRoute(ctx);
            clearSecretBats(ctx);
            setBlocks(ctx, Map.of(new int[]{12, F, 11}, Blocks.AIR.defaultBlockState()));
        }
    }

    /** One await sub-run: arm the start node at (12,12), fire {@code event}, and say whether its await:1 was met. */
    private static String awaitRun(ClientGameTestContext ctx, String label, boolean expect, Runnable event) {
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        // Marked before arming: a bat already there meets the await on the route's first tick (batnode-1121).
        long m = LogTap.mark();
        if (!arm(ctx, 12, 12, 0f, 80f)) {
            return label + ": the route did not start";
        }
        ctx.waitTicks(10);
        event.run();
        boolean met = waitFor(ctx, 60, () -> logHas(m, "secrets met"));
        ctx.runOnClient(mc -> mc.player.closeContainer());
        println("await " + label + ": met=" + met + " (expected " + expect + ")");
        stopRoute(ctx);
        return met == expect ? null : label + (expect ? " did not satisfy" : " satisfied") + " await:1";
    }

    /**
     * Await events: the sim's bar rising with no click, a lever toggled by the server ("a teammate"), and a button
     * click do NOT satisfy await:1; our lever / chest / skull click, our own item pickup and a secret bat appearing
     * 5 blocks away each do; a bat 10 blocks away does not; one already there does (batnode-1121).
     */
    private void caseAwait(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        BlockState button = Blocks.STONE_BUTTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.ButtonBlock.FACE,
                        net.minecraft.world.level.block.state.properties.AttachFace.FLOOR);
        setBlocks(ctx, Map.of(new int[]{14, F, 13}, floorLever(), new int[]{10, F, 13}, floorLever(),
                new int[]{14, F, 11}, button, new int[]{10, F, 11}, Blocks.CHEST.defaultBlockState(),
                new int[]{11, F, 14}, Blocks.PLAYER_HEAD.defaultBlockState()));
        // The node's own action: an empty-hand click straight down at the floor - harmless.
        writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
        BlockPos lever2 = realNow(ctx, 10, F, 13);
        List<String> wrong = new ArrayList<>();
        java.util.function.Consumer<String> note = r -> {
            if (r != null) {
                wrong.add(r);
            }
        };
        note.accept(awaitRun(ctx, "sim bar rise with no click", false, () -> ctx.runOnClient(mc ->
                ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{BlockPos.class},
                        new Object[]{mc.player.blockPosition()}))));
        note.accept(awaitRun(ctx, "a lever toggled by the server (a teammate)", false, () -> serverRun(ctx,
                (server, sp) -> server.overworld().setBlockAndUpdate(lever2, server.overworld().getBlockState(lever2)
                        .cycle(net.minecraft.world.level.block.LeverBlock.POWERED)))));
        note.accept(awaitRun(ctx, "our button click", false, () -> rightClick(ctx, 14, F, 11, Direction.UP)));
        note.accept(awaitRun(ctx, "our lever click", true, () -> rightClick(ctx, 14, F, 13, Direction.UP)));
        // Before the chest click, and with earlier chest clicks forgotten: an item made after his click on a chest within
        // 4.5 blocks is that chest's drop, no secret (mod 8a39696d), and this item appears 2.3 blocks from that chest.
        note.accept(awaitRun(ctx, "our own item pickup", true, () -> {
            forgetChestClicks(ctx);
            serverRun(ctx, (server, sp) -> {
            var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), sp.getX(), sp.getY() + 0.2,
                    sp.getZ(), secretDrop(net.minecraft.world.item.Items.BONE));
            item.setNoPickUpDelay();
            server.overworld().addFreshEntity(item);
            });
        }));
        long plainMark = LogTap.mark();
        note.accept(awaitRun(ctx, "our own pickup of a plain bone (no dungeon secret item)", false, () -> serverRun(ctx,
                (server, sp) -> {
            var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), sp.getX(), sp.getY() + 0.2,
                    sp.getZ(), new ItemStack(net.minecraft.world.item.Items.BONE));
            item.setNoPickUpDelay();
            server.overworld().addFreshEntity(item);
        })));
        if (!logHas(plainMark, "picked up by you is no secret")) {
            wrong.add("the plain bone was never picked up (no 'is no secret' line) - its row proves nothing");
        }
        note.accept(awaitRun(ctx, "our chest click", true, () -> rightClick(ctx, 10, F, 11, Direction.UP)));
        note.accept(awaitRun(ctx, "our skull click", true, () -> rightClick(ctx, 11, F, 14, Direction.UP)));
        note.accept(awaitRun(ctx, "a secret bat 5 blocks away", true, () -> spawnBatAt(ctx, 12, F - 1, 17)));
        clearSecretBats(ctx);
        note.accept(awaitRun(ctx, "a secret bat 13 blocks away", false, () -> spawnBatAt(ctx, 12, F - 1, 25)));
        clearSecretBats(ctx);
        spawnBatAt(ctx, 15, F - 1, 12);
        ctx.waitTicks(30);
        note.accept(awaitRun(ctx, "a bat already there (batnode-1121)", true, () -> { }));
        // ar-confirm-1129 (his Water, 2026-11-29): the secret bat killed with no route running (Auto Clear's Implosion) is a
        // secret the await can no longer get; the old jar stood on it until the nothing-in-reach let-go, 51 ticks.
        clearSecretBats(ctx);
        forgetRunMemory(ctx);
        spawnBatAt(ctx, 15, F - 1, 12);
        ctx.waitTicks(30);
        long killMark = LogTap.mark();
        serverRun(ctx, (server, sp) -> {
            List<net.minecraft.world.entity.ambient.Bat> bats = new ArrayList<>();
            for (var e : server.overworld().getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.ambient.Bat b) {
                    bats.add(b);
                }
            }
            bats.forEach(b -> b.hurtServer(server.overworld(), server.overworld().damageSources().playerAttack(sp), 1000f));
        });
        boolean remembered = waitFor(ctx, 40, () -> logHas(killMark, "before the route"));
        ctx.waitTicks(30); // the body is gone
        boolean gone = ctx.computeOnClient(mc -> {
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.ambient.Bat) {
                    return false;
                }
            }
            return true;
        });
        if (!gone) {
            wrong.add("the bat was not killed before the route (still in the world) - its rows prove nothing");
        }
        keepRunMemory = true;
        try {
            note.accept(awaitRun(ctx, "a secret bat killed before the route (ar-confirm-1129)", true, () -> { }));
        } finally {
            keepRunMemory = false;
        }
        if (!remembered) {
            wrong.add("the bat killed with no route running was never remembered (no 'before the route' line)");
        }
        note.accept(awaitRun(ctx, "a new run after that kill (control: nothing remembered)", false, () -> { }));
        clearSecretBats(ctx);
        check(wrong.isEmpty(), String.join("; ", wrong));
    }

    /** A real left click through the game's input (Fabric TestInput -> MouseHandler -> the attack KeyMapping), held
     *  {@code ticks} ticks, as his mouse sends it. */
    private static void leftClick(ClientGameTestContext ctx, int ticks) {
        ctx.getInput().holdKey(options -> options.keyAttack);
        ctx.waitTicks(ticks);
        ctx.getInput().releaseKey(options -> options.keyAttack);
    }

    /**
     * killer560, 2026-10-06: "if I left click while on an await node then it should perform the teleport even if it
     * didn't grab a secret yet". Control first: with no route running the same real left click on the floor sends a
     * swing (so the counter can see one). Then an await:1 etherwarp start node waits with no secret - nothing goes
     * out - and a real left click fires its warp: exactly one use, no swing and no dig anywhere in the window, and the
     * log says the click (not a secret) met the await.
     */
    private void caseAwaitSkip(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        // ---- control: no route, the same click is a vanilla left click ----
        tpRel(ctx, 10.5, 10.5, 0f, 80f);
        ctx.waitTicks(5);
        startSampling(ctx);
        leftClick(ctx, 3);
        ctx.waitTicks(5);
        List<Sample> control = stopSampling(ctx);
        int ctlSwing = countOut(control, dev.testkit.compat.McPackets.swingId());
        int ctlDig = countOut(control, "player_action");
        println("awaitskip control: a left click with no route sent " + ctlSwing + " swing, " + ctlDig + " player_action");
        check(ctlSwing >= 1, "the control left click sent no swing - the click never reached the game, so a clean "
                + "window below would prove nothing");

        // ---- the await node ----
        JsonObject w = ew(6, 6, 14, 6, true);
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        writeRoute(ctx, List.of(w));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        // He looks down at the floor, so a vanilla left click would hit a block (swing + START_DESTROY_BLOCK).
        check(arm(ctx, 6, 6, relYawTo(6, 6, 14, 6), 80f), "the await route did not start");
        long m = LogTap.mark();
        startSampling(ctx);
        ctx.waitTicks(30);
        check(running(ctx), "the route is not running while it waits on its await");
        check(useTicks(stopSampling(ctx)).isEmpty(), "a use went out while the node waited on its await (no secret yet)");
        check(waitLanded(ctx, 14, 6, 1) == null, "he warped before any secret or click");
        check(!logHas(m, "secrets met"), "the await was met with no secret");

        // ---- attacks and digs the MOD sends are not his clicks: they must not skip it ----
        // A still pig 2 blocks to his side (a vanilla mob: no secret, no bat), then a dig, a swing and an attack on the
        // pig made the way Breaker Aura / Secret Aura / Auto Clear make them - straight through the game mode.
        BlockPos pigAt = realNow(ctx, 6, F, 8);
        AtomicReference<java.util.UUID> pigId = new AtomicReference<>();
        serverRun(ctx, (server, sp) -> {
            var pig = dev.testkit.compat.McEntities.PIG.create(server.overworld(),
                    net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            pig.setPos(pigAt.getX() + 0.5, pigAt.getY(), pigAt.getZ() + 0.5);
            pig.setNoAi(true);
            dev.testkit.compat.McEntities.setInvulnerable(pig, true);
            server.overworld().addFreshEntity(pig);
            pigId.set(pig.getUUID());
        });
        check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> pigOnClient(mc, pigId.get()) != null)),
                "the pig never reached the client - the mob cases below would prove nothing");
        BlockPos floorAhead = realNow(ctx, 7, F - 1, 6);
        startSampling(ctx);
        ctx.runOnClient(mc -> {
            mc.gameMode.startDestroyBlock(floorAhead, Direction.UP);
            mc.gameMode.stopDestroyBlock();
            dev.testkit.compat.McCompat.swingArm(mc.player);
            mc.gameMode.attack(mc.player, pigOnClient(mc, pigId.get()));
        });
        ctx.waitTicks(20);
        List<Sample> modSent = stopSampling(ctx);
        println("awaitskip mod-sent: " + countOut(modSent, "player_action") + " player_action, "
                + countOut(modSent, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(modSent, "attack") + " attack");
        check(countOut(modSent, "attack") >= 1 && countOut(modSent, dev.testkit.compat.McPackets.swingId()) >= 1,
                "the mod-style attack sent nothing - 'it did not skip' below would prove nothing");
        check(!logHas(m, "left click skipped"), "an attack the mod sent (not his click) skipped the await");
        check(useTicks(modSent).isEmpty() && waitLanded(ctx, 14, 6, 1) == null,
                "the node fired after a mod-sent attack, with no click of his");

        // ---- his click with the pig under the crosshair still skips ----
        ctx.runOnClient(mc -> {
            var pig = pigOnClient(mc, pigId.get());
            Vec3 eye = mc.player.getEyePosition();
            Vec3 d = pig.getBoundingBox().getCenter().subtract(eye);
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
            mc.player.setXRot((float) Math.toDegrees(Math.atan2(-d.y, Math.hypot(d.x, d.z))));
        });
        ctx.waitTicks(3);
        boolean onPig = ctx.computeOnClient(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult e
                && e.getEntity().getUUID().equals(pigId.get()));
        check(onPig, "the pig is not under the crosshair - the mob case would prove nothing");

        startSampling(ctx);
        leftClick(ctx, 3);
        Vec3 landed = waitLanded(ctx, 14, 6, 60);
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        StringBuilder trace = new StringBuilder();
        for (Sample x : s) {
            if (!x.out().isEmpty()) {
                trace.append(String.format(" | t%d %s", x.tick(), x.out()));
            }
        }
        println("awaitskip window:" + trace);
        check(logHas(m, "left click skipped the await"), "the left click did not skip the await (log)");
        check(landed != null, "the left click did not fire the etherwarp (at " + relPos(ctx) + ")");
        check(useTicks(s).size() == 1, "the skip sent " + useTicks(s).size() + " use_item packet(s), expected 1");
        // The etherwarp's own use swings the hand (a use that succeeds client-side does, here the sim's ability hook), in
        // the use's tick. Any other swing is the left click getting through.
        check(strayClickSwings(s) == 0, "the swallowed left click still sent " + strayClickSwings(s)
                + " swing(s) of its own:" + trace);
        check(countOut(s, "player_action") == 0, "the swallowed left click still sent " + countOut(s, "player_action")
                + " player_action (dig) packet(s):" + trace);
        check(countOut(s, "attack") == 0 && countOut(s, "interact") == 0, "the swallowed left click still hit the pig:"
                + trace);
        check(logHas(m, "(0/1 secrets)"), "the skip line does not say no secret was got");
        stopRoute(ctx);
        serverRun(ctx, (server, sp) -> {
            var e = server.overworld().getEntity(pigId.get());
            if (e != null) {
                e.discard();
            }
        });

        // ---- a crypt node's wait for its kill: his left click ends it too ----
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                new Class<?>[]{int.class}, new Object[]{200}));
        try {
            writeRoute(ctx, List.of(cryptNode(10, 20, 0f, 0f, true, 0)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 10.5, 16.5, 0f, 0f);
            ctx.waitTicks(10);
            long mc0 = LogTap.mark();
            tpRel(ctx, 10.5, 20.5, 0f, 0f);
            check(waitFor(ctx, 60, () -> logHas(mc0, "holding use")), "the crypt node never started holding use");
            ctx.waitTicks(10);
            check(!logHas(mc0, "moving on"), "the crypt node moved on before the click");
            leftClick(ctx, 3);
            boolean skipped = waitFor(ctx, 10, () -> logHas(mc0, "left click skipped the kill wait"));
            ctx.waitTicks(3);
            boolean useUp = ctx.computeOnClient(mc -> !mc.options.keyUse.isDown());
            // Vanilla's right click on the floor with the Hyperion is two packets on Hypixel (the block, then the use,
            // which pairs it). The sim's ability hook once ended it after the block half, so util/RightClick held that
            // click unpaired for good and 96-ar-chain, run next, waited a tick at every corner (mod ar-merge-regress-1015).
            boolean pairedUp = ctx.computeOnClient(mc -> !(Boolean) dev.testkit.gametest.mod.Mod.staticField("util.RightClick",
                    "unpaired"));
            println("awaitskip crypt: skipped=" + skipped + ", use key up=" + useUp + ", every click paired=" + pairedUp);
            check(skipped, "his left click did not end the crypt node's wait for a kill");
            check(useUp, "the crypt node left the use key held after the skip");
            check(pairedUp, "the crypt node's Hyperion right clicks on the floor left a block click unpaired - vanilla's "
                    + "right click sent the block half without its use half");
            check(!logHas(mc0, "up, moving on"), "the crypt node ran out its attack time instead of being skipped");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
            stopRoute(ctx);
        }
    }

    /** Swings beyond one per use_item in the same tick: a use that succeeds client-side swings the hand itself. */
    private static int strayClickSwings(List<Sample> s) {
        int stray = 0;
        for (Sample x : s) {
            long swings = x.out().stream().filter(dev.testkit.compat.McPackets.swingId()::equals).count();
            long uses = x.out().stream().filter("use_item"::equals).count();
            stray += (int) Math.max(0, swings - uses);
        }
        return stray;
    }

    private static net.minecraft.world.entity.Entity pigOnClient(Minecraft mc, java.util.UUID id) {
        if (id == null || mc.level == null) {
            return null;
        }
        for (var e : mc.level.entitiesForRendering()) {
            if (id.equals(e.getUUID())) {
                return e;
            }
        }
        return null;
    }

    /**
     * Secret Waypoints, killer560 2026-10-06: "clicking levers doesn't hide them from secret waypoints". Two floor
     * levers in the room are lever waypoints; his click on one hides that one (and keeps it hidden across rebuilds),
     * and leaves the other lever and every other waypoint alone.
     */
    private void caseLeverWaypoint(ClientGameTestContext ctx) {
        String swCfg = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
        String sw = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        Object cfg = ctx.computeOnClient(mc -> ModUnderTest.config(swCfg));
        boolean wasOn = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(cfg, "isEnabled", new Class<?>[]{},
                new Object[]{}));
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            setBlocks(ctx, Map.of(new int[]{18, F, 14}, floorLever(), new int[]{18, F, 18}, floorLever()));
            BlockPos a = realNow(ctx, 18, F, 14);
            BlockPos b = realNow(ctx, 18, F, 18);
            tpRel(ctx, 18.5, 12.5, 0f, 40f);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(sw, "invalidateCache"));
            ctx.waitTicks(10);
            List<BlockPos> before = leverWaypoints(ctx, sw);
            int othersBefore = otherWaypoints(ctx, sw);
            println("leverwp before: levers " + before + ", other waypoints " + othersBefore);
            check(before.contains(a) && before.contains(b), "the two levers are not lever waypoints before any click "
                    + "(found " + before + ", wanted " + a + " and " + b + ") - nothing below would mean anything");
            rightClick(ctx, 18, F, 14, Direction.UP);
            check(leverOn(ctx, 18, F, 14), "the click did not flip lever A - it never reached the game");
            // Past the 1 s cache life, so the lever scan has rebuilt at least once since the click.
            ctx.waitTicks(30);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(sw, "invalidateCache"));
            ctx.waitTicks(5);
            List<BlockPos> after = leverWaypoints(ctx, sw);
            int othersAfter = otherWaypoints(ctx, sw);
            println("leverwp after clicking A: levers " + after + ", other waypoints " + othersAfter);
            check(!after.contains(a), "the clicked lever's waypoint is still drawn: " + after);
            check(after.contains(b), "clicking lever A hid lever B's waypoint: " + after);
            check(othersAfter == othersBefore, "clicking a lever changed the other waypoints: " + othersBefore + " -> "
                    + othersAfter);
            // Clicking it back off is still the same lever: it stays hidden.
            rightClick(ctx, 18, F, 14, Direction.UP);
            ctx.waitTicks(30);
            check(!leverWaypoints(ctx, sw).contains(a), "lever A's waypoint came back after a second click");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", wasOn));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> leverWaypoints(ClientGameTestContext ctx, String sw) {
        return ctx.computeOnClient(mc -> new ArrayList<>((List<BlockPos>) ModUnderTest.staticCall(sw, "cachedPositions",
                new Class<?>[]{String.class}, new Object[]{"LEVER"})));
    }

    @SuppressWarnings("unchecked")
    private static int otherWaypoints(ClientGameTestContext ctx, String sw) {
        int n = 0;
        for (String k : new String[]{"CHEST", "ITEM", "WITHER", "BAT"}) {
            n += ctx.computeOnClient(mc -> ((List<BlockPos>) ModUnderTest.staticCall(sw, "cachedPositions",
                    new Class<?>[]{String.class}, new Object[]{k})).size());
        }
        return n;
    }

    /**
     * 96-ar-1202-breakerdest (evestalls-1202, his Golden Oasis, 17:37:59): the route's last path ends on the tile of its
     * own Dungeon Breaker node, which breaks the very block that path lands on. The planner took the breaker as already
     * done (it is numbered before the pair) and stopped the route with "the planner found no etherwarp path". Such a
     * breaker fires after the arrival, so the pair's plan stamp must not count it; a breaker on another tile still does.
     */
    private void caseBreakerDest(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        JsonArray blocks = new JsonArray();
        blocks.add("14 " + (F - 1) + " 20");
        JsonObject br = node("DUNGEON_BREAKER", 14, 20, 0f, 0f);
        br.add("blocks", blocks);
        JsonObject first = node("PATH", 6, 6, 0f, 0f);
        first.addProperty("start", true);
        List<JsonObject> n = new ArrayList<>();
        n.add(first);                          // #1 pair 1 start
        n.add(br);                             // #2 breaker on the last path's tile
        n.add(node("PATH", 6, 12, 0f, 0f));    // #3 pair 1 end
        n.add(node("PATH", 6, 12, 0f, 0f));    // #4 pair 2 start
        n.add(node("PATH", 14, 20, 0f, 0f));   // #5 pair 2 end, on the breaker's tile
        writeRoute(ctx, n);
        int onDest = ctx.computeOnClient(mc -> breakerStampOf(3));
        check(onDest == 0, "a breaker stacked on the destination tile was counted as already broken (stamp " + onDest + ")");
        n.set(1, node("DUNGEON_BREAKER", 10, 10, 0f, 0f));
        JsonArray other = new JsonArray();
        other.add("10 " + (F - 1) + " 10");
        n.get(1).add("blocks", other);
        writeRoute(ctx, n);
        int elsewhere = ctx.computeOnClient(mc -> breakerStampOf(3));
        check(elsewhere != 0, "control: a breaker on another tile before the pair was not counted (stamp 0)");
        println("breakerdest: stamp on the destination tile " + onDest + ", on another tile " + elsewhere);
    }

    /** {@code RoutePathPlanner.breakerStamp} of the route's node at {@code index}. Client thread. */
    private static int breakerStampOf(int index) {
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        Map<?, ?> routes = (Map<?, ?>) ModUnderTest.call(store, "routes", new Class<?>[]{}, new Object[]{});
        Object route = routes.get(room);
        List<?> nodes = (List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
        return (Integer) ModUnderTest.staticCall(PLANNER, "breakerStamp", new Class<?>[]{route.getClass(),
                nodes.get(index).getClass()}, new Object[]{route, nodes.get(index)});
    }

    /**
     * 96-ar-1102-secrettaken (mod secretfade-1102). killer560, 2026-11-02, after taking a Wither Essence: "i just got this
     * yet it still shows it is there and faded out over a few seconds". Every secret type is taken through its real
     * signal - a chest, an essence skull and a lever clicked through the game mode, an item picked up by walking onto it,
     * a bat killed - and its Secret Waypoint must leave the feature's draw list within 2 client ticks. Secret Clicked is
     * on throughout, as in his config: its detections must run (boxes added), but a secret simply taken must draw
     * NOTHING (no gold box left on the spot) unless Box On Every Secret is on. On the old jar the waypoint half passes
     * and the gold-box half fails: that box was what he saw.
     */
    private void caseSecretTaken(ClientGameTestContext ctx) {
        String swCfg = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
        String sw = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
        String alerts = "com.killer560.hub.dungeonalerts.DungeonAlertsConfig";
        String clicked = "com.killer560.hub.dungeonalerts.SecretClicked";
        String essenceId = "[I;677717835,815216974,-2125861790,-1670195120]";
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        Object cfg = ctx.computeOnClient(mc -> ModUnderTest.config(swCfg));
        Object acfg = ctx.computeOnClient(mc -> ModUnderTest.config(alerts));
        boolean wasOn = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(cfg, "isEnabled", new Class<?>[]{},
                new Object[]{}));
        boolean clickedWas = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(acfg, "isSecretClickedEnabled",
                new Class<?>[]{}, new Object[]{}));
        List<String> rows = new ArrayList<>();
        List<String> wrong = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            ctx.runOnClient(mc -> ModUnderTest.set(acfg, "setSecretClickedEnabled", true));
            setBlocks(ctx, Map.of(new int[]{18, F, 14}, floorLever()));
            BlockPos lever = realNow(ctx, 18, F, 14);
            tpRel(ctx, 11.5, 11.5, 0f, 40f);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(sw, "invalidateCache"));
            ctx.waitTicks(10);
            Map<String, List<BlockPos>> before = new LinkedHashMap<>();
            for (String k : new String[]{"CHEST", "WITHER", "LEVER", "ITEM", "BAT"}) {
                before.put(k, kindWaypoints(ctx, sw, k));
            }
            println("secrettaken: waypoints before " + before);
            int added0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(clicked, "boxesAdded"));
            int frames0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(clicked, "boxesDrawnFrames"));

            // Clicks: chest, essence skull, lever - the real block at the waypoint's own block, clicked through the game mode.
            for (String k : new String[]{"CHEST", "WITHER", "LEVER"}) {
                List<BlockPos> list = before.get(k);
                BlockPos at = k.equals("LEVER") ? lever : (list.isEmpty() ? null : list.get(0));
                if (at == null || !list.contains(at)) {
                    rows.add(k + ": no waypoint in this room");
                    continue;
                }
                if (!k.equals("LEVER")) {
                    String block = k.equals("CHEST") ? "minecraft:chest"
                            : "minecraft:player_head[rotation=8]{profile:{id:" + essenceId + ",name:\"WitherEssence\"}}";
                    serverRun(ctx, (server, sp) -> server.getCommands().performPrefixedCommand(
                            server.createCommandSourceStack().withSuppressedOutput(),
                            "setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + block));
                    ctx.waitTicks(5);
                }
                tpAbs(ctx, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 2.5);
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)));
                int ticks = ticksUntilGone(ctx, sw, k, at, 40);
                ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
                rows.add(k + " at " + at.toShortString() + ": waypoint gone after " + ticks + " tick(s) from the click");
                if (ticks < 0 || ticks > 2) {
                    wrong.add(k + " waypoint still drawn " + (ticks < 0 ? "40+" : ticks) + " ticks after the click");
                }
            }

            // Item: a secret drop lying on its ITEM waypoint, picked up by walking onto it.
            List<BlockPos> items = before.get("ITEM");
            if (items.isEmpty()) {
                rows.add("ITEM: no waypoint in this room");
            } else {
                BlockPos at = items.get(0);
                AtomicReference<Integer> itemId = new AtomicReference<>();
                serverRun(ctx, (server, sp) -> {
                    var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), at.getX() + 0.5,
                            at.getY() + 0.1, at.getZ() + 0.5, secretDrop(net.minecraft.world.item.Items.BONE));
                    item.setNoGravity(true);
                    item.setPickUpDelay(20);
                    server.overworld().addFreshEntity(item);
                    itemId.set(item.getId());
                });
                check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> !mc.level.getEntitiesOfClass(
                                net.minecraft.world.entity.item.ItemEntity.class,
                                new net.minecraft.world.phys.AABB(at).inflate(1.5)).isEmpty())),
                        "the item never reached the client - the item row would prove nothing");
                ctx.waitTicks(25); // past its pickup delay, and the feature has seen it lying on the waypoint
                // Onto the item where the client sees it now (pushed out of a block, it may lie off the waypoint).
                Vec3 lying = ctx.computeOnClient(mc -> {
                    var l = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(at).inflate(8.0));
                    return l.isEmpty() ? Vec3.atBottomCenterOf(at) : l.get(0).position();
                });
                tpAbs(ctx, lying.x, lying.y, lying.z);
                int goneTick = -1;
                int wpTick = -1;
                for (int t = 0; t <= 60 && (goneTick < 0 || wpTick < 0); t++) {
                    // By place, not id: the client's copy of a sim item need not carry the server entity's id. Within 8
                    // blocks: an item spawned inside a block is pushed out of it, so it may lie a little off the waypoint.
                    if (goneTick < 0 && ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(
                            net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(at).inflate(8.0)).isEmpty())) {
                        goneTick = t;
                    }
                    if (wpTick < 0 && !kindWaypoints(ctx, sw, "ITEM").contains(at)) {
                        wpTick = t;
                    }
                    ctx.waitTicks(1);
                }
                rows.add("ITEM at " + at.toShortString() + ": entity gone on the client at tick " + goneTick
                        + ", waypoint gone at tick " + wpTick);
                if (goneTick < 0) {
                    wrong.add("the item was never picked up - the item row proves nothing");
                } else if (wpTick < 0 || wpTick - goneTick > 2) {
                    wrong.add("ITEM waypoint gone " + (wpTick < 0 ? "never" : (wpTick - goneTick) + " ticks")
                            + " after the pickup");
                }
            }

            // Bat: a bat on its BAT waypoint, killed.
            List<BlockPos> bats = before.get("BAT");
            if (bats.isEmpty()) {
                rows.add("BAT: no waypoint in this room");
            } else {
                BlockPos at = bats.get(0);
                tpAbs(ctx, at.getX() + 0.5, at.getY(), at.getZ() + 4.5);
                serverRun(ctx, (server, sp) -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(),
                        "summon minecraft:bat " + (at.getX() + 0.5) + " " + at.getY() + " " + (at.getZ() + 0.5)
                                + " {NoAI:1b,Invulnerable:1b,Tags:[\"tksecrettaken\"]}"));
                check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> !mc.level.getEntitiesOfClass(
                                net.minecraft.world.entity.ambient.Bat.class,
                                new net.minecraft.world.phys.AABB(at).inflate(2.0)).isEmpty())),
                        "the bat never reached the client - the bat row would prove nothing");
                ctx.waitTicks(5);
                serverRun(ctx, (server, sp) -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), "kill @e[tag=tksecrettaken]"));
                int deadTick = -1;
                int wpTick = -1;
                for (int t = 0; t <= 60 && (deadTick < 0 || wpTick < 0); t++) {
                    if (deadTick < 0 && ctx.computeOnClient(mc -> {
                        for (var b : mc.level.getEntitiesOfClass(net.minecraft.world.entity.ambient.Bat.class,
                                new net.minecraft.world.phys.AABB(at).inflate(3.0))) {
                            if (b.isDeadOrDying() || b.isRemoved()) {
                                return true;
                            }
                        }
                        return false;
                    })) {
                        deadTick = t;
                    }
                    if (wpTick < 0 && !kindWaypoints(ctx, sw, "BAT").contains(at)) {
                        wpTick = t;
                    }
                    ctx.waitTicks(1);
                }
                rows.add("BAT at " + at.toShortString() + ": seen dying on the client at tick " + deadTick
                        + ", waypoint gone at tick " + wpTick);
                if (deadTick < 0) {
                    wrong.add("the bat was never seen dying - the bat row proves nothing");
                } else if (wpTick < 0 || wpTick - deadTick > 2) {
                    wrong.add("BAT waypoint gone " + (wpTick < 0 ? "never" : (wpTick - deadTick) + " ticks")
                            + " after it died");
                }
            }

            // Secret Clicked: the detections ran (boxes added), and nothing was drawn for a secret simply taken.
            ctx.waitTicks(10);
            int added = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(clicked, "boxesAdded")) - added0;
            int frames = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(clicked, "boxesDrawnFrames")) - frames0;
            rows.add("Secret Clicked: " + added + " box(es) added, drawn in " + frames + " frame(s)");
            if (added == 0) {
                wrong.add("Secret Clicked added no box - its 'nothing drawn' row proves nothing");
            } else if (frames > 0) {
                wrong.add("Secret Clicked drew a gold box on a secret simply taken for " + frames
                        + " frame(s) (Box On Every Secret is off) - the box he saw left on the spot");
            }
            int taken = 0;
            for (String r : rows) {
                if (r.contains("gone at tick") || r.contains("gone after")) {
                    taken++;
                }
            }
            // The 96-ar room (Andesite) has an essence, a lever (placed) and an item; no chest or bat waypoint. A chest
            // goes by the same click path as the essence and lever; a bat by its death (see the report).
            if (taken < 3) {
                wrong.add("only " + taken + " secret type(s) could be taken in this room - not enough to call it");
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", wasOn));
            ctx.runOnClient(mc -> ModUnderTest.set(acfg, "setSecretClickedEnabled", clickedWas));
            ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        }
        for (String r : rows) {
            println("secrettaken: " + r);
        }
        check(wrong.isEmpty(), String.join("; ", wrong));
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> kindWaypoints(ClientGameTestContext ctx, String sw, String kind) {
        return ctx.computeOnClient(mc -> new ArrayList<>((List<BlockPos>) ModUnderTest.staticCall(sw, "cachedPositions",
                new Class<?>[]{String.class}, new Object[]{kind})));
    }

    /** Client ticks until {@code at} leaves the {@code kind} waypoints (0 = already gone), or -1 after {@code max}. */
    private static int ticksUntilGone(ClientGameTestContext ctx, String sw, String kind, BlockPos at, int max) {
        for (int t = 0; t <= max; t++) {
            if (!kindWaypoints(ctx, sw, kind).contains(at)) {
                return t;
            }
            ctx.waitTicks(1);
        }
        return -1;
    }

    private static void tpAbs(ClientGameTestContext ctx, double x, double y, double z) {
        serverRun(ctx, (server, sp) -> sp.teleportTo(server.overworld(), x, y, z,
                java.util.Set.<net.minecraft.world.entity.Relative>of(), sp.getYRot(), sp.getXRot(), false));
    }

    /** /ar add's modifier completion fills "await:" with nothing after the colon (killer560, 2026-10-06). */
    private void caseComplete(ClientGameTestContext ctx) {
        List<String> afterType = ctx.computeOnClient(mc -> suggest(mc, "ar add ew "));
        List<String> partial = ctx.computeOnClient(mc -> suggest(mc, "ar add ew aw"));
        List<String> alias = ctx.computeOnClient(mc -> suggest(mc, "autoroutes add path start "));
        println("complete: 'ar add ew ' -> " + afterType + ", 'ar add ew aw' -> " + partial
                + ", 'autoroutes add path start ' -> " + alias);
        check(afterType.contains("await:") && afterType.contains("start"), "after the type: " + afterType);
        check(partial.equals(List.of("await:")), "'aw' completes to " + partial + ", expected exactly [await:]");
        check(alias.equals(List.of("await:")), "after start, /autoroutes offers " + alias + ", expected [await:]");
        for (List<String> l : List.of(afterType, partial, alias)) {
            for (String x : l) {
                check(!x.contains("await:x"), "a placeholder is still offered: " + l);
            }
        }
    }

    private static List<String> suggest(net.minecraft.client.Minecraft mc, String input) {
        var dispatcher = mc.getConnection().getCommands();
        var parse = dispatcher.parse(input, mc.getConnection().getSuggestionsProvider());
        try {
            var s = dispatcher.getCompletionSuggestions(parse).get(5, java.util.concurrent.TimeUnit.SECONDS);
            List<String> out = new ArrayList<>();
            s.getList().forEach(x -> out.add(x.getText()));
            return out;
        } catch (Exception e) {
            return List.of("<error " + e + ">");
        }
    }

    /** Places a trapped chest at relative (x,F,z) and makes it the sim's mimic (not yet opened). */
    private static void makeMimic(ClientGameTestContext ctx, int x, int z) {
        setBlocks(ctx, Map.of(new int[]{x, F, z}, Blocks.TRAPPED_CHEST.defaultBlockState()));
        BlockPos p = realNow(ctx, x, F, z);
        try {
            Class<?> c = Class.forName(SIM_MIMIC);
            var f = c.getDeclaredField("mimic");
            f.setAccessible(true);
            f.set(null, p);
            var found = c.getDeclaredField("found");
            found.setAccessible(true);
            found.set(null, false);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean mimicAlive(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ModUnderTest.staticCall(SIM_MIMIC, "mimicMob")) != null;
    }

    private static void killMimicOnServer(ClientGameTestContext ctx) {
        Object id = ctx.computeOnClient(mc -> ModUnderTest.staticCall(SIM_MIMIC, "mimicMob"));
        if (id == null) {
            return;
        }
        serverRun(ctx, (server, sp) -> {
            var e = server.overworld().getEntity((java.util.UUID) id);
            if (e instanceof net.minecraft.world.entity.LivingEntity le) {
                le.hurtServer(server.overworld(), server.overworld().damageSources().playerAttack(sp), 1000f);
            }
        });
    }

    /**
     * Kill Mimic: Hyperion = exactly one use straight down, the mimic dies; Spirit Sceptre = uses until it dies; Off with
     * an await:1 route = nothing used, the await waits until the mimic is killed (by the test) and then is met; Hyperion
     * with an await:1 route = the kill satisfies it; no wither blade = a chat line and nothing else.
     */
    /**
     * 96-ar-1101-ecancel (mod doc-etable-1101, killer560 2026-11-01: the Emergency Cancel Key "should stop EVERYTHING
     * automatic", on top of each feature's own stop rules): an await route is running - K (the key) stops it by name;
     * with the route's own "stopped by him" latch cleared, standing in the start node again starts nothing while the hold
     * is on, and starts it once K again released the hold. Then Mimic Killer (Spirit Sceptre) is mid-kill - K lets go at
     * once and no use goes out after it.
     */
    private void caseEmergencyCancel(ClientGameTestContext ctx) {
        String ms = "com.killer560.hub.macrostop.MacroStop";
        String msc = "com.killer560.hub.macrostop.MacroStopConfig";
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        Object killWas = ctx.computeOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "getKillMimic",
                new Class<?>[0], new Object[0]));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(msc), "setEmergencyCancelKeyCode", 75)); // K
        try {
            // ---- Auto Routes ----
            writeRoute(ctx, List.of(handUse(13, 20, 0f, 80f, true, 1)));
            check(arm(ctx, 13, 20, 0f, 80f), "the await route did not start");
            check(running(ctx), "no route running before K");
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(75));
            ctx.waitTicks(2);
            boolean runAfter = running(ctx);
            String why = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(EXECUTOR, "stopReason")));
            boolean held = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ms, "emergencyHeld"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "clearStoppedByUser"));
            long m = LogTap.mark();
            boolean startedHeld = arm(ctx, 13, 20, 0f, 80f);
            boolean refused = logHas(m, "start refused: automation is held");
            if (startedHeld) {
                stopRoute(ctx);
            }
            tpRel(ctx, 13.5, 17.5, 0f, 80f);
            ctx.waitTicks(5);
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(75)); // nothing running: releases the hold
            ctx.waitTicks(2);
            boolean heldAfter = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ms, "emergencyHeld"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "clearStoppedByUser"));
            boolean startedAfter = arm(ctx, 13, 20, 0f, 80f);
            stopRoute(ctx);
            println(String.format(Locale.ROOT, "route: after K running %s, reason \"%s\", hold %s; in the node during the"
                    + " hold started %s (refused logged %s); K again: hold %s, then started %s", runAfter, why, held,
                    startedHeld, refused, heldAfter, startedAfter));
            check(!runAfter && "the Emergency Cancel Key".equals(why), "K did not stop the route: running " + runAfter
                    + ", \"" + why + "\"");
            check(held && !startedHeld && refused, "the hold did not keep the route from starting (started " + startedHeld
                    + ", refused logged " + refused + ")");
            check(!heldAfter && startedAfter, "after K again the hold stayed (" + heldAfter + ") or no route started");

            // ---- Mimic Killer, Spirit Sceptre ----
            setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
            makeMimic(ctx, 14, 18);
            tpRel(ctx, 14.5, 16.5, 0f, 30f);
            ctx.waitTicks(5);
            long m2 = LogTap.mark();
            rightClick(ctx, 14, F, 18, Direction.NORTH);
            boolean busy = waitFor(ctx, 40, () -> ctx.computeOnClient(mc ->
                    (Boolean) ModUnderTest.staticCall("com.killer560.hub.autoroutes.MimicKiller", "isBusy")));
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(75));
            ctx.waitTicks(1);
            boolean busyAfter = ctx.computeOnClient(mc ->
                    (Boolean) ModUnderTest.staticCall("com.killer560.hub.autoroutes.MimicKiller", "isBusy"));
            startSampling(ctx);
            ctx.waitTicks(40);
            List<Sample> after = stopSampling(ctx);
            int uses = countOut(after, "use_item");
            boolean killedEarly = logHas(m2, "Mimic of the trapped chest");
            println("mimic: busy before K " + busy + ", after K " + busyAfter + ", " + uses + " use(s) in the 40 ticks after"
                    + ", mimic alive " + mimicAlive(ctx) + ", killed " + killedEarly);
            check(busy, "Mimic Killer never started (nothing for K to stop)");
            check(!busyAfter, "K did not stop Mimic Killer");
            check(uses == 0, uses + " use(s) went out after K");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(ms, "release", new Class<?>[]{String.class}, new Object[]{"testkit"});
                ModUnderTest.set(ModUnderTest.config(msc), "setEmergencyCancelKeyCode", -1);
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass(AR_CONFIG + "$KillMimic")},
                        new Object[]{killWas});
            });
            if (mimicAlive(ctx)) {
                killMimicOnServer(ctx);
            }
            stopRoute(ctx);
        }
    }

    /**
     * 96-ar-1225-phonestop (mod phone-app-link-1225): an await route is running; Stop Everything on a paired phone stops it with every
     * other phone switch off, names it to the phone, and holds like the Emergency Cancel Key: standing in the node again starts nothing.
     */
    private void casePhoneStop(ClientGameTestContext ctx) {
        String ms = "com.killer560.hub.macrostop.MacroStop";
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        try {
            PhoneKit phone = PhoneKit.attach(ctx, false, false);
            writeRoute(ctx, List.of(handUse(13, 20, 0f, 80f, true, 1)));
            check(arm(ctx, 13, 20, 0f, 80f), "the await route did not start");
            check(running(ctx), "no route running before the stop");
            check(PhoneKit.waitFor(ctx, () -> String.valueOf(phone.state("autos")).contains("Auto Routes"), 60),
                    "the phone was not told the route runs: " + phone.state("autos"));
            long id = phone.act("stop");
            int ticks = 0;
            while (running(ctx) && ticks < 40) {
                ctx.waitTick();
                ticks++;
            }
            String code = phone.code(ctx, id);
            String text = String.valueOf(phone.result(id));
            boolean held = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ms, "emergencyHeld"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "clearStoppedByUser"));
            boolean startedHeld = arm(ctx, 13, 20, 0f, 80f);
            println("phone stop: route running " + running(ctx) + " after " + ticks + " tick(s), answer " + text + ", hold " + held
                    + ", in the node again started " + startedHeld);
            check(ticks < 5, "the route still ran " + ticks + " ticks after the stop");
            check(code.equals("ok") && text.contains("Auto Routes"), "the phone was told " + text);
            check(held && !startedHeld, "the hold did not keep the route from starting (hold " + held + ", started " + startedHeld + ")");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(ms, "release", new Class<?>[]{String.class}, new Object[]{"testkit"}));
            PhoneKit.clean(ctx);
            stopRoute(ctx);
        }
    }

    private void caseMimic(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        try {
            // ---- Hyperion, by hand ----
            setArEnum(ctx, "setKillMimic", "KillMimic", "HYPERION");
            makeMimic(ctx, 14, 14);
            tpRel(ctx, 14.5, 12.5, 0f, 30f);
            ctx.waitTicks(5);
            long m = LogTap.mark();
            startSampling(ctx);
            rightClick(ctx, 14, F, 14, Direction.NORTH);
            boolean killed = waitFor(ctx, 60, () -> logHas(m, "Mimic of the trapped chest"));
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            check(logHas(m, "watching for its mimic"), "the trapped-chest click was not seen");
            check(killed, "Kill Mimic (Hyperion) did not kill the mimic (alive " + mimicAlive(ctx) + ")");
            check(countOut(s, "use_item") == 1, "Kill Mimic (Hyperion) sent " + countOut(s, "use_item")
                    + " use_item packet(s), expected exactly 1");
            check(logHas(m, "Hyperion used straight down (use 1"), "no straight-down Hyperion use logged");
            int sel = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
            check(sel == 3, "Kill Mimic did not put slot 4 back (holding slot " + (sel + 1) + ")");
            println("hyperion: killed, 1 use");

            // ---- Spirit Sceptre, by hand ----
            setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
            makeMimic(ctx, 14, 18);
            tpRel(ctx, 14.5, 16.5, 0f, 30f);
            ctx.waitTicks(5);
            long m2 = LogTap.mark();
            startSampling(ctx);
            rightClick(ctx, 14, F, 18, Direction.NORTH);
            boolean killed2 = waitFor(ctx, 120, () -> logHas(m2, "Mimic of the trapped chest"));
            ctx.waitTicks(5);
            s = stopSampling(ctx);
            check(killed2, "Kill Mimic (Spirit Sceptre) did not kill the mimic");
            check(countOut(s, "use_item") >= 1, "Kill Mimic (Spirit Sceptre) used nothing");
            println("sceptre: killed after " + countOut(s, "use_item") + " use(s)");

            // ---- Off, with an await:1 route: the click is not the secret, the kill is ----
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
            makeMimic(ctx, 14, 22);
            writeRoute(ctx, List.of(handUse(13, 20, 0f, 80f, true, 1)));
            check(arm(ctx, 13, 20, 0f, 80f), "the await route did not start (Off)");
            long m3 = LogTap.mark();
            startSampling(ctx);
            rightClick(ctx, 14, F, 22, Direction.NORTH);
            ctx.waitTicks(40);
            s = stopSampling(ctx);
            check(!logHas(m3, "secrets met"), "the trapped-chest click itself satisfied the await");
            check(countOut(s, "use_item") == 0, "Kill Mimic Off still used an item");
            check(mimicAlive(ctx), "the mimic died with Kill Mimic off");
            killMimicOnServer(ctx);
            check(waitFor(ctx, 40, () -> logHas(m3, "secrets met")), "the mimic's death did not satisfy the await");
            check(logHas(m3, "mimic killed (your trapped chest"), "the await was met by something other than the mimic");
            ctx.waitTicks(10);
            stopRoute(ctx);

            // ---- Hyperion with an await:1 route ----
            setArEnum(ctx, "setKillMimic", "KillMimic", "HYPERION");
            makeMimic(ctx, 20, 22);
            writeRoute(ctx, List.of(handUse(19, 20, 0f, 80f, true, 1)));
            check(arm(ctx, 19, 20, 0f, 80f), "the await route did not start (Hyperion)");
            long m4 = LogTap.mark();
            rightClick(ctx, 20, F, 22, Direction.NORTH);
            check(waitFor(ctx, 60, () -> logHas(m4, "secrets met")), "Kill Mimic's kill did not satisfy the await");
            check(logHas(m4, "Hyperion used straight down"), "Kill Mimic did not act inside the route");
            ctx.waitTicks(10);
            stopRoute(ctx);

            // ---- no wither blade ----
            giveSlot(ctx, 4, null);
            makeMimic(ctx, 20, 16);
            tpRel(ctx, 20.5, 14.5, 0f, 30f);
            ctx.waitTicks(5);
            long m5 = LogTap.mark();
            rightClick(ctx, 20, F, 16, Direction.NORTH);
            ctx.waitTicks(10);
            check(logHas(m5, "no wither blade in the hotbar"), "no chat line for a missing wither blade");
            check(!logHas(m5, "used straight down"), "something was used with no wither blade");
            waitFor(ctx, 20, () -> mimicAlive(ctx));
            killMimicOnServer(ctx);
            ctx.waitTicks(30);
        } finally {
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
        }
    }

    /** A 2x2 smooth-stone-slab crypt lid on the floor at relative (x..x+1, F, z..z+1). */
    private static void slabCrypt(ClientGameTestContext ctx, int x, int z) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        setBlocks(ctx, Map.of(new int[]{x, F, z}, slab, new int[]{x + 1, F, z}, slab, new int[]{x, F, z + 1}, slab,
                new int[]{x + 1, F, z + 1}, slab));
    }

    /**
     * 96-ar-1223-lowblock: a path's last warp onto a slab puts him a whole block and 0.05 up, 0.55 over the arrival node on the
     * slab. The route goes on from the landing itself, the next warp aimed from where he is; with a block in the way from up
     * there he drops onto the slab first. Both ways: one use each, and the second one lands. The second node has an await of
     * its own (his Pipes #5 waits for a chest): without one the warps chain from a prediction and never see the landing.
     */
    private void caseLowBlock(ClientGameTestContext ctx) {
        lowBlockRuns(ctx);
    }

    /** A slab in the arena at (12, F, 6), and a path of one warp from (6, F, 6) onto it, as its two nodes. */
    private static List<JsonObject> pathOntoSlab(ClientGameTestContext ctx) {
        setBlocks(ctx, Map.of(new int[]{12, F, 6}, Blocks.SMOOTH_STONE_SLAB.defaultBlockState()));
        JsonObject first = node("PATH", 6, 6, 0f, 0f);
        first.addProperty("start", true);
        JsonArray hops = new JsonArray();
        hops.add(String.format(Locale.US, "6.500 %d.000 6.500 -90.000 %.6f 12 %d 6 12.500 %.3f 6.500", F,
                Math.toDegrees(Math.atan2(0.77, 6)), F, F + 1.05));
        first.add("hops", hops);
        first.addProperty("planFrom", String.format(Locale.US, "6.500 %d.000 6.500", F));
        first.addProperty("planTo", String.format(Locale.US, "12.500 %.3f 6.500", F + 0.5));
        first.addProperty("planBreakers", 0);
        JsonObject arrival = node("PATH", 12, 6, 0f, 0f);
        arrival.addProperty("y", F + 0.5);
        return new ArrayList<>(List.of(first, arrival));
    }

    private void lowBlockRuns(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        List<JsonObject> nodes = pathOntoSlab(ctx);
        JsonObject second = ew(12, 6, 18, 6, false);
        second.addProperty("y", F + 0.5);
        second.addProperty("awaitEnabled", true);
        second.addProperty("await", "DELAY");
        second.addProperty("amount", 0);
        nodes.add(second);
        writeRoute(ctx, nodes);
        List<String> bad = new ArrayList<>();
        for (boolean lid : new boolean[]{false, true}) {
            if (lid) {
                setBlocks(ctx, Map.of(new int[]{13, F + 2, 6}, Blocks.STONE.defaultBlockState()));
            }
            stopRoute(ctx);
            tpRel(ctx, 4.5, 10.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            startSampling(ctx);
            tpRel(ctx, 6.5, 6.5, -90f, 0f);
            Vec3 landed = waitLanded(ctx, 18, 6, 120);
            ctx.waitTicks(6);
            List<Sample> uses = useTicks(stopSampling(ctx));
            int gap = uses.size() < 2 ? -1 : uses.get(1).tick() - uses.get(0).tick();
            String begins = LogTap.since(m).stream().filter(l -> l.contains("#2 PATH begins")).findFirst().orElse("none");
            println("RESULT lowblock " + (lid ? "covered" : "open") + ": " + uses.size() + " use(s), the second " + gap
                    + " tick(s) after the first, landed " + landed + " | " + begins);
            if (landed == null || uses.size() != 2) {
                bad.add((lid ? "covered" : "open") + ": " + uses.size() + " use(s), landed " + landed);
            } else if (!lid && gap > 3) {
                bad.add("the warp from the slab went " + gap + " ticks after the one onto it (3 allowed): he fell onto the node first");
            }
        }
        setBlocks(ctx, Map.of(new int[]{12, F, 6}, Blocks.AIR.defaultBlockState(), new int[]{13, F + 2, 6}, Blocks.AIR.defaultBlockState()));
        check(bad.isEmpty(), String.join("; ", bad));
    }

    /** 96-ar-1223-usetoggle: with the game's Use Item option on Toggle, Auto Clear's hold of the use key still ends, each time. */
    private void caseUseToggle(ClientGameTestContext ctx) {
        String clear = "com.killer560.hub.autoclear.AutoClearFeature";
        List<String> bad = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            Class<?>[] sig = {net.minecraft.client.Minecraft.class};
            boolean was = mc.options.toggleUse().get();
            mc.options.toggleUse().set(true);
            try {
                for (int round = 1; round <= 2; round++) {
                    ModUnderTest.staticCall(clear, "holdUse", sig, new Object[]{mc});
                    if (!mc.options.keyUse.isDown()) {
                        out.add("round " + round + ": the hold left the key up");
                    }
                    ModUnderTest.staticCall(clear, "releaseUse", sig, new Object[]{mc});
                    if (mc.options.keyUse.isDown()) {
                        out.add("round " + round + ": the key stayed down after the hold ended");
                    }
                }
            } finally {
                if (mc.options.keyUse.isDown()) {
                    mc.options.keyUse.setDown(true);
                }
                mc.options.toggleUse().set(was);
            }
            return out;
        });
        println("RESULT usetoggle " + bad);
        check(bad.isEmpty(), String.join("; ", bad));
    }

    private static JsonObject cryptNode(int x, int z, float yaw, float pitch, boolean start, int await) {
        JsonObject o = node("CRYPT", x, z, yaw, pitch);
        if (start) {
            o.addProperty("start", true);
        }
        if (await > 0) {
            o.addProperty("awaitEnabled", true);
            o.addProperty("await", "SECRET");
            o.addProperty("amount", await);
        }
        return o;
    }

    private static int cryptsBlown(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "cryptsBlown"));
    }

    /**
     * Crypt nodes: boom + crypt on one tile blows a slab crypt and kills its undead with each weapon; a crypt await is
     * not met by a secret; a secret await is not met by our crypt kill; boom + crypt await:1 + ew await:1 on one tile
     * runs boom, crypt kill, waits for a secret click, then warps.
     */
    /**
     * killer560 (2026-10-13): "add a bat node. This functions just like crypts ... but is for bats." A secret bat waits
     * three blocks from a lone bat node (start); he walks up (it appears after 5 ticks in range), steps on the node, and
     * the node swaps to the Bat Weapon, uses it straight down and finishes on the bat's death - for Hyperion and Spirit
     * Sceptre both. Then a bat node with no bat near times out ("up, moving on") instead of counting anything else.
     */
    private void caseBatNode(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        try {
            String[] weapons = {"HYPERION", "SPIRIT_SCEPTRE"};
            int[] xs = {19, 8};
            int[] wantSlot = {4, 5};
            for (int i = 0; i < 2; i++) {
                int x = xs[i];
                String weapon = weapons[i];
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", weapon);
                forgetRunMemory(ctx);
                BlockPos spot = realNow(ctx, x, F + 2, 13);
                ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> ModUnderTest.staticCall(
                        "com.killer560.hub.roomsim.SimSecretItems", "registerBat", new Class<?>[]{BlockPos.class},
                        new Object[]{spot})));
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                // The file can load seconds after the write; it then armed before the mark below (1014f run).
                // Off the node first: the previous case can leave him standing on this spot's node.
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
                long w = LogTap.mark();
                writeRoute(ctx, List.of(bat));
                check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), weapon + ": the bat route never loaded");
                boolean appeared = waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                                && !b.isDeadOrDying() && b.blockPosition().closerThan(spot, 2)) {
                            return true;
                        }
                    }
                    return false;
                }));
                check(appeared, weapon + ": the secret bat never appeared");
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
                boolean done = waitFor(ctx, 160, () -> logHas(m, "BAT: 1 kill(s)"));
                int held = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
                boolean batGone = ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                                && !b.isDeadOrDying() && b.blockPosition().closerThan(spot, 2)) {
                            return false;
                        }
                    }
                    return true;
                });
                println(weapon + ": bat node acted " + logHas(m, "BAT acted") + ", 1 kill " + done + ", bat gone " + batGone
                        + ", slot after " + held);
                check(logHas(m, "BAT acted"), weapon + ": the bat node never acted");
                check(done, weapon + ": the bat node never counted the bat's kill");
                check(batGone, weapon + ": the bat is still alive");
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
            }

            // ---- no bat near: the node times out, nothing counts ----
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 20));
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            writeRoute(ctx, List.of(node("BAT", 13, 20, 0f, 30f)));
            JsonObject lone = node("BAT", 13, 20, 0f, 30f);
            lone.addProperty("start", true);
            writeRoute(ctx, List.of(lone));
            check(arm(ctx, 13, 20, 0f, 30f), "the lone bat node did not start");
            long m2 = LogTap.mark();
            boolean timedOut = waitFor(ctx, 80, () -> logHas(m2, "up, moving on"));
            check(timedOut, "a bat node with no bat did not time out");
            check(!logHas(m2, "BAT: 1 kill"), "a bat node counted a kill with no bat there");
            stopRoute(ctx);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100));
        }
    }

    /**
     * arnoback-1115 (killer560: "dont have it go back if it skips a bat it shouldnt go back"). A bat node with no bat times
     * out and the route moves on (the JUMP stacked on it still fires: the route acted); the run then remembers the node as
     * given up, and arming the same route again in the same run never attacks (no use packet, "given up on earlier" line).
     * A new run forgets it (the node acts again). Control: a bat killed in time is never marked given up.
     */
    private void caseArNoBack(ClientGameTestContext ctx, boolean control) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", control ? 100 : 20));
        keepRunMemory = true;
        try {
            forgetRunMemory(ctx);
            JsonObject bat = node("BAT", 19, 10, 0f, 30f);
            bat.addProperty("start", true);
            JsonObject jump = node("JUMP", 19, 10, 0f, 30f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 19.5, 8.5, 0f, 30f);
            if (control) {
                spawnBatAt(ctx, 19, F + 2, 13);
                ctx.waitTicks(40);
            }
            long w = LogTap.mark();
            writeRoute(ctx, List.of(bat, jump));
            check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), "the bat route never loaded");
            long m = LogTap.mark();
            tpRel(ctx, 19.5, 10.5, 0f, 30f);
            if (control) {
                check(waitFor(ctx, 160, () -> logHas(m, "BAT: 1 kill(s)")), "the bat killed in time was not counted");
                check(!logHas(m, "gave up on"), "a bat killed in time was marked given up");
                check(!logHas(m, "up, moving on"), "a bat killed in time was timed out");
                return;
            }
            check(waitFor(ctx, 100, () -> logHas(m, "up, moving on")), "the bat node with no bat never gave up");
            check(logHas(m, "gave up on"), "the give-up was not remembered");
            check(waitFor(ctx, 100, () -> logHas(m, "Node #2 JUMP")), "the route did not go on to its later node");
            waitFor(ctx, 80, () -> !running(ctx));
            stopRoute(ctx);
            // Same run, same route armed again: the node is left alone.
            long m2 = LogTap.mark();
            arm(ctx, 19, 10, 0f, 30f);
            check(waitFor(ctx, 60, () -> logHas(m2, "given up on earlier this run")), "the given-up node was re-entered");
            ctx.waitTicks(30);
            check(!logHas(m2, "BAT acted") && serverUseAims(m2).isEmpty(), "a use went out toward the given-up bat");
            check(logHas(m2, "Node #2 JUMP"), "the later node did not fire on the second pass");
            stopRoute(ctx);
            // A new run clears the mark.
            forgetRunMemory(ctx);
            long m3 = LogTap.mark();
            arm(ctx, 19, 10, 0f, 30f);
            check(waitFor(ctx, 100, () -> logHas(m3, "up, moving on")), "a new run did not attack the node again");
            check(!logHas(m3, "given up on earlier this run"), "the mark survived a new run");
            stopRoute(ctx);
        } finally {
            keepRunMemory = false;
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100));
            stopRoute(ctx);
            clearSecretBats(ctx);
        }
    }

    /**
     * killer560 (2026-10-15): "If I have the spirit scepter set to bat mode have the first 2 bats go straight down after
     * that have it look right at the bat to use the rest of them till it times out. If using hype have it keep looking
     * down." A secret bat stands seven blocks to the side of a lone bat node (outside the straight-down blast). Spirit
     * Sceptre: the server takes at least three uses, the first two at pitch exactly 90.0, the rest aimed at the bat
     * (pitch short of straight down, yaw toward it). Hyperion: every use at 90.0. Obvious mode (legit mode is testing-build only).
     */
    private void caseBatSeek(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        List<String> failures = new ArrayList<>();
        int attack0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getBatAttackTicks"));
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 60));
            String[] weapons = {"SPIRIT_SCEPTRE", "HYPERION"};
            int[] nodeX = {8, 19};
            int[] batX = {15, 12};
            float[] wantYaw = {-90f, 90f};
            for (int i = 0; i < 2; i++) {
                String weapon = weapons[i];
                int x = nodeX[i];
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", weapon);
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
                spawnBatAt(ctx, batX[i], F + 2, 10);
                boolean standing = waitFor(ctx, 80, () -> ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                                && !b.isDeadOrDying()) {
                            return true;
                        }
                    }
                    return false;
                }));
                if (!standing) {
                    failures.add(weapon + ": the secret bat never stood in the world - nothing measured");
                    continue;
                }
                ctx.waitTicks(20);
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                long w = LogTap.mark();
                writeRoute(ctx, List.of(bat));
                check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), weapon + ": the bat route never loaded");
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
                waitFor(ctx, 120, () -> logHas(m, "BAT: 1 kill(s)") || logHas(m, "up, moving on"));
                List<float[]> aims = serverUseAims(m);
                StringBuilder sb = new StringBuilder();
                for (float[] a : aims) {
                    sb.append(String.format(Locale.US, " (%.2f, %.2f)", a[0], a[1]));
                }
                println("batseek " + weapon + ": server uses (pitch, yaw)" + sb + ", killed " + logHas(m, "BAT: 1 kill(s)"));
                if (aims.size() < 3) {
                    failures.add(weapon + ": the server took only " + aims.size() + " use(s) - need 3 to measure");
                } else if (weapon.equals("SPIRIT_SCEPTRE")) {
                    for (int k = 0; k < 2; k++) {
                        if (aims.get(k)[0] != 90.0f) {
                            failures.add(weapon + ": use " + (k + 1) + " was at pitch " + aims.get(k)[0] + ", not 90.0");
                        }
                    }
                    float[] third = aims.get(2);
                    if (third[0] >= 60f) {
                        failures.add(weapon + ": use 3 was still pointed down (pitch " + third[0] + ") instead of at the bat");
                    }
                    // The arena frame is turned against the world (the first uses read yaw -180 for a rel yaw 0): the
                    // bearing is taken between the node's and the bat's real positions.
                    BlockPos nodeReal = realNow(ctx, x, F + 2, 10);
                    BlockPos batReal = realNow(ctx, batX[i], F + 2, 10);
                    float wantReal = (float) Math.toDegrees(Math.atan2(-(batReal.getX() - nodeReal.getX()),
                            batReal.getZ() - nodeReal.getZ()));
                    float dyaw = Math.abs(net.minecraft.util.Mth.wrapDegrees(third[1] - wantReal));
                    if (Float.isNaN(third[1]) || dyaw > 25f) {
                        failures.add(weapon + ": use 3 yaw " + third[1] + " is not toward the bat (" + wantReal + ")");
                    }
                } else {
                    for (int k = 0; k < aims.size(); k++) {
                        if (aims.get(k)[0] != 90.0f) {
                            failures.add(weapon + ": use " + (k + 1) + " was at pitch " + aims.get(k)[0] + " - Hyperion must keep looking down");
                        }
                    }
                }
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                clearSecretBats(ctx);
            }
        } finally {
            stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", attack0));
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    // ============================================================================================ ar-bridges-bat-1017

    /** killer560's Bridges route, exact (his Mod Only Test config, 2026-10-17 22:36): node #2's breaker and #15's path
     *  warp down the hole it opens share a tile; #1 waits on the room's lever. */
    // The warp down the hole (PATH pair #3, #4) sits right after the breaker that opens it: a stack is only consecutive nodes (arstack-1115).
    private static final String BRIDGES_ROUTE = "[\n" + """
            {"type":"ETHERWARP","x":55.5,"y":59.0,"z":28.5,"yaw":172.139282,"pitch":15.579375,"at":0,"start":true,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"54.500000 58.050000 20.500000"},
            {"type":"DUNGEON_BREAKER","x":54.5,"y":58.0,"z":20.5,"yaw":168.061768,"pitch":58.937447,"at":0,"blocks":["54 57 19","53 56 19","53 57 19","54 56 19","53 56 18","53 55 19","53 55 18","54 55 19"]},
            {"type":"PATH","x":54.5,"y":58.0,"z":20.5,"yaw":161.977875,"pitch":82.97905,"at":0,"planFrom":"54.500000 58.000000 20.500000","planTo":"52.500000 52.000000 16.500000","planBreakers":-1128850443,"hops":["54.500000 58.000000 20.500000 155.308441 56.740917 52 51 16 52.500000 52.050000 16.500000"]},
            {"type":"PATH","x":52.5,"y":52.0,"z":16.5,"yaw":147.935181,"pitch":75.92527,"at":0},
            {"type":"ETHERWARP","x":52.5,"y":52.0,"z":16.5,"yaw":-20.968414,"pitch":-50.136463,"at":0,"awaitEnabled":true,"await":"SECRET","amount":2,"landing":"53.500000 58.050000 20.500000"},
            {"type":"PATH","x":53.5,"y":58.0,"z":20.5,"yaw":36.497559,"pitch":11.794393,"at":0,"planFrom":"53.500000 58.000000 20.500000","planTo":"5.500000 81.000000 16.500000","planBreakers":105664870,"hops":["53.500000 58.000000 20.500000 -90.000000 23.428692 56 57 20 56.500000 58.050000 20.500000","56.500000 58.050000 20.500000 66.710320 -20.970448 34 68 29 34.500000 69.050000 29.500000","34.500000 69.050000 29.500000 137.763855 -29.573301 20 81 14 20.500000 82.050000 14.500000","20.500000 82.050000 14.500000 83.246429 8.728604 5 80 16 5.500000 81.050000 16.500000"]},
            {"type":"PATH","x":5.5,"y":81.0,"z":16.5,"yaw":-98.815849,"pitch":22.277227,"at":0},
            {"type":"PATH","x":5.5,"y":81.0,"z":16.5,"yaw":-96.874557,"pitch":-14.80362,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"planFrom":"5.500000 81.000000 16.500000","planTo":"46.500000 93.000000 4.500000","planBreakers":105664870,"hops":["5.500000 81.000000 16.500000 -92.489555 -3.355996 51 84 14 51.500000 85.050000 14.500000","51.500000 85.050000 14.500000 154.472961 -28.041466 46 92 4 46.500000 93.050000 4.500000"]},
            {"type":"PATH","x":46.5,"y":93.0,"z":4.5,"yaw":175.308746,"pitch":-57.579319,"at":0},
            {"type":"DUNGEON_BREAKER","x":46.5,"y":93.0,"z":4.5,"yaw":-37.211945,"pitch":83.593491,"at":0,"blocks":["46 92 5"]},
            {"type":"BAT","x":46.5,"y":93.0,"z":4.5,"yaw":-12.427582,"pitch":90.0,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1},
            {"type":"PATH","x":46.5,"y":93.0,"z":4.5,"yaw":-13.915924,"pitch":69.162292,"at":0,"planFrom":"46.500000 93.000000 4.500000","planTo":"51.500000 81.000000 16.500000","planBreakers":-1019348623,"hops":["46.500000 93.000000 4.500000 -18.434948 64.567490 48 80 10 48.500000 81.050000 10.500000","48.500000 81.050000 10.500000 -24.304550 11.224161 51 80 16 51.500000 81.050000 16.500000"]},
            {"type":"PATH","x":51.5,"y":81.0,"z":16.5,"yaw":-93.127716,"pitch":83.464195,"at":0},
            {"type":"DUNGEON_BREAKER","x":51.5,"y":81.0,"z":16.5,"yaw":-88.856384,"pitch":19.591917,"at":0,"blocks":["52 82 16","52 81 16","53 82 16","53 81 16","54 82 16","55 81 16","55 82 16","54 81 16"]},
            {"type":"ETHERWARP","x":51.5,"y":81.0,"z":16.5,"yaw":-89.31015,"pitch":19.332996,"at":0,"landing":"55.500000 81.050000 16.500000"},
            {"type":"ETHERWARP","x":55.5,"y":81.0,"z":16.5,"yaw":89.881683,"pitch":12.214493,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"49.500000 81.050000 16.500000"}
            """ + "]";

    /**
     * killer560 (2026-10-17): "In Bridges ... after the second dungeon breaker I cannot get it to make that etherwarp ...
     * if it stalls out then it works." His route, exact, in the sim's Bridges, with Secret Aura and Kill Mimic as he
     * plays. Secret Aura flips #1's lever with the Aspect of the Void in hand; #1's warp goes as a right click in the air,
     * so the lever click stays unpaired on the server. #2's breaker opens the hole, and #15's warp down it passes 0.27
     * under the rim from the client's 1.27 eye while the 1.8 server's 1.54 ray meets the rim: on main the warp is taken as
     * the lever click's second half and dropped (a resend a round trip later, on a jar from before 2026-10-16 the 61-tick
     * timeout). That was the sim: on Hypixel a click that old takes no use (use-halfclick-turntick-1223), so the warp goes in
     * its own tick with no Dungeon Breaker use before it. The whole route must run to its end with every secret it routes.
     */
    private void caseBridges(ClientGameTestContext ctx) {
        String saved = room;
        resetRoutes(ctx);
        forgetRunMemory(ctx);
        room = "Bridges";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);                // AOTV 1, Superboom 2, Dungeon Breaker 3, empty 4
            giveSlot(ctx, 4, "BAT_WAND");   // the Spirit Sceptre
            setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            // Node #6's chest is the mimic on some floors and a plain secret chest on others; Secret Aura opens a plain one,
            // and with Auto Close Chest off (its default) the window stays up and the route waits under it for good
            // (final-1027: "held: node #6 PATH waits under a screen (ContainerScreen)" for 60 s). A player closes it.
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);   // the cheat Auto (was the default mode)
            });
            List<JsonObject> nodes = new ArrayList<>();
            for (JsonElement e : JsonParser.parseString(BRIDGES_ROUTE).getAsJsonArray()) {
                nodes.add(e.getAsJsonObject());
            }
            writeRoute(ctx, nodes);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            long m = LogTap.mark();
            startSampling(ctx);
            tpRelY(ctx, 55.5, 59.0, 28.5, 172.139282f, 15.579375f);   // onto start node #1
            boolean ended = waitFor(ctx, 1200, () -> logHas(m, "Route \"Bridges\" complete") || logHas(m, "Stopped"));
            ctx.waitTicks(10);
            stopSampling(ctx);
            int dropped = 0;
            int breakerPaired = 0;
            int essences = 0;
            for (String l : LogTap.since(m)) {
                if (l.contains("[STDOUT]")) {
                    continue;
                }
                if (l.contains("dropped, as on Hypixel") && l.contains("use of ASPECT_OF_THE_VOID")) {
                    dropped++;
                }
                if (l.contains("dropped, as on Hypixel") && l.contains("use of DUNGEONBREAKER")) {
                    breakerPaired++;
                }
                if (l.contains("Wither essence collected")) {
                    essences++;
                }
                if (l.contains("[AutoRoutes]") && (l.contains("acted") || l.contains("landed") || l.contains("paired")
                        || l.contains("await") || l.contains("Stack of") || l.contains("Stopped") || l.contains("complete")
                        || l.contains("no landing") || l.contains("again") || l.contains("Kill Mimic"))
                        || l.contains("dropped") || l.contains("collected") || l.contains("[RightClick] use")) {
                    println("bridges log: " + l);
                }
            }
            boolean paired = logHas(m, "paired the block click at");
            boolean resent = logHas(m, "sending the warp again");
            boolean timedOut = logHas(m, "no landing after");
            boolean complete = logHas(m, "Route \"Bridges\" complete");
            int i15 = logIndex(m, "Node #3 PATH: all 1 warp(s) landed");
            println(String.format(Locale.US, "bridges: ended %s, complete %s, lever click paired first %s (sim paired %d breaker use(s)), "
                            + "warp uses dropped %d, "
                            + "resent %s, timed out %s, #15 landed %s, essences %d, bat %s, mimic/chest %s, item %s", ended,
                    complete, paired, breakerPaired, dropped, resent, timedOut, i15 >= 0, essences,
                    logHas(m, "secret bat killed"), logHas(m, "Node #8 PATH: await 1/1"), logHas(m, "item picked up by you")));
            check(!paired && breakerPaired == 0, "a Dungeon Breaker use went out to pair the lever click (logged " + paired + ", "
                    + breakerPaired + " taken by the sim's server)");
            check(dropped == 0, dropped + " use(s) dropped as the lever click's second half (the warp down the hole)");
            check(!resent && !timedOut, "a warp had to be sent again or timed out (resent " + resent + ", timed out "
                    + timedOut + ")");
            check(i15 >= 0, "#3's path warp down the hole never landed");
            check(complete, "the route did not run to its end");
            check(essences >= 2, "only " + essences + " wither essence(s) collected");
            check(logHas(m, "secret bat killed"), "#9's secret bat was not killed");
            check(logHas(m, "Node #8 PATH: await 1/1"), "#8's await (the chest / mimic) was not met");
            check(logHas(m, "item picked up by you"), "#14's item was not picked up");
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
            });
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            forgetRunMemory(ctx);
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /** 1122-ar-steporder (killer560 2026-11-22: "auto routes arent forcing them to go in order of 1-2-3-4-5 ... it should be
     *  order you step onto them"): manual play, no Autopilot. Five etherwarp nodes, walked onto in the order 4, 2, 5, 1, 3;
     *  each must fire when entered and land where it was saved. Pass 2 puts the start flag on #3 (not #1) with Start
     *  From Start Node Only OFF, and walks 3 (the start node first), 5, 1, 4, 2. */
    private void caseStepOrder(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        try {
            int[][] orders = {{4, 2, 5, 1, 3}, {3, 5, 1, 4, 2}};
            for (int pass = 0; pass < 2; pass++) {
                forgetRunMemory(ctx);
                List<JsonObject> n = new ArrayList<>();
                for (int i = 0; i < 5; i++) {
                    n.add(ew(6 + 4 * i, 6, 6 + 4 * i, 14, pass == 1 && i == 2));
                }
                writeRoute(ctx, n);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, 4.5, 2.5, 0f, 0f);
                ctx.waitTicks(10);
                for (int k : orders[pass]) {
                    int x = 6 + 4 * (k - 1);
                    long m = LogTap.mark();
                    startSampling(ctx);
                    tpRel(ctx, x + 0.5, 6.5, 0f, 0f);
                    boolean acted = waitFor(ctx, 8, () -> logHas(m, "Node #" + k + " ETHERWARP acted"));
                    List<Sample> s = stopSampling(ctx);
                    check(acted, "pass " + pass + ": stepping onto #" + k + " first-in-order-or-not did not fire it ("
                            + LogTap.since(m).stream().filter(l -> l.contains("AutoRoutes")).limit(6).toList() + ")");
                    check(!useTicks(s).isEmpty(), "pass " + pass + ": #" + k + " acted but sent no etherwarp use");
                    check(waitLanded(ctx, x, 14, 40) != null, "pass " + pass + ": #" + k + " did not land at " + x
                            + ",14 (at " + relPos(ctx) + ")");
                    // He walks on by hand: a fresh movement key press is "taking over" and ends the run that waits for the next node.
                    ctx.getInput().holdKey(o -> o.keyUp);
                    ctx.waitTicks(2);
                    ctx.getInput().releaseKey(o -> o.keyUp);
                    println("1122-ar-steporder pass " + pass + ": #" + k + " fired and landed, order so far ok");
                    tpRel(ctx, x + 0.5, 2.5, 0f, 0f);
                    ctx.waitTicks(6);
                }
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
        }
    }

    /**
     * 1018-ar-keyspot-empty, killer560 (2026-10-18): "in some rooms there are two spots [a redstone skull] could be in, so
     * for auto routes it is a bain to make stuff check both because you need an await at each but then one you manually
     * have to click. SO make it such that if a redstone skull could be clicked from a spot but it didnt spawn there then
     * that spot has 1 await prefilled." Redstone Key is built by itself with its key on database spot 0 (19, 66, 7); spot
     * 1 (10, 70, 26) is made empty on the server whatever the jar does. A start node at his recorded spot beside spot 1
     * (7.5, 69, 25.5) with await 1 must be met at once, the log naming the empty key spot; a start node beside spot 0,
     * where the key lies, with await 1 must NOT be met by anything (40 ticks). On main the first waits for good.
     */
    private void caseKeySpotEmpty(ClientGameTestContext ctx) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            caseSkip = "Auto Routes fires nodes only in a cheat build";
            return;
        }
        String saved = room;
        resetRoutes(ctx);
        forgetRunMemory(ctx);
        room = "Redstone Key";
        boolean hook = ctx.computeOnClient(mc -> {
            try {
                Class.forName("com.killer560.hub.roomsim.SimSecrets").getMethod("setKeySpotForTest", int.class)
                        .invoke(null, 0);
                return true;
            } catch (ReflectiveOperationException e) {
                return false;
            }
        });
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));   // the empty slot: the node's use is harmless
            BlockPos spot0 = realNow(ctx, 19, 66, 7);
            BlockPos spot1 = realNow(ctx, 10, 70, 26);
            serverRun(ctx, (server, sp) -> {
                var level = server.overworld();
                if (level.getBlockState(spot1).is(Blocks.PLAYER_HEAD) || level.getBlockState(spot1).is(Blocks.PLAYER_WALL_HEAD)) {
                    level.setBlockAndUpdate(spot1, Blocks.AIR.defaultBlockState());
                }
            });
            ctx.waitTicks(10);
            boolean key0 = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.SecretsFeature",
                    "isRedstoneKey", new Class<?>[]{net.minecraft.world.level.BlockGetter.class, BlockPos.class},
                    new Object[]{mc.level, spot0}));
            boolean empty1 = ctx.computeOnClient(mc -> mc.level.getBlockState(spot1).isAir());
            println("keyspot: hook " + hook + "; spot 0 " + spot0.toShortString() + " holds the key " + key0 + "; spot 1 "
                    + spot1.toShortString() + " empty " + empty1);
            check(key0 && empty1, "premise: the key is not on spot 0 alone (spot 0 key " + key0 + ", spot 1 empty " + empty1 + ")");

            // Beside the empty spot: met at once.
            JsonObject a = new JsonObject();
            a.addProperty("type", "USE_ITEM");
            a.addProperty("x", 7.5);
            a.addProperty("y", 69.0);
            a.addProperty("z", 25.5);
            a.addProperty("yaw", 0f);
            a.addProperty("pitch", 80f);
            a.addProperty("start", true);
            a.addProperty("awaitEnabled", true);
            a.addProperty("await", "SECRET");
            a.addProperty("amount", 1);
            writeRoute(ctx, List.of(a));
            long m = LogTap.mark();
            tpRelY(ctx, 7.5, 69.0, 25.5, 0f, 80f);
            boolean started = waitFor(ctx, 40, () -> logHas(m, "Started \""));
            boolean met = waitFor(ctx, 40, () -> logHas(m, "secrets met"));
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") && (l.contains("await") || l.contains("Started") || l.contains("complete"))) {
                    println("keyspot empty log: " + l);
                }
            }
            boolean named = logHas(m, "never spawned there");
            println("keyspot beside the empty spot: started " + started + ", await met " + met + ", prefilled line " + named);
            stopRoute(ctx);
            check(started, "the route beside the empty key spot never started");
            check(met, "the await beside the key spot the key never spawned at was not met - it waits for a skull that "
                    + "is not there");
            check(named, "the await was met, but not by the empty key spot");

            // Beside the spot holding the key: nothing prefilled, nothing met.
            JsonObject b = a.deepCopy();
            b.addProperty("x", 20.5);
            b.addProperty("y", 67.0);
            b.addProperty("z", 9.5);
            forgetRunMemory(ctx);
            writeRoute(ctx, List.of(b));
            long m2 = LogTap.mark();
            tpRelY(ctx, 20.5, 67.0, 9.5, 0f, 80f);
            boolean started2 = waitFor(ctx, 40, () -> logHas(m2, "Started \""));
            ctx.waitTicks(40);
            boolean met2 = logHas(m2, "secrets met");
            boolean prefilled2 = logHas(m2, "await prefilled");
            println("keyspot beside the key: started " + started2 + ", await met " + met2 + ", prefilled " + prefilled2);
            stopRoute(ctx);
            check(started2, "the control route beside the key never started");
            check(!met2 && !prefilled2, "the await beside the spot that HOLDS the key was met or prefilled");
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the rebuild below matters more
            }
            ctx.runOnClient(mc -> {
                try {
                    Class.forName("com.killer560.hub.roomsim.SimSecrets").getMethod("setKeySpotForTest", int.class)
                            .invoke(null, -1);
                } catch (ReflectiveOperationException ignored) {
                    // a jar without the hook
                }
            });
            forgetRunMemory(ctx);
            resetRoutes(ctx);
            room = saved;
            buildRoom(ctx, 0);
        }
    }

    /**
     * killer560 (2026-10-17, for every room): Kill Mimic with the Spirit Sceptre sends its first two uses straight down,
     * then aims the rest AT the mimic. Chains' trapped chest is six blocks over where he stands, so a floor blast (radius
     * 6) never reaches its mimic: 51 uses down in his log, then the 5-s timeout. Built here: a trapped chest six blocks up
     * and two across. The server must take two uses at pitch 90.0, then uses pointed up at the mimic, and the mimic must
     * die after an aimed use, not to the first two.
     */
    private void caseMimicAim(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 5, "BAT_WAND");
        setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
        int mx = 14;
        int mz = 8;
        int my = F + 6;
        try {
            setBlocks(ctx, Map.of(new int[]{mx, my, mz}, Blocks.TRAPPED_CHEST.defaultBlockState()));
            BlockPos p = realNow(ctx, mx, my, mz);
            try {
                Class<?> c = Class.forName(SIM_MIMIC);
                var f = c.getDeclaredField("mimic");
                f.setAccessible(true);
                f.set(null, p);
                var found = c.getDeclaredField("found");
                found.setAccessible(true);
                found.set(null, false);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));   // the AOTV, as Secret Aura has it
            tpRel(ctx, mx + 2.5, mz + 2.5, 0f, -50f);
            ctx.waitTicks(5);
            long m = LogTap.mark();
            startSampling(ctx);
            rightClick(ctx, mx, my, mz, Direction.DOWN);
            boolean killed = waitFor(ctx, 200, () -> logHas(m, "Mimic of the trapped chest"));
            ctx.waitTicks(5);
            stopSampling(ctx);
            List<float[]> aims = serverUseAims(m);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < Math.min(aims.size(), 8); k++) {
                sb.append(String.format(Locale.US, " (%.2f, %.2f)", aims.get(k)[0], aims.get(k)[1]));
            }
            if (aims.size() > 8) {
                sb.append(" ... ").append(aims.size()).append(" in all");
            }
            for (String l : LogTap.since(m)) {
                if (!l.contains("[STDOUT]") && (l.contains("Kill Mimic") || l.contains("Mimic of"))) {
                    println("mimicaim log: " + l);
                }
            }
            int iAimed = logIndex(m, "used at the mimic");
            int iKill = logIndex(m, "Mimic of the trapped chest");
            println("mimicaim: server uses (pitch, yaw)" + sb + ", killed " + killed + ", first aimed use @" + iAimed
                    + ", kill @" + iKill);
            check(logHas(m, "watching for its mimic"), "the trapped-chest click was not seen");
            check(aims.size() >= 3, "the server took only " + aims.size() + " Spirit Sceptre use(s) - the mimic died to "
                    + "the straight-down ones (nothing aimed was measured)");
            check(aims.get(0)[0] == 90.0f && aims.get(1)[0] == 90.0f, "the first two uses were not at pitch 90.0:" + sb);
            for (int k = 2; k < aims.size(); k++) {
                check(aims.get(k)[0] < 0f, "use " + (k + 1) + " was at pitch " + aims.get(k)[0]
                        + " - not aimed up at the mimic:" + sb);
            }
            check(killed, "the mimic did not die to the aimed uses");
            check(iAimed >= 0 && iKill > iAimed, "the mimic did not die after an aimed use (aimed @" + iAimed + ", kill @"
                    + iKill + ")");
        } finally {
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
            killMimicOnServer(ctx);
            ctx.waitTicks(10);
        }
    }

    /**
     * 96-ar-1201-both-* (killer560, 2026-12-01: Crypt Weapon "Both"). A lone crypt node at (15, 15) with the Hyperion and the
     * Spirit Sceptre in the hotbar and one sim crypt mob already standing at x {@code mobX} (3 blocks out = inside the
     * Hyperion's blast, 8 = outside it). The server's own use lines say which item went out ("[Sim] Wither Impact at" /
     * "[Sim] Spirit Sceptre at"): all of them must be {@code serverTag}'s, at least one, the node's Both line must name
     * {@code expect}, and the crypt mob must be dead with the node finished. {@code lowMana}: the action bar reads 100/2000
     * mana first, so the mob in the blast still gets the sceptre.
     */
    private void caseWeaponBoth(ClientGameTestContext ctx, String label, int mobX, String expect, String serverTag,
                                boolean lowMana) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        clearCryptMobs(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        int attack0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getCryptAttackTicks"));
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 200));
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "BOTH");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            writeRoute(ctx, List.of(cryptNode(15, 15, 0f, 30f, true, 0)));
            waitFor(ctx, 40, () -> !running(ctx));
            spawnCryptMob(ctx, mobX, 15);
            check(waitFor(ctx, 60, () -> clientCryptMobs(ctx).size() == 1), "the crypt mob never stood in the client's world");
            if (lowMana) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.playerstats.PlayerStatsFeature",
                        "noteManaShort", new Class<?>[]{String.class}, new Object[]{"§b100/2000✎ Mana"}));
            }
            long m = LogTap.mark();
            check(arm(ctx, 15, 15, 0f, 30f), "the crypt node did not start");
            boolean done = waitFor(ctx, 260, () -> logHas(m, "\" complete") || logHas(m, "up, moving on"));
            int hype = 0;
            int sceptre = 0;
            String both = null;
            for (String l : LogTap.since(m)) {
                if (l.contains("[STDOUT]")) {
                    continue;
                }
                hype += l.contains("[Sim] Wither Impact at") ? 1 : 0;
                sceptre += l.contains("[Sim] Spirit Sceptre at") ? 1 : 0;
                if (l.contains("node, Both: ")) {
                    both = l.substring(l.indexOf("node, Both: "));
                }
                if (l.contains("CRYPT") || l.contains("Both")) {
                    println("both-" + label + " log: " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
            }
            int alive = clientCryptMobs(ctx).size();
            println("both-" + label + ": server Wither Impact " + hype + ", Spirit Sceptre " + sceptre + ", mob alive " + alive
                    + ", done " + done + ", choice " + both);
            check(both != null && both.startsWith("node, Both: " + expect), "Both chose " + both + ", expected " + expect);
            int own = "Wither Impact".equals(serverTag) ? hype : sceptre;
            int other = "Wither Impact".equals(serverTag) ? sceptre : hype;
            check(own >= 1, "the server took no " + serverTag + " use (the feature did not act)");
            check(other == 0, "the server also took " + other + " use(s) of the other item");
            check(alive == 0, "the crypt mob is still alive");
            check(done, "the crypt node did not finish");
        } finally {
            stopRoute(ctx);
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", attack0));
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.playerstats.PlayerStatsFeature", "resetManaReading"));
        }
    }

    // ============================================================================================ crypt-aim (2026-10-15)

    private static final String PRINCE_TAG = "\u2694 Prince Alexander 60,000\u2764";

    /** A sim crypt mob's name: Hypixel's tag, "⚔ Crypt Undead 512.6k❤" or "⚔ Prince ..." (mod crypt-aim-2-1016),
     *  or the older bare "Crypt Undead" / "Crypt Prince" of a jar from before it. */
    private static boolean isCryptTag(String name) {
        return name.contains("Crypt Undead") || name.contains("Crypt Prince") || name.contains("Prince ");
    }

    /** Every sim crypt mob (a zombie named "Crypt ...") removed on the server. */
    static void clearCryptMobs(ClientGameTestContext ctx) {
        serverRun(ctx, (server, sp) -> {
            List<net.minecraft.world.entity.Entity> gone = new ArrayList<>();
            for (var e : server.overworld().getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie && e.hasCustomName()
                        && isCryptTag(e.getCustomName().getString())) {
                    gone.add(e);
                }
            }
            gone.forEach(net.minecraft.world.entity.Entity::discard);
        });
    }

    /** The client's living crypt mobs (named "Crypt ..."): id to its real position. */
    static Map<Integer, Vec3> clientCryptMobs(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Map<Integer, Vec3> out = new LinkedHashMap<>();
            for (var e : mc.level.entitiesForRendering()) {
                if (e instanceof net.minecraft.world.entity.LivingEntity l && !(e instanceof net.minecraft.world.entity
                        .decoration.ArmorStand) && l.isAlive() && !l.isDeadOrDying() && l.hasCustomName()
                        && isCryptTag(l.getCustomName().getString())) {
                    out.put(l.getId(), l.position());
                }
            }
            return out;
        });
    }

    private static void spawnCryptMob(ClientGameTestContext ctx, int x, int z) {
        spawnCryptMob(ctx, x, z, false);
    }

    private static void spawnCryptMob(ClientGameTestContext ctx, int x, int z, boolean prince) {
        BlockPos p = realNow(ctx, x, F, z);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "spawnCrypt",
                new Class<?>[]{Minecraft.class, BlockPos.class, boolean.class}, new Object[]{mc, p, prince}));
    }

    /**
     * 96-ar-1015-cryptaim (killer560, 2026-10-15): "make the crypt node follow the same logic as bat where it will try to
     * look at a crypt as well. If there are two or more that spawned have it do 2 bats at each before moving on." A lone
     * Spirit Sceptre crypt node in the middle of the arena (15, 15); crypt mobs (SimMobs.spawnCrypt, the sim's real
     * "Crypt Undead") stand 9 blocks out, 15+ blocks from each other, so neither the straight-down blasts nor one mob's
     * blast reaches another. Variants: 1 mob, 2 mobs, 3 mobs with the third spawned only after the node's first aimed use
     * (a late spawn), and 2 mobs that are already standing when the node arms and are too tough to die (1000 health),
     * where the node must give each exactly its 2 uses and move on. Every variant: the server's first two sceptre uses
     * at pitch 90.0, then aimed uses whose yaw points at each mob (within 12 degrees) - exactly 2 for a tough one, 1 or 2
     * for a sim crypt mob, which has one health and so can die to the first bat before the second is due - every mob
     * dead (except the tough ones), nothing aimed elsewhere, and the route complete within a tick of the last mob's death (the last bat's landing for the tough
     * ones). Then a Hyperion control: every use stays at 90.0.
     */
    private void caseCryptRoom(ClientGameTestContext ctx, String name, double x, double y, double z, float boomYaw,
                               float boomPitch, float yaw, float pitch, boolean again) {
        String saved = room;
        resetRoutes(ctx);
        clearCryptMobs(ctx);
        room = name;
        try {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, name})));
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
            ctx.waitFor(mc -> {
                Object f = ModUnderTest.staticCall(FRAME, "current");
                return f != null && String.valueOf(f).contains(name) && mc.player.onGround();
            }, 1200);
            clearCryptMobs(ctx);
            giveHotbar(ctx);
            giveSlot(ctx, 5, "BAT_WAND");
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            JsonObject boom = node("BOOM", 0, 0, boomYaw, boomPitch);
            boom.addProperty("start", true);
            JsonObject crypt = node("CRYPT", 0, 0, yaw, pitch);
            for (JsonObject n : List.of(boom, crypt)) {
                n.addProperty("x", x);
                n.addProperty("y", y);
                n.addProperty("z", z);
            }
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
            writeRoute(ctx, List.of(boom, crypt));

            long first = LogTap.mark();
            tpRelY(ctx, x, y, z, boomYaw, boomPitch);
            int end = waitLog(ctx, first, 300, "Node #2 CRYPT: every crypt mob", "Node #2 CRYPT: 1 kill", "up, moving on",
                    "nothing to kill", "Stopped");
            ctx.waitTicks(3);
            List<String> where = ctx.computeOnClient(mc -> {
                List<String> out = new ArrayList<>();
                for (var e : mc.level.entitiesForRendering()) {
                    if (e.isAlive() && e.hasCustomName() && isCryptTag(e.getCustomName().getString())) {
                        out.add(String.format(Locale.US, "(%.1f %.1f %.1f) from him at (%.1f %.1f %.1f)", e.getX(), e.getY(),
                                e.getZ(), mc.player.getX(), mc.player.getY(), mc.player.getZ()));
                    }
                }
                return out;
            });
            println(name + " run 1: end " + end + ", crypt mobs still standing " + where);
            check(logHas(first, "crypts opened=1"), "premise: the boom opened no crypt");
            check((end == 0 || end == 1) && where.isEmpty(), name + ": the crypt node did not kill the crypt's undead (end " + end
                    + ", still standing " + where + ")");
            if (!again) {
                return;
            }
            stopRoute(ctx);
            tpRelY(ctx, x + 4, y, z, boomYaw, boomPitch);
            ctx.waitTicks(10);
            stopRoute(ctx);
            long second = LogTap.mark();
            tpRelY(ctx, x, y, z, boomYaw, boomPitch);
            int skipped = waitLog(ctx, second, 100, "it blew its wall earlier this run");
            // Done either way: by the kill run 1 remembered, or by its boom's wall being gone with no crypt mob left.
            int done = waitLog(ctx, second, 200, "Node #2 CRYPT: its crypts were already killed earlier this run",
                    "Node #2 CRYPT: already done", "up, moving on", "nothing to kill",
                    "Node #2 CRYPT: every crypt mob", "Stopped");
            ctx.waitTicks(10);
            println(name + " run 2: boom skipped " + (skipped == 0) + ", crypt end " + done + ", gave up "
                    + logHas(second, "gave up on") + ", use held " + logHas(second, "CRYPT: use key held down"));
            check(skipped == 0, "premise: run 2 did not skip the blown boom");
            check((done == 0 || done == 1) && !logHas(second, "gave up on") && !logHas(second, "CRYPT: use key held down"),
                    name + " run 2: the crypt node did not count its crypt as done (end " + done + ")");
        } finally {
            stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
            clearCryptMobs(ctx);
            resetRoutes(ctx);
            room = saved;
        }
    }

    private void caseCryptAim(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        clearCryptMobs(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        List<String> failures = new ArrayList<>();
        int attack0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getCryptAttackTicks"));
        int[][] spots = {{24, 15}, {11, 23}, {11, 7}};
        // label, mob count, late (the last one spawns after the first aimed use), tough (pre-spawned, 1000 health)
        Object[][] variants = {{"1 mob", 1, false, false}, {"2 mobs", 2, false, false}, {"3 mobs, one late (a prince)", 3, true, false},
                {"2 tough mobs already there", 2, false, true}};
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 200));
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            for (Object[] v : variants) {
                String label = (String) v[0];
                int n = (Integer) v[1];
                boolean late = (Boolean) v[2];
                boolean tough = (Boolean) v[3];
                stopRoute(ctx);
                clearCryptMobs(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                writeRoute(ctx, List.of(cryptNode(15, 15, 0f, 30f, true, 0)));
                waitFor(ctx, 40, () -> !running(ctx));
                if (tough) {
                    for (int k = 0; k < n; k++) {
                        spawnCryptMob(ctx, spots[k][0], spots[k][1]);
                    }
                    ctx.waitTicks(3);
                    serverRun(ctx, (server, sp) -> {
                        for (var e : server.overworld().getAllEntities()) {
                            if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie z && z.hasCustomName()
                                    && isCryptTag(z.getCustomName().getString())) {
                                z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                                        .setBaseValue(1000.0);
                                z.setHealth(1000f);
                            }
                        }
                    });
                    if (!waitFor(ctx, 60, () -> clientCryptMobs(ctx).size() == n)) {
                        failures.add(label + ": the crypt mobs never stood in the client's world - nothing measured");
                        continue;
                    }
                }
                long m = LogTap.mark();
                if (!arm(ctx, 15, 15, 0f, 30f)) {
                    failures.add(label + ": the crypt node did not start");
                    continue;
                }
                if (!tough) {
                    // Spawned as a Superboom opens a crypt: the node is already running when they appear.
                    for (int k = 0; k < (late ? n - 1 : n); k++) {
                        spawnCryptMob(ctx, spots[k][0], spots[k][1]);
                    }
                }
                Map<Integer, Vec3> seen = new LinkedHashMap<>();
                boolean lateSpawned = !late;
                int allGoneTick = -1;
                int doneTick = -1;
                int completeTick = -1;
                for (int t = 0; t < 260 && completeTick < 0; t++) {
                    ctx.waitTicks(1);
                    Map<Integer, Vec3> alive = clientCryptMobs(ctx);
                    seen.putAll(alive);
                    if (!lateSpawned && logHas(m, "use 1/2 at crypt mob")) {
                        // A prince, so both of Hypixel's crypt-mob tags are read.
                        spawnCryptMob(ctx, spots[n - 1][0], spots[n - 1][1], true);
                        lateSpawned = true;
                    }
                    if (allGoneTick < 0 && seen.size() == n && alive.isEmpty()) {
                        allGoneTick = t;
                    }
                    if (doneTick < 0 && logHas(m, "every crypt mob dead or given its")) {
                        doneTick = t;
                    }
                    if (logHas(m, "\" complete")) {
                        completeTick = t;
                    }
                }
                List<float[]> aims = serverUseAims(m);
                StringBuilder sb = new StringBuilder();
                for (float[] a : aims) {
                    sb.append(String.format(Locale.US, " (%.2f, %.2f)", a[0], a[1]));
                }
                int aliveAfter = clientCryptMobs(ctx).size();
                println(String.format(Locale.US, "cryptaim %s: server uses (pitch, yaw)%s; mobs seen %d, alive after %d,"
                                + " all gone at t%d, node done at t%d, route complete at t%d", label, sb, seen.size(),
                        aliveAfter, allGoneTick, doneTick, completeTick));
                for (String l : LogTap.since(m)) {
                    if (l.contains("CRYPT")) {
                        println("  " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                    }
                }
                if (seen.size() != n) {
                    failures.add(label + ": " + seen.size() + " crypt mob(s) seen on the client, " + n + " spawned");
                    continue;
                }
                if (aims.size() < 2 || aims.get(0)[0] != 90.0f || aims.get(1)[0] != 90.0f) {
                    failures.add(label + ": the first two uses were not straight down:" + sb);
                }
                List<float[]> aimed = aims.size() > 2 ? aims.subList(2, aims.size()) : List.of();
                BlockPos nodeReal = realNow(ctx, 15, F, 15);
                int matched = 0;
                for (Map.Entry<Integer, Vec3> e : seen.entrySet()) {
                    Vec3 p = e.getValue();
                    float want = (float) Math.toDegrees(Math.atan2(-(p.x - (nodeReal.getX() + 0.5)),
                            p.z - (nodeReal.getZ() + 0.5)));
                    int at = 0;
                    for (float[] a : aimed) {
                        if (!Float.isNaN(a[1]) && a[0] < 60f
                                && Math.abs(net.minecraft.util.Mth.wrapDegrees(a[1] - want)) <= 12f) {
                            at++;
                        }
                    }
                    matched += at;
                    // A tough mob takes exactly its 2; a sim crypt mob dies to the first bat's blast (one health), often
                    // before the second use is due, and a dead mob is not shot again.
                    if (tough ? at != 2 : at < 1 || at > 2) {
                        failures.add(String.format(Locale.US, "%s: %d aimed use(s) at the mob at bearing %.1f, not %s",
                                label, at, want, tough ? "2" : "1 or 2"));
                    }
                }
                // "2 bats at each before moving on": a mob's uses come together, never split by another mob's (mod
                // crypt-aim-2-1016 - its own bat in flight once read as a wall and split them).
                List<Integer> order = new ArrayList<>();
                for (float[] a : aimed) {
                    int k = 0;
                    for (Vec3 p : seen.values()) {
                        float want = (float) Math.toDegrees(Math.atan2(-(p.x - (nodeReal.getX() + 0.5)),
                                p.z - (nodeReal.getZ() + 0.5)));
                        if (!Float.isNaN(a[1]) && Math.abs(net.minecraft.util.Mth.wrapDegrees(a[1] - want)) <= 12f) {
                            if (order.isEmpty() || order.get(order.size() - 1) != k) {
                                if (order.contains(k)) {
                                    failures.add(label + ": the uses at one mob were split by another's: " + sb);
                                }
                                order.add(k);
                            }
                        }
                        k++;
                    }
                }
                if (aimed.size() != matched) {
                    failures.add(label + ": " + (aimed.size() - matched) + " use(s) after the first two aimed at no crypt mob");
                }
                if (completeTick < 0) {
                    failures.add(label + ": the route never completed (node done " + (doneTick >= 0) + ")");
                } else if (doneTick < 0) {
                    failures.add(label + ": the route completed without the node's every-crypt-mob line");
                }
                if (tough) {
                    if (aliveAfter != n) {
                        failures.add(label + ": a 1000-health mob died (" + aliveAfter + " left)");
                    }
                } else {
                    if (aliveAfter != 0) {
                        failures.add(label + ": " + aliveAfter + " crypt mob(s) still alive");
                    }
                    if (allGoneTick >= 0 && completeTick >= 0 && completeTick - allGoneTick > 1) {
                        failures.add(label + ": the route went on " + (completeTick - allGoneTick)
                                + " ticks after the last crypt mob died");
                    }
                }
                stopRoute(ctx);
            }

            // ---- Hyperion: keeps looking down, whatever crypt mob stands there ----
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 30));
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            writeRoute(ctx, List.of(cryptNode(15, 15, 0f, 30f, true, 0)));
            waitFor(ctx, 40, () -> !running(ctx));
            spawnCryptMob(ctx, spots[0][0], spots[0][1]);
            ctx.waitTicks(10);
            long mh = LogTap.mark();
            if (!arm(ctx, 15, 15, 0f, 30f)) {
                failures.add("Hyperion: the crypt node did not start");
            } else {
                waitFor(ctx, 120, () -> logHas(mh, "\" complete") || logHas(mh, "up, moving on"));
                List<String> pitches = serverUsePitches(mh);
                println("cryptaim Hyperion: server use pitches " + pitches);
                if (pitches.isEmpty()) {
                    failures.add("Hyperion: the server took no use");
                }
                for (String p : pitches) {
                    if (!"90.0".equals(p)) {
                        failures.add("Hyperion: a use went out at pitch " + p + " - the Hyperion must keep looking down");
                    }
                }
                if (logHas(mh, "at crypt mob")) {
                    failures.add("Hyperion: the node aimed at a crypt mob");
                }
            }
        } finally {
            stopRoute(ctx);
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", attack0));
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /**
     * killer560 (2026-10-15): "the bat node should sense whether a bat is there on arrival as well, not just if it
     * spawns. It is fully possible someone else got close to a secret and spawned it in so the bat node gets there with
     * it already spawned and never kills it." The secret bat is spawned and standing (100 max health) BEFORE the route
     * is even written, so no spawn is ever seen inside the node's window; the bat node must still find it, use the
     * weapon and count its death. Hyperion and Spirit Sceptre.
     */
    private void caseBatPresent(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        List<String> failures = new ArrayList<>();
        try {
            String[] weapons = {"HYPERION", "SPIRIT_SCEPTRE"};
            int[] xs = {19, 8};
            for (int i = 0; i < 2; i++) {
                int x = xs[i];
                String weapon = weapons[i];
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", weapon);
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
                // The bat first, a few blocks from the node, spawned by the server as a teammate's approach would.
                spawnBatAt(ctx, x, F + 2, 13);
                boolean standing = waitFor(ctx, 80, () -> ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                                && !b.isDeadOrDying()) {
                            return true;
                        }
                    }
                    return false;
                }));
                if (!standing) {
                    failures.add(weapon + ": the secret bat never stood in the world - nothing measured");
                    continue;
                }
                ctx.waitTicks(20);
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                long w = LogTap.mark();
                writeRoute(ctx, List.of(bat));
                check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), weapon + ": the bat route never loaded");
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
                boolean done = waitFor(ctx, 160, () -> logHas(m, "BAT: 1 kill(s)"));
                boolean acted = logHas(m, "BAT acted");
                println("batpresent " + weapon + ": acted " + acted + ", 1 kill " + done);
                if (!acted) {
                    failures.add(weapon + ": the bat node never acted");
                }
                if (!done) {
                    failures.add(weapon + ": the bat that was already there was never counted as killed");
                }
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                clearSecretBats(ctx);
            }
        } finally {
            stopRoute(ctx);
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /**
     * batnode-nobat-1129 (his run 5, 22:29: Diagonal #3 and Pipes #23 held 1.5 s each and were given up although the
     * server had counted both secrets). vanish: the standing secret bat is REMOVED alive (no death state, as Hypixel
     * did) right after the node's first use; the node must count that as the kill. gone: a bat counted when it appeared
     * (the route walked past) is no longer in the world when the bat node arrives; the node must not hold or give up.
     */
    private void caseBatVanish(ClientGameTestContext ctx, boolean vanish) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        List<String> failures = new ArrayList<>();
        try {
            int x = 19;
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            forgetRunMemory(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
            if (vanish) {
                spawnBatAt(ctx, x, F + 2, 13);
                if (!waitFor(ctx, 80, () -> ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f) {
                            return true;
                        }
                    }
                    return false;
                }))) {
                    failures.add("the secret bat never stood in the world - nothing measured");
                }
                // The sim's own blast must not kill it: this bat is taken away alive.
                serverRun(ctx, (server, sp) -> {
                    for (var e : server.overworld().getAllEntities()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat) {
                            dev.testkit.compat.McEntities.setInvulnerable(e, true);
                        }
                    }
                });
            } else {
                BlockPos at = realNow(ctx, x, F + 2, 13);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(ArRouteMemoryCases.MEMORY, "gotSecret",
                        new Class<?>[]{String.class, net.minecraft.world.phys.Vec3.class, String.class},
                        new Object[]{"bat 424242", new net.minecraft.world.phys.Vec3(at.getX() + 0.5, at.getY() + 0.5,
                                at.getZ() + 0.5), "bat spawned at " + at.toShortString()}));
            }
            ctx.waitTicks(10);
            JsonObject bat = node("BAT", x, 10, 0f, 30f);
            bat.addProperty("start", true);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(bat));
            check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), "the bat route never loaded");
            long m = LogTap.mark();
            tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
            if (vanish) {
                // The first use is out; Hypixel then takes the bat away alive.
                if (waitFor(ctx, 60, () -> logHas(m, "BAT acted"))) {
                    clearSecretBats(ctx);
                }
            }
            boolean counted = waitFor(ctx, 160, () -> logHas(m, vanish ? "BAT: 1 kill(s)" : "already died within"));
            boolean gaveUp = logHas(m, "no kill in") || logHas(m, "gave up on");
            boolean acted = logHas(m, "BAT acted");
            boolean sawVanish = logHas(m, "vanished alive");
            println("batvanish " + vanish + ": counted " + counted + ", gave up " + gaveUp + ", acted " + acted
                    + ", vanished-line " + sawVanish);
            if (!counted) {
                failures.add("the node never counted the bat as done");
            }
            if (gaveUp) {
                failures.add("the node gave up on a bat that was already taken");
            }
            if (vanish && !sawVanish) {
                failures.add("the mod never saw the bat vanish alive (the sim killed it first - nothing measured)");
            }
            if (!vanish && acted) {
                failures.add("the node held its weapon on a bat that was already counted and gone");
            }
            waitFor(ctx, 40, () -> !running(ctx));
        } finally {
            stopRoute(ctx);
            clearSecretBats(ctx);
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /**
     * killer560 (2026-10-13): "if i step on a dungeon breaker node until another node fires it should still be able to
     * mine so for instance if it mines the blocks out from under its feet and starts falling then it should keep mining
     * as it falls." A seven-high stone pillar; he stands on top on the node, whose blocks are the whole pillar. From the top
     * only the upper ones are in reach; the rest must go as he falls past them, after the node itself has finished.
     */
    private void caseBreakerFall(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int top = 7;
        try {
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
            Map<int[], BlockState> put = new HashMap<>();
            JsonArray blocks = new JsonArray();
            for (int y = 0; y < top; y++) {
                put.put(new int[]{13, F + y, 12}, Blocks.STONE.defaultBlockState());
                put.put(new int[]{13, F + y, 11}, Blocks.STONE.defaultBlockState()); // the approach column, kept
                blocks.add("13 " + (F + y) + " 12");
            }
            setBlocks(ctx, put);
            JsonObject br = node("DUNGEON_BREAKER", 13, 12, 0f, 90f);
            br.addProperty("y", (double) (F + top));
            br.add("blocks", blocks);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            tpRelY(ctx, 13.5, F + top, 11.5, 0f, 90f);
            ctx.waitTicks(60);   // charges back up
            int broken0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "lingerBroken"));
            long m = LogTap.mark();
            tpRelY(ctx, 13.5, F + top, 12.5, 0f, 90f);
            boolean gone = waitFor(ctx, 160, () -> {
                for (int y = 0; y < top; y++) {
                    if (!blockAir(ctx, 13, F + y, 12)) {
                        return false;
                    }
                }
                return true;
            });
            ctx.waitTicks(20);
            int broken = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "lingerBroken")) - broken0;
            Vec3 at = relPos(ctx);
            int standing = 0;
            for (int y = 0; y < top; y++) {
                standing += blockAir(ctx, 13, F + y, 12) ? 0 : 1;
            }
            println("breaker fall: node acted " + logHas(m, "DUNGEON_BREAKER acted") + ", all gone " + gone + " ("
                    + standing + " left), " + broken + " broken after the node finished, now at y " + at.y
                    + " (floor " + F + ")");
            check(logHas(m, "DUNGEON_BREAKER acted"), "the breaker node never fired");
            check(broken >= 2, "only " + broken + " block(s) were broken after the node finished - nothing mined while falling");
            check(gone, standing + " block(s) of the pillar are still standing");
            check(Math.abs(at.y - F) < 0.2, "he did not fall to the floor (y " + at.y + ")");
        } finally {
            stopRoute(ctx);
        }
    }

    /**
     * ar-breaker-linger-stall-1129: his Spider node #14 (17 blocks, Burst Multi Break) broke two blocks and gave up the
     * rest with "burst block(s) never on the look the server had" after three turns; node #15's warp then waited 148
     * ticks on a standing block. The same 17 blocks in stone round the node (relative to it, as the room file has them):
     * every one within the breaker's reach must be gone a second after the node fires, and none may be given up.
     */
    private void caseBreakerSpiderBurst(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        // Spider's node #14 blocks as "x y z" with the node at (24, 92, 34), moved to (10, F, 10).
        String[] spider = {"24 92 35", "24 93 36", "24 92 36", "25 93 36", "25 92 36", "25 93 37", "25 92 37", "25 93 35",
                "25 92 35", "25 91 37", "26 91 37", "26 90 37", "26 89 36", "26 90 38", "26 89 37", "26 90 36", "26 89 35"};
        try {
            setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
            Map<int[], BlockState> put = new HashMap<>();
            JsonArray blocks = new JsonArray();
            List<int[]> cells = new ArrayList<>();
            for (String s : spider) {
                String[] p = s.split(" ");
                int[] c = {Integer.parseInt(p[0]) - 14, F + Integer.parseInt(p[1]) - 92, Integer.parseInt(p[2]) - 24};
                cells.add(c);
                put.put(c, Blocks.STONE.defaultBlockState());
                blocks.add(c[0] + " " + c[1] + " " + c[2]);
            }
            setBlocks(ctx, put);
            JsonObject br = node("DUNGEON_BREAKER", 10, 10, 19.27f, 13.57f);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            tpRel(ctx, 10.5, 8.5, 19.27f, 13.57f);
            // Sneaking, as he was (the warp before it): from the crouched eye all 17 lie within 4.5 by their box, two of
            // them (12,-2,14) (12,-3,13) only by a corner - the ray to their centers enters past 4.5, so a turn to the
            // center never struck them and the burst gave them up with the rest of its queue.
            ctx.getInput().holdKey(o -> o.keyShift);
            ctx.waitTicks(60);   // charges back up
            long m = LogTap.mark();
            tpRel(ctx, 10.5, 10.5, 19.27f, 13.57f);
            waitFor(ctx, 80, () -> logHas(m, "DUNGEON_BREAKER finished"));
            ctx.waitTicks(10);
            int standing = 0;
            StringBuilder left = new StringBuilder();
            for (int[] c : cells) {
                if (!blockAir(ctx, c[0], c[1], c[2])) {
                    standing++;
                    left.append(" (").append(c[0]).append(',').append(c[1] - F).append(',').append(c[2]).append(')');
                }
            }
            println("spider burst: node acted " + logHas(m, "DUNGEON_BREAKER acted") + ", gave up " + logHas(m, "never on the look")
                    + ", " + standing + " of " + cells.size() + " still standing" + left);
            check(logHas(m, "DUNGEON_BREAKER acted"), "the breaker node never fired");
            check(!logHas(m, "never on the look"), "a burst block was given up on the look the server had");
            check(standing == 0, standing + " of the node's blocks are still standing:" + left);
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
            stopRoute(ctx);
        }
    }

    /**
     * spider-pick-hold-1229: his Spider node #14 lists two blocks the breaker reaches only from the crouched eye (4.43
     * against 4.65 standing). He lands on it from a warp, sneaking, and its await takes a tick or two: the await let go
     * of the sneak, those two were left standing, and the path behind it waited 10 ticks on one. Every listed block must
     * be gone once the node is done.
     */
    private void caseCrouchPick(ClientGameTestContext ctx) {
        // Node #14 blocks relative to his node (24, 92, 34): the two crouched-only ones and two near ones.
        int[][] rel = {{2, -2, 4}, {2, -3, 3}, {1, 0, 2}, {0, 0, 1}};
        List<String> bad = new ArrayList<>();
        try {
            for (String style : new String[]{"BURST", "LEGIT_MULTI"}) {
                resetRoutes(ctx);
                arena(ctx, false);
                giveHotbar(ctx);
                setArEnum(ctx, "setBreakStyle", "BreakStyle", style);
                Map<int[], BlockState> put = new HashMap<>();
                JsonArray blocks = new JsonArray();
                for (int[] b : rel) {
                    int[] c = {10 + b[0], F + b[1], 10 + b[2]};
                    put.put(c, Blocks.STONE.defaultBlockState());
                    blocks.add(c[0] + " " + c[1] + " " + c[2]);
                }
                setBlocks(ctx, put);
                JsonObject br = node("DUNGEON_BREAKER", 10, 10, 0f, 0f);
                br.add("blocks", blocks);
                br.addProperty("awaitEnabled", true);
                br.addProperty("await", "DELAY");
                br.addProperty("amount", 100);
                writeRoute(ctx, List.of(ew(10, 5, 10, 10, true), br, ew(10, 10, 18, 10, false)));
                float yaw = relYawTo(10, 5, 10, 10);
                float pitch = pitchTo(10, 5, 10, 10);
                tpRel(ctx, 7.5, 5.5, yaw, pitch);
                ctx.waitTicks(60);   // charges back up
                long m = LogTap.mark();
                tpRel(ctx, 10.5, 5.5, yaw, pitch);
                boolean finished = waitFor(ctx, 120, () -> logHas(m, "DUNGEON_BREAKER finished"));
                ctx.waitTicks(20);
                StringBuilder left = new StringBuilder();
                for (int[] b : rel) {
                    if (!blockAir(ctx, 10 + b[0], F + b[1], 10 + b[2])) {
                        left.append(" (").append(b[0]).append(',').append(b[1]).append(',').append(b[2]).append(')');
                    }
                }
                println("crouch pick " + style + ": finished " + finished + ", still standing" + (left.isEmpty() ? " none" : left));
                for (String l : LogTap.since(m)) {
                    if (l.contains("DUNGEON_BREAKER") || l.contains("Breaker") || l.contains("Sneak ")) {
                        println("  " + l);
                    }
                }
                if (!finished) {
                    bad.add(style + ": the breaker node never finished");
                } else if (!left.isEmpty()) {
                    bad.add(style + ": still standing after the node:" + left);
                }
                stopRoute(ctx);
            }
            check(bad.isEmpty(), String.join("; ", bad));
        } finally {
            stopRoute(ctx);
        }
    }

    /**
     * 96-ar-1202-burst-looks (breakerburst-1202): Burst breaker nodes shaped like two of killer560's own from his 12-02 run.
     * List A (his #3, eleven blocks, 5 ticks in his log) needs two looks (nine blocks, then two) and he lands on it by
     * etherwarp: two ticks, the first on the tick the node fires. List B (his #6, eight blocks, 6 ticks) needs two looks and is
     * also reached by etherwarp: two ticks. An origin jar turns to one block a tick and takes longer on both.
     */
    private void caseBurstLooks(ClientGameTestContext ctx) {
        int[][] listA = {{0, 0, 1}, {-1, 0, 1}, {-2, 0, 2}, {-2, 0, 1}, {-1, 1, 1}, {-2, 1, 2}, {-2, 1, 1}, {-1, 1, 2},
                {-2, 1, 3}, {-2, 0, 3}, {-1, 0, 2}};
        int[][] listB = {{0, 2, -1}, {0, 3, -1}, {0, 4, -1}, {0, 5, -1}, {0, 5, -2}, {-1, 4, -1}, {-2, 3, -1}, {-2, 4, -1}};
        List<String> bad = new ArrayList<>();
        try {
            for (int run = 0; run < 2; run++) {
                int[][] list = run == 0 ? listA : listB;
                int most = 2;
                String tag = run == 0 ? "A (11 blocks, two looks)" : "B (8 blocks, two looks)";
                resetRoutes(ctx);
                arena(ctx, false);
                giveHotbar(ctx);
                setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
                Map<int[], BlockState> put = new HashMap<>();
                JsonArray blocks = new JsonArray();
                for (int[] b : list) {
                    put.put(new int[]{12 + b[0], F + b[1], 14 + b[2]}, Blocks.STONE.defaultBlockState());
                    blocks.add((12 + b[0]) + " " + (F + b[1]) + " " + (14 + b[2]));
                }
                setBlocks(ctx, put);
                // The warp comes from the side the list leaves open (A stands at z+, B at z-).
                int fromZ = run == 0 ? 7 : 21;
                JsonObject br = node("DUNGEON_BREAKER", 12, 14, 0f, 0f);
                br.add("blocks", blocks);
                writeRoute(ctx, List.of(ew(12, fromZ, 12, 14, true), br));
                float yaw = relYawTo(12, fromZ, 12, 14);
                float pitch = pitchTo(12, fromZ, 12, 14);
                tpRel(ctx, 9.5, fromZ + 0.5, yaw, pitch);
                ctx.waitTicks(60);   // charges back up
                int answers = breakerAnswerTurns(ctx);
                long m = LogTap.mark();
                tpRel(ctx, 12.5, fromZ + 0.5, yaw, pitch);
                boolean finished = waitFor(ctx, 120, () -> logHas(m, "DUNGEON_BREAKER finished"));
                ctx.waitTicks(10);
                int fired = -1;
                java.util.TreeMap<Integer, Integer> ticks = new java.util.TreeMap<>();
                for (String l : LogTap.since(m)) {
                    java.util.regex.Matcher f = java.util.regex.Pattern.compile("DUNGEON_BREAKER begins.*run tick (\\d+)").matcher(l);
                    if (f.find()) {
                        fired = Integer.parseInt(f.group(1));
                    }
                    java.util.regex.Matcher d = java.util.regex.Pattern.compile("Breaker dig sent: START_DESTROY_BLOCK.*at tick (\\d+)").matcher(l);
                    if (d.find()) {
                        ticks.merge(Integer.parseInt(d.group(1)), 1, Integer::sum);
                    }
                }
                int standing = 0;
                for (int[] b : list) {
                    standing += blockAir(ctx, 12 + b[0], F + b[1], 14 + b[2]) ? 0 : 1;
                }
                int took = fired < 0 || ticks.isEmpty() ? -1 : ticks.lastKey() - fired + 1;
                int turns = breakerAnswerTurns(ctx) - answers;
                println("burst looks " + tag + ": fired at run tick " + fired + ", digs per tick " + ticks + ", ticks from fire to last dig "
                        + took + " (want " + most + "), looks inside the landing's answer " + turns + ", standing " + standing
                        + ", finished " + finished);
                if (fired < 0 || ticks.isEmpty()) {
                    bad.add(tag + ": the breaker node never fired or never dug");
                    continue;
                }
                if (standing > 0) {
                    bad.add(tag + ": " + standing + " block(s) still standing");
                }
                if (took > most) {
                    bad.add(tag + ": took " + took + " ticks from fire to last dig, want " + most);
                }
                if (turns != 1) {
                    bad.add(tag + ": " + turns + " landing answers carried the breaker's look, want 1");
                }
                stopRoute(ctx);
            }
            check(bad.isEmpty(), String.join("; ", bad));
        } finally {
            stopRoute(ctx);
        }
    }

    /** RouteExecutor.breakerAnswerTurns, 0 on a jar without it. */
    private static int breakerAnswerTurns(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(EXECUTOR, "breakerAnswerTurns");
            } catch (AssertionError e) {
                return 0;
            }
        });
    }

    /** killer560's 38 breaker nodes that dug in his 12-02 run: log line | feet inside the block x,z | sneaking | the blocks the
     *  node itself dug, from the feet block (what the log holds: a listed block the node never dug is not in it). */
    private static final String[] HIS_BREAKER_NODES = {
            "5267|0.50,0.50|false|0,-1,0;0,-2,0;0,-3,0;4,1,2;4,2,2",
            "5715|0.50,0.50|true|-1,1,0;-1,0,0;-2,0,0;-3,-1,0;-2,-1,0;-3,-2,0;-2,-2,0",
            "6433|0.50,0.50|true|0,2,-1;0,3,-1;0,4,-1;0,5,-1;0,5,-2;-1,4,-1;-2,3,-1;-2,4,-1",
            "7317|0.50,0.50|false|0,-1,0;0,-2,0;0,-3,0",
            "10252|0.50,0.50|true|-2,1,-2;-1,1,-1;-1,1,-2;-2,1,-1;-1,0,-1;-2,0,-2;-2,0,-1;0,1,-2;2,1,-2;3,1,-2;3,1,-3;4,1,-2;1,1,-2;3,0,-3;3,-1,-3",
            "10559|0.50,0.50|true|1,0,0;2,-1,0;1,-1,0;2,-2,0;2,-3,0",
            "14040|0.50,0.50|true|0,1,1;0,0,2;0,1,2;0,0,1",
            "14438|0.37,0.77|false|2,1,0;2,0,0;2,0,1;2,1,1",
            "14476|0.70,0.70|false|0,-1,0",
            "16566|0.50,0.50|true|-1,1,0;-1,0,0;-1,1,-1;-1,0,-1",
            "16695|0.50,0.50|true|0,-1,1;0,-2,1;0,-3,2;0,-2,2;0,-3,1",
            "16912|0.50,0.50|true|0,0,-1;0,-1,-1",
            "17421|0.50,0.50|false|0,0,-1;0,-1,-1",
            "19695|0.50,0.50|true|0,-1,-1;0,-2,-1;0,-2,-2",
            "20675|0.35,0.31|false|-1,1,2;0,1,2;0,0,2;-1,0,2",
            "20711|0.30,0.70|false|0,-1,0",
            "21015|0.50,0.50|false|1,0,0;1,1,0;1,0,-1;1,1,-1;2,0,-1",
            "21245|0.50,0.50|true|-1,-1,-1;-1,-2,-1;-1,-2,-2;-1,-1,-2;-1,-3,-2",
            "22989|0.50,0.50|true|-1,1,0;-2,1,0;-1,0,0;-2,0,0;-3,0,0",
            "24202|0.50,0.50|true|0,-1,1;-1,-1,1;-2,-1,1;-1,-1,0;-2,-1,0;-2,-1,-1;-1,-1,-1;0,-1,-1",
            "25016|0.50,0.50|false|0,-1,1;0,-2,1;0,-2,2;0,-3,2;0,-3,1",
            "25074|0.50,0.50|true|0,0,1;-1,0,1;-2,0,2;-2,0,1;-1,1,1;-2,1,2;-2,1,1;-1,1,2;-2,1,3;-2,0,3;-1,0,2",
            "26669|0.50,0.50|false|3,0,-1;4,0,-1;4,1,-1;3,1,-1;4,0,-2;4,1,-2",
            "27203|0.50,0.50|true|-1,2,0;-1,3,0;-1,4,0;-1,5,0;-2,5,0;-1,4,1;-1,3,2;-1,4,2",
            "29173|0.50,0.50|false|1,0,0;1,1,0;1,0,-1;1,1,-1;2,0,-1",
            "29412|0.50,0.50|true|-1,-1,-1;-1,-2,-1;-1,-1,-2;-1,-2,-2;-1,-3,-2",
            "30598|0.50,0.50|true|-1,1,0;-1,0,0;-1,1,-1;-1,0,-1",
            "30727|0.50,0.50|true|0,-1,1;0,-2,1;0,-3,2;0,-2,2;0,-3,1",
            "30951|0.50,0.50|true|0,0,-1;0,-1,-1",
            "32113|0.50,0.50|true|-1,-1,-1;-1,0,-1;-1,-1,-2",
            "32902|0.50,0.50|false|0,-1,1;0,-2,1;0,-2,2;0,-3,2;0,-3,1",
            "32958|0.50,0.50|true|0,0,1;-1,0,1;-2,0,2;-2,0,1;-1,0,2;-1,1,1;-1,1,2;-2,1,2;-2,1,3;-2,1,1;-2,0,3",
            "34760|0.50,0.50|true|1,1,0;2,1,0;2,0,0;1,0,0",
            "35500|0.57,0.55|false|0,1,-2;0,0,-2;1,0,-2;1,1,-2",
            "35539|0.64,0.30|false|0,-1,0",
            "35828|0.50,0.50|false|1,1,0;2,1,-1;2,2,-1",
            "36443|0.50,0.50|true|0,0,-1;0,-1,-1",
            "36622|0.50,0.50|true|1,1,-1;0,1,-2;0,1,-3;0,1,-4;1,0,-1;0,0,-2;0,0,-3;1,1,-2;1,1,-3;1,0,-2;1,0,-3;0,0,-4"
    };
    /** The eight whose blocks no single look strikes (breakerburst-1202). */
    private static final java.util.Set<String> SLOW_BREAKER_NODES = java.util.Set.of("5267", "6433", "10252", "24202", "25074", "27203", "32958", "36622");

    /**
     * 96-ar-1202-onetick (killer560, 2026-12-02: "why cant dungeon breaker 1 tick everything all the time just like dungeon
     * breaker aura does?"): his 38 nodes with One Tick Breaker ON, each in one tick from fire to last dig; the eight slow ones
     * again with it OFF (Burst style), each in more. A node with a block out of reach or more blocks than charges is named.
     */
    private void caseOneTickBreaker(ClientGameTestContext ctx) {
        List<String> bad = new ArrayList<>();
        List<String> named = new ArrayList<>();
        int onOne = 0;
        int onRan = 0;
        Object cfg = ModUnderTest.config(AR_CONFIG);
        try {
            for (int pass = 0; pass < 2; pass++) {
                boolean on = pass == 0;
                for (String row : HIS_BREAKER_NODES) {
                    String[] f = row.split("\\|");
                    if (!on && !SLOW_BREAKER_NODES.contains(f[0])) {
                        continue;
                    }
                    double fx = Double.parseDouble(f[1].split(",")[0]);
                    double fz = Double.parseDouble(f[1].split(",")[1]);
                    boolean sneak = Boolean.parseBoolean(f[2]);
                    String tag = "node " + f[0] + (on ? " ON" : " OFF");
                    resetRoutes(ctx);
                    // Off the last row's ring before this row's start node exists, or it fires before the mark.
                    tpRel(ctx, 15 + fx, 8.5, 0f, 0f);
                    ctx.waitTicks(5);
                    arena(ctx, false);
                    tpRel(ctx, 15 + fx, 8.5, 0f, 0f);
                    ctx.waitTicks(5);
                    giveHotbar(ctx);
                    setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
                    ctx.runOnClient(mc -> ModUnderTest.setIfPresent(cfg, "setBreakOneTick", on));
                    Map<int[], BlockState> put = new LinkedHashMap<>();
                    // A floor under any shaft, so he never falls out of the arena.
                    for (int x = -5; x <= 5; x++) {
                        for (int z = -5; z <= 5; z++) {
                            put.put(new int[]{15 + x, F - 5, 15 + z}, Blocks.STONE.defaultBlockState());
                        }
                    }
                    JsonArray blocks = new JsonArray();
                    List<int[]> cells = new ArrayList<>();
                    for (String b : f[3].split(";")) {
                        String[] p = b.split(",");
                        int[] c = {15 + Integer.parseInt(p[0]), F + Integer.parseInt(p[1]), 15 + Integer.parseInt(p[2])};
                        cells.add(c);
                        put.put(c, Blocks.STONE.defaultBlockState());
                        blocks.add(c[0] + " " + c[1] + " " + c[2]);
                    }
                    setBlocks(ctx, put);
                    JsonObject br = node("DUNGEON_BREAKER", 15, 15, 0f, 0f);
                    br.add("blocks", blocks);
                    br.addProperty("start", true);
                    writeRoute(ctx, List.of(br));
                    if (sneak) {
                        ctx.getInput().holdKey(o -> o.keyShift);
                    }
                    int need = cells.size();
                    boolean charged = waitFor(ctx, 260, () -> breakerCharges(ctx) >= Math.min(need, 20));
                    int charges = breakerCharges(ctx);
                    ctx.waitTicks(5);
                    long m = LogTap.mark();
                    tpRel(ctx, 15 + fx, 15 + fz, 0f, 0f);
                    waitFor(ctx, 80, () -> logHas(m, "DUNGEON_BREAKER finished"));
                    ctx.waitTicks(5);
                    ctx.getInput().releaseKey(o -> o.keyShift);
                    // Reach as the mod measures it: the eye he stands with to the block's box.
                    double eye = sneak ? 1.27 : 1.62;
                    java.util.Set<String> far = new java.util.LinkedHashSet<>();
                    for (int[] c : cells) {
                        double dx = Math.max(Math.max(c[0] - (15 + fx), 15 + fx - c[0] - 1), 0);
                        double dy = Math.max(Math.max(c[1] - (F + eye), F + eye - c[1] - 1), 0);
                        double dz = Math.max(Math.max(c[2] - (15 + fz), 15 + fz - c[2] - 1), 0);
                        if (dx * dx + dy * dy + dz * dz > 4.5 * 4.5) {
                            far.add("(" + (c[0] - 15) + "," + (c[1] - F) + "," + (c[2] - 15) + ")");
                        }
                    }
                    if (!far.isEmpty()) {
                        named.add(tag + ": " + far.size() + " block(s) out of reach " + far);
                    }
                    if (!charged || need > charges) {
                        named.add(tag + ": " + need + " block(s), " + charges + " charge(s)");
                    }
                    int fired = -1;
                    java.util.TreeMap<Integer, Integer> ticks = new java.util.TreeMap<>();
                    java.util.Set<String> dug = new java.util.HashSet<>();
                    for (String l : LogTap.since(m)) {
                        java.util.regex.Matcher a = java.util.regex.Pattern.compile("DUNGEON_BREAKER begins.*run tick (\\d+)").matcher(l);
                        if (a.find()) {
                            fired = Integer.parseInt(a.group(1));
                        }
                        java.util.regex.Matcher d = java.util.regex.Pattern.compile("Breaker dig sent: START_DESTROY_BLOCK (-?\\d+, -?\\d+, -?\\d+).*at tick (\\d+)").matcher(l);
                        if (d.find()) {
                            dug.add(d.group(1));
                            ticks.merge(Integer.parseInt(d.group(2)), 1, Integer::sum);
                        }
                    }
                    int standing = 0;
                    for (int[] c : cells) {
                        standing += blockAir(ctx, c[0], c[1], c[2]) ? 0 : 1;
                    }
                    int took = fired < 0 || ticks.isEmpty() ? -1 : ticks.lastKey() - fired + 1;
                    println("onetick " + tag + ": " + need + " block(s), " + charges + " charge(s), " + dug.size() + " dug, digs per tick "
                            + ticks + ", fired at " + fired + ", ticks from fire to last dig " + took + ", out of reach " + far
                            + ", standing " + standing);
                    if (took < 0) {
                        bad.add(tag + ": the node never fired or never dug");
                    } else if (on) {
                        onRan++;
                        onOne += took == 1 ? 1 : 0;
                        int reachable = Math.min(need - far.size(), charges);
                        if (took != 1 || dug.size() < reachable) {
                            bad.add(tag + ": " + dug.size() + " of " + reachable + " block(s) in reach dug in " + took + " tick(s), want 1");
                        }
                        if (far.isEmpty() && need <= charges && standing > 0) {
                            bad.add(tag + ": " + standing + " block(s) still standing");
                        }
                    } else if (took < 2) {
                        bad.add(tag + ": took " + took + " tick, the slow nodes take more with the switch off");
                    }
                    stopRoute(ctx);
                }
            }
            println("onetick: ON " + onOne + " of " + onRan + " node(s) in one tick; named: " + (named.isEmpty() ? "none" : String.join("; ", named)));
            check(onRan == HIS_BREAKER_NODES.length, "only " + onRan + " of " + HIS_BREAKER_NODES.length + " nodes ran with the switch ON: " + bad);
            check(bad.isEmpty(), String.join("; ", bad));
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(cfg, "setBreakOneTick", false));
            stopRoute(ctx);
        }
    }

    private static int breakerCharges(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.dungeonbreaker.BreakerCharges", "charges",
                new Class<?>[]{ItemStack.class}, new Object[]{mc.player.getInventory().getItem(2)}));
    }

    /**
     * ar-breaker-linger-stall-1129, the stall itself: Hypixel puts breaker blocks back ~10 s after they broke, one a tick.
     * On his Spider run 9 node #14 found a slab air, and the slab grew back in the warp line of #15, stacked on the same
     * tile; #15 then waited 148 ticks ("was not there when the node was placed", no limit) until he pressed Escape. Here:
     * breaker node (8,10) with blocks [X (12,F,10), four stones over his head], an ew node (8,10) -> (16,10) placed on a
     * clear line. X is air when the breaker starts and is put back on the server on its first dig. The warp must run the
     * breaker again for X and land within 60 ticks, never waiting on its own route's block.
     */
    private void caseBreakerRegrow(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        int[][] over = {{7, 2, 9}, {9, 2, 9}, {7, 2, 11}, {9, 2, 11}};
        int[] x = {12, 0, 10};
        try {
            // One aimed dig a tick: the four stones take four ticks or more, so X is back on the client while the node runs.
            setArEnum(ctx, "setBreakStyle", "BreakStyle", "LEGIT_MULTI");
            Map<int[], BlockState> put = new HashMap<>();
            JsonArray blocks = new JsonArray();
            blocks.add(x[0] + " " + (F + x[1]) + " " + x[2]);
            for (int[] b : over) {
                put.put(new int[]{b[0], F + b[1], b[2]}, Blocks.STONE.defaultBlockState());
                blocks.add(b[0] + " " + (F + b[1]) + " " + b[2]);
            }
            put.put(new int[]{x[0], F + x[1], x[2]}, Blocks.AIR.defaultBlockState());
            setBlocks(ctx, put);
            float yaw = relYawTo(8, 10, 16, 10);
            float pitch = pitchTo(8, 10, 16, 10);
            JsonObject br = node("DUNGEON_BREAKER", 8, 10, yaw, pitch);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            JsonObject warp = ew(8, 10, 16, 10, false);
            warp.addProperty("placeEye", String.format(Locale.US, "%.3f %.3f %.3f", 8.5, F + 1.27, 10.5));
            writeRoute(ctx, List.of(br, warp));
            tpRel(ctx, 8.5, 6.5, yaw, pitch);
            ctx.waitTicks(60);   // charges back up
            long m = LogTap.mark();
            tpRel(ctx, 8.5, 10.5, yaw, pitch);
            boolean dug = waitFor(ctx, 60, () -> logHas(m, "Breaker dig sent"));
            setBlocks(ctx, Map.of(new int[]{x[0], F + x[1], x[2]}, Blocks.STONE.defaultBlockState()));
            Vec3 landed = waitLanded(ctx, 16, 10, 80);
            boolean xGone = blockAir(ctx, x[0], F + x[1], x[2]);
            println("breaker regrow: first dig " + dug + ", warp held on X " + logHas(m, "was not there when the node was placed")
                    + ", breaker ran again " + logHas(m, "runs again first") + ", X gone " + xGone + ", landed " + landed);
            check(dug, "the breaker node never dug");
            check(logHas(m, "runs again first"), "the warp did not run the breaker node again for its grown-back block");
            check(xGone, "the grown-back block in the warp's line is still standing");
            check(landed != null, "the warp never landed on (16,10): it waited on its own route's breaker block");
        } finally {
            setBlocks(ctx, Map.of(new int[]{x[0], F + x[1], x[2]}, Blocks.AIR.defaultBlockState()));
            stopRoute(ctx);
        }
    }

    /**
     * 96-ar-1128-cryptnokill (reledger-1127pm item 8): his Pipes crypt boom opens nothing in one room rotation (3 runs of
     * 3), and the crypt node behind it then held use for the whole Crypt Attack Time, 32-35 ticks each, with nothing to
     * kill. A boom at plain floor (it changes no block) and a crypt node on the same tile, Crypt Attack Time 30:
     * with no crypt mob alive the crypt node must end within MAX_EMPTY ticks of the boom's "nothing changed" (an origin jar
     * holds 30+); with a crypt mob standing beside him the same empty boom must NOT end it: it attacks and counts the kill.
     */
    private void caseCryptNoKill(ClientGameTestContext ctx) {
        final int MAX_EMPTY = 3;
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                new Class<?>[]{int.class}, new Object[]{30}));
        try {
            int[] xs = {19, 8};
            for (int run = 0; run < 2; run++) {
                boolean mob = run == 1;
                String tag = mob ? "empty boom, crypt mob beside him" : "empty boom, no crypt mob";
                int x = xs[run];
                clearCryptMobs(ctx);
                ctx.waitTicks(10);
                float p = standPitch(x, 16, x, 18, 0.25);
                JsonObject boom = node("BOOM", x, 16, 0f, p);
                boom.addProperty("start", true);
                writeRoute(ctx, List.of(boom, cryptNode(x, 16, 0f, p, false, 0)));
                int c0 = cryptsBlown(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 14.5, 0f, p);
                ctx.waitTicks(10);
                if (mob) {
                    spawnCryptMob(ctx, x + 1, 17);
                    check(waitFor(ctx, 40, () -> !clientCryptMobs(ctx).isEmpty()), tag + ": the client never saw the crypt mob");
                }
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 16.5, 0f, p);
                int tNothing = -1;
                int tEnd = -1;
                String how = "";
                for (int t = 0; t < 140 && tEnd < 0; t++) {
                    ctx.waitTicks(1);
                    if (tNothing < 0 && logHas(m, "Boom: nothing changed within")) {
                        tNothing = t;
                    }
                    for (String end : new String[]{"nothing to kill, moving on", "up, moving on", "CRYPT: 1 kill(s)"}) {
                        if (tEnd < 0 && logHas(m, end)) {
                            tEnd = t;
                            how = end;
                        }
                    }
                }
                for (String l : LogTap.since(m)) {
                    if (l.contains("Sim superboom at") || l.contains("Boom: ") || l.contains("CRYPT")) {
                        println("cryptnokill log: " + l);
                    }
                }
                int held = tEnd - tNothing;
                println("RESULT cryptnokill [" + tag + "]: boom changed nothing @" + tNothing + ", crypt node ended @" + tEnd
                        + " (" + how + "), " + held + " tick(s) after the boom, crypts blown " + c0 + " -> " + cryptsBlown(ctx));
                check(logIndex(m, "BOOM acted") >= 0, tag + ": the boom never acted");
                check(tNothing >= 0, tag + ": the boom did not end with nothing changed (the case needs an empty boom)");
                check(!logHas(m, "crypts opened=1") && (mob || cryptsBlown(ctx) == c0), tag + ": the sim opened a crypt - the boom was not empty");
                check(tEnd >= 0, tag + ": the crypt node never ended");
                if (mob) {
                    check(how.startsWith("CRYPT: 1 kill"), tag + ": the crypt node did not kill the mob in reach (it ended with \""
                            + how + "\")");
                    check(logHas(m, "CRYPT PREP"), tag + ": the crypt node never attacked");
                } else {
                    check(held <= MAX_EMPTY, tag + ": the crypt node held " + held + " tick(s) after a boom that opened nothing"
                            + " (limit " + MAX_EMPTY + ", ended with \"" + how + "\")");
                    check(!logHas(m, "CRYPT PREP"), tag + ": the crypt node still swapped to its weapon");
                }
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the resets below matter more
            }
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
        }
    }

    /**
     * 96-ar-1202-cryptlever (killmiss-1202, his Mines 13:40:35: "it just keeps flicking the lever instead of actually being
     * able to kill the mobs"): a crypt node whose feet cell holds a lever, a chest or a button. The held use at pitch 90.0
     * meets that block, vanilla sends only the block click for it ("This lever has already been used.") and the Hyperion
     * never acts, for the whole attack time. With a crypt mob beside him the node must kill it, and the server must
     * hear a use_item (a use with no block click paired to the switch) while it holds.
     */
    private void caseCryptLever(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                new Class<?>[]{int.class}, new Object[]{30}));
        // Mines' lever in all four facings and on a wall, a skull and a chest underfoot, and a button (mineslever-1202).
        var lever = Blocks.LEVER.defaultBlockState();
        BlockState[] under = {lever, lever.setValue(net.minecraft.world.level.block.LeverBlock.FACING,
                net.minecraft.core.Direction.EAST), lever.setValue(net.minecraft.world.level.block.LeverBlock.FACING,
                net.minecraft.core.Direction.SOUTH), lever.setValue(net.minecraft.world.level.block.LeverBlock.FACING,
                net.minecraft.core.Direction.WEST), lever.setValue(net.minecraft.world.level.block.LeverBlock.FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.WALL), Blocks.CHEST.defaultBlockState(),
                Blocks.PLAYER_HEAD.defaultBlockState(), Blocks.STONE_BUTTON.defaultBlockState()};
        String[] names = {"lever-n", "lever-e", "lever-s", "lever-w", "lever-wall", "chest", "skull", "button"};
        try {
            for (int i = 0; i < under.length; i++) {
                int x = 5 + i * 3;
                forgetRunMemory(ctx);   // an earlier case in the session may have met this node already
                clearCryptMobs(ctx);
                setBlocks(ctx, Map.of(new int[]{x, F, 16}, under[i]));
                ctx.waitTicks(5);
                float p = standPitch(x, 16, x, 18, 0.25);
                writeRoute(ctx, List.of(cryptNode(x, 16, 0f, p, true, 0)));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 14.5, 0f, p);
                ctx.waitTicks(10);
                spawnCryptMob(ctx, x + 1, 17);
                check(waitFor(ctx, 40, () -> !clientCryptMobs(ctx).isEmpty()), names[i] + ": the client never saw the crypt mob");
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 16.5, 0f, p);
                boolean ended = waitFor(ctx, 120, () -> logHas(m, "CRYPT: 1 kill(s)") || logHas(m, "up, moving on"));
                for (String l : LogTap.since(m)) {
                    if (l.contains("CRYPT") || l.contains("RightClick") || l.contains("held use")) {
                        println("cryptlever " + names[i] + " log: " + l);
                    }
                }
                boolean killed = logHas(m, "CRYPT: 1 kill(s)");
                println("RESULT cryptlever [" + names[i] + " under him]: ended " + ended + ", killed " + killed);
                check(killed, names[i] + " under the crypt node: the held Hyperion never killed the mob in reach");
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                setBlocks(ctx, Map.of(new int[]{x, F, 16}, Blocks.AIR.defaultBlockState()));
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the resets below matter more
            }
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
        }
    }

    /**
     * 96-ar-1129-simskipkills (sim-crypt-prince-1129, killer560 11-29: "the crypts and prince stuff is no longer working on
     * our custom sim for our nodes"). With Master Mode One Try and Skip Kills on (his settings), every crypt node in his
     * single-room sims said "Master Mode, Skip Kills on - no attack": the sim's clear read as M7 to Auto Routes while its
     * sidebar says "The Catacombs (F7)". On Hypixel those settings act only on a Master Mode floor, so with the sim's floor
     * F7: a boom + crypt node over a slab crypt kills its Crypt Undead, and a crypt node with a Prince beside him kills the
     * Prince (an origin jar skips both). Control: with the sim's floor set to M7 the same crypt node is skipped.
     */
    private void caseSimSkipKills(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setMasterOneTry", true);
            ModUnderTest.set(ar, "setMasterSkipKills", true);
            ModUnderTest.call(ar, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{30});
            ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
        });
        try {
            // label, x, lid (a slab crypt the boom opens) or a Prince standing beside him, floor label, kill expected
            Object[][] runs = {{"F7, crypt lid", 19, true, "F7", true}, {"F7, Prince beside him", 8, false, "F7", true},
                    {"M7 control, crypt lid", 13, true, "M7", false}};
            for (Object[] r : runs) {
                String tag = (String) r[0];
                int x = (Integer) r[1];
                boolean lid = (Boolean) r[2];
                String floor = (String) r[3];
                boolean kill = (Boolean) r[4];
                clearCryptMobs(ctx);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class},
                        new Object[]{floor}));
                long mf = LogTap.mark();
                ctx.waitTicks(10);
                if (lid) {
                    slabCrypt(ctx, x, 18);
                }
                float p = standPitch(x, 16, x, 18, 0.25);
                JsonObject boom = node("BOOM", x, 16, 0f, p);
                boom.addProperty("start", true);
                writeRoute(ctx, List.of(boom, cryptNode(x, 16, 0f, p, false, 0)));
                int c0 = cryptsBlown(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 14.5, 0f, p);
                ctx.waitTicks(10);
                if (!lid) {
                    spawnCryptMob(ctx, x + 1, 17, true);
                    check(waitFor(ctx, 40, () -> !clientCryptMobs(ctx).isEmpty()), tag + ": the client never saw the Prince");
                }
                // a new run each time: an earlier case's node on the same route key is otherwise "given up on earlier"
                forgetRunMemory(ctx);
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 16.5, 0f, p);
                boolean ended = waitFor(ctx, 160, () -> logHas(m, "CRYPT: 1 kill(s)") || logHas(m, "(1 seen, 1 dead,")
                        || logHas(m, "Skip Kills on - no attack") || logHas(m, "up, moving on"));
                for (String l : LogTap.since(m)) {
                    if (l.contains("Sim superboom at") || l.contains("CRYPT") || l.contains("Crypt Undead") || l.contains("Prince")) {
                        println("simskipkills log: " + l);
                    }
                }
                boolean killed = logHas(m, "CRYPT: 1 kill(s)") || logHas(m, "(1 seen, 1 dead,");
                boolean skipped = logHas(m, "Skip Kills on - no attack");
                int alive = clientCryptMobs(ctx).size();
                println("RESULT simskipkills [" + tag + "]: floor change seen " + logHas(mf, "-> '" + floor + "'")
                        + ", ended " + ended + ", killed " + killed + ", skipped " + skipped + ", crypt mobs alive " + alive
                        + ", crypts blown " + c0 + " -> " + cryptsBlown(ctx));
                check(logHas(m, "BOOM acted"), tag + ": the boom never acted");
                check(!logHas(m, "given up on earlier this run"), tag + ": the crypt node read an earlier run's give-up");
                if (lid && kill) {
                    check(cryptsBlown(ctx) == c0 + 1, tag + ": the sim counted " + (cryptsBlown(ctx) - c0) + " crypt(s), not 1");
                }
                if (kill) {
                    check(!skipped, tag + ": the crypt node skipped its kill (Skip Kills read the sim's F7 clear as Master Mode)");
                    check(logHas(m, "CRYPT PREP"), tag + ": the crypt node never attacked");
                    check(killed, tag + ": the crypt node never counted its kill");
                    check(alive == 0, tag + ": " + alive + " crypt mob(s) still alive");
                } else {
                    check(skipped, tag + ": with the sim's floor M7 the crypt node did not skip (Skip Kills on)");
                    check(!logHas(m, "CRYPT PREP"), tag + ": the M7 crypt node still swapped to its weapon");
                }
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
            }
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the resets below matter more
            }
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setMasterOneTry", false);
                ModUnderTest.set(ar, "setMasterSkipKills", false);
                ModUnderTest.call(ar, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{100});
                ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            });
        }
    }

    /**
     * 96-ar-1223-crypthold / 96-ar-1223-bathold: a Hyperion crypt or bat node sends its first Wither Impact in the tick its mob is
     * there, counts the kill when the server says the mob died (its death sound; the tab list counts a crypt only at its next
     * refresh, up to a second later) and hands over to the warp behind it in that same tick, the sneak already held. Boom,
     * crypt and etherwarp on one tile (or a bat node beside a living secret bat and an etherwarp), three runs at other
     * points of the tab list's second: at most {@code MAX} ticks from the node's start to the warp.
     */
    private void caseCryptQuick(ClientGameTestContext ctx, boolean bat, boolean prince) {
        final int MAX = bat ? 3 : 5;
        String kind = bat ? "BAT" : "CRYPT";
        resetRoutes(ctx);
        clearSecretBats(ctx);
        clearCryptMobs(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, bat ? "setBatWeapon" : "setCryptWeapon", "CryptWeapon", "HYPERION");
        List<String> failures = new ArrayList<>();
        int total = 0;
        int uses = 0;
        try {
            for (int run = 1; run <= 3; run++) {
                int x = 25 - 6 * run;
                String tag = kind + " run " + run;
                stopRoute(ctx);
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                float p = standPitch(x, 10, x, 12, 0.25);
                List<JsonObject> nodes = new ArrayList<>();
                if (bat) {
                    clearSecretBats(ctx);
                    spawnBatAt(ctx, x, F + 2, 13);
                } else if (prince) {
                    // A second prince as on Hypixel: the tag, no chat line at its death, and only the tab list's late count.
                    clearCryptMobs(ctx);
                    spawnCryptMob(ctx, x, 12);
                    check(waitFor(ctx, 60, () -> clientCryptMobs(ctx).size() == 1), "the client never saw the undead");
                    serverRun(ctx, (server, sp) -> {
                        for (var e : server.overworld().getAllEntities()) {
                            if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie && e.hasCustomName()
                                    && isCryptTag(e.getCustomName().getString())) {
                                e.setCustomName(net.minecraft.network.chat.Component.literal(PRINCE_TAG));
                            }
                        }
                    });
                } else {
                    slabCrypt(ctx, x, 12);
                    nodes.add(node("BOOM", x, 10, 0f, p));
                }
                nodes.add(bat ? node("BAT", x, 10, 0f, p) : cryptNode(x, 10, 0f, p, false, 0));
                nodes.get(0).addProperty("start", true);
                nodes.add(ew(x, 10, x, 4, false));
                tpRel(ctx, x + 0.5, 20.5, 0f, p);
                writeRoute(ctx, nodes);
                int c0 = cryptsBlown(ctx);
                ctx.waitTicks(20 + 7 * run);
                if (bat && !ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.isAlive() && b.getMaxHealth() == 100f) {
                            return true;
                        }
                    }
                    return false;
                })) {
                    failures.add(tag + ": the secret bat never reached the client - nothing measured");
                    continue;
                }
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, p);
                int begins = -1;
                int acted = -1;
                int killed = -1;
                int warped = -1;
                for (int t = 0; t < 200 && warped < 0; t++) {
                    ctx.waitTicks(1);
                    begins = begins < 0 && logHas(m, kind + " begins") ? t : begins;
                    acted = acted < 0 && logHas(m, kind + " acted") ? t : acted;
                    killed = killed < 0 && logHas(m, kind + ": 1 kill(s)") ? t : killed;
                    warped = logHas(m, "ETHERWARP acted") ? t : warped;
                }
                int used = serverUseAims(m).size();
                Vec3 landed = waitLanded(ctx, x, 4, 60);
                println(String.format(Locale.ROOT, "RESULT crypthold [%s]: node begins @%d, used @%d, kill @%d, warp @%d: %d tick(s), "
                        + "%d Wither Impact(s) on the server, crypts blown %d -> %d, landed %s", tag, begins, acted, killed, warped,
                        warped - begins, used, c0, cryptsBlown(ctx), landed));
                for (String l : LogTap.since(m)) {
                    if (l.contains(kind) || l.contains("AwaitEvents") || l.contains("ETHERWARP")) {
                        println("crypthold log: " + l);
                    }
                }
                if (begins < 0 || acted < 0 || killed < 0 || warped < 0 || landed == null) {
                    failures.add(tag + ": the node did not begin, use, count its kill and warp (@" + begins + ", @" + acted + ", @"
                            + killed + ", @" + warped + ", landed " + landed + ")");
                    continue;
                }
                if (!bat && cryptsBlown(ctx) != c0 + 1) {
                    failures.add(tag + ": the sim counted " + (cryptsBlown(ctx) - c0) + " crypt(s), not 1");
                }
                if (warped - begins > MAX) {
                    failures.add(tag + ": " + (warped - begins) + " ticks from the node's start to the warp, limit " + MAX);
                }
                total += warped - begins;
                uses += used;
            }
            println("RESULT crypthold [" + kind + "]: " + total + " ticks and " + uses + " Wither Impact(s) over three runs");
            if (uses > 4) {
                failures.add(uses + " Wither Impacts for three kills: the held key went on while the kill was being counted");
            }
        } finally {
            stopRoute(ctx);
            clearCryptMobs(ctx);
            clearSecretBats(ctx);
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    /** {@code on}: the sim crypt mobs with relative x under {@code x} take no damage (a mob a first hit leaves alive). */
    private static void shieldCryptMobs(ClientGameTestContext ctx, double x, boolean on) {
        BlockPos west = realNow(ctx, (int) x, F, 16);
        serverRun(ctx, (server, sp) -> {
            for (var e : server.overworld().getAllEntities()) {
                if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie z && z.hasCustomName()
                        && isCryptTag(z.getCustomName().getString())) {
                    dev.testkit.compat.McEntities.setInvulnerable(z, on && z.distanceToSqr(Vec3.atBottomCenterOf(west)) < 4);
                }
            }
        });
    }

    /**
     * 96-ar-1223-cryptsecond: what counting a kill at the death sound must not break. (1) One crypt can let out two, and a mob
     * can outlive the first hit: with two undead beside the node and the second taking no damage from the first Wither
     * Impact, the node stays until both are dead. (2) The tab list shows a heard kill up to a second later: a crypt node
     * the route has reached by then, with nothing beside it, must not take that rise for its own kill.
     */
    /** {@code prince}: only part (2), with a prince whose kill the sim also says in chat (96-ar-1225-princeline). */
    private void caseCryptSecond(ClientGameTestContext ctx, boolean prince) {
        resetRoutes(ctx);
        clearCryptMobs(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                new Class<?>[]{int.class}, new Object[]{40}));
        try {
            if (!prince) {
            // ---- (1) the second undead ----
            writeRoute(ctx, List.of(cryptNode(19, 16, 0f, 60f, true, 0), ew(19, 16, 19, 4, false)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 19.5, 20.5, 0f, 60f);
            spawnCryptMob(ctx, 21, 16);
            spawnCryptMob(ctx, 17, 16);
            check(waitFor(ctx, 60, () -> clientCryptMobs(ctx).size() == 2), "the client never saw both undead");
            shieldCryptMobs(ctx, 17, true);
            int c0 = cryptsBlown(ctx);
            long m1 = LogTap.mark();
            tpRel(ctx, 19.5, 16.5, 0f, 60f);
            check(waitFor(ctx, 60, () -> !serverUseAims(m1).isEmpty()), "the crypt node never used its Hyperion");
            int left = clientCryptMobs(ctx).size();
            shieldCryptMobs(ctx, 17, false);
            check(waitFor(ctx, 80, () -> logHas(m1, "ETHERWARP acted")), "the route never warped on from the crypt node");
            int used = serverUseAims(m1).size();
            println("RESULT cryptsecond (1): " + left + " undead on the client after the first hit, " + used + " Wither Impact(s), crypts "
                    + c0 + " -> " + cryptsBlown(ctx));
            check(used >= 2, "one Wither Impact only: the second undead was never hit again");
            check(cryptsBlown(ctx) == c0 + 2, "the node warped on with an undead alive beside it (" + (cryptsBlown(ctx) - c0)
                    + " of 2 dead)");
            waitFor(ctx, 60, () -> !running(ctx));
            stopRoute(ctx);

            }

            // ---- (2) the tab list's late rise ----
            clearCryptMobs(ctx);
            forgetRunMemory(ctx);
            tpRel(ctx, 13.5, 20.5, 0f, 60f);
            writeRoute(ctx, List.of(cryptNode(13, 16, 0f, 60f, true, 0), ew(13, 16, 13, 4, false), cryptNode(13, 4, 0f, 60f, false, 0)));
            spawnCryptMob(ctx, 14, 17, prince);
            check(waitFor(ctx, 60, () -> clientCryptMobs(ctx).size() == 1), "the client never saw the undead");
            int c1 = cryptsBlown(ctx);
            long m2 = LogTap.mark();
            tpRel(ctx, 13.5, 16.5, 0f, 60f);
            boolean ended = waitFor(ctx, 200, () -> logHas(m2, "Node #3 CRYPT: 1 kill(s)") || logHas(m2, "up, moving on"));
            for (String l : LogTap.since(m2)) {
                if (l.contains("CRYPT") || l.contains("AwaitEvents")) {
                    println("cryptsecond log: " + l);
                }
            }
            println("RESULT cryptsecond (2): ended " + ended + ", crypts " + c1 + " -> " + cryptsBlown(ctx));
            check(logHas(m2, "Node #1 CRYPT: 1 kill(s)"), "the first crypt node did not count its kill");
            check(ended, "the crypt node with nothing beside it never ended");
            check(!prince || logHas(m2, "A Prince falls"), "the sim never said the prince fell: nothing was tested");
            check(cryptsBlown(ctx) == c1 + 1, "the sim counted " + (cryptsBlown(ctx) - c1) + " crypt(s), not 1");
            check(!logHas(m2, "Node #3 CRYPT: 1 kill(s)"), "the first crypt's late tab rise was counted as the second node's kill");
        } finally {
            try {
                stopRoute(ctx);
            } catch (Throwable ignored) {
                // the resets below matter more
            }
            clearCryptMobs(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks",
                    new Class<?>[]{int.class}, new Object[]{100}));
        }
    }

    private void caseCrypt(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        try {
            String[] weapons = {"HYPERION", "SPIRIT_SCEPTRE"};
            int[] xs = {19, 6};
            for (int i = 0; i < 2; i++) {
                int x = xs[i];
                String weapon = weapons[i];
                setArEnum(ctx, "setCryptWeapon", "CryptWeapon", weapon);
                slabCrypt(ctx, x, 18);
                float p = standPitch(x, 16, x, 18, 0.25);
                JsonObject boom = node("BOOM", x, 16, 0f, p);
                boom.addProperty("start", true);
                writeRoute(ctx, List.of(boom, cryptNode(x, 16, 0f, p, false, 0)));
                int c0 = cryptsBlown(ctx);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 14.5, 0f, p);
                ctx.waitTicks(10);
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 16.5, 0f, p);
                // A Spirit Sceptre crypt node also ends the tick it sees its crypt's undead dead (crypt-aim-1015).
                boolean done = waitFor(ctx, 160, () -> logHas(m, "CRYPT: 1 kill(s)") || logHas(m, "(1 seen, 1 dead,"));
                int iBoom = logIndex(m, "BOOM acted");
                int iCrypt = logIndex(m, "CRYPT acted");
                println(weapon + ": boom@" + iBoom + " crypt@" + iCrypt + " done=" + done + " crypts " + c0 + " -> "
                        + cryptsBlown(ctx));
                check(iBoom >= 0 && iCrypt > iBoom, weapon + ": the crypt node did not fire right after the boom ("
                        + iBoom + ", " + iCrypt + ")");
                check(done, weapon + ": the crypt node never counted a kill (crypts " + c0 + " -> " + cryptsBlown(ctx) + ")");
                check(cryptsBlown(ctx) == c0 + 1, weapon + ": the sim counted " + (cryptsBlown(ctx) - c0) + " crypt(s)");
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
            }

            // ---- a crypt await is not met by a secret ----
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
            setBlocks(ctx, Map.of(new int[]{12, F, 8}, floorLever()));
            writeRoute(ctx, List.of(cryptNode(10, 6, 0f, 60f, true, 1)));
            check(arm(ctx, 10, 6, 0f, 60f), "the lone crypt node did not start");
            long mc1 = LogTap.mark();
            ctx.waitTicks(5);
            rightClick(ctx, 12, F, 8, Direction.UP);
            boolean stopped = waitFor(ctx, 140, () -> logHas(mc1, "up, moving on"));
            check(!logHas(mc1, "CRYPT: 1 kill"), "a secret (lever click) satisfied a crypt node");
            check(stopped, "the crypt node with nothing to kill did not time out");

            // ---- a secret await is not met by our crypt kill ----
            // A secret bat an earlier case left alive (96-ar-awaitskip's Wither Impact normally kills bats 3 and 4; on
            // 2026-11-01 26.3 awaitskip stopped early and bat 4, 3.6 blocks off, died to this Wither Impact and met the
            // secret await before the crypt was ever counted).
            clearSecretBats(ctx);
            writeRoute(ctx, List.of(handUse(10, 22, 0f, 80f, true, 1)));
            check(arm(ctx, 10, 22, 0f, 80f), "the secret-await route did not start");
            long mc2 = LogTap.mark();
            BlockPos undead = realNow(ctx, 11, F, 23);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "spawnCrypt",
                    new Class<?>[]{Minecraft.class, BlockPos.class, boolean.class}, new Object[]{mc, undead, false}));
            ctx.waitTicks(20);
            String seen = ctx.computeOnClient(mc -> {
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.monster.zombie.Zombie z && !z.isDeadOrDying()
                            && z.distanceTo(mc.player) < 3) {
                        return "undead " + z.getId() + " at " + z.blockPosition().toShortString();
                    }
                }
                return null;
            });
            check(seen != null, "the client never saw the crypt undead");
            // Our own Wither Impact, straight down (a melee hit in the sim is the mage's beam, not a punch).
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                mc.player.setXRot(90f);
            });
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
            println("secret await vs crypt kill: " + seen);
            boolean cryptSeen = waitFor(ctx, 60, () -> logHas(mc2, "await crypt 1"));
            check(cryptSeen, "our crypt kill was not counted at all (crypts " + cryptsBlown(ctx) + ")");
            check(!logHas(mc2, "secrets met"), "our crypt kill satisfied a SECRET await");
            stopRoute(ctx);

            // ---- boom + crypt await:1 + ew await:1 on one tile ----
            slabCrypt(ctx, 19, 12);
            setBlocks(ctx, Map.of(new int[]{21, F, 10}, floorLever()));
            float p = standPitch(19, 10, 19, 12, 0.25);
            JsonObject boom = node("BOOM", 19, 10, 0f, p);
            boom.addProperty("start", true);
            JsonObject ew = ew(19, 10, 19, 4, false);
            ew.addProperty("awaitEnabled", true);
            ew.addProperty("await", "SECRET");
            ew.addProperty("amount", 1);
            writeRoute(ctx, List.of(boom, cryptNode(19, 10, 0f, p, false, 1), ew));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 19.5, 8.5, 0f, p);
            ctx.waitTicks(10);
            long mc3 = LogTap.mark();
            tpRel(ctx, 19.5, 10.5, 0f, p);
            boolean cryptDone = waitFor(ctx, 160, () -> logHas(mc3, "CRYPT: 1 kill(s)") || logHas(mc3, "(1 seen, 1 dead,"));
            check(cryptDone, "combined: the crypt node never killed its crypt");
            ctx.waitTicks(40);
            check(!logHas(mc3, "ETHERWARP acted"), "combined: the etherwarp went before its secret");
            check(relPos(ctx).distanceTo(new Vec3(19.5, F, 10.5)) < 1.5, "combined: he left the tile before the secret ("
                    + relPos(ctx) + ")");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            rightClick(ctx, 21, F, 10, Direction.UP);
            Vec3 l = waitLanded(ctx, 19, 4, 80);
            int iB = logIndex(mc3, "BOOM acted");
            int iC = Math.max(logIndex(mc3, "CRYPT: 1 kill"), logIndex(mc3, "(1 seen, 1 dead,"));
            int iS = logIndex(mc3, "await secret 1");
            int iE = logIndex(mc3, "ETHERWARP acted");
            println("combined order: boom " + iB + ", crypt kill " + iC + ", secret " + iS + ", ew " + iE);
            check(l != null, "combined: the etherwarp did not land after the secret (at " + relPos(ctx) + ")");
            check(iB >= 0 && iC > iB && iS > iC && iE > iS, "combined: wrong order boom " + iB + ", crypt " + iC
                    + ", secret " + iS + ", ew " + iE);
        } finally {
            setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        }
    }

    private static String pickRoom(ClientGameTestContext ctx) {
        Map<String, JsonObject> db = new HashMap<>();
        try {
            Path file = ModUnderTest.modConfig("killer560smod-roomdata").resolve("rooms-modern.json");
            for (JsonElement e : JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonArray()) {
                db.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject());
            }
        } catch (Exception e) {
            throw new AssertionError("could not read the room database: " + e);
        }
        List<String> names = ctx.computeOnClient(mc -> new ArrayList<>((List<String>) ModUnderTest.staticCall(ROOM_LIBRARY,
                "names")));
        for (String n : names) {
            JsonObject o = db.get(n);
            if (o == null) {
                continue;
            }
            String type = o.has("type") ? o.get("type").getAsString().toUpperCase(Locale.ROOT) : "";
            int secrets = o.has("secrets") ? o.get("secrets").getAsInt() : 0;
            if (secrets < 1 || type.equals("PUZZLE") || type.equals("TRAP") || type.equals("BLOOD")
                    || type.equals("ENTRANCE") || type.equals("FAIRY") || n.contains("Maze") || n.contains("Trap")) {
                continue;
            }
            int[] size = ctx.computeOnClient(mc -> {
                Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{n});
                try {
                    return new int[]{r.getClass().getField("sizeX").getInt(r), r.getClass().getField("sizeZ").getInt(r)};
                } catch (ReflectiveOperationException e) {
                    return new int[]{999, 999};
                }
            });
            if (size[0] <= 33 && size[1] <= 33) {
                return n;
            }
        }
        throw new AssertionError("no 1x1 room with secrets in the library");
    }

    /** Loads {@link #room} alone through a map code at {@code rotation}, the way a code he pastes is built. */
    static void buildRoom(ClientGameTestContext ctx, int rotation) {
        int cells = 121;
        int idx = 4 * 11 + 4;
        int[] cellRoom = new int[cells];
        java.util.Arrays.fill(cellRoom, -1);
        int[] cellDoor = new int[cells];
        int[] cellRotation = new int[cells];
        // A room bigger than 1x1 (Museum is 2x2) needs all its cells, the connecting ones included, or half of it is
        // pasted outside its own cells and the live map never identifies it.
        int[] span = ctx.computeOnClient(mc -> {
            Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{room});
            try {
                return new int[]{Math.max(1, (int) Math.round(r.getClass().getField("sizeX").getInt(r) / 32.0)),
                        Math.max(1, (int) Math.round(r.getClass().getField("sizeZ").getInt(r) / 32.0))};
            } catch (ReflectiveOperationException e) {
                return new int[]{1, 1};
            }
        });
        if (rotation % 180 != 0) {
            span = new int[]{span[1], span[0]};   // a quarter turn swaps the capture's footprint
        }
        for (int gz = 4; gz <= 4 + 2 * (span[1] - 1); gz++) {
            for (int gx = 4; gx <= 4 + 2 * (span[0] - 1); gx++) {
                cellRoom[gz * 11 + gx] = 0;
                cellRotation[gz * 11 + gx] = rotation;
            }
        }
        cellRoom[idx] = 0;
        cellRotation[idx] = rotation;
        String code = ctx.computeOnClient(mc -> {
            try {
                Class<?> dec = Class.forName(MAP_CODE + "$Decoded");
                Object d = dec.getConstructor(String[].class, int[].class, int[].class, int[].class)
                        .newInstance(new String[]{room}, cellRoom, cellDoor, cellRotation);
                return (String) ModUnderTest.staticCall(MAP_CODE, "encodeDecoded", new Class<?>[]{dec}, new Object[]{d});
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"}));
        }
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, code})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        // The client needs the room under its feet and the live map its frame.
        ctx.waitFor(mc -> mc.player.onGround() && ModUnderTest.staticCall(FRAME, "current") != null, 1200);
        // A built floor locks the Dungeon Breaker until the run starts (the sim's rule, as before /start on a floor).
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall(BUILDER, "entranceDoor")}));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        ctx.waitTicks(20);
        Vec3 rel = relPos(ctx);
        F = (int) Math.floor(rel.y + 0.01);
        println("built " + room + " at paste rotation " + rotation + "; frame " + frameString(ctx) + "; arena floor y "
                + F + " (relative)");
    }

    /** The least a Superboom opens: a 2x2x2 of cracked brick from room block (x, F, z) up, east and south. */
    static void crackedWall(ClientGameTestContext ctx, int x, int z) {
        Map<int[], BlockState> wall = new java.util.HashMap<>();
        for (int i = 0; i < 8; i++) {
            wall.put(new int[]{x + (i & 1), F + (i >> 1 & 1), z + (i >> 2)}, Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
        }
        setBlocks(ctx, wall);
    }

    /** The arena: relative x,z 4..26 cleared from F to F+8 on a stone floor at F-1, stone walls round it, and with
     *  {@code wall} a 4-high wall across x 15 (z 4..26) the path has to go over. */
    static void arena(ClientGameTestContext ctx, boolean wall) {
        ctx.runOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            var server = mc.getSingleplayerServer();
            Map<BlockPos, BlockState> set = new LinkedHashMap<>();
            for (int x = 3; x <= 27; x++) {
                for (int z = 3; z <= 27; z++) {
                    boolean edge = x == 3 || x == 27 || z == 3 || z == 27;
                    set.put(real(frame, x, F - 1, z), Blocks.STONE.defaultBlockState());
                    for (int y = F; y <= F + 8; y++) {
                        boolean solid = (edge && y <= F + 3) || (wall && !edge && x == 15 && y <= F + 3);
                        set.put(real(frame, x, y, z), solid ? Blocks.STONE.defaultBlockState()
                                : Blocks.AIR.defaultBlockState());
                    }
                }
            }
            server.execute(() -> {
                var level = server.overworld();
                for (var e : set.entrySet()) {
                    level.setBlockAndUpdate(e.getKey(), e.getValue());
                }
            });
        });
        ctx.waitTicks(20);
    }

    static BlockPos real(Object frame, int x, int y, int z) {
        return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock", new Class<?>[]{frame.getClass(), BlockPos.class},
                new Object[]{frame, new BlockPos(x, y, z)});
    }

    private static void setBlocks(ClientGameTestContext ctx, Map<int[], BlockState> blocks) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Map<BlockPos, BlockState> set = new LinkedHashMap<>();
            for (var e : blocks.entrySet()) {
                set.put(real(frame, e.getKey()[0], e.getKey()[1], e.getKey()[2]), e.getValue());
            }
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (var e : set.entrySet()) {
                    server.overworld().setBlockAndUpdate(e.getKey(), e.getValue());
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
        ctx.waitTicks(3);
    }

    private static BlockState blockState(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(real(ModUnderTest.staticCall(FRAME, "current"), x, y, z)));
    }

    private static boolean blockAir(ClientGameTestContext ctx, int x, int y, int z) {
        return blockState(ctx, x, y, z).isAir();
    }

    /** AOTV slot 0, Superboom slot 1, Dungeon Breaker slot 2, empty slot 3 (selected). */
    static void giveHotbar(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "SUPERBOOM_TNT", "DUNGEONBREAKER"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        ctx.waitTicks(3);
    }

    /** Server teleport to relative feet (x, F, z), looking along a RELATIVE yaw. */
    static void tpRel(ClientGameTestContext ctx, double x, double z, float relYaw, float pitch) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 p = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, (double) F, z});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, relYaw});
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                sp.teleportTo(server.overworld(), p.x, p.y, p.z, java.util.Set.<net.minecraft.world.entity.Relative>of(),
                        yaw, pitch, false);
                done.set(true);
            });
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            lookYaw = yaw;
            lookPitch = pitch;
            lookSet = true;
        });
        ctx.waitFor(mc -> done.get() != null, 100);
        ctx.waitTicks(2);
    }

    private static float lookYaw;
    private static float lookPitch;
    private static boolean lookSet;

    static Vec3 relPos(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            if (frame == null) {
                return new Vec3(Double.NaN, Double.NaN, Double.NaN);
            }
            return (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                    new Object[]{frame, mc.player.position()});
        });
    }

    /**
     * Waits until he stands in relative block (x, z) at the arena floor; his position then, or null. Checks now, then after
     * each of {@code ticks} ticks (so {@code ticks == 0} is a single look at where he is now - it used to check nothing and
     * always answered null, which made every "has not landed yet" assertion through it vacuous, 2026-10-15).
     */
    /** How far above the floor {@link #waitLanded} looks for him (a case with a raised landing sets it). */
    private static int landUp;
    /** {@code secretAwait}: a head with no skin stands on the spot before the essence does. */
    private static boolean plainHeadFirst;

    static Vec3 waitLanded(ClientGameTestContext ctx, int x, int z, int ticks) {
        for (int i = 0; i <= ticks; i++) {
            Vec3 p = relPos(ctx);
            if (Math.floor(p.x) == x && Math.floor(p.z) == z && Math.abs(p.y - F - landUp) < 0.2) {
                return p;
            }
            if (i < ticks) {
                ctx.waitTicks(1);
            }
        }
        return null;
    }

    private static int frameRotation(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(FRAME, "current"),
                "rotation", new Class<?>[]{}, new Object[]{}));
    }

    private static String frameString(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(FRAME, "current")));
    }

    // ============================================================================================ routes

    private static float relYawTo(int fx, int fz, int tx, int tz) {
        return (float) Math.toDegrees(Math.atan2(-(tx - fx), tz - fz));
    }

    /** Pitch from a sneaking eye over block (fx,fz) down onto the top center of the floor block at (tx,tz). */
    private static float pitchTo(int fx, int fz, int tx, int tz) {
        double horiz = Math.hypot(tx - fx, tz - fz);
        return (float) Math.toDegrees(Math.atan2(1.27, horiz));
    }

    static JsonObject node(String type, int x, int z, float yaw, float pitch) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("x", x + 0.5);
        o.addProperty("y", (double) F);
        o.addProperty("z", z + 0.5);
        o.addProperty("yaw", yaw);
        o.addProperty("pitch", pitch);
        return o;
    }

    static JsonObject ew(int fx, int fz, int tx, int tz, boolean start) {
        JsonObject o = node("ETHERWARP", fx, fz, relYawTo(fx, fz, tx, tz), pitchTo(fx, fz, tx, tz));
        o.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", tx + 0.5, F + 0.05, tz + 0.5));
        if (start) {
            o.addProperty("start", true);
        }
        return o;
    }

    // His three pairs as saved (12-25): each holds a warp no look from its own spot can land.
    private static final String[] NOLOOK_ARCHWAY = {
            "{\"type\":\"DUNGEON_BREAKER\",\"x\":4.5,\"y\":69.0,\"z\":13.5,\"yaw\":178.220993,\"pitch\":7.490318,\"at\":0,\"blocks\":[\"4 70 12\",\"4 70 11\",\"4 70 10\",\"4 70 9\",\"3 70 10\",\"3 70 11\",\"3 69 10\",\"4 69 9\",\"4 69 10\",\"3 69 11\",\"4 69 11\",\"4 69 12\"],\"start\":true}",
            "{\"type\":\"PATH\",\"x\":3.5,\"y\":69.0,\"z\":2.5,\"yaw\":-3.429277,\"pitch\":-1.634248,\"at\":0,\"pair\":1,\"planFrom\":\"3.500000 69.000000 2.500000\",\"planTo\":\"54.500000 90.000000 13.500000\",\"planBreakers\":950766592,\"hops\":[\"3.500000 69.000000 2.500000 -4.085617 6.604100 4 68 13 4.500000 69.050000 13.500000\",\"4.500000 69.050000 13.500000 -73.446884 4.112017 22 68 18 22.500000 69.050000 18.500000\",\"22.500000 69.050000 18.500000 -91.909149 4.476547 52 67 17 52.500000 68.050000 17.500000\",\"52.500000 68.050000 17.500000 -109.281891 -78.298286 55 82 16 55.500000 83.050000 16.500000\",\"55.500000 83.050000 16.500000 161.565048 -60.764473 54 89 13 54.500000 90.050000 13.500000\"]}",
            "{\"type\":\"PATH\",\"x\":54.5,\"y\":90.0,\"z\":13.5,\"yaw\":-62.185181,\"pitch\":61.526035,\"at\":0,\"pair\":1,\"pairEnd\":true}"};
    private static final String[] NOLOOK_SPIDER = {
            "{\"type\":\"DUNGEON_BREAKER\",\"x\":13.5,\"y\":83.0,\"z\":51.5,\"yaw\":58.82251,\"pitch\":13.573441,\"at\":0,\"blocks\":[\"13 84 52\",\"13 83 52\",\"13 83 53\",\"13 84 53\"],\"start\":true}",
            "{\"type\":\"DUNGEON_BREAKER\",\"x\":19.5,\"y\":92.0,\"z\":33.5,\"yaw\":-60.710358,\"pitch\":79.710907,\"at\":0,\"blocks\":[\"20 93 33\",\"20 92 33\"]}",
            "{\"type\":\"DUNGEON_BREAKER\",\"x\":24.5,\"y\":92.0,\"z\":34.5,\"yaw\":19.272949,\"pitch\":13.573845,\"at\":0,\"blocks\":[\"24 92 35\",\"24 93 36\",\"24 92 36\",\"25 93 36\",\"25 92 36\",\"25 93 37\",\"25 92 37\",\"25 93 35\",\"25 92 35\",\"25 91 37\",\"26 91 37\",\"26 90 37\",\"26 89 36\",\"26 90 38\",\"26 89 37\",\"26 90 36\",\"26 89 35\"]}",
            "{\"type\":\"PATH\",\"x\":25.5,\"y\":83.0,\"z\":29.5,\"yaw\":46.411072,\"pitch\":17.90897,\"at\":0,\"pair\":3,\"planFrom\":\"25.500000 83.000000 29.500000\",\"planTo\":\"22.500000 44.000000 47.500000\",\"planBreakers\":-379501469,\"hops\":[\"25.500000 83.000000 29.500000 46.145763 5.251046 15 82 39 15.500000 83.050000 39.500000\",\"15.500000 83.050000 39.500000 -61.220192 4.763280 29 82 47 29.500000 83.050000 47.500000\",\"29.500000 83.050000 47.500000 -81.869896 18.292461 57 74 51 57.500000 75.050000 51.500000\",\"57.500000 75.050000 51.500000 97.278091 42.621490 22 43 47 22.500000 44.050000 47.500000\"]}",
            "{\"type\":\"PATH\",\"x\":22.5,\"y\":44.0,\"z\":47.5,\"yaw\":97.279999,\"pitch\":42.619999,\"at\":0,\"pair\":3,\"pairEnd\":true}"};

    private static final String[] NOLOOK_SLIME = {
            "{\"type\":\"BOOM\",\"x\":8.5,\"y\":69.0,\"z\":12.5,\"yaw\":160.309799,\"pitch\":12.473152,\"at\":0,\"start\":true}",
            "{\"type\":\"PATH\",\"x\":8.5,\"y\":69.0,\"z\":12.5,\"yaw\":130.671112,\"pitch\":89.805862,\"at\":0,\"pair\":3,"
                    + "\"planFrom\":\"8.500000 69.000000 12.500000\",\"planTo\":\"3.500000 86.000000 10.500000\",\"planBreakers\":0,"
                    + "\"hops\":[\"8.500000 69.000000 12.500000 -27.897270 -19.204065 17 76 29 17.500000 77.050000 29.500000\","
                    + "\"17.500000 77.050000 29.500000 151.448608 11.588701 2 71 2 2.500000 72.050000 2.500000\","
                    + "\"2.500000 72.050000 2.500000 -33.168423 -82.104538 3 86 4 3.500000 87.050000 4.500000\","
                    + "\"3.500000 87.050000 4.500000 0.000000 21.388622 3 85 10 3.500000 86.050000 10.500000\"]}",
            "{\"type\":\"PATH\",\"x\":3.5,\"y\":86.0,\"z\":10.5,\"yaw\":-133.48793,\"pitch\":15.385087,\"at\":0,\"pair\":3,\"pairEnd\":true}"};

    /**
     * A PATH pair across Bridges' crushers, started while a slice is in its first warp's line: the warp waits for the
     * slice to move on, and the saved plan is flown as saved (no plan round it).
     */
    private static void caseCrusherReplan(ClientGameTestContext ctx) {
        String before = room;
        room = "Bridges";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            forgetRunMemory(ctx);
            List<JsonObject> nodes = new ArrayList<>();
            for (double[] at : new double[][]{{21.5, 52, 15.5}, {54.5, 53, 15.5}}) {
                JsonObject o = node("PATH", 0, 0, 0f, 0f);
                o.addProperty("x", at[0]);
                o.addProperty("y", at[1]);
                o.addProperty("z", at[2]);
                if (nodes.isEmpty()) {
                    o.addProperty("start", true);
                }
                nodes.add(o);
            }
            Vec3 end = new Vec3(54.5, 53, 15.5);
            java.util.function.Supplier<Boolean> there = () -> relPos(ctx).distanceTo(end) < 1.5;
            tpRelY(ctx, 21.5, 52, 15.5, -90f, 0f);
            ctx.waitTicks(100); // the movers are learned from two moves
            tpRelY(ctx, 18.5, 52, 15.5, -90f, 0f);
            writeRoute(ctx, nodes);
            tpRelY(ctx, 21.5, 52, 15.5, -90f, 0f);
            check(waitFor(ctx, 900, there), "premise: the pair was never flown (at " + relPos(ctx) + ")");
            stopRoute(ctx);
            ctx.waitTicks(20);
            JsonObject first = fileNodes(ctx).get(0).getAsJsonObject();
            check(first.has("hops"), "premise: no plan was saved: " + first);
            JsonArray hops = first.getAsJsonArray("hops");
            String[] h = hops.get(0).getAsString().split(" ");
            java.util.function.Supplier<Boolean> blocked = () -> ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 land = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, Double.parseDouble(h[8]), Double.parseDouble(h[9]),
                        Double.parseDouble(h[10])});
                return (Boolean) ModUnderTest.staticCall("com.killer560.hub.crushers.CrusherField", "warpBlocked",
                        new Class<?>[]{Vec3.class, Vec3.class}, new Object[]{mc.player.getEyePosition(), land});
            });
            for (int run = 1; run <= 3; run++) {
                tpRelY(ctx, 21.5, 52, 15.5, -90f, 0f);
                stopRoute(ctx);
                // Off the node, from a spot with the node's eye line, until a slice comes into it.
                check(waitFor(ctx, 400, () -> !blocked.get()), "premise: the line is never free");
                check(waitFor(ctx, 400, blocked), "premise: no slice ever stands in the saved first warp's line");
                tpRelY(ctx, 18.5, 52, 15.5, -90f, 0f);
                int replans0 = counter(ctx, "hopReplans");
                check(waitFor(ctx, 400, () -> !blocked.get()) && waitFor(ctx, 400, blocked),
                        "premise: the slice does not cycle");
                long m = LogTap.mark();
                tpRelY(ctx, 21.5, 52, 15.5, -90f, 0f);
                boolean arrived = waitFor(ctx, 900, there);
                int replans = counter(ctx, "hopReplans") - replans0;
                for (String l : LogTap.since(m)) {
                    if (l.contains("crusher") || l.contains("planning") || l.contains("use sent")) {
                        println("  " + l);
                    }
                }
                println("RESULT crusher run " + run + ": arrived=" + arrived + " replans=" + replans);
                check(logHas(m, "a crusher is in the line"), "run " + run + ": the warp never met a slice");
                check(replans == 0, "run " + run + ": planned again " + replans + " time(s) round a moving slice");
                check(arrived, "run " + run + " did not arrive (at " + relPos(ctx) + ")");
                stopRoute(ctx);
                ctx.waitTicks(10);
            }
        } finally {
            resetRoutes(ctx);
            room = before;
            buildRoom(ctx, 0);
        }
    }

    /**
     * His Slime pair holds a warp nothing lands, and the way round is behind the wall its BOOM blows: the way on is planned
     * in the first held tick, and the next flight takes it with no hold.
     */
    private static void caseNoLookBoom(ClientGameTestContext ctx) {
        String before = room;
        room = "Slime";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            forgetRunMemory(ctx);
            List<JsonObject> nodes = new ArrayList<>();
            for (String n : NOLOOK_SLIME) {
                nodes.add(JsonParser.parseString(n).getAsJsonObject());
            }
            // The block his hop 1 look met.
            Map<int[], BlockState> wall = new LinkedHashMap<>();
            wall.put(new int[]{9, 70, 14}, Blocks.STONE.defaultBlockState());
            setBlocks(ctx, wall);
            tpRelY(ctx, 10.5, 69.0, 10.5, 0f, 0f);
            ctx.waitTicks(60);
            long m = LogTap.mark();
            writeRoute(ctx, nodes);
            check(waitFor(ctx, 200, () -> logHas(m, "no other way found") || logHas(m, "warp(s) ready in place")),
                    "premise: the saved warps were not judged dead");
            check(!logHas(m, "warp(s) ready in place"), "premise: a way round was there before the boom");
            for (int run = 1; run <= 2; run++) {
                tpRelY(ctx, 10.5, 69.0, 10.5, 0f, 0f);
                ctx.waitTicks(20);
                int holds0 = counter(ctx, "aimHolds");
                int replans0 = counter(ctx, "hopReplans");
                long mf = LogTap.mark();
                tpRelY(ctx, 8.5, 69.0, 12.5, 0f, 0f);
                boolean there = waitFor(ctx, 300, () -> {
                    Vec3 p = relPos(ctx);
                    return Math.hypot(p.x - 3.5, p.z - 10.5) < 1.5 && Math.abs(p.y - 86.0) < 1.0;
                });
                for (String l : LogTap.since(mf)) {
                    if (l.contains("RoutePlan") || l.contains("no look") || l.contains("use sent") || l.contains("Boom")
                            || l.contains("PATH begins") || l.contains("planning")) {
                        println("  " + l);
                    }
                }
                int holds = counter(ctx, "aimHolds") - holds0;
                int replans = counter(ctx, "hopReplans") - replans0;
                println("RESULT slime run " + run + ": arrived=" + there + " holds=" + holds + " replans=" + replans);
                check(logHas(mf, "PATH: flying"), "the path node never flew");
                check(there, "run " + run + " did not arrive on the pair's end (at " + relPos(ctx) + ")");
                if (run == 1) {
                    check(holds == 1 && replans == 1, "premise: run 1 held " + holds + " time(s), replanned " + replans);
                    check(logHas(mf, "for 1 tick(s) - planning the rest"), "the way on was not planned in the first held tick");
                } else {
                    check(holds == 0 && replans == 0, "run 2 held " + holds + " time(s), replanned " + replans);
                }
                stopRoute(ctx);
                ctx.waitTicks(10);
            }
        } finally {
            resetRoutes(ctx);
            room = before;
            buildRoom(ctx, 0);
        }
    }

    /**
     * Archway's dead saved warp is planned again while something else asks for the planner thread, the one every trip is searched
     * on: that must come first, and the replacement still be ready.
     */
    private static void caseRepairAside(ClientGameTestContext ctx) {
        String planner = "autoroutes.RoutePathPlanner";
        String exec = "livemap.autoclear.ClearExecutor";
        String before = room;
        room = "Archway";
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            List<JsonObject> nodes = new ArrayList<>();
            for (String n : NOLOOK_ARCHWAY) {
                nodes.add(JsonParser.parseString(n).getAsJsonObject());
            }
            Map<int[], BlockState> picked = new LinkedHashMap<>();
            for (JsonObject n : nodes) {
                if (n.has("blocks")) {
                    for (var b : n.getAsJsonArray("blocks")) {
                        String[] p = b.getAsString().split(" ");
                        picked.put(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])},
                                Blocks.AIR.defaultBlockState());
                    }
                }
            }
            JsonObject source = nodes.get(nodes.size() - 2);
            setBlocks(ctx, picked);
            tpRelY(ctx, source.get("x").getAsDouble() + 2.0, source.get("y").getAsDouble(),
                    source.get("z").getAsDouble() + 2.0, 0f, 0f);
            ctx.waitTicks(60);
            long m = LogTap.mark();
            writeRoute(ctx, nodes);
            check(waitFor(ctx, 100, () -> logHas(m, "warp(s) ready in place")), "the dead warp was not replaced when the route loaded");
            for (int i = 0; i < 3; i++) {
                ctx.waitTicks(20);
                long mark = LogTap.mark();
                java.util.concurrent.atomic.AtomicReference<String> ran = new java.util.concurrent.atomic.AtomicReference<>();
                ctx.runOnClient(mc -> {
                    // The planner thread is busy until both are queued; then the trip's turn sees what ran before it.
                    dev.testkit.gametest.mod.Mod.staticCall(exec, "onPlanner", (Runnable) () -> {
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
                    dev.testkit.gametest.mod.Mod.staticCall(planner, "forgetRepairs");
                    Object route = dev.testkit.gametest.mod.Mod.staticCall("autoroutes.AutoRoutesFeature", "currentRoute");
                    Object frame = dev.testkit.gametest.mod.Mod.staticCall("autoroutes.AutoRoutesFeature", "editableFrame");
                    dev.testkit.gametest.mod.Mod.staticCall(planner, "repair", route, frame);
                    dev.testkit.gametest.mod.Mod.staticCall(exec, "onPlanner", (Runnable) () ->
                            ran.set(String.valueOf(dev.testkit.gametest.mod.Mod.field(exec, "ranWhat"))));
                });
                check(waitFor(ctx, 100, () -> logHas(mark, "no look can land")), "nothing was planned again");
                check(waitFor(ctx, 200, () -> ran.get() != null), "the planner thread never came to the other plan");
                println("RESULT before the other plan the planner thread ran: " + ran.get());
                check(!ran.get().contains("RoutePathPlanner"), "a trip waited for the repair: " + ran.get());
                check(waitFor(ctx, 100, () -> logHas(mark, "warp(s) ready in place")), "the dead warp was not replaced");
            }
        } finally {
            resetRoutes(ctx);
            room = before;
            buildRoom(ctx, 0);
        }
    }

    /**
     * A saved warp no look can land is replaced before the path node fires: no hold, no replan on the spot, the file
     * left as it was. {@code unloaded}: the dead warp's chunk is not on the client when the route loads - nothing may be
     * judged or planned through unknown air; once it is back the node's own start repairs it.
     */
    private static void caseNoLook(ClientGameTestContext ctx, String name, String[] pair, int[] deadBlock) {
        String before = room;
        room = name;
        int render = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        try {
            buildRoom(ctx, 0);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false);
                if (deadBlock != null) {
                    ModUnderTest.turnOff("com.killer560.hub.chunkcache.ChunkCacheConfig", "setEnabled");
                    ModUnderTest.turnOff("com.killer560.hub.livemap.LiveMapConfig", "setKeepChunksLoaded");
                    ModUnderTest.turnOff("com.killer560.hub.livemap.LiveMapConfig", "setInteractiveMapEnabled");
                }
            });
            List<JsonObject> nodes = new ArrayList<>();
            for (String n : pair) {
                nodes.add(JsonParser.parseString(n).getAsJsonObject());
            }
            Map<int[], BlockState> picked = new LinkedHashMap<>();
            for (JsonObject n : nodes) {
                if (n.has("blocks")) {
                    for (var b : n.getAsJsonArray("blocks")) {
                        String[] p = b.getAsString().split(" ");
                        picked.put(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])},
                                Blocks.AIR.defaultBlockState());
                    }
                }
            }
            JsonObject source = nodes.get(nodes.size() - 2);
            JsonObject end = nodes.get(nodes.size() - 1);
            double[] at = {end.get("x").getAsDouble(), end.get("y").getAsDouble(), end.get("z").getAsDouble()};
            setBlocks(ctx, picked);
            // Away from every node: the load must not start the route.
            tpRelY(ctx, source.get("x").getAsDouble() + 2.0, source.get("y").getAsDouble(),
                    source.get("z").getAsDouble() + 2.0, 0f, 0f);
            ctx.waitTicks(60);
            int[] chunk = null;
            if (deadBlock != null) {
                chunk = ctx.computeOnClient(mc -> {
                    BlockPos p = real(ModUnderTest.staticCall(FRAME, "current"), deadBlock[0], deadBlock[1], deadBlock[2]);
                    return new int[]{p.getX() >> 4, p.getZ() >> 4};
                });
                forgetChunk(ctx, chunk[0], chunk[1]);
            }
            long m = LogTap.mark();
            writeRoute(ctx, nodes);
            ctx.waitTicks(40);
            boolean ready = false;
            if (chunk != null) {
                check(!logHas(m, "no look can land"), "a warp over an unloaded chunk was judged");
                resendChunk(ctx, chunk[0], chunk[1]);
            } else {
                // Judged after the flight: a jar without the repair must fail on the hop it cannot land.
                ready = waitFor(ctx, 60, () -> logHas(m, "warp(s) ready in place"));
            }
            int holds0 = counter(ctx, "aimHolds");
            int replans0 = counter(ctx, "hopReplans");
            long mf = LogTap.mark();
            tpRelY(ctx, source.get("x").getAsDouble(), source.get("y").getAsDouble(), source.get("z").getAsDouble(),
                    0f, 0f);
            boolean there = waitFor(ctx, 300, () -> {
                Vec3 p = relPos(ctx);
                return Math.hypot(p.x - at[0], p.z - at[2]) < 1.5 && Math.abs(p.y - at[1]) < 1.0;
            });
            for (String l : LogTap.since(m)) {
                if (l.contains("RoutePlan") || l.contains("no look") || l.contains("repaired warp")) {
                    println("  " + l);
                }
            }
            int holds = counter(ctx, "aimHolds") - holds0;
            int replans = counter(ctx, "hopReplans") - replans0;
            println(name + ": arrived=" + there + " holds=" + holds + " replans=" + replans);
            check(logHas(mf, "PATH: flying"), "the path node never flew");
            check(there, "did not arrive on the pair's end (at " + relPos(ctx) + ")");
            if (chunk == null) {
                check(holds == 0 && replans == 0, "the flight held " + holds + " time(s), replanned " + replans);
                check(ready, "the dead warp was not replaced when the route loaded");
                check(logHas(mf, "repaired warp(s)"), "the replaced warps were not the ones flown");
            }
            String saved = fileNodes(ctx).get(nodes.size() - 2).getAsJsonObject().get("hops").toString();
            check(saved.equals(source.get("hops").toString()), "his saved warps were rewritten: " + saved);
        } finally {
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(render);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                        "setInteractiveMapEnabled", true);
            });
            resetRoutes(ctx);
            room = before;
            buildRoom(ctx, 0);
        }
    }

    private static int counter(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, method));
    }

    private static void forgetChunk(ClientGameTestContext ctx, int cx, int cz) {
        ctx.runOnClient(mc -> mc.getConnection().handleForgetLevelChunk(
                new net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket(
                        new net.minecraft.world.level.ChunkPos(cx, cz))));
        ctx.waitTicks(2);
    }

    private static void resendChunk(ClientGameTestContext ctx, int cx, int cz) {
        AtomicReference<net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket> packet =
                new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                packet.set(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(
                        level.getChunk(cx, cz), level.getLightEngine(), null, null));
            });
        });
        ctx.waitFor(mc -> packet.get() != null, 200);
        ctx.runOnClient(mc -> mc.getConnection().handleLevelChunkWithLight(packet.get()));
        ctx.waitTicks(20);
    }

    static void writeRoute(ClientGameTestContext ctx, List<JsonObject> nodes) {
        // The reload can land seconds after the write (2026-10-14/15: 1013-bat, 1014-batmem, 1014-awaitmem each armed
        // outside their window once). Every caller gets the route in memory before it moves on.
        long loadMark = LogTap.mark();
        String loaded = "Loaded " + (nodes == null ? 0 : 1) + " route";
        ctx.runOnClient(mc -> {
            try {
                Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
                JsonObject routes = new JsonObject();
                if (nodes != null) {
                    JsonArray arr = new JsonArray();
                    nodes.forEach(arr::add);
                    JsonObject r = new JsonObject();
                    r.add("nodes", arr);
                    routes.add(room, r);
                }
                JsonObject root = new JsonObject();
                root.addProperty("version", 1);
                root.add("routes", routes);
                Files.createDirectories(file.getParent());
                Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
                ModUnderTest.staticCall(STORE, "reload");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(2);
        waitFor(ctx, 100, () -> logHas(loadMark, loaded));
        // The case before may have left him standing on this spot's node, so the load itself can start the route; then
        // arm()'s step off and on sees it already running and never logs a fresh start. Every case begins idle.
        ctx.waitTicks(2);
        if (running(ctx)) {
            stopRoute(ctx);
        }
    }

    static void resetRoutes(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test reset"});
            if ((Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")) {
                ModUnderTest.staticCall(FEATURE, "setEditMode", new Class<?>[]{boolean.class}, new Object[]{false});
            }
        });
        writeRoute(ctx, null);
    }

    private static JsonArray fileNodes(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                // A save is written on the mod's writer thread: the file is behind until that is through.
                ModUnderTest.staticCall("com.killer560.hub.shared.SharedWriter", "drain", new Class<?>[]{long.class},
                        new Object[]{3000L});
                Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
                if (!Files.exists(file)) {
                    return new JsonArray();
                }
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject routes = root.getAsJsonObject("routes");
                if (routes == null || !routes.has(room)) {
                    return new JsonArray();
                }
                return routes.getAsJsonObject(room).getAsJsonArray("nodes");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The routes file's nodes, by the floor of their relative x, must be exactly {@code xs} in order. */
    private static void expectXs(ClientGameTestContext ctx, String step, int... xs) {
        ctx.waitTicks(3);
        JsonArray nodes = fileNodes(ctx);
        List<Integer> got = new ArrayList<>();
        for (JsonElement e : nodes) {
            got.add((int) Math.floor(e.getAsJsonObject().get("x").getAsDouble()));
        }
        List<Integer> want = new ArrayList<>();
        for (int x : xs) {
            want.add(x);
        }
        println(step + ": file " + got);
        check(got.equals(want), step + ": the routes file holds " + got + ", expected " + want);
    }

    private static void checkSnapped(JsonObject n, int bx, int bz) {
        double x = n.get("x").getAsDouble();
        double z = n.get("z").getAsDouble();
        check(Math.abs(x - (bx + 0.5)) < 1e-3 && Math.abs(z - (bz + 0.5)) < 1e-3,
                "node not on the center of block (" + bx + "," + bz + "): " + n);
    }

    private static int plans(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(PLANNER, "plansStarted"));
    }

    // ============================================================================================ input

    /** Types a line into a real ChatScreen and submits it - the path his typing takes. An /ar add is typed facing the
     *  way the last tpRel asked for: the gametest window's own mouse can turn the camera in between (a boom node once
     *  saved yaw 128.9 instead of 90), and the look is part of what /ar add records. */
    private static void cmd(ClientGameTestContext ctx, String line) {
        if (line.startsWith("/ar add")) {
            // The last node's route finishes first (a walk sprints until it hits the wall), as he would wait.
            waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
        }
        ctx.runOnClient(mc -> {
            if (line.startsWith("/ar add") && lookSet) {
                mc.player.setYRot(lookYaw);
                mc.player.setXRot(lookPitch);
            }
            net.minecraft.client.gui.screens.ChatScreen screen = new net.minecraft.client.gui.screens.ChatScreen("", false);
            McCompat.setScreen(mc, screen);
            screen.handleChatInput(line, true);
            if (McCompat.screen(mc) == screen) {
                McCompat.setScreen(mc, null);
            }
        });
        ctx.waitTicks(2);
    }

    /** Whether a "[RightClick] use seq" line says the ray along the look the server had heard met a block. */
    private static boolean meetsBlock(String useLine) {
        return useLine.contains("server ray meets ") && !useLine.contains("server ray meets nothing");
    }

    /** A real right click on a relative block, through the game mode (his click). */
    private static void rightClick(ClientGameTestContext ctx, int x, int y, int z, Direction face) {
        clickNow(ctx, x, y, z, face);
        ctx.waitTicks(2);
    }

    private static void clickNow(ClientGameTestContext ctx, int x, int y, int z, Direction face) {
        ctx.runOnClient(mc -> {
            BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
            Vec3 centre = Vec3.atCenterOf(pos);
            BlockHitResult hit = new BlockHitResult(centre, face, pos, false);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        });
    }

    private static void openEditor(ClientGameTestContext ctx, int n) {
        cmd(ctx, "/ar edit " + n);
        boolean open = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null
                && McCompat.screen(mc).getClass().getName().equals(EDIT_SCREEN)));
        check(open, "/ar edit " + n + " did not open the node editor (screen "
                + ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc))) + ")");
        ctx.waitTicks(3);
    }

    private static List<String> labels(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            Screen s = McCompat.screen(mc);
            if (s != null) {
                for (var child : s.children()) {
                    if (child instanceof AbstractWidget w) {
                        out.add(strip(w.getMessage().getString()));
                    }
                }
            }
            return out;
        });
    }

    /** A click at the widget's DRAWN center, through the screen's own mouseClicked. Exact label, else prefix. */
    private static void press(ClientGameTestContext ctx, String label) {
        String result = ctx.computeOnClient(mc -> {
            Screen s = McCompat.screen(mc);
            if (s == null) {
                return "no screen";
            }
            AbstractWidget found = null;
            for (var child : s.children()) {
                if (child instanceof AbstractWidget w && !(w instanceof net.minecraft.client.gui.components.EditBox)) {
                    String l = strip(w.getMessage().getString());
                    if (l.equals(label)) {
                        found = w;
                        break;
                    }
                    if (found == null && l.startsWith(label)) {
                        found = w;
                    }
                }
            }
            if (found == null) {
                return "no button \"" + label + "\"";
            }
            double x = found.getX() + found.getWidth() / 2.0;
            double y = found.getY() + found.getHeight() / 2.0;
            boolean took = s.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)), false);
            s.mouseReleased(new MouseButtonEvent(x, y, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)));
            return took ? "ok" : "click at " + x + "," + y + " on \"" + label + "\" was not taken";
        });
        check("ok".equals(result), result + " - on " + labels(ctx));
        ctx.waitTicks(1);
    }

    /** Every widget on screen and none overlapping another. */
    private static void checkLayout(ClientGameTestContext ctx) {
        String bad = ctx.computeOnClient(mc -> {
            Screen s = McCompat.screen(mc);
            List<AbstractWidget> ws = new ArrayList<>();
            for (var child : s.children()) {
                if (child instanceof AbstractWidget w && w.visible) {
                    ws.add(w);
                }
            }
            for (AbstractWidget a : ws) {
                if (a.getX() < 0 || a.getY() < 0 || a.getX() + a.getWidth() > s.width || a.getY() + a.getHeight() > s.height) {
                    return "\"" + strip(a.getMessage().getString()) + "\" is off the " + s.width + "x" + s.height + " screen";
                }
                for (AbstractWidget b : ws) {
                    if (a != b && a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                            && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight()) {
                        return "\"" + strip(a.getMessage().getString()) + "\" overlaps \"" + strip(b.getMessage().getString()) + "\"";
                    }
                }
            }
            return null;
        });
        check(bad == null, "editor layout: " + bad);
    }

    // ============================================================================================ helpers

    static boolean logHas(long mark, String text) {
        return logIndex(mark, text) >= 0;
    }

    /** The await saw its secret - under the chest's screen, or the tick before the screen arrived. */
    private static boolean awaitMet(long mark) {
        return logHas(mark, "await met under a screen") || logHas(mark, "await held it");
    }

    private static boolean logHasAll(long mark, String a, String b) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(a) && l.contains(b)) {
                return true;
            }
        }
        return false;
    }

    private static int logIndex(long mark, String text) {
        List<String> lines = LogTap.since(mark);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(text)) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> tail(List<String> l, int n) {
        return l.subList(Math.max(0, l.size() - n), l.size());
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }

    private static void teardown(ClientGameTestContext ctx) {
        try {
            resetRoutes(ctx);
        } catch (Throwable ignored) {
            // never replaces the verdict
        }
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
                // NOT SimState.leave() here: leaving through the disconnect, as he does, lets the sim's own unload
                // reset its per-map state. Calling leave() first skipped that, and a Dungeon Breaker block still
                // waiting to regrow then tried to come back in the NEXT world's server, which hung its loading
                // screen (2026-10-05; the mod now drops it on any unload as well).
            } catch (Throwable ignored) {
                // never replaces the verdict
            }
        });
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        // Let the mod's own unload handler (deferred to a client tick) run first: it resets the per-map state only
        // while the sim is still active, so calling leave() before it ran skips that reset. The likely way 96-ar-mimic's
        // five starred mimics reached a later floor (89 read "1 spawned, 5 starred", 2026-10-06 and 2026-10-07; the
        // mod's builds now forget them either way).
        try {
            ctx.waitFor(mc -> !(Boolean) ModUnderTest.staticCall(SIM_STATE, "isActive"), 200);
        } catch (RuntimeException | AssertionError ignored) {
            // the leave() below still turns it off; never replaces the verdict
        }
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(SIM_STATE, "leave");
            } catch (Throwable ignored) {
                // never replaces the verdict
            }
        });
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 400);
    }

    // ============================================================================================ ar-nodes (656-662)

    /**
     * killer560's Auto Routes items of 2026-10-09 (mod ar-nodes). Nested so they share this suite's world, sampler and
     * helpers; kept in one block because this file is merged a lot.
     */
    static final class ArNodesCases {
        private ArNodesCases() {
        }

        private static final List<double[]> JUMP_SAMPLES = new ArrayList<>();
        private static volatile boolean jumpSampling;
        private static boolean jumpHooked;

        private static int executorInt(ClientGameTestContext ctx, String method) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, method));
        }

        /** The block as the integrated SERVER has it (relative coordinates). */
        private static BlockState serverState(ClientGameTestContext ctx, int x, int y, int z) {
            AtomicReference<BlockState> got = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
                var server = mc.getSingleplayerServer();
                server.execute(() -> got.set(server.overworld().getBlockState(pos)));
            });
            ctx.waitFor(mc -> got.get() != null, 100);
            return got.get();
        }

        private static JsonArray breakerBlocks(ClientGameTestContext ctx) {
            for (JsonElement e : fileNodes(ctx)) {
                JsonObject n = e.getAsJsonObject();
                if ("DUNGEON_BREAKER".equals(n.get("type").getAsString())) {
                    JsonArray b = n.getAsJsonArray("blocks");
                    return b == null ? new JsonArray() : b;
                }
            }
            return null;
        }

        private static void editMode(ClientGameTestContext ctx, boolean on) {
            boolean now = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode"));
            if (now != on) {
                cmd(ctx, "/ar edit db");
                ctx.waitTicks(3);
            }
            check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")) == on,
                    "edit mode did not turn " + (on ? "on" : "off"));
        }

        /** A breaker node far from where he picks (the old code measured from it), Dungeon Breaker in hand, charges full. */
        private static void breakerSetup(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            writeRoute(ctx, List.of(node("DUNGEON_BREAKER", 6, 24, 0f, 0f)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
            ctx.waitTicks(40); // charges back to full
        }

        private static double eyeToBox(ClientGameTestContext ctx, int x, int y, int z) {
            return ctx.computeOnClient(mc -> {
                BlockPos p = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
                return Math.sqrt(new net.minecraft.world.phys.AABB(p).distanceToSqr(mc.player.getEyePosition()));
            });
        }

        /**
         * 656 (killer560, 2026-10-11: "in edit mode the node should not break blocks but I should be able to"). A right
         * click in /ar edit db picks the stone and the mod sends NO dig for it - the stone stands on the server. His own
         * left click then breaks it (his dig, no route acting). With the stone back and edit mode still open, stepping
         * onto the start breaker node that holds it fires nothing for 40 ticks. Control: edit mode off, the same step
         * fires the node and it breaks the stone. Re-adding and shift-removing send nothing.
         */
        static void addBreak(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            JsonObject br = node("DUNGEON_BREAKER", 20, 6, 0f, 0f);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
            setBlocks(ctx, Map.of(new int[]{22, F + 1, 6}, Blocks.STONE.defaultBlockState()));
            tpRel(ctx, 20.5, 9.5, -90f, 0f);
            ctx.waitTicks(40); // charges back to full
            try {
                editMode(ctx, true);
                tpRel(ctx, 20.5, 6.5, -90f, 0f);
                ctx.waitTicks(5);
                check(serverState(ctx, 22, F + 1, 6).is(Blocks.STONE), "the stone is not there on the server to begin with");
                // ---- the pick: no dig from the mod ----
                long m = LogTap.mark();
                startSampling(ctx);
                rightClick(ctx, 22, F + 1, 6, Direction.WEST);
                ctx.waitTicks(20);
                List<Sample> s = stopSampling(ctx);
                JsonArray picked = breakerBlocks(ctx);
                boolean standing = serverState(ctx, 22, F + 1, 6).is(Blocks.STONE);
                println("656 pick: " + countOut(s, "player_action") + " dig(s), " + countOut(s, dev.testkit.compat.McPackets.swingId())
                        + " swing, server stone " + standing + ", picked " + picked);
                check(picked != null && picked.size() == 1, "the right click did not pick the stone: " + picked);
                check(countOut(s, "player_action") == 0, "picking a block made the mod send " + countOut(s, "player_action")
                        + " dig(s)");
                check(standing, "picking a block broke it");

                // ---- his own left click breaks it; the route does nothing ----
                check(aimedAt(ctx, 22, F + 1, 6), "his left click is not aimed at the picked stone");
                startSampling(ctx);
                leftClick(ctx, 2);
                ctx.waitTicks(10);
                s = stopSampling(ctx);
                boolean air = serverState(ctx, 22, F + 1, 6).isAir();
                println("656 his left click: " + countOut(s, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(s, "player_action")
                        + " dig(s), server air " + air);
                check(countOut(s, "player_action") >= 1 && air, "his own left click did not break the picked stone");
                check(!logHas(m, "DUNGEON_BREAKER acted"), "a breaker node acted while edit mode was open");

                // ---- the stone back; standing on its breaker node with edit mode open fires nothing ----
                setBlocks(ctx, Map.of(new int[]{22, F + 1, 6}, Blocks.STONE.defaultBlockState()));
                tpRel(ctx, 20.5, 9.5, -90f, 0f);
                ctx.waitTicks(10);
                long m2 = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 20.5, 6.5, -90f, 0f);
                ctx.waitTicks(40);
                s = stopSampling(ctx);
                boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
                standing = serverState(ctx, 22, F + 1, 6).is(Blocks.STONE);
                println("656 node in edit mode: " + countOut(s, "player_action") + " dig(s) in 40 ticks, running "
                        + running + ", stone standing " + standing);
                check(countOut(s, "player_action") == 0, "a breaker node sent digs while edit mode was open");
                check(!running && !logHas(m2, "DUNGEON_BREAKER acted"), "a breaker node fired while edit mode was open");
                check(standing, "the picked stone broke while edit mode was open");

                // Already picked: no second add, no dig.
                startSampling(ctx);
                rightClick(ctx, 22, F + 1, 6, Direction.WEST);
                ctx.waitTicks(10);
                s = stopSampling(ctx);
                check(countOut(s, "player_action") == 0, "re-adding a picked block sent a dig");
                check(breakerBlocks(ctx).size() == 1, "re-adding a picked block changed the list");

                // ---- control: edit mode off, the same step fires the node and it breaks the stone ----
                editMode(ctx, false);
                tpRel(ctx, 20.5, 9.5, -90f, 0f);
                ctx.waitTicks(10);
                long m3 = LogTap.mark();
                tpRel(ctx, 20.5, 6.5, -90f, 0f);
                boolean broke = waitFor(ctx, 40, () -> serverState(ctx, 22, F + 1, 6).isAir());
                println("656 control (edit mode off): node broke the stone " + broke + ", acted "
                        + logHas(m3, "DUNGEON_BREAKER acted"));
                check(broke && logHas(m3, "DUNGEON_BREAKER acted"),
                        "the control breaker node did not break the stone - the edit-mode check proves nothing");
                stopRoute(ctx);

                // Shift-remove in edit mode: nothing broken.
                setBlocks(ctx, Map.of(new int[]{22, F + 1, 6}, Blocks.STONE.defaultBlockState()));
                tpRel(ctx, 20.5, 9.5, -90f, 0f);
                editMode(ctx, true);
                ctx.getInput().holdKey(options -> options.keyShift);
                waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> mc.player.isShiftKeyDown()));
                startSampling(ctx);
                rightClick(ctx, 22, F + 1, 6, Direction.WEST);
                ctx.waitTicks(10);
                s = stopSampling(ctx);
                ctx.getInput().releaseKey(options -> options.keyShift);
                ctx.waitTicks(3);
                println("656 remove: " + countOut(s, "player_action") + " dig(s), picked " + breakerBlocks(ctx));
                check(countOut(s, "player_action") == 0, "a shift-right-click remove sent a dig");
                check(breakerBlocks(ctx).isEmpty(), "shift-right-click did not remove the block");
            } finally {
                ctx.getInput().releaseKey(options -> options.keyShift);
                editMode(ctx, false);
                stopRoute(ctx);
            }
        }

        /** 657, item 1b: in edit mode with the Dungeon Breaker held, his own left click swings, digs and breaks. */
        static void editAttack(ClientGameTestContext ctx) {
            breakerSetup(ctx);
            try {
                setBlocks(ctx, Map.of(new int[]{22, F + 1, 8}, Blocks.STONE.defaultBlockState()));
                tpRel(ctx, 20.5, 8.5, -90f, 0f);
                ctx.waitTicks(5);
                editMode(ctx, true);
                check(aimedAt(ctx, 22, F + 1, 8), "the left click is not aimed at its stone");
                startSampling(ctx);
                leftClick(ctx, 2);
                ctx.waitTicks(10);
                List<Sample> s = stopSampling(ctx);
                boolean serverAir = serverState(ctx, 22, F + 1, 8).isAir();
                println("657 edit-mode left click: " + countOut(s, dev.testkit.compat.McPackets.swingId()) + " swing, " + countOut(s, "player_action")
                        + " dig(s), server air " + serverAir + ", picked " + breakerBlocks(ctx));
                check(countOut(s, dev.testkit.compat.McPackets.swingId()) >= 1, "the left click in edit mode did not swing");
                check(countOut(s, "player_action") >= 1, "the left click in edit mode sent no dig");
                check(serverAir, "the left click in edit mode did not break the stone on the server");
                check(breakerBlocks(ctx).isEmpty(), "a left click picked a block");
            } finally {
                editMode(ctx, false);
            }
        }

        /**
         * 658, item 1c: "I can manually click on blocks but it says they are too far for my breaker." Reach is from his
         * eye to the block's box, at 4.5 (a plain dig; the wiki gives the Dungeon Breaker no range of its own). The node
         * stands at (6,24), far from both picks - the old measure, from the node, refused both. 4.45 is accepted (the mod
         * sends no dig for a pick), 4.55 is refused.
         */
        static void reach(ClientGameTestContext ctx) {
            breakerSetup(ctx);
            try {
                setBlocks(ctx, Map.of(new int[]{24, F + 1, 12}, Blocks.STONE.defaultBlockState(),
                        new int[]{24, F + 1, 16}, Blocks.STONE.defaultBlockState()));
                editMode(ctx, true);
                // Eye at x 19.55, block face at x 24, eye height inside the block's y span: box distance 4.45.
                tpRel(ctx, 19.55, 12.5, -90f, 0f);
                ctx.waitTicks(5);
                double dIn = eyeToBox(ctx, 24, F + 1, 12);
                long m = LogTap.mark();
                startSampling(ctx);
                rightClick(ctx, 24, F + 1, 12, Direction.WEST);
                ctx.waitTicks(15);
                List<Sample> s = stopSampling(ctx);
                JsonArray after1 = breakerBlocks(ctx);
                println(String.format(Locale.US, "658 at %.3f: picked %s, %d dig(s), server air %s", dIn, after1,
                        countOut(s, "player_action"), serverState(ctx, 24, F + 1, 12).isAir()));
                check(Math.abs(dIn - 4.45) < 0.02, String.format(Locale.US, "the in-reach pick was measured at %.3f, not 4.45", dIn));
                check(after1 != null && after1.size() == 1, "a block 4.45 from his eye was refused: " + after1);
                check(!logHas(m, "out of your reach"), "a block 4.45 from his eye was called out of reach");
                check(countOut(s, "player_action") == 0, "the accepted pick made the mod send " + countOut(s, "player_action")
                        + " digs");

                tpRel(ctx, 19.45, 16.5, -90f, 0f);
                ctx.waitTicks(5);
                double dOut = eyeToBox(ctx, 24, F + 1, 16);
                m = LogTap.mark();
                startSampling(ctx);
                rightClick(ctx, 24, F + 1, 16, Direction.WEST);
                ctx.waitTicks(15);
                s = stopSampling(ctx);
                JsonArray after2 = breakerBlocks(ctx);
                println(String.format(Locale.US, "658 at %.3f: picked %s, %d dig(s)", dOut, after2,
                        countOut(s, "player_action")));
                check(Math.abs(dOut - 4.55) < 0.02, String.format(Locale.US, "the out-of-reach pick was measured at %.3f", dOut));
                check(after2 != null && after2.size() == 1, "a block 4.55 from his eye was accepted: " + after2);
                check(logHas(m, "out of your reach"), "no 'out of your reach' line for the 4.55 pick");
                check(countOut(s, "player_action") == 0, "the refused pick still sent a dig");
            } finally {
                editMode(ctx, false);
            }
        }

        /**
         * arstuck-1125 (killer560 2026-11-25: "my auto routes continuously get stuck ... freezing and it wont let me move").
         * A warp held with no limit of its own kept the node acting: every fresh movement key was "overridden for its
         * action" (26 s on his Pressure Plates #24, again on Slime #14 ETHERWARP), and his left click - the one the chat
         * line asks for - went out as a dig because the AIM step's attack hand-back exempted only a missing landing block
         * and a pick. A start ew node (8,10) -> (16,10). Pass 1 and 2: a stone on its landing, which the ROTATE node after it
         * fires from, so no other way helps and the aim check holds it ("no look from here lands on"); pass 3: a placed node
         * with a stone at (12,F,10), held for the new block in its line. Pass 1: a fresh strafe stops the route and he moves. Passes 2 and 3: one left click sends the
         * warp (one use_item, "Left click on node #1 ETHERWARP: released its wait") and is never handed to vanilla.
         */
        static void stuckHold(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            float yaw = relYawTo(8, 10, 16, 10);
            float pitch = pitchTo(8, 10, 16, 10);
            try {
                for (int pass = 1; pass <= 3; pass++) {
                    resetRoutes(ctx);
                    setBlocks(ctx, Map.of(new int[]{pass == 3 ? 12 : 16, F, 10}, Blocks.STONE.defaultBlockState(),
                            new int[]{pass == 3 ? 16 : 12, F, 10}, Blocks.AIR.defaultBlockState()));
                    writeRoute(ctx, pass == 3 ? List.of(ewPlaced(8, 10, 16, 10))
                            : List.of(ew(8, 10, 16, 10, true), node("ROTATE", 16, 10, 0f, 0f)));
                    String why = pass == 3 ? "was not there when the node was placed" : "no look from here lands on";
                    tpRel(ctx, 8.5, 6.5, yaw, pitch);
                    ctx.waitTicks(5);
                    long m = LogTap.mark();
                    tpRel(ctx, 8.5, 10.5, yaw, pitch);
                    ctx.waitTicks(40);
                    boolean held = running(ctx) && logHas(m, why);
                    println("arstuck pass " + pass + ": held (" + why + ") " + held + " at " + relPos(ctx));
                    check(held, "pass " + pass + " premise: the warp was not held (" + why + ") - the freeze did not happen");
                    long mk = LogTap.mark();
                    if (pass == 1) {
                        Vec3 before = relPos(ctx);
                        ctx.getInput().holdKey(o -> o.keyLeft);
                        ctx.waitTicks(10);
                        ctx.getInput().releaseKey(o -> o.keyLeft);
                        ctx.waitTicks(3);
                        Vec3 after = relPos(ctx);
                        double moved = Math.hypot(after.x - before.x, after.z - before.z);
                        boolean on = running(ctx);
                        long overridden = LogTap.since(mk).stream().filter(l -> l.contains("overridden for its action")).count();
                        println(String.format(Locale.US, "arstuck pass 1: strafe moved %.2f, route running after %s, "
                                + "overridden lines %d", moved, on, overridden));
                        check(!on && logHas(mk, "you moved"), "a fresh movement key did not end the held warp (it was "
                                + "overridden - he could not move)");
                        check(moved >= 0.5, String.format(Locale.US, "he moved only %.2f block(s) strafing 10 ticks while "
                                + "the warp was held", moved));
                    } else {
                        startSampling(ctx);
                        leftClick(ctx, 2);
                        ctx.waitTicks(8);
                        List<Sample> s = stopSampling(ctx);
                        println("arstuck pass " + pass + ": use_item after the left click " + countOut(s, "use_item")
                                + ", player_action " + countOut(s, "player_action") + ", released "
                                + logHas(mk, "released its wait") + ", attack handed to vanilla "
                                + logHas(mk, "your attack goes out this tick"));
                        check(logHas(mk, "Left click on node #1 ETHERWARP: released its wait"), "pass " + pass
                                + ": his left click did not release the held warp (the chat line says it sends it)");
                        // Pass 3: his warp stops on the stone in its line, and the server's answer sends it on from there.
                        long resent = pass < 3 ? 0 : LogTap.since(mk).stream().filter(l -> l.contains("sending it once more")).count();
                        check(resent <= 1 && countOut(s, "use_item") == 1 + resent, "pass " + pass + ": " + countOut(s, "use_item")
                                + " use_item after his left click on the held warp, expected 1 and " + resent + " sent on from the stone");
                        check(countOut(s, "player_action") == 0 && !logHas(mk, "your attack goes out this tick"), "pass "
                                + pass + ": his left click went to vanilla as an attack instead of sending the held warp");
                        stopRoute(ctx);
                    }
                }
            } finally {
                setBlocks(ctx, Map.of(new int[]{12, F, 10}, Blocks.AIR.defaultBlockState(),
                        new int[]{16, F, 10}, Blocks.AIR.defaultBlockState()));
                stopRoute(ctx);
            }
        }

        private static JsonObject ewPlaced(int fx, int fz, int tx, int tz) {
            JsonObject o = ew(fx, fz, tx, tz, true);
            o.addProperty("placeEye", String.format(Locale.US, "%.3f %.3f %.3f", fx + 0.5, F + 1.27, fz + 0.5));
            return o;
        }

        private static void setServerBlock(ClientGameTestContext ctx, int x, int y, int z, BlockState state) {
            ctx.runOnClient(mc -> {
                BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
                var server = mc.getSingleplayerServer();
                server.execute(() -> server.overworld().setBlockAndUpdate(pos, state));
            });
        }

        /**
         * 659, item 2: "if it needs to etherwarp somewhere but a block is in the way, have it just wait until that block
         * moves, if it is part of a route where the block wasn't there when the node was placed." A start ew node
         * (8,10) -> (16,10) placed along a clear line; a stone at (12,F,10) put in that line afterwards. Standing on the
         * node: no use for 40 ticks, the route still running, he has not moved. The stone removed on the server: the use
         * goes on the first tick the client sees it gone (at most one tick later) and he lands on (16,10). Controls: a
         * node /ar add-ed with the stone ALREADY there lands on the stone as before (no wait); a node from before
         * placeEye existed never takes this wait: its way onto (16,10) is planned again round the stone (routeaim-1223).
         */
        static void ewBlockWait(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            float yaw = relYawTo(8, 10, 16, 10);
            float pitch = pitchTo(8, 10, 16, 10);
            try {
                // ---- a block that was NOT there at placement: wait, then warp ----
                writeRoute(ctx, List.of(ewPlaced(8, 10, 16, 10)));
                setBlocks(ctx, Map.of(new int[]{12, F, 10}, Blocks.STONE.defaultBlockState()));
                tpRel(ctx, 8.5, 6.5, yaw, pitch);
                ctx.waitTicks(5);
                int waitBefore = executorInt(ctx, "lineWaitTicksTotal");
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 8.5, 10.5, yaw, pitch);
                ctx.waitTicks(40);
                List<Sample> s = stopSampling(ctx);
                boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
                Vec3 at = relPos(ctx);
                int waited = executorInt(ctx, "lineWaitTicksTotal") - waitBefore;
                println(String.format(Locale.US, "659 blocked: %d use_item, running %s, at (%.2f, %.2f), waited %d tick(s)",
                        countOut(s, "use_item"), running, at.x, at.z, waited));
                check(logHas(m, "was not there when the node was placed"), "the node never said it was waiting on the block");
                check(countOut(s, "use_item") == 0, "the etherwarp went out with a new block in its line");
                check(running, "the route stopped instead of waiting");
                check(Math.floor(at.x) == 8 && Math.floor(at.z) == 10, "he moved off the node while it waited: " + at);
                check(waited >= 30, "only " + waited + " tick(s) of waiting were counted in 40");

                // Remove it: the warp goes within a tick of the client seeing it gone.
                long m2 = LogTap.mark();
                setServerBlock(ctx, 12, F, 10, Blocks.AIR.defaultBlockState());
                int seenAir = -1;
                int warped = -1;
                for (int t = 0; t < 40 && warped < 0; t++) {
                    if (seenAir < 0 && blockAir(ctx, 12, F, 10)) {
                        seenAir = t;
                    }
                    if (logHas(m2, "is clear again after")) {
                        warped = t;
                    }
                    ctx.waitTicks(1);
                }
                Vec3 landed = waitLanded(ctx, 16, 10, 40);
                println("659 removed: client saw air at t" + seenAir + ", warp at t" + warped + ", landed " + landed);
                check(seenAir >= 0 && warped >= 0, "no warp after the block went (air seen t" + seenAir + ")");
                check(warped - seenAir <= 1, "the warp went " + (warped - seenAir) + " tick(s) after the block was gone");
                check(landed != null, "he did not land on (16,10) after the line cleared (at " + relPos(ctx) + ")");
                stopRoute(ctx);

                // ---- control: the block WAS there when the node was placed - /ar add lands on it, no wait ----
                resetRoutes(ctx);
                setBlocks(ctx, Map.of(new int[]{12, F, 10}, Blocks.STONE.defaultBlockState()));
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
                tpRel(ctx, 8.5, 10.5, yaw, pitch);
                ctx.waitTicks(5);
                waitBefore = executorInt(ctx, "lineWaitTicksTotal");
                cmd(ctx, "/ar add ew");
                boolean onStone = waitFor(ctx, 40, () -> {
                    Vec3 p = relPos(ctx);
                    return Math.floor(p.x) == 12 && Math.floor(p.z) == 10 && Math.abs(p.y - (F + 1)) < 0.2;
                });
                JsonArray nodes = fileNodes(ctx);
                println("659 placed with the block there: on the stone " + onStone + ", node " + nodes + ", waited "
                        + (executorInt(ctx, "lineWaitTicksTotal") - waitBefore));
                check(nodes.size() == 1 && nodes.get(0).getAsJsonObject().has("placeEye"), "/ar add ew saved no placeEye");
                check(onStone, "the node placed with the block there did not warp onto it as before (at " + relPos(ctx) + ")");
                check(executorInt(ctx, "lineWaitTicksTotal") == waitBefore, "a block that was there at placement was waited on");
                stopRoute(ctx);

                // ---- control: a node saved before placeEye existed never takes the 659 placement wait ----
                // The aim check keeps it from warping into the stone (aimHolds, "no look from ... lands on"), and its way is
                // planned again round it: he lands on its block with the stone still there and no 659 wait counted.
                resetRoutes(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
                writeRoute(ctx, List.of(ew(8, 10, 16, 10, true)));
                tpRel(ctx, 8.5, 6.5, yaw, pitch);
                ctx.waitTicks(5);
                waitBefore = executorInt(ctx, "lineWaitTicksTotal");
                int holdsBefore = executorInt(ctx, "aimHolds");
                long m3 = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 8.5, 10.5, yaw, pitch);
                Vec3 legacyLanded = waitLanded(ctx, 16, 10, 40);
                s = stopSampling(ctx);
                int legacyHolds = executorInt(ctx, "aimHolds") - holdsBefore;
                println("659 legacy node, stone in its line: landed " + legacyLanded + ", " + countOut(s, "use_item")
                        + " use_item, aim holds " + legacyHolds + ", 659 waited "
                        + (executorInt(ctx, "lineWaitTicksTotal") - waitBefore));
                check(!logHas(m3, "was not there when the node was placed"), "a node without placeEye took the 659 wait");
                check(legacyHolds >= 1 && legacyLanded != null, "a node without placeEye, stone in its line: " + legacyHolds
                        + " aim hold(s), not flown round it onto (16,10) (at " + relPos(ctx) + ")");
                check(executorInt(ctx, "lineWaitTicksTotal") == waitBefore, "a node without placeEye waited (659 wait)");
            } finally {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
                stopRoute(ctx);
                setServerBlock(ctx, 12, F, 10, Blocks.AIR.defaultBlockState());
                ctx.waitTicks(3);
            }
        }

        /** GLFW keypad 8: bound to Add Jump Node for 872 only (no character, nothing else uses it). */
        private static final int JUMP_KEY = 328;

        private static net.minecraft.client.gui.components.EditBox chatInput(net.minecraft.client.gui.screens.ChatScreen cs) {
            try {
                java.lang.reflect.Field f = net.minecraft.client.gui.screens.ChatScreen.class.getDeclaredField("input");
                f.setAccessible(true);
                return (net.minecraft.client.gui.components.EditBox) f.get(cs);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        }

        private static int chatPackets(List<Sample> s) {
            int n = 0;
            for (Sample x : s) {
                n += (int) x.out().stream().filter(o -> o.contains("chat")).count();
            }
            return n;
        }

        /**
         * 872 (killer560, 2026-10-12: "Type the command out with the player ready to type in the number of jumps"). The
         * Add Jump Node key, pressed for real (bound to keypad 8, read by the mod's raw poll), opens chat holding exactly
         * "/ar add jump " with the cursor at the end, and for 20 ticks nothing is sent (no chat or command packet, no node).
         * Typing 2 and pressing Enter then sends it and adds a jump node of 2.
         */
        static void jumpKey(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            tpRel(ctx, 10.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKeybind",
                    new Class<?>[]{String.class, int.class}, new Object[]{"add_jump", JUMP_KEY}));
            try {
                startSampling(ctx);
                ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(JUMP_KEY), 3);
                boolean opened = waitFor(ctx, 20, () -> ctx.computeOnClient(mc ->
                        McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.ChatScreen));
                check(opened, "the Add Jump Node key did not open chat (screen "
                        + ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc))) + ")");
                String text = ctx.computeOnClient(mc -> chatInput((net.minecraft.client.gui.screens.ChatScreen) McCompat.screen(mc)).getValue());
                int cursor = ctx.computeOnClient(mc -> chatInput((net.minecraft.client.gui.screens.ChatScreen) McCompat.screen(mc)).getCursorPosition());
                ctx.waitTicks(20);
                List<Sample> s = stopSampling(ctx);
                boolean stillOpen = ctx.computeOnClient(mc ->
                        McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.ChatScreen);
                println("872 key: chat '" + text + "' cursor " + cursor + "/" + text.length() + ", still open " + stillOpen
                        + ", chat packets " + chatPackets(s) + ", nodes " + fileNodes(ctx).size());
                check("/ar add jump ".equals(text), "chat holds '" + text + "', expected '/ar add jump '");
                check(cursor == text.length(), "the cursor is at " + cursor + ", not the end (" + text.length() + ")");
                check(stillOpen, "the chat closed by itself");
                check(chatPackets(s) == 0, "something was sent before Enter: " + chatPackets(s) + " chat packet(s)");
                check(fileNodes(ctx).isEmpty(), "a node was added before Enter");

                // He types the number and presses Enter: now it goes.
                ctx.getInput().typeChars("2");
                ctx.waitTicks(2);
                ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(257)); // GLFW_KEY_ENTER
                boolean added = waitFor(ctx, 40, () -> !fileNodes(ctx).isEmpty());
                JsonArray nodes = fileNodes(ctx);
                println("872 after '2' + Enter: nodes " + nodes);
                check(added && nodes.size() == 1 && "JUMP".equals(nodes.get(0).getAsJsonObject().get("type").getAsString())
                        && nodes.get(0).getAsJsonObject().get("jumps").getAsInt() == 2, "Enter did not add a jump 2 node: " + nodes);
            } finally {
                ctx.runOnClient(mc -> {
                    ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKeybind",
                            new Class<?>[]{String.class, int.class}, new Object[]{"add_jump", -1});
                    if (McCompat.screen(mc) != null) {
                        McCompat.setScreen(mc, null);
                    }
                });
                stopRoute(ctx);
                ctx.waitTicks(40);
                resetRoutes(ctx);
            }
        }

        /** Server-side (integrated server) on-ground flag of the player, read from the render thread (a plain field). */
        private static boolean serverOnGround(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                var sp = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                return sp != null && sp.onGround();
            });
        }

        /** Server-side take-offs (on ground -> off) over {@code ticks} ticks, polled each tick; a jump is ~12 ticks up. */
        private static int serverTakeoffs(ClientGameTestContext ctx, int ticks, Runnable first) {
            boolean last = serverOnGround(ctx);
            if (first != null) {
                first.run();
            }
            int n = 0;
            for (int t = 0; t < ticks; t++) {
                boolean g = serverOnGround(ctx);
                if (last && !g) {
                    n++;
                }
                last = g;
                ctx.waitTicks(1);
            }
            return n;
        }

        /**
         * 870 (killer560, 2026-10-12: "you have to type in jump _. That number is how many times it will jump ... If you do
         * /ar add jump just like that then it should send a red message"). Bare, 0 and x add no node and give the red
         * line. /ar add jump 3 saves jumps 3 and, fired on add, takes off 3 times on the SERVER, then the route completes.
         * A written route of jump 2 (start) with a walk stacked on its tile: 2 take-offs, then the walk acts (the route
         * carries on). A node written without a count loads as 1.
         */
        static void jumpCount(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            tpRel(ctx, 10.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            for (String bad : new String[]{"/ar add jump", "/ar add jump 0", "/ar add jump x", "/ar add jump 21"}) {
                long m = LogTap.mark();
                cmd(ctx, bad);
                ctx.waitTicks(5);
                boolean red = logHasAll(m, "[CHAT]", "Please add a number of jumps: /ar add jump <number>");
                println("870 '" + bad + "': nodes " + fileNodes(ctx).size() + ", red line " + red);
                check(fileNodes(ctx).isEmpty(), "'" + bad + "' added a node");
                check(red, "'" + bad + "' did not say 'Please add a number of jumps'");
            }

            int pressesBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "jumpPresses"));
            long m = LogTap.mark();
            int offs = serverTakeoffs(ctx, 80, () -> cmd(ctx, "/ar add jump 3 await:1"));
            JsonArray nodes = fileNodes(ctx);
            int presses = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "jumpPresses")) - pressesBefore;
            boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            println("870 jump 3 await:1: nodes " + nodes + ", presses " + presses + ", server take-offs " + offs
                    + ", running after " + running);
            check(nodes.size() == 1 && "JUMP".equals(nodes.get(0).getAsJsonObject().get("type").getAsString())
                    && nodes.get(0).getAsJsonObject().get("jumps").getAsInt() == 3
                    && nodes.get(0).getAsJsonObject().has("awaitEnabled"), "/ar add jump 3 await:1 saved " + nodes);
            stopRoute(ctx);

            // Without the await, so it fires on add: exactly 3 presses, 3 server take-offs, then complete.
            resetRoutes(ctx);
            tpRel(ctx, 10.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            pressesBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "jumpPresses"));
            m = LogTap.mark();
            offs = serverTakeoffs(ctx, 80, () -> cmd(ctx, "/ar add jump 3"));
            nodes = fileNodes(ctx);
            presses = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "jumpPresses")) - pressesBefore;
            println("870 jump 3: nodes " + nodes + ", presses " + presses + ", server take-offs " + offs + ", complete "
                    + logHas(m, "complete"));
            check(nodes.size() == 1 && nodes.get(0).getAsJsonObject().get("jumps").getAsInt() == 3, "jump 3 saved " + nodes);
            check(presses == 3, "jump 3 pressed " + presses + " time(s)");
            check(offs == 3, "jump 3 took off " + offs + " time(s) on the server");
            check(logHas(m, "JUMP: jump 3 of 3") && logHas(m, "complete"), "jump 3 did not finish its third jump and complete");

            // The route carries on: jump 2 (start) with a walk stacked on its tile.
            resetRoutes(ctx);
            JsonObject j = node("JUMP", 10, 20, 0f, 0f);
            j.addProperty("jumps", 2);
            j.addProperty("start", true);
            // Off the tile first: a route written under his feet arms at once.
            tpRel(ctx, 10.5, 16.5, 0f, 0f);
            ctx.waitTicks(10);
            writeRoute(ctx, List.of(j, node("WALK", 10, 20, 0f, 0f)));
            ctx.waitTicks(5);
            m = LogTap.mark();
            offs = serverTakeoffs(ctx, 60, () -> tpRel(ctx, 10.5, 20.5, 0f, 0f));
            int iJump2 = logIndex(m, "JUMP: jump 2 of 2");
            int iWalk = logIndex(m, "WALK acted");
            println("870 jump 2 + walk: server take-offs " + offs + ", jump 2 at " + iJump2 + ", walk at " + iWalk);
            check(offs >= 2, "the written jump 2 took off " + offs + " time(s)");
            check(iJump2 >= 0 && iWalk > iJump2, "the walk did not act after the second jump (the route did not carry on)");
            stopRoute(ctx);

            // An old node with no count loads as 1.
            resetRoutes(ctx);
            writeRoute(ctx, List.of(node("JUMP", 10, 20, 0f, 0f)));
            int loaded = ctx.computeOnClient(mc -> {
                try {
                    Object n = ((List<?>) ModUnderTest.staticCall(FEATURE, "currentRouteNodes")).get(0);
                    return n.getClass().getField("jumpCount").getInt(n);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            println("870 old node: jumpCount " + loaded);
            check(loaded == 1, "a jump node without a count loaded as " + loaded);
            resetRoutes(ctx);
        }

        /**
         * 662, item 3: "Add a jump node to auto routes where it just jumps once." /ar add jump is offered and makes a JUMP
         * node, which fires on add: exactly one jump in the input packets (one rising edge), he leaves the ground once and
         * rises over half a block.
         */
        static void jump(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            List<String> words = ctx.computeOnClient(mc -> suggest(mc, "ar add "));
            check(words.contains("jump"), "'ar add ' does not offer jump: " + words);
            tpRel(ctx, 10.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            int pressesBefore = executorInt(ctx, "jumpPresses");
            // Every client tick's END: the input packet's jump and the ground flag, so a press that rises and falls
            // inside cmd()'s own waits is still seen.
            ctx.runOnClient(mc -> {
                if (!jumpHooked) {
                    jumpHooked = true;
                    ClientTickEvents.END_CLIENT_TICK.register(c -> {
                        if (jumpSampling && c.player != null) {
                            synchronized (JUMP_SAMPLES) {
                                JUMP_SAMPLES.add(new double[]{c.player.getLastSentInput().jump() ? 1 : 0,
                                        c.player.onGround() ? 1 : 0, c.player.getY()});
                            }
                        }
                    });
                }
                synchronized (JUMP_SAMPLES) {
                    JUMP_SAMPLES.clear();
                }
                jumpSampling = true;
            });
            ctx.waitTicks(2);
            cmd(ctx, "/ar add jump 1"); // the count is required since mod ar-jump-n
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> jumpSampling = false);
            int rises = 0;
            int takeoffs = 0;
            double y0 = Double.NaN;
            double maxY = Double.NEGATIVE_INFINITY;
            synchronized (JUMP_SAMPLES) {
                for (int i = 1; i < JUMP_SAMPLES.size(); i++) {
                    double[] p = JUMP_SAMPLES.get(i - 1);
                    double[] c = JUMP_SAMPLES.get(i);
                    if (c[0] == 1 && p[0] == 0) {
                        rises++;
                    }
                    if (p[1] == 1 && c[1] == 0) {
                        takeoffs++;
                    }
                    maxY = Math.max(maxY, c[2]);
                }
                y0 = JUMP_SAMPLES.isEmpty() ? Double.NaN : JUMP_SAMPLES.get(0)[2];
            }
            check(JUMP_SAMPLES.size() >= 40, "only " + JUMP_SAMPLES.size() + " tick(s) sampled");
            double rose = maxY - y0;
            JsonArray nodes = fileNodes(ctx);
            int presses = executorInt(ctx, "jumpPresses") - pressesBefore;
            println(String.format(Locale.US, "662 jump: %d jump input(s), %d take-off(s), rose %.2f, presses %d, nodes %s",
                    rises, takeoffs, rose, presses, nodes));
            check(nodes.size() == 1 && "JUMP".equals(nodes.get(0).getAsJsonObject().get("type").getAsString()),
                    "/ar add jump did not make one JUMP node: " + nodes);
            check(presses == 1, "the jump node pressed " + presses + " time(s)");
            check(rises == 1, rises + " jump input(s) went to the server, expected exactly 1");
            check(takeoffs == 1, "he left the ground " + takeoffs + " time(s), expected once");
            check(rose > 0.5, String.format(Locale.US, "he rose only %.2f", rose));
        }
    }

    // ============================================================================================ ar-jump-cooldown (2026-10-14)

    /**
     * 96-ar-1014-jumpcd (killer560, 2026-10-14: "if i make a jump node with 1, then make it so it jumps once then times out
     * for 3s before it will trigger that node again. Right now it stops jumping but then falls right back onto the node").
     * The jump lifts him out of the 0.1-high ring, which clears the latch, so the landing armed the node again.
     */
    static final class ArJumpCooldownCases {
        private ArJumpCooldownCases() {
        }

        /** Per client tick: real ms, server on-ground, client on-ground, relative tile x, z, jump presses so far. */
        private static final List<double[]> CD_SAMPLES = new ArrayList<>();
        private static volatile boolean cdSampling;
        private static boolean cdHooked;

        private static void startCd(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                if (!cdHooked) {
                    cdHooked = true;
                    ClientTickEvents.END_CLIENT_TICK.register(c -> {
                        if (!cdSampling || c.player == null || c.getSingleplayerServer() == null) {
                            return;
                        }
                        var sp = c.getSingleplayerServer().getPlayerList().getPlayer(c.player.getUUID());
                        Object frame = ModUnderTest.staticCall(FRAME, "current");
                        Vec3 rel = frame == null ? c.player.position() : (Vec3) ModUnderTest.staticCall(COORDS,
                                "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                                new Object[]{frame, c.player.position()});
                        synchronized (CD_SAMPLES) {
                            CD_SAMPLES.add(new double[]{System.currentTimeMillis(), sp != null && sp.onGround() ? 1 : 0,
                                    c.player.onGround() ? 1 : 0, Math.floor(rel.x), Math.floor(rel.z),
                                    ((Number) ModUnderTest.staticCall(EXECUTOR, "jumpPresses")).doubleValue()});
                        }
                    });
                }
                synchronized (CD_SAMPLES) {
                    CD_SAMPLES.clear();
                }
                cdSampling = true;
            });
        }

        /** Stops sampling; the real-ms times of every take-off (on ground -> off) in column {@code col} once the jump node
         *  has pressed (the teleport onto the node can drop the ground flag on its own: jump 3's first run counted one). */
        private static List<Long> stopCd(ClientGameTestContext ctx, int col, int[] offTile, int tileX, int tileZ) {
            ctx.runOnClient(mc -> cdSampling = false);
            List<Long> out = new ArrayList<>();
            synchronized (CD_SAMPLES) {
                for (int i = 1; i < CD_SAMPLES.size(); i++) {
                    double[] p = CD_SAMPLES.get(i - 1);
                    double[] c = CD_SAMPLES.get(i);
                    if (p[col] == 1 && c[col] == 0 && c[5] > CD_SAMPLES.get(0)[5]) {
                        out.add((long) c[0]);
                    }
                    if (offTile != null && (c[3] != tileX || c[4] != tileZ)) {
                        offTile[0]++;
                    }
                }
            }
            return out;
        }

        static void jumpCooldown(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                // A legit jar registers Auto Routes but never fires a node (first legit run: 0 presses, 0 take-offs).
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            long cd = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(EXECUTOR, "jumpCooldownMs")).longValue());
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            // A count-1 and a count-3 node, each standing still on it the whole time: its jumps, then no take-off for the
            // cooldown, then (the jump took him out of the ring, which the latch rules count as stepping off) it fires
            // again - the control that the cooldown, not a latch, held it.
            for (int count : new int[]{1, 3}) {
                resetRoutes(ctx);
                tpRel(ctx, 10.5, 16.5, 0f, 0f); // off the tile first: a route written under his feet arms at once
                ctx.waitTicks(10);
                JsonObject j = node("JUMP", 10, 20, 0f, 0f);
                j.addProperty("jumps", count);
                j.addProperty("start", true);
                writeRoute(ctx, List.of(j));
                ctx.waitTicks(5);
                int pressesBefore = ArNodesCases.executorInt(ctx, "jumpPresses");
                long m = LogTap.mark();
                startCd(ctx);
                tpRel(ctx, 10.5, 20.5, 0f, 0f);
                long t0 = System.currentTimeMillis();
                // Long enough for the jumps, the cooldown and the re-fire's first take-off.
                for (int t = 0; t < 600 && System.currentTimeMillis() - t0 < count * 1000L + cd + 2500; t++) {
                    ctx.waitTicks(1);
                }
                int[] off = {0};
                // Judged on the CLIENT's take-offs: the server's on-ground flag also drops once for the teleport onto
                // the node (first run: 4 server take-offs for 3 presses, the first 545 ms before the second).
                List<Long> client = stopCd(ctx, 2, off, 10, 20);
                List<Long> server = stopCd(ctx, 1, null, 0, 0);
                int presses = ArNodesCases.executorInt(ctx, "jumpPresses") - pressesBefore;
                stopRoute(ctx);
                boolean cdLine = logHas(m, "jump cooldown");
                StringBuilder gaps = new StringBuilder();
                for (int i = 1; i < client.size(); i++) {
                    gaps.append(i > 1 ? ", " : "").append(client.get(i) - client.get(i - 1));
                }
                println(String.format(Locale.US, "1014 jump %d: client take-offs %d (gaps ms %s), server take-offs %d, "
                        + "presses %d, ticks off the tile %d, cooldown line %s", count, client.size(), gaps,
                        server.size(), presses, off[0], cdLine));
                check(off[0] == 0, "jump " + count + ": he left the tile horizontally for " + off[0] + " tick(s)");
                check(client.size() >= count + 1, "jump " + count + ": " + client.size() + " take-off(s), expected "
                        + count + " then one more after the cooldown");
                check(server.size() >= client.size(), "jump " + count + ": the server saw " + server.size()
                        + " take-off(s) for the client's " + client.size());
                check(presses - client.size() >= 0 && presses - client.size() <= 1, "jump " + count + ": " + presses + " press(es) for " + client.size()
                        + " take-off(s)");
                for (int i = 1; i < count; i++) {
                    check(client.get(i) - client.get(i - 1) < 1500, "jump " + count + ": jump " + (i + 1) + " came "
                            + (client.get(i) - client.get(i - 1)) + " ms after the one before (not in a row)");
                }
                long gap = client.get(count) - client.get(count - 1);
                // The cooldown starts the tick after the last press (that jump's take-off), so the next take-off is at
                // least the cooldown later, and soon after it ends.
                check(gap >= cd - 50, "jump " + count + ": the node jumped again " + gap + " ms after its last jump, inside "
                        + "the " + cd + " ms cooldown");
                check(gap <= cd + 1500, "jump " + count + ": nothing fired for " + gap + " ms after the cooldown");
                check(cdLine, "jump " + count + ": no 'jump cooldown' arming line in the log");
            }

            // A route that carries on after the jump goes at once: jump 1 (start) at (10,20), an etherwarp at (10,21) to
            // (10,25). Rings 1.0 wide, and he stands at z 20.95, in both.
            resetRoutes(ctx);
            tpRel(ctx, 10.5, 16.5, 0f, 0f);
            ctx.waitTicks(10);
            JsonObject j = node("JUMP", 10, 20, 0f, 0f);
            j.addProperty("jumps", 1);
            j.addProperty("start", true);
            j.addProperty("radius", 1.0);
            JsonObject e = ew(10, 21, 10, 25, false);
            e.addProperty("radius", 1.0);
            writeRoute(ctx, List.of(j, e));
            ctx.waitTicks(5);
            long m = LogTap.mark();
            startCd(ctx);
            tpRel(ctx, 10.5, 20.95, 0f, 0f);
            Vec3 landed = waitLanded(ctx, 10, 25, 100);
            long landedAt = System.currentTimeMillis();
            List<Long> offs = stopCd(ctx, 2, null, 0, 0);
            stopRoute(ctx);
            int iJump = logIndex(m, "JUMP acted");
            int iWarp = logIndex(m, "ETHERWARP acted");
            long takeoffToLanding = offs.isEmpty() ? -1 : landedAt - offs.get(0);
            println("1014 jump -> etherwarp: landed " + landed + ", take-offs " + offs.size() + ", take-off to landing "
                    + takeoffToLanding + " ms, jump at " + iJump + ", warp at " + iWarp);
            check(iJump >= 0 && iWarp > iJump, "the etherwarp did not act after the jump");
            check(landed != null, "the route did not carry on to the etherwarp's landing at (10,25); he is at " + relPos(ctx));
            check(!offs.isEmpty() && takeoffToLanding < cd - 500, "the etherwarp waited " + takeoffToLanding
                    + " ms after the jump (held by the cooldown?)");
            resetRoutes(ctx);
        }
    }

    // ============================================================================================ path-wait (2026-10-11)

    /**
     * 96-ar-639-legit-warp-exact: 644/651's warp - an etherwarp start node at (14,12) aimed at the top center of the
     * floor block at (14,5), 0.7 degrees of margin - fired 20 times in LEGIT mode, each from a fresh look turned away and
     * down (50-86 degrees, as after Kill Mimic's Wither Impact), so every run is a real turn up to the warp's pitch. Every one must land on (14,5), as the same node does in obvious
     * mode (run once first as the control). The jar before path-wait clicked once the camera was within 1 degree and
     * landed about one run in three a block short, on (14,6).
     */
    private void caseLegitWarpExact(ClientGameTestContext ctx) {
        if (!legitSelectable()) {
            caseSkip = LEGIT_ONLY_TESTING;
            return;
        }
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        List<String> failures = new ArrayList<>();
        int exact = 0;
        int runs = 0;
        try {
            for (int run = 0; run <= 20; run++) {
                boolean legit = run > 0;
                stopRoute(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", legit));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                writeRoute(ctx, List.of(ew(14, 12, 14, 5, true)));
                // Arrive looking well away and DOWN (a different way each run), as 644/651 do after Kill Mimic's
                // straight-down Wither Impact: the turn comes up to the warp's pitch from below it, so a click before it
                // has settled aims short.
                float away = relYawTo(14, 12, 14, 5) + 40f + 13f * run;
                if (!arm(ctx, 14, 12, away, 50f + (run % 5) * 9f)) {
                    failures.add("run " + run + ": #1 did not arm");
                    continue;
                }
                Vec3 p = null;
                boolean landed = false;
                for (int t = 0; t < 200 && !landed; t++) {
                    ctx.waitTicks(1);
                    p = relPos(ctx);
                    landed = Math.abs(p.z - 12.5) > 2 && Math.abs(p.y - F) < 0.2 && ctx.computeOnClient(mc ->
                            mc.player.onGround());
                }
                ctx.waitTicks(5);
                p = relPos(ctx);
                boolean onTarget = Math.floor(p.x) == 14 && Math.floor(p.z) == 5 && Math.abs(p.y - F) < 0.2;
                println(String.format(Locale.US, "639 run %d (%s): landed at (%.2f, %.2f, %.2f) - %s", run,
                        legit ? "legit" : "obvious control", p.x, p.y, p.z, onTarget ? "on (14,5)" : "NOT on (14,5)"));
                if (!onTarget) {
                    failures.add(String.format(Locale.US, "run %d (%s) landed at (%.2f, %.2f), not on (14,5)", run,
                            legit ? "legit" : "obvious", p.x, p.z));
                }
                if (legit) {
                    runs++;
                    exact += onTarget ? 1 : 0;
                }
            }
        } finally {
            stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", false));
        }
        println("639: " + exact + " of " + runs + " legit warps landed exactly on (14,5)");
        check(failures.isEmpty() && runs == 20, String.join("; ", failures));
    }

    // ============================================================================================ ar-obvious-only (2026-10-11)

    /** Set by a case that cannot run on this jar; the session loop records it as a SKIP row instead of a PASS. */
    private static String caseSkip;

    static final String LEGIT_ONLY_TESTING = "Auto Routes legit mode is parked until after 2.0 (mod armode-off-1118): no build can select it";

    /**
     * Whether this jar lets Auto Routes run in legit mode: since mod ar-obvious-only only a {@code -PtestingBuild} jar
     * does ({@code AutoRoutesConfig.legitModeSelectable()}). A jar from before that method always did.
     */
    static boolean legitSelectable() {
        try {
            return (Boolean) Class.forName(AR_CONFIG).getMethod("legitModeSelectable").invoke(null);
        } catch (NoSuchMethodException | ClassNotFoundException e) {
            // An older jar (legit always selectable), or no killer560smod at all (its cases are SKIP rows anyway).
            return true;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not ask " + AR_CONFIG + ".legitModeSelectable", e);
        }
    }

    /**
     * 96-ar-786-obvious-only (killer560, 2026-10-11: "remove the mode as an option and only have obvious"). The config
     * FILE is written with {@code legitMode: true} and reloaded from disk. On a normal jar: {@code isLegitMode()} reads
     * false, the Auto Routes tab builds no "Mode:" row (Start From Start Node Only still there, so the tab did build), and
     * an etherwarp start node, armed while looking 40 degrees away and down, logs "obvious mode", lands on (14,5), and
     * leaves the camera where it was. On a {@code -PtestingBuild} jar the same file reads legit, the Mode row is there,
     * the warp logs "legit mode", lands, and the camera turned to it.
     */
    private void caseObviousOnly(ClientGameTestContext ctx) {
        boolean testing = false; // armode-off-1118: legit is never active in any jar, testing included
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        stopRoute(ctx);
        Path file = ModUnderTest.modConfig("killer560smod-autoroutes-settings.json");
        try {
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setLegitMode", true);
                ModUnderTest.call(ar, "save", new Class<?>[0], new Object[0]);
            });
            try {
                String saved = Files.readString(file, StandardCharsets.UTF_8);
                check(saved.replaceAll("\\s", "").contains("\"legitMode\":false"),
                        "setLegitMode(true) then save did not write legitMode false: " + saved);
                // An old file saying legit ON, as one saved before armode-off-1118.
                Files.writeString(file, saved.replaceAll("\"legitMode\"\\s*:\\s*false", "\"legitMode\": true"),
                        StandardCharsets.UTF_8);
                check(Files.readString(file, StandardCharsets.UTF_8).replaceAll("\\s", "").contains("\"legitMode\":true"),
                        "could not plant legitMode true in " + file);
            } catch (java.io.IOException e) {
                throw new AssertionError("could not read or write " + file, e);
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AR_CONFIG, "load", new Class<?>[0], new Object[0]));
            boolean startLocked = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(AR_CONFIG),
                    "isStartFromStartNodeOnly") != ModUnderTest.getBoolean(ModUnderTest.config(AR_CONFIG),
                    "isStartFromStartNodeOnlyRaw"));
            check(!startLocked, "Start From Start Node Only is still forced by a saved legit mode");
            boolean legitNow = ctx.computeOnClient(mc ->
                    ModUnderTest.getBoolean(ModUnderTest.config(AR_CONFIG), "isLegitMode"));
            List<String> labels = ctx.computeOnClient(mc -> {
                try {
                    Object tab = Class.forName("com.killer560.hub.gui.tab.AutoRoutesTab").getConstructor().newInstance();
                    java.lang.reflect.Method build = tab.getClass().getMethod("buildWidgets", int.class, int.class,
                            int.class, Runnable.class);
                    List<String> out = new ArrayList<>();
                    for (Object w : (List<?>) build.invoke(tab, 0, 0, 300, (Runnable) () -> {
                    })) {
                        out.add(strip(((AbstractWidget) w).getMessage().getString()));
                    }
                    return out;
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            boolean modeRow = labels.stream().anyMatch(l -> l.startsWith("Mode:"));
            boolean startOnlyRow = labels.stream().anyMatch(l -> l.startsWith("Start From Start Node Only"));
            println("786: " + (testing ? "testing" : "normal") + " jar, config file legitMode true, isLegitMode() "
                    + legitNow + ", Mode row " + modeRow + ", tab rows " + labels);
            check(startOnlyRow, "the Auto Routes tab built no Start From Start Node Only row: " + labels);
            check(legitNow == testing, (testing ? "a testing" : "a normal") + " jar reads isLegitMode() " + legitNow
                    + " from a config file saying legitMode true");
            check(modeRow == testing, (testing ? "a testing jar has no" : "a normal jar still shows the")
                    + " Auto Routes Mode row: " + labels);

            // The route itself: arm the warp looking well away and down, as 639 does.
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            writeRoute(ctx, List.of(ew(14, 12, 14, 5, true)));
            float away = relYawTo(14, 12, 14, 5) + 40f;
            long m = LogTap.mark();
            check(arm(ctx, 14, 12, away, 50f), "the etherwarp start node at (14,12) did not arm");
            float view0 = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
            Vec3 p = null;
            boolean landed = false;
            for (int i = 0; i < 200 && !landed; i++) {
                ctx.waitTicks(1);
                p = relPos(ctx);
                landed = Math.abs(p.z - 12.5) > 2 && Math.abs(p.y - F) < 0.2 && ctx.computeOnClient(mc ->
                        mc.player.onGround());
            }
            ctx.waitTicks(5);
            p = relPos(ctx);
            float view1 = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
            float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(view1 - view0));
            float warpRel = relYawTo(14, 12, 14, 5);
            float warpYaw = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(),
                        float.class}, new Object[]{frame, warpRel});
            });
            float offWarp = Math.abs(net.minecraft.util.Mth.wrapDegrees(view1 - warpYaw));
            String begins = null;
            for (String l : LogTap.since(m)) {
                if (l.contains("ETHERWARP begins")) {
                    begins = l;
                    break;
                }
            }
            boolean onTarget = Math.floor(p.x) == 14 && Math.floor(p.z) == 5 && Math.abs(p.y - F) < 0.2;
            println(String.format(Locale.US, "786: landed at (%.2f, %.2f, %.2f) %s, camera moved %.1f degrees after arming and ends %.1f off the warp's yaw, log: %s",
                    p.x, p.y, p.z, onTarget ? "on (14,5)" : "NOT on (14,5)", turned, offWarp, begins));
            String want = testing ? "legit mode" : "obvious mode";
            check(begins != null && begins.contains(want), "the etherwarp did not run in " + want + ": " + begins);
            check(onTarget, String.format(Locale.US, "the warp landed at (%.2f, %.2f), not on (14,5)", p.x, p.z));
            if (testing) {
                check(offWarp < 5f, "legit mode on a testing jar did not turn the camera to the warp (" + offWarp
                        + " degrees off)");
            } else {
                check(turned < 1f && offWarp > 30f, "obvious mode turned the camera: moved " + turned
                        + " degrees, ends " + offWarp + " off the warp's yaw");
            }
        } finally {
            stopRoute(ctx);
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setLegitMode", false);
                ModUnderTest.call(ar, "save", new Class<?>[0], new Object[0]);
            });
        }
    }

    // ============================================================================================ sim-world (2026-10-11)

    /**
     * 96-ar-644-mimic-warp (killer560, 2026-10-09: "if a chest is a mimic then the auto routes kill the mimic then teleport
     * in the direction of the mimic"). Node #1 is an etherwarp start node with await secret 1, aimed AWAY from the mimic's
     * trapped chest (#1 at (14,12), its warp to (14,5), the chest at (14,14)). He turns to the chest and clicks it, Kill
     * Mimic kills the mimic, the kill meets the await and #1 warps. Every tick his relative position is read: he must end
     * on (14,5) and never go more than half a block toward the chest (+z) on the way. Once per Kill Mimic item and mode
     * (Spirit Sceptre / Hyperion, obvious / legit); every use packet is printed with the sneak the server had for it and
     * every server-side move with its tick, so a failure names the packet that moved him.
     */
    // "aura": Secret Aura clicks the chest (his setup) instead of his hand.
    private static final String[][] MIMIC_MODES = {{"SPIRIT_SCEPTRE", "obvious"}, {"HYPERION", "obvious"},
            {"SPIRIT_SCEPTRE", "legit"}, {"HYPERION", "legit"}, {"SPIRIT_SCEPTRE", "obvious", "aura"},
            {"HYPERION", "obvious", "aura"}, {"SPIRIT_SCEPTRE", "legit", "aura"}, {"HYPERION", "legit", "aura"},
            {"HYPERION", "obvious", "aura"}, {"HYPERION", "obvious", "aura"}};

    /**
     * 96-ar-651-mimic-legit-pitch: legit mode with Secret Aura clicking the chest, both Kill Mimic items. On main 2c1065dc
     * the AIM timeout fired the Hyperion at 46.7-62.3 (the aura's turn and hand-back fought the camera approach); since
     * hype-down every use the server takes must be at pitch exactly 90.0 (644 checks the same on every variant), and the
     * mimic must still die.
     */
    private static final String[][] LEGIT_AURA_HYPE = {{"HYPERION", "legit", "aura"}, {"HYPERION", "legit", "aura"},
            {"SPIRIT_SCEPTRE", "legit", "aura"}, {"SPIRIT_SCEPTRE", "legit", "aura"}, {"HYPERION", "legit"},
            {"SPIRIT_SCEPTRE", "legit"}, {"HYPERION", "obvious"}, {"SPIRIT_SCEPTRE", "obvious"}};

    /** The exact pitch (Float.toString) of every Hyperion / Spirit Sceptre use the sim's server logged since {@code mark}
     *  - its own log lines only, not this class's reprints of them. */
    /** Every sceptre / Wither Impact use the sim's server took, as {pitch, yaw} (yaw NaN on a jar whose log has none). */
    private static List<float[]> serverUseAims(long mark) {
        List<float[]> out = new ArrayList<>();
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile(
                "\\[Sim\\] (?:Wither Impact|Spirit Sceptre) at [^(]*\\(pitch ([^)]+)\\)(?: yaw (\\S+))?");
        for (String l : LogTap.since(mark)) {
            if (l.contains("[STDOUT]")) {
                continue;
            }
            java.util.regex.Matcher pm = pat.matcher(l);
            if (pm.find()) {
                out.add(new float[]{Float.parseFloat(pm.group(1)),
                        pm.group(2) == null ? Float.NaN : Float.parseFloat(pm.group(2))});
            }
        }
        return out;
    }

    private static List<String> serverUsePitches(long mark) {
        List<String> out = new ArrayList<>();
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile(
                "\\[Sim\\] (?:Wither Impact|Spirit Sceptre) at [^(]*\\(pitch ([^)]+)\\)");
        for (String l : LogTap.since(mark)) {
            if (l.contains("[STDOUT]")) {
                continue;
            }
            java.util.regex.Matcher pm = pat.matcher(l);
            if (pm.find()) {
                out.add(pm.group(1));
            }
        }
        return out;
    }

    private void caseMimicWarp(ClientGameTestContext ctx, String[][] modes) {
        if (modes == LEGIT_AURA_HYPE && !legitSelectable()) {
            caseSkip = LEGIT_ONLY_TESTING;
            return;
        }
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        List<String> failures = new ArrayList<>();
        try {
            for (String[] mode : modes) {
                boolean aura = mode.length > 2;
                String label = mode[0] + "/" + mode[1] + (aura ? "/aura" : "");
                boolean legit = "legit".equals(mode[1]);
                if (legit && !legitSelectable()) {
                    println("mimic warp " + label + ": not run - " + LEGIT_ONLY_TESTING);
                    continue;
                }
                stopRoute(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", legit));
                setArEnum(ctx, "setKillMimic", "KillMimic", mode[0]);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                JsonObject n1 = ew(14, 12, 14, 5, true);
                n1.addProperty("awaitEnabled", true);
                n1.addProperty("await", "SECRET");
                n1.addProperty("amount", 1);
                writeRoute(ctx, List.of(n1));
                makeMimic(ctx, 14, 14);
                if (!arm(ctx, 14, 12, relYawTo(14, 12, 14, 5), pitchTo(14, 12, 14, 5))) {
                    failures.add(label + ": #1 did not arm");
                    continue;
                }
                ctx.waitTicks(5);
                // He turns to the chest (the camera only - a node waiting on its await lets him) and clicks it.
                if (!aura) ctx.runOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw",
                            new Class<?>[]{frame.getClass(), float.class}, new Object[]{frame, 0f});
                    mc.player.setYRot(yaw);
                    mc.player.setXRot(35f);
                });
                ctx.waitTicks(3);
                Vec3 before = relPos(ctx);
                long m = LogTap.mark();
                startSampling(ctx);
                if (aura) {
                    ctx.runOnClient(mc -> {
                        try {
                            Class<?> a = Class.forName("com.killer560.hub.cheatutils.SecretAuraFeature");
                            for (String fn : new String[]{"firstSeenMs", "attempts", "done"}) {
                                java.lang.reflect.Field af = a.getDeclaredField(fn);
                                af.setAccessible(true);
                                Object o = af.get(null);
                                if (o instanceof java.util.Map<?, ?> mm) {
                                    mm.clear();
                                } else if (o instanceof java.util.Collection<?> cc) {
                                    cc.clear();
                                }
                            }
                        } catch (ReflectiveOperationException e) {
                            throw new RuntimeException(e);
                        }
                        Object cfg = ModUnderTest.config(CHEAT_CFG);
                        ModUnderTest.set(cfg, "setAuraChests", true);
                        ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
                    });
                } else {
                    rightClick(ctx, 14, F, 14, Direction.NORTH);
                }
                double maxZ = before.z;
                Vec3 last = before;
                List<String> moves = new ArrayList<>();
                boolean landed = false;
                for (int t = 0; t < 240 && !landed; t++) {
                    Vec3 p = relPos(ctx);
                    if (p.distanceTo(last) >= 0.3) {
                        moves.add(String.format(Locale.US, "+%d (%.2f, %.2f, %.2f) -> (%.2f, %.2f, %.2f)", t, last.x,
                                last.y, last.z, p.x, p.y, p.z));
                    }
                    last = p;
                    maxZ = Math.max(maxZ, p.z);
                    // Exactly (14,5) in legit mode too: since mod path-wait a legit warp settles the camera to within
                    // 0.01 degrees before it clicks (it used to go at 1 degree, and this route has 0.7 of margin, so
                    // about one legit warp in three landed a block short; 96-ar-639 repeats it 20 times).
                    landed = Math.floor(p.x) == 14 && Math.floor(p.z) == 5 && Math.abs(p.y - F) < 0.2;
                    ctx.waitTicks(1);
                }
                ctx.waitTicks(10);
                List<Sample> s = stopSampling(ctx);
                boolean killed = logHas(m, "Mimic of the trapped chest");
                println(String.format(Locale.US, "644 %s: mimic killed %s, landed on (14,5) %s, from (%.2f, %.2f), furthest "
                        + "+z %.2f (%.2f toward the chest), now %s", label, killed, landed, before.x, before.z, maxZ,
                        maxZ - before.z, relPos(ctx)));
                for (String mv : moves) {
                    println("644 " + label + " move: " + mv);
                }
                for (Sample x : s) {
                    List<String> shown = new ArrayList<>();
                    for (String o : x.out()) {
                        if (!o.startsWith("move_player") && !o.equals("client_tick_end") && !o.equals("player_input")) {
                            shown.add(o);
                        }
                    }
                    if (!shown.isEmpty()) {
                        println("644 " + label + " tick " + x.tick() + " sneak " + x.shift() + ": " + shown);
                    }
                }
                for (String l : LogTap.since(m)) {
                    if (l.contains("Kill Mimic") || l.contains("Node #1") || l.contains("Mimic of") || l.contains("Stopped")
                            || l.contains("await secret") || l.contains("[Sim]") || l.contains("Landed") || l.contains("Sim mimic")) {
                        println("644 " + label + " log: " + strip(l));
                    }
                }
                // Every Hyperion / Spirit Sceptre use the sim's server took, with the exact pitch it arrived at: Kill
                // Mimic fires straight down only, 90.0 exactly (killer560, 2026-10-11), with either item, in either mode.
                List<String> pitches = serverUsePitches(m);
                println("644 " + label + " server use pitches " + pitches);
                if (pitches.isEmpty()) {
                    failures.add(label + ": the server took no Hyperion / Spirit Sceptre use - nothing was measured");
                }
                for (String pt : pitches) {
                    if (!"90.0".equals(pt)) {
                        failures.add(label + ": a Kill Mimic use went out at pitch " + pt + ", not 90.0");
                    }
                }
                if (!killed) {
                    failures.add(label + ": the mimic was not killed");
                }
                if (maxZ - before.z > 0.5) {
                    failures.add(String.format(Locale.US, "%s: he moved %.2f toward the mimic", label, maxZ - before.z));
                }
                if (!landed) {
                    failures.add(label + ": #1 never warped him to (14,5) - he is at " + relPos(ctx));
                }
                ctx.runOnClient(mc -> {
                    McCompat.setScreen(mc, null);
                    ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                });
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            stopRoute(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", false));
            setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    // ============================================================================================ hype-down (2026-10-11)

    /**
     * 96-ar-653-crypt-straight-down (killer560, 2026-10-11: "those nodes shouldn't matter my facing angle they should
     * always be straight down for crypt"). A lone crypt node RECORDED at a shallow look (yaw 0, pitch 30) armed while he
     * faces yaw 120, nothing to kill, so it holds use for the Crypt Attack Time: every use the sim's server takes must be
     * at pitch exactly 90.0 - Hyperion and Spirit Sceptre, legit and obvious - and in legit mode his camera yaw must not
     * have been turned (the node used to turn him to its recorded yaw).
     */
    private void caseCryptStraightDown(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        giveSlot(ctx, 5, "BAT_WAND");
        int attack0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getCryptAttackTicks"));
        List<String> failures = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 40));
            String[][] variants = {{"HYPERION", "obvious"}, {"SPIRIT_SCEPTRE", "obvious"}, {"HYPERION", "legit"},
                    {"SPIRIT_SCEPTRE", "legit"}};
            int nx = 4;
            for (String[] v : variants) {
                // Each variant on its own node spot: a route latches on the node it last ran, and re-arming there
                // raced the test's own teleports (which set the server's rotation to the armed 30).
                nx += 4;
                int nodeX = nx;
                String label = v[0] + "/" + v[1];
                boolean legit = "legit".equals(v[1]);
                if (legit && !legitSelectable()) {
                    println("653 " + label + ": not run - " + LEGIT_ONLY_TESTING);
                    continue;
                }
                stopRoute(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", legit));
                setArEnum(ctx, "setCryptWeapon", "CryptWeapon", v[0]);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                writeRoute(ctx, List.of(cryptNode(nodeX, 12, 0f, 30f, true, 0)));
                waitFor(ctx, 40, () -> !running(ctx));
                long m = LogTap.mark();
                if (!arm(ctx, nodeX, 12, 120f, 30f)) {
                    failures.add(label + ": the crypt node did not start");
                    continue;
                }
                float yaw0 = ctx.computeOnClient(mc -> mc.player.getYRot());
                startSampling(ctx);
                List<String> bodyPitch = new ArrayList<>();
                boolean over = false;
                for (int t = 0; t < 160 && !over; t++) {
                    bodyPitch.add(ctx.computeOnClient(mc -> Float.toString(mc.player.getXRot())));
                    over = logHas(m, "up, moving on") || logHas(m, "gave up aiming down");
                    ctx.waitTicks(1);
                }
                List<Sample> smp = stopSampling(ctx);
                StringBuilder pk = new StringBuilder();
                for (Sample x : smp) {
                    List<String> shown = new ArrayList<>();
                    for (String o : x.out()) {
                        if (o.startsWith("use") || o.contains("carried") || o.startsWith("player_action")) {
                            shown.add(o);
                        }
                    }
                    if (!shown.isEmpty()) {
                        pk.append(" t").append(x.tick()).append(shown);
                    }
                }
                println("653 " + label + " packets:" + pk);
                println("653 " + label + " client pitch per tick: " + bodyPitch.subList(0, Math.min(40, bodyPitch.size())));
                float yaw1 = ctx.computeOnClient(mc -> mc.player.getYRot());
                List<String> pitches = serverUsePitches(m);
                println(String.format(Locale.US, "653 %s: node done %s, server use pitches %s, camera yaw %.3f -> %.3f",
                        label, over, pitches, yaw0, yaw1));
                if (pitches.isEmpty()) {
                    failures.add(label + ": the server took no use - nothing was measured");
                }
                for (String pt : pitches) {
                    if (!"90.0".equals(pt)) {
                        failures.add(label + ": a crypt-node use went out at pitch " + pt + ", not 90.0");
                    }
                }
                if (legit && Math.abs(yaw1 - yaw0) > 0.5f) {
                    failures.add(String.format(Locale.US, "%s: the crypt node turned his yaw %.3f -> %.3f", label, yaw0, yaw1));
                }
                if (logHas(m, "gave up aiming down")) {
                    failures.add(label + ": the crypt node gave up aiming down");
                }
            }
        } finally {
            stopRoute(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", attack0);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", false);
            });
        }
        check(failures.isEmpty(), String.join("; ", failures));
    }

    // ============================================================================================ run memory (2026-10-14)

    /** Set by the run-memory cases, so {@link #arm} does not forget the run between their arms. */
    static boolean keepRunMemory;

    /** What Auto Routes remembers for the run (RouteRunMemory), forgotten as a new run would - a mod jar from before
     *  the class existed has nothing to forget. */
    static void forgetRunMemory(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Class.forName(ArRouteMemoryCases.MEMORY);
            } catch (ClassNotFoundException e) {
                return;
            }
            ModUnderTest.staticCall(ArRouteMemoryCases.MEMORY, "reset");
        });
    }

    /**
     * killer560, 2026-10-14. 96-ar-1014-awaitmem / -batmem: "have it remember my auto routes in a sense so if it
     * remembers I already got that secret or that bat then it will not wait for the await before doing that action".
     * 96-ar-1014-routedroom: a route that ran to its end marks its room for Auto Secret ("treat it as though I got every
     * secret in the room"). 96-ar-1014-puzzlehold: "auto clear related things need to realize when an auto puzzle is
     * working to stop making it etherwarp back to the start" - Auto Routes' side (it must not arm under one).
     */
    static final class ArRouteMemoryCases {
        static final String MEMORY = "com.killer560.hub.autoroutes.RouteRunMemory";
        static final String DUNGEON_STATE = "com.killer560.hub.secrets.DungeonState";

        private ArRouteMemoryCases() {
        }

        private static String memory(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(MEMORY, "describe"));
        }

        /** Ticks from {@code m} until {@code text} is logged, or -1 within {@code limit}. */
        private static int ticksUntil(ClientGameTestContext ctx, long m, String text, int limit) {
            for (int t = 0; t <= limit; t++) {
                if (logHas(m, text)) {
                    return t;
                }
                ctx.waitTicks(1);
            }
            return -1;
        }

        static void awaitMemory(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            setBlocks(ctx, Map.of(new int[]{10, F, 11}, Blocks.CHEST.defaultBlockState(),
                    new int[]{14, F, 13}, floorLever(), new int[]{12, F, 22}, floorLever()));
            writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            keepRunMemory = true;
            try {
                forgetRunMemory(ctx);
                // ---- 1: a first run waits for its secret; the chest click meets it ----
                long m1 = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "run 1 did not start");
                ctx.waitTicks(30);
                boolean early = logHas(m1, "secrets met");
                rightClick(ctx, 10, F, 11, Direction.UP);
                boolean met1 = waitFor(ctx, 60, () -> logHas(m1, "secrets met"));
                ctx.runOnClient(mc -> mc.player.closeContainer());
                boolean acted1 = waitFor(ctx, 20, () -> logHas(m1, "USE_ITEM acted"));
                stopRoute(ctx);
                println("awaitmem run 1: met before the click " + early + ", met by the chest " + met1 + ", acted " + acted1
                        + "; memory " + memory(ctx));
                check(!early, "run 1's await was met before any secret - nothing below would mean anything");
                check(met1 && acted1, "run 1: the chest click did not meet the await and fire the node");

                // ---- 2: the same node again, nothing new done: met at once from memory, and it acts ----
                long m2 = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "run 2 did not start");
                int fromMemory = ticksUntil(ctx, m2, "already met earlier this run", 10);
                boolean acted2 = waitFor(ctx, 10, () -> logHas(m2, "USE_ITEM acted"));
                stopRoute(ctx);
                println("awaitmem run 2 (same node, same run): met from memory after " + fromMemory + " tick(s), acted "
                        + acted2);
                check(fromMemory >= 0, "run 2 waited again for a secret he already got this run");
                check(acted2, "run 2's node did not act after its await was met from memory");

                // ---- 3: control - the run forgotten (a new run), the same node waits again ----
                forgetRunMemory(ctx);
                long m3 = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "run 3 did not start");
                ctx.waitTicks(40);
                boolean met3 = logHas(m3, "secrets met");
                stopRoute(ctx);
                println("awaitmem run 3 (new run, control): met " + met3);
                check(!met3, "after a new run the await was met with no secret - run 2's pass proves nothing");

                // ---- 4: first visit, the secret taken by hand beside the node before the route ran ----
                forgetRunMemory(ctx);
                tpRel(ctx, 12.5, 9.5, 0f, 80f);
                ctx.waitTicks(5);
                rightClick(ctx, 14, F, 13, Direction.UP);
                ctx.waitTicks(30); // past AwaitEvents.START_LOOKBACK (10): only the run memory can count it
                long m4 = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "run 4 did not start");
                int byHand = ticksUntil(ctx, m4, "remembered from earlier this run", 10);
                stopRoute(ctx);
                println("awaitmem run 4 (lever beside the node clicked by hand 30+ ticks earlier): met after " + byHand
                        + " tick(s)");
                check(byHand >= 0, "a secret he got by hand beside the node earlier this run did not meet its await");

                // ---- 5: a secret 10 blocks from the node does not count ----
                forgetRunMemory(ctx);
                tpRel(ctx, 12.5, 9.5, 0f, 80f);
                ctx.waitTicks(5);
                rightClick(ctx, 12, F, 22, Direction.UP);
                ctx.waitTicks(30);
                long m5 = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "run 5 did not start");
                // Read as the run starts: the lever is out of the server's reach, and a click it never answers is forgotten after 3 s.
                boolean kept = memory(ctx).contains("block ");
                ctx.waitTicks(40);
                boolean met5 = logHas(m5, "secrets met");
                stopRoute(ctx);
                println("awaitmem run 5 (lever 10 blocks away clicked earlier): met " + met5 + ", in the memory at its start " + kept);
                check(kept, "the far lever click was never remembered - run 5 proves nothing");
                check(!met5, "a secret 10 blocks from the node met its await");
            } finally {
                keepRunMemory = false;
                forgetRunMemory(ctx);
            }
        }

        static void batMemory(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            clearSecretBats(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "HYPERION");
            keepRunMemory = true;
            try {
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 20));
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
                int x = 19;
                BlockPos spot = realNow(ctx, x, F + 2, 13);
                ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> ModUnderTest.staticCall(
                        "com.killer560.hub.roomsim.SimSecretItems", "registerBat", new Class<?>[]{BlockPos.class},
                        new Object[]{spot})));
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                // As in puzzleHold: the file can load seconds after the write, after run 1's window closed (1014f).
                // Off the node first: the previous case can leave him standing on this spot's node.
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
                long w = LogTap.mark();
                writeRoute(ctx, List.of(bat));
                check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), "the bat route never loaded");
                boolean appeared = waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> {
                    for (var e : mc.level.entitiesForRendering()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                                && !b.isDeadOrDying() && b.blockPosition().closerThan(spot, 2)) {
                            return true;
                        }
                    }
                    return false;
                }));
                check(appeared, "the secret bat never appeared");
                // ---- 1: the bat node kills its bat ----
                long m1 = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
                boolean killed = waitFor(ctx, 160, () -> logHas(m1, "BAT: 1 kill(s)"));
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                println("batmem run 1: acted " + logHas(m1, "BAT acted") + ", killed " + killed);
                check(logHas(m1, "BAT acted") && killed, "run 1: the bat node did not kill its bat");

                // ---- 2: the same node again this run: no attack, it moves on at once ----
                long m2 = LogTap.mark();
                check(arm(ctx, x, 10, 0f, 30f), "run 2 did not start");
                int skipped = ArRouteMemoryCases.ticksUntil(ctx, m2, "already killed earlier this run", 10);
                ctx.waitTicks(10);
                boolean acted2 = logHas(m2, "BAT acted");
                stopRoute(ctx);
                println("batmem run 2 (same run): skipped from memory after " + skipped + " tick(s), acted " + acted2);
                check(skipped >= 0, "run 2's bat node did not remember its bat was already killed");
                check(!acted2, "run 2's bat node attacked for a bat killed earlier this run");

                // ---- 3: control - a new run: the node attacks (and times out, the bat is gone) ----
                forgetRunMemory(ctx);
                long m3 = LogTap.mark();
                check(arm(ctx, x, 10, 0f, 30f), "run 3 did not start");
                boolean acted3 = waitFor(ctx, 40, () -> logHas(m3, "BAT acted"));
                boolean timedOut = waitFor(ctx, 80, () -> logHas(m3, "up, moving on"));
                stopRoute(ctx);
                println("batmem run 3 (new run, control): acted " + acted3 + ", timed out " + timedOut);
                check(acted3 && timedOut, "after a new run the bat node did not attack - run 2's skip proves nothing");
            } finally {
                keepRunMemory = false;
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100));
            }
        }

        /**
         * bat-crypt-reroute-1126 (killer560, 11-26: "it keeps not registering that it killed crypts or bats"). His
         * Sarcophagus #3 and Deathmite #16 crypt nodes held 1.5 s on crypts they had killed seconds earlier, after the
         * route ran again in the same run. A crypt node that reached its goal is remembered for the run, as a bat node is.
         */
        static void cryptMemory(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "HYPERION");
            keepRunMemory = true;
            try {
                forgetRunMemory(ctx);
                setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
                int x = 19;
                slabCrypt(ctx, x, 18);
                float p = standPitch(x, 16, x, 18, 0.25);
                JsonObject boom = node("BOOM", x, 16, 0f, p);
                boom.addProperty("start", true);
                writeRoute(ctx, List.of(boom, cryptNode(x, 16, 0f, p, false, 0)));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                // ---- 1: boom + crypt kill ----
                long m1 = LogTap.mark();
                check(arm(ctx, x, 16, 0f, p), "run 1 did not start");
                boolean killed = waitFor(ctx, 160, () -> logHas(m1, "CRYPT: 1 kill(s)"));
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                println("cryptmem run 1: acted " + logHas(m1, "CRYPT acted") + ", killed " + killed);
                check(logHas(m1, "CRYPT acted") && killed, "run 1: the crypt node did not kill its crypt");

                // ---- 2: the same route again this run (Autopilot off and on): the crypt node moves on at once ----
                long m2 = LogTap.mark();
                check(arm(ctx, x, 16, 0f, p), "run 2 did not start");
                int skipped = ticksUntil(ctx, m2, "crypts were already killed earlier this run", 30);
                ctx.waitTicks(10);
                boolean acted2 = logHas(m2, "CRYPT acted");
                stopRoute(ctx);
                println("cryptmem run 2 (same run): skipped from memory after " + skipped + " tick(s), acted " + acted2);
                check(skipped >= 0, "run 2's crypt node did not remember its crypt was already killed this run");
                check(!acted2, "run 2's crypt node attacked for a crypt it killed earlier this run");

                // ---- 3: control - a new run: the crypt node attacks again ----
                forgetRunMemory(ctx);
                long m3 = LogTap.mark();
                check(arm(ctx, x, 16, 0f, p), "run 3 did not start");
                boolean acted3 = waitFor(ctx, 60, () -> logHas(m3, "CRYPT acted"));
                stopRoute(ctx);
                println("cryptmem run 3 (new run, control): acted " + acted3);
                check(acted3, "after a new run the crypt node did not attack - run 2's skip proves nothing");
            } finally {
                keepRunMemory = false;
                forgetRunMemory(ctx);
            }
        }

        /** Spawns the sim's secret bat at {@code spot} and waits for the client to see it alive. */
        private static void spawnBat(ClientGameTestContext ctx, BlockPos spot) {
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimSecretItems", "registerBat", new Class<?>[]{BlockPos.class},
                    new Object[]{spot})));
            check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> {
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f
                            && !b.isDeadOrDying() && b.blockPosition().closerThan(spot, 2)) {
                        return true;
                    }
                }
                return false;
            })), "the secret bat never appeared");
        }

        /**
         * bat-crypt-reroute-1126: his Doors #7 and Lava Ravine #3 bat nodes held 1.5 s for bats Auto Clear had killed
         * 3 s and 48 s before (no route was running, so the death was never remembered). A secret bat that dies near
         * him with no route running is remembered for the run, and a bat node with its bat dead moves on at once.
         */
        static void batDead(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            clearSecretBats(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "HYPERION");
            boolean sim = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(DUNGEON_STATE, "isRoomSim"));
            keepRunMemory = true;
            try {
                forgetRunMemory(ctx);
                setRoomSim(ctx, true);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 20));
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
                int x = 19;
                BlockPos spot = realNow(ctx, x, F + 2, 13);
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 6.5, 0f, 30f);
                writeRoute(ctx, List.of(bat));
                spawnBat(ctx, spot);
                // ---- 1: the bat dies with no route running (Auto Clear's hit, his own) ----
                check(!running(ctx), "a route was running before the bat died - nothing below would mean anything");
                long m1 = LogTap.mark();
                serverRun(ctx, (server, sp) -> {
                    for (var e : server.overworld().getAllEntities()) {
                        if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.blockPosition().closerThan(spot, 3)) {
                            b.setHealth(0f);
                        }
                    }
                });
                ctx.waitTicks(30);
                println("batdead: memory after the kill " + memory(ctx));
                // ---- 2: the bat node of that bat: no attack, it moves on at once ----
                long m2 = LogTap.mark();
                check(arm(ctx, x, 10, 0f, 30f), "run 2 did not start");
                int skipped = ticksUntil(ctx, m2, "already died within", 20);
                ctx.waitTicks(10);
                boolean acted2 = logHas(m2, "BAT acted");
                stopRoute(ctx);
                println("batdead run 2: remembered death " + logHas(m1, "secret bat") + ", skipped after " + skipped
                        + " tick(s), acted " + acted2);
                check(skipped >= 0, "the bat node did not know its bat had died before the route ran");
                check(!acted2, "the bat node attacked for a bat that was already dead");

                // ---- 3: control - a new run: the node attacks ----
                forgetRunMemory(ctx);
                long m3 = LogTap.mark();
                check(arm(ctx, x, 10, 0f, 30f), "run 3 did not start");
                boolean acted3 = waitFor(ctx, 40, () -> logHas(m3, "BAT acted"));
                stopRoute(ctx);
                println("batdead run 3 (new run, control): acted " + acted3);
                check(acted3, "after a new run the bat node did not attack - run 2's skip proves nothing");
            } finally {
                keepRunMemory = false;
                forgetRunMemory(ctx);
                setRoomSim(ctx, sim);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100));
            }
        }

        private static void setRoomSim(ClientGameTestContext ctx, boolean on) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(DUNGEON_STATE, "setRoomSim", new Class<?>[]{boolean.class},
                    new Object[]{on}));
        }

        /** Secret bats the room database lists for {@code name}, -1 when it has no entry. */
        private static int dbBats(ClientGameTestContext ctx, String name) {
            return ctx.computeOnClient(mc -> {
                Object e = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName",
                        new Class<?>[]{String.class}, new Object[]{name});
                try {
                    Object sc = e == null ? null : e.getClass().getField("secretCoords").get(e);
                    Object bats = sc == null ? null : sc.getClass().getField("bat").get(sc);
                    return bats == null ? -1 : ((List<?>) bats).size();
                } catch (ReflectiveOperationException x) {
                    return -1;
                }
            });
        }

        /**
         * bat-crypt-reroute-1126: his Pirate #8 bat node (route "await 2 secret": bat + chest) held 1.5 s after its one
         * bat died, three times, for a second bat Pirate does not have. A bat node never waits for more bats than the
         * room database lists for its room.
         */
        static void batGoal(ClientGameTestContext ctx) {
            String saved = room;
            if (dbBats(ctx, room) != 1) {
                List<String> names = ctx.computeOnClient(mc -> new ArrayList<>((List<String>) ModUnderTest.staticCall(
                        ROOM_LIBRARY, "names")));
                for (String n : names) {
                    if (dbBats(ctx, n) == 1 && !n.contains("Trap") && !n.contains("Maze")) {
                        int[] size = ctx.computeOnClient(mc -> {
                            Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class},
                                    new Object[]{n});
                            try {
                                return new int[]{r.getClass().getField("sizeX").getInt(r), r.getClass().getField("sizeZ").getInt(r)};
                            } catch (ReflectiveOperationException e) {
                                return new int[]{999, 999};
                            }
                        });
                        if (size[0] <= 33 && size[1] <= 33) {
                            room = n;
                            break;
                        }
                    }
                }
                check(!room.equals(saved), "no 1x1 room with exactly one bat in the library and room database");
                buildRoom(ctx, 0);
            }
            println("batgoal: room " + room + " has " + dbBats(ctx, room) + " bat(s) in the room database");
            resetRoutes(ctx);
            clearSecretBats(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "HYPERION");
            try {
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 40));
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
                int x = 19;
                BlockPos spot = realNow(ctx, x, F + 2, 13);
                JsonObject bat = node("BAT", x, 10, 0f, 30f);
                bat.addProperty("start", true);
                bat.addProperty("awaitEnabled", true);
                bat.addProperty("await", "SECRET");
                bat.addProperty("amount", 2);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, x + 0.5, 6.5, 0f, 30f);
                writeRoute(ctx, List.of(bat));
                spawnBat(ctx, spot);
                long m = LogTap.mark();
                tpRel(ctx, x + 0.5, 10.5, 0f, 30f);
                boolean done = waitFor(ctx, 160, () -> logHas(m, "BAT: 1 kill(s)") || logHas(m, "BAT: 1 of 2 kill(s)"));
                waitFor(ctx, 40, () -> !running(ctx));
                stopRoute(ctx);
                boolean one = logHas(m, "BAT: 1 kill(s)");
                println("batgoal: acted " + logHas(m, "BAT acted") + ", ended on its one bat " + one + ", held for a second "
                        + logHas(m, "BAT: 1 of 2 kill(s)"));
                check(logHas(m, "BAT acted") && done, "the bat node never killed its bat - nothing below would mean anything");
                check(one, "the bat node waited for a second bat its room does not have");
            } finally {
                forgetRunMemory(ctx);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100));
                if (!room.equals(saved)) {
                    room = saved;
                    buildRoom(ctx, 0);
                }
            }
        }

        static void routedRoom(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            keepRunMemory = true;
            try {
                forgetRunMemory(ctx);
                java.util.function.Supplier<Boolean> routed = () -> ctx.computeOnClient(mc -> (Boolean)
                        ModUnderTest.staticCall(MEMORY, "routeCompletedThisRun", new Class<?>[]{String.class},
                                new Object[]{room}));
                // ---- a route stopped before its end does not count ----
                writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
                check(arm(ctx, 12, 12, 0f, 80f), "the await route did not start");
                ctx.waitTicks(10);
                stopRoute(ctx);
                boolean afterStop = routed.get();
                // ---- one that runs to its end does ----
                writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 0)));
                long m = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 80f), "the one-node route did not start");
                boolean complete = waitFor(ctx, 40, () -> logHas(m, "complete"));
                boolean afterComplete = routed.get();
                // ---- and a new run forgets it ----
                forgetRunMemory(ctx);
                boolean afterReset = routed.get();
                println("routedroom: stopped route counts " + afterStop + ", completed " + complete + " -> counts "
                        + afterComplete + ", new run -> " + afterReset);
                check(!afterStop, "a route stopped on its await marked the room as routed");
                check(complete, "the one-node route never completed");
                check(afterComplete, "a route that ran to its end did not mark " + room + " as routed this run");
                check(!afterReset, "a new run still remembered the routed room");
            } finally {
                keepRunMemory = false;
                forgetRunMemory(ctx);
            }
        }

        static void puzzleHold(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            try {
                // ---- control: no puzzle, the start node arms ----
                // The first run of this case read the file 1.8 s after the write and armed at tick 38 of arm()'s 40.
                long w = LogTap.mark();
                writeRoute(ctx, List.of(handUse(8, 16, 0f, 80f, true, 1)));
                waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
                check(arm(ctx, 8, 16, 0f, 80f), "control: the start node did not arm with no puzzle working");
                // ---- a running route stops when an auto puzzle starts working ----
                long m0 = LogTap.mark();
                PuzzleActivityFake.start(ctx);
                boolean stopped = waitFor(ctx, 10, () -> !running(ctx));
                println("puzzlehold: running route stopped by the puzzle " + stopped + " ("
                        + logHas(m0, "Auto testkit is working") + ")");
                check(stopped, "a running route kept going when an auto puzzle started working");
                // ---- under the puzzle, stepping onto the start node arms nothing ----
                tpRel(ctx, 8.5, 14.5, 0f, 80f);
                ctx.waitTicks(10);
                long m1 = LogTap.mark();
                tpRel(ctx, 8.5, 16.5, 0f, 80f);
                ctx.waitTicks(60);
                boolean armedUnder = logHas(m1, "Started \"");
                boolean gateSaid = logHas(m0, "inert: Auto testkit is working");
                println("puzzlehold: armed under the puzzle " + armedUnder + ", gate line " + gateSaid
                        + ", working " + PuzzleActivityFake.working(ctx));
                check(PuzzleActivityFake.working(ctx), "the fake puzzle never read as working - nothing here was tested");
                check(!armedUnder, "the start node armed while an auto puzzle was working");
                check(gateSaid, "Auto Routes never said it was holding for the puzzle");
                // ---- the puzzle done: the node he was left standing in stays latched (it must not fire under him the
                // moment the puzzle lets go), and stepping off and back on arms it as usual ----
                PuzzleActivityFake.stop(ctx);
                ctx.waitTicks(60);
                boolean firedUnder = logHas(m1, "Started \"");
                boolean quiet = !PuzzleActivityFake.working(ctx);
                long m2 = LogTap.mark();
                boolean rearmed = arm(ctx, 8, 16, 0f, 80f);
                println("puzzlehold: after the puzzle - working " + !quiet + ", fired under him " + firedUnder
                        + ", step off/on armed " + rearmed + " (" + logHas(m2, "Started \"") + ")");
                check(quiet, "the fake puzzle still read working 3 s after it stopped marking");
                check(!firedUnder, "the node fired under him the moment the puzzle finished");
                check(rearmed, "the start node never armed after the puzzle finished");
                stopRoute(ctx);
            } finally {
                PuzzleActivityFake.stop(ctx);
                stopRoute(ctx);
            }
        }
    }

    // ============================================================================================ main server (2026-10-15)

    /**
     * killer560's to-do, 2026-10-14. 96-ar-1015-landpickup: "On the main server for auto routes it never detects
     * secrets. I think it picks them up faster than it knows it grabs them so it just sits there waiting forever." His
     * Mod Only Test log of a real Hypixel run (17:22:43, Red Blue) has the item #4 waits for picked up while #3's warp
     * was still the active node - the take packet arrives with the landing - and #4 then sat at 0/1. The integrated
     * server picks up a tick later, so {@link dev.testkit.harness.HypixelOrder} reproduces Hypixel's order whatever the
     * jar's own sim does. 96-ar-1015-earlyskip / -mimicskip: "Left clicking for auto routes does not always skip the
     * node" - a click made while the warp onto the waiting node is in flight, and a click while Kill Mimic works.
     */
    static final class ArMainServerCases {

        private ArMainServerCases() {
        }

        private static void setOrder(ClientGameTestContext ctx, dev.testkit.harness.HypixelOrder.Mode mode) {
            ctx.runOnClient(mc -> {
                dev.testkit.harness.HypixelOrder.reset();
                dev.testkit.harness.HypixelOrder.mode = mode;
            });
        }

        /** A plain item lying on relative block (x, F, z), pickable at once - with him well away from it first (the last
         *  run leaves him standing on that very block, and vanilla would pick it up the tick it appeared). */
        private static void dropItem(ClientGameTestContext ctx, int x, int z) {
            tpRel(ctx, 6.5, 4.5, 0f, 30f);
            ctx.waitTicks(3);
            BlockPos at = realNow(ctx, x, F, z);
            forgetChestClicks(ctx);
            serverRun(ctx, (server, sp) -> {
                var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), at.getX() + 0.5, at.getY(),
                        at.getZ() + 0.5, secretDrop(net.minecraft.world.item.Items.PAPER));
                item.setNoPickUpDelay();
                item.setDeltaMovement(Vec3.ZERO);
                server.overworld().addFreshEntity(item);
            });
            ctx.waitTicks(5);
        }

        /** #1 (start) warps (6,6) -> (14,6), onto #2, which waits for one secret and warps on to (14,14). */
        private static void writeChain(ClientGameTestContext ctx) {
            JsonObject b = ew(14, 6, 14, 14, false);
            b.addProperty("awaitEnabled", true);
            b.addProperty("await", "SECRET");
            b.addProperty("amount", 1);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), b));
            waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
        }

        private static boolean armChain(ClientGameTestContext ctx) {
            return arm(ctx, 6, 6, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
        }

        /**
         * fullclear-1016 run 004 (his Double Diamond: #4 PATH / #5 breaker / #6 etherwarp on one tile, #7 awaits the item
         * the breaker opened): an item picked up under a node with no await belongs to the next node that has one, however
         * many await-less nodes come between. #1 (start) warps onto #2's tile, where the item lies; #2 (no await) warps on
         * to #3, 4 blocks away, which awaits one secret. Main: #2's window took the pickup and #3 waited for good.
         */
        static void carryPastAwaitless(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            JsonObject c = ew(14, 10, 14, 14, false);
            c.addProperty("awaitEnabled", true);
            c.addProperty("await", "SECRET");
            c.addProperty("amount", 1);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), ew(14, 6, 14, 10, false), c));
            waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
            try {
                dropItem(ctx, 14, 6);
                long m = LogTap.mark();
                check(armChain(ctx), "the route did not start");
                boolean onB = waitLanded(ctx, 14, 10, 60) != null;
                boolean warped = waitLanded(ctx, 14, 14, 60) != null;
                boolean picked = logHas(m, "item picked up by you");
                stopRoute(ctx);
                for (String l : LogTap.since(m)) {
                    if (l.contains("await") || l.contains("Landed") || l.contains("picked up")) {
                        println("  " + l);
                    }
                }
                println("carry: picked up " + picked + ", reached #3 " + onB + ", #3 warped on " + warped);
                check(picked, "the item on #2's tile was never picked up - the run proves nothing");
                check(onB, "#2 never warped him onto #3");
                check(warped, "#3 never warped: the item picked up under #2 (no await) was not counted for #3's await");
            } finally {
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /**
         * acslow2-1115 (his 11-15 log, Deathmite #3): an await with nothing in reach that could ever count waited 243 ticks
         * under Auto Secret until he pressed Escape. #1 warps onto #2, which awaits one secret with no chest, item or bat
         * anywhere and Secret Aura off. On his own (Auto Secret not driving) #2 still waits as before (>= 100 ticks); driven
         * by Auto Secret it lets go uncounted after 40 ticks and warps on. Main: waits for good in both.
         */
        static void acslow2AwaitNothing(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            writeChain(ctx);
            try {
                driven(ctx, false);
                check(armChain(ctx), "the route did not start (own run)");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2 (own run)");
                long m = LogTap.mark();
                boolean warpedOwn = waitLanded(ctx, 14, 14, 100) != null;
                stopRoute(ctx);
                check(!warpedOwn && !logHas(m, "await let go"),
                        "#2 let go of its await on his own run: only a route Auto Secret drives may");
                forgetRunMemory(ctx);
                ctx.waitTicks(5);
                driven(ctx, true);
                check(armChain(ctx), "the route did not start (driven run)");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2 (driven run)");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m2 = LogTap.mark();
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                for (String l : LogTap.since(m2)) {
                    if (l.contains("await") || l.contains("Landed")) {
                        println("  " + l);
                    }
                }
                println("acslow2-await: own run waited 100+ ticks, driven run went on after " + waited
                        + " tick(s) (his log: 243)");
                check(logHas(m2, "await let go"), "#2's await never let go under Auto Secret - the case proves nothing");
                check(warped && waited <= 80, "#2 did not warp on within 80 ticks of landing under Auto Secret ("
                        + waited + ")");
            } finally {
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /**
         * ap-item-await-1130 (his 11-29 Archway #9, twice): the await's item secret lay 2 blocks below the stand, out of
         * pickup reach, and the "item within 6.0" rule kept the await waiting 52 and 133 ticks until his left click. Here
         * #2's item lies in a shaft 2 blocks below and beside the stand (the room database's item spot through the test
         * hook). Under Auto Secret #2 must let go at once and warp on. Origin: waits for good.
         */
        static void itemBelow(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            setBlocks(ctx, Map.of(new int[]{15, F - 1, 7}, Blocks.AIR.defaultBlockState(),
                    new int[]{15, F - 2, 7}, Blocks.AIR.defaultBlockState(),
                    new int[]{15, F - 3, 7}, Blocks.STONE.defaultBlockState()));
            clearItems(ctx);
            writeChain(ctx);
            try {
                tpRel(ctx, 6.5, 4.5, 0f, 30f);
                ctx.waitTicks(3);
                spawnItem(ctx, 15, F - 2, 7);
                itemSpot(ctx, 15, F - 2, 7);
                driven(ctx, true);
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m = LogTap.mark();
                boolean present = ctx.computeOnClient(mc -> !mc.level.getEntitiesOfClass(
                        net.minecraft.world.entity.item.ItemEntity.class, mc.player.getBoundingBox().inflate(4)).isEmpty());
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                for (String l : LogTap.since(m)) {
                    if (l.contains("await") || l.contains("Landed") || l.contains("picked up")) {
                        println("  " + l);
                    }
                }
                println("item-below: item lying below the stand " + present + ", #2 warped on " + warped + " after "
                        + waited + " tick(s) (his log: 52 and 133)");
                check(present, "no item lay below the stand - the case proves nothing");
                check(!logHas(m, "item picked up by you"), "the item 2 blocks below was picked up - the case proves nothing");
                check(logHas(m, "lies out of your pickup reach"), "#2's await never let go for the item out of reach");
                check(warped && waited <= 10, "#2 did not warp on within 10 ticks of landing (" + waited + ")");
            } finally {
                itemSpot(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearItems(ctx);
                setBlocks(ctx, Map.of(new int[]{15, F - 1, 7}, Blocks.STONE.defaultBlockState()));
            }
        }

        /**
         * ap-item-await-1130 (his 11-29 Quartz Knight #14): the item secret 1.5 blocks from the stand never appeared and the
         * await let go only after 40 ticks. Here the room database's item spot is beside #2 (test hook) with no item: under
         * Auto Secret #2 lets go once an item would have appeared (15 ticks) and warps on. Then the same with the item
         * appearing 6 ticks after he lands: it is picked up and meets the await (no let-go). Origin: 40 ticks.
         */
        static void itemAbsent(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            writeChain(ctx);
            try {
                itemSpot(ctx, 15, F, 6);
                driven(ctx, true);
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m = LogTap.mark();
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                for (String l : LogTap.since(m)) {
                    if (l.contains("await") || l.contains("Landed")) {
                        println("  " + l);
                    }
                }
                println("item-absent: #2 warped on " + warped + " after " + waited + " tick(s) (his log: 40)");
                check(logHas(m, "never appeared"), "#2's await never let go for the item that never appeared");
                check(warped && waited <= 22, "#2 did not warp on within 22 ticks of landing (" + waited + ")");
                stopRoute(ctx);
                forgetRunMemory(ctx);
                ctx.waitTicks(5);
                check(armChain(ctx), "the route did not start (late item)");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2 (late item)");
                long m2 = LogTap.mark();
                ctx.waitTicks(6);
                spawnItem(ctx, 15, F, 6);
                boolean warped2 = waitLanded(ctx, 14, 14, 120) != null;
                for (String l : LogTap.since(m2)) {
                    if (l.contains("await") || l.contains("picked up")) {
                        println("  " + l);
                    }
                }
                println("item-late: picked up " + logHas(m2, "item picked up by you") + ", met " + logHas(m2, "secrets met")
                        + ", let go " + logHas(m2, "await let go"));
                check(logHas(m2, "item picked up by you"), "the late item was never picked up - the case proves nothing");
                check(logHas(m2, "secrets met") && !logHas(m2, "await let go"),
                        "the item that appeared 6 ticks after landing did not meet #2's await");
                check(warped2, "#2 never warped on after its late item");
            } finally {
                itemSpot(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /**
         * {@code 1203-ar-awaitletgo} (his 12-03 Pit #2: let go only after 41 ticks with nothing that could count). Driven by
         * Auto Secret with no chest, item or bat and no database spot: #2 lets go within 2 ticks of landing (origin: 40).
         * Then with an item spot beside #2 and the item appearing 6 ticks after landing: it still waits, picks it up and
         * meets the await with no let-go.
         */
        static void awaitLetGo(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            writeChain(ctx);
            try {
                driven(ctx, true);
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m = LogTap.mark();
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                println("awaitletgo: nothing in reach, #2 warped on " + warped + " after " + waited + " tick(s) (his log: 41)");
                check(logHas(m, "await let go"), "#2's await never let go - the case proves nothing");
                check(warped && waited <= 12, "#2 did not let go at once: warped on after " + waited + " tick(s)");
                stopRoute(ctx);
                forgetRunMemory(ctx);
                ctx.waitTicks(5);
                itemSpot(ctx, 15, F, 6);
                check(armChain(ctx), "the route did not start (item)");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2 (item)");
                long m2 = LogTap.mark();
                ctx.waitTicks(6);
                spawnItem(ctx, 15, F, 6);
                boolean warped2 = waitLanded(ctx, 14, 14, 120) != null;
                check(logHas(m2, "item picked up by you"), "the item was never picked up - the case proves nothing");
                check(logHas(m2, "secrets met") && !logHas(m2, "await let go"), "the await did not wait for the item beside it");
                check(warped2, "#2 never warped on after its item");
            } finally {
                itemSpot(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearItems(ctx);
            }
        }

        /**
         * {@code 1224-ar-await-batfar}: a go-back stood its 10 s at Quartz Knight's node for a secret bat 10.2 blocks away, in a
         * corner of the box the let-go looked in but out of the range an await counts. Driven by Auto Secret with a secret bat
         * hanging still 11.5 blocks from #2, #2 lets go at once.
         */
        static void awaitBatFar(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            clearAllBats(ctx);
            writeChain(ctx);
            try {
                driven(ctx, true);
                stillBat(ctx, realNow(ctx, 22, F + 2, 14));
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m = LogTap.mark();
                double away = ctx.computeOnClient(mc -> {
                    for (var b : mc.level.getEntitiesOfClass(net.minecraft.world.entity.ambient.Bat.class,
                            mc.player.getBoundingBox().inflate(10), b -> b.getMaxHealth() == 100f)) {
                        return (double) b.distanceTo(mc.player);
                    }
                    return -1.0;
                });
                boolean warped = waitLanded(ctx, 14, 14, 260) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                println(String.format(Locale.US, "awaitbatfar: a secret bat %.1f blocks away in the box, #2 warped on %s after %d tick(s)",
                        away, warped, waited));
                check(away > 10, "no secret bat in the box's corner - the case proves nothing");
                check(logHas(m, "await let go"), "#2's await never let go");
                check(warped && waited <= 12, "#2 stood " + waited + " tick(s) for a bat no await counts");
            } finally {
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearAllBats(ctx);
            }
        }

        /**
         * {@code 0101-ar-await-batsoon}: the room's bat by #2 is not there yet as he lands. It comes 3 ticks later: #2 must still
         * be waiting and count it. It never comes: #2 goes on within the bounded wait.
         */
        static void awaitBatSoon(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            try {
                for (boolean comes : new boolean[]{true, false}) {
                    resetRoutes(ctx);
                    forgetRunMemory(ctx);
                    clearAllBats(ctx);
                    writeChain(ctx);
                    BlockPos spot = realNow(ctx, 14, F + 2, 9);
                    batSpots(ctx, List.of(spot));
                    driven(ctx, true);
                    check(armChain(ctx), "the route did not start");
                    check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                    long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                    long m = LogTap.mark();
                    if (comes) {
                        ctx.waitTicks(3);
                        stillBat(ctx, spot);
                    }
                    boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                    long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                    println("awaitbatsoon: bat comes " + comes + ", #2 warped on " + warped + " after " + waited + " tick(s)");
                    check(logHas(m, "await let go") != comes, comes ? "#2's await let go of a bat about to come"
                            : "#2's await never let go of a bat that did not come");
                    check(!comes || logHas(m, "bat spawned"), "the bat was never counted - the case proves nothing");
                    check(warped && waited <= 25, "#2 stood " + waited + " tick(s)");
                    stopRoute(ctx);
                }
            } finally {
                batSpots(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearAllBats(ctx);
            }
        }

        private static void batSpots(ClientGameTestContext ctx, List<BlockPos> spots) {
            ctx.runOnClient(mc -> {
                try {
                    dev.testkit.gametest.mod.Mod.setField("autosecret.SecretSpots", "batSpotsForTest", spots);
                } catch (AssertionError e) {
                    println("  (no hook for bat spots: an older jar)");
                }
            });
        }

        /**
         * {@code 1230-ar-await-batseen}: a secret bat that appeared under the node before, too far from #2 to be remembered for
         * it (over 6 blocks) but inside the 10 an await counts, stays alive: neither its sight nor its kill counts again, so
         * driven by Auto Secret #2 lets go at once. An origin jar stood there until Route Stall.
         */
        static void awaitBatSeen(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            clearAllBats(ctx);
            writeChain(ctx);
            try {
                driven(ctx, true);
                stillBat(ctx, realNow(ctx, 10, F + 2, 13));
                batSpots(ctx, List.of(realNow(ctx, 10, F + 2, 13))); // a spot whose bat he had adds no wait
                long m = LogTap.mark();
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                double away = ctx.computeOnClient(mc -> {
                    for (var b : mc.level.getEntitiesOfClass(net.minecraft.world.entity.ambient.Bat.class,
                            mc.player.getBoundingBox().inflate(10), b -> b.getMaxHealth() == 100f)) {
                        return (double) b.distanceTo(mc.player);
                    }
                    return -1.0;
                });
                boolean warped = waitLanded(ctx, 14, 14, 260) != null;
                long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                println(String.format(Locale.US, "awaitbatseen: a secret bat seen before, %.1f blocks away, #2 warped on %s after %d tick(s)",
                        away, warped, waited));
                check(logHas(m, "remembered secret bat spawned"), "the bat was never seen under #1 - the case proves nothing");
                check(away > 6 && away <= 10, "the bat is not between 6 and 10 blocks off - the case proves nothing");
                check(logHas(m, "await let go"), "#2's await never let go");
                check(warped && waited <= 12, "#2 stood " + waited + " tick(s) for a bat that had already counted");
            } finally {
                batSpots(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearAllBats(ctx);
            }
        }

        /**
         * {@code 1225-ar-latehealth-bat}: Hypixel sends a secret bat's health a tick or two after the bat. The bat shows with
         * 6 health, gets 100 two ticks later and is taken away alive: a DUNGEON_BREAKER await 2 must count it, and the BAT
         * node stacked behind it must not hold the Hyperion for it.
         */
        static void lateHealthBat(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "HYPERION");
            clearAllBats(ctx);
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            List<String> failures = new ArrayList<>();
            try {
                setBlocks(ctx, Map.of(new int[]{13, F + 1, 13}, Blocks.STONE.defaultBlockState()));
                JsonObject br = node("DUNGEON_BREAKER", 12, 12, 0f, 30f);
                JsonArray blocks = new JsonArray();
                blocks.add("13 " + (F + 1) + " 13");
                br.add("blocks", blocks);
                br.addProperty("start", true);
                br.addProperty("awaitEnabled", true);
                br.addProperty("await", "SECRET");
                br.addProperty("amount", 2);
                writeRoute(ctx, List.of(br, node("BAT", 12, 12, 0f, 30f)));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                long m = LogTap.mark();
                check(arm(ctx, 12, 12, 0f, 30f), "the route did not start");
                ctx.waitTicks(10);
                BlockPos spot = realNow(ctx, 12, F + 2, 14);
                java.util.UUID[] id = new java.util.UUID[1];
                serverRun(ctx, (server, sp) -> {
                    var bat = new net.minecraft.world.entity.ambient.Bat(net.minecraft.world.entity.EntityTypes.BAT, server.overworld());
                    bat.setNoAi(true);
                    bat.setNoGravity(true);
                    bat.setPersistenceRequired();
                    dev.testkit.compat.McEntities.setInvulnerable(bat, true);
                    bat.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
                    server.overworld().addFreshEntity(bat);
                    id[0] = bat.getUUID();
                });
                check(waitFor(ctx, 40, () -> batHealth(ctx) == 6f), "premise: the client never saw the bat at 6 health");
                ctx.waitTicks(2);
                serverRun(ctx, (server, sp) -> {
                    var bat = (net.minecraft.world.entity.ambient.Bat) server.overworld().getEntity(id[0]);
                    bat.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
                    bat.setHealth(100f);
                });
                check(waitFor(ctx, 40, () -> batHealth(ctx) == 100f), "premise: the client never got the bat's 100 health");
                ctx.waitTicks(1);
                boolean counted = logHas(m, "await secret 1: bat spawned");
                serverRun(ctx, (server, sp) -> server.overworld().getEntity(id[0]).discard());
                boolean dead = waitFor(ctx, 20, () -> logHas(m, "[RouteMemory] secret bat"));
                check(!logHas(m, "secrets met") && running(ctx), "premise: #1 is not waiting at 1 of 2");
                long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                long m2 = LogTap.mark();
                leftClick(ctx, 2);
                waitFor(ctx, 160, () -> !running(ctx));
                long held = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                boolean skipped = logHas(m2, "already died within");
                println("latehealth: counted " + counted + ", remembered dead " + dead + ", BAT skipped " + skipped
                        + ", route done " + held + " tick(s) after the left click");
                if (!counted) {
                    failures.add("the await never counted the bat whose health came late");
                }
                if (!dead) {
                    failures.add("the counted bat taken away was never remembered as dead");
                }
                if (!skipped || held > 12) {
                    failures.add("the BAT node held " + held + " tick(s) for a bat that was gone (skipped " + skipped + ")");
                }
            } finally {
                stopRoute(ctx);
                resetRoutes(ctx);
                clearAllBats(ctx);
            }
            check(failures.isEmpty(), String.join("; ", failures));
        }

        private static float batHealth(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.ambient.Bat b) {
                        return b.getMaxHealth();
                    }
                }
                return 0f;
            });
        }

        private static void clearAllBats(ClientGameTestContext ctx) {
            serverRun(ctx, (server, sp) -> {
                List<net.minecraft.world.entity.Entity> gone = new ArrayList<>();
                for (var e : server.overworld().getAllEntities()) {
                    if (e instanceof net.minecraft.world.entity.ambient.Bat) {
                        gone.add(e);
                    }
                }
                gone.forEach(net.minecraft.world.entity.Entity::discard);
            });
            ctx.waitTicks(3);
        }

        /** A secret bat (100 health) that hangs still at {@code spot}. */
        private static void stillBat(ClientGameTestContext ctx, BlockPos spot) {
            serverRun(ctx, (server, sp) -> {
                var bat = new net.minecraft.world.entity.ambient.Bat(net.minecraft.world.entity.EntityTypes.BAT, server.overworld());
                bat.setNoAi(true);
                bat.setNoGravity(true);
                bat.setPersistenceRequired();
                bat.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
                bat.setHealth(100f);
                bat.snapTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
                server.overworld().addFreshEntity(bat);
            });
            ctx.waitTicks(5);
        }

        /**
         * {@code 1205-ar-pit-chest-await} (his 12-05 Pit #8: the await let go 1 tick after the landing with the chest 3.1
         * blocks away, so the chest was missed on the first pass: Hypixel spawns a secret chest in once he has been near it a
         * moment). Secret Aura on, Auto Secret driving, the room database's chest spot 3 blocks from #2 and the chest placed 5
         * ticks after the landing: #2 must stay until Secret Aura clicks it, meet its await on it and warp on, no let-go.
         * <p>{@code 1225-ar-essence-await}: the same with a Wither Essence, placed 2 ticks after the landing (Hypixel: 0 to 4; his
         * 12-25 runs left one behind in Slime, Atlas, Red Blue and Painting). {@code 1225-ar-standeye-await}: a chest already
         * there, 4.23 from his standing eye on #2 and 4.52 from the crouched one he lands with (his Chains of 12-25).
         *
         * <p>{@code 1231-ar-stall-await} (Spikes on alpha, 12-31: the server sent nothing for 4.3 s from the landing and the await
         * let go of a chest it had not sent yet): the late chest with the server standing still for 3 s as he lands.
         *
         * <p>{@code 0101-ar-essence-skin} (alpha, 12-31: seven essences in Painting, Atlas, Altar, Slime and Withermancer were let
         * go of 1 to 4 ticks after the landing, in the tick their head was there without its skin): a head with no skin on
         * the spot as he lands, the essence's own 3 ticks later.
         *
         * @param late ticks from the landing on #2 to the secret's block; 0: there from the start
         */
        static void secretAwait(ClientGameTestContext ctx, int[] at, boolean essence, int late, long stallMs) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraChests", true);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraEssence", true);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", true);
            });
            clearItems(ctx);
            writeChain(ctx);
            try {
                BlockPos spot = realNow(ctx, at[0], at[1], at[2]);
                secretSpots(ctx, essence, List.of(spot));
                if (late == 0) {
                    setBlocks(ctx, Map.of(at, Blocks.CHEST.defaultBlockState()));
                }
                if (plainHeadFirst) {
                    setBlocks(ctx, Map.of(at, Blocks.PLAYER_HEAD.defaultBlockState()));
                }
                driven(ctx, true);
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long m = LogTap.mark();
                if (stallMs > 0) {
                    ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(stallMs));
                }
                if (late > 0) {
                    ctx.waitTicks(late);
                }
                if (essence) {
                    ArAuraAwaitCases.essence(ctx, at);
                } else if (late > 0) {
                    setBlocks(ctx, Map.of(at, Blocks.CHEST.defaultBlockState()));
                }
                // The chest's screen opens on the test server and the route waits under it: close it as the player would.
                for (int i = 0; i < 60 + stallMs / 50 && !essence && ctx.computeOnClient(mc -> mc.player.containerMenu == mc.player.inventoryMenu); i++) {
                    ctx.waitTick();
                }
                ctx.runOnClient(mc -> {
                    if (mc.player.containerMenu != mc.player.inventoryMenu) {
                        mc.player.closeContainer();
                    }
                });
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                for (String l : LogTap.since(m)) {
                    if (l.contains("await") || l.contains("secret click") || l.contains("SecretAura")) {
                        println("  " + l);
                    }
                }
                String what = essence ? "essence" : "chest";
                if (stallMs > 0) {
                    long spike = dev.testkit.harness.LagSpike.releasedAt() - dev.testkit.harness.LagSpike.startedAt();
                    println("stall " + spike + " ms, held " + dev.testkit.harness.LagSpike.held() + " packet(s)");
                    check(spike >= stallMs - 100, "the server never stood still (" + spike + " ms) - the case proves nothing");
                }
                check(!logHas(m, "await let go"), "#2's await let go with a secret (" + what + ") in Secret Aura's reach");
                check(logHas(m, "click sent: kind=" + what), "Secret Aura never clicked the " + what + " - the case proves nothing");
                check(warped, "#2 never warped on after the " + what);
            } finally {
                secretSpots(ctx, essence, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                setBlocks(ctx, Map.of(at, Blocks.AIR.defaultBlockState()));
                ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            }
        }

        /**
         * {@code 1231-ar-hidden-chest} (alpha, 12-31: 15 waits gave up on a chest no look had come within 46 degrees of, while 799
         * of 810 chests were shown to a look within 30). #1 warps him onto #2 with the chest's spot behind him; the server puts the
         * chest in only 3 ticks after it has heard a look within 30 degrees of it. The look must be there within 2 ticks of the
         * landing, the camera must not move, the chest is clicked and #2 warps on.
         */
        static void hiddenChest(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setAuraChests", true);
                ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", true);
            });
            clearItems(ctx);
            writeChain(ctx);
            int[] rel = {11, F, 6};
            BlockPos at = realNow(ctx, rel[0], rel[1], rel[2]);
            try {
                secretSpots(ctx, false, List.of(at));
                driven(ctx, true);
                check(armChain(ctx), "the route did not start");
                check(waitLanded(ctx, 14, 6, 60) != null, "#1 never warped him onto #2");
                long m = LogTap.mark();
                float cam = ctx.computeOnClient(mc -> mc.player.getViewYRot(1f));
                int heard = -1;
                double camMoved = 0;
                for (int i = 0; i < 60 && ctx.computeOnClient(mc -> mc.player.containerMenu == mc.player.inventoryMenu)
                        && !logHas(m, "await let go"); i++) {
                    if (heard < 0 && ctx.computeOnClient(mc -> HiddenChest1231Cases.looked(mc, at))) {
                        heard = i;
                    }
                    if (heard >= 0 && i == heard + 3) { // sent without waiting: setBlocks takes ticks of its own
                        ctx.runOnClient(mc -> {
                            var server = mc.getSingleplayerServer();
                            server.execute(() -> server.overworld().setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState()));
                        });
                    }
                    camMoved = Math.max(camMoved, Math.abs(net.minecraft.util.Mth.wrapDegrees(
                            ctx.computeOnClient(mc -> mc.player.getViewYRot(1f)) - cam)));
                    ctx.waitTick();
                }
                ctx.runOnClient(mc -> {
                    if (mc.player.containerMenu != mc.player.inventoryMenu) {
                        mc.player.closeContainer();
                    }
                });
                boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                println("hidden chest: heard a look at it " + heard + " tick(s) after the landing, camera moved "
                        + String.format(Locale.US, "%.2f", camMoved) + ", warped on " + warped);
                check(heard >= 0, "no look came within 30 degrees of the hidden chest, so it never showed");
                check(!logHas(m, "await let go"), "#2 let go of the chest");
                check(heard <= 2, "the look came " + heard + " ticks after the landing");
                check(camMoved < 0.5, "the camera turned by " + camMoved);
                check(logHas(m, "click sent: kind=chest"), "Secret Aura never clicked the chest");
                check(warped, "#2 never warped on after the chest");
            } finally {
                secretSpots(ctx, false, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                setBlocks(ctx, Map.of(rel, Blocks.AIR.defaultBlockState()));
                ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            }
        }

        /** The room database's chest or essence spots for the waits (an arena has none); null: the real ones. */
        private static void secretSpots(ClientGameTestContext ctx, boolean essence, List<BlockPos> spots) {
            ctx.runOnClient(mc -> {
                try {
                    dev.testkit.gametest.mod.Mod.setField("autosecret.SecretSpots", essence ? "essenceSpotsForTest" : "chestSpotsForTest", spots);
                } catch (AssertionError e) {
                    println("  (no hook for these spots: an older jar)");
                }
            });
        }

        /**
         * {@code 96-ar-1202-awaitfar} (arwarp20-1202; ar-startnode-confirm-1129: Water #2 stood 51 and 52 ticks for a second
         * secret 11 blocks off). The room's only secret spot is far from #2: under Auto Secret #2 lets go in about 10 ticks.
         * Control: the same await with a spot 3 blocks away keeps its 40 ticks.
         */
        static void awaitFar(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            writeChain(ctx);
            try {
                driven(ctx, true);
                long[] waited = new long[2];
                for (int pass = 0; pass < 2; pass++) {
                    stopRoute(ctx);
                    forgetRunMemory(ctx);
                    ctx.waitTicks(5);
                    // Far: 18 blocks off. Near: 4 to 5 blocks off, too far for an item to appear for him (itemLetGo's own rule).
                    itemSpot(ctx, pass == 0 ? 25 : 19, F, pass == 0 ? 24 : 6);
                    check(armChain(ctx), "pass " + pass + ": the route did not start");
                    check(waitLanded(ctx, 14, 6, 60) != null, "pass " + pass + ": #1 never warped him onto #2");
                    long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                    long m = LogTap.mark();
                    boolean warped = waitLanded(ctx, 14, 14, 120) != null;
                    waited[pass] = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                    println("awaitfar pass " + pass + ": let go " + logHas(m, "await let go") + ", #2 warped on " + warped
                            + " after " + waited[pass] + " tick(s)");
                    check(warped && logHas(m, "await let go"), "pass " + pass + ": #2's await never let go");
                }
                check(waited[0] <= 24, "no secret near the stand: #2 still waited " + waited[0] + " ticks (his log: 51, 52)");
                check(waited[1] <= 24, "a spot 4 blocks off with nothing in reach: #2 still waited " + waited[1] + " ticks");
            } finally {
                itemSpot(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /**
         * inv-full-route-1228: #2 awaits the item secret lying on its tile and his inventory has no room for it. Driven by
         * Auto Secret or run by hand, #2 must warp on within 30 ticks with the item still there; with one slot free it is
         * picked up and meets the await. Origin: waits for good ("being taken").
         */
        static void itemFull(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            clearItems(ctx);
            writeChain(ctx);
            List<String> bad = new ArrayList<>();
            try {
                for (String how : new String[]{"driven", "by hand", "one slot free"}) {
                    dropItem(ctx, 14, 6);
                    itemSpot(ctx, 14, F, 6);
                    int leave = "one slot free".equals(how) ? 1 : 0;
                    serverRun(ctx, (server, sp) -> {
                        var inv = sp.getInventory();
                        int left = leave;
                        for (int i = 35; i >= 0; i--) {
                            if (inv.getItem(i).isEmpty() && left-- <= 0) {
                                inv.setItem(i, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
                            }
                        }
                    });
                    ctx.waitTicks(5);
                    driven(ctx, !"by hand".equals(how));
                    forgetRunMemory(ctx);
                    check(armChain(ctx), how + ": the route did not start");
                    check(waitLanded(ctx, 14, 6, 60) != null, how + ": #1 never warped him onto #2");
                    long t0 = ctx.computeOnClient(mc -> mc.level.getGameTime());
                    long m = LogTap.mark();
                    boolean warped = waitLanded(ctx, 14, 14, 80) != null;
                    long waited = ctx.computeOnClient(mc -> mc.level.getGameTime()) - t0;
                    boolean picked = logHas(m, "item picked up by you");
                    for (String l : LogTap.since(m)) {
                        if (l.contains("await") || l.contains("picked up")) {
                            println("  " + l);
                        }
                    }
                    println("item-full " + how + ": warped on " + warped + " after " + waited + " tick(s), picked up " + picked);
                    if (!warped || waited > 30) {
                        bad.add(how + ": #2 did not warp on within 30 ticks (" + warped + ", " + waited + ")");
                    }
                    if (picked != (leave == 1)) {
                        bad.add(how + ": picked up " + picked + " with " + leave + " slot(s) free");
                    }
                    stopRoute(ctx);
                    clearItems(ctx);
                    serverRun(ctx, (server, sp) -> sp.getInventory().clearContent());
                    ctx.waitTicks(3);
                    giveHotbar(ctx);
                    ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                }
                check(bad.isEmpty(), String.join("; ", bad));
            } finally {
                itemSpot(ctx, null);
                driven(ctx, false);
                stopRoute(ctx);
                resetRoutes(ctx);
                clearItems(ctx);
                serverRun(ctx, (server, sp) -> sp.getInventory().clearContent());
                ctx.waitTicks(3);
                giveHotbar(ctx);
            }
        }

        /** Removes every loose item entity, so an item left by an earlier case (the shaft item) is not on the next one's stand. */
        private static void clearItems(ClientGameTestContext ctx) {
            serverRun(ctx, (server, sp) -> {
                List<net.minecraft.world.entity.Entity> gone = new ArrayList<>();
                for (var e : server.overworld().getAllEntities()) {
                    if (e instanceof net.minecraft.world.entity.item.ItemEntity) {
                        gone.add(e);
                    }
                }
                gone.forEach(net.minecraft.world.entity.Entity::discard);
            });
            ctx.waitTicks(2);
        }

        /** A plain secret item lying still at relative block (x, y, z), pickable at once. */
        private static void spawnItem(ClientGameTestContext ctx, int x, int y, int z) {
            BlockPos at = realNow(ctx, x, y, z);
            serverRun(ctx, (server, sp) -> {
                var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), at.getX() + 0.5, at.getY(),
                        at.getZ() + 0.5, secretDrop(net.minecraft.world.item.Items.PAPER));
                item.setNoPickUpDelay();
                item.setDeltaMovement(Vec3.ZERO);
                server.overworld().addFreshEntity(item);
            });
            ctx.waitTicks(3);
        }

        /** The room database's item secret spot for the executor's await (an arena has none); origin has no hook. */
        private static void itemSpot(ClientGameTestContext ctx, int x, int y, int z) {
            itemSpot(ctx, List.of(realNow(ctx, x, y, z)));
        }

        private static void itemSpot(ClientGameTestContext ctx, List<BlockPos> spots) {
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(EXECUTOR, "itemSecretsForTest", new Class<?>[]{List.class}, new Object[]{spots});
                } catch (Throwable e) {
                    println("  (no itemSecretsForTest hook: origin)");
                }
            });
        }

        private static void driven(ClientGameTestContext ctx, boolean on) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "autoSecretDrivesForTest",
                    new Class<?>[]{boolean.class}, new Object[]{on}));
        }

        /**
         * fullclear-1016 run 010 (Museum): Secret Aura took the last room's skull as the map's warp left it, 9 ticks before
         * the start node armed, and START_LOOKBACK counted it for #1's await - 50 blocks away - so the route left the chest
         * beside #1 behind. A chest clicked 16 blocks from the start node a few ticks before it arms must not meet its
         * await; the chest beside it, clicked after, must. Main: met by the far chest at once.
         */
        static void farBeforeStart(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            Map<int[], BlockState> put = new LinkedHashMap<>();
            put.put(new int[]{22, F, 22}, Blocks.CHEST.defaultBlockState());
            put.put(new int[]{8, F, 7}, Blocks.CHEST.defaultBlockState());
            setBlocks(ctx, put);
            JsonObject a = ew(6, 6, 14, 6, true);
            a.addProperty("awaitEnabled", true);
            a.addProperty("await", "SECRET");
            a.addProperty("amount", 1);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(a, ew(14, 6, 14, 14, false)));
            waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
            try {
                tpRel(ctx, 21.5, 21.5, 0f, 30f);
                ctx.waitTicks(5);
                long m = LogTap.mark();
                rightClick(ctx, 22, F, 22, Direction.UP);
                ctx.runOnClient(mc -> mc.player.closeContainer());
                tpRel(ctx, 6.5, 6.5, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
                boolean started = waitFor(ctx, 40, () -> logHas(m, "Started \""));
                ctx.waitTicks(20);
                boolean metEarly = logHas(m, "secrets met");
                boolean notIts = logHas(m, "not its");
                long m2 = LogTap.mark();
                rightClick(ctx, 8, F, 7, Direction.UP);
                ctx.runOnClient(mc -> mc.player.closeContainer());
                boolean metNear = waitFor(ctx, 40, () -> logHas(m2, "secrets met"));
                stopRoute(ctx);
                for (String l : LogTap.since(m)) {
                    if (l.contains("await") || l.contains("Started")) {
                        println("  " + l);
                    }
                }
                println("farstart: started " + started + ", met by the far chest " + metEarly + ", \"not its\" " + notIts
                        + ", met by the chest beside it " + metNear);
                check(started, "the start node never armed");
                check(!metEarly, "a chest clicked 16 blocks from the start node before it armed met its await");
                check(notIts, "no \"not its\" line - the far click never reached the lookback, so this proves nothing");
                check(metNear, "the chest beside the start node, clicked after it armed, did not meet the await");
            } finally {
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /**
         * fullclear-1016 run 019 (his Doors #13 hop 3): the server refused a warp (its ray stopped at a jungle log the
         * client's did not meet) and the route waited the 61-tick landing timeout off every ring until Route Stall. Built
         * here: a stone on the warp's line that only the SERVER has (the client's copy is set back to air), taken away a
         * tick after the use. Main: no landing for 61 ticks. Fixed: aimed again and sent once more a round trip later.
         */
        static void refusedWarp(ClientGameTestContext ctx, boolean recorded) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            long w = LogTap.mark();
            // 96-ar-1129-refused-nolanding: the node keeps no landing (his 11-29 Water #2), so there is nothing to aim at
            // again; until ac-tick-audit-1129pm such a warp was never retried and waited the landing timeout.
            JsonObject node = ew(6, 20, 14, 20, true);
            if (!recorded) {
                node.remove("landing");
            }
            writeRoute(ctx, List.of(node));
            waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
            BlockPos ghost = realNow(ctx, 10, F, 20);
            try {
                ghostColumn(ctx, ghost, true);
                long m = LogTap.mark();
                tpRel(ctx, 6.5, 20.5, relYawTo(6, 20, 14, 20), pitchTo(6, 20, 14, 20));
                boolean acted = waitFor(ctx, 40, () -> logHas(m, "ETHERWARP acted"));
                waitFor(ctx, 10, () -> logHas(m, "etherwarp refused"));
                ghostColumn(ctx, ghost, false);
                boolean landed = waitLanded(ctx, 14, 20, 40) != null;
                // The block its saved look meets is what a node with no landing is aimed at again (routeaim-1223).
                boolean retried = logHas(m, "refused it; aimed again");
                boolean refused = logHas(m, "etherwarp refused");
                boolean timedOut = logHas(m, "no landing after");
                stopRoute(ctx);
                for (String l : LogTap.since(m)) {
                    if (l.contains("Etherwarp") || l.contains("refused") || l.contains("ETHERWARP")) {
                        println("  " + l);
                    }
                }
                println("refused: acted " + acted + ", the server refused it " + refused + ", aimed again " + retried
                        + ", landed " + landed + ", timed out " + timedOut);
                check(acted, "the etherwarp node never sent its warp");
                check(refused, "the server did not refuse the first warp - the case it is about never happened");
                check(retried && landed, "after the refused warp it never went again and landed (retried " + retried
                        + ", landed " + landed + ")");
                check(!timedOut, "it waited out the 61-tick landing timeout");
            } finally {
                ghostColumn(ctx, ghost, false);
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        /** A stone column at {@code at} that only the server has, or gone. Three high, so no warp lands on it either: the
         *  server's ray stops in a column with no room on top. */
        private static void ghostColumn(ClientGameTestContext ctx, BlockPos at, boolean there) {
            serverRun(ctx, (server, sp) -> {
                for (int dy = 0; dy < 3; dy++) {
                    server.overworld().setBlockAndUpdate(at.above(dy), (there ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                }
            });
            if (there) {
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> {
                    for (int dy = 0; dy < 3; dy++) {
                        mc.level.setBlock(at.above(dy), Blocks.AIR.defaultBlockState(), 3);
                    }
                });
                ctx.waitTicks(1);
            }
        }

        /**
         * routeaim-1223: the server refuses an etherwarp node's warp and all four resends (two at its answers, two on the clock) ({@link #refusedWarp}'s column). It
         * waited out the landing timeout and then held until his left click. Now a way onto (14,20) that does not start with
         * the refused warp is planned from where he stands and flown. The column goes once that way is planned: it stands in
         * the lines to the blocks round (14,20) too, and gone sooner the refused warp itself may be planned again.
         */
        static void refusedForGood(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            writeRoute(ctx, List.of(ew(6, 20, 14, 20, true)));
            BlockPos ghost = realNow(ctx, 10, F, 20);
            try {
                ghostColumn(ctx, ghost, true);
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 6.5, 20.5, relYawTo(6, 20, 14, 20), pitchTo(6, 20, 14, 20));
                check(waitFor(ctx, 160, () -> logHas(m, "new warp(s) from here instead")),
                        "the refused node's way was not planned again");
                check(LogTap.since(m).stream().filter(l -> l.contains("etherwarp refused")).count() == 5,
                        "premise: the server did not refuse the warp and its four resends");
                ghostColumn(ctx, ghost, false);
                long t0 = serverTime(ctx);
                Vec3 landed = waitLanded(ctx, 14, 20, 120);
                long took = serverTime(ctx) - t0;
                int uses = useTicks(stopSampling(ctx)).size();
                for (String l : LogTap.since(m)) {
                    if (l.contains("Etherwarp") || l.contains("refused") || l.contains("ETHERWARP")) {
                        println("  " + l);
                    }
                }
                println("ewplan-refused: landed " + landed + " ~" + took + " tick(s) after the fifth refusal, " + uses + " use(s)");
                check(logHas(m, " times, no landing") && logHas(m, "planning the rest of node #1's way again"),
                        "the refused node's way was not planned again");
                check(landed != null && took <= 40, "he did not reach (14,20) within 40 ticks of the fifth refusal (at "
                        + relPos(ctx) + ", ~" + took + " ticks)");
                check(uses == 7, uses + " uses, want 5 refused ones and a new way of 2 warps");
            } finally {
                ghostColumn(ctx, ghost, false);
                stopRoute(ctx);
                resetRoutes(ctx);
            }
        }

        static void landPickup(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            writeChain(ctx);
            try {
                // ---- 1: a teammate takes the item on #2's tile as #1 lands him there: #2 must still wait ----
                dropItem(ctx, 14, 6);
                setOrder(ctx, dev.testkit.harness.HypixelOrder.Mode.OTHER);
                long m1 = LogTap.mark();
                check(armChain(ctx), "run 1 did not start");
                Vec3 landed1 = waitLanded(ctx, 14, 6, 60);
                ctx.waitTicks(40);
                boolean met1 = logHas(m1, "secrets met");
                boolean warped1 = waitLanded(ctx, 14, 14, 1) != null;
                int taken1 = dev.testkit.harness.HypixelOrder.taken;
                stopRoute(ctx);
                println("landpickup run 1 (a teammate's pickup on the landing): landed on #2 " + (landed1 != null)
                        + ", items taken " + taken1 + ", #2's await met " + met1 + ", warped on " + warped1);
                check(landed1 != null, "run 1: #1 never landed him on #2");
                check(taken1 >= 1, "run 1: no item was taken as he landed - the run proves nothing");
                check(!met1 && !warped1, "a teammate's pickup as he landed met #2's await");

                // ---- 2: HE takes it as he lands, in Hypixel's order: #2's await is met and it warps on ----
                dropItem(ctx, 14, 6);
                setOrder(ctx, dev.testkit.harness.HypixelOrder.Mode.SELF);
                long m2 = LogTap.mark();
                check(armChain(ctx), "run 2 did not start");
                boolean landed2 = waitLanded(ctx, 14, 6, 60) != null;
                boolean warped2 = waitLanded(ctx, 14, 14, 60) != null;
                int taken2 = dev.testkit.harness.HypixelOrder.taken;
                int iPick = logIndex(m2, "item picked up by you");
                int iLand = logIndex(m2, "Landed in node #2");
                // A skip's own lines ("left click skipped the await", "your left click taken from vanilla", "the left
                // click held ... is used now"), not the bare words: since mod 0c85c603 (2026-10-19) every "secret wait
                // start" line ends "a left click skips it", and run 2's #2 logs one even when its await is met at once.
                boolean skipped = logHas(m2, "skipped the await") || logHas(m2, "your left click taken")
                        || logHas(m2, "is used now");
                stopRoute(ctx);
                println("landpickup run 2 (his pickup on the landing, Hypixel's order): landed on #2 " + landed2
                        + ", items taken " + taken2 + ", pickup line #" + iPick + " vs landing line #" + iLand
                        + ", #2 warped on " + warped2);
                for (String l : LogTap.since(m2)) {
                    if (l.contains("await") || l.contains("Landed") || l.contains("picked up")) {
                        println("  " + l);
                    }
                }
                check(landed2 && taken2 >= 1 && iPick >= 0, "run 2: the pickup on the landing never reached the mod - "
                        + "the run proves nothing");
                check(iLand >= 0 && iPick < iLand, "run 2: the pickup was handled after the landing, not in Hypixel's "
                        + "order - the run proves nothing");
                check(!skipped, "run 2: something clicked");
                check(warped2, "#2 never warped: the item he picked up as he landed on it (handled before the landing, "
                        + "as on Hypixel) was not counted for its await");
            } finally {
                ctx.runOnClient(mc -> dev.testkit.harness.HypixelOrder.reset());
                stopRoute(ctx);
            }
        }

        static void earlySkip(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            writeChain(ctx);
            // ---- control: no click, #2 waits on its await ----
            long m0 = LogTap.mark();
            check(armChain(ctx), "control did not start");
            boolean landed0 = waitLanded(ctx, 14, 6, 60) != null;
            ctx.waitTicks(30);
            boolean warped0 = waitLanded(ctx, 14, 14, 1) != null;
            boolean running0 = running(ctx);
            stopRoute(ctx);
            println("earlyskip control: landed on #2 " + landed0 + ", still waiting " + running0 + ", warped on " + warped0);
            check(landed0 && running0 && !warped0 && !logHas(m0, "secrets met"),
                    "control: #2 did not sit waiting on its await with no secret - the click below would prove nothing");

            // ---- his left click while #1's warp is in flight (250 ms more round trip, so the flight is ~6 ticks) ----
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(250));
            try {
                long m = LogTap.mark();
                check(armChain(ctx), "the route did not start under latency");
                boolean acted = waitFor(ctx, 40, () -> logHas(m, "Node #1 ETHERWARP acted"));
                check(acted, "#1 never sent its warp");
                boolean before = waitLanded(ctx, 14, 6, 0) == null;
                leftClick(ctx, 2);
                boolean inFlight = before && waitLanded(ctx, 14, 6, 0) == null && !logHas(m, "Landed in node #2");
                boolean warped = waitLanded(ctx, 14, 14, 80) != null;
                println("earlyskip: clicked while #1's warp was in flight " + inFlight + ", #2 warped on " + warped
                        + ", held line " + logHas(m, "held for the next node's await") + ", skip line "
                        + logHas(m, "left click (made while the route warped you here) skipped"));
                check(inFlight, "the warp landed before the click was made - the click was not made in flight, so "
                        + "this run proves nothing");
                check(warped, "a left click made while the warp onto #2 was in flight did not skip #2's await");
            } finally {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                ctx.waitTicks(20);
                stopRoute(ctx);
            }
        }

        static void mimicSkip(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            giveSlot(ctx, 4, "BAT_WAND");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            // A plain trapped chest (not the sim's mimic): Kill Mimic uses the Spirit Sceptre until its 5 s run out.
            setBlocks(ctx, Map.of(new int[]{8, F, 7}, Blocks.TRAPPED_CHEST.defaultBlockState()));
            JsonObject w = ew(6, 6, 14, 6, true);
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            long wl = LogTap.mark();
            writeRoute(ctx, List.of(w));
            waitFor(ctx, 100, () -> logHas(wl, "Loaded 1 route"));
            setArEnum(ctx, "setKillMimic", "KillMimic", "SPIRIT_SCEPTRE");
            try {
                check(arm(ctx, 6, 6, relYawTo(6, 6, 14, 6), 80f), "the await route did not start");
                ctx.waitTicks(10);
                long m = LogTap.mark();
                rightClick(ctx, 8, F, 7, Direction.UP);
                ctx.runOnClient(mc -> mc.player.closeContainer());
                boolean using = waitFor(ctx, 40, () -> logHas(m, "Spirit Sceptre used straight down"));
                check(logHas(m, "watching for its mimic") && using,
                        "Kill Mimic never started using the Spirit Sceptre - the click below would prove nothing");
                check(!logHas(m, "secrets met") && waitLanded(ctx, 14, 6, 0) == null,
                        "the node fired before any click - the trapped chest met its await");
                long m2 = LogTap.mark();
                leftClick(ctx, 2);
                boolean warped = waitLanded(ctx, 14, 6, 30) != null;
                boolean mimicStillOn = !logHas(m2, "Kill Mimic done");
                println("mimicskip: Kill Mimic using " + using + "; after his left click the node warped " + warped
                        + " (skip line " + logHas(m2, "left click skipped the await") + "), Kill Mimic still working "
                        + mimicStillOn);
                check(warped, "a left click while Kill Mimic worked did not skip the waiting node within 30 ticks");
            } finally {
                setArEnum(ctx, "setKillMimic", "KillMimic", "OFF");
                stopRoute(ctx);
                // Kill Mimic outlives the route: let it finish (5 s at most) before the next case.
                long md = LogTap.mark();
                waitFor(ctx, 120, () -> logHas(md, "Kill Mimic done") || !ctx.computeOnClient(mc -> (Boolean)
                        ModUnderTest.staticCall("com.killer560.hub.autoroutes.MimicKiller", "isBusy")));
                giveSlot(ctx, 4, null);
            }
        }

        /** One run of {@link #warpAfterClick}: arm #1, then {@code act}; ticks from the act to his landing on (14,6). */
        private record ClickRun(boolean started, boolean acted, int landTick, double travelled, int dropped,
                                boolean turnedFirst, int actedAfterFiring, String actedLine, String landedLine) {
        }

        private static ClickRun clickRun(ClientGameTestContext ctx, int slot, Runnable act) {
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(slot));
            ctx.waitTicks(3);
            long a = LogTap.mark();
            // Pitch 80: the look the server hears while #1 waits meets the floor, as Secret Aura's turn to a chest meets
            // the chest.
            boolean started = arm(ctx, 6, 6, relYawTo(6, 6, 14, 6), 80f);
            ctx.waitTicks(10);
            boolean waiting = !logHas(a, "secrets met") && waitLanded(ctx, 14, 6, 0) == null;
            Vec3 from = relPos(ctx);
            int dropsBefore = dev.testkit.harness.HypixelUseAfterClick.dropped;
            long m = LogTap.mark();
            act.run();
            int landTick = -1;
            Vec3 at = null;
            for (int t = 0; t <= 30; t++) {
                // One look per tick: waitLanded(.., 0) looks now without waiting.
                at = waitLanded(ctx, 14, 6, 0);
                if (at != null) {
                    landTick = t;
                    break;
                }
                ctx.waitTicks(1);
            }
            String acted = null;
            String landed = null;
            for (String l : LogTap.since(m)) {
                if (acted == null && l.contains("Node #1 ETHERWARP acted")) {
                    acted = l;
                }
                if (landed == null && l.contains("Etherwarp: landed")) {
                    landed = l;
                }
            }
            int after = -1;
            if (acted != null) {
                java.util.regex.Matcher am = java.util.regex.Pattern.compile("acted (\\d+) tick\\(s\\) after firing").matcher(acted);
                if (am.find()) {
                    after = Integer.parseInt(am.group(1));
                }
            }
            ClickRun r = new ClickRun(started && waiting, acted != null, landTick,
                    at == null ? relPos(ctx).distanceTo(from) : at.distanceTo(from),
                    dev.testkit.harness.HypixelUseAfterClick.dropped - dropsBefore,
                    logHas(m, "turning to the use's look first"), after, acted, landed);
            stopRoute(ctx);
            return r;
        }

        /** A right click on (8, F, 7) - the lever - through the game mode, as Secret Aura or his own click sends it. */
        private static void clickLever(Minecraft mc) {
            BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 7);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5), Direction.UP,
                            pos, false));
        }

        /** Ticks (0 = the first look) until he stands on relative (x, z), at most {@code max}; -1 when never. */
        private static int ticksToLand(ClientGameTestContext ctx, int x, int z, int max) {
            for (int t = 0; t <= max; t++) {
                if (waitLanded(ctx, x, z, 0) != null) {
                    return t;
                }
                ctx.waitTicks(1);
            }
            return -1;
        }

        /**
         * killer560, 2026-10-15: "I need it etherwarping out as fast as possible. Preferably the next tick ... when I
         * manually do it I can click a chest and warp the next tick." His real run (Mod Only Test, 2026-10-14 17:22-17:29):
         * six warps a tick after a chest or lever click with the AOTV held did nothing. The cause is Hypixel's 1.8 server
         * pairing a bare use with the unpaired block click when its ray along the look it last HEARD meets a block
         * ({@link dev.testkit.harness.HypixelUseAfterClick}); the old jar sent the use in the tick it turned to the warp.
         * <p>
         * Controls: a left-click skip lands; a lever clicked with an empty hand lands; a raw use a tick after a click,
         * the body not turned (the look the server heard meets the floor), is ignored (the rule is live here). Human: the
         * lever clicked by hand looking at it, the next tick he looks at the warp's block and sneaks, the tick after he
         * right-clicks - it must land. The case: the lever clicked with the AOTV held while #1 waits (the heard look
         * meets the floor) - the warp must go the NEXT tick (acted 1 tick after firing) and land with nothing ignored.
         * Item: #1 met by an item he picks up (no click) - the warp goes and lands with nothing ignored and no turn.
         */
        static void warpAfterClick(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            setBlocks(ctx, Map.of(new int[]{8, F, 7}, Blocks.LEVER.defaultBlockState().setValue(
                    net.minecraft.world.level.block.LeverBlock.FACE,
                    net.minecraft.world.level.block.state.properties.AttachFace.FLOOR)));
            JsonObject w = ew(6, 6, 14, 6, true);
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            long wl = LogTap.mark();
            writeRoute(ctx, List.of(w));
            waitFor(ctx, 100, () -> logHas(wl, "Loaded 1 route"));
            ctx.runOnClient(mc -> {
                dev.testkit.harness.HypixelUseAfterClick.reset();
                dev.testkit.harness.HypixelUseAfterClick.enabled = true;
            });
            try {
                ClickRun skip = clickRun(ctx, 0, () -> leftClick(ctx, 2));
                ClickRun swap = clickRun(ctx, 3, () -> ctx.runOnClient(ArMainServerCases::clickLever));
                ClickRun same = clickRun(ctx, 0, () -> ctx.runOnClient(ArMainServerCases::clickLever));
                forgetChestClicks(ctx);
                ClickRun item = clickRun(ctx, 0, () -> serverRun(ctx, (server, sp) -> {
                    var drop = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), sp.getX(), sp.getY(),
                            sp.getZ(), secretDrop(net.minecraft.world.item.Items.PAPER));
                    drop.setNoPickUpDelay();
                    drop.setDeltaMovement(Vec3.ZERO);
                    server.overworld().addFreshEntity(drop);
                }));
                int clicks = dev.testkit.harness.HypixelUseAfterClick.clicks;
                for (var e : List.of(Map.entry("left-click skip, AOTV held", skip),
                        Map.entry("lever clicked with an empty hand", swap), Map.entry("lever clicked with the AOTV held", same),
                        Map.entry("item picked up, no click", item))) {
                    ClickRun r = e.getValue();
                    println(String.format(Locale.US, "warpafterclick %s: started+waiting %s, warp sent %s (%d tick(s) after "
                                    + "firing), landed %s tick(s) after the act, traveled %.2f, uses ignored %d, turned-first "
                                    + "line %s", e.getKey(), r.started(), r.acted(), r.actedAfterFiring(),
                            r.landTick() < 0 ? "never (30)" : String.valueOf(r.landTick()), r.travelled(), r.dropped(),
                            r.turnedFirst()));
                    println("  " + r.actedLine());
                    println("  " + r.landedLine());
                }
                // ---- raw control and the human stream: no route (off its ring), from (6, 4) to (14, 4) ----
                stopRoute(ctx);
                RawHuman rh = rawAndHuman(ctx);
                println("warpafterclick: block clicks the hook saw " + clicks + "; last ignored: "
                        + dev.testkit.harness.HypixelUseAfterClick.lastDrop);
                check(skip.started() && swap.started() && same.started() && item.started(),
                        "a run did not start waiting on #1's await");
                check(clicks >= 2, "the hook saw " + clicks + " block click(s) - the lever runs prove nothing");
                check(rh.rawDropped() >= 1 && rh.rawMoved() < 1.0, "control: a raw use a tick after a block click, under a "
                        + "heard look that meets the floor, was not ignored (ignored " + rh.rawDropped() + ", moved "
                        + String.format(Locale.US, "%.2f", rh.rawMoved()) + ") - the rule is not live, so nothing here "
                        + "proves anything");
                check(skip.landTick() >= 0 && skip.dropped() == 0, "control: a left-click skip did not land (or the hook "
                        + "ignored its use)");
                check(swap.landTick() >= 0 && swap.dropped() == 0, "control: a lever clicked with an empty hand did not land");
                check(rh.humanLand() >= 0 && rh.humanDropped() == 0, "human: click the lever, look at the warp's block and "
                        + "sneak, right-click - did not land (ignored " + rh.humanDropped() + ")");
                check(same.acted(), "#1 never sent its warp after the lever click");
                check(same.dropped() == 0 && same.landTick() >= 0 && same.travelled() > 7.5,
                        "the warp after a lever click made with the AOTV held was ignored or did not land (landed "
                                + same.landTick() + ", traveled " + String.format(Locale.US, "%.2f", same.travelled())
                                + ", uses ignored " + same.dropped() + ")");
                // A warp goes no sooner than RouteExecutor.CLICK_TO_WARP_TICKS after a block click made with the same item
                // (mod c81e0cf0, 2026-10-19: 2; arwrong-1118: 3). On Hypixel 45 of 69 warps one tick after such a click got
                // no teleport, and his 2026-11-18 routes had 15 of 74 refused two ticks after, 30 of 30 landing at three.
                // So the third tick end after the click is the first one Hypixel reliably takes: sooner is the refusal. The click
                // leaves a tick before the node fires, so the click gap alone is 2 ticks after firing. But the warp's sneak goes
                // out IN the firing tick (a sneaking player cannot click his secret), and a warp cast within 2 ticks of its sneak
                // needs a look that lands from both eyes or waits one tick (mod 814beef0a, standeye-ar-1123: Hypixel cast such
                // warps from the standing eye and landed a block or two past). This 8-block warp has no such look, so the
                // first send is 3 after firing; 2 would be the standing-eye cast, 4 or later a wasted tick (arwarpclick-1125).
                // tl1127-await-confirm: when the click meets the await, the mod sends the warp's sneak in the click's own tick
                // (behind the click), so on the click-gap tick (2 after firing) the sneak is already 3 ticks old: the first
                // allowed tick is then 2 after firing, not 3.
                int want = logHas(wl, "the warp's sneak goes out in this tick") ? 2 : 3;
                check(same.actedAfterFiring() == want,
                        "the warp after the lever click went " + same.actedAfterFiring()
                        + " tick(s) after firing - it must go on the first tick both the click gap and the sneak age allow (" + want + " after firing)");
                check(item.acted() && item.dropped() == 0 && item.landTick() >= 0 && !item.turnedFirst(),
                        "the warp after an item pickup did not go and land at once (landed " + item.landTick()
                                + ", ignored " + item.dropped() + ", turned first " + item.turnedFirst() + ")");
            } finally {
                ctx.runOnClient(mc -> dev.testkit.harness.HypixelUseAfterClick.reset());
                ctx.getInput().releaseKey(options -> options.keyShift);
                stopRoute(ctx);
            }
        }

        /**
         * Secret Aura clicks the lever a warp node waits for with the Dungeon Breaker, not with the Aspect of the Void he holds:
         * Hypixel often ignores a use two ticks after a block click made with the same item, so a warp behind such a click waits
         * for the third tick. Behind another item's it goes on the second, and lands.
         */
        static void clickItem(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes and Secret Aura are cheat-build features";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            setBlocks(ctx, Map.of(new int[]{8, F, 7}, floorLever()));
            // Two ticks after the click the server may not have the sneak yet, so the warp needs a look that lands from the
            // standing and the crouched eye alike: the front of a stone on the floor gives one, the flat floor 8 blocks away none.
            setBlocks(ctx, Map.of(new int[]{14, F, 6}, Blocks.STONE.defaultBlockState()));
            JsonObject w = ew(6, 6, 14, 6, true);
            w.addProperty("pitch", 7f);
            w.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 14.5, F + 1.05, 6.5));
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            long wl = LogTap.mark();
            writeRoute(ctx, List.of(w));
            check(waitFor(ctx, 100, () -> logHas(wl, "Loaded 1 route")), "the route never loaded");
            landUp = 1;
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                        new Class<?>[]{String.class}, new Object[]{"testkit clickitem"});
                dev.testkit.harness.HypixelUseAfterClick.reset();
                dev.testkit.harness.HypixelUseAfterClick.enabled = true;
            });
            try {
                long m = LogTap.mark();
                startSampling(ctx);
                ClickRun r = clickRun(ctx, 0, () -> ArAuraAwaitCases.auraOn(ctx));
                List<Sample> s = stopSampling(ctx);
                int clicks = dev.testkit.harness.HypixelUseAfterClick.clicks;
                int click = -1;
                int use = -1;
                for (Sample x : s) {
                    if (click < 0 && x.out().contains("use_item_on")) {
                        click = x.tick();
                    } else if (click >= 0 && use < 0 && x.out().contains("use_item")) {
                        use = x.tick();
                    }
                }
                String sent = null;
                for (String l : LogTap.since(m)) {
                    if (sent == null && l.contains("[SecretAura] click sent: kind=lever")) {
                        sent = l;
                    }
                }
                println("clickitem: " + sent);
                println(String.format(Locale.US, "clickitem: click tick %d, warp's use tick %d, landed %s tick(s) after the aura went on, "
                        + "traveled %.2f, uses ignored %d of %d stored click(s)", click, use, r.landTick(), r.travelled(), r.dropped(), clicks));
                check(r.started(), "the route did not start waiting on #1's await");
                check(click >= 0 && sent != null && leverOn(ctx, 8, F, 7), "Secret Aura never flipped the lever: nothing measured");
                check(r.landTick() >= 0 && r.travelled() > 7.5 && r.dropped() == 0, "the warp behind the click did not land (landed "
                        + r.landTick() + ", uses ignored " + r.dropped() + ")");
                check(sent.contains("Dungeon Breaker") || sent.contains("DUNGEONBREAKER"),
                        "the lever was not clicked with the Dungeon Breaker: " + sent);
                check(use - click == 2, "the warp went " + (use - click) + " ticks after the click (2 with another item in the hand)");
            } finally {
                landUp = 0;
                setBlocks(ctx, Map.of(new int[]{14, F, 6}, Blocks.AIR.defaultBlockState()));
                ArAuraAwaitCases.auraOff(ctx);
                ctx.runOnClient(mc -> dev.testkit.harness.HypixelUseAfterClick.reset());
                stopRoute(ctx);
            }
        }

        private record RawHuman(int rawDropped, double rawMoved, int humanDropped, int humanLand) {
        }

        /** The raw control and the human stream, from (6, 4) - outside #1's ring - to (14, 4). */
        private static RawHuman rawAndHuman(ClientGameTestContext ctx) {
            float yawTo = relYawTo(6, 4, 14, 4);
            float pitchTo = pitchTo(6, 4, 14, 4);
            // Raw: sneaking, the heard look on the floor, a block click 7 blocks east (out of the server's reach, so
            // nothing answers it, but stored), and the next tick a use packet aimed at the warp with the body NOT turned.
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            tpRel(ctx, 6.5, 4.5, yawTo, 80f);
            ctx.getInput().holdKey(options -> options.keyShift);
            ctx.waitTicks(5);
            int d0 = dev.testkit.harness.HypixelUseAfterClick.dropped;
            Vec3 from = relPos(ctx);
            ctx.runOnClient(mc -> {
                BlockPos far = mc.player.blockPosition().offset(7, -1, 0);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(far), Direction.UP, far, false));
            });
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> {
                // The use packet carries the warp's look; the body (what the movement packets report) stays on the floor -
                // the old jar's use, sent in the tick it turned.
                float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{
                        ModUnderTest.staticCall(FRAME, "current").getClass(), float.class},
                        new Object[]{ModUnderTest.staticCall(FRAME, "current"), yawTo});
                float keepYaw = mc.player.getYRot();
                float keepPitch = mc.player.getXRot();
                mc.player.setYRot(keepYaw + net.minecraft.util.Mth.wrapDegrees(yaw - keepYaw));
                mc.player.setXRot(pitchTo);
                mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                mc.player.setYRot(keepYaw);
                mc.player.setXRot(keepPitch);
            });
            ctx.waitTicks(20);
            int rawDropped = dev.testkit.harness.HypixelUseAfterClick.dropped - d0;
            double rawMoved = relPos(ctx).distanceTo(from);
            ctx.getInput().releaseKey(options -> options.keyShift);
            // Human: not sneaking, looking at the lever, click it; next tick look at the warp's block and sneak; the tick
            // after, a real right click (vanilla's startUseItem).
            tpRel(ctx, 6.5, 4.5, yawTo, 80f);
            ctx.waitTicks(5);
            int d1 = dev.testkit.harness.HypixelUseAfterClick.dropped;
            ctx.runOnClient(mc -> {
                BlockPos lever = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 7);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 c = new Vec3(lever.getX() + 0.5, lever.getY() + 0.1, lever.getZ() + 0.5);
                double dx = c.x - eye.x;
                double dy = c.y - eye.y;
                double dz = c.z - eye.z;
                mc.player.setYRot((float) -Math.toDegrees(Math.atan2(dx, dz)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(2);
            ctx.runOnClient(ArMainServerCases::clickLever);
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> {
                float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{
                        ModUnderTest.staticCall(FRAME, "current").getClass(), float.class},
                        new Object[]{ModUnderTest.staticCall(FRAME, "current"), yawTo});
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
                mc.player.setXRot(pitchTo);
            });
            ctx.getInput().holdKey(options -> options.keyShift);
            ctx.waitTicks(1);
            ctx.getInput().pressKey(options -> options.keyUse);
            int humanLand = ticksToLand(ctx, 14, 4, 20);
            int humanDropped = dev.testkit.harness.HypixelUseAfterClick.dropped - d1;
            ctx.getInput().releaseKey(options -> options.keyShift);
            println(String.format(Locale.US, "warpafterclick raw use a tick after a click, body not turned: ignored %d, moved "
                    + "%.2f; human (click, look + sneak, right click): landed %s tick(s) after the click, ignored %d", rawDropped,
                    rawMoved, humanLand < 0 ? "never (20)" : String.valueOf(humanLand), humanDropped));
            return new RawHuman(rawDropped, rawMoved, humanDropped, humanLand);
        }

        /** One run of {@link #puzzleWarpAfterClick}. */
        private record PuzzleRun(boolean sneaking, int sentTick, int landTick, double travelled, int dropped, int clicks,
                                 boolean held) {
        }

        /** How the click before the use is made. */
        private enum PuzzleClick { NONE, EMPTY_HAND_THEN_SWAP, SAME_ITEM, SAME_ITEM_RAW_USE }

        private static PuzzleRun puzzleRun(ClientGameTestContext ctx, PuzzleClick kind) {
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            // Looking at the floor (pitch 80): the look the server hears meets a block, as Secret Aura's turn to a chest does.
            tpRel(ctx, 6.5, 6.5, relYawTo(6, 6, 14, 6), 80f);
            boolean sneaking = waitFor(ctx, 30, () -> ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift()));
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.HypixelUseAfterClick.reset();
                dev.testkit.harness.HypixelUseAfterClick.enabled = true;
            });
            Vec3 from = relPos(ctx);
            long m = LogTap.mark();
            // The floor 7 blocks east: past the server's reach for a block click, so no block or ability answers it (a lever
            // would not do - sneaking, as the warp needs, a click on it is an AOTV use-on-block and warps him itself), but
            // inside the 8 blocks a 1.8 server stores a click from; its handler is entered first, where the hook stores it,
            // and the click goes through the game mode, where the mod's own packet tap takes it (as ClickPrimer's does).
            Runnable click = () -> {
                Minecraft mc = Minecraft.getInstance();
                BlockPos far = mc.player.blockPosition().offset(7, -1, 0);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(far), Direction.UP, far, false));
            };
            int sent = -1;
            for (int t = 0; t <= 30 && sent < 0; t++) {
                final int tick = t;
                // The use is what an Auto Puzzles auto calls every tick until it answers true; a false is "nothing sent".
                boolean sentNow = ctx.computeOnClient(mc -> {
                    if (tick == 0) {
                        switch (kind) {
                            case SAME_ITEM, SAME_ITEM_RAW_USE -> click.run();
                            case EMPTY_HAND_THEN_SWAP -> {
                                mc.player.getInventory().setSelectedSlot(3);
                                click.run();
                                mc.player.getInventory().setSelectedSlot(0);
                            }
                            default -> {
                            }
                        }
                    }
                    float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{
                            ModUnderTest.staticCall(FRAME, "current").getClass(), float.class},
                            new Object[]{ModUnderTest.staticCall(FRAME, "current"), relYawTo(6, 6, 14, 6)});
                    float pitch = pitchTo(6, 6, 14, 6);
                    if (kind == PuzzleClick.SAME_ITEM_RAW_USE) {
                        if (tick == 0) {
                            return false; // the raw use goes a tick after the click, as the old jar's did
                        }
                        // The use packet carries the warp's look; the body stays on the floor (the old jar's use).
                        float keepYaw = mc.player.getYRot();
                        float keepPitch = mc.player.getXRot();
                        mc.player.setYRot(keepYaw + net.minecraft.util.Mth.wrapDegrees(yaw - keepYaw));
                        mc.player.setXRot(pitch);
                        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                        mc.player.setYRot(keepYaw);
                        mc.player.setXRot(keepPitch);
                        return true;
                    }
                    return (Boolean) ModUnderTest.staticCall("com.killer560.hub.autopuzzles.AutoPuzzleUtil", "useItemRotated",
                            new Class<?>[]{Minecraft.class, net.minecraft.client.player.LocalPlayer.class, float.class, float.class},
                            new Object[]{mc, mc.player, yaw, pitch});
                });
                if (sentNow) {
                    sent = t;
                } else {
                    ctx.waitTicks(1);
                }
            }
            int land = -1;
            for (int t = 0; t <= 20; t++) {
                if (waitLanded(ctx, 14, 6, 0) != null) {
                    land = t;
                    break;
                }
                ctx.waitTicks(1);
            }
            double travelled = relPos(ctx).distanceTo(from);
            PuzzleRun r = new PuzzleRun(sneaking, sent, land, travelled, dev.testkit.harness.HypixelUseAfterClick.dropped,
                    dev.testkit.harness.HypixelUseAfterClick.clicks, logHas(m, "turning to the use's look first"));
            ctx.runOnClient(mc -> dev.testkit.harness.HypixelUseAfterClick.reset());
            return r;
        }

        /**
         * Every Auto Puzzles auto that etherwarps or shoots (Ice Fill, Tic Tac Toe, Boulder, Water Board, Teleport Maze, the
         * blaze / beams / ice path shots, Auto Debuff) sends its item use through {@code AutoPuzzleUtil.useItemRotated}, whose
         * callers treat false as "nothing was sent" and ask again next tick. Hypixel's 1.8 server takes a bare use as an
         * unpaired block click's second half when its ray along the look it last HEARD meets a block
         * ({@link dev.testkit.harness.HypixelUseAfterClick}). Called as an auto calls it, sneaking with the AOTV, the heard
         * look on the floor, aimed at relative (14, 6): control 1, no click - sent at once, lands. Control 2, a block clicked
         * with an empty hand and the AOTV swapped in - lands, nothing ignored. The case: a block clicked with the AOTV held -
         * the body turns to the shot's look, the use goes the next tick and lands, nothing ignored. Control 3: the same click
         * and a RAW use a tick later with the body not turned - the server ignores it and he does not move, so the rule bites
         * in this arena and the case's pass is not the hook being off.
         */
        static void puzzleWarpAfterClick(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.getInput().holdKey(options -> options.keyShift);
            try {
                PuzzleRun none = puzzleRun(ctx, PuzzleClick.NONE);
                PuzzleRun swap = puzzleRun(ctx, PuzzleClick.EMPTY_HAND_THEN_SWAP);
                PuzzleRun same = puzzleRun(ctx, PuzzleClick.SAME_ITEM);
                PuzzleRun raw = puzzleRun(ctx, PuzzleClick.SAME_ITEM_RAW_USE);
                for (var e : List.of(Map.entry("no click", none), Map.entry("block click, empty hand, AOTV swapped in", swap),
                        Map.entry("block click with the AOTV held", same), Map.entry("same click, RAW use (control)", raw))) {
                    PuzzleRun r = e.getValue();
                    println(String.format(Locale.US, "puzzleclick %s: sneaking %s, use sent at tick %d, landed %s tick(s) after, "
                                    + "traveled %.2f, block clicks seen %d, uses ignored %d, turned-first line %s", e.getKey(), r.sneaking(),
                            r.sentTick(), r.landTick() < 0 ? "never (20)" : String.valueOf(r.landTick()), r.travelled(),
                            r.clicks(), r.dropped(), r.held()));
                }
                check(none.sneaking() && swap.sneaking() && same.sneaking() && raw.sneaking(),
                        "shift never reached the server - an etherwarp would not fire and nothing here proves anything");
                check(none.sentTick() == 0 && none.landTick() >= 0 && none.travelled() > 7.5 && none.dropped() == 0,
                        "control: with no click the use was not sent at once and landed (sent " + none.sentTick() + ")");
                check(swap.sentTick() <= 1 && swap.landTick() >= 0 && swap.clicks() >= 1 && swap.dropped() == 0,
                        "control: after a block click with an empty hand the use was late or ignored (sent " + swap.sentTick()
                                + ", ignored " + swap.dropped() + ")");
                check(raw.clicks() >= 1 && raw.dropped() >= 1 && raw.travelled() < 1.0,
                        "control: a raw use right after the same-item click was not ignored (clicks " + raw.clicks() + ", ignored "
                                + raw.dropped() + ", traveled " + String.format(Locale.US, "%.2f", raw.travelled())
                                + ") - the rule is not live, so the case proves nothing");
                check(same.clicks() >= 1, "the block click never reached the server - the case proves nothing");
                check(same.sentTick() == 1 && same.held(),
                        "the use went out at tick " + same.sentTick() + " after a same-item block click (turned-first line "
                                + same.held() + ") - it must turn to its look first and go the next tick");
                check(same.dropped() == 0 && same.landTick() >= 0 && same.travelled() > 7.5,
                        "the use was ignored or did not land (ignored " + same.dropped() + ", landed " + same.landTick()
                                + ", traveled " + String.format(Locale.US, "%.2f", same.travelled()) + ")");
            } finally {
                ctx.getInput().releaseKey(options -> options.keyShift);
                ctx.runOnClient(mc -> dev.testkit.harness.HypixelUseAfterClick.reset());
            }
        }
    }

    /**
     * 96-ar-1015-serverlag (mod server-lag-1015). killer560, 2026-10-15: "... Same with auto puzzles and auto routes and
     * things it needs to always account for server lag." A start etherwarp (6,6) -> (14,6), run twice:
     * <ol>
     *   <li><b>control</b>, no lag: it lands, and the mod's "landed ... N tick(s) after the use" is printed to compare with
     *   a main jar (the normal case's timing must not change);</li>
     *   <li><b>lag</b>: from the moment the route's warp is sent, nothing from the server reaches the client for
     *   {@link #STALL_MS} ({@link dev.testkit.harness.LagSpike}: no landing, no per-tick ping, then all of it at once),
     *   longer than LANDING_TIMEOUT (60 ticks). It must land once the server's packets come through,
     *   with no "no landing after" line and no correction ("did not land where it was recorded"), and the mod's
     *   util.ServerLag must have measured the stall.</li>
     * </ol>
     */
    static final class ArServerLagCases {

        private static final long STALL_MS = 5000L;

        private ArServerLagCases() {
        }

        static void serverLag(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            long w = LogTap.mark();
            writeRoute(ctx, List.of(ew(6, 6, 14, 6, true)));
            waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route"));
            float yaw = relYawTo(6, 6, 14, 6);
            float pitch = pitchTo(6, 6, 14, 6);
            try {
                // ---- control: no lag ----
                long m0 = LogTap.mark();
                check(arm(ctx, 6, 6, yaw, pitch), "control: the route did not start");
                boolean landed0 = waitLanded(ctx, 14, 6, 80) != null;
                ctx.waitTicks(5);
                String line0 = lineWith(m0, "Etherwarp: landed at");
                stopRoute(ctx);
                println("serverlag control: landed " + landed0 + " - " + line0);
                check(landed0 && line0 != null, "control: the warp did not land with no lag - the lag run would prove nothing");
                check(lineWith(m0, "no landing after") == null, "control: a no-lag warp reported no landing");

                // ---- lag: from the route's warp, nothing from the server arrives for STALL_MS (dev.testkit.harness.LagSpike)
                int stalls0 = SimServerLagTests.lagStalls(ctx);
                ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.armOnNextUse(STALL_MS));
                long m = LogTap.mark();
                check(arm(ctx, 6, 6, yaw, pitch), "lag: the route did not start");
                int ticks = 0;
                Vec3 landed = null;
                for (; ticks < (int) (STALL_MS / 50) + 120 && landed == null; ticks++) {
                    landed = waitLanded(ctx, 14, 6, 0);
                    if (landed == null) {
                        ctx.waitTicks(1);
                    }
                }
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.disarm());
                long spike = dev.testkit.harness.LagSpike.releasedAt() - dev.testkit.harness.LagSpike.startedAt();
                String acted = lineWith(m, "Node #1 ETHERWARP acted");
                String line = lineWith(m, "Etherwarp: landed at");
                String noLanding = lineWith(m, "no landing after");
                String correction = lineWith(m, "did not land where");
                long longest = SimServerLagTests.lagLongest(ctx);
                stopRoute(ctx);
                println("serverlag lag: spike " + spike + " ms holding " + dev.testkit.harness.LagSpike.held()
                        + " packet(s); acted " + (acted != null) + "; landed " + (landed != null) + " after " + ticks
                        + " tick(s) - " + line + "; ServerLag stalls +" + (SimServerLagTests.lagStalls(ctx) - stalls0)
                        + ", longest " + longest + " ms; no-landing line " + noLanding + "; correction " + correction);
                check(acted != null, "the route never sent its warp - the run proves nothing");
                check(dev.testkit.harness.LagSpike.startedAt() != 0L && spike >= STALL_MS - 100,
                        "no lag spike ran on the warp (" + spike + " ms) - the run proves nothing");
                check(longest >= STALL_MS - 1500, "util.ServerLag did not measure the " + STALL_MS + " ms stall (longest "
                        + longest + " ms)");
                check(noLanding == null, "a server stall was read as a missed landing: " + noLanding);
                check(correction == null, "a server stall was reported as a correction: " + correction);
                check(landed != null, "the warp never landed once the server's packets came through");
                check(ticks > 60, "it landed after only " + ticks + " tick(s), inside LANDING_TIMEOUT - the run proves nothing");
            } finally {
                ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.disarm());
                stopRoute(ctx);
            }
        }

        private static String lineWith(long mark, String text) {
            for (String l : LogTap.since(mark)) {
                if (l.contains(text)) {
                    return l;
                }
            }
            return null;
        }
    }

    /**
     * acwarp-1229: Hypixel casts an etherwarp along Math.sin's look (his recordings: right where vanilla's sine table was
     * not), and so do the planner, the sim's server and the overlay's box. On a look whose two forms land on different
     * blocks, the box and the server's landing must both be the planner's block.
     */
    private static void caseLookForm(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        tpRel(ctx, 6.5, 6.5, 0f, 0f);
        ctx.waitTicks(5);
        record Aim(float yaw, float pitch, BlockPos sin, BlockPos table) {
        }
        Aim aim = ctx.computeOnClient(mc -> {
            Vec3 eye = mc.player.position().add(0, 1.27, 0);
            float yaw0 = net.minecraft.util.Mth.wrapDegrees(relToRealYaw(-45f));
            java.util.Random rnd = new java.util.Random(1229);
            for (int i = 0; i < 40000; i++) {
                float yaw = yaw0 + (rnd.nextFloat() - 0.5f) * 50f;
                float pitch = 5f + rnd.nextFloat() * 4f;
                BlockPos sin = lookHit(eye, (Vec3) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.TeleportUtils",
                        "getLook", new Class<?>[]{float.class, float.class}, new Object[]{yaw, pitch}));
                BlockPos table = lookHit(eye, Vec3.directionFromRotation(pitch, yaw));
                if (sin != null && table != null && !sin.equals(table)) {
                    return new Aim(yaw, pitch, sin, table);
                }
            }
            return null;
        });
        check(aim != null, "no look found whose two forms land on different blocks - nothing tested");
        ctx.getInput().holdKey(options -> options.keyShift);
        try {
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                mc.player.setYRot(aim.yaw);
                mc.player.setXRot(aim.pitch);
            });
            ctx.waitTicks(3);
            BlockPos box = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(
                    "com.killer560.hub.etherwarpoverlay.EtherwarpOverlayFeature", "resolveTargetAlong",
                    new Class<?>[]{net.minecraft.world.level.Level.class, Vec3.class, net.minecraft.world.entity.player.Player.class,
                            double.class, float.class, float.class, boolean.class},
                    new Object[]{mc.level, mc.player.position(), mc.player, 57.0, aim.yaw, aim.pitch, true}));
            Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
            ctx.getInput().holdKey(options -> options.keyUse);
            ctx.waitTicks(1);
            ctx.getInput().releaseKey(options -> options.keyUse);
            waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(from) > 1.0));
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            BlockPos landed = BlockPos.containing(at.x, at.y - 0.5, at.z);
            println("lookform: " + aim + ", box " + box + ", landed " + landed);
            check(at.distanceTo(from) > 1.0, "the warp never went - nothing tested");
            check(aim.sin.equals(landed), "the server's warp landed on " + landed + ", the planner's block is " + aim.sin);
            check(aim.sin.equals(box), "the overlay's box is on " + box + ", the planner's block is " + aim.sin);
        } finally {
            ctx.getInput().releaseKey(options -> options.keyShift);
            ctx.waitTicks(3);
        }
    }

    private static float relToRealYaw(float yaw) {
        Object frame = ModUnderTest.staticCall(FRAME, "current");
        return (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                new Object[]{frame, yaw});
    }

    /** The block the planner's own walk ends on from {@code eye} along {@code look}, null when it takes none. */
    private static BlockPos lookHit(Vec3 eye, Vec3 look) {
        Vec3 to = eye.add(look.scale(57.0));
        Object hit = ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.TeleportUtils", "traverseVoxels",
                new Class<?>[]{double.class, double.class, double.class, double.class, double.class, double.class, boolean.class},
                new Object[]{eye.x, eye.y, eye.z, to.x, to.y, to.z, true});
        return (Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{})
                ? (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{}) : null;
    }

    /**
     * arwrong-1118 (killer560, 2026-11-18: "look at my auto route testing ... every time it warped wrong ... find fixes").
     * <ul>
     *   <li>{@code 96-ar-1118-nodechain}: two bare etherwarp nodes after a chest clicked with the AOTV held (Secret Aura's
     *   click). 11 of 32 such chains in his routes (Altar #2-#5, Layers #10-#14) sat a tick on the second node "waiting for
     *   the server to hear the look first": the look the server heard (the first warp's, carrying on into the arena wall
     *   2.5 blocks past the landing) meets a block, so the use would pair with the stored click. The click is more than
     *   three ticks old by then and takes no use on Hypixel (use-halfclick-turntick-1223), and the second node fires on the
     *   first warp's prediction (arwarp20-1202): its use must go the tick after the first's.</li>
     *   <li>{@code 96-ar-1118-freshsneak}: the start node is fired standing, so its sneak goes out in the use's own tick, and
     *   Hypixel casts that use from the standing eye ({@link dev.testkit.harness.FreshSneakEye}). All 7 wrong landings in
     *   his routes were such uses. A stone floats at (9, F+1, 20): the crouched ray passes under it onto (12, 20), the
     *   standing ray meets it. The warp must land on (12, 20), never on the floating stone.</li>
     * </ul>
     */
    static final class Ar1118Cases {

        private Ar1118Cases() {
        }

        static void nodeChain(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, true);
            giveHotbar(ctx);
            forgetRunMemory(ctx);
            setBlocks(ctx, Map.of(new int[]{8, F, 23}, Blocks.CHEST.defaultBlockState()));
            JsonObject a = ew(6, 20, 12, 20, true);
            a.addProperty("awaitEnabled", true);
            a.addProperty("await", "SECRET");
            a.addProperty("amount", 1);
            writeRoute(ctx, List.of(a, ew(12, 20, 12, 12, false)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            tpRel(ctx, 4.5, 20.5, 90f, 80f);
            ctx.waitTicks(10);
            int turns0 = answerTurns(ctx);
            long m = LogTap.mark();
            tpRel(ctx, 6.5, 20.5, 90f, 80f);
            ctx.waitTicks(10);
            boolean landed;
            try {
                rightClick(ctx, 8, F, 23, Direction.UP);
                boolean met = waitFor(ctx, 40, () -> awaitMet(m));
                ctx.runOnClient(mc -> mc.player.closeContainer());
                check(met, "nodechain: the chest click never met node #1's await - nothing flew");
                landed = waitLanded(ctx, 12, 12, 100) != null;
                ctx.waitTicks(5);
            } finally {
                stopRoute(ctx);
                forgetRunMemory(ctx);
            }
            String acted = null;
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") && (l.contains("Node #2 ETHERWARP") || l.contains("node #2")
                        || l.contains("Etherwarp: landed"))) {
                    println("  " + l);
                }
                if (acted == null && l.contains("Node #2 ETHERWARP acted")) {
                    acted = l;
                }
            }
            int turns = answerTurns(ctx) - turns0;
            println("nodechain: answer turns " + turns + ", node #2 " + acted);
            check(landed, "nodechain: node #2's warp did not land on (12, 12), at " + relPos(ctx));
            List<String> useLines = LogTap.since(m).stream().filter(l -> l.contains("[RightClick] use seq")).toList();
            check(useLines.size() >= 2 && meetsBlock(useLines.get(1)),
                    "nodechain: the look the server had heard met no block at node #2's use - the case tests nothing: " + useLines);
            // arwarp20-1202: the chain no longer waits for the landing, so node #2 fires (and turns) on the prediction and
            // "acted 0" / the turn in the teleport answer are the old wait's marks. What counts is the uses' distance.
            int gap = useTick(m, 2) - useTick(m, 1);
            println("nodechain: " + gap + " tick(s) between the two uses, on the prediction "
                    + logHas(m, "taken as landed on its prediction"));
            check(useTick(m, 1) >= 0 && useTick(m, 2) >= 0 && gap == 1,
                    "nodechain: node #2's use went " + gap + " tick(s) after node #1's, expected 1: " + acted);
        }

        private static int answerTurns(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "answerTurns"));
        }

        /** The route tick node {@code n}'s first etherwarp use went out on, -1 if none did. */
        private static int useTick(long mark, int n) {
            String head = "Etherwarp use sent (#" + n + " ETHERWARP) at tick ";
            for (String l : LogTap.since(mark)) {
                int i = l.indexOf(head);
                if (i >= 0) {
                    return Integer.parseInt(l.substring(i + head.length()).split("[^0-9]", 2)[0]);
                }
            }
            return -1;
        }

    }

    /**
     * {@code 96-ar-1015-pathland} (sim-corrections-1015). killer560, 2026-10-15: "In sim something is off with etherwarping
     * and it will end up in a random spot while doing auto routes. It may be from path nodes specifically." His Mod Only
     * Test log (15:54-15:56) had two shapes, both a tick or two after a chest click made with the AOTV in hand:
     * <ol>
     *   <li><b>after a landing</b>: the path's next warp went a tick after the last one landed, and util/RightClick still
     *   traced the server's ray from where he stood BEFORE that warp (vanilla's answer to a teleport goes past its send
     *   tap), so the warp went bare while the click was unpaired; the server, tracing from the landing, met a block and
     *   took it as the click's second half - "no landing after 62 ticks" (Flags #13, #15). Here: warp 1 lands 2.5 blocks
     *   short of the arena's wall, and its look carries on into the wall.</li>
     *   <li><b>a warp within reach</b>: the warp's own look met its block within 4.5, so the block half went first; the
     *   sim's server etherwarped on that click, then traced the use half from the landing, met nothing, and warped AGAIN
     *   past it - 11.2 blocks off (Flags #18). Here: a one-warp pair onto a step three blocks away.</li>
     * </ol>
     * Every sampled position from the await to the arrival must be the start or one of the planned landings, in order,
     * and he must end on the arrival node.
     */
    static final class ArPathLandCases {

        private ArPathLandCases() {
        }

        static void pathLand(ClientGameTestContext ctx) {
            List<String> bad = new ArrayList<>();
            resetRoutes(ctx);
            arena(ctx, true);
            giveHotbar(ctx);
            // Chests of its own: the run memory counts each chest once, and 96-ar-path's are at (4, 22) and (4, 18).
            setBlocks(ctx, Map.of(new int[]{8, F, 23}, Blocks.CHEST.defaultBlockState()));
            String one = flyPair(ctx, "after a landing", 6, 20, new int[][]{{12, F - 1, 20}, {12, F - 1, 12}},
                    new int[]{8, F, 23});
            if (one != null) {
                bad.add(one);
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            // A pad ten blocks past the step, where the warp's look carries on to from the step: a second warp off the
            // use half lands on it (with nothing there the sim refuses it against the arena wall and the bug hides).
            setBlocks(ctx, Map.of(new int[]{9, F, 8}, Blocks.STONE.defaultBlockState(),
                    new int[]{8, F, 6}, Blocks.CHEST.defaultBlockState(),
                    new int[]{19, F + 1, 8}, Blocks.STONE.defaultBlockState()));
            String two = flyPair(ctx, "a warp within reach", 6, 8, new int[][]{{9, F, 8}}, new int[]{8, F, 6});
            if (two != null) {
                bad.add(two);
            }
            resetRoutes(ctx);
            // Both routes ran to their end, which the run memory keeps (their awaits, the room as routed): the cases after
            // this one must start from a fresh run.
            forgetRunMemory(ctx);
            String sync = teleportSync(ctx);
            if (sync != null) {
                bad.add(sync);
            }
            check(bad.isEmpty(), String.join(" | ", bad));
        }

        /** A lever on the floor: its click stays unpaired like a chest's, and no window opens in the middle of the chain. */
        private static final net.minecraft.world.level.block.state.BlockState FLOOR_LEVER = Blocks.LEVER.defaultBlockState().setValue(
                net.minecraft.world.level.block.LeverBlock.FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR);

        /**
         * {@code 96-ar-1202-unpaired} (arwarp20-1202). killer560, 2026-12-02: "the ether warps still don't feel like they're
         * coming out as 20 warps a second". Six hops after a lever clicked with the AOTV held (the click stays unpaired: no
         * ray meets a block within 4.5; a chest's window closing mid-chain is held for Inventory Walk's still tick, which
         * never came up in 1475 hops of his logs), 150 ms of round trip. Open floor: every gap one tick. Then a block stands two past
         * landing 2 on hop 2's line, so from there the heard look meets it: the click is long past its third tick and takes no
         * use (use-halfclick-turntick-1223), so hop 3 goes in its own tick too.
         * Both: every landing in order and no use taken as the click's second half.
         */
        static void unpairedChain(ClientGameTestContext ctx) {
            List<String> bad = new ArrayList<>();
            int[][] targets = {{14, F - 1, 20}, {22, F - 1, 20}, {22, F - 1, 10}, {14, F - 1, 10}, {14, F - 1, 18}, {8, F - 1, 12}};
            for (boolean blocked : new boolean[]{false, true}) {
                resetRoutes(ctx);
                arena(ctx, false);
                giveHotbar(ctx);
                setBlocks(ctx, blocked
                        ? Map.of(new int[]{8, F, 23}, FLOOR_LEVER,
                                new int[]{24, F, 20}, Blocks.STONE.defaultBlockState(),
                                new int[]{24, F + 1, 20}, Blocks.STONE.defaultBlockState())
                        : Map.of(new int[]{8, F, 23}, FLOOR_LEVER));
                String label = blocked ? "unpaired, a block in the heard look" : "unpaired, open floor";
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
                String why;
                try {
                    ctx.waitTicks(10);
                    why = flyPair(ctx, label, 6, 20, targets, new int[]{8, F, 23});
                } finally {
                    ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                    ctx.waitTicks(20);
                }
                if (why != null) {
                    bad.add(why);
                }
                List<Integer> gaps = new ArrayList<>();
                for (int i = 1; i < lastUseTicks.size(); i++) {
                    gaps.add(lastUseTicks.get(i) - lastUseTicks.get(i - 1));
                }
                println(label + ": gaps between uses " + gaps + ", held before the use " + lastHeld + ", sim dropped " + lastDropped
                        + ", uses after the first with a block in the heard look " + lastBlockRays);
                if (lastUseTicks.size() != targets.length) {
                    bad.add(label + ": " + lastUseTicks.size() + " use(s) for " + targets.length + " hops");
                }
                if (lastDropped != 0) {
                    bad.add(label + ": the sim took " + lastDropped + " use(s) as the click's second half");
                }
                long over = gaps.stream().filter(g -> g != 1).count();
                if (over > 0) {
                    bad.add(label + ": " + over + " gap(s) of " + gaps.size() + " were not one tick: " + gaps);
                }
                if (blocked && lastBlockRays == 0) {
                    bad.add(label + ": the look the server had heard never met the block - nothing tested");
                }
            }
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            check(bad.isEmpty(), String.join(" | ", bad));
        }

        /**
         * {@code 96-ar-1229-stale-refire} (stalerefire-1229). Node #1's warp is refused while node #2's, sent from its predicted
         * landing, is still out: the server takes it a few ticks late, so its teleport comes after the mod's one round trip (its
         * measured ping held at 40 ms). Node #1 must not fire again before the teleports of the warps sent before the break are
         * in: its use would leave from where they move him, blocks off. At a 40 and a 150 ms round trip, with no landing
         * measured yet (the session's first chain).
         */
        static void staleRefire(ClientGameTestContext ctx) {
            List<String> bad = new ArrayList<>();
            for (int ping : new int[]{40, 150}) {
                String why = staleRefire(ctx, ping);
                if (why != null) {
                    bad.add(ping + " ms: " + why);
                }
            }
            check(bad.isEmpty(), String.join(" | ", bad));
        }

        private static String staleRefire(ClientGameTestContext ctx, int ping) {
            String zpew = "zpew.ZeroPingEtherwarpConfig";
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            setBlocks(ctx, Map.of(new int[]{8, F, 23}, FLOOR_LEVER));
            JsonObject start = ew(6, 20, 14, 20, true);
            start.addProperty("awaitEnabled", true);
            start.addProperty("await", "SECRET");
            start.addProperty("amount", 1);
            writeRoute(ctx, List.of(start, ew(14, 20, 16, 20, false), ew(16, 20, 22, 14, false)));
            long m = LogTap.mark();
            List<String> wire = java.util.Collections.synchronizedList(new ArrayList<>());
            var tapBefore = PacketTrace.tap;
            boolean met;
            boolean outAtBreak = false;
            int breakAt = 0;
            boolean arrived = false;
            try (AutoCloseable off = Mod.with(zpew, "Enabled", false); AutoCloseable dungeons = Mod.with(zpew, "DungeonsOnly", false);
                    AutoCloseable multi = Mod.with(zpew, "MultiWarps", true)) {
                ctx.runOnClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(0);
                    dev.testkit.harness.Latency.install(ping);
                });
                tpRel(ctx, 6.5, 20.5, 90f, 80f);
                ctx.waitTicks(25);
                ctx.runOnClient(mc -> {
                    for (int i = 0; i < 5; i++) {
                        Mod.staticCall("util.PingTracker", "onPong", net.minecraft.util.Util.getMillis() - 40L);
                    }
                    Mod.setField("livemap.autoclear.WarpPace", "recentLandingCount", 0);
                });
                dev.testkit.harness.WarpDrop.arm(1);
                dev.testkit.harness.WarpDrop.lateTicks = ping < 100 ? 6 : 5;
                dev.testkit.harness.WarpDrop.lateAt = 2;
                PacketTrace.tap = p -> {
                    if (tapBefore != null) {
                        tapBefore.accept(p);
                    }
                    if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket) {
                        wire.add("use");
                    }
                    if (p instanceof net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket) {
                        wire.add("teleport");
                    }
                };
                rightClick(ctx, 8, F, 23, Direction.UP);
                met = waitFor(ctx, 40, () -> awaitMet(m));
                for (int t = 0; met && t < 120 && !arrived; t++) {
                    ctx.waitTicks(1);
                    if (!outAtBreak && logHas(m, "Zero Ping Chain cleared (a warp in flight never landed)")) {
                        outAtBreak = !wire.contains("teleport");
                        breakAt = wire.size();
                    }
                    arrived = waitLanded(ctx, 22, 14, 0) != null;
                }
                ctx.waitTicks(10);
            } catch (Exception e) {
                throw new AssertionError("stale refire: " + e, e);
            } finally {
                PacketTrace.tap = tapBefore;
                dev.testkit.harness.WarpDrop.dropAt = -1;
                dev.testkit.harness.WarpDrop.lateAt = -1;
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                ctx.waitTicks(20);
                resetRoutes(ctx);
                forgetRunMemory(ctx);
            }
            List<String> sent = List.copyOf(wire);
            boolean chained = logHas(m, "node #2 fires now from there; 1 warp(s) in flight");
            boolean offBlock = logHas(m, "landed OFF its planned block");
            // every use before the break but the refused one is owed a teleport before the next use
            int out = -1;
            int answered = 0;
            boolean again = false;
            boolean early = false;
            for (int i = 0; i < sent.size(); i++) {
                if (sent.get(i).equals("teleport")) {
                    answered++;
                } else if (i < breakAt) {
                    out++;
                } else if (!again) {
                    again = true;
                    early = answered < out;
                }
            }
            String facts = "refused " + dev.testkit.harness.WarpDrop.dropped + ", chained " + chained + ", #2 still out at the break "
                    + outAtBreak + ", " + out + " warp(s) owed an answer, wire " + sent + ", off the planned block " + offBlock + ", route end reached " + arrived;
            println("stale refire, " + ping + " ms: " + facts);
            if (!met || dev.testkit.harness.WarpDrop.dropped != 1 || !chained || !outAtBreak) {
                return "no break with a warp still unanswered - nothing tested (await met " + met + "): " + facts;
            }
            if (out < 1 || !again || early || offBlock || !arrived) {
                return "want the next use after the owed teleports, every landing on its block and the end reached: " + facts;
            }
            return null;
        }

        /**
         * {@code 96-ar-1223-refused-next} (warpack-1223). killer560's Lots Of Floors, 2026-12-23 2:44:39 PM: the server refused
         * node #5's warp while node #6, begun from its predicted landing, waited for that landing (a chest's click unpaired, its
         * look told and a block within reach of it). The route gave the warp 60 ticks, let #6 go and stood where no node was
         * left for him until Auto Secret gave up, 225 ticks in all. Three such nodes with his settings (Zero Ping Etherwarp off,
         * Multi Warps No Blink), once with a lever, once in his order, the clicked chest's window arriving between the use and
         * its answer, and once with no answer at all, as his use got none (the server handled the chest's click late and took the
         * use in the same tick): the refused warp goes again and the route runs to its end.
         *
         * <p>A click three ticks old holds nothing any more, and node #1 leaves no sooner, so the click that holds the next
         * node is a second one: a lever pressed while node #1's warp is in flight (the click-gap hold). Node #2's warp then
         * leaves from the start before the refusal is known and moves him two blocks. If that teleport arrives before node
         * #1 goes again, the re-aim lands on node #2 and both go once more (5 warps); if it arrives after, node #1's second
         * lands straight on node #3 (4 warps).
         */
        static void refusedNext(ClientGameTestContext ctx) {
            List<String> bad = new ArrayList<>();
            for (String shape : new String[]{"lever", "chest", "no answer"}) {
                String why = refusedNext(ctx, shape);
                if (why != null) {
                    bad.add(shape + ": " + why);
                }
            }
            check(bad.isEmpty(), String.join(" | ", bad));
        }

        private static String refusedNext(ClientGameTestContext ctx, String shape) {
            boolean chest = shape.equals("chest");
            String zpew = "zpew.ZeroPingEtherwarpConfig";
            int[][] tiles = {{14, 20}, {16, 20}, {22, 14}};
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            setBlocks(ctx, Map.of(new int[]{8, F, 23}, chest ? Blocks.CHEST.defaultBlockState() : FLOOR_LEVER,
                    new int[]{5, F, 23}, FLOOR_LEVER));
            JsonObject start = ew(6, 20, 14, 20, true);
            start.addProperty("awaitEnabled", true);
            start.addProperty("await", "SECRET");
            start.addProperty("amount", 1);
            writeRoute(ctx, List.of(start, ew(14, 20, 16, 20, false), ew(16, 20, 22, 14, false)));
            long m = LogTap.mark();
            List<Vec3> answered = java.util.Collections.synchronizedList(new ArrayList<>());
            var uses = new java.util.concurrent.atomic.AtomicInteger();
            boolean second = false;
            var tapBefore = PacketTrace.tap;
            boolean met;
            int refusedAt = -1;
            int windowAt = -1;
            int endAt = -1;
            try (AutoCloseable off = Mod.with(zpew, "Enabled", false); AutoCloseable dungeons = Mod.with(zpew, "DungeonsOnly", false);
                    AutoCloseable multi = Mod.with(zpew, "MultiWarps", true)) {
                ctx.runOnClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(0);
                    dev.testkit.harness.Latency.install(chest ? 250 : 150);
                });
                tpRel(ctx, 6.5, 20.5, 90f, 80f);
                ctx.waitTicks(15);
                dev.testkit.harness.WarpDrop.arm(1);
                dev.testkit.harness.WarpDrop.unanswered = shape.equals("no answer");
                PacketTrace.tap = p -> {
                    if (tapBefore != null) {
                        tapBefore.accept(p);
                    }
                    if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket) {
                        uses.incrementAndGet();
                    }
                    var me = net.minecraft.client.Minecraft.getInstance().player;
                    if (p instanceof net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket && me != null) {
                        answered.add(me.position());
                    }
                };
                rightClick(ctx, 8, F, 23, Direction.UP);
                met = waitFor(ctx, 40, () -> awaitMet(m));
                for (int t = 0; met && t < 200 && endAt < 0; t++) {
                    if (!second && uses.get() > 0) {
                        second = true;
                        clickNow(ctx, 5, F, 23, Direction.UP);
                    }
                    ctx.waitTicks(1);
                    if (refusedAt < 0 && dev.testkit.harness.WarpDrop.dropped > 0) {
                        refusedAt = t;
                    }
                    if (chest && ctx.computeOnClient(mc -> {
                        boolean open = McCompat.screen(mc) != null;
                        if (open) {
                            mc.player.closeContainer();
                        }
                        return open;
                    })) {
                        windowAt = t;
                    }
                    if (waitLanded(ctx, 22, 14, 0) != null) {
                        endAt = t;
                    }
                }
                ctx.waitTicks(10);
            } catch (Exception e) {
                throw new AssertionError("refused next: " + e, e);
            } finally {
                PacketTrace.tap = tapBefore;
                dev.testkit.harness.WarpDrop.dropAt = -1;
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                ctx.waitTicks(20);
                resetRoutes(ctx);
                forgetRunMemory(ctx);
            }
            int seen = dev.testkit.harness.WarpDrop.seen;
            int refused = dev.testkit.harness.WarpDrop.dropped;
            boolean waited = logHas(m, "node #2 fires now from there; 1 warp(s) in flight")
                    && logHas(m, "Etherwarp (node #2): held");
            long first = LogTap.since(m).stream().filter(l -> l.contains("Etherwarp use sent (#1 ETHERWARP)")).count();
            long second2 = LogTap.since(m).stream().filter(l -> l.contains("Etherwarp use sent (#2 ETHERWARP)")).count();
            long third = LogTap.since(m).stream().filter(l -> l.contains("Etherwarp use sent (#3 ETHERWARP)")).count();
            int sent2 = logIndex(m, "Etherwarp use sent (#2 ETHERWARP)");
            boolean early = sent2 >= 0 && sent2 < logIndex(m, "Zero Ping Chain cleared");
            List<String> landed = new ArrayList<>();
            for (Vec3 a : List.copyOf(answered)) {
                for (int[] tile : tiles) {
                    if (a.distanceTo(ctx.computeOnClient(mc -> toReal(tile[0] + 0.5, F, tile[1] + 0.5))) < 0.35) {
                        landed.add(tile[0] + "/" + tile[1]);
                    }
                }
            }
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") && l.matches(".*(Zero Ping Chain|never landed|fires again|let go|trace idle|late chest|complete$).*")) {
                    println("  " + l);
                }
            }
            String facts = "refused " + refused + " of " + seen + " warps, nodes #1/#2/#3 went " + first + "/" + second2 + "/" + third + " times, #2's first before the refusal was known " + early + ", the next node was held "
                    + "in its flight " + waited + (chest
                    ? ", the chest's window " + (windowAt < 0 ? "never came" : windowAt - refusedAt + " ticks after the refused warp") : "")
                    + ", landed on " + landed + ", at the end " + (endAt < 0 ? "never" : endAt - refusedAt + " ticks after the refused warp");
            println("refused next, " + shape + ": " + facts);
            if (!met || refused != 1 || !waited || chest && windowAt < 0) {
                return "no refused warp with the next node held in its flight - nothing tested (await met " + met + "): " + facts;
            }
            boolean again = landed.equals(List.of("14/20", "16/20", "22/14"));
            if (endAt < 0 || !again && !landed.equals(List.of("16/20", "22/14"))) {
                return "the route did not go on from the refused warp to its end: " + facts;
            }
            // Only the refused warp and the one already sent on its predicted landing may go twice.
            return endAt - refusedAt <= 60 && first == 2 && early && second2 == (again ? 2 : 1) && third == 1
                    && seen == first + second2 + third ? null
                    : "want the end within 60 ticks and no warp sent again but the refused one and the one chained on it: " + facts;
        }

        /** The last {@link #flyPair}: the ticks its uses went out on, the most in one, uses the sim dropped, and its hold lines. */
        private static List<Integer> lastUseTicks = List.of();
        private static int lastMostUses;
        private static int lastDropped;
        private static long lastHeld;
        private static long lastBlockRays;

        private static volatile boolean syncArmed;
        private static volatile Vec3 syncLastEnd;
        private static volatile double[] syncSeen;
        private static boolean syncHooked;

        /**
         * The mechanism under shape 1, measured directly (the end-to-end flight above only hits it when the next warp
         * goes out in the very tick the landing is applied, which the gametest's lockstep rarely gives): on the first
         * client tick after a server teleport is applied - before this tick's own movement packet - util/RightClick's idea
         * of where the server traces from must already be the landing, not the spot he was teleported from.
         */
        private static String teleportSync(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                if (!syncHooked) {
                    syncHooked = true;
                    ClientTickEvents.END_CLIENT_TICK.register(c -> {
                        if (c.player != null) {
                            syncLastEnd = c.player.position();
                        }
                    });
                    ClientTickEvents.START_CLIENT_TICK.register(c -> {
                        Vec3 last = syncLastEnd;
                        if (!syncArmed || c.player == null || last == null || c.player.position().distanceTo(last) < 2.0) {
                            return;
                        }
                        syncArmed = false;
                        try {
                            Class<?> rc = Class.forName("com.killer560.hub.util.RightClick");
                            double[] v = new double[3];
                            String[] names = {"sentX", "sentY", "sentZ"};
                            for (int i = 0; i < 3; i++) {
                                var f = rc.getDeclaredField(names[i]);
                                f.setAccessible(true);
                                v[i] = f.getDouble(null);
                            }
                            syncSeen = v;
                        } catch (ReflectiveOperationException e) {
                            syncSeen = new double[]{Double.NaN, Double.NaN, Double.NaN};
                        }
                    });
                }
            });
            tpRel(ctx, 6.5, 8.5, 90f, 10f);
            ctx.waitTicks(10);
            Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 to = ctx.computeOnClient(mc -> toReal(20.5, F, 8.5));
            syncSeen = null;
            syncArmed = true;
            serverRun(ctx, (server, sp) -> sp.teleportTo(to.x, to.y, to.z));
            waitFor(ctx, 40, () -> syncSeen != null);
            syncArmed = false;
            double[] v = syncSeen;
            if (v == null) {
                return "teleport sync: the teleport was never seen on a tick start - nothing measured";
            }
            Vec3 seen = new Vec3(v[0], v[1], v[2]);
            println(String.format(Locale.US, "pathland teleport sync: teleported from %.2f, %.2f, %.2f to %.2f, %.2f, %.2f; "
                    + "first tick after, RightClick traces from %.2f, %.2f, %.2f", from.x, from.y, from.z, to.x, to.y, to.z,
                    seen.x, seen.y, seen.z));
            return seen.distanceTo(to) < 0.1 ? null : String.format(Locale.US, "teleport sync: on the tick after a server "
                    + "teleport RightClick still traced from %.2f, %.2f, %.2f (%.1f from the landing)", seen.x, seen.y, seen.z,
                    seen.distanceTo(to));
        }

        /**
         * A start PATH node at (ax, az) awaiting one secret, its saved warps onto {@code targets} (relative blocks), and the
         * arrival PATH node on the last one. The chest at {@code chest} is clicked with the AOTV held; the path then flies.
         *
         * @return null when every position was the start or a planned landing, in order, ending on the arrival; else why
         */
        private static String flyPair(ClientGameTestContext ctx, String label, int ax, int az, int[][] targets, int[] chest) {
            return flyPair(ctx, label, ax, az, targets, chest, () -> { });
        }

        private static String flyPair(ClientGameTestContext ctx, String label, int ax, int az, int[][] targets, int[] chest,
                Runnable eachTick) {
            forgetRunMemory(ctx);
            double ox = ax + 0.5;
            double oy = F;
            double oz = az + 0.5;
            JsonArray hops = new JsonArray();
            List<double[]> landings = new ArrayList<>();
            for (int[] t : targets) {
                double cx = t[0] + 0.5;
                double cz = t[2] + 0.5;
                double top = t[1] + 1.0;
                double horiz = Math.hypot(cx - ox, cz - oz);
                float yaw = (float) Math.toDegrees(Math.atan2(-(cx - ox), cz - oz));
                float pitch = (float) Math.toDegrees(Math.atan2(oy + 1.27 - top, horiz));
                double lx = cx;
                double ly = top + 0.05;
                double lz = cz;
                hops.add(String.format(Locale.US, "%.6f %.6f %.6f %.6f %.6f %d %d %d %.6f %.6f %.6f", ox, oy, oz, yaw, pitch,
                        t[0], t[1], t[2], lx, ly, lz));
                landings.add(new double[]{lx, top, lz});
                ox = lx;
                oy = top;
                oz = lz;
            }
            JsonObject start = node("PATH", ax, az, 0f, 0f);
            start.addProperty("start", true);
            start.addProperty("awaitEnabled", true);
            start.addProperty("await", "SECRET");
            start.addProperty("amount", 1);
            start.add("hops", hops);
            start.addProperty("planFrom", String.format(Locale.US, "%.6f %.6f %.6f", ax + 0.5, (double) F, az + 0.5));
            start.addProperty("planTo", String.format(Locale.US, "%.6f %.6f %.6f", ox, oy, oz));
            start.addProperty("planBreakers", 0);
            int[] last = targets[targets.length - 1];
            JsonObject arrival = node("PATH", last[0], last[2], 0f, 0f);
            arrival.addProperty("y", oy);
            // Off the start node first: a case before can leave him on it, the load then starts the route, writeRoute
            // stops it, and the node stays latched through the teleport back onto it.
            tpRel(ctx, 13.5, 17.5, 0f, 0f);
            writeRoute(ctx, List.of(start, arrival));
            // Looking down at the floor: the chest click's look, which the first warp must turn away from.
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            tpRel(ctx, ax + 0.5, az + 0.5, 90f, 80f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            List<Vec3> expect = new ArrayList<>();
            expect.add(ctx.computeOnClient(mc -> toReal(ax + 0.5, F, az + 0.5)));
            for (double[] l : landings) {
                expect.add(ctx.computeOnClient(mc -> toReal(l[0], l[1], l[2])));
            }
            int dropped0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                    "usesTakenAsClickHalf"));
            // Every teleport answered, in order: where he stands when the answer goes out. On 26.3 the answer has no movement
            // packet of its own (the tick's one follows), so two landings answered inside one client tick share one.
            List<Vec3> answered = java.util.Collections.synchronizedList(new ArrayList<>());
            var tapBefore = PacketTrace.tap;
            startSampling(ctx);
            PacketTrace.tap = p -> {
                if (tapBefore != null) {
                    tapBefore.accept(p);
                }
                var me = net.minecraft.client.Minecraft.getInstance().player;
                if (p instanceof net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket && me != null) {
                    answered.add(me.position());
                }
            };
            boolean window = !(ctx.computeOnClient(mc -> mc.level.getBlockState(net.minecraft.core.BlockPos.containing(
                    toReal(chest[0] + 0.5, chest[1] + 0.5, chest[2] + 0.5))).is(Blocks.LEVER)));
            List<Sample> s;
            boolean met;
            try {
                // The chest, clicked with the AOTV in hand (as Secret Aura clicks): its verdict is stored, unpaired.
                rightClick(ctx, chest[0], chest[1], chest[2], Direction.UP);
                met = waitFor(ctx, 40, () -> awaitMet(m));
                // Under latency the chest's window comes after the await is met: closing it too early leaves it open.
                if (window) {
                    waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
                    ctx.runOnClient(mc -> mc.player.closeContainer());
                }
                Vec3 end = expect.get(expect.size() - 1);
                waitFor(ctx, 100, () -> {
                    eachTick.run();
                    return ctx.computeOnClient(mc -> mc.player.position().distanceTo(end) < 0.4);
                });
                ctx.waitTicks(10);
            } finally {
                PacketTrace.tap = tapBefore;
                s = stopSampling(ctx);
                stopRoute(ctx);
            }
            int dropped = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                    "usesTakenAsClickHalf")) - dropped0;
            // Every sampled spot and every answered teleport is the start or a planned landing; the answers come in order.
            int reached = 0;
            List<String> off = new ArrayList<>();
            for (Sample x : s) {
                int at = -1;
                for (int i = 0; i < expect.size(); i++) {
                    Vec3 e = expect.get(i);
                    if (Math.hypot(x.pos().x - e.x, x.pos().z - e.z) < 0.35 && Math.abs(x.pos().y - e.y) < 0.35) {
                        at = i;
                    }
                }
                if (at < 0) {
                    if (off.size() < 3) {
                        off.add(String.format(Locale.US, "tick %d at %.2f, %.2f, %.2f", x.tick(), x.pos().x, x.pos().y,
                                x.pos().z));
                    }
                }
            }
            synchronized (answered) {
                for (Vec3 a : answered) {
                    int at = -1;
                    for (int i = 0; i < expect.size(); i++) {
                        Vec3 e = expect.get(i);
                        if (Math.hypot(a.x - e.x, a.z - e.z) < 0.35 && Math.abs(a.y - e.y) < 0.35) {
                            at = i;
                        }
                    }
                    if (at < 0) {
                        off.add(String.format(Locale.US, "teleport to %.2f, %.2f, %.2f", a.x, a.y, a.z));
                    } else if (at > reached) {
                        if (at != reached + 1) {
                            off.add("landing " + at + " answered before landing " + (reached + 1));
                        }
                        reached = at;
                    }
                }
            }
            int uses = useTicks(s).size();
            lastUseTicks = useTicks(s).stream().map(Sample::tick).toList();
            lastMostUses = s.stream().mapToInt(x -> java.util.Collections.frequency(x.out(), "use_item")).max().orElse(0);
            lastDropped = dropped;
            lastHeld = LogTap.since(m).stream().filter(l -> l.contains("hear the look first") || l.contains("look early")).count();
            lastBlockRays = LogTap.since(m).stream().filter(l -> l.contains("[RightClick] use seq")).skip(1)
                    .filter(SimAutoRoutesTests::meetsBlock).count();
            boolean noLanding = logHas(m, "no landing after");
            println(String.format(Locale.US, "pathland %s: await met %s, %d warp(s) planned, %d use(s) sent, landings reached "
                            + "%d of %d, off-plan spots %s, sim dropped %d use(s) as a click's second half, 'no landing' %s",
                    label, met, landings.size(), uses, reached, landings.size(), off, dropped, noLanding));
            if (!met) {
                return label + ": the chest click never met the start node's await - nothing flew";
            }
            if (uses == 0) {
                return label + ": no warp was sent";
            }
            if (reached != landings.size() || !off.isEmpty() || noLanding) {
                return label + ": landed " + reached + " of " + landings.size() + " planned landing(s); off the plan: " + off
                        + (noLanding ? "; a warp never landed" : "") + "; sim dropped " + dropped + " use(s)";
            }
            return null;
        }

        static Vec3 toRealPublic(double x, double y, double z) {
            return toReal(x, y, z);
        }

        private static Vec3 toReal(double x, double y, double z) {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, y, z});
        }
    }

    /**
     * {@code 96-ar-1015-reaim} (rightclick-reaim-1015). killer560, 2026-10-15 ("nothing that flags or breaks"): when the
     * server's ray for a warp - traced from the 1.8 eye, 0.27 above the modern sneaking one - meets a block this client's
     * look cannot reach, no click can pair the use and Hypixel drops it; the warp must be held ONE tick and re-aimed to a
     * look whose rays agree. The mismatch is built: an ETHERWARP start node at (6, 20) awaiting a chest clicked with the
     * AOTV held, aimed at the west face of a raised block at (11, F, 20), with a stone block floating at (9, F+1, 20) that
     * only the 1.8 eye's ray meets (geometry found by search, killer560s-mod-logs/reaim-geom.py). He already looks along the
     * warp, so the control (no floating block) sends on its firing tick. The warp waits three ticks after a click made with
     * its own item, and from then on the click takes no use (use-halfclick-turntick-1223): no re-aim, no tick for it. A third
     * run clicks the chest with the Dungeon Breaker, so the warp comes while the click still takes a use: it must land too.
     */
    static final class ArReaimCases {

        private ArReaimCases() {
        }

        private record Run(boolean met, boolean landed, int acted, int dropped, boolean reaimed, boolean noLanding,
                           List<String> off, boolean window, int clickGap, boolean tickHold, int freshHolds) {
        }

        /** Runs per side before giving up on one the chest's window did not land in. */
        private static final int WINDOW_ATTEMPTS = 5;

        static void reaim(ClientGameTestContext ctx) {
            int[] controlChest = {8, F, 23};
            int[] mismatchChest = {8, F, 24};
            Run control = clean(ctx, false, controlChest);
            Run mismatch = clean(ctx, true, mismatchChest);
            // The window costs both sides the same one tick (control 1 -> 2, mismatch 2 -> 3, 2026-10-15/16), and the
            // tick phase that decides it can hold for a whole stretch of a session (5 of 5 mismatch attempts, 2026-10-16
            // run 3 of predeploy-1016). When only one side found a window-free run, look for a window run of the other
            // and compare like with like.
            if (control.window() != mismatch.window()) {
                boolean controlNeeds = !control.window();
                Run other = sameKind(ctx, !controlNeeds, controlNeeds ? controlChest : mismatchChest);
                if (other != null) {
                    if (controlNeeds) {
                        control = other;
                    } else {
                        mismatch = other;
                    }
                }
            }
            println(String.format(Locale.US, "reaim control: %s | mismatch: %s", control, mismatch));
            check(control.window() == mismatch.window(), "the chest's window landed in the warp's ticks on one side only "
                    + "on every attempt - no comparable pair");
            resetRoutes(ctx);
            forgetRunMemory(ctx);
            check(control.met() && control.landed() && control.dropped() == 0 && control.acted() >= 0,
                    "control (no floating block): the warp did not land cleanly - " + control);
            check(!control.reaimed(), "control: a look whose rays agree was re-aimed - it must cost nothing");
            check(mismatch.met(), "mismatch: the chest click never met the await - nothing flew");
            check(mismatch.dropped() == 0 && !mismatch.noLanding(), "mismatch: the server dropped the warp as the chest "
                    + "click's second half (" + mismatch.dropped() + " use(s)) - the client sent a look it could not pair");
            check(mismatch.landed() && mismatch.off().isEmpty(), "mismatch: did not land on the raised block - off " + mismatch.off());
            check(!mismatch.reaimed(), "mismatch: re-aimed for a click three ticks old, which takes no use");
            // Each side's ticks minus its own holds: the click gap, the same-tick hold (a use_item_on already went out this
            // server tick, GrimAC PacketOrderE) and, here only, the sneak's age: no look lands on the block from both eyes, so
            // the route waits out ZeroPingEtherwarp.sneakFresh(2), two ticks under one log line (origin sends on the same tick).
            int base = control.acted() - control.clickGap() - (control.tickHold() ? 1 : 0);
            int most = base + mismatch.clickGap() + (mismatch.tickHold() ? 1 : 0) + (mismatch.freshHolds() > 0 ? 2 : 0);
            check(mismatch.acted() <= most, "mismatch: the warp went " + mismatch.acted() + " tick(s) after firing, the control "
                    + control.acted() + " - the block only the server's ray meets must cost no tick (at most " + most + ")");
            clickSlot = 2;
            Run fresh;
            try {
                fresh = clean(ctx, true, new int[]{9, F, 23});
            } finally {
                clickSlot = 0;
                resetRoutes(ctx);
                forgetRunMemory(ctx);
            }
            println("reaim fresh click: " + fresh);
            check(fresh.met() && fresh.landed() && fresh.dropped() == 0 && !fresh.noLanding() && fresh.off().isEmpty(),
                    "fresh click (Dungeon Breaker): the warp did not land cleanly - " + fresh);
        }

        /** The hotbar slot the chest is clicked with: the warp's own item, or (2) the Dungeon Breaker. */
        private static int clickSlot;

        /**
         * {@link #run} again while the clicked chest's window arrived after the await was met and the warp started over
         * under it (the mod's "window arrived after the await was met" line, mod ar-merge-regress-1015). In the sim the
         * window comes 1-2 ticks after the click, so whether it lands before the use is the client/server tick phase,
         * which drifts through a session: such a run's count is the window's, not the re-aim's. The control read 2 for 1
         * in session runs after 96-ar-1015-pathland, on the rightclick-reaim tip and on merged main alike (2026-10-15).
         */
        private static Run clean(ClientGameTestContext ctx, boolean floating, int[] chest) {
            Run r = null;
            for (int i = 0; i < WINDOW_ATTEMPTS; i++) {
                r = run(ctx, floating, chest);
                if (!r.window()) {
                    break;
                }
                println(String.format(Locale.US, "reaim %s attempt %d: the chest's window arrived after the await was met"
                        + " - acted %d is the window's, run again", floating ? "mismatch" : "control", i + 1, r.acted()));
            }
            return r;
        }

        /** A run of this side WITH the window in it, or null in {@link #WINDOW_ATTEMPTS} tries. */
        private static Run sameKind(ClientGameTestContext ctx, boolean floating, int[] chest) {
            for (int i = 0; i < WINDOW_ATTEMPTS; i++) {
                Run r = run(ctx, floating, chest);
                if (r.window()) {
                    println(String.format(Locale.US, "reaim %s: a window run to pair with the other side's, acted %d",
                            floating ? "mismatch" : "control", r.acted()));
                    return r;
                }
            }
            return null;
        }

        private static Run run(ClientGameTestContext ctx, boolean floating, int[] chest) {
            // The chest is the TEST's click: an aura left on by an earlier scenario in this client clicks it first, in the
            // 10-tick settle, and the await is met before the mark (met=false, acted=-1; 2026-10-16 after 147-lastsecret).
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
            forgetRunMemory(ctx);
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            Map<int[], BlockState> put = new LinkedHashMap<>();
            put.put(new int[]{11, F, 20}, Blocks.STONE.defaultBlockState());
            put.put(chest, Blocks.CHEST.defaultBlockState());
            if (floating) {
                put.put(new int[]{9, F + 1, 20}, Blocks.STONE.defaultBlockState());
            }
            setBlocks(ctx, put);
            // The warp's look: the west face's middle of the raised block, from the sneaking eye at (6.5, F, 20.5).
            double dx = 11.03 - 6.5;
            double drop = 1.27 - 0.5;
            float yaw = relYawTo(6, 20, 11, 20);
            float pitch = (float) Math.toDegrees(Math.atan2(drop, dx));
            JsonObject n = node("ETHERWARP", 6, 20, yaw, pitch);
            n.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 11.5, F + 1.05, 20.5));
            n.addProperty("start", true);
            n.addProperty("awaitEnabled", true);
            n.addProperty("await", "SECRET");
            n.addProperty("amount", 1);
            writeRoute(ctx, List.of(n));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(clickSlot));
            // Already looking along the warp: the server has heard its look, so nothing needs turning in the control.
            tpRel(ctx, 6.5, 20.5, yaw, pitch);
            ctx.waitTicks(10);
            int dropped0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                    "usesTakenAsClickHalf"));
            Vec3 start = ctx.computeOnClient(mc -> ArPathLandCases.toRealPublic(6.5, F, 20.5));
            Vec3 top = ctx.computeOnClient(mc -> ArPathLandCases.toRealPublic(11.5, F + 1, 20.5));
            long m = LogTap.mark();
            startSampling(ctx);
            List<Sample> s;
            boolean met;
            try {
                rightClick(ctx, chest[0], chest[1], chest[2], Direction.UP);
                met = waitFor(ctx, 40, () -> awaitMet(m));
                ctx.runOnClient(mc -> mc.player.closeContainer());
                waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(top) < 0.4));
                ctx.waitTicks(10);
            } finally {
                s = stopSampling(ctx);
                stopRoute(ctx);
            }
            int dropped = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities",
                    "usesTakenAsClickHalf")) - dropped0;
            List<String> off = new ArrayList<>();
            boolean landed = false;
            for (Sample x : s) {
                boolean atStart = Math.hypot(x.pos().x - start.x, x.pos().z - start.z) < 0.35 && Math.abs(x.pos().y - start.y) < 0.35;
                boolean atTop = Math.hypot(x.pos().x - top.x, x.pos().z - top.z) < 0.35 && Math.abs(x.pos().y - top.y) < 0.35;
                landed |= atTop;
                if (!atStart && !atTop && off.size() < 3) {
                    off.add(String.format(Locale.US, "tick %d at %.2f, %.2f, %.2f", x.tick(), x.pos().x, x.pos().y, x.pos().z));
                }
            }
            int acted = -1;
            String line = null;
            for (String l : LogTap.since(m)) {
                if (l.contains("Node #1 ETHERWARP acted")) {
                    line = l;
                }
            }
            if (line != null) {
                java.util.regex.Matcher mm = java.util.regex.Pattern.compile("acted (\\d+) tick").matcher(line);
                if (mm.find()) {
                    acted = Integer.parseInt(mm.group(1));
                }
            }
            int clickGap = 0;
            if (line != null) {
                java.util.regex.Matcher gm = java.util.regex.Pattern.compile("click-gap hold (\\d+) tick").matcher(line);
                if (gm.find()) {
                    clickGap = Integer.parseInt(gm.group(1));
                }
            }
            return new Run(met, landed, acted, dropped, logHas(m, "re-aimed"), logHas(m, "no landing after"), off,
                    logHas(m, "window arrived after the await was met"), clickGap,
                    logHas(m, "a use_item_on already went out this server tick"),
                    (int) LogTap.since(m).stream().filter(l -> l.contains("waiting a tick for the sneak to reach the server")).count());
        }
    }

    /**
     * ar-render-1016: the node renderer caches its geometry and keeps colors in a palette rebuilt when the active node
     * changes. This plays a three-node route and checks, on EVERY frame the renderer drew, that the node it colored as
     * active is the node {@code RouteExecutor.activeNode()} reports at that moment (read by a listener after the
     * default phase of the same render event), and that the highlight really moved (three or more different nodes).
     */
    static final class ArRenderCases {
        private ArRenderCases() {
        }

        private static final String RENDERER = "com.killer560.hub.autoroutes.AutoRoutesRenderer";
        private static volatile boolean sampling;
        private static boolean hooked;
        private static long lastFrames = -1;
        private static int frames;
        private static int mismatches;
        private static String firstMismatch;
        private static final java.util.Set<Object> seen = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());

        private static void hook(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                if (hooked) {
                    return;
                }
                hooked = true;
                var ev = net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES;
                net.minecraft.resources.Identifier after = net.minecraft.resources.Identifier.fromNamespaceAndPath(
                        "testkit", "ar_active_probe");
                ev.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, after);
                ev.register(after, c -> {
                    if (!sampling) {
                        return;
                    }
                    long drawn;
                    try {
                        drawn = ((long[]) ModUnderTest.staticCall(RENDERER, "renderStats", new Class<?>[0],
                                new Object[0]))[3];
                    } catch (Throwable t) {
                        // A jar before ar-render-1016: no frame counter to read. Never throw out of a render event.
                        sampling = false;
                        mismatches++;
                        firstMismatch = "the renderer has no renderStats()/drawnActive() (pre-ar-render jar)";
                        return;
                    }
                    if (drawn == lastFrames) {
                        return; // the renderer did not draw this frame
                    }
                    lastFrames = drawn;
                    Object exec = ModUnderTest.staticCall(EXECUTOR, "activeNode", new Class<?>[0], new Object[0]);
                    Object painted = ModUnderTest.staticCall(RENDERER, "drawnActive", new Class<?>[0], new Object[0]);
                    frames++;
                    if (exec != painted) {
                        mismatches++;
                        if (firstMismatch == null) {
                            firstMismatch = "frame " + frames + ": executor " + exec + ", drawn " + painted;
                        }
                    }
                    if (painted != null) {
                        seen.add(painted);
                    }
                });
            });
        }

        static void activeFrame(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            hook(ctx);
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            List<JsonObject> n = new ArrayList<>();
            n.add(ew(6, 6, 14, 6, true));               // #1
            n.add(ew(14, 6, 22, 6, false));             // #2
            // #3 was a WALK. Since mod c81e0cf0 (2026-10-19, no settle between obvious-mode nodes) a walk node begins,
            // acts and finishes inside its landing tick, so it is never the active node when a frame draws and the
            // case read "only 2 node(s) drawn active". A third etherwarp is in flight for ticks, as #1 and #2 are.
            n.add(ew(22, 6, 22, 14, false));            // #3
            writeRoute(ctx, n);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, 4.5, 6.5, 0f, 0f);
            ctx.waitTicks(10);
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> {
                lastFrames = -1;
                frames = 0;
                mismatches = 0;
                firstMismatch = null;
                seen.clear();
                sampling = true;
            });
            try {
                tpRel(ctx, 6.5, 6.5, -90f, 0f);
                boolean done = waitFor(ctx, 200, () -> logHas(mark, "Node #3 ETHERWARP acted"))
                        && waitLanded(ctx, 22, 14, 40) != null;
                ctx.waitTicks(5);
                check(done, "the route never reached #3 (at " + relPos(ctx) + ")");
            } finally {
                ctx.runOnClient(mc -> sampling = false);
            }
            println("96-ar-1016-activeframe: " + frames + " frame(s) drawn while sampling, " + mismatches
                    + " with a different active node, " + seen.size() + " node(s) drawn active"
                    + (firstMismatch == null ? "" : "; first: " + firstMismatch));
            // Frames, not a fixed count: under nine clients the route's ~10 ticks drew 18 (batch1026-c-ar-1 failed
            // "drew only 18" with 20 required). What the case needs is a drawn frame inside each node's turn, which
            // "3 nodes drawn active" below proves; with mismatches 0 on every one of them.
            check(frames >= 3, "the renderer drew only " + frames + " frame(s) while the route played");
            check(seen.size() >= 3, "only " + seen.size() + " node(s) were ever drawn active - the highlight did not move");
            check(mismatches == 0, mismatches + " frame(s) drew a different active node than the executor's: "
                    + firstMismatch);
        }
    }

    /**
     * aura-skull-place-1016 (killer560, 2026-10-16: "make sure the secret aura for skulls will also place them and count
     * that placing in the await sequence"). The Redstone Key in the arena, answered by the sim's own server
     * ({@code SimRedstoneKey.armForTest}: the key head by Hypixel's profile, a click takes it; a click on the armed
     * redstone block with the key found puts it in - the block goes and a stand wears the key - and counts one secret).
     * Hypixel gives the room's key secret for the PLACING (wiki, Redstone Key: "rewards 1 secret"), not the pickup.
     * <ul>
     *   <li>keyawait, by hand: a node click with no key leaves await:1 unmet; the key pickup meets it once the skull is
     *   gone (stall-1020: his routes count the pickup - Redstone Crypt #1 waits for its chest and the key - though the
     *   room's secret is the placing); the node click with the key meets it and the server has the key in; a teammate's
     *   key (found server-side only) put in by his click meets it once the server's answer shows.</li>
     *   <li>keyaura: Secret Aura (Redstone Key + Place Redstone Key) takes the key and puts it in with no input, while the
     *   route's await:1 waits: two use_item_on packets went out, the server has the key in, the await was met at the
     *   pickup, and the placing followed once the route was done.</li>
     *   <li>keyreach: the node 5.1 from his eye to its center (past the 4.7 skull range): the key is taken (which meets the
     *   await) and the node is not clicked; a node walled in on all six sides, in reach, is never clicked either;
     *   stood in reach of an open node, it goes in.</li>
     * </ul>
     */
    static final class ArRedstoneKeyCases {
        private ArRedstoneKeyCases() {
        }

        private static final String SIM_KEY = "com.killer560.hub.roomsim.SimRedstoneKey";
        private static final String AWAIT = "com.killer560.hub.autoroutes.AwaitEvents";
        private static final String KEY_ROOM = "Testkit Key Room";

        private static boolean hasHook(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                try {
                    Class.forName(SIM_KEY).getMethod("armForTest", net.minecraft.server.level.ServerLevel.class,
                            BlockPos.class, BlockPos.class, String.class);
                    return true;
                } catch (ReflectiveOperationException e) {
                    return false;
                }
            });
        }

        /** Server side: a key at relative (kx, F, kz) (or none) and an armed node at (nx, ny, nz). */
        private static void armKey(ClientGameTestContext ctx, int[] keyAt, int[] nodeAt) {
            BlockPos key = keyAt == null ? null : realNow(ctx, keyAt[0], keyAt[1], keyAt[2]);
            BlockPos node = realNow(ctx, nodeAt[0], nodeAt[1], nodeAt[2]);
            serverRun(ctx, (server, sp) -> ModUnderTest.staticCall(SIM_KEY, "armForTest",
                    new Class<?>[]{net.minecraft.server.level.ServerLevel.class, BlockPos.class, BlockPos.class, String.class},
                    new Object[]{server.overworld(), key, node, KEY_ROOM}));
            ctx.waitTicks(5);
        }

        private static int placed(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_KEY, "placedCount"));
        }

        private static boolean serverAir(ClientGameTestContext ctx, int x, int y, int z) {
            BlockPos p = realNow(ctx, x, y, z);
            AtomicReference<Boolean> air = new AtomicReference<>();
            serverRun(ctx, (server, sp) -> air.set(server.overworld().getBlockState(p).isAir()));
            return Boolean.TRUE.equals(air.get());
        }

        private static boolean premise(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return false;
            }
            if (!hasHook(ctx)) {
                caseSkip = "the jar has no SimRedstoneKey.armForTest (before aura-skull-place-1016)";
                return false;
            }
            return true;
        }

        static void keyAwait(ClientGameTestContext ctx) {
            if (!premise(ctx)) {
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            // The start node's own action: an empty-hand click straight down at the floor - harmless.
            writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
            int[] key = {13, F, 14};
            int[] node = {11, F, 14};
            armKey(ctx, key, node);
            List<String> wrong = new ArrayList<>();
            java.util.function.Consumer<String> note = r -> {
                if (r != null) {
                    wrong.add(r);
                }
            };
            int p0 = placed(ctx);
            note.accept(awaitRun(ctx, "a node click with no key", false,
                    () -> rightClick(ctx, node[0], node[1], node[2], Direction.UP)));
            check(placed(ctx) == p0 && !serverAir(ctx, node[0], node[1], node[2]), "the node took a key nobody had found");
            note.accept(awaitRun(ctx, "our key pickup", true, () -> rightClick(ctx, key[0], key[1], key[2], Direction.UP)));
            check(serverAir(ctx, key[0], key[1], key[2]), "premise: the sim server did not take the key on his click");
            note.accept(awaitRun(ctx, "our click putting the key in", true,
                    () -> rightClick(ctx, node[0], node[1], node[2], Direction.UP)));
            check(placed(ctx) == p0 + 1 && serverAir(ctx, node[0], node[1], node[2]),
                    "premise: the sim server did not put the key in (placed " + (placed(ctx) - p0) + ")");

            // A teammate's key: found on the server only, so the client cannot know - his click is counted on the answer.
            armKey(ctx, null, node);
            serverRun(ctx, (server, sp) -> ModUnderTest.staticCall(SIM_KEY, "foundForTest",
                    new Class<?>[]{String.class}, new Object[]{KEY_ROOM}));
            long m = LogTap.mark();
            note.accept(awaitRun(ctx, "our click putting a teammate's key in", true,
                    () -> rightClick(ctx, node[0], node[1], node[2], Direction.UP)));
            check(placed(ctx) == p0 + 2, "premise: the teammate's key was not put in");
            check(logHas(m, "the server put the key in"), "the teammate's key was not counted on the server's answer");
            println("keyawait: " + (wrong.isEmpty() ? "all sub-runs as expected" : String.join("; ", wrong)));
            check(wrong.isEmpty(), String.join("; ", wrong));
        }

        private static void auraOn(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setAuraRedstoneKey", true);
                ModUnderTest.set(cfg, "setAuraPlaceRedstoneKey", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
        }

        private static void auraOff(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
        }

        static void keyAura(ClientGameTestContext ctx) {
            if (!premise(ctx)) {
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
            int[] key = {13, F, 14};
            int[] node = {11, F, 14};
            armKey(ctx, key, node);
            int p0 = placed(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            check(arm(ctx, 12, 12, 0f, 80f), "the await route did not start");
            long m = LogTap.mark();
            ctx.waitTicks(10);
            check(!logHas(m, "secrets met"), "the await was met before anything was clicked");
            startSampling(ctx);
            try {
                auraOn(ctx);
                boolean met = waitFor(ctx, 120, () -> logHas(m, "secrets met"));
                ctx.waitTicks(10);
                List<Sample> s = stopSampling(ctx);
                int clicks = countOut(s, "use_item_on");
                boolean keyGone = serverAir(ctx, key[0], key[1], key[2]);
                boolean nodeIn = serverAir(ctx, node[0], node[1], node[2]);
                int placedNow = placed(ctx) - p0;
                List<String> lines = new ArrayList<>();
                int pickupAt = -1;
                int placeAt = -1;
                int metAt = -1;
                List<String> log = LogTap.since(m);
                for (int i = 0; i < log.size(); i++) {
                    String l = log.get(i);
                    if (l.contains("you took the redstone key") && pickupAt < 0) {
                        pickupAt = i;
                    }
                    if (l.contains("redstone key put on its redstone block") && placeAt < 0) {
                        placeAt = i;
                    }
                    if (l.contains("secrets met") && metAt < 0) {
                        metAt = i;
                    }
                    if (l.contains("redstone") || l.contains("await") || l.contains("Node #1")) {
                        lines.add(l);
                    }
                }
                lines.forEach(l -> println("keyaura log: " + l));
                println("keyaura: use_item_on " + clicks + ", key taken " + keyGone + ", key in " + nodeIn + " (placed "
                        + placedNow + "), log order pickup " + pickupAt + " / placing " + placeAt + " / met " + metAt);
                check(keyGone, "Secret Aura did not take the key (server side)");
                check(nodeIn && placedNow == 1, "Secret Aura did not put the key in (server side, placed " + placedNow + ")");
                check(clicks >= 2, "only " + clicks + " use_item_on packet(s) went out for the key and its node");
                check(met, "the route's await:1 was never met by the aura's pickup");
                check(pickupAt >= 0 && placeAt > pickupAt, "the log does not show the pickup, then the placing");
                check(metAt > pickupAt, "the await was met before the key was taken (met line " + metAt + ", pickup "
                        + pickupAt + ")");
            } finally {
                auraOff(ctx);
                stopRoute(ctx);
            }
        }

        static void keyReach(ClientGameTestContext ctx) {
            if (!premise(ctx)) {
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            writeRoute(ctx, List.of(handUse(12, 12, 0f, 80f, true, 1)));
            // Out of reach: eye (12.5, F+1.62, 12.5) to the node's center (12.5, F+0.5, 17.5) is 5.12, past 4.7.
            // Its own key spot: Secret Aura's done-set (per block, per run) still holds keyaura's (13, F, 14).
            int[] key = {14, F, 13};
            int[] far = {12, F, 17};
            armKey(ctx, key, far);
            int p0 = placed(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            check(arm(ctx, 12, 12, 0f, 80f), "the await route did not start");
            long m = LogTap.mark();
            try {
                auraOn(ctx);
                boolean taken = waitFor(ctx, 80, () -> serverAir(ctx, key[0], key[1], key[2]));
                ctx.waitTicks(40);
                boolean farIn = serverAir(ctx, far[0], far[1], far[2]);
                boolean metFar = logHas(m, "secrets met");
                double d = ctx.computeOnClient(mc -> Vec3.atCenterOf(realNow0(far)).distanceTo(mc.player.getEyePosition()));
                println(String.format(Locale.US, "keyreach far: key taken %s, node %.2f from the eye put in %s, await met %s",
                        taken, d, farIn, metFar));
                check(taken, "premise: Secret Aura did not take the key");
                check(d > 4.7, "premise: the far node is only " + d + " from the eye");
                check(!farIn && placed(ctx) == p0, "Secret Aura put the key in a node " + d + " from his eye");
                // stall-1020: the pickup is one await event (his routes count it), so await:1 is met by it here.
                check(metFar, "the await was not met by the key's pickup");
                stopRoute(ctx);

                // In reach but walled in: every face against stone. Never clicked.
                // Eye (12.5, F+1.62, 12.5) to its center (9.5, F+0.5, 12.5) is 3.2.
                // Walled in BEFORE it is armed: the first run armed it first and the aura put the key in at once.
                int[] boxed = {9, F, 12};
                setBlocks(ctx, Map.of(new int[]{8, F, 12}, Blocks.STONE.defaultBlockState(),
                        new int[]{10, F, 12}, Blocks.STONE.defaultBlockState(),
                        new int[]{9, F, 11}, Blocks.STONE.defaultBlockState(),
                        new int[]{9, F, 13}, Blocks.STONE.defaultBlockState(),
                        new int[]{9, F + 1, 12}, Blocks.STONE.defaultBlockState()));
                startSampling(ctx);
                armKey(ctx, null, boxed);
                tpRel(ctx, 12.5, 12.5, 0f, 30f);
                ctx.waitTicks(40);
                int boxedClicks = countOut(stopSampling(ctx), "use_item_on");
                boolean boxedIn = serverAir(ctx, boxed[0], boxed[1], boxed[2]);
                println("keyreach boxed: " + boxedClicks + " use_item_on, put in " + boxedIn);
                check(boxedClicks == 0 && !boxedIn, "Secret Aura clicked a node with no face open to air ("
                        + boxedClicks + " use_item_on)");

                // The far node again, now in reach (the boxed one stays walled in): it goes in.
                tpRel(ctx, 12.5, 15.5, 0f, 30f);
                boolean in = waitFor(ctx, 60, () -> serverAir(ctx, far[0], far[1], far[2]));
                println("keyreach near: the far node put in once in reach " + in);
                check(in, "Secret Aura never put the key in once the node was in reach");
            } finally {
                auraOff(ctx);
                stopRoute(ctx);
            }
        }

        private static BlockPos realNow0(int[] p) {
            return real(ModUnderTest.staticCall(FRAME, "current"), p[0], p[1], p[2]);
        }
    }

    /**
     * killer560, 2026-10-16: "make sure you never have secret aura grab secrets while it is auto routing unless it is on
     * an await node ... It can pick up items cause you cannot stop that but that is it".
     * <ul>
     * <li>96-ar-1016-auranoawait: a WALK route sprints him past a floor lever, a chest and a Wither Essence skull, each
     * within 2 blocks, and over a dropped item; Secret Aura is on. Zero use_item_on go out, the lever stays off, the
     * item is picked up. Then, no route running, he stands among the same three blocks and the aura clicks them all
     * (the control: the aura would have taken them).</li>
     * <li>96-ar-1016-auraawait: the start node waits on await:3 with the same three kinds in reach. The aura clicks
     * them, the await is met 3/3, and the route walks on to its next node and completes.</li>
     * </ul>
     */
    static final class ArAuraAwaitCases {
        private ArAuraAwaitCases() {
        }

        /** Hypixel's Wither Essence skull profile id (SecretAuraRulesTests 842). */
        private static final String ESSENCE_ID = "[I;677717835,815216974,-2125861790,-1670195120]";

        private static void essence(ClientGameTestContext ctx, int[] at) {
            BlockPos p = realNow(ctx, at[0], at[1], at[2]);
            serverRun(ctx, (server, sp) -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(),
                    "setblock " + p.getX() + " " + p.getY() + " " + p.getZ()
                            + " minecraft:player_head[rotation=8]{profile:{id:" + ESSENCE_ID + ",name:\"WitherEssence\"}}"));
            ctx.waitTicks(5);
            boolean read = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.secrets.SecretsFeature", "isWitherEssence",
                    new Class<?>[]{net.minecraft.world.level.BlockGetter.class, BlockPos.class}, new Object[]{mc.level, p}));
            check(read, "premise: the client does not read the skull at " + p.toShortString() + " as Wither Essence");
        }

        private static void auraOn(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(CHEAT_CFG);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraChests", true);
                ModUnderTest.set(cfg, "setAuraEssence", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
        }

        private static void auraOff(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled"));
        }

        private static JsonObject walk(int x, int z, boolean start, int await) {
            JsonObject o = node("WALK", x, z, 0f, 0f);
            if (start) {
                o.addProperty("start", true);
            }
            if (await > 0) {
                o.addProperty("awaitEnabled", true);
                o.addProperty("await", "SECRET");
                o.addProperty("amount", await);
            }
            return o;
        }

        /** A chest's window the aura opened: closed at once, as Auto Close Chest would (the aura waits under a screen). */
        private static void closeScreens(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                if (McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                    mc.player.closeContainer();
                }
            });
        }

        private static boolean itemsNear(ClientGameTestContext ctx, double x, double z) {
            Vec3 c = ctx.computeOnClient(mc -> (Vec3) ModUnderTest.staticCall(COORDS, "toReal",
                    new Class<?>[]{ModUnderTest.staticCall(FRAME, "current").getClass(), double.class, double.class,
                            double.class}, new Object[]{ModUnderTest.staticCall(FRAME, "current"), x, (double) F, z}));
            AtomicReference<Boolean> any = new AtomicReference<>();
            serverRun(ctx, (server, sp) -> any.set(!server.overworld().getEntitiesOfClass(
                    net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(c, c).inflate(1.5)).isEmpty()));
            return Boolean.TRUE.equals(any.get());
        }

        private static void dropItem(ClientGameTestContext ctx, double x, double z) {
            Vec3 c = ctx.computeOnClient(mc -> (Vec3) ModUnderTest.staticCall(COORDS, "toReal",
                    new Class<?>[]{ModUnderTest.staticCall(FRAME, "current").getClass(), double.class, double.class,
                            double.class}, new Object[]{ModUnderTest.staticCall(FRAME, "current"), x, (double) F, z}));
            forgetChestClicks(ctx);
            serverRun(ctx, (server, sp) -> {
                var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), c.x, c.y + 0.1, c.z,
                        secretDrop(net.minecraft.world.item.Items.BONE));
                item.setNoPickUpDelay();
                item.setDeltaMovement(Vec3.ZERO);
                server.overworld().addFreshEntity(item);
            });
        }

        /** Closest his eye came to the block's center over the samples (feet + 1.62). */
        private static double closest(ClientGameTestContext ctx, List<Sample> s, int[] at) {
            Vec3 c = Vec3.atCenterOf(realNow(ctx, at[0], at[1], at[2]));
            double best = Double.MAX_VALUE;
            for (Sample x : s) {
                if (x.pos() != null) {
                    best = Math.min(best, x.pos().add(0, 1.62, 0).distanceTo(c));
                }
            }
            return best;
        }

        static void noAwait(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes and Secret Aura are cheat-build features";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            // Blocks no other aura case of the 96-ar arena uses: the aura's done-set is per block for the whole run, and
            // keyreach's key spot (14, F, 13) was this case's first lever - its control then never clicked it.
            int[] lever = {20, F, 11};
            int[] chest = {16, F, 13};
            int[] skull = {20, F, 15};
            setBlocks(ctx, Map.of(lever, floorLever(), chest, Blocks.CHEST.defaultBlockState()));
            essence(ctx, skull);
            // #1 sprints him along +z from (18, 6) until he runs into #2, an UNSNEAK at (18, 25) that sends nothing.
            writeRoute(ctx, List.of(walk(18, 6, true, 0), node("UNSNEAK", 18, 25, 0f, 0f)));
            auraOn(ctx);
            try {
                dropItem(ctx, 18.5, 9.5);
                startSampling(ctx);
                long m = LogTap.mark();
                check(arm(ctx, 18, 6, 0f, 0f), "the walk route did not start");
                boolean done = waitFor(ctx, 120, () -> {
                    closeScreens(ctx);
                    return logHas(m, "\" complete") || logHas(m, "Stopped");
                });
                ctx.waitTicks(10);
                List<Sample> s = stopSampling(ctx);
                int clicks = countOut(s, "use_item_on");
                boolean leverFlipped = leverOn(ctx, lever[0], lever[1], lever[2]);
                boolean picked = logHas(m, "item picked up by you") && !itemsNear(ctx, 18.5, 9.5);
                double dl = closest(ctx, s, lever);
                double dc = closest(ctx, s, chest);
                double ds = closest(ctx, s, skull);
                println(String.format(Locale.US, "auranoawait route: complete %s, use_item_on %d, lever on %s, item picked up"
                        + " %s, closest eye to lever %.2f / chest %.2f / skull %.2f", done && logHas(m, "\" complete"),
                        clicks, leverFlipped, picked, dl, dc, ds));
                for (String l : LogTap.since(m)) {
                    if (l.contains("AutoRoutes") && (l.contains("clicked by you") || l.contains("await") || l.contains("Node #"))) {
                        println("auranoawait log: " + l);
                    }
                }
                check(done && logHas(m, "\" complete"), "premise: the walk route did not run to its end");
                check(dl < 3.0 && dc < 3.0 && ds < 3.0, "premise: the route did not take him past all three in reach");
                check(clicks == 0, "Secret Aura sent " + clicks + " use_item_on during a non-await stretch of the route");
                check(!leverFlipped, "the lever was flipped during the route");
                // Not the route start's lookback lines: AwaitEvents.begin names every secret he got before the start
                // ("... (clicked by you, key found) 80 tick(s) before the route started ..."), and in a full 96-ar
                // session 96-ar-1016-keyreach's key placement is still there - batch1026-c-ar-1 failed on that line.
                String clickDuring = null;
                for (String l : LogTap.since(m)) {
                    if (l.contains("clicked by you") && !l.contains("before the route started")) {
                        clickDuring = l;
                        break;
                    }
                }
                check(clickDuring == null, "a secret block was clicked during the route: " + clickDuring);
                check(picked, "the item on his path was not picked up");

                // Control: no route running, the same three blocks in reach - the aura takes them, as before.
                check(!running(ctx), "premise: the route is still running");
                startSampling(ctx);
                tpRel(ctx, 18.5, 13.5, 0f, 30f);
                boolean took = waitFor(ctx, 100, () -> {
                    closeScreens(ctx);
                    return leverOn(ctx, lever[0], lever[1], lever[2])
                            && ctx.computeOnClient(m2 -> (Boolean) ModUnderTest.staticCall(
                                    "com.killer560.hub.cheatutils.SecretAuraFeature", "isDone",
                                    new Class<?>[]{BlockPos.class}, new Object[]{realNow0(chest)}));
                });
                // The skull is clicked by distance order too; give it the aura's cooldown and retry spacing.
                waitFor(ctx, 40, () -> {
                    closeScreens(ctx);
                    return false;
                });
                List<Sample> sc = stopSampling(ctx);
                int controlClicks = countOut(sc, "use_item_on");
                println("auranoawait control (no route): lever and chest taken " + took + ", use_item_on " + controlClicks);
                check(took, "control: with no route running Secret Aura did not take the lever and the chest");
                check(controlClicks >= 3, "control: with no route running Secret Aura sent only " + controlClicks
                        + " use_item_on for a lever, a chest and an essence skull");
            } finally {
                auraOff(ctx);
                closeScreens(ctx);
                stopRoute(ctx);
            }
        }

        static void await(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes and Secret Aura are cheat-build features";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            // Its own blocks: Secret Aura's done-set (per block, per run) still holds auranoawait's.
            int[] lever = {22, F, 11};
            int[] chest = {18, F, 11};
            int[] skull = {21, F, 8};
            setBlocks(ctx, Map.of(lever, floorLever(), chest, Blocks.CHEST.defaultBlockState()));
            essence(ctx, skull);
            writeRoute(ctx, List.of(walk(20, 10, true, 3), node("UNSNEAK", 20, 22, 0f, 0f)));
            try {
                startSampling(ctx);
                check(arm(ctx, 20, 10, 0f, 0f), "the await route did not start");
                long m = LogTap.mark();
                ctx.waitTicks(5);
                check(!logHas(m, "secrets met"), "premise: the await was met before the aura was on");
                auraOn(ctx);
                boolean met = waitFor(ctx, 160, () -> {
                    closeScreens(ctx);
                    return logHas(m, "await 3/3 secrets met");
                });
                boolean done = waitFor(ctx, 120, () -> {
                    closeScreens(ctx);
                    return logHas(m, "\" complete") || logHas(m, "Stopped");
                });
                List<Sample> s = stopSampling(ctx);
                int clicks = countOut(s, "use_item_on");
                boolean leverFlipped = leverOn(ctx, lever[0], lever[1], lever[2]);
                int metAt = logIndex(m, "secrets met");
                int completeAt = logIndex(m, "\" complete");
                for (String l : LogTap.since(m)) {
                    if (l.contains("AutoRoutes") && (l.contains("clicked by you") || l.contains("await")
                            || l.contains("Node #") || l.contains("complete") || l.contains("Stopped"))) {
                        println("auraawait log: " + l);
                    }
                }
                println("auraawait: await met " + met + ", route complete " + (completeAt >= 0) + ", use_item_on " + clicks
                        + ", lever on " + leverFlipped);
                check(met, "the await:3 was never met by Secret Aura's clicks");
                check(clicks >= 3, "only " + clicks + " use_item_on went out on the await node");
                check(leverFlipped, "the lever was not flipped on the await node");
                check(logHas(m, "chest at") && logHas(m, "lever at") && logHas(m, "skull at"),
                        "the await did not count a chest, a lever and a skull");
                check(done && completeAt > metAt, "the route did not continue to its end after the await was met");
            } finally {
                auraOff(ctx);
                closeScreens(ctx);
                stopRoute(ctx);
            }
        }

        private static BlockPos realNow0(int[] p) {
            return real(ModUnderTest.staticCall(FRAME, "current"), p[0], p[1], p[2]);
        }
    }

    /**
     * {@code 96-ar-1026-range-savedoff / -on / -noitem} (mod ar-range-1026, routes-replan-range). A routes file shared
     * with a player who has fewer Transmission Tuners keeps path warps his item cannot reach. With an etherwarp item
     * in the hotbar, {@code RoutePathPlanner.withinReach} makes a pair stale when a saved hop's target block is farther
     * than {@code ClearExecutor.hopRange() + 0.5} from the hop origin's sneaking eye, so it is planned again.
     *
     * <p>The savedoff and on cases fly in Museum (2x2): a 1x1 room holds no straight line of 57.5 blocks. A strip on relative
     * x 4..8, z 3..61 is cleared on a stone floor, and the pair is PATH #1 at (6.5, 3.5), start, and PATH #2 at (6.5, 61.5),
     * with ONE saved warp from #1 onto block (6, F-1, 61): 57.51 from the eye to the block's nearest point - what the
     * floor planner saves with the sim's fully tuned Aspect of the Void (57 + 4 = 61, hop range 60), and out of reach of
     * an untuned one (57, hop range 56, judged against 56.5). The noitem case needs no flight and uses the session room.
     */
    static final class ArRangeCases {

        private static final String HOPPER = "com.killer560.hub.pathfinding.EtherwarpHopper";
        /** Origin block of the long warp, and the block it lands on (relative; y is the arena floor F-1). */
        private static final int OX = 6;
        private static final int OZ = 3;
        private static final int TZ = 61;

        private ArRangeCases() {
        }

        // ------------------------------------------------------------------------------------------- cases

        /** A saved "replanForRange": false is ignored: a tuned item flies the warp as saved, a short one replans it. */
        static void savedOff(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                loadSavedReplanOff(ctx);
                giveAotv(ctx, 4);
                writeLongPair(ctx);
                // ---- tuned AOTV (61): the saved warp is kept and flown ----
                check(withinReach(ctx) && valid(ctx), "61-range AOTV: the saved warp is not kept");
                int plans0 = plans(ctx);
                long m = LogTap.mark();
                Flight g = replay(ctx, 200);
                println("range-savedoff 61: landed " + (g.landed != null) + ", uses " + g.uses + ", plans " + plans(ctx));
                check(g.landed != null && logHas(m, "PATH: flying 1 saved warp(s)"), "61-range AOTV: the saved warp was "
                        + "not flown onto #2 (at " + relPos(ctx) + ")");
                check(g.uses == 1 && plans(ctx) == plans0, "61-range replay sent " + g.uses + " use_item or planned");
                stopRoute(ctx);
                // ---- untuned AOTV (57): out of its reach, so planned again although the file said off ----
                giveAotv(ctx, 0);
                check(!withinReach(ctx) && !valid(ctx), "saved replanForRange=false, 57-range AOTV: the warp of "
                        + fmt(longHopReach()) + " is still kept");
                long m2 = LogTap.mark();
                Flight f = replay(ctx, 600);
                println("range-savedoff 57: landed " + (f.landed != null) + ", uses " + f.uses + ", plans " + plans(ctx));
                check(logHas(m2, "planning them once") && plans(ctx) == plans0 + 1, "57-range AOTV: not planned once");
                check(f.landed != null, "57-range AOTV: the replanned path did not land on #2 (at " + relPos(ctx) + ")");
            });
        }

        /** Writes the old off switch into the settings file and loads it, as a player who saved it off would. */
        private static void loadSavedReplanOff(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "save", new Class<?>[]{}, new Object[]{});
                java.nio.file.Path p = (java.nio.file.Path) dev.testkit.gametest.mod.Mod.field(AR_CONFIG, "CONFIG_PATH");
                try {
                    JsonObject o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p)).getAsJsonObject();
                    o.addProperty("replanForRange", false);
                    java.nio.file.Files.writeString(p, o.toString());
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                ModUnderTest.staticCall(AR_CONFIG, "load", new Class<?>[]{}, new Object[]{});
            });
        }

        /** A 57-range AOTV: the long warp makes the pair stale, it is planned again within 56.5, and lands. */
        static void on(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                // ---- control: a 61-range item reaches the hop, so it is kept ----
                giveAotv(ctx, 4);
                writeLongPair(ctx);
                check(withinReach(ctx) && valid(ctx), "61-range AOTV: the saved 57.5 warp is within 60.5 and "
                        + "must be kept");
                // ---- 57-range item: stale ----
                giveAotv(ctx, 0);
                check(!withinReach(ctx), "57-range AOTV: withinReach kept a warp of " + fmt(longHopReach())
                        + " against 56.5");
                check(!valid(ctx), "57-range AOTV: the pair is still valid");
                int plans0 = plans(ctx);
                long m = LogTap.mark();
                Flight f = replay(ctx, 600);
                List<double[]> hops = hops(ctx);
                StringBuilder hs = new StringBuilder();
                double worst = 0;
                for (double[] h : hops) {
                    double r = reach(h[0], h[1], h[2], (int) h[3], (int) h[4], (int) h[5]);
                    worst = Math.max(worst, r);
                    hs.append(String.format(Locale.US, " [%.1f %.1f %.1f -> %d %d %d: %.2f]", h[0], h[1], h[2], (int) h[3],
                            (int) h[4], (int) h[5], r));
                }
                println("range-on 57: landed " + (f.landed != null) + ", uses " + f.uses + ", plans " + plans0 + " -> "
                        + plans(ctx) + ", " + hops.size() + " warp(s) saved:" + hs);
                for (String l : LogTap.since(m)) {
                    if (l.contains("PATH") || l.contains("Path #") || l.contains("etherwarp refused") || l.contains("Stopped")) {
                        println("range-on 57 log: " + l);
                    }
                }
                check(logHas(m, "planning them once"), "57-range AOTV: the route did not plan the pair again");
                check(plans(ctx) == plans0 + 1, "planned " + (plans(ctx) - plans0) + " time(s), expected once");
                check(f.landed != null, "setting ON: the replanned path did not land him on #2 (6, " + TZ + "); at "
                        + relPos(ctx));
                check(hops.size() >= 2, "the replanned path has " + hops.size() + " warp(s); 57.5 blocks at range 56 needs 2");
                check(worst <= 56.5, "a replanned warp reaches " + fmt(worst) + ", beyond the 57-range item's 56.5");
                double[] last = hops.get(hops.size() - 1);
                check((int) last[3] == OX && (int) last[4] == F - 1 && (int) last[5] == TZ, "the replanned path does not end "
                        + "on #2's block (" + OX + ", " + (F - 1) + ", " + TZ + "): " + hs);
                check(logHas(m, "PATH: flying " + hops.size() + " saved warp(s)"), "the route did not fly the "
                        + hops.size() + " replanned warp(s)");
                check(f.uses == hops.size(), "sent " + f.uses + " use_item for " + hops.size() + " replanned warp(s)");
                check(hopCount(ctx) == hops.size(), "the routes file holds " + hopCount(ctx) + " warp(s), memory "
                        + hops.size());
                check(withinReach(ctx) && valid(ctx), "the replanned pair is not valid for the 57-range item");
                stopRoute(ctx);
                // ---- replay: the new warps are kept, nothing plans again ----
                long m2 = LogTap.mark();
                Flight g = replay(ctx, 300);
                println("range-on 57 replay: landed " + (g.landed != null) + ", uses " + g.uses + ", plans " + plans(ctx));
                check(g.landed != null, "the replay of the replanned path did not land on #2");
                check(plans(ctx) == plans0 + 1 && !logHas(m2, "planning them once"), "the replay planned again");
                check(g.uses == hops.size(), "the replay sent " + g.uses + " use_item for " + hops.size() + " warp(s)");
            });
        }

        /** No etherwarp item in the hotbar: the long warp is kept (his range is unknown). */
        static void noItem(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            giveHotbar(ctx);
            tpRel(ctx, 20.5, 20.5, 0f, 0f);   // off the pair's tiles: nothing here may fire
            ctx.waitTicks(5);
            try {
                writeLongPair(ctx);
                int plans0 = plans(ctx);
                long m = LogTap.mark();
                giveSlot(ctx, 0, null);
                boolean none = waitFor(ctx, 40, () -> hopperRange(ctx) == 0.0);
                println("range-noitem: EtherwarpHopper.range() " + hopperRange(ctx) + ", hop reach " + fmt(longHopReach()));
                check(none, "premise: an etherwarp item is still in the hotbar (range " + hopperRange(ctx) + ")");
                check(withinReach(ctx), "no etherwarp item: withinReach said false - the unknown range replans");
                check(valid(ctx), "no etherwarp item: the pair is not valid");
                // ---- control on the same node: with a 57-range item the same warp IS stale, with 61 it is kept ----
                giveAotv(ctx, 0);
                check(!withinReach(ctx), "control: a 57-range AOTV did not make the " + fmt(longHopReach())
                        + " warp stale - the no-item answer would mean nothing");
                giveAotv(ctx, 4);
                check(withinReach(ctx), "control: a 61-range AOTV made the warp stale");
                giveSlot(ctx, 0, null);
                waitFor(ctx, 40, () -> hopperRange(ctx) == 0.0);
                check(withinReach(ctx), "no etherwarp item again: withinReach said false");
                ctx.waitTicks(10);
                check(plans(ctx) == plans0 && !logHas(m, "planning"), "something planned the pair during the case");
                check(hopCount(ctx) == 1, "the saved warp changed (" + hopCount(ctx) + " now)");
            } finally {
                resetRoutes(ctx);
                giveHotbar(ctx);
            }
        }

        // ------------------------------------------------------------------------------------------- acslow-1115

        /** The two-hop pair's middle landing block and its end (relative z; x is OX, y the floor F-1). */
        private static final int MZ = 20;
        private static final int EZ = 40;

        /**
         * acslow-1115: a saved path hop with a block now standing in its line (his Slime #9 hop 2, 2026-11-15) was held
         * until a left click - 41 ticks stepping onto the spot he stood on, then with no limit. Now the rest of the pair is
         * planned again from where he stands and flown. A 3-high wall across the strip at z 30 blocks hop 2; he must reach
         * #2 inside {@link #REPLAN_BOUND} ticks, the replan counted once, the saved hops untouched.
         */
        static void acslowBlocked(ClientGameTestContext ctx) {
            acslowCase(ctx, "blocked", () -> setBlocks(ctx, wallAt30(Blocks.STONE)), "no look from here lands on", REPLAN_BOUND, null);
        }

        /**
         * arholds-1123: a held hop's replan flies the floor graph's plan at once, never after an exact proof. His
         * 2026-11-22 Slime #7 stood 17 ticks while the proof (842 ms) showed the graph's 5 warps, found in 1.6 ms, were
         * the fewest. The acslow wall: from the middle landing no single warp clears it, so the graph's plan is 2 warps
         * and the old jar ran its proof (logged "[Path] exact: ...") before flying them.
         */
        static void graphFirst(ClientGameTestContext ctx) {
            acslowCase(ctx, "graphfirst", () -> setBlocks(ctx, wallAt30(Blocks.STONE)), "no look from here lands on", REPLAN_BOUND, m1 -> {
                List<String> log = LogTap.since(m1);
                boolean twoPlus = log.stream().anyMatch(l -> l.contains("new warp(s) from here") && !l.contains("flying 1 new"));
                check(twoPlus, "premise: the replan did not fly 2+ new warps (a 1-warp plan has no proof to skip)");
                String proof = log.stream().filter(l -> l.contains("[Path] exact:")).findFirst().orElse(null);
                check(proof == null, "the replan waited for an exact proof before flying the graph's plan: " + proof);
            });
        }

        /** acslow-1115: hop 1's landing block gone (his Withermancer #4 hop 1, 90 ticks waiting for it): planned again. */
        static void acslowGone(ClientGameTestContext ctx) {
            acslowCase(ctx, "gone", () -> {
                Map<int[], BlockState> hole = new HashMap<>();
                hole.put(new int[]{OX, F - 1, MZ}, Blocks.AIR.defaultBlockState());
                setBlocks(ctx, hole);
            }, "landing block", REPLAN_BOUND, m1 -> {
                // arwarp20-1202: the chunk is loaded, so the missing block is planned round at once (20 ticks before).
                java.util.regex.Matcher held = LogTap.since(m1).stream().map(l -> java.util.regex.Pattern
                        .compile("missing for (\\d+) tick").matcher(l)).filter(java.util.regex.Matcher::find).findFirst().orElse(null);
                check(held != null, "no \"missing for N tick(s)\" line - nothing was planned round the missing block");
                check(Integer.parseInt(held.group(1)) <= 2, "the missing block was waited for " + held.group(1) + " tick(s)");
            });
        }

        // ------------------------------------------------------------------------------------------- routeaim-1223

        /** A flight of a route written for it: whether the route came to its end, uses sent, ticks from arming, where he is. */
        private record Out(boolean ended, int uses, long took, Vec3 at) {

            boolean on(int z) {
                return Math.floor(at.x) == OX && Math.floor(at.z) == z && Math.abs(at.y - F) < 0.2;
            }
        }

        /** Onto #1's tile as {@link #replay} does, then until the route ends or {@code ticks} passed. */
        private static Out flyOut(ClientGameTestContext ctx, String tag, int ticks, JsonObject... nodes) {
            writeRoute(ctx, List.of(nodes));
            JsonArray saved = fileNodes(ctx);
            forgetRunMemory(ctx);
            tpRel(ctx, OX + 0.5, OZ + 3.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            startSampling(ctx);
            long t0 = serverTime(ctx);
            tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
            boolean ended = waitFor(ctx, ticks, () -> logHas(m, "complete") || logHas(m, "Stopped"));
            long took = serverTime(ctx) - t0;
            ctx.waitTicks(5);
            Out o = new Out(ended, useTicks(stopSampling(ctx)).size(), took, relPos(ctx));
            println(tag + ": " + o);
            printWarps(tag, m);
            check(saved.equals(fileNodes(ctx)), tag + ": the flight changed the saved nodes");
            return o;
        }

        private static void printWarps(String tag, long mark) {
            for (String l : LogTap.since(mark)) {
                if (l.contains("Etherwarp") || l.contains("ETHERWARP") || l.contains("Stopped") || l.contains("complete")) {
                    println(tag + " log: " + l);
                }
            }
        }

        /**
         * routeaim-1223: an etherwarp node that cannot warp as saved plans the way onto its landing from where he stands and
         * flies it, as a path pair does; it held until his left click. His Pit #13 (2026-12-23 11:11, 62 ticks): a landing
         * 57.9 blocks from the node, 57 for his item.
         */
        static void ewReach(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                check(longHopReach() > 57.0, "premise: block (6, 61) is " + longHopReach() + " from #1's eye, within his 57");
                int r0 = replans(ctx);
                Out c = flyOut(ctx, "ewplan-reach control", 60, ew(OX, OZ, OX, EZ, true));
                check(c.ended && c.on(EZ) && c.uses == 1 && replans(ctx) == r0, "control: a node in reach did not fly as saved: " + c);
                long m = LogTap.mark();
                Out o = flyOut(ctx, "ewplan-reach", 100, ew(OX, OZ, OX, TZ, true));
                check(o.on(TZ), "a landing past his item's reach was never flown to: " + o);
                check(o.ended && o.uses == 2 && o.took <= REPLAN_BOUND, "want 2 planned warps in " + REPLAN_BOUND + " ticks: " + o);
                check(replans(ctx) == r0 + 1 && logHas(m, "for 1 tick(s) - planning the rest of node #1's way again"),
                        "a landing no look can reach was held before the way onto it was planned");
            });
        }

        /**
         * routeaim-1223: his Slime #14 (2026-12-23 11:43, 74 ticks until his click): a chest stands on its landing, one block up
         * and 1.4 across from him, so his look meets the side of the block under it, and nothing comes after it. Done where he stands; from far off the nearest landing is flown to. A
         * node that an acting one follows still holds for its own landing: that one fires there and nowhere else (a warp after
         * it is {@link #ewCoveredOnward}).
         */
        static void ewCovered(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                setBlocks(ctx, Map.of(new int[]{OX + 1, F, OZ + 1}, Blocks.STONE.defaultBlockState(),
                        new int[]{OX + 1, F + 1, OZ + 1}, Blocks.CHEST.defaultBlockState()));
                JsonObject up = ew(OX, OZ, OX + 1, OZ + 1, true);
                up.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", OX + 1.5, F + 1.05, OZ + 1.5));
                up.addProperty("pitch", (float) Math.toDegrees(Math.atan2(0.77, Math.sqrt(2)))); // the middle of the stone's side
                long m1 = LogTap.mark();
                Out near = flyOut(ctx, "ewplan-covered near", 60, up);
                check(near.ended && near.uses == 0 && near.on(OZ) && logHas(m1, "as near as a warp gets"),
                        "beside its covered landing the last node was not done where he stands: " + near);
                setBlocks(ctx, Map.of(new int[]{OX, F, MZ}, Blocks.STONE.defaultBlockState()));
                Out far = flyOut(ctx, "ewplan-covered far", 100, ew(OX, OZ, OX, MZ, true));
                check(far.ended && far.at.distanceTo(new Vec3(OX + 0.5, F, MZ + 0.5)) <= 1.6,
                        "the last node with a covered landing did not go to the nearest one: " + far);
                long m3 = LogTap.mark();
                Out held = flyOut(ctx, "ewplan-covered held", 40, ew(OX, OZ, OX, MZ, true), node("UNSNEAK", OX, MZ, 0f, 0f));
                check(!held.ended && held.uses == 0 && running(ctx) && logHas(m3, "no look from here lands on"),
                        "a node another one follows did not hold for its own landing: " + held);
                setBlocks(ctx, Map.of(new int[]{OX, F, MZ}, Blocks.AIR.defaultBlockState()));
                check(waitLanded(ctx, OX, MZ, 60) != null, "its landing free again, the route did not fly on (at "
                        + relPos(ctx) + ")");
            });
        }

        /**
         * slime-topchest-0101: Slime's top chest shows itself to whoever stands on its block, so the route warps beside it
         * and then onto that block. Someone else showed it already: the chest stands on that last landing, and the route is
         * over on the tick he lands beside it, with no second warp and no standstill.
         */
        static void ewCoveredBeside(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                setBlocks(ctx, Map.of(new int[]{OX + 1, F, MZ + 1}, Blocks.STONE.defaultBlockState()));
                JsonObject up = ew(OX, MZ, OX + 1, MZ + 1, false);
                up.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", OX + 1.5, F + 1.05, MZ + 1.5));
                up.addProperty("pitch", (float) Math.toDegrees(Math.atan2(0.77, Math.sqrt(2))));
                Out one = flyOut(ctx, "covered-beside one warp", 80, ew(OX, OZ, OX, MZ, true));
                check(one.ended && one.uses == 1 && one.on(MZ), "control: the warp beside it alone: " + one);
                Out open = flyOut(ctx, "covered-beside free", 80, ew(OX, OZ, OX, MZ, true), up);
                check(open.ended && open.uses == 2 && open.at.distanceTo(new Vec3(OX + 1.5, F + 1, MZ + 1.5)) < 0.6,
                        "control: with no chest yet the route did not end on its block: " + open);
                setBlocks(ctx, Map.of(new int[]{OX + 1, F + 1, MZ + 1}, Blocks.CHEST.defaultBlockState()));
                long m = LogTap.mark();
                Out there = flyOut(ctx, "covered-beside chest there", 80, ew(OX, OZ, OX, MZ, true), up);
                check(there.ended && there.uses == 1 && there.on(MZ) && logHas(m, "as near as a warp gets"),
                        "the chest already there: the route did not end beside it: " + there);
                check(there.took <= one.took + 1, "it stood beside the chest: " + there.took + " ticks, " + one.took
                        + " for the warp alone");
            });
        }

        /**
         * nolook-lands-0101: a head stands on an etherwarp node's landing for good (Bridges (53, 53, 15) in all 12 rooms
         * seen, 2026-12-31: two routes stood 60 ticks and were given up) and only a warp comes after it: that warp's own end
         * is flown to from where he stands. After an etherwarp node and after a path pair; the head away, both fly as saved.
         */
        static void ewCoveredOnward(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                JsonObject from = node("PATH", OX, MZ, 0f, 0f);
                from.addProperty("pair", 1);
                from.addProperty("planFrom", String.format(Locale.US, "%.6f %.6f %.6f", OX + 0.5, (double) F, MZ + 0.5));
                from.addProperty("planTo", String.format(Locale.US, "%.6f %.6f %.6f", OX + 0.5, (double) F, EZ + 0.5));
                from.addProperty("planBreakers", 0);
                JsonArray hops = new JsonArray();
                hops.add(String.format(Locale.US, "%.6f %.6f %.6f %.6f %.6f %d %d %d %.6f %.6f %.6f", OX + 0.5, (double) F, MZ + 0.5,
                        relYawTo(OX, MZ, OX, EZ), pitchTo(OX, MZ, OX, EZ), OX, F - 1, EZ, OX + 0.5, F + 0.05, EZ + 0.5));
                from.add("hops", hops);
                JsonObject to = node("PATH", OX, EZ, 0f, 0f);
                to.addProperty("pair", 1);
                to.addProperty("pairEnd", true);
                JsonObject[][] after = {{ew(OX, MZ, OX, EZ, false)}, {from, to}};
                for (JsonObject[] rest : after) {
                    String tag = "covered-onward " + rest[0].get("type").getAsString();
                    List<JsonObject> nodes = new ArrayList<>(List.of(ew(OX, OZ, OX, MZ, true)));
                    nodes.addAll(List.of(rest));
                    JsonObject[] all = nodes.toArray(new JsonObject[0]);
                    setBlocks(ctx, Map.of(new int[]{OX, F, MZ}, Blocks.AIR.defaultBlockState()));
                    int r0 = replans(ctx);
                    Out free = flyOut(ctx, tag + " free", 80, all);
                    check(free.ended && free.on(EZ) && free.uses == 2 && replans(ctx) == r0,
                            "control: with nothing on its landing the route did not fly as saved: " + free);
                    setBlocks(ctx, Map.of(new int[]{OX, F, MZ}, Blocks.PLAYER_HEAD.defaultBlockState()));
                    long m = LogTap.mark();
                    Out o = flyOut(ctx, tag + " head", 100, all);
                    check(o.ended && o.on(EZ), "a head on the landing between two warps: the route never came to its end: " + o);
                    check(o.took <= REPLAN_BOUND && replans(ctx) == r0 + 1, "want one plan and " + REPLAN_BOUND + " ticks at most: " + o);
                    check(logHas(m, "Player Head stands on it"), "the held line does not say what stands on the landing");
                }
            });
        }

        /**
         * routeaim-1223: his Buttons #9 (2026-12-23 11:33, 10 ticks): a node with no recorded landing, reached by a warp, sent
         * its saved look from 0.05 over its spot, where a long shallow one passes over its block (here into the end wall, which
         * the server refuses). The look now goes to the block it was saved on.
         */
        static void ewNoLanding(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                JsonObject b = ew(OX, MZ, OX, TZ, false);
                b.remove("landing");
                long m = LogTap.mark();
                Out o = flyOut(ctx, "ewplan-noland", 100, ew(OX, OZ, OX, MZ, true), b);
                check(!logHas(m, "etherwarp refused"), "#2's look passed over its block and the server refused it: " + o);
                check(o.ended && o.on(TZ) && o.uses == 2, "want one use per node and the end on (6, 61): " + o);
            });
        }

        /**
         * routeaim-1223: his Logs #3 (2026-12-23 11:06:58) and 11:34:09: a warp's line cleared and it went while the way on was
         * still being planned again; the plan then flew too, over the warp on its way, and its use took him off the next node.
         * Here the planner is held until that warp is out, 300 ms from the server: one use per warp, for a pair and a node.
         */
        static void ewRace(ClientGameTestContext ctx) {
            nodeCase(ctx, () -> {
                raceFlight(ctx, true);
                raceFlight(ctx, false);
            });
        }

        /** Holds the thread the load-time repair plans on, made here when no plan has needed it yet; older jars have none. */
        private static void holdAsideThread(Runnable busy) {
            try {
                Class<?> planner = Class.forName("com.killer560.hub.autoroutes.RoutePathPlanner");
                java.lang.reflect.Field field = planner.getDeclaredField("asideThread");
                field.setAccessible(true);
                if (field.get(null) == null) {
                    java.lang.reflect.Method worker = planner.getDeclaredMethod("worker", String.class, int.class);
                    worker.setAccessible(true);
                    field.set(null, worker.invoke(null, "killer560smod-pathaside", Thread.NORM_PRIORITY));
                }
                ((java.util.concurrent.ExecutorService) field.get(null)).submit(busy);
            } catch (NoSuchFieldException e) {
                // the repair shares the path-proof thread, held already
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not hold the repair's thread", e);
            }
        }

        private static void raceFlight(ClientGameTestContext ctx, boolean pair) {
            String tag = "ewplan-race " + (pair ? "pair" : "node");
            stopRoute(ctx);
            java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
            // Every plan thread held from before the route loads: the load-time repair proves on its own thread, and its
            // warps round the wall would be flown instead.
            ctx.runOnClient(mc -> {
                Runnable busy = () -> {
                    try {
                        gate.await(20, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                };
                ModUnderTest.staticCall(CLEAR, "onPlanner", new Class<?>[]{Runnable.class}, new Object[]{busy});
                ((java.util.concurrent.ExecutorService) ModUnderTest.staticCall(
                        "com.killer560.hub.autoroutes.RoutePathPlanner", "proofThread", new Class<?>[0], new Object[0])).submit(busy);
                holdAsideThread(busy);
            });
            setBlocks(ctx, wallAt30(Blocks.STONE));
            if (pair) {
                writeTwoHopPair(ctx);
            } else {
                writeRoute(ctx, List.of(ew(OX, OZ, OX, EZ, true)));
            }
            forgetRunMemory(ctx);
            tpRel(ctx, OX + 0.5, OZ + 3.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            startSampling(ctx);
            try {
                ctx.runOnClient(mc -> {
                    dev.testkit.harness.Latency.install(300);
                });
                tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
                check(waitFor(ctx, 100, () -> logHas(m, "planning the rest of node #1's")), tag
                        + ": the blocked warp's way was not planned again");
                long sent = sends(m);
                ctx.runOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    List<BlockPos> gone = wallAt30(Blocks.AIR).keySet().stream().map(p -> real(frame, p[0], p[1], p[2])).toList();
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> gone.forEach(p -> server.overworld().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState())));
                });
                check(waitFor(ctx, 60, () -> sends(m) > sent), tag + " premise: the warp did not go once its line was clear");
                gate.countDown();
                ctx.waitTicks(40);
            } finally {
                gate.countDown();
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                ctx.waitTicks(10);
            }
            int uses = useTicks(stopSampling(ctx)).size();
            println(tag + ": " + uses + " use(s), at " + relPos(ctx));
            printWarps(tag, m);
            check(uses == (pair ? 2 : 1), tag + ": " + uses + " uses, want one per warp - the late plan flew over the warp on its way");
            check(logHas(m, "it went after all") && !logHas(m, "new warp(s) from here"), tag + ": the late plan was not dropped");
            check(waitLanded(ctx, OX, EZ, 0) != null, tag + ": he is not on the landing, at " + relPos(ctx));
        }

        /** The flight strip's inside at z 30, 3 high. */
        private static Map<int[], BlockState> wallAt30(net.minecraft.world.level.block.Block block) {
            Map<int[], BlockState> wall = new HashMap<>();
            for (int x = 4; x <= 8; x++) {
                for (int y = 0; y <= 2; y++) {
                    wall.put(new int[]{x, F + y, 30}, block.defaultBlockState());
                }
            }
            return wall;
        }

        private static long sends(long mark) {
            return LogTap.since(mark).stream().filter(l -> l.contains("Etherwarp use sent")).count();
        }

        /** The strip with his untuned Aspect of the Void (57 blocks). */
        private static void nodeCase(ClientGameTestContext ctx, Runnable body) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                giveAotv(ctx, 0);
                body.run();
            });
        }

        /**
         * la-warpmiss-1126: a path pair whose two nodes share one block (his Pressure Plates #26 -> #28, 2026-11-25
         * 15:36:52) stopped the route "no etherwarp path ... (the two path nodes are on the same block)" when he stood
         * 8 blocks off it after the node stacked before it. Now, standing on it, the pair is done; off it, the pair is
         * planned from where he stands and flown. Stack on (OX, OZ): #1 ETHERWARP to (OX, MZ), #2 PATH, #3 PATH.
         */
        static void sameBlockPair(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                giveAotv(ctx, 0);
                // ---- on the block: PATH #1 + PATH #2 on one tile finish where he stands ----
                JsonObject a = node("PATH", OX, OZ, 0f, 0f);
                a.addProperty("start", true);
                writeRoute(ctx, List.of(a, node("PATH", OX, OZ, 0f, 0f)));
                long m0 = LogTap.mark();
                replayTo(ctx, OZ, 0);
                boolean ended0 = waitFor(ctx, 60, () -> logHas(m0, "complete") || logHas(m0, "Stopped"));
                printPathLog("sameblock on", m0);
                check(ended0, "on the block: the route neither completed nor stopped in 60 ticks");
                check(!logHas(m0, "on the same block)"), "on the block: the route stopped on a one-block pair");
                check(logHas(m0, "pair on one block, already on it"), "on the block: the pair was not finished in place");
                stopRoute(ctx);
                // ---- off the block: the ETHERWARP before it puts him 17 blocks off; the pair flies him back ----
                JsonObject w = ew(OX, OZ, OX, MZ, true);
                writeRoute(ctx, List.of(w, node("PATH", OX, OZ, 0f, 0f), node("PATH", OX, OZ, 0f, 0f)));
                int r0 = replans(ctx);
                long m1 = LogTap.mark();
                replayTo(ctx, OZ, 0);
                boolean ended1 = waitFor(ctx, 120, () -> logHas(m1, "complete") || logHas(m1, "Stopped"));
                printPathLog("sameblock off", m1);
                Vec3 at = relPos(ctx);
                check(logHas(m1, "Node #1 ETHERWARP"), "premise: the stack's ETHERWARP did not run");
                check(logHas(m1, "Node #2 PATH begins"), "premise: the stacked PATH #2 did not begin");
                check(ended1, "off the block: the route neither completed nor stopped in 120 ticks (at " + at + ")");
                check(!logHas(m1, "on the same block)"), "off the block: the route stopped \"on the same block\" (at "
                        + at + ")");
                check(logHas(m1, "off it at"), "off the block: #2 did not see him off its one-block pair");
                check(logHas(m1, "new warp(s) from here (not saved)"), "off the block: the pair was not flown from here");
                check(replans(ctx) == r0 + 1, "replans counted " + (replans(ctx) - r0) + ", expected 1");
                check(Math.floor(at.x) == OX && Math.floor(at.z) == OZ && Math.abs(at.y - F) < 0.2,
                        "off the block: he did not end on the pair's block (" + OX + ", " + OZ + "), at " + at);
                check(logHas(m1, "complete"), "off the block: the route did not run to its end");
            });
        }

        /**
         * la-warpmiss-1126: an Interactive Map trip the planner refuses says why (his 11-25 15:34-15:40: five bare "Failed
         * after Nms"). The goal is the strip's side wall block (3, F+1, 20), stone over it: nothing to stand on.
         */
        static void imFailReason(ClientGameTestContext ctx) {
            inMuseum(ctx, () -> {
                tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
                ctx.waitTicks(10);
                long m = LogTap.mark();
                ctx.runOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    ModUnderTest.staticCall(CLEAR, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                            new Object[]{real(frame, 3, F + 1, 20), null});
                });
                boolean said = waitFor(ctx, 60, () -> logHas(m, "Failed after"));
                String line = LogTap.since(m).stream().filter(l -> l.contains("Failed after")).findFirst().orElse(null);
                String reason = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(CLEAR, "lastFailReason"));
                println("imfail: line " + line + " | lastFailReason " + reason);
                check(said, "premise: the planner did not refuse the walled-in block within 60 ticks");
                check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(CLEAR, "lastPathFailed")),
                        "premise: lastPathFailed is not set after the refusal");
                check(line != null && line.contains("nothing to stand on at that block"), "the failure line does not say why: " + line);
                check("nothing to stand on at that block".equals(reason), "lastFailReason reads " + reason);
            });
        }

        /**
         * answers-acchat-1212 (killer560 12-12): while Auto Clear owns the trip the map's "Failed after" line goes to the log
         * only (Auto Clear says its own failure and plans again), and the warp speed Auto Clear learned is forgotten at the
         * next dungeon run's first start.
         */
        static void imFailQuietUnderAutoClear(ClientGameTestContext ctx) {
            if (!Ap3Crystal1109Cases.cheatBuild()) { // Auto Clear does not run on a legit jar
                caseSkip = "Auto Clear is cheat-only (legit jar)";
                return;
            }
            String hooks = "com.killer560.hub.autoclear.ClearHooks";
            String ac = "com.killer560.hub.autoclear.AutoClearFeature";
            Object busy0 = dev.testkit.gametest.mod.Mod.field(hooks, "clearBusy");
            try {
              for (boolean busy : new boolean[]{false, true}) {
                dev.testkit.gametest.mod.Mod.setField(hooks, "clearBusy", (java.util.function.BooleanSupplier) () -> busy);
                check(busy == ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.modules.Activities",
                        "isRunning", new Class<?>[]{String.class}, new Object[]{"autoclear"})), "premise: Auto Clear running reads " + !busy);
                inMuseum(ctx, () -> {
                    tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
                    ctx.waitTicks(10);
                    long m = LogTap.mark();
                    ctx.runOnClient(mc -> {
                        Object frame = ModUnderTest.staticCall(FRAME, "current");
                        ModUnderTest.staticCall(CLEAR, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                                new Object[]{real(frame, 3, F + 1, 20), null});
                    });
                    boolean said = waitFor(ctx, 60, () -> logHas(m, "Failed after"));
                    long inChat = LogTap.since(m).stream().filter(l -> l.contains("[CHAT]") && l.contains("Failed after")).count();
                    println("acquiet: Auto Clear running " + busy + ": logged " + said + ", chat lines " + inChat);
                    check(said, "premise: the planner did not refuse the walled-in block within 60 ticks");
                    if (busy) {
                        check(inChat == 0, "the Failed line reached the chat " + inChat + " time(s) while Auto Clear ran");
                    } else {
                        check(inChat >= 1, "control: with Auto Clear off the Failed line never reached the chat");
                    }
                });
              }
            } finally {
                dev.testkit.gametest.mod.Mod.setField(hooks, "clearBusy", busy0);
            }
            String price = "livemap.autoclear.TripPrice";
            int[] seen = ctx.computeOnClient(mc -> {
                ModUnderTest.staticCall(ac, "forgetPaceIfNewRun", new Class<?>[]{}, new Object[]{});
                for (int i = 0; i < 5; i++) {
                    dev.testkit.gametest.mod.Mod.staticCall(price, "learn", 2, false, 9);
                }
                ModUnderTest.staticCall(ac, "forgetPaceIfNewRun", new Class<?>[]{}, new Object[]{});
                int sameRun = (Integer) dev.testkit.gametest.mod.Mod.staticCall(price, "seen");
                dev.testkit.gametest.mod.Mod.setField(ac, "paceRun", (Integer) dev.testkit.gametest.mod.Mod.field(ac, "paceRun") - 1);
                ModUnderTest.staticCall(ac, "forgetPaceIfNewRun", new Class<?>[]{}, new Object[]{});
                return new int[]{sameRun, (Integer) dev.testkit.gametest.mod.Mod.staticCall(price, "seen")};
            });
            println("acquiet: learned trips after a second start in the same run " + seen[0] + ", after a new run " + seen[1]);
            check(seen[0] >= 5, "a second start in the same run forgot what its trips took (" + seen[0] + " samples)");
            check(seen[1] == 0, "the warp speed learned last run was kept into a new run (" + seen[1] + " samples)");
        }

        private static void printPathLog(String tag, long mark) {
            for (String l : LogTap.since(mark)) {
                if (l.contains("PATH") || l.contains("ETHERWARP") || l.contains("Stopped") || l.contains("complete")) {
                    println(tag + " log: " + l);
                }
            }
        }

        /** Ticks from arming #1 to standing on #2: two hops plus one replan (one planner answer, a few ms here); a missing
         *  landing block is first waited for 20 ticks more (the server may still be sending it). */
        private static final int REPLAN_BOUND = 40;

        private static void acslowCase(ClientGameTestContext ctx, String tag, Runnable block, String why, int bound,
                                       java.util.function.LongConsumer extra) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                writeTwoHopPair(ctx);
                giveAotv(ctx, 0);
                check(valid(ctx) && hopCount(ctx) == 2, "premise: the written pair is not 2 valid saved warps");
                // ---- control: the clear strip flies the 2 saved warps, no replan ----
                int r0 = replans(ctx);
                long m0 = LogTap.mark();
                Flight c = replayTo(ctx, EZ, 120);
                println("acslow-" + tag + " control: landed " + (c.landed != null) + ", uses " + c.uses + ", replans "
                        + (replans(ctx) - r0));
                check(c.landed != null, "control: the clear pair did not land him on #2 (at " + relPos(ctx) + ")");
                check(replans(ctx) == r0 && !logHas(m0, "planning the rest"), "control: a clear pair was planned again");
                stopRoute(ctx);
                // ---- the hop cannot go: the rest is planned again from here and flown ----
                block.run();
                ctx.waitTicks(20);
                int r1 = replans(ctx);
                long m1 = LogTap.mark();
                long t0 = serverTime(ctx);
                Flight f = replayTo(ctx, EZ, 200);
                long took = serverTime(ctx) - t0;
                println("acslow-" + tag + ": landed " + (f.landed != null) + " in ~" + took + " tick(s), uses " + f.uses
                        + ", replans " + (replans(ctx) - r1) + ", saved hops " + hopCount(ctx));
                for (String l : LogTap.since(m1)) {
                    if (l.contains("PATH") || l.contains("Etherwarp (") || l.contains("Stopped") || l.contains("landing block")) {
                        println("acslow-" + tag + " log: " + l);
                    }
                }
                check(logHas(m1, why), "the hop was not held for its cause (\"" + why + "\") - the premise did not happen");
                check(logHas(m1, "planning the rest of node #1's pair again"), "the pair was not planned again from here");
                check(replans(ctx) == r1 + 1, "replans counted " + (replans(ctx) - r1) + ", expected 1");
                check(f.landed != null, "after the replan he did not reach #2 (at " + relPos(ctx) + ")");
                check(took <= bound, "reaching #2 took ~" + took + " tick(s), bound " + bound
                        + " (before: held until a left click)");
                check(!logHas(m1, "off its spot after"), "it stepped toward a spot it already stood on");
                check(hopCount(ctx) == 2 && valid(ctx), "the replan changed the saved pair (" + hopCount(ctx) + " warps)");
                if (extra != null) {
                    extra.accept(m1);
                }
            });
        }

        /**
         * 1231-acslow-nothingbehind: a go-back for one node (a live alpha run, Gravel #8): its secret was there at once, its saved
         * way to the next node was shut and no other led out, and the route stood until the 10 s stall rule although every node
         * behind that way had fired. It ends as soon as the plan finds no way. With a node behind it still to fire it is held.
         */
        static void nothingBehind(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            inMuseum(ctx, () -> {
                writeTwoHopPair(ctx);
                giveAotv(ctx, 0);
                check(valid(ctx) && hopCount(ctx) == 2, "premise: the written pair is not 2 valid saved warps");
                ArMainServerCases.driven(ctx, true);
                try {
                    for (boolean fired : new boolean[]{false, true}) {
                        forgetRunMemory(ctx);
                        setBlocks(ctx, cell(Blocks.AIR));
                        tpRel(ctx, OX + 0.5, OZ + 3.5, 0f, 0f);
                        ctx.waitTicks(10);
                        long m = LogTap.mark();
                        tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
                        setBlocks(ctx, cell(Blocks.STONE));
                        check(waitFor(ctx, 40, () -> logHas(m, "Node #1 PATH begins")), "premise: #1 never began");
                        check(!logHas(m, "complete"), "premise: the route was over before its way was planned");
                        if (fired) {
                            ctx.runOnClient(mc -> firedAlready(1));
                        }
                        check(waitFor(ctx, 60, () -> logHas(m, "no way from here")), "premise: a way out of the closed cell was found");
                        boolean over = waitFor(ctx, 5, () -> logHas(m, "Route \"") && logHas(m, "complete"));
                        for (String l : LogTap.since(m)) {
                            if (l.contains("PATH") || l.contains("Etherwarp (") || l.contains("complete")) {
                                println("nothingbehind log: " + l);
                            }
                        }
                        println("nothingbehind: #2 fired before " + fired + ", over 5 ticks after no way was found " + over);
                        if (fired) {
                            check(over, "nothing was left to fire and no way led on, yet the route stood");
                        } else {
                            check(!over, "the route ended with #2 still to fire");
                        }
                        stopRoute(ctx);
                    }
                } finally {
                    ArMainServerCases.driven(ctx, false);
                }
            });
        }

        @SuppressWarnings("unchecked")
        private static void firedAlready(int index) {
            try {
                var order = (List<Object>) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "ordered");
                ((java.util.Collection<Object>) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "firedInRun")).add(order.get(index));
            } catch (Exception e) {
                throw new AssertionError("cannot mark the node as fired", e);
            }
        }

        /**
         * The sides and lid of a one-block cell round #1. The lid is two thick: a look up at a thin one lands on top of it.
         * Behind him is the strip's own wall.
         */
        private static Map<int[], BlockState> cell(net.minecraft.world.level.block.Block of) {
            Map<int[], BlockState> m = new LinkedHashMap<>();
            for (int y = F; y <= F + 3; y++) {
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        boolean wall = x != 0 || z != 0 || y >= F + 2;
                        if (wall && OZ + z > 2) {
                            m.put(new int[]{OX + x, y, OZ + z}, of.defaultBlockState());
                        }
                    }
                }
            }
            return m;
        }

        private static int replans(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "hopReplans"));
        }

        /** {@link #replay}, waiting for him on relative block (OX, z). */
        private static Flight replayTo(ClientGameTestContext ctx, int z, int ticks) {
            forgetRunMemory(ctx);
            tpRel(ctx, OX + 0.5, OZ + 3.5, 0f, 0f);
            ctx.waitTicks(10);
            startSampling(ctx);
            tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
            Vec3 l = waitLanded(ctx, OX, z, ticks);
            ctx.waitTicks(l == null ? 0 : 5);
            List<Sample> s = stopSampling(ctx);
            return new Flight(l, useTicks(s).size());
        }

        /** #1 (start) at (OX, OZ), #2 at (OX, EZ); saved warps #1 -> block (OX, F-1, MZ) -> block (OX, F-1, EZ). */
        private static void writeTwoHopPair(ClientGameTestContext ctx) {
            JsonArray hops = new JsonArray();
            hops.add(hop(OX + 0.5, F, OZ + 0.5, MZ));
            hops.add(hop(OX + 0.5, F + 0.05, MZ + 0.5, EZ));
            JsonObject start = node("PATH", OX, OZ, 0f, 0f);
            start.addProperty("start", true);
            start.add("hops", hops);
            start.addProperty("planFrom", String.format(Locale.US, "%.6f %.6f %.6f", OX + 0.5, (double) F, OZ + 0.5));
            start.addProperty("planTo", String.format(Locale.US, "%.6f %.6f %.6f", OX + 0.5, (double) F, EZ + 0.5));
            start.addProperty("planBreakers", 0);
            writeRoute(ctx, List.of(start, node("PATH", OX, EZ, 0f, 0f)));
        }

        /** One saved warp from (ox, oy, oz) onto the top of floor block (OX, F-1, tz), aimed at its top center. */
        private static String hop(double ox, double oy, double oz, int tz) {
            double cx = OX + 0.5;
            double cz = tz + 0.5;
            float yaw = (float) Math.toDegrees(Math.atan2(-(cx - ox), cz - oz));
            float pitch = (float) Math.toDegrees(Math.atan2(oy + 1.27 - F, Math.hypot(cx - ox, cz - oz)));
            return String.format(Locale.US, "%.6f %.6f %.6f %.6f %.6f %d %d %d %.6f %.6f %.6f", ox, oy, oz, yaw, pitch,
                    OX, F - 1, tz, cx, F + 0.05, cz);
        }

        // ------------------------------------------------------------------------------------------- setup

        private static void inMuseum(ClientGameTestContext ctx, Runnable body) {
            String saved = room;
            resetRoutes(ctx);
            room = "Museum";
            try {
                buildRoom(ctx, 0);
                strip(ctx);
                giveHotbar(ctx);
                forgetRunMemory(ctx);
                // The block he lands on, and the floor under the strip, must be on the client for the planner and the aim.
                check(!blockAir(ctx, OX, F - 1, TZ) && !blockAir(ctx, OX, F - 1, OZ + 30),
                        "premise: the strip's floor is not on the client at (" + OX + ", " + (F - 1) + ", " + TZ + ")");
                body.run();
            } finally {
                try {
                    stopRoute(ctx);
                } catch (Throwable ignored) {
                    // the rebuild below matters more
                }
                resetRoutes(ctx);
                room = saved;
                buildRoom(ctx, 0);
                giveHotbar(ctx);
            }
        }

        /** Relative x 3..9, z 2..62: a stone floor at F-1, air F..F+8, stone walls F..F+3 round it. */
        private static void strip(ClientGameTestContext ctx) {
            AtomicReference<Boolean> done = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Map<BlockPos, BlockState> set = new LinkedHashMap<>();
                for (int x = 3; x <= 9; x++) {
                    for (int z = 2; z <= 62; z++) {
                        boolean edge = x == 3 || x == 9 || z == 2 || z == 62;
                        set.put(real(frame, x, F - 1, z), Blocks.STONE.defaultBlockState());
                        for (int y = F; y <= F + 8; y++) {
                            set.put(real(frame, x, y, z), edge && y <= F + 3 ? Blocks.STONE.defaultBlockState()
                                    : Blocks.AIR.defaultBlockState());
                        }
                    }
                }
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    for (var e : set.entrySet()) {
                        server.overworld().setBlockAndUpdate(e.getKey(), e.getValue());
                    }
                    done.set(true);
                });
            });
            ctx.waitFor(mc -> done.get() != null, 200);
            ctx.waitTicks(20);
        }

        /** #1 (start) at (OX, OZ), #2 at (OX, TZ), with ONE saved warp from #1 onto block (OX, F-1, TZ). */
        private static void writeLongPair(ClientGameTestContext ctx) {
            double ox = OX + 0.5;
            double oy = F;
            double oz = OZ + 0.5;
            double cx = OX + 0.5;
            double cz = TZ + 0.5;
            double top = F;
            double horiz = Math.hypot(cx - ox, cz - oz);
            float yaw = (float) Math.toDegrees(Math.atan2(-(cx - ox), cz - oz));
            float pitch = (float) Math.toDegrees(Math.atan2(oy + 1.27 - top, horiz));
            JsonArray hops = new JsonArray();
            hops.add(String.format(Locale.US, "%.6f %.6f %.6f %.6f %.6f %d %d %d %.6f %.6f %.6f", ox, oy, oz, yaw, pitch,
                    OX, F - 1, TZ, cx, top + 0.05, cz));
            JsonObject start = node("PATH", OX, OZ, 0f, 0f);
            start.addProperty("start", true);
            start.add("hops", hops);
            start.addProperty("planFrom", String.format(Locale.US, "%.6f %.6f %.6f", ox, oy, oz));
            start.addProperty("planTo", String.format(Locale.US, "%.6f %.6f %.6f", cx, (double) F, cz));
            start.addProperty("planBreakers", 0);
            JsonObject arrival = node("PATH", OX, TZ, 0f, 0f);
            writeRoute(ctx, List.of(start, arrival));
            check(hopCount(ctx) == 1, "premise: the written pair holds " + hopCount(ctx) + " saved warp(s)");
            check(ctx.computeOnClient(mc -> routeAndNode() != null), "premise: the route is not in memory for " + room);
        }

        private record Flight(Vec3 landed, int uses) {
        }

        /** Off #1's tile, then onto it (the start node arms); waits up to {@code ticks} for him to stand on #2's block. */
        private static Flight replay(ClientGameTestContext ctx, int ticks) {
            forgetRunMemory(ctx);
            tpRel(ctx, OX + 0.5, OZ + 3.5, 0f, 0f);
            ctx.waitTicks(10);
            startSampling(ctx);
            tpRel(ctx, OX + 0.5, OZ + 0.5, 0f, 0f);
            Vec3 l = waitLanded(ctx, OX, TZ, ticks);
            ctx.waitTicks(l == null ? 0 : 5);
            List<Sample> s = stopSampling(ctx);
            return new Flight(l, useTicks(s).size());
        }

        // ------------------------------------------------------------------------------------------- mod reads

        /** The sim's Aspect of the Void in slot 0 with {@code tuners} Transmission Tuners; waits for the client's range. */
        private static void giveAotv(ClientGameTestContext ctx, int tuners) {
            AtomicReference<Boolean> given = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(uuid);
                    ItemStack st = (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{"ASPECT_OF_THE_VOID"});
                    var data = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                    net.minecraft.nbt.CompoundTag tag = data.copyTag();
                    tag.putInt("tuned_transmission", tuners);
                    st.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                            net.minecraft.world.item.component.CustomData.of(tag));
                    sp.getInventory().setItem(0, st);
                    given.set(true);
                });
            });
            ctx.waitFor(mc -> given.get() != null, 200);
            double want = 57.0 + tuners;
            boolean ok = waitFor(ctx, 60, () -> hopperRange(ctx) == want);
            check(ok, "premise: EtherwarpHopper.range() reads " + hopperRange(ctx) + " for an AOTV with " + tuners
                    + " tuner(s), expected " + want);
            ctx.waitTicks(2);
        }

        private static double hopperRange(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Double) ModUnderTest.staticCall(HOPPER, "range"));
        }

        /** {route, its first node} for {@link #room}, or null. Client thread. */
        private static Object[] routeAndNode() {
            Object store = ModUnderTest.staticCall(STORE, "getInstance");
            Map<?, ?> routes = (Map<?, ?>) ModUnderTest.call(store, "routes", new Class<?>[]{}, new Object[]{});
            Object route = routes.get(room);
            if (route == null) {
                return null;
            }
            List<?> nodes = (List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
            return nodes.isEmpty() ? null : new Object[]{route, nodes.get(0)};
        }

        private static boolean withinReach(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                Object[] rn = routeAndNode();
                return (Boolean) ModUnderTest.staticCall(PLANNER, "withinReach", new Class<?>[]{rn[1].getClass()},
                        new Object[]{rn[1]});
            });
        }

        private static boolean valid(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                Object[] rn = routeAndNode();
                return (Boolean) ModUnderTest.staticCall(PLANNER, "valid", new Class<?>[]{rn[0].getClass(),
                        rn[1].getClass()}, new Object[]{rn[0], rn[1]});
            });
        }

        /** The first node's saved warps in memory: {ox, oy, oz, tx, ty, tz} each. */
        private static List<double[]> hops(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                List<double[]> out = new ArrayList<>();
                try {
                    Object[] rn = routeAndNode();
                    for (Object h : (List<?>) rn[1].getClass().getField("pathHops").get(rn[1])) {
                        BlockPos t = (BlockPos) h.getClass().getMethod("target").invoke(h);
                        out.add(new double[]{(Double) h.getClass().getMethod("ox").invoke(h),
                                (Double) h.getClass().getMethod("oy").invoke(h), (Double) h.getClass().getMethod("oz").invoke(h),
                                t.getX(), t.getY(), t.getZ()});
                    }
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                return out;
            });
        }

        private static int hopCount(ClientGameTestContext ctx) {
            JsonArray nodes = fileNodes(ctx);
            if (nodes.isEmpty()) {
                return 0;
            }
            JsonObject n = nodes.get(0).getAsJsonObject();
            return n.has("hops") ? n.getAsJsonArray("hops").size() : 0;
        }

        /** The long warp's reach: #1's sneaking eye to the nearest point of block (OX, F-1, TZ). */
        private static double longHopReach() {
            return reach(OX + 0.5, F, OZ + 0.5, OX, F - 1, TZ);
        }

        /** The mod's measure (RoutePathPlanner.withinReach): sneaking eye (1.27) to the nearest point of the block. */
        private static double reach(double ox, double oy, double oz, int tx, int ty, int tz) {
            double ey = oy + 1.27;
            double dx = Math.max(Math.max(tx - ox, 0.0), ox - (tx + 1.0));
            double dy = Math.max(Math.max(ty - ey, 0.0), ey - (ty + 1.0));
            double dz = Math.max(Math.max(tz - oz, 0.0), oz - (tz + 1.0));
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        private static String fmt(double d) {
            return String.format(Locale.US, "%.2f", d);
        }
    }

    // ============================================================================================ ar-unsneak-node-1223

    /** The UNSNEAK node: made by command, key and editor, in the middle of a route, and on the last spot of his two routes. */
    static final class ArUnsneakCases {

        private ArUnsneakCases() {
        }

        /** killer560's Chains route, exact (his 26.3 file, 2026-12-23): #5 ends the path, #6 is the unsneak on its spot. */
        static final String CHAINS_ROUTE = "[\n" + """
                {"type":"BOOM","x":18.5,"y":69.0,"z":7.5,"yaw":176.813049,"pitch":56.413692,"at":0,"start":true},
                {"type":"PATH","x":18.5,"y":69.0,"z":7.5,"yaw":176.813049,"pitch":56.413692,"at":0,"pair":1,"planFrom":"18.500000 69.000000 7.500000","planTo":"27.500000 69.000000 8.500000","planBreakers":0,"hops":["18.500000 69.000000 7.500000 -158.198593 13.571768 20 68 2 20.500000 69.050000 2.500000","20.500000 69.050000 2.500000 -75.963760 9.297503 28 68 4 28.500000 69.050000 4.500000","28.500000 69.050000 4.500000 14.036247 18.129642 27 68 8 27.500000 69.050000 8.500000"]},
                {"type":"PATH","x":27.5,"y":69.0,"z":8.5,"yaw":166.848572,"pitch":90.0,"at":0,"pair":1,"pairEnd":true},
                {"type":"PATH","x":27.5,"y":69.0,"z":8.5,"yaw":166.848572,"pitch":90.0,"at":0,"pair":2,"awaitEnabled":true,"await":"SECRET","amount":1,"planFrom":"27.500000 69.000000 8.500000","planTo":"18.500000 80.000000 13.500000","planBreakers":0,"hops":["27.500000 69.000000 8.500000 172.593079 14.457721 26 68 3 26.500000 69.050000 3.500000","26.500000 69.050000 3.500000 85.130890 10.145710 19 68 4 19.500000 69.050000 4.500000","19.500000 69.050000 4.500000 7.431412 -46.126125 18 79 13 18.500000 80.050000 13.500000"]},
                {"type":"PATH","x":18.5,"y":80.0,"z":13.5,"yaw":105.759521,"pitch":87.670372,"at":0,"pair":2,"pairEnd":true},
                {"type":"UNSNEAK","x":18.5,"y":80.0,"z":13.5,"yaw":0.0,"pitch":0.0,"at":0}
                """ + "]";

        /** His Pit route, exact: #14 ends the path, #15 is the unsneak on its spot. */
        static final String PIT_ROUTE = "[\n" + """
                {"type":"BOOM","x":9.5,"y":76.0,"z":21.5,"yaw":33.708,"pitch":23.138,"at":0,"start":true},
                {"type":"ETHERWARP","x":9.5,"y":76.0,"z":21.5,"yaw":23.010653,"pitch":11.114412,"at":0,"landing":"6.500000 76.050000 27.500000"},
                {"type":"BAT","x":6.5,"y":76.0,"z":27.5,"yaw":0.0,"pitch":0.0,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1},
                {"type":"ETHERWARP","x":6.5,"y":76.0,"z":27.5,"yaw":-148.495728,"pitch":10.135765,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"10.500000 76.050000 21.500000"},
                {"type":"ETHERWARP","x":10.5,"y":76.0,"z":21.5,"yaw":156.370621,"pitch":13.832078,"at":0,"landing":"3.500000 73.050000 5.500000"},
                {"type":"DUNGEON_BREAKER","x":3.5,"y":73.0,"z":5.5,"yaw":0.0,"pitch":0.0,"at":0,"blocks":["4 72 5","4 71 5","4 70 5"]},
                {"type":"ETHERWARP","x":3.5,"y":73.0,"z":5.5,"yaw":-90.0,"pitch":67.659355,"at":0,"landing":"6.500000 67.050000 5.500000"},
                {"type":"ETHERWARP","x":6.5,"y":67.0,"z":5.5,"yaw":114.623566,"pitch":32.004642,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"1.500000 65.050000 3.500000"},
                {"type":"ETHERWARP","x":1.5,"y":65.0,"z":3.5,"yaw":-27.92359,"pitch":-81.103241,"at":0,"landing":"2.500000 74.050000 4.500000"},
                {"type":"ETHERWARP","x":2.5,"y":74.0,"z":4.5,"yaw":-90.0,"pitch":-14.671751,"at":0,"landing":"24.500000 82.050000 4.500000"},
                {"type":"ETHERWARP","x":24.5,"y":82.0,"z":4.5,"yaw":6.050758,"pitch":-40.07346,"at":0,"landing":"23.500000 88.050000 9.500000"},
                {"type":"ETHERWARP","x":23.5,"y":88.0,"z":9.5,"yaw":-90.0,"pitch":10.203974,"at":0,"awaitEnabled":true,"await":"SECRET","amount":1,"landing":"58.500000 83.050000 9.500000"},
                {"type":"PATH","x":58.5,"y":83.0,"z":9.5,"yaw":-73.698555,"pitch":-2.23232,"at":0,"pair":1,"planFrom":"58.500000 83.000000 9.500000","planTo":"114.500000 87.000000 26.500000","planBreakers":6990690,"hops":["58.500000 83.000000 9.500000 -112.619865 10.033120 70 81 4 70.500000 82.050000 4.500000","70.500000 82.050000 4.500000 -63.746902 -4.235652 114 86 26 114.500000 87.050000 26.500000"]},
                {"type":"PATH","x":114.5,"y":87.0,"z":26.5,"yaw":14.410767,"pitch":-60.231647,"at":0,"pair":1,"pairEnd":true},
                {"type":"UNSNEAK","x":114.5,"y":87.0,"z":26.5,"yaw":0.0,"pitch":0.0,"at":0}
                """ + "]";

        /**
         * {@code 1223-ar-unsneak-add}: /ar add unsneak and unshift (with start and await:n) write UNSNEAK nodes; tab completion,
         * the unknown-type line and /ar's help name them; the Add Unsneak Node key adds one; the editor's Type button reaches it.
         */
        static void add(ClientGameTestContext ctx) {
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            List<String> types = ctx.computeOnClient(mc -> suggest(mc, "ar add "));
            List<String> after = ctx.computeOnClient(mc -> suggest(mc, "ar add unsneak "));
            println("unsneak add: 'ar add ' completes to " + types + ", 'ar add unsneak ' to " + after);
            tpRel(ctx, 6.4, 6.6, 0f, 0f);
            cmd(ctx, "/ar add unsneak");
            ctx.waitTicks(3);
            tpRel(ctx, 10.5, 6.5, 0f, 0f);
            cmd(ctx, "/ar add unshift start await:2");
            ctx.waitTicks(3);
            cmd(ctx, "/ar stop");
            JsonArray nodes = fileNodes(ctx);
            println("unsneak add: file " + nodes);
            check(nodes.size() == 2 && unsneak(nodes, 0) && unsneak(nodes, 1), "/ar add unsneak and unshift wrote " + nodes);
            JsonObject a = nodes.get(0).getAsJsonObject();
            JsonObject b = nodes.get(1).getAsJsonObject();
            checkSnapped(a, 6, 6);
            check(!a.has("start") && !a.has("awaitEnabled"), "a plain unsneak node carries a start or an await: " + a);
            check(b.has("start") && b.has("awaitEnabled") && b.get("amount").getAsInt() == 2, "start await:2 saved " + b);
            check(types.contains("unsneak") && types.contains("unshift"), "/ar add does not complete unsneak and unshift: " + types);
            check(after.contains("start") && after.contains("await:"), "after unsneak the completion offers " + after);

            long m = LogTap.mark();
            cmd(ctx, "/ar add hop");
            cmd(ctx, "/ar");
            ctx.waitTicks(3);
            check(logHasAll(m, "Unknown node type", "unsneak"), "the unknown-type line does not name unsneak");
            check(logHasAll(m, "Types:", "unsneak"), "/ar's help does not name unsneak among the types");
            check(logHasAll(m, "/ar add unsneak", "Add Unsneak Node"), "/ar's help has no /ar add unsneak line");
            check(fileNodes(ctx).size() == 2, "a refused /ar add still added a node");

            tpRel(ctx, 14.5, 6.5, 0f, 0f);
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKeybind",
                    new Class<?>[]{String.class, int.class}, new Object[]{"add_unsneak", ArNodesCases.JUMP_KEY}));
            try {
                ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(ArNodesCases.JUMP_KEY), 3);
                boolean added = waitFor(ctx, 40, () -> fileNodes(ctx).size() == 3);
                check(added && unsneak(fileNodes(ctx), 2), "the Add Unsneak Node key did not add one: " + fileNodes(ctx));
            } finally {
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKeybind",
                        new Class<?>[]{String.class, int.class}, new Object[]{"add_unsneak", -1}));
            }

            tpRel(ctx, 18.5, 6.5, 0f, 0f);
            cmd(ctx, "/ar add walk");
            cmd(ctx, "/ar stop");
            openEditor(ctx, 4);
            List<String> seen = new ArrayList<>();
            for (int i = 0; i < 14 && !seen.contains("Type: Unsneak"); i++) {
                press(ctx, "Type: ");
                labels(ctx).stream().filter(l -> l.startsWith("Type: ")).forEach(seen::add);
            }
            println("unsneak add: the editor's Type button went through " + seen);
            check(seen.contains("Type: Unsneak"), "the editor's Type button never reaches Unsneak: " + seen);
            press(ctx, "Done");
            ctx.waitTicks(3);
            check(unsneak(fileNodes(ctx), 3), "the editor did not save node 4 as an unsneak: " + fileNodes(ctx));
            cmd(ctx, "/ar stop");
            resetRoutes(ctx);
        }

        private static boolean unsneak(JsonArray nodes, int i) {
            return nodes.size() > i && "UNSNEAK".equals(nodes.get(i).getAsJsonObject().get("type").getAsString());
        }

        /**
         * {@code 1223-ar-unsneak-mid}: a warp, an UNSNEAK on its landing, a warp from there, an UNSNEAK on the last landing. The
         * server must hear the sneak let go at the first and pressed again before the second warp's use, which lands; after the
         * last landing the sneak goes up within a tick and stays up. Run without the two nodes first, for the ticks they cost.
         */
        static void mid(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            int[] gap = new int[2];
            int fresh = -1;
            int again = -1;
            for (int pass = 0; pass < 2; pass++) {
                boolean with = pass == 1;
                forgetRunMemory(ctx);
                List<JsonObject> n = new ArrayList<>();
                n.add(ew(6, 6, 12, 6, true));
                if (with) {
                    n.add(node("UNSNEAK", 12, 6, 0f, 0f));
                }
                n.add(ew(12, 6, 18, 6, false));
                if (with) {
                    n.add(node("UNSNEAK", 18, 6, 0f, 0f));
                }
                writeRoute(ctx, n);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                tpRel(ctx, 4.5, 6.5, -90f, 0f);
                ctx.waitTicks(10);
                Vec3 middle = Vec3.atBottomCenterOf(realNow(ctx, 12, F, 6));
                Vec3 last = Vec3.atBottomCenterOf(realNow(ctx, 18, F, 6));
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 6.5, 6.5, -90f, 0f);
                boolean landed = waitLanded(ctx, 18, 6, 100) != null;
                ctx.waitTicks(25);
                List<Sample> s = stopSampling(ctx);
                String label = with ? "with the unsneak nodes" : "without them";
                int at = firstAt(s, middle, 0);
                List<Integer> uses = new ArrayList<>();
                for (int i = 0; i < s.size(); i++) {
                    if (s.get(i).out().contains("use_item")) {
                        uses.add(i);
                    }
                }
                println("unsneak mid, " + label + ": landed on the first spot at sample " + at + ", uses at " + uses + ", sneak heard from "
                        + "the landing on " + sneaks(s, at) + ", acted: " + acted(m));
                check(landed && at >= 0 && uses.size() == 2, label + ": the route did not make its two warps (landed " + landed
                        + ", uses " + uses + ")");
                check(s.get(uses.get(0)).shift() && s.get(uses.get(1)).shift(), label + ": a warp's use went out standing");
                gap[pass] = uses.get(1) - uses.get(0);   // a chain's next use goes before the landing reaches the client
                if (with) {
                    boolean stood = false;
                    for (int i = uses.get(0) + 1; i < uses.get(1); i++) {
                        stood |= !s.get(i).shift();
                    }
                    check(stood, "the unsneak in the middle never reached the server: the sneak it heard was " + sneaks(s, uses.get(0)));
                    check(logHas(m, "Node #2 UNSNEAK acted 0 tick(s)") && logHas(m, "Node #4 UNSNEAK acted 0 tick(s)"),
                            "the two unsneak nodes did not act at once: " + acted(m));
                    fresh = actedAfter(m, "Node #1 ETHERWARP");
                    again = actedAfter(m, "Node #3 ETHERWARP");
                    standsAtTheEnd(s, last, label);
                }
            }
            println("unsneak mid: from one use to the next " + gap[0] + " tick(s) without the node, " + gap[1] + " with it; the first warp"
                    + " went " + fresh + " tick(s) after its node fired, the one behind the unsneak " + again);
            // Both sneak from standing; the shift-up has one tick of its own before the second does.
            check(fresh >= 0 && again >= 0 && again <= fresh + 1, "the warp behind the unsneak went " + again + " ticks after its node"
                    + " fired, the route's first one " + fresh + ": want one tick more at most");
            resetRoutes(ctx);
        }

        /**
         * {@code 1224-ar-unsneak-slab}: the UNSNEAK on the slab a path's last warp goes to acts from the landing, 0.55 over it, and
         * not once he has fallen onto it. At the default ring height, as {@code 96-ar-1223-lowblock}.
         */
        static void slab(ClientGameTestContext ctx) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            resetRoutes(ctx);
            arena(ctx, false);
            giveHotbar(ctx);
            try {
                List<JsonObject> nodes = pathOntoSlab(ctx);
                JsonObject end = node("UNSNEAK", 12, 6, 0f, 0f);
                end.addProperty("y", F + 0.5);
                nodes.add(end);
                writeRoute(ctx, nodes);
                tpRel(ctx, 4.5, 10.5, 0f, 0f);
                ctx.waitTicks(10);
                Vec3 spot = Vec3.atBottomCenterOf(realNow(ctx, 12, F, 6)).add(0, 0.5, 0);
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 6.5, 6.5, -90f, 0f);
                boolean acts = waitFor(ctx, 120, () -> logHas(m, "Node #3 UNSNEAK acted"));
                double over = ctx.computeOnClient(mc -> mc.player.getY()) - spot.y;
                ctx.waitTicks(25);
                List<Sample> s = stopSampling(ctx);
                println("RESULT unsneak slab: acted " + acts + " with him " + String.format(Locale.ROOT, "%.2f", over)
                        + " over the slab, sneak heard from the landing on " + sneaks(s, firstAt(s, spot, 0)) + ", " + acted(m));
                check(acts, "the unsneak on the slab never acted");
                check(over > 0.2, String.format(Locale.ROOT, "the unsneak waited for the fall onto the slab: he was %.2f over it", over));
                standsAtTheEnd(s, spot, "slab");
            } finally {
                setBlocks(ctx, Map.of(new int[]{12, F, 6}, Blocks.AIR.defaultBlockState()));
                resetRoutes(ctx);
            }
        }

        /** The ticks from {@code node}'s firing to its act in the log since {@code mark}, or -1. */
        private static int actedAfter(long mark, String node) {
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(node) + " acted (\\d+) tick");
            return LogTap.since(mark).stream().map(p::matcher).filter(java.util.regex.Matcher::find)
                    .mapToInt(x -> Integer.parseInt(x.group(1))).findFirst().orElse(-1);
        }

        /**
         * {@code 1223-ar-unsneak-chains} / {@code -pit}: his exact route in the sim's real room, with Secret Aura at his settings
         * (4.5 blocks, paused while sneaking), first without its last node and then as saved. The UNSNEAK acts the tick it fires,
         * the server hears the shift go up on the landing's tick or the next and no other sneak after it, he stands on the block
         * he landed on, the chain is no later than without the node, and the aura opens the chest at the end.
         */
        static void route(ClientGameTestContext ctx, String name, String json, int[] chest) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                caseSkip = "Auto Routes fires nodes only in a cheat build";
                return;
            }
            String saved = room;
            resetRoutes(ctx);
            floorLabel(ctx, "F4");   // no mimic there: a trapped chest is no secret click and the route would wait for its kill
            int[] up = new int[2];
            int[] length = new int[2];
            try {
                room = name;
                for (int pass = 0; pass < 2; pass++) {
                    boolean with = pass == 1;
                    String label = name + (with ? " as saved" : " without its unsneak");
                    forgetRunMemory(ctx);
                    buildRoom(ctx, 0);
                    giveHotbar(ctx);
                    giveSlot(ctx, 4, "BAT_WAND");
                    setArEnum(ctx, "setBatWeapon", "CryptWeapon", "SPIRIT_SCEPTRE");
                    ctx.runOnClient(mc -> hisAura());
                    List<JsonObject> nodes = new ArrayList<>();
                    for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                        nodes.add(e.getAsJsonObject());
                    }
                    int count = nodes.size();
                    JsonObject first = nodes.get(0);
                    JsonObject end = nodes.get(count - 1);
                    check("UNSNEAK".equals(end.get("type").getAsString()), "the saved route's last node is no unsneak: " + end);
                    if (!with) {
                        nodes.remove(count - 1);
                    }
                    writeRoute(ctx, nodes);
                    ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                    Vec3 last = Vec3.atBottomCenterOf(realNow(ctx, (int) Math.floor(end.get("x").getAsDouble()),
                            (int) Math.round(end.get("y").getAsDouble()), (int) Math.floor(end.get("z").getAsDouble())));
                    BlockPos box = realNow(ctx, chest[0], chest[1], chest[2]);
                    String boxAt = "pos=" + box.getX() + "," + box.getY() + "," + box.getZ();
                    long m = LogTap.mark();
                    startSampling(ctx);
                    tpRelY(ctx, first.get("x").getAsDouble(), first.get("y").getAsDouble(), first.get("z").getAsDouble(),
                            first.get("yaw").getAsFloat(), first.get("pitch").getAsFloat());
                    boolean complete = waitFor(ctx, 1200, () -> logHas(m, "Route \"" + name + "\" complete") || logHas(m, "Stopped"))
                            && logHas(m, "Route \"" + name + "\" complete");
                    boolean opened = waitFor(ctx, 40, () -> logHasAll(m, "[SecretAura] click sent", boxAt));
                    ctx.waitTicks(20);
                    List<Sample> s = stopSampling(ctx);
                    for (String l : LogTap.since(m)) {
                        if (!l.contains("[STDOUT]") && (l.contains("[AutoRoutes]") && (l.contains("acted") || l.contains("await")
                                || l.contains("complete") || l.contains("Stopped") || l.contains("released") || l.contains("again"))
                                || l.contains("[SecretAura] click sent"))) {
                            println(label + " log: " + l);
                        }
                    }
                    check(complete, label + ": the route did not run to its end (at " + relPos(ctx) + ")");
                    int land = firstAt(s, last, 0);
                    println(label + ": landed at sample " + land + " of " + s.size() + ", sneak heard from there on " + sneaks(s, land)
                            + ", end chest " + boxAt + " opened " + opened);
                    up[pass] = standsAtTheEnd(s, last, label);
                    length[pass] = land;
                    if (with) {
                        check(logHas(m, "Node #" + count + " UNSNEAK acted 0 tick(s)"), label + ": #" + count + " did not act the tick it "
                                + "fired: " + acted(m));
                        check(opened, label + ": Secret Aura never opened the chest at the route's end (" + boxAt + ")");
                    }
                }
                println(name + ": the sneak went up " + up[0] + " tick(s) after the last landing without the node, " + up[1] + " with it; the "
                        + "last landing at tick " + length[0] + " and " + length[1]);
                check(up[1] <= up[0], name + ": with the unsneak node the sneak went up " + (up[1] - up[0]) + " tick(s) later");
            } finally {
                try {
                    stopRoute(ctx);
                } catch (Throwable ignored) {
                    // the rebuild below matters more
                }
                ctx.runOnClient(mc -> {
                    ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
                    ModUnderTest.turnOff("com.killer560.hub.autoclosechest.AutoCloseChestConfig", "setEnabled");
                });
                setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
                forgetRunMemory(ctx);
                resetRoutes(ctx);
                room = saved;
                floorLabel(ctx, "F7");
                buildRoom(ctx, 0);
            }
        }

        static void floorLabel(ClientGameTestContext ctx, String label) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{label}));
        }

        /** Secret Aura and Auto Close Chest as he plays: 4.5 blocks, chests, levers and essence, paused while he sneaks. */
        static void hisAura() {
            Object cfg = ModUnderTest.config(CHEAT_CFG);
            for (String on : new String[]{"setAuraChests", "setAuraLevers", "setAuraEssence", "setAuraPauseWhileSneaking",
                    "setSecretAuraEnabled"}) {
                ModUnderTest.set(cfg, on, true);
            }
            ModUnderTest.set(cfg, "setAuraRange", 4.5);
            ModUnderTest.set(cfg, "setAuraSkullRange", 4.5);
            ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
            Object close = ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig");
            ModUnderTest.set(close, "setEnabled", true);
            ModUnderTest.set(close, "setAuto", true);
        }

        /** The first sample at or after {@code from} with him on {@code spot}, or -1. */
        private static int firstAt(List<Sample> s, Vec3 spot, int from) {
            for (int i = Math.max(0, from); i < s.size(); i++) {
                if (s.get(i).pos().distanceTo(spot) < 0.6) {
                    return i;
                }
            }
            return -1;
        }

        /** From his landing on {@code last}: the shift up within a tick, none after it, and he stays there. @return the ticks it took */
        private static int standsAtTheEnd(List<Sample> s, Vec3 last, String label) {
            int land = firstAt(s, last, 0);
            check(land >= 0, label + ": he never landed on the route's last spot " + last);
            int up = land;
            while (up < s.size() && s.get(up).shift()) {
                up++;
            }
            check(up - land <= 1, label + ": the server heard the sneak go up " + (up - land) + " tick(s) after the landing: " + sneaks(s, land));
            check(s.size() - up >= 20, label + ": only " + (s.size() - up) + " tick(s) sampled after the sneak went up");
            for (int i = up; i < s.size(); i++) {
                check(!s.get(i).shift(), label + ": something sneaked again " + (i - up) + " tick(s) after the unsneak: " + sneaks(s, land));
                check(s.get(i).pos().distanceTo(last) < 0.6, label + ": he left the block he landed on, at " + s.get(i).pos());
            }
            return up - land;
        }

        /** The sneak the server heard per tick from sample {@code from}: S held, . up. */
        private static String sneaks(List<Sample> s, int from) {
            StringBuilder b = new StringBuilder();
            for (int i = Math.max(0, from); i < s.size() && b.length() < 60; i++) {
                b.append(s.get(i).shift() ? 'S' : '.');
            }
            return b.toString();
        }

        private static String acted(long mark) {
            return LogTap.since(mark).stream().filter(l -> l.contains("[AutoRoutes] Node #") && l.contains(" acted "))
                    .map(l -> l.replaceAll("^.*?Node ", "")).toList().toString();
        }
    }

}
