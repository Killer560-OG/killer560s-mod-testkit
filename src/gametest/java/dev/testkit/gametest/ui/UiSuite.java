package dev.testkit.gametest.ui;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.List;

/**
 * WP4 entrypoint: client UI, commands and config (singleplayer, no server). Scenario names start `3NN-ui-`;
 * `-Psuite=ui` selects them all, `-Pscenario=ui-smoke` only the smoke group (301-306, both jars, under 3 minutes).
 *
 * <pre>
 * title screen:  340 main menu theme, 330 ModPaths.migrateAll, 310 config file round trip, 311 config setters,
 *                320 profiles save/export/import/apply, 380 Auto Scale (window sizes, drawn size, clicks)
 * singleplayer:  301 every ModScreen tab, 302 search, 303 toggles, 304 HUD editor, 305 every mod Screen,
 *                306 client commands, 350 termism, 360 client visuals, 307 /profit hub and trackers,
 *                385 Interactive Map input/panel, 386 mod-menu sliders driven by real input + no overlapping rows
 *                (and the sim room Filters panel: chips wrap, no overlap, all reachable),
 *                387 AP3 node editor (type dropdown, per-type fields saved, hotbar item pick, no overlaps),
 *                388 Breaker Aura Display x Box Style each draw (screenshot pixel counts, a pick behind a wall),
 *                389 Custom Crosshair replaces vanilla's and draws exactly the pixels it is set to, editor preview,
 *                390 Wither Doors Style / Fill Opacity / Fill Color draw (screenshot pixels, alpha, through walls, reload),
 *                391 Auto Close Chest / Auto Blood Camp cheat-only tabs, rows, tooltips, legit jar without the code,
 *                392 Blood Camp look, line start, predicted spot, countdown sounds,
 *                393 Health and Mana Bars tab: no scale control, every row reachable behind its parent, wired,
 *                tooltipped; an old jar's save draws the bar at the same pixel size (TESTKIT_BARS_EXPORT / seedConfig),
 *                394 every HUD element's editor box against the bounds of what it draws (slack 3 units a side),
 *                395 Dungeon Map Player Heads (his and a teammate's skin face, no-skin teammate keeps the arrow,
 *                heading ticks, Interactive Map too) and the outlined arrow on a green and a brown room, reload,
 *                401 Custom Scoreboard lists: drag / trash / Add by real mouse input change the saved and DRAWN
 *                order, auto-scroll, per-line options, reload, old toggle saves migrate to the same drawn board
 *                (TESTKIT_SCOREBOARD_EXPORT on the old jar, -PseedConfig on the new), no overlaps,
 *                399 HUD editor resize handles / cursors / snapping (real mouse drags, Auto Scale 0.5 and 1) and the
 *                Stat Bars Vitality + XP readouts and Classic Display migration ({@link HudEditorCases}),
 *                407 Health and Mana Bars Layout: Predefined areas round the hotbar measured on screenshots at Auto
 *                Scale 0.5 and 1 (shared width, clear of the vanilla rows), real-mouse drags between areas and onto
 *                Hidden, Custom positions untouched, old configs stay Custom ({@link StatBarsLayoutCases}),
 *                425 every Bazaar product's icon source and the paper fallbacks named ({@link BazaarBrowserCases};
 *                424, the old browser's layout, retired 2026-10-07 for menu 481),
 *                427-432 Pack Disabler: models through vanilla's resolver ON/OFF, the pack push left to vanilla, the
 *                missing-texture command, a chest at GUI 2, a player's resource pack beating both vanilla-look and our
 *                textures, Bazaar icons from the same table ({@link PackDisablerCases}),
 *                451-454 Inventory Theme on the hotbar (vanilla overlays kept, line width, colors, scale), its
 *                settings round trip, the Storage Overlay centered at six window/GUI sizes, and the Amber / Dark /
 *                Light themes measured on screenshots ({@link InvStorageCases})
 *                441-447 killer560's 2026-10-07 HUD report: Health and Mana Bars behind an open inventory, the
 *                absorption segment and Hypixel's gold health text, one scale in Predefined, room round a bar's number
 *                at GUI 2 and 4, the map's Extra Info text size and the Split Timers kept off the map, "Total: X (Y)",
 *                the dungeon board's Solo/Keys lines and the quiet unknown-line notice ({@link HudFixCases})
 *                471-476 killer560's 2026-10-07 22:08 polish report: held-item name Shown / Hidden Over Bars / Hidden,
 *                Line Width in screen pixels at GUI 2 and 3 (and old unit widths converted), one shared line between
 *                touching slots (chest, inventory, hotbar), the armor column against the model frame, the bar number
 *                centered to the pixel ({@link PolishCases})
 *                581-587 killer560's 2026-10-08 inventory batch: Item Protect's star (pixels) and Slot Lock's removal +
 *                migration, the Inventory Sorter's layouts menu by real input, Custom Items by real clicks, the Cosmetics
 *                category ({@link InvBatchCases})
 *                541-545 Command Shortcuts: built-in rows show only name + ON/OFF (no text beside or under them, no
 *                overlap, expansions in the tooltip), the Custom section's add/edit/rename/off/delete through the tab
 *                with live registration and reload, refused names, and the 306 sweep with custom roots present
 *                ({@link CmdShortcutsCases}; 544 sends, in the Hx session)
 *                511-514 killer560's 2026-10-07 menu layout report: Crosshair in General, no combined folders, every tab
 *                once, cheat-only tabs and sections after every legit one, tooltips unchanged, screenshots at GUI 2
 *                ({@link MenuLayoutCases})
 *                519 Home cleanup (2026-10-15): no Reboot button, 4x2 buttons, short version line, cards in his fixed order
 *                ({@link DocMenuCases}); 515-518 killer560's 2026-10-14 menu order list: tabs alphabetical in every category (cheat block last),
 *                the card's switch first in every tab, Dungeon Queue's card ON while either feature is, and the five
 *                tabs that lost their "as a whole" switch keep their old files' meaning ({@link MenuOrderCases})
 *                611-618 killer560's 2026-10-08 HUD / menu / profiles list: the Edit HUD key only with no screen,
 *                Edit HUD without its panels and their settings in Home, Edit Bars, HUD Scale sizing the mod menu,
 *                the blank profile and the share folder ({@link HudMenuProfilesCases})
 *                671-675 Held Item Outline: off controls, styles/colors/width/alpha from screenshots, hands, hotbar and
 *                third person untouched, settings; 676 Outline Side near/far/both, 677 one screenshot per setting
 *                ({@link HeldOutlineCases})
 *                940-947 the Option A mod menu: screenshots, card switches flip the config, a card opens its drawer,
 *                favorites survive a restart, Ctrl F search, no sidebar counts, color presets and Custom colors
 *                ({@link MenuACases})
 *                955 every color picker's Copy / Paste / hex box / Ctrl+C / Ctrl+V / Recent row, between two different
 *                settings, proven on disk and after a restart ({@link ColourCopyCases})
 * end:           370 deny lists (no child process, hooks in force)
 * </pre>
 *
 * Before any case: the QUIET profile (network features off) and SkyblockGate off, so nothing is refused for not
 * being on Skyblock. The whole run is watched for child processes (ProcWatch).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class UiSuite implements FabricClientGameTest {

    static final String[] TITLE_CASES = {"1222-ui-boot-release110", "340-ui-mainmenu", "330-ui-migrate", "1222-ui-release110", "1223-ui-release2612", "1223-ui-cache-badentry", "310-ui-config-file-roundtrip",
            "1222-ui-config-badvalue", "1222-ui-config-atomic-save",
            "311-ui-config-setters", "1216-ui-config-setters-enumstr", "320-ui-profiles", "1216-ui-profile-reload-all", "1102-ui-profile-streamer", "380-ui-autoscale",
            // title-262 (2026-10-13)
            "341-ui-title-widgets", "1116-ui-vanilla-menu"};
    static final String[] WORLD_CASES = {"301-ui-smoke-tabs", "302-ui-smoke-search", "303-ui-smoke-toggles", "1216-ui-toggle-saves",
            "304-ui-smoke-hud-editor", "305-ui-smoke-screens", "306-ui-smoke-commands", "350-ui-termism",
            "360-ui-visuals", "365-ui-overlay-draws", "307-ui-profit", "385-ui-interactive-map", "1206-ui-imap-legend", "386-ui-sliders",
            "387-ui-ap3-edit", "1215-ui-ap3-edit-autosave", "1216-ui-ap3-edit-typegrid", "1026-ui-ap3-angle-leapcounter", "1026-ui-ap3-blink-nodes", "1102-ui-ap3-crystal-height", "1110-ui-ap3-edit-layout", "1112-ui-ap3-preset", "388-ui-breaker-display", "1215-ui-solver-precise-outline", "389-ui-crosshair",
            "390-ui-wither-doors-fill", "391-ui-cheat-tabs", "392-ui-blood-camp", "1127-ui-aimbank-switch", "393-ui-stat-bars",
            "394-ui-hud-boxes", "1213-ui-hud-boxes-used", "395-ui-map-heads",
            "399-ui-hud-editor-resize", "399-ui-hud-editor-snap",
            "399-ui-stat-bars-vitality-xp", "407-ui-stat-bars-layout", "401-ui-scoreboard-editor",
            "1104-ui-mining-pulled-jar", "1104-ui-mining-pulled-menu", "1104-ui-mining-pulled-tabs",
            "1118-ui-sounddisabler-tab", "1118-ui-sounddisabler-screen", "1104-ui-mining-pulled-profit", "1104-ui-mining-chmap", "1105-ui-chmap-tab", "1104-ui-themematch-pixels", "1104-ui-themematch-audit", "1108-ui-lightcontrast", "1108-ui-salvage-highlight", "1113-ui-accadvisor", "1213-ui-accadv-soulbound", "1214-ui-accadv-layout", "1114-ui-accadv-drag", "1114-ui-accadv-mode", "1114-ui-accadv-copy", "1115-ui-bugcmd", "1124-ui-gardencopper", "1124-ui-gaps-rows", "1210-ui-dupclass-one-tab", "1211-ui-cardreset", "1211-ui-cardreset-menu", "1216-ui-cardreset-backup", "1211-ui-cardreset-crash", "1122-ui-bugreport-menu", "1122-ui-bugreport-parts", "1205-ui-bugreport-content", "1210-ui-bugreport-private", "1122-ui-bugreport-text", "1122-ui-bugreport-bg", "1118-ui-ttt-walkout-gone", "412-ui-no-new-tab", "413-ui-testing-variant",
            "1126-ui-testjar-no-mining-foraging", "1213-ui-antimacro-held", "1213-ui-wproutes-held", "1223-ui-spotcards", "1223-ui-spotcards-migrate", "1223-ui-spotcards-restart", "1213-ui-aura-delay-slider", "1126-ui-craftcost", "1126-ui-craftcost-real", "1126-ui-screenshot-edit", "1211-ui-tradetotal", "1216-ui-tradetotal-gridcoins", "1216-ui-lowball-traderating", "1216-ui-lowball-calc", "1216-ui-tradelog", "1222-ui-tradelog-flip", "1216-ui-lowball-partner", "1119-ui-chestvalue", "1125-ui-chestvalue-scroll", "1125-ui-chestvalue-minion", "1212-ui-valuehover", "1213-ui-tooltipstyle", "1108-ui-itemquality", "1108-ui-chestclick", "1108-ui-icedmobs", "1213-ui-iced-over-esp", "1108-ui-roomname",
            "1213-ui-screenshot-editor-cover", "1213-ui-screenshot-delete",
            "425-ui-bazaar-icons", "427-ui-pack-disabler-models",
            "428-ui-pack-disabler-pack-push", "430-ui-pack-disabler-screens",
            "431-ui-pack-disabler-user-pack", "432-ui-pack-disabler-bazaar", "1105-ui-goblin-egg-look", "1105-ui-boss-chooser",
            "1222-ui-online-look", "1222-ui-themed-frames",
            "433-ui-pack-disabler-refresh", "434-ui-pack-disabler-menu-maps", "1213-ui-pack-disabler-028", "1214-ui-pack-disabler-accessory-heads", "1216-ui-pack-disabler-flatart-heads",
            "451-ui-hotbar-theme", "1213-ui-hover-pulse", "452-ui-inventory-theme-settings", "453-ui-storage-overlay-centre",
            "454-ui-storage-overlay-themes",
            "441-ui-bars-under-screens", "1104-ui-barsedit-panel", "1209-ui-drillfuel-mining", "1110-ui-skillxp-text", "1104-ui-maniac-mana", "1117-ui-maniac-replay", "442-ui-bars-absorption", "443-ui-bars-predefined-scale", "444-ui-bars-padding",
            "445-ui-map-info", "446-ui-split-format", "447-ui-scoreboard-solo", "1216-ui-audit-npc-others", "1216-ui-audit-flipspeed-preload", "1216-ui-audit-hub-priority", "1216-ui-audit-tradelog-clear", "1216-ui-autosell-title-words", "1223-ui-lowball-soulbound"};
    /** killer560's 2026-10-07 22:08 polish report ({@link PolishCases}); 472 is in the menu suite. Own block for merges. */
    static final String[] POLISH_CASES = {"471-ui-held-item-name", "473-ui-inventory-line-pixels",
            "474-ui-inventory-shared-lines", "475-ui-inventory-armour-model", "476-ui-bars-text-centred"};
    /** killer560's 2026-10-07 menu layout report ({@link MenuLayoutCases}): structure, cheat order, tooltips, screenshots.
     *  Own block for merges. */
    static final String[] MENU_LAYOUT_CASES = {"511-ui-menu-layout", "512-ui-menu-cheat-order", "513-ui-menu-tooltips",
            "514-ui-menu-shots", "1209-ui-tooltips-all", "1213-ui-hover-every-control"};
    /** Map Extra Info in two rows with M/P/B (mod map-info-bat, {@link MapInfoBatCases}). Own block for merges. */
    static final String[] MAPINFO_CASES = {"524-ui-map-info-rows"};
    /** killer560's 2026-10-08 chat batch, the menu half ({@link ChatBatchUiCases}; the chat half is
     *  {@code chat/ChatBatchSuite}, 560-chat-session). Own block for merges. */
    static final String[] CHAT_CASES = {"565-ui-chat-voice-widget", "569-ui-chat-hider-tab"};
    /** Player Heads turned to the heading, arrow mode unchanged (mod map-heads, {@link MapHeadTurnCases}). Own block. */
    static final String[] MAPHEAD_CASES = {"600-ui-map-head-turn", "601-ui-map-arrow-turn"};
    /** killer560's 2026-10-08 dungeon list ({@link DungeonFixCases}): splits layout, Blood Camp stall, p3sim etherwarp.
     *  Own block for merges. */
    static final String[] DUNGEON_FIX_CASES = {"551-ui-splits-layout", "552-ui-blood-camp-stall", "553-ui-etherwarp-p3sim"};
    /** killer560's 2026-10-08 inventory batch ({@link InvBatchCases}); 583/585 are in the menu suite. Own block for merges. */
    static final String[] INV_BATCH_CASES = {"581-ui-itemprotect-star", "582-ui-slotlock-migration",
            "584-ui-invsort-editor", "586-ui-custom-items", "587-ui-cosmetics-category", "588-ui-invsort-fit",
            "589-ui-rarity-custom-items", "589-ui-rarity-pet-wheel", "589-ui-rarity-browser", "589-ui-rarity-storage",
            "1103-ui-invsort-list"};
    /** killer560's 2026-10-07 Command Shortcuts requests ({@link CmdShortcutsCases}); 544 is in the Hx session. Own block. */
    static final String[] CMD_SHORTCUTS_CASES = {"541-ui-cmd-shortcuts-builtin-rows", "542-ui-cmd-shortcuts-custom-edit",
            "543-ui-cmd-shortcuts-refused-names", "545-ui-cmd-shortcuts-sweep"};
    /** killer560's 2026-10-08 HUD / menu / profiles list ({@link HudMenuProfilesCases}). Own block for merges. */
    static final String[] HUD_MENU_PROFILES_CASES = {"611-ui-hud-key-screens", "612-ui-hud-editor-clean",
            "613-ui-hud-editor-settings", "614-ui-bars-editor", "615-ui-menu-hud-scale", "616-ui-menu-factor-math",
            "617-ui-profile-blank", "1223-ui-profile-blank-live-kept", "618-ui-profile-share", "1215-ui-config-module-folder"};
    /** killer560's 2026-10-08 Chat Keybinds + Command Shortcuts merge ({@link ChatKeybindsMergeCases}); 623-625 are in the
     *  Hx session. Own block for merges. */
    static final String[] CHAT_KEYBINDS_MERGE_CASES = {"621-ui-chat-keybinds-merged-tab", "622-ui-chat-keybinds-migration"};
    /** killer560's 2026-10-09 Held Item Outline ({@link HeldOutlineCases}). Own block for merges. */
    static final String[] HELD_OUTLINE_CASES = {"671-ui-held-outline-off", "672-ui-held-outline-styles",
            "673-ui-held-outline-hands", "674-ui-held-outline-hud", "675-ui-held-outline-settings",
            "676-ui-held-outline-sides", "677-ui-held-outline-gallery"};
    /** killer560's 2026-10-09 Leap Order default orders + pins ({@link LeapOrderCases}); 670 is in the menu suite.
     *  Own block for merges. */
    static final String[] LEAPORDER_CASES = {"666-ui-leaporder-defaults", "667-ui-leaporder-pins",
            "668-ui-leaporder-reset", "669-ui-leaporder-shots"};
    /** killer560's 2026-10-11 item / inventory UI list ({@link ItemUiCases}); 708 is in the menu suite. Own block. */
    static final String[] ITEM_UI_CASES = {"701-ui-invsearch-red-fill", "702-ui-invsearch-calculator", "1222-ui-invsearch-factorial",
            "703-ui-slotbinds-key-toggle", "1128-ui-slotbinds-many-to-one", "1128-ui-slotbinds-old-file",
            "1128-ui-slotbinds-invsort-editor", "1206-ui-slotbinds-per-layout", "704-ui-petwheel-no-slices-text-scale", "705-ui-itemprotect-hover-star-drops",
            "706-ui-gif-dvd-hidden-in-containers", "707-ui-storagesearch-equipment-wardrobe", "709-ui-itembrowser-tooltip",
            "710-ui-itembrowser-minion-tiers", "711-ui-itembrowser-neu-recipe", "712-ui-itembrowser-sort-and-bar"};
    /** killer560's 2026-10-15 small dungeon list ({@link SmallDungeonCases}): Thorn through-walls switches, one ESP wither color + legit tracer, Secrets HUD color. Own block. */
    static final String[] SMALL_DUNGEON_CASES = {"1051-ui-thorn-through-walls", "1213-ui-thorn-adaptive-spots", "1214-ui-thorn-remove-menu", "1052-ui-esp-colour-tracer", "1053-ui-secrets-hud-colour"};
    /** killer560's 2026-10-15 Slot Text + Personal Compactor/Deletor overlay ({@link SlotTextCases}). Own block for merges. */
    static final String[] SLOT_TEXT_CASES = {"960-ui-slottext-types", "961-ui-slottext-drawn", "962-ui-slottext-modes",
            "963-ui-compactor-contents", "964-ui-compactor-hover-drawn", "965-ui-compactor-modes", "966-ui-compactor-settings", "1104-ui-slottext-count", "1118-ui-slottext-essence"};
    static final String[] DUNGEON_B2_CASES = {"686-ui-blood-trigger", "687-ui-door-key-circle",
            "679-ui-ttt-prediction-misclicks", "680-ui-imap-binds-ticks", "681-ui-auto-kick-pf", "682-ui-dungeon-esp-switch", "1118-ui-esp-rows",
            "1214-ui-ragaxe-sections"};
    /** killer560's 2026-10-11 Auto Kick Judge By + Detect Queued Floor ({@link AutoKick2Cases}). Own block for merges. */
    static final String[] AUTOKICK2_CASES = {"801-ui-autokick-judge-by", "802-ui-autokick-detect-pf",
            "803-ui-autokick-joininstance-ignored", "804-ui-autokick-forged-queue", "805-ui-autokick-floor-source",
            "806-ui-autokick-floor-switch", "807-ui-autokick-populate"};
    /** killer560's 2026-10-18 to-do item 1, the Custom Party Finder ({@link PartyFinder1018Cases}). Own block for merges. */
    static final String[] PARTY_FINDER_1018_CASES = {"1018-pf-leader-accept", "1018-pf-joiner-accept", "1018-pf-dual-list",
            "1018-pf-requirements", "1018-pf-settings", "1018-pf-nokuudra", "1022-pf-dropdown", "1022-pf-no-label", "1209-pf-never-full"};
    /** 2026-11-01: the mod never opens or signs into NoammAddons' socket ({@link NoammNever1101Cases}). Own block for merges. */
    static final String[] NOAMM_NEVER_CASES = {"1101-noamm-never", "1112-mojang-budget", "1112-mojang-relay", "1204-ac-nodraw"};
    /** killer560's 2026-10-11 "left click forward, right click backward" for every cycling setting ({@link CycleButtonCases}). Own block. */
    static final String[] CYCLE_BACK_CASES = {"806-ui-cycle-buttons-both-ways"};
    /** killer560's 2026-11-01 "press enter should save that value" for every mod text box ({@link TextBoxEnterCases}). Own block. */
    static final String[] TEXTBOX_ENTER_CASES = {"1101-ui-textbox-enter", "1214-ui-textbox-auto", "1104-ui-block-colorpicker-drag", "1104-ui-defaults-off", "1104-ui-univfolders", "1209-ui-textbox-labels"};
    /** killer560's 2026-10-14 to-do batch: defaults on, removed toggles gone ({@link DocSmall1014Cases}). Own block. */
    static final String[] DOC_SMALL_CASES = {"807-ui-doc-small-1014"};
    /** killer560's 2026-11-01 small to-do items (mod doc-small-1101, {@link DocSmall1101Cases}). Own block for merges. */
    static final String[] DOC_SMALL_1101_CASES = {"1101-ds-chat-history", "1101-ds-bugged", "1101-ds-confine-mouse",
            "1101-ds-held-item", "1104-ui-helditem-stuck", "1105-ui-invsearch-click", "1101-ds-dvd", "1101-ds-edit-hud-bars", "1101-ds-ping-colors", "1101-ds-streamer",
            "1101-ds-tab-texts", "1101-ds-chocolate", "1101-ds-nickhider", "1101-ds-mage-beam", "1109-ui-magebeam-own-shot", "1209-ui-magebeam-hide", "1101-ds-commands"};
    /** killer560's 2026-11-01 command removals (mod cmdclean-1101, {@link CmdClean1101Cases}). Own block for merges. */
    static final String[] CMDCLEAN_1101_CASES = {"1101-cmdclean-gone", "1101-cmdclean-reach"};
    /** killer560's 2026-10-15 Dungeon Map list (mod map-overhaul-1015, {@link MapOverhaulCases}). Own block for merges. */
    static final String[] MAP_OVERHAUL_CASES = {"1015-ui-switch-align", "1015-ui-map-tab", "1015-ui-map-themes",
            "1015-ui-door-key-style", "1216-ui-map-noamm-exact"};
    /** The Option A mod menu (mod menu-a, {@link MenuACases}): shots, card switch, drawer, favorites, search, counts.
     *  Own block for merges. */
    static final String[] MENU_A_CASES = {"940-ui-menu-a-shots", "941-ui-menu-a-cards", "942-ui-menu-a-drawer",
            "943-ui-menu-a-favourites", "944-ui-menu-a-search", "945-ui-menu-a-no-counts", "946-ui-menu-a-themes",
            "947-ui-menu-a-custom-colour"};
    /** killer560's 2026-10-13 menu and settings list (mod doc-menu, {@link DocMenuCases}). Own block for merges. */
    static final String[] DOC_MENU_CASES = {"980-ui-docmenu-home", "981-ui-docmenu-mod-hud", "982-ui-docmenu-auto-update",
            "983-ui-docmenu-masters", "984-ui-docmenu-bold-name", "985-ui-docmenu-hud-scale-live",
            "986-ui-docmenu-drawer-reopens", "987-ui-docmenu-cycle-halves", "988-ui-docmenu-calculator",
            "989-ui-docmenu-saved-themes"};
    /** The Profiles page redesign (mod menu-profiles-ctrlf, {@link MenuProfilesCases}). Own block for merges. */
    static final String[] MENU_PROFILES_CASES = {"948-ui-menu-profiles-page", "1223-ui-profile-load-no-stall",
            "1223-ui-profile-page-no-stall"};
    /** killer560's 2026-10-15 custom names + profiles list (mod names-profiles-1015, {@link NamesProfilesCases}; 1553 is in
     *  {@link MenuProfilesCases}). Own block for merges. */
    static final String[] NAMES_PROFILES_CASES = {"1550-ui-np-command-names", "1551-ui-np-rank", "1552-ui-np-shared-names",
            "1553-ui-np-profile-rename-quiet"};
    /** Profiles carry everything, across jars (mod profiles-all, {@link ProfileDataCases}). Own block for merges. */
    static final String[] PROFILE_DATA_CASES = {"980-ui-profile-data-switch", "981-ui-profile-data-export",
            "982-ui-profile-import-robust", "983-ui-profile-old-format", "984-ui-profile-xfer-export",
            "985-ui-profile-xfer-import", "1112-ui-profile-shared-routes", "1123-ui-leaporder-profile-kept",
            ProfileFiles1223Cases.IMPORT, ProfileFiles1223Cases.ON_DISK};
    /** Screen sweep B: standalone screens in the menu theme + Screen Theme (mod sweep-b, {@link ScreenSweepBCases}).
     *  Own block for merges. */
    static final String[] SWEEP_B_CASES = {"1020-ui-sweepb-profit", "1021-ui-sweepb-storage-search",
            "1022-ui-sweepb-run-log", "1023-ui-sweepb-invsort", "1024-ui-sweepb-custom-items", "1025-ui-sweepb-screen-theme"};
    /** killer560's 2026-10-12 Edit HUD key / Croesus batch ({@link HudKey2Cases}). Own block for merges. */
    /** Container overlays in Edit HUD only within 10 s (mod hud-key-3, {@link HudKey2Cases#containerGrace}). Own block. */
    static final String[] HUD_KEY3_CASES = {"866-ui-container-overlay-grace",
            // The Open Menu Key (mod open-key-1026, {@link OpenMenuKeyCases}).
            "1100-ui-open-menu-key"};
    static final String[] HUD_KEY2_CASES = {"862-ui-hud-key-typing", "863-ui-hud-key-over-container",
            "864-ui-croesus-split", "865-ui-container-overlays"};
    /** killer560's 2026-10-11 leap-menu batch, the editor half ({@link LeapWizardCases}); 821-825 are in the menu
     *  suite. Own block for merges. */
    static final String[] LEAP2_CASES = {"826-ui-leap-wizard", "1123-ui-leaporder-class-dropdown", "827-ui-leap-settings", "828-ui-leap-shots",
            // Fast/Auto Leap pages (mod leapmenu-1102, LeapMenuCases)
            "1102-ui-leapmenu-pages", "1102-ui-leapmenu-oldconfig", "1102-ui-leapmenu-search", "1102-ui-leapmenu-shots"};
    /** killer560's 2026-10-15 to-do: /class + /leaporder, Class Overrides folded into the Leap Order, the editor's layout,
     *  Party Finder styles and the custom style editor ({@link LeapQueueCases}). Own block for merges. */
    static final String[] LEAPQUEUE_CASES = {"1071-ui-class-commands", "1072-ui-class-overrides-migrated",
            "1073-ui-leaporder-layout", "1074-ui-pf-queue-styles", "1075-ui-pf-custom-editor",
            "1076-ui-leaporder-chat"}; // 1076: the editor's chat panel (LeapChatCases, 2026-10-21)
    /** killer560's 2026-10-12 Health and Mana Bars styles ({@link BarStyleCases}). Own block for merges. */
    static final String[] BAR_STYLE_CASES = {"891-ui-bars-style-fill", "892-ui-bars-style-overflow",
            "893-ui-bars-style-settings", "894-ui-bars-style-ghost", "895-ui-bars-style-shots",
            "896-ui-bars-style-editor", "898-ui-bars-menu", "1209-ui-hud-sbonly-bars",
            "899-ui-bars-his-icons"};
    /** Inventory Theme: every item centered in its slot frame (mod inv-theme-fix, {@link InvThemeCenterCases}). Own block. */
    static final String[] INV_THEME_CENTRE_CASES = {"897-ui-inventory-theme-item-centred"};
    /** The chroma waterfall (mod chroma-waterfall, {@link ChromaWaveCases}). Own block for merges. */
    static final String[] CHROMA_WAVE_CASES = {"971-ui-chroma-enchant-waterfall", "972-ui-chroma-scoreboard-border",
            "973-ui-chroma-crosshair"};
    /** Every Turbo-Crop VII tiers as Perfect chroma (mod turbo-chroma, {@link ChromaWaveCases#turboCrops}). Own block. */
    static final String[] TURBO_CHROMA_CASES = {"974-ui-chroma-turbo-crops", "1204-ui-enchant-hyperion-lore",
            "1213-ui-enchant-chat-show"};
    /** Item Protect's star on locked player heads (mod lockstar-heads, {@link LockStarHeadCases}). Own block. */
    static final String[] LOCKSTAR_HEAD_CASES = {"961-ui-lockstar-heads"};
    /** killer560's 2026-10-13 doc list, misc items ({@link DocMiscCases}). Own block for merges. */
    static final String[] DOC_MISC_CASES = {"1311-ui-scoreboard-numbers", "1312-ui-inventory-slot-outlines",
            "1313-ui-bars-default-thinner", "1314-ui-peek-chat", "1104-ui-peek-move", "1315-ui-loadouts-button"};
    /** killer560's 2026-10-13 dungeon list (mod doc-dungeons, {@link DocDungeonsCases}). Own block. */
    static final String[] DOC_DUNGEONS_CASES = {"981-ui-etherwarp-walk-in", "985-ui-leap-modes-targets",
            "986-ui-croesus-key-settings", "987-ui-map-leap-names"};
    /** The screen sweep, part C (mod sweep-c, {@link ScreenThemeCases}): every sweep-c screen in Amber and Light, and a
     *  screen's own Theme setting. Own block for merges. */
    static final String[] SCREEN_SWEEP_C_CASES = {"975-ui-screen-sweep-c-themes", "976-ui-screen-own-theme"};
    /** The Ribbon Trail (mod trail-ribbon, its own cosmetic since ribbon-cosmetic, {@link TrailRibbonCases}). Own block. */
    static final String[] TRAIL_RIBBON_CASES = {"1031-ui-trail-ribbon-line", "1032-ui-trail-ribbon-curve",
            "1033-ui-trail-ribbon-still", "1034-ui-trail-ribbon-settings", "1035-ui-trail-ribbon-gallery",
            "1040-ui-ribbon-cosmetic-tabs", "1041-ui-ribbon-camera-angles"};
    /** Etherwarp Overlay box: every camera-facing face drawn (mod ew-nearface, {@link EtherwarpFaceCases}). Own block. */
    /** Sweat Mode on the Home tab (mod sweat-mode, {@link DocMenuCases#sweatMode}). Own block for merges. */
    static final String[] SWEAT_CASES = {"1016-ui-sweat-mode"};
    /** killer560's 2026-10-18 menu and HUD list (mod todo-menu-hud-1018, {@link Doc1018MenuHudCases}). Own block for merges. */
    static final String[] DOC_1018_MENU_HUD_CASES = {
            "1018-ui-search-sum-enter",
            "1018-ui-menu-search-order",
            "1018-ui-theme-one-per-section",
            "1018-ui-chat-history",
            "1018-ui-loadout-open-key",
            "1018-ui-profiles-count",
            "1018-ui-home-sweat-once",
            "1018-ui-solver-highlights",
            "1018-ui-termism-menu",
            "1018-ui-spotify-lyrics",
            "1018-ui-peek-chat-modes",
            "1018-ui-voice-status",
            "1018-ui-inventory-hud-default",
            "1018-ui-inventory-hud-opacity",
            "1018-ui-pet-wheel-pages",
            "1018-ui-sim-keybinds-text",
            "1018-ui-performance-colors",
            "1018-ui-chat-hider-ban",
            "1018-ui-party-command-defaults",
            "1202-ui-party-defaults-v3",
            "1202-ui-chestvalue-positions",
            "1018-ui-inventory-theme-settings",
            "1018-ui-ribbon-in-cosmetics"};
    static final String[] EW_NEARFACE_CASES = {"1210-ui-etherwarp-precise", "1321-ui-etherwarp-box-faces", "1322-ui-etherwarp-walk",
            "1323-ui-etherwarp-back-edges", "1324-ui-etherwarp-nonfull", "1104-ui-etherwarp-thru"};
    /** On Teleport for the trails and the Auto Routes Progress HUD (mod trail-hud-1015, {@link TrailTeleportCases},
     *  {@link RoutesProgressHudCases}). Own block for merges. */
    static final String[] TRAIL_HUD_CASES = {"1042-ui-trail-teleport-ribbon", "1043-ui-trail-teleport-squares",
            "1044-ui-trail-teleport-settings", "1045-ui-routes-progress-content", "1046-ui-routes-progress-editor",
            "1047-ui-routes-progress-settings"};
    /** Shared trails (mod trail-share, {@link TrailShareCases}). Own block for merges. */
    static final String[] TRAIL_SHARE_CASES = {"1036-ui-trail-share-send", "1037-ui-trail-share-remote",
            "1038-ui-trail-share-hide", "1039-ui-trail-share-limits"};
    /** Play as Mob (mod todo-mobskin-1018, {@link MobSkinCases}). Own block for merges. */
    static final String[] MOB_SKIN_CASES = {"1018-mob-own", "1018-mob-scale", "1018-mob-share", "1018-mob-settings",
            "1018-mob-all"};
    /** killer560's 2026-10-14 menu order + independent masters list ({@link MenuOrderCases}). Own block for merges. */
    static final String[] MENU_ORDER_CASES = {"515-ui-menu-order", "516-ui-menu-order-settings",
            "517-ui-menu-queue-masters", "518-ui-menu-independent-masters",
            "519-ui-home-cleanup", "525-ui-menu-every-master", "526-ui-ban-report-text", "1214-ui-streamsafe-onlycertain", "1214-ui-hide-dependents", "1215-ui-hide-dependents-audit", "1208-ui-tab-spacing", "1209-ui-row-spacing", "1210-ui-multimode-blocks",
            "527-ui-thorn-triggerbot-fold", "528-ui-split-counting-legit", "529-ui-sidebar-scroll-spy",
            "530-ui-menu-real-switch", "1215-ui-tab-name-header", "539-ui-chat-history-switch", "540-ui-cape-switch", "1209-ui-off-banner", "1215-ui-off-banner-live",
            "1210-ui-profit-no-off-banner", "1210-ui-profile-keeps-marks",
            "1223-ui-reinv-delay-row", "1223-ui-reinv-delay-carry"};
    /** Predictive Rooms inside the Dungeon Map tab (mod todo-predict-ui-1018, {@link PredictInMapCases}). Own block for merges. */
    static final String[] PREDICT_IN_MAP_CASES = {"1018-predict-in-map"};
    /** Lever Aura merged into Secret Aura + Menu Theme on overlays (mod aura-themes-1015, {@link AuraThemeCases}). Own block for merges. */
    static final String[] AURA_THEME_CASES = {"1420-ui-secret-aura-merge", "1421-ui-overlay-themes"};
    /** Lights Device as its own cheat (mod lights-aura-1015, {@link LightsDeviceUiCases}). Own block for merges. */
    static final String[] LIGHTS_DEVICE_CASES = {"1475-ui-lights-device"};
    /** killer560's 2026-10-15 click sounds and short descriptions ({@link SoundDescCases}). Own block for merges. */
    static final String[] SOUND_DESC_CASES = {"1060-ui-card-descriptions", "1061-ui-descriptions-toggle",
            "1062-ui-editor-hint-narrow", "1063-ui-click-presets", "1064-ui-click-import", "1109-ui-soundfx", "1109-ui-soundfx-layout",
            "1118-ui-soundfx-options", "1118-ui-soundfx-volume", "1208-ui-soundfx-setall", "1208-ui-cards-compact"};
    /** killer560's 2026-10-15 Trajectories for shortbows (mod shortbow-traj-1015, {@link TrajectoryCases}). Own block. */
    static final String[] TRAJECTORY_CASES = {"1080-ui-traj-shortbow", "1081-ui-traj-terminator-spread",
            "1082-ui-traj-normal-bow-drawn-only", "1083-ui-traj-shortbows-setting", "1208-ui-traj-accuracy",
            "1208-ui-traj-entity-stop", "1209-ui-traj-thrown"};
    /** World-block cases that were in no list, so a run naming only them opened no world and ran 0 (lane-missing-leaprow-1120).
     *  Keep every {@code UiCase.run} name of the world block in some array. */
    static final String[] UNLISTED_1120 = {"1215-ui-salvage-accent", "1118-ui-imap-hudclick-gone", "1213-ui-itemlist-textures", "1108-ui-map-border-theme", "1108-ui-splittimers-columns", "1117-ui-pack-disabler-owner-looks", "1110-ui-leaprow", "1117-ui-reclaim-highlight", "1117-ui-reclaim-report", "1117-ui-reclaim-legit-no-cheat", "1109-ui-autokick-joined-other-party", "1216-ui-autokick-not-leader", "1109-ui-cmdprefix-names", "1109-ui-cmdprefix-alt", "1109-ui-cmdprefix-persist", "1118-ui-prefixopen", "1109-ui-autoclose-migrate", "1109-ui-ub-menumerges", "1109-ui-ub-darkchat", "1109-ui-ub-switches", "1109-ui-ub-cards", "1109-ui-ub-shortbows", "1109-ui-ub-friends", "1109-ui-ub-leapmodes", "1109-ui-ub-itemquality", "1109-ui-ub-ethershape", "1209-ui-ethoutline-line", "1109-ui-ub-chatsuggest", "1109-ui-ub-salvagebg", "1117-accbag-owned-missing", "1119-ui-search-caret", "955-ui-colour-copy-paste"};
    static final String DENY_CASE = "370-ui-deny";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (dev.testkit.harness.ScenarioList.active() || dev.testkit.harness.ModGate.missing() != null) {
            // ...and with killer560smod not loaded, the same loop gives every selected case its SKIP row.
            // List mode (-PlistScenarios): name the cases, open no world.
            for (String n : TITLE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : WORLD_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : POLISH_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MENU_LAYOUT_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MAPINFO_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MAP_OVERHAUL_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CHAT_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MAPHEAD_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DUNGEON_FIX_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : INV_BATCH_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CMD_SHORTCUTS_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : HUD_MENU_PROFILES_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CHAT_KEYBINDS_MERGE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : HELD_OUTLINE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : LEAPORDER_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : LEAP2_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : UNLISTED_1120) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : LEAPQUEUE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : ITEM_UI_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DUNGEON_B2_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SMALL_DUNGEON_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : AUTOKICK2_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CYCLE_BACK_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TEXTBOX_ENTER_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : ShareExtraUi1211Cases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : PARTY_FINDER_1018_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : NOAMM_NEVER_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_SMALL_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_SMALL_1101_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CMDCLEAN_1101_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : HUD_KEY2_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MENU_PROFILES_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SettingsWrite1223Cases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : PROFILE_DATA_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_MENU_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SWEEP_B_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : HUD_KEY3_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : BAR_STYLE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_DUNGEONS_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : INV_THEME_CENTRE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : CHROMA_WAVE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TRAIL_RIBBON_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TRAIL_SHARE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MOB_SKIN_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TRAIL_HUD_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : NAMES_PROFILES_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SOUND_DESC_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : MENU_ORDER_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : AURA_THEME_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : LIGHTS_DEVICE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : LOCKSTAR_HEAD_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_MISC_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TURBO_CHROMA_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SCREEN_SWEEP_C_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SWEAT_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DOC_1018_MENU_HUD_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : EW_NEARFACE_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : TRAJECTORY_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : DocMenu1101Cases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : KeybindMouseCases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : EffectsSearchCases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SliderCases.INF_CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : SearchSplit1202Cases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : PvJoinCases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : StorageSearchCases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            for (String n : ProtectStarCases.CASES) {
                dev.testkit.gametest.Scenario.skip(n);
            }
            dev.testkit.gametest.Scenario.skip(DENY_CASE);
            return;
        }
        boolean anyTitle = any(TITLE_CASES);
        boolean anyWorld = any(WORLD_CASES) || any(POLISH_CASES) || any(MAPINFO_CASES) || any(CHAT_CASES) || any(MAPHEAD_CASES)
                || any(DUNGEON_FIX_CASES) || any(INV_BATCH_CASES) || any(CMD_SHORTCUTS_CASES) || any(MENU_LAYOUT_CASES)
                || any(HUD_MENU_PROFILES_CASES) || any(CHAT_KEYBINDS_MERGE_CASES) || any(HELD_OUTLINE_CASES)
                || any(LEAPORDER_CASES) || any(LEAP2_CASES) || any(UNLISTED_1120) || any(LEAPQUEUE_CASES) || any(ITEM_UI_CASES) || any(DUNGEON_B2_CASES) || any(SLOT_TEXT_CASES) || any(SMALL_DUNGEON_CASES)
                || any(AUTOKICK2_CASES) || any(PARTY_FINDER_1018_CASES) || any(NOAMM_NEVER_CASES) || any(CYCLE_BACK_CASES) || any(TEXTBOX_ENTER_CASES) || any(ShareExtraUi1211Cases.CASES) || any(DOC_SMALL_CASES) || any(DOC_SMALL_1101_CASES) || any(CMDCLEAN_1101_CASES) || any(MENU_A_CASES) || any(HUD_KEY2_CASES)
                || any(HUD_KEY3_CASES) || any(BAR_STYLE_CASES) || any(INV_THEME_CENTRE_CASES) || any(CHROMA_WAVE_CASES)
                || any(SettingsWrite1223Cases.CASES)
                || any(MENU_PROFILES_CASES) || any(PROFILE_DATA_CASES) || any(LOCKSTAR_HEAD_CASES)
                || any(DOC_MENU_CASES) || any(DOC_MISC_CASES) || any(DOC_DUNGEONS_CASES) || any(TURBO_CHROMA_CASES)
                || any(SWEEP_B_CASES) || any(SCREEN_SWEEP_C_CASES) || any(TRAIL_RIBBON_CASES) || any(EW_NEARFACE_CASES) || any(SWEAT_CASES) || any(DOC_1018_MENU_HUD_CASES)
                || any(TRAIL_SHARE_CASES) || any(MENU_ORDER_CASES) || any(AURA_THEME_CASES) || any(TRAIL_HUD_CASES)
                || any(LIGHTS_DEVICE_CASES) || any(NAMES_PROFILES_CASES) || any(SOUND_DESC_CASES) || any(MAP_OVERHAUL_CASES)
                || any(TRAJECTORY_CASES) || any(MOB_SKIN_CASES) || any(PREDICT_IN_MAP_CASES)
                || any(DocMenu1101Cases.CASES) || any(KeybindMouseCases.CASES) || any(EffectsSearchCases.CASES) || any(SearchSplit1202Cases.CASES) || any(SliderCases.INF_CASES) || any(StorageSearchCases.CASES) || any(PvJoinCases.CASES) || any(ProtectStarCases.CASES);
        if (!anyTitle && !anyWorld && !UiCase.selected(DENY_CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        long suiteMark = LogTap.mark();
        Deny deny = Deny.load();
        try (ProcWatch watch = new ProcWatch()) {
            // Before QUIET changes any setting.
            UiCase.run(ctx, "1222-ui-boot-release110", Release110Cases::boot);
            List<String> quiet = ctx.computeOnClient(mc -> {
                List<String> done = Quiet.enabled() ? Quiet.apply() : List.of();
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return done;
            });
            System.out.println("[ui] QUIET profile: " + quiet.size() + " switch(es) off; SkyblockGate off; "
                    + (Mod.isCheat() ? "cheat" : "legit") + " jar");

            UiCase.run(ctx, "340-ui-mainmenu", MiscCases::mainMenu);
            UiCase.run(ctx, "330-ui-migrate", MiscCases::migrate);
            UiCase.run(ctx, "1222-ui-release110", Release110Cases::update);
            UiCase.run(ctx, "1223-ui-release2612", Release2612Cases::update);
            UiCase.run(ctx, "1223-ui-cache-badentry", CacheBadEntryCases::run);
            UiCase.run(ctx, "310-ui-config-file-roundtrip", ConfigSweep::fileLevel);
            UiCase.run(ctx, "1222-ui-config-badvalue", ConfigSweep::badValue);
            UiCase.run(ctx, "1222-ui-config-atomic-save", ConfigSweep::atomicSave);
            UiCase.run(ctx, "311-ui-config-setters", ConfigSweep::setterLevel);
            UiCase.run(ctx, "1216-ui-config-setters-enumstr", ConfigSweep::setterLevelEnumString);
            UiCase.run(ctx, "320-ui-profiles", MiscCases::profiles);
            UiCase.run(ctx, "1216-ui-profile-reload-all", ConfigSweep::profileReloadAll);
            // profreload-1102: a profile with Streamer Mode flipped changes it in memory, no restart
            UiCase.run(ctx, "1102-ui-profile-streamer", ProfileReloadCases::streamer);
            UiCase.run(ctx, "380-ui-autoscale", AutoScaleCases::autoScale);
            // title-262 (2026-10-13): no stray widget on the themed title screen, none overlapping
            UiCase.run(ctx, "341-ui-title-widgets", TitleWidgetCases::titleWidgets);
            UiCase.run(ctx, "1116-ui-vanilla-menu", VanillaMenuCases::vanillaMenu);

            if (anyWorld) {
                long worldStart = System.nanoTime();
                try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
                    ctx.waitTicks(40);
                    SafeWorld.apply(ctx);
                    double worldSeconds = (System.nanoTime() - worldStart) / 1e9;
                    long smokeStart = System.nanoTime();
                    UiCase.run(ctx, "301-ui-smoke-tabs", c -> TabSweep.tabs(c, deny));
                    UiCase.run(ctx, "302-ui-smoke-search", TabSweep::search);
                    UiCase.run(ctx, "303-ui-smoke-toggles", c -> TabSweep.toggles(c, deny));
                    UiCase.run(ctx, "1216-ui-toggle-saves", c -> TabSweep.toggleSaves(c, deny));
                    UiCase.run(ctx, "304-ui-smoke-hud-editor", ScreenSweep::hudEditor);
                    UiCase.run(ctx, "305-ui-smoke-screens", c -> ScreenSweep.allScreens(c, deny));
                    UiCase.run(ctx, "306-ui-smoke-commands", c -> CommandSweep.commands(c, deny));
                    double smokeSeconds = (System.nanoTime() - smokeStart) / 1e9;
                    System.out.println(String.format(java.util.Locale.ROOT,
                            "[ui] smoke group (301-306) took %.1f s after a %.1f s world start", smokeSeconds,
                            worldSeconds));
                    UiCase.run(ctx, "350-ui-termism", MiscCases::termism);
                    UiCase.run(ctx, "360-ui-visuals", MiscCases::visuals);
                    UiCase.run(ctx, "365-ui-overlay-draws", MiscCases::overlayDraws);
                    UiCase.run(ctx, "307-ui-profit", ProfitCases::profit);
                    UiCase.run(ctx, "385-ui-interactive-map", InteractiveMapCases::run);
                    UiCase.run(ctx, "1118-ui-imap-hudclick-gone", InteractiveMapCases::hudClickGone);
                    UiCase.run(ctx, "1206-ui-imap-legend", InteractiveMapCases::legend);
                    UiCase.run(ctx, "386-ui-sliders", c -> SliderCases.run(c, deny));
                    UiCase.run(ctx, "387-ui-ap3-edit", Ap3EditCases::run);
                    UiCase.run(ctx, "1215-ui-ap3-edit-autosave", Ap3EditCases::autosaveCase);
                    UiCase.run(ctx, "1216-ui-ap3-edit-typegrid", Ap3EditCases::typeGridCase);
                    // mod ap3-backwards-1026: a typed 167.9 stays 167.9, and the leapcounter: suffix (parse, save, reload,
                    // migration of the old Leap Counter node).
                    UiCase.run(ctx, "1026-ui-ap3-angle-leapcounter", Ap3AngleLeapCases::run);
                    // mod ap3-blink-1026: the Blink Charge / Blink Release nodes save, reload, edit and parse.
                    UiCase.run(ctx, "1026-ui-ap3-blink-nodes", Ap3BlinkNodeCases::run);
                    // mod zpew2-1101: the Crystal node's Height box in the AP3 node editor.
                    UiCase.run(ctx, "1102-ui-ap3-crystal-height", Ap3CrystalEditCases::run);
                    UiCase.run(ctx, "1110-ui-ap3-edit-layout", Ap3EditLayoutCases::run);
                    UiCase.run(ctx, "1112-ui-ap3-preset", Ap3PresetCases::run);
                    UiCase.run(ctx, "388-ui-breaker-display", BreakerDisplayCases::run);
                    UiCase.run(ctx, "1215-ui-solver-precise-outline", SolverPreciseCases::run);
                    UiCase.run(ctx, "389-ui-crosshair", CrosshairCases::run);
                    UiCase.run(ctx, "390-ui-wither-doors-fill", WitherDoorFillCases::run);
                    UiCase.run(ctx, "391-ui-cheat-tabs", CheatTabsCases::cheatTabs);
                    UiCase.run(ctx, "392-ui-blood-camp", CheatTabsCases::bloodCamp);
                    UiCase.run(ctx, "1127-ui-aimbank-switch", CheatTabsCases::aimBankSwitch);
                    UiCase.run(ctx, "393-ui-stat-bars", c -> StatBarsCases.run(c, deny));
                    UiCase.run(ctx, "394-ui-hud-boxes", HudBoxCases::run);
                    UiCase.run(ctx, "1213-ui-hud-boxes-used", HudBoxCases::used);
                    UiCase.run(ctx, "399-ui-hud-editor-resize", HudEditorCases::resize);
                    UiCase.run(ctx, "399-ui-hud-editor-snap", HudEditorCases::snap);
                    UiCase.run(ctx, "399-ui-stat-bars-vitality-xp", HudEditorCases::vitalityXp);
                    UiCase.run(ctx, "407-ui-stat-bars-layout", StatBarsLayoutCases::run);
                    UiCase.run(ctx, "395-ui-map-heads", MapHeadCases::run);
                    UiCase.run(ctx, "1213-ui-map-own-head", MapOwnHeadCases::run);
                    UiCase.run(ctx, "401-ui-scoreboard-editor", ScoreboardEditorCases::run);
                    // 411-ui-mining-shelved retired: mining was pulled onto main (mod chport-1104, 2026-11-04).
                    UiCase.run20(ctx, "1104-ui-mining-pulled-jar", MiningPulledCases::jar);
                    UiCase.run20(ctx, "1104-ui-mining-pulled-menu", MiningPulledCases::menu);
                    UiCase.run20(ctx, "1104-ui-mining-pulled-tabs", MiningPulledCases::tabs);
                    UiCase.run20(ctx, "1104-ui-mining-pulled-profit", MiningPulledCases::profit);
                    UiCase.run20(ctx, "1104-ui-mining-chmap", MiningPulledCases::chMap);
                    UiCase.run20(ctx, "1105-ui-chmap-tab", MiningPulledCases::chMapTab);
                    UiCase.run(ctx, "1118-ui-sounddisabler-tab", SoundDisabler1118Cases::tabCase);
                    UiCase.run(ctx, "1118-ui-sounddisabler-screen", SoundDisabler1118Cases::screenCase);
                    UiCase.run(ctx, "1124-ui-gaps-rows", GapsSoundsHud1124Cases::rows);
                    UiCase.run(ctx, "1209-ui-maskinv-order", GapsSoundsHud1124Cases::maskInvOrder);
                    UiCase.run(ctx, "1210-ui-dupclass-one-tab", GapsSoundsHud1124Cases::dupClassOneTab);
                    UiCase.run(ctx, "1211-ui-cardreset", CardResetCases::sweep);
                    UiCase.run(ctx, "1211-ui-cardreset-menu", CardResetCases::menu);
                    UiCase.run(ctx, "1216-ui-cardreset-backup", CardResetCases::backupPlace);
                    UiCase.run(ctx, "1214-ui-noresetpos", MenuRemovals1214Cases::noResetPosition);
                    UiCase.run(ctx, "1214-ui-reset-spots", MenuRemovals1214Cases::resetSpots);
                    UiCase.run(ctx, "1104-ui-themematch-pixels", ThemeMatchCases::pixels);
                    UiCase.run(ctx, "1104-ui-themematch-audit", ThemeMatchCases::audit);
                    UiCase.run(ctx, "1108-ui-map-border-theme", MapSplitThemeCases::mapBorder);
                    UiCase.run(ctx, "1108-ui-splittimers-columns", MapSplitThemeCases::splitColumns);
                    UiCase.run(ctx, "1108-ui-lightcontrast", ThemeMatchCases::lightContrast);
                    UiCase.run(ctx, "412-ui-no-new-tab", c -> NoNewTabCases.run(c, deny));
                    UiCase.run(ctx, "413-ui-testing-variant", TestingVariantCases::run);
                    UiCase.run(ctx, "425-ui-bazaar-icons", BazaarBrowserCases::icons);
                    UiCase.run(ctx, "427-ui-pack-disabler-models", PackDisablerCases::models);
                    UiCase.run(ctx, "428-ui-pack-disabler-pack-push", PackDisablerCases::packPush);
                    UiCase.run(ctx, "430-ui-pack-disabler-screens", PackDisablerCases::screens);
                    UiCase.run(ctx, "431-ui-pack-disabler-user-pack", PackDisablerCases::userPack);
                    UiCase.run(ctx, "432-ui-pack-disabler-bazaar", PackDisablerCases::bazaar);
                    UiCase.run(ctx, "1105-ui-goblin-egg-look", PackDisablerCases::goblinEggs);
                    UiCase.run(ctx, "1105-ui-boss-chooser", BossChooser1105Cases::run);
                    // online-screen-look-1222: the Online Now page (buttons inside the frame, a symbol per place) and the
                    // three sim screens that drew flat buttons
                    UiCase.run(ctx, "1222-ui-online-look", OnlineLook1222Cases::online);
                    UiCase.run(ctx, "1222-ui-themed-frames", OnlineLook1222Cases::frames);
                    UiCase.run(ctx, "433-ui-pack-disabler-refresh", PackDisablerCases::refresh);
                    UiCase.run(ctx, "434-ui-pack-disabler-menu-maps", PackDisablerCases::menuMaps);
                    UiCase.run(ctx, "1117-ui-pack-disabler-owner-looks", PackDisablerOwnerCases::ownerLooks);
                    UiCase.run(ctx, "1213-ui-itemlist-textures", ItemListTexCases::walk);
                    UiCase.run(ctx, "1213-ui-pack-disabler-028", PackDisabler028Cases::run);
                    UiCase.run(ctx, "1214-ui-pack-disabler-accessory-heads", AccessoryHeads1214Cases::run);
                    UiCase.run(ctx, "1216-ui-pack-disabler-flatart-heads", AccessoryHeads1214Cases::flatArt);
                    UiCase.run(ctx, "451-ui-hotbar-theme", InvStorageCases::hotbar);
                    UiCase.run(ctx, "1213-ui-hover-pulse", HoverPulse1213Cases::pulse);
                    UiCase.run(ctx, "452-ui-inventory-theme-settings", InvStorageCases::settings);
                    UiCase.run(ctx, "453-ui-storage-overlay-centre", InvStorageCases::storageCentre);
                    UiCase.run(ctx, "454-ui-storage-overlay-themes", InvStorageCases::storageThemes);
                    UiCase.run(ctx, "441-ui-bars-under-screens", HudFixCases::underScreens);
                    UiCase.run(ctx, "442-ui-bars-absorption", HudFixCases::absorption);
                    UiCase.run(ctx, "443-ui-bars-predefined-scale", HudFixCases::predefinedScale);
                    UiCase.run(ctx, "444-ui-bars-padding", HudFixCases::padding);
                    UiCase.run(ctx, "445-ui-map-info", HudFixCases::mapInfo);
                    UiCase.run(ctx, "446-ui-split-format", HudFixCases::splitFormat);
                    UiCase.run(ctx, "447-ui-scoreboard-solo", HudFixCases::scoreboardSolo);
                    UiCase.run(ctx, "1104-ui-barsedit-panel", BarsEditPanelCases::run);
                    UiCase.run(ctx, "1209-ui-drillfuel-mining", BarsEditPanelCases::drillFuelMining);
                    UiCase.run(ctx, "1110-ui-skillxp-text", BarsEditPanelCases::skillXpText);
                    UiCase.run(ctx, "1104-ui-maniac-mana", BarsEditPanelCases::maniacMana);
                    UiCase.run(ctx, "1117-ui-maniac-replay", BarsEditPanelCases::maniacReplay);
                    // ---- polish (471-476) ----
                    UiCase.run(ctx, "471-ui-held-item-name", PolishCases::heldItemName);
                    UiCase.run(ctx, "473-ui-inventory-line-pixels", PolishCases::linePixels);
                    UiCase.run(ctx, "474-ui-inventory-shared-lines", PolishCases::sharedLines);
                    UiCase.run(ctx, "475-ui-inventory-armour-model", PolishCases::armourModel);
                    UiCase.run(ctx, "476-ui-bars-text-centred", PolishCases::barTextCentred);
                    // ---- menu layout (511-514) ----
                    UiCase.run(ctx, "511-ui-menu-layout", MenuLayoutCases::structure);
                    UiCase.run(ctx, "512-ui-menu-cheat-order", c -> MenuLayoutCases.cheatOrder(c, deny));
                    UiCase.run(ctx, "513-ui-menu-tooltips", c -> MenuLayoutCases.tooltips(c, deny));
                    UiCase.run(ctx, "514-ui-menu-shots", MenuLayoutCases::screenshots);
                    UiCase.run(ctx, "1209-ui-tooltips-all", c -> MenuLayoutCases.tooltipsAll(c, deny));
                    UiCase.run(ctx, "1213-ui-hover-every-control", c -> HoverEveryControlCases.run(c, deny));
                    // ---- map info rows (524) ----
                    UiCase.run(ctx, "524-ui-map-info-rows", MapInfoBatCases::rows);
                    // ---- chat batch (565, 569) ----
                    UiCase.run(ctx, "565-ui-chat-voice-widget", ChatBatchUiCases::voiceWidget);
                    UiCase.run(ctx, "569-ui-chat-hider-tab", ChatBatchUiCases::hiderTab);
                    // ---- map head turn (600-601) ----
                    UiCase.run(ctx, "600-ui-map-head-turn", MapHeadTurnCases::heads);
                    UiCase.run(ctx, "601-ui-map-arrow-turn", MapHeadTurnCases::arrows);
                    // ---- dungeon-fixes (551-553) ----
                    UiCase.run(ctx, "551-ui-splits-layout", DungeonFixCases::splitsLayout);
                    UiCase.run(ctx, "552-ui-blood-camp-stall", DungeonFixCases::bloodCampStall);
                    UiCase.run(ctx, "553-ui-etherwarp-p3sim", DungeonFixCases::etherwarpP3sim);
                    // ---- inventory batch (581-587) ----
                    UiCase.run(ctx, "581-ui-itemprotect-star", InvBatchCases::star);
                    UiCase.run(ctx, "582-ui-slotlock-migration", InvBatchCases::slotLockGone);
                    UiCase.run(ctx, "584-ui-invsort-editor", InvBatchCases::invsortEditor);
                    UiCase.run(ctx, "586-ui-custom-items", InvBatchCases::customItems);
                    UiCase.run(ctx, "587-ui-cosmetics-category", InvBatchCases::cosmeticsCategory);
                    UiCase.run(ctx, "588-ui-invsort-fit", InvSortFitCases::fit);
                    UiCase.run(ctx, "589-ui-rarity-custom-items", InvSortFitCases::customItems);
                    UiCase.run(ctx, "589-ui-rarity-pet-wheel", ItemUiCases::petWheelRarity);
                    UiCase.run(ctx, "589-ui-rarity-browser", ItemUiCases::browserRarity);
                    UiCase.run(ctx, "589-ui-rarity-storage", InvStorageCases::storageRarity);
                    UiCase.run(ctx, "1103-ui-invsort-list", InvSortListCases::list);
                    // ---- command shortcuts (541-545) ----
                    UiCase.run(ctx, "541-ui-cmd-shortcuts-builtin-rows", CmdShortcutsCases::builtinRows);
                    UiCase.run(ctx, "542-ui-cmd-shortcuts-custom-edit", CmdShortcutsCases::customEdit);
                    UiCase.run(ctx, "543-ui-cmd-shortcuts-refused-names", CmdShortcutsCases::refusals);
                    UiCase.run(ctx, "545-ui-cmd-shortcuts-sweep", c -> CmdShortcutsCases.sweepWithCustoms(c, deny));
                    // ---- HUD / menu / profiles (611-618) ----
                    UiCase.run(ctx, "611-ui-hud-key-screens", HudMenuProfilesCases::keyScreens);
                    UiCase.run(ctx, "612-ui-hud-editor-clean", HudMenuProfilesCases::editorClean);
                    UiCase.run(ctx, "613-ui-hud-editor-settings", HudMenuProfilesCases::editorSettings);
                    UiCase.run(ctx, "614-ui-bars-editor", HudMenuProfilesCases::barsEditor);
                    UiCase.run(ctx, "615-ui-menu-hud-scale", HudMenuProfilesCases::menuScale);
                    UiCase.run(ctx, "616-ui-menu-factor-math", HudMenuProfilesCases::menuFactorMath);
                    UiCase.run(ctx, "617-ui-profile-blank", HudMenuProfilesCases::blankProfile);
                    UiCase.run(ctx, "1223-ui-profile-blank-live-kept", HudMenuProfilesCases::blankKeepsLive);
                    UiCase.run(ctx, "618-ui-profile-share", HudMenuProfilesCases::shareProfile);
                    UiCase.run(ctx, "1215-ui-config-module-folder", HudMenuProfilesCases::configFolders);
                    // ---- chat keybinds merge (621-622) ----
                    UiCase.run(ctx, "621-ui-chat-keybinds-merged-tab", ChatKeybindsMergeCases::mergedTab);
                    UiCase.run(ctx, "622-ui-chat-keybinds-migration", ChatKeybindsMergeCases::migration);
                    // ---- trajectories for shortbows (1080-1083) ----
                    UiCase.run(ctx, "1080-ui-traj-shortbow", TrajectoryCases::shortbow);
                    UiCase.run(ctx, "1081-ui-traj-terminator-spread", TrajectoryCases::terminatorSpread);
                    UiCase.run(ctx, "1082-ui-traj-normal-bow-drawn-only", TrajectoryCases::normalBow);
                    UiCase.run(ctx, "1083-ui-traj-shortbows-setting", TrajectoryCases::settings);
                    UiCase.run(ctx, "1208-ui-traj-accuracy", TrajectoryCases::accuracy);
                    UiCase.run(ctx, "1208-ui-traj-entity-stop", TrajectoryCases::entityStop);
                    UiCase.run(ctx, "1209-ui-traj-thrown", TrajectoryCases::thrown);
                    // ---- held item outline (671-675) ----
                    UiCase.run(ctx, "671-ui-held-outline-off", HeldOutlineCases::controls);
                    UiCase.run(ctx, "672-ui-held-outline-styles", HeldOutlineCases::styles);
                    UiCase.run(ctx, "673-ui-held-outline-hands", HeldOutlineCases::hands);
                    UiCase.run(ctx, "674-ui-held-outline-hud", HeldOutlineCases::hudAndCamera);
                    UiCase.run(ctx, "675-ui-held-outline-settings", c -> {
                        // a testing jar walks its normal menu (every tab counted tested for the case)
                        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
                            HeldOutlineCases.settings(c);
                        }
                    });
                    UiCase.run(ctx, "676-ui-held-outline-sides", HeldOutlineCases::sides);
                    UiCase.run(ctx, "677-ui-held-outline-gallery", HeldOutlineCases::gallery);
                    // ---- leap order (666-669) ----
                    UiCase.run(ctx, "666-ui-leaporder-defaults", LeapOrderCases::defaults);
                    UiCase.run(ctx, "667-ui-leaporder-pins", LeapOrderCases::pinCase);
                    UiCase.run(ctx, "668-ui-leaporder-reset", LeapOrderCases::reset);
                    UiCase.run(ctx, "669-ui-leaporder-shots", LeapOrderCases::shots);
                    // ---- leap-menu batch, editor half (826-828) ----
                    UiCase.run(ctx, "826-ui-leap-wizard", LeapWizardCases::wizardCase);
                    UiCase.run(ctx, "1123-ui-leaporder-class-dropdown", LeapWizardCases::classDropdown);
                    UiCase.run(ctx, "827-ui-leap-settings", LeapWizardCases::settings);
                    UiCase.run(ctx, "828-ui-leap-shots", LeapWizardCases::shots);
                    // ---- Fast/Auto Leap pages: front, Universal Targets, Set Class Targets (mod leapmenu-1102) ----
                    UiCase.run(ctx, "1102-ui-leapmenu-pages", LeapMenuCases::pages);
                    UiCase.run(ctx, "1102-ui-leapmenu-oldconfig", LeapMenuCases::oldConfig);
                    UiCase.run(ctx, "1102-ui-leapmenu-search", LeapMenuCases::search);
                    UiCase.run(ctx, "1102-ui-leapmenu-shots", LeapMenuCases::shots);
                    UiCase.run(ctx, "1110-ui-leaprow", LeapMenuCases::leapRow);
                    UiCase.run(ctx, "1204-ui-p3leap-cycle", LeapMenuCases::p3Cycle);
                    // ---- /class + /leaporder, overrides folded in, editor layout, Party Finder styles (1071-1075) ----
                    UiCase.run(ctx, "1071-ui-class-commands", LeapQueueCases::commands);
                    UiCase.run(ctx, "1072-ui-class-overrides-migrated", LeapQueueCases::overridesGoneAndMigrated);
                    UiCase.run(ctx, "1073-ui-leaporder-layout", LeapQueueCases::layout);
                    UiCase.run(ctx, "1074-ui-pf-queue-styles", LeapQueueCases::queueStyles);
                    UiCase.run(ctx, "1075-ui-pf-custom-editor", LeapQueueCases::customEditor);
                    UiCase.run(ctx, "1076-ui-leaporder-chat", LeapChatCases::chatPanel);
                    // ---- item / inventory UI (701-712; 708 is in the menu suite) ----
                    UiCase.run(ctx, "701-ui-invsearch-red-fill", ItemUiCases::redFill);
                    UiCase.run(ctx, "702-ui-invsearch-calculator", ItemUiCases::calculator);
                    UiCase.run(ctx, "1222-ui-invsearch-factorial", ItemUiCases::calculatorForms); // mod calculator-factorial-1222
                    UiCase.run(ctx, "703-ui-slotbinds-key-toggle", ItemUiCases::slotBindsKey);
                    UiCase.run(ctx, "1128-ui-slotbinds-many-to-one", SlotBindsMulti1128Cases::manyToOne);
                    UiCase.run(ctx, "1128-ui-slotbinds-old-file", SlotBindsMulti1128Cases::oldFile);
                    UiCase.run(ctx, "1128-ui-slotbinds-invsort-editor", SlotBindsMulti1128Cases::sorterEditor);
                    UiCase.run(ctx, "1206-ui-slotbinds-per-layout", SlotBindsLayout1206Cases::perLayout);
                    UiCase.run(ctx, "704-ui-petwheel-no-slices-text-scale", ItemUiCases::petWheel);
                    UiCase.run(ctx, "705-ui-itemprotect-hover-star-drops", ItemUiCases::protectHoverAndDrops);
                    UiCase.run(ctx, "706-ui-gif-dvd-hidden-in-containers", ItemUiCases::overlaysHidden);
                    UiCase.run(ctx, "707-ui-storagesearch-equipment-wardrobe", ItemUiCases::equipmentWardrobeIndex);
                    UiCase.run(ctx, "1117-ui-reclaim-highlight", AutoReclaim1117UiCases::highlight);
                    UiCase.run(ctx, "1117-ui-reclaim-report", AutoReclaim1117UiCases::report);
                    UiCase.run(ctx, "1117-ui-reclaim-legit-no-cheat", AutoReclaim1117UiCases::legitNoCheat);
                    UiCase.run(ctx, "709-ui-itembrowser-tooltip", ItemUiCases::browserTooltip);
                    UiCase.run(ctx, "710-ui-itembrowser-minion-tiers", ItemUiCases::browserMinions);
                    UiCase.run(ctx, "711-ui-itembrowser-neu-recipe", ItemUiCases::browserRecipe);
                    UiCase.run(ctx, "712-ui-itembrowser-sort-and-bar", ItemUiCases::browserSortAndBar);
                    // ---- slot text + compactor preview (960-966) ----
                    UiCase.run(ctx, "960-ui-slottext-types", SlotTextCases::types);
                    UiCase.run(ctx, "961-ui-slottext-drawn", SlotTextCases::drawn);
                    UiCase.run(ctx, "1104-ui-slottext-count", SlotTextCases::countCorner);
                    UiCase.run(ctx, "1118-ui-slottext-essence", SlotTextCases::essenceLevel);
                    UiCase.run(ctx, "962-ui-slottext-modes", SlotTextCases::modes);
                    UiCase.run(ctx, "963-ui-compactor-contents", SlotTextCases::contentsRead);
                    UiCase.run(ctx, "964-ui-compactor-hover-drawn", SlotTextCases::hoverDrawn);
                    UiCase.run(ctx, "965-ui-compactor-modes", SlotTextCases::hoverModes);
                    UiCase.run(ctx, "966-ui-compactor-settings", SlotTextCases::compactorSettings);
                    // ---- dungeon-b2 (679-682, 686-687) ----
                    UiCase.run(ctx, "686-ui-blood-trigger", DungeonB2Cases::bloodTrigger);
                    UiCase.run(ctx, "687-ui-door-key-circle", DungeonB2Cases::doorKeyRing);
                    UiCase.run(ctx, "679-ui-ttt-prediction-misclicks", DungeonB2Cases::ticTacToe);
                    UiCase.run(ctx, "680-ui-imap-binds-ticks", DungeonB2Cases::interactiveMapBinds);
                    UiCase.run(ctx, "681-ui-auto-kick-pf", DungeonB2Cases::autoKick);
                    UiCase.run(ctx, "682-ui-dungeon-esp-switch", DungeonB2Cases::dungeonEsp);
                    UiCase.run(ctx, "1118-ui-esp-rows", DungeonB2Cases::espRows);
                    UiCase.run(ctx, "1214-ui-ragaxe-sections", DungeonB2Cases::ragAxeSections);
                    // ---- small-dungeon (1051-1053) ----
                    UiCase.run(ctx, "1051-ui-thorn-through-walls", SmallDungeonCases::thornThroughWalls);
                    UiCase.run(ctx, "1213-ui-thorn-adaptive-spots", SmallDungeonCases::thornAdaptiveSpots);
                    UiCase.run(ctx, "1214-ui-thorn-remove-menu", SmallDungeonCases::thornRemoveMenu);
                    UiCase.run(ctx, "1052-ui-esp-colour-tracer", SmallDungeonCases::espColourTracer);
                    UiCase.run(ctx, "1053-ui-secrets-hud-colour", SmallDungeonCases::secretsHudColour);
                    // ---- autokick-2 (801-805) ----
                    UiCase.run(ctx, "801-ui-autokick-judge-by", AutoKick2Cases::timeMode);
                    UiCase.run(ctx, "802-ui-autokick-detect-pf", AutoKick2Cases::detectPartyFinder);
                    UiCase.run(ctx, "803-ui-autokick-joininstance-ignored", AutoKick2Cases::joinInstanceIgnored);
                    UiCase.run(ctx, "804-ui-autokick-forged-queue", AutoKick2Cases::forgery);
                    UiCase.run(ctx, "805-ui-autokick-floor-source", AutoKick2Cases::floorSourceSettings);
                    UiCase.run(ctx, "806-ui-autokick-floor-switch", AutoKick2Cases::floorSwitch);
                    UiCase.run(ctx, "807-ui-autokick-populate", AutoKick2Cases::populate);
                    UiCase.run(ctx, "1109-ui-autokick-joined-other-party", AutoKick2Cases::joinedOtherParty);
                    UiCase.run(ctx, "1216-ui-autokick-not-leader", AutoKick2Cases::notLeader);
                    UiCase.run(ctx, "1212-ui-autokick-stale-times", AutoKick2Cases::staleStats);
                    // ---- Custom Party Finder (1018-pf-*) ----
                    UiCase.run(ctx, "1018-pf-leader-accept", PartyFinder1018Cases::leaderAccept);
                    UiCase.run(ctx, "1018-pf-joiner-accept", PartyFinder1018Cases::joinerAccept);
                    UiCase.run(ctx, "1018-pf-dual-list", PartyFinder1018Cases::dualList);
                    UiCase.run(ctx, "1018-pf-requirements", PartyFinder1018Cases::requirements);
                    UiCase.run(ctx, "1018-pf-settings", PartyFinder1018Cases::settings);
                    UiCase.run(ctx, "1018-pf-nokuudra", PartyFinder1018Cases::noKuudra);
                    UiCase.run(ctx, "1022-pf-dropdown", PartyFinder1018Cases::dropdown);
                    UiCase.run(ctx, "1022-pf-no-label", PartyFinder1018Cases::noLabel);
                    UiCase.run(ctx, "1209-pf-never-full", PartyFinder1018Cases::neverFull);
                    // ---- noamm-never (1101) ----
                    UiCase.run(ctx, "1101-noamm-never", NoammNever1101Cases::noammNever);
                    UiCase.run(ctx, "1112-mojang-budget", Mojang4291112Cases::budget);
                    UiCase.run(ctx, "1112-mojang-relay", Mojang4291112Cases::relay);
                    UiCase.run(ctx, "1204-ac-nodraw", AcNoDraw1204Cases::noDraw);
                    // ---- cycle-back (806) ----
                    UiCase.run(ctx, "806-ui-cycle-buttons-both-ways", c -> CycleButtonCases.cycleButtons(c, deny));
                    // ---- every mod text box: type + Enter saves (1101) ----
                    UiCase.run(ctx, "1101-ui-textbox-enter", c -> TextBoxEnterCases.enterSaves(c, deny));
                    UiCase.run(ctx, "1214-ui-textbox-auto", c -> TextBoxEnterCases.autoApply(c, deny));
                    UiCase.run(ctx, "1209-ui-textbox-labels", c -> TextBoxEnterCases.boxLabels(c, deny));
                    UiCase.run(ctx, "1104-ui-block-colorpicker-drag", ScanBlock1104Cases::colorPickerDrag);
                    UiCase.run(ctx, "1104-ui-defaults-off", DefaultsOff1104Cases::defaultsOff);
                    UiCase.run(ctx, "1211-ui-shareextra-card", ShareExtraUi1211Cases::card);
                    UiCase.run(ctx, "1211-ui-shareextra-notice", ShareExtraUi1211Cases::notice);
                    UiCase.run(ctx, "1109-ui-cmdprefix-names", CmdPrefix1109Cases::names);
                    UiCase.run(ctx, "1109-ui-cmdprefix-alt", CmdPrefix1109Cases::alt);
                    UiCase.run(ctx, "1109-ui-cmdprefix-persist", CmdPrefix1109Cases::persist);
                    UiCase.run(ctx, "1118-ui-prefixopen", CmdPrefix1109Cases::prefixOpen);
                    UiCase.run(ctx, "1108-ui-itemquality", FeatE1108Cases::itemQuality);
                    UiCase.run(ctx, "1108-ui-chestclick", FeatE1108Cases::chestClick);
                    UiCase.run(ctx, "1109-ui-autoclose-migrate", FeatE1108Cases::chestMigrate);
                    UiCase.run(ctx, "1108-ui-icedmobs", FeatE1108Cases::icedMobs);
                    UiCase.run(ctx, "1213-ui-iced-over-esp", FeatE1108Cases::icedOverEsp);
                    UiCase.run(ctx, "1215-ui-iced-boxstyle", FeatE1108Cases::icedBoxStyle);
                    UiCase.run(ctx, "1108-ui-roomname", FeatE1108Cases::roomName);
                    UiCase.run(ctx, "1109-ui-ub-menumerges", UntestBugs1109Cases::menuMerges);
                    UiCase.run(ctx, "1109-ui-ub-darkchat", UntestBugs1109Cases::darkChat);
                    UiCase.run(ctx, "1109-ui-ub-switches", UntestBugs1109Cases::newSwitches);
                    UiCase.run(ctx, "1209-ui-predict-end-card", UntestBugs1109Cases::predictEndCard);
                    UiCase.run(ctx, "1109-ui-ub-cards", UntestBugs1109Cases::cards);
                    UiCase.run(ctx, "1109-ui-ub-shortbows", UntestBugs1109MoreCases::shortbows);
                    UiCase.run(ctx, "1109-ui-ub-friends", UntestBugs1109MoreCases::friends);
                    UiCase.run(ctx, "1109-ui-ub-leapmodes", UntestBugs1109MoreCases::leapModes);
                    UiCase.run(ctx, "1109-ui-ub-itemquality", UntestBugs1109MoreCases::itemQualityContainer);
                    UiCase.run(ctx, "1109-ui-ub-ethershape", UntestBugs1109MoreCases::etherShape);
                    UiCase.run(ctx, "1209-ui-ethoutline-line", UntestBugs1109MoreCases::etherOutlineLine);
                    UiCase.run(ctx, "1109-ui-ub-chatsuggest", UntestBugs1109MoreCases::chatSuggestions);
                    UiCase.run(ctx, "1104-ui-univfolders", UniversalFolders1104Cases::moved);
                    UiCase.run(ctx, "1108-ui-salvage-highlight", Salvage1108Cases::salvage);
                    UiCase.run(ctx, "1109-ui-ub-salvagebg", Salvage1108Cases::salvageBackgrounds);
                    UiCase.run(ctx, "1215-ui-salvage-accent", Salvage1108Cases::salvageAccent);
                    UiCase.run(ctx, "1113-ui-accadvisor", AccAdvisor1113Cases::advisor);
                    UiCase.run(ctx, "1114-ui-accadv-drag", AccAdvisor1114Cases::drag);
                    UiCase.run(ctx, "1114-ui-accadv-mode", AccAdvisor1114Cases::mode);
                    UiCase.run(ctx, "1114-ui-accadv-copy", AccAdvisor1114Cases::copy);
                    UiCase.run(ctx, "1202-ui-accadv-costs", AccAdvisor1202Cases::costs);
                    UiCase.run(ctx, "1202-ui-accadv-options", AccAdvisor1202Cases::options);
                    UiCase.run(ctx, "1202-ui-accadv-plan", AccAdvisor1202Cases::plan);
                    UiCase.run(ctx, "1213-ui-accadv-soulbound", AccAdvisor1202Cases::soulbound);
                    UiCase.run(ctx, "1214-ui-accadv-layout", AccAdvisor1202Cases::layout);
                    UiCase.run(ctx, "1126-ui-testjar-no-mining-foraging", TestJarNoMiningForaging1126Cases::check);
                    UiCase.run(ctx, "1213-ui-antimacro-held", AntiMacroHeld1213Cases::check);
                    UiCase.run(ctx, "1213-ui-wproutes-held", WpRoutesHeld1213Cases::check);
                    UiCase.run(ctx, "1223-ui-spotcards", SpotCards1223Cases::cards);
                    UiCase.run(ctx, "1223-ui-spotcards-migrate", SpotCards1223Cases::migrate);
                    UiCase.run(ctx, "1223-ui-spotcards-restart", SpotCards1223Cases::restart);
                    UiCase.run(ctx, "1213-ui-aura-delay-slider", SliderCases::auraDelay);
                    UiCase.run(ctx, "1126-ui-craftcost", CraftCost1126Cases::craftCost);
                    UiCase.run(ctx, "1126-ui-screenshot-edit", ScreenshotEdit1126Cases::edit);
                    UiCase.run(ctx, "1213-ui-screenshot-editor-cover", ScreenshotCover1213Cases::cover);
                    UiCase.run(ctx, "1213-ui-screenshot-delete", ScreenshotCover1213Cases::delete);
                    UiCase.run(ctx, "1126-ui-craftcost-real", CraftCost1126Cases::realHover);
                    UiCase.run(ctx, "1211-ui-tradetotal", TradeTotal1211Cases::tradeTotal);
                    UiCase.run(ctx, "1216-ui-tradetotal-gridcoins", TradeTotal1211Cases::gridCoins);
                    UiCase.run(ctx, "1216-ui-autosell-title-words", SellTitle1216Cases::words);
                    UiCase.run(ctx, "1216-ui-lowball-traderating", Lowball1216Cases::tradeRating);
                    UiCase.run(ctx, "1216-ui-lowball-calc", Lowball1216Cases::calc);
                    UiCase.run(ctx, "1216-ui-tradelog", Lowball1216Cases::tradeLog);
                    UiCase.run(ctx, "1222-ui-tradelog-flip", TradeFlip1222Cases::flip);
                    UiCase.run(ctx, "1216-ui-audit-npc-others", FlipAudit1216UiCases::npcOthers);
                    UiCase.run(ctx, "1216-ui-audit-flipspeed-preload", FlipAudit1216UiCases::flipSpeedPreload);
                    UiCase.run(ctx, "1216-ui-audit-hub-priority", FlipAudit1216UiCases::hubPriority);
                    UiCase.run(ctx, "1216-ui-audit-tradelog-clear", FlipAudit1216UiCases::tradeLogClear);
                    UiCase.run(ctx, "1216-ui-lowball-partner", Lowball1216Cases::partner);
                    UiCase.run(ctx, "1223-ui-lowball-soulbound", LowballSoulbound1223Cases::soulbound);
                    UiCase.run(ctx, "1119-ui-chestvalue", ChestValue1119Cases::chestValue);
                    UiCase.run(ctx, "1125-ui-chestvalue-scroll", ChestValue1119Cases::scroll);
                    UiCase.run(ctx, "1125-ui-chestvalue-minion", ChestValue1119Cases::minion);
                    UiCase.run(ctx, "1212-ui-valuehover", ValueHover1212Cases::hover);
                    UiCase.run(ctx, "1213-ui-tooltipstyle", TooltipStyle1213Cases::missing);
                    UiCase.run(ctx, "1117-accbag-owned-missing", AccBag1117Cases::ownedMissing);
                    UiCase.run(ctx, "1115-ui-bugcmd", BugCmd1115Cases::bugCmd);
                    UiCase.run(ctx, "1124-ui-gardencopper", GardenCopper1124Cases::copper);
                    UiCase.run(ctx, "1122-ui-bugreport-menu", BugReportMenu1122Cases::menu);
                    UiCase.run(ctx, "1122-ui-bugreport-parts", BugReportParts1122Cases::parts);
                    UiCase.run(ctx, "1205-ui-bugreport-content", BugRepContent1205Cases::content);
                    UiCase.run(ctx, "1210-ui-bugreport-private", BugRepPrivate1210Cases::privacy);
                    UiCase.run(ctx, "1122-ui-bugreport-text", BugReportBackground1122Cases::text);
                    UiCase.run(ctx, "1122-ui-bugreport-bg", BugReportBackground1122Cases::background);
                    UiCase.run(ctx, "1118-ui-ttt-walkout-gone", TttWalkOut1118Cases::gone);
                    // ---- doc-small (807) ----
                    UiCase.run(ctx, "807-ui-doc-small-1014", DocSmall1014Cases::docSmall);
                    // ---- doc-small 1101 (1101-ds-*) ----
                    UiCase.run(ctx, "1101-ds-chat-history", DocSmall1101Cases::chatHistory);
                    UiCase.run(ctx, "1101-ds-bugged", DocSmall1101Cases::bugged);
                    UiCase.run(ctx, "1101-ds-confine-mouse", DocSmall1101Cases::confineMouse);
                    UiCase.run(ctx, "1101-ds-held-item", DocSmall1101Cases::heldItem);
                    UiCase.run(ctx, "1104-ui-helditem-stuck", HeldItemStuckCases::stuck);
                    UiCase.run(ctx, "1105-ui-invsearch-click", InvSearchClick1105Cases::click);
                    UiCase.run(ctx, "1119-ui-search-caret", SearchCaret1119Cases::caret);
                    UiCase.run(ctx, "1101-ds-dvd", DocSmall1101Cases::dvd);
                    UiCase.run(ctx, "1101-ds-edit-hud-bars", DocSmall1101Cases::editHudBars);
                    UiCase.run(ctx, "1101-ds-ping-colors", DocSmall1101Cases::pingColors);
                    UiCase.run(ctx, "1101-ds-streamer", DocSmall1101Cases::streamer);
                    UiCase.run(ctx, "1101-ds-tab-texts", DocSmall1101Cases::tabTexts);
                    UiCase.run(ctx, "1101-ds-chocolate", DocSmall1101Cases::chocolate);
                    UiCase.run(ctx, "1101-ds-nickhider", DocSmall1101Cases::nickhider);
                    UiCase.run(ctx, "1101-ds-mage-beam", DocSmall1101Cases::mageBeam);
                    UiCase.run(ctx, "1109-ui-magebeam-own-shot", DocSmall1101Cases::mageBeamOwnShot);
                    UiCase.run(ctx, "1209-ui-magebeam-hide", DocSmall1101Cases::mageBeamHide);
                    UiCase.run(ctx, "1101-ds-commands", DocSmall1101Cases::commands);
                    // ---- cmdclean 1101 ----
                    UiCase.run(ctx, "1101-cmdclean-gone", CmdClean1101Cases::gone);
                    UiCase.run(ctx, "1101-cmdclean-reach", CmdClean1101Cases::reach);
                    // ---- map-overhaul (1015) ----
                    UiCase.run(ctx, "1015-ui-switch-align", c -> MapOverhaulCases.switchAlign(c, deny));
                    UiCase.run(ctx, "1015-ui-map-tab", MapOverhaulCases::mapTab);
                    UiCase.run(ctx, "1015-ui-map-themes", MapOverhaulCases::mapThemes);
                    UiCase.run(ctx, "1015-ui-door-key-style", MapOverhaulCases::doorKeyStyle);
                    UiCase.run(ctx, "1216-ui-map-noamm-exact", NoammMap1216Cases::exact);
                    // ---- Option A menu (940-949) ----
                    UiCase.run(ctx, "940-ui-menu-a-shots", MenuACases::shots);
                    UiCase.run(ctx, "941-ui-menu-a-cards", MenuACases::cards);
                    UiCase.run(ctx, "942-ui-menu-a-drawer", MenuACases::drawer);
                    UiCase.run(ctx, "943-ui-menu-a-favourites", MenuACases::favourites);
                    UiCase.run(ctx, "944-ui-menu-a-search", MenuACases::search);
                    UiCase.run(ctx, "945-ui-menu-a-no-counts", c -> {
                        // a testing jar walks its normal menu (every tab counted tested for the case)
                        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
                            MenuACases.noCounts(c);
                        }
                    });
                    UiCase.run(ctx, "946-ui-menu-a-themes", MenuACases::themes);
                    UiCase.run(ctx, "947-ui-menu-a-custom-colour", MenuACases::customColour);
                    // ---- Profiles page (948) ----
                    UiCase.run(ctx, "948-ui-menu-profiles-page", MenuProfilesCases::page);
                    UiCase.run(ctx, "1223-ui-profile-load-no-stall", MenuProfilesCases::loadNoStall);
                    UiCase.run(ctx, "1223-ui-profile-page-no-stall", MenuProfilesCases::pageNoStall);
                    UiCase.run(ctx, "1223-ui-settings-off-thread", SettingsWrite1223Cases::offThread);
                    UiCase.run(ctx, "1223-ui-settings-slow-disk", SettingsWrite1223Cases::slowDisk);
                    // ---- killer560's 2026-10-13 menu list (980-989) ----
                    UiCase.run(ctx, "980-ui-docmenu-home", DocMenuCases::home);
                    UiCase.run(ctx, "981-ui-docmenu-mod-hud", DocMenuCases::modHud);
                    UiCase.run(ctx, "982-ui-docmenu-auto-update", DocMenuCases::autoUpdate);
                    UiCase.run(ctx, "983-ui-docmenu-masters", c -> {
                        // a testing jar walks its normal menu (every tab counted tested for the case)
                        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
                            DocMenuCases.masters(c);
                        }
                    });
                    UiCase.run(ctx, "984-ui-docmenu-bold-name", DocMenuCases::boldName);
                    UiCase.run(ctx, "985-ui-docmenu-hud-scale-live", DocMenuCases::hudScaleLive);
                    UiCase.run(ctx, "986-ui-docmenu-drawer-reopens", DocMenuCases::drawerReopens);
                    UiCase.run(ctx, "987-ui-docmenu-cycle-halves", DocMenuCases::cycleHalves);
                    UiCase.run(ctx, "988-ui-docmenu-calculator", DocMenuCases::calculator);
                    UiCase.run(ctx, "989-ui-docmenu-saved-themes", DocMenuCases::savedThemes);
                    // ---- color picker Copy / Paste / Recent (955) ----
                    UiCase.run(ctx, "955-ui-colour-copy-paste", ColourCopyCases::copyPaste);
                    // ---- Item Protect star on player heads (961) ----
                    UiCase.run(ctx, "961-ui-lockstar-heads", LockStarHeadCases::heads);
                    // ---- Item Protect Show Star switch (mod protectstar-1102, ProtectStarCases) ----
                    UiCase.run(ctx, ProtectStarCases.SHOW_STAR, ProtectStarCases::showStar);
                    UiCase.run(ctx, ProtectStarCases.TRADE, ProtectStarCases::starredTrade);
                    // ---- profiles carry everything, across jars (980-985) ----
                    UiCase.run(ctx, "980-ui-profile-data-switch", ProfileDataCases::switchAB);
                    UiCase.run(ctx, "981-ui-profile-data-export", ProfileDataCases::exportImport);
                    UiCase.run(ctx, "982-ui-profile-import-robust", ProfileDataCases::importRobust);
                    UiCase.run(ctx, "983-ui-profile-old-format", ProfileDataCases::oldFormat);
                    UiCase.run(ctx, "984-ui-profile-xfer-export", ProfileDataCases::xferExport);
                    UiCase.run(ctx, "985-ui-profile-xfer-import", ProfileDataCases::xferImport);
                    UiCase.run(ctx, "1112-ui-profile-shared-routes", ProfileDataCases::sharedRoutes);
                    UiCase.run(ctx, "1123-ui-leaporder-profile-kept", ProfileDataCases::leapOrderKept);
                    UiCase.run(ctx, ProfileDataCases.HELD_BINDS, ProfileDataCases::heldBinds);
                    UiCase.run(ctx, ProfileFiles1223Cases.IMPORT, ProfileFiles1223Cases::importShorts);
                    UiCase.run(ctx, ProfileFiles1223Cases.ON_DISK, ProfileFiles1223Cases::onDisk);
                    // ---- screen sweep B (1020-1025) ----
                    UiCase.run(ctx, "1020-ui-sweepb-profit", ScreenSweepBCases::profit);
                    UiCase.run(ctx, "1021-ui-sweepb-storage-search", ScreenSweepBCases::storageSearch);
                    UiCase.run(ctx, "1022-ui-sweepb-run-log", ScreenSweepBCases::runLog);
                    UiCase.run(ctx, "1023-ui-sweepb-invsort", ScreenSweepBCases::invsort);
                    UiCase.run(ctx, "1024-ui-sweepb-custom-items", ScreenSweepBCases::customItems);
                    UiCase.run(ctx, "1025-ui-sweepb-screen-theme", ScreenSweepBCases::screenTheme);
                    // ---- Edit HUD key / Croesus (862-865) ----
                    UiCase.run(ctx, "862-ui-hud-key-typing", HudKey2Cases::typing);
                    UiCase.run(ctx, "863-ui-hud-key-over-container", HudKey2Cases::overContainer);
                    UiCase.run(ctx, "864-ui-croesus-split", c -> {
                        // a testing jar walks its normal menu (every tab counted tested for the case)
                        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
                            HudKey2Cases.croesusSplit(c);
                        }
                    });
                    UiCase.run(ctx, "865-ui-container-overlays", HudKey2Cases::overlays);
                    // ---- container overlays only within 10 s (866) ----
                    UiCase.run(ctx, "866-ui-container-overlay-grace", HudKey2Cases::containerGrace);
                    // ---- Open Menu Key (1100, mod open-key-1026) ----
                    UiCase.run(ctx, "1100-ui-open-menu-key", OpenMenuKeyCases::openKey);
                    // ---- Health and Mana Bars styles (891-896) ----
                    UiCase.run(ctx, "891-ui-bars-style-fill", BarStyleCases::fill);
                    UiCase.run(ctx, "892-ui-bars-style-overflow", BarStyleCases::overflow);
                    UiCase.run(ctx, "893-ui-bars-style-settings", BarStyleCases::settings);
                    UiCase.run(ctx, "894-ui-bars-style-ghost", BarStyleCases::ghost);
                    UiCase.run(ctx, "895-ui-bars-style-shots", BarStyleCases::shots);
                    UiCase.run(ctx, "896-ui-bars-style-editor", BarStyleCases::editor);
                    UiCase.run(ctx, "898-ui-bars-menu", BarStyleCases::menu);
                    UiCase.run(ctx, "1209-ui-hud-sbonly-bars", BarStyleCases::sbOnly);
                    UiCase.run(ctx, "899-ui-bars-his-icons", BarStyleCases::hisIcons);
                    // ---- Inventory Theme item centering (897) ----
                    UiCase.run(ctx, "897-ui-inventory-theme-item-centred", InvThemeCenterCases::centred);
                    // ---- chroma waterfall (971-973) ----
                    UiCase.run(ctx, "971-ui-chroma-enchant-waterfall", ChromaWaveCases::enchantTooltip);
                    UiCase.run(ctx, "972-ui-chroma-scoreboard-border", ChromaWaveCases::scoreboardBorder);
                    UiCase.run(ctx, "973-ui-chroma-crosshair", ChromaWaveCases::crosshair);
                    // ---- killer560's 2026-10-13 doc list, misc (1311-1315) ----
                    UiCase.run(ctx, "1311-ui-scoreboard-numbers", DocMiscCases::scoreboardNumbers);
                    UiCase.run(ctx, "1312-ui-inventory-slot-outlines", DocMiscCases::slotOutlines);
                    UiCase.run(ctx, "1313-ui-bars-default-thinner", DocMiscCases::barsThinner);
                    UiCase.run(ctx, "1314-ui-peek-chat", DocMiscCases::peekChat);
                    UiCase.run(ctx, "1104-ui-peek-move", DocMiscCases::peekMove);
                    UiCase.run(ctx, "1315-ui-loadouts-button", DocMiscCases::loadoutsButton);
                    // ---- doc-dungeons, killer560's 2026-10-13 list (981-989) ----
                    UiCase.run(ctx, "981-ui-etherwarp-walk-in", DocDungeonsCases::etherwarpWalkIn);
                    UiCase.run(ctx, "985-ui-leap-modes-targets", DocDungeonsCases::leapSettings);
                    UiCase.run(ctx, "986-ui-croesus-key-settings", DocDungeonsCases::croesusKeys);
                    UiCase.run(ctx, "987-ui-map-leap-names", DocDungeonsCases::mapLeapNames);
                    // ---- every Turbo-Crop VII is Perfect chroma (974) ----
                    UiCase.run(ctx, "974-ui-chroma-turbo-crops", ChromaWaveCases::turboCrops);
                    UiCase.run(ctx, "1204-ui-enchant-hyperion-lore", ChromaWaveCases::hyperionLore);
                    UiCase.run(ctx, "1213-ui-enchant-chat-show", ChatShowEnch1213Cases::chatShow);
                    UiCase.run(ctx, "1214-ui-chat-show-price", ChatShowEnch1213Cases::chatPrice);
                    UiCase.run(ctx, "1214-ui-chat-show-scroll", ChatShowEnch1213Cases::chatScroll);
                    // ---- screen sweep, part C (975-976) ----
                    UiCase.run(ctx, "975-ui-screen-sweep-c-themes", ScreenThemeCases::sweep);
                    UiCase.run(ctx, "976-ui-screen-own-theme", ScreenThemeCases::ownTheme);
                    // ---- Ribbon trail (1031-1035) ----
                    UiCase.run(ctx, "1031-ui-trail-ribbon-line", TrailRibbonCases::line);
                    UiCase.run(ctx, "1032-ui-trail-ribbon-curve", TrailRibbonCases::curve);
                    UiCase.run(ctx, "1033-ui-trail-ribbon-still", TrailRibbonCases::stillAndSwitch);
                    UiCase.run(ctx, "1034-ui-trail-ribbon-settings", TrailRibbonCases::settings);
                    UiCase.run(ctx, "1035-ui-trail-ribbon-gallery", TrailRibbonCases::gallery);
                    UiCase.run(ctx, "1040-ui-ribbon-cosmetic-tabs", TrailRibbonCases::tabs);
                    UiCase.run(ctx, "1041-ui-ribbon-camera-angles", TrailRibbonCases::cameraAngles);
                    // ---- Etherwarp Overlay box faces (1321) ----
                    UiCase.run(ctx, "1016-ui-sweat-mode", DocMenuCases::sweatMode);
                    // ---- killer560's 2026-10-18 menu and HUD list (1018-ui-*) ----
                    UiCase.run(ctx, "1018-ui-search-sum-enter", Doc1018MenuHudCases::searchSumEnter);
                    UiCase.run(ctx, "1018-ui-menu-search-order", Doc1018MenuHudCases::menuSearchOrder);
                    UiCase.run(ctx, "1018-ui-theme-one-per-section", Doc1018MenuHudCases::themeOnePerSection);
                    UiCase.run(ctx, "1018-ui-chat-history", Doc1018MenuHudCases::chatHistory);
                    UiCase.run(ctx, "1018-ui-loadout-open-key", Doc1018MenuHudCases::loadoutOpenKey);
                    UiCase.run(ctx, "1018-ui-profiles-count", Doc1018MenuHudCases::profilesCount);
                    UiCase.run(ctx, "1018-ui-home-sweat-once", Doc1018MenuHudCases::homeSweat);
                    UiCase.run(ctx, "1018-ui-solver-highlights", Doc1018MenuHudCases::solverHighlights);
                    UiCase.run(ctx, "1018-ui-termism-menu", Doc1018MenuHudCases::termismMenu);
                    UiCase.run(ctx, "1018-ui-spotify-lyrics", Doc1018MenuHudCases::spotifyName);
                    UiCase.run(ctx, "1018-ui-peek-chat-modes", Doc1018MenuHudCases::peekModes);
                    UiCase.run(ctx, "1018-ui-voice-status", Doc1018MenuHudCases::voiceStatus);
                    UiCase.run(ctx, "1018-ui-inventory-hud-default", Doc1018MenuHudCases::inventoryHudDefault);
                    UiCase.run(ctx, "1018-ui-inventory-hud-opacity", Doc1018MenuHudCases::inventoryHudOpacity);
                    UiCase.run(ctx, "1018-ui-pet-wheel-pages", Doc1018MenuHudCases::petWheelPages);
                    UiCase.run(ctx, "1018-ui-sim-keybinds-text", Doc1018MenuHudCases::simKeybindsText);
                    UiCase.run(ctx, "1018-ui-performance-colors", Doc1018MenuHudCases::performanceColors);
                    UiCase.run(ctx, "1018-ui-chat-hider-ban", Doc1018MenuHudCases::chatHiderBan);
                    UiCase.run(ctx, "1018-ui-party-command-defaults", Doc1018MenuHudCases::partyCommandDefaults);
                    UiCase.run(ctx, "1202-ui-party-defaults-v3", Doc1018MenuHudCases::partyCommandDefaultsV3);
                    UiCase.run(ctx, "1202-ui-chestvalue-positions", Doc1018MenuHudCases::chestValuePositions);
                    UiCase.run(ctx, "1018-ui-inventory-theme-settings", Doc1018MenuHudCases::inventoryThemeSettings);
                    UiCase.run(ctx, "1018-ui-ribbon-in-cosmetics", Doc1018MenuHudCases::ribbonInCosmetics);
                    UiCase.run(ctx, "1321-ui-etherwarp-box-faces", EtherwarpFaceCases::run);
                    UiCase.run(ctx, "1322-ui-etherwarp-walk", EtherwarpFaceCases::walk);
                    UiCase.run(ctx, "1323-ui-etherwarp-back-edges", EtherwarpFaceCases::backEdges);
                    UiCase.run(ctx, "1324-ui-etherwarp-nonfull", EtherwarpFaceCases::nonFull);
                    UiCase.run(ctx, "1210-ui-etherwarp-precise", EtherwarpFaceCases::precise);
                    UiCase.run(ctx, "1104-ui-etherwarp-thru", EtherwarpFaceCases::thru);
                    // ---- On Teleport + Auto Routes Progress HUD (1042-1047) ----
                    UiCase.run(ctx, "1042-ui-trail-teleport-ribbon", TrailTeleportCases::ribbon);
                    UiCase.run(ctx, "1043-ui-trail-teleport-squares", TrailTeleportCases::squares);
                    UiCase.run(ctx, "1044-ui-trail-teleport-settings", TrailTeleportCases::settings);
                    UiCase.run(ctx, "1045-ui-routes-progress-content", RoutesProgressHudCases::content);
                    UiCase.run(ctx, "1046-ui-routes-progress-editor", RoutesProgressHudCases::editor);
                    UiCase.run(ctx, "1047-ui-routes-progress-settings", RoutesProgressHudCases::settings);
                    // ---- Shared trails (1036-1039) ----
                    UiCase.run(ctx, "1036-ui-trail-share-send", TrailShareCases::send);
                    UiCase.run(ctx, "1037-ui-trail-share-remote", TrailShareCases::remote);
                    UiCase.run(ctx, "1038-ui-trail-share-hide", TrailShareCases::hide);
                    UiCase.run(ctx, "1039-ui-trail-share-limits", TrailShareCases::limits);
                    // ---- Play as Mob (1018-mob-*) ----
                    UiCase.run(ctx, "1018-mob-own", MobSkinCases::own);
                    UiCase.run(ctx, "1018-mob-scale", MobSkinCases::scale);
                    UiCase.run(ctx, "1018-mob-share", MobSkinCases::share);
                    UiCase.run(ctx, "1018-mob-settings", MobSkinCases::settings);
                    UiCase.run(ctx, "1018-mob-all", MobSkinCases::all);
                    // ---- menu order + independent masters (515-517) ----
                    UiCase.run(ctx, "1550-ui-np-command-names", NamesProfilesCases::commandNames);
                    UiCase.run(ctx, "1551-ui-np-rank", NamesProfilesCases::rank);
                    UiCase.run(ctx, "1552-ui-np-shared-names", NamesProfilesCases::sharedNames);
                    UiCase.run(ctx, "1553-ui-np-profile-rename-quiet", MenuProfilesCases::renameAndQuiet);
                    UiCase.run(ctx, "515-ui-menu-order", MenuOrderCases::tabOrder);
                    UiCase.run(ctx, "516-ui-menu-order-settings", c -> MenuOrderCases.settingsOrder(c, deny));
                    UiCase.run(ctx, "517-ui-menu-queue-masters", MenuOrderCases::queueMasters);
                    UiCase.run(ctx, "518-ui-menu-independent-masters", MenuOrderCases::independentMasters);
                    UiCase.run(ctx, "519-ui-home-cleanup", DocMenuCases::homeCleanup);
                    // ---- every card's rows switched on alone, Ban Reports text (mod menufix-1102) ----
                    UiCase.run(ctx, "525-ui-menu-every-master", MasterSweepCases::everyMaster);
                    UiCase.run(ctx, "526-ui-ban-report-text", MasterSweepCases::banReportText);
                    UiCase.run(ctx, "1214-ui-streamsafe-onlycertain", StreamSafeCardCases::card);
                    UiCase.run(ctx, "1214-ui-hide-dependents", HideDependentsCases::hide);
                    UiCase.run(ctx, "1215-ui-hide-dependents-audit", HideDependentsCases::audit);
                    UiCase.run(ctx, "1223-ui-reinv-delay-row", ReinvDelay1223Cases::row);
                    UiCase.run(ctx, "1223-ui-reinv-delay-carry", ReinvDelay1223Cases::carry);
                    UiCase.run(ctx, "1208-ui-tab-spacing", TabSpacingCases::spacing);
                    UiCase.run(ctx, "1209-ui-row-spacing", TabSpacingCases::rowSpacing);
                    UiCase.run(ctx, "1210-ui-multimode-blocks", TabSpacingCases::multiModeBlocks);
                    // ---- Thorn Triggerbot in the Thorn tab, Split Timers Counting legit, sidebar scroll spy (mod menufix2-1102) ----
                    UiCase.run(ctx, "527-ui-thorn-triggerbot-fold", Menufix2Cases::thornTriggerbotFold);
                    UiCase.run(ctx, "528-ui-split-counting-legit", Menufix2Cases::splitCountingLegit);
                    UiCase.run(ctx, "529-ui-sidebar-scroll-spy", Menufix2Cases::sidebarScrollSpy);
                    // ---- a feature that can be off has a real switch; Chat History's switch (mod realswitch-1102) ----
                    UiCase.run(ctx, "530-ui-menu-real-switch", RealSwitchCases::everyRealSwitch);
                    UiCase.run(ctx, "1215-ui-tab-name-header", TabNameHeaderCases::noNameHeader);
                    UiCase.run(ctx, "539-ui-chat-history-switch", RealSwitchCases::chatHistory);
                    UiCase.run(ctx, "540-ui-cape-switch", RealSwitchCases::capeSwitch);
                    UiCase.run(ctx, "1209-ui-off-banner", OffBannerCases::offBanner);
                    UiCase.run(ctx, "1215-ui-off-banner-live", OffBannerCases::liveWhileOff);
                    UiCase.run(ctx, "1210-ui-profit-no-off-banner", AuditSmallFix1210Cases::profitCard);
                    UiCase.run(ctx, "1210-ui-profile-keeps-marks", AuditSmallFix1210Cases::profileKeepsMarks);
                    // ---- Lever Aura in Secret Aura + overlay Menu Themes (1420-1421) ----
                    UiCase.run(ctx, "1420-ui-secret-aura-merge", AuraThemeCases::secretAuraMerge);
                    UiCase.run(ctx, "1421-ui-overlay-themes", AuraThemeCases::overlayThemes);
                    // ---- Predictive Rooms inside the Dungeon Map tab (1018) ----
                    UiCase.run(ctx, "1018-predict-in-map", PredictInMapCases::run);
                    // ---- Lights Device, its own cheat (1475) ----
                    UiCase.run(ctx, "1475-ui-lights-device", LightsDeviceUiCases::lightsDevice);
                    // ---- click sounds + short descriptions (1060-1064) ----
                    UiCase.run(ctx, "1060-ui-card-descriptions", SoundDescCases::fit);
                    UiCase.run(ctx, "1061-ui-descriptions-toggle", SoundDescCases::toggle);
                    UiCase.run(ctx, "1062-ui-editor-hint-narrow", SoundDescCases::editorNarrow);
                    UiCase.run(ctx, "1063-ui-click-presets", SoundDescCases::presets);
                    UiCase.run(ctx, "1064-ui-click-import", SoundDescCases::imported);
                    UiCase.run(ctx, "1208-ui-cards-compact", SoundDescCases::compactCards);
                    UiCase.run(ctx, "1109-ui-soundfx", SoundFx1109Cases::effects);
                    UiCase.run(ctx, "1109-ui-soundfx-layout", SoundFx1109Cases::layout);
                    UiCase.run(ctx, "1208-ui-soundfx-setall", SoundFx1109Cases::setAll);
                    UiCase.run(ctx, "1118-ui-soundfx-options", SoundFx1118Cases::options);
                    UiCase.run(ctx, "1118-ui-soundfx-volume", SoundFx1118Cases::volume);
                    // ---- killer560's 2026-11-01 to-do Doc menu items (mod doc-menu-1101, DocMenu1101Cases) ----
                    UiCase.run(ctx, "1101-ui-docmenu-sections", DocMenu1101Cases::sections);
                    UiCase.run(ctx, "1101-ui-docmenu-scrollbar", DocMenu1101Cases::scrollbar);
                    UiCase.run(ctx, "1101-ui-docmenu-keybind", DocMenu1101Cases::keybind);
                    UiCase.run(ctx, "1101-ui-docmenu-etherwarp", DocMenu1101Cases::etherwarp);
                    UiCase.run(ctx, "1101-ui-docmenu-video-browser", DocMenu1101Cases::videoBrowser);
                    // ---- every key row takes a mouse button (mod keybindmouse-1102, KeybindMouseCases) ----
                    UiCase.run(ctx, KeybindMouseCases.WALK, c -> KeybindMouseCases.walk(c, deny));
                    UiCase.run(ctx, KeybindMouseCases.GAME, KeybindMouseCases::game);
                    UiCase.run(ctx, KeybindMouseCases.ESCAPE, KeybindMouseCases::escape);
                    // ---- Hide Potion Effects card and the menu search (mod effects-search-1102, EffectsSearchCases) ----
                    UiCase.run(ctx, "1102-ui-hide-effects", EffectsSearchCases::panel);
                    UiCase.run(ctx, "1102-ui-hide-effects-hud", EffectsSearchCases::hud);
                    UiCase.run(ctx, "1102-ui-hide-effects-config", EffectsSearchCases::config);
                    UiCase.run(ctx, "1102-ui-search-queries", EffectsSearchCases::searchQueries);
                    UiCase.run(ctx, "1102-ui-search-commands", EffectsSearchCases::searchCommands);
                    UiCase.run(ctx, "1102-ui-search-readme", EffectsSearchCases::searchReadme);
                    UiCase.run(ctx, "1125-ui-search-switch-fresh", EffectsSearchCases::searchSwitchFresh);
                    UiCase.run(ctx, "1205-modules-registry", EffectsSearchCases::modulesRegistry);
                    UiCase.run(ctx, "1205-modules-activities", EffectsSearchCases::modulesActivities);
                    UiCase.run(ctx, "1205-modules-autohooks", EffectsSearchCases::modulesAutoHooks);
                    UiCase.run(ctx, "1206-modules-libdungeon", EffectsSearchCases::modulesLibDungeon);
                    UiCase.run(ctx, "1206-modules-libitems", EffectsSearchCases::modulesLibItems);
                    UiCase.run(ctx, "1206-modules-libsocial", EffectsSearchCases::modulesLibSocial);
                    UiCase.run(ctx, ModuleCheat2Cases.NAME, ModuleCheat2Cases::run);
                    UiCase.run(ctx, "1206-modules-libscanner", EffectsSearchCases::modulesLibScanner);
                    UiCase.run(ctx, "1206-modules-libmovement", EffectsSearchCases::modulesLibMovement);
                    UiCase.run(ctx, "1206-modules-sim", EffectsSearchCases::modulesSim);
                    UiCase.run(ctx, "1202-ui-search-split", SearchSplit1202Cases::split);
                    UiCase.run(ctx, "1209-ui-infslider", SliderCases::infSliders);
                    UiCase.run(ctx, "1206-modules-mainmenu", EffectsSearchCases::modulesMainMenu);
                    UiCase.run(ctx, "1206-modules-hiders", EffectsSearchCases::modulesHiders);
                    UiCase.run(ctx, "1206-modules-libinventory", EffectsSearchCases::modulesLibInventory);
                    UiCase.run(ctx, "1206-modules-libmarket", EffectsSearchCases::modulesLibMarket);
                    UiCase.run(ctx, "1209-modules-cosmetics", EffectsSearchCases::modulesCosmetics);
                    UiCase.run(ctx, "1206-modules-ap3", EffectsSearchCases::modulesAp3);
                    UiCase.run(ctx, "1206-modules-blinkiw", EffectsSearchCases::modulesBlinkIw);
                    // ---- the Inventory Search bar never covers a slot or panel (mod storagesearch-1102) ----
                    UiCase.run(ctx, "1102-ui-storagesearch-overlay", StorageSearchCases::overlay);
                    UiCase.run(ctx, "1102-ui-storagesearch-screens", StorageSearchCases::screens);
                    UiCase.run(ctx, "1104-ui-pvjoin-link", PvJoinCases::link);
                    UiCase.run(ctx, "1104-ui-pvjoin-forged", PvJoinCases::forged);
                    UiCase.run(ctx, "1104-ui-pvjoin-off", PvJoinCases::off);
                    UiCase.run(ctx, "1108-ui-pvjoin-whole", PvJoinCases::whole);
                }
            }
            UiCase.run(ctx, DENY_CASE, c -> MiscCases.deny(c, watch, suiteMark));
        }
    }

    private static boolean any(String[] names) {
        for (String n : names) {
            if (UiCase.selected(n)) {
                return true;
            }
        }
        return false;
    }
}
