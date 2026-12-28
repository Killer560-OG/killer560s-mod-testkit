package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.chat.Component;

/**
 * 1227-logic-quizlast (mod quiz-lastquestion-1225): after the last answer Autopilot picked the Quiz a second time and stood
 * until the map checked it (his 12-25/12-26 runs, 4 to 9 ticks a run). Oruo's last line is the finish; a wrong answer is not.
 */
public final class QuizLast1227Cases {

    private static final String QUIZ = "puzzlesolvers.QuizState";
    private static final String ORUO = "[STATUE] Oruo the Omniscient: ";

    private QuizLast1227Cases() {
    }

    private static void say(String line) {
        Mod.staticCall(QUIZ, "onMessage", Component.literal(ORUO + line));
    }

    /** Whether Autopilot counts an unchecked Quiz room as finished. */
    private static boolean finished() {
        try {
            var room = Class.forName(Mod.ROOT + "livemap.RoomStatus$Room").getDeclaredConstructors()[0];
            room.setAccessible(true);
            return (Boolean) Mod.staticCall("autosecret.Autopilot", "puzzleFinished",
                    room.newInstance(0, "Quiz", "PUZZLE", 0, 0, false, false, 0, new int[]{0}, new int[]{0}));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void lastQuestion(LogicCase c) {
        String intro = "I am Oruo the Omniscient. I have lived many lives. I have learned all there is to know.";
        say(intro);
        say("Steve answered Question #1 correctly!");
        c.eq("one answer in: not finished", false, finished());
        say("Steve answered the final question correctly!");
        c.eq("the last line in, the map not checked: finished", true, finished());
        say(intro);
        say("Yikes");
        Mod.staticCall(QUIZ, "reset", "testkit");
        c.eq("a Quiz that failed or started over: not finished", false, finished());
    }
}
