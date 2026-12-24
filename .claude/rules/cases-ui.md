---
paths:
  - "src/gametest/java/dev/testkit/gametest/ui/**"
  - "src/gametest/java/dev/testkit/gametest/menu/**"
  - "src/gametest/java/dev/testkit/gametest/mod/**"
  - "src/gametest/resources/testkit-ui/**"
---

# Menu, HUD, layout and screenshot cases

Problem, then fix; verified only. Moved from CLAUDE.md on 2026-12-22 (testkit-claudemd-condense-1222). CLAUDE.md has the
general rules in short form, docs/LESSONS-CASES.md their full wording.

## Bookkeeping that goes with a menu change

- **Bookkeeping the menu cases check**, so do it with the change: a new card needs a description (1060), a new client
  command a `SearchCommands` card or `NO_CARD` reason in the mod (306), a new or renamed row or tooltip its entry in
  `menu-layout-merged.json` (511, 513), a new screen a place in the screen sweep (305), a new fixture its source line
  (351).
- A menu change on purpose (tab merged, renamed, row hover rewritten) goes in `testkit-ui/menu-layout-merged.json`
  (goneLeaves / newLeaves / tooltips with `to`, `renamed` or `gone`) and, for a tab whose rows moved into another,
  `MenuLayoutCases.MERGED`; 412 and 513 read both. 511 stops at its first `check`, so fix and rerun until it is clean.
- A new mod tab fails 511-ui-menu-layout with "unexpected new tab gui.tab.XTab" until its class is added to
  `MenuLayoutCases.NEW_LEAVES` (bzorders-1102, 2026-11-02). Add it in the same branch as the case that tests the tab.
- 525-ui-menu-every-master (mod menufix-1102) switches every row a card stands for ON alone and needs the card ON. A row
  drawn inactive for the account (Spotify Share My Song, a supporter perk) cannot be pressed and is skipped.
  RibbonTrailTab is a section inside Cosmetics, not a card. A menu StringWidget built from `Component.literal("§7...")`
  keeps the section codes in `getString()`: strip with `ChatFormatting.stripFormatting` before comparing text (526,
  2026-11-02).
- 320-ui-profiles' value probe reaches only singleton `*Config` classes with a boolean `setX`/`isX` pair, so Streamer
  Mode, Legit GFS, Cape and the sim loadout/filters were never probed and never reloaded (profreload-1102). 320 now also
  runs `ProfileReloadCases.nameAudit`: every class whose bytes name a setting file profiles carry must be named in
  ProfileManager.class, or sit in `NAME_ALLOWED` with a reason. 1102-ui-profile-streamer proves a profile apply changes
  Streamer Mode in memory.
- New mod Screen / chat-opened screen (onlineisland-tf1116): a new Screen class needs an allow-screens.json entry or
  305-ui-smoke-screens fails.
- A new UiSuite case needs its name in one of UiSuite's case arrays (add it to its neighbors' array), not just a UiCase.run
  line. Named alone it would open no world and run nothing, so `UiCase.run` fails a case that is in none.
- A case that reads the server's command list (`c.commands()`, `c.hx().commands(head)`) waits for the SERVER first
  (`HxKit.awaitCommand`). A wait on the mod's own flag or counter ends while the packet is still on its way: 1104-logic-core-dead
  read `[]` in three lanes. `KM_HX_LAG_MS=100` makes such a race fail every time.
- The menu search cases (1102-ui-search-queries) take their queries from EffectsSearchCases.QUERIES: add a real query
  there whenever he reports one that found nothing. It judges a key by the bytes it allocates, which load cannot
  change: a red there is a search doing more work per key, or a menu that grew.

## Clicks and presses

- **Click widgets with `UiCase.clickWidget(screen, widget)`**, never by computing a cursor point: it fails at the click,
  naming what is in the way. For a point that is not a widget (chat text, a HUD), clear what may be drawn over it
  (`McCompat.chat(mc).clearMessages(false)`) and assert the hover or click arrived.
