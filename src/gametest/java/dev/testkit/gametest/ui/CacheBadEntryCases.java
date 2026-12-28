package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** 1223-ui-cache-badentry: a damaged entry in a file that is no settings file costs only itself; what comes after it is still read. */
final class CacheBadEntryCases {

    private static final String ORDER = "{'type':'BUY','name':'Booster Cookie','id':'BOOSTER_COOKIE','amount':1,'filled':0,'full':false,"
            + "'price':1.5,'claimItems':0,'claimCoins':0.0,'claimable':false,'expired':false}";

    private CacheBadEntryCases() {
    }

    static void run(UiCase c) {
        c.onClient(mc -> check()).forEach(c::problem);
    }

    private static List<String> check() {
        List<String> wrong = new ArrayList<>();
        String times = "storagesearch.StorageSearchTimestamps";
        one(wrong, "storagesearch-timestamps", "{'tk a':111,'tk b':'soon','tk c':333}", () -> forget(times, "TIMES"),
                () -> Mod.staticCall(times, "get", "tk a") + " " + Mod.staticCall(times, "get", "tk c"), "111 333");

        String menus = "storagesearch.StorageSearchExtraCache";
        one(wrong, "storagesearch-extras", "{'tk a':{'b':'AA','t':1},'tk b':7,'tk c':{'b':'AA','t':'soon'},'tk d':{'b':'AA','t':4}}",
                () -> Mod.staticCall(menus, "load"), () -> Mod.call(Mod.cfg(menus), "keysFor", "tk ") + " " + Mod.call(Mod.cfg(menus), "updatedMs", "tk c")
                        + " " + Mod.call(Mod.cfg(menus), "updatedMs", "tk d"), "[tk a, tk c, tk d] -1 4");

        String chests = "storagesearch.IslandChestCache";
        one(wrong, "storagesearch-chests", "{'tk|w|1,2,3':{'w':'w','x':1,'y':2,'z':3,'l':'Chest','t':5,'b':'AA'},"
                        + "'tk|w|4,5,6':{'w':'w','x':'four','y':5,'z':6,'b':'AA'},'tk|w|7,8,9':{'x':7,'y':8,'z':9,'l':{},'t':'soon','b':'AA'}}",
                () -> Mod.staticCall(chests, "load"), () -> {
                    StringBuilder out = new StringBuilder();
                    for (Object e : (List<?>) Mod.call(Mod.cfg(chests), "entriesFor", "tk", "w")) {
                        out.append(Mod.call(e, "key")).append(' ').append(Mod.call(e, "label")).append(' ').append(Mod.call(e, "updatedMs")).append(';');
                    }
                    return out.toString();
                }, "tk|w|1,2,3 Chest 5;tk|w|7,8,9 Chest -1;");

        String sim = "roomsim.SimRecencyStore";
        Map<Object, Object> recent = map("roomsim.SimFloorLayout", "RECENT");
        Map<Object, Object> before = new HashMap<>(recent);
        one(wrong, "sim-recent", "{'TkA':1.5,'TkB':'x','TkC':2.5}", () -> {
            recent.clear();
            Mod.setField(sim, "loaded", false);
            Mod.staticCall(sim, "ensureLoaded");
        }, () -> recent.get("TkA") + " " + recent.get("TkB") + " " + recent.get("TkC"), "1.5 null 2.5");
        recent.clear();
        recent.putAll(before);

        String orders = "auction.BazaarOrders";
        one(wrong, "bazaar-orders", "{'profiles':{'tk 1':{'seenAtMs':'soon','orders':[" + ORDER + ",7," + ORDER + "]},'tk 2':{'seenAtMs':5,'orders':[" + ORDER + "]}}}",
                () -> {
                    Mod.staticCall(orders, "clearForTest");
                    Mod.setField(orders, "loaded", false);
                    Mod.staticCall(orders, "load");
                }, () -> {
                    StringBuilder out = new StringBuilder();
                    map(orders, "BY_PROFILE").forEach((k, v) -> out.append(k).append(": ").append(((List<?>) Mod.call(v, "orders")).size()).append(';'));
                    return out.toString();
                }, "tk 1: 2;tk 2: 1;");

        String armor = "armorhud.ArmorHudFeature";
        one(wrong, "armorhud-equipment", "{'equipment':['A',{},null,'D'],'loadouts':{'1':['A1',null,null,null],'2':7,'spare':['A'],'3':[{},'B3',null,'']}}",
                () -> Mod.staticCall(armor, "reloadCacheForTest"), () -> {
                    StringBuilder out = new StringBuilder(Arrays.toString((String[]) Mod.staticField(armor, "pendingBlobs")));
                    map(armor, "BY_LOADOUT").forEach((k, v) -> out.append(' ').append(k).append(Arrays.toString((String[]) v)));
                    return out.toString();
                }, "[A, null, null, D] 1[A1, null, null, null] 3[null, B3, null, ]");

        String routes = "routes.RouteStore";
        one(wrong, "waypointroutes-routes", "{'routes':[{'id':'tk1','name':'TkA','color':'green','radius':{},"
                        + "'points':[{'x':1,'y':2,'z':3},{'x':'q','y':2,'z':3},{'x':4,'y':5,'z':6}]},{'id':'tk2','name':'TkB','points':[]}]}",
                () -> Mod.staticCall(routes, "load"), () -> {
                    StringBuilder out = new StringBuilder();
                    for (Object r : (List<?>) Mod.staticCall(routes, "all")) {
                        out.append(Mod.field(r, "name")).append(' ').append(((List<?>) Mod.field(r, "points")).size()).append(';');
                    }
                    return out.toString();
                }, "TkA 2;TkB 0;");
        return wrong;
    }

    /** Reads {@code text} (' for ") as the file, compares what is in memory then, and puts the file back. */
    private static void one(List<String> wrong, String name, String text, Runnable load, Supplier<String> read, String want) {
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-" + name + ".json");
        Path kept = ((Path) Mod.staticCall("util.ModPaths", "root")).resolve("retired").resolve(file.getParent().getFileName().toString());
        try {
            Mod.staticCall("shared.SharedWriter", "drain", 3000L);
            byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
            List<Path> copies = copies(kept, name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, text.replace('\'', '"'));
            try {
                load.run();
                String got = read.get();
                if (!want.equals(got)) {
                    wrong.add(name + ": read \"" + got + "\", not \"" + want + "\"");
                }
            } finally {
                if (was == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.write(file, was);
                }
                load.run();
                for (Path p : copies(kept, name)) {
                    if (!copies.contains(p)) {
                        Files.delete(p);
                    }
                }
            }
        } catch (Exception e) {
            wrong.add(name + ": threw " + UiCase.describe(e));
        }
    }

    /** The copies kept of a damaged {@code name} file. */
    private static List<Path> copies(Path dir, String name) throws Exception {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().startsWith("killer560smod-" + name + ".broken")).toList();
        }
    }

    private static void forget(String cls, String map) {
        map(cls, map).clear();
        Mod.setField(cls, "loaded", false);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> map(String cls, String field) {
        return (Map<Object, Object>) Mod.staticField(cls, field);
    }
}
