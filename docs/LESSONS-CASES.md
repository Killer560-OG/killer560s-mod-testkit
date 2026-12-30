# Writing and reading a case: full wording

Moved from CLAUDE.md on 2026-12-22 (testkit-claudemd-condense-1222). The short live form of each rule is in CLAUDE.md;
this file has the details, measurements, dates and quotes. When the two differ, CLAUDE.md is newer. An older rule that
a later one replaced says "Superseded", or "Since <job>" with what holds now.

Menu, HUD and screenshot cases: .claude/rules/cases-ui.md. Movement, Blink, AP3, routes, Inventory Walk and
Simon Says cases: .claude/rules/cases-grim.md. One scenario's own history: grep docs/scenario-lessons.md.

## The rules of 2026-12-13

Each of these has cost a full run, a dropped branch or days of "flaky". The three about menu cases (click a widget,
measure a layout, the bookkeeping) are in .claude/rules/cases-ui.md.

- **Prove the feature acted** (packets, blocks, distance, a chat line) before asserting that nothing bad happened, and
  see the case fail with the feature broken or on the old jar.
- **A case that fails in the group and passes alone is deterministic.** Read the group's first `[suite] FAILED` line: it
  has been an exhausted resource (AP3 lanes), a yaw left by the case before, or a queue another case's tick had filled.
  Run it after its neighbors, not alone, before calling it fixed.
- **Set every setting and log the case depends on**, and wait a tick after resetting one before starting the feature.
- **A cheat-only case skips on legit**: add its name prefix to `Scenario.CHEAT_ONLY` and run it once on the legit jar.
  Superseded in its second half by killer560's rule of the same evening (2026-12-13, 10:48 PM: "you should only have to
  test cheat, never test a legit feature"): legit must compile, nothing is run on it per change.
- **Do not wait out a production timer.** Assert the schedule the mod holds, then move it (1202-logic-odinmap skips a 30
  s reconnect backoff this way). A case in every base run is paid for hundreds of times a day.
- **"Nothing was sent" needs one long look, not one a step.** Wait for the queue to be empty after each step, and at the end
  of the case stay two seconds and check the exact total (`ModBoardsCases.noneLate`: 38 s of fixed waits in every base run
  became 10). The lag and server-tick classes read `PerTickServerClock.wallMs()`: step that clock with `wallForTest` and
  `tickForTest` instead of sleeping. A stand-in process ends when the case says so (`AutoUpdateCases.end`).
- **A shortened wait is proven on a jar broken on purpose.** Break what the case guards in a scratch jar and see the case
  fail on it. `992-logic-reboot-helper` passed with a relauncher that waits for nobody: that one pauses 3 s before it starts
  the launcher anyway, longer than the shortened look. Look past such a pause, or read what the helper's log says it saw.
- **Which waits are worth it:** every run prints its longest fixed waits after the verdict (`[waits]` lines), and
  `python -I tools/fixed-waits.py <run logs>` adds them up over many logs.
- **A "nothing happened during X" check reads its count before X.** `1026-blink-disconnect` read the number of holds after
  the rejoin: a hold that started in the join was over by then, and the case passed for eight weeks on a mod that broke it.
  For a join: `scenario.toTitle()`, read, `scenario.join()`. A case that turns red when a wait gets shorter may be right.
- **Timing under load**: an exact count that assumes no ping gap or stall fails on a busy PC. Read the mod's stall
  counter and retry or widen only when it moved. On a busy PC every try of the same work takes two to three times as
  long, the quickest one too, and fixed work timed beside it does not slow down alike. Judge work, not time: the bytes a
  thread allocates stay within about 5% under any load and double with the work (1102-ui-search-queries). A 99th
  percentile of fewer than 100 samples is just the worst one.

## Prove that the feature acted

- A movement scenario must assert DISTANCE TRAVELED before it asserts anything about where the player ended up. Scenario
  81 reported "a player cannot pass this doorway" twice while the player had moved 0.00 blocks, and once more after
  walking 16.2 blocks into a wall because it aimed him from the cell center rather than from where he stood. Place him
  square on to the thing under test and measure the crossing axis only.
- Name the block that stopped the player. "3 of 8 doorways impassable" reads as a floor-generation bug when a shut
  wither door (coal block) and a blood door (red terracotta) are solid on purpose.
