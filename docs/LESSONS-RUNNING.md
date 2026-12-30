# Running the testkit: full wording

Moved from CLAUDE.md on 2026-12-22 (testkit-claudemd-condense-1222). The short live form of each rule is in CLAUDE.md;
this file has the details, measurements, dates and quotes. When the two differ, CLAUDE.md is newer. An older rule that
a later one replaced says "Superseded", or "Since <job>" with what holds now.

## Machine configuration

- A new machine: follow README.md "Quick start" (`doctor.ps1`, `get-mod.ps1`, warm build, smoke). No configuration is
  required. Machine-specific values (jar snapshots, the mod checkout, Prism room captures, the monitor test windows go
  on, worktree roots) come from `testkit.properties` (committed, portable defaults) overridden by
  `testkit.local.properties` (gitignored, also read from the main checkout by a worktree) and `TESTKIT_*` variables;
  `doctor.ps1` prints the resolved values. **Never write a machine path into a tracked file**: scripts ask
  `tools/testkit-config.ps1`, the build asks its machine-config block, scenarios ask `dev.testkit.gametest.Machine`.

## Windows, sound, focus and the cursor

- Every test client starts MUTED: build.gradle writes every soundCategory to 0 before each run. Never raise the default,
  and pass -PtestVolume only when the user asks to hear one. Scenarios open a REAL Minecraft window on the user's
  desktop: bound every wait, say before a run that windows will open (2026-10-07; since 2026-11-15 run-scenario.ps1
  hides the window, see HIDDEN WINDOW below, so this is left for `-ShowWindow` and for a direct
  `./gradlew runClientGameTest`), and kill only processes you started (the scripts match clients by this checkout's
  path).
- A test client never takes OS focus and never holds his cursor (killer560, 2026-11-02: "my mouse is bugging out ... it
  keeps getting put in the game instances on the left monitor"). Fabric's gametest keeps the LOGICAL state (window
  "focused", mouse "grabbed") and cancels Minecraft's InputConstants grab, but the OS side still reached him: a passive
  probe saw the global ClipCursor rectangle equal to a running test client's window while the Claude app was in front.
  Causes: windows were shown activated (26.3 SDL flags 0x2020 = shown with SW_SHOW; 26.2 GLFW focus-on-show), so
  GLFW/SDL believed they had focus; then the mod's own native calls (FakeCursor's `McWindow.setCursorHidden` -> SDL
  relative mode / GLFW_CURSOR_DISABLED, Shorts' `McWindow.focus`) and Confine Mouse (user32 `ClipCursor`, gated on
  `isWindowActive()`, which the gametest forces TRUE) clipped and centered his cursor in the test window. Fix
  (`harness/OsInputGuard`, `MixinNoGrab*`): windows created NOT_FOCUSABLE + SDL activate hints 0 (26.3) / GLFW_FOCUSED
  and FOCUS_ON_SHOW false (26.2), WS_EX_NOACTIVATE set on the HWND, the mod's focus/setCursorHidden/restore and
  ConfineMouseFeature.tick cancelled, and every tick a clip inside our window is released. 1102-nograb proves it from
  the OS (foreground, focus, capture, clip). Never add a mod or testkit call that reaches the real cursor or focus
  without the guard covering it; `-PclientJvmArgs=-Dtestkit.osGrab=allow` turns the guard off for diagnosis only.
