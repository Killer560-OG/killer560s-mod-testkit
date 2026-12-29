package dev.testkit.gametest.hx;

import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.failed;
import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.forget;
import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.join;
import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.said;
import static dev.testkit.gametest.hx.HxJoinerStats1225Cases.stats;
import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Auto Kick's requirements besides the floor time (mod sweepfeat-reqs-1225). What a joiner has is put in the lookups' own
 * caches, so nothing goes online.
 * <ul>
 *   <li>1225-hx-autokick-needs: a file from before them asks for the floor time alone; Catacombs level, class level (from
 *       the join line, nothing looked up) and secrets per run each kick who is below and pass who is not; one chat line
 *       names everything missed and nothing else; a joiner nobody can look up is not kicked.</li>
 *   <li>1225-hx-autokick-profile: runs on the floor (Normal and Master apart) and the needed item, found in a backpack;
 *       a profile that hides its items and a name that is no item kick nobody; nor does a time that is too slow while the
 *       profile lookup failed.</li>
 *   <li>1225-hx-autokick-why: Let Friends Through and Tell Them Why, each OFF then ON: the friend is not judged, and party
 *       chat says why at least a second before the kick.</li>
 * </ul>
 */
public final class HxAutoKickReqs1225Cases {

    private static final String AK = "autokick.AutoKickFeature";
    private static final String CFG = HxJoinerStats1225Cases.AK_CFG;
    private static final String STATS = "partyfinder.PartyFinderStatsApi";
    private static final String PV = "profileviewer.api.ProfileViewerApi";
    private static final String CATALOG = "itembrowser.SkyblockItemRepository";