- An overlap assertion must be a real RECTANGLE INTERSECTION, not "is A below B". Scenario 83 compared the room list's
  bottom against the topmost widget anywhere on the screen, which is the search box sitting above the list by design, so
  it failed at y 64 naming the wrong thing - and it would not have caught what was actually wrong at that window size,
  the GRID running into the settings row, because it never looked at the grid. Check every drawn box against every
  control's box.
- A probe's own mistakes look exactly like findings. The entity-reach probe drew `Hitboxes` violations because it passed
  an entity's feet as the hit vector; the mod's own features aim at a point on the box and were never at fault. Separate
  the two halves in the scenario's own output, or a later reader will quote both. **Fixed 2026-09-29**: scenario 85 now
  clips a real eye-to-box hit, and it PLACES the player with a server `tp` at each distance instead of walking in.
  Walking sampled every ~1.08 blocks, which could not resolve the one question the mod asks of it. Placed at 0.1
  resolution the boundary is exact: **3.00 clean, 3.10 flagged**, so `MEASURED_MAX_ENTITY_REACH = 3.0` is correct and
  sits right on the edge. A coarse probe is not a measurement, it is a range that happens to contain the answer.
- Features that click a dungeon secret keep a done-set and never click the same one twice, so one lever measures exactly
  one interaction. Use a row of them and strafe past, rather than writing yaw — a synthetic rotation from the harness
  would land in the packets being measured.
- **The instrument is broken more often than the feature.** Three times on 2026-09-29: scenario 76 reported 20 of 29
  secret chests missing because it scanned only chunks that `hasChunk` said were loaded, and the player stands in one
  corner of a six-room-wide floor (use `getChunk`, which loads it); scenario 78 reported four puzzles "building nothing"
  because its measurement box was smaller than SimBoulderPuzzle's `FLOOR_Y` offset of 66; and its entity counter reads 0
  for everything, with `Entity.class` and with `Mob.class` alike, while the puzzle's own log says it spawned five
  blazes. Get the mod to re-read the world and say what it finds before believing a scenario that says the mod is wrong.
- A banned behavior leaves tests that REQUIRE it (ap3auralook-1116 part 5, 11-17): 1026-boss-ap3-lights-run proved it
  was "exercised" by requiring a Lights Aura body turn during AP3's held run, and 1109-boss-ee3route required Lever
  Aura's pre-turn; both turns are now forbidden (auras never change his movement), so the lane dropped the branch on a
  case its own 50-case scenario never listed. Prove such a case acted by the feature's own result (a click with keys
  held, the levers lit) and assert the banned turn is 0. When a job bans a behavior, grep the whole testkit for checks
  that need it (anyTurnOut, 'turning body', 'never turned') and put every case of that feature in the job's scenario.

## Rows, verdicts, SKIPs, and what a case leaves behind

- **Any mod, or none.** A scenario class that drives killer560s-mod (reflection, its commands, its behavior) carries
  `@RequiresMod("killer560smod")`; without that mod loaded its scenarios and Session cases become
  `SKIP - needs killer560smod` rows (`harness/ModGate`), never failures. A class without the annotation is generic and
  must pass with `-NoMod` and with someone else's mod (suite `generic`; `k560` is the rest). A scenario that cannot run
  for lack of machine data (room captures, the mod checkout) calls `Scenario.skipped(name, why)` and returns: a SKIP row
  with the reason, not a RAN row whose reason is only in the log.
- Machine data is never assumed: a scenario that needs room captures or the mod checkout asks `Machine` and SKIPs with
  `Scenario.skipped` when it is missing. Before 2026-10-07 ~40 files named one machine's Prism folder and the mod
  checkout outright, so on any other machine a sim scenario either failed for want of data or ended as a RAN row whose
  "SKIPPED" was only in the log.
