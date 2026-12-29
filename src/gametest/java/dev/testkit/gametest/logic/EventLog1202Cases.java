package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 1202-logic-evlog-* (bugreport-log-1202, killer560 2026-12-02: "the mod log for a bug report needs to be very detailed ...
 * yet not something that is going to eat their performance"): the bug report's event recorder.
 *
 * <pre>
 * 1202-logic-evlog-ring     every hook acts (correction, hotbar swap, dig + block answer, setting change, party traffic, state),
 *                           the ring keeps CAP events and drops the oldest, a world change keeps the history, the switch OFF
 *                           records nothing and frees the memory, ON records again
 * 1202-logic-evlog-report   the report's events.txt and mod-log.txt: readable, listed in contents.txt, exceptions with stack
 *                           frames, no other player's name / IP / token / chat, the oldest dropped with a note
 * 1202-logic-evlog-perf     0 bytes allocated per event and per tick, nanoseconds per event, microseconds per tick, heap at the cap
 * </pre>
 */
final class EventLog1202Cases {

    private static final String RING = "util.EventRing";
    private static final String LOG = "bugreport.EventLog";
    private static final String CFG = "bugreport.BugReportConfig";
    private static final String OTHER = "Bob_Otherguy";

    private EventLog1202Cases() {
    }

    private static String render() {
        return (String) Mod.staticCall(RING, "render", 30_000_000, (UnaryOperator<String>) s -> s);
    }

    private static long count() {
        return ((Number) Mod.staticCall(RING, "count")).longValue();
    }

    private static Object cfg() {
        return Mod.cfg(CFG);
    }

    private static void showDisconnect(Minecraft mc) {
        McCompat.setScreen(mc, new DisconnectedScreen(new TitleScreen(), Component.literal("Disconnected"), Component.literal("test")));
        McCompat.setScreen(mc, new TitleScreen());
    }

    static void ring(LogicCase c) throws Exception {
        boolean was = (Boolean) Mod.call(cfg(), "isRecordEvents");
        Path tmp = Files.createTempFile("killer560smod-evlogtest", ".json");
        Files.delete(tmp); // an empty file reads as a broken config, and its backup stayed in the temp folder after every run
        try {
            c.eq("the event log is ON in a fresh config", true, freshDefault());
            Mod.call(cfg(), "setRecordEvents", true);
            long base = count();
            Mod.staticCall("util.ServerCorrections", "report", "BugTest", "while walking - carrying on", 2.0);
            Mod.staticCall(LOG, "onSend", new ServerboundSetCarriedItemPacket(5));
            BlockPos pos = new BlockPos(11, 22, 33);
            Mod.staticCall(LOG, "onSend", new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP));
            Mod.staticCall(LOG, "onBlockUpdate", pos, 7);
            Mod.staticCall(LOG, "onBlockUpdate", new BlockPos(1, 2, 3), 9);
            JsonObject o = new JsonObject();
            o.addProperty("flag", false);
            Mod.staticCall("util.ConfigJson", "write", tmp, o);
            o.addProperty("flag", true);
            Mod.staticCall("util.ConfigJson", "write", tmp, o);
            Mod.staticCall(RING, "party", 0, "loop", 3, 0L);
            Mod.staticCall(RING, "party", 2, "room", 64, 0L);
            Mod.staticCall(RING, "party", 1, "loop", 2, 1500L);
            Mod.staticCall(RING, "state", "Autopilot", "held the warp: a block stands at 1 2 3");
            String t = render();
            c.check("events were recorded", count() - base >= 9, "count delta " + (count() - base));
            c.check("a server correction is in the log with its words", t.contains("CORRECTION BugTest") && t.contains("carrying on"), tail(t));
            c.check("the hotbar swap is in the log", t.contains("hotbar swap") && t.contains("to slot 5"), tail(t));
            c.check("the dig is in the log", t.contains("dig/player action") && t.contains("at 11 22 33"), tail(t));
            c.check("the block answer for our dig is in the log, the unrelated update is not",
                    t.contains("BLOCK answer") && t.contains("11 22 33: state 7") && !t.contains("1 2 3: state 9"), tail(t));
            c.check("the changed setting is in the log", t.contains("SETTING") && t.contains("flag = true"), tail(t));
            c.check("party queued / dropped / sent with depth and age", t.contains("PARTY queued loop queue 3")
                    && t.contains("PARTY DROPPED room queue 64") && t.contains("PARTY sent loop queue 2 age 1500 ms"), tail(t));
            c.check("the feature state is in the log", t.contains("STATE Autopilot: held the warp"), tail(t));

            // the world change keeps the history
            Mod.staticCall(RING, "state", "Marker", "before world change");
            long before = count();
            showDisconnect(Minecraft.getInstance());
            Mod.staticCall("util.ActionGate", "reset");
            Mod.staticCall(RING, "state", "Marker", "after world change");
            String t2 = render();
            c.check("history before and after a world change is in one log", t2.contains("before world change")
                    && t2.contains("after world change") && t2.contains("CORRECTION BugTest") && count() > before, tail(t2));

            // bounds: more than CAP events keep exactly CAP, the oldest go
            int cap = (Integer) Mod.field(RING, "CAP");
            long start = count();
            for (int i = 0; i < cap + 5000; i++) {
                Mod.staticCall(RING, "rec", 15, 40000 + (i & 0xFFFF), 0, 0, 0, 0);
            }
            String t3 = render();
            int pings = t3.split(" PING ", -1).length - 1;
            c.eq("exactly CAP events are kept after CAP + 5000", cap, pings);
            c.check("the header says the oldest were overwritten", t3.contains("oldest were overwritten"), t3.substring(0, Math.min(300, t3.length())));
            c.check("the oldest event (the correction) is gone", !t3.contains("CORRECTION BugTest"), "still there");
            c.eq("the ring holds 8 MB", 8L * 4 * cap, ((Number) Mod.staticCall(RING, "bytesInUse")).longValue());
            c.check("the count keeps counting", count() - start >= cap + 5000, "delta " + (count() - start));

            // switch OFF: nothing recorded, memory freed
            Mod.call(cfg(), "setRecordEvents", false);
            Mod.staticCall(RING, "rec", 15, 1, 0, 0, 0, 0);
            Mod.staticCall(RING, "state", "Off", "must not be kept");
            c.eq("OFF records nothing", 0L, count());
            c.eq("OFF frees the ring", 0L, ((Number) Mod.staticCall(RING, "bytesInUse")).longValue());
            c.check("OFF renders a note", render().contains("event log is off"), render());
            Mod.call(cfg(), "setRecordEvents", true);
            Mod.staticCall(RING, "state", "On", "recorded again");
            c.check("ON records again", render().contains("STATE On: recorded again"), tail(render()));
        } finally {
            Mod.call(cfg(), "setRecordEvents", was);
            Files.deleteIfExists(tmp);
        }
    }

    private static boolean freshDefault() throws Exception {
        java.lang.reflect.Constructor<?> k = Mod.cls(CFG).getDeclaredConstructor();
        k.setAccessible(true);
        return (Boolean) Mod.call(k.newInstance(), "isRecordEvents");
    }

    private static String tail(String t) {
        return t.length() > 600 ? "..." + t.substring(t.length() - 600) : t;
    }

    @SuppressWarnings("unchecked")
    static void report(LogicCase c) throws Exception {
        boolean was = (Boolean) Mod.call(cfg(), "isRecordEvents");
        try {
            Mod.call(cfg(), "setRecordEvents", true);
            Minecraft mc = Minecraft.getInstance();
            String self = mc.getUser().getName();
            String uuid = mc.getUser().getProfileId().toString();
            Mod.staticCall("banreport.BanReportFeature", "noteNameForTest", OTHER);
            Mod.staticCall(RING, "state", "Plant", "left to teammate " + OTHER + " at 203.0.113.9 jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.abcdefghijk1234567 api_key=PLANTEDSECRET123456");
            Mod.staticCall(RING, "party", 0, "loop", 4, 0L);
            // the chat-quoting loggers never reach the report
            org.slf4j.Logger chat = (org.slf4j.Logger) Mod.staticCall("util.ModLog", "get", "killer560smod-partydata");
            chat.info("planted party chat words about Bob");
            org.slf4j.Logger corr = (org.slf4j.Logger) Mod.staticCall("util.ModLog", "get", "killer560smod-corrections");
            corr.error("planted failure", new IllegalStateException("kaboom-planted"));
            Method collect = Mod.cls("bugreport.BugReportFeature").getDeclaredMethod("collect", Map.class, String.class, String.class, String.class);
            collect.setAccessible(true);
            Map<String, String> files = (Map<String, String>) collect.invoke(null, new LinkedHashMap<String, String>(), "report", self, uuid);
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : files.entrySet()) {
                out.put(e.getKey(), (String) Mod.staticCall("bugreport.BugReportFeature", "redactShapes", e.getValue()));
            }
            String ev = out.get("events.txt");
            String log = out.get("mod-log.txt");
            c.check("the zip has events.txt", ev != null && ev.startsWith("Event log: "), ev == null ? "missing" : ev.substring(0, Math.min(200, ev.length())));
            c.check("contents.txt lists events.txt", out.get("contents.txt").contains("events.txt"), out.get("contents.txt"));
            c.check("the columns are explained in the file", ev.contains("Columns: clock time, client tick, KIND"), ev.substring(0, Math.min(500, ev.length())));
            c.check("the planted state line is there", ev.contains("STATE Plant: left to teammate"), tail(ev));
            c.check("no other player's name, IP, token or key in events.txt", !ev.contains(OTHER) && !ev.contains("203.0.113.9")
                    && !ev.contains("eyJhbGci") && !ev.contains("PLANTEDSECRET"), tail(ev));
            c.check("party traffic is kinds only", ev.contains("PARTY queued loop queue 4") && !ev.contains("planted party chat"), tail(ev));
            c.check("a chat-quoting logger's line is not in the mod log", !log.contains("planted party chat words"), "found");
            c.check("the exception is in the mod log with its class, message and frames",
                    log.contains("IllegalStateException: kaboom-planted") && log.contains(" <- "), log.substring(Math.max(0, log.length() - 700)));
            String scrubbed = (String) Mod.staticCall("banreport.BanReportFeature", "scrub", "x " + OTHER, self, uuid, Mod.staticCall("banreport.BanReportFeature", "otherNames", self));
            c.check("the report scrubber replaces the planted name (the one events.txt uses)", !scrubbed.contains(OTHER), scrubbed);
            c.note("events.txt " + ev.length() + " chars, mod-log.txt " + log.length() + " chars");
            // a very small limit drops the oldest events and says so
            String small = (String) Mod.staticCall(RING, "render", 140, (UnaryOperator<String>) s -> s);
            c.check("a size limit drops the oldest and says how many", small.contains("oldest left out: size limit"), small.substring(0, Math.min(300, small.length())));
        } finally {
            Mod.call(cfg(), "setRecordEvents", was);
        }
    }

    static void perf(LogicCase c) throws Exception {
        try {
            perf0(c);
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    private static void perf0(LogicCase c) throws Throwable {
        boolean was = (Boolean) Mod.call(cfg(), "isRecordEvents");
        try {
            Mod.call(cfg(), "setRecordEvents", true);
            Minecraft mc = Minecraft.getInstance();
            MethodHandles.Lookup l = MethodHandles.lookup();
            MethodHandle rec = l.findStatic(Mod.cls(RING), "rec", MethodType.methodType(void.class, int.class, int.class, int.class, int.class, int.class, int.class));
            MethodHandle tick = l.findStatic(Mod.cls(LOG), "tick", MethodType.methodType(void.class, Minecraft.class));
            com.sun.management.ThreadMXBean tmx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long id = Thread.currentThread().threadId();
            for (int i = 0; i < 30000; i++) {
                rec.invokeExact(2, i, i, i, i, i);
            }
            for (int i = 0; i < 4000; i++) {
                tick.invokeExact(mc);
            }
            int n = 400_000;
            long a0 = tmx.getThreadAllocatedBytes(id);
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) {
                rec.invokeExact(2, i, i, i, i, i);
            }
            long t1 = System.nanoTime();
            long a1 = tmx.getThreadAllocatedBytes(id);
            c.check("0 bytes allocated per recorded event", a1 - a0 <= 512, (a1 - a0) + " bytes for " + n + " events");
            double ns = (t1 - t0) / (double) n;
            c.note(String.format("per event %.1f ns, allocation %d bytes over %d events", ns, a1 - a0, n));
            c.check("an event costs under 300 ns", ns < 300, ns + " ns");
            int ticks = 20000;
            long b0 = tmx.getThreadAllocatedBytes(id);
            long u0 = System.nanoTime();
            for (int i = 0; i < ticks; i++) {
                tick.invokeExact(mc);
            }
            long u1 = System.nanoTime();
            long b1 = tmx.getThreadAllocatedBytes(id);
            double us = (u1 - u0) / 1000.0 / ticks;
            c.note(String.format("per tick %.2f us, allocation %d bytes over %d ticks (player %s, world %s)", us, b1 - b0, ticks,
                    mc.player != null, mc.level != null));
            c.check("0 bytes allocated per tick", b1 - b0 <= 2048, (b1 - b0) + " bytes for " + ticks + " ticks");
            c.check("the tick sampler costs under 20 us", us < 20, us + " us");

            // heap at the cap: the ring, its texts and the mod log full
            Mod.staticCall("util.SessionLogTap", "clear");
            Mod.call(cfg(), "setRecordEvents", false);
            System.gc();
            System.gc();
            long h0 = used();
            Mod.call(cfg(), "setRecordEvents", true);
            int cap = (Integer) Mod.field(RING, "CAP");
            for (int i = 0; i < cap + 10; i++) {
                rec.invokeExact(2, i, i, i, i, i);
            }
            String text = "x".repeat(200);
            for (int i = 0; i < 5000; i++) {
                Mod.staticCall(RING, "state", "Heap", text + i);
            }
            String line = "y".repeat(800);
            for (int i = 0; i < 20000; i++) {
                Mod.staticCall("util.SessionLogTap", "record", "killer560smod-heap", "INFO", line + i, null);
            }
            System.gc();
            System.gc();
            long h1 = used();
            int kept = ((java.util.List<?>) Mod.staticCall("util.SessionLogTap", "snapshot")).size();
            double mb = (h1 - h0) / 1048576.0;
            c.note(String.format("heap at the cap: %.1f MB (ring + texts + %d mod log lines)", mb, kept));
            c.check("the full recorder and mod log stay under 16 MB of heap", mb < 16.0, mb + " MB");
            Mod.staticCall("util.SessionLogTap", "clear");
        } finally {
            Mod.call(cfg(), "setRecordEvents", was);
        }
    }

    private static long used() {
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }
}
