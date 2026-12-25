package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.logic.ShareExtra1211Cases;
import dev.testkit.gametest.logic.ShareExtra1211Cases.Call;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod warpout-autofill-1222: Share Extra Data's "player-names" collector, against the stub relay with a signed wish for it.
 * What goes up is the names of the accounts in a Hypixel lobby's tab list, each once, and nothing else: not his own name, a
 * nick, an NPC or a tab row, and no account header even with the account switch on. A player who had Share Extra Data on
 * before names were part of it gets one chat line and stays off; one who turns it on now starts with names on.
 */
final class HxNameShare1222Cases {

    private static final String SHARE = ShareExtra1211Cases.FEATURE_NAME;
    private static final String CFG = "shareextra.ShareExtraConfig";
    private static final String NOTICE = "This is off for you until you turn on Include Player Names From Lobbies";
    private static final int DAY = 6000;

    private HxNameShare1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-names-share", HxNameShare1222Cases::share);
    }

    private static boolean namesOn(Session c) {
        return c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(CFG), "isShareNames"));
    }

    private static void setNames(Session c, boolean on) {
        run(c, () -> {
            Mod.set(CFG, "setShareNames", on);
            Mod.call(Mod.cfg(CFG), "save");
        });
    }

    /** The config a player has with {@code json} in the file (null: no file). */
    private static void config(Session c, Path file, String json) throws Exception {
        if (json == null) {
            Files.deleteIfExists(file);
        } else {
            Files.writeString(file, json);
        }
        run(c, () -> Mod.staticCall(CFG, "load"));
    }

    private static void read(Session c, boolean fresh) {
        run(c, () -> Mod.staticCall(SHARE, "readNamesForTest", fresh));
    }

    private static UUID list(Session c, List<UUID> ids, int version, String name) {
        UUID id = UUID.fromString(String.format("5f1c0a2e-3b4d-%d222-8f10-1222%08d", version, ids.size() + 1));
        ids.add(id);
        c.ctx().runOnClient(mc -> tabPlayer(mc, id, name));
        return id;
    }

    /** The names in an upload; every line of it must hold them and its hash, nothing else. */
    private static Set<String> names(Session c, Call up) {
        Set<String> out = new TreeSet<>();
        for (JsonObject line : up.lines()) {
            c.check(line.keySet().equals(Set.of("names", "h")), "a line of the upload holds more than names: " + line);
            line.getAsJsonArray("names").forEach(n -> out.add(n.getAsString()));
        }
        return out;
    }

    private static int collected() {
        return ShareExtra1211Cases.count("collected");
    }

    private static void share(Session c) throws Exception {
        String label = c.onClient(mc -> mc.getConnection().getServerData().ip);
        String me = c.onClient(mc -> mc.getUser().getName());
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-shareextra.json"));
        byte[] saved = Files.exists(file) ? Files.readAllBytes(file) : null;
        List<UUID> ids = new ArrayList<>();
        try (ShareExtra1211Cases.Stub relay = new ShareExtra1211Cases.Stub()) {
            c.check(label.contains("hypixel.net"), "control: the session's server label is not Hypixel's: " + label);
            relay.serve(ShareExtra1211Cases.list("player-names", 200));
            list(c, ids, 4, "NameAnn");
            list(c, ids, 4, "NameBob");
            list(c, ids, 1, "NameNick");
            list(c, ids, 2, "NameNpc");
            list(c, ids, 4, "!A-a");
            list(c, ids, 4, me);

            // On since before names were part of it: his file has no word on them.
            config(c, file, "{\"enabled\":true,\"shareIdent\":true}");
            Mod.staticCall(SHARE, "setDayForTest", DAY);
            c.check("".equals(Mod.staticCall(SHARE, "fetchNowForTest")), "the names wish runs for a player who was never told of it");
            c.check(relay.to("/share/wishes").size() == 1, "control: the signed list was not fetched");
            long mark = LogTap.mark();
            read(c, true);
            c.ctx().waitTicks(5);
            read(c, true);
            c.ctx().waitTicks(5);
            int said = logLines(mark, "[CHAT]", NOTICE).size();
            c.check(said == 1, "the one chat line about names showed " + said + " times");
            c.check(!namesOn(c), "the chat line turned names on");
            c.check(collected() == 0 && relay.to("/share/upload").isEmpty(), "names were read before he turned them on: " + relay.calls);
            c.check(Files.readString(file).replace(" ", "").contains("\"namesKnown\":true"), "that he was told is not saved");

            // He turns them on: the lobby is read 10 s after a join, once however many joins came before.
            setNames(c, true);
            c.check((Boolean) Mod.staticCall(SHARE, "gateForTest"), "the names switch did not start the wish");
            int reads = ShareExtra1211Cases.count("collects");
            long t0 = System.nanoTime();
            run(c, () -> {
                Mod.staticCall(SHARE, "onJoin");
                Mod.staticCall(SHARE, "onJoin");
            });
            while (relay.to("/share/upload").isEmpty() && System.nanoTime() - t0 < 25_000_000_000L) {
                c.ctx().waitTicks(5);
            }
            double secs = (System.nanoTime() - t0) / 1e9;
            c.ctx().waitTicks(20);
            List<Call> up = relay.to("/share/upload");
            c.note(String.format("names went up %.1f s after the join", secs));
            c.check(up.size() == 1, "want one upload after the join, got " + up.size());
            c.check(secs >= 9.5, "the lobby was read before its tab list could fill in: " + secs + " s");
            c.check(ShareExtra1211Cases.count("collects") == reads + 1, "two joins read the lobby more than once");
            c.check(names(c, up.get(0)).equals(Set.of("NameAnn", "NameBob")), "went up: " + names(c, up.get(0)));
            c.check("tk-wish".equals(up.get(0).header("X-Wish")), "the upload answers another wish: " + up.get(0).headers());
            c.check(up.get(0).header("X-Ident-Token") == null, "his own account went up beside the names (Include Account Name is on)");
            c.check(up.get(0).headers().values().stream().noneMatch(v -> v.contains(me)), "his own name is in a header");

            // Every name once; a new one waits for the next day's upload.
            read(c, false);
            c.check(collected() == 1, "a lobby with no new name was collected again");
            list(c, ids, 4, "NameCat");
            read(c, false);
            c.check(collected() == 2 && relay.to("/share/upload").size() == 1, "want the new name waiting: collected " + collected()
                    + ", uploads " + relay.to("/share/upload").size());
            Mod.staticCall(SHARE, "setDayForTest", DAY + 1);
            up = relay.to("/share/upload");
            c.check(up.size() == 2 && names(c, up.get(1)).equals(Set.of("NameCat")), "the next day's upload: "
                    + (up.size() == 2 ? names(c, up.get(1)) : up.size() + " uploads"));

            // Off Hypixel, with the names switch off and with Share Extra Data off: nothing is read.
            list(c, ids, 4, "NameDan");
            c.ctx().runOnClient(mc -> mc.getConnection().getServerData().ip = "127.0.0.1");
            read(c, false);
            c.check(collected() == 2, "names were read off Hypixel");
            c.ctx().runOnClient(mc -> mc.getConnection().getServerData().ip = label);
            setNames(c, false);
            c.check(!(Boolean) Mod.staticCall(SHARE, "gateForTest"), "the names switch off leaves the wish running");
            read(c, false);
            c.check(collected() == 2, "names were read with their switch off");
            setNames(c, true);
            ShareExtra1211Cases.setEnabled(false);
            read(c, false);
            c.check(collected() == 2, "names were read with Share Extra Data off");

            // A player who turns Share Extra Data on now has read that names are part of it: on, and no chat line.
            config(c, file, null);
            c.check(!namesOn(c), "names are on in a fresh config");
            mark = LogTap.mark();
            ShareExtra1211Cases.setEnabled(true);
            c.check(namesOn(c), "turning Share Extra Data on left names off");
            c.check("player-names".equals(Mod.staticCall(SHARE, "fetchNowForTest")), "the names wish is not running for a new player");
            read(c, true);
            c.check(collected() == 3, "control: a new player's lobby was not read");
            up = relay.to("/share/upload");
            c.check(names(c, up.get(up.size() - 1)).equals(Set.of("NameAnn", "NameBob", "NameCat", "NameDan")),
                    "a new player's upload: " + names(c, up.get(up.size() - 1)));
            c.check(logLines(mark, "[CHAT]", NOTICE).isEmpty(), "a new player got the line for old ones");
        } finally {
            c.ctx().runOnClient(mc -> {
                mc.getConnection().getServerData().ip = label;
                tabGone(mc, ids);
            });
            config(c, file, saved == null ? null : new String(saved, java.nio.charset.StandardCharsets.UTF_8));
        }
    }
}
