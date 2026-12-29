---
paths:
  - "src/gametest/java/dev/testkit/gametest/boss/**"
  - "src/gametest/java/dev/testkit/gametest/hx/**"
  - "src/gametest/java/dev/testkit/gametest/Ap3*.java"
  - "src/gametest/java/dev/testkit/gametest/Align12*.java"
  - "src/gametest/java/dev/testkit/gametest/Blink*.java"
  - "src/gametest/java/dev/testkit/gametest/Breaker*.java"
  - "src/gametest/java/dev/testkit/gametest/Fairy*.java"
  - "src/gametest/java/dev/testkit/gametest/Grim*.java"
  - "src/gametest/java/dev/testkit/gametest/InvWalk*.java"
  - "src/gametest/java/dev/testkit/gametest/Lever*.java"
  - "src/gametest/java/dev/testkit/gametest/SameTick.java"
  - "src/gametest/java/dev/testkit/gametest/SimAutoRoutesTests.java"
  - "src/gametest/java/dev/testkit/gametest/SimBoss*.java"
  - "src/gametest/java/dev/testkit/gametest/Zpew*.java"
---

# Movement and click cases on GrimAC: Blink, AP3, Auto Routes, Inventory Walk, Simon Says, etherwarp

Problem, then fix; verified only. Moved from CLAUDE.md on 2026-12-22 (testkit-claudemd-condense-1222). CLAUDE.md has the
general rules in short form, docs/LESSONS-CASES.md their full wording, docs/LESSONS-RUNNING.md the
experimental-checks config. 62-argrim: docs/argrim.md. 63-ap3: docs/ap3.md.

## Teleports and landings

- Simon Says device cases (ss786-1115): a client holding a block or chunk is no proof GrimAC does (it applies it when
  the client answers the next transaction), so a start click right after dungeon.tp was judged against air
  (AirLiquidPlace, round never started) and the landing drew GroundSpoof/Simulation under load. `click` waits on Hx
  `boss.grim.block` (Grim's own world). The old arrival (land at 135, wait for that, teleport to 120.4 while still
  falling) kept drawing Simulation offsets equal to the fall speed after 3 or 5 ticks (.230527, .376630, then x0.98 a
  tick) and GroundSpoof, in about 2% of Simon Says case runs (24 of ~1033 in 606 lane logs to 11-21); a 3-block drop
  onto the floor was worse (Simulation + NoFall). Since flake-ss-grimsim-1121 `SimonSaysCases.arriveAt` (tpToDevice)
  never teleports a falling body: server-set flight first (Hx `dungeon.fly`; GrimAC does not simulate a flying player),
  teleport onto the floor, wait until the client has the chunk, both worlds hold the floor and the client (vanilla y,
  speed) and GrimAC (Hx `boss.grim.state`: y, clientVelocity, onGround, isFlying) read him at rest there for 3 ticks,
  flight off, then wait until both read him standing for 3 ticks. A client still on the ground from before drops the
  flight itself (vanilla aiStep), so standing counts as at rest; a timeout names the last sample. Any new arrival onto a
  floor the client may not have yet should use arriveAt.
- Simon Says device tps (ss-tpflags-1115): every dungeon.tp onto the device floor arrives 0.4 above it (y 120.4), not at
  120.0, also the second tp that only turns the player (BossAuraTurnCases.simonAuto, SameTickGapCases.autoSs): a tp
  reply at 120.0 claims airborne while the next packet is predicted on the ground (GroundSpoof + Simulation). 5 wide
  runs (3 on 26.3, 2 on 26.2, 13 Simon Says cases each) all clean with server use_block counted. Superseded for the
  arrival itself since flake-ss-grimsim-1121 (`arriveAt`, the entry above: onto the floor at 120.0 in server-set
  flight); the second tp that only turns him still goes to 120.4.
- Leave the Simon Says device (`dungeon.tp` away, a few ticks) BEFORE `boss.ss.clear`: clearing first drops him through
  the floor it stood on and GrimAC flags the fall (GroundSpoof + Simulation x1-x4) at the next case's start, which reads
  as the mod (1018-ss-stim-momentum on 26.3, 1101-ss-skip-second on 26.2, 2026-11-01). DocPuzzleCases and
  SsStimMomentumCases do.
