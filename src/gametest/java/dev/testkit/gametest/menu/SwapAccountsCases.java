package dev.testkit.gametest.menu;

import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ui.Frames;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * killer560 (2026-10-15, swap-accounts-ui): "please redo how this looks. Also change set instance proxy to be called set
 * universal proxy." The Swap Accounts screen (title screen, Swap Accounts) with 14 fake Prism accounts, the third one
 * being the account the client is signed in as and the fourth carrying its own proxy.
 * <ul>
 *   <li>1850-menu-swap-accounts-layout: shots in Amber / Dark / Light / Ocean and at the small window; every account row
 *       spans the list's width, its Copy ID and proxy buttons sit at the row's right end, no two controls overlap and
 *       every control is inside the panel (big window and small), the logged-in account says "Active" in its own row,
 *       the proxied account says "Own proxy" and an unproxied one "No proxy", the footer says "Set Universal Proxy" and
 *       nothing says "Instance Proxy", a search box exists, typing narrows the rows, and the wheel scrolls the last
 *       account into the list.</li>
 *   <li>1851-menu-swap-accounts-buttons: each control's job by real presses: a row starts a sign-in as THAT account,
 *       Copy ID fetches THAT account's session (both fail offline and say whose), the row's proxy button opens that
 *       account's proxy page, Set Universal Proxy opens the proxy page titled Universal Proxy, the Universal switch
 *       refuses with no proxy set ("Set Universal Proxy first"), turns on and off with one (only against the test
 *       copy of the shared universal file - never the real one), Direct Session Login opens its page, Back closes.</li>
 * </ul>
 * Shots also go to {@code TESTKIT_SWEEP_SHOTS}/Swap Accounts/ when that is set.
 */
final class SwapAccountsCases {

