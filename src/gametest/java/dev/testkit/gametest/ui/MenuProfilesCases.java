package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The Profiles page of the Option A menu (mod menu-profiles-ctrlf; killer560, 2026-10-13: "I dont like how this profile
 * screen is set up"). Every press is a REAL click on the screen at the button's center, so a painted card under a button
 * that took the click would fail it, and every action is proved on disk:
 * <ul>
 *   <li>948 the page: an Active Profile card naming the loaded profile, a card per saved profile (one per
 *       {@code listProfiles} entry, each holding its Export and Delete, and Load unless it is the active one); typing a
 *       name and pressing Save Current As New writes that profile's folder with files; New Blank Profile writes another;
 *       Load on a card writes the active marker and the card then has no Load (the Active badge's card); Delete once
 *       leaves the folder and turns the button into a red Confirm, Confirm removes the folder; Ctrl F with the name box
 *       focused moves the cursor to the search without touching the name; screenshots in all five themes.</li>
 * </ul>
 */
final class MenuProfilesCases {

    private MenuProfilesCases() {
    }

    private static final String PM = "profiles.ProfileManager";

    private static List<AbstractWidget> rows(Screen s) {
        return MenuACases.paneRows(s);
    }

    private static boolean isPanel(AbstractWidget w) {
        return w.getClass().getSimpleName().equals("PaintedPanel");
    }

    private static AbstractWidget panel(Screen s, String label) {
        for (AbstractWidget w : rows(s)) {
            if (isPanel(w) && ModScreenDriver.label(w).equals(label)) {
                return w;
            }
        }
        return null;
    }

    /** The real button labeled {@code label} inside {@code card}'s box, or null. */
    private static AbstractWidget buttonIn(Screen s, AbstractWidget card, String label) {
        for (AbstractWidget w : rows(s)) {
            if (!isPanel(w) && ModScreenDriver.label(w).equals(label) && w.getX() >= card.getX()
                    && w.getX() + w.getWidth() <= card.getX() + card.getWidth() && w.getY() >= card.getY()
                    && w.getY() + w.getHeight() <= card.getY() + card.getHeight()) {
                return w;
            }
        }
        return null;
    }

    private static AbstractWidget row(Screen s, String label) {
        for (AbstractWidget w : rows(s)) {
            if (!isPanel(w) && ModScreenDriver.label(w).equals(label)) {
                return w;
            }
        }
        return null;
    }

    /**
     * A real left click at the widget's center, through the screen (as a mouse press arrives). A widget outside the
     * visible pane (the narrow drawer of a testing build's Untested category) is scrolled into view first, as he would.
     */
    static void click(Screen s, AbstractWidget w) {
        int top = (Integer) Mod.field(s, "contentY");
        int view = (Integer) Mod.field(s, "visibleContentHeight");
        int scroll = (Integer) Mod.field(s, "scrollOffset");
        int delta = 0;
        if (w.getY() < top) {
            delta = w.getY() - top - 4;
        } else if (w.getY() + w.getHeight() > top + view) {
            delta = w.getY() + w.getHeight() - (top + view) + 4;
        }
        if (delta != 0) {
            String label = ModScreenDriver.label(w);
            int x = w.getX();
            int y = w.getY();
            Mod.setField(Mod.ROOT + MenuACases.SCREEN, "scrollOffset", Math.max(0, scroll + delta));
            Mod.call(s, "refresh");
            int moved = scroll - (Integer) Mod.field(s, "scrollOffset");
            AbstractWidget again = null;
            for (AbstractWidget r : rows(s)) {
                if (!isPanel(r) && ModScreenDriver.label(r).equals(label) && r.getX() == x && r.getY() == y + moved) {
                    again = r;
                }
            }
            if (again == null) {
                throw new AssertionError("lost '" + label + "' scrolling it into view");
            }
            w = again;
        }
        MenuACases.press(s, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
    }

    /** Shows the Profiles tab wherever it lives (its page; a drawer in a testing build's Untested category). */
    static void showProfiles(Screen s) {
        Mod.call(s, "openFeature", MenuACases.leaf("ProfilesTab"));
    }

    static Path dir(String name) {
        return ((Path) R.getStatic(R.cls(PM), "PROFILES_DIR")).resolve(name);
    }

    private static int files(Path dir) throws Exception {
        if (!Files.isDirectory(dir)) {
            return -1;
        }
        try (java.util.stream.Stream<Path> st = Files.list(dir)) {
            return (int) st.count();
        }
    }

    static String marker() throws Exception {
        Path m = (Path) R.getStatic(R.cls(PM), "ACTIVE_MARKER");
        return Files.exists(m) ? Files.readString(m, StandardCharsets.UTF_8).trim() : null;
    }

    /** A real click on the card's Load; null, or why there was nothing to click. */
    static String clickLoad(Screen s, String profile) {
        return clickOn(s, profile, "Load");
    }

    private static String clickOn(Screen s, String profile, String button) {
        AbstractWidget card = panel(s, profile);
        AbstractWidget b = card == null ? null : buttonIn(s, card, button);
        if (b == null) {
            return "no " + button + " on the " + profile + " card";
        }
        click(s, b);
        return null;
    }

    /** Types {@code name} into the page's name box and clicks {@code button}; null, or what was missing. */
    private static String makeAs(Screen s, String name, String button) {
        if (!(row(s, "Profile name") instanceof EditBox box)) {
            return "no Profile name box on the page";
        }
        click(s, box);
        box.setValue("");
        MenuACases.type(s, name);
        AbstractWidget b = row(s, button);
        if (b == null) {
            return "no " + button + " button";
        }
        click(s, b);
        return null;
    }

    /** Clicks Rename on the card, types the new name and presses Enter; null, or what was missing. */
    private static String rename(Screen s, String profile, String name) {
        String why = clickOn(s, profile, "Rename");
        if (why != null) {
            return why;
        }
        Mod.call(s, "refresh");
        if (!(row(s, "New name") instanceof EditBox box)) {
            return "Rename did not turn the card's name into a box";
        }
        if (!profile.equals(box.getValue())) {
            return "the rename box starts with '" + box.getValue() + "', not the current name";
        }
        click(s, box);
        box.setValue("");
        MenuACases.type(s, name);
        if (!name.equals(box.getValue())) {
            return "the rename box holds '" + box.getValue() + "' after typing";
        }
        if (buttonIn(s, panel(s, profile), "Cancel") == null) {
            return "the renaming card lacks Cancel";
        }
        MenuACases.key(s, InputConstants.KEY_RETURN, 0);
        return null;
    }

    /** Ticks until no button of the page is at work any more. */
    static void waitPage(UiCase c) {
        for (int i = 0; i < 1200 && working(); i++) {
            c.ticks(1);
        }
        c.check(!working(), "a button of the page never got done");
    }

    /** Whether a button's work is under way; never in a jar that does it all inside the click. */
    private static boolean working() {
        try {
            java.lang.reflect.Field running = Mod.cls("gui.tab.ProfilesTab").getDeclaredField("RUNNING");
            running.setAccessible(true);
            return !((java.util.Set<?>) running.get(null)).isEmpty();
        } catch (NoSuchFieldException e) {
            return false;
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /** Keeps the mod's profile code busy from another thread until {@code release}, {@code seconds} at most. */
    private static Thread keepBusy(UiCase c, CountDownLatch release, int seconds) throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        Class<?> pm = R.cls(PM);
        Thread busy = new Thread(() -> {
            synchronized (pm) {
                held.countDown();
                try {
                    release.await(seconds, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    // the case is over
                }
            }
        }, "testkit-profile-lock");
        busy.setDaemon(true);
        busy.start();
        c.check(held.await(30, TimeUnit.SECONDS), "control: the profile code never became free");
        return busy;
    }

    /** Load works in the background: ticks until {@code profile}'s card is the active one (no Load, no "Loading..."). */
    static void waitLoaded(UiCase c, Screen s, String profile) {
        for (int i = 0; i < 600; i++) {
            boolean active = c.onClient(mc -> {
                AbstractWidget card = panel(s, profile);
                return card != null && buttonIn(s, card, "Load") == null && buttonIn(s, card, "Loading...") == null;
            });
            if (active) {
                return;
            }
            c.ticks(1);
        }
    }

    static void page(UiCase c) throws Exception {
        String pre = "tk-948-pre";
        String alpha = "tk-948-alpha";
        String blank = "tk-948-blank";
        String[] extra = {"Dungeons", "Legit", "Mining"};
        Path markerPath = (Path) R.getStatic(R.cls(PM), "ACTIVE_MARKER");
        String activeBefore = marker();
        Object menuCfg = Mod.cfg("gui.MenuConfig");
        String oldTheme = ((Enum<?>) Mod.call(menuCfg, "getTheme")).name();
        int[] oldWindow = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = (Boolean) Mod.call(hud, "isAutoScale");
        @SuppressWarnings("unchecked")
        List<String> existing = (List<String>) Mod.staticCall(PM, "listProfiles");
        List<String> made = new ArrayList<>();
        boolean loaded = false;
        Screen[] s = new Screen[1];
        try {
            c.onClient(mc -> {
                HudMenuProfilesCases.resultText(Mod.staticCall(PM, "saveCurrentAsProfile", pre));
                made.add(pre);
                for (String e : extra) {
                    if (!existing.contains(e)) {
                        Mod.staticCall(PM, "saveCurrentAsProfile", e);
                        made.add(e);
                    }
                }
                Mod.call(menuCfg, "setTheme", Mod.enumValue("gui.MenuTheme", "AMBER"));
                try {
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                Mod.call(s[0], "selectCategory", "Home");
                return null;
            });
            c.ticks(3);
            // Profiles, wherever it lives (its own page; in a testing build a drawer in Untested). Home's Profiles button
            // went on 2026-10-13 (mod doc-menu, killer560: the sidebar has Profiles), so the leaf is opened directly.
            String reached = c.onClient(mc -> {
                if (Mod.call(s[0], "homeButtonBounds", "Profiles") != null) {
                    return "Home still has a Profiles button";
                }
                Mod.call(s[0], "openFeature", MenuACases.leaf("ProfilesTab"));
                Object open = Mod.call(s[0], "openFeature");
                return row(s[0], "Profile name") != null ? null : "opening the Profiles tab left the menu on "
                        + (open == null ? "no drawer" : open.getClass().getSimpleName()) + " with no Profile name box";
            });
            c.check(reached == null, reached);
            boolean drawer = c.onClient(mc -> Mod.call(s[0], "openFeature") != null);
            c.note("the Profiles tab opened " + (drawer ? "in a drawer (testing build: Untested)" : "as its page")
                    + "; Home has no Profiles button");

            // Save Current As New: the name typed into the real box (a real click focuses it).
            String why = c.onClient(mc -> {
                AbstractWidget box = row(s[0], "Profile name");
                if (!(box instanceof EditBox eb)) {
                    return "no Profile name box on the page";
                }
                click(s[0], box);
                if (!eb.isFocused()) {
                    return "a click on the name box did not focus it";
                }
                MenuACases.type(s[0], alpha);
                if (!alpha.equals(eb.getValue())) {
                    return "the name box holds '" + eb.getValue() + "' after typing";
                }
                // Ctrl F while the name box has focus: the search takes the cursor, the name stays as typed.
                MenuACases.key(s[0], InputConstants.KEY_F, InputConstants.MOD_CONTROL);
                EditBox search = (EditBox) Mod.field(s[0], "searchField");
                if (!search.isFocused() || eb.isFocused()) {
                    return "Ctrl F with the name box focused: search focused " + search.isFocused() + ", name box "
                            + eb.isFocused();
                }
                if (!alpha.equals(eb.getValue()) || !search.getValue().isEmpty()) {
                    return "Ctrl F changed the text: name '" + eb.getValue() + "', search '" + search.getValue() + "'";
                }
                MenuACases.key(s[0], InputConstants.KEY_ESCAPE, 0); // clears and leaves the search
                c.note("Ctrl F with the name box focused moved the cursor to the search; the name kept '" + alpha + "'");
                AbstractWidget save = row(s[0], "Save Current As New");
                if (save == null) {
                    return "no Save Current As New button";
                }
                click(s[0], save);
                return null;
            });
            c.check(why == null, why);
            made.add(alpha);
            waitPage(c);
            int alphaFiles = files(dir(alpha));
            c.note("Save Current As New wrote " + dir(alpha) + " with " + alphaFiles + " file(s)");
            c.check(alphaFiles >= 5, "Save Current As New wrote " + alphaFiles + " file(s) for " + alpha);

            // New Blank Profile, named from the box.
            why = c.onClient(mc -> makeAs(s[0], blank, "New Blank Profile"));
            c.check(why == null, why);
            made.add(blank);
            waitPage(c);
            int blankFiles = files(dir(blank));
            c.note("New Blank Profile wrote " + dir(blank) + " with " + blankFiles + " file(s)");
            c.check(blankFiles >= 5, "New Blank Profile wrote " + blankFiles + " file(s) for " + blank);

            // A card per profile, each with its own buttons.
            why = c.onClient(mc -> {
                @SuppressWarnings("unchecked")
                List<String> listed = (List<String>) Mod.staticCall(PM, "listProfiles");
                String active = (String) Mod.staticCall(PM, "getActiveProfile");
                List<String> cards = new ArrayList<>();
                for (AbstractWidget w : rows(s[0])) {
                    if (isPanel(w) && listed.contains(ModScreenDriver.label(w))) {
                        cards.add(ModScreenDriver.label(w));
                    }
                }
                if (!cards.equals(listed)) {
                    return "profile cards " + cards + " are not the saved profiles " + listed;
                }
                for (String p : listed) {
                    AbstractWidget card = panel(s[0], p);
                    boolean act = p.equals(active);
                    if (buttonIn(s[0], card, "Export") == null || buttonIn(s[0], card, "Delete") == null
                            || (buttonIn(s[0], card, "Load") == null) != act) {
                        return "card '" + p + "' (active " + act + ") lacks its buttons";
                    }
                }
                c.note(cards.size() + " profile cards " + cards + ", each with its Export and Delete (and Load unless active)");
                return null;
            });
            c.check(why == null, why);

            // Load: a real click on the alpha card's Load.
            why = c.onClient(mc -> clickLoad(s[0], alpha));
            c.check(why == null, why);
            loaded = true;
            waitLoaded(c, s[0], alpha);
            c.ticks(2);
            String now = marker();
            c.note("after Load: the active marker on disk reads '" + now + "'");
            c.check(alpha.equals(now), "Load did not make " + alpha + " active on disk (marker '" + now + "')");
            why = c.onClient(mc -> {
                showProfiles(s[0]);
                AbstractWidget head = null;
                for (AbstractWidget w : rows(s[0])) {
                    if (isPanel(w) && ModScreenDriver.label(w).startsWith("Active profile: ")) {
                        head = w;
                    }
                }
                if (head == null || !ModScreenDriver.label(head).equals("Active profile: " + alpha)) {
                    return "the Active Profile card reads " + (head == null ? "nothing" : "'" + ModScreenDriver.label(head) + "'");
                }
                AbstractWidget card = panel(s[0], alpha);
                if (card == null || buttonIn(s[0], card, "Load") != null || buttonIn(s[0], card, "Export") == null) {
                    return "the active card still offers Load (or lost Export)";
                }
                c.note("the Active Profile card reads '" + ModScreenDriver.label(head) + "'; the active card has no Load");
                return null;
            });
            c.check(why == null, why);

            // Delete asks for a second click.
            why = c.onClient(mc -> clickOn(s[0], blank, "Delete"));
            c.check(why == null, why);
            int afterOne = files(dir(blank));
            c.note("after one Delete click the folder holds " + afterOne + " file(s)");
            c.check(afterOne == blankFiles, "one Delete click already removed " + blank + " (" + afterOne + " files)");
            why = c.onClient(mc -> clickOn(s[0], blank, "Confirm"));
            c.check(why == null, why);
            waitPage(c);
            boolean gone = !Files.exists(dir(blank));
            c.note("after Confirm the folder exists: " + !gone);
            c.check(gone, "Confirm did not delete " + dir(blank));
            boolean cardGone = c.onClient(mc -> panel(s[0], blank) == null);
            c.check(cardGone, "the deleted profile still has a card");
            made.remove(blank);

            // Screenshots at 1920x1080 GUI 2 (Auto Scale on, as he plays), every theme.
            c.onClient(mc -> {
                Mod.call(Mod.cfg("hud.HudConfig"), "setAutoScale", true);
                return null;
            });
            c.ctx().getInput().resizeWindow(1920, 1080);
            c.ticks(3);
            c.onClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
                return null;
            });
            c.ticks(3);
            List<String> shots = new ArrayList<>();
            for (String theme : new String[]{"AMBER", "LIGHT", "DARK", "OCEAN"}) {
                c.onClient(mc -> {
                    // re-read: a profile Load replaces the config objects
                    Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                    showProfiles(s[0]);
                    return null;
                });
                shots.add(MenuACases.shot(c, s[0], "profiles-" + theme.toLowerCase(java.util.Locale.ROOT), null));
            }
            int[] customSet = {0xFF2EC4B6, 0xFF101820, 0xFF1B2733, 0xFFE8F1F2, 0xFF2EC4B6};
            c.onClient(mc -> {
                Object[] slots = Mod.cls("gui.MenuTheme$Slot").getEnumConstants();
                for (int k = 0; k < slots.length; k++) {
                    Mod.call(Mod.cfg("gui.MenuConfig"), "setCustomColour", slots[k], customSet[k]);
                }
                showProfiles(s[0]);
                return null;
            });
            shots.add(MenuACases.shot(c, s[0], "profiles-custom", null));
            c.note("shots: " + shots);
        } finally {
            boolean wasLoaded = loaded;
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                if (wasLoaded) {
                    // alpha was a snapshot of the live settings; pre is the same snapshot - put it back from disk
                    Mod.staticCall(PM, "applyProfile", pre);
                }
                for (String p : made) {
                    Mod.staticCall(PM, "deleteProfile", p);
                }
                Mod.staticCall(PM, "deleteProfile", blank);
                try {
                    if (activeBefore == null) {
                        Files.deleteIfExists(markerPath);
                    } else {
                        Files.writeString(markerPath, activeBefore);
                    }
                } catch (Exception ignored) {
                    // nothing later reads it
                }
                Object cfg = Mod.cfg("gui.MenuConfig");
                Mod.call(cfg, "resetCustom");
                Mod.call(cfg, "setTheme", Mod.enumValue("gui.MenuTheme", oldTheme));
                Mod.call(cfg, "save");
                Mod.call(Mod.cfg("hud.HudConfig"), "setAutoScale", oldAuto);
                mc.options.guiScale().set(oldGui);
                // A profile load re-reads every config from disk: the suite's quiet settings and Skyblock Only off.
                if (Quiet.enabled()) {
                    Quiet.apply();
                }
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return null;
            });
            c.ctx().getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            c.ticks(3);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    /**
     * 1553: Rename in place, no swap message, and the removed lines (mod names-profiles-1015; killer560, 2026-10-15). A real
     * click on a card's Rename turns its name into a box, typing and Save moves the folder (the marker follows an active
     * profile), a taken or empty name is refused; a real click on Load leaves the on-screen message empty; and
     * ProfilesTab no longer holds the "Setting changes save into it", "Save copies..." or "N files" texts.
     */
    static void renameAndQuiet(UiCase c) throws Exception {
        String a = "tk-1553-a";
        String b = "tk-1553-b";
        String other = "tk-1553-other";
        Path markerPath = (Path) R.getStatic(R.cls(PM), "ACTIVE_MARKER");
        String activeBefore = marker();
        List<String> made = new ArrayList<>();
        Screen[] s = new Screen[1];
        try {
            // The removed lines: read the compiled class's own text (a control string proves the right bytes were read).
            Class<?> tab = Mod.cls("gui.tab.ProfilesTab");
            byte[] bytes;
            try (java.io.InputStream in = tab.getResourceAsStream(tab.getSimpleName() + ".class")) {
                bytes = in.readAllBytes();
            }
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            c.check(text.contains("ACTIVE PROFILE"), "control: ProfilesTab.class was not read (no 'ACTIVE PROFILE')");
            for (String gone : new String[]{"Setting changes save into it", "Save copies your current settings", " files",
                    "last saved", "Never saved"}) {
                c.check(!text.contains(gone), "ProfilesTab still holds the text '" + gone + "'");
            }
            c.note("ProfilesTab.class has none of: Setting changes save into it / Save copies your current settings / files / Never saved");

            c.onClient(mc -> {
                Mod.staticCall(PM, "saveCurrentAsProfile", a);
                Mod.staticCall(PM, "saveCurrentAsProfile", other);
                made.add(a);
                made.add(other);
                try {
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                showProfiles(s[0]);
                return null;
            });
            c.ticks(3);
            int filesBefore = files(dir(a));
            c.check(filesBefore > 0, "the saved profile has no files");

            // Rename by a real click, the new name typed, Enter.
            String why = c.onClient(mc -> rename(s[0], a, b));
            c.check(why == null, why);
            waitPage(c);
            made.remove(a);
            made.add(b);
            c.check(Files.isDirectory(dir(b)) && !Files.exists(dir(a)), "the folder did not move from " + a + " to " + b);
            c.check(files(dir(b)) == filesBefore, "the renamed folder holds " + files(dir(b)) + " files, not " + filesBefore);
            c.ticks(2);
            boolean cards = c.onClient(mc -> panel(s[0], b) != null && panel(s[0], a) == null);
            c.check(cards, "the page does not show a card for " + b + " and none for " + a);
            c.note("Rename: a real click, typing and Enter moved " + a + " to " + b + " with all " + filesBefore + " files");

            // Refusals and the active marker.
            Object taken = Mod.staticCall(PM, "renameProfile", b, other);
            c.check(!(Boolean) Mod.call(taken, "success"), "renaming onto an existing profile was allowed");
            Object empty = Mod.staticCall(PM, "renameProfile", b, "   ");
            c.check(!(Boolean) Mod.call(empty, "success"), "renaming to a blank name was allowed");
            c.check(Files.isDirectory(dir(b)), "a refused rename lost the folder");
            c.onClient(mc -> Mod.staticCall(PM, "applyProfile", b));
            c.check(b.equals(marker()), "control: loading " + b + " did not make it active (marker '" + marker() + "')");
            Object moved = Mod.staticCall(PM, "renameProfile", b, "tk-1553-c");
            made.remove(b);
            made.add("tk-1553-c");
            c.check((Boolean) Mod.call(moved, "success"), "renaming the active profile failed: " + Mod.call(moved, "message"));
            c.check("tk-1553-c".equals(marker()), "the active marker reads '" + marker() + "' after renaming the active profile");
            c.check("tk-1553-c".equals(Mod.staticCall(PM, "getActiveProfile")), "getActiveProfile did not follow the rename");
            c.note("a taken and a blank name are refused; renaming the active profile moved the marker");

            // No swap text on screen: a real click on Load.
            why = c.onClient(mc -> {
                Mod.staticCall("notify.ModOverlayMessage", "show", "", 0L);
                showProfiles(s[0]);
                Mod.call(s[0], "refresh");
                return clickLoad(s[0], other);
            });
            c.check(why == null, why);
            waitLoaded(c, s[0], other);
            c.check(other.equals(marker()), "Load did not make " + other + " active (marker '" + marker() + "')");
            Object shown = Mod.staticCall("notify.ModOverlayMessage", "current");
            c.check(shown == null, "Load put '" + shown + "' on screen");
            c.note("Load made " + other + " active and left the on-screen message empty");
            c.ticks(2);
            MenuACases.shot(c, s[0], "profiles-renamed", null);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                for (String p : made) {
                    Mod.staticCall(PM, "deleteProfile", p);
                }
                try {
                    if (activeBefore == null) {
                        Files.deleteIfExists(markerPath);
                    } else {
                        Files.writeString(markerPath, activeBefore);
                    }
                } catch (Exception ignored) {
                    // nothing later reads it
                }
                if (Quiet.enabled()) {
                    Quiet.apply();
                }
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                return null;
            });
        }
    }

    /**
     * 1223: Load leaves the game running while a profile's files are read and written (killer560's logs: 1 to 2.2 s for every
     * switch, four of them in an F7 boss). First the mod's profile code is kept busy from another thread, so a Load that does its
     * work inside the click keeps the game standing exactly that long; the profile's folder goes meanwhile, and the switch must then
     * say so and leave Load usable. Then a switch with 200 more setting files. The game is not ticked between the last file and the
     * reload, and two features save themselves there with the old profile's values, as a running one does: the new profile's values
     * must win in memory, on disk and in its own folder.
     */
    static void loadNoStall(UiCase c) throws Exception {
        String a = "tk-1223-a";
        String b = "tk-1223-b";
        String gone = "tk-1223-gone";
        String moved = "tk-1223-moved";
        String health = "bosshealth.BossHealthConfig";
        String blessings = "blessings.BlessingsConfig";
        Class<?> pm = R.cls(PM);
        Path markerPath = (Path) R.getStatic(pm, "ACTIVE_MARKER");
        String activeBefore = marker();
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Path healthFile = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-bosshealth.json");
        Path blessingsFile = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-blessings.json");
        Map<Path, byte[]> before = MasterSweepCases.snapshotTree(root);
        CountDownLatch release = new CountDownLatch(1);
        Screen[] s = new Screen[1];
        try {
            c.onClient(mc -> {
                try {
                    // B: Boss Health on, no Blessings file, 200 more files. A (active) and the one that goes: Boss Health off, Blessings on.
                    Mod.call(Mod.cfg(health), "setEnabled", true);
                    Mod.call(Mod.cfg(health), "save");
                    Files.deleteIfExists(blessingsFile);
                    Mod.staticCall(PM, "saveCurrentAsProfile", b);
                    for (int i = 0; i < 200; i++) {
                        Files.writeString(dir(b).resolve("killer560smod-zz1223-" + i + ".json"), "{\"pad\":\"" + "x".repeat(900) + "\"}");
                    }
                    Mod.call(Mod.cfg(health), "setEnabled", false);
                    Mod.call(Mod.cfg(health), "save");
                    Mod.call(Mod.cfg(blessings), "setHud", true);
                    Mod.call(Mod.cfg(blessings), "save");
                    Mod.staticCall(PM, "saveCurrentAsProfile", a);
                    Mod.staticCall(PM, "saveCurrentAsProfile", gone);
                    Mod.staticCall(PM, "applyProfile", a);
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                showProfiles(s[0]);
                return null;
            });
            c.ticks(3);
            c.check(a.equals(marker()), "control: " + a + " is not active (marker '" + marker() + "')");

            Thread busy = keepBusy(c, release, 8);
            long start = System.nanoTime();
            String why = c.onClient(mc -> clickLoad(s[0], gone));
            long ms = (System.nanoTime() - start) / 1_000_000L;
            c.check(why == null, why);
            c.note("the click on Load returned after " + ms + " ms with the profile code busy");
            c.check(ms < 4000, "the click on Load kept the game standing for " + ms + " ms, until the profile's files were done");
            c.ticks(2);
            String label = c.onClient(mc -> {
                AbstractWidget card = panel(s[0], gone);
                return card == null ? "(no card)" : buttonIn(s[0], card, "Loading...") != null ? "Loading..." : "Load";
            });
            c.check(busy.isAlive(), "control: the profile code was free again before the page was read");
            c.check("Loading...".equals(label), "the card's button reads '" + label + "' during the switch");
            Files.move(dir(gone), dir(moved));
            release.countDown();
            waitPage(c);
            Object shown = Mod.staticCall("notify.ModOverlayMessage", "current");
            c.check(String.valueOf(shown).contains("No profile named"), "a Load that failed shows '" + shown + "'");
            c.check(a.equals(marker()), "a Load that failed changed the active profile to '" + marker() + "'");

            start = System.nanoTime();
            why = c.onClient(mc -> clickLoad(s[0], b));
            ms = (System.nanoTime() - start) / 1_000_000L;
            c.check(why == null, why);
            while (!b.equals(marker()) && System.nanoTime() - start < 60_000_000_000L) {
                Thread.sleep(5);   // not a tick: the reload has to wait
            }
            long files = (System.nanoTime() - start) / 1_000_000L;
            c.check(b.equals(marker()), "Load did not make " + b + " active on disk (marker '" + marker() + "')");
            c.check(Files.readString(healthFile).contains("\"enabled\": true") && !Files.exists(blessingsFile)
                    && !(Boolean) Mod.get(health, "isEnabledRaw"), "control: the files should be " + b + "'s and the values in memory still " + a + "'s");
            c.onClient(mc -> {
                Mod.call(Mod.cfg(health), "save");
                Mod.call(Mod.cfg(blessings), "save");
                return null;
            });
            c.check(Files.readString(healthFile).contains("\"enabled\": false") && Files.exists(blessingsFile),
                    "control: the two late saves did not reach the disk");
            start = System.nanoTime();
            waitPage(c);
            c.note("the click took " + ms + " ms, the files were in place after " + files + " ms, the reload was done "
                    + (System.nanoTime() - start) / 1_000_000L + " ms after the late saves");
            waitLoaded(c, s[0], b);
            for (String when : new String[]{"after the reload", "after an auto-save"}) {
                if (when.equals("after an auto-save")) {
                    Thread.sleep(2600);
                }
                c.check((Boolean) Mod.get(health, "isEnabledRaw") && !(Boolean) Mod.get(blessings, "getHudRaw"),
                        when + " the values in memory are not " + b + "'s");
                c.check(Files.readString(healthFile).contains("\"enabled\": true") && !Files.exists(blessingsFile),
                        when + " the live files hold " + a + "'s values");
                c.check(Files.readString(dir(b).resolve(healthFile.getFileName())).contains("\"enabled\": true")
                        && !Files.exists(dir(b).resolve(blessingsFile.getFileName())), when + " " + a + "'s values are in " + b + "'s folder");
            }
            c.check(Files.exists((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-zz1223-199.json")),
                    "a file only " + b + " has did not become a live one");
            MenuACases.shot(c, s[0], "profile-loaded", null);
        } finally {
            release.countDown();
            putBack(c, root, before, activeBefore, a, b, gone, moved);
        }
    }

    /** Ends a case that changed live settings: its profiles go, every file and what is in memory is as before. */
    private static void putBack(UiCase c, Path root, Map<Path, byte[]> before, String activeBefore, String... profiles) throws Exception {
        waitPage(c);
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            for (String p : profiles) {
                Mod.staticCall(PM, "deleteProfile", p);
            }
            return null;
        });
        if (activeBefore == null) {
            Files.deleteIfExists((Path) R.getStatic(R.cls(PM), "ACTIVE_MARKER"));
        }
        Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
        MasterSweepCases.restoreTree(root, before);
        c.onClient(mc -> {
            Mod.staticCall(PM, "reloadAllConfigs");
            if (Quiet.enabled()) {
                Quiet.apply();
            }
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            return null;
        });
    }

    /**
     * 1223: no button of the page keeps the game standing while files are written (killer560's log: 2.7 s for New Blank Profile). The
     * mod's profile code is kept busy from another thread, so a button that does its work inside the click keeps the game standing
     * exactly that long. Once it is free, everything the buttons were asked for is there, in the order clicked: the zip of a profile
     * deleted right after. None of that work's file calls is the game's thread's, and closing the game right after a click waits for it.
     */
    static void pageNoStall(UiCase c) throws Exception {
        String used = "tk-1223-used";
        String old = "tk-1223-old";
        String renamed = "tk-1223-renamed";
        String made = "tk-1223-made";
        String blank = "tk-1223-blank";
        String last = "tk-1223-last";
        String activeBefore = marker();
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Path zip = ((Path) Mod.staticCall(PM, "shareFolder")).resolve(used + ".zip");
        Files.deleteIfExists(zip);
        Map<Path, byte[]> before = MasterSweepCases.snapshotTree(root);
        CountDownLatch release = new CountDownLatch(1);
        Screen[] s = new Screen[1];
        FileCalls files = null;
        try {
            c.onClient(mc -> {
                Mod.staticCall(PM, "saveCurrentAsProfile", used);
                Mod.staticCall(PM, "saveCurrentAsProfile", old);
                try {
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                showProfiles(s[0]);
                return null;
            });
            c.ticks(3);
            int oldFiles = files(dir(old));
            Map<String, Supplier<String>> clicks = new LinkedHashMap<>();
            clicks.put("Save Current As New", () -> makeAs(s[0], made, "Save Current As New"));
            clicks.put("New Blank Profile", () -> makeAs(s[0], blank, "New Blank Profile"));
            clicks.put("Export", () -> clickOn(s[0], used, "Export"));
            clicks.put("Rename", () -> rename(s[0], old, renamed));
            clicks.put("Delete", () -> clickOn(s[0], used, "Delete"));
            clicks.put("Confirm", () -> clickOn(s[0], used, "Confirm"));

            files = FileCalls.start();
            Thread busy = keepBusy(c, release, 20);
            StringBuilder took = new StringBuilder();
            for (Map.Entry<String, Supplier<String>> e : clicks.entrySet()) {
                long start = System.nanoTime();
                String why = c.onClient(mc -> e.getValue().get());
                long ms = (System.nanoTime() - start) / 1_000_000L;
                c.check(why == null, why);
                c.check(ms < 4000, "the click on " + e.getKey() + " kept the game standing for " + ms + " ms, until the files were done");
                took.append(took.isEmpty() ? "" : ", ").append(e.getKey()).append(' ').append(ms).append(" ms");
                c.ticks(1);
            }
            c.note("clicks with the profile code busy: " + took);
            List<String> labels = c.onClient(mc -> rows(s[0]).stream().map(ModScreenDriver::label).toList());
            for (String label : new String[]{"Saving...", "Creating...", "Exporting...", "Deleting..."}) {
                c.check(labels.contains(label), "no button reads " + label + " while it works: " + labels);
            }
            c.check(busy.isAlive() && !Files.exists(dir(made)) && !Files.exists(dir(blank)) && !Files.exists(dir(renamed))
                    && !Files.exists(zip) && Files.exists(dir(used)), "control: the profile code was free before every button was clicked");
            release.countDown();
            waitPage(c);
            List<FileCalls.Call> calls = files.stop();
            files = null;

            c.check(files(dir(made)) >= 5, "Save Current As New wrote " + files(dir(made)) + " files");
            c.check(files(dir(blank)) >= 100, "New Blank Profile wrote " + files(dir(blank)) + " files");
            c.check(Files.isRegularFile(zip), "no zip of the profile that was exported, then deleted");
            c.check(!Files.exists(dir(used)), "the deleted profile is still there");
            c.check(!Files.exists(dir(old)) && files(dir(renamed)) == oldFiles,
                    "the renamed profile holds " + files(dir(renamed)) + " files, not " + oldFiles);
            String page = c.onClient(mc -> {
                List<String> now = rows(s[0]).stream().map(ModScreenDriver::label).toList();
                for (String p : new String[]{made, blank, renamed}) {
                    if (panel(s[0], p) == null) {
                        return "no card for " + p;
                    }
                }
                return panel(s[0], used) != null || panel(s[0], old) != null ? "a card for a profile that is gone"
                        : now.stream().anyMatch(l -> l.endsWith("ing...")) ? "a button still says it works: " + now : null;
            });
            c.check(page == null, page);

            String[] work = {"ProfileManager.saveCurrentAsProfile", "ProfileManager.writeBlankProfile", "ProfileManager.shareProfile",
                    "ProfileManager.renameProfile", "ProfileManager.deleteProfile", "ProfileData.", "BlankProfile."};
            // a class loaded for the first time looks at its jar
            List<FileCalls.Call> all = calls.stream().filter(f -> !f.in(".loadClass") && Stream.of(work).anyMatch(f::in)).toList();
            List<FileCalls.Call> game = all.stream().filter(FileCalls.Call::onRenderThread).toList();
            c.note(all.size() + " file calls of the page's buttons, " + game.size() + " of them on the game's thread");
            c.check(all.size() > 300, "control: only " + all.size() + " file calls of the page's buttons were seen");
            c.check(game.isEmpty(), game.size() + " file calls of the page's buttons on the game's thread: "
                    + String.join(" | ", FileCalls.byPlace(game).stream().limit(8).toList()));

            String closed = c.onClient(mc -> {
                try {
                    String why = makeAs(s[0], last, "Save Current As New");
                    Mod.staticCall(PM, "finishPageWork", mc);   // the first thing the game's stop does
                    return why != null ? why : working() ? "the click's work was still under way"
                            : files(dir(last)) != files(dir(made)) ? "the profile holds " + files(dir(last)) + " files, not " + files(dir(made)) : null;
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            c.check(closed == null, "the game closed right after a click on Save Current As New: " + closed);
        } finally {
            release.countDown();
            if (files != null) {
                files.stop();
            }
            putBack(c, root, before, activeBefore, used, old, renamed, made, blank, last);
            Files.deleteIfExists(zip);
        }
    }

    /**
     * 1223: New Blank Profile changes nothing that is in use. It emptied the live files, switched every config off and put the files back,
     * and the switches of the files it left out (Map Cycler, Leap Menu, Name Changer...) stayed off for good.
     */
    static void blankKeepsLive(UiCase c) throws Exception {
        String blank = "tk-1223-blank";
        // the Leap Menu's file is one every profile shares: a blank profile has no copy of it
        String[][] on = {{"mapcycler.MapCyclerConfig", "Enabled", "killer560smod-mapcycler.json", "enabled"},
                {"leapmenu.LeapMenuConfig", "ShowResetNotice", "killer560smod-leapmenu.json", "showResetNotice"}};
        String activeBefore = marker();
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        Map<Path, byte[]> before = MasterSweepCases.snapshotTree(root);
        Screen[] s = new Screen[1];
        try {
            c.onClient(mc -> {
                for (String[] o : on) {
                    Mod.call(Mod.cfg(o[0]), "set" + o[1], true);
                    Mod.call(Mod.cfg(o[0]), "save");
                }
                try {
                    s[0] = MenuACases.open(mc);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                showProfiles(s[0]);
                return null;
            });
            c.ticks(3);
            Map<String, String> live = settings();
            String why = c.onClient(mc -> makeAs(s[0], blank, "New Blank Profile"));
            c.check(why == null, why);
            waitPage(c);
            Map<String, String> now = settings();
            List<String> changed = new ArrayList<>();
            for (String file : live.keySet()) {
                if (!live.get(file).equals(now.get(file))) {
                    changed.add(file);
                }
            }
            c.note(live.size() + " live setting files compared, changed: " + changed);
            c.check(live.size() >= 5 && live.containsKey(on[0][2]) && live.containsKey(on[1][2]), "control: live files " + live.keySet());
            c.check(changed.isEmpty(), "making a blank profile changed the live files " + changed);
            for (String[] o : on) {
                boolean is = c.onClient(mc -> (Boolean) Mod.field(Mod.cfg(o[0]), o[3]));
                c.check(is, "making a blank profile switched " + o[0] + " " + o[1] + " off");
            }
            c.check(!Files.exists(dir(blank).resolve(on[1][2])), "the blank profile has its own copy of the shared " + on[1][2]);
            for (String file : new String[]{on[0][2], "killer560smod-termism.json", "killer560smod-autotrap.json"}) {
                c.check(!com.google.gson.JsonParser.parseString(Files.readString(dir(blank).resolve(file))).getAsJsonObject()
                        .get("enabled").getAsBoolean(), "the blank profile's " + file + " is switched on");
            }
            String hud = "killer560smod-hud.json";
            c.check(!live.containsKey(hud) || live.get(hud).equals(Files.readString(dir(blank).resolve(hud))),
                    "the blank profile's HUD layout is not the live one");
        } finally {
            putBack(c, root, before, activeBefore, blank);
        }
    }

    /** Every live setting file's text, by name. */
    @SuppressWarnings("unchecked")
    private static Map<String, String> settings() throws Exception {
        Mod.staticCall("shared.SharedWriter", "drain", 20_000L);
        Map<String, String> out = new TreeMap<>();
        for (Path p : (Iterable<Path>) Mod.staticCall("util.ModPaths", "settingFiles")) {
            out.put(p.getFileName().toString(), Files.readString(p));
        }
        return out;
    }
}
