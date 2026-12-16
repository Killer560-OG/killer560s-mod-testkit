package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.components.AbstractWidget;

/**
 * slothl-1215 (killer560 12-15: menu slot highlights get the same Outline / Fill choice as the world boxes):
 * 1215-menu-slotstyle-rows - every slot highlight layer with a card has one "Highlight Style" row there (search scan, switch
 * off) that steps only its own layer, the choice survives save + load, and every layer is either listed here or on the
 * reasoned no-row list (a new layer fails until it is).
 */
final class SlotStyle1215Cases {

    private static final String STYLES = "util.SlotStyles";
    private static final String LAYER = "util.SlotHighlights$Layer";
    // card, layer
    private static final String[][] CARDS = {
            {"AutoReclaimTab", "AUTO_RECLAIM"}, {"BazaarOrderHelperTab", "BAZAAR_ORDER"}, {"ChocolateFactoryTab", "CHOCOLATE_BEST"},
            {"CroesusTab", "CROESUS_CHEST"}, {"ExperimentsTab", "EXPERIMENT"}, {"ChestValueTab", "ROW_HOVER"},
            {"InventorySearchTab", "INVENTORY_SEARCH"}, {"DungeonItemHighlighterTab", "SALVAGE"}, {"LoadoutKeybindsTab", "LOADOUT"},
            {"RngMeterTab", "RNG_BEST"}, {"DungeonQueueTab", "PARTY_FINDER"}, {"ReforgeHelperTab", "REFORGE"},
            {"SlotBindsTab", "SLOT_BINDS"}, {"StorageSearchTab", "STORAGE_SEARCH"}, {"TerminalSolverTab", "TERMINAL"},
            {"CompactorPreviewTab", "COMPACTOR"}};
    // Item Rarity has its own style list; Fossil and Commission are Mining (Remove for 2.0); the others follow the layer above them.
    private static final String[] NO_ROW = {"RARITY", "FOSSIL", "COMMISSION", "CHOCOLATE_STRAY", "CHOCOLATE_TIME_TOWER", "CROESUS_RUN"};

    private SlotStyle1215Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-slotstyle-rows", SlotStyle1215Cases::rows);
    }

    private static String text(AbstractWidget w) {
        return w.getMessage().getString().replaceAll("§.", "").trim();
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> scan(String tab) throws ReflectiveOperationException {
        Object t = Mod.cls("gui.tab." + tab).getDeclaredConstructor().newInstance();
        return (List<AbstractWidget>) Mod.call(t, "searchScanWidgets");
    }

    /** A layer that follows another's setting (SlotStyles.root). */
    private static boolean alias(Object layer) {
        return Mod.staticCall(STYLES, "root", layer) != layer;
    }

    private static String styleOf(Object layer) {
        return ((Enum<?>) Mod.staticCall(STYLES, "of", layer)).name();
    }

    static void rows(Session c) throws Exception {
        List<String> saved = new ArrayList<>();
        Object[] layers = Mod.cls(LAYER).getEnumConstants();
        c.onClient(mc -> {
            for (Object l : layers) {
                saved.add(styleOf(l));
            }
            return null;
        });
        try {
            String bad = c.onClient(mc -> {
                StringBuilder b = new StringBuilder();
                Set<String> known = new HashSet<>(List.of(NO_ROW));
                for (String[] cl : CARDS) {
                    known.add(cl[1]);
                }
                for (Object l : layers) {
                    if (!known.contains(((Enum<?>) l).name())) {
                        b.append("layer ").append(l).append(" has no Highlight Style row or reason; ");
                    }
                }
                for (String[] cl : CARDS) {
                    try {
                        Object layer = Mod.enumValue(LAYER, cl[1]);
                        List<AbstractWidget> ws = scan(cl[0]);
                        List<AbstractWidget> rows = new ArrayList<>();
                        for (AbstractWidget w : ws) {
                            if (text(w).startsWith("Slot Highlight Style:")) {
                                rows.add(w);
                            }
                        }
                        if (rows.size() != 1) {
                            b.append(cl[0]).append(": ").append(rows.size()).append(" Highlight Style rows; ");
                            continue;
                        }
                        String before = styleOf(layer);
                        List<String> others = new ArrayList<>();
                        for (Object l : layers) {
                            others.add(styleOf(l));
                        }
                        Mod.call(rows.get(0), "press");
                        String after = styleOf(layer);
                        if (after.equals(before)) {
                            b.append(cl[0]).append(": a press did not step ").append(cl[1]).append("; ");
                        }
                        for (int i = 0; i < layers.length; i++) {
                            if (layers[i] != layer && !alias(layers[i]) && !styleOf(layers[i]).equals(others.get(i))) {
                                b.append(cl[0]).append(": a press also moved ").append(layers[i]).append("; ");
                            }
                        }
                        Mod.staticCall(STYLES, "load");
                        if (!styleOf(layer).equals(after)) {
                            b.append(cl[1]).append(" lost its choice over save + load; ");
                        }
                        if (scan(cl[0]).stream().noneMatch(w -> text(w).startsWith("Slot Highlight Style: "
                                + ((String) Mod.field(Mod.staticCall(STYLES, "of", layer), "label"))))) {
                            b.append(cl[0]).append(": row text does not show ").append(after).append("; ");
                        }
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        b.append(cl[0]).append(": ").append(e).append("; ");
                    }
                }
                return b.toString();
            });
            c.check(bad.isEmpty(), "Highlight Style rows: " + bad);
            c.note("checked " + CARDS.length + " cards, " + layers.length + " layers");
        } finally {
            c.onClient(mc -> {
                Object[] ls = Mod.cls(LAYER).getEnumConstants();
                for (int i = 0; i < ls.length; i++) {
                    Mod.staticCall(STYLES, "set", ls[i], Mod.enumValue("util.BoxStyle", saved.get(i)));
                }
                Mod.staticCall(STYLES, "save");
                return null;
            });
        }
    }
}
