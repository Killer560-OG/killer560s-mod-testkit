package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Firmament's join-time mod list ({@code firmament:mod_list}: every loaded mod's id and version) must leave the mod out
 * (privacy/FirmamentGuard, firmament-1214). Read off the wire ({@link WireCapture}).
 * <ul>
 *   <li>{@code 1214-firmament-modlist}: with a real Firmament loaded (-PextraMods), its own list must go out on join,
 *   name minecraft and fabricloader, and name none of the mod's ids (the mod and every library jar it carries). Without
 *   Firmament, a stand-in builds the list exactly as Firmament's ModAnnouncer does and sends it on the same channel; the
 *   same checks apply. Then the backstop: a list that does name the mod must never reach the wire.</li>
 *   <li>{@code 1214-logic-firmament-audit}: the boot audit that decides whether the mod may run beside a Firmament jar accepts
 *   one shaped like the released Firmament and refuses each way it could change.</li>
 * </ul>
 */
public class FirmamentModListTests implements FabricClientGameTest {

    private static final String GUARD = "privacy.FirmamentGuard";
    private static final String HIDE = "firmament:hide_from_modlist";
    private static final String CHANNEL = "firmament:mod_list";
    private static final int CX = -660, CZ = -660, Y = 150;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (Runnable c : List.<Runnable>of(() -> modList(ctx), () -> audit(ctx))) {
            try {
                c.run();
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    // ---------------------------------------------------------------- the list on the wire

    /** Firmament's packet shape: getMods() / getModid(), the names its Kotlin data classes compile to. */
    public static final class StandIn implements CustomPacketPayload {
        static final Type<StandIn> TYPE = new Type<>(Identifier.parse(CHANNEL));
        static final StreamCodec<ByteBuf, Entry> ENTRY = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Entry::getModid, ByteBufCodecs.STRING_UTF8, Entry::getModVersion, Entry::new);
        static final StreamCodec<ByteBuf, StandIn> CODEC = ENTRY.apply(ByteBufCodecs.list()).map(StandIn::new, StandIn::getMods);
        private final List<Entry> mods;

        StandIn(List<Entry> mods) {
            this.mods = mods;
        }

        public List<Entry> getMods() {
            return mods;
        }

        @Override
        public Type<StandIn> type() {
            return TYPE;
        }
    }

    public record Entry(String getModid, String getModVersion) {
    }

    /** The mod's own ids: its container and every container nested in it. */
    private static Set<String> ownIds() {
        Set<String> ids = new TreeSet<>();
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            ModContainer top = mod;
            while (top.getContainingMod().isPresent()) {
                top = top.getContainingMod().get();
            }
            if (top.getMetadata().getId().equals(PresenceProbe.MOD_ID)) {
                ids.add(mod.getMetadata().getId());
            }
        }
        return ids;
    }