- Boss sim flakes (bossflakes-1116): 1109-boss-hype failed 32 of 117 long runs (zombie alive, no "[Sim] Wither Impact"
  line) and 5 of 5 alone: the use packet reaches the integrated server on a Netty thread and a loaded session ran the
  test's serverRun read first, so it now waits (up to 200 ticks) for the impact line and asserts it. A fixed waitTicks
  after a client use is not a wait for the server. 1116-leverfreeze-tp once drew one GroundSpoof on a tp onto the
  freshly filled arena floor (log lost, 6 of 6 reruns clean): LeverBest1112Cases.standAt now lands high, waits for
  Grim's copy of the floor (boss.grim.block) and arrives 0.4 above it, as SimonSaysCases.tpToDevice does. Since
  flake-ss-grimsim-1121 `standAt` and `tpToDevice` both call `SimonSaysCases.arriveAt` (above).
- A tp to where he already stands passes its own position wait before the teleport lands, and the landing then resets
  the look: 799 waits 20 ticks after it and only then looks away from the stand (the bot had clicked it the tick P3
  began).
- 1017-fairy-water (and every FairySoulTests recovery case) used to start the walker 20 ticks after the spawn, while he
  was still dropping into the pool. Once on 26.2 that drew GrimAC Simulation .020 x0.8 at t0, before any key was
  pressed. Since 2026-11-02 the case waits until he has been on the ground (the pool floor counts) for 5 ticks running,
  up to 120 ticks.
