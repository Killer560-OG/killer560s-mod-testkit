package dev.testkit.gametest.hx;

import com.mojang.authlib.GameProfile;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * How Lucky Are You in-depth check (mod branch howlucky-1202). Every case fails on the jar before it and has a control:
 * <ul>
 *   <li>1202-luck-dungeonmobs: in a dungeon a starred "Flaming" mob (his real nametag glyphs) and a player-model mob
 *       (Shadow Assassin) count when an ability line names them; a real player does not, and neither does the Blaze
 *       puzzle's Blaze, which the table only knows as an overworld mob.</li>
 *   <li>1202-luck-hurtfirst: of two mobs in an ability's reach the one being hurt is the one marked, not the nearer one.</li>
 *   <li>1202-luck-warpaway: a mob lost to a 200-block teleport right after a hit is not a kill; one removed beside him is.</li>
 *   <li>1202-luck-books: a Croesus claim's "Enchanted Book" is told by its id, "[Lvl 1] Spirit" is the Spirit Pet.</li>
 *   <li>1202-luck-mfpermob: Auto Magic Find uses the last value printed for that mob, not the last line of all.</li>
 *   <li>1202-luck-overall: the percentile is the binomial one, and a player ahead on every one of 30 drops reads far above
 *       the plain average of their percentiles.</li>
 *   <li>1202-luck-oldmobs: new mob kills go beside the old ones; Hide Old Mob Kills (default OFF) leaves the old out, the
 *       store keeps both, and the switch survives a reload.</li>
 * </ul>
 */
final class HxLuck1202Cases {

    private static final String LS = "luck.LuckStore";
    private static final String LD = "luck.LuckDetector";
    private static final String LK = "luck.LuckKills";
    private static final String CFG = "luck.LuckConfig";
    private static final String MATH = "luck.LuckMath";
    private static final int ID_MOB = 9_120_201;
    private static final int ID_REAL = 9_120_202;

