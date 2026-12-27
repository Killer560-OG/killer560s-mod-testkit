package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.world.item.Items;

import java.util.List;

/** 1225-logic-golemforge (mod sweepbugs-golemforge-1225): Hypixel renamed the Gold Mine to Golemforge on 12-08. The Quiz has
 *  the Fairy Soul answer under both names, and the Online screen draws the same ore for both. */
final class Golemforge1225Cases {

    private static final String QUIZ = "puzzlesolvers.QuizSolverFeature";
    private static final String ICONS = "onlinecount.OnlineIcons";

    private Golemforge1225Cases() {
    }

    static void golemforge(LogicCase c) {
        for (String island : new String[]{"Golemforge", "Gold Mine"}) {
            c.eq(island + "'s Fairy Souls", List.of("15 Fairy Souls"),
                    Mod.staticCall(QUIZ, "answersFor", "How many Fairy Souls are there in " + island + "?", false));
            c.eq(island + "'s icon", Items.GOLD_ORE, Mod.staticCall(ICONS, "of", island));
        }
        c.eq("no answer for a place Oruo never asks about", null,
                Mod.staticCall(QUIZ, "answersFor", "How many Fairy Souls are there in Golem Forge Two?", false));
    }
}
