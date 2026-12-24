package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * quiz-learn-1223: the Quiz Solver never shows an answer it does not have and learns only from Oruo, per server.
 * <ul>
 *   <li>1223-logic-quiz-nomatch: an option that only ends like the known answer ("15 Fairy Souls" for "5 Fairy Souls") is not marked,
 *       and with two of our answers offered none is.</li>
 *   <li>1223-logic-quiz-wrong: an answer Oruo calls wrong is dropped, also a learned one, and the options that are left answer the next round
 *       (his alpha rounds of 11-30: 71 / 64 / 68 with 71 wrong, then 69 / 68 / 71).</li>
 *   <li>1223-logic-quiz-servers: the same question with another answer on each server; what one server showed never answers on the other,
 *       and main's answer on alpha, a count or a name, is a guess that blocks no click until Oruo says it there; "?" in alpha's table means
 *       unknown there.</li>
 *   <li>1223-logic-quiz-update: after the join message names a new update a count is a guess until the website's file is for that update.</li>
 *   <li>1223-logic-quiz-minions: on main the number of minions is counted in Hypixel's public item list once a feature has loaded it.</li>
 *   <li>1223-logic-quiz-file: what was learned outlives a restart; an answer learned before a newer jar's table gives way to it.</li>
 *   <li>1223-logic-quiz-clock: the SkyBlock year follows the website's clock, not a PC clock that is hours off.</li>
 * </ul>
 */
final class QuizLearn1223Cases {

    private static final String Q = "puzzlesolvers.QuizSolverFeature", CFG = "puzzlesolvers.QuizSolverConfig", FACTS = "puzzlesolvers.QuizFacts",
            TABLES = "puzzlesolvers.QuizAnswers";
    private static final String HUB = "How many Fairy Souls are there in Hub?", MINIONS = "How many unique minions are there?";

    private QuizLearn1223Cases() {
    }

    /** Nothing learned, nothing asked. */
    private static void fresh() {
        ((Map<?, ?>) Mod.field(Q, "LEARNED")).clear();
        ((Map<?, ?>) Mod.field(Q, "LEARNED_ALPHA")).clear();
        if (Mod.has(FACTS)) {
            for (String s : List.of("MAIN", "ALPHA")) {
                Object facts = Mod.field(FACTS, s);
                ((Map<?, ?>) Mod.field(facts, "left")).clear();
                ((Map<?, ?>) Mod.field(facts, "wrong")).clear();
                Mod.setField(facts, "since", "");
            }
        }
        Mod.staticCall(Q, "clearForNewQuestion");
    }

    /** One round of chat; what the solver then shows, as {@link #shown}. */
    private static String ask(boolean alpha, String question, String... opts) {
        Mod.staticCall(Q, "clearForNewQuestion");
        Mod.staticCall(Q, "handleLine", "                  Question #2", alpha);
        Mod.staticCall(Q, "handleLine", "          " + question, alpha);
        for (int i = 0; i < 3; i++) {
            Mod.staticCall(Q, "handleLine", "    " + "ⓐⓑⓒ".charAt(i) + " " + opts[i], alpha);
        }
        return shown();
    }

