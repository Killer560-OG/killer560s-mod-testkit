package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;

import java.net.InetSocketAddress;

/**
 * Mod staging-coopsim: on a server labeled {@code mc.hypixel.net} (the testkit's GrimAC server, a private 127.0.0.1
 * address) the co-op sim's guest side registers no {@code killer560smod:sim_*} channel and accepts nothing. The control:
 * the same connection relabeled with its bare address IS eligible, so the refusal is the label's, not the address's.
 */
final class HxCoop1109Cases {

    private static final String GUEST = "roomsim.SimGuest";

    private HxCoop1109Cases() {
    }

    static void register(Session s) {
        s.test("1109-coop-hypixel-refused", HxCoop1109Cases::refused);
        s.test("1222-coop-boss-at-join", HxCoop1109Cases::bossAtJoin);
    }

    /**
     * A co-op guest keeps the boss phase the host's hello gave it when that hello lands before the new world's first
     * client tick (1109-coop-two hits that order only by chance). The session's own connection, labeled with its bare
     * address, stands in for the guest's. The control: with no host, the same world change still ends a sim boss.
     */
    private static void bossAtJoin(Session c) throws Exception {
        String sim = "bosssim.BossSim", state = "secrets.DungeonState";
        Object accepted = Mod.field(GUEST, "accepted");
        String label = c.onClient(mc -> mc.getConnection().getServerData().ip);
        try {
            c.onClient(mc -> {
                mc.getConnection().getServerData().ip = "127.0.0.1";
                Mod.setField(sim, "lastLevel", null);
                Mod.staticCall(GUEST, "receive", hello("P2"));
                return null;
            });
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall("roomsim.SimState", "isGuest", mc)), "the hello made no guest");
            c.check((Boolean) Mod.staticCall(state, "isSimBoss"), "a hello at P2 started no boss phase");
            c.ctx().waitTicks(2);
            c.check(c.onClient(mc -> Mod.field(sim, "lastLevel") == mc.level), "BossSim did not see the new world");
            c.check((Boolean) Mod.staticCall(state, "isSimBoss"), "the guest's first tick in the world ended the host's boss phase");
            c.onClient(mc -> Mod.staticCall(GUEST, "receive", hello("IDLE")));
            c.check(!(Boolean) Mod.staticCall(state, "isSimBoss"), "the host's fight ended but the guest's boss phase did not");

            leave(c, label);
            c.onClient(mc -> {
                Mod.staticCall(state, "setRoomSim", true);
                Mod.staticCall(state, "simBossBegins", true);
                Mod.setField(sim, "lastLevel", null);
                return null;
            });
            c.ctx().waitTicks(2);
            c.check(!(Boolean) Mod.staticCall(state, "isSimBoss"), "control: a world change with no host kept the sim boss");
        } finally {
            leave(c, label);
            Mod.setField(GUEST, "accepted", accepted);
        }
    }

    private static Object hello(String phase) {
        try {
            return Mod.cls("roomsim.SimCoop$Info").getConstructors()[0].newInstance(true, Mod.field("roomsim.SimCoop", "PROTOCOL"),
                    "test", "test", "boss", "M7", true, phase, 0, "Host", 0L);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Back to the plain Hypixel-labeled session: no guest, no sim boss, no sim, no Session Ended screen. */
    private static void leave(Session c, String label) {
        c.onClient(mc -> {
            Mod.setField(GUEST, "ownLeave", true);
            Mod.staticCall(GUEST, "drop");
            Mod.setField(GUEST, "ownLeave", false);
            Mod.staticCall("secrets.DungeonState", "simBossEnds");
            Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
            mc.getConnection().getServerData().ip = label;
            return null;
        });
    }

    private static void refused(Session c) {
        String channels = c.onClient(mc -> ClientPlayNetworking.getReceived().stream().map(Object::toString)
                .filter(id -> id.startsWith("killer560smod:sim_")).toList().toString());
        c.check("[]".equals(channels), "sim channels registered on a mc.hypixel.net server: " + channels);
        c.check((Integer) Mod.staticCall(GUEST, "acceptedForTest") == 0, "a sim hello was accepted on Hypixel");
        c.check(c.onClient(mc -> !(Boolean) Mod.staticCall("roomsim.SimState", "isGuest", mc)), "isGuest true on Hypixel");
        String[] r = c.onClient(mc -> {
            ClientPacketListener conn = mc.getConnection();
            ServerData data = conn.getServerData();
            boolean priv = conn.getConnection().getRemoteAddress() instanceof InetSocketAddress isa
                    && (Boolean) Mod.staticCall(GUEST, "privateAddress", isa.getAddress());
            boolean asLabeled = (Boolean) Mod.staticCall(GUEST, "eligible", mc, conn);
            String label = data.ip;
            data.ip = "127.0.0.1";
            boolean bare;
            try {
                bare = (Boolean) Mod.staticCall(GUEST, "eligible", mc, conn);
            } finally {
                data.ip = label;
            }
            return new String[]{label, Boolean.toString(priv), Boolean.toString(asLabeled), Boolean.toString(bare)};
        });
        c.check(r[0].contains("hypixel.net"), "the session's label is not Hypixel's: " + r[0]);
        c.check("true".equals(r[1]), "the test server's address is not private, so the control means nothing");
        c.check("false".equals(r[2]), "eligible() is true for " + r[0]);
        c.check("true".equals(r[3]), "control: eligible() false for the same connection labeled 127.0.0.1");
    }
}