- In a menu (Hx) session `PacketWatch.totalContainerClicks()` read 0 while the server logged nine container clicks
  (1101-menu-cover on the unfixed jar, 2026-11-02): judge menu clicks by `c.events("container.click")` only. The Hx
  chest menus also resync a clicked slot, so a real PICKUP there leaves nothing on the cursor; prove a click by the
  server record.
- Opening a real chest from a MenuSuite case (1104-invsort-dump-*): `mc.gameMode.useItemOn` with no look flags
  RotationPlace (and a server `tp ... facing` did not move the client look). Set the client yaw/pitch toward the block
  (InvWalkCampaignTests.look), wait 3 ticks, then `getInput().pressKey(o -> o.keyUse)`.
- `BazaarReskinCases.pressAt`/`toWindow` multiply by the mod's Auto Scale factor (0.5 in the 854x480 GUI-2 window),
  which is right only for something drawn on Auto Scale's canvas (the Bazaar/AH reskins, the mod's own screens). A box
  an overlay draws on a vanilla container is plain GUI units: 472 pressed Search instead of Scan All once bazaar-v3
  changed the helper (2026-10-08). Convert those with the GUI scale alone.
- A HUD editor box is drawn at the element's `resolveScale` (HUD Scale x Auto Scale, 0.5 in the GUI-2 test window), so a
  press at `pos + width/2` of the UNSCALED size lands on the box's corner handle and RESIZES it: 613's first drop "never
  moved" (2026-10-08). Press at `pos + width * resolveScale / 2`, and assert `draggingId` and `resizeEdges == 0` first.
- Typing in (or clearing) the mod menu's search collapses the open folder sections, and Hud Elements holds a tab named
  "Advanced Position": after a search, reopen the tab before pressing, and match a "▶ Advanced" header exactly (898's
  first run pressed the other one, 2026-10-12).
- A command that opens a screen through client.execute (as every mod command must, ChatScreen closes itself after the
  command) cannot be driven by HxKit.type(): it nulls the screen inside the same call, undoing an inline open; open a
  ChatScreen and handleChatInput the line without nulling it (1113-online-screen).
- Termism (`termism.TermismPracticeScreen`) is a plain Screen, not a container: Hx sees none of its clicks. Its cases
  (1102-menu-termism-ss-*) read the screen's own fields (`solved`, `cachedHighlights`, `probe*`) and FakeCursor's
  probes.

## Layout, window size and Auto Scale

- **Measure before asserting a layout**: a wrap, a cut or a scrollbar needs text the font measures as longer than the
  box (`font.width(text) > width`, asserted in the case), not text that looks long.
- Run a screen scenario and read the NUMBERS, not the verdict. The gametest window is about 240 GUI units tall, far
  smaller than a real one, so layout that is fine on a real monitor can overlap there - which is how the map designer's
  `Math.max(14, ...)` cell floor was found. That small window is a feature, not noise: it is the cheapest way to test a
  layout at its limits.
- With the mod's Auto Scale on (the default) the menu is laid out on an 854-wide canvas whatever the window size, so a
  1920x1080 GUI 2 window still gives the narrowest drawer (362). For the wide drawer turn Auto Scale off as well
  (`HudConfig.setAutoScale(false)`; 1920x1080 GUI 2 is then 960 wide, drawer 406) and restore it
  (1102-ui-leapmenu-shots).
- The default 854x480 test window at GUI scale 1 lays the mod's own screens out at Auto Scale factor 1, so a bug that
  mixes canvas units with GUI units cannot show there: the termism-ss cases passed on the broken first fix. Any check of
  a mod screen's coordinates needs a scaled pass too (`AuctionHouseCases.setWindow(c, 1920, 1080, 2)` + Auto Scale on =
  factor 1.125), asserting the factor really is not 1 (termismss-1102, `TermismStreamSafeCases.scaledPass`).
- 529-ui-sidebar-scroll-spy maps menu coordinates to screenshot pixels by screenshot width / the screen's own width: the
  menu is laid out at its own Auto Scale, so Window.getGuiScale() (2) put the probe on the background (menufix2-1102).
