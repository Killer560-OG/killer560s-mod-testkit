package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.coop.CoopSync;
import dev.testkit.gametest.coop.FakeGateway;
import dev.testkit.gametest.coop.FakeNatPmp;
import dev.testkit.gametest.coop.GuestPlayer;
import dev.testkit.gametest.coop.SimRoomsStub;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import static dev.testkit.gametest.SimKit.chatSeen;
import static dev.testkit.gametest.SimKit.expect;
import static dev.testkit.gametest.SimKit.logSeen;
import static dev.testkit.gametest.SimKit.paceUntil;

/**
 * Co-op sim phase 2, Sim Multiplayer (coopsim-1109): the menu entry, Create / Join / Session pages, the relay room list
 * (against {@link SimRoomsStub}), tickets, UPnP (against {@link FakeGateway}, never a real router) and guest requests.
 * Only when named.
 *
 * <ul>
 * <li>{@code 1109-mp-menu}: the Multiplayer entry sits apart from the builders (its own separator, above Back); it opens
 * Create; Join fetches the list; a locked room asks for its password, a wrong one is refused and the right one gets a
 * ticket; a full room and another protocol are refused.</li>
 * <li>{@code 1109-mp-host}: Create from the title opens the F7 boss and publishes; the fake gateway maps the port and the
 * room is listed with that public address; a ticketless fake guest is kicked after ~12 s, a ticketed one admitted, a
 * guest over Max refused; requests run for the sender only and a switched-off kind is refused (saved); Kick on the
 * Session page; the pause menu's quit and Close Room warn "1 player will be disconnected."; Close deletes the listing and
 * the port mapping.</li>
 * <li>{@code 1109-mp-upnp}: the no-router messages (UPnP off in a test client, no answer, the router refusing).</li>
 * <li>{@code 1223-mp-router}: only the device that answered the search is asked for the port, and no log line names an
 * address.</li>
 * <li>{@code 1223-mp-knocks}: the co-op port holds few connections that say nothing, and none for longer than 8 s.</li>
 * <li>{@code 1109-mp-two}: two real clients ({@code run-coop.sh -s 1109-mp-two}): the guest finds the room on the Join page,
 * a wrong password is refused, the right one joins with a ticket; the Session page (pause menu "Sim Session"); a speed
 * request honored, then refused once the owner switched it off; owner Kick shows "Session ended: the owner kicked you";
 * a rejoin, then the owner leaves and the guest sees "Session ended: the owner left".</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class CoopMultiplayerTests implements FabricClientGameTest {

    static final String MENU = "1109-mp-menu";
    static final String HOST = "1109-mp-host";
    static final String UPNP = "1109-mp-upnp";
    /** coopgate-1213: the gateway opens no session without a relay ticket; a not-yet-admitted guest is refused every request. */
    static final String GATE = "1213-mp-gate";
    static final String ROUTER = "1223-mp-router";
    static final String KNOCKS = "1223-mp-knocks";
    static final String TWO = "1109-mp-two";
    /** Phase 3: invites through a local wrangler dev relay (run-coop.sh -w). */
    static final String INVITE = "1109-mp-invite";
    /** coopproxy-1120: two clients through the local relay's proxy (run-coop.sh -w). */
    static final String PROXY = "1120-mp-proxy";
    /** coopproxy-1120: the co-op cap reached, Share My IP off: nobody gets in (run-coop.sh -w). */
    static final String FULL = "1120-mp-relayfull";
    /** Share My IP: off = no direct way in (1120-mp-relayfull); on + relay full = the notice, a join only after Yes. */
    static final String SHARE = "1120-mp-shareip";
    /** Share My IP survives a save and reload, defaults OFF, and has its tooltip (single client). */
    static final String PERSIST = "1120-mp-persist-shareip";
    /** coopstart-1111: the Start At drop-down (Clear plus every section), Create at Clear, Move everyone back to Clear. */
    static final String STARTAT = "1111-mp-startat";
    /** coopstart-1111: two real clients, the room started at Clear: the guest joins the clear beside the host (run-coop.sh -s 1111-mp-two-clear). */
    static final String TWO_CLEAR = "1111-mp-two-clear";
    /** True while a case hosts at Clear: createRoom then expects the room sim, not the boss. */
    private static boolean clearRun;
    /** coopstart-1111: two real clients at P3 S1: the guest opens and finishes a terminal by hand, then with Auto Terminals. */
    static final String TWO_TERM = "1111-mp-two-term";
    private static boolean termRun;
    private static final String STATIONS = "com.killer560.hub.bosssim.BossStations";
    private static final String TERMS = "com.killer560.hub.bosssim.BossTerminals";
    private static final String R = "com.killer560.hub.roomsim.";
    private static final String HOSTC = R + "SimHost";
    private static final String REQ = R + "SimRequests";
    private static final String CFG = R + "SimCoopConfig";
    private static final String RELAY = "killer560.net.simrooms-relay";
    private static final String SSDP = "killer560.simcoop.ssdp", NATPMP = "killer560.simcoop.natpmp";
    private static final String SIM = "com.killer560.hub.bosssim.BossSim";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{MENU, UPNP, ROUTER, KNOCKS, HOST, GATE, TWO, INVITE, PROXY, FULL, SHARE, PERSIST, STARTAT, TWO_CLEAR, TWO_TERM}) {
            CoopSync.scope(name);
            if (Scenario.skip(name)) {
                continue;
            }
            boolean two = name.equals(TWO) || name.equals(INVITE) || name.equals(PROXY) || name.equals(FULL)
                    || name.equals(SHARE) || name.equals(TWO_CLEAR) || name.equals(TWO_TERM);
            clearRun = name.equals(TWO_CLEAR);
            termRun = name.equals(TWO_TERM);
            if (!two && CoopSync.role().equals("guest")) {
                Scenario.skipped(name, "the guest side of a two-client run (the host runs it)");
                continue;
            }
            if (two && !CoopSync.active()) {
                Scenario.skipped(name, "two-client case: run it with run-coop.sh -s " + name + (name.equals(TWO) ? "" : " -w"));
                continue;
            }
            ModUnderTest.require("killer560smod");
            LogTap.install();
            ctx.waitTicks(20);
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            Report.caseStarted(name);
            try {
                switch (name) {
                    case MENU -> menu(ctx, problems, facts);
                    case UPNP -> upnp(ctx, problems, facts);
                    case ROUTER -> router(ctx, problems, facts);
                    case KNOCKS -> knocks(ctx, problems, facts);
                    case HOST -> host(ctx, problems, facts);
                    case STARTAT -> startAt(ctx, problems, facts);
                    case GATE -> gate(ctx, problems, facts);
                    case INVITE -> {
                        if (CoopSync.role().equals("host")) {
                            inviteHost(ctx, problems, facts);
                        } else {
                            inviteGuest(ctx, problems, facts);
                        }
                    }
                    case PERSIST -> persist(ctx, problems, facts);
                    case PROXY, FULL, SHARE -> {
                        if (CoopSync.role().equals("host")) {
                            proxyHost(ctx, problems, facts, name);
                        } else {
                            proxyGuest(ctx, problems, facts, name);
                        }
                    }
                    default -> {
                        if (CoopSync.role().equals("host")) {
                            twoHost(ctx, problems, facts);
                        } else {
                            twoGuest(ctx, problems, facts);
                        }
                    }
                }
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                if (two && !problems.isEmpty()) {
                    CoopSync.fail(String.join("; ", problems));
                }
                cleanup(ctx);
            }
            for (String f : facts) {
                println(name, "FACT " + f);
            }
            String verdict = problems.isEmpty() ? "PASS" : "FAIL";
            Report.caseFinished(name, verdict, "n/a (singleplayer)", String.join("; ", problems.isEmpty() ? facts : problems),
                    List.of(), List.of());
            SuiteVerdict.finished(name);
            for (String p : problems) {
                println(name, "PROBLEM " + p);
            }
            println(name, verdict);
            if (!problems.isEmpty()) {
                failed.add(name + ": " + String.join("; ", problems));
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    // ============================================================================================ 1109-mp-menu

    private static void menu(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        SimRoomsStub stub = new SimRoomsStub();
        try {
            relay(ctx, stub);
            String mcv = (String) ModUnderTest.staticCall(R + "SimGuest", "mc", new Class<?>[]{}, new Object[]{});
            int protocol = ((Number) field(R + "SimCoop", "PROTOCOL")).intValue();
            String locked = stub.addRoom(UUID.randomUUID().toString(), "TkOwnerA", "Tk Locked Room", "sesame", 4, mcv, protocol);
            stub.addRoom(UUID.randomUUID().toString(), "TkOwnerB", "Tk Full Room", null, 2, mcv, protocol);
            String fullOwner = stub.calls().isEmpty() ? null : null;
            stub.addRoom(UUID.randomUUID().toString(), "TkOwnerC", "Tk Old Room", null, 4, mcv, protocol - 1);
            String otherMc = mcv.equals("26.3") ? "26.2" : "26.3";
            stub.addRoom(UUID.randomUUID().toString(), "TkOwnerD", "Tk Other Version Room", null, 4, otherMc, protocol);

            // The sim menu: Multiplayer alone at the column's foot, set apart from F7 Boss above it; Back is in the header.
            ctx.runOnClient(mc -> McCompat.setScreen(mc, (Screen) ModUnderTest.staticCall(R + "SimMenuNav", "open",
                    new Class<?>[]{Screen.class}, new Object[]{new TitleScreen()})));
            ctx.waitTicks(5);
            int[] ys = ctx.computeOnClient(mc -> {
                AbstractWidget mp = widget(mc, "Multiplayer"), boss = widget(mc, "F7 Boss"), back = widget(mc, "Back");
                Object nav = DesignerKit.reflect(McCompat.screen(mc), "nav");
                int side = (Integer) DesignerKit.reflect(nav, "sideY");
                return mp == null || boss == null || back == null ? null
                        : new int[]{boss.getY() + boss.getHeight(), mp.getY(), mp.getY() + mp.getHeight(),
                                back.getY() + back.getHeight(), side, side + (Integer) DesignerKit.reflect(nav, "sideH")};
            });
            if (ys == null) {
                f.add("no Multiplayer / F7 Boss / Back entry in the sim menu: " + DesignerKit.labels(ctx));
                return;
            }
            facts.add("F7 Boss ends y " + ys[0] + ", Multiplayer y " + ys[1] + "-" + ys[2] + ", Back ends y " + ys[3] + ", column y " + ys[4] + "-" + ys[5]);
            expect(f, facts, "Multiplayer set apart below F7 Boss (gap > the 3 px item gap)", ys[1] - ys[0] > 6, true);
            expect(f, facts, "Multiplayer 6 px over the column's end", ys[5] - ys[2], 6);
            expect(f, facts, "Back over the column, in the header", ys[3] <= ys[4], true);
            expect(f, facts, "clicked Multiplayer", DesignerKit.click(ctx, "Multiplayer"), true);
            ctx.waitTicks(3);
            expect(f, facts, "screen after Multiplayer", screenName(ctx), "SimMultiplayerScreen");
            expect(f, facts, "Create page open first, its chip lit", lit(ctx, "Create") && !lit(ctx, "Join") && has(ctx, "Create Room"), true);

            int lists0 = stub.calls("GET /simrooms/list").size();
            DesignerKit.click(ctx, "Join");
            boolean rows = paceUntil(ctx, () -> rowLabel(ctx, "[Locked] Tk Locked Room") != null, 10_000);
            expect(f, facts, "Join fetched the list", stub.calls("GET /simrooms/list").size() - lists0 >= 1, true);
            expect(f, facts, "Join lit, Create not", lit(ctx, "Join") && !lit(ctx, "Create"), true);
            expect(f, facts, "locked room row", rows ? rowLabel(ctx, "[Locked] Tk Locked Room") : null,
                    "[" + mcv + "] [Locked] Tk Locked Room  -  TkOwnerA  1/4  F7 Boss  v1.1.0  [Relay]");
            // coopnet-1110: every version is listed (all=1), a room on another version says so and Join is refused.
            expect(f, facts, "list asked for every version", stub.calls("GET /simrooms/list").stream()
                    .allMatch(c -> c.contains("all=1")), true);
            expect(f, facts, "other-version row", rowLabel(ctx, "Tk Other Version Room"),
                    "[" + otherMc + " - other version] Tk Other Version Room  -  TkOwnerD  1/4  F7 Boss  v1.1.0  [Relay]");
            int joinsBefore = stub.calls("POST /simrooms/join").size();
            clickRow(ctx, "Tk Other Version Room");
            expect(f, facts, "other version: Join refused", message(ctx), "Host is on " + otherMc + " - open " + otherMc + " to join.");
            expect(f, facts, "other version: no ticket asked", stub.calls("POST /simrooms/join").size() - joinsBefore, 0);
            int lists1 = stub.calls("GET /simrooms/list").size();
            DesignerKit.click(ctx, "Refresh");
            paceUntil(ctx, () -> stub.calls("GET /simrooms/list").size() > lists1, 5_000);
            expect(f, facts, "Refresh fetched again", stub.calls("GET /simrooms/list").size() - lists1, 1);

            // Locked: the password box; wrong refused, right gets a ticket (LAN-only room: no endpoint to connect to).
            clickRow(ctx, "[Locked] Tk Locked Room");
            expect(f, facts, "password prompt", message(ctx), "Type the password for Tk Locked Room.");
            expect(f, facts, "password box shown", setBox(ctx, "Password", "nope"), true);
            pressJoin(ctx);
            paceUntil(ctx, () -> message(ctx).equals("Wrong password."), 5_000);
            expect(f, facts, "wrong password", message(ctx), "Wrong password.");
            setBox(ctx, "Password", "sesame");
            pressJoin(ctx);
            // coopproxy-1120: the ticket is issued, the relay's proxy cannot reach this room's gateway (502): the guest is told what the host can do.
            String noWay = "Can't reach Tk Locked Room: the host's router blocks connections from outside. The host can turn on UPnP or forward their co-op TCP port, or a friend can host.";
            paceUntil(ctx, () -> message(ctx).equals(noWay), 5_000);
            expect(f, facts, "right password accepted (ticket), then the plain can't-reach text", message(ctx), noWay);
            expect(f, facts, "the proxy was asked once and refused, no game connection", stub.proxied(), 0);
            expect(f, facts, "no answer of the room list names an address", noAddress(stub), List.of());
            expect(f, facts, "join calls (403 then 200)", stub.calls("POST /simrooms/join").size(), 2);
            facts.add("locked room " + locked + ", fullOwner " + fullOwner);

            // Full: max 2 with the owner and another player's live ticket.
            String fullId = idOf(ctx, stub, "Tk Full Room");
            stub.issueById(fullId, UUID.randomUUID().toString(), "TkOther");
            clickRow(ctx, "Tk Full Room");
            paceUntil(ctx, () -> message(ctx).equals("That room is full."), 5_000);
            expect(f, facts, "full room", message(ctx), "That room is full.");
            clickRow(ctx, "Tk Old Room");
            expect(f, facts, "other protocol", message(ctx), "That room runs a different sim version (protocol " + (protocol - 1) + ").");
            // Join by address validates first.
            setBox(ctx, "IP address", "host:notaport");
            List<String> joins = labels(ctx, "Join");
            facts.add("Join buttons: " + joins.size());
            clickLast(ctx, "Join");
            expect(f, facts, "bad address", message(ctx), "Type an address like 192.168.1.20:25565.");
        } finally {
            stub.stop();
        }
    }

    private static String idOf(ClientGameTestContext ctx, SimRoomsStub stub, String name) {
        return stub.idByName(name);
    }

    // ============================================================================================ 1109-mp-upnp

    private static void upnp(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        System.clearProperty(SSDP);
        String off = map(ctx, 25999);
        expect(f, facts, "test client without a gateway", off, "Your router did not open the port (UPnP is off in this test"
                + " client): friends on your network can still join; others need port forwarding of TCP port 25999.");
        try (DatagramSocket mute = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))) {
            System.setProperty(SSDP, "127.0.0.1:" + mute.getLocalPort());
            String none = map(ctx, 25998);
            expect(f, facts, "silent gateway", none.startsWith("Your router did not open the port (no router answered UPnP)")
                    && none.endsWith("TCP port 25998."), true);
            facts.add(none);
        }
        FakeGateway gw = new FakeGateway();
        try {
            gw.refuse = true;
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            String refused = map(ctx, 25997);
            expect(f, facts, "router refused", refused.startsWith("Your router did not open the port (it refused: error 718"
                    + " conflictinmappingentry)"), true);
            facts.add(refused);
            gw.refuse = false;
            String ok = map(ctx, 25996);
            expect(f, facts, "router mapped", ok, "Port 25996 is open on " + FakeGateway.EXTERNAL_IP);
            expect(f, facts, "mapped port", ModUnderTest.staticCall(R + "SimUpnp", "mappedPortForTest"), 25996);
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> gw.actions().contains("DeletePortMapping 25996"), 5_000);
            expect(f, facts, "gateway calls", gw.actions(), List.of("AddPortMapping 25997", "AddPortMapping 25996",
                    "GetExternalIPAddress ", "DeletePortMapping 25996"));
            // coopfree-1111: a one-hour lease, renewed; a router that takes only permanent leases (725) gets one.
            int before = gw.actions().size();
            expect(f, facts, "lease asked (s)", ModUnderTest.staticCall(R + "SimUpnp", "leaseForTest"), 3600);
            gw.permanentOnly = true;
            expect(f, facts, "permanent-only router mapped", map(ctx, 25995), "Port 25995 is open on " + FakeGateway.EXTERNAL_IP);
            expect(f, facts, "permanent lease after 725", ModUnderTest.staticCall(R + "SimUpnp", "leaseForTest"), 0);
            ModUnderTest.staticCall(R + "SimUpnp", "renewForTest");
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> gw.actions().contains("DeletePortMapping 25995"), 5_000);
            expect(f, facts, "725 retry, renew, delete", gw.actions().subList(before, gw.actions().size()), List.of(
                    "AddPortMapping 25995", "AddPortMapping 25995", "GetExternalIPAddress ", "AddPortMapping 25995",
                    "DeletePortMapping 25995"));
            // The same router when it sends its errors with HTTP 200, as an eero does.
            gw.eero = true;
            long stuckMark = LogTap.mark();
            expect(f, facts, "errors with 200: permanent-only router mapped", map(ctx, 25994), "Port 25994 is open on " + FakeGateway.EXTERNAL_IP);
            expect(f, facts, "errors with 200: permanent lease after 725", ModUnderTest.staticCall(R + "SimUpnp", "leaseForTest"), 0);
            gw.stuck = true;
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> logSeen(stuckMark, "[SimCoop] port 25994 could not be removed"), 5_000);
            expect(f, facts, "errors with 200: a refused delete is said", logSeen(stuckMark, "[SimCoop] port 25994 could not be removed"), true);
            gw.permanentOnly = gw.stuck = false;
            gw.refuse = true;
            expect(f, facts, "errors with 200: router refused", map(ctx, 25993).startsWith("Your router did not open the port (it refused: error 718"), true);
        } finally {
            gw.stop();
            System.clearProperty(SSDP);
        }
        // No UPnP router: NAT-PMP, then PCP for a router that answers NAT-PMP with UNSUPP_VERSION; the external port is the
        // router's (the fake maps +7), and close deletes it (lifetime 0).
        FakeNatPmp pmp = new FakeNatPmp();
        try (DatagramSocket mute = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0))) {
            System.setProperty(SSDP, "127.0.0.1:" + mute.getLocalPort());
            System.setProperty(NATPMP, "127.0.0.1:" + pmp.port());
            int ext = 25994 + FakeNatPmp.EXTERNAL_PORT_OFFSET;
            expect(f, facts, "NAT-PMP mapped", map(ctx, 25994), "Port " + ext + " is open on " + FakeGateway.EXTERNAL_IP);
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> pmp.requests().contains("pmp-map 25994 0"), 5_000);
            pmp.pcpOnly = true;
            int ext2 = 25993 + FakeNatPmp.EXTERNAL_PORT_OFFSET;
            expect(f, facts, "PCP mapped", map(ctx, 25993), "Port " + ext2 + " is open on " + FakeGateway.EXTERNAL_IP);
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> pmp.requests().contains("pcp-map 25993 0"), 5_000);
            expect(f, facts, "NAT-PMP / PCP requests", pmp.requests(), List.of("pmp-map 25994 3600", "pmp-addr",
                    "pmp-map 25994 0", "pmp-unsupp", "pcp-map 25993 3600", "pcp-map 25993 0"));
        } finally {
            pmp.stop();
            System.clearProperty(SSDP);
            System.clearProperty(NATPMP);
        }
    }

    private static String map(ClientGameTestContext ctx, int port) {
        @SuppressWarnings("unchecked")
        CompletableFuture<Object> fut = (CompletableFuture<Object>) ModUnderTest.staticCall(R + "SimUpnp", "map",
                new Class<?>[]{int.class}, new Object[]{port});
        paceUntil(ctx, fut::isDone, 15_000);
        Object r = fut.getNow(null);
        return r == null ? "no answer in 15 s" : (String) ModUnderTest.call(r, "message", new Class<?>[]{}, new Object[]{});
    }

    // ============================================================================================ 1223-mp-router

    /** The port mapping talks to the device that answered the search and to nothing else, and logs no public address. */
    private static void router(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        FakeGateway gw = new FakeGateway();
        FakeGateway other = new FakeGateway();
        try {
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            gw.location = other.page("localhost", "/desc.xml");
            expect(f, facts, "a description on another host", map(ctx, 25989),
                    "Your router did not open the port (no router answered UPnP): friends on your network can still join; others need"
                            + " port forwarding of TCP port 25989.");
            gw.location = null;
            gw.control = other.page("localhost", "/ctl");
            expect(f, facts, "a control address on another host", map(ctx, 25988),
                    "Your router did not open the port (the router offers no port mapping service): friends on your network can still"
                            + " join; others need port forwarding of TCP port 25988.");
            gw.control = null;
            gw.location = gw.page("127.0.0.1", "/moved?" + other.page("127.0.0.1", "/desc.xml"));
            String moved = map(ctx, 25987);
            expect(f, facts, "a description that sends us on is not followed", moved.startsWith("Your router did not open the port"), true);
            expect(f, facts, "the other host was asked for nothing", other.actions(), List.of());

            gw.location = null;
            FakeGateway.externalIp = "localhost";
            expect(f, facts, "a public address that is a name", map(ctx, 25986),
                    "Your router did not open the port (it would not say its public address): friends on your network can still join;"
                            + " others need port forwarding of TCP port 25986.");
            FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
            long mark = LogTap.mark();
            expect(f, facts, "the real router still maps", map(ctx, 25985), "Port 25985 is open on " + FakeGateway.EXTERNAL_IP);
            expect(f, facts, "mapping logged", logSeen(mark, "[SimCoop] port 25985: mapped"), true);
            expect(f, facts, "log lines with an address", addressLines(mark), List.of());
        } finally {
            FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
            ModUnderTest.staticCall(R + "SimUpnp", "unmap");
            paceUntil(ctx, () -> gw.actions().contains("DeletePortMapping 25985"), 5_000);
            gw.stop();
            other.stop();
        }
    }

    // ============================================================================================ 1223-mp-knocks

    /** Connections to the co-op gateway that never open a session: few are held, none for long, and the port still answers. */
    private static void knocks(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        int port = (Integer) ModUnderTest.staticCall(R + "SimProxy", "hostStart", new Class<?>[]{int.class}, new Object[]{1});
        List<java.net.Socket> open = new ArrayList<>();
        try {
            java.net.Socket slow = new java.net.Socket(InetAddress.getLoopbackAddress(), port);
            open.add(slow);
            slow.setSoTimeout(5);
            for (int i = 0; i < 200; i++) {
                open.add(new java.net.Socket(InetAddress.getLoopbackAddress(), port));
            }
            ctx.waitTicks(10);
            long held = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("k560-simproxy-accept")).count();
            facts.add(held + " of 201 silent connections held");
            expect(f, facts, "silent connections are held, but few", held > 0 && held <= 32, true);
            // One byte a second: each byte must not buy another 8 s.
            long t0 = System.currentTimeMillis(), closed = -1;
            while (closed < 0 && System.currentTimeMillis() - t0 < 12_000) {
                try {
                    slow.getOutputStream().write('K');
                    if (slow.getInputStream().read() < 0) closed = System.currentTimeMillis() - t0;
                } catch (java.net.SocketTimeoutException e) {
                    ctx.waitTicks(20);
                } catch (java.io.IOException e) {
                    closed = System.currentTimeMillis() - t0;
                }
            }
            facts.add("a hello typed one byte a second was dropped after " + closed + " ms");
            expect(f, facts, "a slow hello is dropped", closed > 0, true);
            try (java.net.Socket probe = new java.net.Socket(InetAddress.getLoopbackAddress(), port)) {
                probe.setSoTimeout(5_000);
                probe.getOutputStream().write("K5PROBE1\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                String key = new String(probe.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII);
                expect(f, facts, "the relay's probe is answered", key.matches("K5KEY [0-9a-f]{32}\n"), true);
            }
        } finally {
            for (java.net.Socket c : open) c.close();
            ModUnderTest.staticCall(R + "SimProxy", "hostStop", new Class<?>[]{}, new Object[]{});
        }
    }

    // ============================================================================================ 1109-mp-host

    private static void host(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        SimRoomsStub stub = new SimRoomsStub();
        FakeGateway gw = new FakeGateway();
        try {
            String hostUuid = relay(ctx, stub);
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            if (!createRoom(ctx, f, facts, "Tk Host Room", "pw-host", 3)) {
                return;
            }
            boolean listed = paceUntil(ctx, () -> ModUnderTest.staticCall(HOSTC, "roomIdForTest") != null, 15_000);
            int port = (Integer) ModUnderTest.staticCall(HOSTC, "port");
            expect(f, facts, "listed on the relay", listed, true);
            expect(f, facts, "world published on the room's port", ctx.computeOnClient(mc -> mc.getSingleplayerServer().isPublished()
                    && mc.getSingleplayerServer().getPort() == port), true);
            int coop = (Integer) ModUnderTest.staticCall(HOSTC, "coopPort");
            expect(f, facts, "router line (the gateway port, never an address)", ModUnderTest.staticCall(HOSTC, "upnpLine"),
                    "Your router opened co-op port " + coop + ".");
            expect(f, facts, "the relay's probe reached the gateway", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(HOSTC, "reachable"), 15_000), true);
            expect(f, facts, "list line", ModUnderTest.staticCall(HOSTC, "listLine"), LISTED);
            expect(f, facts, "no answer of the relay names an address", noAddress(stub), List.of());
            List<String> creates = stub.calls("POST /simrooms/create");
            expect(f, facts, "one create", creates.size(), 1);
            String c = creates.isEmpty() ? "" : creates.get(0);
            expect(f, facts, "create carries name, password, max 3, net 3 and the gateway port, never an endpoint", c.contains("\"name\":\"Tk Host Room\"")
                    && c.contains("\"password\":\"pw-host\"") && c.contains("\"max\":3") && c.contains("\"net\":3")
                    && c.contains("\"proxyPort\":" + coop) && !c.contains("endpoint"), true);
            expect(f, facts, "gateway mapped the co-op port", gw.actions().contains("AddPortMapping " + coop), true);

            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            UUID host = ctx.computeOnClient(mc -> mc.player.getUUID());
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            int[] k0 = counts();

            // Ticketed guest B: the relay hands its ticket to the host's next refresh; its ack names it.
            GuestPlayer b = GuestPlayer.joinBesideHost(ctx, s, host, "TkTicket", at.add(2, 0, 0));
            String nonce = stub.issue(hostUuid, b.entity().getUUID().toString(), "TkTicket");
            long mark = LogTap.mark();
            GuestPlayer.onServer(ctx, s, () -> ModUnderTest.staticCall(HOSTC, "acked", new Class<?>[]{ServerPlayer.class, String.class},
                    new Object[]{b.entity(), nonce}));
            boolean admitted = paceUntil(ctx, () -> logSeen(mark, "[SimCoop] TkTicket admitted with a ticket"), 15_000);
            expect(f, facts, "ticketed guest admitted", admitted, true);
            // Ticketless guest A.
            long markA = LogTap.mark();
            GuestPlayer a = GuestPlayer.joinBesideHost(ctx, s, host, "TkNoTicket", at.add(-2, 0, 0));
            // Over Max 3: C is refused at join.
            GuestPlayer c3 = GuestPlayer.joinBesideHost(ctx, s, host, "TkOverMax", at.add(0, 0, 2));
            until(ctx, () -> counts()[1] - k0[1] >= 1 && !c3.listed(), 60);
            expect(f, facts, "guest over Max refused", counts()[1] - k0[1], 1);
            expect(f, facts, "refused guest not listed", c3.listed(), false);
            expect(f, facts, "its refusal line", logSeen(markA, "[SimCoop] TkOverMax refused: the room is full (3)"), true);
            boolean kicked = until(ctx, () -> !a.listed(), 400);
            expect(f, facts, "ticketless guest kicked", kicked, true);
            expect(f, facts, "its kick line", logSeen(markA, "[SimCoop] kicked TkNoTicket: Join through the Multiplayer menu."), true);
            expect(f, facts, "ticketed guest still in after the admit window", b.listed(), true);
            expect(f, facts, "Session list", guestsKey(), "TkTicket:true");

            // Requests run for the SENDER only.
            ServerPlayer hp = GuestPlayer.onServer(ctx, s, () -> s.getPlayerList().getPlayer(host));
            double hostSpeed = GuestPlayer.onServer(ctx, s, () -> hp.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue());
            boolean hostFly = GuestPlayer.onServer(ctx, s, () -> hp.getAbilities().mayfly);
            int hostItems = GuestPlayer.onServer(ctx, s, () -> filled(hp));
            int bItems = GuestPlayer.onServer(ctx, s, () -> filled(b.entity()));
            expect(f, facts, "speed request", request(ctx, s, b, "SPEED", "300"), "Speed set to 300.");
            expect(f, facts, "fly request", request(ctx, s, b, "FLY", "on"), "Flight ON.");
            @SuppressWarnings("unchecked")
            List<String> items = (List<String>) ModUnderTest.staticCall(REQ, "items");
            String item = items.isEmpty() ? "TERMINATOR" : items.get(0);
            expect(f, facts, "item request", request(ctx, s, b, "ITEM", item), "Gave " + item + ".");
            expect(f, facts, "loadout request", request(ctx, s, b, "LOADOUT", item), "Loadout applied (1 slot).");
            b.moveTo(at.add(8, 0, 0), 0f, 0f);
            expect(f, facts, "teleport request", request(ctx, s, b, "TELEPORT", "owner"), "Teleported to the owner.");
            expect(f, facts, "guest's speed", GuestPlayer.onServer(ctx, s, () -> b.entity().getAttribute(Attributes.MOVEMENT_SPEED)
                    .getBaseValue()), 0.3);
            expect(f, facts, "guest may fly", GuestPlayer.onServer(ctx, s, () -> b.entity().getAbilities().mayfly), true);
            expect(f, facts, "guest got the item", GuestPlayer.onServer(ctx, s, () -> filled(b.entity())) - bItems, 1);
            expect(f, facts, "guest beside the owner", GuestPlayer.onServer(ctx, s, () -> b.entity().position()
                    .distanceTo(hp.position()) < 1.5), true);
            expect(f, facts, "owner's speed untouched", GuestPlayer.onServer(ctx, s, () -> hp.getAttribute(Attributes.MOVEMENT_SPEED)
                    .getBaseValue()), hostSpeed);
            expect(f, facts, "owner's flight untouched", GuestPlayer.onServer(ctx, s, () -> hp.getAbilities().mayfly), hostFly);
            expect(f, facts, "owner's inventory untouched", GuestPlayer.onServer(ctx, s, () -> filled(hp)), hostItems);
            expect(f, facts, "request from the owner refused", GuestPlayer.onServer(ctx, s, () -> handle(hp, "SPEED", "400")),
                    "Requests only work for guests in a hosted sim.");

            // The owner switches speed requests off on the Session page; it is refused and the switch is saved.
            openSession(ctx);
            expect(f, facts, "owner Session page", has(ctx, "Close Room") && has(ctx, "Kick")
                    && has(ctx, "Guests May Change Speed: ON"), true);
            // coop262's Move row: every widget of the owner's page is on screen and none overlaps another.
            expect(f, facts, "Session page fits (on screen, no overlap)", ctx.computeOnClient(mc -> layoutFault(mc)), "");
            DesignerKit.click(ctx, "Guests May Change Speed: ON");
            ctx.waitTicks(2);
            expect(f, facts, "switch shows OFF", has(ctx, "Guests May Change Speed: OFF"), true);
            ModUnderTest.staticCall(CFG, "load");
            expect(f, facts, "speed switch saved OFF (reloaded)", allows("SPEED"), false);
            expect(f, facts, "speed request now", request(ctx, s, b, "SPEED", "200"), "The owner does not let guests change speed.");
            expect(f, facts, "guest's speed unchanged", GuestPlayer.onServer(ctx, s, () -> b.entity().getAttribute(Attributes.MOVEMENT_SPEED)
                    .getBaseValue()), 0.3);
            setAllowed("SPEED", true);

            // Kick on the Session page.
            int kicks0 = counts()[0];
            long markK = LogTap.mark();
            openSession(ctx);
            DesignerKit.click(ctx, "Kick");
            expect(f, facts, "Kick removed the guest", until(ctx, () -> !b.listed(), 100), true);
            expect(f, facts, "kicks", counts()[0] - kicks0, 1);
            expect(f, facts, "kick line", logSeen(markK, "[SimCoop] kicked TkTicket: The owner kicked you."), true);

            // A guest in: the pause menu's quit asks first, and so does Close Room.
            GuestPlayer d = GuestPlayer.joinBesideHost(ctx, s, host, "TkLast", at.add(0, 0, -2));
            String n2 = stub.issue(hostUuid, d.entity().getUUID().toString(), "TkLast");
            GuestPlayer.onServer(ctx, s, () -> ModUnderTest.staticCall(HOSTC, "acked", new Class<?>[]{ServerPlayer.class, String.class},
                    new Object[]{d.entity(), n2}));
            until(ctx, () -> guestsKey().equals("TkLast:true"), 300);
            expect(f, facts, "second guest admitted", guestsKey(), "TkLast:true");
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new PauseScreen(true)));
            ctx.waitTicks(3);
            String quit = CommonComponents.disconnectButtonLabel(true).getString();
            expect(f, facts, "clicked " + quit, DesignerKit.click(ctx, quit), true);
            ctx.waitTicks(2);
            expect(f, facts, "quit asks first", confirmText(ctx), "Leave the sim? 1 player will be disconnected.");
            DesignerKit.click(ctx, CommonComponents.GUI_NO.getString());
            ctx.waitTicks(3);
            expect(f, facts, "No keeps the world", ctx.computeOnClient(mc -> mc.level != null && mc.getSingleplayerServer() != null), true);
            openSession(ctx);
            DesignerKit.click(ctx, "Close Room");
            ctx.waitTicks(2);
            expect(f, facts, "Close Room asks first", confirmText(ctx), "Close the room? 1 player will be disconnected.");
            DesignerKit.click(ctx, CommonComponents.GUI_YES.getString());
            expect(f, facts, "closed", until(ctx, () -> !(Boolean) ModUnderTest.staticCall(HOSTC, "hosting"), 100), true);
            expect(f, facts, "guest disconnected", until(ctx, () -> !d.listed(), 100), true);
            expect(f, facts, "world unpublished", ctx.computeOnClient(mc -> mc.getSingleplayerServer() != null
                    && !mc.getSingleplayerServer().isPublished()), true);
            paceUntil(ctx, () -> stub.rooms() == 0 && gw.actions().contains("DeletePortMapping " + coop), 10_000);
            expect(f, facts, "listing deleted", stub.rooms(), 0);
            expect(f, facts, "port mapping removed", gw.actions().contains("DeletePortMapping " + coop), true);
            expect(f, facts, "refreshes sent while hosting", !stub.calls("POST /simrooms/refresh").isEmpty(), true);
        } finally {
            setAllowed("SPEED", true);
            stub.stop();
            gw.stop();
        }
    }

    // ============================================================================================ 1213-mp-gate

    private static void gate(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        SimRoomsStub stub = new SimRoomsStub();
        FakeGateway gw = new FakeGateway();
        List<java.net.Socket> open = new ArrayList<>();
        try {
            String hostUuid = relay(ctx, stub);
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            if (!createRoom(ctx, f, facts, "Tk Gate Room", "pw-gate", 3)) {
                return;
            }
            expect(f, facts, "listed and probed", paceUntil(ctx, () -> ModUnderTest.staticCall(HOSTC, "roomIdForTest") != null
                    && (Boolean) ModUnderTest.staticCall(HOSTC, "reachable"), 20_000), true);
            int coop = (Integer) ModUnderTest.staticCall(HOSTC, "coopPort");

            // A stranger on the mapped port: a well-formed hello with a made-up ticket.
            expect(f, facts, "made-up ticket refused", knock(ctx, open, coop, "0123456789abcdef".repeat(2), "a".repeat(32)), "K5NO");
            expect(f, facts, "no session for the stranger", ModUnderTest.staticCall(R + "SimProxy", "hostSessionsForTest"), 0);

            // An invited guest: the ticket was issued a moment ago, the host has not refreshed since.
            String nonce = stub.issue(hostUuid, java.util.UUID.randomUUID().toString(), "TkInvited");
            expect(f, facts, "fresh relay ticket opens a session", knock(ctx, open, coop, nonce, "b".repeat(32)), "K5OK 0");
            expect(f, facts, "a ticket opens one session only", knock(ctx, open, coop, nonce, "c".repeat(32)), "K5NO");
            expect(f, facts, "its own session resumes", knock(ctx, open, coop, nonce, "b".repeat(32)), "K5OK 0");
            expect(f, facts, "one session held", ModUnderTest.staticCall(R + "SimProxy", "hostSessionsForTest"), 1);

            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            UUID host = ctx.computeOnClient(mc -> mc.player.getUUID());
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());

            // In the server but without a ticket: nothing is done for him before the 12 s kick.
            GuestPlayer a = GuestPlayer.joinBesideHost(ctx, s, host, "TkStranger", at.add(-2, 0, 0));
            double speed = GuestPlayer.onServer(ctx, s, () -> a.entity().getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue());
            int[] counts = (int[]) ModUnderTest.staticCall(REQ, "countsForTest");
            expect(f, facts, "speed refused", request(ctx, s, a, "SPEED", "300"), "Join through the Multiplayer menu first.");
            expect(f, facts, "item refused", request(ctx, s, a, "ITEM", "SUPERBOOM_TNT"), "Join through the Multiplayer menu first.");
            expect(f, facts, "host command refused", request(ctx, s, a, "COMMAND", "simscore"), "Join through the Multiplayer menu first.");
            expect(f, facts, "nothing honored", ((int[]) ModUnderTest.staticCall(REQ, "countsForTest"))[0], counts[0]);
            expect(f, facts, "speed unchanged", GuestPlayer.onServer(ctx, s, () -> a.entity().getAttribute(Attributes.MOVEMENT_SPEED)
                    .getBaseValue()), speed);

            // With a ticket: served at once, before the host's next admission pass.
            GuestPlayer b = GuestPlayer.joinBesideHost(ctx, s, host, "TkTicket", at.add(2, 0, 0));
            String n2 = stub.issue(hostUuid, b.entity().getUUID().toString(), "TkTicket");
            expect(f, facts, "its ticket passes the gateway", knock(ctx, open, coop, n2, "d".repeat(32)), "K5OK 0");
            GuestPlayer.onServer(ctx, s, () -> ModUnderTest.staticCall(HOSTC, "acked", new Class<?>[]{ServerPlayer.class, String.class},
                    new Object[]{b.entity(), n2}));
            expect(f, facts, "admitted guest served", request(ctx, s, b, "SPEED", "300"), "Speed set to 300.");

            // The host's log names a request and a join, never the text the guest sent with them (mod modsec3-1223).
            expect(f, facts, "an unknown item is refused", request(ctx, s, b, "ITEM", "typed words"), "typed words is not a sim item.");
            Object ack = Class.forName(R + "SimCoop$Ack").getConstructors()[0].newInstance(0, "typed words", "1.2", "abc", "legit", "");
            GuestPlayer.onServer(ctx, s, () -> {
                b.entity().connection.handleCustomPayload(new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                        (net.minecraft.network.protocol.common.custom.CustomPacketPayload) ack));
                return null;
            });
            ctx.waitTicks(2);
            @SuppressWarnings("unchecked")
            List<String> log = (List<String>) ModUnderTest.staticCall("com.killer560.hub.util.SessionLogTap", "snapshot");
            expect(f, facts, "the log names the request", log.stream().anyMatch(l -> l.contains("request TkTicket ITEM")), true);
            expect(f, facts, "the log names the join", log.stream().anyMatch(l -> l.contains("TkTicket joined with protocol 0")), true);
            expect(f, facts, "what a guest sent is not in the log", log.stream().filter(l -> l.contains("typed words")).toList(), List.of());
        } finally {
            for (java.net.Socket c : open) c.close();
            ctx.runOnClient(mc -> ModUnderTest.staticCall(HOSTC, "close", new Class<?>[]{Minecraft.class}, new Object[]{mc}));
            ctx.waitTicks(10);
            stub.stop();
            gw.stop();
        }
    }

    /** The gateway's answer line to {@code K5G1 nonce sid 0}, waited for off the client thread (the host refreshes on a tick). */
    private static String knock(ClientGameTestContext ctx, List<java.net.Socket> open, int port, String nonce, String sid)
            throws Exception {
        java.net.Socket c = new java.net.Socket(InetAddress.getLoopbackAddress(), port);
        open.add(c);
        c.setSoTimeout(15_000);
        c.getOutputStream().write(("K5G1 " + nonce + " " + sid + " 0\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        c.getOutputStream().flush();
        var answer = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                StringBuilder line = new StringBuilder();
                for (int b; (b = c.getInputStream().read()) >= 0 && b != '\n'; ) line.append((char) b);
                return line.toString();
            } catch (java.io.IOException e) {
                return "no answer: " + e.getMessage();
            }
        });
        paceUntil(ctx, answer::isDone, 16_000);
        return answer.getNow("no answer");
    }

    private static String request(ClientGameTestContext ctx, MinecraftServer s, GuestPlayer g, String kind, String arg) {
        return GuestPlayer.onServer(ctx, s, () -> handle(g.entity(), kind, arg));
    }

    private static String handle(ServerPlayer sp, String kind, String arg) {
        Object k = ModUnderTest.enumValue(REQ + "$Kind", kind);
        return (String) ModUnderTest.staticCall(REQ, "handle", new Class<?>[]{ServerPlayer.class, int.class, String.class},
                new Object[]{sp, ((Enum<?>) k).ordinal(), arg});
    }

    private static int filled(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (!st.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    // ============================================================================================ 1109-mp-two

    private static final String ROOM = "Tk Coop Room";
    private static final String PW = "letmein";

    private static void twoHost(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        SimRoomsStub stub = new SimRoomsStub();
        try {
            CoopSync.put("mp-host-up", String.valueOf(stub.port()));
            CoopSync.await(ctx, "mp-guest-up", 900);
            String hostUuid = relay(ctx, stub);
            System.clearProperty(SSDP);
            if (clearRun || termRun) {
                String start = clearRun ? "CLEAR" : "S1";
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "setStartName",
                        new Class<?>[]{String.class}, new Object[]{start}));
            }
            if (!createRoom(ctx, f, facts, ROOM, PW, 3)) {
                return;
            }
            paceUntil(ctx, () -> ModUnderTest.staticCall(HOSTC, "roomIdForTest") != null, 15_000);
            expect(f, facts, "router line (no UPnP in a test client)", String.valueOf(ModUnderTest.staticCall(HOSTC, "upnpLine"))
                    .contains("UPnP is off in this test client"), true);
            int port = (Integer) ModUnderTest.staticCall(HOSTC, "port");
            expect(f, facts, "relay probe reached the gateway", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(HOSTC, "reachable"), 15_000), true);
            expect(f, facts, "list line", ModUnderTest.staticCall(HOSTC, "listLine"), LISTED);
            // Both test clients are offline accounts: like CoopSimTests.publish, take the published server off online mode
            // (the mod keeps vanilla's authentication; real accounts pass it).
            facts.add("online mode was " + ctx.computeOnClient(mc -> {
                boolean was = mc.getSingleplayerServer().usesAuthentication();
                mc.getSingleplayerServer().setUsesAuthentication(false);
                return was;
            }));
            String hostName = ctx.computeOnClient(mc -> mc.player.getGameProfile().name());
            facts.add("host " + hostName + " " + hostUuid + " on port " + port);
            long mark = LogTap.mark();
            CoopSync.put("mp-room", hostName);

            String guest = CoopSync.await(ctx, "mp-guest-in", 240).trim();
            boolean admitted = paceUntil(ctx, () -> logSeen(mark, "[SimCoop] " + guest + " admitted with a ticket"), 20_000);
            expect(f, facts, "guest admitted with its ticket", admitted, true);
            if (clearRun) {
                MinecraftServer cs = ctx.computeOnClient(Minecraft::getSingleplayerServer);
                boolean near = paceUntil(ctx, () -> GuestPlayer.onServer(ctx, cs, () -> {
                    ServerPlayer g = cs.getPlayerList().getPlayerByName(guest);
                    ServerPlayer h = cs.getPlayerList().getPlayerByName(hostName);
                    return g != null && h != null && g.level() == h.level() && g.position().distanceTo(h.position()) < 12;
                }), 20_000);
                expect(f, facts, "guest joined the clear beside the host", near, true);
                expect(f, facts, "clear floor, no boss fight", (Boolean) ModUnderTest.staticCall(R + "SimState", "isGeneratedFloor")
                        && !(Boolean) ModUnderTest.staticCall(FIGHT, "running"), true);
            }
            int kicks0 = counts()[0];
            CoopSync.pace(ctx, 14_000);
            expect(f, facts, "guest still in after the admit window", onServer(ctx, guest), true);
            expect(f, facts, "no kick", counts()[0] - kicks0, 0);
            CoopSync.put("mp-admit-checked", "1");
            if (termRun) {
                MinecraftServer ts = ctx.computeOnClient(Minecraft::getSingleplayerServer);
                System.setProperty("killer560.bosssim.terminal", "PANES");
                for (String label : new String[]{"T1", "T2"}) {
                    double[] at = (double[]) ModUnderTest.staticCall(STATIONS, "position", new Class<?>[]{int.class, String.class},
                            new Object[]{1, label});
                    GuestPlayer.onServer(ctx, ts, () -> {
                        ServerPlayer g = ts.getPlayerList().getPlayerByName(guest);
                        g.teleportTo((net.minecraft.server.level.ServerLevel) g.level(), Math.floor(at[0]) - 2 + 0.5, at[1],
                                Math.floor(at[2]) + 0.5, java.util.Set.of(), 90f, 0f, false);
                        return null;
                    });
                    int solved0 = (Integer) ModUnderTest.staticCall(TERMS, "solvedCount");
                    CoopSync.put("tm-ready-" + label, "1");
                    boolean ok = paceUntil(ctx, () -> (Integer) ModUnderTest.staticCall(TERMS, "solvedCount") > solved0, 90_000);
                    expect(f, facts, "guest finished S1 " + label + (label.equals("T1") ? " by hand" : " with Auto Terminals"), ok, true);
                }
                String verdict2 = CoopSync.await(ctx, "tm-guest-done", 120).trim();
                expect(f, facts, "guest saw both completions announced", verdict2, "PASS");
            }
            if (clearRun) {
                // The guest typed /item superboom_tnt, /speed 250 and /simwhere: the owner's server did each for the sender.
                MinecraftServer ms = ctx.computeOnClient(Minecraft::getSingleplayerServer);
                CoopSync.await(ctx, "mp-cmds-sent", 120);
                expect(f, facts, "guest's /speed 250 ran", paceUntil(ctx, () -> Math.abs(speedOf(ctx, ms, guest) - 0.25) < 1e-6,
                        10_000), true);
                expect(f, facts, "guest's /simwhere ran on the owner's sim", paceUntil(ctx, () -> logSeen(0, "request TkGuest COMMAND simwhere -> Ran /simwhere"), 10_000), true);
                int tnt = GuestPlayer.onServer(ctx, ms, () -> {
                    ServerPlayer g = ms.getPlayerList().getPlayerByName(guest);
                    int n = 0;
                    if (g != null) {
                        for (int i = 0; i < g.getInventory().getContainerSize(); i++) {
                            var st = g.getInventory().getItem(i);
                            if (st.is(net.minecraft.world.item.Items.TNT)) {
                                n = Math.max(n, st.getCount());
                            }
                        }
                    }
                    return n;
                });
                expect(f, facts, "guest's /item superboom_tnt gave a full stack", tnt, 64);
                expect(f, facts, "three requests honored", ((int[]) ModUnderTest.staticCall(REQ, "countsForTest"))[0] >= 3, true);
                // The Infinileap, both ways: the guest leaps to the host, then the host to the guest.
                CoopSync.await(ctx, "lp-guest-has", 120);
                expect(f, facts, "guest leapt to the host", leapTest(ctx, ms, guest, hostName, guest, true), true);
                CoopSync.put("lp-guest-done", "1");
                ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimItems", "give", new Class<?>[]{Minecraft.class, String.class},
                        new Object[]{mc, "INFINITE_SPIRIT_LEAP"}));
                expect(f, facts, "host leapt to the guest", leapTest(ctx, ms, hostName, hostName, guest, false), true);
                CoopSync.put("lp-host-done", "1");
            }

            CoopSync.await(ctx, "mp-guest-speed1", 120);
            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            boolean set = paceUntil(ctx, () -> Math.abs(speedOf(ctx, s, guest) - 0.25) < 1e-6, 10_000);
            expect(f, facts, "guest's speed set to 250 by its request", set, true);
            expect(f, facts, "owner's own speed", speedOf(ctx, s, hostName) != 0.25, true);
            openSession(ctx);
            DesignerKit.click(ctx, "Guests May Change Speed: ON");
            ctx.waitTicks(2);
            expect(f, facts, "speed switched OFF", allows("SPEED"), false);
            CoopSync.put("mp-speed-off", "1");
            CoopSync.await(ctx, "mp-guest-speed2", 120);
            CoopSync.pace(ctx, 1000);
            expect(f, facts, "refused request left the speed", speedOf(ctx, s, guest), 0.25);
            expect(f, facts, "last request", String.valueOf(ModUnderTest.staticCall(REQ, "lastForTest"))
                    .endsWith("-> The owner does not let guests change speed."), true);
            DesignerKit.click(ctx, "Guests May Change Speed: OFF");
            ctx.waitTicks(2);

            // Owner kick from the Session page.
            CoopSync.pace(ctx, 500);
            openSession(ctx);
            expect(f, facts, "clicked Kick", DesignerKit.click(ctx, "Kick"), true);
            expect(f, facts, "guest gone after Kick", paceUntil(ctx, () -> !onServer(ctx, guest), 10_000), true);
            ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            CoopSync.put("mp-kicked", "1");

            CoopSync.await(ctx, "mp-guest-in2", 240);
            long mark2 = LogTap.mark();
            expect(f, facts, "rejoined guest admitted", paceUntil(ctx, () -> logSeen(mark2, "[SimCoop] " + guest + " admitted")
                    || guestsKey().equals(guest + ":true"), 20_000), true);

            // The owner leaves: pause, quit, the warning, Yes.
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new PauseScreen(true)));
            CoopSync.pace(ctx, 300);
            DesignerKit.click(ctx, CommonComponents.disconnectButtonLabel(true).getString());
            CoopSync.pace(ctx, 300);
            expect(f, facts, "quit asks first", confirmText(ctx), "Leave the sim? 1 player will be disconnected.");
            DesignerKit.click(ctx, CommonComponents.GUI_YES.getString());
            boolean left = paceUntil(ctx, () -> ctx.computeOnClient(mc -> mc.level == null), 30_000);
            expect(f, facts, "owner left the world", left, true);
            CoopSync.put("mp-host-left", "1");
            paceUntil(ctx, () -> stub.rooms() == 0, 10_000);
            expect(f, facts, "listing deleted on leave", stub.rooms(), 0);
            expect(f, facts, "co-op traffic flowed through the relay proxy both ways", stub.proxied() >= 1 && stub.bytesToHost() > 0
                    && stub.bytesToGuest() > 0, true);
            expect(f, facts, "no answer of the relay names an address", noAddress(stub), List.of());
            expect(f, facts, "no address in the host's co-op log lines", addressLines(0), List.of());
            String verdict = CoopSync.await(ctx, "mp-guest-done", 180).trim();
            facts.add("guest verdict: " + verdict);
            expect(f, facts, "guest's own checks", verdict, "PASS");
        } finally {
            for (String c : stub.calls("POST /simrooms/join")) {
                facts.add("stub " + c);
            }
            setAllowed("SPEED", true);
            stub.stop();
        }
    }

    // ============================================================================================ 1109-mp-invite

    private static final String IROOM = "Tk Invite Room";
    private static final String REACH = R + "SimReach";
    /** The TOKEN_SECRET run-coop.sh -w gives its wrangler dev relay (never a real one). */
    private static final String E2E_SECRET = "simreach-e2e-secret-not-real";

    /** A relay bearer token exactly as the relay's src/token.ts makes one: base64url(payload).base64url(hmac). */
    private static String mint(String uuid, String name) throws Exception {
        var b64 = java.util.Base64.getUrlEncoder().withoutPadding();
        String body = b64.encodeToString(("{\"uuid\":\"" + uuid + "\",\"name\":\"" + name + "\",\"exp\":"
                + (System.currentTimeMillis() + 3_600_000L) + "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(E2E_SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        return body + "." + b64.encodeToString(mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /** Points the client at run-coop.sh's local relay with its own token, and has SimReach connect again. */
    private static boolean localRelay(ClientGameTestContext ctx, List<String> f, String uuid, String name) throws Exception {
        String port = CoopSync.get("relay-port");
        if (port == null || port.isBlank()) {
            f.add("no local relay: run it with run-coop.sh -s " + INVITE + " -w");
            return false;
        }
        System.setProperty(RELAY, "http://127.0.0.1:" + port.trim());
        token(mint(uuid, name));
        ModUnderTest.staticCall(REACH, "reconnectForTest");
        return true;
    }

    private static boolean reachConnected() { return (Boolean) ModUnderTest.staticCall(REACH, "connectedForTest"); }

    private static int invitesReceived() { return (Integer) ModUnderTest.staticCall(REACH, "receivedForTest"); }

    /** Focuses a box and presses Enter (its wired action runs). */
    private static boolean enterIn(ClientGameTestContext ctx, String label) {
        boolean focused = ctx.computeOnClient(mc -> {
            Screen s = McCompat.screen(mc);
            for (var ch : s == null ? List.<net.minecraft.client.gui.components.events.GuiEventListener>of() : s.children()) {
                if (ch instanceof EditBox b && b.getMessage().getString().equals(label)) {
                    s.setFocused(null); // an earlier Enter took the box's cursor but left it the screen's focus
                    s.setFocused(b);
                    return true;
                }
            }
            return false;
        });
        if (focused) {
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(257)); // GLFW_KEY_ENTER
            ctx.waitTicks(2);
        }
        return focused;
    }

    private static void inviteHost(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        FakeGateway gw = new FakeGateway();
        try {
            CoopSync.put("inv-host-up", "1");
            CoopSync.await(ctx, "inv-guest-up", 900);
            String uuid = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString());
            String hostName = ctx.computeOnClient(mc -> mc.getUser().getName());
            if (!localRelay(ctx, f, uuid, hostName)) {
                return;
            }
            // UPnP against the fake gateway, whose "public" address is loopback here, so the relay's join answer
            // carries an endpoint the guest can really connect to (no LAN pick).
            FakeGateway.externalIp = "127.0.0.1";
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            if (!createRoom(ctx, f, facts, IROOM, PW, 3)) {
                return;
            }
            expect(f, facts, "listed on the local relay", paceUntil(ctx, () -> ModUnderTest.staticCall(HOSTC, "roomIdForTest") != null,
                    20_000), true);
            int port = (Integer) ModUnderTest.staticCall(HOSTC, "port");
            expect(f, facts, "the relay's probe reached the gateway", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(HOSTC, "reachable"), 20_000), true);
            ctx.runOnClient(mc -> mc.getSingleplayerServer().setUsesAuthentication(false));
            CoopSync.put("inv-room", hostName);
            String guest = CoopSync.await(ctx, "inv-off", 300).trim();
            // Guest's setting OFF: not on the reach list, and an invite by name is refused.
            ModUnderTest.staticCall("com.killer560.hub.modusers.ModUsers", "onPresence", new Class<?>[]{String.class, String.class},
                    new Object[]{guest, "cheat"});
            openSession(ctx);
            expect(f, facts, "clicked Invite Players", DesignerKit.click(ctx, "Invite Players"), true);
            CoopSync.pace(ctx, 300);
            expect(f, facts, "Invite page has the by-name box", has(ctx, "Invite by name"), true);
            CoopSync.pace(ctx, 3000);
            expect(f, facts, "OFF: the reach was asked", String.valueOf(ModUnderTest.staticCall(R + "SimRooms", "calls")).contains("POST /simrooms/reach"), true);
            expect(f, facts, "OFF: not reachable", String.valueOf(ModUnderTest.staticCall(R + "SimMultiplayerScreen", "reachableForTest")), "[]");
            setBox(ctx, "Invite by name", guest);
            expect(f, facts, "Enter in the by-name box", enterIn(ctx, "Invite by name"), true);
            boolean refused = paceUntil(ctx, () -> message(ctx).contains("cannot take an invite now"), 10_000);
            expect(f, facts, "OFF: invite refused", refused ? "refused" : message(ctx), "refused");
            CoopSync.put("inv-off-checked", "1");

            // ON: the reach list shows the guest (a mod user here), and its Invite button sends.
            CoopSync.await(ctx, "inv-on", 120);
            CoopSync.pace(ctx, 31_000); // Refresh asks at most once per 30 s
            DesignerKit.click(ctx, "Refresh");
            boolean listed = paceUntil(ctx, () -> String.valueOf(ModUnderTest.staticCall(R + "SimMultiplayerScreen", "reachableForTest"))
                    .equals("[" + guest + "]"), 10_000);
            expect(f, facts, "ON: guest reachable", listed ? "listed" : String.valueOf(ModUnderTest.staticCall(R + "SimMultiplayerScreen",
                    "reachableForTest")), "listed");
            expect(f, facts, "clicked the row's Invite", DesignerKit.click(ctx, "Invite"), true);
            boolean sent = paceUntil(ctx, () -> message(ctx).equals("Invited " + guest + "."), 10_000);
            expect(f, facts, "first invite sent", sent ? "sent" : message(ctx), "sent");
            expect(f, facts, "row now reads Invited", has(ctx, "Invited"), true);
            CoopSync.put("inv-sent1", "1");

            // Declined (nothing comes back); a second invite by name after the 30 s re-invite window.
            CoopSync.await(ctx, "inv-declined", 120);
            expect(f, facts, "guest still not in the room after Decline", onServer(ctx, guest), false);
            CoopSync.pace(ctx, 31_000);
            setBox(ctx, "Invite by name", guest);
            enterIn(ctx, "Invite by name");
            boolean sent2 = paceUntil(ctx, () -> message(ctx).equals("Invited " + guest + "."), 10_000);
            expect(f, facts, "second invite sent", sent2 ? "sent" : message(ctx), "sent");
            long mark = LogTap.mark();
            CoopSync.put("inv-sent2", "1");

            CoopSync.await(ctx, "inv-joined", 240);
            boolean admitted = paceUntil(ctx, () -> logSeen(mark, "[SimCoop] " + guest + " admitted with a ticket")
                    || guestsKey().equals(guest + ":true"), 20_000);
            expect(f, facts, "invited guest admitted with its ticket (no password)", admitted, true);
            CoopSync.put("inv-host-done", "1");
            String verdict = CoopSync.await(ctx, "inv-guest-done", 180).trim();
            facts.add("guest verdict: " + verdict);
            expect(f, facts, "guest's own checks", verdict, "PASS");
        } finally {
            FakeGateway.externalIp = FakeGateway.EXTERNAL_IP;
            System.clearProperty(SSDP);
            gw.stop();
        }
    }

    private static void inviteGuest(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        try {
            CoopSync.put("inv-guest-up", "1");
            CoopSync.await(ctx, "inv-host-up", 900);
            String me = ctx.computeOnClient(mc -> mc.getUser().getName());
            UUID offline = net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(me);
            if (!localRelay(ctx, f, offline.toString(), me)) {
                return;
            }
            expect(f, facts, "Receive Sim Invites defaults ON", invitesOn(), true);
            expect(f, facts, "socket up while ON", paceUntil(ctx, SimInviteWait::connected, 20_000), true);
            CoopSync.await(ctx, "inv-room", 600);

            // OFF: the socket closes, the setting survives a reload, nothing arrives.
            setInvites(ctx, false);
            ModUnderTest.staticCall(CFG, "load");
            expect(f, facts, "OFF survives a reload", invitesOn(), false);
            expect(f, facts, "socket closed while OFF", paceUntil(ctx, () -> !SimInviteWait.connected(), 10_000), true);
            CoopSync.put("inv-off", me);
            CoopSync.await(ctx, "inv-off-checked", 180);
            expect(f, facts, "nothing received while OFF", invitesReceived(), 0);

            setInvites(ctx, true);
            expect(f, facts, "socket back when ON", paceUntil(ctx, SimInviteWait::connected, 20_000), true);
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new TitleScreen()));
            CoopSync.put("inv-on", "1");

            // First invite: the prompt on the title screen, Decline.
            boolean got = paceUntil(ctx, () -> invitesReceived() >= 1, 120_000);
            expect(f, facts, "first invite received", got, true);
            expect(f, facts, "prompt shown", paceUntil(ctx, () -> "ConfirmScreen".equals(screenName(ctx)), 5_000), true);
            expect(f, facts, "prompt text", confirmText(ctx).contains(" invited you to " + IROOM), true);
            expect(f, facts, "clicked Decline", DesignerKit.click(ctx, "Decline"), true);
            CoopSync.pace(ctx, 500);
            expect(f, facts, "Decline: nothing pending", String.valueOf(ModUnderTest.staticCall(REACH, "pending")), "[]");
            expect(f, facts, "Decline: still out of a world", ctx.computeOnClient(mc -> mc.level == null), true);
            CoopSync.put("inv-declined", "1");

            // Second invite: Join, no password asked.
            got = paceUntil(ctx, () -> invitesReceived() >= 2, 120_000);
            expect(f, facts, "second invite received", got, true);
            expect(f, facts, "prompt again", paceUntil(ctx, () -> "ConfirmScreen".equals(screenName(ctx)), 5_000), true);
            ModUnderTest.staticCall(R + "SimRooms", "clearCallsForTest");
            expect(f, facts, "clicked Join", DesignerKit.click(ctx, "Join"), true);
            if (!inWorld(ctx)) {
                f.add("did not join with the invite: " + message(ctx) + " / " + screenName(ctx));
                return;
            }
            expect(f, facts, "isGuest", until(ctx, () -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    R + "SimState", "isGuest", new Class<?>[]{Minecraft.class}, new Object[]{mc}))), 200), true);
            facts.add("relay calls " + ModUnderTest.staticCall(R + "SimRooms", "calls"));
            CoopSync.put("inv-joined", me);
            CoopSync.await(ctx, "inv-host-done", 120);
        } finally {
            try {
                setInvites(ctx, true);
            } catch (Throwable ignored) {
                // cleanup
            }
            CoopSync.put("inv-guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
            CoopSync.pace(ctx, 1000);
        }
    }

    // ============================================================================================ 1120-mp-proxy

    private static final String XROOM = "Tk Proxy Room";
    private static final String LISTED = "Listed: friends join through the private relay; nobody sees anyone's IP address.";
    private static final java.util.regex.Pattern IPV4 = java.util.regex.Pattern.compile("\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b");

    private static int joinCalls() {
        int n = 0;
        for (Object c : (List<?>) ModUnderTest.staticCall(R + "SimRooms", "calls")) {
            if (String.valueOf(c).startsWith("POST /simrooms/join")) {
                n++;
            }
        }
        return n;
    }

    private static boolean shareIpOn() {
        return (Boolean) ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "shareIp", new Class<?>[]{}, new Object[]{});
    }

    private static void setShareIp(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "setShareIp",
                new Class<?>[]{boolean.class}, new Object[]{on}));
    }

    /** The relay's answer to a co-op call made straight from the test (bearer = this client's minted token). */
    private static String relayCall(String method, String path, String body, String uuid, String name) throws Exception {
        var b = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + CoopSync.get("relay-port").trim() + path))
                .header("authorization", "Bearer " + mint(uuid, name)).header("content-type", "application/json");
        b = method.equals("GET") ? b.GET() : b.POST(java.net.http.HttpRequest.BodyPublishers.ofString(body));
        return java.net.http.HttpClient.newHttpClient().send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body();
    }

    /** Answers of the stub's room list that carry an address (an IPv4 or an endpoint/host field): must be none. */
    private static List<String> noAddress(SimRoomsStub stub) {
        List<String> out = new ArrayList<>();
        for (String a : stub.answers()) {
            if (IPV4.matcher(a).find() || a.contains("endpoint") || a.contains("\"host\"") || a.contains("direct")) out.add(a);
        }
        return out;
    }

    /** Mod log lines of the co-op transport that carry anything shaped like an IPv4 address (must be none). */
    private static List<String> addressLines(long mark) {
        List<String> out = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            if ((l.contains("[SimCoop]") || l.contains("[SimProxy]") || l.contains("[SimRooms]")) && IPV4.matcher(l).find()) {
                out.add(l.length() > 160 ? l.substring(0, 160) : l);
            }
        }
        return out;
    }

    /**
     * coopproxy-1120 host: UPnP off (no gateway named), so the room lists its own gateway port and the local relay's probe
     * reaches it on loopback. PROXY: the guest plays through the relay; FULL (relay run with SIMPROXY_MONTHLY_CPU_MS:1,
     * Share My IP off): nobody gets in; SHARE (same relay, Share My IP on): the guest joins directly after its Yes.
     */
    private static void proxyHost(ClientGameTestContext ctx, List<String> f, List<String> facts, String mode) throws Exception {
        String k = mode + "-";
        try {
            CoopSync.put(k + "host-up", "1");
            CoopSync.await(ctx, k + "guest-up", 900);
            String uuid = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString());
            String hostName = ctx.computeOnClient(mc -> mc.getUser().getName());
            if (!localRelay(ctx, f, uuid, hostName)) {
                return;
            }
            System.clearProperty(SSDP);
            setShareIp(ctx, mode.equals(SHARE));
            expect(f, facts, "Share My IP as set", shareIpOn(), mode.equals(SHARE));
            long mark = LogTap.mark();
            if (!createRoom(ctx, f, facts, XROOM, PW, 3)) {
                return;
            }
            expect(f, facts, "listed on the local relay", paceUntil(ctx, () -> ModUnderTest.staticCall(HOSTC, "roomIdForTest") != null,
                    20_000), true);
            expect(f, facts, "the relay's probe reached the gateway", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(HOSTC, "reachable"),
                    20_000), true);
            expect(f, facts, "list line", ModUnderTest.staticCall(HOSTC, "listLine"), LISTED);
            String c = String.valueOf(ModUnderTest.staticCall(R + "SimRooms", "calls"));
            expect(f, facts, "room created on the relay", c.contains("POST /simrooms/create"), true);
            expect(f, facts, "gateway port known", (Integer) ModUnderTest.staticCall(HOSTC, "coopPort") > 0, true);
            ctx.runOnClient(mc -> mc.getSingleplayerServer().setUsesAuthentication(false));
            CoopSync.put(k + "room", hostName);
            if (mode.equals(FULL)) {
                String verdict = CoopSync.await(ctx, k + "guest-done", 240).trim();
                facts.add("guest verdict: " + verdict);
                expect(f, facts, "guest's own checks", verdict, "PASS");
                expect(f, facts, "nobody joined the host", ctx.computeOnClient(mc -> mc.getSingleplayerServer().getPlayerList()
                        .getPlayerCount()), 1);
                expect(f, facts, "no guest session reached the gateway", ModUnderTest.staticCall(R + "SimProxy", "hostSessionsForTest"), 0);
                expect(f, facts, "no address in the host's co-op log lines", addressLines(mark), List.of());
                return;
            }
            String guest = CoopSync.await(ctx, k + "guest-in", 300).trim();
            expect(f, facts, "guest admitted with its ticket", paceUntil(ctx, () -> logSeen(mark, "[SimCoop] " + guest + " admitted with a ticket")
                    || guestsKey().equals(guest + ":true"), 20_000), true);
            expect(f, facts, "the guest came in through the gateway", paceUntil(ctx, () -> logSeen(mark, "[SimProxy] guest session opened"),
                    10_000), true);
            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            double[] p0 = posOf(ctx, s, guest);
            CoopSync.put(k + "move", p0 == null ? "none" : "1");
            CoopSync.await(ctx, k + "moved", 180);
            double[] p1 = posOf(ctx, s, guest);
            double moved = p0 == null || p1 == null ? -1 : Math.hypot(p1[0] - p0[0], p1[2] - p0[2]);
            facts.add(String.format("guest moved %.2f blocks on the host's server", moved));
            expect(f, facts, "guest moved on the host's server", moved > 1.0, true);
            expect(f, facts, "no address in the host's co-op log lines", addressLines(mark), List.of());
            CoopSync.put(k + "host-done", "1");
            String verdict = CoopSync.await(ctx, k + "guest-done", 180).trim();
            facts.add("guest verdict: " + verdict);
            expect(f, facts, "guest's own checks", verdict, "PASS");
        } finally {
            setShareIp(ctx, false);
        }
    }

    private static void proxyGuest(ClientGameTestContext ctx, List<String> f, List<String> facts, String mode) throws Exception {
        String k = mode + "-";
        try {
            CoopSync.put(k + "guest-up", "1");
            CoopSync.await(ctx, k + "host-up", 900);
            String me = ctx.computeOnClient(mc -> mc.getUser().getName());
            UUID offline = net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(me);
            if (!localRelay(ctx, f, offline.toString(), me)) {
                return;
            }
            expect(f, facts, "guest's own Share My IP is OFF by default", shareIpOn(), false);
            String hostName = CoopSync.await(ctx, k + "room", 600).trim();
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(new TitleScreen())));
            CoopSync.pace(ctx, 300);
            DesignerKit.click(ctx, "Join");
            String want = "[" + SimMcv.mc() + "] [Locked] " + XROOM + "  -  " + hostName;
            boolean row = paceUntil(ctx, () -> {
                String l = rowLabel(ctx, "[Locked] " + XROOM);
                if (l == null) {
                    DesignerKit.click(ctx, "Refresh");
                }
                return l != null && l.startsWith(want);
            }, 30_000);
            expect(f, facts, "room row (own version tag)", row ? "found" : rowLabel(ctx, "[Locked] " + XROOM), "found");
            String label = rowLabel(ctx, "[Locked] " + XROOM);
            expect(f, facts, "row shows the relay path", label != null && label.endsWith("  [Relay]"), true);
            // Privacy on the wire: the room list and a join answer carry no address (the test asks the relay itself).
            String list = relayCall("GET", "/simrooms/list?mc=" + SimMcv.mc() + "&all=1", null, offline.toString(), me);
            expect(f, facts, "room list has the room", list.contains(XROOM), true);
            expect(f, facts, "room list names no address", IPV4.matcher(list).find() || list.contains("endpoint")
                    || list.contains("\"host\""), false);
            expect(f, facts, "room list says share=" + mode.equals(SHARE), list.contains("\"share\":" + mode.equals(SHARE)), true);
            ModUnderTest.staticCall(R + "SimRooms", "clearCallsForTest");
            clickRow(ctx, "[Locked] " + XROOM);
            setBox(ctx, "Password", PW);
            pressJoin(ctx);
            if (mode.equals(FULL)) {
                String full = "The co-op relay is full for this month.";
                expect(f, facts, "full-this-month text", paceUntil(ctx, () -> message(ctx).equals(full), 30_000) ? full : message(ctx), full);
                expect(f, facts, "relay refused as FULL", logSeen(mark, "[SimCoop] relay join failed: FULL"), true);
                CoopSync.pace(ctx, 3000);
                expect(f, facts, "Share My IP off: no direct-connection prompt", "ConfirmScreen".equals(screenName(ctx)), false);
                expect(f, facts, "Share My IP off: one join call only (no direct ticket)", joinCalls(), 1);
                expect(f, facts, "never connected", ctx.computeOnClient(mc -> mc.level == null && mc.getCurrentServer() == null), true);
                expect(f, facts, "no join path logged", logSeen(mark, "[SimCoop] join path:"), false);
                expect(f, facts, "no address in the guest's co-op log lines", addressLines(mark), List.of());
                return;
            }
            if (mode.equals(SHARE)) {
                expect(f, facts, "direct-connection prompt", paceUntil(ctx, () -> "ConfirmScreen".equals(screenName(ctx)), 30_000), true);
                String notice = (String) dev.testkit.gametest.mod.Mod.field(R + "SimMultiplayerScreen", "DIRECT_NOTICE");
                expect(f, facts, "prompt carries the IP notice", confirmText(ctx).contains(notice), true);
                expect(f, facts, "relay refused as FULL first", logSeen(mark, "[SimCoop] relay join failed: FULL"), true);
                CoopSync.pace(ctx, 3000);
                expect(f, facts, "not connected before the click", ctx.computeOnClient(mc -> mc.level == null && mc.getCurrentServer() == null), true);
                expect(f, facts, "no direct ticket before the click (one join call)", joinCalls(), 1);
                expect(f, facts, "clicked Yes", DesignerKit.click(ctx, CommonComponents.GUI_YES.getString()), true);
            }
            if (!inWorld(ctx)) {
                f.add("did not join: " + message(ctx) + " / " + screenName(ctx));
                return;
            }
            String server = ctx.computeOnClient(mc -> mc.getCurrentServer() == null ? null : mc.getCurrentServer().ip);
            expect(f, facts, "vanilla connected to the local tunnel port", server != null && server.startsWith("127.0.0.1:"), true);
            String path = mode.equals(SHARE) ? "Direct" : "Relay";
            expect(f, facts, "join path", logSeen(mark, "[SimCoop] join path: " + path), true);
            if (mode.equals(SHARE)) {
                expect(f, facts, "the direct ticket was asked after Yes (second join call)", joinCalls(), 2);
            }
            expect(f, facts, "isGuest", until(ctx, () -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    R + "SimState", "isGuest", new Class<?>[]{Minecraft.class}, new Object[]{mc}))), 200), true);
            CoopSync.put(k + "guest-in", me);
            String go = CoopSync.await(ctx, k + "move", 120).trim();
            expect(f, facts, "host sees me", go, "1");
            long[] a = (long[]) ModUnderTest.staticCall(R + "SimProxy", "statsForTest");
            long t0 = System.currentTimeMillis();
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                mc.options.keyUp.setDown(true);
            });
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.options.keyUp.setDown(false));
            CoopSync.pace(ctx, 30_000); // a 30 s window in the sim: the measured messages a second per guest
            long[] b = (long[]) ModUnderTest.staticCall(R + "SimProxy", "statsForTest");
            double secs = (System.currentTimeMillis() - t0) / 1000.0;
            expect(f, facts, "still connected after walking", ctx.computeOnClient(mc -> mc.level != null), true);
            if (a == null || b == null) {
                f.add("no stream stats");
            } else {
                long out = b[0] - a[0], in = b[1] - a[1];
                facts.add(String.format("MEASURE %s frames over %.1f s: %d out (%.1f / s), %d in (%.1f / s), total %.1f / s, resumes %d",
                        path, secs, out, out / secs, in, in / secs, (out + in) / secs, b[3]));
                expect(f, facts, "bytes flowed both ways through the " + path.toLowerCase() + " stream", out > 20 && in > 20, true);
            }
            expect(f, facts, "no address in the guest's co-op log lines", addressLines(mark), List.of());
            CoopSync.put(k + "moved", "1");
            CoopSync.await(ctx, k + "host-done", 120);
        } finally {
            ctx.runOnClient(mc -> mc.options.keyUp.setDown(false));
            CoopSync.put(k + "guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
            CoopSync.pace(ctx, 1000);
        }
    }

    /** 1120-mp-persist-shareip: default OFF, the switch saves and loads back, the file carries it, and it has its tooltip. */
    private static void persist(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        java.nio.file.Path file = (java.nio.file.Path) dev.testkit.gametest.mod.Mod.field(CFG, "CONFIG_PATH");
        try {
            setShareIp(ctx, true);
            expect(f, facts, "file says shareIp true", java.nio.file.Files.readString(file).replace(" ", "").contains("\"shareIp\":true"), true);
            ModUnderTest.staticCall(CFG, "load");
            expect(f, facts, "ON survives a reload", shareIpOn(), true);
            setShareIp(ctx, false);
            ModUnderTest.staticCall(CFG, "load");
            expect(f, facts, "OFF survives a reload", shareIpOn(), false);
            java.nio.file.Files.deleteIfExists(file);
            ModUnderTest.staticCall(CFG, "load");
            expect(f, facts, "defaults OFF with no file", shareIpOn(), false);
            String tip = String.valueOf(ModUnderTest.staticCall("com.killer560.hub.gui.SettingTooltips", "describe",
                    new Class<?>[]{String.class, String.class}, new Object[]{"Sim Settings", "Share My IP (direct connection): OFF"}));
            facts.add("tooltip: " + tip);
            expect(f, facts, "tooltip says friends can see the IP", tip.contains("relay is full or down") && tip.contains("see your IP address"), true);
        } finally {
            setShareIp(ctx, false);
        }
    }

    private static double[] posOf(ClientGameTestContext ctx, MinecraftServer s, String name) {
        return GuestPlayer.onServer(ctx, s, () -> {
            ServerPlayer p = s.getPlayerList().getPlayerByName(name);
            return p == null ? null : new double[]{p.getX(), p.getY(), p.getZ()};
        });
    }

    private static boolean invitesOn() {
        return (Boolean) ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "receiveInvites", new Class<?>[]{}, new Object[]{});
    }

    private static void setInvites(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "setReceiveInvites",
                new Class<?>[]{boolean.class}, new Object[]{on}));
    }

    /** Small named suppliers for paceUntil. */
    private static final class SimInviteWait {
        static boolean connected() { return reachConnected(); }
    }

    private static void twoGuest(ClientGameTestContext ctx, List<String> f, List<String> facts) {
        CoopSync.put("mp-guest-up", "1");
        int stubPort = Integer.parseInt(CoopSync.await(ctx, "mp-host-up", 900).trim());
        System.setProperty(RELAY, "http://127.0.0.1:" + stubPort);
        String me = ctx.computeOnClient(mc -> mc.getUser().getName());
        UUID offline = net.minecraft.core.UUIDUtil.createOfflinePlayerUUID(me);
        token(offline.toString());
        String hostName = CoopSync.await(ctx, "mp-room", 600).trim();
        try {
            // Join page: the room, a wrong password, the right one.
            ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(new TitleScreen())));
            CoopSync.pace(ctx, 300);
            DesignerKit.click(ctx, "Join");
            String want = "[" + SimMcv.mc() + "] [Locked] " + ROOM + "  -  " + hostName + "  1/3";
            boolean row = paceUntil(ctx, () -> {
                String l = rowLabel(ctx, "[Locked] " + ROOM);
                if (l == null) {
                    DesignerKit.click(ctx, "Refresh");
                }
                return l != null && l.startsWith(want);
            }, 30_000);
            expect(f, facts, "room row on the Join page", row ? "found" : rowLabel(ctx, "[Locked] " + ROOM), "found");
            clickRow(ctx, "[Locked] " + ROOM);
            setBox(ctx, "Password", "wrong-one");
            pressJoin(ctx);
            paceUntil(ctx, () -> message(ctx).equals("Wrong password."), 10_000);
            expect(f, facts, "wrong password", message(ctx), "Wrong password.");
            expect(f, facts, "password box for the right one", setBox(ctx, "Password", PW), true);
            expect(f, facts, "clicked Join (right password)", pressJoin(ctx), true);
            facts.add("after the click: " + message(ctx) + " / " + screenName(ctx));
            if (!inWorld(ctx)) {
                f.add("did not join with the right password: " + message(ctx) + " / " + screenName(ctx));
                return;
            }
            // The hello comes a few ticks after the world opens.
            expect(f, facts, "isGuest", until(ctx, () -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    R + "SimState", "isGuest", new Class<?>[]{Minecraft.class}, new Object[]{mc}))), 200), true);
            CoopSync.put("mp-guest-in", me);
            CoopSync.await(ctx, "mp-admit-checked", 120);
            expect(f, facts, "still connected after the admit window", ctx.computeOnClient(mc -> mc.level != null), true);
            if (termRun) {
                String bad = "";
                for (String label : new String[]{"T1", "T2"}) {
                    CoopSync.await(ctx, "tm-ready-" + label, 120);
                    CoopSync.pace(ctx, 1500);
                    boolean auto = label.equals("T2");
                    ctx.runOnClient(mc -> {
                        Object cfg = ModUnderTest.config("com.killer560.hub.terminals.TerminalSolverConfig");
                        ModUnderTest.set(cfg, "setEnabled", true);
                        ModUnderTest.set(cfg, "setPanesEnabled", true);
                        ModUnderTest.set(cfg, "setAutoTerminalsEnabled", auto);
                        ModUnderTest.set(cfg, "setAutoPanesEnabled", auto);
                    });
                    long tmark = LogTap.mark();
                    double[] at = (double[]) ModUnderTest.staticCall(STATIONS, "position", new Class<?>[]{int.class, String.class},
                            new Object[]{1, label});
                    boolean clicked = ctx.computeOnClient(mc -> {
                        for (net.minecraft.world.entity.decoration.ArmorStand s : mc.level.getEntitiesOfClass(
                                net.minecraft.world.entity.decoration.ArmorStand.class,
                                new net.minecraft.world.phys.AABB(at[0] - 1, at[1] - 1, at[2] - 1, at[0] + 1, at[1] + 1, at[2] + 1))) {
                            if (s.getCustomName() != null && s.getCustomName().getString().contains("Inactive Terminal")) {
                                mc.gameMode.interact(mc.player, s, new net.minecraft.world.phys.EntityHitResult(s,
                                        s.position().add(0, 1, 0)), net.minecraft.world.InteractionHand.MAIN_HAND);
                                return true;
                            }
                        }
                        return false;
                    });
                    expect(f, facts, label + ": the guest sees an Inactive Terminal stand", clicked, true);
                    boolean open = paceUntil(ctx, () -> ctx.computeOnClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu),
                            8_000);
                    expect(f, facts, label + ": the terminal window opened on the guest", open, true);
                    if (!auto && open) {
                        // By hand: every red pane in the grid, a few a tick (the window's own click limit is 5 per 10 ticks).
                        for (int round = 0; round < 40; round++) {
                            Boolean left = ctx.computeOnClient(mc -> {
                                var menu = mc.player.containerMenu;
                                if (menu == mc.player.inventoryMenu) {
                                    return null;
                                }
                                for (int i = 0; i < menu.slots.size() - 36; i++) {
                                    if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(menu.getSlot(i).getItem().getItem()).getPath()
                                            .equals("red_stained_glass_pane")) {
                                        mc.gameMode.handleContainerInput(menu.containerId, i, 0,
                                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                                        return true;
                                    }
                                }
                                return false;
                            });
                            if (left == null || !left) {
                                break;
                            }
                            CoopSync.pace(ctx, 400);
                        }
                    }
                    boolean told = paceUntil(ctx, () -> logSeen(tmark, "activated a terminal!"), 90_000);
                    expect(f, facts, label + ": 'activated a terminal!' announced to the guest", told, true);
                    if (!told) {
                        bad += label + " ";
                    }
                }
                CoopSync.put("tm-guest-done", bad.isEmpty() ? "PASS" : "FAIL " + bad);
            }
            if (clearRun) {
                for (String cmd : new String[]{"item superboom_tnt", "speed 250", "simwhere"}) {
                    expect(f, facts, "/" + cmd + " taken as a guest command", ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                            R + "SimGuestCommands", "handle", new Class<?>[]{String.class}, new Object[]{cmd})), true);
                    CoopSync.pace(ctx, 400);
                }
                CoopSync.put("mp-cmds-sent", "1");
                // The Infinileap: asked for as /item infinileap, used with a right click, the host's head picked.
                ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimGuestCommands", "handle", new Class<?>[]{String.class},
                        new Object[]{"item infinileap"}));
                boolean has = paceUntil(ctx, () -> ctx.computeOnClient(mc -> {
                    for (int i = 0; i < 9; i++) {
                        if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("InfiniLeap")) {
                            return true;
                        }
                    }
                    return false;
                }), 10_000);
                expect(f, facts, "guest holds an Infinileap from /item infinileap", has, true);
                CoopSync.put("lp-guest-has", "1");
                CoopSync.await(ctx, "lp-guest-go", 120);
                CoopSync.pace(ctx, 800);
                long lmark = LogTap.mark();
                ctx.runOnClient(mc -> {
                    for (int i = 0; i < 9; i++) {
                        if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("InfiniLeap")) {
                            mc.player.getInventory().setSelectedSlot(i);
                        }
                    }
                });
                ctx.waitTicks(4);
                ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND));
                boolean open = paceUntil(ctx, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null
                        && McCompat.screen(mc).getTitle().getString().equals("Spirit Leap")), 8_000);
                expect(f, facts, "the leap window opened on the guest", open, true);
                ctx.runOnClient(mc -> {
                    var menu = mc.player.containerMenu;
                    for (int i = 0; i < menu.slots.size() - 36; i++) {
                        if (menu.getSlot(i).getItem().is(net.minecraft.world.item.Items.PLAYER_HEAD)) {
                            mc.gameMode.handleContainerInput(menu.containerId, i, 0,
                                    net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                            return;
                        }
                    }
                });
                CoopSync.put("lp-guest-clicked", "1");
                expect(f, facts, "'You have teleported to' line", paceUntil(ctx, () -> logSeen(lmark, "You have teleported to"), 8_000), true);
                CoopSync.await(ctx, "lp-host-done", 120);
            }

            // Session page through the pause menu's "Sim Session".
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new PauseScreen(true)));
            CoopSync.pace(ctx, 300);
            expect(f, facts, "pause menu has Sim Session", DesignerKit.click(ctx, "Sim Session"), true);
            CoopSync.pace(ctx, 300);
            expect(f, facts, "Session page", screenName(ctx), "SimMultiplayerScreen");
            expect(f, facts, "guest buttons", has(ctx, "Teleport to Owner") && has(ctx, "Fly ON") && has(ctx, "Apply My Loadout")
                    && has(ctx, "Leave") && !has(ctx, "Close Room") && !has(ctx, "Create Room"), true);
            long mark = LogTap.mark();
            setBox(ctx, "Speed (100-500)", "250");
            enterIn(ctx, "Speed (100-500)");
            expect(f, facts, "request sent", message(ctx), "Asked the owner: Speed.");
            expect(f, facts, "owner's answer", paceUntil(ctx, () -> chatSeen(mark, "[Sim] Speed set to 250."), 10_000), true);
            CoopSync.put("mp-guest-speed1", "1");
            CoopSync.await(ctx, "mp-speed-off", 120);
            long mark2 = LogTap.mark();
            setBox(ctx, "Speed (100-500)", "300");
            enterIn(ctx, "Speed (100-500)");
            expect(f, facts, "refused", paceUntil(ctx, () -> chatSeen(mark2, "[Sim] The owner does not let guests change speed."),
                    10_000), true);
            CoopSync.put("mp-guest-speed2", "1");

            // Kicked: the ended screen, then back to the sim menu.
            boolean ended = paceUntil(ctx, () -> "SimSessionEndedScreen".equals(screenName(ctx)), 60_000);
            expect(f, facts, "ended screen after the kick", ended, true);
            expect(f, facts, "kick reason", ModUnderTest.staticCall(R + "SimGuest", "endedForTest"), "the owner kicked you");
            expect(f, facts, "clicked Back to Sim Menu", DesignerKit.click(ctx, "Back to Sim Menu"), true);
            CoopSync.pace(ctx, 300);
            String after = screenName(ctx);
            expect(f, facts, "a sim menu after Back", after != null && !after.equals("SimSessionEndedScreen")
                    && !after.equals("TitleScreen"), true);
            facts.add("after Back: " + after);
            CoopSync.await(ctx, "mp-kicked", 60);

            // Rejoin, then the owner leaves.
            ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(new TitleScreen())));
            CoopSync.pace(ctx, 300);
            DesignerKit.click(ctx, "Join");
            paceUntil(ctx, () -> rowLabel(ctx, "[Locked] " + ROOM) != null, 20_000);
            clickRow(ctx, "[Locked] " + ROOM);
            setBox(ctx, "Password", PW);
            pressJoin(ctx);
            if (!inWorld(ctx)) {
                f.add("rejoin failed: " + message(ctx) + " / " + screenName(ctx));
                return;
            }
            CoopSync.put("mp-guest-in2", me);
            boolean ended2 = paceUntil(ctx, () -> "SimSessionEndedScreen".equals(screenName(ctx)), 90_000);
            expect(f, facts, "ended screen after the owner left", ended2, true);
            expect(f, facts, "leave reason", ModUnderTest.staticCall(R + "SimGuest", "endedForTest"), "the owner left");
            String line = ctx.computeOnClient(mc -> {
                Screen sc = McCompat.screen(mc);
                return sc == null ? null : (String) ModUnderTest.call(sc, "line", new Class<?>[]{}, new Object[]{});
            });
            expect(f, facts, "ended line", line, "Session ended: the owner left");
        } finally {
            CoopSync.put("mp-guest-done", f.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", f));
            CoopSync.pace(ctx, 1000);
        }
    }

    private static boolean inWorld(ClientGameTestContext ctx) {
        return paceUntil(ctx, () -> ctx.computeOnClient(mc -> mc.player != null && mc.level != null)
                && ctx.computeOnClient(mc -> McCompat.screen(mc) == null || !(McCompat.screen(mc)
                instanceof net.minecraft.client.gui.screens.ConnectScreen)), 60_000)
                && ctx.computeOnClient(mc -> mc.player != null);
    }

    private static boolean onServer(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> mc.getSingleplayerServer() != null
                && mc.getSingleplayerServer().getPlayerList().getPlayerByName(name) != null);
    }

    private static double speedOf(ClientGameTestContext ctx, MinecraftServer s, String name) {
        return GuestPlayer.onServer(ctx, s, () -> {
            ServerPlayer p = s.getPlayerList().getPlayerByName(name);
            return p == null ? -1 : p.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue();
        });
    }

    // ============================================================================================ shared

    /** Points the room list at the stub and logs in as this client's own uuid (the stub's token). Returns the uuid. */
    private static String relay(ClientGameTestContext ctx, SimRoomsStub stub) {
        System.setProperty(RELAY, stub.base());
        String uuid = ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString());
        stub.name(uuid, ctx.computeOnClient(mc -> mc.getUser().getName()));
        token(uuid);
        return uuid;
    }

    private static void token(String t) {
        ModUnderTest.staticCall("com.killer560.hub.relay.RelayCalls", "setTokenForTest", new Class<?>[]{String.class}, new Object[]{t});
    }

    /** Create from the title: the Create page's boxes and Max, Create Room, the F7 boss opening, hosting. */
    private static boolean createRoom(ClientGameTestContext ctx, List<String> f, List<String> facts, String name, String pw, int max) {
        ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(new TitleScreen())));
        ctx.waitTicks(3);
        setBox(ctx, "Room Name", name);
        setBox(ctx, "Password (optional)", pw);
        // A 2..5 slider since coopsim-ui-1110: click the track at the value's place (4 stops, knob 6 px wide).
        double[] box = ctx.computeOnClient(mc -> {
            AbstractWidget w = first(mc, l -> l.startsWith("Max Players: "));
            return w == null ? null : new double[]{w.getX(), w.getY() + w.getHeight() / 2.0, w.getWidth()};
        });
        if (box != null) {
            DesignerKit.clickAt(ctx, box[0] + 3 + (box[2] - 6) * (max - 2) / 3.0, box[1], 0);
        }
        expect(f, facts, "Max Players", rowLabel(ctx, "Max Players: "), "Max Players: " + max);
        if (clearRun) {
            Scenario.ensureRoomDatabase(ctx);   // Clear plans a real floor; offline the database never loads by itself
        }
        long mark = LogTap.mark();
        DesignerKit.click(ctx, "Create Room");
        String msg = message(ctx);
        if (!msg.isEmpty()) {
            f.add("Create Room said: " + msg);
            return false;
        }
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        boolean up = paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(HOSTC, "hosting"), 120_000);
        expect(f, facts, "hosting after Create", up, true);
        if (clearRun) {
            expect(f, facts, "room sim floor built", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(R + "SimState",
                    "isGeneratedFloor") && !(Boolean) ModUnderTest.staticCall(SIM, "isBuilding"), 120_000), true);
            expect(f, facts, "no boss fight at Clear", (Boolean) ModUnderTest.staticCall(FIGHT, "running"), false);
        } else {
            expect(f, facts, "boss sim running", (Boolean) ModUnderTest.staticCall(FIGHT, "running"), true);
        }
        expect(f, facts, "hosting line", logSeen(mark, "[SimCoop] hosting \"" + name + "\" on port"), true);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 600);
        return up;
    }

    // ============================================================================================ 1111-mp-startat

    private static final String[] START_KEYS = {"CLEAR", "P1", "P2", "I4", "S1", "S2", "S3", "S4", "CORE", "P4", "P5"};
    private static final List<String> START_LABELS = List.of("Clear", "P1 Maxor", "P2 Storm", "P2 Death (i4)", "P3 Section 1", "P3 Section 2",
            "P3 Section 3", "P3 Section 4", "P3 Core", "P4 Necron", "P5 Dragons");

    /**
     * The leaper is moved 10 blocks off by the server, right-clicks its Infinileap (in its own client when {@code onGuestSide}
     * is false, i.e. the host's; the guest's click is done by its own JVM, which this waits for through CoopSync) and picks the
     * other player's head. True when the leaper ends within 6 blocks of the other.
     */
    private static boolean leapTest(ClientGameTestContext ctx, MinecraftServer ms, String leaper, String host, String guest,
            boolean guestLeaps) {
        String other = leaper.equals(host) ? guest : host;
        GuestPlayer.onServer(ctx, ms, () -> {
            ServerPlayer l = ms.getPlayerList().getPlayerByName(leaper);
            ServerPlayer o = ms.getPlayerList().getPlayerByName(other);
            l.teleportTo((net.minecraft.server.level.ServerLevel) o.level(), o.getX() + 10, o.getY(), o.getZ(), java.util.Set.of(),
                    0f, 0f, false);
            return null;
        });
        if (guestLeaps) {
            CoopSync.put("lp-guest-go", "1");
        } else {
            ctx.runOnClient(mc -> {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("InfiniLeap")) {
                        mc.player.getInventory().setSelectedSlot(i);
                    }
                }
            });
            ctx.waitTicks(4);
            ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND));
            boolean open = paceUntil(ctx, () -> ctx.computeOnClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu
                    && McCompat.screen(mc) != null && McCompat.screen(mc).getTitle().getString().equals("Spirit Leap")), 8_000);
            if (!open) {
                return false;
            }
            ctx.runOnClient(mc -> {
                var menu = mc.player.containerMenu;
                for (int i = 0; i < menu.slots.size() - 36; i++) {
                    if (menu.getSlot(i).getItem().is(net.minecraft.world.item.Items.PLAYER_HEAD)) {
                        mc.gameMode.handleContainerInput(menu.containerId, i, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                        return;
                    }
                }
            });
        }
        if (guestLeaps) {
            CoopSync.await(ctx, "lp-guest-clicked", 60);
        }
        return paceUntil(ctx, () -> GuestPlayer.onServer(ctx, ms, () -> {
            ServerPlayer l = ms.getPlayerList().getPlayerByName(leaper);
            ServerPlayer o = ms.getPlayerList().getPlayerByName(other);
            return l.position().distanceTo(o.position()) < 6;
        }), 8_000);
    }

    private static String startName() {
        return (String) ModUnderTest.call(ModUnderTest.staticCall(CFG, "get"), "startName", new Class<?>[]{}, new Object[]{});
    }

    private static void startAt(ClientGameTestContext ctx, List<String> f, List<String> facts) throws Exception {
        SimRoomsStub stub = new SimRoomsStub();
        FakeGateway gw = new FakeGateway();
        try {
            String hostUuid = relay(ctx, stub);
            System.setProperty(SSDP, "127.0.0.1:" + gw.ssdpPort());
            ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(new TitleScreen())));
            ctx.waitTicks(3);
            AbstractWidget dd = ctx.computeOnClient(mc -> first(mc, l -> l.startsWith("Start at: ")));
            if (dd == null) {
                f.add("no Start at drop-down on the Create page");
                return;
            }
            expect(f, facts, "drop-down class", dd.getClass().getSimpleName(), "DropdownWidget");
            @SuppressWarnings("unchecked")
            List<String> labels = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.call(dd, "optionLabels",
                    new Class<?>[]{}, new Object[]{}));
            expect(f, facts, "choices: Clear first, then every section", labels, START_LABELS);
            for (int i = 0; i < START_KEYS.length; i++) {
                int at = i;
                ctx.runOnClient(mc -> ModUnderTest.call(dd, "choose", new Class<?>[]{int.class}, new Object[]{at}));
                expect(f, facts, "picked " + START_LABELS.get(i), startName(), START_KEYS[i]);
                ModUnderTest.staticCall(CFG, "load");
                expect(f, facts, START_LABELS.get(i) + " survives a reload", startName(), START_KEYS[i]);
            }
            ctx.runOnClient(mc -> ModUnderTest.call(dd, "choose", new Class<?>[]{int.class}, new Object[]{0}));
            expect(f, facts, "Clear picked for Create", startName(), "CLEAR");
            clearRun = true;
            if (!createRoom(ctx, f, facts, "Tk Clear Room", "", 3)) {
                return;
            }
            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            UUID host = ctx.computeOnClient(mc -> mc.player.getUUID());
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            String code0 = (String) ModUnderTest.staticCall(R + "SimState", "mapCode");
            expect(f, facts, "a floor map is loaded", code0 != null && !code0.isEmpty(), true);
            GuestPlayer g = GuestPlayer.joinBesideHost(ctx, s, host, "TkClearGuest", at.add(2, 0, 0));
            expect(f, facts, "fake guest present in the clear", g.listed(), true);
            // The room is listed: the guest is served only with its ticket (coopgate-1213).
            String ticket = stub.issue(hostUuid, g.entity().getUUID().toString(), "TkClearGuest");
            GuestPlayer.onServer(ctx, s, () -> ModUnderTest.staticCall(HOSTC, "acked", new Class<?>[]{ServerPlayer.class, String.class},
                    new Object[]{g.entity(), ticket}));
            expect(f, facts, "clear guest admitted", paceUntil(ctx, () -> guestsKey().equals("TkClearGuest:true"), 15_000), true);
            expect(f, facts, "Take Items request answered", request(ctx, s, g, "ITEM", "SUPERBOOM_TNT"), "Gave SUPERBOOM_TNT.");
            expect(f, facts, "Superboom TNT comes as a full stack", GuestPlayer.onServer(ctx, s, () -> {
                int n = 0;
                for (int i = 0; i < g.entity().getInventory().getContainerSize(); i++) {
                    var st = g.entity().getInventory().getItem(i);
                    if (st.is(net.minecraft.world.item.Items.TNT)) {
                        n = Math.max(n, st.getCount());
                    }
                }
                return n;
            }), 64);
            expect(f, facts, "COMMAND request refused outside the list", request(ctx, s, g, "COMMAND", "stop"),
                    "/stop is not a sim command.");
            // Live "Move everyone to": a boss section, then back to Clear (a fresh floor, the fight ended).
            ctx.runOnClient(mc -> ModUnderTest.staticCall(HOSTC, "moveTo", new Class<?>[]{Minecraft.class, String.class},
                    new Object[]{mc, "P1"}));
            expect(f, facts, "Move to P1 starts the boss", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(FIGHT, "running"),
                    120_000), true);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(HOSTC, "moveTo", new Class<?>[]{Minecraft.class, String.class},
                    new Object[]{mc, "CLEAR"}));
            boolean back = paceUntil(ctx, () -> !(Boolean) ModUnderTest.staticCall(FIGHT, "running")
                    && !code0.equals(ModUnderTest.staticCall(R + "SimState", "mapCode")), 120_000);
            expect(f, facts, "Move to Clear ends the fight and builds a fresh floor", back, true);
            expect(f, facts, "guest still in the room", g.listed(), true);
            expect(f, facts, "saved start", startName(), "CLEAR");
            // /start (the short name of /simboss): a bad value gets the usage line, p2 jumps the fight to Storm, stop ends it.
            long smark = LogTap.mark();
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("start nonsense"));
            expect(f, facts, "/start bad input lists the values", paceUntil(ctx, () -> chatSeen(smark, "Use /start p1|p2|i4|s1|s2|s3|s4|core|p4|p5|stop"), 5_000), true);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("start p2"));
            expect(f, facts, "/start p2 starts Storm", paceUntil(ctx, () -> (Boolean) ModUnderTest.staticCall(FIGHT, "running"), 120_000), true);
            ctx.runOnClient(mc -> mc.player.connection.sendCommand("start stop"));
            expect(f, facts, "/start stop ends the fight", paceUntil(ctx, () -> !(Boolean) ModUnderTest.staticCall(FIGHT, "running"), 120_000), true);
        } finally {
            clearRun = false;
            stub.stop();
        }
    }

    private static Screen multiplayer(Screen parent) {
        try {
            return (Screen) Class.forName(R + "SimMultiplayerScreen").getConstructor(Screen.class).newInstance(parent);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no SimMultiplayerScreen", e);
        }
    }

    private static void openSession(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> McCompat.setScreen(mc, multiplayer(null)));
        ctx.waitTicks(3);
    }

    private static int[] counts() { return (int[]) ModUnderTest.staticCall(HOSTC, "countsForTest"); }

    private static String guestsKey() {
        StringBuilder b = new StringBuilder();
        for (Object g : (List<?>) ModUnderTest.staticCall(HOSTC, "guests")) {
            if (b.length() > 0) {
                b.append(',');
            }
            b.append(ModUnderTest.call(g, "name", new Class<?>[]{}, new Object[]{})).append(':')
                    .append(ModUnderTest.call(g, "admitted", new Class<?>[]{}, new Object[]{}));
        }
        return b.toString();
    }

    private static Object kind(String k) { return ModUnderTest.enumValue(REQ + "$Kind", k); }

    private static boolean allows(String k) {
        Object cfg = ModUnderTest.staticCall(CFG, "get");
        return (Boolean) ModUnderTest.call(cfg, "allows", new Class<?>[]{kind(k).getClass()}, new Object[]{kind(k)});
    }

    private static void setAllowed(String k, boolean on) {
        try {
            Object cfg = ModUnderTest.staticCall(CFG, "get");
            ModUnderTest.call(cfg, "setAllowed", new Class<?>[]{kind(k).getClass(), boolean.class}, new Object[]{kind(k), on});
        } catch (Throwable ignored) {
            // cleanup
        }
    }

    private static Object field(String cls, String name) throws ReflectiveOperationException {
        var fl = Class.forName(cls).getDeclaredField(name);
        fl.setAccessible(true);
        return fl.get(null);
    }

    /** "" when every visible widget of the open screen lies inside it and no two overlap, else the first fault. */
    private static String layoutFault(Minecraft mc) {
        Screen s = McCompat.screen(mc);
        if (s == null) return "no screen";
        List<AbstractWidget> ws = new java.util.ArrayList<>();
        for (var ch : s.children()) {
            if (ch instanceof AbstractWidget w && w.visible) ws.add(w);
        }
        if (ws.size() < 4) return "only " + ws.size() + " widgets";
        for (int i = 0; i < ws.size(); i++) {
            AbstractWidget a = ws.get(i);
            if (a.getX() < 0 || a.getY() < 0 || a.getX() + a.getWidth() > s.width || a.getY() + a.getHeight() > s.height) {
                return "off screen: '" + DesignerKit.label(a) + "' at " + a.getX() + "," + a.getY() + " " + a.getWidth() + "x" + a.getHeight()
                        + " in " + s.width + "x" + s.height;
            }
            for (int k = i + 1; k < ws.size(); k++) {
                AbstractWidget b = ws.get(k);
                if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight()) {
                    return "overlap: '" + DesignerKit.label(a) + "' and '" + DesignerKit.label(b) + "'";
                }
            }
        }
        return "";
    }

    private static AbstractWidget widget(Minecraft mc, String label) {
        Screen s = McCompat.screen(mc);
        if (s == null) {
            return null;
        }
        for (var ch : s.children()) {
            if (ch instanceof AbstractWidget w && w.visible && DesignerKit.label(w).equals(label)) {
                return w;
            }
        }
        return null;
    }

    private static boolean has(ClientGameTestContext ctx, String label) {
        return ctx.computeOnClient(mc -> widget(mc, label) != null);
    }

    private static List<String> labels(ClientGameTestContext ctx, String label) {
        return ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            Screen s = McCompat.screen(mc);
            if (s != null) {
                for (var ch : s.children()) {
                    if (ch instanceof AbstractWidget w && DesignerKit.label(w).equals(label)) {
                        out.add(label);
                    }
                }
            }
            return out;
        });
    }

    /** The first visible control whose label starts with {@code prefix}, or null. */
    /** A room row's label without its leading Minecraft version tag ("[26.3] ", "[26.2 - other version] "). */
    private static String untagged(String l) {
        return l.replaceFirst("^\\[(\\d+(\\.\\d+)*|\\?)( - other version)?\\] ", "");
    }

    private static final class SimMcv {
        static String mc() { return (String) ModUnderTest.staticCall(R + "SimGuest", "mc", new Class<?>[]{}, new Object[]{}); }
    }

    private static String rowLabel(ClientGameTestContext ctx, String prefix) {
        return ctx.computeOnClient(mc -> {
            AbstractWidget w = first(mc, l -> untagged(l).startsWith(prefix));
            return w == null ? null : DesignerKit.label(w);
        });
    }

    private static AbstractWidget first(Minecraft mc, Predicate<String> p) {
        Screen s = McCompat.screen(mc);
        if (s == null) {
            return null;
        }
        for (var ch : s.children()) {
            if (ch instanceof AbstractWidget w && w.visible && !(w instanceof EditBox) && p.test(DesignerKit.label(w))) {
                return w;
            }
        }
        return null;
    }

    private static void clickRow(ClientGameTestContext ctx, String prefix) {
        double[] c = ctx.computeOnClient(mc -> {
            AbstractWidget w = first(mc, l -> untagged(l).startsWith(prefix));
            return w == null ? null : new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
        });
        if (c != null) {
            DesignerKit.clickAt(ctx, c[0], c[1], 0);
        }
    }

    /** Whether the page chip {@code label} is there and lit. */
    private static boolean lit(ClientGameTestContext ctx, String label) {
        return ctx.computeOnClient(mc -> {
            AbstractWidget w = widget(mc, label);
            return w != null && Boolean.TRUE.equals(DesignerKit.reflect(w, "toggled"));
        });
    }

    /** Presses the Join beside the password box (beside the address when no password is asked), not the page chip of that name. */
    private static boolean pressJoin(ClientGameTestContext ctx) {
        double[] c = ctx.computeOnClient(mc -> {
            for (var ch : McCompat.screen(mc).children()) {
                if (ch instanceof AbstractWidget w && w.active && w.visible && DesignerKit.label(w).equals("Join")
                        && DesignerKit.reflect(w, "toggled") == null) {
                    return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
                }
            }
            return null;
        });
        if (c != null) {
            DesignerKit.clickAt(ctx, c[0], c[1], 0);
        }
        return c != null;
    }

    private static void clickLast(ClientGameTestContext ctx, String label) {
        double[] c = ctx.computeOnClient(mc -> {
            AbstractWidget last = null;
            Screen s = McCompat.screen(mc);
            for (var ch : s.children()) {
                if (ch instanceof AbstractWidget w && w.visible && DesignerKit.label(w).equals(label)) {
                    last = w;
                }
            }
            return last == null ? null : new double[]{last.getX() + last.getWidth() / 2.0, last.getY() + last.getHeight() / 2.0};
        });
        if (c != null) {
            DesignerKit.clickAt(ctx, c[0], c[1], 0);
        }
    }

    /** Types {@code value} into the box labeled {@code label} (its hint). False when there is none. */
    private static boolean setBox(ClientGameTestContext ctx, String label, String value) {
        return ctx.computeOnClient(mc -> {
            Screen s = McCompat.screen(mc);
            if (s == null) {
                return false;
            }
            for (var ch : s.children()) {
                if (ch instanceof EditBox b && b.getMessage().getString().equals(label)) {
                    b.setValue(value);
                    return true;
                }
            }
            return false;
        });
    }

    private static String message(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Screen s = McCompat.screen(mc);
            return s != null && s.getClass().getSimpleName().equals("SimMultiplayerScreen")
                    ? (String) ModUnderTest.call(s, "messageForTest", new Class<?>[]{}, new Object[]{}) : "";
        });
    }

    private static String screenName(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> McCompat.screen(mc) == null ? null : McCompat.screen(mc).getClass().getSimpleName());
    }

    private static String confirmText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof ConfirmScreen c
                ? c.getNarrationMessage().getString().replace("?.", "?").replace("\n", " ").replaceAll("\\s+", " ").trim() : "not a ConfirmScreen: "
                + (McCompat.screen(mc) == null ? null : McCompat.screen(mc).getClass().getSimpleName()));
    }

    private static void cleanup(ClientGameTestContext ctx) {
        try {
            if ((Boolean) ModUnderTest.staticCall(HOSTC, "hosting")) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(HOSTC, "close", new Class<?>[]{Minecraft.class}, new Object[]{mc}));
            }
            MinecraftServer s = ctx.computeOnClient(Minecraft::getSingleplayerServer);
            if (s != null) {
                GuestPlayer.removeAll(ctx, s);
            }
        } catch (Throwable ignored) {
            // never let cleanup replace the verdict
        }
        System.clearProperty(RELAY);
        System.clearProperty(SSDP);
        try {
            token(null);
        } catch (Throwable ignored) {
            // cleanup
        }
        if (ctx.computeOnClient(mc -> mc.level != null)) {
            if (ctx.computeOnClient(mc -> mc.getSingleplayerServer() == null)) {
                ctx.runOnClient(mc -> mc.disconnectWithProgressScreen());
                ctx.waitFor(mc -> mc.level == null, 600);
                ctx.waitTicks(20);
            } else {
                SimPuzzleSolveTests.teardown(ctx);
            }
        }
        if (ctx.computeOnClient(mc -> mc.level == null && !(McCompat.screen(mc) instanceof TitleScreen))) {
            ctx.setScreen(TitleScreen::new);
        }
    }

    /** Polls {@code p} on the test thread once a client tick, up to {@code ticks}. */
    private static boolean until(ClientGameTestContext ctx, java.util.function.BooleanSupplier p, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (p.getAsBoolean()) {
                return true;
            }
            ctx.waitTick();
        }
        return false;
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }

    static String fmt(double d) { return String.format(Locale.ROOT, "%.2f", d); }
}
