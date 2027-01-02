package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.TestMap;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * WP2: Hx fidelity, chat and HUD (port 25570). One shared server ({@code 100-hx-session}) and {@code 1NN-hx-*} cases,
 * each driving the mod through what Hypixel would send (system chat, overlay chat, sidebar, tab list, items, a map
 * packet, command responders) and asserting the mod's own state or a command the server received.
 *
 * <p>Case groups: {@link HxDungeonCases} (101-119), {@link HxSocialCases} (120-134), {@link HxHudCases} (135-140),
 * {@link HxBatCases} (521-523), {@link HxHostileCases} (150, last: it deliberately pollutes party state). Every package gets at least one positive
 * case and one forged/hostile case. Fixtures: {@code testkit-fixtures/{chat,sidebar,tab,hostile}/}.
 *
 * <p>The player stands on a platform at (-420, 150, -420): negative x/z keep ScoreCalculator's and LiveMap's
 * coordinate boss checks (F7 boss = x > -7 and z > -7) false, so "in a dungeon" means the clear.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class HxSuite implements FabricClientGameTest {

    public static final String SESSION = "100-hx-session";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Session.run(ctx, SESSION,
                (server, s) -> TestMap.on(server)
                        .platform(-420, 150, -420, 6)
                        .catchFloor(140)
                        .survival()
                        .clearInventory()
                        .spawn(-419.5, -419.5, 0f)
                        .build(),
                s -> {
                    ModUnderTest.require("killer560smod");
                    HxDungeonCases.register(s);
                    HxShareSite1229Cases.register(s); // 1229-hx-sharesite-stale-clock (mod sharesiteflake-1229)
                    HxTimerbugs1216Cases.register(s);
                    HxAcDoorOnly1115Cases.register(s);
                    HxAcDoorLand1228Cases.register(s);
                    HxDoorPrime1122Cases.register(s);
                    HxBloodDoor1223Cases.register(s);
                    HxDoorCrouch1230Cases.register(s); // 1230-hx-doorcrouch-* (mod door-crouch-1230)
                    HxDoorWarp1230Cases.register(s); // 1230-hx-doorwarp-* (mod doorwarp-1230)
                    HxRotPlace1230Cases.register(s); // 1230-hx-rotplace-* (mod flake-witherdoor-rotplace-1230)
                    HxStandEye1123Cases.register(s);
                    HxHalfTaken1222Cases.register(s);
                    HxStray1125Cases.register(s);
                    HxShortHop1225Cases.register(s);
                    HxLowBar1230Cases.register(s);
                    HxPlainDoor1229Cases.register(s);
                    HxWarp1224Cases.register(s);
                    HxManaEveryTick1229Cases.register(s);
                    HxAuraClose1203Cases.register(s);
                    HxPuzzleClose1202Cases.register(s);
                    HxMazeWalk1202Cases.register(s);
                    HxMaze1223Cases.register(s); // 1223-hx-maze-same-* (puzzlespeed-maze-1223)
                    HxMazeLag1231Cases.register(s); // 1231-hx-maze-* (mazemarket-1231)
                    HxAcCut1122Cases.register(s);
                    HxAcDoorLeft1121Cases.register(s);
                    HxGreenStart1122Cases.register(s);
                    HxGreenWarp1126Cases.register(s);
                    HxAcSpawnTrip1202Cases.register(s);
                    HxZpewOffLog1223Cases.register(s); // zpew-off-log-1223: no [ZPEW] lines while the feature is off
                    HxAirStart1223Cases.register(s);
                    HxPlanFirst1230Cases.register(s);
                    HxHopHisClick1202Cases.register(s);
                    HxQuizWarp1129Cases.register(s);
                    HxNpcWarp1224Cases.register(s); // warps while the heard look is on an NPC (weirdos-npcaim-1224)
                    HxQuizMinions1129Cases.register(s);
                    HxQuizLearn1223Cases.register(s);
                    HxLeaveWaits1129Cases.register(s); // Leave Rooms Early same-tick warps (ac-puzzle-interleave-1129)
                    HxWaterLeave1223Cases.register(s); // off at Water Board's last lever, back for its chest (ap-water-gap-1223)
                    HxToggleRest1224Cases.register(s); // features' keys with Minecraft's controls on Toggle
                    HxMapSettle1225Cases.register(s); // a puzzle click right after a map trip (aclt-puzzlesettle-1225)
                    HxHideLow1129Cases.register(s);   // 1129-hx-hidelow-same-* (ac-hide-low-1129)
                    HxHomeHold1231Cases.register(s);    // 1231-hx-homehold (f2stalls-1231)
                    HxGreenHome1227Cases.register(s);   // 1227-hx-greenhome-same-* (clear-end-greenroom-1227)
                    HxSellFull1223Cases.register(s);   // 1223-hx-sellfull-* (ac-autosell-full-1223)
                    HxDraftSell1231Cases.register(s);   // 1231-hx-draftsell-* (quiz-sackfull-1231)
                    HxSocialCases.register(s);
                    HxCovCommands1206Cases.register(s); // covgap-commands
                    HxThornParty1223Cases.register(s); // thorn-overkill-party-1223
                    HxHudCases.register(s);
                    HxBatCases.register(s); // 521-523, the Murkbat bat bonus (own block)
                    HxScoreChatDone1126Cases.register(s);
                    HxPuzzleDone1226Cases.register(s); // 1226-hx-puzzledone-* (puzzle-instant-score-1226)
                    HxBlazeGreen1230Cases.register(s); // 1230-hx-puzzlegreen-* (blaze-green-1230)
                    HxMapFull1231Cases.register(s); // 1231-hx-map-fullreveal (mazemarket-1231)
                    HxTttClick1230Cases.register(s); // 1230-hx-tttclick-* (mod ttt-lastclick-1230)
                    // Mod Chat + Party Commands (571-580, branch nt-modchat-party), before the hostile case that
                    // deliberately pollutes party state.
                    HxModChatPartyCases.register(s);
                    HxModChatDm1213Cases.register(s); // 1213-hx-modchat-* (modchat-dm-1213)
                    HxHostileCases.register(s);
                    // Command Shortcuts' custom rows (544), own block.
                    HxCmdShortcutsCases.register(s);
                    // Chat Keybinds with Command Shortcuts merged in (623-625), own block.
                    HxChatKeybindsCases.register(s);
                    HxFloorFix1230Cases.register(s); // Command Auto Correct floor typos (1230-hx-cmdtypo-floor)
                    // Lowball Ads and Seller Highlight (1222-hx-lowball-ad-send, 1222-hx-seller-highlight), own block.
                    HxLowball1222Cases.register(s);
                    HxLowballAuto1223Cases.register(s); // Lowball Ads' Auto In New Hub (lowball-autosend-1223)
                    // Profile Viewer + Nickhider changes (691-698, branch nt-pv-nick), own block.
                    HxPvNickCases.register(s);
                    // GUI/HUD items of 2026-10-11 (716-726, branch nt-gui-hud), own block.
                    HxGuiHudCases.register(s);
                    // Automation timed by the measured ping (791-796, branch nt-ping-automation), own block.
                    HxPingAutomationCases.register(s);
                    // Per-trigger-bot delays (797-798, branch nt-trigger-delays), own block.
                    HxTriggerDelayCases.register(s);
                    HxHisUse1225Cases.register(s); // holduse-others-1225
                    HxDoorAura1213Cases.register(s); // dooraura-1213
                    HxDoorMoved1226Cases.register(s);
                    HxChestLockedCases.register(s); // chestwp-1212
                    HxServerBrand1231Cases.register(s); // 1231-hx-brand-* (mod report-server-1231)
                    HxTttLever1225Cases.register(s);
                    HxWeirdos4TickCases.register(s); // weirdos-4tick-1227
                    HxTttLeave1226Cases.register(s);
                    HxFlagHuntB1110Cases.register(s);
                    // Secret Aura after a teleport landing (tickledger-1127), own block.
                    HxTickLedger1127Cases.register(s);
                    LeverReachAuraAct1202Cases.register(s);
                    // Player Cosmetics names: fade, tab, nametag height, own name in F5 (811-818, branch
                    // nt-cosmetic-names), own block.
                    HxCosmeticNameCases.register(s);
                    // Song Tag: a supporter's Spotify song above the name, over the relay (820, branch song-tag), own
                    // block.
                    HxSongTagCases.register(s);
                    // Spotify Controls, lyric clock re-sync, My Lyrics In F5, Smooth Lyric Scroll, supporter-only
                    // Share My Song (2840-2845, branch spotify-controls-1026), own block.
                    HxSpotifyControlsCases.register(s); HxSpotifyLyrics1108Cases.register(s);
                    HxSpotifyDocCases.register(s);
                    HxSongTagParty1105Cases.register(s); // spotshare-1105: the party room survives a warp
                    HxModTag1213Cases.register(s); // modtag-1213: Mod Tag in the lobby room whatever Mod Chat does
                    HxPartyRoomProof1222Cases.register(s); // partyroom-proof-1222: the relay is shown a party room's names
                    HxPartyState1118Cases.register(s); // partystate-1118: one party tracker, every line form, the tab widget
                    HxSongFix1106Cases.register(s); // songfix-1106: a non-supporter sees a supporter's song and name
                    HxYtLyrics1108Cases.register(s);
                    HxVideoCaptions1222Cases.register(s); // lyrics-video-subs-1222: a video's captions when no lyrics are found
                    // Auto Meow replies in the trigger's channel, and Mod Chat sends (874, branch
                    // nt-automeow-channel), own block.
                    HxAutoMeowChannelCases.register(s);
                    // Name Animation: Wave / Pulse / Off on faded names, own and shared (960-965, branch
                    // name-wave), own block.
                    HxNameWaveCases.register(s);
                    // Auto Blood Camp: offset from the kill timer, Blood Room gate, aim height, human turn, mouse
                    // takeover, miss retry, Freecam Mode (177-183, branch bloodcamp-1015), own block.
                    HxBloodCampCases.register(s);
                    // Custom Scoreboard made simpler: right-edge anchor, on-screen clamp, old configs, real lines
                    // (1661-1667, branch scoreboard-simple-1015), own block.
                    HxScoreboardCases.register(s);
                    // Staleness of the FPS pass's caches: every cached input changed, the display read back
                    // (1016-hx-stale-*, branch fps-combined-1016), own block.
                    HxStaleCases.register(s);
                    // P3 Status HUD and titles, Chat Hider's dungeon pack (2140-2142, branch p3-chat-1025), own block.
                    HxP3ChatCases.register(s);
                    // F7 boss HUDs at exact server ticks (1102-hx-goldor-tick, 1102-hx-storm-line; mod branch f7hud-1102).
                    HxF7HudCases.register(s);
                    // Dungeon alerts of 2026-10-25: low health, Livid extras, score warning, secret feedback, breaker
                    // charges, key spawn (1025-alerts-*, branch dungeon-alerts-1025), own block.
                    HxAlerts1025Cases.register(s);
                    HxRagStrength1201Cases.register(s);
                    HxRagCooldown1214Cases.register(s); // ragaxe-auto-cooldown-1214
                    HxRagTimer1223Cases.register(s); // ragaxe-timer-1223
                    HxHideArmor1205Cases.register(s); // hidearmor-1205
                    HxConnectedTextures1213Cases.register(s); // connected-textures-1213
                    HxSpeedMeter1211Cases.register(s); // speedmeter-1211
                    HxGuardBack1225Cases.register(s); // 1225-hx-guard-* (mod guard-reset-1225)
                    HxDropGuard1211Cases.register(s); // dropguard-1211
                    HxItemTimers1223Cases.register(s); // item-timers-1223
                    HxQolVisuals1211Cases.register(s); // qolvisuals-1211
                    // featB-1108 dungeon alerts (Rare Room, Rare Drop, Duplicate Class, Wither King), mod branch featB-1108.
                    HxFeatB1108Cases.register(s);
                    HxStackAlert1225Cases.register(s);
                    HxRoomTimes1225Cases.register(s); // 1225-hx-roomtimes-* (mod roomrecords-1225)
                    // To-do Doc items of 2026-11-01: Creation Cooldown, Insta Clear Warning, Gyrokinetic Wand Overlay,
                    // Chat Tabs (1101-extras-*, mod branch doc-extras-1101), own block.
                    HxDocExtras1101Cases.register(s);
                    // Chat Channel Indicator (1116-chatchannel-*, mod branch chatchannel-1116).
                    HxChatChannel1116Cases.register(s);
                    // Item Alerts: Bottle Full Alert, Runebook Rarity Alert (1118-itemalerts-*, mod branch bottlealert-1118).
                    HxItemAlerts1118Cases.register(s);
                    // To-do Doc items of 2026-11-01: Score Warning, split Counting, Core Entry, Livid, Blessings Boss
                    // Only, Trigger lines, locked chests and chest drops, Door Keys (1101-dhud-*, mod doc-dhud-1101).
                    HxDocDhud1101Cases.register(s);
                    // Secret clicks counted only once the server shows them (1211-ar-secretconfirm-*, mod branch secrettracker-1211).
                    HxSecretConfirm1211Cases.register(s);
                    // A chest's loot is no secret however late, an item secret near a chest is one (1223-ar-chestloot).
                    HxChestLoot1223Cases.register(s);
                    // Split Timers chat colors from the HUD, Core Entry reads 0 for players already inside
                    // (1102-splitchat-*, mod branch splitchat-1102), own block.
                    HxSplitChat1102Cases.register(s);
                    HxBestPace1225Cases.register(s); // 1225-hx-bestpace-* and -splits-p5-column (mod bestpace-1225)
                    // ScoreboardData with Custom Scoreboard off; Auto GFS's Dungeons/Kuudra gate (1026-hx-sbdata-*, mod
                    // open-key-1026), own block.
                    HxSbData1026Cases.register(s);
                    // Boss Health: name tags and boss bars to HUD lines (1025-bosshp-*, branch boss-hp-1025), own
                    // block, last: it latches the boss room and its cleanup case leaves it again.
                    // Performance HUD stutters: frame times and attribution (1026-stutter-*, branch stutter-1026).
                    // Before Boss Health, which latches the boss room until its cleanup case.
                    // The pre-2.0 mining features (1101-mining-*, mod doc-mining-1101), own block, before Boss Health.
                    s.register20(HxMining1101Cases::register);
                    s.register20(HxFiestaFlask1116Cases::register);
                    s.register20(HxMineHud1117Cases::register);
                    // Commission Mobs and the Emissary label's gray distance (1103-mining-*, mod commissions-1103).
                    s.register20(HxCommissions1103Cases::register);
                    // Per-block commission areas, event-driven highlights, carpet stability (1103-mining-block-area,
                    // -highlight-latency, -carpet-stable; mod mithrilarea-1103).
                    s.register20(HxMiningArea1103Cases::register);
                    // Commission Block Colors (1114-commcolors-*, mod glacitecomm-b-1114).
                    s.register20(HxCommColors1114Cases::register);
                    s.register20(HxCrystalWalls1104Cases::register);
                    s.register20(HxDarkStone1104Cases::register);
                    // Blaze Solver boxes against water behind / in front / around (1103-blaze-water, mod blazewater-1103).
                    HxBlazeWater1103Cases.register(s);
                    HxDioriteGlass1103Cases.register(s);
                    HxEspDepth1103Cases.register(s);
                    HxPortalPixels1103Cases.register(s);
                    HxPortalFar1129Cases.register(s);
                    HxPortalLate1130Cases.register(s);
                    HxPortalHeld1130Cases.register(s);
                    HxScoreBoss1130Cases.register(s);
                    HxAlphaPaul1224Cases.register(s);
                    HxKeySphere1121Cases.register(s);
                    HxDoorKeyTracer1209Cases.register(s);
                    HxZFight1104Cases.register(s);
                    // My Lyrics In F5 on screen, real Spotify, as the player and as Play As Mob (1103-f5-lyric-pixels, mod f5lyrics2-1103).
                    HxF5LyricPixels1103Cases.register(s);
                    // Pickobulus timer and Commission HUD progress between tab refreshes (1103-mining-pick-timer,
                    // 1103-mining-com-progress*, mod mithril-interp-1103).
                    s.register20(HxMiningInterp1103Cases::register);
                    // Commission Route, Walk / AOTE / Etherwarp (1103-mining-route-*, mod comroute-1103).
                    s.register20(HxCommissionRoute1103Cases::register);
                    // Commission Mob Style and no range (1103-mining-mob-*, mod mithril-mobs-1103).
                    s.register20(HxCommissionMobs1103Cases::register);
                    // Powder Ghast alert, timer, box and tracer (1103-powderghast-*, mod powderghast-1103).
                    s.register20(HxPowderGhast1103Cases::register);
                    // Crystal Hollows powder grinding (1103-powdergrind-*, mod powdergrind-1103).
                    s.register20(HxPowderGrind1103Cases::register);
                    // Chat Hider mining/sack hides and Hide Treasure Chest Uncovered (1104-chattidy-*, mod chattidy-1104).
                    HxChatTidy1104Cases.register(s);
                    // Chat Hider custom list, alert sounds, mask proc sound, Terracotta style, HUD text store (1124-*, mod gaps-sounds-hud-1124).
                    HxGapsSoundsHud1124Cases.register(s);
                    // Auto Dialogue answers a prompt whose option is nested (1122-autodialogue-*, mod autodialogue-1122).
                    HxAutoDialogue1215Cases.register(s);
                    HxAutoDialogue1214Cases.register(s);
                    HxAutoDialogue1213Cases.register(s);
                    HxAutoDialogue1122Cases.register(s);
                    // Garden Plot Menu (1126-gardenplot-menu, mod garden-plot-menu-1126).
                    HxGardenPlot1126Cases.register(s);
                    // Treasure chest hide / tracer / countdown and the Golden Goblin (1104-chestgoblin-*, mod chestgoblin-1104).
                    s.register20(HxChestGoblin1104Cases::register);
                    // Beeheemoth Highlight and Tree Gift Messages (1123-foraging-*, mod beeheemoth-foragingtab-1123).
                    s.register20(HxForaging1123Cases::register);
                    s.register20(HxAgatha1123Cases::register);
                    s.register20(HxTreeRegen1123Cases::register);
                    HxTeamLedger1124Cases.register(s);
                    HxJoinerStats1225Cases.register(s); // 1225-hx-joinerstats-* (mod sweepfeat-join-1225)
                    HxBlacklist1225Cases.register(s); // 1225-hx-blacklist-* (mod sweepfeat-blacklist-1225)
                    HxAutoKickReqs1225Cases.register(s); // 1225-hx-autokick-* (mod sweepfeat-reqs-1225)
                    HxClassReminders1225Cases.register(s); // 1225-hx-class-reminders (mod classremind-1225)
                    HxCommandUsage1205Cases.register(s);
                    HxWarpout1222Cases.register(s); // 1222-hx-warpout-command, -suggest (mod warpout-cmd-1222, warpout-autofill-1222)
                    HxBanStore1223Cases.register(s); // 1223-hx-banstore-thread (mod firstuse-1223)
                    HxFirstUse1223Cases.register(s); // 1223-hx-firstuse-ticks (mod firstuse-rest-1223)
                    HxPhone1225Cases.register(s); // 1225-hx-phonelink-send (mod phone-app-link-1225)
                    HxPhoneAway1228Cases.register(s); // 1228-hx-phonelink-away (mod phone-autoclose-1228)
                    HxNameShare1222Cases.register(s); // 1222-hx-names-share (mod warpout-autofill-1222)
                    s.register20(HxSweepOverlay1124Cases::register);
                    // Highlight Optimal Blocks: practical picks and every tree of the kind last broken (mod optimal-blocks-reachable-1124).
                    s.register20(HxSweepReach1124Cases::register);
                    HxKitCheck1124Cases.register(s);
                    HxArrowPoison1225Cases.register(s); // 1225-hx-arrow-poison (mod arrowpoison-1225)
                    // Crystal Hollows Map HUD (1104-chmap-hud, mod chhud-1104).
                    s.register20(HxChMapHud1104Cases::register);
                    // Structure Scanner: every loaded chunk once, named waypoints (1104-chscan-scan, mod chscan-1104).
                    s.register20(HxChScan1104Cases::register);
                    // Treasure chest Hide Opened re-send and the chain tracer (1104-chestfx-*, mod chestfx-1104).
                    s.register20(HxChestFx1104Cases::register);
                    // Treasure chests only in the Crystal Hollows, never carried to another world (1117-chesthl-*, mod chesthl-ch-1117).
                    s.register20(HxChestHollows1117Cases::register);
                    // Powder Chest Triggerbot: swap to the best Gemstone Powder drill, click, rate limit (1104-chestbot-*, mod chestbot-1104).
                    s.register20(HxChestBot1104Cases::register);
                    // Water Board reward chest click with his use / scroll / dig / teleport in its ticks (1115-same-waterchest-*, mod acslow3-1115).
                    HxWaterChest1115Cases.register(s);
                    // The next trip's sneak goes down with a puzzle's last click (1223-hx-presneak-same-*, mod aclt-presneak-1223).
                    HxPreSneak1223Cases.register(s);
                    // Auto Blaze's entry sneak with his action in the ticks it starts and ends (1228-hx-blazesneak-same-*, mod onetick2-1228).
                    HxBlazeSneak1228Cases.register(s);
                    HxQuizPress1129Cases.register(s);
                    // Auto Water Board lever clicks (the board recovery sends many) with his use / swap / attack in their ticks (1129-same-waterlever-*, mod waterboard-fail-1129).
                    HxBreakerDefault1225Cases.register(s);
                    HxWaterLever1129Cases.register(s);
                    // Auto Three Weirdos and Auto Boulder clicks with his own actions in their ticks (1222-same-weirdos-*, 1222-same-boulder-*).
                    HxSameTickGaps1222Cases.register(s);
                    // Auto Restart Failed Puzzles: the draft swap and use with his use / dig / teleport / scroll in their ticks (1127-same-puzzlerestart-*, mod blazefail-restart-1127pm).
                    HxPuzzleRestart1127Cases.register(s);
                    HxPuzzleRestart1210Cases.register(s);
                    // Auto Blaze itself shooting, with his use / attack / scroll / teleport / click in its ticks (1202-same-blazeshot-*, mod blazehydra-1202).
                    HxBlazeShot1202Cases.register(s);
                    HxNoArrows0101Cases.register(s);
                    HxSolverDraw1206Cases.register(s);
                    // Creeper Beams exit: the warp handed over in the last hit's tick, with his use / dig / scroll / teleport in its ticks (1129-hx-beamsexit-same-*, mod beams-exit-1129).
                    HxBeamsExit1129Cases.register(s);
                    HxChestExit1223Cases.register(s);
                    HxTallExit1229Cases.register(s);
                    HxShutBoom0101Cases.register(s);
                    HxIcePath1223Cases.register(s);
                    // Reward chest step closes the window it opened itself, waits on his own screen (1126-same-rewardchest-close-*, 1126-rewardchest-player-screen).
                    HxRewardChestClose1126Cases.register(s);
                    // A reward chest that opens with no window is over the tick its lid's block event arrives (1223-hx-chestlid, mod aclt-chestlid-1223).
                    HxChestLid1223Cases.register(s);
                    // Auto Blaze closes its secret chest's window (1202-same-blazechest-*, 1202-blazechest-his-window, mod blazechest-1202).
                    HxBlazeChest1202Cases.register(s);
                    // An aura and a puzzle click one chest before its window is back: still closed (1229-chest-twoclicks-*, mod acloss-1229).
                    HxChestTwoClicks1229Cases.register(s);
                    // Auto Creeper Beams' melee solving a room, with his use / dig / scroll / forward key / teleport in its ticks (1223-hx-beamsmelee-same-*, mod puzzlespeed-beams-1223).
                    HxBeamsMelee1223Cases.register(s);
                    // ShortWalk crouches the step a full key would overshoot at speed 0.6 (1216-hx-shortwalk-highspeed, 1216-same-shortwalk-crouch-*, mod blazewalk-crouch-1216).
                    HxShortWalkCrouch1216Cases.register(s);
                    HxStepAfterTp1226Cases.register(s); // 1226-hx-step-* (step-after-tp-1226)
                    HxWalkStrafe1230Cases.register(s); // 1230-hx-walkstrafe-*, 1230-same-walkstrafe-* (walk-strafe45-1230)
                    // Powder chests he dug with no line, beside another player's, far, island lapse, section update (1113-chestmiss-*, mod chestmiss-1113).
                    s.register20(HxChestMiss1113Cases::register);
                    // Swap To Drill On Pigeon and Auto Ult, idle and with his use / attack / swap in their ticks (1105-same-*, grimgapC-1105).
                    HxSameTick1105Cases.register(s);
                    // Auto Ult on the lines Hypixel sends (1225-hx-autoult-lines).
                    HxAutoUlt1225Cases.register(s);
                    // Swap To Drill On Pigeon: Powder Bonus / Compact Level, claim powder detection (1114-drillswap-*, mod drillswap-1114).
                    s.register20(HxDrillSwap1114Cases::register);

                    // Auto Superboom, cheat only, with his dig / use / scroll / teleport in the swap tick (1108-same-superboom-*, featD-1108).
                    HxSuperboom1108Cases.register(s);
                    HxSuperboomRange1118Cases.register(s);
                    HxBreakerMerge1225Cases.register(s);
                    HxSimHeadName1204Cases.register(s);
                    // Storm Bow release and Auto M5, idle and with his actions in their ticks (1111-*stormbow*, 1111-*autom5*, mod stormm5-1111).
                    HxStormM51111Cases.register(s);
                    HxCheatBugs1109Cases.register(s);
                    // Deployables: lantern circles, in-radius and the timer HUD (1104-minedeploy, mod minedeploy-1104).
                    s.register20(HxMineDeploy1104Cases::register);
                    s.register20(HxDeploySphere1116Cases::register);
                    // Owner requests 2026-11-03 late (1103-mask-proc-title, 1103-partycmd-self).
                    HxOwner1103Cases.register(s);
                    // Party Commands floor requests: Creation Cooldown wait, retry, your own !f (1104-partycmd-floor-*, mod partycmd-1104).
                    HxPartyFloor1104Cases.register(s);
                    PartyWords1229Cases.register(s);
                    HxHypLanding1229Cases.register(s);
                    HxPlain1230Cases.register(s);
                    HxPlainFirm0101Cases.register(s);
                    HxCorrections1231Cases.register(s);
                    HxAhead1230Cases.register(s);
                    HxLagCost1225Cases.register(s); // 1225-hx-lag-cost (mod lagcost-1225)
                    HxOfficerCmd1118Cases.register(s);
                    // Resume Held Break After Menus (1103-mining-hold-*, mod mithril-hold-1103).
                    s.register20(HxAttackHold1103Cases::register);
                    // Team Melody config first read off the render thread (1122-melody-config-load, melodyhud-load-1122).
                    HxMelodyConfigLoad1122Cases.register(s);
                    // Powder Break Sounds (1104-powdersound-*, mod powdersound-1104).
                    s.register20(HxPowderSound1104Cases::register);
                    // Owner-evidence log lines (1102-diag-*, mod diag-1101): Fast Leap stuck state, Raffle start dump.
                    HxDiag1102Cases.register(s);
                    // Online Count heartbeat against a stub relay (1102-online-*, mod onlinecount-1102), own block.
                    HxOnline1102Cases.register(s);
                    // The count, the safety list and the supporter list without polling, spread reconnects (1228-usage-*).
                    HxUsage1228Cases.register(s);
                    // How Lucky Are You / Full RNG Tracker (1101-luck-*, mod branch doc-rng-1101), own block.
                    HxLuckCases.register(s);
                    // Every-drop coverage: mob/sea creature kills, Looting, slayer level, RNG Meter, Kuudra, Nucleus,
                    // Experiments, Unknown-floor claims (1102-luck-*, mod branch luck2-1101).
                    HxLuck1102Cases.register(s);
                    // Ability, bow and drop-first kill counting, armor pieces, identical drop lines (1118-luck-*, luckcount-1118).
                    HxLuck1118Cases.register(s);
                    // Starred and player-model kills, books by id, Magic Find per mob, overall luck, old records (1202-luck-*).
                    HxLuck1202Cases.register(s);
                    // Dark Mode: world / HUD tint by framebuffer pixels, screens untouched, settings reload (1102-darkmode-*,
                    // mod branch darkmode-1102), own block.
                    HxDarkMode1102Cases.register(s);
                    // Tab on top: the player list over every mod HUD, the shared Ability key tap/hold rule (1106-tabtop-*).
                    HxTabTop1106Cases.register(s);
                    HxStutterCases.register(s);
                    HxBossHealthCases.register(s);
                    // 1103-kickrejoin-*: Kick Rejoin Timer (mod kickhub-1103).
                    HxKickRejoin1103Cases.register(s);
                    HxAntiMacro1211Cases.register(s);
                    HxRejoin1111Cases.register(s);
                    HxFreecamLoading1223Cases.register(s); // freecam-loading-1223: Freecam on through a world change
                    // mod m3splits-1205: the floor holds through the M3 Guardians sidebar (1205-hx-m3-guardians-floor).
                    HxM3Floor1205Cases.register(s);
                    // mod chport-1104: the Mining features pulled from staging-mining-3 (2026-11-04).
                    s.register20(HxMining3Cases::register);
                    // mod glacitecomm-c-1114: the Glacite Mineshafts card (1114-mineshaft-*).
                    s.register20(HxMineshaft1114Cases::register);
                    // Hide Ghost Mobs: a silent starred mob in a map-cleared room is hidden, idle, unstarred or later-heard ones never (1109-ghostmob-hide, 1118-ghostmob-*, mod ghostmob-redo-1118).
                    HxGhostMob1109Cases.register(s);
                    HxSlowLine1231Cases.register(s); // 1231-hx-*-slow-line (mod slowline-others-1231)
                    // mod highlight-random-mobs-1125: a starred tag never moves to a plain mob beside it (1125-esp-starred-*).
                    HxStarredMatch1125Cases.register(s);
                    HxStreamSafe1214Cases.register(s); // 1214-esp-streamsafe (mod streamsafe-1214)
                    HxStreamSafeMore1215Cases.register(s); // 1215-hx-streamsafe-* (mod streamsafe-more-1215)
                    HxStreamSafeClick1223Cases.register(s); // 1223-hx-streamsafe-click-back (mod streamsafe-clickback-1223)
                    HxMobStyle1222Cases.register(s); // 1222-hx-mobstyle-model (mod boxstyles-1118-w22)
                    HxArrowParticles1117Cases.register(s);
                    // mod invisibug-1122: Invisibug Highlight.
                    s.register20(HxInvisibug1122Cases::register);
                    s.register20(HxInvisibug1125Cases::register); // 1125-invisibug-* (invibug-tracer-1125)
                    HxEnderNode1128Cases.register(s); // 1128-endernode-* (mod endernode-1128: Ender Nodes)
                    HxRuneDisabler1222Cases.register(s); // 1222-hx-rune-* (mod rune-disabler-1222: Rune Disabler)
                    // mod featC-1108: Puzzle HUD, Reparty, Watcher Helper.
                    HxFeatC1108Cases.register(s);
                    HxCursorStay1225Cases.register(s); // 1225-hx-cursor-stay (mod cursorstay-1225)
                    // mod featG-1109: Carry Tracker.
                    HxFeatG1109Cases.register(s);
                    // mod staging-coopsim: the co-op sim's guest channels stay shut on a Hypixel-labeled server.
                    HxCoop1109Cases.register(s);
                    // mod rmpearl-1209: the removed Block Ender Pearls In Boss.
                    HxNoBossPearl1209Cases.register(s);
                    s.register20(HxGlaciteCommA1114Cases::register);
                    HxNoLocraw1115Cases.register(s);
                    HxMapCycler1118Cases.register(s);
                    HxMapScan1129Cases.register(s); // 1129-hx-mapscan-* (mod mapscan-trap-1129)
                    HxMapScan1203Cases.register(s); // 1203-hx-mapscan-icefill-variant (mod icefillid-1203)
                    HxMapScan1223Cases.register(s); // 1223-hx-mapscan-corner-late (mod aclt-corner-1223)
                    HxMapGridTransfer1202Cases.register(s); // 1202-hx-mapgrid-transfer-*
                    HxMapShape1228Cases.register(s); // 1228-hx-map-shape (mod predict-shape-1228)
                    HxMapStale1203Cases.register(s); // 1203-hx-mapstale-held-transfer (mod mapstale-1203)
                    HxRoomScan1222Cases.register(s); // 1222-hx-roomscan-* (mod room-scan-consumers-1222)
                    // mod qol-port-1126: Calculator, Wiki Lookup, Chat Mention Alert, Reminders, Item Pickup Log (1126-hx-qol-*).
                    HxQolPort1126Cases.register(s);
                    HxRemindMenu1213Cases.register(s); // 1213-hx-remind-menu, -hud (mod remind-menu-1213)
                    HxSecretsNeeded1202Cases.register(s); // 1202-hx-secretsneeded-early (mod secretsneeded-early-1202)
                    HxCover1225Cases.register(s); // 1225-hx-* (fullusage-cover-1225: /breakeraura, score party lines)
                    HxCover2Sends1223Cases.register(s); // 1223-hx-*, 1223-same-abilitykeys-* (tkcover2-1222)
                    HxMapInfo1225Cases.register(s); // 1225-hx-mapinfo-* (mod mapinfo-slow-1225)
                    HxManaSplit1230Cases.register(s); // 1230-hx-manahand-split (mod mana-hold-gaps-1230)
                });
    }
}
