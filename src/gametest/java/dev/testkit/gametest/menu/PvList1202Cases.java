package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * pvlist-1202: the Profile Viewer's Basic Info page. The Bank row reads the profile bank, the member's own bank, or says
 * "Not shared" (never "API off": Hypixel just leaves the number out), and the info rows' background stripes are the same
 * pixels frame after frame (their parity used to depend on how many rows the previous frame drew).
 */
final class PvList1202Cases {
    private PvList1202Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1202-menu-pvlist-bank", PvList1202Cases::bank);
        MenuSuite.test(s, "1202-menu-pvlist-flicker", PvList1202Cases::flicker);
        MenuSuite.test(s, "1202-menu-pvlist-pages", PvList1202Cases::pages);
    }

    private static final String MEMBER = "000000000000000000000000000000a1";

    /** The real shapes of the API answer: banking only on a co-op profile with the API on, bank_account on the member. */
    private static Object parse(Session c, String profileBank, String memberBank) {
        String json = "{\"success\":true,\"profiles\":[{\"profile_id\":\"p1\",\"cute_name\":\"Mango\",\"selected\":true,"
                + (profileBank == null ? "" : "\"banking\":{\"balance\":" + profileBank + "},")
                + "\"members\":{\"" + MEMBER + "\":{\"currencies\":{\"coin_purse\":1000},\"profile\":{\"first_join\":1600000000000"
                + (memberBank == null ? "" : ",\"bank_account\":" + memberBank) + "}}}}]}";
        return c.onClient(mc -> {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            @SuppressWarnings("unchecked")
            List<Object> all = (List<Object>) Mod.staticCall("profileviewer.data.SbProfile", "parseAll", root, PvStyle1104Cases.ID);
            return all.get(0);
        });
    }

    private static String text(Session c, Object p) {
        return c.onClient(mc -> (String) Mod.staticCall("profileviewer.screen.ProfileViewerScreen", "bankText", p));
    }

    static void bank(Session c) {
        Object solo = parse(c, null, "1234567");
        Object coop = parse(c, "5000000", "250000");
        Object coopOnly = parse(c, "5000000", null);
        Object none = parse(c, null, null);
        String a = text(c, solo), b = text(c, coop), d = text(c, coopOnly), e = text(c, none);
        c.note("bank texts: solo '" + a + "', co-op '" + b + "', profile bank only '" + d + "', none '" + e + "'");
        c.check(a.equals("1.2M") || a.startsWith("1.2"), "a solo profile's own bank 1,234,567 shows '" + a + "', not its number");
        c.check(b.contains("5") && b.contains("/") && b.contains("250"), "a co-op profile shows both banks, got '" + b + "'");
        c.check(d.startsWith("5"), "a profile bank alone shows it, got '" + d + "'");
        c.check(e.equals("Not shared"), "no bank sent reads 'Not shared', got '" + e + "'");
        c.check(!a.toLowerCase().contains("off") && !e.toLowerCase().contains("off"), "the Bank row must never say the API is off");
    }

    static void flicker(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.cfg(PvStyle1104Cases.PVCFG);
                Mod.call(cfg, "setRememberLastPage", false);
                Mod.call(cfg, "setStyle", Mod.enumValue(PvStyle1104Cases.PVCFG + "$Style", "DEFAULT"));
            });
            PvStyle1104Cases.seedWith(c, PvStyle1104Cases.PROFILE);
            Screen s = c.onClient(mc -> {
                try {
                    Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                            .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", PvStyle1104Cases.ID);
                    Screen pv = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                            .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                    McCompat.setScreen(mc, pv);
                    return pv;
                } catch (ReflectiveOperationException ex) {
                    throw new AssertionError("cannot open the PV: " + ex, ex);
                }
            });
            c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
            c.ctx().waitTicks(10);
            int[] g = c.onClient(mc -> new int[]{PvStyle1104Cases.i(s, "contentX"), PvStyle1104Cases.i(s, "contentY"),
                    PvStyle1104Cases.i(s, "contentH")});
            // The info rows sit in the left column of the content box; GUI scale 2 turns GUI px into 2 screenshot px.
            int x0 = (g[0] + 4) * 2, x1 = (g[0] + 120) * 2, y0 = (g[1] + 40) * 2, y1 = (g[1] + g[2]) * 2;
            List<BufferedImage> shots = new ArrayList<>();
            for (int i = 0; i < 6; i++) shots.add(BazaarReskinCases.shot(c, "pvlist-flicker-" + i));
            int worst = 0, stripes = 0;
            BufferedImage ref = shots.get(0);
            for (int i = 1; i < shots.size(); i++) {
                int diff = 0;
                for (int y = y0; y < y1 && y < ref.getHeight(); y++) {
                    for (int x = x0; x < x1 && x < ref.getWidth(); x++) {
                        if (shots.get(i).getRGB(x, y) != ref.getRGB(x, y)) diff++;
                    }
                }
                worst = Math.max(worst, diff);
            }
            // The page must have drawn something to compare: the rows carry at least two different colors in the column.
            java.util.Set<Integer> colors = new java.util.HashSet<>();
            for (int y = y0; y < y1 && y < ref.getHeight(); y += 2) colors.add(ref.getRGB(x0 + 6, y));
            stripes = colors.size();
            c.note("info column " + x0 + "," + y0 + " to " + x1 + "," + y1 + ": " + stripes + " colors, worst differing pixels vs frame 0: " + worst);
            c.check(stripes >= 2, "the info column drew nothing to compare (" + stripes + " colors)");
            c.check(worst == 0, worst + " pixels of the info rows differ between frames (the stripes flicker)");
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                ((Map<?, ?>) Mod.field(PvStyle1104Cases.API, "CACHE")).remove(PvStyle1104Cases.ID);
            });
        }
    }

    private static void setInt(Object screen, String field, int v) {
        try {
            java.lang.reflect.Field f = screen.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.setInt(screen, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no field " + field + ": " + e, e);
        }
    }

    private static String mobs(String sub, int n) {
        StringBuilder b = new StringBuilder("{\"name\":\"" + sub + "\",\"mobs\":[");
        for (int k = 0; k < n; k++) {
            b.append(k > 0 ? "," : "").append("{\"name\":\"" + sub + " Mob " + k
                    + "\",\"item\":\"ROTTEN_FLESH\",\"cap\":100,\"bracket\":1,\"mobs\":[\"tk" + k + "_1\"]}");
        }
        return b.append("]}").toString();
    }

    /** Every Default page once, plus the inventory views and the Fishing bestiary, as screenshots; the search box shows only where it belongs. */
    static void pages(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.cfg(PvStyle1104Cases.PVCFG);
                Mod.call(cfg, "setRememberLastPage", false);
                Mod.call(cfg, "setStyle", Mod.enumValue(PvStyle1104Cases.PVCFG + "$Style", "DEFAULT"));
            });
            PvStyle1104Cases.seedWith(c, PvStyle1104Cases.PROFILE);
            Screen s = c.onClient(mc -> {
                try {
                    Object target = Mod.cls("profileviewer.ProfileViewerFeature$Target")
                            .getDeclaredConstructor(String.class, UUID.class).newInstance("PvStyleTest", PvStyle1104Cases.ID);
                    Screen pv = (Screen) Mod.cls("profileviewer.screen.ProfileViewerScreen")
                            .getDeclaredConstructor(Screen.class, target.getClass()).newInstance(null, target);
                    McCompat.setScreen(mc, pv);
                    return pv;
                } catch (ReflectiveOperationException ex) {
                    throw new AssertionError("cannot open the PV: " + ex, ex);
                }
            });
            c.waitUntil("the PV shows the offline profile", mc -> "READY".equals(String.valueOf(Mod.field(s, "state"))), 100);
            c.waitUntil("the profile's extras are parsed", mc -> ((java.util.concurrent.Future<?>) Mod.call(Mod.call(s, "profile"), "extras")).isDone(), 400);
            // No network here: a Fishing bestiary with two sub categories and an empty museum answer go straight in.
            Object remote = c.onClient(mc -> Mod.field("profileviewer.data.ExtraTables", "BESTIARY"));
            java.lang.reflect.Field future = remote.getClass().getDeclaredField("future");
            java.lang.reflect.Field started = remote.getClass().getDeclaredField("startedAt");
            future.setAccessible(true);
            started.setAccessible(true);
            Object oldFuture = future.get(remote);
            long oldStarted = started.getLong(remote);
            String table = "{\"brackets\":{\"1\":[10,50,100]},\"fishing\":{\"name\":\"Fishing\",\"icon\":{\"item\":\"FISHING_ROD\"},"
                    + "\"water\":" + mobs("Water", 5) + ",\"lava\":" + mobs("Lava", 4) + "}}";
            List<String> groups = c.onClient(mc -> {
                try {
                    java.lang.reflect.Method parse = Mod.cls("profileviewer.data.ExtraTables")
                            .getDeclaredMethod("parseBestiary", JsonObject.class);
                    parse.setAccessible(true);
                    List<?> cats = (List<?>) parse.invoke(null, JsonParser.parseString(table).getAsJsonObject());
                    future.set(remote, java.util.concurrent.CompletableFuture.completedFuture(cats));
                    started.setLong(remote, System.currentTimeMillis());
                    Class<?> ar = Mod.cls("profileviewer.api.ProfileViewerApi$AuxResult");
                    Object answer = ar.getDeclaredConstructor(JsonObject.class, String.class, long.class).newInstance(
                            JsonParser.parseString("{\"000000000000000000000000000000a1\":{\"value\":2500000,\"items\":{},\"special\":[]}}")
                                    .getAsJsonObject(), "test", 0L);
                    @SuppressWarnings("unchecked")
                    Map<String, Object> aux = (Map<String, Object>) Mod.field(Mod.field(s, "extraPages"), "aux");
                    aux.put("MUSEUM:p1", java.util.concurrent.CompletableFuture.completedFuture(answer));
                    return ((List<?>) Mod.call(cats.get(0), "families")).stream()
                            .map(f -> String.valueOf(Mod.call(f, "group"))).distinct().toList();
                } catch (ReflectiveOperationException ex) {
                    throw new AssertionError("cannot seed the bestiary: " + ex, ex);
                }
            });
            c.check(groups.equals(List.of("Water", "Lava")), "the Fishing category's sub categories parsed as " + groups);
            String[] names = {"basic", "dungeons", "inventories", "pets", "collections", "mining", "bestiary", "crimson", "museum", "rift",
                    "farming", "networth", "misc", "weight"};
            int worstSearch = 0;
            for (int pg = 0; pg < names.length; pg++) {
                final int page = pg;
                c.ctx().runOnClient(mc -> Mod.call(s, "setPage", page));
                c.ctx().waitTicks(8);
                BazaarReskinCases.shot(c, "pvlist-page-" + names[pg]);
                boolean searchShown = c.onClient(mc -> Boolean.TRUE.equals(Mod.call(Mod.field(s, "invSearch"), "isVisible")));
                if (pg != 2 && searchShown) worstSearch++;
            }
            c.check(worstSearch == 0, worstSearch + " pages other than Inventories drew the search box");
            String[] views = {"inventory", "ender", "backpacks", "wardrobe", "accessories", "vault", "quiver", "fishingbag", "potion", "sacks"};
            int wrong = 0;
            c.ctx().runOnClient(mc -> Mod.call(s, "setPage", 2));
            for (int v = 0; v < views.length; v++) {
                final int view = v;
                c.ctx().runOnClient(mc -> setInt(s, "invView", view));
                c.ctx().waitTicks(8);
                BazaarReskinCases.shot(c, "pvlist-inv-" + views[v]);
                boolean shown = c.onClient(mc -> Boolean.TRUE.equals(Mod.call(Mod.field(s, "invSearch"), "isVisible")));
                boolean want = v <= 5 && v != 6;
                if (shown != want) wrong++;
                c.note("search box on " + views[v] + ": " + shown);
            }
            c.check(wrong == 0, wrong + " inventory views show or hide the search box wrongly");
            synchronized (remote) {
                future.set(remote, oldFuture);
                started.setLong(remote, oldStarted);
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                ((Map<?, ?>) Mod.field(PvStyle1104Cases.API, "CACHE")).remove(PvStyle1104Cases.ID);
            });
        }
    }
}
