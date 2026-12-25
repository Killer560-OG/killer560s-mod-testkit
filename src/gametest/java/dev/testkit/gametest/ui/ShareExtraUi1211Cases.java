package dev.testkit.gametest.ui;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.logic.ShareExtra1211Cases;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * Share Extra Data's card and its one chat notice (mod shareextra-mod-1211), in a world.
 *
 * <pre>
 * 1211-ui-shareextra-card    the switch is the first row; the account and player names rows show only while ON, and the text
 *                            says lobby names can be sent; Delete My Uploaded Data
 *                            (a real press) sends POST /share/delete with the install id to the stub relay
 * 1211-ui-shareextra-notice  after a skipped tour the next join says once in chat why it is on and how to turn it off
 * </pre>
 */
final class ShareExtraUi1211Cases {

    static final String[] CASES = {"1211-ui-shareextra-card", "1211-ui-shareextra-notice"};
    static final String TAB = "ShareExtraDataTab";
    static final String CFG = "shareextra.ShareExtraConfig";

    private ShareExtraUi1211Cases() {
    }

    private static List<String> labels(UiCase c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (AbstractWidget w : Doc1018MenuHudCases.build(MenuACases.leaf(TAB))) {
                out.add(ModScreenDriver.label(w));
            }
            return out;
        });
    }

    static void card(UiCase c) throws Exception {
        if (!Mod.has(CFG)) {
            c.skipCase("this jar has no Share Extra Data");
            return;
        }
        try (ShareExtra1211Cases.Stub stub = new ShareExtra1211Cases.Stub()) {
            List<String> on = labels(c);
            c.note("ON rows: " + on);
            c.check(!on.isEmpty() && on.get(0).startsWith("Share Extra Data"), "the switch is not the first row: " + on);
            c.check(on.stream().anyMatch(l -> l.startsWith("Include Account Name And Linked Discord")), "no account row while ON: " + on);
            c.check(on.stream().anyMatch(l -> l.startsWith("Include Player Names From Lobbies")), "no player names row while ON: " + on);
            String text = String.join(" ", on);
            c.check(text.contains("names of players in your Hypixel lobbies"), "the card does not say lobby names can be sent: " + on);
            c.check(!text.contains("other players' names"), "the card still promises never to send other players' names: " + on);
            ShareExtra1211Cases.setEnabled(false);
            List<String> off = labels(c);
            c.check(off.stream().noneMatch(l -> l.startsWith("Include Player Names")), "the player names row shows while OFF: " + off);
            c.check(off.stream().noneMatch(l -> l.startsWith("Include Account Name")), "the account row shows while OFF: " + off);
            c.check(String.join(" ", off).contains("Off: nothing is collected or sent"), "the status line does not say OFF: " + off);
            boolean pressed = c.onClient(mc -> {
                for (AbstractWidget w : Doc1018MenuHudCases.build(MenuACases.leaf(TAB))) {
                    if (ModScreenDriver.label(w).startsWith("Delete My Uploaded Data")) {
                        return ModScreenDriver.press(w);
                    }
                }
                return false;
            });
            c.check(pressed, "no Delete My Uploaded Data button to press");
            for (int i = 0; i < 200 && stub.to("/share/delete").isEmpty(); i++) {
                c.ticks(2);
            }
            List<ShareExtra1211Cases.Call> del = stub.to("/share/delete");
            c.check(del.size() == 1 && "POST".equals(del.get(0).method()), "the button sent no POST /share/delete: " + stub.calls);
            String id = (String) Mod.staticCall(ShareExtra1211Cases.FEATURE_NAME, "installIdForTest");
            c.check(!del.isEmpty() && id.equals(del.get(0).header("X-Install-Token")), "the delete did not carry the install id");
        }
    }

    static void notice(UiCase c) {
        if (!Mod.has(CFG)) {
            c.skipCase("this jar has no Share Extra Data");
            return;
        }
        String line = "because you skipped the tour";
        try {
            c.onClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setEnabled", true);
                Mod.call(cfg, "setSkipNotice", true);
                return null;
            });
            long mark = LogTap.mark();
            c.onClient(mc -> Mod.staticCall(ShareExtra1211Cases.FEATURE_NAME, "noticeForTest"));
            c.ticks(5);
            c.onClient(mc -> Mod.staticCall(ShareExtra1211Cases.FEATURE_NAME, "noticeForTest"));
            c.ticks(5);
            long n = LogTap.since(mark).stream().filter(l -> l.contains("[CHAT]") && l.contains(line)).count();
            c.check(n == 1, "the skipped-tour notice showed " + n + " times (want once)");
            c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("Misc > Share Extra Data")),
                    "the notice does not say where to turn it off");
            c.check(!(Boolean) c.onClient(mc -> Mod.call(Mod.cfg(CFG), "isSkipNotice")), "the notice stays armed after it showed");
        } finally {
            c.onClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setEnabled", false);
                Mod.call(cfg, "setSkipNotice", false);
                Mod.call(cfg, "save");
                return null;
            });
        }
    }
}