- A class that runs several cases and throws ONE AssertionError at the end is filed under the LAST case it started
  (`SuiteVerdict.started`; `SuiteVerdict.fail` files a throw under the LAST scenario that passed `Scenario.skip`).
  SimImapGapTests' 851 inner-corner failure showed as "857-sim-imapgap-doorcam FAIL" while 857 itself printed PASS
  (mapfail-1104); in SimAcQuiz1117Tests a failure of an earlier case showed on the wrong row and a ship lane dropped the
  wrong branch (acquiz-rows-1127, fixed). Reading such a row: read the message's case prefix and the `[case] PASS/FAIL`
  lines before blaming it. Writing one: a test class that runs several cases in one method must write each case's own
  row and verdict (`Report.caseFinished` + `SuiteVerdict.finished`, and `SuiteVerdict.failCase(name, ...)` on failure),
  never one aggregated `throw new AssertionError`. Same shape still present (candidates, not checked one by one; each
  has 2+ `Scenario.skip` cases, a throw and no per-case row; none calls failCase on 2026-12-22 either):
  SimAutoClearTests, SimAutoSecretOptimizeTests, SimAutoStartTests, SimAutopilotTests, SimFullClearTests,
  SimMapHudTests, SimMapLeaveSecretsTests, SimPlannerGapsTests, SimQuizCooldownTests, SimThreadTests.
- A new sim case for a cheat-only feature (Auto Clear, Interactive Map flights, planner) must open with
  `if (!Mod.isCheat()) { Scenario.skipped(NAME, "..."); return; }` (legit-row-missing-1127): on a legit jar it ran,
  failed ("floor graph never warm"), and the lane's origin check, which runs ORIGIN's testkit that lacks the new case,
  got no row ("row missing") twice and stopped the lane with no line blamed (1127-sim-imap-nook, 1127-sim-strand-cages,
  3 lane stops, hours of queue). A SKIP row on legit passes the lane; the neighbours (SimAutoClearTests,
  SimAutoClearMidasTests) do it.
- SKIP ROWS (tkfix-1201, 2026-12-01): a cheat-only Session case on a legit jar calls `c.skipLegit(why)` and returns
  (UiCase: the same name, throws a SKIP); the row is SKIP, never PASS, and `Scenario.legitSkip`'s prefix list is only a
  shortcut. A case that cannot run for another reason calls `c.skipCase(why)`. Remove-for-2.0 cases register through
  `s.register20(X::register)` / `UiCase.run20(...)` and are SKIP rows when `Mod.removedFor20()`. Never
  `c.note("legit jar: ...")` + return. A scenario needing a screenshot folder asks `Machine.shotsDir(name)` (the run's
  report folder), a dev input `Machine.logs(sub)`; never a `C:/Users/...` path. A control case must assert that the
  disturbance acted (moved, clicked) and end in `rows.finish`.
- **A scenario without a `finally` costs the scenarios behind it, not just itself.** 76 threw, left the sim world open,
  and the client never reached the title screen; the freeze watcher shot it 16 s later and 79, 80, 82, 83, 84 and 89
  never ran. The suite reported one failure for what was actually seven scenarios lost.
- Case leaks (ship4fu-1105): a case that runs `gamemode creative @p` must restore survival in its `finally`
  (HxCrystalWalls1104Cases did not): `1103-mining-hold-resume` ran after `1104-chwalls-edges` in one session, the
  obsidian broke instantly in creative and the case read "not digging". A case that aims with a fixed pitch depends on
  where the previous case left the player (a whole-number x hit the WEST face at pitch 18,
  `1103-mining-hold-direction`): aim with `player.lookAt(EYES, face centre)`. A breaker/dig case that calls
  `startDestroyBlock` directly draws experimental NoSwingBreak and RotationBreak (no swing, look off the block): aim
  first, then `McCompat.swingArm` (26.3 `swing` takes three arguments, `InteractionHand.MAIN_HAND` alone does not
  compile there). `1103-worldexport-export` put the player 3 blocks above a void BEFORE placing the island and drew
  GrimAC Simulation on 26.2 (and broke the cases after it in the session, e.g. `1103-powderghast-draw`): place first,
  then tp.

## Threads, waits and load

- `ctx.runOnClient` WAITS for its task to finish, so a task that needs further client ticks to complete deadlocks the
  client. Opening a world from inside one killed the process outright (exit -805306369 / NTSTATUS 0xCFFFFFFF) rather
  than failing an assertion, and the frozen window had to be closed by hand. Queue that kind of work with
  `mc.execute(...)` from inside the task and then poll for the result.
- **The same trap through another door (2026-09-29):** `server.submit(...).join()` from the test thread deadlocks just
  as hard. The render thread parks in the gametest API's own `postRunTasks` waiting for the test thread, while the test
  thread waits on a future the integrated server can only complete once the client runs again. A thread dump shows the
  pair immediately — `jstack` the frozen client rather than guessing, and note the dump PowerShell writes is UTF-16. Use
  `server.execute(...)` into an `AtomicReference` and `ctx.waitFor` on it.