    private HxLuck1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-luck-dungeonmobs", HxLuck1202Cases::dungeonMobs);
        s.test("1202-luck-hurtfirst", HxLuck1202Cases::hurtFirst);
        s.test("1202-luck-warpaway", HxLuck1202Cases::warpAway);
        s.test("1202-luck-books", HxLuck1202Cases::books);
        s.test("1202-luck-mfpermob", HxLuck1202Cases::mfPerMob);
        s.test("1202-luck-overall", HxLuck1202Cases::overall);
        s.test("1202-luck-oldmobs", HxLuck1202Cases::oldMobs);
        s.test("1203-luck-score-odds", HxLuck1202Cases::scoreOdds);
        s.test("1203-luck-seen-chests", HxLuck1202Cases::seenChests);
        s.test("1203-luck-seen-merge", HxLuck1202Cases::seenMerge);
    }

    private static Object row(Session c, String key) {
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            List<Object> rows = (List<Object>) Mod.staticCall(LS, "rows", null, false);
            return rows.stream().filter(r -> key.equals(Mod.call(r, "key"))).findFirst().orElse(null);
        });
    }

    private static double num(Session c, String key, String field) {
        Object r = row(c, key);
        return r == null ? 0 : ((Number) Mod.call(r, field)).doubleValue();
    }

    private static long attempts(Session c, String activity) {
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            Map<String, Long> m = (Map<String, Long>) Mod.staticCall(LS, "attempts", (Object) null);
            return m.getOrDefault(activity, 0L);
        });
    }

    private static void area(Session c, String area) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/02/26 §8m12AB", "", " §7⏣ " + area, "", "§ewww.hypixel.net");
        c.ctx().waitTicks(30);
    }

    private static void reset(Session c) {
        c.server().command("kill @e[type=minecraft:husk]");
        c.ctx().waitTicks(30);
        c.ctx().runOnClient(mc -> Mod.staticCall(LD, "resetForTest"));
    }

    private static void summon(Session c, String name, double ahead, String tag, String health) {
        c.server().command("execute as @p at @s rotated ~ 0 run summon minecraft:husk ^ ^ ^" + ahead + " {NoAI:1b,Silent:1b,"
                + "PersistenceRequired:1b,CustomNameVisible:1b,CustomName:\"" + name + "\",Health:" + health + "f,Tags:[\"" + tag + "\"]}");
        String end = name.substring(Math.max(0, name.length() - 14));
        c.waitUntil("the " + name + " husk reached the client", mc -> {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.hasCustomName() && e.getCustomName().getString().endsWith(end) && e.isAlive()) {
                    return true;
                }
            }
            return false;
        }, 60);
    }

    private static void implosion(Session c, int n) {
        c.hx().chat("§r§7Your Implosion hit §r§c" + n + " §r§7enem" + (n == 1 ? "y" : "ies") + " for §r§c36,865,522.3 §r§7damage.");
    }

    // ---- 1202-luck-dungeonmobs ---------------------------------------------------------------------------------------

    private static void dungeonMobs(Session c) {
        try {
            area(c, "§cThe Catacombs §7(F7)");
            reset(c);
            c.check((Boolean) c.onClient(mc -> Mod.staticCall("secrets.DungeonState", "isInDungeon")), "the sidebar did not read as a dungeon");
            long s0 = attempts(c, "mob:Crypt Souleater");
            long a0 = attempts(c, "mob:Shadow Assassin");
            long b0 = attempts(c, "mob:Blaze");
            summon(c, "\ue084\ue085\ue083 ✯ Flaming Crypt Souleater 800k❤", 2.2, "luck1202", "1.0");
            implosion(c, 1);
            c.ctx().waitTicks(4);
            c.server().command("kill @e[type=minecraft:husk]");
            c.waitUntil("the starred Flaming Crypt Souleater counted", mc -> attempts(c, "mob:Crypt Souleater") == s0 + 1, 100);

            c.ctx().waitTicks(30); // the first husk's death animation (about 20 ticks) must end, or the next hit marks that corpse
            // The Blaze puzzle's Blaze: tracked and killed the same way, but no Dungeon Mob of the table.
            summon(c, "[Lv15] Blaze 1,000/1,000❤", 2.2, "luck1202", "1.0");
            implosion(c, 1);
            c.ctx().waitTicks(4);
            c.server().command("kill @e[type=minecraft:husk]");
            c.waitUntil("the puzzle Blaze's death was read", mc -> String.valueOf((Object) Mod.field(LK, "lastKill")).contains("Blaze"), 100);
            c.check(attempts(c, "mob:Blaze") == b0, "a dungeon Blaze counted as an overworld Blaze");

            // Player models: Hypixel's (version 2 UUID) is a mob, a real player wearing the same tag is not.
            for (boolean real : new boolean[]{true, false}) {
                int id = real ? ID_REAL : ID_MOB;
                c.ctx().runOnClient(mc -> {
                    RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(real ? UUID.randomUUID()
                            : new UUID(0x0000_0000_0000_2000L, 0x8000_0000_0000_0001L), real ? "TkRealGuy" : "Shadow Assassin"));
                    p.setId(id);
                    p.setPos(mc.player.getX() + 2, mc.player.getY(), mc.player.getZ());
                    p.setCustomName(Component.literal("Shadow Assassin 4.2M❤"));
                    mc.level.addEntity(p);
                });
                c.ctx().waitTicks(4); // the player model must be in the world before the ability line is read
                implosion(c, 1);
                c.ctx().waitTicks(6);
                c.note("dbg " + c.onClient(mc -> mc.level.getEntity(id) == null ? "gone" : "uuidVersion " + mc.level.getEntity(id).getUUID().version()
                        + " tracked " + Mod.field(LK, "TRACKED") + " lastKill " + Mod.field(LK, "lastKill")));
                c.ctx().runOnClient(mc -> mc.level.removeEntity(id, Entity.RemovalReason.KILLED));
                c.ctx().waitTicks(6);
                c.note((real ? "real player" : "player model") + ": Shadow Assassin " + a0 + " -> " + attempts(c, "mob:Shadow Assassin"));
                c.check(attempts(c, "mob:Shadow Assassin") == a0 + (real ? 0 : 1), real ? "a real player counted as a mob kill"
                        : "a player-model Shadow Assassin was not counted");
            }
        } finally {
            area(c, "§bHub");
        }
    }

    // ---- 1202-luck-hurtfirst -----------------------------------------------------------------------------------------

    private static void hurtFirst(Session c) {
        area(c, "§bHub");
        reset(c);
        long z0 = attempts(c, "mob:Zealot");
        long h0 = attempts(c, "mob:Water Hydra");
        summon(c, "[Lv73] Zealot 13,000/13,000❤", 2.2, "luckidle", "20.0");
        summon(c, "[Lv100] Water Hydra 500k/500k❤", 5, "luckhurt", "20.0");
        c.server().command("damage @e[tag=luckhurt,limit=1] 1 minecraft:magic");
        // Hypixel's hurt packets come before its ability line; here the line is injected, so wait for the hurt first.
        c.waitUntil("the client sees the Hydra hurt", mc -> java.util.stream.StreamSupport
                .stream(mc.level.entitiesForRendering().spliterator(), false)
                .anyMatch(e -> e instanceof net.minecraft.world.entity.LivingEntity l && l.hurtTime > 0), 40);
        implosion(c, 1);
        c.ctx().waitTicks(5);
        c.server().command("kill @e[type=minecraft:husk]");
        c.ctx().waitTicks(40);
        c.note("Zealot (nearer) +" + (attempts(c, "mob:Zealot") - z0) + ", Hydra (hurt) +" + (attempts(c, "mob:Water Hydra") - h0));
        c.check(attempts(c, "mob:Water Hydra") == h0 + 1, "the mob the ability hurt was not counted");
        c.check(attempts(c, "mob:Zealot") == z0, "the nearer mob the ability did not hurt was counted");
    }

    // ---- 1202-luck-warpaway ------------------------------------------------------------------------------------------

    private static void warpAway(Session c) {
        area(c, "§bHub");
        reset(c);
        long z0 = attempts(c, "mob:Zealot");
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        for (boolean away : new boolean[]{true, false}) {
            c.ctx().runOnClient(mc -> {
                net.minecraft.world.entity.monster.zombie.Husk h = new net.minecraft.world.entity.monster.zombie.Husk(
                        net.minecraft.world.entity.EntityTypes.HUSK, mc.level);
                h.setId(ID_MOB);
                h.setPos(mc.player.getX() + 2, mc.player.getY(), mc.player.getZ());
                h.setCustomName(Component.literal("[Lv73] Zealot 13,000/13,000❤"));
                mc.level.addEntity(h);
            });
            implosion(c, 1);
            c.ctx().waitTicks(6);
            if (away) {
                int x = (int) Math.floor(at[0]) + 60;
                int y = (int) Math.floor(at[1]) - 1;
                int z = (int) Math.floor(at[2]);
                c.server().command("fill " + (x - 3) + " " + y + " " + (z - 3) + " " + (x + 3) + " " + y + " " + (z + 3) + " stone keep");
                c.server().command("tp @p " + (at[0] + 60) + " " + at[1] + " " + at[2]); // absolute: the server's own idea of where he stands is not his client's
                c.waitUntil("he is 60 blocks away", mc -> mc.player.getX() > at[0] + 50, 60);
            }
            c.ctx().runOnClient(mc -> mc.level.removeEntity(ID_MOB, Entity.RemovalReason.DISCARDED));
            c.ctx().waitTicks(6);
            c.note((away ? "after a teleport: " : "beside him: ") + (attempts(c, "mob:Zealot") - z0));
            c.check(attempts(c, "mob:Zealot") == z0 + (away ? 0 : 1), away ? "a mob left behind by a teleport counted as a kill"
                    : "a mob removed beside him right after his hit was not counted");
            if (away) {
                c.server().command("tp @p " + at[0] + " " + at[1] + " " + at[2]);
                c.waitUntil("he is back", mc -> Math.abs(mc.player.getX() - at[0]) < 3, 60);
                c.ctx().waitTicks(40);
            }
        }
    }

    // ---- 1202-luck-books ---------------------------------------------------------------------------------------------

    private static void books(Session c) {
        String book = "chest:F7:Bedrock|Enchanted Book (Ultimate Wise II)";
        String pet = "chest:F4:Obsidian|Spirit Pet";
        double b0 = num(c, book, "got");
        double p0 = num(c, pet, "got");
        c.ctx().runOnClient(mc -> {
            try {
                var priced = Mod.cls("croesus.DungeonChestValuer$PricedItem").getConstructors()[0];
                var value = Mod.cls("croesus.DungeonChestValuer$ChestValue").getConstructors()[0];
                Object bedrock = Mod.enumValue("croesus.DungeonChestValuer$ChestType", "BEDROCK");
                // As 2,111 books of his claim log read: the plain name, the enchantment only in the id.
                Object wise = priced.newInstance("Enchanted Book", "ENCHANTMENT_ULTIMATE_WISE_2", 1, 0L, false);
                Object other = priced.newInstance("Enchanted Book", "ENCHANTMENT_ULTIMATE_WISE_9", 1, 0L, false);
                Object spirit = priced.newInstance("[Lvl 1] Spirit", "PET_SPIRIT", 1, 0L, false);
                Mod.staticCall("croesus.CroesusProfitLog", "record", "F7", value.newInstance(bedrock, 0, 4_000_000L,
                        List.of(wise, other), 0L, 0L, false, 0, false), "test", "t-" + System.nanoTime(), 299);
                Mod.staticCall("croesus.CroesusProfitLog", "record", "F4", value.newInstance(Mod.enumValue("croesus.DungeonChestValuer$ChestType", "OBSIDIAN"), 0, 4_000_000L,
                        List.of(spirit), 0L, 0L, false, 0, false), "test", "t-" + System.nanoTime(), 299);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.note("Ultimate Wise II " + b0 + " -> " + num(c, book, "got") + ", Spirit Pet " + p0 + " -> " + num(c, pet, "got"));
        c.check(num(c, book, "got") == b0 + 1, "the book with id ENCHANTMENT_ULTIMATE_WISE_2 (and only it) must count once");
        c.check(num(c, pet, "got") == p0 + 1, "[Lvl 1] Spirit was not counted as the Spirit Pet");
    }

    // ---- 1202-luck-mfpermob ------------------------------------------------------------------------------------------

    private static void mfPerMob(Session c) {
        area(c, "§bHub");
        reset(c);
        Object cfg = c.onClient(mc -> Mod.staticCall(CFG, "getInstance"));
        c.check("AUTO".equals(c.onClient(mc -> Mod.call(cfg, "getMagicFindMode").toString())), "Magic Find is not on Last Seen");
        String pearl = "mob:Zealot|Enchanted Ender Pearl";
        kill(c, "[Lv73] Zealot 13,000/13,000❤", "mob:Zealot");
        c.hx().chat("§r§6§lRARE DROP! §r§aEnchanted Ender Pearl §r§b(+131 Magic Find)");
        c.ctx().waitTicks(10);
        kill(c, "[Lv100] Water Hydra 500k/500k❤", "mob:Water Hydra");
        c.hx().chat("§r§6§lRARE DROP! §r§aEnchanted Cooked Cod §r§b(+168 Magic Find)");
        c.ctx().waitTicks(10);
        double e0 = num(c, pearl, "expected");
        double b0 = num(c, pearl, "expectedBase");
        kill(c, "[Lv73] Zealot 13,000/13,000❤", "mob:Zealot");
        double ratio = (num(c, pearl, "expected") - e0) / (num(c, pearl, "expectedBase") - b0);
        c.note("the Zealot's odds were raised x" + ratio + ", want x2.31 (its own 131, not the Hydra's 168)");
        c.check(Math.abs(ratio - 2.31) < 1e-6, "a Zealot kill used x" + ratio + ", want x2.31");
    }

    private static void kill(Session c, String name, String activity) {
        long n = attempts(c, activity);
        summon(c, name, 2.2, "luck1202", "1.0");
        implosion(c, 1);
        c.ctx().waitTicks(4);
        c.server().command("kill @e[type=minecraft:husk]");
        c.waitUntil("the " + activity + " kill counted", mc -> attempts(c, activity) == n + 1, 100);
        c.ctx().waitTicks(25);
    }

    // ---- 1202-luck-overall -------------------------------------------------------------------------------------------

    private static void overall(Session c) {
        Object drop = c.onClient(mc -> Mod.call(Mod.staticCall("luck.DropTable", "get"), "byKey", "mob:Zealot|Enchanted Ender Pearl"));
        double[] r = c.onClient(mc -> {
            try {
                var make = Mod.cls("luck.LuckStore$Row").getDeclaredConstructors()[0];
                make.setAccessible(true);
                Object one = make.newInstance("k", "n", "a", 5L, 2.0, 2.0, 2L, drop);
                java.util.ArrayList<Object> many = new java.util.ArrayList<>();
                java.util.ArrayList<Object> even = new java.util.ArrayList<>();
                for (int i = 0; i < 30; i++) {
                    many.add(make.newInstance("k" + i, "n", "a", 10_000L, 100.0, 100.0, 105L, drop));
                    even.add(make.newInstance("k" + i, "n", "a", 10_000L, 100.0, 100.0, i % 2 == 0 ? 105L : 95L, drop));
                }
                return new double[]{(Double) Mod.call(one, "percentile"), luck(Mod.staticCall(LS, "summarize", many)),
                        luck(Mod.staticCall(LS, "summarize", even)), luck(Mod.staticCall(LS, "summarize", List.of(one)))};
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.note("2 of 5 at 40%: " + r[0] + "; 30 drops each 5% ahead: " + r[1] + "; half ahead, half behind: " + r[2] + "; one row alone: " + r[3]);
        // Binomial(5, 0.4): P(0) + P(1) + P(2)/2 = 0.07776 + 0.2592 + 0.1728 (a Poisson spread gives 0.5413).
        c.check(Math.abs(r[0] - 0.50976) < 1e-6, "2 of 5 tries at 40% reads " + r[0] + ", want the binomial 0.50976");
        c.check(r[1] > 0.99, "30 drops each 5% ahead of the odds read " + r[1] + " overall (a plain average says 0.69)");
        c.check(Math.abs(r[2] - 0.5) < 0.05, "15 ahead and 15 behind read " + r[2]);
        c.check(Math.abs(r[3] - r[0]) < 1e-9, "a single row's overall luck " + r[3] + " is not its own " + r[0]);
    }

    /** Summary's fourth number: "luck", "meanPercentile" before howlucky-1202. */
    private static double luck(Object summary) throws ReflectiveOperationException {
        var m = summary.getClass().getRecordComponents()[3].getAccessor();
        m.setAccessible(true);
        return (Double) m.invoke(summary);
    }

    // ---- 1202-luck-oldmobs -------------------------------------------------------------------------------------------

    private static void oldMobs(Session c) {
        area(c, "§bHub");
        reset(c);
        Object cfg = c.onClient(mc -> Mod.staticCall(CFG, "getInstance"));
        c.check(!(Boolean) c.onClient(mc -> Mod.call(cfg, "isHideOldMobs")), "Hide Old Mob Kills is on by default");
        String act = "mob:Zealot";
        try {
            kill(c, "[Lv73] Zealot 13,000/13,000❤", act);
            long now = attempts(c, act);
            // 1,000 kills as a file from before the fix holds them: in the profile's own attempts map.
            c.ctx().runOnClient(mc -> {
                String profile = (String) Mod.staticCall("gui.profit.ProfitScope", "currentSkyblockProfile");
                Object bucket = Mod.staticCall(LS, "bucket", profile);
                @SuppressWarnings("unchecked")
                Map<String, Long> old = (Map<String, Long>) Mod.field(bucket, "attempts");
                old.merge(act, 1_000L, Long::sum);
            });
            kill(c, "[Lv73] Zealot 13,000/13,000❤", act);
            c.check(attempts(c, act) == now + 1_001, "with the switch off the Zealot kills read " + attempts(c, act) + ", want " + (now + 1_001));
            c.ctx().runOnClient(mc -> {
                try {
                    Mod.staticCall(LS, "drain");
                } catch (RuntimeException e) {
                    throw new AssertionError(e);
                }
                Mod.staticCall(LS, "load");
                Mod.call(cfg, "setHideOldMobs", true);
                Mod.call(cfg, "save");
                Mod.staticCall(CFG, "load");
            });
            c.check((Boolean) c.onClient(mc -> Mod.call(Mod.staticCall(CFG, "getInstance"), "isHideOldMobs")), "the switch did not survive a reload");
            c.note("hidden: " + attempts(c, act) + " kills, of " + (now + 1_001));
            c.check(attempts(c, act) == now + 1, "with the switch on the Zealot kills read " + attempts(c, act) + ", want the new " + (now + 1));
            c.check(num(c, act + "|Enchanted Ender Pearl", "attempts") == now + 1, "the Zealot row still holds the old kills");
            String tip = c.onClient(mc -> (String) Mod.staticCall("gui.SettingTooltips", "describe", "How Lucky Are You", "Hide Old Mob Kills"));
            c.check(tip != null && !tip.isBlank(), "no tooltip for Hide Old Mob Kills");
        } finally {
            c.ctx().runOnClient(mc -> {
                Object o = Mod.staticCall(CFG, "getInstance");
                Mod.call(o, "setHideOldMobs", false);
                Mod.call(o, "save");
            });
        }
        c.check(attempts(c, act) > 1_000, "the old kills are gone from the store");
    }

    // ---- 1203-luck-score-odds / seen-chests / seen-merge (howlucky-1203) ------------------------------------------------

    private static final String LOG = "croesus.CroesusProfitLog";
    private static final String HANDLE = "chest:F7:Bedrock|Necron's Handle";

    private static Object bedrockChest() {
        try {
            Class<?> priced = Mod.cls("croesus.DungeonChestValuer$PricedItem");
            Class<?> value = Mod.cls("croesus.DungeonChestValuer$ChestValue");
            Object book = priced.getConstructors()[0].newInstance("Enchanted Book (Ultimate Wise II)", "", 1, 0L, false);
            return value.getConstructors()[0].newInstance(Mod.enumValue("croesus.DungeonChestValuer$ChestType", "BEDROCK"), 0,
                    4_000_000L, List.of(book), 0L, 0L, false, 0, false);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** One F7 Bedrock chest of a fresh run with this score; returns how far the Handle's expected count moved. */
    private static double claimDelta(Session c, int score, String tag) {
        double before = num(c, HANDLE, "expected");
        c.ctx().runOnClient(mc -> Mod.staticCall(LOG, "record", "F7", bedrockChest(), "test", tag + System.nanoTime(), score));
        return num(c, HANDLE, "expected") - before;
    }

    private static int leftOut(Session c) {
        c.onClient(mc -> Mod.staticCall(LS, "rows", null, false));
        return c.onClient(mc -> (Integer) Mod.staticCall(LS, "chestsLeftOut"));
    }

    /** A chest's odds follow its run's own score: 300+ is S+ (the quality bonus), S and A are the same as below it, no score is left out. */
    private static void scoreOdds(Session c) {
        double base = 0.001067;
        double d300 = claimDelta(c, 300, "so");
        double d299 = claimDelta(c, 299, "so");
        double dS = claimDelta(c, 285, "so");
        double dA = claimDelta(c, 250, "so");
        double dTop = claimDelta(c, 317, "so");
        long att0 = attempts(c, "chest:F7:Bedrock");
        int out0 = leftOut(c);
        double dNone = claimDelta(c, -1, "so");
        long att1 = attempts(c, "chest:F7:Bedrock");
        int out1 = leftOut(c);
        c.note("Handle expected per chest: 300 " + d300 + ", 299 " + d299 + ", S " + dS + ", A " + dA + ", 317 " + dTop
                + ", unknown " + dNone + "; left out " + out0 + " -> " + out1);
        c.check(Math.abs(d299 - base) < 1e-9, "a 299 run's Handle odds " + d299 + ", want the base " + base);
        c.check(d300 > d299 && d300 <= 0.001176 + 1e-9, "a 300 run's Handle odds " + d300 + " are not above 299's " + d299 + " within the S+ Max one");
        c.check(Math.abs(dTop - d300) < 1e-12, "a 317 run differs from a 300 run: " + dTop + " vs " + d300);
        c.check(Math.abs(dS - d299) < 1e-12 && Math.abs(dA - d299) < 1e-12, "S " + dS + " and A " + dA + " are not equal to " + d299);
        c.check(dNone == 0.0 && att1 == att0, "a run with no known score moved the odds by " + dNone + " (attempts " + att0 + " -> " + att1 + ")");
        c.check(out1 == out0 + 1, "the screen's left-out count went " + out0 + " -> " + out1 + ", want +1");
    }

    private static long seenCount(Session c) {
        return c.onClient(mc -> (long) ((List<?>) Mod.staticCall(LOG, "luckChests")).size());
    }

    /** A chest seen when its Croesus page opens counts once: reopening the page, then claiming it, add nothing; another chest of the run does. */
    private static void seenChests(Session c) {
        String run = "seen-" + System.nanoTime();
        long a0 = attempts(c, "chest:F7:Bedrock");
        long n0 = seenCount(c);
        c.ctx().runOnClient(mc -> Mod.staticCall(LOG, "recordSeen", run, "F7", bedrockChest(), 305));
        long a1 = attempts(c, "chest:F7:Bedrock");
        c.ctx().runOnClient(mc -> Mod.staticCall(LOG, "recordSeen", run, "F7", bedrockChest(), 305));
        long a2 = attempts(c, "chest:F7:Bedrock");
        c.ctx().runOnClient(mc -> Mod.staticCall(LOG, "record", "F7", bedrockChest(), "test", run, 305));
        long a3 = attempts(c, "chest:F7:Bedrock");
        long n3 = seenCount(c);
        c.note("Bedrock attempts " + a0 + " seen " + a1 + " reopened " + a2 + " claimed " + a3 + "; chests " + n0 + " -> " + n3);
        c.check(a1 == a0 + 1, "a chest seen once counted " + (a1 - a0));
        c.check(a2 == a1, "the same page opened again counted " + (a2 - a1) + " more");
        c.check(a3 == a2 && n3 == n0 + 1, "seen then claimed counted " + (a3 - a2) + " more, chests " + n0 + " -> " + n3);
        c.ctx().runOnClient(mc -> Mod.staticCall(LOG, "recordSeen", run + "-b", "F7", bedrockChest(), 305));
        c.check(attempts(c, "chest:F7:Bedrock") == a3 + 1, "a chest of another run did not count");
    }

    /** Two instances each saw chests: the shared store's merge keeps every chest once, by run and chest, not twice. */
    private static void seenMerge(Session c) {
        com.google.gson.JsonObject base = log("A");
        com.google.gson.JsonObject disk = log("A", "B");
        com.google.gson.JsonObject mine = log("A", "C", "B");
        Object kind = Mod.field("shared.RecordCatalog", "CROESUS_LOG");
        Object policy = Mod.call(kind, "policy");
        com.google.gson.JsonObject out = (com.google.gson.JsonObject) Mod.staticCall("shared.JsonMerge", "merge", disk, base, mine, policy);
        int n = out.getAsJsonArray("seen").size();
        c.note("merged seen chests: " + n + " " + out.getAsJsonArray("seen"));
        c.check(n == 3, "two instances' seen chests merged to " + n + ", want 3 (A, B, C each once)");
    }

    private static com.google.gson.JsonObject log(String... runs) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        com.google.gson.JsonArray seen = new com.google.gson.JsonArray();
        long t = 0;
        for (String r : runs) {
            com.google.gson.JsonObject e = new com.google.gson.JsonObject();
            e.addProperty("timestamp", "2026-12-03T10:00:0" + (t++) + "Z");
            e.addProperty("runKey", r);
            e.addProperty("chest", "Bedrock");
            e.addProperty("score", 300);
            seen.add(e);
        }
        o.add("seen", seen);
        o.add("entries", new com.google.gson.JsonArray());
        return o;
    }
}