    /** ModAnnouncer.onServerJoin's list, line for line. */
    private static List<Entry> firmamentsList() {
        List<Entry> out = new ArrayList<>();
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            if (!mod.getMetadata().containsCustomValue(HIDE)) {
                out.add(new Entry(mod.getMetadata().getId(), mod.getMetadata().getVersion().getFriendlyString()));
            }
        }
        return out;
    }

    /** Every firmament:mod_list on the wire, decoded to its ids. */
    private static List<List<String>> sentLists() {
        List<List<String>> out = new ArrayList<>();
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (!s.type().equals("minecraft:custom_payload")) {
                continue;
            }
            int[] p = {0};
            JoinFingerprintTest.readVarInt(s.bytes(), p);
            if (!JoinFingerprintTest.readString(s.bytes(), p).equals(CHANNEL)) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            for (int n = JoinFingerprintTest.readVarInt(s.bytes(), p); n > 0; n--) {
                ids.add(JoinFingerprintTest.readString(s.bytes(), p));
                JoinFingerprintTest.readString(s.bytes(), p);
            }
            out.add(ids);
        }
        return out;
    }

    /** A list naming the mod: Firmament's own packet class when it is loaded (its codec owns the channel), else the stand-in. */
    private static CustomPacketPayload namingList(boolean real) {
        List<String[]> mods = List.of(new String[]{"minecraft", "x"}, new String[]{PresenceProbe.MOD_ID, "x"});
        if (!real) {
            return new StandIn(mods.stream().map(m -> new Entry(m[0], m[1])).toList());
        }
        try {
            String base = "moe.nea.firmament.features.misc.ModAnnouncer$";
            var entry = Class.forName(base + "ModEntry").getConstructor(String.class, String.class);
            List<Object> entries = new ArrayList<>();
            for (String[] m : mods) {
                entries.add(entry.newInstance(m[0], m[1]));
            }
            return (CustomPacketPayload) Class.forName(base + "ModPacket").getConstructor(List.class).newInstance(entries);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Firmament's ModPacket could not be built: " + e, e);
        }
    }

    private void modList(ClientGameTestContext ctx) {
        String name = "1214-firmament-modlist";
        if (Scenario.skip(name)) {
            return;
        }
        boolean real = FabricLoader.getInstance().isModLoaded("firmament");
        Set<String> own = ownIds();
        ctx.runOnClient(m -> Mod.staticCall("privacy.Fingerprint", "setForTest", false));
        if (!real) {
            PayloadTypeRegistry.serverboundPlay().register(StandIn.TYPE, StandIn.CODEC);
        }
        WireCapture.start();
        try {
            Scenario.run(ctx, name,
                    (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 6).survival().clearInventory()
                            .spawn(CX + 0.5, CZ + 0.5, 180f, 20f).build(),
                    (server, scenario) -> {
                        scenario.log("Firmament loaded: " + real + "; the mod's ids (" + own.size() + "): " + own);
                        if (!own.contains(PresenceProbe.MOD_ID) || own.size() < 2) {
                            throw new AssertionError("[" + name + "] expected the mod and its library jars, got " + own);
                        }
                        if (!real) {
                            ctx.runOnClient(m -> m.getConnection().send(new ServerboundCustomPayloadPacket(new StandIn(firmamentsList()))));
                        }
                        List<List<String>> lists = List.of();
                        for (int t = 0; t < 200 && lists.isEmpty(); t += 5) {
                            ctx.waitTicks(5);
                            lists = sentLists();
                        }
                        if (lists.size() != 1) {
                            throw new AssertionError("[" + name + "] expected one " + CHANNEL + " on the wire, saw " + lists.size());
                        }
                        List<String> ids = lists.get(0);
                        scenario.log("sent list (" + ids.size() + " ids): " + ids);
                        if (!ids.contains("minecraft") || !ids.contains("fabricloader")) {
                            throw new AssertionError("[" + name + "] the list on the wire is not the full mod list: " + ids);
                        }
                        List<String> leaked = ids.stream().filter(own::contains).toList();
                        if (!leaked.isEmpty()) {
                            throw new AssertionError("[" + name + "] the mod list names the mod: " + leaked);
                        }
                        // the tag alone kept the mod out: a real Firmament's list passed the armed backstop untouched
                        if (!real && !ctx.computeOnClient(m -> (Boolean) Mod.staticCall(GUARD, "armForTest"))) {
                            throw new AssertionError("[" + name + "] the backstop is not woven or a container lacks " + HIDE);
                        }
                        int[] stats = ctx.computeOnClient(m -> (int[]) Mod.staticCall(GUARD, "stats"));
                        if (real && stats[0] < 1 || stats[1] != 0) {
                            throw new AssertionError("[" + name + "] the guard saw " + stats[0] + " list(s) and dropped "
                                    + stats[1] + "; expected the tag alone to keep the mod out");
                        }
                        // backstop: a list that names the mod (a Firmament ignoring the tag) never goes out
                        ctx.runOnClient(m -> m.getConnection().send(new ServerboundCustomPayloadPacket(namingList(real))));
                        ctx.waitTicks(20);
                        int[] after = ctx.computeOnClient(m -> (int[]) Mod.staticCall(GUARD, "stats"));
                        if (sentLists().size() != 1 || after[0] != stats[0] + 1 || after[1] != 1) {
                            throw new AssertionError("[" + name + "] a list naming the mod reached the wire (" + sentLists().size()
                                    + " lists sent, " + after[1] + " dropped)");
                        }
                        scenario.log("backstop dropped the list naming the mod; " + after[0] + " list(s) seen");
                    });
        } finally {
            WireCapture.stop();
        }
    }

    // ---------------------------------------------------------------- the boot audit

    private void audit(ClientGameTestContext ctx) {
        String name = "1214-logic-firmament-audit";
        if (Scenario.skip(name)) {
            return;
        }
        String announcer = "moe/nea/firmament/features/misc/ModAnnouncer.class";
        String filtering = "getAllMods containsCustomValue " + HIDE;
        Map<String, Map<String, String>> jars = new java.util.LinkedHashMap<>();
        jars.put("released shape", Map.of(announcer, filtering, "moe/nea/firmament/Firmament.class", "getModContainer isModLoaded"));
        jars.put("no announcer", Map.of("moe/nea/firmament/Firmament.class", "isModLoaded"));
        jars.put("tag dropped", Map.of(announcer, "getAllMods containsCustomValue"));
        jars.put("second lister", Map.of(announcer, filtering, "moe/nea/firmament/Telemetry.class", "getAllMods"));
        jars.put("names the mod", Map.of(announcer, filtering, "moe/nea/firmament/Snitch.class", "isModLoaded killer560smod"));
        Map<String, Boolean> expectOk = Map.of("released shape", true, "no announcer", true, "tag dropped", false,
                "second lister", false, "names the mod", false);
        ModUnderTest.require(PresenceProbe.MOD_ID);
        List<String> wrong = new ArrayList<>();
        try {
            Path dir = Files.createTempDirectory("firmaudit");
            for (var e : jars.entrySet()) {
                Path jar = dir.resolve(e.getKey().replace(' ', '-') + ".jar");
                try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar))) {
                    for (var f : e.getValue().entrySet()) {
                        z.putNextEntry(new ZipEntry(f.getKey()));
                        z.write(("Êþº¾ " + f.getValue()).getBytes(StandardCharsets.UTF_8));
                        z.closeEntry();
                    }
                }
                try (FileSystem fs = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of())) {
                    List<?> problems = (List<?>) Mod.staticCall(GUARD, "audit", List.of(fs.getPath("/")));
                    boolean ok = problems.isEmpty();
                    System.out.println("[" + name + "] " + e.getKey() + ": " + (ok ? "accepted" : "refused " + problems));
                    if (ok != expectOk.get(e.getKey())) {
                        wrong.add(e.getKey() + " was " + (ok ? "accepted" : "refused " + problems));
                    }
                }
            }
        } catch (java.io.IOException e) {
            throw new AssertionError("[" + name + "] could not build the test jars", e);
        }
        if (!wrong.isEmpty()) {
            throw new AssertionError("[" + name + "] " + wrong);
        }
        System.out.println("[" + name + "] PASS");
    }
}
