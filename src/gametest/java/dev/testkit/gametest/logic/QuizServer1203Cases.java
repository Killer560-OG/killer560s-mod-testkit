package dev.testkit.gametest.logic;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * quizserver-1203: Hypixel alpha and main answer some Quiz questions differently. 1203-logic-quizserver: the alpha table
 * answers only on alpha, main keeps the bundled answer, an answer learned on
 * one server never answers on the other, and an old unprefixed learned entry that equals the alpha answer moves to alpha.
 */
final class QuizServer1203Cases {
    private static final String Q = "puzzlesolvers.QuizSolverFeature";
    private static final String FAIRY = "How many total Fairy Souls are there?";

    private QuizServer1203Cases() {
    }

    @SuppressWarnings("unchecked")
    private static List<String> answers(String line, boolean alpha) {
        return (List<String>) Mod.staticCall(Q, "answersFor", line, alpha);
    }

    static void quizServer(LogicCase c) {
        c.check("main answers total Fairy Souls 295", List.of("295 Fairy Souls").equals(answers(FAIRY, false)), String.valueOf(answers(FAIRY, false)));
        c.check("alpha answers total Fairy Souls 295", List.of("295 Fairy Souls").equals(answers(FAIRY, true)), String.valueOf(answers(FAIRY, true)));
        String hub = "How many Fairy Souls are there in Hub?";
        c.check("alpha falls back to the main table for a question it does not override",
                List.of("81 Fairy Souls").equals(answers(hub, true)) && List.of("81 Fairy Souls").equals(answers(hub, false)), "");
        String own = "Zzz quizserver logic question?";
        c.check("an unknown question is unknown on both servers", answers(own, false) == null && answers(own, true) == null, "");
        Mod.staticCall(Q, "learn", true, own, "alpha-only");
        c.check("learned on alpha answers on alpha", List.of("alpha-only").equals(answers(own, true)), String.valueOf(answers(own, true)));
        c.check("learned on alpha never answers on main", answers(own, false) == null, String.valueOf(answers(own, false)));
        Mod.staticCall(Q, "learn", false, FAIRY, "300 Fairy Souls");
        c.check("learned on main wins on main", List.of("300 Fairy Souls").equals(answers(FAIRY, false)), "");
        c.check("learned on main does not touch alpha's answer", List.of("295 Fairy Souls").equals(answers(FAIRY, true)), "");

        Map<String, String> main = new LinkedHashMap<>(Map.of(FAIRY, "295 Fairy Souls", hub, "81 Fairy Souls"));
        Map<String, String> alpha = new LinkedHashMap<>();
        Map<String, List<String>> mainTable = Map.of(FAIRY, List.of("291 Fairy Souls"), hub, List.of("81 Fairy Souls"));
        Map<String, List<String>> alphaTable = Map.of(FAIRY, List.of("295 Fairy Souls"));
        Mod.staticCall(Q, "migrateAlpha", main, alpha, mainTable, alphaTable);
        c.check("an old learned 295 moves to alpha", "295 Fairy Souls".equals(alpha.get(FAIRY)) && !main.containsKey(FAIRY), main + " / " + alpha);
        c.check("an agreeing entry stays on main", main.containsKey(hub) && alpha.size() == 1, main + " / " + alpha);
    }

    /** 1216-logic-quiz-learned-boot: build.gradle seeds one learned answer before the client starts; it must answer
     *  after a start (the learned file was read before the header pattern existed and threw, so every restart forgot). */
    static void learnedBoot(LogicCase c) throws Exception {
        Path log = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
        boolean threw = Files.readString(log, StandardCharsets.UTF_8).contains("learned answers could not be read");
        c.check("the learned file was read at start without an error", !threw, log.toString());
        String q = "Zzz testkit seeded quiz question?";
        List<String> got = answers(q, false);
        // The sim and hx Quiz cases clear the learned map, so after one of them a missing answer proves nothing.
        System.out.println("[1216-logic-quiz-learned-boot] seeded answer now: " + got + " (learned " + Mod.field(Q, "LEARNED") + ")");
        c.check("the header pattern still rejects a header line", Boolean.TRUE.equals(Mod.staticCall(Q, "isHeaderLine", "Question #2")), "");
    }

    private static final String HUB = "How many Fairy Souls are there in Hub?";

    private static String file(long version, String main, String alpha) {
        return "{\"version\":" + version + ",\"main\":{" + main + "},\"alpha\":{" + alpha + "}}";
    }