- An arena carved into natural terrain (the nether's 0 0 room of the Blink cases) lets lava flow in from the walls, and
  a forceloaded chunk keeps it flowing across sessions: 1026-blink-dimension-charge's shot crossed lava levels 2-7 on
  the floor and moved 1.98 instead of 4.27 (ship5 2026-11-05, read off that checkout's saved region file). Build such a
  room as a sealed shell (`BlinkTests.netherRoom`: stone box, then air inside), so the shell replaces any lava next to
  it.
- 62-argrim's Auto Clear cases leave starred mobs alive (acbat's: the server has no bat); a later case that counts on
  its own mobs only must kill the leftovers first (62-argrim-1102-*: `clearLeftoverMobs`).

## The first place of a session, and RotationPlace

- A fresh test server's FIRST block place takes it 16-162 ms to process on a busy machine, and GrimAC's 15 ms window for
  lending a place the next packet's rotation counts that time: a session whose first place turns on the packet after it
  flags RotationPlace post-flying, then pre-flying on every later place ("fails on every jar", 63-ap3, 2026-10-27). Warm
  the path with a plain place first (`Ap3RuntimeTests.warmPlaces`, named `plainPlaces` since ed484ce46); the server
  log's `[testkit-gap]` line is GrimAC's number.
- Ship 6 (2026-11-05): 1026-blink-items-b failed 3 of 4 runs on default Grim with one RotationPlace (the first place of
  a fresh server judged 548 ms after the last movement packet, look turned from -90 to -243): the session had no place
  before it, the same cold-server effect as Ap3RuntimeTests.warmPlaces. It now warms with one plain place (Blink off)
  and clears the block; 3 of 3 default and 1 experimental clean.
- ap3grp2-1110 RotationPlace cascade: one AP3 place judged post-flying under load (the server saw 15+ ms between the
  place and the movement packet the client wrote 0.3 ms after it) sets GrimAC's session-long RotationPlace buffer, and
  every later BLOCK/BOOM case then fails pre-flying while the cancelled places empty the slab and Superboom stacks ("no
  block or slab in the hotbar"): one hiccup made 9 failures in a full 26.3 group; alone (KM_CLIENT_CAP=1) all 23
  BLOCK/BOOM/hold cases pass. caseInteract now drains (11 plain places, both stacks refilled) after any case that drew
  RotationPlace; the flagged case itself still fails, so rerun it alone.

## Blink

- Blink holds are key-driven since mod blink-rework-1025: between two holds the key needs a tick up and a tick down, so
  a landing released with one hold lands in that gap unless there is latency; 1025-blink-etherwarp installs 150 ms.
- The harness LagSpike (two-way freeze) draws GrimAC TimerLimit with NO mod feature on (8 flags for 1.5 s, sprinting or
  standing; 1026-blink-controls). A frozen client (render thread asleep 2.5 s) is clean. Compare against that control.
- fhA2-1111 (flaghunt A leftovers): BlinkTests cases are STANDALONE Scenario.run cases, not hx-session cases, so
  `KM_HX_LAG_MS` never reached them: the earlier "150 ms" runs of 1105-blink-oneshot-same-* were unlagged (the ping gaps
  were PC load) and the "shot length does not hold under lag" report was a test fault. chargeSame now installs `Latency`
  itself when `Session.LAG_MS > 0`. With real 150 ms the lag guard (BlinkCharge, "no server ping for N ms - lag") holds
  a shot 1.6-3.1 s until GrimAC covers the bank, so the case waits for the shot with his keys still held and does not
  judge a held shot (or a click shot under lag) by distance. Releasing the keys during the hold made the shot move 0.00
  blocks. One experimental-Grim run at 150 ms flagged Hitboxes (armor_stand, x3, the held round only); it did not repeat
  in two later runs. A Lever Aura attack case needs a click every 3rd tick: every 2nd tick is phase-locked with the
  aura's turn-then-click and starved it (0 of 12 flicks). New SameTick Act OPEN_CLICK (his container click with a screen
  open) and 1111-zpew-start-<water|slab>-same-<swap|tp> assert he really starts in water or on the slab.
- lanedoctor-1115 (2026-11-15): 1105-blink-oneshot-same-click released the keys 2 ticks after closing the inventory, but
  a lag blip makes Charge hold the shot until GrimAC covers it (2.5 s seen at low load on origin), and a held shot runs
  the keys held when it fires: a 20-tick shot of 0.00 blocks. The CLICK path now keeps running until the shot goes, as
  the ATTACK path did.
- ap3grp2-1110 Blink under lag: when Charge sees no server ping for ~150+ ms it sends its held answers and AP3 holds him
  on the node until the kept bank is covered again (`Ap3Executor.releaseWaiting`), so the shot fires from a standstill;
  1026-ap3-blink-* skip the running-step checks of THAT release only, and only when Charge counted a server stall (asked
  ticks and bank still checked). 1027-ap3-blink-combo-crn failed the same way once and passed alone. An exception read from
  a log line dies silently when the line is reworded (flake-1026-ap3-blink-split): read the state.
  1225-ap3-blink-split-stall makes the stall itself (`LagSpike`, 500 ms) and must see him held.
- A teleport Blink Charge keeps its bank through may draw no GrimAC line, default or experimental (blinkkept-1222; killer560
  2026-11-11: "if it is flagging i would rather you fix it"): never `runExpectingFlags`, `server.mark()` or a filter around one,
  and judge the next teleport too (a late answer shows as BadPacketsN there). `BadPacketsV*` (a still position packet within 19
  ticks of the last) was seen on 2026-11-01 and is gone since a withheld tick comes off vanilla's position reminder. Prove the
  kept teleport from WireCapture: `BlinkTests.keptTeleports` (its confirm behind 10 to 12 held ping answers with a full bank,
  6 to 8 with a bank of 10) and `BlinkTests.wireShots` (a bank of 20 reads 21 tick ends at once). `BlinkTests.waitHeld` first:
  a stall of the server's pings lets the held answers go early.

## AP3 and Auto Routes

- Since mod 8a39696d an Auto Routes item await counts only a pickup NAMED as a dungeon secret drop (`SecretSound`'s
  list; `SimAutoRoutesTests.secretDrop` names it "Decoy"), and not one made after a click on a chest within 4.5 blocks -
  with `AwaitEvents.chestClicks` kept for the whole world, so a chest an EARLIER 96-ar case clicked at the same frame
  spot made the next case's item "come out of the chest" (uifix-1102). Call `forgetChestClicks(ctx)` before dropping
  one.
- ap3grp2-1110 (AP3 group `63-ap3-,1101-ap3-,1105-ap3-`): walkIntoRun's far-jump spectator gate and lane-chunk wait were
  no-ops because the client's `mc.level.hasChunk` is always true (docs/LESSONS-CASES.md), and 1027-ap3-close-terminal
  (after a far jump to lane z 552.5) drew Simulation .150944 on every 26.3 full group; 302963c1 asks the chunk source
  (proven 2026-11-11 in two 26.3 full groups: "lane chunk loaded false", spectator then survival, close-terminal clean)
  and notes "lane jump from ... lane chunk loaded ..." in that case. The 1105-ap3-same-*-tp cases give a node pass whose
  tick missed every teleport one more lane (05e2ac77).
- Quarantine sweep (quarsweep-1116, 11-17): a 1026/1027-ap3-* case shows SKIP on a legit jar (cheat-only), so the old
  'l263' quarantine lines were stale; the lane failed them before that skip existed. 1026-ap3-blink-split counted the
  PREVIOUS case's Blink shot (judged 40 ticks later, hit by this case's own start teleport) as a set back; chargeRelease
  now waits 45 ticks before its baseline. 1027-ap3-s2ee3-lowstep drew a Grim Simulation flag on 26.2 in full 63-ap3
  groups after a 470-block jump with the target chunks not in yet: `Ap3RuntimeTests.jumpTo` (spectator until the chunks
  arrive) is now the one long-jump helper. 1109-boss-ee3route-same-* are shelved (SKIP) until the finder writes
  ap3finder-1112/verified/ee3.json, so they cannot be proven. A 26.2 full 63-ap3 group still draws one rare flake in ~3
  of 4 runs (blink-max or blink-3 Simulation flag, NPE mc.player, warm-up placed nothing, a hang): see
  killer560s-mod-logs/quarsweep-1116.md.
