package dev.testkit.gametest;

import dev.testkit.gametest.coop.FakeGateway;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 1228-phone-dip (mod phone-recover-1228): the picture on a phone whose signal is weak or drops for a moment. The stand-in router carries every
 * packet both ways at a set speed, with the delay and the loss a full line has; the game turns, so that there is always much to send.
 * 1229-phone-h265: H.265 where both ends have it; 1229-phone-h264: a phone without it still gets its picture.
 * 1229-phone-size: a weak line gets fewer pictures a second, not a tiny one.
 * 1229-phone-late: a line that stands for a moment now and then does not make the phone show every picture later.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PhoneDipTests implements FabricClientGameTest {

    private static final String DIP = "1228-phone-dip", LATE = "1229-phone-late", H265 = "1229-phone-h265", H264 = "1229-phone-h264", SIZE = "1229-phone-size", TEST = "killer560.phoneport.gateway";
    private static final List<String> ALL = List.of(DIP, LATE, H265, H264, SIZE);
    private static String NAME = DIP;

    private ClientGameTestContext ctx;
    private FakeGateway gw;
    private Object line;
    private PhoneBrowser phone;

    /** One second of the picture. */
    private record Second(int air, int w, int h, double fps, double sent, double room, double trip, double lost, double qp, double target, String by, double took) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "air %d: %dx%d %.0f fps, sent %.0f, room %.0f, trip %.0f ms, lost %.1f%%, qp %.0f, target %.0f, by %s, looked at for %.1f s", air, w, h, fps, sent, room, trip, lost, qp, target, by, took);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Throwable red = null;
        for (String name : ALL) {
            NAME = name;
            try {
                one(ctx);
            } catch (Throwable t) {
                // The others still run.
                if (red == null) red = t;
            }
        }
        if (red instanceof Error e) throw e;
        if (red != null) throw new AssertionError(red);
    }

    private void one(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        if (!Mod.has("phonelink.PhoneQuality") || !PhoneBrowser.here()) {
            Scenario.skipped(NAME, "needs a jar that measures the picture, and Chrome");
            return;
        }
        this.ctx = ctx;
        Scenario.run(ctx, NAME, (server, s) -> InvWalkCampaignTests.arena(server, -11800, -9000), (server, s) -> {
            try {
                gw = new FakeGateway();
                InetAddress lan;
                try (DatagramSocket d = new DatagramSocket()) {
                    d.connect(InetAddress.getByName("192.0.2.1"), 9);
                    lan = d.getLocalAddress();
                }
                FakeGateway.externalIp = lan.getHostAddress();
                gw.forward = lan;
                System.setProperty(TEST, "127.0.0.1:" + gw.ssdpPort());
                ctx.runOnClient(mc -> {
                    Mod.set(PhoneKit.CFG, "setPlay", true);
                    Mod.set(PhoneKit.CFG, "setPort", true);
                });
                ctx.getInput().resizeWindow(1280, 720);
                try (PhoneBrowser b = new PhoneBrowser(PhoneKit.attach(ctx, false, false))) {
                    phone = b;
                    // Only the way through the router, so that all of it goes over the air.
                    b.offer = t -> {
                        offered = t;
                        String way = t.replaceAll("(?m)^a=candidate:(?!560 ).*\\R", "");
                        return H264.equals(NAME) ? without(way, "H265") : way;
                    };
                    b.answer = t -> t.replaceAll("(?m)^a=candidate:.*\\R", "");
                    gw.air = 6000;
                    String no = b.connect(ctx, 6000);
                    check(no == null, "the line is up: " + no);
                    b.say(ctx, PhoneKit.body("view", "on", true, "fps", 60));
                    for (int i = 0; i < 200 && Mod.field("phonelink.PhoneDirect", "viewer") == null; i++) ctx.waitTick();
                    line = Mod.field(Mod.field("phonelink.PhoneDirect", "viewer"), "line");
                    switch (NAME) {
                        case LATE -> late();
                        case SIZE -> size();
                        case H265 -> sentAs("H265");
                        case H264 -> sentAs("H264");
                        default -> judge();
                    }
                }
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            } finally {
                FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
                ctx.getInput().resizeWindow(854, 480);
                PhoneKit.clean(ctx);
                ctx.runOnClient(mc -> {
                    Mod.set(PhoneKit.CFG, "setPlay", false);
                    Mod.set(PhoneKit.CFG, "setPort", false);
                });
                for (int i = 0; i < 400 && Mod.field("phonelink.PhonePort", "open") != null; i++) ctx.waitTick();
                System.clearProperty(TEST);
                if (gw != null) gw.stop();
            }
        });
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("[" + NAME + "] " + what);
        System.out.println("[" + NAME + "] ok: " + what);
    }

    private String offered = "";

    /** The offer as it is for a phone that does not know this codec. */
    private static String without(String sdp, String codec) {
        List<String> gone = new ArrayList<>();
        java.util.regex.Pattern.compile("a=rtpmap:(\\d+) " + codec + "/").matcher(sdp).results().forEach(m -> gone.add(m.group(1)));
        // The resends of a codec go with it.
        for (String n : List.copyOf(gone)) java.util.regex.Pattern.compile("a=fmtp:(\\d+) apt=" + n + "\\b").matcher(sdp).results().forEach(m -> gone.add(m.group(1)));
        for (String n : gone) sdp = sdp.replaceAll("(?m)^a=(rtpmap|fmtp|rtcp-fb):" + n + " .*\\R", "").replaceAll("(?m)^(m=video .*?) " + n + "(?= |\\r|$)", "$1");
        return sdp;
    }

    private void sentAs(String codec) {
        check(offered.contains(" H264/90000") && offered.contains(" VP8/90000"), "every phone finds a codec it has in the offer");
        // Weak enough that the two differ, and enough for the full size.
        List<Second> all = run("walk", 1500, 20), steady = all.subList(8, 20);
        summary("sent as " + codec, steady);
        String s = phone.js(ctx, "await stats()", 400);
        System.out.println("[" + NAME + "] FACT the phone: " + s);
        var o = com.google.gson.JsonParser.parseString(s).getAsJsonObject();
        check(("video/" + codec).equals(o.has("codec") ? o.get("codec").getAsString() : ""), "the phone gets " + codec + ": " + o.get("codec"));
        check(mean(steady, Second::fps) >= 40 && o.get("frames").getAsInt() >= 400, "and shows it: " + o.get("frames"));
    }

    private void size() {
        run("start", 6000, 10);
        for (int weak : new int[]{700, 450}) {
            List<Second> steady = run("weak", weak, 25).subList(10, 25);
            summary("steady " + weak, steady);
            check(mean(steady, Second::h) >= 600, "at " + weak + " kbit/s the picture stays large: " + Math.round(mean(steady, Second::h)) + " lines");
            check(mean(steady, Second::fps) >= 25 && mean(steady, Second::trip) < 150 && mean(steady, Second::lost) < 1, "and moves, with no queue");
        }
        List<Second> good = run("good again", 6000, 20);
        moves(good);
        List<Second> last = good.subList(10, 20);
        summary("good", last);
        check(mean(last, Second::h) == 720 && mean(last, Second::fps) >= 50, "a good line has it all: 720 lines, 60 a second");
    }

    private void late() {
        run("start", 6000, 10);
        for (int i = 0; i < 10; i++) {
            gw.stand(180);
            run("standing now and then", 6000, 1);
        }
        double[] a = held();
        List<Second> all = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            gw.stand(180);
            all.addAll(run("measured", 6000, 1));
        }
        double[] b = held();
        double ms = (b[0] - a[0]) * 1000 / (b[1] - a[1]);
        System.out.println(String.format(Locale.ROOT, "[%s] FACT the phone holds a picture back for %.0f ms, %.0f pictures in 10 s", NAME, ms, b[1] - a[1]));
        check(b[1] - a[1] >= 300 && mean(all, Second::fps) >= 40, "pictures arrive: " + (b[1] - a[1]));
        check(ms < 60, "the phone shows a picture when it has it, not " + Math.round(ms) + " ms later");
    }

    /** Seconds the phone held its pictures back in all, and how many it let go. */
    private double[] held() {
        String s = String.valueOf(phone.js(ctx, "[...(await pc.getStats()).values()].filter(o=>o.type=='inbound-rtp'&&o.kind=='video').map(o=>o.jitterBufferDelay+' '+o.jitterBufferEmittedCount)[0]", 400));
        return java.util.Arrays.stream(s.split(" ")).mapToDouble(Double::parseDouble).toArray();
    }

    private void judge() {
        run("start", 6000, 25);
        // Only for a comparison by hand: which one starts with a good line, a jar without the fix stays small after the first.
        String only = System.getenv("KM_DIP_ONLY");
        for (int weak : only != null ? java.util.Arrays.stream(only.split("-")).mapToInt(Integer::parseInt).toArray() : new int[]{1500, 500, 250}) {
            List<Second> all = run("weak", weak, 25);
            summary("first 10 s of " + weak, all.subList(0, 10));
            List<Second> steady = all.subList(10, 25);
            summary("steady " + weak, steady);
            List<Second> rest = run("rest", 6000, 25);
            int full = full(rest);
            System.out.println("[" + NAME + "] FACT after 25 s of " + weak + ": full size again after " + full + " s");
            if (only != null) continue;
            moves(rest);
            moves(steady);
            check(full <= 8, "full size soon after 25 s of " + weak + " kbit/s: " + full + " s");
            // Under what 60 full pictures need, half as many go out instead of small ones.
            check(mean(steady, Second::fps) >= (weak < 1500 && Mod.has("phonelink.PhoneShape") ? 25 : 50) && mean(steady, Second::lost) < 1 && mean(steady, Second::trip) < 150, "it still moves at " + weak + " kbit/s, with next to nothing lost and no queue");
        }
        if (only != null) return;
        for (int round = 0; round < 3; round++) {
            run("dip", 500, 5);
            List<Second> after = run("after", 6000, 25);
            int full = full(after);
            System.out.println("[" + NAME + "] FACT dip " + round + ": full size again after " + full + " s");
            moves(after);
            check(full <= 7, "full size soon after a dip: " + full + " s");
        }
        nearNothing();
    }

    /** With an estimate under the library's lowest speed a look still asks for limits it takes. */
    private void nearNothing() {
        Object room;
        try {
            var make = Mod.cls("phonelink.PhoneRoom").getDeclaredConstructor(double.class);
            make.setAccessible(true);
            room = make.newInstance(6000.0);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        double first = (Double) Mod.call(room, "look", 60.0, 1000L), none = (Double) Mod.call(room, "look", 60.0, 1500L), next = (Double) Mod.call(room, "look", 60.0, 2500L);
        check(first == 180 && none == 0 && next == 120, "looks from 60 kbit/s: " + first + ", " + none + ", " + next);
        for (double more : new double[]{first, next}) {
            int[] l = (int[]) Mod.call(line, "limits", 60_000, (int) (more * 1000));
            check(l[0] > 150_000 && l[1] > l[0], "limits from 60 to " + more + " kbit/s: " + l[0] + ", " + l[1]);
            Mod.call(line, "seek", 60_000, (int) (more * 1000));
        }
        run("after looks from 60", 6000, 5);
        check(run("and then", 6000, 10).stream().anyMatch(x -> x.room > 1000), "the looks go on after that");
    }

    /** How many seconds passed before one with the full size. */
    private static int full(List<Second> all) {
        int full = 0;
        while (full < all.size() && all.get(full).w < 1280) full++;
        return full;
    }

    private static void moves(List<Second> all) {
        // A second that took far longer was the whole game standing, not its picture.
        Second worst = all.stream().filter(x -> x.took < 1.5).min(java.util.Comparator.comparingDouble(Second::fps)).orElseThrow();
        check(worst.fps >= 20, "the picture never stands: " + worst);
    }

    private static double mean(List<Second> l, java.util.function.ToDoubleFunction<Second> of) { return l.stream().mapToDouble(of).average().orElse(0); }

    private static void summary(String what, List<Second> l) {
        System.out.println(String.format(Locale.ROOT, "[%s] FACT %s: %.0f fps, sent %.0f, lost %.2f%%, trip %.0f ms, qp %.0f, %.0f lines high", NAME, what, mean(l, Second::fps), mean(l, Second::sent),
                mean(l, Second::lost), mean(l, Second::trip), mean(l, Second::qp), mean(l, Second::h)));
    }

    private List<Second> run(String what, int air, int seconds) {
        gw.air = air;
        List<Second> out = new ArrayList<>();
        Map<?, ?> a = numbers();
        int c = gw.carried.get(), o = gw.lost.get();
        long t = System.nanoTime();
        for (int i = 0; i < seconds; i++) {
            long end = t + 1_000_000_000L;
            while (System.nanoTime() < end) {
                ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3));
                ctx.waitTick();
            }
            Map<?, ?> b = numbers();
            long now = System.nanoTime();
            double s = (now - t) / 1e9, frames = n(b, "framesEncoded") - n(a, "framesEncoded");
            int c2 = gw.carried.get(), o2 = gw.lost.get();
            Second one = new Second(air, (int) n(b, "frameWidth"), (int) n(b, "frameHeight"), frames / s, (n(b, "bytesSent") - n(a, "bytesSent")) * 8 / 1000 / s, n(b, "availableOutgoingBitrate") / 1000,
                    n(b, "currentRoundTripTime") * 1000, 100.0 * (o2 - o) / Math.max(1, c2 - c), frames == 0 ? 0 : (n(b, "qpSum") - n(a, "qpSum")) / frames,
                    n(b, "targetBitrate") / 1000, String.valueOf(b.get("encoderImplementation")), s);
            System.out.println("[" + NAME + "] " + what + " " + (i + 1) + " s, " + one + ", " + b.get("qualityLimitationReason"));
            out.add(one);
            a = b;
            c = c2;
            o = o2;
            t = now;
        }
        return out;
    }

    private static double n(Map<?, ?> m, String k) { return m.get(k) instanceof Number x ? x.doubleValue() : 0; }

    private Map<?, ?> numbers() {
        CompletableFuture<Map<?, ?>> got = new CompletableFuture<>();
        Mod.call(line, "numbers", (java.util.function.Consumer<Map<?, ?>>) got::complete);
        for (int i = 0; i < 2000 && !got.isDone(); i++) ctx.waitTick();
        return got.getNow(Map.of());
    }
}