    private static String entry(String question, String answer) {
        return "\"" + question + "\":[" + (answer == null ? "" : "\"" + answer + "\"") + "]";
    }

    /** 1214-logic-quizremote: the website's answer file beats the jar's only when newer, a bad one changes nothing. */
    static void remote(LogicCase c) throws Exception {
        String table = "puzzlesolvers.QuizAnswers";
        long bundled = (Long) Mod.field(table, "BUNDLED_VERSION");
        String own = "Zzz remote only question?";
        String[] body = {""};
        int[] status = {200};
        int[] hits = {0};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            hits[0]++;
            byte[] out = body[0].getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status[0], out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        String property = "killer560.net.quiz-answers";
        Path cache = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-quizsolver-remote.txt");
        try {
            Files.deleteIfExists(cache);
            System.setProperty(property, "http://127.0.0.1:" + server.getAddress().getPort());
            // Another case may have learned an answer for it, which would hide a withdrawal.
            ((Map<?, ?>) Mod.field(Q, "LEARNED")).remove(FAIRY);
            Mod.staticCall(table, "resetForTest");

            body[0] = file(bundled - 1, entry(HUB, "1 Fairy Souls"), "");
            Mod.staticCall(table, "updateForTest");
            c.check("the fake was asked", hits[0] == 1, hits[0] + " requests");
            c.check("an older file is ignored", List.of("81 Fairy Souls").equals(answers(HUB, false)) && !Files.exists(cache), String.valueOf(answers(HUB, false)));

            Mod.staticCall(Q, "learn", false, HUB, "79 Fairy Souls");
            c.check("a learned answer beats the jar's", List.of("79 Fairy Souls").equals(answers(HUB, false)), String.valueOf(answers(HUB, false)));
            body[0] = file(bundled + 1, entry(HUB, "90 Fairy Souls") + "," + entry(own, "Yes") + "," + entry(FAIRY, null),
                    entry(HUB, "91 Fairy Souls"));
            Mod.staticCall(table, "updateForTest");
            c.check("a newer file overrides the jar and the older learned answer", List.of("90 Fairy Souls").equals(answers(HUB, false)), String.valueOf(answers(HUB, false)));
            c.check("alpha keeps its own answer", List.of("91 Fairy Souls").equals(answers(HUB, true)), String.valueOf(answers(HUB, true)));
            c.check("an empty list withdraws an answer on main", answers(FAIRY, false) == null, String.valueOf(answers(FAIRY, false)));
            c.check("and not alpha's", List.of("295 Fairy Souls").equals(answers(FAIRY, true)), String.valueOf(answers(FAIRY, true)));
            Mod.staticCall(Q, "clearForNewQuestion");
            quizRound(false, own, new String[] {"No", "Yes", "Maybe"});
            c.check("the solver answers from the fetched table", List.of("Yes").equals(Mod.field(Q, "triviaAnswers"))
                    && !(Boolean) Mod.staticCall(Q, "noKnownAnswer"), String.valueOf(Mod.field(Q, "triviaAnswers")));
            Mod.staticCall(Q, "clearForNewQuestion");

            String[] bad = {"<html>nope</html>", "{\"version\":" + (bundled + 2) + "}", file(bundled + 2, entry("short", "x"), ""),
                    file(bundled + 2, entry(HUB, "5 Fairy Souls"), "") + " ".repeat(70_000)};
            for (String b : bad) {
                body[0] = b;
                Mod.staticCall(table, "updateForTest");
                c.check("a bad file changes nothing", List.of("90 Fairy Souls").equals(answers(HUB, false)), b.substring(0, Math.min(40, b.length())));
            }

            Mod.staticCall(table, "resetForTest");
            status[0] = 404;
            Mod.staticCall(table, "updateForTest");
            c.check("with the site failing the cached copy answers", List.of("90 Fairy Souls").equals(answers(HUB, false)), String.valueOf(answers(HUB, false)));
            Files.writeString(cache, "{broken");
            Mod.staticCall(table, "resetForTest");
            Mod.staticCall(table, "updateForTest");
            c.check("a broken cache and site fall back to the jar", List.of("295 Fairy Souls").equals(answers(FAIRY, false)), String.valueOf(answers(FAIRY, false)));
        } finally {
            System.clearProperty(property);
            server.stop(0);
            Files.deleteIfExists(cache);
            Mod.staticCall(table, "resetForTest");
            ((Map<?, ?>) Mod.field(Q, "LEARNED")).remove(HUB);
        }
    }

