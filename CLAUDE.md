# killer560s-mod-testkit

Runs a Fabric client mod (killer560s-mod, any other mod, or none) against a real anticheat (GrimAC) on a real
dedicated server, and reports what the client actually sends, per client tick, in the units a server-side check is
built from. Forked from [SicoKaleb/Automative](https://github.com/SicoKaleb/Automative) (CC0); the harness - test server
launcher, arena builder, flag reader, and the positive control that refuses to call a run clean until it has proved the
anticheat can still see a violation - is his.

This file is for any agent working in this repo, on any machine. **If `CLAUDE.local.md` exists, read it too** - in this
checkout, or, when this is a git worktree, in the main checkout (the parent of `git rev-parse --path-format=absolute
--git-common-dir`). It is gitignored and holds the machine owner's own rules, paths and workflow; where it is stricter
than this file, it wins. Read [AGENTS.md](AGENTS.md) before writing a scenario or quoting a result.

Rules here are in short form (condensed 2026-12-22). The full wording, measurements and incidents are in the files
below. Read the one for your job, and grep them for the case, class or error text in front of you before debugging it:
- `docs/LESSONS-RUNNING.md`: jars, ports, shells, filters, deadlines, freezes, leftovers, experimental checks. For a run
  that does not start, hangs, cannot join or reports nothing.
- `docs/LESSONS-CASES.md`: before writing or changing any case.
- `.claude/rules/cases-ui.md` (`ui/`, `menu/`, `mod/`, `testkit-ui/`): menu, HUD, layout and screenshot cases.
- `.claude/rules/cases-grim.md` (`boss/`, `hx/`, Blink, AP3, Auto Routes, Inventory Walk, etherwarp): movement and click
  cases. These two are path-scoped: open yours by hand when your session was started in another folder.
- `docs/LESSONS-COOP.md`: a fake guest (`coop.GuestPlayer`) and two real clients (`bash run-coop.sh`; COMMIT first, the
  guest's worktree is moved to this checkout's HEAD).
- `docs/scenario-lessons.md`: per-scenario lessons, one line for each scenario added after the upstream set; grep it for
  the case name (96-ar, 95-sim-map-warp's render distance, graph warm-up and press lines, Superpairs layouts, sim /goto,
  insta-clear, autosecret wither doors, 62-argrim frames, 143 camera, 141/142 autopilot, the mod's Auto Scale, terminal
  layouts, the logic world, 386's sweep).
- [docs/argrim.md](docs/argrim.md) (Auto Routes on GrimAC, 62-argrim), [docs/ap3.md](docs/ap3.md) (AP3 runtime, 63-ap3:
  look/use entry tick, held-walk rule per node type, stopwatch HUD), [docs/solve.md](docs/solve.md) (puzzle suite,
  93-solve-*), [docs/sharding.md](docs/sharding.md), `docs/wp/wp1-foundation.md` (every API; change requests to its
  frozen files go in `docs/requests/`).
- [docs/minecraft-263.md](docs/minecraft-263.md): what 26.3 moved, what changed in GrimAC, how to run a set on the old
  Grim. [docs/minecraft-262.md](docs/minecraft-262.md): the 26.2 notes.
- [docs/fps-bench.md](docs/fps-bench.md), only when named: `perf/FpsBenchTest` (95-fps-bench, ~10 min),
  `perf/HubPerfBenchTest` (~18 min), the per-feature cost ranking `95-perf-features` with `95-perf-alone-a..h` (about an hour together) and the regression gate
  `95-perf-gate` (~5 min, baseline `perf/perf-baseline.properties`).

A new lesson goes in the file for its topic; only a live rule comes here.

## Setting up and running

A new machine: README.md "Quick start" (`doctor.ps1`, `get-mod.ps1`, warm build, smoke); no configuration is required.
Machine values come from `testkit.properties` (committed, portable defaults), overridden by `testkit.local.properties`
(gitignored, also read from the main checkout by a worktree) and `TESTKIT_*` variables; `doctor.ps1` prints them.
**Never write a machine path into a tracked file**: scripts ask `tools/testkit-config.ps1`, the build asks its
machine-config block, scenarios ask `dev.testkit.gametest.Machine`.

```
./doctor.ps1 [-Port N]                                                  # prerequisites, config, ports, monitors
./get-mod.ps1 [-Minecraft both]                                         # clone + build killer560s-mod into jarsDir
./run-scenario.ps1 -Scenario 60-secret [-ModUnderTest <jar> | -NoMod]   # one filter + freeze watcher + window slot
./run-suite.ps1 -Suite generic -Port 25565 [-ModUnderTest <jar>]        # named suite, prints the totals
./parallel-suite.ps1 -Suites hx,menu -Max 2                             # worktrees <worktreesDir>/<n>, ports 25700+10n
./run-sharded.ps1 -Scenario "smoke,-ui-,93-solve,96-ar" -Shards 3      # ONE filter across 3 clients, docs/sharding.md
./gradlew runClientGameTest -Pscenario=60-secret -PmodUnderTest=<jar>   # no watcher
./gradlew runClientGameTest -Pnogrim -PmodUnderTest=<jar>               # anticheat removed
./run-scenario.ps1 -Scenario smoke -Extra @("-PextraMods=C:/mods")      # load other mods beside it (folder or jar,jar)
```

- Clients start MUTED: never raise the default, and pass `-PtestVolume` only when the user asks to hear one.
  run-scenario.ps1 hides the window (`-ShowWindow` or `TESTKIT_SHOW_WINDOW=1` shows it); say so before a run that opens
  a real one (that switch, or gradle directly).
- A test client never takes OS focus and never holds his cursor: no mod or testkit call may reach the real cursor or
  focus without `harness/OsInputGuard` covering it (1102-nograb proves it; `-PclientJvmArgs=-Dtestkit.osGrab=allow` is
  for diagnosis only), and no synchronous window call on a test client's window.
- Bound every wait and kill only processes you started. The client is java.exe, not javaw.exe, with
  `fabric.dli.env=client`, its server `fabric.dli.env=server`; match the checkout's path with a trailing slash, or every
  sibling checkout matches too.
- The default jar is the newest snapshot under `jarsDir` matching `modJarPattern`, never the mod's build/libs (it moves
  under a run). Pass a jar as a literal `C:/...` path and give every build its own folder: the client loads it lazily,
  so overwriting it crashes the run. `-Minecraft` follows the jar when not given. `-PextraMods` paths have no spaces or
  brackets.
- Ports: server N (`-Pport=N`), Hx bridge N+5, HTTP fake N+6. Without `-Pport` the build picks a free one, registers it
  and prints it. Odd failures at Hx.connect: another program may hold one; `doctor.ps1 -Port N` lists the listeners.
- ONE run per checkout. Never start a second `run-scenario.ps1` in a checkout whose queue is between or inside runs (at
  its start it kills that checkout's client and server), and never two `run-sharded.ps1` at once. Parallel runs need
  separate worktrees; run `./gradlew compileGametestJava` in a brand-new one first.
- Runs are offline (`killer560.net.offline=true`, `killer560.test.noExternalOpen=true`, account and proxy files on
  fixtures; opt out: `-PnetOnline`, `-PallowExternalOpen`, or `-PnoQuiet` for all). `-PnetOverride=svc=url;...` points
  mod services at fakes, `-PseedConfig=<dir>` copies into the client's config after the wipe, `-Psuite=<name>` reads
  `suites.properties`, `-PtestServerJvmArgs="-Dx=y@@-Dz=w"` adds server JVM flags.
- Full-floor cases (1016-sim-fullclear, 1020-sim-300): seed them with `-PseedConfig=%USERPROFILE%/killer560s-mod-logs/fullclear-seed`, taken from
  killer560's 26.3 settings by `python -I tools/fullclear-seed.py make` (never hand-edit it; `check` says when it is behind, and run-scenario runs it).
- From Bash: `powershell -NoProfile -ExecutionPolicy Bypass -File ./run-scenario.ps1 -Scenario "<parts>" -TimeoutSeconds
  <n> -Minecraft 26.3 -ModUnderTest C:/<path>.jar < /dev/null > <log> 2>&1`. Write straight to the file: `| tr` never
  returns after a freeze, `| Out-File` leaves an empty log or only the script's own lines. `-File` binds only one
  `-Extra` value; for more, call the script from PowerShell with `-Extra @("-PtestVolume=0", ...)`. Compile first
  (`./gradlew compileGametestJava -PmodUnderTest=<jar>`): a compile error reads only as "exit code 1". Wait on the
  background task, never on a grep of its log.
- Picking cases: a filter part is a substring. A Session case needs a part that CONTAINS its session's name but is in no
  case name, then the case parts: `200-menu-session:,226-menu`, `100-hx-session:,1102-hx-goldor-tick`,
  `500-boss-session:,1102-boss-maxorcrys`. Without it 0 cases run and the run "passes"; the bare session name runs the
  WHOLE session.
- Several short runs on one jar (a case repeated, finding which case breaks): `run-chain.ps1 -Scenario 'a;b;c'`, one gate
  ticket for all. `KM_REUSE_CLIENT=1` (off by default) keeps one client for them, put back to a fresh state in between
  (docs/client-reuse.md). The run that proves a change stays a normal run.
- Deadlines: without `-TimeoutSeconds`, run-scenario.ps1 takes twice the listed cases' known time plus 180 s (at least
  240 s; tools/deadline.ps1, times from `caseSecs`); run-suite.ps1 stops at 1200 s. Pass `-TimeoutSeconds`: 5400 for a
  full `-ui-` run, 9000 for the ZPEW campaign (`1027-zpew`) or split it in two.
- Watchdogs end a client that stops responding (~16 s; on a loaded PC set `TESTKIT_HUNG_SECONDS=120` rather than loosen
  the watcher), one with no first test line in `TESTKIT_START_MINUTES` (4; relaunched once) and one with no progress for
  `-ProgressMinutes` (20). For a hang they miss, `jstack` the client, kill only its PID and rerun; PASS lines in the log
  and `build/testkit-report/cases/*.log` are the evidence for what already ran.
- "exited with code 0 before it was ready" (FAILED TO BIND TO PORT): something still holds the port, mostly a server
  left by a killed run. run-scenario.ps1 ends its own checkout's leftovers at its start, after a freeze and at the end, and
  a server ends by itself when its client is gone: after a killed queue script, end the client and the server follows.
- After a power loss check that `run/testserver/banned-ips.json`, `banned-players.json` and `ops.json` parse, and write
  `[]` into any that do not. Before a 26.2 run in a checkout that ran 26.3, move `run/testserver/world` aside. The next
  run rebuilds `build/run/clientGameTest`: copy `crash-reports/` out first.
- GrimAC's experimental checks are OFF in every checkout's gitignored `run/testserver/config/GrimAC/config.yml`. To test
  with them use an own checkout and, before its first run, `mkdir -p` that folder and copy in a config.yml with
  `experimental-checks: true`; prove it took (1027-aafast-twoframes then records MultiInteractA/B). The mod owner wants
  every new setting tested this way at its highest value. A `*` after a check name marks an experimental check. Compare
  with a control jar before blaming a branch, and keep such a session under about 9 minutes (later the harness itself
  often draws `NegativeTimer*`).
- Reading a result: the case's own row must be in `build/testkit-report/summary.md`; "none failed" with only unrelated
  SKIP rows is a vacuous pass. RAN is not PASS: read the case's `[name] PASS` line. Screenshots are in `screens/` beside
  it, scenario output in build/run/clientGameTest/logs/latest.log as [STDOUT], the server's in
  build/testserver-console.log.
- The client-slot gate: source slotrun.sh (beside clientslot.sh) and start each run from its OWN subshell, `( slotrun
  <clients> <minutes> <run command> )`, never from the lane's. It does Gradle's part while the ticket waits; judge or copy
  the checkout's last report first (docs/LESSONS-RUNNING.md, Prepared runs). Staging gates never use KM_SHIP; KM_CLIENT_CAP=1 only on a single-client timing case, with honest minutes.
- Cut a testkit worktree from a freshly fetched `origin/master` and build the jar from `origin/26.3`, never from a local
  branch of that name. Never `git checkout --detach` the checkout a branch lives in.
- The real relay and real Spotify cases (2867, 2870, 2871) are SKIP in a normal gate; run them after it on the ship's
  jar.
- `KM_NODAEMON` is on by default: the script starts the client java itself, so no Gradle daemon is held for the run
  (`KM_NODAEMON=0` restores the old path).

## Minecraft 26.3 and 26.2

26.3 is the main version and the default, 26.2 the second, 26.1.2 dropped. Versions are in `gradle.properties`; GrimAC
is the same `2.3.74` pin on both. `-Pminecraft_version=26.2` switches the whole build, scripts take `-Minecraft 26.2`.
Compile both versions before merging a branch. A version move also widens the minecraft range in the testkit's own
`fabric.mod.json` files (src/main, src/testmod).

- Version-specific API goes in `dev.testkit.compat` (client: `src/client/mc26_3/java` vs `mc26_2/java`) and
  `dev.testkit.server.compat.McServer` (companion mod: `src/testmod/mc26_3/java` vs `mc26_2/java`), identical public
  signatures.
- Nothing in `src/*/java` may use `mc.screen`, `mc.setScreen`, color-variant `Items.RED_...`, `EntityType.<CONSTANT>`,
  `BlockPos.getCenter()`, the use packets' getters, `ServerboundSwingPacket` or a `"swing"` trace id
  (`McPackets.isSwing`, `McPackets.swingId()`), `org.lwjgl.glfw`, or a bare mouse-button (`McKeys.mouse(glfw)`),
  key-code or modifier number (`InputConstants.KEY_*`, `InputConstants.MOD_CONTROL` etc.).
- `InputConstants.KEY_*` are GLFW codes on 26.2, SDL scancodes on 26.3. Mod settings hold GLFW numbers on both; press
  one with `McKeys.nat(glfw)`, a native `InputConstants.KEY_*` as is. Build every KeyEvent with
  `McKeys.keyEvent(nativeKey, mods)`, never `new KeyEvent(...)`.

## Layout

`src/gametest/java/dev/testkit/gametest/` holds the scenarios. `Scenario` runs one against the server and
asserts the anticheat said nothing; `Scenario.runExpectingFlags` records what it said instead, which is what
a sweep wants. `TestMap` builds the arena. `TestServer` launches the dedicated server. `ModUnderTest`
reaches into the mod by reflection. `src/client/java/dev/testkit/harness/PacketWatch` counts outbound
packets per tick, fed by mixins on `ClientCommonPacketListenerImpl#send` and `Minecraft#tick`. `hx/Session`
runs many cases on one server start (a start takes 10-20 s: `docs/LESSONS-RUNNING.md` "What a server start costs").

## Writing a case (full wording: `docs/LESSONS-CASES.md`)

Proof:
- **Prove the feature acted** (packets, blocks, distance, a chat line) before asserting that nothing bad happened, and
  see the case fail with the feature broken or on the old jar. A control case asserts that its disturbance acted too.
- A movement case asserts DISTANCE TRAVELED before where the player ended up, starts him square on to the thing under
  test, measures the crossing axis only, and names the block that stopped him.
- **The instrument is broken more often than the feature.** Have the mod re-read the world and say what it finds, keep a
  vanilla positive control in any entity scenario, and separate the probe's own mistakes from the mod's in the output. A
  coarse probe is not a measurement.
- An overlap check is a RECTANGLE INTERSECTION of every drawn box with every control's box, not "is A below B".
- Give every scenario its own coordinates: a feature that clicks a dungeon secret never clicks the same one twice, and
  that done-set survives a world rebuild. Use a row of levers and strafe past; do not write yaw into the packets being
  measured.
- A job that bans a behavior greps the whole testkit for checks that REQUIRE it (anyTurnOut, 'turning body', 'never
  turned'), proves those cases by the feature's own result, and lists every case of that feature.

Rows, SKIPs and cleanup:
- **Any mod, or none.** A class that drives killer560s-mod carries `@RequiresMod("killer560smod")` (without that mod:
  SKIP rows, never failures). A class without it is generic and must pass with `-NoMod` and with someone else's mod.
- Register a new class in `src/gametest/resources/fabric.mod.json`, or it runs NOTHING and the run still passes. A new
  UiSuite case also needs its name in one of UiSuite's case arrays (`UiCase.run` fails it otherwise). A LogicSuite case that
  needs a world is one line in the `inWorld` block, no list.
- Machine data is never assumed: ask `Machine` (`Machine.shotsDir(name)`, `Machine.logs(sub)`), and when it is missing
  call `Scenario.skipped(name, why)` and return.
- A cheat-only case is a SKIP row on a legit jar, never PASS and never a note + return: a Session case calls
  `c.skipLegit(why)`, a sim case opens with `if (!Mod.isCheat()) { Scenario.skipped(NAME, "..."); return; }`, and a name
  prefix in `Scenario.CHEAT_ONLY` is the shortcut. Another reason: `c.skipCase(why)`. Remove-for-2.0 cases:
  `s.register20(X::register)` / `UiCase.run20(...)`.
- Several cases in one class: each writes its own row and verdict (`Report.caseFinished` + `SuiteVerdict.finished`,
  `SuiteVerdict.failCase(name, ...)`), never one AssertionError at the end, which is filed under the LAST case started.
  Read a message's case prefix before blaming its row.
- Clean up in a `finally` (sim world closed, survival restored, changed settings back): a leftover costs the scenarios
  behind it. Aim with `lookAt`, not a fixed pitch from where the last case left him.
- **A case that fails in the group and passes alone is deterministic.** Read the group's first `[suite] FAILED` line and
  run it after its neighbors before calling it fixed. Green in the group and red alone is the same: it leans on something
  an earlier case left in the mod (a static field such as the tab list's puzzle count). Set it in the case, put it back.
- Set every setting and log the case depends on, and wait a tick after resetting one before starting the feature. A
  setting that may go: `ModUnderTest.setIfPresent`. A static counter carries over between cases: assert
  `> value at start`, not `> 0`.
- Not regressions: `35-combat-hopping-target` always fails (its upstream bot), 306-ui-smoke-commands fails on a
  `release=true` jar. Upstream 40, 41, 42 and 34 go green proving nothing.

Threads, waits and load:
- `ctx.runOnClient` WAITS for its task, so a task that needs more client ticks (opening a world) deadlocks the client:
  queue it with `mc.execute(...)` and poll. `server.submit(...).join()` from the test thread deadlocks as hard: use
  `server.execute(...)` into an `AtomicReference` and `ctx.waitFor`.
- A `c.waitUntil` predicate already runs on the client thread: no `c.onClient` in it. A `LogicCase.runOffClient` case
  waits with `ctx.waitTicks`, never `Thread.sleep`, and calls mod code that needs `Minecraft.getInstance()` through
  `ctx.runOnClient`.
- Never run slow mod work inside `c.onClient` / `computeOnClient`: run it on its own thread and tick the client
  meanwhile (`AuctionHouseCases.offClient`), or experimental GrimAC flags `BadPacketsR*`.
- **"Not busy" is not "finished".** `Scenario.simBuildCount(ctx)` before asking for a sim floor,
  `Scenario.awaitSimBuild(ctx, before)` after.
- **Load is the normal state.** Count client ticks and the client's own packets, never the server's clock or arrival
  order; "since the scene was set up", never "in the last 500 ms". A fixed wait after a client action is not a wait for
  the server: wait, bounded, for its event or line. When an exact count assumes no ping gap, read the mod's stall
  counter and retry or widen only when it moved.
- Do not wait out a production timer: assert the schedule the mod holds, then move it. Two presses of a key need a tick
  up and a tick down between them.
- A random outcome needs bounded retries, not "two different results in N runs".

Worlds, entities and commands:
- `fill`/`setblock` in chunks no player has loaded does nothing: `forceload add`, `sync`, fill, then tp onto it, never
  the fill under a falling player. Put him back where he stood before removing a floor.
- **An entity reads back only from a section the server ticks entities in**: wait for `level.isPositionEntityTicking`
  and the client's own block. Find a mob on the client by name or position; its `Tags` never arrive.
- **The first sim world a fresh client opens takes ~27 s to get its chunks**: wait for the client to stand on a block
  before switching an auto on or judging what it reads.
- On the client `mc.level.hasChunk` is always true; ask `mc.level.getChunkSource().hasChunk(cx, cz)`.
- Call `Scenario.ensureRoomDatabase(ctx)` before any sim `plan`/`generate`, and turn the auction scan off in every sim
  scenario (`ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled")`). Map cases that read
  Predictive Rooms clear `SimRoomState` first and wait for `SimRun.hasStarted()` and `HeldMap.emulated()`.
- The console runs commands at the world origin: `execute as @p at @s run tp @s ~ ~ ~`,
  `execute at @p run playsound ...`. `testkit fill` takes a bare block id; for states use
  `TestMap.command("fill ... block[state]")`.
- Build far into negative coordinates, with a real sidebar (`TestMap.skyblockSidebar`), for anything gated on NOT being
  in the boss room; anything gated on P3 needs him inside F7's boss coordinates (boss suite). A feature that wants a
  Hypixel address: `Scenario.labelServerAs`.

Packets, chat and logs:
- Start `PacketWatch` BEFORE switching the feature on, and keep its tick boundary at HEAD of `Minecraft#tick`. Read
  `PacketTrace` buckets after the run, not at END_CLIENT_TICK.
- Turn by `yaw + Mth.wrapDegrees(want - yaw)`, never to an absolute `atan2` yaw (AimModulo360).
- `ModChat.send` lines never reach `ChatWatch`: read them with `LogTap`. From the MAIN MENU they show nothing at all.
  Print with `System.out.println(String.format(...))`; `printf` does not reach the log.
- Two identical chat lines within 250 ms reach the mod once, and two slayer completions within 5 s count as one boss.
- Client commands: `ClientCommandInternals.getActiveDispatcher()` and `mc.player.connection.sendCommand(...)`. A catch
  that treats any exception as a pass hides a case that does nothing.
- "flagged" with no check named can be a server log line, not Grim: read it, and only a line that is provably not check
  output goes in `Scenario.FLAG_EXEMPT` (AGENTS.md 3). When GrimAC kicks or a case reads `mc.player` null, read
  build/testserver-console.log first.
- Prove a sound with `harness/SoundProbe.count("minecraft:<id>")` and a control sound after it. The relay in a test is
  `hx/FakeRelay`: close it. `ModPaths.config(name)` creates no folder: `Files.createDirectories(p.getParent())` before
  writing.
- `pattern-catalog.json` goes stale with the mod: regenerate it
  (`python -X utf8 tools/extract-patterns.py --mod-source <mod checkout>`) before reading a 350/351 failure as a mod
  bug, with `TESTKIT_MOD_SOURCE` at the checkout the jar came from.

Menu and HUD cases (`.claude/rules/cases-ui.md`):
- Click with `UiCase.clickWidget(screen, widget)`, never by computing a cursor point. Judge menu (Hx) clicks by
  `c.events("container.click")` only.
- Bookkeeping goes with the change: a new card needs a description (1060), a new client command a `SearchCommands` card
  or `NO_CARD` reason in the mod (306), a new or renamed row or tooltip its entry in `menu-layout-merged.json` (511,
  513), a new tab `MenuLayoutCases.NEW_LEAVES`, a new screen a place in the screen sweep (305, allow-screens.json), a
  new fixture its source line (351).
- Measure before asserting a layout: a wrap, a cut or a scrollbar needs text with `font.width(text) > width`. Read the
  numbers, not the verdict; the small test window (about 240 GUI units tall) is a feature.
- Mod screens are laid out at the mod's Auto Scale: take the scale from the open screen's own `width`, and add a pass
  where the factor is not 1.
- Pixels: diff against a no-draw frame of the same scene, count a pixel as changed only above a summed RGB delta (389
  uses > 30), and look at the PNGs. Glint, carets and the title panorama move by themselves; sample clear of tooltips.

Movement and click cases (`.claude/rules/cases-grim.md`):
- Warm the path with a plain place first, its look sent ticks before it (`Ap3RuntimeTests.plainPlaces`): a fresh
  server's first place can flag RotationPlace on every later one.
- Arrive on a floor the client may not have yet with `SimonSaysCases.arriveAt`, jump far with `Ap3RuntimeTests.jumpTo`,
  and leave the Simon Says device BEFORE `boss.ss.clear`.
- A harness click or dig needs the look first: turn toward the block, wait, then press the use key; a dig also swings
  (`McCompat.swingArm`).
- Close a container with `screen.onClose()`; `McCompat.setScreen(mc, null)` sends no close packet. Do not keep pressing
  W while a vanilla container is open.
- Judge a flag against the no-feature control: the harness LagSpike alone draws TimerLimit, a key right after an
  HxAbilities landing draws Simulation.
- A click that reaches the server between its teleport and his accept is discarded: require only the clicks with no
  teleport pending to be served. A same-tick attack case looks for `ServerboundPunchPacket` on 26.3,
  `ServerboundSwingPacket` on 26.2.
- In a same-tick case repeat his clicks at the held pace (every 4th tick; every 3rd in a Lever Aura attack case), not
  every 2nd, which starves the aura. Under lag Blink Charge holds its shot: keep his keys held until it goes. Close a
  `SameTick` before `stopSampling`.
- A new same-tick row: judge with `SameTick.judge` (or `st.check`, `SameTick.premise` for its own "the two met" assert)
  and register it as `c -> SameTickActs.tries(c, () -> row(c))`, the row building its own setup each run. A row that
  never met ends PREMISE (case setup, still red). `Expect.GAVE_WAY` is for a feature that rightly holds for his action.
- `HxAbilities` treats a carpet as SOLID, as the mod does (killer560, 2026-11-02): no passable carpets.

## What a clean run means

GrimAC is not Hypixel's Watchdog. A clean run means the traffic is not obviously impossible and survives a
well-known movement and interaction model. It is a useful lower bound, not a safety certificate, and it must
never be described as one. The numbers transfer between anticheats; the verdict does not.

- SIM FLOORS REPLAY (samefloor-1230): each floor a case plans is printed `[simfloor] case= seed= code=`; rerun it with
  `TESTKIT_SIMSEED=case=seed+seed` (`off` = the mod rolls). Recency memory is emptied before each seeded floor; a case
  that seeds SimFloorGen.RNG itself is left alone. Lanes and prove.py hand a red case its floor back by themselves.
  Floors look like Hypixel's since SimRealFloor; `TESTKIT_SIMLAYOUT=old` lays out the old way (a seed from an older jar, or
  a comparison with one), and a case that seeds the RNG itself always does.
