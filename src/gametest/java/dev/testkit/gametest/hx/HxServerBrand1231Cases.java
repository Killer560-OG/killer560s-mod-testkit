package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * report-server-1231: Hypixel joined by an address that is not hypixel.net (an alias, an IP, a proxy) is known by the brand
 * the server sends, arriving through the game's own brand packet. Any other brand at such an address stays "not Hypixel".
 * The bug report names the address type, the brand and the verdict, never the address, and keeps on/off settings readable.
 */
final class HxServerBrand1231Cases {

    /** Read from his logs: alpha, proxy and play all send this form. */
    private static final String HYPIXEL = "Hypixel BungeeCord (2026.12.17.1) <- Hygot 2026.12.30.1";
    private static final String OTHER = "BungeeCord (git:BungeeCord-Bootstrap:26.1-R0.1-SNAPSHOT:502ca71:2096) <- Paper";
    /** A proxy in front of Hypixel prefixes its own name to the brand it passes on. */
    private static final String RELAY = "BungeeCord (git:BungeeCord-Bootstrap:1.21) <- " + HYPIXEL;
    private static final String ADDRESS = "hypixel.example.org";
    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final int X = -417;
    private static final int Y = 151;
    private static final int Z = -421;

    private HxServerBrand1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-brand-aura", c -> aura(c, HYPIXEL));
        s.test("1231-hx-brand-other", c -> aura(c, OTHER));
        s.test("1231-hx-brand-relay", c -> aura(c, RELAY));
        s.test("1231-hx-brand-report", HxServerBrand1231Cases::report);
    }

    private static void brand(Session c, String brand) {
        c.ctx().runOnClient(mc -> mc.getConnection().handleCustomPayload(new ClientboundCustomPayloadPacket(new BrandPayload(brand))));
    }

    private static int clicks(Session c, long since) {
        return (int) c.hx().events(since, "use_block").stream()
                .filter(e -> e.getAsJsonArray("pos").get(0).getAsInt() == X
                        && e.getAsJsonArray("pos").get(2).getAsInt() == Z).count();
    }

    private static boolean clicked(Session c, long since) {
        for (int i = 0; i < 40 && clicks(c, since) == 0; i++) {
            c.ctx().waitTicks(1);
        }
        return clicks(c, since) > 0;
    }

    private static void aura(Session c, String first) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        String brandWas = c.onClient(mc -> mc.getConnection().serverBrand());
        c.server().command("fill -423 150 -405 -416 150 -399 stone");
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c);
             HxKit.Settings away = new HxKit.Settings(c).custom(() -> Minecraft.getInstance().getCurrentServer().ip = ADDRESS, () -> {
             })) {
            brand(c, first);
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", -90f);
            c.server().command("setblock " + X + " " + Y + " " + Z + " chest");
            c.waitUntil("the client to have the chest", mc -> mc.level.getBlockState(new net.minecraft.core.BlockPos(X, Y, Z))
                    .is(net.minecraft.world.level.block.Blocks.CHEST), 100);
            long since = c.hx().head();
            try (HxKit.Settings on = new HxKit.Settings(c).with(CU, "AuraChests", true)
                    .with(CU, "SecretAuraEnabled", true).with(CU, "AuraCooldownMs", 0)) {
                if (!first.equals(OTHER)) {
                    c.check(clicked(c, since), "brand '" + first + "' behind " + ADDRESS + ": Secret Aura never clicked the chest");
                } else {
                    c.check(!clicked(c, since), "another brand at " + ADDRESS + ": Secret Aura clicked " + clicks(c, since) + " time(s)");
                    // The same setup with Hypixel's brand acts, so the silence above was the gate's.
                    brand(c, HYPIXEL);
                    c.check(clicked(c, since), "after the Hypixel brand arrived Secret Aura never clicked the chest");
                }
                c.note(clicks(c, since) + " click(s)");
            }
        } finally {
            brand(c, brandWas);
            c.server().command("fill " + X + " " + Y + " " + Z + " " + X + " " + Y + " " + Z + " air");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
            c.server().command("fill -423 150 -405 -416 150 -399 air");
        }
    }

    @SuppressWarnings("unchecked")
    private static void report(Session c) {
        String brandWas = c.onClient(mc -> mc.getConnection().serverBrand());
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c);
             HxKit.Settings away = new HxKit.Settings(c).custom(() -> Minecraft.getInstance().getCurrentServer().ip = ADDRESS, () -> {
             })) {
            brand(c, HYPIXEL);
            Map<String, String> report = c.onClient(mc -> (Map<String, String>) Mod.staticCall("bugreport.ReportSnapshot", "take", "t", "d"));
            String auto = report.getOrDefault("automation.txt", "");
            for (String line : new String[] {"Server address type: other domain", "Server brand: " + HYPIXEL, "Hypixel check: passed (brand)"}) {
                c.check(auto.contains(line), "automation.txt lacks '" + line + "': " + auto);
            }
            c.check(!auto.contains(ADDRESS), "the report carries the address");
            for (String[] t : new String[][] {{"mc.hypixel.net:25565", "hypixel.net"}, {"hypixel.io", "other hypixel.*"},
                    {"203.0.113.7:25565", "IP"}, {"[2001:db8::1]:25565", "IP"}, {"hypixel.net.example.org", "other domain"}}) {
                Object got = c.onClient(mc -> Mod.staticCall("util.HypixelServer", "addressType", t[0]));
                c.check(t[1].equals(got), t[0] + " read as " + got + ", wanted " + t[1]);
            }
        } finally {
            brand(c, brandWas);
        }
        String json;
        try {
            Path file = Files.createTempFile("redact1231", ".json");
            Files.writeString(file, "{\"secretAuraEnabled\":true,\"auraRedstoneKey\":false,\"skipUnneededSecrets\":true,"
                    + "\"secretOrder\":\"NEAREST_FIRST\",\"toggleKey\":\"key.keyboard.k\",\"autopilotKey\":75,"
                    + "\"hypixelApiKey\":\"0f1e2d3c-1111-2222-3333-444455556666\",\"apiKey\":\"ABCDEF123456\","
                    + "\"token\":\"ABCDEF\",\"clientSecret\":\"s3cr3tvalue\",\"nested\":{\"clearBeforeSecret\":false}}");
            json = c.onClient(mc -> (String) Mod.staticCall("bugreport.BugReportFeature", "redactConfigFile", file))
                    .replace(" ", "");
            Files.delete(file);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        for (String kept : new String[] {"\"secretAuraEnabled\":true", "\"auraRedstoneKey\":false", "\"skipUnneededSecrets\":true",
                "\"secretOrder\":\"NEAREST_FIRST\"", "\"clearBeforeSecret\":false"}) {
            c.check(json.contains(kept), "a plain setting was redacted, wanted " + kept + ": " + json);
        }
        for (String leak : new String[] {"keyboard", "75", "0f1e2d3c", "ABCDEF", "s3cr3t"}) {
            c.check(!json.contains(leak), "a secret or key bind is readable (" + leak + "): " + json);
        }
    }
}
