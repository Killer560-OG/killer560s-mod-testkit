package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.FakeRelay;
import dev.testkit.gametest.mod.Mod;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * twoautos-1202 (killer560 12-02, two Autopilots in one party: "it was going to rooms we had both secreted"):
 * <ul>
 *   <li>1202-logic-twoautos-queue: with a whole map's rooms and doors queued (a run's start), the pilot's state and a room's
 *       secret count still go out within 1.5 s, and a newer pilot state replaces a waiting one; with the Autopilot switched off one last
 *       state goes out, then none. The relay's thread runs at normal priority.</li>
 *   <li>1202-logic-twoautos-counts: a teammate's higher secret count is taken right after his own reading, a lower never.</li>
 *   <li>1202-logic-twoautos-quizgap: the ownership check the Quiz gap's picks use (the check only, not a whole gap).</li>
 * </ul>
 */
final class TwoAutos1202Cases {
    private static final String PD = "partydata.PartyDataFeature";
    private static final String ST = "interop.PartyInteropState";
    private static final String RC = "relay.RelayClient";

    private TwoAutos1202Cases() {
    }

    private static boolean enqueue(String key, String field, String value) {
        JsonObject o = new JsonObject();
        o.addProperty(field, value);
        return (Boolean) Mod.staticCall(PD, "enqueue", key, o);
    }

    private static boolean loop(String phase, String target) {
        JsonObject o = new JsonObject();
        o.addProperty("phase", phase);
        o.addProperty("target", target);
        return (Boolean) Mod.staticCall(PD, "enqueue", "dg.v1.loop", o);
    }

    /** The Autopilot's switch, with nothing for it to do. */
    private static void pilot(boolean on) {
        Mod.setField("autosecret.DungeonsAutopilot", "level", net.minecraft.client.Minecraft.getInstance().level);
        Mod.setField("autosecret.DungeonsAutopilot", "on", on);
    }