    private HxAutoKickReqs1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-autokick-needs", HxAutoKickReqs1225Cases::needs);
        s.test("1225-hx-autokick-profile", HxAutoKickReqs1225Cases::profile);
        s.test("1225-hx-autokick-why", HxAutoKickReqs1225Cases::friendsAndWhy);
    }

    /** Makes the item list these names alone, or puts back what this returned. Client thread. */
    public static Object items(Object was, String... names) {
        Object before = Mod.staticCall(CATALOG, "getItems");
        if (was != null) {
            Mod.setField(CATALOG, "items", was);
            return before;
        }
        Constructor<?> made = Mod.cls("itembrowser.SkyblockItemEntry").getDeclaredConstructors()[0];
        List<Object> list = new ArrayList<>();
        for (String name : names) {
            Object[] args = Arrays.stream(made.getParameterTypes())
                    .map(t -> t == String.class ? name : t == List.class ? List.of() : t == int.class ? (Object) 0 : null).toArray();
            try {
                list.add(made.newInstance(args));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        Mod.setField(CATALOG, "items", list);
        return before;
    }

    /** Auto Kick ON for Floor 7 with a 5:00 limit, its file otherwise as one from before the requirements. */
    private static Settings on(Session c) {
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        Path file = c.onClient(mc -> (Path) Mod.field(CFG, "CONFIG_PATH"));
        byte[][] was = new byte[1][];
        return new Settings(c).custom(() -> {
            was[0] = HxBlacklist1225Cases.bytes(file);
            HxBlacklist1225Cases.write(file, "{\"enabled\":true,\"floorSource\":\"FIXED\",\"queueFloor\":\"F7\",\"target.F7\":300}"
                    .getBytes(StandardCharsets.UTF_8));
            Mod.staticCall(CFG, "load");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
        }, () -> {
            HxBlacklist1225Cases.write(file, was[0]);
            Mod.staticCall(CFG, "load");
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
        });
    }

    private static void set(Session c, String setter, Object value) {
        c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), setter, value));
    }

    private static void need(Session c, String which, int least) {
        c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setNeed", Mod.enumValue(CFG + "$Need", which), least));
    }

    @SuppressWarnings("unchecked")
    private static List<String> decisions(String name) {
        return ((List<String>) Mod.staticCall(AK, "decisions")).stream().filter(d -> d.startsWith(name + " ")).toList();
    }

    /** {@code name} joins and is judged once, as {@code want}. */
    private static void judged(Session c, String name, int mageLevel, String want) {
        c.hx().chat(join(name, "Mage", mageLevel));
        c.waitUntil("a decision on " + name, mc -> !decisions(name).isEmpty(), 400);
        c.ctx().waitTicks(3);
        List<String> got = c.onClient(mc -> decisions(name));
        c.check(got.equals(List.of(name + " " + want)), name + " was judged " + got + ", not \"" + want + "\"");
    }

    /** Whether the Party Finder lookup knows anything about {@code name}: asked for, answered or failed. */
    private static boolean lookedUp(Session c, String name) {
        return c.onClient(mc -> Stream.of("WANTS", "FAILED", "CACHE")
                .anyMatch(m -> ((Map<?, ?>) Mod.field(STATS, m)).containsKey(name.toLowerCase(Locale.ROOT))));
    }

    /** The kicks sent are exactly {@code names}, in this order, and no more follow. */
    private static void kicked(Session c, String... names) {
        List<String> want = Arrays.stream(names).map(n -> "p kick " + n).toList();
        c.waitUntil("the kicks " + want, mc -> commandsStarting(c, "p kick").size() >= want.size(), 80 * (names.length + 1));
        c.ctx().waitTicks(80);
        c.check(commandsStarting(c, "p kick").equals(want), "kicks " + commandsStarting(c, "p kick") + ", not " + want);
    }

    /** The one chat line about {@code name} ends with {@code want}. */
    private static void says(Session c, String name, String want) {
        List<String> got = said(c, name).stream().filter(l -> !l.replaceAll("§.", "").startsWith("Party Finder")).toList();
        c.check(got.size() == 1 && got.get(0).endsWith(want), "chat about " + name + ": " + got + ", not \"" + want + "\"");
    }

    // ---- 1225-hx-autokick-needs ---------------------------------------------------------------------------------------

    private static void needs(Session c) {
        try (Settings set = on(c)) {
            hub(c);
            c.hx().stub(null, "p");
            String fresh = c.onClient(mc -> {
                Object k = Mod.cfg(CFG);
                List<Object> least = new ArrayList<>();
                for (Object n : Mod.cls(CFG + "$Need").getEnumConstants()) {
                    least.add(Mod.call(k, "getNeed", n));
                }
                return Mod.call(k, "isJudgeTime") + " " + Mod.call(k, "isFriendsPass") + " " + Mod.call(k, "isTellWhy") + " " + least
                        + " \"" + Mod.call(k, "getNeededItem") + "\"";
            });
            c.check(fresh.equals("true false false [0, 0, 0, 0] \"\""), "a file from before the requirements reads " + fresh);
            stats(c, "HxTimeOnly", 12, 1, null, 0, "s_plus floor_7 4:30");
            judged(c, "HxTimeOnly", 3, "F7 S+ 4:30 limit 5:00 -> ok");

            // Each requirement alone, the floor time left out.
            set(c, "setJudgeTime", false);
            judged(c, "HxNoAsk", 3, "F7 nothing asked -> ok");
            c.check(!lookedUp(c, "HxNoAsk"), "a joiner nothing is asked of was looked up");
            need(c, "CATACOMBS", 40);
            stats(c, "HxCataLow", 39.9, 9, null, 0, "s_plus floor_7 9:00");
            judged(c, "HxCataLow", 45, "F7 Cata 39 needs 40 -> kick");
            stats(c, "HxCataOk", 40, 9, null, 0, "s_plus floor_7 9:00");
            judged(c, "HxCataOk", 45, "F7 Cata 40 needs 40 -> ok");
            need(c, "CATACOMBS", 0);
            need(c, "SECRETS", 8);
            stats(c, "HxSecretsLow", 50, 4.14, null, 0);
            judged(c, "HxSecretsLow", 45, "F7 4.1 secrets/run needs 8 -> kick");
            stats(c, "HxSecretsOk", 50, 7.96, null, 0);
            judged(c, "HxSecretsOk", 45, "F7 8.0 secrets/run needs 8 -> ok");
            // Below the class level the join line is enough, whatever else is asked.
            need(c, "CLASS", 30);
            judged(c, "HxClassLow", 29, "F7 Mage 29 needs 30 -> kick");
            c.check(!lookedUp(c, "HxClassLow"), "a joiner below the class level was looked up");
            need(c, "SECRETS", 0);
            judged(c, "HxClassOk", 30, "F7 Mage 30 needs 30 -> ok");

            // Everything at once: the line names what was missed, not what was fine.
            set(c, "setJudgeTime", true);
            need(c, "CATACOMBS", 40);
            need(c, "SECRETS", 8);
            stats(c, "HxAll", 32, 9, null, 0, "s_plus floor_7 5:40");
            judged(c, "HxAll", 31, "F7 S+ 5:40 limit 5:00, Mage 31 needs 30, Cata 32 needs 40, 9.0 secrets/run needs 8 -> kick");
            says(c, "HxAll", "HxAll - Floor 7 S+ 5:40, limit 5:00; Cata 32, needs 40. Kicking.");

            // Nobody can say anything about this one (asked for online, which this client cannot reach): not kicked.
            judged(c, "HxNobody", 45, "F7 lookup failed -> none");
            c.check(lookedUp(c, "HxNobody"), "premise: HxNobody was never asked for");
            says(c, "HxNobody", "Couldn't look up HxNobody's times - not kicked.");
            kicked(c, "HxCataLow", "HxSecretsLow", "HxClassLow", "HxAll");
            c.note("kicked exactly the four who were below; the time-only file, the two not looked up and the failed lookup kicked nobody");
        } finally {
            forget(c, "HxTimeOnly", "HxCataLow", "HxCataOk", "HxSecretsLow", "HxSecretsOk", "HxAll", "HxNobody");
        }
    }

    // ---- 1225-hx-autokick-profile -------------------------------------------------------------------------------------

    private static ItemStack named(String name) {
        ItemStack stack = new ItemStack(Items.IRON_SWORD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    /** What the profile lookup answers for {@code name}: finished F7 and M7 runs, and one backpack (null hides the items). */
    @SuppressWarnings("unchecked")
    private static void seed(Session c, String name, int f7, int m7, List<ItemStack> backpack) {
        c.ctx().runOnClient(mc -> {
            try {
                UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
                String json = "{\"success\":true,\"profiles\":[{\"profile_id\":\"p1\",\"cute_name\":\"Mango\",\"selected\":true,\"members\":{\""
                        + id.toString().replace("-", "") + "\":{\"dungeons\":{\"dungeon_types\":{\"catacombs\":{\"experience\":1000000,"
                        + "\"tier_completions\":{\"7\":" + f7 + "}},\"master_catacombs\":{\"tier_completions\":{\"7\":" + m7 + "}}}}"
                        + (backpack == null ? "" : ",\"inventory\":{\"inv_contents\":{\"data\":\"\"}}") + "}}}]}";
                List<Object> profiles = (List<Object>) Mod.staticCall("profileviewer.data.SbProfile", "parseAll",
                        JsonParser.parseString(json).getAsJsonObject(), id);
                if (backpack != null) {
                    Object bag = Mod.cls("profileviewer.data.SbProfile$Backpack").getDeclaredConstructor(int.class, ItemStack.class, List.class)
                            .newInstance(0, new ItemStack(Items.CHEST), backpack);
                    List<Object> none = List.of();
                    Object all = Mod.cls("profileviewer.data.SbProfile$Inventories").getDeclaredConstructors()[0].newInstance(none, none, none,
                            none, List.of(bag), none, -1, none, none, none, none, none);
                    setInstanceField(profiles.get(0), "inventories", CompletableFuture.completedFuture(all));
                }
                Class<?> result = Mod.cls(PV + "$ProfilesResult");
                long now = System.currentTimeMillis();
                Constructor<?> cached = Mod.cls(PV + "$Cached").getDeclaredConstructor(result, long.class);
                cached.setAccessible(true);
                ((Map<UUID, Object>) Mod.field(PV, "CACHE")).put(id, cached.newInstance(
                        result.getDeclaredConstructor(UUID.class, List.class, String.class, long.class).newInstance(id, profiles, "test", now), now));
                ((Map<String, Object>) Mod.field(PV, "NAME_CACHE")).put(name.toLowerCase(Locale.ROOT),
                        Mod.cls(PV + "$ResolvedPlayer").getDeclaredConstructor(UUID.class, String.class).newInstance(id, name));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not seed " + name + ": " + e, e);
            }
        });
    }

    private static void profile(Session c) {
        Object[] was = new Object[1];
        try (Settings set = on(c).custom(() -> was[0] = items(null, "Hyperion", "Aspect of the End"), () -> items(was[0]))) {
            hub(c);
            c.hx().stub(null, "p");
            set(c, "setJudgeTime", false);
            need(c, "RUNS", 50);
            seed(c, "HxRunsLow", 12, 300, null);
            judged(c, "HxRunsLow", 40, "F7 runs 12 needs 50 -> kick");
            says(c, "HxRunsLow", "HxRunsLow - Floor 7 runs 12, needs 50. Kicking.");
            seed(c, "HxRunsOk", 50, 0, null);
            judged(c, "HxRunsOk", 40, "F7 runs 50 needs 50 -> ok");
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setQueueFloor", Mod.enumValue(CFG + "$Floor", "M7")));
            seed(c, "HxRunsMaster", 12, 300, null);
            judged(c, "HxRunsMaster", 40, "M7 runs 300 needs 50 -> ok");
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(CFG), "setQueueFloor", Mod.enumValue(CFG + "$Floor", "F7")));

            need(c, "RUNS", 0);
            set(c, "setNeededItem", "hyperion");
            seed(c, "HxItemYes", 1, 0, List.of(named("Aspect of the End"), ItemStack.EMPTY, named("Heroic Hyperion ✪✪✪✪✪")));
            judged(c, "HxItemYes", 40, "F7 has hyperion needs one -> ok");
            seed(c, "HxItemNo", 1, 0, List.of(named("Aspect of the End")));
            judged(c, "HxItemNo", 40, "F7 no hyperion needs one -> kick");
            says(c, "HxItemNo", "HxItemNo - no hyperion, needs one. Kicking.");
            seed(c, "HxItemHidden", 1, 0, null);
            judged(c, "HxItemHidden", 40, "F7 hyperion hidden needs one -> ok");
            says(c, "HxItemHidden", "HxItemHidden's profile hides its items - hyperion not checked, not kicked.");
            set(c, "setNeededItem", "hyperoin");
            seed(c, "HxItemTypo", 1, 0, List.of(named("Aspect of the End")));
            judged(c, "HxItemTypo", 40, "F7 nothing asked -> ok");

            // The time is known and too slow, the profile is not to be had: nobody is kicked on half an answer.
            set(c, "setNeededItem", "");
            set(c, "setJudgeTime", true);
            need(c, "RUNS", 50);
            stats(c, "HxGone", 30, 3, null, 0, "s_plus floor_7 9:00");
            judged(c, "HxGone", 40, "F7 lookup failed -> none");
            says(c, "HxGone", "Couldn't look up HxGone's profile - not kicked.");
            kicked(c, "HxRunsLow", "HxItemNo");
            c.note("kicked the one short of runs and the one without the item; hidden items, a mistyped item and a failed profile lookup kicked nobody");
        } finally {
            forget(c, "HxGone");
        }
    }

    // ---- 1225-hx-autokick-why -----------------------------------------------------------------------------------------

    private static void friendsAndWhy(Session c) {
        String list = "social.FriendsListConfig";
        try (Settings set = on(c).custom(() -> Mod.call(Mod.cfg(list), "noteScanned", "HxFriend", true, ""),
                () -> {
                    ((Map<?, ?>) Mod.field(Mod.cfg(list), "friends")).remove("hxfriend");
                    setInstanceField(Mod.cfg(list), "snapshot", null);
                })) {
            hub(c);
            c.hx().stub(null, "p");
            c.hx().stub(null, "pc");
            for (String name : new String[]{"HxFriend", "HxStranger", "HxTold"}) {
                stats(c, name, 30, 3, null, 0, "s_plus floor_7 5:40");
            }
            String slow = "F7 S+ 5:40 limit 5:00 -> kick";
            set(c, "setFriendsPass", true);
            judged(c, "HxFriend", 40, "F7 friend -> none");
            judged(c, "HxStranger", 40, slow);
            kicked(c, "HxStranger");
            c.check(commandsStarting(c, "pc").isEmpty(), "Tell Them Why is OFF and party chat got " + commandsStarting(c, "pc"));

            // OFF the friend is judged like anyone; Tell Them Why ON, the reason goes first.
            set(c, "setFriendsPass", false);
            forgetDecisions(c);
            judged(c, "HxFriend", 40, slow);
            kicked(c, "HxStranger", "HxFriend");
            set(c, "setTellWhy", true);
            c.hx().chat(join("HxTold", "Mage", 40));
            c.waitUntil("the reason in party chat", mc -> !commandsStarting(c, "pc").isEmpty(), 100);
            c.check(commandsStarting(c, "p kick").size() == 2, "the kick did not wait for the reason: " + c.commands());
            c.waitUntil("the kick of HxTold", mc -> commandsStarting(c, "p kick").size() > 2, 100);
            long gap = c.onClient(mc -> (Long) Mod.field(AK, "lastKickAtMs") - (Long) Mod.field(AK, "lastTellAtMs"));
            c.check(gap >= 1_000 && gap < 3_000, "the kick went " + gap + " ms after the reason");
            kicked(c, "HxStranger", "HxFriend", "HxTold");
            c.check(commandsStarting(c, "pc").equals(List.of("pc Kicking HxTold: Floor 7 S+ 5:40, limit 5:00")),
                    "party chat got " + commandsStarting(c, "pc"));
            c.note("the friend passed with the switch ON and was kicked with it OFF; the reason went " + gap + " ms before the kick");
        } finally {
            forget(c, "HxFriend", "HxStranger", "HxTold");
        }
    }

    /** So a name can be judged a second time. */
    private static void forgetDecisions(Session c) {
        c.ctx().runOnClient(mc -> ((List<?>) Mod.field(AK, "decisions")).clear());
    }
}