    /** quiz-onetick2-1227: a likely answer that is no count is left on the press; a count waits for Oruo. */
    static void likelyLeave(LogicCase c) {
        String dragon = "Which of these is not a dragon in The End?";
        ((Map<?, ?>) Mod.field(Q, "LEARNED_ALPHA")).remove(dragon);
        ((Map<?, ?>) Mod.field(Q, "LEARNED_ALPHA")).remove(FAIRY);
        Mod.staticCall(Q, "clearForNewQuestion");
        quizRound(true, dragon, new String[] {"Wise Dragon", "Young Dragon", "Weak Dragon"});
        c.check("alpha marks the dragon answer from the table", ((List<?>) Mod.field(Q, "triviaAnswers")).contains("Weak Dragon"),
                String.valueOf(Mod.field(Q, "triviaAnswers")));
        c.check("Auto Quiz may leave on its press", (Boolean) Mod.staticCall(Q, "answerProved"), "");
        Mod.staticCall(Q, "clearForNewQuestion");
        quizRound(true, FAIRY, new String[] {"295 Fairy Souls", "1 Fairy Souls", "2 Fairy Souls"});
        c.check("a count not confirmed on alpha waits for Oruo", !(Boolean) Mod.staticCall(Q, "answerProved"), "");
        Mod.staticCall(Q, "clearForNewQuestion");
    }

    private static void quizRound(boolean alpha, String q, String[] opts) {
        Mod.staticCall(Q, "handleLine", "          Question #2", alpha);
        // A long question is centered with only a few spaces (his 12-03 alpha Quiz lost "...in Deep Caverns?" to the old ten-space test).
        Mod.staticCall(Q, "handleLine", "  " + q, alpha);
        String[] letters = {"ⓐ ", "ⓑ ", "ⓒ "};
        for (int i = 0; i < 3; i++) Mod.staticCall(Q, "handleLine", letters[i] + opts[i], alpha);
    }

    /** His right click beside the second option's pillar. */
    private static void clickOption1() throws Exception {
        Object b = java.lang.reflect.Array.get(Mod.field(Q, "options"), 1);
        var f = b.getClass().getDeclaredField("blockPos");
        f.setAccessible(true);
        f.set(b, new net.minecraft.core.BlockPos(10, 70, 10));
        Mod.staticCall(Q, "shouldBlockClick", new net.minecraft.core.BlockPos(10, 70, 11), false);
    }

    @SuppressWarnings("unchecked")
    static void learnFlow(LogicCase c) throws Exception {
        String q = "Zzz learn flow question in Deep Caverns?";
        String[] opts = {"22 Fairy Souls", "24 Fairy Souls", "18 Fairy Souls"};
        Mod.staticCall(Q, "clearForNewQuestion");
        // A teammate answers after his click: his button is not the answer.
        quizRound(true, q, opts);
        clickOption1();
        Mod.staticCall(Q, "handleLine", "[STATUE] Oruo the Omniscient: Zzz_Mate answered Question #2 correctly!", true);
        c.check("a teammate's answer teaches nothing", answers(q, true) == null, String.valueOf(answers(q, true)));
        quizRound(true, q, opts);
        c.check("an unknown question on alpha is flagged as no known answer", (Boolean) Mod.staticCall(Q, "noKnownAnswer"), "");
        clickOption1();
        String me = net.minecraft.client.Minecraft.getInstance().getUser().getName();
        Mod.staticCall(Q, "handleLine", "[STATUE] Oruo the Omniscient: " + me + " answered Question #2 correctly!", true);
        c.check("the hand-answered question is learned for alpha", List.of("24 Fairy Souls").equals(answers(q, true)), String.valueOf(answers(q, true)));
        c.check("and not for main", answers(q, false) == null, String.valueOf(answers(q, false)));
        quizRound(true, q, opts);
        List<String> known = (List<String>) Mod.field(Q, "triviaAnswers");
        c.check("the next Quiz on alpha answers it by itself", List.of("24 Fairy Souls").equals(known) && !(Boolean) Mod.staticCall(Q, "noKnownAnswer"), String.valueOf(known));
        Mod.staticCall(Q, "clearForNewQuestion");
        quizRound(false, q, opts);
        c.check("the next Quiz on main still has no answer", Mod.field(Q, "triviaAnswers") == null && (Boolean) Mod.staticCall(Q, "noKnownAnswer"), "");
        Mod.staticCall(Q, "clearForNewQuestion");
    }
}