- A `c.waitUntil` predicate already runs on the client thread: calling `c.onClient` (or a helper that does) inside it
  fails at once and is reported as "timed out after N ticks waiting for ..." (1094's first run, 2026-10-25). Read the
  mod directly with `Mod.staticCall` in a predicate.
- A `LogicCase.runOffClient` case that waits on a mod thread (a stub relay, a poll) must wait with `ctx.waitTicks`,
  never `Thread.sleep`: the client runs only while the test thread waits ticks, so a sleeping case freezes it
  (discordlink-1105: the 1105-discordlink-card run with sleeps printed "Test client has stopped responding", with
  waitTicks it did not). Mod code that calls `Minecraft.getInstance()` (a button action) must be called through
  `ctx.runOnClient`: from the test thread it throws.
- Never run slow mod work inside `c.onClient` / `computeOnClient` (tkexpr-1215, 12-15): the client thread sends a still
  player's position only every 20 ticks and runs at most 10 missed ticks after a freeze, so a 1.1 s freeze (the AH
  fixture parse in a cold JVM) put positions 2 s apart and experimental GrimAC flagged `BadPacketsR*` (time just over
  2000 ms, positions=0) at the session's first AH case, only on a loaded PC. Run it on its own thread and tick the
  client meanwhile (`AuctionHouseCases.offClient`); a BadPacketsR at a case's start with no click yet means a frozen
  client thread.
- **"Not busy" is not "finished".** Eleven sim scenarios waited on `!SimBuildQueue.isBusy()` immediately after asking
  for a floor, which is true before the build starts as much as after it ends - `generate()` returns while the world is
  still opening and the rooms are queued from a later server task. So they all measured an empty world. Scenario 76's
  "found 0 chest(s)" and 89's "sim starred mobs never spawn" were both this, not the mod; 89 spent six runs on it.
  `SimBuildQueue.buildsFinished()` only counts completions and only goes up: `Scenario.simBuildCount(ctx)` before the
  request, `Scenario.awaitSimBuild(ctx, before)` after. With a real wait 76 finds 36 chests and 89 finds every mob kind
  alive after 40 ticks.
- **Load is the normal state (up to nine clients, 2026-10-26).** Four shapes of test broke under it and were fixed in
  preexisting-1026: a delay counted in client ticks but read on the SERVER's clock (trigger bots; count client ticks,
  see TriggerTiming); a key press counted as "the one that worked" by when the SERVER's event arrived (823 read "press
  2" on the cold open: count the client's own packet); "drawn within the last 500 ms" (899: the 2560x1440 screenshot
  took longer; use "drawn since the scene was set up"); and two console `data get` reads assumed to land inside a 5-tick
  Blink hold (each is a round trip of a tick or more: check the hold was still running when the answer came).
- **A case that judges single frames needs frames, not time** (flake-boulderline-1225, 2026-12-25): a loaded PC draws one
  frame a tick, so Auto Boulder's nine ticks of turning gave nine frames, one under the ten 93-solve-boulderline-1202
  wants. `FrameClock.waitForFrames(3)` holds each tick back until three frames were drawn, 0 ends it.
  `-PclientJvmArgs=-Dtestkit.maxFps=20` makes any PC that slow, to prove such a case.
- A `...ForTest` hook a case sets is given back in its `finally`: `forceDoorForTest` left on by one case sent the Blood Rush of
  every later case in the client to that floor's door (six reds in one nightly run).
- A key test hook flipped TRUE then FALSE then TRUE with only one tick between reads as ONE press: the feature's tick
  never saw the key up. BlinkTests.pressCharge waits a tick after letting go (1025-blink-charge-arm's "second press" did
  nothing).
- The mod reads two slayer completion lines within 5 s as one boss (SLAYER QUEST COMPLETE + NICE! SLAYER BOSS SLAIN), so
  a case killing several bosses waits 5.5 s between them, or the second kill is silently the first one's (luck2-1101).
  `ChatObserver` also drops a chat line repeated within 250 ms: two identical `hx().chat` lines back to back reach the
  mod once.

## Worlds, chunks, blocks and entities