    private static void drain(long ms) throws InterruptedException {
        long until = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < until) {
            Mod.staticCall(PD, "drainQueue");
            Thread.sleep(50);
        }
    }

    static void queue(LogicCase c) throws Exception {
        Collection<?> q = (Collection<?>) Mod.field(PD, "QUEUE");
        Object wantRoom = Mod.field(RC, "wantRoom");
        Object interopOn = Mod.get("interop.InteropConfig", "isEnabledRaw");
        q.clear();
        Mod.setField(RC, "wantRoom", "party:testkit");
        try (AutoCloseable a = Mod.with("partydata.PartyDataConfig", "ShareEnabled", true);
             AutoCloseable b = Mod.with("interop.InteropConfig", "RelayData", true);
             FakeRelay fake = FakeRelay.install(List.of("Me", "Mate"))) {
            Mod.set("interop.InteropConfig", "setEnabled", true);
            // Below normal it waits 2 to 4 s for a core whenever every core is busy, and the burst below with it.
            int priority = ((ScheduledExecutorService) Mod.field(RC, "WORKER"))
                    .submit(() -> Thread.currentThread().getPriority()).get(10, TimeUnit.SECONDS);
            c.check("a busy PC does not hold the relay's thread back", priority >= Thread.NORM_PRIORITY, "priority " + priority);
            pilot(true);
            Mod.setField(PD, "tokens", 8.0);
            Mod.setField(PD, "lastRefillMs", System.currentTimeMillis());
            int map = 0;
            for (int i = 0; i < 70; i++) {
                map += enqueue(i % 2 == 0 ? "dg.v1.room" : "dg.v1.door", "n", "" + i) ? 1 : 0;
            }
            c.check("the map's facts fill the queue", map == 64, map + " queued");
            Mod.staticCall(PD, "drainQueue");
            for (int i = 0; i < 40 && fake.sentData("dg.v1.room").size() < 3; i++) {
                Thread.sleep(50); // RelayClient sends on its own worker
            }
            c.check("the first burst went out", fake.sentData("dg.v1.room").size() >= 3,
                    fake.sentData("dg.v1.room").size() + " room fact(s) sent");
            boolean secrets = enqueue("dg.v1.roomSecrets", "room", "Archway");
            boolean first = loop("main", "SECRET:Archway");
            boolean second = loop("main", "SECRET:Pipes");
            c.check("a count and two pilot states are queued behind the map", secrets && first && second,
                    secrets + " " + first + " " + second);
            drain(1_500);
            List<JsonObject> loops = fake.sentData("dg.v1.loop");
            c.check("the newest pilot state, and only it, went out within 1.5 s", loops.size() == 1
                    && "SECRET:Pipes".equals(loops.get(0).get("target").getAsString()), loops.toString());
            c.check("the room's secret count went out within 1.5 s", fake.sentData("dg.v1.roomSecrets").size() == 1,
                    fake.sentData("dg.v1.roomSecrets").toString());
            c.check("the map's facts still wait their turn", !q.isEmpty(), q.size() + " left");
            pilot(false);
            c.check("switched off, one more state may go out", (Boolean) Mod.staticCall(PD, "loopPublishActive"), "");
            loop("done", "");
            drain(1_500);
            loops = fake.sentData("dg.v1.loop");
            c.check("the last state says done", loops.size() == 2 && "done".equals(loops.get(1).get("phase").getAsString()),
                    loops.toString());
            c.check("and nothing goes out after it", !(Boolean) Mod.staticCall(PD, "loopPublishActive"), "");
        } finally {
            pilot(false);
            Mod.setField(PD, "loopOpen", false);
            q.clear();
            Mod.setField(RC, "wantRoom", wantRoom);
            Mod.set("interop.InteropConfig", "setEnabled", interopOn);
        }
    }

    private static void offer(int found, String source) {
        Mod.staticCall(ST, "offerRoomSecrets", "Archway", found, 3, Mod.enumValue("interop.InteropSource", source), "Mate");
    }

    private static int found() {
        return (Integer) Mod.call(Mod.call(Mod.staticCall(ST, "roomSecrets", "Archway"), "value"), "found");
    }

    static void counts(LogicCase c) {
        Mod.staticCall(ST, "reset");
        try {
            offer(0, "SELF");
            offer(3, "RELAY");
            c.check("a teammate's 3/3 right after his own 0/3 is taken", found() == 3, "found " + found());
            offer(1, "RELAY");
            c.check("a teammate's lower count is not", found() == 3, "found " + found());
            offer(2, "SELF");
            c.check("nor his own lower one while the higher is fresh", found() == 3, "found " + found());
        } finally {
            Mod.staticCall(ST, "reset");
        }
    }

    static void quizGap(LogicCase c) throws Exception {
        String pl = "autosecret.PartyLoop";
        String as = "autosecret.AutoSecretFeature";
        Object owners = Mod.field(pl, "owners");
        Object members = Mod.field(pl, "members");
        Object self = Mod.field(pl, "selfName");
        Object pilot = Mod.field(as, "pilot");
        var k = Mod.cls("livemap.RoomStatus$Room").getDeclaredConstructors()[0];
        k.setAccessible(true);
        Object room = k.newInstance(0, "Pipes", "normal", 7, 7, false, false, 0, new int[]{0}, new int[]{0});
        try {
            Mod.setField(as, "pilot", true);
            Mod.setField(pl, "selfName", "Me");
            Mod.setField(pl, "members", Arrays.asList(null, null));
            Mod.setField(pl, "owners", Map.of("SECRET:Pipes", "Mate", "CLEAR:Pipes", "Me"));
            c.check("a room the teammate is secreting is left to them",
                    (Boolean) Mod.staticCall(as, "gapTheirs", "SECRET:", room), "");
            c.check("his own clear of it is not", !(Boolean) Mod.staticCall(as, "gapTheirs", "CLEAR:", room), "");
            Mod.setField(as, "pilot", false);
            c.check("Auto Secret without the Autopilot ignores the loop",
                    !(Boolean) Mod.staticCall(as, "gapTheirs", "SECRET:", room), "");
        } finally {
            Mod.setField(as, "pilot", pilot);
            Mod.setField(pl, "selfName", self);
            Mod.setField(pl, "members", members);
            Mod.setField(pl, "owners", owners);
        }
    }
}