    private SwapAccountsCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1850-menu-swap-accounts-layout", SwapAccountsCases::layout);
        MenuSuite.test(s, "1851-menu-swap-accounts-buttons", SwapAccountsCases::buttons);
        MenuSuite.test(s, "1852-menu-swap-accounts-active", SwapAccountsCases::active);
        MenuSuite.test(s, "1853-menu-swap-accounts-modrinth", SwapAccountsCases::modrinth);
        MenuSuite.test(s, "1854-menu-proxy-form", SwapAccountsCases::proxyForm);
        MenuSuite.test(s, "1223-menu-proxyform-login", SwapAccountsCases::proxyFormLogin);
        AcctSwap1117Cases.register(s);
        AcctBan1201Cases.register(s);
        AcctFileCalls1223Cases.register(s);
    }

    static final String[] NAMES = {"HxSwapAlpha", "HxSwapBravo", "HxSwapActive", "HxSwapProxied", "HxSwapEcho",
            "HxSwapFoxtrot", "HxSwapGolf", "HxSwapHotel", "HxSwapIndia", "HxSwapJuliet", "HxSwapKilo", "HxSwapLima",
            "HxSwapMike", "HxSwapLast"};
    static final int ACTIVE = 2;
    static final int PROXIED = 3;

    static String uuidOf(int i) {
        return String.format(Locale.ROOT, "5a1c0de000004000800000000018%04d", i);
    }

    /** The fake accounts file, the proxied account's own proxy, put back on close. */
    static final class Accounts implements AutoCloseable {
        final Session c;
        final Path file;
        final String before;
        final String activeUuid;

        Accounts(Session c) throws Exception {
            this.c = c;
            file = Path.of(System.getProperty("prismaccountswitcher.accountsFile"));
            before = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
            activeUuid = c.onClient(mc -> mc.getUser().getProfileId().toString().replace("-", ""));
            StringBuilder json = new StringBuilder("{\"accounts\":[");
            for (int i = 0; i < NAMES.length; i++) {
                String id = i == ACTIVE ? activeUuid : uuidOf(i);
                json.append(i == 0 ? "" : ",").append("{\"type\":\"MSA\",\"msa-client-id\":\"testkit-client\",")
                        .append("\"msa\":{\"refresh_token\":\"testkit-not-a-token-").append(i).append("\"},")
                        .append("\"profile\":{\"id\":\"").append(id).append("\",\"name\":\"").append(NAMES[i]).append("\"}}");
            }
            json.append("]}");
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> {
                try {
                    Object profile = Mod.cls("proxy.config.AccountProxyProfile").getDeclaredConstructor().newInstance();
                    Mod.call(profile, "parseAndSetAddress", "127.0.0.1:1");
                    Mod.staticCall("proxy.config.AccountProxyStore", "set", uuidOf(PROXIED), profile);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        }

        @Override
        public void close() throws Exception {
            c.ctx().runOnClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "remove", uuidOf(PROXIED)));
            if (before == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, before, StandardCharsets.UTF_8);
            }
        }
    }

    static Screen open(Session c) {
        return ScreenSweepCases.show(c, mc -> ScreenSweepCases.construct("accounts.gui.AccountSwitcherScreen",
                new Class<?>[]{Screen.class}, (Object) null));
    }

    static List<AbstractWidget> widgets(Session c, Screen s) {
        return c.onClient(mc -> new ArrayList<>(Frames.widgets(s)));
    }

    /** The account's own row: the widget whose label is exactly the name (the old screen's account button too). */
    static AbstractWidget row(Session c, Screen s, String name) {
        return c.onClient(mc -> {
            for (AbstractWidget w : Frames.widgets(s)) {
                if (SocialCases.plain(w).equals(name)) {
                    return w;
                }
            }
            return null;
        });
    }

    /** A widget whose label starts with {@code prefix} and that sits in {@code row}'s band (its vertical middle inside it). */
    static AbstractWidget inRow(Session c, Screen s, AbstractWidget row, String prefix) {
        return c.onClient(mc -> {
            for (AbstractWidget w : Frames.widgets(s)) {
                int mid = w.getY() + w.getHeight() / 2;
                if (w != row && SocialCases.plain(w).startsWith(prefix) && mid >= row.getY()
                        && mid < row.getY() + row.getHeight()) {
                    return w;
                }
            }
            return null;
        });
    }

    /** The list's box: listX/listY/listW/listH (fields the old screen has as well). */
    static int[] list(Session c, Screen s) {
        return c.onClient(mc -> new int[]{SocialCases.intField(s, "listX"), SocialCases.intField(s, "listY"),
                SocialCases.intField(s, "listW"), SocialCases.intField(s, "listH")});
    }

    /** Visible widgets that overlap each other, or leave the panel or the screen. */
    static List<String> layoutProblems(Session c, Screen s, String tag) {
        int[] panel = ScreenSweepCases.bounds(c, s);
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            List<AbstractWidget> ws = new ArrayList<>();
            for (AbstractWidget w : Frames.widgets(s)) {
                if (w.visible) {
                    ws.add(w);
                }
            }
            for (int i = 0; i < ws.size(); i++) {
                int[] a = SocialCases.rect(ws.get(i));
                if (a[0] < panel[0] || a[1] < panel[1] || a[0] + a[2] > panel[0] + panel[2] || a[1] + a[3] > panel[1] + panel[3]) {
                    out.add(tag + ": '" + SocialCases.plain(ws.get(i)) + "' " + SocialCases.str(a) + " leaves the panel "
                            + SocialCases.str(panel));
                }
                if (a[0] < 0 || a[1] < 0 || a[0] + a[2] > s.width || a[1] + a[3] > s.height) {
                    out.add(tag + ": '" + SocialCases.plain(ws.get(i)) + "' " + SocialCases.str(a) + " leaves the screen");
                }
                for (int j = i + 1; j < ws.size(); j++) {
                    int[] b = SocialCases.rect(ws.get(j));
                    boolean rowAndItsButton = (a[3] > b[3] + 4 && b[0] >= a[0] && b[0] + b[2] <= a[0] + a[2])
                            || (b[3] > a[3] + 4 && a[0] >= b[0] && a[0] + a[2] <= b[0] + b[2]);
                    if (SocialCases.overlap(a, b) && !rowAndItsButton) {
                        out.add(tag + ": '" + SocialCases.plain(ws.get(i)) + "' " + SocialCases.str(a) + " overlaps '"
                                + SocialCases.plain(ws.get(j)) + "' " + SocialCases.str(b));
                    }
                }
            }
            return out;
        });
    }

    /** Drawn texts (plain) inside a box. */
    static List<String> textsIn(Session c, Screen s, int[] box) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (SocialCases.Txt t : SocialCases.texts(mc, s)) {
                if (t.intersects(box)) {
                    out.add(t.s().replaceAll("§.", ""));
                }
            }
            return out;
        });
    }

    static List<String> allTexts(Session c, Screen s) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (SocialCases.Txt t : SocialCases.texts(mc, s)) {
                out.add(t.s().replaceAll("§.", ""));
            }
            return out;
        });
    }

    /** The names whose row exists and is visible. */
    static List<String> visibleRows(Session c, Screen s) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (AbstractWidget w : Frames.widgets(s)) {
                String p = SocialCases.plain(w);
                if (w.visible && p.startsWith("HxSwap")) {
                    out.add(p);
                }
            }
            return out;
        });
    }

    // ---- 1850 layout ------------------------------------------------------------------------------------------------

    static void layout(Session c) throws Exception {
        List<String> fails = new ArrayList<>();
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c); Accounts acc = new Accounts(c)) {
            Screen s = open(c);
            // Shots first, so a failing jar still leaves its picture.
            for (String theme : new String[]{"AMBER", "DARK", "LIGHT", "OCEAN"}) {
                ScreenSweepCases.menuTheme(c, theme);
                c.ctx().getInput().setCursorPos(2, 2);
                ScreenSweepCases.shot(c, "Swap Accounts", theme.charAt(0) + theme.substring(1).toLowerCase(Locale.ROOT));
            }
            ScreenSweepCases.menuTheme(c, "AMBER");
            AbstractWidget hoverRow = row(c, s, NAMES[0]);
            if (hoverRow != null) {
                BazaarReskinCases.cursorTo(c, new int[]{hoverRow.getX() + 40, hoverRow.getY() + 2, 20, 4});
                ScreenSweepCases.shot(c, "Swap Accounts", "Hover");
                c.ctx().getInput().setCursorPos(2, 2);
            }

            ScreenSweepCases.themed(c, s, "Swap Accounts", true);
            ScreenSweepCases.menuTheme(c, "AMBER");

            int[] list = list(c, s);
            int[] panel = ScreenSweepCases.bounds(c, s);
            c.note("panel " + SocialCases.str(panel) + ", list " + SocialCases.str(list) + ", screen "
                    + c.onClient(mc -> s.width + "x" + s.height));
            int shown = 0;
            for (String n : NAMES) {
                AbstractWidget r = row(c, s, n);
                if (r == null) {
                    fails.add("no widget for the account " + n);
                    continue;
                }
                if (!r.visible) {
                    continue;
                }
                shown++;
                if (r.getWidth() < list[2] * 0.85) {
                    fails.add(n + ": the row is " + r.getWidth() + " wide in a " + list[2] + "-wide list (under 85%)");
                }
                AbstractWidget copy = inRow(c, s, r, "Copy ID");
                AbstractWidget proxy = inRow(c, s, r, "Set Proxy");
                if (proxy == null) {
                    proxy = inRow(c, s, r, "Edit Proxy");
                }
                if (copy == null || proxy == null) {
                    fails.add(n + ": Copy ID " + copy + ", proxy button " + proxy + " not both in its row");
                    continue;
                }
                int rowRight = r.getX() + r.getWidth();
                int rightmost = Math.max(copy.getX() + copy.getWidth(), proxy.getX() + proxy.getWidth());
                if (rowRight - rightmost > 16) {
                    fails.add(n + ": its buttons end at x " + rightmost + ", " + (rowRight - rightmost)
                            + " short of the row's right end " + rowRight);
                }
            }
            c.note(shown + " rows visible at " + c.onClient(mc -> s.width + "x" + s.height));
            if (shown < 5) {
                fails.add("only " + shown + " rows visible in a " + list[3] + "-tall list");
            }

            AbstractWidget active = row(c, s, NAMES[ACTIVE]);
            if (active != null) {
                List<String> t = textsIn(c, s, SocialCases.rect(active));
                c.note("active row texts " + t);
                if (t.stream().noneMatch(x -> x.equalsIgnoreCase("Active"))) {
                    fails.add("the signed-in account's row does not say Active: " + t);
                }
            }
            long activeCount = allTexts(c, s).stream().filter(x -> x.equalsIgnoreCase("Active")).count();
            if (activeCount != 1) {
                fails.add("'Active' is drawn " + activeCount + " times, not once");
            }
            AbstractWidget proxied = row(c, s, NAMES[PROXIED]);
            if (proxied != null) {
                List<String> t = textsIn(c, s, SocialCases.rect(proxied));
                c.note("proxied row texts " + t);
                if (t.stream().noneMatch(x -> x.startsWith("Own proxy"))) {
                    fails.add("the proxied account's row does not say Own proxy: " + t);
                }
            }
            AbstractWidget plainRow = row(c, s, NAMES[0]);
            if (plainRow != null) {
                List<String> t = textsIn(c, s, SocialCases.rect(plainRow));
                if (t.stream().noneMatch(x -> x.equals("No proxy"))) {
                    fails.add("an unproxied account's row does not say No proxy: " + t);
                }
            }

            if (ScreenSweepCases.widget(c, s, "Set Universal Proxy") == null) {
                fails.add("no Set Universal Proxy button");
            }
            List<String> instance = new ArrayList<>();
            for (AbstractWidget w : widgets(c, s)) {
                if (SocialCases.plain(w).contains("Instance Proxy")) {
                    instance.add(SocialCases.plain(w));
                }
            }
            allTexts(c, s).stream().filter(x -> x.contains("Instance Proxy")).forEach(instance::add);
            if (!instance.isEmpty()) {
                fails.add("still says Instance Proxy: " + instance);
            }
            fails.addAll(layoutProblems(c, s, "960x540"));

            // The wheel brings the last account into the list.
            BazaarReskinCases.cursorTo(c, new int[]{list[0] + 20, list[1] + list[3] / 2, 4, 4});
            for (int k = 0; k < 8; k++) {
                c.ctx().getInput().scroll(-3.0);
            }
            c.ctx().waitTicks(10);
            AbstractWidget last = row(c, s, NAMES[NAMES.length - 1]);
            // The card's drawn box: since 2026-10-16 the widget's own box is clipped to the list, so it would always pass.
            boolean lastIn = last != null && c.onClient(mc -> last.visible && drawnY(last) >= list[1]
                    && drawnY(last) + drawnH(last) <= list[1] + list[3] + 1);
            c.note("after scrolling down, the last row " + (last == null ? "missing" : SocialCases.str(SocialCases.rect(last))
                    + " visible " + last.visible));
            if (!lastIn) {
                fails.add("scrolling down did not bring " + NAMES[NAMES.length - 1] + " fully into the list");
            }
            ScreenSweepCases.shot(c, "Swap Accounts", "Scrolled");

            // Typing narrows the list (14 accounts: a search box is there).
            EditBox search = null;
            for (AbstractWidget w : widgets(c, s)) {
                if (w instanceof EditBox e) {
                    search = e;
                }
            }
            if (search == null) {
                fails.add("no search box with " + NAMES.length + " accounts");
            } else {
                c.ctx().getInput().setCursorPos(2, 2);
                c.ctx().getInput().typeChars("lima");
                c.ctx().waitTicks(4);
                List<String> rows = visibleRows(c, s);
                c.note("after typing 'lima': " + rows);
                if (!rows.equals(List.of("HxSwapLima"))) {
                    fails.add("typing 'lima' shows " + rows);
                }
                ScreenSweepCases.shot(c, "Swap Accounts", "Search");
                EditBox box = search;
                c.ctx().runOnClient(mc -> box.setValue(""));
                c.ctx().waitTicks(3);
                int back = c.onClient(mc -> {
                    int n = 0;
                    for (AbstractWidget w : Frames.widgets(s)) {
                        if (SocialCases.plain(w).startsWith("HxSwap")) {
                            n++;
                        }
                    }
                    return n;
                });
                if (back != NAMES.length) {
                    fails.add("after clearing the search " + back + " rows exist, not " + NAMES.length);
                }
            }

            // Small window and big GUI scales: still inside the panel, nothing overlapping, a row and the footer shown.
            int[][] sizes = {{854, 480, 0}, {640, 480, 2}, {1280, 720, 4}, {1920, 1080, 4}};
            for (int[] sz : sizes) {
                BazaarV3Cases.setWindow(c, sz[0], sz[1], sz[2]);
                Screen now = SocialCases.current(c);
                String tag = sz[0] + "x" + sz[1] + " gui " + (sz[2] == 0 ? "auto" : sz[2]) + " ("
                        + c.onClient(mc -> now.width + "x" + now.height) + ")";
                c.ctx().getInput().setCursorPos(2, 2);
                ScreenSweepCases.shot(c, "Swap Accounts", "Small " + sz[0] + "x" + sz[1] + " gui " + (sz[2] == 0 ? "auto" : sz[2]));
                fails.addAll(layoutProblems(c, now, tag));
                List<String> rows = visibleRows(c, now);
                c.note(tag + ": rows visible " + rows.size());
                if (rows.isEmpty()) {
                    fails.add(tag + ": no account row visible");
                }
                for (String f : new String[]{"Back", "Direct Session Login", "Set Universal Proxy", "Universal"}) {
                    AbstractWidget w = ScreenSweepCases.widget(c, now, f);
                    if (w == null || !w.visible) {
                        fails.add(tag + ": no visible " + f);
                    }
                }
            }
        }
        for (String f : fails) {
            c.note("FAIL " + f);
        }
        c.check(fails.isEmpty(), fails.size() + " problem(s): " + fails);
    }

    // ---- 1851 buttons -----------------------------------------------------------------------------------------------

    /** A row's drawn top: its drawY where the row keeps one (clipped widget box), else the widget's y. */
    static int drawnY(AbstractWidget w) {
        try {
            return SocialCases.intField(w, "drawY");
        } catch (RuntimeException | AssertionError e) {
            return w.getY();
        }
    }

    static int drawnH(AbstractWidget w) {
        try {
            return SocialCases.intField(w, "drawH");
        } catch (RuntimeException | AssertionError e) {
            return w.getHeight();
        }
    }

    static String status(Session c, Screen s) {
        return c.onClient(mc -> String.valueOf(Mod.field(s, "statusMessage")));
    }

    static void waitIdle(Session c, Screen s) {
        c.waitUntil("the sign-in attempt finishes (offline, so it fails)",
                mc -> !Boolean.TRUE.equals(Mod.field(s, "busy")), 200);
        c.ctx().waitTicks(2);
    }

    /** The universal proxy file the mod writes, and whether the test hook points it into build/ (never the real one). */
    static Path universalFile(Session c) {
        Object p = c.onClient(mc -> Mod.field("proxy.config.ProxyConfig", "UNIVERSAL_PATH"));
        return p instanceof Path path ? path : null;
    }

    /** The proxy form: saved "host:port" loads into two boxes, paste splits, Tab order, a bad port saves nothing,
     *  Enter applies. Made-up documentation addresses only (the screenshot is shown to the owner). */
    static void proxyForm(Session c) throws Exception {
        String uuid = uuidOf(PROXIED);
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c)) {
            ScreenSweepCases.menuTheme(c, "AMBER");
            c.ctx().runOnClient(mc -> {
                try {
                    Object p = Mod.cls("proxy.config.AccountProxyProfile").getDeclaredConstructor().newInstance();
                    Mod.call(p, "parseAndSetAddress", "192.0.2.10:1080");
                    Mod.call(p, "setUsername", "exampleuser");
                    Mod.call(p, "setPassword", "examplepass");
                    Mod.staticCall("proxy.config.AccountProxyStore", "set", uuid, p);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            Screen s = proxyPage(c, uuid);
            c.check("192.0.2.10".equals(value(c, s, "IP address")) && "1080".equals(value(c, s, "Port"))
                    && "exampleuser".equals(value(c, s, "Username")) && "examplepass".equals(value(c, s, "Password")),
                    "the saved proxy did not load into its boxes");
            List<String> off = layoutProblems(c, s, "proxy form");
            c.check(off.isEmpty(), "layout: " + off);
            ScreenSweepCases.shot(c, "Swap Accounts", "Proxy Form");

            // Tab: IP address, Port, Username, Password.
            AbstractWidget ip = box(c, s, "IP address");
            SocialCases.pressAt(c, SocialCases.rect(ip));
            for (String next : new String[]{"Port", "Username", "Password"}) {
                c.ctx().getInput().pressKey(InputConstants.KEY_TAB);
                c.ctx().waitTicks(1);
                String at = c.onClient(mc -> s.getFocused() instanceof AbstractWidget w ? w.getMessage().getString()
                        : String.valueOf(s.getFocused()));
                c.check(next.equals(at), "Tab went to '" + at + "', not " + next);
            }

            // Pasting host:port into the empty IP box fills both (insertText is what Ctrl+V runs).
            c.ctx().runOnClient(mc -> {
                ((EditBox) find(s, "IP address")).setValue("");
                ((EditBox) find(s, "Port")).setValue("");
                ((EditBox) find(s, "IP address")).insertText("198.51.100.7:9050");
            });
            c.check("198.51.100.7".equals(value(c, s, "IP address")) && "9050".equals(value(c, s, "Port")),
                    "paste gave '" + value(c, s, "IP address") + "' and '" + value(c, s, "Port") + "'");

            // Letters never reach the port; 70000 is refused and nothing is saved.
            c.ctx().runOnClient(mc -> ((EditBox) find(s, "Port")).setValue("7a0b000"));
            c.check("70000".equals(value(c, s, "Port")), "port box holds '" + value(c, s, "Port") + "'");
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "Port")));
            c.ctx().getInput().pressKey(InputConstants.KEY_RETURN);
            c.ctx().waitTicks(2);
            c.check(SocialCases.current(c) == s, "a bad port closed the form");
            c.check("192.0.2.10:1080".equals(stored(c, uuid)), "a bad port changed the saved proxy");
            ScreenSweepCases.shot(c, "Swap Accounts", "Proxy Form Bad Port");

            c.ctx().runOnClient(mc -> ((EditBox) find(s, "Port")).setValue("9051"));
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "Port")));
            c.ctx().getInput().pressKey(InputConstants.KEY_RETURN);
            c.ctx().waitTicks(2);
            c.check(SocialCases.current(c) != s, "Enter did not apply and close the form");
            c.check("198.51.100.7:9051".equals(stored(c, uuid)), "Enter did not save the typed proxy");

            // Remove empties the boxes and the store.
            Screen again = proxyPage(c, uuid);
            SocialCases.pressAt(c, SocialCases.rect(ScreenSweepCases.widget(c, again, "Remove")));
            c.check(value(c, again, "IP address").isEmpty() && value(c, again, "Port").isEmpty()
                    && stored(c, uuid) == null, "Remove left the proxy behind");

            Screen uni = ScreenSweepCases.show(c, mc -> ScreenSweepCases.construct("proxy.gui.ProxyConfigScreen",
                    new Class<?>[]{Screen.class}, (Object) null));
            c.check(box(c, uni, "IP address") != null && box(c, uni, "Port") != null, "universal form has no two boxes");
            ScreenSweepCases.shot(c, "Swap Accounts", "Universal Proxy Form");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("proxy.config.AccountProxyStore", "remove", uuid);
            });
        }
    }

    /** A proxy with a login typed in one visit: leaving a box or choosing the type saves and keeps the form open, Go Back
     *  leaves. "address:port" typed into the address box counts as both. An address alone waits for its port without a green
     *  "saved" edge, and gets the shown 1080 on leaving. A form left as it was writes nothing. */
    static void proxyFormLogin(Session c) throws Exception {
        String uuid = uuidOf(PROXIED);
        List<String> fails = new ArrayList<>();
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c)) {
            ScreenSweepCases.menuTheme(c, "AMBER");
            Screen s = emptyProxyPage(c, uuid);
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "IP address")));
            for (String part : new String[]{"192.0.2.10", "9050", "exampleuser", "examplepass"}) {
                if (SocialCases.current(c) == s) {
                    c.ctx().getInput().typeChars(part);
                    c.ctx().waitTicks(1);
                    c.ctx().getInput().pressKey(InputConstants.KEY_TAB);
                    c.ctx().waitTicks(3);
                }
            }
            String login = saved(c, uuid);
            c.note("address, port, username and password typed with Tab between: form open "
                    + (SocialCases.current(c) == s) + ", saved " + login);
            if (SocialCases.current(c) != s) {
                fails.add("the form closed before the login was typed, saved " + login);
            } else {
                SocialCases.pressAt(c, SocialCases.rect(ScreenSweepCases.widget(c, s, "Socks4")));
                if (SocialCases.current(c) != s) {
                    fails.add("choosing Socks4 closed the form");
                } else {
                    SocialCases.pressAt(c, SocialCases.rect(ScreenSweepCases.widget(c, s, "Go Back")));
                }
                login = saved(c, uuid);
                if (!"SOCKS4 192.0.2.10:9050 exampleuser examplepass".equals(login)) {
                    fails.add("Go Back left " + login);
                }
            }

            s = emptyProxyPage(c, uuid);
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "IP address")));
            c.ctx().getInput().typeChars("198.51.100.7:9051");
            c.ctx().waitTicks(1);
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "Username")));
            c.note("198.51.100.7:9051 typed by hand: saved " + stored(c, uuid));
            if (!"198.51.100.7:9051".equals(stored(c, uuid))) {
                fails.add("address:port typed into the address box saved " + stored(c, uuid));
            }

            s = emptyProxyPage(c, uuid);
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "IP address")));
            c.ctx().getInput().typeChars("203.0.113.5");
            c.ctx().waitTicks(1);
            SocialCases.pressAt(c, SocialCases.rect(box(c, s, "Username")));
            AbstractWidget ip = box(c, s, "IP address");
            long edge = c.onClient(mc -> ((Number) Mod.field(ip, "flashUntil")).longValue());
            if (stored(c, uuid) != null) {
                fails.add("an address was saved before its port could be typed: " + stored(c, uuid));
            } else if (edge != 0) {
                fails.add("an address that was not saved showed the green edge");
            }
            SocialCases.pressAt(c, SocialCases.rect(ScreenSweepCases.widget(c, s, "Go Back")));
            c.note("203.0.113.5 with no port: green edge " + (edge != 0) + ", saved on leaving " + stored(c, uuid));
            if (!"203.0.113.5:1080".equals(stored(c, uuid))) {
                fails.add("an address left without a port saved " + stored(c, uuid));
            }

            Object before = c.onClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "get", uuid));
            s = proxyPage(c, uuid);
            SocialCases.pressAt(c, SocialCases.rect(ScreenSweepCases.widget(c, s, "Go Back")));
            if (SocialCases.current(c) == s
                    || c.onClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "get", uuid)) != before) {
                fails.add("Go Back on an untouched form stayed open or wrote the proxy again");
            }
            c.check(fails.isEmpty(), String.join("; ", fails));
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "remove", uuid));
        }
    }

    /** The account's form with no proxy saved. */
    private static Screen emptyProxyPage(Session c, String uuid) {
        c.ctx().runOnClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "remove", uuid));
        return proxyPage(c, uuid);
    }

    /** The saved proxy as "type address:port username password", or null. */
    private static String saved(Session c, String uuid) {
        return c.onClient(mc -> {
            Object p = Mod.staticCall("proxy.config.AccountProxyStore", "get", uuid);
            return p == null ? null : Mod.call(p, "getType") + " " + Mod.call(p, "getAddressString") + " "
                    + Mod.call(p, "getUsername") + " " + Mod.call(p, "getPassword");
        });
    }

    private static Screen proxyPage(Session c, String uuid) {
        Object account = c.onClient(mc -> {
            try {
                return Mod.cls("accounts.core.PrismAccount").getDeclaredConstructor(String.class, String.class,
                        String.class, String.class).newInstance(uuid, "ExampleAccount", "testkit-client",
                        "testkit-not-a-token");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        return ScreenSweepCases.show(c, mc -> ScreenSweepCases.construct("accounts.gui.AccountProxyConfigScreen",
                new Class<?>[]{Screen.class, account.getClass()}, null, account));
    }

    private static AbstractWidget find(Screen s, String name) {
        for (AbstractWidget w : Frames.widgets(s)) {
            if (w instanceof EditBox && w.getMessage().getString().equals(name)) {
                return w;
            }
        }
        return null;
    }

    private static AbstractWidget box(Session c, Screen s, String name) {
        return c.onClient(mc -> find(s, name));
    }

    private static String value(Session c, Screen s, String name) {
        return c.onClient(mc -> ((EditBox) find(s, name)).getValue());
    }

    private static String stored(Session c, String uuid) {
        return c.onClient(mc -> {
            Object p = Mod.staticCall("proxy.config.AccountProxyStore", "get", uuid);
            return p == null ? null : (String) Mod.call(p, "getAddressString");
        });
    }

    static void buttons(Session c) throws Exception {
        List<String> fails = new ArrayList<>();
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c); Accounts acc = new Accounts(c)) {
            ScreenSweepCases.menuTheme(c, "AMBER");
            Screen s = open(c);

            // A row press signs in as THAT account (offline: it fails, naming it).
            AbstractWidget bravo = row(c, s, NAMES[1]);
            c.check(bravo != null, "no row for " + NAMES[1]);
            SocialCases.pressAt(c, new int[]{bravo.getX() + 30, bravo.getY() + 2, 30, Math.max(4, bravo.getHeight() - 4)});
            waitIdle(c, s);
            String st = status(c, s);
            c.note("after a press on " + NAMES[1] + "'s row: " + st);
            if (!st.contains("sign in as " + NAMES[1])) {
                fails.add("a press on " + NAMES[1] + "'s row did not try to sign in as it: " + st);
            }
            Screen still = SocialCases.current(c);
            if (still != s) {
                fails.add("the failed sign-in left " + still + " open instead of the list");
            }

            // A plain Copy ID copies that account's UUID (the token is Shift-click only, since the 2026-10-25 security fix).
            Screen s2 = SocialCases.current(c);
            AbstractWidget echo = row(c, s2, NAMES[4]);
            AbstractWidget copy = echo == null ? null : inRow(c, s2, echo, "Copy ID");
            if (copy == null) {
                fails.add("no Copy ID in " + NAMES[4] + "'s row");
            } else {
                SocialCases.pressAt(c, SocialCases.rect(copy));
                waitIdle(c, s2);
                st = status(c, s2);
                c.note("after Copy ID on " + NAMES[4] + ": " + st);
                if (!st.contains("UUID of " + NAMES[4])) {
                    fails.add("Copy ID on " + NAMES[4] + " did not copy its UUID: " + st);
                }
            }

            // The row's proxy button opens that account's proxy page.
            AbstractWidget proxied = row(c, s2, NAMES[PROXIED]);
            AbstractWidget pb = proxied == null ? null : inRow(c, s2, proxied, "Edit Proxy");
            if (pb == null && proxied != null) {
                pb = inRow(c, s2, proxied, "Set Proxy");
                fails.add("the proxied account's button says '" + (pb == null ? null : SocialCases.plain(pb)) + "', not Edit Proxy");
            }
            if (pb == null) {
                fails.add("no proxy button in " + NAMES[PROXIED] + "'s row");
            } else {
                SocialCases.pressAt(c, SocialCases.rect(pb));
                Screen page = SocialCases.current(c);
                String cls = page == null ? "null" : page.getClass().getSimpleName();
                String who = page == null ? null : c.onClient(mc -> {
                    Object a = Mod.field(page, "account");
                    return a == null ? null : (String) Mod.call(a, "displayName");
                });
                c.note("the proxy button opened " + cls + " for " + who);
                if (!"AccountProxyConfigScreen".equals(cls) || !NAMES[PROXIED].equals(who)) {
                    fails.add("the proxy button opened " + cls + " for " + who);
                }
                ScreenSweepCases.shot(c, "Swap Accounts", "Account Proxy");
            }

            // Set Universal Proxy opens the proxy page, titled Universal Proxy.
            Screen list = open(c);
            AbstractWidget setU = ScreenSweepCases.widget(c, list, "Set Universal Proxy");
            if (setU == null) {
                fails.add("no Set Universal Proxy button");
            } else {
                SocialCases.pressAt(c, SocialCases.rect(setU));
                Screen page = SocialCases.current(c);
                String cls = page == null ? "null" : page.getClass().getSimpleName();
                String title = page == null ? null : c.onClient(mc -> page.getTitle().getString());
                c.note("Set Universal Proxy opened " + cls + " '" + title + "'");
                if (!"ProxyConfigScreen".equals(cls) || !"Universal Proxy".equals(title)) {
                    fails.add("Set Universal Proxy opened " + cls + " '" + title + "'");
                }
                ScreenSweepCases.shot(c, "Swap Accounts", "Universal Proxy Page");
            }

            // The Universal switch, only against the test hook's file.
            list = open(c);
            Path uni = universalFile(c);
            String hook = System.getProperty("prismaccountswitcher.universalProxyFile");
            boolean safe = uni != null && hook != null && uni.toAbsolutePath().normalize()
                    .equals(Path.of(hook).toAbsolutePath().normalize());
            c.note("universal proxy file " + uni + " (hook " + hook + ")");
            if (!safe) {
                fails.add("the mod's universal proxy file is " + uni + ", not the test hook's " + hook
                        + " - the Universal switch was NOT pressed (it would write the real shared file)");
            } else {
                Files.deleteIfExists(uni);
                Object[] saved = c.onClient(mc -> {
                    Object inst = Mod.staticCall("proxy.config.ProxyConfig", "getInstance");
                    return new Object[]{Mod.call(inst, "getAddressString"), Mod.call(inst, "isEnabled")};
                });
                try {
                    c.ctx().runOnClient(mc -> {
                        Object inst = Mod.staticCall("proxy.config.ProxyConfig", "getInstance");
                        Mod.call(inst, "parseAndSetAddress", "");
                    });
                    AbstractWidget sw = ScreenSweepCases.widget(c, list, "Universal");
                    if (sw == null) {
                        fails.add("no Universal switch");
                    } else {
                        SocialCases.pressAt(c, SocialCases.rect(sw));
                        String label = c.onClient(mc -> SocialCases.plain(sw));
                        boolean on = c.onClient(mc -> (Boolean) Mod.staticCall("proxy.config.ProxyConfig", "isUniversalActive"));
                        c.note("Universal with no proxy set: '" + label + "', active " + on);
                        if (on || !label.contains("Set Universal Proxy first")) {
                            fails.add("Universal with no proxy set says '" + label + "', active " + on);
                        }
                        ScreenSweepCases.shot(c, "Swap Accounts", "Universal Refused");
                        c.ctx().runOnClient(mc -> {
                            Object inst = Mod.staticCall("proxy.config.ProxyConfig", "getInstance");
                            Mod.call(inst, "parseAndSetAddress", "127.0.0.1:1");
                        });
                        SocialCases.pressAt(c, SocialCases.rect(sw));
                        on = c.onClient(mc -> (Boolean) Mod.staticCall("proxy.config.ProxyConfig", "isUniversalActive"));
                        label = c.onClient(mc -> SocialCases.plain(sw));
                        c.note("Universal with a proxy: '" + label + "', active " + on + ", file " + Files.exists(uni));
                        if (!on || !label.contains("ON")) {
                            fails.add("Universal did not turn on: '" + label + "', active " + on);
                        }
                        Screen nowList = SocialCases.current(c);
                        AbstractWidget plainRow = row(c, nowList, NAMES[0]);
                        if (plainRow != null) {
                            List<String> t = textsIn(c, nowList, SocialCases.rect(plainRow));
                            if (t.stream().noneMatch(x -> x.startsWith("Universal proxy"))) {
                                fails.add("with Universal on, a row does not say Universal proxy: " + t);
                            }
                        }
                        ScreenSweepCases.shot(c, "Swap Accounts", "Universal On");
                        AbstractWidget sw2 = ScreenSweepCases.widget(c, nowList, "Universal");
                        SocialCases.pressAt(c, SocialCases.rect(sw2));
                        on = c.onClient(mc -> (Boolean) Mod.staticCall("proxy.config.ProxyConfig", "isUniversalActive"));
                        label = c.onClient(mc -> SocialCases.plain(sw2));
                        c.note("Universal pressed again: '" + label + "', active " + on);
                        if (on || !label.contains("OFF")) {
                            fails.add("Universal did not turn off: '" + label + "', active " + on);
                        }
                    }
                } finally {
                    c.ctx().runOnClient(mc -> {
                        Object inst = Mod.staticCall("proxy.config.ProxyConfig", "getInstance");
                        Mod.call(inst, "parseAndSetAddress", (String) saved[0]);
                        Mod.call(inst, "setEnabled", (Boolean) saved[1]);
                        Mod.call(inst, "save");
                    });
                    Files.deleteIfExists(uni);
                }
            }

            // Direct Session Login opens its page; Back closes the list.
            list = open(c);
            AbstractWidget direct = ScreenSweepCases.widget(c, list, "Direct Session Login");
            if (direct == null) {
                fails.add("no Direct Session Login button");
            } else {
                SocialCases.pressAt(c, SocialCases.rect(direct));
                Screen page = SocialCases.current(c);
                String cls = page == null ? "null" : page.getClass().getSimpleName();
                c.note("Direct Session Login opened " + cls);
                if (!"DirectSessionLoginScreen".equals(cls)) {
                    fails.add("Direct Session Login opened " + cls);
                }
            }
            list = open(c);
            AbstractWidget back = ScreenSweepCases.widget(c, list, "Back");
            SocialCases.pressAt(c, SocialCases.rect(back));
            Screen after = SocialCases.current(c);
            c.note("after Back: " + after);
            if (after != null) {
                fails.add("Back left " + after + " open");
            }
        }
        for (String f : fails) {
            c.note("FAIL " + f);
        }
        c.check(fails.isEmpty(), fails.size() + " problem(s): " + fails);
    }

    // ---- 1852 active / hint -----------------------------------------------------------------------------------------

    /** The hint line killer560 asked to remove (2026-10-16). */
    static final String HINT = "Click an account to switch to it.";

    /**
     * killer560 (2026-10-16): "Make Active a bit more noticeable, and remove the 'Click an account to switch to it' line."
     * At three window sizes, measured on the screenshot: the hint is drawn nowhere and the list runs down to the footer
     * (its bottom within 10 units of the footer's top, where the hint row left 20); the signed-in account's card carries
     * a SOLID accent pill (at least two pixel rows inside the card with a run of 20+ units of the accent color, which a
     * plain card has none of) and its background, sampled where no text is, is at least 35 (RGB distance) nearer the
     * accent than a plain card's. Fails on main: the hint is there, the list stops 20 above the footer, and the tag is a
     * faint green outline.
     */
    static void active(Session c) throws Exception {
        List<String> fails = new ArrayList<>();
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c); Accounts acc = new Accounts(c)) {
            ScreenSweepCases.menuTheme(c, "AMBER");
            int[][] sizes = {{1920, 1080, 2}, {854, 480, 2}, {1920, 1080, 3}};
            int measured = 0;
            for (int[] sz : sizes) {
                BazaarV3Cases.setWindow(c, sz[0], sz[1], sz[2]);
                Screen s = open(c);
                c.ctx().getInput().setCursorPos(2, 2);
                c.ctx().waitTicks(12);
                String tag = sz[0] + "x" + sz[1] + " gui " + sz[2];
                List<String> texts = allTexts(c, s);
                if (texts.stream().anyMatch(x -> x.contains("Click an account"))) {
                    fails.add(tag + ": still draws '" + HINT + "'");
                }
                int[] list = list(c, s);
                int footerTop = c.onClient(mc -> SocialCases.intField(s, "footerTop"));
                int gap = footerTop - (list[1] + list[3]);
                c.note(tag + ": list " + SocialCases.str(list) + ", footer top " + footerTop + ", gap " + gap);
                if (gap > 10) {
                    fails.add(tag + ": the list stops " + gap + " units above the footer - the hint's row was not given back");
                }
                AbstractWidget active = row(c, s, NAMES[ACTIVE]);
                AbstractWidget plain = row(c, s, NAMES[0]);
                if (active == null || plain == null || !active.visible || !plain.visible) {
                    fails.add(tag + ": the active and a plain row are not both visible");
                    continue;
                }
                int accent = c.onClient(mc -> (Integer) Mod.field("gui.MenuStyle", "OR")) & 0xFFFFFF;
                int[] ar = SocialCases.rect(active);
                int[] pr = SocialCases.rect(plain);
                AbstractWidget copyA = inRow(c, s, active, "Copy ID");
                AbstractWidget copyP = inRow(c, s, plain, "Copy ID");
                int textRightA = copyA == null ? ar[0] + ar[2] - 120 : copyA.getX();
                int textRightP = copyP == null ? pr[0] + pr[2] - 120 : copyP.getX();
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(
                        ScreenSweepCases.shot(c, "Swap Accounts", "Active " + sz[0] + "x" + sz[1] + " gui " + sz[2]).toFile());
                double ppu = img.getWidth() / (double) c.onClient(mc -> s.width);
                int pillA = accentRows(img, ar, ppu, accent);
                int pillP = accentRows(img, pr, ppu, accent);
                double[] bgA = background(img, ar, textRightA, ppu);
                double[] bgP = background(img, pr, textRightP, ppu);
                double dA = dist(bgA, accent);
                double dP = dist(bgP, accent);
                c.note(String.format(Locale.ROOT, "%s: accent-run rows active %d plain %d; background active (%.0f,%.0f,%.0f) "
                        + "plain (%.0f,%.0f,%.0f), distance to the accent %.1f vs %.1f", tag, pillA, pillP, bgA[0], bgA[1],
                        bgA[2], bgP[0], bgP[1], bgP[2], dA, dP));
                measured++;
                if (pillA < 2 || pillP > 0) {
                    fails.add(tag + ": no solid accent pill on the active row (" + pillA + " accent-run rows, a plain row "
                            + pillP + ")");
                }
                if (dP - dA < 35) {
                    fails.add(String.format(Locale.ROOT, "%s: the active card's background is only %.1f nearer the accent "
                            + "than a plain one's", tag, dP - dA));
                }
            }
            if (measured < sizes.length) {
                fails.add("only " + measured + " of " + sizes.length + " sizes were measured");
            }
        }
        for (String f : fails) {
            c.note("FAIL " + f);
        }
        c.check(fails.isEmpty(), fails.size() + " problem(s): " + fails);
    }

    /** Pixel rows inside the card (8 units in from the left, 3 from the other edges) holding a run of 20+ units of the
     *  accent color - only a solid accent fill makes one; the frame and the side bar are outside the inset. */
    static int accentRows(java.awt.image.BufferedImage img, int[] r, double ppu, int accent) {
        int x0 = (int) Math.ceil((r[0] + 8) * ppu);
        int x1 = (int) Math.floor((r[0] + r[2] - 3) * ppu);
        int y0 = (int) Math.ceil((r[1] + 3) * ppu);
        int y1 = (int) Math.floor((r[1] + r[3] - 3) * ppu);
        int need = (int) Math.round(20 * ppu);
        int rows = 0;
        for (int y = Math.max(0, y0); y < Math.min(img.getHeight(), y1); y++) {
            int run = 0;
            int best = 0;
            for (int x = Math.max(0, x0); x < Math.min(img.getWidth(), x1); x++) {
                int rgb = img.getRGB(x, y) & 0xFFFFFF;
                boolean hit = true;
                for (int sh = 0; sh < 24; sh += 8) {
                    hit &= Math.abs(((rgb >> sh) & 0xFF) - ((accent >> sh) & 0xFF)) <= 8;
                }
                run = hit ? run + 1 : 0;
                best = Math.max(best, run);
            }
            if (best >= need) {
                rows++;
            }
        }
        return rows;
    }

    /** The card's mean color over a strip with no text: 30..10 units left of its buttons, 3 units in from top/bottom. */
    static double[] background(java.awt.image.BufferedImage img, int[] r, int textRight, double ppu) {
        int x0 = (int) Math.ceil((textRight - 30) * ppu);
        int x1 = (int) Math.floor((textRight - 10) * ppu);
        int y0 = (int) Math.ceil((r[1] + 3) * ppu);
        int y1 = (int) Math.floor((r[1] + r[3] - 3) * ppu);
        double[] sum = new double[3];
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = img.getRGB(x, y);
                sum[0] += (rgb >> 16) & 0xFF;
                sum[1] += (rgb >> 8) & 0xFF;
                sum[2] += rgb & 0xFF;
                n++;
            }
        }
        return new double[]{sum[0] / Math.max(1, n), sum[1] / Math.max(1, n), sum[2] / Math.max(1, n)};
    }

    static double dist(double[] c, int rgb) {
        double dr = c[0] - ((rgb >> 16) & 0xFF);
        double dg = c[1] - ((rgb >> 8) & 0xFF);
        double db = c[2] - (rgb & 0xFF);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    // ---- 1853 Modrinth App accounts ---------------------------------------------------------------------------------

    static final String[] MR_NAMES = {"HxMrAlpha", "HxMrBravo", "HxMrCharlie"};

    /**
     * killer560 (2026-11-01): "If i play on modrinth and try to swap accounts I can but it is pulling the accounts from my
     * prism launcher instead of accounts from modrinth. Make that swap." With the launcher forced to Modrinth
     * ({@code killer560smod.accounts.launcher}) and {@code killer560smod.modrinthAppDb} at a copy of the fixture
     * {@code testkit-fixtures/modrinth-app.db} (the Modrinth App's real {@code minecraft_users} schema, fake tokens; rows
     * stored Bravo, Charlie, Alpha with Alpha active), while the Prism file still holds the 14 HxSwap accounts: the list
     * shows exactly the three Modrinth accounts, the active one (Alpha) on top, and no Prism account; a press on Bravo
     * (expired token) says its Modrinth sign-in has expired (the Modrinth branch acted, nothing sent); a press on Charlie
     * (current token) tries the token and fails offline without the expiry message; the fixture's bytes are unchanged
     * (read only). With the properties cleared the Prism accounts come back and no Modrinth one shows. Fails on main: the
     * list is the 14 Prism accounts.
     */
    static void modrinth(Session c) throws Exception {
        List<String> fails = new ArrayList<>();
        Path db = Files.createTempFile("testkit-modrinth-app", ".db");
        try (var in = SwapAccountsCases.class.getResourceAsStream("/testkit-fixtures/modrinth-app.db")) {
            c.check(in != null, "fixture testkit-fixtures/modrinth-app.db is missing");
            Files.copy(in, db, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        byte[] before = Files.readAllBytes(db);
        try (ScreenSweepCases.SweepEnv env = new ScreenSweepCases.SweepEnv(c); Accounts acc = new Accounts(c)) {
            ScreenSweepCases.menuTheme(c, "AMBER");
            System.setProperty("killer560smod.accounts.launcher", "modrinth");
            System.setProperty("killer560smod.modrinthAppDb", db.toString());
            Screen s = open(c);
            ScreenSweepCases.shot(c, "Swap Accounts", "Modrinth");
            List<String> shown = c.onClient(mc -> {
                List<AbstractWidget> ws = new ArrayList<>();
                for (AbstractWidget w : Frames.widgets(s)) {
                    String p = SocialCases.plain(w);
                    if (w.visible && (p.startsWith("HxMr") || p.startsWith("HxSwap"))) {
                        ws.add(w);
                    }
                }
                ws.sort(java.util.Comparator.comparingInt(AbstractWidget::getY));
                List<String> out = new ArrayList<>();
                for (AbstractWidget w : ws) {
                    out.add(SocialCases.plain(w));
                }
                return out;
            });
            c.note("rows under Modrinth: " + shown + "; status " + status(c, s));
            if (!shown.equals(List.of("HxMrAlpha", "HxMrBravo", "HxMrCharlie"))) {
                fails.add("the Modrinth list is not exactly Alpha (active, first), Bravo, Charlie: " + shown);
            }

            AbstractWidget bravo = row(c, s, "HxMrBravo");
            if (bravo == null) {
                fails.add("no row for HxMrBravo");
            } else {
                SocialCases.pressAt(c, new int[]{bravo.getX() + 30, bravo.getY() + 2, 30, Math.max(4, bravo.getHeight() - 4)});
                waitIdle(c, s);
                String st = status(c, SocialCases.current(c));
                c.note("after a press on HxMrBravo (expired): " + st);
                if (!st.contains("Modrinth App's sign-in for HxMrBravo has expired")) {
                    fails.add("an expired Modrinth account did not say so: " + st);
                }
            }
            Screen s2 = SocialCases.current(c);
            AbstractWidget charlie = s2 == null ? null : row(c, s2, "HxMrCharlie");
            if (charlie == null) {
                fails.add("no row for HxMrCharlie after the first press");
            } else {
                SocialCases.pressAt(c, new int[]{charlie.getX() + 30, charlie.getY() + 2, 30, Math.max(4, charlie.getHeight() - 4)});
                waitIdle(c, s2);
                String st = status(c, SocialCases.current(c));
                c.note("after a press on HxMrCharlie (current token, offline): " + st);
                if (!st.contains("sign in as HxMrCharlie") || st.contains("expired")) {
                    fails.add("a current Modrinth account did not try its token: " + st);
                }
            }

            System.clearProperty("killer560smod.accounts.launcher");
            System.clearProperty("killer560smod.modrinthAppDb");
            Screen p = open(c);
            List<String> prism = visibleRows(c, p);
            boolean anyMr = c.onClient(mc -> {
                for (AbstractWidget w : Frames.widgets(p)) {
                    if (SocialCases.plain(w).startsWith("HxMr")) {
                        return true;
                    }
                }
                return false;
            });
            c.note("rows back on Prism: " + prism.size() + " HxSwap, Modrinth rows " + anyMr);
            if (prism.isEmpty() || anyMr) {
                fails.add("without the Modrinth override the Prism accounts did not come back: " + prism + ", HxMr shown " + anyMr);
            }
        } finally {
            System.clearProperty("killer560smod.accounts.launcher");
            System.clearProperty("killer560smod.modrinthAppDb");
        }
        if (!java.util.Arrays.equals(before, Files.readAllBytes(db))) {
            fails.add("the Modrinth fixture changed: the reader wrote to it");
        }
        if (Files.exists(Path.of(db + "-shm")) || Files.exists(Path.of(db + "-wal"))) {
            fails.add("the reader created a -shm or -wal beside the fixture");
        }
        Files.deleteIfExists(db);
        for (String f : fails) {
            c.note("FAIL " + f);
        }
        c.check(fails.isEmpty(), fails.size() + " problem(s): " + fails);
    }
}
