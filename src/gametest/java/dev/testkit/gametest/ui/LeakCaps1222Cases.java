package dev.testkit.gametest.ui;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * mod leak-audit-1206-w22: three collections a long session only ever added to are capped (Auto Kick's sent kicks and the
 * Party Finder join links shown at 64, the player head name lookups at 512), and a failed Proxy Client config save goes to
 * the mod log instead of stderr. 1222-ui-leak-caps fills each list to its cap and then lets the mod add one more through
 * its own path: a queued kick sent by Auto Kick's tick, a Party Finder join line through the chat observer, heads asked
 * for names that have no UUID. The newest entry must be there, the oldest gone and the size at the cap.
 *
 * <p>The other Auto Kick cases index {@code kicksSent} by size, so the lists are put back as they were.
 */
final class LeakCaps1222Cases {

    static final String CASE = "1222-ui-leak-caps";

    private static final String AK = "autokick.AutoKickFeature";
    private static final String AK_CFG = "autokick.AutoKickConfig";
    private static final String PV = "dungeonqueue.PvJoinLink";
    private static final String DQ_CFG = "dungeonqueue.DungeonQueueConfig";
    private static final String HEADS = "social.PlayerHeadRenderer";
    private static final String PROXY = "proxy.config.ProxyConfig";
    private static final int LIST_CAP = 64;
    private static final int NAME_CAP = 512;
    private static final String NAME_PREFIX = "leak cap ";

    private LeakCaps1222Cases() {
    }

