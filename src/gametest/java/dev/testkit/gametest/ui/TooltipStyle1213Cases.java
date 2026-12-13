package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

/**
 * 1213-ui-tooltipstyle (tooltipstyle-1213): an item whose tooltip_style and item_model come from a pack that is not
 * loaded, hovered in Storage Search, draws no missing texture on its icon or its tooltip.
 */
final class TooltipStyle1213Cases {

    private static final String NAME = "Packless Chestplate";

    private TooltipStyle1213Cases() {
    }

    static void missing(UiCase c) throws Exception {
        Object cfg = Mod.cfg("storagesearch.StorageSearchConfig");
        boolean wasInv = (Boolean) Mod.call(cfg, "isIncludeInventory");
        ItemStack before = c.onClient(mc -> mc.player.getInventory().getItem(9).copy());
        try {
            Mod.set("storagesearch.StorageSearchConfig", "setIncludeInventory", true);
            var ctor = Mod.cls("storagesearch.StorageSearchScreen").getConstructor(Screen.class, String.class);
            c.onClient(mc -> {
                ItemStack s = new ItemStack(Items.DIAMOND_CHESTPLATE);
                CompoundTag tag = new CompoundTag();
                tag.putString("id", "PACKLESS_CHESTPLATE");
                s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                s.set(DataComponents.CUSTOM_NAME, Component.literal(NAME));
                s.set(DataComponents.TOOLTIP_STYLE, Identifier.fromNamespaceAndPath("km_nopack", "epic"));
                s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("km_nopack", "chestplate"));
                mc.player.getInventory().setItem(9, s);
                try {
                    McCompat.setScreen(mc, (Screen) ctor.newInstance(null, NAME));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            c.ticks(8);
            double[] at = c.onClient(mc -> {
                Object screen = McCompat.screen(mc);
                double x = (Integer) Mod.field(screen, "listX") + 60;
                double y = (Integer) Mod.field(screen, "listY") + 8;
                return new double[]{x * mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
                        y * mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()};
            });
            c.ctx().getInput().setCursorPos(at[0], at[1]);
            c.ticks(8);
            // The screenshot renders a frame, so the hover is read after it.
            Path shot = c.ctx().takeScreenshot("tooltipstyle-1213");
            c.note("screenshot " + shot.toAbsolutePath());
            String lines = c.onClient(mc -> String.valueOf(Mod.staticField("pricetooltip.PriceTooltipFeature",
                    "lastDrawnLines")));
            String state = c.onClient(mc -> {
                Object s = McCompat.screen(mc);
                return s == null ? "no screen" : s.getClass().getSimpleName() + " " + s.hashCode() + " results "
                        + ((java.util.List<?>) Mod.field(s, "results")).size() + " list " + Mod.field(s, "listX") + ","
                        + Mod.field(s, "listY") + " gui " + mc.getWindow().getGuiScaledWidth() + "x"
                        + mc.getWindow().getGuiScaledHeight() + " mouse " + mc.mouseHandler.xpos() + ","
                        + mc.mouseHandler.ypos();
            });
            c.note(state);
            c.check(lines.contains(NAME), "no tooltip was drawn for the hovered row: " + lines + " / " + state);
            BufferedImage img = ImageIO.read(shot.toFile());
            int magenta = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int p = img.getRGB(x, y);
                    if (((p >> 16) & 255) >= 240 && ((p >> 8) & 255) <= 8 && (p & 255) >= 240) {
                        magenta++;
                    }
                }
            }
            c.check(magenta == 0, "missing texture drawn: " + magenta + " magenta pixels");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                mc.player.getInventory().setItem(9, before);
                return null;
            });
            Mod.set("storagesearch.StorageSearchConfig", "setIncludeInventory", wasInv);
        }
    }
}
