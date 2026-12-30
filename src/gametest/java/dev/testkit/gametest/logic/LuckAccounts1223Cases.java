package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 1223-logic-luck-accounts (leakstate-luck-1223): the chest bonuses How Lucky Are You reads (Treasure accessory, Boss Luck
 * perk) belong to one account's SkyBlock profile. Another account with a profile of the same name, an answer that comes in
 * after the switch and somebody else's mod profile bring nothing, and the account switched to is asked for at once. On the
 * TEST thread: an answer is filed by a client task.
 */
final class LuckAccounts1223Cases {
    private static final String CFG = "luck.LuckConfig";
    private static final String STORE = "luck.LuckStore";
    private static final String BONUS = "luck.LuckBonuses";
    private static final String PROFILE = "TkLuck";

    private static ClientGameTestContext ctx;
    private static Minecraft mc;

    private LuckAccounts1223Cases() {
    }

    static void accounts(ClientGameTestContext context, LogicCase c) throws Exception {
        ctx = context;
        mc = ctx.computeOnClient(client -> client); // getInstance() refuses this thread
        User first = mc.getUser();
        User second = new User("TkCharlie", UUID.fromString("c3c3c3c3-0000-4000-8000-000000001223"), "0", Optional.empty(),
                Optional.empty());
        Path file = (Path) Mod.field(CFG, "CONFIG_PATH");
        String was = Files.exists(file) ? Files.readString(file) : null;
        Object askedAt = Mod.field(BONUS, "askedAt");
        try {
            onClient(() -> Mod.staticCall(BONUS, "seen", PROFILE, 3, 0)); // the Accessory Bag
            answer(first.getProfileId(), 4);
            c.eq("the first account's Artifact and Boss Luck IV are read", "3/4", bonuses());

            signIn(second);
            c.eq("another account's profile of the same name has none read yet", "0/0", bonuses());
            answer(first.getProfileId(), 4);
            c.eq("an answer about the first account that comes in now is not filed under the second", "0/0", bonuses());
            answer(second.getProfileId(), 1);
            c.eq("its own answer is", "0/1", bonuses());

            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"version\":2,\"chestBonuses\":{\"" + PROFILE + "\":[3,4]}}");
            onClient(() -> Mod.staticCall(CFG, "load"));
            c.eq("a mod profile made on another account brings no bonuses", "0/1", bonuses());

            // Its records are queued on the shared writer: a switch back no real sign-in is fast enough for reads the old file.
            Mod.staticCall(STORE, "drain");
            signIn(first);
            c.eq("the first account has its own back", "3/4", bonuses());
            Mod.staticCall(STORE, "drain");
            onClient(() -> Mod.staticCall(STORE, "load"));
            c.eq("and after a restart", "3/4", bonuses());

            onClient(() -> Mod.call(Mod.cfg(CFG), "setEnabled", true));
            long minuteAgo = System.currentTimeMillis() - 60_000L;
            Mod.setField(BONUS, "askedAt", minuteAgo);
            onClient(() -> Mod.staticCall(BONUS, "refresh"));
            c.eq("an account asked for a minute ago is not asked for again", minuteAgo, Mod.field(BONUS, "askedAt"));
            signIn(second);
            onClient(() -> Mod.staticCall(BONUS, "refresh"));
            c.check("the account switched to is asked for at once", (Long) Mod.field(BONUS, "askedAt") > minuteAgo, "not asked for");
        } finally {
            signIn(first);
            Mod.setField(BONUS, "askedAt", askedAt);
            if (was == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, was);
            }
            onClient(() -> Mod.staticCall(CFG, "load"));
        }
    }

    /** "Treasure tier/Boss Luck level" the odds are worked out with. */
    private static String bonuses() throws Exception {
        String[] out = new String[1];
        onClient(() -> {
            Object cfg = Mod.staticCall(CFG, "getInstance");
            out[0] = Mod.call(cfg, "treasure", PROFILE) + "/" + Mod.call(cfg, "bossLuck", PROFILE);
        });
        return out[0];
    }

    /** What the profile API answers for {@code account}, handed on as {@code LuckBonuses.refresh} does, and filed. */
    private static void answer(UUID account, int bossLuck) throws Exception {
        JsonObject body = JsonParser.parseString("{\"profiles\":[{\"profile_id\":\"p\",\"cute_name\":\"" + PROFILE
                + "\",\"selected\":true,\"members\":{\"" + account.toString().replace("-", "")
                + "\":{\"player_data\":{\"perks\":{\"catacombs_boss_luck\":" + bossLuck + "}}}}}]}").getAsJsonObject();
        List<?> profiles = (List<?>) Mod.staticCall("profileviewer.data.SbProfile", "parseAll", body, account);
        ((CompletableFuture<?>) Mod.call(profiles.get(0), "inventories")).get(10, TimeUnit.SECONDS);
        // On the client thread: with the bag decoded, read runs its callback on the caller, and getInstance() refuses this one.
        onClient(() -> Mod.staticCall(BONUS, "read", profiles));
        ctx.waitTicks(2);
    }

    /** What AccountApplier does as far as the records go: another signed-in user, then the notice. */
    private static void signIn(User user) throws Exception {
        Field f = Minecraft.class.getDeclaredField("user");
        f.setAccessible(true);
        if (f.get(mc) == user) {
            return;
        }
        f.set(mc, user);
        onClient(() -> Mod.staticCall("shared.SharedRecords", "accountChanged"));
    }

    private static void onClient(Runnable r) throws Exception {
        ctx.runOnClient(client -> r.run());
    }
}
