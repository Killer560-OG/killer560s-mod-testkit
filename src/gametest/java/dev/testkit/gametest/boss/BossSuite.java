package dev.testkit.gametest.boss;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.TestMap;
import dev.testkit.gametest.hx.Session;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * WP7 entrypoint: boss and P3 arena. Scenario names start `5NN-boss-`; `-Psuite=boss` selects them.
 *
 * <p>So far: the P3 Simon Says device, old (5 rounds) and new (4 rounds, Hypixel's 2026-10-06 update) - see
 * {@link SimonSaysCases}. The device is server side ({@code hx/boss/HxSimonSays}) at the real coordinates
 * (x 110-111, y 120-123, z 91-95); the session's spawn platform is elsewhere and each case teleports to it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BossSuite implements FabricClientGameTest {

    public static final String SESSION = "500-boss-session";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Session.run(ctx, SESSION,
                (server, s) -> TestMap.on(server)
                        .platform(-620, 150, -620, 6)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .spawn(-619.5, -619.5, 0f)
                        .build(),
                s -> {
                    ModUnderTest.require("killer560smod");
                    SimonSaysCases.register(s);
                    TerminalAuraCases.register(s);
                    Ap3TermAuraCases.register(s);
                    Ap3TermDouble1115Cases.register(s);
                    Ap3Rerun1202Cases.register(s);
                    BossAuraTurnCases.register(s);
                    // 556-557: dungeon-fixes (2026-10-08), P3 without Goldor's line, P5 on the Wither King's.
                    DungeonFixBossCases.register(s);
                    // Per-trigger-bot delays (786-788, 799, branch nt-trigger-delays), own block.
                    BossTriggerDelayCases.register(s);
                    ArrowDevP3Only1124Cases.register(s);
                    ArrowLeaveLast1208Cases.register(s);
                    // Frame-to-tick clicks proven clean on GrimAC (831-835, branch nt-grim-post), own block.
                    GrimTickCases.register(s);
                    I4PreventToggle1224Cases.register(s); // Prevent Inputs with Minecraft's Sneak on Toggle
                    // Lever Aura CPS (846, branch nt-aura-2), own block.
                    LeverAuraCpsCases.register(s);
                    SliderUnits1118Cases.register(s);
                    // Lights Device, its own Aura and Triggerbot (1476-1478, branch lights-aura-1015), own block.
                    LightsDeviceCases.register(s);
                    // Auto Simon Says Stim and Momentum (1018-ss-*, branch todo-ss-stim-1018), own block.
                    SsStimMomentumCases.register(s);
                    // Auto Simon Says Timer Target on 4- and 5-round devices (1027-ss-*, branch ss4-1027), own block.
                    SsTimerTargetCases.register(s);
                    // M7 P5 Relic Triggerbot and Relic Look (1025-boss-relic-*, branch relic-1025), own block.
                    RelicCases.register(s);
                    RelicSwitches1225Cases.register(s); // the same two with their sub-switches off (1225-boss-relic-*)
                    // Quiz and relic wrong-click blockers (1090-1091, branch clickguards-1025), own block.
                    ClickGuardCases.register(s);
                    // AP3 run beside the Lights levers: no backwards step under the aura's turns (1026, ap3-backwards-1026).
                    Ap3LightsRunCases.register(s);
                    // The same route twice, aura off and on: the path must not change (1027, ap3-levers-1027).
                    Ap3LightsPathCases.register(s);
                    // Blink Charge + Release + Run in one box, in the boss world (1027, ap3-s2ee3-1027).
                    Ap3BlinkComboBossCases.register(s);
                    // Arrow Align Aura as fast as GrimAC allows: Clicks Per Tick 1-7, Turn And Click Same Tick, latency
                    // 0-300 ms, two-frame and same-frame controls (1027-aafast-*, mod aafast-1027), own block.
                    AaFastCases.register(s);
                    // To-do Doc puzzle items: Quiz, Tic Tac Toe, Creeper Beams, Ice Fill, Teleport Maze, Simon Says
                    // (1101-pz-*, 1101-ss-*, mod doc-puzzles-1101), own block.
                    DocPuzzleCases.register(s);
                    IceFillGrim1118Cases.register(s); // Auto Ice Fill hops with his own action in the same tick (icefillbugs-1118)
                    ShotCdGrim1130Cases.register(s); // shortbow shots at the automatic interval with his own action in the same tick (shotcd-auto-1130)
                    // Team Melody over a fake relay room: the round trip and the HUD boards (1102-boss-melody-*, tkdebt-1101).
                    TeamMelodyRelayCases.register(s);
                    MelodyLost1118Cases.register(s); // melodylost-1118
                    // A leap into a Posmsg ring: leap lines first, then the callout, spaced (1102-posmsg-*, posmsgleap-1102).
                    PosmsgLeapCases.register(s);
                    RelicMageLeap1213Cases.register(s); // relicleap-1213
                    // A leap teleport with a relative 0/0 look leaves his look alone, no mod code involved (1118-leap-relative-keeps-look).
                    LeapRotationCases.register(s);
                    CrystalLeap1112Cases.register(s); // crystalleap-1112
                    CrystalLeap1124Cases.register(s); // crystalleap-fast-1124
                    I3Leap1124Cases.register(s); // leap-p3-labels-i3-1124
                    I4LeapOut1223Cases.register(s); // I4 Leap Out: 1223-i4out-*, 1223-same-i4out-* (tkcover2-1222)
                    SsMessages1223Cases.register(s); // Simon Says reset line and Restart Key (tkcover2-1222)
                    QueueLeap1119Cases.register(s); // queueleap-1119
                    // His own use / attack / hotbar swap in the same tick as each P3 aura's packet (1105-same-*, grimsame-1105).
                    SameTickCases.register(s);
                    HisUse1225Cases.register(s); // his right click beside a feature's click (MultiActionsF)
                    AuraClickRhythmCases.register(s); // his left clicks at 10 a second and more beside an aura (turnfirst-settle-starve-1222)
                    TermTrigger1216Cases.register(s); // Terminal Triggerbot same-tick + retry (audit-boss2-1216 #4)
                    I4Stun1213Cases.register(s); // Auto Stun Goldor same-tick Grim cases
                    I4Release1214Cases.register(s); // Auto i4 release same-tick Grim cases
                    I4UseToggle1223Cases.register(s); // Auto i4 and its stun with Minecraft's Use Item on Toggle
                    I4Terror1116Cases.register(s); // Auto i4 Terror Aim same-tick Grim cases (1116-same-i4terror-*, i4terror-1116)
                    I4Mask1222Cases.register(s); // Auto i4 Auto Mask same-tick Grim cases (1222-same-i4mask-*)
                    SameTickGapCases.register(s); // grimgapB-1105
                    ThornAim1223Cases.register(s); // Thorn Triggerbot's aim, its same-tick Grim cases (thorn-trigger-aim-1223)
                    ApFaceDoor1126Cases.register(s); // Dungeons Autopilot Face Door on Arrival (1126-apfacedoor-*, autopilot-face-witherdoor-1126)
                    WitherAimCases.register(s); // Wither Aimbot in the Wither Boss Triggerbot (1111-witheraim-*, witheraim-1111)
                    FeatHCases.register(s); // Terminator Auto Clicker on both Grim configs (1109-termclick-*, 1109-ghost-*, featH-1109)
                    // M7 P5 with Hypixel's floorless P5 sidebar: dragons tracked, box, tracer, title, end splits (1108-boss-dragons-p5, dragons1108).
                    WitherDragonsP5Cases.register(s);
                    M7Dragons1204Cases.register(s); // m7dragons-fix-1204 (1204-boss-relics-prestart, 1204-boss-dragon-noburst)
                    DragonLines1229Cases.register(s);
                    AutoDebuff1222Cases.register(s); // autodebuff-restore-1222 (1222-autodebuff-*, 1222-same-autodebuff-*)
                    Ee3RouteGrimCases.register(s); // ee3route-1109
                    R1RouteGrim1203Cases.register(s); // ap3-newroutes-1203-r1 (AP3 route i4 -> S1, crouch through the Breaker window)
                    Ap3CrouchGrim1203Cases.register(s); // ap3crouch-1203 (AP3 crouch:<n> on Grim, same-tick use/swap/dig/attack)
                    Ap3HandoverGrim1203Cases.register(s); // ap3r1-sprint-1203 (align -> RUN hand-over under a stale sprint echo, same-tick use/swap/attack/tp/click)
                    Ap3R3GrimCases.register(s); // AP3 route 3 with the real Breaker Aura (1203-boss-ap3r3-*, ap3r3-grim-1203)
                    Ap3LeverTurn1115Cases.register(s); // ap3leverturn-1115
                    Ap3LeapLever1222Cases.register(s); // an AP3 Leap node lets a waiting section lever click out first (1222-ap3-leaplever-*)
                    LeverAllP3Cases.register(s); // leveraura-allp3-1130
                    Ap3AuraLook1116Cases.register(s); // ap3auralook-1116
                    Ap3HiddenMenu1222Cases.register(s); // a hidden leap or pets menu clicked while AP3 drives (1222-ap3-fastleap-*, 1222-ap3-petwheel-*)
                    BossPairs1222Cases.register(s); // two automations at once in a boss fight (1222-pairs-*)
                    LeverReach1130Cases.register(s); // leverreach-1130
                    TermCloseCases.register(s); // mod lines wait out a terminal opening (1111-termclose-*, termclose-1111)
                    MelodyProgressNow1124Cases.register(s); // melodyprogress-now-1124 / melodycustom-1124
                    InvSortGfs1202GrimCases.register(s); // Inventory Sorter /gfs same-tick Grim cases (1202-invsort-gfs-same-*, invsort-gfs-1202)
                    CovGap1223Cases.register(s); // P3 Nav, Discord presence lines, Motion Blur, update check (1223-boss-*, covgap-smallfeatures-1223)
                });
    }
}