- AP3 26.2 group flakes (ap3c262-1117): the "warm-up placed nothing" failure was the client not having the new floor 10
  ticks after the tp (server "43 ticks behind" after the floor build), so every look met air; `plainPlaces` now waits
  (200 ticks) for a block under the look and for `mc.player` (the NPE). The blink-3 walk that never reached its RUN box
  drew the themed menu picture request at the same second, i.e. a loading or message screen was up (only those draw the
  panorama in a world); `walkIntoRun` now notes position, keys, input, screen, chunk and AP3 state every 10 ticks when a
  walk stalls: read those notes on the next such failure. After this, 11 full groups on 26.2 cheat and 2 on 26.3 cheat
  had no unexpected Grim line; the blink Simulation flags were not reproduced, so their cause is still unknown.
- ap3grp2-1110 test-server crash, not the mod: once in ~12 full AP3 groups GrimAC threw
  `IllegalStateException: Illegal value: 33771 < 0 || 33771 > 32767` in packetevents `DataPalette.resizeOneUp`
  (CompensatedWorld.updateBlock from a multi-block change; its global palette is 15 bits and 26.3 has block state ids
  above 32767) and kicked Player0 with "An error occurred whilst processing packets"; the next case then reads
  `mc.player` null (1027-ap3-blink-combo-nrc NPE). Read build/testserver-console.log for it before chasing the case;
  rerun alone.
- 96-ar-chain after 96-ar-play (artestfix-1115): play's chest click with the Aspect of the Void leaves TWO leftovers,
  the client's util/RightClick unpaired flag (every chain warp waits a tick at a turn, ticks [0,0,1,...]) and the sim
  server's stored block click (SimAbilities.storedClicks, kept 100 ticks: it drops the first warp at the first turn and
  the mod sends a second use, 13 uses for 12 nodes). caseChain now calls RightClick.reset and
  SimAbilities.forgetStoredClicks first. 96-ar-1015-reaim: the 'a use_item_on already went out this server tick' hold
  costs a side one tick whenever the chest click lands in the warp's server tick (load phase) and ADDS to the re-aim
  tick (control 2 / mismatch 3), so the case subtracts each side's own hold (Run.tickHold).

## Inventory Walk, containers and wire events

- Since mod 03c7270d Inventory Walk's Stop To Click waits for a FULL stop (then 3 still ticks), so 1027-iw-* walkRow
  waits until `InventoryWalkFeature.heldNow()` is 0, reads the server's items, then walks 20 more ticks and requires >=
  1 block ("walked on N after the last held packet"). Read items BEFORE walking on: the walk picks up what a Q / ctrl+Q
  click dropped (1027-iw-clicks "one tick" read dirt*11 for dirt*2, 2026-10-27).
- `wire.record` (Hx, testmod) turns on wire.* events: every move, input, player command, click and close the server
  handles, in arrival order. 1027-iwl-diff uses it to compare Inventory Walk's packet shape with a vanilla run. A
  vanilla run in a test must set the movement keys down again itself after closing a screen: vanilla's
  `KeyMapping.setAll` reads the physical keyboard, which a test's held keys are not.
- `McCompat.setScreen(mc, null)` on a container screen sends NO close packet; `screen.onClose()` (what Escape does)
  does. The 1025-invwalk cases closed that way for two days and never saw the MultiActionsD every real close drew
  (1027-iw-*). GrimAC also CANCELS a click it flags (MultiActionsC), so "the server handled 0 clicks" is the flag, not a
  lost packet; Hx `player.state` and the `serverInput` on container.click/close events give the server's own view
  without a tick wait.
- A crafting table at 300 ms: the client's prediction of a right-click in the grid differs from the server's result with
  no mod feature on (1027-iw-craftctl, 3 of 3 on and off alike); the server's final state is the intended one.