- A vanilla `fill`/`setblock` in chunks no player has loaded does nothing; the server log says "That position is not
  loaded". `forceload add` the area before building it, `sync`, fill, and only then tp onto it.
  - 1103-mining-route's arena (2026-11-03): the first case's floor never appeared, and teleporting there first so he
    falls onto a floor placed under him drew 7 GrimAC `Simulation` flags. In a Session case put him back where he stood
    before removing a floor, or the next case starts falling (two Commission Mobs cases failed that way).
  - From a scenario's BUILD step the arena's own builder loads its area; the rest of a 40-block radius may not be loaded
    yet. 1026-blink-terrain's first run measured ice, soul sand and cobweb lanes that were never built (identical
    distances everywhere). Build extras in the body after he stands there, and check the server log for that line.
  - A `dungeon.tp` above a spot followed by a console `fill` there N ticks later lets him fall INTO the blocks as they
    appear: GrimAC Simulation x3 in 787 on every jar. `forceload add`, `sync`, fill, then tp onto it (832/835/787/788
    do).
- `mc.level.hasChunk(cx, cz)` and so `mc.level.hasChunkAt(pos)` are hard-wired `true` on the client (26.3
  `ClientLevel.hasChunk` is `iconst_1; ireturn`, javap); ask `mc.level.getChunkSource().hasChunk(cx, cz)`
  (ap3grp2-1110). The Sim*Tests that waited on it and so waited on nothing (AutoClear, Autopilot, Autopilot2,
  AutoSecret, EtherTicks, MapWarp, PlannerGaps) ask the chunk source now (checked 2026-12-22).
- **An entity reads back only from a section the server ticks entities in.** `ServerLevel.getEntity(UUID)` and
  `getAllEntities` do not see an entity added to a chunk the server has for BLOCKS only: right after a sim floor opens
  (client still on `void_air`) a vanilla pig added beside the player is not readable. Every 89 skip on record had that
  shape (after 88 in the sim suite, and on 26.2; the old code skipped once in two on 26.2 on 2026-10-06), never a
  harness limit. 89 now waits for `level.isPositionEntityTicking` AND the client's own block (up to 90 s; once 24.5 s on
  26.2) and passes. Keep a vanilla positive control in any entity scenario, so a not-ready world never reads as a mod
  defect.
- **The first sim world a fresh client opens takes ~27 s to get its chunks** (measured twice, 2026-10-04): the player
  hangs "airborne" at the spawn while the server already has the room. Anything switched on during that window reads an
  empty world - the Ice Path solver read a 0-wall board, and the sim's Ice Path re-spawned its silverfish 10 times a
  second because the server could not see the last one. 93-solve waits for the client to stand on a block before
  switching an auto on; do the same in any scenario that judges client-side reading.
- The sim plans no floor before the mod's room database has loaded (mod 0ad55108); room types come from it, and without
  it floors had no blood room. Call `Scenario.ensureRoomDatabase(ctx)` before any `plan`/`generate`. Offline, an earlier
  failed attempt backs off 30, 60, 120 s...; after copying, `Scenario.loadRoomDatabaseNow()` clears that backoff
  (77/110, 2026-10-07).
- `testkit fill` takes a bare block id: `Identifier.parse("minecraft:ladder[facing=east]")` placed nothing, so 747's
  ladder and 746's slabs were missing on the first run (2026-10-11). Use `TestMap.command("fill ... block[state]")` for
  states. A console `tp @p ~ ~ ~` is relative to the CONSOLE (world spawn), not the player:
  `execute as @p at @s run tp @s ~ ~ ~`.
- A summoned entity's scoreboard `Tags` never reach the client: `Entity.getTags()` does not even exist on the client in
  26.3's mapping (compile error, commissions-1103). Find a test's mob on the client by its custom name or position; keep
  the tag for the server's `kill @e[tag=...]` cleanup.
- `TestEnemy.hits()` counts the enemy's own hits on the player, not hits it took. `BlinkTests.serverPos` scans
  `tail(400)`: with a chatty client the new `data get` line can fall outside it and an older one is returned (one
  33-block "gap", 2026-10-26).
- Give every scenario its **own coordinates**. The done-set (a feature that clicks a dungeon secret never clicks the
  same one twice, see "Prove that the feature acted") is static and survives the world being rebuilt between scenarios
  in one client, so two scenarios sharing an arena means the second silently finds nothing to do and reports "nothing
  was sent". This has now cost three scenarios. (Since mod aura-rebuild Secret Aura's and the Triggerbot's sets also
  clear on a live map reset - any sim build - but not on a TestMap rebuild.)
