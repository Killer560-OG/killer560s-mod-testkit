package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.coop.FakeGateway;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.FrameClock;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/**
 * 1228-phone-port (mod phone-port-1228, Open a Router Port) against a stand-in router, never the real one: nothing is asked for with the switch
 * off or before a phone connects; exactly one UDP port of two minutes to this PC; a phone behind a strict network gets in through it and only
 * so; strangers get silence and change nothing, in a flood too; every way the line ends closes it; a router that is unclear, full, permanent
 * or behind another one is left alone; another device's port is never touched; what a crash left goes; no address in the log.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PhonePortTests implements FabricClientGameTest {

    private static final String NAME = "1228-phone-port", PORT = "phonelink.PhonePort", CFG = PhoneKit.CFG, TEST = "killer560.phoneport.gateway";
    private static final Path LOG = Path.of("logs/latest.log");

    private ClientGameTestContext ctx;
    private FakeGateway gw;
    private InetAddress lan;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        if (!Mod.has(PORT) || !PhoneBrowser.here()) {
            Scenario.skipped(NAME, "needs a jar with the router port, and Chrome");
            return;
        }
        this.ctx = ctx;
        try {
            gw = new FakeGateway();
            try (DatagramSocket s = new DatagramSocket()) {
                s.connect(InetAddress.getByName("192.0.2.1"), 9);
                lan = s.getLocalAddress();
            }
            System.setProperty(TEST, "127.0.0.1:" + gw.ssdpPort());
            set("setPlay", true);
            offAndIdle();
            careful();
            routers();
            FakeGateway.externalIp = lan.getHostAddress();
            gw.forward = lan;
            strict();
            endings();
            failed();
            log();
            dev.testkit.harness.Report.caseFinished(NAME, "PASS", "n/a (no server)", "25 rows of odd routers and endings, a strict phone network, strangers and a flood", java.util.List.of(), java.util.List.of());
            System.out.println("[" + NAME + "] PASS");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
            PhoneKit.clean(ctx);
            set("setPlay", false);
            set("setPort", false);
            waitFor(() -> open() == null, 200);
            System.clearProperty(TEST);
            if (gw != null) gw.stop();
        }
    }

    private void set(String what, boolean on) { ctx.runOnClient(mc -> Mod.set(CFG, what, on)); }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("[" + NAME + "] " + what);
        System.out.println("[" + NAME + "] ok: " + (what.length() > 200 ? what.substring(0, 200) : what));
    }

    private boolean waitFor(BooleanSupplier b, int ticks) { return PhoneKit.waitFor(ctx, b, ticks); }

    /** The client may tick far faster than 20 a second here. */
    private boolean within(BooleanSupplier b, int ms) {
        long end = System.currentTimeMillis() + ms;
        while (!b.getAsBoolean() && System.currentTimeMillis() < end) ctx.waitTick();
        return b.getAsBoolean();
    }

    private void pause(int ms) { within(() -> false, ms); }

    private static Object open() { return Mod.field(PORT, "open"); }

    /** One phone's whole try. */
    private final class Line implements AutoCloseable {
        private final PhoneKit phone = PhoneKit.attach(ctx, false, false);
        private final PhoneBrowser b = new PhoneBrowser(phone);

        private Line() throws java.io.IOException { }

        private String connect() { return b.connect(ctx, 6000); }

        /** The phone knows only the router's address, the PC none of the phone's. */
        private Line strictly() {
            b.offer = s -> s.replaceAll("(?m)^a=candidate:(?!560 ).*\\R", "");
            b.answer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            return this;
        }

        @Override
        public void close() {
            b.close();
            PhoneKit.clean(ctx);
        }
    }

    private void offAndIdle() throws java.io.IOException {
        set("setPort", true);
        pause(3000);
        check(gw.searches.get() == 0 && open() == null, "switch on, no phone: the router hears nothing");
        set("setPort", false);
        try (Line l = new Line()) {
            String no = l.connect();
            check(no == null, "switch off: the line as before: " + no);
            check(gw.searches.get() == 0 && gw.actions().isEmpty(), "switch off: the router hears nothing");
        }
        set("setPort", true);
    }

    /** Asks for a port alone, and what the mod says of it. */
    private String ask() {
        Object p = Mod.staticCall(PORT, "ask");
        check(p != null, "a port is asked for");
        within(((CompletableFuture<?>) Mod.field(p, "ready"))::isDone, 15_000);
        String s = (String) Mod.call(p, "state");
        if (!s.equals("open")) check(within(() -> open() == null, 5000), "let go of after: " + s);
        return s;
    }

    private void letGo() {
        Mod.staticCall(PORT, "closeAny");
        check(within(() -> open() == null, 8000), "let go of");
    }

    private void routers() throws java.io.IOException {
        String s = ask();
        check(s.equals("open") && gw.holes.size() == 1, "an ordinary router: " + s);
        var e = gw.holes.entrySet().iterator().next();
        long left = (e.getValue().until() - System.currentTimeMillis()) / 1000;
        check(e.getKey() >= 30_000 && e.getValue().client().equals(lan.getHostAddress()) && left > 100 && left <= 120, "one high port, to this PC only, for " + left + " s");
        check(Mod.staticCall(PORT, "ask") == null, "a second one is not given");
        long until = e.getValue().until();
        pause(1500);
        renew();
        check(gw.holes.size() == 1 && gw.holes.get(e.getKey()).until() > until, "renewed, the same port");
        int before = gw.holes.size();
        letGo();
        check(before == 1 && gw.holes.isEmpty() && gw.actions().stream().noneMatch(a -> a.contains("Any") || a.contains("Range")), "closed");

        ask();
        int port = gw.holes.keySet().iterator().next();
        gw.holes.put(port, new FakeGateway.Hole("192.168.77.8", 4445, "taken over", 0));
        renew();
        check(within(() -> open() == null, 5000) && gw.holes.get(port).name().equals("taken over"), "another device took it over: left alone");
        gw.holes.clear();

        ask();
        port = gw.holes.keySet().iterator().next();
        gw.holes.put(port, new FakeGateway.Hole("192.168.77.8", 4445, "taken over", 0));
        letGo();
        check(gw.holes.get(port).name().equals("taken over"), "the same at the end: not deleted");
        gw.holes.clear();

        gw.taken = 2;
        s = ask();
        check(s.equals("open") && gw.holes.values().stream().filter(h -> h.client().equals("192.168.77.7")).count() == 2 && gw.holes.size() == 3, "two taken ports passed over: " + s);
        letGo();
        check(gw.holes.size() == 2, "the others' stay");
        gw.holes.clear();
        gw.taken = 9;
        s = ask();
        check(!s.equals("open") && gw.holes.size() == 4 && gw.holes.values().stream().noneMatch(h -> h.client().equals(lan.getHostAddress())), "all taken: " + s);
        check(s.contains("taken"), "and says so");
        gw.taken = 0;
        gw.holes.clear();

        gw.permanentOnly = true;
        s = ask();
        check(s.contains("for good") && gw.holes.isEmpty(), "permanent only: " + s);
        gw.permanentOnly = false;
        gw.noLease = true;
        s = ask();
        check(s.contains("for good") && gw.holes.isEmpty(), "permanent in secret: " + s);
        gw.noLease = false;
        gw.vague = true;
        s = ask();
        check(!s.equals("open") && gw.holes.isEmpty(), "unclear about taken ports: " + s);
        gw.vague = false;
        gw.refuse = true;
        s = ask();
        check(s.startsWith("it refused") && gw.holes.isEmpty(), "refused: " + s);
        gw.refuse = false;
        FakeGateway.externalIp = "100.64.1.1";
        s = ask();
        check(s.contains("behind another") && gw.holes.isEmpty(), "behind a provider's own network: " + s);
        FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;

        // The search answer or the control address names another machine, or a page that sends on.
        int calls = gw.actions().size();
        for (String to : new String[]{gw.page("localhost", "/desc.xml"), "http://192.0.2.7:80/desc.xml", gw.page("127.0.0.1", "/moved?" + gw.page("127.0.0.1", "/desc.xml"))}) {
            gw.location = to;
            check(!ask().equals("open"), "not followed: " + to.replaceAll("\\d{4,}", "N"));
        }
        gw.location = null;
        gw.control = gw.page("localhost", "/ctl");
        check(!ask().equals("open") && gw.actions().size() == calls, "a control address elsewhere: nothing sent");
        gw.control = null;

        gw.elsewhere = true;
        check(!ask().equals("open") && gw.actions().size() == calls, "a search answer from another address: not heard");
        gw.elsewhere = false;
        for (String page : new String[]{"/huge", "/xxe", "/drip"}) {
            gw.location = gw.page("127.0.0.1", page);
            long t = System.currentTimeMillis();
            s = ask();
            t = System.currentTimeMillis() - t;
            check(!s.equals("open") && t < 10_000 && gw.actions().size() == calls, page + ": let go of after " + t + " ms: " + s);
        }
        check(gw.secrets == 0 && gw.huge < 20_000, "no outside entity fetched, " + gw.huge + " KB of 200,000 taken");
        gw.location = null;
        crash();

        // What looks like ours and is not.
        ask();
        port = gw.holes.keySet().iterator().next();
        FakeGateway.Hole h = gw.holes.get(port);
        letGo();
        gw.holes.put(port, h);
        gw.holes.put(port + 1, new FakeGateway.Hole(h.client(), h.inside(), "something else", 0));
        Path dir = ((Path) Mod.staticCall(PhoneKit.STORE, "library")).getParent();
        Path dead = dir.resolve("port-999999-1-" + port + ".txt"), other = dir.resolve("port-999998-1-" + (port + 1) + ".txt");
        Files.createDirectories(dir);
        Files.writeString(dead, port + " " + h.inside() + " " + h.client() + " " + h.name());
        Files.writeString(other, (port + 1) + " " + h.inside() + " " + h.client() + " " + h.name());
        Mod.staticCall(PORT, "sweep");
        check(within(() -> !Files.exists(dead) && !Files.exists(other), 12_000) && !gw.holes.containsKey(port), "a crashed game's port is closed");
        check(gw.holes.containsKey(port + 1), "one that only looks like it stays");
        gw.holes.clear();
        check(within(() -> noted() == 0, 40_000), "no note is left");
        int heard = gw.searches.get();
        Mod.staticCall(PORT, "sweep");
        pause(1000);
        check(gw.searches.get() == heard, "nothing left: the router is not asked");
    }

    /** The renewal, as if the phone had just come in by the port. */
    private void renew() {
        Object g = Mod.field(open(), "guard");
        try {
            Mod.setField(g, "heardAt", System.currentTimeMillis());
        } catch (AssertionError e) {
            // a jar before the port was tied to the phone
        }
        Mod.call(open(), "renew");
    }

    private static Path notes() { return ((Path) Mod.staticCall(PhoneKit.STORE, "library")).getParent(); }

    private static long noted() {
        try (var all = Files.list(notes())) {
            return all.filter(f -> f.getFileName().toString().matches("port-.*\\.txt")).count();
        } catch (java.io.IOException e) {
            return 0;
        }
    }

    private boolean nothingLeft(int ms) { return within(() -> gw.holes.isEmpty() && noted() == 0 && open() == null, ms); }

    private interface Row { void run() throws Exception; }

    private final java.util.List<String> bad = new java.util.ArrayList<>();

    /** One way a router or a game misbehaves; the others are tried whatever comes of it. */
    private void row(String what, Row r) {
        try {
            r.run();
            System.out.println("[" + NAME + "] row ok: " + what);
        } catch (Exception | AssertionError e) {
            bad.add(what);
            System.out.println("[" + NAME + "] row FAILED: " + what + ": " + e.getMessage() + "; open " + gw.holes + ", notes " + noted());
        } finally {
            gw.noLease = gw.hide = gw.refuse = gw.silent = gw.eero = gw.stuck = gw.mute = gw.permanentOnly = false;
            gw.taken = 0;
            gw.cut = gw.least = gw.slowAdd = gw.slowDelete = 0;
            gw.words = "";
            gw.ahead = 0;
            Mod.staticCall(PORT, "closeAny");
            within(() -> open() == null, 20_000);
            gw.holes.clear();
            try (var all = Files.list(notes())) {
                for (Path f : all.filter(f -> f.getFileName().toString().matches("port-.*\\.txt")).toList()) Files.deleteIfExists(f);
            } catch (java.io.IOException e) {
                // the next row says so
            }
        }
    }

    private void eero(String what, Row r) {
        row("eero: " + what, () -> {
            gw.eero = true;
            r.run();
        });
    }

    /** Another game with a port half asked for: ended in good order, or killed. */
    private void halfway(boolean kill) throws Exception {
        gw.slowAdd = 2500;
        long before = gw.actions().stream().filter(a -> a.startsWith("AddPortMapping")).count();
        Process p = PortCrashChild.start(System.getProperty(TEST), (Path) Mod.staticCall("shared.SharedRecords", "root"));
        try {
            check(within(() -> gw.actions().stream().filter(a -> a.startsWith("AddPortMapping")).count() > before, 30_000) && gw.holes.isEmpty(), "asked for, not open yet");
            if (kill) p.destroyForcibly();
            else {
                p.getOutputStream().write(10);
                p.getOutputStream().flush();
            }
            check(within(() -> !p.isAlive(), 15_000), "the other game is gone");
            pause(3000);
            if (kill) {
                check(gw.holes.size() == 1 && noted() == 1, "the port opened after its game died, and the note tells of it");
                Mod.staticCall(PORT, "sweep");
            }
            check(nothingLeft(10_000), "no port and no note stay");
        } finally {
            p.destroyForcibly();
        }
    }

    /** Routers that answer oddly, late or not at all, and endings at the worst moment. */
    private void careful() {
        for (boolean ignores : new boolean[]{false, true}) {
            for (String how : new String[]{"cuts the description", "tells no lease time", "gives an hour at least"}) {
                row("a router that " + how + (ignores ? " and ignores leases" : ""), () -> {
                    gw.noLease = ignores;
                    if (how.startsWith("cuts")) gw.cut = 12;
                    else if (how.startsWith("tells")) gw.hide = true;
                    else gw.least = 3600;
                    String s = ask();
                    if (gw.cut > 0 && !ignores) {
                        check(s.equals("open") && gw.holes.size() == 1, "used all the same: " + s);
                        renew();
                        check(open() != null && gw.holes.size() == 1, "and renewed");
                        letGo();
                        check(nothingLeft(5000), "and closed");
                        return;
                    }
                    check(nothingLeft(5000), "taken away at once: " + s);
                    check(s.contains(gw.hide ? "does not say when" : ignores ? "for good" : "too long"), "it says why: " + s);
                    check(("not used, " + s).equals(Mod.staticCall(PhoneKit.APP, "routerPort")), "the card says it too");
                });
            }
        }
        row("a renewal that comes back an hour long", () -> {
            check(ask().equals("open"), "open first");
            gw.least = 3600;
            renew();
            check(nothingLeft(5000), "closed");
        });
        row("the game closed while the router is still opening", () -> halfway(false));
        row("the game killed while the router is still opening", () -> halfway(true));
        row("switched off while the router is still opening", () -> {
            gw.slowAdd = 2500;
            Mod.staticCall(PORT, "ask");
            check(within(() -> noted() == 1, 5000), "noted before it is open");
            pause(500);
            Mod.staticCall(PORT, "closeAny");
            pause(3000);
            check(nothingLeft(10_000), "no port and no note stay");
        });
        row("a router that opens it long after it was given up", () -> {
            gw.slowAdd = 14_000;
            String s = ask();
            check(!s.equals("open") && noted() == 1, "given up, the note stays: " + s);
            check(within(() -> !gw.holes.isEmpty(), 15_000), "it opens after all");
            check(nothingLeft(40_000), "and is closed");
        });
        row("the filter died", () -> {
            check(ask().equals("open"), "open first");
            Mod.call(Mod.field(open(), "guard"), "close");
            Mod.call(open(), "renew");
            check(nothingLeft(5000), "not renewed, closed");
        });
        row("a phone that never comes in by it", () -> {
            check(ask().equals("open"), "open first");
            Mod.call(open(), "renew");
            check(nothingLeft(5000), "not renewed, closed");
        });
        row("the router does not answer at the next start", () -> {
            int port = 31_234;
            gw.holes.put(port, new FakeGateway.Hole(lan.getHostAddress(), 4446, "killer560smod phone 01020304", 0));
            Path f = notes().resolve("port-999997-1-" + port + ".txt"), old = notes().resolve("port-999996-1-31235.txt");
            Files.writeString(f, port + " 4446 " + lan.getHostAddress() + " killer560smod phone 01020304");
            Files.writeString(old, "31235 4446 " + lan.getHostAddress() + " killer560smod phone 01020304");
            Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() - 48 * 3_600_000L));
            gw.silent = true;
            Mod.staticCall(PORT, "sweep");
            check(within(() -> !Files.exists(old), 14_000), "a note two days old goes");
            pause(4000);
            check(Files.exists(f) && gw.holes.size() == 1, "the other stays");
            gw.silent = false;
            check(nothingLeft(30_000), "and is settled once the router answers");
        });
        row("the phone tries again while a slow router still closes", () -> {
            check(ask().equals("open"), "open first");
            gw.slowDelete = 1500;
            Mod.staticCall(PORT, "closeAny");
            check(ask().equals("open") && gw.holes.size() == 1, "the second try has its own port");
            letGo();
            check(nothingLeft(8000), "closed");
        });
        row("a refusal with an address in its words", () -> {
            gw.refuse = true;
            gw.words = " for " + FakeGateway.EXTERNAL_IP;
            String s = ask();
            check(s.equals("it refused (error 718)"), "the number alone: " + s);
        });
        eero("a free port, and its whole life", () -> {
            String s = ask();
            check(s.equals("open") && gw.holes.size() == 1, "open: " + s);
            renew();
            check(open() != null && gw.holes.size() == 1, "renewed");
            letGo();
            check(nothingLeft(5000), "closed, no port and no note stay");
        });
        eero("a lease that counts down", () -> {
            check(ask().equals("open"), "open first");
            int port = gw.holes.keySet().iterator().next();
            gw.ahead = 90_000;
            check(gw.hole(port) != null, "30 s left");
            renew();
            gw.ahead = 121_000;
            check(gw.hole(port) != null && open() != null, "renewed in time, open past the first end");
            gw.ahead = 0;
            letGo();
            check(nothingLeft(5000), "closed");
        });
        eero("a lease that reads 0", () -> {
            gw.noLease = true;
            String s = ask();
            check(s.contains("for good") && gw.actions().getLast().startsWith("GetSpecific"), "refused: " + s);
            check(nothingLeft(5000), "taken away again");
        });
        eero("a taken port", () -> {
            gw.taken = 1;
            String s = ask();
            check(s.equals("open") && gw.holes.size() == 2, "the next one: " + s);
            letGo();
            check(within(() -> gw.holes.size() == 1 && noted() == 0, 5000) && gw.holes.values().iterator().next().name().equals("someone else"), "the other's stays");
        });
        eero("a refusal", () -> {
            gw.refuse = true;
            long before = gw.actions().stream().filter(a -> a.startsWith("AddPortMapping")).count();
            String s = ask();
            check(s.equals("it refused (error 718)") && gw.actions().stream().filter(a -> a.startsWith("AddPortMapping")).count() == before + 4, "four ports tried: " + s);
            check(nothingLeft(5000), "no port and no note stay");
        });
        eero("only for good", () -> {
            gw.permanentOnly = true;
            String s = ask();
            check(s.contains("for good"), "refused: " + s);
            check(nothingLeft(5000), "no port and no note stay");
        });
        eero("a port it does not close", () -> {
            check(ask().equals("open"), "open first");
            gw.stuck = true;
            Mod.staticCall(PORT, "closeAny");
            check(within(() -> open() == null, 8000) && gw.holes.size() == 1 && noted() == 1, "not taken for closed: the note stays");
            gw.stuck = false;
            check(nothingLeft(40_000), "closed at the next look");
        });
        eero("a fault without a number to a port it opened", () -> {
            gw.mute = true;
            String s = ask();
            check(!s.equals("open"), "not used: " + s);
            check(nothingLeft(40_000), "taken away again");
        });
        row("a request held back for a minute", () -> {
            PhoneKit phone = PhoneKit.attach(ctx, false, false);
            try {
                int heard = gw.searches.get();
                JsonObject o = PhoneKit.body("rtc", "n", 1);
                o.addProperty("at", System.currentTimeMillis() - 60_000);
                phone.say(o);
                pause(4000);
                check(gw.searches.get() == heard && phone.find(r -> PhoneKit.is(r, "rtc")) == null && open() == null, "nothing is opened for it");
            } finally {
                PhoneKit.clean(ctx);
            }
        });
        if (!bad.isEmpty()) throw new AssertionError("[" + NAME + "] " + bad.size() + " rows failed: " + bad);
    }

    /** A game killed hard, twice: the next start closes the first one's port, the second one's lease runs out by itself. A third ends in good order. */
    private void crash() throws java.io.IOException {
        for (int round = 0; round < 3; round++) {
            Process p = PortCrashChild.start(System.getProperty(TEST), (Path) Mod.staticCall("shared.SharedRecords", "root"));
            try {
                var in = p.inputReader();
                String line;
                StringBuilder all = new StringBuilder();
                while ((line = in.readLine()) != null && !line.startsWith("PORT ")) all.append(line).append('\n');
                check("PORT open".equals(line), "another game opened its port: " + line + " " + all);
                int port = gw.holes.keySet().iterator().next();
                if (round == 2) {
                    p.getOutputStream().write(10);
                    p.getOutputStream().flush();
                    check(within(() -> !p.isAlive(), 15_000) && gw.holes.isEmpty(), "a game that is closed takes its port with it");
                    return;
                }
                p.destroyForcibly();
                check(within(() -> !p.isAlive(), 5000) && gw.hole(port) != null && gw.holes.size() == 1, "killed: the port is still open");
                if (round == 1) {
                    gw.ahead = 118_000;
                    check(gw.hole(port) != null, "still there just before the end of the lease");
                    gw.ahead = 121_000;
                    check(gw.hole(port) == null, "gone with the lease, nobody renewed it");
                }
                int heard = gw.searches.get();
                Mod.staticCall(PORT, "sweep");
                check(within(() -> gw.searches.get() > heard && gw.holes.isEmpty(), 10_000), round == 0 ? "the next start closed it" : "the next start finds nothing");
                pause(500);
                gw.ahead = 0;
            } finally {
                p.destroyForcibly();
            }
        }
    }

    private void strict() throws java.io.IOException {
        gw.passed.clear();
        try (Line l = new Line().strictly()) {
            String no = l.connect();
            check(no == null && gw.holes.size() == 1, "a strict phone network: up through the open port: " + no);
            l.b.say(ctx, PhoneKit.body("view", "on", true, "fps", 30));
            check(within(() -> Integer.parseInt(l.b.js(ctx, "frames", 200)) > 20, 15_000), "the picture runs through it");
            strangers(l);
            flood(l);
            int port = gw.holes.keySet().iterator().next();
            within(() -> adds(port) > 1, 50_000);
            check(adds(port) == 2 && gw.holes.size() == 1, "renewed by itself once a line stands longer than 45 s");
            l.b.js(ctx, "pc.close(),1", 200);
            check(within(() -> gw.holes.isEmpty() && open() == null, 40_000), "the phone goes: closed");
        }
    }

    private long adds(int port) { return gw.actions().stream().filter(("AddPortMapping " + port)::equals).count(); }

    private int answered(DatagramSocket s, InetSocketAddress to, byte[]... packets) throws java.io.IOException {
        int n = 0;
        for (byte[] p : packets) s.send(new DatagramPacket(p, p.length, to));
        s.setSoTimeout(300);
        byte[] buf = new byte[2048];
        try {
            while (true) {
                s.receive(new DatagramPacket(buf, buf.length));
                n++;
            }
        } catch (SocketTimeoutException e) {
            return n;
        }
    }

    /** A STUN connection check with this name, a proper fingerprint and a wrong signature. */
    private static byte[] stun(String user) {
        byte[] u = user.getBytes(StandardCharsets.UTF_8);
        int pad = (u.length + 3) / 4 * 4;
        ByteBuffer b = ByteBuffer.allocate(20 + 4 + pad + 24 + 8).putShort((short) 1).putShort((short) (4 + pad + 24 + 8)).putInt(0x2112A442).put(new byte[12]);
        b.putShort((short) 6).putShort((short) u.length).put(u).position(24 + pad);
        b.putShort((short) 8).putShort((short) 20).put(new byte[20]);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(b.array(), 0, b.position());
        return b.putShort((short) 0x8028).putShort((short) 4).putInt((int) crc.getValue() ^ 0x5354554e).array();
    }

    private static byte[] hello() {
        byte[] b = new byte[120];
        b[0] = 22;
        b[1] = (byte) 0xfe;
        b[2] = (byte) 0xfd;
        b[12] = 107;
        b[13] = 1;
        return b;
    }

    private long[] counts() { return (long[]) Mod.staticCall(PORT, "countsForTest"); }

    private String up(Line l) { return l.b.js(ctx, "pc.connectionState+chan.o.readyState", 200); }

    private void strangers(Line l) throws java.io.IOException {
        InetSocketAddress door = new InetSocketAddress(lan, gw.holes.values().iterator().next().inside());
        byte[] real = gw.passed.stream().filter(p -> p.length > 60 && p[0] == 0 && p[1] == 1).findFirst().orElseThrow(() -> new AssertionError("no check of the phone was seen"));
        int len = (real[22] & 255) << 8 | real[23] & 255;
        String name = new String(real, 24, len, StandardCharsets.UTF_8);
        byte[] bent = real.clone(), cut = Arrays.copyOf(real, real.length - 9), longer = real.clone();
        bent[bent.length - 12] ^= 1;
        longer[23] = (byte) 0xff;
        byte[] flipped = real.clone();
        flipped[21 + len + 3] ^= 0x40;
        Random r = new Random(5);
        byte[][] bad = new byte[400][];
        for (int i = 0; i < bad.length; i++) r.nextBytes(bad[i] = new byte[r.nextInt(1400)]);
        int[] input = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("phonelink.PhoneInput", "countsForTest"));
        long[] c0 = counts();
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
            int n = answered(s, door, stun("abcd:efgh"), stun(name), bent, cut, longer, flipped, hello(), new byte[0], new byte[]{0, 1}) + answered(s, door, bad);
            long[] c1 = counts();
            check(n == 0 && c1[0] - c0[0] >= 400, "strangers: " + n + " answers, " + (c1[0] - c0[0]) + " packets dropped");
            // The library itself, without the guard in front.
            String sdp = (String) Mod.field(Mod.field(link(), "direct"), "offer");
            var m = java.util.regex.Pattern.compile(" " + java.util.regex.Pattern.quote(lan.getHostAddress()) + " (\\d+) typ host").matcher(sdp);
            check(m.find(), "the library's own socket is known");
            System.out.println("[" + NAME + "] FACT the library alone answers a stranger's check " + answered(s, new InetSocketAddress(lan, Integer.parseInt(m.group(1))), stun("abcd:efgh"), stun(name)) + " time(s)");
        }
        // Someone on the way who copied a packet of the phone and sends it again, and his own handshake after it.
        try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
            for (int i = 0; i < 5; i++) s.send(new DatagramPacket(real, real.length, door));
            s.setSoTimeout(1500);
            byte[] buf = new byte[2048];
            int other = 0;
            long end = System.currentTimeMillis() + 3000;
            for (int i = 0; System.currentTimeMillis() < end; i++) {
                if (i % 5 == 0) s.send(new DatagramPacket(hello(), 120, door));
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                    if (buf[0] != 0 && buf[0] != 1) other++;
                } catch (SocketTimeoutException e) {
                    // silence
                }
            }
            check(other == 0, "a copied packet sent again: connection checks at most, " + other + " packets of the line itself");
        }
        int[] after = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("phonelink.PhoneInput", "countsForTest"));
        check(Arrays.equals(input, after) && "connectedopen".equals(up(l)), "nothing was pressed and the phone's line stands: " + up(l));
    }

    /** The mod's side of the one phone. */
    private static Object link() { return ((java.util.Map<?, ?>) Mod.field(PhoneKit.APP, "LINKS")).values().iterator().next(); }

    private void flood(Line l) throws java.io.IOException {
        InetSocketAddress door = new InetSocketAddress(lan, gw.holes.values().iterator().next().inside());
        ctx.runOnClient(mc -> {
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
        });
        int rounds = 7;
        double[][] ms = new double[2][rounds], tail = new double[2][rounds];
        long sent = 0;
        for (int r = 0; r < rounds * 2; r++) {
            int on = (r + r / 2) % 2;
            boolean[] stop = {false};
            long[] n = {0};
            Thread t = new Thread(() -> {
                try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(lan, 0))) {
                    byte[][] all = {stun("abcd:efgh"), hello(), new byte[300]};
                    long t0 = System.nanoTime();
                    while (!stop[0]) {
                        for (int i = 0; i < 50; i++) s.send(new DatagramPacket(all[i % 3], all[i % 3].length, door));
                        n[0] += 50;
                        // 20,000 a second: about 25 Mbit/s of small packets
                        while (!stop[0] && (System.nanoTime() - t0) / 50_000 < n[0]) Thread.onSpinWait();
                    }
                } catch (java.io.IOException e) {
                    // the count says so
                }
            }, "testkit-flood");
            t.setDaemon(true);
            if (on == 1) t.start();
            pause(300);
            long f0 = FrameClock.frameCount(), t0 = System.nanoTime();
            ctx.runOnClient(mc -> FrameClock.start(60_000));
            pause(2000);
            long frames = FrameClock.frameCount() - f0;
            double took = (System.nanoTime() - t0) / 1e6;
            long[] got = ctx.computeOnClient(mc -> {
                FrameClock.stop();
                return FrameClock.frameSamples();
            });
            stop[0] = true;
            sent += n[0];
            ms[on][r / 2] = took / Math.max(1, frames);
            tail[on][r / 2] = FrameClock.stats(got, got.length).p99();
        }
        for (double[][] v : new double[][][]{ms, tail}) for (double[] w : v) Arrays.sort(w);
        double a = ms[0][rounds / 2], b = ms[1][rounds / 2];
        String said = String.format(Locale.ROOT, "%d packets, %d dropped; %.3f ms a frame without, %.3f with (%+.1f%%); slowest hundredth %.2f and %.2f ms", sent, counts()[0], a, b, 100 * (b / a - 1),
                tail[0][rounds / 2], tail[1][rounds / 2]);
        check(sent > 100_000 && counts()[0] > sent / 2 && b < a * 1.1 + 0.05 && "connectedopen".equals(up(l)), "a flood while the phone watches: " + said);
        System.out.println("[" + NAME + "] FACT flood: " + said);
    }

    private void endings() throws java.io.IOException {
        String[] ways = {"setPort", "setPlay", "setEnabled", "unpair"};
        for (String way : ways) {
            try (Line l = new Line().strictly()) {
                String no = l.connect();
                check(no == null && gw.holes.size() == 1, way + ": up first: " + no);
                if (way.equals("unpair")) ctx.runOnClient(mc -> {
                    for (Object p : (java.util.List<?>) Mod.staticCall(PhoneKit.APP, "paired")) Mod.staticCall(PhoneKit.APP, "unpair", Mod.field(p, "id"));
                });
                else set(way, false);
                check(within(() -> gw.holes.isEmpty() && open() == null, 10_000), way + " ends it: closed");
            } finally {
                set("setPlay", true);
                set("setPort", true);
            }
        }
    }

    /** A try that must not come up, and what the phone is told; "" when its page sees the end itself. */
    private String hopeless(String what, java.util.function.UnaryOperator<Line> how) throws java.io.IOException {
        try (Line l = how.apply(new Line())) {
            String no = l.b.connect(ctx, 700);
            check(no != null, what + ": no line: " + no);
            JsonObject[] said = {null};
            check((what.equals(CERT) || within(() -> (said[0] = l.phone.find(o -> PhoneKit.is(o, "rtc") && o.has("code"))) != null, 45_000))
                    && within(() -> gw.holes.isEmpty() && open() == null, 10_000), what + ": closed, the phone is told " + said[0]);
            return said[0] == null ? "" : said[0].get("text").getAsString();
        }
    }

    private static final String CERT = "another certificate";

    private void failed() throws java.io.IOException {
        gw.passed.clear();
        hopeless("a phone that never comes", l -> {
            l.b.offer = l.b.answer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            return l;
        });
        check(gw.passed.isEmpty(), "nothing came through");
        // The game gives this one up first: the phone hears of it at once and does not wait for its own clock.
        String told = hopeless("an address nobody is at", l -> {
            l.b.offer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "");
            l.b.answer = s -> s.replaceAll("(?m)^a=candidate:.*\\R", "").replaceFirst("(?m)^(a=ice-ufrag)", "a=candidate:1 1 udp 2122260223 192.0.2.9 40000 typ host\r\n$1");
            return l;
        });
        check(told.contains("can't reach each other"), "told: " + told);
        // It has this session's password but not the key the phone named in the encrypted messages.
        hopeless(CERT, l -> {
            l.strictly();
            var strip = l.b.answer;
            l.b.answer = s -> strip.apply(s).replaceAll("(a=fingerprint:sha-256 )..:..", "$100:00");
            return l;
        });
        check(!gw.passed.isEmpty(), "it did knock: " + gw.passed.size() + " packets");
        set("setPort", false);
        told = hopeless("the same strict network with the switch off", Line::strictly);
        check(told.contains("Open a Router Port"), "it names the switch: " + told);
        set("setPort", true);
        gw.permanentOnly = true;
        told = hopeless("the same with a router that opens for good only", Line::strictly);
        check(told.contains("for good"), "it says why: " + told);
        gw.permanentOnly = false;
    }

    private void log() throws java.io.IOException {
        var lines = Files.readString(LOG, StandardCharsets.UTF_8).lines().filter(s -> s.contains("[PhoneApp]")).toList();
        var all = Files.readString(LOG, StandardCharsets.UTF_8).lines().filter(s -> !s.contains("[STDOUT]")).toList();
        check(all.size() > 200 && all.stream().noneMatch(s -> s.contains(FakeGateway.EXTERNAL_IP)), "the outside address is in none of " + all.size() + " lines of the whole log");
        check(lines.stream().noneMatch(s -> s.contains(lan.getHostAddress()) || s.contains(FakeGateway.EXTERNAL_IP) || s.contains("100.64.1.1")), "no address in " + lines.size() + " log lines");
        check(lines.stream().anyMatch(s -> s.contains("direct line try: up") && s.endsWith("router port: open")), "the try's line names the port");
        check(lines.stream().anyMatch(s -> s.contains("direct line try: no line (nodirect)") && s.matches(".*; tried.* host4>host4 \\d+x [1-9]\\d*/0/0.*")), "a failed try tells which ways were asked, and that nobody answered");
        check(lines.stream().anyMatch(s -> s.matches(".*direct line ended after \\d+ s; \\d+ s of picture: picture \\d+x\\d+ .*")), "a line about the picture at its end");
        for (String n : new String[]{"look: error 714 open: error 725", "open: error 718", "open: HTTP 200", "by us lease 0", "by us lease 35", "close: error 501"}) {
            check(lines.stream().anyMatch(s -> s.contains("router port") && s.contains(n)), "the router's own number is in the log: " + n);
        }
    }
}