- iwpre-1106 (2026-11-06): 1027-iw-craftctl at 300 ms and 1027-iw-warp's Simulation rows failed on every base because
  the TESTS were wrong, not Inventory Walk: the crafting-grid script outruns server answers at 300 ms so the server's
  final menu differs from the immediate client prediction with IW OFF too (items are compared only below 300 ms), and
  the Hx etherwarp landing (+0.05 above the block) draws Grim Simulation .068 decaying x0.546 (8 lines) on a client with
  NO mod (`-NoMod`, same strafe) when a key first goes down the tick after it. Flags carry no tick, so `Rows.tolerate`
  lets a warp row draw Simulation only up to the control rows' count (min one 8-line chain).
- 1108-iw-chestcarry craft-grid row (arrowpart-fix-1117): its server-walked-while-carrying check needed 1.5 but normally
  got 1.72, and one lost leg gave 0.88 (lane fail on a menu-session run; the mod change was unrelated, the same jar
  passed alone 3 of 4 and in the full 1108- group). Added a leg BEFORE the split (2.93 now). A leg added after the
  right-click made the server cursor hold the item and failed every rep, so extra legs go before it.

## Same-tick cases and aura clicks

- A same-tick ATTACK case must look for the attack's swing by version: 26.3 sends ServerboundPunchPacket, 26.2
  ServerboundSwingPacket (and a 26.2 right-click use sends one too, so search after the use tick); and a case must not
  keep pressing W while a vanilla container screen is open (vanilla releases keys there): closing it while moving is
  GrimAC MultiActionsD on a legit jar (queueleap-1119-rm, 2026-11-19).
- Close a `SameTick` before `stopSampling`: left open, the next start crashes the test client with a StackOverflowError
  (rlfc-noway-b, run rlfc-nowayb-t1, 2026-11-28).