- HIDDEN WINDOW (hiddenwin-1115, killer560 2026-11-15: "make the minecraft windows displayless so your tests never even
  show up on a monitor"): run-scenario.ps1 passes `-PhiddenWindow=true` (system property `testkit.hiddenWindow`) BY
  DEFAULT; `-ShowWindow` or env `TESTKIT_SHOW_WINDOW=1` shows the window to watch a run. `MixinHiddenWindow` (one per
  version source set): 26.3 adds SDL_WINDOW_HIDDEN to the flags of `GpuBackend.createWindow` in `Window.createWindow`;
  26.2 skips the one `glfwShowWindow` in `Minecraft.<init>` (createGlfwWindow already sets GLFW_VISIBLE=0). Measured on
  both: EnumWindows shows every Minecraft window of a hidden client `IsWindowVisible=false` (a shown client has one
  visible), `Get-Process .MainWindowHandle` is 0, no taskbar button, and smoke + 511/513 + 1104-menu-pvstyle (same edge
  pixels as shown, so real pixels) + 1104-ui-themematch-audit + 63-ap3-session Grim cases pass identically on 26.3
  cheat, smoke on 26.2; frame counts per run match shown (no uncapped rendering), 95-perf-gate went OVER the same two
  totals shown and hidden (PC under load that day). The slot gate counts a hidden client by its command line.
  A hidden client gets no screen tile and nothing looks for its window (`-PtestWindow=off`).

## The mod jar, versions and gradle properties

- The default mod jar is the newest snapshot under `jarsDir` matching `modJarPattern`, never the mod's build/libs (it
  moves under a run). `-Minecraft` follows the jar's `fabric.mod.json` when not given. A server start takes 10-20 s
  ("What a server start costs" below; a scenario's join, arm and settle add ~15 s); `hx/Session` runs many cases on one
  start.
- `-Psuite=<name>` reads `suites.properties`.
- Never start two `run-sharded.ps1` at once: both use the same shard worktrees (`<shardsDir>/<mc>-1`...), and two
  started in the same second share one `build/sharded-<timestamp>` folder - on 2026-10-07 the menu run quietly died
  under the ui run.
- `-PseedConfig=<dir>` copies into the client's config after the wipe, `-PseedRun=<dir>` into its whole game folder
  (`shaderpacks/`, `resourcepacks/`, `config/`). Every run points
  `prismaccountswitcher.accountsFile` at an empty fixture, `prismaccountswitcher.universalProxyFile` into build/ (the
  real one is Prism's shared file every instance reads) and passes `killer560.net.offline=true` and
  `killer560.test.noExternalOpen=true` (opt out: `-PnetOnline`, `-PallowExternalOpen`, or `-PnoQuiet` for all, which
  also stops Session applying `mod/Quiet`). `-PnetOverride=svc=url;...` points mod services at fakes.
- Reports land in `build/testkit-report/` (summary.md/json, cases/, screens/, coverage.md). WP1 foundation and every
  API: `docs/wp/wp1-foundation.md`; change requests to frozen files go in `docs/requests/`.
- `-PextraMods` adds every jar it names (or every jar in a folder) to `fabric.addMods`, skipping `fabric-api*` (the
  testkit runs its own) and any jar with the mod under test's file name. 306 leaves out command roots another mod
  registered (Flashback's `/flashback`). Give it a path with no spaces or brackets: `run-scenario.ps1` hands gradle its
  arguments through `Start-Process -ArgumentList`, which does not quote them. The stand-in
  classes that carry another mod's class names are left out of such a run, so `1202-logic-interopcheck` fails in it.
  With Sodium in the run `takeScreenshot` gives the last frame the game drew (`MixinGametestScreenshot`): wait 2 ticks
  after a change. A shader pack run is Sodium, Iris and Mod Menu with `-PseedRun=<dir>` holding `shaderpacks/<pack>.zip`
  and `config/iris.properties` (`shaderPack=<pack>.zip`, `enableShaders=true`): `100-hx-session:,1223-esp-shaderpack`.
- An injector into a method that another mod replaces (overwrite, or an override merged by its mixin) needs a mixin
  priority ABOVE that mod's: at the same priority Mixin refuses it, a crash in a required config and a silent loss in the
  others. `1104-mixin-applied` checks ours against `testkit-logic/replaced-methods.tsv` without those mods in the run.
- Versions from `gradle.properties`: Minecraft 26.3 (the main version since 2026-11-01; 26.2 the second, 26.1.2
  dropped), GrimAC pinned to the `2.3.74` release (was the alpha `2.3.74-8eb5f28` until 2026-11-01, which stops at
  `<26.3`) downloaded from Modrinth once into the Gradle user home (`caches/testkit-grim/`, shared by every checkout and
  worktree), `cloud_version=2.0.0-beta.17`, sqlite-jdbc for Grim's violation store. Java 25.
- The mod arrives via Fabric Loader's `fabric.addMods` (`-PmodUnderTest`). `modLocalRuntime` does not exist in this Loom
  version, and a jar dropped in the run directory's `mods/` is deleted because the client gametest API rebuilds that
  directory every run.
- A test client loads the mod jar straight from the `-ModUnderTest` path (fabric.addMods), lazily: overwriting that jar
  while the client runs crashed it ("ZipFile invalid LOC header", campaign-blink-1027). Give every build its own folder.
- **Pass `-PmodUnderTest` a literal `C:/...` path.** In Git Bash, `$(cygpath -m "$(ls ...)")` around a long scratchpad
  path came back empty twice (2026-10-04, 2026-10-05) and the run died at configuration with "modUnderTest not found:
  \\", before any test ran. Write the path out.
- The testkit's own `fabric.mod.json` files (src/main, src/testmod) carry a minecraft range too: after the 26.3 build
  compiled, the first 26.3 client died in Fabric Loader ("Mod 'Anticheat Test Kit' requires ... <26.3", 2026-11-01), and
  that refused client's java.exe stayed alive (loader error window) until its PID was killed. Widen both ranges with a
  version move (now `>=26.2 <26.4`).

## Ports

- In the order the rules came: the pick (tkdebt-1101), the registry (portfix-1105), the move right before the launch
  (lanedoctor-1115). All three are in force.
- `-Pport=N` patches run/testserver/server.properties (pinned for the checkout: `run/testserver/port-pinned.txt`) and
  puts the Hx bridge on N+5 and an HTTP fake on N+6; concurrency needs separate checkouts (Gradle locks the project
  dir). Without `-Pport` the port is PICKED each run (tkdebt-1101): the main checkout prefers 25565, a worktree 26000 +
  10 * (hash of its path % 90), and a port whose N, N+5 or N+6 is taken moves up by 10, so two checkouts never default
  onto one port (the build prints the choice).
- Port clash (portfix-1105): a checkout copied WITH run/testserver/server.properties but no
  port-auto.txt/port-pinned.txt kept that port unchecked, so tk-fairygold-x/powdergrind/timerlag shared 26790 with
  tk-ship4-x and tk-pvstyle/iw1027/menufix2/nmflake 26560 with tk-ship4-1104-m1; every Blink case failed "server exited
  with code 0 before it was ready". Fix: build.gradle keeps every checkout's port in
  `killer560s-mod-logs/testkit-ports.txt` (`port<TAB>path`, written under `testkit-ports.lock`; paths that no longer
  exist drop out). A carried-over port is kept only if free now (or already ours) and not owned by another living
  checkout; otherwise a new one is picked from the path-hash order, skipping registry ports. Two checkouts never hold
  one port even when no server runs. After copying a checkout nothing else is needed; delete a checkout and its port
  frees on the next run anywhere.
- lanedoctor-1115 (2026-11-15): the port registry still let two checkouts take one port within a minute
  (tk-lane-nofingerprint-1115-15 and -4 both on 26500, 17:37; the registry later lacked -15), so a whole run's sessions
  failed "exited with code 0 before it was ready" (FAILED TO BIND; the hint missed it because the last 25 lines were the
  crash-report stack). TestServer.start now moves a taken port right before the launch and retries a bind failure on a
  new registered port (server.properties, the server's -Dtestkit.hx.port and the client's testkit.hx.port move
  together).
- The root cause of the clash: train.py never removed its run-pool checkouts (1946 tk-lane-* dirs, all still
  registered), so all 90 slots of 26000-26899 were owned and build.gradle fell back to `base`, another living checkout's
  port, overwriting its registry line. build.gradle now tries overflow slots 26900-29990 first, and TestServer's move
  falls back to any port free right now (prune: km-scripts/prune-lanes-lanedoctor.py). Report
  killer560s-mod-logs/lanedoctor-1115.md.
- A session's SECOND server start rebuilds the command from the launch spec, which still holds the old bridge port: the
  first test of the port move had the server on the moved port and its Hx bridge back on the old one ("could not reach
  the Hx bridge"); every start now points -Dtestkit.hx.port at server.properties' port + 5. (lanedoctor-1115)
- **A port someone else holds** (a clip recorder, another server) on N, N+5 or N+6 kills that run in odd places: on one
  machine `-Port 26900` put the Hx bridge on a recorder's 26905 and the menu session died with MalformedJsonException at
  Hx.connect. `doctor.ps1 -Port N` lists every listener between 25500 and 27000 with its process.

## Starting a run from Bash or PowerShell, and its log

- The form the run scripts in km-scripts use from Bash today (checked 2026-12-22): `powershell -NoProfile
  -ExecutionPolicy Bypass -File ./run-scenario.ps1 -Scenario "<parts>" -TimeoutSeconds <n> -Minecraft 26.3 -ModUnderTest
  C:/<path>.jar < /dev/null > <log> 2>&1`.
- Superseded by that form: launching run-scenario.ps1 through `powershell -NoProfile -File ...` from the Bash tool
  produced an empty log and no run (2026-11-02), the same script started from the PowerShell tool ran, and the rule was
  to use the PowerShell tool. Still true: `-File` also passes `-Extra "a","b"` as ONE string, so pass extra -P arguments
  as one delimited string the script splits.
- `powershell -File script.ps1 -Extra a b` binds only `a` to a `string[]` parameter; parallel-suite.ps1 launches its
  children with `-Command` and single-quoted values instead. `-File ... -Extra "-PtestVolume=0","-PsolveRepeat=3"` is no
  better: it arrives as one string, so the volume flag is lost and the client played sound (2026-10-06). Call the script
  from PowerShell itself with `-Extra @("-PtestVolume=0", ...)`, and check the run prints "Test client volume set to 0".
- `run-sharded.ps1 ... | Out-File x.txt` (and `run-scenario.ps1`, 2026-10-20) leaves x.txt EMPTY: the script prints with
  Write-Host, which a pipeline does not carry; redirect the whole `powershell` process's stdout from Bash instead. An
  `until grep -q "merged report" x.txt` wait then never ends; eight such loops were found still running on 2026-10-06.
  Read `build/sharded-<timestamp>/summary.md`, or the background task's own output file. Do not poll `run-sharded.log`
  either: a grep holding it open made the script's log write throw and the run killed its own shards (2026-10-07; the
  write now retries, but wait on the background task instead).
- `run-scenario.ps1 ... *>&1 | Out-File log` holds only the script's own lines: gradle and the client are started with
  `Start-Process -NoNewWindow`, so their output (and a gametest COMPILE ERROR) goes to the calling console, not the log;
  a compile failure reads as "Run finished with exit code 1" and nothing else (termismss-1102). Compile first with
  `./gradlew compileGametestJava -PmodUnderTest=<jar>`, and read `build/testkit-report/summary.md` for results. From Git
  Bash, pass Windows paths (`cygpath -w`) to `Out-File` and `-ModUnderTest`: a `/c/...` path makes Out-File fail
  silently.
- `powershell run-scenario.ps1 ... | tr -d '\r' > log` from Bash never returns when the freeze watcher closes a client
  at startup: the run's orphan test server inherited the pipe, so `tr` waits for an EOF that never comes and a queue
  script stalls for hours (ship1101e, 2026-11-02, twice; the log stops at exactly 64 KB, tr's buffer). Write the output
  straight to the file (`> log 2>&1`), and after any FROZEN run kill that checkout's `runTestServer` java before the
  next one. Since tkdebt-1101 run-scenario.ps1 ends that leftover server itself when the next run starts in the
  checkout.
- Four `run-scenario.ps1` runs started from one PowerShell script with `Start-Job` (three in brand-new worktrees) all
  ended "TIMED OUT after 240 s" with no client started (mapfail-1104). The same four ran fine after
  `./gradlew compileGametestJava` in each new worktree, each started as its own PowerShell tool background command with
  `-TimeoutSeconds 900`. Which change fixed it was not isolated, so for a parallel load check do all three.
- From Bash, a `sed` replacement containing `\U` upper-cases the rest; write PowerShell run scripts with Write/Edit.
- A `python3 - <<'EOF'` heredoc with nothing in it hangs the Bash tool (python3.exe waits on stdin); use Write for
  scripts.
- From PowerShell call bash by full path (`C:\Program Files\Git\bin\bash.exe`): plain `bash` is not on its PATH, so a
  clientslot.sh call in a .ps1 silently did nothing.

## Choosing cases with -Scenario

- A filter part is a substring of the case names. To run only some cases of a Session suite, the filter needs a part
  that CONTAINS the session's name but is not in the case names (it selects the session without selecting all of its
  cases), plus the case parts (Session.selection/caseSelected). In use: `-Pscenario=200-menu-session:,226-menu`;
  `-Scenario "1101-luck,100-hx-session:"`; `-Scenario "200-menu-session:,1101-menu-,2790-"` (menu Session cases:
  2790-2796 flip, 1101-menu-*, 1018-*); `-Scenario "500-boss-session:,1102-boss-maxorcrys,1017-sim-quiz-timing"`
  (SimBossTests / SimQuizCooldownTests cases).
- Without the session part the filter quietly runs nothing of the session: `-Scenario 1101-luck` alone selects no
  session and the run "passes" with 0 cases (doc-rng-1101); menu cases reported "2 passed" (ship1101e, 2026-11-02);
  1102-boss-maxorcrys and 1017-sim-quiz-timing named alone report 0 passed and a vacuous pass. Read the [STDOUT] PASS
  line in build/run/clientGameTest/logs/latest.log (timerlag-1103, 2026-11-03).
- The bare session name runs the WHOLE session: adding `100-hx-session` to `-Scenario` runs every hx case, 20+ minutes,
  and it hung past a 1500 s deadline on unrelated cases (2026-11-03). Name only the hx cases wanted:
  `-Scenario "100-hx-session+,1102-hx-goldor-tick,..."` (`+` and `:` work alike: the part contains the name but is not
  contained in it); the 1102-logic-* cases run from their own names.
- lanedoctor-1115 (2026-11-15): a scenario part naming a session BARE ("500-boss-session" without the colon) runs the
  WHOLE session; train.py's rechecks did that for failed sessions and hung (fix: km-scripts/train-lanedoctor.patch).
- A MenuSuite case (`menu/*Cases`, names like `1853-menu-...`) does NOT run from `-Scenario 1853-menu-...`: that filter
  reaches no session and reports only unrelated SKIP rows (2026-11-01). Superseded by the session part above:
  `-Scenario "-menu-"` with the environment variable `TESTKIT_MENU_ONLY=1853-menu-swap,...` (MenuSuite.selected) to pick
  the cases. It still works, but that filter also runs the whole `*-ui-menu-*` UI group (~1 min); its 511-ui-menu-layout
  (AutoSprintTab) and 513-ui-menu-tooltips failed on mod main b01a1be7 itself (2026-11-02), not on any branch's change.
  A long menu run needs `-TimeoutSeconds` (default 240 s killed a 15-case run mid-way).
- `-Scenario "-sound-"` also ran 1021-theme-sound-import and three 102x blink/iw rows (a filter part is a substring):
  name cases `1102-sound`.
- `1101-map-seethrough` is selected by the filter `1101-map-prerun` (its own name runs nothing); 6/6 pass in 7-16 s on a
  quiet PC, the freeze-watcher kill came from the ~33 s loaded run: set TESTKIT_HUNG_SECONDS=120 on a loaded PC rather
  than loosen the watcher.

## Deadlines (-TimeoutSeconds)

- A full `-ui-` run needs `-TimeoutSeconds 5400`: run-scenario.ps1's default 240 s deadline ends it after ~16 cases
  ("TIMED OUT after 240 s"), and the suite is ~560 cases / 48 min on one client with no hang (uihang-1104, 2026-11-05;
  385 pass, 2 real fails fixed: 704 called the removed PetWheelScreen.pageCount, 1060 two card blurbs the menu cut).
- Superseded by it: `run-suite.ps1 -Suite ui` needs `-TimeoutSeconds 3600`, from when the UI suite took ~27 min on 26.3
  (2026-11-01). Its default 1200 s deadline is shorter than the suite, and its "Deadline passed - the run is hung"
  killed a healthy run at about case 897 with no report (both versions at once).
- The ZPEW campaign (`1027-zpew`) takes well over 40 minutes per version under load: a 2400 s deadline cut 26.2 off at
  1027-zpewc-sources with no report. Give it `-TimeoutSeconds 9000`.
- The ZPEW campaign (`1027-zpewc-,1025-zpew-,1027-zpew-worksfor,1027-zpewmt-,1027-zpewlk-,1102-zpew-ecancel`, 39 cases)
  takes well over an hour on a loaded machine (~1.6 min a case), longer than a 3600 s deadline: split it in two runs
  (zpewc/1025/worksfor, then zpewmt/zpewlk/ecancel). With nine clients up, clients froze at world changes and the
  watcher closed them, leaving the checkout's server on its port (zpew2-1101, 2026-11-02); kill
  `<checkout>\build\loom-cache\argFiles\runTestServer` java before the next entry. Since tkdebt-1101 run-scenario.ps1
  ends that leftover server itself when the next run starts in the checkout.
- `1026-blink-` on 26.2 needs about 45 min alone (and `1026-blink-both` "(b) did not act", bank 13 of 20, is a load
  flake that passes alone): give it -Timeout 6000, not 2400.

## One run per checkout, and what a killed run leaves behind

- Never start a second `run-scenario.ps1` in a checkout whose queue is between or inside runs: at its start the script
  kills that checkout's "leftover" client and server, which is the other run's live ones ("Killing a leftover test
  client", ship-1102h 2026-11-02 killed a ZPEW half mid-run). One queue per checkout; make another detached worktree for
  a rerun.
- Never start two run-scenario runs at once in one tk checkout: 3 of 5 parallel runs died 'BUILD FAILED' with no
  summary. (artestfix-1115)
- Two runs must never share one checkout (run5's k2 and m4 both died NOT RUN). (ap3grp2-1110)
- run-scenario.ps1 cleans up after itself today (read in the script 2026-12-22): it ends this checkout's leftover client
  and server at its start, and the whole tree of its run after a freeze, a hang or the deadline. Since tkspeed3-1223 a
  server also ends by itself when its client does, however that went (`ClientWatch`). The next three entries are from
  before that.
- A run the freeze watcher closes ("FROZEN - the client was closed automatically") while the Test thread waits in
  `TestServer.start` (a slow dedicated-server start under load, not a hang) leaves that run's dedicated test server
  running: the next run on the same port then fails with "Anticheat test server exited with code 0 before it was ready"
  (its log: FAILED TO BIND TO PORT). After a FROZEN run, find java.exe processes of that checkout without
  `fabric.dli.env=client` and stop them before the next run (simmobs2-1101, 2026-11-02, three in one checkout).
- When the freeze watcher closes a client frozen at startup, that run's test server can stay up holding the port (and
  its logs): the next run in that checkout fails "Anticheat test server exited ... before it was ready" (FAILED TO
  BIND). Find the java.exe with `fabric.dli.env=server` and that checkout's path, kill it, rerun (2026-10-26,
  tk-blink-rework-c). Since tkdebt-1101 run-scenario.ps1 does that itself (at the start, after a freeze kill and at the
  end), and a run without -Pport moves off a taken port. Under load a server JVM can take 25+ s to boot, the client
  window reads "Not Responding" while the test thread waits for it, and the watcher kills the client mid-run with the
  server left behind the same way (2026-10-27, ship2 tk-ship2-1027-e).
- Killing a queue script mid-run (or its client) can leave that checkout's test server running; the next server's GrimAC
  then waits ~14 s for the old datastore lease ("persistent storage UUID ... is owned by startupId ...") and the freeze
  watcher closes every client at startup (campaign-blink-1027). Kill the orphan `runTestServer` java of that checkout
  (match the checkout name in the command line; `[\/]` patterns missed it) before rerunning. A freeze-killed client
  leaves its server holding the port too: the next run on that `-Port` fails "Anticheat test server exited with code 0
  before it was ready" (FAILED TO BIND TO PORT in run/testserver/logs/latest.log) - kill the orphan or pick another port
  (doc-rng-1101).
- **Checkout markers need a trailing slash.** The scripts found "our" client by the path prefix
  `.../killer560s-mod-testkit`, which is also the start of every sibling checkout (-pzA, -pzB, -wt/N), so one checkout's
  run moved or killed another's client (pzB's placer moved pzA's window, 2026-10-04). Both scripts now anchor the root
  with `/` and require `fabric.dli.env=client`. Older checkouts still carry the old placer.
- `conhost --headless` ends every program in its console as soon as its input pipe closes (EOF, a NUL stdin, or Java collecting an unread `Process`).
  The window mover died that way in most direct `gradlew` runs and the client stayed on the main monitor (testwindow-place-1227, 2026-12-27). Start anything that
  must outlive its caller from a first process the caller waits for, with `CreateNoWindow`. run-scenario.ps1 windows are hidden unless `-ShowWindow`.
- The gametest client is **java.exe**, not javaw.exe; matching javaw only left the freeze watcher and deadline cleanup
  working on an empty set while reporting success. The scripts match both, on the testkit path (see checkout markers).
- A checkout's `run/testserver/world` written by a 26.3 server will not load on 26.2 ("IllegalStateException: Overworld
  settings missing"): the 26.2 server exits, the client reads FROZEN and the server JVM can be left holding the port.
  Before a 26.2 run in a checkout that ran 26.3, move `world` aside (doc-routes-1101, 2026-11-01).
- A power loss (2026-10-27 blue screen) zeroed `run/testserver/banned-ips.json`, `banned-players.json` and `ops.json` in
  a checkout whose server was running: every later server start died with gson "Expected a JsonArray" and the client
  read as FROZEN. After a crash, check those files parse and write `[]` into any that do not.
- `build/run/clientGameTest` (crash reports included) is rebuilt by the next run. Copy `crash-reports/` out first.

## Freezes, hangs and the watchdogs

- A RUN THAT GOES AT HALF SPEED AFTER TEN MINUTES (afk10fps-flake-1223, 2026-12-23): the game draws 30 frames a second after
  a minute without input, 10 after ten minutes and 10 in a minimized window, and Fabric's gametest runs at most one tick a
  frame, so a client got 10 ticks a second ("Can't keep up ... 301 ticks behind" every 30 s from the integrated server).
  `MixinFramerateLimitTracker` lifts these limits for test clients; `IdleLimit.on` brings them back for a case that is
  about them. `1223-logic-idle-speed` guards it, `1223-idle-tenminutes` (13 min, only when named) shows it on real time.
- A hung client blocked run-scenario.ps1's whole watch loop (no deadline, no freeze kill): `Sync-SlotWindow`'s plain
  `SetWindowPos` WAITS for the window's own thread, so the first tile move after the client hung never returned
  (goldfix-1104: a suspended client sat 22 min past a 2 min watchdog until the backstop; the likely cause of
  gate-1104c's two-hour 26.2 hang at the title screen). It now passes SWP_ASYNCWINDOWPOS. Never make a synchronous
  window call on a test client's window. Since goldfix-1104 the deadline, the freeze kill and the no-progress watchdog
  (`-ProgressMinutes`, default 20, env `TESTKIT_PROGRESS_MINUTES`, 0 = off; progress = a `[Test thread/` or gametest-api
  line in build/run/clientGameTest/logs/latest.log, never supporters/relay/catalog lines; starthang-1120: a client with
  NO such line `TESTKIT_START_MINUTES` after it appeared (default 4, 0 = off; healthy boots take 30-104 s, measured on
  305 logs) is ended and the run launched once more inside the same slot, logging "start stall after N min ...,
  relaunching once"; a second start stall ends as the same "run hung" FAIL) end the WHOLE tree (by parent pid plus this
  checkout's clients and servers, taskkill /T /F; today it lists the tree itself and ends each pid with /F and no /T,
  because taskkill's own walk trusts reused parent pids, and only the backstop still uses /T); a hang exits 5 (timeout 2)
  and writes a FAIL "hung" row into summary.md; a hidden backstop kills the tree 3 min after the deadline if the script
  itself is stuck, and jcmd gets 20 s. Force a hang to test it with killer560s-mod-logs/goldfix-suspend.ps1
  (NtSuspendProcess on the client) and `TESTKIT_HUNG_POLLS=100000` so the freeze watcher does not take it first.
- lanedoctor-1115 (2026-11-15): 37 of 44 NOTRUN lane runs were clients killed FROZEN at gametest STARTUP: the Test
  thread had 0 ms CPU, parked in ThreadingImpl.enterPhase (Phaser), the render thread in Minecraft.postRunTasks
  (Semaphore). run-scenario.ps1 relaunches such a run once in the same slot when the client log has no [Test thread/
  line (TESTKIT_STARTUP_RETRY).
- A client can sit at the title screen for an hour with no test output: the gametest Test thread parked in
  `ThreadingImpl.enterPhase` (Phaser) and the Render thread in `Minecraft.postRunTasks` (Semaphore), a startup deadlock
  the freeze watcher did not catch with TESTKIT_HUNG_POLLS=60 (ship1101e zpew 26.3, 2026-11-02). If a run's client log
  has no `[STDOUT]` line a few minutes after "Room library", jstack it; on that pair kill the client's PID and rerun.
  Since lanedoctor-1115 and starthang-1120 the script relaunches such a run once by itself.
- A test that throws with its sim world open no longer hangs the run (flake-simfail-hang-1226): the runner leaves the
  integrated server with `disconnectWithSavingScreen`. Close an integrated world from a test only with that call (or
  `disconnectFromWorld`): Fabric defers the two-argument `disconnect` behind a `runOnClient` task, while
  `disconnectWithProgressScreen` goes past it, waits for the server inside the task and deadlocks against it parked in
  the gametest `postRunTasks` ("Test client has stopped responding", everything after it lost until the watchdog).
  `mc.execute` from inside `runOnClient` runs inline on the render thread and defers nothing.
- A UI run can pass every case and then hang closing its singleplayer world: Render thread in `IntegratedServer.halt` ->
  `executeBlocking` (from the gametest's deferDisconnect), Server thread parked in the gametest
  `ThreadingImpl.enterPhase` Phaser; the run log only says "Test client has stopped responding - watching it" and no
  summary.md is written (leapmenu-1102, 26.2, 15 of 15 PASS lines in the client log at 20:00, still hung at 20:21). It
  happened on 2 of 3 runs of that filter on 26.2 (none of 3 on 26.3); the run after a killed one in the same checkout
  then FROZE at startup twice, and a fresh rerun passed. jstack it, kill only the client PID; the PASS lines and
  build/testkit-report/cases/*.log are the evidence.

## Joins and server starts that fail

- A FIRST JOIN THAT FAILS IS NOT NORMAL ANY MORE (tkspeed2-1223, 2026-12-23): Fabric API closes every login on a dedicated
  server without a word until all SERVER_STARTED listeners have run, and vanilla prints "Done" up to two seconds before
  that. The kit connected at "Done", so 278 of 462 first joins in the lanes' logs failed and were tried again.
  `TestServer.start` now waits for the companion mod's `[testkit] taking players`, printed in the server's first tick.
  `Scenario.connect` still tries again, but a `join 1 failed` line in a log is worth a look now.
- "could not reach localhost:N ... Failed to connect to the server" on every join, with the server up and the port free,
  was the mod's Proxy Client sending the join through killer560's REAL universal proxy (Prism's shared
  `prismaccountswitcher/universal-proxy.json`, on since 16:06 on 2026-10-15). build.gradle points
  `prismaccountswitcher.universalProxyFile` at a fixture; a jar older than mod 6c09a491 ignores it and cannot join while
  his universal proxy is on. Join failures now print the DisconnectedScreen reason (`Scenario.describeScreen`).
- TEST SERVER LOGIN NEVER WAITS ON THE INTERNET (tkpubkey-1130, 2026-11-30): the 26.3 dedicated server fetches the
  Minecraft Services public keys through authlib discovery (discovery.minecraftservices.com, then
  api.minecraftservices.com/publickeys) at login even with online-mode=false; four checkouts' fetches hung at 01:07 and
  their clients never joined (grep run/testserver/logs/debug.log for `publickeys|public key|logged in`). build.gradle
  now gives the server `-Dminecraft.api.discovery.host=http://127.0.0.1:<server port + 6>/mcs-discovery` (nothing
  listens there outside a case, so the fetch is refused at once). `-PtestServerJvmArgs="-Dx=y@@-Dz=w"` adds server JVM
  flags (separate with @@: a space is split by run-scenario.ps1's Start-Process and only the first flag arrived, which
  is why the first two proofs showed nothing); the proof of the fix gives that JVM `-Dhttps.proxyHost/-Dhttp.proxyHost`
  (and Port) at a local socket that accepts and never answers, plus
  `-Dminecraft.api.discovery.host=https://discovery.minecraftservices.com/minecraft/client` (a value given there
  replaces the default), so the real fetch hangs like the 01:07 failures; `-Djdk.net.hosts.file` is NOT honored by
  authlib's HttpURLConnection path (tried, base still joined). No system network change.

## What a server start costs (tkspeed2-1223, 2026-12-23)

- 124 past starts took a median of 19 s from launch to "Done", every tenth one over 37 s. Old and new start in turn on the
  same busy machine, 5 rounds, medians: launch until players are taken 28.6 s -> 18.2 s, 85 -> 25 CPU seconds; on a calm
  one 23 s -> 13 s. What was cut, all of it in `src/testmod` or the launch spec:
  - `MixinCrashReport`: vanilla writes a crash report at every start to have its classes ready, 2 s of asking Windows about
    the hardware. The client skips it too.
  - `MixinServerLevel`: the places of all 128 strongholds, worked out although structures are off. With structures on, and
    for whoever asks (`/locate`), nothing changed.
  - `EarlyClasses`: some ten thousand classes, loaded one after another by the main thread. Three helper threads load them
    ahead of it from `testkit-boot-classes.txt`, all but the 250 with mixins, which load first and alone.
    `-PtestServerJvmArgs=-Dtestkit.earlyClasses=false` turns it off.
  - `-XX:TieredStopAtLevel=1`: the optimizing compiler took some 45 CPU seconds of every start. A case that needs the
    server's code at full speed gives `-PtestServerJvmArgs=-XX:TieredStopAtLevel=4`. The price: the chunks of a first arena
    far from the spawn take 5 to 15 s instead of 2 to 6 (one `Can't keep up!` before the case starts), so `TestServer.sync`
    never gives up before a minute, whatever limit it is given.
  - The chunks around the spawn are asked for when the server has started, not when the client joins.
- The first server of a run boots beside the client, not after it, when the filter is sure to need one: it names a session or
  `00-smoke`, or is empty (`TestServer.startEarly`, a preLaunch entrypoint; tkspeed3-1223). It loads everything and holds
  before its first tick until the first console line (`-Dtestkit.hold=true`, `MixinHoldFirstTick`), which `TestServer.start`
  writes. So clock, world and GrimAC are those of a server started for the case, however long it stood there. The log says
  `test server ready on ..., started with the client`. A dead one, or a case with a saved world, gets a normal start.
- A join is over when the world is there, not a fixed 2 s after the login (`Scenario.awaitWorld`, tkspeed3-1223): the client
  has reported itself loaded (before that the server ignores its moves, clicks and attacks, so a case that starts early
  loses its first input) and closed the loading screen, every chunk in view has come (waited for at most 40 ticks), the
  server has answered a console line written after that, and 5 ticks have passed. A client that does not get there in
  60 s fails with the screen it stands on instead of going into the case half loaded.
- A case that changes nothing on its server but its own player and boxes of air it fills (`testkit fill`) ends with
  `server.leaveUp()`: the next case's `TestServer.start` then takes that server, with the boxes empty again and the player
  forgotten (`test server ready on ..., the last case's`), and saves a start. `00-smoke` and the join captures do.
- A stale class list only costs speed (the log says `N of M listed classes loaded early`). To write it again after a new
  Minecraft, GrimAC or Fabric API: one case with `-PtestServerJvmArgs="-Dtestkit.earlyClasses=false@@-Xlog:class+load:file=classes.log"`,
  then `sed -nE '/ dev\.testkit\.server\.EarlyClasses /,$ s/^.* ([A-Za-z0-9_.$]+) source: (file|jar):.*/\1/p'
  run/testserver/classes.log | grep -Ev '^(com\.llamalad7|org\.spongepowered|org\.objectweb)\.' >
  src/testmod/resources/testkit-boot-classes.txt`.
- Never let a helper thread load a class with mixins. Mixin loads further classes while it holds the one lock every class
  load needs; a second thread that is loading the same class waits for that lock, and the start stands still for good. With
  mixin classes on the helpers 1 start in 41 hung (on `sun.misc.Unsafe`, wanted by MixinExtras and by netty at once), and 4
  in 6 while the three packages above were in the list too.
- After a change to `EarlyClasses` or the list, prove it instead of counting starts: give the server
  `-Xlog:class+load+cause=info:file=cause.log` and `-XX:LogClassLoadingCauseFor=*` (150 MB, a Java stack for every load).
  From the first load by a `testkit-classes-` thread on, no listed class may have a `MixinTransformer` frame in its stack.
  For a start that stands still, `jstack` the server: it names the deadlock.

## What a base run costs (fullusage-tkspeed-1225, 2026-12-25)

- Every ship lane runs smoke, all logic cases and the menu cases first, some 150 times a day: one second there is two and a
  half client minutes a day. Rank the cases of a few lane logs by time before adding one that waits or searches.
- A logic case that only waits for other processes goes into `LogicCase.ahead` at the start of the suite as well: it runs
  beside the others, and its place in the list takes what it checked.
- A search with a planner of its own runs side by side (`WaterOneFlow1222LogicTests.sideBySide`), and ends after a count of
  steps near what the feature's own search time gives, not eight times that.

## GrimAC's experimental checks, and long sessions

- GrimAC's experimental checks (MultiInteractA/B and others) are OFF in every checkout's gitignored
  `run/testserver/config/GrimAC/config.yml`. To run a set with them on, give it its own checkout and, before its first
  run, write that file with `experimental-checks: true` (a copy of another checkout's with the line changed works;
  GrimAC keeps it). Prove it took: 1027-aafast-twoframes then records MultiInteractA/B (ship3-1027, tk-ship3-1027-x).
  The mod owner wants every new setting tested this way at its highest value (2026-10-27). In a NEW worktree the file
  does not exist yet: `mkdir -p run/testserver/config/GrimAC` and copy a config.yml with the line in before the first
  run; GrimAC keeps it (gridexp-1102). An experimental check's name carries a `*` in the verbose line (`MultiBreak*`).
- GrimAC experimental checks flag Auto Routes, AP3 and the breaker on every jar since at least ship-1101d (2026-11-02,
  26.3 and 26.2, same cases on the ship-1101d control): MultiBreak* (breaker), PacketOrderE* / DuplicateRotPlace*
  (mimic, breakerwarp), RotationBreak* (26.2 boom), BadPacketsH* (AP3 boom) and BadPacketsV* (AP3 shot). Compare against
  a control jar before blaming a branch. Reports in killer560s-mod-logs/ship1101e-*-report. On a 26.3 LEGIT jar,
  501/502-boss-ss also fail on DuplicateRotPlace* (x1 / x2-x3, the case's own hand clicks) on main 5c125680d and
  posmsgleap-1102 alike (2026-11-02, killer560s-mod-logs/posmsgleap-run-ss-*.log); 503 passes. Not a branch regression.
  Since mod gridexp-1102 the 62-argrim cases are silent on these checks on 26.3 and 26.2 (docs/argrim.md).
- A client session that passes about 9.5 minutes OFTEN draws a steady experimental GrimAC `NegativeTimer* -1.3 s` (20
  lines a second while the scenario runs), in whatever scenario is going at that point. 2026-11-02: all six fairy island
  sessions did, 9.5 to 10.1 minutes from the first join; one 29-minute fairy suite did too, at 9.6 minutes in
  1017-fairy-turning. Other 29-minute suites did not. It happened on 26.3 and 26.2 and on jars m10-m14, whether that was
  the 7th or the 8th scenario. It is the harness, not the mod; the cause is not known. For an experimental-checks
  verdict, keep a session under about 9 minutes (five island runs, seven arrival scenarios), or rerun the scenario that
  drew it in a fresh short session.

## Reading a result

- A scenario class missing from `src/gametest/resources/fabric.mod.json` (AGENTS.md says to register it) runs NOTHING
  and the report shows only the unrelated SKIP rows with "none failed" - a vacuous pass (2026-11-01). Check the case's
  own row is in summary.md. Scenario `System.out` lines land in build/run/clientGameTest/logs/latest.log as [STDOUT].
- A scenario that only calls `Scenario.skip` writes no report row of its own; `SuiteVerdict` gives it a RAN row (under
  "other") when its class ends. RAN is not PASS: read its `[name] PASS` line in the log.

## The client-slot gate and branches

- Staging gates never use KM_SHIP (coopsim-m1110, 2026-11-10): only the release ship's gate does; a staging gate that
  exported KM_SHIP=1 and KM_CLIENT_CAP=1 put every ticket at the head and starved other agents' 4-15 min runs for hours.
  KM_CLIENT_CAP=1 only on a single-client timing case with honest minutes. Call clientslot.sh from each run's OWN
  subshell, `( clientslot.sh ...; run )`, never from the lane subshell: its pid stays alive, so every finished run kept
  a record (5 stale ones filled the cap of 6 and the next ticket waited 30+ min). The mod's CLAUDE.md of 2026-12-22 also
  gives KM_SHIP=1 to runs a pending push waits on and to a fix he waits on.
- Reruns launched while other agents' runs fill the clientslot gate exited 1 at once with "finished with non-zero exit
  value -1" and no summary; run them one after another with KM_CLIENT_CAP=1, and never start two scripts that use the
  same checkout. (2026-11-10)
- Never `git checkout --detach` the checkout a branch lives in (it left staging-coopsim behind the work).
- Superseded by the mod CLAUDE.md of 2026-12-22 ("base new worktrees on fresh origin", testkit `origin/master` after a
  fetch): the testkit checkout's `master` lags the ship branches (2026-11-04: it lacked b674aadb's Mining groups, so 511
  failed "a folder inside a category: Mining > Crystal Hollows" on a correct mod). Cut a testkit worktree from the
  newest `ship-*` branch (`git for-each-ref --sort=-committerdate refs/heads`), not from master. What still holds: the
  LOCAL `master` of a checkout can lag, so fetch first.
- A mod job that builds the jar from the local `26.3` branch gets a stale tree; build from `origin/26.3`.

## Real relay and real Spotify cases

- Real relay and real Spotify cases (spotreal-1106): 2867 and 2870 run only with a local relay (`wrangler dev --port
  8811 --local --var TOKEN_SECRET:song-e2e-secret-not-real --var MOJANG_STUB:1` in a relay worktree, and
  `-PnetOverride=relay=http://127.0.0.1:8811;lrclib=https://lrclib.net`); 2871 only with `TESTKIT_REAL_SPOTIFY=1` and
  the Spotify app open (it plays, pauses, seeks and skips it through tools/spotify-real/truth.ps1, ~45 s). Both are SKIP
  in a normal gate; run them after it on the ship's jar (killer560s-mod-logs/spotreal/run-real.sh). FakeRelay calls
  `RelayClient.handle` directly and so cannot see a socket-ordering bug: 2870 caught the lost hello the fake hid.
- `TESTKIT_RELAYS=<url>[,<url>]` runs 1222-hx-partyroom-relay-live against each local relay named (started as above, so the
  other cases of the run stay offline). For the mod's own connect (its headers, a refusal, a close code) without a relay, use
  `FakeWebSocketServer`.

## The direct client start (KM_NODAEMON)

- KM_NODAEMON (tknodaemon-1201, 2026-12-01; DEFAULT ON since testing-best-1215: 133 of 137 worker runs on 12-14/15 held
  a ~2 GB daemon for their whole client run while RAM, not the cap, limited clients; KM_NODAEMON=0 restores the old
  path): run-scenario.ps1 lets Gradle prepare the run and write `build/client-launch.json` (`-PclientLaunchSpec`), then
  starts the client java itself, so no daemon is busy for the whole run. Building that command line:
  `JavaExec.getCommandLine()` before exec holds only `[null, args]` (no executable, no JVM flags), and Loom's
  `AbstractRunTask.exec()` only then sets the working dir (`internalRunDir` = build/run/clientGameTest), its env
  (`internalEnvironmentVars`) and the classpath (empty when `useArgFile`, the classpath being in Loom's
  `@build/loom-cache/argFiles/runClientGameTest`); the spec action reads those directly. Adding `-cp` next to the
  @argfile made a 29k-char command line.

## What a client start costs (testJars)

- Client and server load the testkit's own classes from `build/packed/*.jar`. With the class folders on the class path the
  loader asked Windows for a file in each folder for every class and resource the game looks up. Medians of the first test
  line, old and new in turn: 16.7 s to 12.7 s with few other clients (6 pairs), 21.6 s to 15.3 s with four at once (20 pairs).
  Off: `testJars=off` in testkit.local.properties (the main checkout's counts everywhere) or `TESTKIT_TEST_JARS=off`.
  A `95-` perf run keeps the folders by itself, as its baselines were taken with them.
- Never put a folder on either class path again: 1229-logic-packed-classes fails then.
- Tried and dropped (clientstart-1229): a class archive (`-XX:ArchiveClassesAtExit`, 206 MB, 18,039 classes used) saved nothing
  on top; quick compiler only made the start 5 s longer; later C2 saved 10 CPU-s and cost 2 s; ParallelGC changed nothing.
- JFR's native samples overstate file calls: compare the main thread's CPU time (`jcmd Thread.print -e`) and paired starts.

## Prepared runs (TESTKIT_PREPARE)

- A run waits hours for its client slot and then spent 16 s (median; one in ten over 35 s) of it in Gradle before the client
  started. With `TESTKIT_PREPARE=1` run-scenario.ps1 does only that part (compile, server staging, run dir, launch spec),
  starts no client and leaves `build/prepared-run.json`. The next run in the checkout uses that file up: when nothing the
  run stands on has changed, its client starts at once; else it prints "Prepared run not used, changed since then:
  <what>" and goes through Gradle as always. run-chain.ps1 can have its first client prepared.
- What is compared (`Get-RunStamp`): arguments, configuration and JAVA_HOME, the mod jars' SHA-256, files and folders named
  in `-Extra`, commit, changed and untracked files, compiled classes, every jar of both class paths, the launch files, the run dir, the
  staged server and whether its ports are free. A new input of Gradle's part, or a new place it writes to, goes in there.
- `slotrun.sh` (beside clientslot.sh) does both halves: `( slotrun <clients> <minutes> powershell ... -File
  ./run-scenario.ps1 ... )` takes the ticket, prepares the run while it waits and starts it in the slot. The preparation
  wipes `build/testkit-report` and the run dir like any run, so judge or copy the last report before that call.
- Asking Windows for the command lines of all java processes costs about half a second of CPU. Each run did it once or
  twice a second (watch loop, window tiles, place-test-window.ps1 looking for a window that is hidden), and six runs kept four to five
  cores busy with it (WmiPrvSE). A client the script started itself is known by its pid: keep such a query out of loops.