- After `getInput().resizeWindow(1600, 900)` + GUI 2 the window reported an 800-wide GUI while the screen was laid out
  854 wide (and the PNG was 1600 px), so a screenshot's pixels-per-GUI-unit from `getGuiScaledWidth` landed every rect
  below its target and 695 read 0 changed pixels (2026-10-11). Take the scale from the open screen's own `width`.
- To lay a mod screen out at another size, `Screen.init(w, h)`/`resize(w, h)` do not work: Auto Scale's mixin divides
  both arguments (400 came back as 800 in 1076, 2026-10-22). Set `s.width` and `Mod.call(s, "init")`, measure in that
  same client call, then restore the same way.

## Screenshots and pixel counts

- A screenshot pixel count with a FIXED color window is fragile: 388's first window missed a translucent fill blended
  over stone and its second counted peach sunrise sky uncovered by a 1 px edge shift. Diff each frame against a no-draw
  frame of the same scene and classify only changed pixels (`ui/BreakerDisplayCases.countOrange`), and look at the PNGs.
  An EXACT compare against that frame fails too: the superflat grass brightens a few levels between shots as the day
  runs, and 389-ui-crosshair's first run counted 5,000 "changed" pixels for an 80-pixel cross. Count a pixel as changed
  only above a summed RGB delta (389 uses > 30), then the exact counts hold (80, 112 outline, 240, 36).
- Two runs of a menu screenshot case never match byte for byte: the backdrop margin around the panel shows the animated
  title panorama, and the header search box's caret blinks. To prove a change left a theme pixel-identical (green-v2,
  2026-10-15: 940/946/947 on main vs branch), diff the shots and require every differing pixel to sit in the outer 3% of
  the frame or on the caret - both were the only differences there.
- Screenshot pixel samples on the Interactive Map must sit clear of the hover tooltip (12 GUI px right of and above the
  cursor, ~55 px tall for a room): 851's inner corner sampled the tooltip's background (262320 / 27221D) at zoom 1 and
  now zooms 4x on the tile first. A HUD map fill count must skip fills nested in another: the Player Head marker (12
  units plus a black frame, default on) is room-sized and was counted as a room by 1015-noamm-map (mapfail-1104).
- An enchanted item drawn on the HUD (the mana bar's enchanted book icon) changes between any two screenshots: its glint
  moves. 892's first run counted 192 "changed" px for overflow mana 0 against none, all in the icon (2026-10-12). Diff
  from past the icon.
- Health and Mana Bars have no flat color since mod bars-2 (Bold/Sleek gradients, frame, icon), so an exact-color pixel
  search finds nothing. Use `ui/BarPixels`: the fill by its TINT, searched only inside the painter's fill area (the
  superflat ground's olive is 0.09 from yellow's tint and came in through a rounded corner), mapped back to the element
  box by the painter's insets. 407/441-444/476/393/399 use it.
- `effect give @a <effect> <s> <amp> true` (hideParticles) also hides that effect's HUD icon: MobEffectInstance takes
  showIcon from visible, so 1102-ui-hide-effects-hud's first runs drew no icons with the hide switch OFF. Give HUD-icon
  effects with `false`. Night Vision brightens the whole world, so a frame with it never matches a frame without (31,000
  "changed" px).
- The Termism fake cursor shows only while Auto Terminals drives the board (Melody idles between rows), so a pixel check
  that samples three fixed moments can see no cursor (1102-menu-termism-ss-melody, 26.2 and 26.3):
  `TermismStreamSafeCases.shot` waits, bounded, for `FakeCursor.active` first.

## Screens and settings a test builds

- `mod/Quiet` leaves some configs changed only in memory (AuctionConfig, BridgeConfig, ClickTranslate, ModChat,
  PartyData, Supporters: 617's first run, 2026-10-08), so anything that reloads configs from disk (a profile load) flips
  them back. And `new InventoryScreen(player)` in a creative world becomes the creative inventory in its init: compare
  against the screen that is up afterwards, not the object you passed.
- A `SignEditScreen` built in a test needs a sign entity with `setLevel(mc.level)` and
  `setAllowedPlayerEditor(player uuid)` at his feet: its `tick()` asks the entity whether he is too far away, which NPEs
  with no level and crashed the client ("Ticking screen", 862's first run, 2026-10-12).