- Build the arena far into negative coordinates for anything gated on *not* being in the boss room; and use a real
  scoreboard sidebar rather than the mod's sim override, which forces boss phase on.
- A score holder name cannot contain spaces, so the sidebar line is built as a **team prefix** on a short holder
  (`TestMap.skyblockSidebar`). Quoting it in `scoreboard players set` is a parse error, and the failure looks like the
  objective existing with no lines.
- `Scenario.labelServerAs` sets the stored `ServerData` address while still dialling localhost, because several mod
  features require `getCurrentServer().ip` to contain `p3sim.net` or `hypixel.net` and have no override. It changes
  nothing the anticheat sees.
- The auction-house scan (about 43,000 listings across 44 pages, each decoded to an ItemStack) starts as soon as a
  player exists and is heavy enough to matter in a gametest client. Every sim scenario turns it off with
  `ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled")`; nothing here tests it.
- Map cases that read Predictive Rooms (1101-map-predicted-gray, so 1101-map-prerun as a whole) must clear
  `SimRoomState` first: it is keyed by room NAME and earlier cases of the suite leave rooms "cleared", so a floor whose
  first room shares a name (Museum, Mines...) draws no prediction, about every other run (f3f841a6, merged into
  prerun-1104 2026-11-04; it had sat unmerged on flaky-1104 while handsizeA4/sizeA gates failed on it). A case also
  waits for `SimRun.hasStarted()` and `HeldMap.emulated()` (no held map before GO).

## Packets, turns and chat

- `PacketWatch`'s tick boundary must be at HEAD of `Minecraft#tick`, closing the previous tick. At TAIL it sat *before*
  Fabric's `END_CLIENT_TICK` handlers, so a module ticking there was counted against the next tick and the
  after-movement counter read zero while Grim reported 808 violations for exactly that. Every scenario now reconciles
  the counter against the server's own count and prints which to trust.
