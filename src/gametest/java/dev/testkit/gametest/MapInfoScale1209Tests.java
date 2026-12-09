package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1209-map-info-1x-two-rows and 1209-map-info-scale-migration (mod branch mapinfo-1209; killer560, 2026-12-09: "have the 1x for
 * the extra info slider be whatever size is the largest but still has only 2 lines for the info"). The Dungeon Map's Extra Info
 * strip is wrapped by the mod's own {@code LiveMapHudElement.wrapExtraLines} at the default Room Size with the widest realistic
 * content (Score 302 (S+), Deaths 99, 2-digit secrets, M | P | B): 1.0x must give exactly two rows and one slider step above
 * (1.05x) three. A saved scale from before the change keeps its on-screen size: 1.35 on disk reads back as 1.08x, once.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class MapInfoScale1209Tests implements FabricClientGameTest {

    private static final String N_ROWS = "1209-map-info-1x-two-rows";
    private static final String N_MIGRATE = "1209-map-info-scale-migration";
    private static final String MAPPING = "mapping.MappingConfig";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String HUD = "com.killer560.hub.livemap.LiveMapHudElement";

    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean skipRows = Scenario.skip(N_ROWS);
        boolean skipMigrate = Scenario.skip(N_MIGRATE);
        if (skipRows && skipMigrate) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        List<AutoCloseable> restore = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                restore.add(0, Mod.with(MAP, "RoomPx", 16));
                restore.add(0, Mod.with(MAPPING, "ExtraInfoScale", 1f));
            });
            if (!skipRows) {
                rows(ctx);
            }
            if (!skipMigrate) {
                migration(ctx);
            }
        } finally {
            ctx.runOnClient(mc -> {
                for (AutoCloseable c : restore) {
                    try {
                        c.close();
                    } catch (Exception ignored) {
                        // best effort
                    }
                }
            });
        }
        if (!all.isEmpty()) {
            throw new AssertionError(String.join(" | ", all));
        }
    }

    private void rows(ClientGameTestContext ctx) {
        Report.caseStarted(N_ROWS);
        // The mod's own row format (ScoreCalculatorFeature.mapInfoLines), widest realistic values.
        List<String> lines = List.of(
                "§6Secrets: §f99§7/§b99§7/§e99   §6Crypts: §f5",
                "§6Score: §a302 §7(§aS+§7)   §6Deaths: §c99   §aM §7| §aP §7| §aB");
        int[] rows = ctx.computeOnClient(mc -> {
            Object mapping = Mod.cfg(MAPPING);
            Mod.call(mapping, "setExtraInfoScale", 1f);
            int at1 = wrap(lines);
            Mod.call(mapping, "setExtraInfoScale", 1.05f);
            int at105 = wrap(lines);
            Mod.call(mapping, "setExtraInfoScale", 1f);
            return new int[]{at1, at105};
        });
        boolean pass = rows[0] == 2 && rows[1] == 3;
        row(N_ROWS, pass, String.format(Locale.ROOT, "rows at 1.0x: %d (want 2), at 1.05x: %d (want 3)", rows[0], rows[1]));
    }

    private static int wrap(List<String> lines) {
        return ((List<?>) ModUnderTest.staticCall(HUD, "wrapExtraLines", new Class<?>[]{List.class},
                new Object[]{lines})).size();
    }

    private void migration(ClientGameTestContext ctx) {
        Report.caseStarted(N_MIGRATE);
        Path p = ModUnderTest.modConfig("killer560smod-mapping.json");
        String old;
        try {
            old = Files.exists(p) ? Files.readString(p) : null;
            Files.createDirectories(p.getParent());
            Files.writeString(p, "{\"enabled\":false,\"extraInfoEnabled\":true,\"extraInfoScale\":1.35}");
        } catch (Exception e) {
            row(N_MIGRATE, false, "cannot write the old-format file: " + e);
            return;
        }
        float[] got = ctx.computeOnClient(mc -> {
            Mod.staticCall(MAPPING, "load");
            float shown = (Float) Mod.call(Mod.cfg(MAPPING), "getExtraInfoScale");
            Mod.call(Mod.cfg(MAPPING), "save");
            Mod.staticCall(MAPPING, "load");
            float again = (Float) Mod.call(Mod.cfg(MAPPING), "getExtraInfoScale");
            return new float[]{shown, again};
        });
        String file = "";
        try {
            file = Files.readString(p).replaceAll("\\s+", "");
            if (old == null) {
                Files.deleteIfExists(p);
            } else {
                Files.writeString(p, old);
            }
        } catch (Exception e) {
            file = "(unreadable: " + e);
        }
        ctx.runOnClient(mc -> Mod.staticCall(MAPPING, "load"));
        boolean pass = Math.abs(got[0] - 1.08f) < 0.001f && Math.abs(got[1] - 1.08f) < 0.001f
                && file.contains("\"extraInfoScale\":1.08");
        row(N_MIGRATE, pass, String.format(Locale.ROOT, "saved 1.35 reads %.3fx, after a save and reload %.3fx (want 1.080 both, "
                + "not converted twice); file %s", got[0], got[1], file));
    }

    private void row(String name, boolean pass, String detail) {
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
