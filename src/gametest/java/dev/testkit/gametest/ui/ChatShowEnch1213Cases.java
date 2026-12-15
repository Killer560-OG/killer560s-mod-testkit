package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.joml.Vector2f;

import java.awt.image.BufferedImage;

/**
 * chat-show-enchants (killer560 12-13: "enchants still are not working if i hover a /show item from chat"). Hypixel's /show
 * puts the item in a show_text hover (name and lore as text joined by newlines, no item data), so the item tooltip funnel
 * never sees it. A chat line with that hover is hovered with the real cursor in the open chat: with Enchant Colors on the
 * drawn tooltip must differ from Enchant Colors off, and with Missing Enchants on, Shift held must add to it.
 */
final class ChatShowEnch1213Cases {

    private static final String ENCHANT_CFG = "enchantcolors.EnchantColorsConfig";
    private static final String MISSING_CFG = "missingenchants.MissingEnchantsConfig";
    private static final String MISSING = "missingenchants.MissingEnchantsFeature";
    private static final String WAVE = "util.ChromaWave";
    private static final String LINK = "[Heroic Hyperion]";

    private ChatShowEnch1213Cases() {
    }

    /** The /show hover text: his Hyperion's lore, one enchant line in "§" codes and one in styled runs. */
    static Component hover() {
        Style blue = Style.EMPTY.withColor(TextColor.fromRgb(0x5555FF)).withItalic(false);
        MutableComponent runs = Component.empty();
        String[] e = {"Critical VI", "Ender Slayer VI", "Execute VI", "Experience IV", "Smite VII", "Thunderlord VII",
                "Venomous VII"};
        for (int i = 0; i < e.length; i++) {
            runs.append(Component.literal((i == 0 ? "" : ", ")).withStyle(blue));
            runs.append(Component.literal(e[i]).withStyle(blue));
        }
        return Component.empty()
                .append(Component.literal("§6Heroic Hyperion\n"))
                .append(Component.literal("§7Gear Score: §d1030\n"))
                .append(Component.literal("§7Damage: §c+360\n"))
                .append(Component.literal("\n"))
                .append(Component.literal("§d§lUltimate Wise V§9, Bane of Arthropods VII, Cleave VI, Cubism V\n"))
                .append(runs).append(Component.literal("\n"))
                .append(Component.literal("§9Fire Aspect III, Giant Killer VI, Impaling III, Lethality VI\n"))
                .append(Component.literal("\n"))
                .append(Component.literal("§6§lLEGENDARY DUNGEON SWORD"));
    }