- A clean same-tick case proves nothing until the note shows SHARED (or his input) in the feature's own packet's tick
  (autoi4stun-sametick-1223: three cases passed for nine days 58 ticks apart). Arm on a value taken in this case, never on
  a boss-line clock alone (`ticksSinceStormDeath` still counts the case before's); count the feature's one packet, not its
  class (Auto i4's own shots end in releases and go out as right clicks too); assert `inputMet() > 0` beside SHARE.
- Vanilla drops his attack and use clicks in the tick a drawn bow is released, so no wire carries both: judge
  `Expect.INPUT` and `playerRightAfterFeature()`. A scroll set at END is overwritten by a feature that picks a slot at
  START: use `Act.HOTBAR_USE`.
- Server teleport vs a feature's click (waterchest-tp-1116, 1115-same-waterchest-tp): a use_item_on that reaches the
  server after its own teleport and before his accept is discarded; no packet for the teleport has reached the client
  yet, so nothing client-side can avoid it. A case that teleports every N ticks while a feature clicks every N ticks
  sends ALL clicks into that window (server served 5-12 of 12). Time each click against the tp command and his accept
  (wall ms through PacketTrace.tap), require every click with no teleport pending to be served, and keep a half where
  the tp goes right after a click. A tp onto his own spot starts no ActionGate settle (only over 4 blocks), so a click
  may share the accept's tick: judge ACTED, not APART.
- 1109-breaker-walkpast-same-usekey (wpusekey-1116): a right click on every 2nd tick livelocks Breaker Aura's walk-past
  by design since 7a8e19067 (his click tick holds the dig and releases the aim, the re-aim tick digs next tick = his
  next click tick; 0 of 5 dug on 26.3 and 26.2). The case now clicks at the held pace (every 4th tick, as
  1105-same-breaker-attack and 1112-blink-ownbreak): 5 of 5 dug, his action x31, none after the feature's in a tick,
  default and experimental Grim, 26.3 and 26.2.

## Etherwarp and the hx abilities

- A key pressed the first client tick after an HxAbilities etherwarp landing draws Simulation (.068 falling to .018, 2
  or 8 lines) with no screen and no mod feature involved (1027-iw-warp's key-after-landing control, 3 of 3); at 50 ms
  that is exactly when Inventory Walk's first walking tick falls, so judge 1027-iw-warp's L50 rows against that control.
- `HxAbilities` treats a carpet as SOLID (the etherwarp lands on it), and so do the mod's TeleportUtils and Etherwarp
  Overlay: killer560 (2026-11-02) said the carpet trouble was only on the sim, so doc-routes-1101's passable carpets
  stay out for good (ownerq-1102). Mod and model must agree, or 1027-zpewc-shapes-* fail "carpet: MISPREDICT (err
  1.414)" and 62-argrim-1020-midas never lands its warp. 1101-ew-carpet now expects the carpet block itself;
  1102-sim-ew-carpet(-room) checks the sim's own etherwarp lands on the overlay's box.
- `dungeon.blockClicks` (zpew-chest-click-1222, `1222-zpew-chestclick-`): with it on, hx gives a right click on a chest,
  hopper, lever or button to the block and the use behind it (same or next server tick) fires no ability, as Hypixel
  does sneaking or not (stats `clicksTaken`, `usesTaken`). Off unless a case asks; it ends with
  `dungeon.abilities enabled=false`, which every zpew `tearDown` sends. hx fires abilities from the USE half; Hypixel fires
  them from the BLOCK half (teleport, resent blocks, ack), which `dungeon.blockCasts` turns on.
- `dungeon.blockCasts` (icefill-warpguard-look-1222, `1222-zpew-flick`): with it on, hx warps a sneaking etherwarp click on
  a block that does not take it from the BLOCK half, along the look the server last heard, and the use behind it (same or
  next server tick) does nothing; a use in the air keeps casting along its own look (stat `warpsFromBlock`). Off unless a
  case asks; it ends with `dungeon.abilities enabled=false` like `dungeon.blockClicks`.
- `dungeon.answers` (`1222-zpew-ack-`): how hx answers the next etherwarps. `refuse` "1,3": these warps, counted from the call,
  make no teleport but are acked; `lose` n: the next n uses are never heard (no warp, no ack); `blockHalf`: the same switch as
  `dungeon.blockCasts`; `ackLeadMs`: the ack goes out that long before its teleport (never on Hypixel; -1 off). Each call sets
  all four; `abilities enabled=false` ends them. `dungeon.abilities enabled=false` alone is a REFUSED use, since vanilla still
  acks it: to test a wait that only Give Up After ends, `lose` it.
- A row that claims "same tick" asks for `SameTick.Expect.MET`: a shared server tick, his input pressed in the feature's own tick, or the
  mod holding its act for him (`HeldProbe`). `ACTED` says nothing about timing. A feature that acts once: `.untilMet(n)`.
- Vanilla sends the drop key, the offhand key and a bow's release in handleKeybinds, behind everything a feature sent at START. Acts `DROP`
  and `BOW` (`Act.lateKey`) fail when his key followed the feature's packet in one server tick (PacketOrderG, PacketOrderI).
- A bow draws only with an arrow in the inventory. A shot row without one shows nothing about the release.
- In a TP row a warp the feature cast itself brings a teleport accept too: it is not the server moving him.
- His right click on a block only his client has (ghostuse-1222): GrimAC 2.3.74 sets a block he placed in its own world only when the next MOVEMENT packet arrives (`CheckManagerListener.handleQueuedPlaces` runs from `handleFlying`, never from the tick-end packet), while AirLiquidPlace judges every use_item_on at once. A standing player's next right click, on a block his last click placed client-side and the server has not acknowledged yet (the Superboom is a TNT block the server refuses, so the TNT lives on his client until the block-changed ack), is therefore judged against air with or without the mod. That was the one-off AirLiquidPlace on 62-argrim-1126-boomretry-same-use (six USE_CLICKs on six ticks in a row, the ack later than one client tick in a loaded batch). `SameTick` USE_CLICK leaves his click out while his crosshair is on an unacknowledged prediction (`ghostGuard`, on by default, `ghostSkips()`); 62-argrim-1222-ghostuse-control sends those clicks under 150 ms `Latency` and expects the flag, 62-argrim-1222-ghostuse leaves them out and expects silence. A new USE_CLICK case with a block item in hand needs no care of its own; a case that wants the flag turns the guard off.
- Two automations at once (`1222-pairs-*`, `Pairs1222`, `RoomPairs1222Cases`, `boss/BossPairs1222Cases`): a pair is judged by
  `WireTicks`, the play wire cut into GrimAC's ticks and the client's (`shared`, `banked(wire, tick)` = client ticks Blink Charge kept from
  the server, `use_item <slot the server had him hold>`). A new automation gets a row with each one it can run beside.
- `boss.grim.experimental {on}` switches GrimAC's experimental checks for the connected player alone, so one server and one
  checkout judge a case under both sets: wrap the body in `Pairs1222.grim(true, body)` (the -x rows). It lasts until the
  player reconnects or the wrapper puts it back; `AaFastCases.experimentalChecks()` answers for it.