- `PacketTrace` opens a tick's bucket from its own START_CLIENT_TICK hook, registered after the mod's, so a packet a mod
  sends at START_CLIENT_TICK lands in the PREVIOUS bucket - right after that bucket's input packet, which is exactly the
  sneak the server applies to it. Read buckets after the run (96-ar's sampler does); reading one at END_CLIENT_TICK
  misses them (it counted 0 etherwarps on 2026-10-05).
- Start `PacketWatch` BEFORE switching the feature on: BreakerAuraTests' `configure` waits 5 ticks with the aura live,
  and 53's first run saw every pick broken in that wait with 0 digs counted (2026-10-05). The same wait made 56/59 break
  the floor with Zero Ping still OFF until 2026-10-06 (set a setting BEFORE `configure`, add the pick afterwards). The
  floor flag (GroundSpoof/NoFall) needs a movement packet between the dig and the server's update, which a still player
  sends only on the 20-tick reminder - hence "some runs"; 60 turns the player so it is deterministic. Read
  `PacketWatch.digTimeline()` for which packet claimed ground over the dug block.
- A harness turn written as an absolute `atan2` yaw jumps across the +-180 seam from wherever he was looking, and GrimAC
  flags it as AimModulo360 (1091's first run, 2026-10-25). Turn by `yaw + Mth.wrapDegrees(want - yaw)`.
- `ModChat.send` lines never reach `ChatWatch` (they are added to the chat window directly, not received), but vanilla
  logs every shown line as `[System] [CHAT] ...` - note the prefix, a `startsWith("[CHAT]")` filter silently matched
  nothing. `LogTap` captures them together with the mod's own logger lines.
- From the MAIN MENU (the map designer, any sim screen opened before a world) `ModChat.send` shows nothing: it drops the
  line while `client.player` is null, so a chat assertion there can never pass. Assert the screen's status text or the
  mod's log line through `LogTap` instead (75-sim-map-editor-filters, 2026-10-06).
- Fabric API 0.155 has NO `net.fabricmc.fabric.api.client.command.v2.ClientCommandManager` (ClassNotFoundException,
  97-sim-roomcycle, 2026-10-06); the client dispatcher is
  `net.fabricmc.fabric.impl.command.client.ClientCommandInternals .getActiveDispatcher()`, and
  `mc.player.connection.sendCommand(...)` runs a client command as typed. SimServerSafetyTests used the missing class
  inside a catch that treated any exception as a pass, so it typed nothing for weeks; it now checks every command is
  registered on the real dispatcher (a missing class or command throws), types them with `sendCommand`, and fails if no
  command produced a chat line.
- GrimAC's own update check logs `Failed to check latest version.` (INFO, Grim-Async thread) at an unfixed time after
  the start; it matched the "failed" flag marker and failed 1025-blink-shot-lever as "anticheat flagged 1 time(s)"
  naming no check (2026-10-25). Exempt in `Scenario.FLAG_EXEMPT` now.
- airborne-flag-1130: 1125-hx-airborne-start-same-tp "flagged 2 time(s)" on default Grim was not Grim: the two lines
  were the server JVM's authlib "Minecraft Services Discovery" WARN ("Failed to connect" + a MinecraftClientException
  stack line naming mcs-discovery), which matched the "failed" marker and raced into one case's window. Both are in
  FLAG_EXEMPT now ("services discovery", "mcs-discovery"); mod unchanged. Origin tk FAIL, branch default and
  experimental PASS clean (warps landed 4 of 4). A one-off real AntiKB (o: .078) in 1115-ac-dooronly-same-tp on one
  default run did not repeat in 2 reruns (origin and branch clean).

## Settings, catalogs, logs, sound and the relay

- A case that sets a mod setting by reflection breaks the day the mod removes it ("Could not call
  ...setBreakerAuraMultiBreak", every 1022-ap3-breaker case, gridexp-1102). Use `ModUnderTest.setIfPresent` for a
  setting that may go, and branch the assertions on whether it is there (`ModUnderTest.hasMultiBreak()`), so old and new
  jars both run.
- Since mod layout-fixes-1026 `ModPaths.config(name)` no longer creates the folder: a case that writes a mod config path
  before the feature ever saved must `Files.createDirectories(p.getParent())` first (981 and six others did not,
  2026-10-26). 1026-layout-* (seed `fixtures/seed-layout-fixes-1026`) covers the layout; on an old jar 1026-layout-empty
  lists ~83 empty folders.
- A case that needs one of the GAME's own options at a value sets it itself and puts back what it found: a run's
  options.txt can start with something else than the default. 1223-logic-idle-speed took "Inactivity FPS Limit: AFK" for
  granted and went red in its lane the day every run began to start with "Minimized" (2026-12-23).
- `pattern-catalog.json` is generated, and goes stale with every mod commit that adds or moves a `Pattern.compile`:
  350/351 failed on 2026-10-05 for that alone. Regenerate it
  (`python -X utf8 tools/extract-patterns.py --mod-source <mod checkout>`) before reading a logic failure as a mod bug,
  and point `TESTKIT_MOD_SOURCE` at the checkout the jar came from - the default is `<modSource>`, which may be on
  another commit. Since catalogfix-1105 the extractor also lists a static Pattern field built by something other than
  Pattern.compile (regex null), and fixture sources may carry an `anchor` (SCHEMA.md; `tools/fix-fixture-lines.py`
  re-aims a rotten citation).
- `System.out.printf` does NOT reach the gametest log - only `println` does. Scenario 82 printed its PASS line and
  silently dropped every per-floor number behind it, so the run "passed" with nothing to read. Use
  `System.out.println(String.format(...))`.
- `/playsound` and the plugin's `sound` send an UNREGISTERED sound: on the client `getRegisteredName()` is "[unregistered]",
  while Hypixel's sounds are registered. A feature that goes by that name hears nothing (Auto Creeper Beams, all of
  1223-hx-beamsmelee-same-* on their first run): use `hx().call("sound", "id", .., "registered", true, ..)`.
- `c.server().command("playsound ... @p ~ ~ ~ ...")` runs at the console's position (world origin): "The sound is too
  far away to be heard" and the client gets nothing. Use `execute at @p run playsound ...` (1101-ap3-crystal-*,
  2026-11-01). To prove a sound did or did not PLAY, read `harness/SoundProbe.count("minecraft:<id>")` (every sound
  reaching `SoundEngine.play`, counted even though test clients are muted) and send a control sound after it, waiting
  for the control, so "0" means dropped rather than not yet arrived (1102-sound-*, 2026-11-02). AutoTrap.testTrapRoom
  (mod doc-routes-1101) makes the 62-argrim pasted room a trap room for a case; reset it to null.