    static void chatShow(UiCase c) throws Exception {
        Object ec = Mod.cfg(ENCHANT_CFG);
        Object mc0 = Mod.cfg(MISSING_CFG);
        boolean wasOn = (Boolean) Mod.call(ec, "isEnabledRaw");
        boolean wasChroma = (Boolean) Mod.call(ec, "isPerfectChroma");
        boolean wasHide = (Boolean) Mod.call(ec, "isHideDescriptionsRaw");
        boolean wasMissing = (Boolean) Mod.call(mc0, "getEnabledRaw");
        try {
            c.onClient(mc -> {
                Mod.call(ec, "setEnabled", true);
                Mod.call(ec, "setPerfectChroma", true);
                Mod.call(ec, "setHideDescriptions", false);
                Mod.call(mc0, "setEnabled", false);
                Mod.staticCall(WAVE, "setClockOverride", 1_000_000_000_000L);
                Mod.staticCall("enchantcolors.EnchantColorsFeature", "clearCache");
                ChatComponent chat = (ChatComponent) Mod.staticCall("compat.McCompat", "chat", mc);
                chat.addClientSystemMessage(Component.literal("killer560 is holding ")
                        .append(Component.literal(LINK).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFFAA00))
                                .withHoverEvent(new HoverEvent.ShowText(hover())))));
                chat.resetChatScroll();
                McCompat.setScreen(mc, new ChatScreen("", false));
                return null;
            });
            c.ticks(3);
            double[] at = pointOf(c);
            c.check(at != null, "premise: " + LINK + " is on screen in the chat");
            if (at == null) {
                return;
            }
            double[] w = c.onClient(mc -> new double[]{
                    at[0] * mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
                    at[1] * mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()});
            c.ctx().getInput().setCursorPos(w[0], w[1]);
            c.ticks(3);
            int cutY = c.onClient(mc -> mc.getWindow().getScreenHeight() - 16 * mc.getWindow().getScreenHeight()
                    / mc.getWindow().getGuiScaledHeight());

            BufferedImage on = shot(c, "colors-on");
            set(c, ec, "setEnabled", false);
            BufferedImage off = shot(c, "colors-off");
            int colorDiff = diff(on, off, cutY);
            c.note("pixels that differ, Enchant Colors on vs off: " + colorDiff);
            c.check(colorDiff > 300, "the /show hover tooltip looks the same with Enchant Colors on and off (" + colorDiff
                    + " px differ): its enchants are not colored");

            set(c, ec, "setEnabled", true);
            set(c, mc0, "setEnabled", true);
            c.onClient(mc -> {
                Mod.setField(MISSING, "shiftForTest", false);
                return null;
            });
            BufferedImage noShift = shot(c, "missing-noshift");
            c.onClient(mc -> {
                Mod.setField(MISSING, "shiftForTest", true);
                return null;
            });
            c.ticks(5);
            BufferedImage shift = shot(c, "missing-shift");
            int missingDiff = diff(shift, noShift, cutY);
            c.note("pixels that differ, Missing Enchants Shift held vs not: " + missingDiff);
            c.check(missingDiff > 300, "holding Shift adds nothing to the /show hover tooltip (" + missingDiff
                    + " px differ): Missing Enchants is not shown there");
            c.check(diff(noShift, on, cutY) < 50, "Missing Enchants without Shift changed the tooltip");
        } finally {
            c.onClient(mc -> {
                Mod.call(ec, "setEnabled", wasOn);
                Mod.call(ec, "setPerfectChroma", wasChroma);
                Mod.call(ec, "setHideDescriptions", wasHide);
                Mod.call(mc0, "setEnabled", wasMissing);
                Mod.setField(MISSING, "shiftForTest", null);
                Mod.staticCall(WAVE, "setClockOverride", -1L);
                Mod.staticCall("enchantcolors.EnchantColorsFeature", "clearCache");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    // ---- 1214: price lines on the /show hover, and the wheel moves it (his 12-14 requests) --------------------------

    static void chatPrice(UiCase c) throws Exception {
        hovered(c, (price, scroll) -> {
            BufferedImage on = shot(c, "price-on");
            set(c, price, "setEnabled", false);
            BufferedImage off = shot(c, "price-off");
            int d = diff(on, off, cut(c));
            c.note("pixels that differ, Price Tooltip on vs off: " + d);
            c.check(d > 300, "the /show hover tooltip has no price lines (" + d + " px differ)");
        });
    }

    static void chatScroll(UiCase c) throws Exception {
        hovered(c, (price, scroll) -> {
            set(c, price, "setEnabled", false);
            set(c, scroll, "setEnabled", true);
            BufferedImage before = shot(c, "scroll-before");
            wheel(c, 1);
            BufferedImage after = shot(c, "scroll-after");
            int moved = diff(before, after, cut(c));
            c.note("over the item, feature on: " + moved + " px changed, chat at " + chatPos(c));
            c.check(moved > 300 && chatPos(c) == 0, "the wheel did not move the hover tooltip alone (" + moved
                    + " px, chat scroll " + chatPos(c) + ")");

            set(c, scroll, "setEnabled", false);
            wheel(c, 1);
            c.check(chatPos(c) > 0, "Scrollable Tooltips off: the wheel over the item did not scroll chat");

            set(c, scroll, "setEnabled", true);
            c.onClient(mc -> {
                ((ChatComponent) Mod.staticCall("compat.McCompat", "chat", mc)).resetChatScroll();
                return null;
            });
            c.ctx().getInput().setCursorPos(2, 2);
            c.ticks(10);
            wheel(c, 1);
            c.check(chatPos(c) > 0, "Scrollable Tooltips on, mouse off the item: chat did not scroll");
        });
    }

    private interface Body {
        void run(Object price, Object scroll) throws Exception;
    }

    /** Chat with a page of lines and the /show line newest, open, the real cursor on the link; prices seeded. */
    private static void hovered(UiCase c, Body body) throws Exception {
        String data = "pricetooltip.PriceData";
        Object price = Mod.cfg("pricetooltip.PriceTooltipConfig");
        Object scroll = Mod.cfg("tooltipscroll.TooltipScrollConfig");
        boolean wasPrice = (Boolean) Mod.call(price, "isEnabled");
        boolean wasScroll = (Boolean) Mod.call(scroll, "isEnabled");
        String repo = "itembrowser.SkyblockItemRepository";
        Object[] was = c.onClient(mc -> {
            Object bins = Mod.field(data, "lowestBin");
            Object items = Mod.field(repo, "items");
            Mod.staticCall(data, "markStartedForTest");
            Mod.setField(data, "lowestBin", java.util.Map.of("HYPERION", 1.0E9));
            Mod.setField(repo, "triedCache", true);
            Mod.setField(repo, "lastFetchAtMs", System.currentTimeMillis());
            java.util.List<Object> list = new java.util.ArrayList<>((java.util.List<?>) items);
            list.add(0, entry("HYPERION", "Hyperion"));
            Mod.staticCall(repo, "setItems", list);
            Mod.call(price, "setEnabled", true);
            ChatComponent chat = (ChatComponent) Mod.staticCall("compat.McCompat", "chat", mc);
            for (int i = 0; i < 40; i++) {
                chat.addClientSystemMessage(Component.literal("filler " + i));
            }
            chat.addClientSystemMessage(Component.literal("killer560 is holding ")
                    .append(Component.literal(LINK).withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xFFAA00))
                            .withHoverEvent(new HoverEvent.ShowText(hover())))));
            chat.resetChatScroll();
            McCompat.setScreen(mc, new ChatScreen("", false));
            return new Object[]{bins, items};
        });
        try {
            c.ticks(3);
            double[] at = pointOf(c);
            c.check(at != null, "premise: " + LINK + " is on screen in the chat");
            if (at == null) {
                return;
            }
            double[] w = c.onClient(mc -> new double[]{
                    at[0] * mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
                    at[1] * mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()});
            c.ctx().getInput().setCursorPos(w[0], w[1]);
            c.ticks(5);
            body.run(price, scroll);
        } finally {
            c.onClient(mc -> {
                Mod.setField(data, "lowestBin", was[0]);
                Mod.staticCall(repo, "setItems", was[1]);
                Mod.call(price, "setEnabled", wasPrice);
                Mod.call(scroll, "setEnabled", wasScroll);
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    private static Object entry(String id, String name) {
        try {
            Class<?> k = Mod.cls("itembrowser.SkyblockItemEntry");
            var ctor = k.getDeclaredConstructors()[0];
            Object[] args = new Object[ctor.getParameterCount()];
            args[0] = id;
            args[1] = name;
            args[12] = 1;
            return ctor.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SkyblockItemEntry: " + e);
        }
    }

    private static int cut(UiCase c) {
        return c.onClient(mc -> mc.getWindow().getScreenHeight() - 16 * mc.getWindow().getScreenHeight()
                / mc.getWindow().getGuiScaledHeight());
    }

    private static int chatPos(UiCase c) {
        return c.onClient(mc -> (Integer) Mod.field(Mod.staticCall("compat.McCompat", "chat", mc), "chatScrollbarPos"));
    }

    /** One real wheel notch through MouseHandler.onScroll. */
    private static void wheel(UiCase c, double dy) {
        c.ctx().runOnClient(mc -> {
            try {
                var m = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
                m.setAccessible(true);
                m.invoke(mc.mouseHandler, mc.getWindow().handle(), 0.0, dy);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("onScroll: " + e);
            }
        });
        c.ticks(4);
    }

    private static void set(UiCase c, Object cfg, String setter, boolean v) {
        c.onClient(mc -> {
            Mod.call(cfg, setter, v);
            Mod.staticCall("enchantcolors.EnchantColorsFeature", "clearCache");
            return null;
        });
        c.ticks(3);
    }

    /** One chat row as vanilla lays it out: its plain text, its pose, its text origin. */
    private record Placed(String text, org.joml.Matrix3x2f pose, int x, int y) {
    }

    private static java.util.List<Placed> placed(net.minecraft.client.Minecraft mc) {
        var chat = (net.minecraft.client.gui.components.ChatComponent) Mod.staticCall("compat.McCompat", "chat", mc);
        java.util.List<Placed> out = new java.util.ArrayList<>();
        var rec = new net.minecraft.client.gui.ActiveTextCollector.ClickableStyleFinder(mc.font, 0, 0) {
            @Override
            public void accept(net.minecraft.client.gui.TextAlignment a, int x, int y,
                    net.minecraft.client.gui.ActiveTextCollector.Parameters p, net.minecraft.util.FormattedCharSequence t) {
                StringBuilder sb = new StringBuilder();
                t.accept((i, style, cp) -> {
                    sb.appendCodePoint(cp);
                    return true;
                });
                out.add(new Placed(sb.toString(), new org.joml.Matrix3x2f(p.pose()), x, y));
            }
        };
        chat.captureClickableText(rec, mc.getWindow().getGuiScaledHeight(), 0,
                net.minecraft.client.gui.components.ChatComponent.DisplayMode.FOREGROUND);
        return out;
    }

    /** GUI point over the middle of the newest chat row's link, or null. */
    private static double[] pointOf(UiCase c) {
        return c.onClient(mc -> {
            for (Placed p : placed(mc)) {
                int idx = p.text().indexOf(LINK);
                if (idx >= 0) {
                    float before = mc.font.width(p.text().substring(0, idx + LINK.length() / 2));
                    Vector2f v = p.pose().transformPosition(new Vector2f(p.x() + before, p.y() + 4f));
                    return new double[]{v.x, v.y};
                }
            }
            return null;
        });
    }

    private static BufferedImage shot(UiCase c, String label) throws Exception {
        c.ticks(3);
        String name = c.name() + "-" + label;
        java.nio.file.Path taken = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
        dev.testkit.harness.Report.screenshot(name, taken);
        return javax.imageio.ImageIO.read(taken.toFile());
    }

    /** Pixels that differ by more than a little, above the chat input row. */
    private static int diff(BufferedImage a, BufferedImage b, int cutY) {
        int n = 0;
        int w = Math.min(a.getWidth(), b.getWidth());
        int h = Math.min(Math.min(a.getHeight(), b.getHeight()), cutY);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = a.getRGB(x, y);
                int q = b.getRGB(x, y);
                int d = Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF)) + Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF))
                        + Math.abs((p & 0xFF) - (q & 0xFF));
                if (d > 40) {
                    n++;
                }
            }
        }
        return n;
    }
}
