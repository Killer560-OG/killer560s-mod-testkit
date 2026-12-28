package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Friends List "Filter by" drop-down and per-friend /pv button (mod friendsfilter-1104; killer560, 2026-11-03: "inside the
 * custom friends list add a filter by button that filters by areas they are in ... only show areas that i actively have
 * friends in").
 * <ul>
 *   <li>1104-menu-friends-area-filter: six fake friends, three online areas, one offline and one with a stale area line
 *       from before they went offline. The drop-down lists exactly All plus the three areas (sorted); picking each with
 *       real clicks shows exactly the friends there; when the last friend of an area goes offline the area leaves the
 *       list, and a filter set to it falls back to All.</li>
 *   <li>1104-menu-friends-pv: a real click on a row's /pv button sends exactly one "/pv HxD" and nothing else.</li>
 * </ul>
 */
final class Friends1104Cases {

    private static final String FL_SCREEN = "social.FriendsListScreen";
    private static final String CFG = "social.FriendsListConfig";

    private Friends1104Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1104-menu-friends-area-filter", Friends1104Cases::areaFilter);
        MenuSuite.test(s, "1104-menu-friends-pv", Friends1104Cases::pv);
        MenuSuite.test(s, "1110-menu-friends-party-top", Friends1104Cases::partyTop);
        MenuSuite.test(s, "1108-menu-friends-scan-rows", Friends1104Cases::scanRows);
        MenuSuite.test(s, "1112-ui-fl-online-first", Friends1104Cases::onlineFirst);
        MenuSuite.test(s, "1212-menu-fl-sync-once", Friends1104Cases::syncOnce);
        MenuSuite.test(s, "1212-menu-lfg-catches-up", Friends1104Cases::lfgCatchesUp);
        MenuSuite.test(s, "1212-menu-friends-partial-sync", Friends1104Cases::partialSync);
        MenuSuite.test(s, "1222-menu-fl-forward", Friends1104Cases::flForward);
    }

    /** A sync that stopped part-way must not drop the friends it never reached, or their notes. */
    static void partialSync(Session c) throws Exception {
        String got = c.onClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            List<?> made = (List<?>) Mod.call(cfg, "applyRealSync", List.of("HxReadOne", "HxUnread"), false);
            try {
                made.get(1).getClass().getField("note").set(made.get(1), "keep me");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            Mod.call(cfg, "applyRealSync", List.of("HxReadOne"), true);
            Object kept = Mod.call(cfg, "byName", "HxUnread");
            String partial;
            try {
                partial = kept == null ? "gone" : String.valueOf(kept.getClass().getField("note").get(kept));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            Mod.call(cfg, "applyRealSync", List.of("HxReadOne"), false);
            String full = Mod.call(cfg, "byName", "HxUnread") == null ? "gone" : "kept";
            Mod.call(cfg, "applyRealSync", new ArrayList<String>(), false);
            return partial + "/" + full;
        });
        c.check(got.equals("keep me/gone"), "partial then full sync: " + got);
    }

    /** name, area (null: no line), online hint. */
    private static final Object[][] FRIENDS = {
            {"HxPalA", "SkyBlock - Hub", true},
            {"HxPalB", "SkyBlock - Hub", true},
            {"HxPalC", "SkyBlock - Garden", true},
            {"HxPalD", "Bedwars - Solo", true},
            {"HxPalE", "Offline", false},
            {"HxPalF", "SkyBlock - Mines", false}, // an old area line: offline now, so it must not make an area
    };

    private static void seed(Session c) {
        c.ctx().runOnClient(mc -> {
            List<String> names = new ArrayList<>();
            for (Object[] f : FRIENDS) {
                names.add((String) f[0]);
            }
            List<?> made = (List<?>) Mod.call(Mod.cfg(CFG), "applyRealSync", names, false);
            try {
                for (int i = 0; i < made.size(); i++) {
                    Object f = made.get(i);
                    f.getClass().getField("activity").set(f, FRIENDS[i][1]);
                    f.getClass().getField("activityAtMs").setLong(f, System.currentTimeMillis());
                    f.getClass().getField("onlineHint").set(f, FRIENDS[i][2]);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            Mod.setField("social.FriendsListScreen", "areaFilter", "All");
        });
    }

    private static AbstractWidget dropdown(Session c) {
        return c.onClient(mc -> {
            for (Object w : SocialCases.current(c).children()) {
                if (w.getClass().getSimpleName().equals("DropdownWidget")) {
                    return (AbstractWidget) w;
                }
            }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static List<String> labels(Session c) {
        AbstractWidget d = dropdown(c);
        c.check(d != null, "the Filter by drop-down is not on the screen");
        return d == null ? List.of() : c.onClient(mc -> (List<String>) Mod.call(d, "optionLabels"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> shownNames(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object f : (List<Object>) Mod.field(SocialCases.current(c), "visible")) {
                out.add((String) Mod.field(f, "name"));
            }
            return out;
        });
    }

    private static void clickGui(Session c, double gx, double gy) {
        double s = c.onClient(mc -> mc.getWindow().getGuiScale());
        c.ctx().getInput().setCursorPos(gx * s, gy * s);
        c.ctx().waitTicks(2);
        c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
        c.ctx().waitTicks(3);
    }

    /** Opens the drop-down with a real click and picks choice {@code index} with another. */
    private static void pick(Session c, int index) {
        AbstractWidget d = dropdown(c);
        clickGui(c, d.getX() + d.getWidth() / 2.0, d.getY() + d.getHeight() / 2.0);
        int[] box = c.onClient(mc -> (int[]) Mod.call(d, "optionBounds", index));
        c.check(box != null, "choice " + index + " is not in the open list");
        if (box != null) {
            clickGui(c, box[0] + box[2] / 2.0, box[1] + box[3] / 2.0);
        }
    }

    static void areaFilter(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            seed(c);
            SocialCases.open(c, FL_SCREEN);
            c.ctx().waitTicks(4);
            List<String> labels = labels(c);
            c.check(labels.equals(List.of("All", "Bedwars - Solo", "SkyBlock - Garden", "SkyBlock - Hub")),
                    "the drop-down should list All and the three online areas only, got " + labels);
            c.check(shownNames(c).size() == 6, "All should show all six friends, got " + shownNames(c));

            pick(c, 3);
            c.check(shownNames(c).equals(List.of("HxPalA", "HxPalB")), "Hub should show A and B, got " + shownNames(c));
            pick(c, 2);
            c.check(shownNames(c).equals(List.of("HxPalC")), "Garden should show C, got " + shownNames(c));
            pick(c, 1);
            c.check(shownNames(c).equals(List.of("HxPalD")), "Bedwars should show D, got " + shownNames(c));

            // D goes offline: Bedwars leaves the list and the filter (still on Bedwars) falls back to All.
            c.ctx().runOnClient(mc -> {
                for (Object f : (List<?>) Mod.call(Mod.cfg(CFG), "friends")) {
                    if ("HxPalD".equals(Mod.field(f, "name"))) {
                        try {
                            f.getClass().getField("onlineHint").set(f, Boolean.FALSE);
                        } catch (ReflectiveOperationException e) {
                            throw new AssertionError(e);
                        }
                    }
                }
            });
            c.ctx().waitTicks(8);
            labels = labels(c);
            c.check(labels.equals(List.of("All", "SkyBlock - Garden", "SkyBlock - Hub")),
                    "Bedwars should leave the list once nobody is there, got " + labels);
            c.check(shownNames(c).size() == 6, "the filter should fall back to All, got " + shownNames(c));
            c.note("drop-down: All + 3 areas, Hub=2 Garden=1 Bedwars=1 friends, Bedwars gone after its friend left");
        }
    }

    static void pv(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            seed(c);
            SocialCases.open(c, FL_SCREEN);
            c.ctx().waitTicks(4);
            pick(c, 1); // Bedwars: only HxPalD, row 0
            c.check(shownNames(c).equals(List.of("HxPalD")), "Bedwars should show D, got " + shownNames(c));
            Screen s = SocialCases.current(c);
            int[] row = c.onClient(mc -> Mod.row(s, "list", 0));
            double px = row[0] + row[2] - 3 - 40 - 4 - 13;
            List<String> sent = new CopyOnWriteArrayList<>();
            PacketTrace.tap = p -> {
                if (p instanceof ServerboundChatCommandPacket cmd) {
                    sent.add(cmd.command());
                }
            };
            c.onClient(mc -> { // a fresh install has the Profile Viewer switch OFF (pvlist-1202)
                Mod.set("profileviewer.ProfileViewerConfig", "setEnabled", true);
                Mod.staticCall("profileviewer.ProfileViewerFeature", "syncCommand");
                return null;
            });
            try {
                clickGui(c, px, row[1] + row[3] / 2.0);
                c.ctx().waitTicks(6);
            } finally {
                PacketTrace.stop();
            }
            Screen now = SocialCases.current(c);
            String open = now == null ? "none" : now.getClass().getSimpleName();
            c.check(sent.isEmpty(), "the /pv click must send nothing to the server (it is a client command), sent " + sent);
            c.check(open.equals("ProfileViewerScreen"), "the /pv click should open the mod's profile viewer, screen is " + open);
            c.note("/pv click sent " + sent + ", screen " + open);
        }
    }

    /** 1108: rows appear while a /fl scan is still walking (killer560: "it should update as it goes"). */
    static void scanRows(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(CFG), "applyRealSync", new ArrayList<String>(), false);
                Mod.setField("social.FriendsListSync", "walking", true);
                Mod.setField("social.FriendsListSync", "awaitingSinceMs", System.currentTimeMillis());
                Mod.setField("social.FriendsListScreen", "areaFilter", "All");
            });
            SocialCases.open(c, FL_SCREEN);
            c.ctx().waitTicks(4);
            try {
                feed(c, "Friends (Page 1 of 3) >>");
                feed(c, "ScanAlpha is currently offline");
                c.ctx().waitTicks(3);
                c.check(shownNames(c).equals(List.of("ScanAlpha")), "first row should show mid-scan, got " + shownNames(c));
                feed(c, "ScanBeta is in SkyBlock - Hub");
                c.ctx().waitTicks(3);
                c.check(shownNames(c).equals(List.of("ScanBeta", "ScanAlpha")), "second row (online first) should show mid-scan, got " + shownNames(c));
                boolean walking = c.onClient(mc -> (Boolean) Mod.staticCall("social.FriendsListSync", "isSyncing"));
                c.check(walking, "the scan must still be walking while the rows show (premise)");
                c.note("rows during scan: " + shownNames(c));
            } finally {
                c.ctx().runOnClient(mc -> Mod.staticCall("social.FriendsListSync", "endWalk"));
            }
        }
    }

    /** flsort-1112: during a sync, online friends sit first (then offline), each group by name, re-sorted as pages land. */
    static void onlineFirst(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(CFG), "applyRealSync", new ArrayList<String>(), false);
                Mod.setField("social.FriendsListSync", "walking", true);
                Mod.setField("social.FriendsListSync", "awaitingSinceMs", System.currentTimeMillis());
                Mod.setField("social.FriendsListScreen", "areaFilter", "All");
            });
            SocialCases.open(c, FL_SCREEN);
            c.ctx().waitTicks(4);
            try {
                feed(c, "Friends (Page 1 of 3) >>");
                feed(c, "AaOnline is in SkyBlock - Hub");
                feed(c, "BbOffline is currently offline");
                feed(c, "DdOffline is currently offline");
                c.ctx().waitTicks(3);
                c.check(shownNames(c).equals(List.of("AaOnline", "BbOffline", "DdOffline")), "page 1 order, got " + shownNames(c));
                feed(c, "CcOnline is in Dungeons - Floor VII");
                c.ctx().waitTicks(3);
                List<String> got = shownNames(c);
                c.check(got.equals(List.of("AaOnline", "CcOnline", "BbOffline", "DdOffline")), "online must come first mid-sync, got " + got);
                List<SocialCases.Txt> drawn = c.onClient(mc -> SocialCases.texts(mc, SocialCases.current(c)));
                int cc = topOf(drawn, "CcOnline"), bb = topOf(drawn, "BbOffline");
                c.check(cc >= 0 && bb >= 0 && cc < bb, "CcOnline must be drawn above BbOffline, texts " + drawn);
                feed(c, "EeOnline is in SkyBlock - Hub");
                c.ctx().waitTicks(3);
                got = shownNames(c);
                c.check(got.equals(List.of("AaOnline", "CcOnline", "EeOnline", "BbOffline", "DdOffline")), "after another page, got " + got);
                boolean walking = c.onClient(mc -> (Boolean) Mod.staticCall("social.FriendsListSync", "isSyncing"));
                c.check(walking, "the scan must still be walking (premise)");
                c.note("rows mid-sync: " + got);
            } finally {
                c.ctx().runOnClient(mc -> Mod.staticCall("social.FriendsListSync", "endWalk"));
            }
        }
    }

    /** /fl is asked when the screen opens, not again each time the same screen rebuilds (a row click, Back). */
    static void syncOnce(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            seed(c);
            List<String> sent = new CopyOnWriteArrayList<>();
            PacketTrace.tap = p -> {
                if (p instanceof ServerboundChatCommandPacket cmd && cmd.command().equals("fl")) {
                    sent.add(cmd.command());
                }
            };
            try {
                resetSync(c);
                SocialCases.open(c, FL_SCREEN);
                c.ctx().waitTicks(4);
                c.check(sent.size() == 1, "opening the screen should send /fl once (premise), sent " + sent.size());
                resetSync(c);
                c.ctx().runOnClient(mc -> Mod.call(dev.testkit.compat.McCompat.screen(mc), "rebuildWidgets"));
                c.ctx().waitTicks(4);
                c.check(sent.size() == 1, "a rebuild of the same screen asked /fl again, sent " + sent.size());
            } finally {
                PacketTrace.stop();
                resetSync(c);
            }
        }
    }

    /** With the custom list on, a subcommand it does not have (accept, list, best) still reaches the server as typed, once. */
    static void flForward(Session c) throws Exception {
        List<String> typed = List.of("fl accept HxPalA", "fl list 2", "fl best");
        List<String> sent = new CopyOnWriteArrayList<>();
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isEnabled"));
            PacketTrace.tap = p -> {
                if (p instanceof ServerboundChatCommandPacket cmd) {
                    sent.add(cmd.command());
                }
            };
            try {
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setEnabled", true));
                c.ctx().waitTicks(2);
                for (String line : typed) {
                    c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(line));
                    c.ctx().waitTicks(3);
                }
                c.check(sent.equals(typed), "typed " + typed + ", the server got " + sent);
            } finally {
                PacketTrace.stop();
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setEnabled", was));
            }
        }
    }

    private static void resetSync(Session c) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("social.FriendsListSync", "endWalk");
            Mod.setField("social.FriendsListSync", "lastSyncAtMs", 0L);
        });
    }

    /** An update that lands while he types in the search box shows at once, and he types on where he was. */
    static void lfgCatchesUp(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            SocialCases.open(c, "lfg.LfgScreen");
            Screen s = SocialCases.current(c);
            c.ctx().runOnClient(mc -> Mod.call(s, "openTab", Mod.enumValue("lfg.LfgCategory", "DUNGEONS")));
            c.ctx().waitTicks(4);
            c.check(c.onClient(mc -> Mod.field(s, "searchBox")) != null, "no search box on the listings page (premise)");
            c.ctx().runOnClient(mc -> {
                EditBox box = (EditBox) Mod.field(s, "searchBox");
                s.setFocused(box);
                box.setValue("carry");
                box.setCursorPosition(4);
                box.setHighlightPos(1);
            });
            c.ctx().waitTicks(4);
            String typing = "focused true, text 'carry', cursor 4, marked 'arr'";
            c.check(searchState(c, s).equals(typing), "before the update: " + searchState(c, s) + " (premise)");
            c.ctx().runOnClient(mc -> Mod.setField("lfg.LfgFeature", "version", (Integer) Mod.field("lfg.LfgFeature", "version") + 1));
            c.ctx().waitTicks(4);
            c.check(c.onClient(mc -> Mod.field(s, "seenVersion").equals(Mod.field("lfg.LfgFeature", "version"))),
                    "the update did not reach the screen while the search box had the focus");
            c.check(searchState(c, s).equals(typing), "the update changed the box he types in: " + searchState(c, s));
            c.ctx().runOnClient(mc -> s.charTyped(new CharacterEvent('u')));
            c.ctx().waitTicks(4);
            c.check(searchState(c, s).equals("focused true, text 'cuy', cursor 2, marked ''"),
                    "the next letter did not replace the marked ones: " + searchState(c, s));
        }
    }

    private static String searchState(Session c, Screen s) {
        return c.onClient(mc -> {
            EditBox box = (EditBox) Mod.field(s, "searchBox");
            return "focused " + (s.getFocused() == box && box.isFocused()) + ", text '" + box.getValue() + "', cursor "
                    + box.getCursorPosition() + ", marked '" + box.getHighlighted() + "'";
        });
    }

    /** The top of the first text drawn with {@code part} in it, or -1. */
    private static int topOf(List<SocialCases.Txt> drawn, String part) {
        for (SocialCases.Txt t : drawn) {
            if (t.s().contains(part)) return t.y();
        }
        return -1;
    }

    private static void feed(Session c, String line) {
        c.ctx().runOnClient(mc -> Mod.staticCall("social.FriendsListSync", "onGameLine", net.minecraft.network.chat.Component.literal(line)));
    }

    /** friendparty-1110: friends in the party sit first under an "In Party" header and a "Friends" divider; a party
     *  member who is not a friend is not listed; the setting OFF and an empty party both restore the plain order. */
    static void partyTop(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            seed(c);
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setPartyFriendsOnTop", true));
            SocialCases.open(c, FL_SCREEN);
            List<String> plain = List.of("HxPalA", "HxPalB", "HxPalC", "HxPalD", "HxPalE", "HxPalF");
            c.check(shownNames(c).equals(plain), "no party: the list should be the plain order, got " + shownNames(c));
            SocialCases.join(c, java.util.UUID.nameUUIDFromBytes("HxPalC".getBytes()), "HxPalC");
            SocialCases.join(c, java.util.UUID.nameUUIDFromBytes("HxPalE".getBytes()), "HxPalE");
            SocialCases.join(c, java.util.UUID.nameUUIDFromBytes("HxStranger".getBytes()), "HxStranger");
            c.waitUntil("friends regrouped after the party joins", mc -> shownNames(c).contains("In Party"), 80);
            List<String> want = List.of("In Party", "HxPalC", "HxPalE", "Friends", "HxPalA", "HxPalB", "HxPalD", "HxPalF");
            c.check(shownNames(c).equals(want), "party friends first under the header (and no stranger), got " + shownNames(c));
            List<String> drawn = c.onClient(mc -> SocialCases.texts(mc, SocialCases.current(c)).stream().map(SocialCases.Txt::s).toList());
            c.check(drawn.contains("In Party") && drawn.contains("Friends"), "both headers should be drawn, texts " + drawn);
            SocialCases.shot(c, "fl-party-top");
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setPartyFriendsOnTop", false));
            SocialCases.closeScreen(c);
            SocialCases.open(c, FL_SCREEN);
            c.check(shownNames(c).equals(plain), "setting OFF should restore the plain order, got " + shownNames(c));
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setPartyFriendsOnTop", true));
            SocialCases.leaveParty(c);
            c.waitUntil("friends ungrouped after the party left", mc -> !shownNames(c).contains("In Party"), 80);
            c.check(shownNames(c).equals(plain), "party left: plain order again, got " + shownNames(c));
        }
    }
}