- The relay cannot be reached from a test (offline, and 26.3 has no Yggdrasil for `RelayAuth`'s login). `hx/FakeRelay`
  puts its own WebSocket under `RelayClient` once ModChatFeature wants a room, so everything after the login is real:
  sends land in `sent()`, `deliver()` goes through `RelayClient.handle`, `mirrorAs(name)` plays a second member echoing
  this client's data packets. Close it, or the client keeps a CONNECTED fake (1102-boss-melody-*, tkdebt-1101).
- `Floor7Tracker`'s phase (and anything gated on P3, like the Team Melody HUD) needs him INSIDE F7's boss coordinates
  (x, z > -7): the menu suite's platform at -520 never reaches P3 whatever the sidebar and Goldor's line say ("timed out
  waiting for Floor7Tracker phase P3", tkdebt-1101). Use the boss suite and a forceloaded platform of the case's own.
- 1103-logic-timer-lag drives PerTickServerClock by hand (a live `/tick rate` slows the client's ticks too, so it cannot
  make the client run ahead of the server).

## Random outcomes

- A test that demands "two different random outcomes in N runs" is flaky on a small board: Rubix has five panes and four
  ON runs repeated one click order by chance (1027-menu-term-human-rubix, 26.3, termfix-1104). TermHumanCases now plays
  extra ON runs (up to 12) until two orders differ.
- 75-sim-map-editor-filters failed once in a 4-client run and passed solo (prerun-1104): the designer's Generate is
  random with 12 whole-floor tries and a 400 ms retry budget; a 1x1-only filter is a hard layout (most tries miss cells)
  and under load the wall-clock budget stopped it at 11 floors, so the plan fell back with "filters too strict" and 3
  checks failed. The mod's budget now counts thread CPU time (km 195e48f88) and the case presses Generate again (up to 5)
  when a feasible set falls back (`generateFeasible`). The log line to look for: "Sim floor: stopped after N whole
  floor(s), M ms". A case asserting a generator outcome needs this kind of retry.

## Failures that are not regressions, and passes that prove nothing

- Run Auto Routes cases at the default node height, 0.1 (what he plays). At 1.0 a node starts from up to a block over its spot, so a case
  about WHERE a node starts (a landing over a slab or hopper, a jump, a fall) passes whatever the mod does (`96-ar-1223-lowblock` did, three times).
- Upstream scenarios 40, 41, 42 ("built 0 block(s)") and 34 ("naked 0, diamond-armored 0") go green proving nothing.
- A sprint that is on in the first tick after a death is flagged (`Simulation`, .029 rising to .062) on any client once the server
  takes more than about three ticks to answer: GrimAC's respawn clears the sprint speed but not `lastSprinting`, so it sees no new
  sprint until the server's own attribute is back. The first three ticks are in the air and hide it on a quick server. Let him walk
  into the new life and sprint once he moves (1026-blink-death).
- **`35-combat-hopping-target` fails on its own, and always has.** The upstream hopping bot rises about 0.79 blocks
  where a vanilla jump is 1.25, so the scenario's "it is not hopping" assertion is correct and the bot is the thing that
  is broken. Measured 2026-09-30 against two different mod jars minutes apart - 0.7661 and 0.7909 - so it is not flaky
  and not caused by anything in the mod. It is upstream's, like 40/41/42 reporting "built 0 block(s)" and passing. Do
  not read it as a regression; any combat scenario that uses that bot as a moving target is measuring something stiller
  than it intends.
- `release=true` jars fail 306-ui-smoke-commands on `/killer560 mage` (a dev-only subcommand), not a regression.
- Pre-existing on origin 2135aecf1 (same on the base jar): 93-solve-tictactoe-grab and
  93-solve-{icepath,icefill,waterboard}-chest-autoclose, 1105-boss-dragons (so 1109-boss-lights, which runs it, reads
  FAIL with that message). (2026-11-10)

- A case that repeats a route in the same room in one client also repeats what `SecretCoverage` learned from it: clear its LEARNED and CACHE
  first (tworaces-1229: a pinned diagnosis of 1203-sim-ap-afterblood read red from its third run on for that alone).
- 96-ar-1223-refused-next: a click three ticks old holds no warp, so the click that must hold the next node is made while the warp is in flight.
