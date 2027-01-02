package dev.testkit.gametest.logic;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;

/**
 * WP5: pure logic, fixture integrity and pattern coverage, at the title screen (the inWorld block in a throwaway singleplayer world: ItemStacks need bound item components) - no server, no anticheat.
 * Scenario names start {@code 35N-logic-}; {@code -Psuite=logic} selects them. Whole suite budget: 60 s.
 *
 * <pre>
 * 350-logic-catalog            tools/extract-patterns.py's catalog (mod SOURCE) agrees with the loaded JAR
 * 351-logic-fixture-integrity  every fixture: schema, unique id, source file:line real and related, patterns agree
 * 352-logic-pattern-coverage   % of static patterns a fixture cites; every action-gating pattern has a positive one
 * 353-logic-hostile-anchors    forged player lines vs action-gating patterns and their handlers; backtracking bound
 * 354-logic-terminals          TerminalSolverFeature.solve/pickAutoClickTarget on boards, Rubix property sweep
 * 355-logic-experiments-puzzles ExperimentSolver, tic tac toe optimality, Three Weirdos lists, Ice Fill gaps
 * 356-logic-score-blessings    ScoreCalculator tables/worked runs/S+ sufficiency, roman numeral parsers
 * 357-logic-items-ap3-routes   ItemIdentity + every skyblockId reader, AP3 push sizes and store precision, routes JSON
 * 358-logic-mapcode-floorlayout MapCode round trip/fuzz, SimFloorLayout helpers and seeded determinism
 * 1224-logic-sim-sealedcut      the sim's last-resort doorway is never cut into a closed-off corner of a room
 * 359-logic-bazaar-party       Bazaar flip sizing/book direction/ranking, party-command authorization
 * 2775-logic-bazaarflip        cut Instant Buy titles, Bought/You sold/NPC-limit lines, Buy up to, the amount sign,
 *                              typed Target Purse, the scan's NPC-limit cap (BazaarFlipLogicCases)
 * 2797-logic-flip-1101         Bazaar stack sizes and order limits, the max-orders line, AH fees and flips, the AH
 *                              chat lines (Flip1101LogicCases)
 * 362-logic-boss-timers        0.27.2 pacing: Tick Timers, Blood Camp kill, Auto i4 prediction re-roll
 * 402-logic-autokick-units     Auto Kick populate: fastest_time_s is milliseconds (real AntsRNG profile, 263003 -> 264 s)
 * 4101..4103-logic-banreport-* Auto Report Bans: a fake Hypixel ban screen builds one scrubbed report; off builds
 *                              nothing; other kicks, chat and other servers build nothing (BanReportCases)
 * 1224-logic-logwrite-slowdisk  a slow log disk does not hold the render thread; no line lost (LogWrite1224Cases)
 * 363-logic-roof-cover         Interactive Map landings outside the sim: an open roof refused, under a ceiling accepted
 * 776..786-logic-autoupdate-*  Auto Update against a fake GitHub (asset choice, checksum, same hash, gates, installer):
 *                              AutoUpdateCases; they run on the TEST thread (the installer cases wait seconds)
 * 991..993-logic-reboot-*     /reboot's launcher detection and its relauncher process (RebootCases), TEST thread
 * 1222-logic-stabboot-*        one broken part never takes the rest down and the log names it: ModBoot's steps, HUD elements,
 *                              chat readers (StabBoot1222Cases); 1223-logic-hud-layers the same for HUD layers (StabBoot1223Cases)
 * 1223-logic-settings-survive-exit a setting changed right before a crash or a quit is on the disk (SettingsExit1223Cases), TEST thread
 * 1225-logic-save-whole       data files take the old file's place whole (SaveDurable1225Cases), TEST thread
 * 1225-logic-save-flushed     what is saved is on the disk itself before it counts, never on the game's thread (same class)
 * 1225-logic-data-badentry    one damaged AP3 plan or a file open elsewhere costs nothing else (same class)
 * 1223-logic-profile-work-survives-exit a Profiles page button that was at its files when the game crashed got done (same class)
 * 1224-ui-feature-page, -shots  Home's Modules card and Add More Modules of a picked jar (FeaturePage1224Cases), TEST thread
 * 1222-logic-picked-no-mainmenu a jar picked without Main Menu draws the mod's buttons (PickedDraw1222Cases), TEST thread
 * 1223-logic-luck-accounts    How Lucky Are You's chest bonuses stay with their account (LuckAccounts1223Cases), TEST thread
 * 1222-logic-picked-links      every class links with only what its module requires (PickedLinks1222Cases), TEST thread
 * 1222-logic-picked-calls      features on a jar picked without a module they used to call (PickedCalls1222Cases), TEST
 *                              thread: it opens and closes a singleplayer world
 * 1225-logic-planner-helpers  the warming threads run at normal priority while a plan is waited for
 *                              (PlannerHelpers1225Cases), TEST thread: it opens and closes a singleplayer world
 * 2776-logic-mana-world-reset the etherwarp mana hold (Stat Bars' action-bar reading) clears on every world change
 *                              (ManaResetCases), TEST thread: it opens and closes a singleplayer world
 * 1224-logic-ac-tripfirst      a trip right after a door opened does not wait for the whole floor graph (TripFirst1224Cases)
 * 1224-logic-ac-tripqueue      a trip goes before jobs queued on the planner thread, TEST thread: opens a singleplayer world
 * 1227-logic-ac-tileahead      a trip does not wait for a tile searched ahead of time that it does not go to (TripFirst1224Cases)
 * 1228-logic-ac-quickwait      a trip on a floor still being mapped does not wait for the quick graph on a busy PC (TripFirst1224Cases)
 * 1225-logic-ac-cachewait      a trip does not wait for the rest of a search worked out ahead of time (TripFirst1224Cases)
 * </pre>
 *
 * The catalog comes from {@code python tools/extract-patterns.py -PmodSource=<mod checkout>}; the mod source is read
 * from modSource in testkit.properties ({@code -Dtestkit.modSource}, {@code $TESTKIT_MOD_SOURCE}); without one the source checks SKIP.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class LogicSuite implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        long t0 = System.nanoTime();
        LogicCase.ahead(Map.of("784-logic-autoupdate-helper", AutoUpdateCases::helper, "785-logic-autoupdate-helper-refuse", AutoUpdateCases::helperRefuse));
        LogicCase.ahead(Map.of("992-logic-reboot-helper", RebootCases::helper, "993-logic-reboot-helper-timeout", RebootCases::timeout));
        LogicCase.ahead(Map.of("1214-logic-box-style-check", BoxStyleCheckCases::check));
        CoreOnlyBootCases.run(ctx);
        PickedJarCases.run(ctx);
        SwapSafetyCases.run(ctx);
        FeaturePage1224Cases.run(ctx);
        PickedDraw1222Cases.run(ctx);
        LogicCase.runOffClient(ctx, "1223-logic-luck-accounts", c -> LuckAccounts1223Cases.accounts(ctx, c));
        PickedLinks1222Cases.run(ctx);
        PickedCalls1222Cases.run(ctx);
        LogicCase.run(ctx, PlainLanding1225Cases.NAME, PlainLanding1225Cases::casts);
        LogicCase.run(ctx, "1229-logic-hopper-teleport", PlainLanding1225Cases::hoppers);
        LogicCase.run(ctx, ModuleSplit1206Cases.NAME, ModuleSplit1206Cases::run);
        LogicCase.run(ctx, ModuleCheatAutoCases.NAME, ModuleCheatAutoCases::run);
        LogicCase.run(ctx, ModuleChatCases.NAME, ModuleChatCases::run);
        LogicCase.run(ctx, ModuleChat3Cases.NAME, ModuleChat3Cases::run);
        LogicCase.run(ctx, ModuleSocialCases.NAME, ModuleSocialCases::run);
        LogicCase.run(ctx, ModuleItemsCases.NAME, ModuleItemsCases::run);
        LogicCase.run(ctx, ModuleHudCases.NAME, ModuleHudCases::run);
        LogicCase.run(ctx, ModuleMiscCases.NAME, ModuleMiscCases::run);
        LogicCase.run(ctx, ModuleMiningForagingCases.NAME, ModuleMiningForagingCases::run);
        LogicCase.run(ctx, ModuleChatRestCases.NAME, ModuleChatRestCases::run);
        LogicCase.run(ctx, ModuleItemsCases.NAME2, ModuleItemsCases::run2);
        LogicCase.run(ctx, SimHostCases.NAME, SimHostCases::run);
        LogicCase.run(ctx, ModuleDungeonACases.NAME, ModuleDungeonACases::run);
        LogicCase.run(ctx, ModuleDungeonBCases.NAME, ModuleDungeonBCases::run);
        LogicCase.run(ctx, ModuleRoutesCases.NAME, ModuleRoutesCases::run);
        LogicCase.run(ctx, ModuleCheatCardsCases.NAME, ModuleCheatCardsCases::run);
        LogicCase.run(ctx, ModuleDungeonRestCases.NAME, ModuleDungeonRestCases::run);
        LogicCase.run(ctx, ForceOnlyUpdateCases.NAME, ForceOnlyUpdateCases::run);
        ModuleAloneCases.run(ctx);
        SimModuleBootCases.run(ctx);
        CoreMenuCases.run(ctx);
        LogicCase.run(ctx, "1223-logic-feeds-off", FeedLoopCases::feedsOff); // first: it counts what is asked for
        LogicCase.run(ctx, "1223-logic-feeds-users", FeedLoopCases::feedsUsers);
        LogicCase.runOffClient(ctx, "1223-logic-backoff-prices", BackoffCases::backoffPrices);
        LogicCase.runOffClient(ctx, "1223-logic-backoff-lists", BackoffCases::backoffLists);
        LogicCase.runOffClient(ctx, "1223-logic-net-packed", PackedDownloadCases::packed);
        LogicCase.run(ctx, "1209-logic-denick-detect", Denick1209Cases::detect);
        LogicCase.run(ctx, "1209-logic-denick-party", Denick1209Cases::party);
        LogicCase.run(ctx, "1209-logic-denick-skin", Denick1209Cases::skin);
        LogicCase.run(ctx, "1209-logic-denick-conflict", Denick1209Cases::conflict);
        LogicCase.run(ctx, "350-logic-catalog", FixtureCases::catalog);
        LogicCase.run(ctx, "351-logic-fixture-integrity", FixtureCases::integrity);
        LogicCase.run(ctx, "352-logic-pattern-coverage", FixtureCases::coverage);
        LogicCase.run(ctx, "353-logic-hostile-anchors", HostileCases::sweep);
        LogicCase.run(ctx, "355-logic-experiments-puzzles", SolverCases::experimentsAndPuzzles);
        LogicCase.run(ctx, "356-logic-score-blessings", DomainCases::scoreAndBlessings);
        LogicCase.run(ctx, "1222-logic-blessings-rows", BlessingsRows1222Cases::run);
        LogicCase.run(ctx, "358-logic-mapcode-floorlayout", DomainCases::mapCodeAndLayout);
        LogicCase.run(ctx, "1224-logic-sim-sealedcut", DomainCases::sealedCuts);
        LogicCase.run(ctx, "359-logic-bazaar-party", DomainCases::bazaarAndParty);
        LogicCase.run(ctx, "2775-logic-bazaarflip", BazaarFlipLogicCases::run);
        LogicCase.run(ctx, "2797-logic-flip-1101", Flip1101LogicCases::run);
        LogicCase.run(ctx, "1210-logic-bzflip-unstackable", Bzflip1210Cases::run);
        LogicCase.run(ctx, "1222-logic-bzscan-most-profit", Bzflip1210Cases::mostProfit);
        LogicCase.run(ctx, "1215-logic-bzflip-orders", BzOrders1215Cases::run);
        LogicCase.run(ctx, "1216-logic-bzflip-order-fallback", BzOrders1215Cases::fallback);
        LogicCase.run(ctx, "1216-logic-bzflip-junk-bids", BzOrders1215Cases::junk);
        LogicCase.run(ctx, "1216-logic-bzflip-below-cost", BelowCost1216Cases::run);
        LogicCase.run(ctx, "1222-logic-bzflip-cooldown-instant", BzOrders1215Cases::cooldownInstant);
        LogicCase.run(ctx, "1223-logic-ahflip-unsold-names", FlipSettings1223Cases::unsoldNames);
        LogicCase.run(ctx, "1223-logic-bzflip-claims-his", FlipSettings1223Cases::claimsHis);
        LogicCase.run(ctx, "1223-logic-bzflip-order-owner", FlipSettings1223Cases::owner);
        LogicCase.run(ctx, "1223-logic-bzflip-unit-price", FlipSettings1223Cases::unitPrice);
        LogicCase.run(ctx, "1223-logic-ahflip-unsold-account", FlipSettings1223Cases::unsoldAccount);
        LogicCase.run(ctx, "1216-logic-audit-parse", AuditParse1216Cases::run);
        LogicCase.run(ctx, "402-logic-autokick-units", AutoKickCases::units);
        LogicCase.run(ctx, "1120-logic-async-save", AsyncSaveCases::run);
        LogicCase.runOffClient(ctx, "1225-logic-profile-goodcopy", ProfileGoodCopy1225Cases::run);
        LogicCase.run(ctx, "1215-logic-freeze-async-save", FreezeAsyncSaveCases::run);
        LogicCase.run(ctx, "1104-logic-scanaudit", ScanAuditCases::scanAudit);
        LogicCase.run(ctx, "1116-logic-bloodrush-table", BloodRushTableCases::table);
        LogicCase.run(ctx, "1223-logic-bloodrush-corners", BloodRushTableCases::corners);
        LogicCase.run(ctx, "1117-logic-onejar", OneJarCases::run);
        LogicCase.run(ctx, "1225-logic-ticks-guarded", TicksGuarded1225Cases::run);
        LogicCase.run(ctx, "1117-logic-rngmeter-superpairs", RngMeterListCases::superpairs);
        LogicCase.run(ctx, "1118-logic-runsecrets", RunSecretsCases::run);
        LogicCase.run(ctx, "1212-logic-sharedsecrets", RunSecretsCases::shared);
        LogicCase.run(ctx, "1120-logic-magicfind-plus", MagicFindCases::plus);
        LogicCase.run(ctx, "1120-logic-maxor-respawn", MagicFindCases::maxorRespawn);
        LogicCase.run(ctx, "1118-logic-patchprep-6172091", PatchPrep6172091Cases::run);
        LogicCase.run(ctx, "1208-logic-patchfix-6179435", PatchFix6179435Cases::run);
        LogicCase.run(ctx, "1223-logic-gamedata-tables", GameData1223Cases::tables);
        LogicCase.run(ctx, "1223-logic-gamedata-names", GameData1223Cases::names);
        LogicCase.run(ctx, "1223-logic-gamedata-pricefeed", GameData1223Cases::priceFeed);
        LogicCase.runOffClient(ctx, "1223-logic-gamedata-parsers", GameData1223Cases::parsers);
        LogicCase.run(ctx, "1222-logic-datafix", DataFix1222Cases::run);
        DeadListenerCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1118-logic-deadlisteners-bar", DeadListenerCases::bar);
        AuditLeak1216Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1216-logic-leak-cfdata", AuditLeak1216Cases::cfdata);
        LogicCase.runOffClient(ctx, "1216-logic-leak-runhistory", AuditLeak1216Cases::runhistory);
        LogicCase.runOffClient(ctx, "1216-logic-leak-lazystores", AuditLeak1216Cases::lazystores);
        LogicCase.run(ctx, "1216-logic-leak-garden", AuditLeak1216Cases::garden);
        LogicCase.run(ctx, "1216-logic-leak-hasadvanced", AuditLeak1216Cases::hasadvanced);
        LogicCase.run(ctx, "1216-logic-leak-fplang", AuditLeak1216Cases::fplang);
        // ---- Auto Report Bans (mod doc-ban-1101) - own block
        LogicCase.run(ctx, "4101-logic-banreport-fake-ban", BanReportCases::fakeBan);
        LogicCase.run(ctx, "4102-logic-banreport-off", BanReportCases::off);
        LogicCase.run(ctx, "4103-logic-banreport-nothing-else", BanReportCases::nothingElse);
        LogicCase.run(ctx, "1202-logic-evlog-ring", EventLog1202Cases::ring);
        LogicCase.run(ctx, "1202-logic-evlog-report", EventLog1202Cases::report);
        LogicCase.run(ctx, "1202-logic-evlog-perf", EventLog1202Cases::perf);
        LogicCase.run(ctx, "1223-logic-import-path", ImportPath1223Cases::importPath);
        LogicCase.run(ctx, "1223-logic-import-names", ImportPath1223Cases::importNames);
        LogicCase.run(ctx, "1225-logic-import-box", Import1225Cases::box);
        LogicCase.run(ctx, "1225-logic-layout-filename", Import1225Cases::layoutFile);
        // ---- end Auto Report Bans
        // ---- Auto Crash Reports (mod crashrep-1104) - own block
        LogicCase.run(ctx, "1104-logic-crashreport-live", CrashReportCases::live);
        LogicCase.run(ctx, "1104-logic-crashreport-boot", CrashReportCases::boot);
        LogicCase.run(ctx, "1104-logic-crashreport-off", CrashReportCases::off);
        LogicCase.run(ctx, "1105-discordlink-payload", CrashReportCases::discordPayload);
        LogicCase.run(ctx, "1110-logic-crashguard-shutdown", CrashReportCases::crashguardShutdown);
        LogicCase.run(ctx, "1210-logic-heapshrink-guard", HeapShrinkCases::guard);
        LogicCase.runBreaking(ctx, "1222-logic-stabboot-parts", StabBoot1222Cases::parts);
        LogicCase.runBreaking(ctx, "1222-logic-stabboot-hud", StabBoot1222Cases::hud);
        LogicCase.runBreaking(ctx, "1222-logic-stabboot-chat", StabBoot1222Cases::chat);
        LogicCase.runBreaking(ctx, "1223-logic-hud-layers", StabBoot1223Cases::hudLayers);
        LogicCase.runOffClient(ctx, SettingsExit1223Cases.NAME, SettingsExit1223Cases::run);
        LogicCase.runOffClient(ctx, SettingsExit1223Cases.PAGE, SettingsExit1223Cases::page);
        LogicCase.runOffClient(ctx, "1225-logic-save-whole", SaveDurable1225Cases::whole);
        LogicCase.runOffClient(ctx, "1225-logic-save-flushed", c -> SaveDurable1225Cases.flushed(ctx, c));
        LogicCase.runOffClient(ctx, "1225-logic-data-badentry", SaveDurable1225Cases::badEntry);
        LogicCase.run(ctx, "1224-logic-logwrite-slowdisk", LogWrite1224Cases::slowDisk);
        LogicCase.run(ctx, "1116-logic-autocorrect-exhaustive", AutoCorrectCases::exhaustive);
        LogicCase.run(ctx, "1121-logic-cmdtypo-short", AutoCorrectCases::shortExtraLetter);
        LogicCase.run(ctx, "1121-logic-warpdest", AutoCorrectCases::warpDestination);
        LogicCase.run(ctx, "1125-logic-cmdtypo-firstletter", AutoCorrectCases::droppedFirstLetter);
        LogicCase.run(ctx, "1230-logic-cmdtypo-floor", FloorFix1230Cases::floors);
        LogicCase.run(ctx, "1122-logic-quizgap-pick", QuizGap1122Cases::pick);
        LogicCase.run(ctx, "1227-logic-quizlast", QuizLast1227Cases::lastQuestion);
        // Discord Link (mod discordlink-1105): off the client thread, the cases wait seconds on the stub relay.
        DiscordLinkCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1105-discordlink-card", DiscordLinkCases::card);
        LogicCase.runOffClient(ctx, "1105-discordlink-offline", DiscordLinkCases::offline);
        // Phone App (mod phone-app-link-1225): off the client thread, a phone talks to the running feature.
        Phone1225Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1225-logic-phonelink-pair", Phone1225Cases::pair);
        LogicCase.runOffClient(ctx, "1225-logic-phonelink-remote", Phone1225Cases::remote);
        LogicCase.runOffClient(ctx, "1225-logic-phonelink-relay", Phone1225Cases::relay);
        Phone1226Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1226-logic-phonelink-pc", Phone1226Cases::pc);
        LogicCase.runOffClient(ctx, "1226-logic-phonelink-app", Phone1226Cases::app);
        PhoneAway1228Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1228-logic-phonelink-away", PhoneAway1228Cases::away);
        LogicCase.runOffClient(ctx, "1223-logic-discordlink-account", DiscordLinkCases::account);
        // Share Extra Data (mod shareextra-mod-1211): off the client thread, against a stub relay and a test key.
        ShareExtra1211Cases.register(ctx);
        ChainSelfCases.register(ctx);
        // Share To Website (mod sharesite-1119): off the client thread, the cases wait on the stub relay.
        ShareSiteCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1119-logic-sharesite-default", ShareSiteCases::defaults);
        LogicCase.runOffClient(ctx, "1119-logic-sharesite-off", ShareSiteCases::off);
        ModBoardsCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1120-logic-modboards", ModBoardsCases::boards);
        LogicCase.runOffClient(ctx, "1123-logic-p3board", ModBoardsCases::p3Board);
        LogicCase.runOffClient(ctx, "1126-logic-share-fields", ModBoardsCases::fields);
        LogicCase.runOffClient(ctx, "1126-logic-share-sim", ModBoardsCases::sim);
        LogicCase.runOffClient(ctx, "1126-logic-p3-resync", ModBoardsCases::p3Resync);
        LogicCase.runOffClient(ctx, "1223-logic-boardtimes-account", ShareAccount1223Cases::boardTimes);
        LogicCase.runOffClient(ctx, "1223-logic-sharesite-account", ShareAccount1223Cases::runs);
        LogicCase.runOffClient(ctx, "1223-logic-sharesite-delete-account", ShareAccount1223Cases::delete);
        // ---- end Auto Crash Reports
        // ---- Auto Update (nt-auto-update, 2026-10-11) - own block
        AutoUpdateCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "776-logic-autoupdate-asset", AutoUpdateCases::asset);
        LogicCase.runOffClient(ctx, "777-logic-autoupdate-channel", AutoUpdateCases::channel);
        LogicCase.runOffClient(ctx, "778-logic-autoupdate-checksum", AutoUpdateCases::checksum);
        LogicCase.runOffClient(ctx, "779-logic-autoupdate-same-hash", AutoUpdateCases::sameHash);
        LogicCase.runOffClient(ctx, "780-logic-autoupdate-staged", AutoUpdateCases::staged);
        LogicCase.runOffClient(ctx, "781-logic-autoupdate-off", AutoUpdateCases::off);
        LogicCase.runOffClient(ctx, "782-logic-autoupdate-gates", AutoUpdateCases::gates);
        LogicCase.runOffClient(ctx, "783-logic-autoupdate-source", AutoUpdateCases::source);
        LogicCase.runOffClient(ctx, "787-logic-autoupdate-signature", AutoUpdateCases::signature);
        LogicCase.runOffClient(ctx, "784-logic-autoupdate-helper", AutoUpdateCases::helper);
        LogicCase.runOffClient(ctx, "785-logic-autoupdate-helper-refuse", AutoUpdateCases::helperRefuse);
        LogicCase.runOffClient(ctx, "786-logic-autoupdate-stall", AutoUpdateCases::stall);
        LogicCase.runOffClient(ctx, "1223-logic-profile-file-checks", FileChecks1223Cases::profiles);
        LogicCase.runOffClient(ctx, "1223-logic-updater-file-checks", FileChecks1223Cases::updater);
        LogicCase.runOffClient(ctx, "1223-logic-picks-file", FileChecks1223Cases::picks);
        LogicCase.runOffClient(ctx, "1223-logic-web-address", FileChecks1223Cases::webAddress);
        LogicCase.runOffClient(ctx, "1223-logic-updater-folder", FileChecks1223Cases::updaterFolder);
        // ---- end Auto Update
        // ---- settings that were not read are not saved over (mod auditdata-1223), client thread
        LogicCase.run(ctx, "1223-logic-config-held", HeldFiles1223Cases::config);
        LogicCase.run(ctx, "1223-logic-posmsg-held", HeldFiles1223Cases::posmsg);
        LogicCase.run(ctx, "1223-logic-melody-standin", HeldFiles1223Cases::melody);
        // ---- /reboot (reboot-cmd, 2026-10-13) - own block
        LogicCase.runOffClient(ctx, "991-logic-reboot-detect", RebootCases::detect);
        LogicCase.runOffClient(ctx, "992-logic-reboot-helper", RebootCases::helper);
        LogicCase.runOffClient(ctx, "993-logic-reboot-helper-timeout", RebootCases::timeout);
        // ---- end /reboot
        // ---- mana hold reset on world change (mod sweep-fix-1021) - opens and closes its own world, TEST thread
        LogicCase.runOffClient(ctx, "1119-logic-hidden-process", HiddenProcessCases::headless);
        // ---- precomputed trips refused from a spot they failed from (mod acwaits3-1122), client thread
        LogicCase.run(ctx, "1122-logic-tripcache-refused", TripRefuseCases::refused);
        // ---- a warp that never landed is never a fresh plan's first hop from that spot (mod acwaits4-1122)
        LogicCase.run(ctx, "1122-logic-refused-hop", RefusedHopCases::refused);
        // ---- Auto Clear audit-ac3 fixes (mod ac3fix-1216), client thread
        LogicCase.run(ctx, "1216-logic-ac3fix", Ac3Fix1216Cases::ac3fix);
        LogicCase.run(ctx, "1216-logic-autopilot-cryptcap", CryptCap1216Cases::cryptcap);
        LogicCase.run(ctx, "1226-logic-autocrypt-notomb", CryptNoTomb1226Cases::noTomb);
        LogicCase.run(ctx, "1230-logic-ap-cryptprice", CryptPrice1230Cases::cryptprice);
        // ---- a trip search queued behind the floor graph warm-up starts within one slice (mod acwaits5-1122), TEST thread
        LogicCase.runOffClient(ctx, "1122-logic-warm-yield", WarmYieldCases::yieldToTrip);
        // ---- the aim's block test and a block reader make no garbage to speak of (mod etheralloc-1229), TEST thread
        EtherAlloc1229Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1229-logic-ether-alloc", EtherAlloc1229Cases::alloc);
        EtherStale1231Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1231-logic-ether-stale", EtherStale1231Cases::stale);
        // ---- his 11-22 live clears (mod acrev-clear-1122), client thread
        LogicCase.run(ctx, "1122-logic-acrev-lastdeath", AcRevClearCases::lastDeath);
        LogicCase.run(ctx, "1122-logic-acrev-refused-direct", AcRevClearCases::refusedDirect);
        LogicCase.run(ctx, "1122-logic-acrev-offreason", AcRevClearCases::offReason);
        LogicCase.run(ctx, "1223-logic-rush-order", AcRush1223Cases::order);
        LogicCase.run(ctx, "1223-logic-rush-first", AcRush1223Cases::first);
        LogicCase.run(ctx, "1225-logic-quizkey-room", AcQuizKey1225Cases::room);
        // ---- his 11-26 clears (mod autopilot-clears-1126), client thread
        LogicCase.run(ctx, "1126-logic-acclears-doorgap", AcClears1126Cases::doorGap);
        LogicCase.run(ctx, "1126-logic-acclears-castteleport", AcClears1126Cases::castTeleport);
        LogicCase.run(ctx, "1205-logic-achopcorrection", AcClears1126Cases::refusedHop);
        LogicCase.run(ctx, "1210-logic-actripreset", Audit1210Cases::tripReset);
        LogicCase.run(ctx, "1210-logic-apgiveup", Audit1210Cases::giveUp);
        LogicCase.run(ctx, "1216-logic-relay-ping", RelayPing1216Cases::ping);
        LogicCase.runOffClient(ctx, "1223-logic-net-limits", NetLimits1223Cases::limits);
        LogicCase.run(ctx, "1223-logic-lyrics-https", NetLimits1223Cases::lyrics);
        // ---- long-trip pathfinding (mod pathfind-bench-1126): exact-aim shortcut, exact Fairy Soul route order
        LogicCase.run(ctx, "1126-logic-pathfind-shortcut", PathfindBenchCases::shortcut);
        LogicCase.run(ctx, "1225-logic-pathfind-prefer", PathfindBenchCases::prefer);
        LogicCase.run(ctx, "1229-logic-trip-same-plan", TripSamePlan1229Cases::samePlan);
        LogicCase.run(ctx, "1230-logic-boomplan", BoomPlan1230Cases::run);
        LogicCase.run(ctx, "1229-logic-packed-classes", PackedClasses1229Cases::run);
        LogicCase.run(ctx, "1229-logic-needs-acted", NeedsActed1229Cases::run);
        LogicCase.run(ctx, "1229-logic-needs-before", NeedsBefore1229Cases::run);
        LogicCase.run(ctx, "1126-logic-pathfind-tour", PathfindBenchCases::tour);
        LogicCase.run(ctx, "1223-logic-walkplan-far-goal", WalkPlan1223Cases::farGoal); // mod automation-start-hitches-1223
        LogicCase.run(ctx, "1223-logic-pv-numbers", PvNumbers1223Cases::numbers);
        Denick1213Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1213-logic-denick-everyone", Denick1213Cases::everyone);
        LogicCase.runOffClient(ctx, "1213-logic-denick-backoff", Denick1213Cases::backoff);
        LogicCase.runOffClient(ctx, "1214-logic-denick-v1", Denick1213Cases::v1);
        LogicCase.runOffClient(ctx, "1214-logic-denick-ownskin", Denick1213Cases::ownSkin);
        LogicCase.runOffClient(ctx, "1230-logic-path-defer", PathDefer1230Cases::run);
        LogicCase.runOffClient(ctx, "1224-logic-ac-tripfirst", TripFirst1224Cases::tripFirst);
        LogicCase.runOffClient(ctx, "1228-logic-ac-quickwait", TripFirst1224Cases::quickWait);
        LogicCase.runOffClient(ctx, "1225-logic-ac-cachewait", TripFirst1224Cases::cacheWait);
        TripFirst1224Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1224-logic-ac-tripqueue", TripFirst1224Cases::tripQueue);
        LogicCase.runOffClient(ctx, "1227-logic-ac-tileahead", TripFirst1224Cases::tileAhead);
        LogicCase.runOffClient(ctx, "1223-logic-denick-self", Denick1213Cases::self);
        ManaResetCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "2776-logic-mana-world-reset", ManaResetCases::worldReset);
        LogicCase.runOffClient(ctx, "1202-logic-mana-lore-cost", ManaResetCases::loreCost);
        LogicCase.runOffClient(ctx, "1223-logic-mana-count", ManaResetCases::count);
        PlannerHelpers1225Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1225-logic-planner-helpers", PlannerHelpers1225Cases::priorities);
        IdleSpeed1223Cases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1223-logic-idle-speed", IdleSpeed1223Cases::shortCase);
        // Thirteen minutes of waiting: only when its own name is asked for.
        if (System.getProperty("testkit.scenario", "").contains("1223-idle-tenminutes")) {
            LogicCase.runOffClient(ctx, "1223-idle-tenminutes", IdleSpeed1223Cases::tenMinutes);
        }
        // ---- static scan fixes (mod scanbugs-1104): \s escapes, Revert Master Stars null name
        ScanBugsCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1104-logic-scanbugs", ScanBugsCases::scan);
        LogicCase.runOffClient(ctx, "1214-logic-box-style-check", BoxStyleCheckCases::check); // mod outline-sweep-1214
        LogicCase.runOffClient(ctx, "1223-logic-speech-model", SizeChecks1223Cases::speechModel); // mod modsec3-1223
        LogicCase.runOffClient(ctx, "1223-logic-gif-size", SizeChecks1223Cases::gifSize);
        // ---- theme assets on demand (mod themedl-1104): a local release, TEST thread
        ThemeAssetsCases.ctx = ctx;
        LogicCase.runOffClient(ctx, "1104-logic-themedl-offline", ThemeAssetsCases::offline);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-download", ThemeAssetsCases::download);
        LogicCase.runOffClient(ctx, "1110-logic-boss-bundled", ThemeAssetsCases::arenaBundled);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-badsha", ThemeAssetsCases::badSha);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-switch", ThemeAssetsCases::themeSwitch);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-oldconfig", ThemeAssetsCases::oldConfig);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-notheme", ThemeAssetsCases::noTheme);
        LogicCase.runOffClient(ctx, "1104-logic-themedl-delete", ThemeAssetsCases::delete);
        // ---- aim bank player (mod aimbank-player-1127): Java player vs the Python reference, and the no-download fallback
        LogicCase.run(ctx, "1127-logic-aimbank-ref", AimBankCases::ref);
        LogicCase.runOffClient(ctx, "1127-logic-aimbank-fallback", AimBankCases::fallback);
        LogicCase.runOffClient(ctx, "1231-logic-aimbank-download", AimBankDownload1231Cases::download);
        LogicCase.runOffClient(ctx, "1119-logic-translit", TranslitCases::translit);
        LogicCase.runOffClient(ctx, "1121-apmenu-logic-migrate", ApMenu1121Cases::migrate);
        LogicCase.runOffClient(ctx, "1126-logic-autopilot-instaclear", Autopilot1126Cases::instaClear);
        LogicCase.runOffClient(ctx, "1126-logic-autopilot-skipplan", Autopilot1126Cases::skipPlan);
        LogicCase.runOffClient(ctx, "1203-logic-acplan-cover", Acplan1203Cases::cover);
        LogicCase.runOffClient(ctx, "1203-logic-acplan-warppace", Acplan1203Cases::warpPace);
        LogicCase.runOffClient(ctx, "1227-logic-ap-tripprice", Acplan1203Cases::restingCharge);
        LogicCase.runOffClient(ctx, "1203-logic-ap-bloodway", Acplan1203Cases::bloodWay);
        LogicCase.runOffClient(ctx, "1203-logic-ap-icefill-after", Acplan1203Cases::iceFillAfter);
        LogicCase.runOffClient(ctx, "1126-logic-roomcost", InstaCost1126Cases::roomCost);
        LogicCase.runOffClient(ctx, "1127-logic-instapick", InstaCost1126Cases::instaPick);
        LogicCase.runOffClient(ctx, "1202-logic-badrooms", BadRooms1202Cases::badRooms);
        LogicCase.run(ctx, "1203-logic-ap3-crouch-servertick", Ap3Crouch1203Cases::crouchServerTick);
        LogicCase.run(ctx, "1210-logic-ap3-leap-quiet", Ap3LeapQuiet1210Cases::leapQuiet);
        LogicCase.runOffClient(ctx, "1216-logic-ap3-faster-plan", Ap3FasterPlan1216Cases::fasterPlan);
        LogicCase.runOffClient(ctx, "1216-logic-ar-breaker-runorder", ArBreakerOrder1216Cases::runOrder);
        LogicCase.runOffClient(ctx, "1127-logic-goback-expensive", GoBackWeigh1127Cases::expensive);
        LogicCase.runOffClient(ctx, "1127-logic-goback-cheap", GoBackWeigh1127Cases::cheap);
        LogicCase.runOffClient(ctx, "1127-logic-goback-enough", GoBackWeigh1127Cases::enough);
        LogicCase.runOffClient(ctx, "1129-logic-apestimate-routeedit", AdaptiveEst1129Cases::routeEdit);
        LogicCase.runOffClient(ctx, "1129-logic-apestimate-untimed", AdaptiveEst1129Cases::untimed);
        LogicCase.runOffClient(ctx, "1223-logic-ap-roomtimes", AdaptiveEst1129Cases::roomTimes);
        LogicCase.runOffClient(ctx, "1224-logic-ap-userstop", ApUserStop1224Cases::userStop);
        LogicCase.run(ctx, "1225-logic-ap-paused-mark", ApPaused1225Cases::dropped);
        LogicCase.run(ctx, "1230-logic-ap-laststep", ApPaused1225Cases::lastStep);
        LogicCase.run(ctx, "1231-logic-ac-quizstart", QuizStart1231Cases::failedTrips);
        LogicCase.runOffClient(ctx, "1216-logic-costsamples-coalesce", CostSamplesCoalesce1216Cases::coalesce);
        LogicCase.runOffClient(ctx, "1222-logic-costsamples-early", SharedLoss1222Cases::costSamplesEarly);
        LogicCase.runOffClient(ctx, "1222-logic-practice-early", SharedLoss1222Cases::practiceEarly);
        LogicCase.runOffClient(ctx, "1222-logic-sharedfile-holes", SharedLoss1222Cases::sharedFileHoles);
        LogicCase.run(ctx, "1222-logic-chocolate-exit", SharedLoss1222Cases::chocolateExit);
        LogicCase.run(ctx, "1225-logic-pet-star", PetStar1225Cases::star);
        LogicCase.run(ctx, "1222-logic-secret-coverage-learn", SecretCoverageLearn1222Cases::learn);
        LogicCase.runOffClient(ctx, "1216-logic-kpdecimal", CostSamplesCoalesce1216Cases::kpDecimal);
        LogicCase.runOffClient(ctx, "1211-logic-mw-backoff", MwBackoff1211Cases::backoff);
        LogicCase.runOffClient(ctx, "1129-logic-trap-room-needed", TrapRoom1129Cases::needed);
        LogicCase.runOffClient(ctx, "1130-logic-ap-frontier", RoomPick1130Cases::frontier);
        LogicCase.runOffClient(ctx, "1130-logic-ap-puzzle-factor", RoomPick1130Cases::puzzleFactor);
        LogicCase.run(ctx, "1223-logic-carry-account", RecordAccount1223Cases::carry);
        LogicCase.run(ctx, "1223-logic-tradelog-account", RecordAccount1223Cases::tradeLog);
        LogicCase.run(ctx, "1223-logic-npcsold-account", RecordAccount1223Cases::npcSold);
        LogicCase.run(ctx, "1223-logic-chocolate-account", RecordAccount1223Cases::chocolate);
        LogicCase.run(ctx, "1223-logic-guildlist-account", RecordAccount1223Cases::guildList);
        LogicCase.runOffClient(ctx, "1223-logic-ap-museum", ApOrder1223Cases::museum);
        LogicCase.runOffClient(ctx, "1223-logic-ap-trap", ApOrder1223Cases::trap);
        LogicCase.runOffClient(ctx, "1223-logic-ap-waterorder", ApOrder1223Cases::water);
        LogicCase.runOffClient(ctx, "1223-logic-ap-here", ApOrder1223Cases::here);
        LogicCase.runOffClient(ctx, "1223-logic-ap-oneoff", ApOrder1223Cases::oneOff);
        LogicCase.runOffClient(ctx, "1225-logic-ttt-leg", RoomOrder1225Cases::tttLeg);
        LogicCase.runOffClient(ctx, "1225-logic-ap-surepoints", RoomOrder1225Cases::surePoints);
        LogicCase.runOffClient(ctx, "1225-logic-ap-lowmana", RoomOrder1225Cases::lowMana);
        LogicCase.runOffClient(ctx, "1225-logic-ap-trapmana", RoomOrder1225Cases::trapMana);
        LogicCase.runOffClient(ctx, "1225-logic-ap-stay", RoomOrder1225Cases::stay);
        LogicCase.runOffClient(ctx, "1225-logic-quizgap-plan", RoomOrder1225Cases::quizGap);
        LogicCase.runOffClient(ctx, "1227-logic-ap-shortplan", RoomOrder1225Cases::shortPlan);
        LogicCase.runOffClient(ctx, "1226-logic-ap-charges", ChargeOrder1226Cases::charges);
        LogicCase.runOffClient(ctx, "1227-logic-ap-keyroom", RoomOrder1227Cases::keyRoom);
        LogicCase.runOffClient(ctx, "1227-logic-ap-keporder", RoomOrder1227Cases::kept);
        LogicCase.runOffClient(ctx, "1227-logic-ap-ordersearch", RoomOrder1227Cases::search);
        LogicCase.runOffClient(ctx, "1227-logic-ap-quizwaits", RoomOrder1227Cases::quizWaits);
        LogicCase.runOffClient(ctx, "1227-logic-ap-quizfill", RoomOrder1227Cases::quizFill);
        LogicCase.runOffClient(ctx, "1228-logic-ap-ttttail", RoomOrder1227Cases::tttTail);
        LogicCase.runOffClient(ctx, QuizWait1230Cases.NAME, QuizWait1230Cases::run);
        LogicCase.runOffClient(ctx, "1230-logic-everymap-wait", EveryMap1230Cases::inWait);
        LogicCase.runOffClient(ctx, "1230-logic-everymap-ways", EveryMap1230Cases::ways);
        LogicCase.runOffClient(ctx, Playout1230Cases.NAME, Playout1230Cases::run);
        LogicCase.runOffClient(ctx, "1230-logic-ap-instaorder", EveryMapB1230Cases::instaOrder);
        LogicCase.runOffClient(ctx, "1230-logic-ap-herecharges", EveryMapB1230Cases::hereCharges);
        LogicCase.run(ctx, "1227-logic-ap-doorprice", RoomOrder1227Cases::doorPrice);
        LogicCase.run(ctx, "1227-logic-ap-missedorder", RoomOrder1227Cases::missedOrder);
        LogicCase.runOffClient(ctx, "1208-logic-icepath-hitbox-config", IcePathHitbox1208Cases::config);
        LogicCase.runOffClient(ctx, "1209-logic-icepath-hitbox-style", IcePathHitbox1208Cases::style);
        LogicCase.runOffClient(ctx, "1208-logic-icepath-clip", IcePathClip1208Cases::clip);
        LogicCase.run(ctx, "0101-logic-icepath-order", IcePathOrder0101Cases::order);
        LogicCase.runOffClient(ctx, "1129-logic-autopilot-score-overshoot", ScoreOvershoot1129Cases::overshoot);
        LogicCase.run(ctx, "0101-logic-ap-needmet", NeedMet0101Cases::needMet);
        LogicCase.run(ctx, "0101-logic-ap-gappuzzle", GapPuzzle0101Cases::gapPuzzle);
        LogicCase.runOffClient(ctx, "1130-logic-ap-bloodany", BloodAny1130Cases::bloodAny);
        LogicCase.runOffClient(ctx, "1201-logic-acplay-insta", AcPlay1201Cases::insta);
        LogicCase.run(ctx, "1204-logic-key-chat-rank", KeyChat1204Cases::rank);
        LogicCase.run(ctx, "1209-logic-milestone-read", Milestone1209Cases::read);
        LogicCase.runOffClient(ctx, "1223-logic-itemlist-oldcache", ItemListCache1223Cases::oldCache);
        LogicCase.runOffClient(ctx, "1204-logic-acsecrets-landing", AcRunSecrets1204Cases::landing);
        LogicCase.runOffClient(ctx, "1204-logic-acsecrets-rotation", AcRunSecrets1204Cases::rotation);
        LogicCase.runOffClient(ctx, "1204-logic-acsecrets-trap", AcRunSecrets1204Cases::trap);
        LogicCase.runOffClient(ctx, "1204-logic-acsecrets-gone-item", AcRunSecrets1204Cases::goneItem);
        LogicCase.runOffClient(ctx, "1204-logic-acsecrets-letgo", AcRunSecrets1204Cases::letGo);
        LogicCase.run(ctx, "1203-logic-afterblood-allmet", AfterBlood1203Cases::allMet);
        LogicCase.run(ctx, "1203-logic-afterblood-revisited", AfterBlood1203Cases::revisited);
        LogicCase.run(ctx, "1203-logic-afterblood-puzzle", AfterBlood1203Cases::puzzle);
        LogicCase.run(ctx, "1203-logic-afterblood-trap", AfterBlood1203Cases::trap);
        LogicCase.run(ctx, "1223-logic-goback-countcoming", AfterBlood1203Cases::countComing);
        LogicCase.runOffClient(ctx, "1201-logic-acplay-bloodkey", AcPlay1201Cases::bloodKey);
        LogicCase.runOffClient(ctx, "1201-logic-acplay-keyhold", AcPlay1201Cases::keyHold);
        LogicCase.runOffClient(ctx, "1201-logic-acplay-quiz", AcPlay1201Cases::quiz);
        LogicCase.runOffClient(ctx, "1203-logic-quizserver", QuizServer1203Cases::quizServer);
        LogicCase.run(ctx, "1203-logic-quizlearn", QuizServer1203Cases::learnFlow);
        LogicCase.run(ctx, "1227-logic-quiz-likely-leave", QuizServer1203Cases::likelyLeave);
        LogicCase.run(ctx, "1214-logic-quizremote", QuizServer1203Cases::remote);
        LogicCase.runOffClient(ctx, "1216-logic-quiz-learned-boot", QuizServer1203Cases::learnedBoot);
        LogicCase.run(ctx, "1223-logic-quiz-nomatch", QuizLearn1223Cases::noMatch);
        LogicCase.run(ctx, "1223-logic-quiz-wrong", QuizLearn1223Cases::wrong);
        LogicCase.run(ctx, "1223-logic-quiz-servers", QuizLearn1223Cases::servers);
        LogicCase.run(ctx, "1223-logic-quiz-update", QuizLearn1223Cases::update);
        LogicCase.run(ctx, "1223-logic-quiz-minions", QuizLearn1223Cases::minions);
        LogicCase.run(ctx, "1231-logic-quiz-minions69", QuizMinions1231Cases::alphaTable);
        LogicCase.run(ctx, "1223-logic-quiz-file", QuizLearn1223Cases::file);
        LogicCase.run(ctx, "1223-logic-quiz-clock", QuizLearn1223Cases::clock);
        LogicCase.run(ctx, "1225-logic-golemforge", Golemforge1225Cases::golemforge);
        LogicCase.run(ctx, "1224-logic-quiz-guess-press", QuizGuess1224Cases::press);
        LogicCase.run(ctx, "1224-logic-quiz-guess-wrong", QuizGuess1224Cases::wrong);
        LogicCase.run(ctx, "1224-logic-quiz-guess-right", QuizGuess1224Cases::right);
        LogicCase.run(ctx, "1224-logic-quiz-guess-last", QuizGuess1224Cases::last);
        LogicCase.run(ctx, "1224-logic-quiz-guess-servers", QuizGuess1224Cases::servers);
        LogicCase.run(ctx, "1225-logic-quiz-guess-late", QuizGuess1224Cases::late);
        LogicCase.runOffClient(ctx, "1201-logic-acplay2-samevisit", AcPlay1201Part2Cases::sameVisit);
        LogicCase.runOffClient(ctx, "1201-logic-acplay2-instatrip", AcPlay1201Part2Cases::instaTrip);
        LogicCase.runOffClient(ctx, "1201-logic-acplay2-gatebudget", AcPlay1201Part2Cases::gateBudget);
        LogicCase.runOffClient(ctx, "1205-logic-keyroom-leave", KeyRoomLeave1205Cases::leave);
        LogicCase.runOffClient(ctx, "1201-logic-acstall-noland", AcStall1201nCases::noLandRegion);
        LogicCase.runOffClient(ctx, "1201-logic-acstall-missrepeat", AcStall1201nCases::missRepeatSpot);
        LogicCase.run(ctx, "1228-logic-ac-keyretry", AcKeyRetry1228Cases::pace);
        LogicCase.run(ctx, "1228-logic-ac-coldskip", AcColdSkip1228Cases::coldTrip);
        LogicCase.run(ctx, "1202-logic-ap-doorpath", LastRoom1202Cases::doorPath);
        LogicCase.runOffClient(ctx, "1202-logic-ap-instapick", LastRoom1202Cases::instaPick);
        LogicCase.runOffClient(ctx, "1202-logic-ap-instaroute", LastRoom1202Cases::instaRoute);
        LogicCase.runOffClient(ctx, "1202-logic-ap-bloodkey", LastRoom1202Cases::bloodKeyHeld);
        LogicCase.runOffClient(ctx, "1202-logic-ap-tttpuzzle", LastRoom1202Cases::tttPuzzle);
        LogicCase.runOffClient(ctx, "1202-logic-acmodes-blood", AcModes1202Cases::blood);
        LogicCase.runOffClient(ctx, "1202-logic-acmodes-trap", AcModes1202Cases::trap);
        LogicCase.run(ctx, "1202-logic-acmodes-saveforlast", AcModes1202Cases::saveForLast);
        LogicCase.run(ctx, "1225-logic-saveroom-hold", AcModes1202Cases::saveRoom);
        LogicCase.runOffClient(ctx, "1202-logic-acmodes-ttt", AcModes1202Cases::ttt);
        LogicCase.runOffClient(ctx, "1202-logic-stcback-needed", AcModes1202Cases::stcNeeded);
        LogicCase.runOffClient(ctx, "1202-logic-stcback-missedinsta", AcModes1202Cases::stcMissedInsta);
        LogicCase.runOffClient(ctx, "1202-logic-stcback-comeback", AcModes1202Cases::stcComeBack);
        LogicCase.runOffClient(ctx, "1223-logic-luck-kill-saves", LuckSaves1223Cases::saves); // mod luck-kill-saves-1223
        LogicCase.runOffClient(ctx, "1228-logic-stcpuzzles-order", StcPuzzles1228Cases::order);
        LogicCase.run(ctx, "1228-logic-stcpuzzles-config", StcPuzzles1228Cases::config);
        LogicCase.runOffClient(ctx, "1202-logic-ap-tourtie", c -> TourTie1202Cases.sameOrder(c, ctx));
        LogicCase.runOffClient(ctx, "1223-logic-ap-order-cost", OrderCost1223Cases::cost); // mod ap-decide-hitch-1223
        LogicCase.runOffClient(ctx, "1129-logic-partyloop-plan", PartyLoop1129Cases::plan);
        LogicCase.runOffClient(ctx, "1129-logic-partyloop-wire", PartyLoop1129Cases::wire);
        LogicCase.runOffClient(ctx, "1129-logic-partyloop-smallroom", PartyLoop1129Cases::smallRoom);
        LogicCase.runOffClient(ctx, "1129-logic-puzzle-occupied", PartyLoop1129Cases::puzzleOccupied);
        if (dev.testkit.gametest.mod.Mod.isCheat()) {
            LogicCase.run(ctx, "1129-logic-partyloop-switch", PartyLoop1129Cases::sw);
            LogicCase.run(ctx, "1202-logic-twoautos-queue", TwoAutos1202Cases::queue);
            LogicCase.run(ctx, "1202-logic-twoautos-quizgap", TwoAutos1202Cases::quizGap);
        }
        LogicCase.runOffClient(ctx, "1202-logic-twoautos-counts", TwoAutos1202Cases::counts);
        LogicCase.run(ctx, "1104-logic-leapcore", LeapCore1104Cases::leapCore);
        LogicCase.run(ctx, "1225-logic-ss-eta", SsEta1225Cases::eta);
        LogicCase.run(ctx, "1104-logic-leapcore-suppress", LeapCore1104Cases::suppress);
        LogicCase.run(ctx, "1125-logic-leapclassmode", LeapClassMode1125Cases::classMode);
        LogicCase.run(ctx, "1105-logic-mapinfer-pit", MapInfer1105Cases::pit);
        LogicCase.run(ctx, "1105-logic-mapinfer-ambiguous", MapInfer1105Cases::ambiguous);
        LogicCase.run(ctx, "1105-logic-mapinfer-override", MapInfer1105Cases::override);
        LogicCase.run(ctx, "1105-logic-mapinfer-draw", MapInfer1105Cases::draw);
        LogicCase.run(ctx, "1105-logic-mapinfer-live", MapInfer1105Cases::live);
        LogicCase.run(ctx, "1228-logic-map-shape-turns", MapShape1228Cases::turns);
        LogicCase.run(ctx, "1228-logic-map-shape-market", MapShape1228Cases::market);
        LogicCase.run(ctx, "1228-logic-map-shape-undecided", MapShape1228Cases::undecided);
        LogicCase.run(ctx, "1228-logic-map-shape-against", MapShape1228Cases::against);
        LogicCase.run(ctx, "1225-logic-bloodroom-drawn", BloodRoom1225Cases::drawn);
        LogicCase.run(ctx, "1225-logic-bloodroom-unproven", BloodRoom1225Cases::unproven);
        LogicCase.run(ctx, "1225-logic-bloodroom-preblood", BloodRoom1225Cases::preBloodRoom);
        LogicCase.run(ctx, "1225-logic-bloodroom-rushpath", BloodRoom1225Cases::rushPath);
        LogicCase.run(ctx, "1225-logic-bloodroom-longroom", BloodRoom1225Cases::longRoom);
        LogicCase.run(ctx, "1105-logic-mapq-infer-noquestion", MapInfer1105Cases::noQuestion);
        LogicCase.run(ctx, "1105-logic-mapq-predict-unsure", MapInfer1105Cases::predictUnsure);
        LogicCase.run(ctx, "1222-logic-layout-guess-shot", LayoutGuess1222Cases::shot);
        LogicCase.run(ctx, "1222-logic-layout-guess-live", LayoutGuess1222Cases::live);
        LogicCase.run(ctx, "1222-logic-layout-guess-idle", LayoutGuess1222Cases::idle);
        LogicCase.run(ctx, "1222-logic-layout-guess-draw", LayoutGuess1222Cases::draw);
        LogicCase.run(ctx, "1230-logic-predict-deadend-sweep", PredictDeadEnd1230Cases::sweep);
        LogicCase.run(ctx, "1226-logic-layout-rules", LayoutLearn1226Cases::rules);
        LogicCase.runOffClient(ctx, "1226-logic-layout-learn", c -> LayoutLearn1226Cases.learn(ctx, c));
        if (dev.testkit.gametest.mod.Mod.isCheat()) {
            LogicCase.run(ctx, "1222-logic-layout-guess-scan", LayoutGuess1222Cases::scan);
            LogicCase.run(ctx, "1222-logic-layout-guess-plan", LayoutGuess1222Cases::plan);
        }
        LogicCase.run(ctx, "1118-logic-mapclick-predicted", MapClick1118Cases::predicted);
        LogicCase.run(ctx, "1208-logic-map-self-yaw", MapSpin1208Cases::selfYaw);
        LogicCase.run(ctx, "1106-maplabel-recenter", MapLabel1106Cases::recenter);
        LogicCase.run(ctx, "1122-logic-bloodrush-minirot", BloodRushMiniRot1122Cases::noRotation);
        LogicCase.run(ctx, "1202-logic-br-minimap-draw", BrMiniMap1202Cases::draw);
        LogicCase.run(ctx, "1202-logic-br-minimap-clear", BrMiniMap1202Cases::cleared);
        LogicCase.run(ctx, "1202-logic-br-minimap-off", BrMiniMap1202Cases::off);
        LogicCase.run(ctx, "1214-logic-br-minimap-tab", BrMiniMap1202Cases::tab);
        LogicCase.run(ctx, "1213-logic-br-minimap-stairs", BrMiniMap1202Cases::stairs);
        LogicCase.run(ctx, "1117-logic-maplabel-shape", MapLabel1117Cases::shape);
        LogicCase.run(ctx, "1117-logic-maplabel-museum", MapLabel1117Cases::museum);
        LogicCase.run(ctx, "1128-logic-map-names-inferred", MapLabel1128Cases::inferred);
        LogicCase.run(ctx, "1129-logic-map-names-onename", MapLabel1129Cases::oneName);
        LogicCase.run(ctx, "1118-logic-mapcycler-bounds", MapCycler1118Cases::bounds);
        LogicCase.run(ctx, "1121-logic-mapcycler-proof", MapCycler1118Cases::proof);
        LogicCase.run(ctx, "1121-logic-mapcycler-unproven", MapCycler1118Cases::unproven);
        LogicCase.runOffClient(ctx, "1121-logic-mapcycler-history", c -> MapCyclerHistoryCases.history(ctx, c));
        LogicCase.run(ctx, "1121-logic-map-atlas-split", MapAtlasSplit1121Cases::atlasSplit);
        LogicCase.run(ctx, "1204-logic-map-corner", MapCorner1204Cases::corner);
        LogicCase.run(ctx, "1216-logic-map-log-dedupe", MapLogDedupe1216Cases::dedupe); // mod bughunt-ps-1216
        // ItemStacks need item components, which are bound only once a world's registries load ("Components not
        // bound yet" at the title screen), so these cases share a throwaway singleplayer world.
        inWorld(ctx,
            () -> {
                LogicCase.run(ctx, "354-logic-terminals", SolverCases::terminals);
                LogicCase.run(ctx, "357-logic-items-ap3-routes", DomainCases::itemsAp3Routes);
                LogicCase.run(ctx, "1225-logic-fragged-items", FraggedItems1225Cases::fragged);
                LogicCase.run(ctx, "1129-logic-trap-missing-item", TrapItem1129Cases::missingItem);
                LogicCase.run(ctx, "1216-logic-glow-order", GlowOrder1216Cases::run);
                LogicCase.run(ctx, "1229-logic-glow-handlers", GlowHandlers1229Cases::run);
                if (dev.testkit.gametest.mod.Mod.isCheat()) {
                    LogicCase.run(ctx, "1231-logic-sim-forget", SimForget1231Cases::forget);
                }
                LogicCase.run(ctx, "362-logic-boss-timers", BossTimerCases::bossTimers);
                LogicCase.run(ctx, "1201-logic-i4-solver", I4Solver1201Cases::solver);
                LogicCase.run(ctx, "1205-logic-i4-popup", I4Popup1205Cases::popup);
                LogicCase.run(ctx, "1206-logic-i4-popup-chat", I4Popup1205Cases::popupChat);
                LogicCase.run(ctx, "1215-logic-i4-popup-title", I4Popup1205Cases::popupTitle);
                LogicCase.run(ctx, "1206-logic-safefix", SafeFix1206Cases::safefix);
                LogicCase.run(ctx, "1101-logic-bloodcamp-clock", BossTimerCases::bloodCampClock);
                LogicCase.run(ctx, "1121-logic-stall-keeps-trust", BossTimerCases::stallKeepsTrust);
                LogicCase.run(ctx, "1102-logic-goldor-tick", BossTimerCases::goldorTick);
                LogicCase.run(ctx, "1102-logic-storm-line", BossTimerCases::stormLineCase);
                LogicCase.run(ctx, "1102-logic-f7hud-config", BossTimerCases::oldConfigs);
                LogicCase.run(ctx, "1102-logic-f7hud-slots", BossTimerCases::f7Slots);
                LogicCase.run(ctx, "1111-logic-term-rate", TermSpeedCases::termRate);
                LogicCase.run(ctx, "1103-logic-timer-lag", TimerLagCases::timerLag);
                LogicCase.run(ctx, "1103-logic-timer-monotonic", TimerLagCases::timerMonotonic);
                LogicCase.run(ctx, "1104-logic-goldor-trusted", TickFixCases::goldorTrusted);
                LogicCase.run(ctx, "1104-logic-hypixel-pings", TickFix3Cases::hypixelPings);
                LogicCase.run(ctx, "1104-logic-hypixel-goldor-drift", TickFix3Cases::hypixelGoldorDrift);
                LogicCase.run(ctx, "1105-logic-hypixel-servertime", MaskTimer1105Cases::hypixelServerTime);
                LogicCase.run(ctx, "1105-logic-ticklog", TickLogCases::ticklog);
                LogicCase.run(ctx, "1105-logic-ticklog-off", TickLogCases::ticklogOff);
                LogicCase.run(ctx, "1104-logic-split-lag", TickFixCases::splitLag);
                LogicCase.run(ctx, "1104-logic-stall-burst", TickFix2Cases::stallBurst);
                LogicCase.run(ctx, "1105-logic-split-jitter", LagLag1105Cases::jitter);
                LogicCase.run(ctx, "1105-logic-split-slow", LagLag1105Cases::slow);
                LogicCase.run(ctx, "1225-logic-lag-held", LagLag1105Cases::heldAnswers);
                LogicCase.run(ctx, "1105-logic-bcstall-jitter", LagLag1105Cases::bcJitter);
                LogicCase.run(ctx, "1105-logic-bcstall-stall", LagLag1105Cases::bcStall);
                LogicCase.run(ctx, "1116-logic-splitlag-server-stall", LagLag1105Cases::splitServerStall);
                LogicCase.run(ctx, "1116-logic-splitlag-client-freeze", LagLag1105Cases::splitClientFreeze);
                LogicCase.run(ctx, "1116-logic-splitlag-conn-stall", LagLag1105Cases::splitConnStall);
                LogicCase.run(ctx, "1116-logic-splitlag-freeze-in-stall", LagLag1105Cases::splitFreezeInStall);
                LogicCase.run(ctx, "1104-logic-serverlag-grim", TickFix2Cases::serverLagGrim);
                LogicCase.run(ctx, "363-logic-roof-cover", RoofCoverCases::roofCover);
                LogicCase.run(ctx, "1231-logic-screenshot-mac-command", MacShot1231Cases::command);
                LogicCase.run(ctx, "1209-logic-p4platform-per-block", P4BlockCases::perBlock);
                LogicCase.run(ctx, "1130-logic-shotcd-auto", ShotCd1130Cases::shotCd);
                LogicCase.run(ctx, "1130-logic-shotcd-latency", ShotCd1130Cases::latency);
                LogicCase.run(ctx, "1204-logic-shotcd-alternate", ShotCd1130Cases::alternate);
                LogicCase.run(ctx, "1206-logic-realtime-clock", HudGaps1206Cases::realTime);
                LogicCase.run(ctx, "1206-logic-p5-splits", HudGaps1206Cases::p5Splits);
                LogicCase.run(ctx, "1206-logic-leaphud-zero", HudGaps1206Cases::leapHudZero);
                LogicCase.run(ctx, "1206-logic-blessings-roman", HudGaps1206Cases::blessingsRoman);
                LogicCase.run(ctx, "1206-logic-mask-rows", HudGaps1206Cases::maskRows);
                LogicCase.run(ctx, "1225-logic-mask-newrun", MaskNewRun1225Cases::newRun);
                LogicCase.run(ctx, "1206-logic-abilitycd-lines", HudGaps1206Cases::abilityLines);
            },
                // Real auctions at the title screen: the closed world leaves the item components bound.
                () -> {
                    LogicCase.run(ctx, "1223-logic-feeds-idle", FeedLoopCases::feedsIdle);
                    LogicCase.runOffClient(ctx, "1223-logic-market-scan", MarketScanCases::marketScan);
                });
        double s = (System.nanoTime() - t0) / 1e9;
        System.out.println(String.format(java.util.Locale.ROOT, "[logic] suite took %.1f s (budget 60 s)", s));
        if (s > 60) {
            System.out.println("[logic] OVER BUDGET");
        }
    }

    /** Runs {@code cases} in one throwaway singleplayer world, opened only when the filter asks for one of them. The block is
     *  the only list of their names, so it may hold nothing but LogicCase runs: {@link LogicCase#anyAsked} walks it first. */
    private static void inWorld(ClientGameTestContext ctx, Runnable cases, Runnable after) {
        if (!LogicCase.anyAsked(cases) && !LogicCase.anyAsked(after)) {
            return;
        }
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            // Auto i4's wall is at x 64-68, z 50, within render distance of the spawn at 0,0, but its chunk can arrive after
            // the world opens. void_air is what an unloaded chunk reads as; the client's hasChunkAt is always true.
            BlockPos wall = new BlockPos(66, 128, 50);
            try {
                ctx.waitFor(mc -> mc.level != null && !mc.level.getBlockState(wall).is(Blocks.VOID_AIR), 400);
                ctx.runOnClient(mc -> System.out.println("[logic] world open: player at " + mc.player.blockPosition()
                        + ", i4 wall reads " + mc.level.getBlockState(wall)));
            } catch (Throwable t) {
                System.out.println("[logic] i4 wall chunk not loaded: " + t);
            }
            cases.run();
        }
        after.run();
    }
}
