package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * A real browser as the phone's end of the Phone App's direct line (mod phone-play-1227): headless Chrome on this PC, told what to do
 * over a local HTTP server. The offer and the answer go through a {@link PhoneKit}, as they would through the relay.
 */
public final class PhoneBrowser implements AutoCloseable {

    private static final Path CHROME = Path.of("C:/Program Files/Google/Chrome/Application/chrome.exe");
    private final PhoneKit phone;
    private final HttpServer server;
    private final Process chrome;
    private final Path profile;
    private final BlockingQueue<String> orders = new LinkedBlockingQueue<>(), answers = new LinkedBlockingQueue<>();
    /** What the game said over the direct line. */
    public final List<JsonObject> got = new CopyOnWriteArrayList<>();
    private volatile boolean up;
    /** What the browser is told of the offer, and the game of the answer. */
    public java.util.function.UnaryOperator<String> offer = s -> s, answer = s -> s;

    public static boolean here() { return Files.isRegularFile(CHROME); }

    public PhoneBrowser(PhoneKit phone) throws IOException { this(phone, false); }

    /** @param blindable {@code window.blind=true} in the page then drops every picture before it is decoded: the cost without a phone on this PC */
    public PhoneBrowser(PhoneKit phone, boolean blindable) throws IOException {
        this.phone = phone;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "testkit-phonebrowser");
            t.setDaemon(true);
            return t;
        }));
        serve("/order", b -> {
            try {
                String o = orders.poll(2, TimeUnit.SECONDS);
                return o == null ? "" : o;
            } catch (InterruptedException e) {
                return "";
            }
        });
        serve("/answer", b -> {
            answers.add(b);
            return "";
        });
        serve("/up", b -> {
            up = true;
            return "";
        });
        serve("/got", b -> {
            got.add(JsonParser.parseString(b).getAsJsonObject());
            return "";
        });
        serve("/", b -> blindable ? PAGE.replace("new RTCPeerConnection()", "new RTCPeerConnection({encodedInsertableStreams:true})").replace("pc.ontrack=e=>{", "pc.ontrack=e=>{" + BLIND) : PAGE);
        server.start();
        profile = Files.createTempDirectory("k560-phone-");
        chrome = new ProcessBuilder(CHROME.toString(), "--headless=new", "--mute-audio", "--no-first-run", "--user-data-dir=" + profile,
                "--autoplay-policy=no-user-gesture-required", "--window-size=900,500", "http://127.0.0.1:" + server.getAddress().getPort() + "/")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    }

    private void serve(String path, Function<String, String> f) {
        server.createContext(path, x -> {
            byte[] out = f.apply(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", path.equals("/") ? "text/html" : "text/plain");
            x.sendResponseHeaders(200, out.length == 0 ? -1 : out.length);
            if (out.length > 0) x.getResponseBody().write(out);
            x.close();
        });
    }

    /** Runs a line of JavaScript in the page and returns what it answers as text; null when nothing came in time. */
    public String js(ClientGameTestContext ctx, String code, int ticks) {
        answers.clear();
        orders.add(code);
        PhoneKit.waitFor(ctx, () -> !answers.isEmpty(), ticks);
        return answers.poll();
    }

    /** A message from the page over the direct line. */
    public void say(ClientGameTestContext ctx, JsonObject body) {
        if (!body.has("at")) body.addProperty("at", System.currentTimeMillis());
        js(ctx, "chan.o.send(" + new com.google.gson.JsonPrimitive(body.toString()) + "),1", 200);
    }

    /** Offer, answer and the line. @return null, or what went wrong */
    public String connect(ClientGameTestContext ctx, int ticks) {
        Path lib = (Path) dev.testkit.gametest.mod.Mod.staticCall(PhoneKit.STORE, "library");
        copy(KEPT, lib);
        // The client is offline but for this one host, and only when no run on this PC has fetched the library yet. The mod checks it.
        System.setProperty(MAVEN, "https://repo1.maven.org");
        try {
            return line(ctx, ticks);
        } finally {
            System.clearProperty(MAVEN);
            copy(lib, KEPT);
        }
    }

    private static final String MAVEN = "killer560.net.maven-central";
    private static final Path KEPT = Path.of(System.getProperty("java.io.tmpdir"), "killer560-testkit-rtc");

    private static void copy(Path from, Path to) {
        try {
            if (!Files.isDirectory(from)) return;
            Files.createDirectories(to);
            try (var all = Files.list(from)) {
                for (Path f : all.toList()) {
                    Path t = to.resolve(f.getFileName());
                    if (f.toString().matches(".*\\.(jar|dll)") && !Files.exists(t)) Files.copy(f, t);
                }
            }
        } catch (IOException e) {
            System.out.println("[phonebrowser] " + e);
        }
    }

    private String line(ClientGameTestContext ctx, int ticks) {
        JsonObject want = PhoneKit.body("rtc", "n", 1);
        phone.say(want);
        PhoneKit.waitFor(ctx, () -> phone.find(o -> PhoneKit.is(o, "rtc") && (o.has("sdp") || "nolib".equals(o.has("code") ? o.get("code").getAsString() : ""))) != null, ticks);
        JsonObject offer = phone.find(o -> PhoneKit.is(o, "rtc") && o.has("sdp"));
        if (offer == null) return "no offer: " + phone.got.stream().filter(o -> PhoneKit.is(o, "rtc")).toList();
        String sdp = js(ctx, "await answer(" + new com.google.gson.JsonPrimitive(this.offer.apply(offer.get("sdp").getAsString())) + ")", ticks);
        if (sdp == null || !sdp.startsWith("v=0")) return "no answer from the browser: " + sdp;
        sdp = answer.apply(sdp);
        int of = (sdp.length() + 999) / 1000;
        for (int i = 0; i < of; i++) {
            phone.say(PhoneKit.body("rtc", "n", 1, "i", i, "of", of, "sdp", sdp.substring(i * 1000, Math.min(sdp.length(), i * 1000 + 1000))));
        }
        phone.say(PhoneKit.body("rtc", "n", 1, "sdp", "", "ice", "candidate:1 1 udp 1 203.0.113.9 9 typ srflx raddr 0.0.0.0 rport 0", "mid", "0", "line", 0));
        return PhoneKit.waitFor(ctx, () -> up, ticks) ? null : "the line never came up";
    }

    @Override
    public void close() {
        chrome.descendants().forEach(ProcessHandle::destroyForcibly);
        chrome.destroyForcibly();
        server.stop(0);
        try (var all = Files.walk(profile)) {
            all.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // a temporary folder
        }
    }

    private static final String BLIND = "const q=e.receiver.createEncodedStreams();window.unseen=0;q.readable.pipeThrough(new TransformStream("
            + "{transform(f,k){if(window.blind)unseen++;else k.enqueue(f)}})).pipeTo(q.writable);";

    /** The clock the game draws ({@code PhoneClockScreen}) is read back out of the picture: 24 squares of 1/40 of its width. */
    private static final String PAGE = """
            <video id=v autoplay playsinline muted style="width:100%"></video><script>
            window.lat=[];window.frames=0;window.gaps=[];window.chan={};
            const pc=window.pc=new RTCPeerConnection(),v=document.getElementById('v'),c=document.createElement('canvas');c.width=40;c.height=1;
            const x=c.getContext('2d',{willReadFrequently:true});let last=0;
            const seen=(now)=>{frames++;if(last)gaps.push(now-last);last=now;if(window.clock){x.drawImage(v,0,0,v.videoWidth,v.videoWidth/80,0,0,40,1);
              const d=x.getImageData(0,0,40,1).data;let t=0;for(let b=0;b<24;b++)if(d[b*4]>128)t|=1<<b;const l=((Date.now()&0xFFFFFF)-t);if(l>=0&&l<3000)lat.push(l);}
              v.requestVideoFrameCallback(seen);};
            pc.ontrack=e=>{e.receiver.jitterBufferTarget=0;v.srcObject=new MediaStream([e.track]);v.requestVideoFrameCallback(seen);};
            pc.ondatachannel=e=>{chan[e.channel.label]=e.channel;e.channel.onmessage=m=>fetch('/got',{method:'POST',body:m.data});
              const o=()=>{if(chan.o&&chan.s)fetch('/up',{method:'POST',body:'1'})};e.channel.readyState=='open'?o():e.channel.onopen=o;};
            window.answer=async sdp=>{await pc.setRemoteDescription({type:'offer',sdp});await pc.setLocalDescription(await pc.createAnswer());
              await new Promise(r=>{if(pc.iceGatheringState=='complete')r();pc.onicegatheringstatechange=()=>pc.iceGatheringState=='complete'&&r();setTimeout(r,2500)});
              return pc.localDescription.sdp;};
            window.mid=(a,q)=>{a=[...a].sort((p,r)=>p-r);return a.length?Math.round(a[Math.min(a.length-1,a.length*q|0)]*10)/10:-1;};
            window.stats=async()=>{const s=[...(await pc.getStats()).values()],i=s.find(o=>o.type=='inbound-rtp'&&o.kind=='video')||{},k=s.find(o=>o.id==i.codecId)||{};
              return JSON.stringify({frames,fps:i.framesPerSecond,w:i.frameWidth,h:i.frameHeight,codec:k.mimeType,bytes:i.bytesReceived,dropped:i.framesDropped,
                lat50:mid(lat,.5),lat95:mid(lat,.95),n:lat.length,gap50:mid(gaps,.5),gap99:mid(gaps,.99)});};
            (async()=>{for(;;){let o='';try{o=await(await fetch('/order',{method:'POST',body:''})).text()}catch(e){return}
              if(!o)continue;let r;try{r=await(0,eval)('(async()=>('+o+'))()')}catch(e){r='error '+e}
              await fetch('/answer',{method:'POST',body:String(r)});}})();
            </script>""";
}
