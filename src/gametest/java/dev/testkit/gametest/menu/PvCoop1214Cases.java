package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static dev.testkit.gametest.menu.PvStyle1104Cases.*;

/**
 * 1214-menu-pv-coop-socials: SkyBlockPV's co-op chevron (members who left are not listed; a click opens that member on
 * the same profile) and the player-linked socials under the two stat sites (a non-web link is dropped, Discord copies).
 */
final class PvCoop1214Cases {
    private PvCoop1214Cases() {
    }

    private static final UUID MATE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");

    static void register(Session s) {
        MenuSuite.test(s, "1214-menu-pv-coop-socials", PvCoop1214Cases::run);
    }

    @SuppressWarnings("unchecked")
    private static void run(Session c) throws Exception {
        Object oldStyle = c.onClient(mc -> Mod.call(Mod.cfg(PVCFG), "getStyle"));
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(PVCFG), "setStyle", Mod.enumValue(PVCFG + "$Style", "SBPV_DARK")));
            String mate = "\"000000000000000000000000000000a2\":{\"currencies\":{\"coin_purse\":5}},";
            String left = "\"000000000000000000000000000000a3\":{\"profile\":{\"deletion_notice\":{\"timestamp\":1}}},";
            String json = PROFILE.replace("\"members\":{", "\"members\":{" + mate + left);
            seedWith(c, json);
            // The co-op member's own cached answer: the shared profile p1 is not their selected one.
            String theirs = "{\"success\":true,\"profiles\":[{\"profile_id\":\"p0\",\"cute_name\":\"Apple\",\"selected\":true,\"members\":{" + mate
                    + "\"x\":{}}},{\"profile_id\":\"p1\",\"cute_name\":\"Mango\",\"members\":{" + mate + "\"x\":{}}}]}";
            c.onClient(mc -> {
                try {
                    Object parsed = Mod.staticCall("profileviewer.data.SbProfile", "parseAll",
                            com.google.gson.JsonParser.parseString(theirs).getAsJsonObject(), MATE);
                    Class<?> resCls = Mod.cls(API + "$ProfilesResult");
                    Object result = resCls.getDeclaredConstructor(UUID.class, List.class, String.class, long.class)
                            .newInstance(MATE, parsed, "CoopMate", System.currentTimeMillis());
                    Constructor<?> cached = Mod.cls(API + "$Cached").getDeclaredConstructor(resCls, long.class);
                    cached.setAccessible(true);
                    ((Map<UUID, Object>) Mod.field(API, "CACHE")).put(MATE, cached.newInstance(result, System.currentTimeMillis()));
                    // The member's name and head, as the session service would answer them.
                    String pvs = "profileviewer.screen.ProfileViewerScreen";
                    ((Map<UUID, Object>) Mod.field(pvs, "LIVE_NAME_CACHE")).put(MATE, "CoopMate");
                    ((Map<UUID, Object>) Mod.field(pvs, "HEAD_CACHE")).put(MATE,
                            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD));
                    return null;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("could not seed the co-op member: " + e, e);
                }
            });
            Screen s = c.onClient(mc -> {
                try {
                    Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                            .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", ID);
                    Screen pv = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                            .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                    McCompat.setScreen(mc, pv);
                    return pv;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("cannot open the PV: " + e, e);
                }
            });
            c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
            c.ctx().waitTicks(5);
            // The player record, with one hostile link.
            c.ctx().runOnClient(mc -> {
                try {
                    Object ep = Mod.field(s, "extraPages");
                    Class<?> ar = Mod.cls(API + "$AuxResult");
                    Object res = ar.getDeclaredConstructor(com.google.gson.JsonObject.class, String.class, long.class).newInstance(
                            com.google.gson.JsonParser.parseString("{\"socialMedia\":{\"links\":{\"YOUTUBE\":\"https://youtube.com/@mango\","
                                    + "\"DISCORD\":\"mango.fruit\",\"TWITTER\":\"javascript:alert(1)\"}}}").getAsJsonObject(), "test", 0L);
                    ((Map<String, Object>) Mod.field(ep, "aux")).put("PLAYER:" + ID, java.util.concurrent.CompletableFuture.completedFuture(res));
                    mc.keyboardHandler.setClipboard("");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("could not seed the player record: " + e, e);
                }
            });
            int[] g = c.onClient(mc -> new int[]{i(s, "panelX"), i(s, "panelY"), i(s, "panelW"), i(s, "panelH"),
                    i(s, "profileButtonX"), i(s, "profileButtonH")});
            c.check(List.of(MATE).equals(c.onClient(mc -> Mod.field(Mod.call(s, "profile"), "coop"))),
                    "co-op members (the one who left must not be listed): " + c.onClient(mc -> String.valueOf(Mod.field(Mod.call(s, "profile"), "coop"))));

            PvExact1124Cases.setObj(s, "socialsOpen", true);
            c.ctx().waitTicks(3);
            List<?> entries = c.onClient(mc -> List.copyOf((List<?>) Mod.field(s, "overlayHotspots")));
            c.check(entries.size() == 4, "socials entries: " + entries.size() + ", expected SkyCrypt, EliteSkyBlock, YouTube, Discord");
            BazaarReskinCases.shot(c, "pv-socials");
            int[] discord = c.onClient(mc -> new int[]{i(entries.get(3), "x") + 4, i(entries.get(3), "y") + 4, 90, i(entries.get(3), "h") - 8});
            BazaarReskinCases.pressAt(c, discord, 0);
            String clip = c.onClient(mc -> mc.keyboardHandler.getClipboard());
            c.check("mango.fruit".equals(clip), "the Discord entry copied '" + clip + "'");

            int[] chevron = {g[0] + g[2] - 116, g[1] + g[3] + 2, 10, 16};
            BazaarReskinCases.pressAt(c, chevron, 0);
            c.check(c.onClient(mc -> (Boolean) Mod.field(s, "coopOpen")), "the chevron did not open the co-op list");
            c.check(!c.onClient(mc -> ((net.minecraft.client.gui.components.EditBox) Mod.field(s, "switchBox")).visible),
                    "the name box still shows under the co-op list");
            BazaarReskinCases.shot(c, "pv-coop");
            List<?> rows = c.onClient(mc -> List.copyOf((List<?>) Mod.field(s, "overlayHotspots")));
            c.check(rows.size() == 1, "co-op rows: " + rows.size());
            int[] row = c.onClient(mc -> new int[]{i(rows.get(0), "x") + 4, i(rows.get(0), "y") + 4, 90, 12});
            BazaarReskinCases.pressAt(c, row, 0);
            c.waitUntil("the member's PV is shown", mc -> MATE.equals(Mod.field(s, "uuid"))
                    && "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
            c.ctx().waitTicks(3);
            String shown = c.onClient(mc -> String.valueOf(Mod.field(Mod.call(s, "profile"), "cuteName")));
            c.check("Mango".equals(shown), "the member opened on profile " + shown + ", expected the shared one (Mango)");
            c.check(!c.onClient(mc -> (Boolean) Mod.field(s, "coopOpen")), "the co-op list stayed open");
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                Map<?, ?> cache = (Map<?, ?>) Mod.field(API, "CACHE");
                cache.remove(ID);
                cache.remove(MATE);
                // Opening the member put them in the recent views, which NEU draws as a head tab on the panel edge.
                ((List<?>) Mod.field(Mod.cfg(PVCFG), "recentViews")).removeIf(v -> MATE.equals(Mod.call(v, "uuid")));
                Mod.call(Mod.cfg(PVCFG), "setStyle", oldStyle);
                Mod.call(Mod.cfg(PVCFG), "save");
            });
        }
    }
}
