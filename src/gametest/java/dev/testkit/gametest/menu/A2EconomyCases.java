package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPOutputStream;

/**
 * 1212-menu-croesus-sessiongraph: the Dungeon Profit graph follows the Session/Overall switch.
 * 1212-menu-ah-cachehistory: listings read back from the disk cache price items but add no history point.
 */
final class A2EconomyCases {

    private static final String API = "auction.AuctionHouseApi";
    private static final String MARKET = "auction.ah.AhMarket";

    private A2EconomyCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1212-menu-croesus-sessiongraph", A2EconomyCases::sessionGraph);
        MenuSuite.test(s, "1212-menu-ah-cachehistory", A2EconomyCases::cacheHistory);
    }

    private static String entry(String ts) {
        return "{\"timestamp\":\"" + ts + "\",\"floor\":\"F7\",\"chest\":\"Bedrock\",\"source\":\"t\",\"items\":[],"
                + "\"cost\":100,\"value\":200,\"profit\":100}";
    }

    static void sessionGraph(Session c) throws Exception {
        Path path = c.onClient(mc -> TrackerCases.croesusPath());
        TrackerCases.drainCroesusWriter();
        byte[] before = Files.exists(path) ? Files.readAllBytes(path) : null;
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, "{\"version\":2,\"resets\":[],\"entries\":[" + entry("2026-01-02T00:00:01Z") + ","
                    + entry(java.time.Instant.now().toString()) + "]}", StandardCharsets.UTF_8);
            int[] bars = c.onClient(mc -> {
                try {
                    Mod.staticCall(TrackerCases.CROESUS, "load");
                    Object overview = Mod.enumValue("croesus.CroesusTrackerScreen$View", "OVERVIEW");
                    Screen s = (Screen) Mod.cls("croesus.CroesusTrackerScreen")
                            .getConstructor(Screen.class, Mod.cls("croesus.CroesusTrackerScreen$View"))
                            .newInstance(null, overview);
                    Field session = s.getClass().getDeclaredField("sessionOnly");
                    session.setAccessible(true);
                    int overall = ((long[]) Mod.call(s, "netPerRun")).length;
                    session.set(s, true);
                    return new int[]{overall, ((long[]) Mod.call(s, "netPerRun")).length};
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(bars[0] == 2, "Overall graph has " + bars[0] + " bars, want both claims");
            c.check(bars[1] == 1, "Session graph has " + bars[1] + " bars, want only this session's claim");
            c.note("graph bars: overall " + bars[0] + ", session " + bars[1]);
        } finally {
            TrackerCases.drainCroesusWriter();
            if (before != null) {
                Files.write(path, before);
            } else {
                Files.deleteIfExists(path);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(TrackerCases.CROESUS, "load"));
        }
    }

    static void cacheHistory(Session c) throws Exception {
        String id = "TESTKIT_CACHED_ONLY";
        Path cache = (Path) Mod.field(API, "CACHE_PATH");
        byte[] before = Files.exists(cache) ? Files.readAllBytes(cache) : null;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(("[{\"uuid\":\"00000000-0000-0000-0000-00000000a2ec\",\"itemName\":\"Cached\",\"skyblockId\":\"" + id
                    + "\",\"startingBid\":5,\"bin\":true}]").getBytes(StandardCharsets.UTF_8));
        }
        try {
            Files.createDirectories(cache.getParent());
            Files.write(cache, bytes.toByteArray());
            long[] got = c.onClient(mc -> {
                Object live = Mod.field(API, "listings");
                Mod.setField(API, "listings", List.of());
                Mod.staticCall(API, "loadFromDisk");
                long[] r = {(Long) Mod.staticCall(MARKET, "lowestBin", id),
                        ((List<?>) Mod.staticCall(MARKET, "binHistory", id)).size()};
                Mod.setField(API, "listings", live);
                return r;
            });
            c.check(got[0] == 5, "the disk cache was not read: lowest BIN " + got[0]);
            c.check(got[1] == 0, "a cached price became " + got[1] + " history point(s) dated now");
        } finally {
            if (before != null) {
                Files.write(cache, before);
            } else {
                Files.deleteIfExists(cache);
            }
        }
    }
}