    @SuppressWarnings("unchecked")
    static void caps(UiCase c) throws Exception {
        List<String> kicks = (List<String>) Mod.field(AK, "kicksSent");
        List<String> pending = (List<String>) Mod.field(AK, "pendingKicks");
        List<String> shown = (List<String>) Mod.field(PV, "shown");
        Set<String> lookups = (Set<String>) Mod.field(HEADS, "NAME_LOOKUPS");
        Object[] saved = c.onClient(mc -> new Object[]{
                Mod.staticCall("util.SkyblockGate", "isEnabled"),
                Mod.call(Mod.cfg(AK_CFG), "isEnabledRaw"),
                Mod.call(Mod.cfg(DQ_CFG), "isPvLinkOnJoin"),
                new ArrayList<>(kicks),
                Mod.staticCall(PV, "shown"),
                Mod.field(AK, "lastKickAtMs")});
        try {
            // Auto Kick stays off for the join line, so the made-up name starts no stats lookup.
            c.onClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
                Mod.call(Mod.cfg(AK_CFG), "setEnabled", false);
                Mod.call(Mod.cfg(DQ_CFG), "setPvLinkOnJoin", true);
                synchronized (shown) {
                    shown.clear();
                    for (int i = 0; i < LIST_CAP; i++) {
                        shown.add("LeakOldPv" + i);
                    }
                }
                Mod.staticCall("util.ChatObserver", "onChatComponentAdd",
                        Component.literal("Party Finder > LeakNewPv joined the dungeon group! (Mage Level 40)"));
                return null;
            });
            c.ticks(8);
            boolean printed = c.onClient(mc -> {
                for (GuiMessage m : (List<GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")) {
                    if (m.content().getString().contains("[PV] LeakNewPv")) {
                        return true;
                    }
                }
                return false;
            });
            List<String> links = (List<String>) c.onClient(mc -> Mod.staticCall(PV, "shown"));
            c.note("join links kept: " + links.size() + ", newest " + (links.isEmpty() ? "none" : links.get(links.size() - 1)));
            c.check(printed, "the Party Finder join line should print its [PV] line (the link feature did not act)");
            c.check(links.size() == LIST_CAP && "LeakNewPv".equals(links.get(links.size() - 1)) && !links.contains("LeakOldPv0"),
                    "after " + LIST_CAP + " links one more should drop the oldest and keep " + LIST_CAP + ", got "
                            + links.size() + " with first " + (links.isEmpty() ? "none" : links.get(0)));

            c.onClient(mc -> {
                ((Map<String, Object>) Mod.field(AK, "waiting")).clear();
                Mod.call(Mod.cfg(AK_CFG), "setEnabled", true);
                kicks.clear();
                for (int i = 0; i < LIST_CAP; i++) {
                    kicks.add("LeakOldKick" + i);
                }
                pending.clear();
                pending.add("LeakNewKick");
                Mod.setField(AK, "lastKickAtMs", 0L);
                return null;
            });
            // The feature's own tick sends the queued kick; the action gate may hold it for a tick.
            for (int i = 0; i < 60 && c.onClient(mc -> !pending.isEmpty()); i++) {
                c.ticks(1);
            }
            List<String> sent = c.onClient(mc -> new ArrayList<>(kicks));
            c.note("kicks kept: " + sent.size() + ", newest " + (sent.isEmpty() ? "none" : sent.get(sent.size() - 1)));
            c.check(c.onClient(mc -> pending.isEmpty()) && sent.contains("LeakNewKick"),
                    "Auto Kick's tick should send the queued kick (the feature did not act), kept " + sent.size());
            c.check(sent.size() == LIST_CAP && "LeakNewKick".equals(sent.get(sent.size() - 1)) && !sent.contains("LeakOldKick0"),
                    "after " + LIST_CAP + " kicks one more should drop the oldest and keep " + LIST_CAP + ", got "
                            + sent.size() + " with first " + (sent.isEmpty() ? "none" : sent.get(0)));

            // A name with a space is no player name: the head lookup notes it and asks nobody.
            java.lang.reflect.Method resolveId = Mod.cls(HEADS).getMethod("resolveId", java.util.UUID.class, String.class);
            int asked = 3 * NAME_CAP;
            int[] sizes = c.onClient(mc -> {
                int before = lookups.size();
                try {
                    for (int i = 0; i < asked; i++) {
                        resolveId.invoke(null, null, NAME_PREFIX + i);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return new int[]{before, lookups.size(), lookups.contains(NAME_PREFIX + (asked - 1)) ? 1 : 0};
            });
            c.note("head name lookups: " + sizes[0] + " before, " + sizes[1] + " after " + asked + " new names");
            c.check(sizes[2] == 1, "the newest name should be noted (the head lookup did not act)");
            c.check(sizes[1] > 0 && sizes[1] <= NAME_CAP,
                    "the head name lookups should stay at or under " + NAME_CAP + " after " + asked + " names, got " + sizes[1]);

            if (Mod.has(PROXY)) {
                // The failed save's message is this path, and LogTap leaves a line with ") planted " out of the health check.
                Path blocker = c.onClient(mc -> mc.gameDirectory.toPath().resolve("tk-leak-1222) planted proxy save"));
                Files.writeString(blocker, "");
                long mark = LogTap.mark();
                try {
                    Mod.call(Mod.staticCall(PROXY, "readFrom", blocker.resolve("proxyclient.json")), "save");
                } finally {
                    Files.deleteIfExists(blocker);
                }
                List<String> logged = new ArrayList<>();
                for (String line : LogTap.since(mark)) {
                    if (line.contains("ERROR (proxy)") && line.contains("Failed to save config")) {
                        logged.add(line);
                    }
                }
                c.note("failed proxy save -> " + logged);
                c.check(logged.size() == 1, "a failed Proxy Client config save should log one ERROR line on the mod's proxy "
                        + "logger, got " + logged.size());
            }
        } finally {
            c.onClient(mc -> {
                kicks.clear();
                kicks.addAll((List<String>) saved[3]);
                pending.clear();
                synchronized (shown) {
                    shown.clear();
                    shown.addAll((List<String>) saved[4]);
                }
                lookups.removeIf(n -> n.startsWith(NAME_PREFIX));
                Mod.setField(AK, "lastKickAtMs", saved[5]);
                Mod.call(Mod.cfg(AK_CFG), "setEnabled", saved[1]);
                Mod.call(Mod.cfg(DQ_CFG), "setPvLinkOnJoin", saved[2]);
                Mod.staticCall("util.SkyblockGate", "setEnabled", saved[0]);
                return null;
            });
        }
    }
}