    /** The marked options' letters, "?" for No known answer. */
    private static String shown() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            if ((Boolean) Mod.field(((Object[]) Mod.field(Q, "options"))[i], "correct")) s.append("abc".charAt(i));
        }
        return s.isEmpty() && (Boolean) Mod.staticCall(Q, "noKnownAnswer") ? "?" : s.toString();
    }

    /** His right click on a button of option i's pillar; true when Block Wrong Answers dropped it. */
    private static boolean press(int i) {
        for (int k = 0; k < 3; k++) {
            Mod.setField(((Object[]) Mod.field(Q, "options"))[k], "blockPos", new BlockPos(100 + 5 * k, 70, 100));
        }
        return (Boolean) Mod.staticCall(Q, "shouldBlockClick", new BlockPos(100 + 5 * i, 70, 101), false);
    }

    private static void verdict(boolean alpha, boolean right) {
        Mod.staticCall(Q, "handleLine", "[STATUE] Oruo the Omniscient: " + Minecraft.getInstance().getUser().getName()
                + (right ? " answered Question #2 correctly!" : " chose the wrong answer! I shall never forget this moment of misrememberance."), alpha);
    }

    /** What alpha's Quiz showed is out of date by then. */
    private static void nextWeek() {
        if (Mod.has(FACTS)) Mod.setField(Mod.field(FACTS, "ALPHA"), "since", String.valueOf(System.currentTimeMillis() - 7 * 86_400_000L));
    }

    private static Object learned(boolean alpha, String question) {
        return ((Map<?, ?>) Mod.field(Q, alpha ? "LEARNED_ALPHA" : "LEARNED")).get(question);
    }

    static void noMatch(LogicCase c) {
        fresh();
        String jerry = "How many Fairy Souls are there in Jerry's Workshop?";
        c.eq("premise: the table says 5", List.of("5 Fairy Souls"), Mod.staticCall(Q, "answersFor", jerry, false));
        c.eq("5 is not offered (15 / 25 / 35): no answer is shown", "?", ask(false, jerry, "15 Fairy Souls", "25 Fairy Souls", "35 Fairy Souls"));
        fresh();
        c.eq("15 / 5 / 25: only 5 is marked", "b", ask(false, jerry, "15 Fairy Souls", "5 Fairy Souls", "25 Fairy Souls"));
        fresh();
        c.eq("two of our answers offered, so one of them is out of date: no answer is shown", "?",
                ask(false, "Which of these monsters only spawns at night?", "Zombie Villager", "Ghast", "Skeleton"));
        fresh();
    }

    static void wrong(LogicCase c) {
        fresh();
        String q = "Zzz which count went out of date?";
        Mod.staticCall(Q, "learn", false, q, "24 Things");
        c.eq("premise: the learned answer is marked", "b", ask(false, q, "22 Things", "24 Things", "18 Things"));
        press(1);
        verdict(false, false);
        c.check("Oruo called it wrong: it is forgotten", learned(false, q) == null, String.valueOf(learned(false, q)));
        c.eq("next round only 22 can be right (offered both times, 24 is wrong)", "b", ask(false, q, "24 Things", "22 Things", "30 Things"));

        fresh();
        c.eq("his alpha round 71 / 64 / 68: not known", "?", ask(true, MINIONS, "71 Minions", "64 Minions", "68 Minions"));
        press(0);
        verdict(true, false);
        c.eq("then 69 / 68 / 71: 68", "b", ask(true, MINIONS, "69 Minions", "68 Minions", "71 Minions"));

        fresh();
        String night = "Which of these monsters only spawns at night?";
        Mod.staticCall(Q, "learn", false, night, "Zzz Bat");
        c.eq("premise: a learned extra answer is marked", "a", ask(false, night, "Zzz Bat", "Skeleton", "Creeper"));
        press(0);
        verdict(false, false);
        c.eq("called wrong: no answer is shown", "?", ask(false, night, "Zzz Bat", "Pig", "Cow"));
        c.eq("the table's own answers still are", "c", ask(false, night, "Zzz Bat", "Pig", "Ghast"));

        fresh();
        String two = "Zzz two pillars at once?";
        ask(false, two, "1 Thing", "2 Things", "3 Things");
        press(0);
        press(1);
        verdict(false, true);
        c.check("two pillars pressed at once: Oruo's line could be about either, nothing is learned", learned(false, two) == null, String.valueOf(learned(false, two)));
        fresh();
    }

    static void servers(LogicCase c) throws Exception {
        String deep = "How many Fairy Souls are there in Deep Caverns?";
        fresh();
        String table = String.valueOf(((List<?>) Mod.staticCall(Q, "answersFor", deep, false)).getFirst());
        ask(true, deep, table, "33 Fairy Souls", "34 Fairy Souls");
        press(1);
        verdict(true, true);
        c.eq("33 was right on alpha: alpha's answer from now on", "b", ask(true, deep, table, "33 Fairy Souls", "34 Fairy Souls"));
        c.eq("main keeps its own", "a", ask(false, deep, table, "33 Fairy Souls", "34 Fairy Souls"));

        fresh();
        String own = "Zzz what do both servers ask?";
        c.eq("main, first time", "?", ask(false, own, "A1", "B1", "C1"));
        c.eq("main, second time: only A1 was offered both times", "a", ask(false, own, "A1", "D1", "E1"));
        c.eq("alpha knows nothing of it", "?", ask(true, own, "A1", "B1", "C1"));
        c.eq("alpha, second time: C1", "c", ask(true, own, "D1", "E1", "C1"));
        c.eq("main still says A1", "a", ask(false, own, "A1", "C1", "F1"));

        try (AutoCloseable on = Mod.with(CFG, "Enabled", true); AutoCloseable block = Mod.with(CFG, "BlockWrongAnswers", true)) {
            fresh();
            c.eq("premise: main marks its answer", "a", ask(false, deep, table, "33 Fairy Souls", "34 Fairy Souls"));
            c.check("and blocks a click on another one", press(1), "");
            fresh();
            c.eq("alpha shows main's answer", "a", ask(true, deep, table, "33 Fairy Souls", "34 Fairy Souls"));
            c.check("as a guess: his click on another one goes through", !press(1), "");
            verdict(true, true);
            ask(true, deep, "33 Fairy Souls", table, "35 Fairy Souls");
            c.check("proved on alpha: now it blocks", press(1), shown());
            nextWeek();
            c.eq("a week later alpha's 33 is still shown", "a", ask(true, deep, "33 Fairy Souls", table, "35 Fairy Souls"));
            c.check("as a guess again, alpha changes often", !press(1), "");

            fresh();
            String name = "What is the status of Sadan?";
            String[] who = {"Professor", "Necromancer Lord", "Stalker"};
            c.eq("alpha shows main's answer to a name", "b", ask(true, name, who));
            c.check("as a guess as well: his click on another one goes through", !press(0), "");
            fresh();
            ask(true, name, who);
            press(1);
            verdict(true, true);
            nextWeek();
            ask(true, name, who);
            c.check("Oruo said it on alpha: it blocks, also a week later", press(0), shown());

            fresh();
            long version = (Long) Mod.field(TABLES, "BUNDLED_VERSION") + 1;
            String[] hub = {"81 Fairy Souls", "79 Fairy Souls", "83 Fairy Souls"};
            site(ZonedDateTime.now(ZoneOffset.UTC), "{\"version\":" + version + ",\"main\":{},\"alpha\":{\"" + HUB + "\":[\"?\"]}}");
            c.eq("the website says that main's 81 is not alpha's: no answer is shown there", "?", ask(true, HUB, hub));
            c.eq("main keeps 81", "a", ask(false, HUB, hub));
            ask(true, HUB, hub);
            press(1);
            verdict(true, true);
            nextWeek();
            c.eq("79 was right on alpha: shown there from now on", "b", ask(true, HUB, hub));
        } finally {
            restoreTables();
            fresh();
        }
    }

    static void update(LogicCase c) throws Exception {
        try (AutoCloseable on = Mod.with(CFG, "Enabled", true); AutoCloseable block = Mod.with(CFG, "BlockWrongAnswers", true)) {
            fresh();
            String[] hub = {"81 Fairy Souls", "79 Fairy Souls", "83 Fairy Souls"};
            c.eq("premise: Hub is 81", "a", ask(false, HUB, hub));
            c.check("premise: sure, so a click on 79 is blocked", press(1), "");
            Mod.staticCall(Q, "onMessage", Component.literal("Latest update: SkyBlock v9.99 CLICK"));
            c.eq("after an update 81 is still shown", "a", ask(false, HUB, hub));
            c.check("but as a guess: a click on 79 goes through", !press(1), "");
            c.eq("a name does not change with an update", "a", ask(false, "What is the status of The Watcher?", "Stalker", "Necromancer Lord", "Professor"));
            c.check("and still blocks a wrong click", press(1), "");
            long version = (Long) Mod.field(TABLES, "BUNDLED_VERSION") + 1;
            site(ZonedDateTime.now(ZoneOffset.UTC), "{\"version\":" + version + ",\"game_version\":\"SkyBlock v9.99\",\"main\":{},\"alpha\":{}}");
            c.eq("the website's file for that update answers", "a", ask(false, HUB, hub));
            c.check("and is sure again", press(1), "");
        } finally {
            restoreTables();
            fresh();
        }
    }

    static void minions(LogicCase c) {
        String repo = "itembrowser.SkyblockItemRepository";
        Object before = Mod.field(repo, "items");
        try {
            fresh();
            JsonArray list = new JsonArray();
            for (String id : List.of("COW_GENERATOR_1", "COW_GENERATOR_2", "PIG_GENERATOR_1", "COAL_GENERATOR_1", "COAL_GENERATOR_12", "DIAMOND_SWORD")) {
                JsonObject item = new JsonObject();
                item.addProperty("id", id);
                item.addProperty("name", id);
                item.addProperty("material", "STONE");
                list.add(item);
            }
            Mod.setField(repo, "items", Mod.staticCall(repo, "parseHypixelItems", list));
            c.eq("three minions in Hypixel's item list: 3 is marked", "c", ask(false, MINIONS, "4 Minions", "2 Minions", "3 Minions"));
            c.eq("alpha has minions that list lacks: no answer is shown", "?", ask(true, MINIONS, "4 Minions", "2 Minions", "3 Minions"));
            c.eq("nor main's 69, which was a wrong option there", "?", ask(true, MINIONS, "70 Minions", "69 Minions", "68 Minions"));
        } finally {
            Mod.setField(repo, "items", before);
            fresh();
        }
    }

    static void file(LogicCase c) throws Exception {
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-quizsolver-learned.txt");
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        byte[] before = Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        String own = "Zzz does this outlive a restart?", rounds = "Zzz do the rounds too?";
        try {
            Files.createDirectories(file.getParent());
            fresh();
            Files.writeString(file, HUB + "\t79 Fairy Souls\n" + own + "\tYes\n");
            Mod.staticCall(Q, "loadLearned");
            c.eq("an old file's Hub answer gives way to this jar's", List.of("81 Fairy Souls"), Mod.staticCall(Q, "answersFor", HUB, false));
            c.eq("an answer the jar lacks is kept", List.of("Yes"), Mod.staticCall(Q, "answersFor", own, false));

            fresh();
            Mod.staticCall(Q, "learn", false, HUB, "82 Fairy Souls");
            Mod.staticCall(Q, "learn", true, own, "Only on alpha");
            ask(false, rounds, "A1", "B1", "C1");
            ask(false, rounds, "A1", "D1", "E1");
            Mod.staticCall("shared.SharedWriter", "drain", 3000L);
            String text = Files.readString(file);
            fresh();
            Files.writeString(file, text);
            Mod.staticCall(Q, "loadLearned");
            c.eq("Oruo's word beats this jar's table after a restart", List.of("82 Fairy Souls"), Mod.staticCall(Q, "answersFor", HUB, false));
            c.eq("alpha's answer is alpha's after a restart", List.of("Only on alpha"), Mod.staticCall(Q, "answersFor", own, true));
            c.check("and not main's", Mod.staticCall(Q, "answersFor", own, false) == null, "");
            c.eq("the rounds seen before the restart count", "c", ask(false, rounds, "B1", "D1", "A1"));
        } finally {
            fresh();
            Mod.staticCall("shared.SharedWriter", "drain", 3000L);
            if (before != null) Files.write(file, before);
            else Files.deleteIfExists(file);
        }
    }

    static void clock(LogicCase c) throws Exception {
        String year = "What SkyBlock year is it?";
        long pc = (System.currentTimeMillis() / 1000L - 1560276000L) / 446400L + 1;
        try {
            fresh();
            c.eq("premise: the PC's clock is right", "a", ask(false, year, "Year " + pc, "Year " + (pc + 1), "Year " + (pc + 2)));
            // A SkyBlock year is 124 hours.
            site(ZonedDateTime.now(ZoneOffset.UTC).plusHours(124), "{}");
            c.eq("the website says it is 124 hours later: the next year", "b", ask(false, year, "Year " + pc, "Year " + (pc + 1), "Year " + (pc + 2)));
        } finally {
            restoreTables();
            fresh();
        }
    }

    /** One request for the website's answer file, answered with this Date header and body. */
    private static void site(ZonedDateTime date, String body) throws Exception {
        String property = "killer560.net.quiz-answers";
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread answer = new Thread(() -> {
                try (Socket k = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(k.getInputStream(), StandardCharsets.US_ASCII));
                    String line;
                    while ((line = in.readLine()) != null && !line.isEmpty()) {
                        // the request's headers
                    }
                    byte[] out = body.getBytes(StandardCharsets.UTF_8);
                    k.getOutputStream().write(("HTTP/1.1 200 OK\r\nDate: " + date.format(DateTimeFormatter.RFC_1123_DATE_TIME)
                            + "\r\nContent-Length: " + out.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    k.getOutputStream().write(out);
                    k.getOutputStream().flush();
                } catch (IOException e) {
                    System.out.println("[quiz-learn-1223] fake website: " + e);
                }
            }, "quiz-learn-1223-site");
            answer.setDaemon(true);
            answer.start();
            System.setProperty(property, "http://127.0.0.1:" + server.getLocalPort());
            Mod.staticCall(TABLES, "resetForTest");
            Mod.staticCall(TABLES, "updateForTest");
            answer.join(5000);
        } finally {
            System.clearProperty(property);
        }
    }

    private static void restoreTables() throws IOException {
        Files.deleteIfExists((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-quizsolver-remote.txt"));
        Mod.staticCall(TABLES, "resetForTest");
    }
}
