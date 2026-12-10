package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-social (mod ms1210-social): Auto Accept Invites, Best Friends, Friends List and Profile Viewer are modules.
 * Each module's presence must agree with what it brings: its Social card and its hover text.
 */
final class ModuleSocialCases {

    static final String NAME = "1210-modules-social";

    private ModuleSocialCases() {
    }

    static void run(LogicCase c) {
        // module id, its class, the cards it adds, one scoped hover (tab, label)
        String[][] rows = {
                {"autoacceptinvites", "partyinvites.AutoAcceptInvitesModule", "Auto Accept Invites", "Auto Accept Invites", "Only From Friends"},
                {"bestfriends", "social.BestFriendsModule", "Best Friends", "Best Friends", "Track Party Time"},
                {"friendslist", "social.FriendsListModule", "Friends List", "Friends List", "Party Friends On Top"},
                {"profileviewer", "profileviewer.ProfileViewerModule", "Profile Viewer", "Profile Viewer", "Theme"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[1]))) {
            c.note("SKIP: needs a jar from ms1210-social on (no such modules)");
            return;
        }
        List<String> social = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Social")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    social.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            for (String card : r[2].split(",")) {
                c.eq("the " + card + " card is in Social iff " + r[0] + " is in the jar", in, social.contains(card));
            }
            c.eq(r[0] + " hover text comes with the module", in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", r[3], "Social", r[4]) != null);
        }
        c.check("every card of a present module is listed once", social.size() == new java.util.HashSet<>(social).size(), social.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Social cards " + social + "; modules present " + present);
    }
}
