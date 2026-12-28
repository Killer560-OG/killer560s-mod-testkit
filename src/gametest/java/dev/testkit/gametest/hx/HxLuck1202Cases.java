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
 *   <li>1202-luck-oldmobs: new mob kills go beside the old ones and both always show; the Hide Old Mob Kills option is
 *       gone (no member, row or hover) and a file saved with it on hides nothing.</li>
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
        s.test("1213-luck-defaults", HxLuck1202Cases::defaults);
        s.test("1213-luck-lootshare", HxLuck1202Cases::lootShare);
        s.test("1213-luck-dropline", HxLuck1202Cases::dropLine);
        s.test("1213-luck-bag", HxLuck1202Cases::bagBonus);
        s.test("1213-luck-bossluck", HxLuck1202Cases::bossLuck);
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
        String act = "mob:Zealot";
        kill(c, "[Lv73] Zealot 13,000/13,000❤", act);
        long now = attempts(c, act);
        // 1,000 kills as an old file holds them: in the profile's own attempts map.
        c.ctx().runOnClient(mc -> {
            String profile = (String) Mod.staticCall("gui.profit.ProfitScope", "currentSkyblockProfile");
            Object bucket = Mod.staticCall(LS, "bucket", profile);
            @SuppressWarnings("unchecked")
            Map<String, Long> old = (Map<String, Long>) Mod.field(bucket, "attempts");
            old.merge(act, 1_000L, Long::sum);
        });
        kill(c, "[Lv73] Zealot 13,000/13,000❤", act);
        c.check(attempts(c, act) == now + 1_001, "the Zealot kills read " + attempts(c, act) + ", want " + (now + 1_001));

        // The Hide Old Mob Kills option is gone: no member, no row, no hover, and a saved "on" hides nothing.
        String members = c.onClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (java.lang.reflect.Method m : Mod.staticCall(CFG, "getInstance").getClass().getDeclaredMethods()) {
                if (m.getName().contains("HideOld")) {
                    sb.append(m.getName()).append(' ');
                }
            }
            for (java.lang.reflect.Field f : Mod.staticCall(CFG, "getInstance").getClass().getDeclaredFields()) {
                if (f.getName().contains("hideOld")) {
                    sb.append(f.getName()).append(' ');
                }
            }
            return sb.toString();
        });
        c.check(members.isEmpty(), "LuckConfig still has " + members);
        String tip = c.onClient(mc -> (String) Mod.staticCall("gui.SettingTooltips", "describe", "How Lucky Are You", "Hide Old Mob Kills"));
        c.check(tip == null || tip.isBlank(), "Hide Old Mob Kills still has a tooltip: " + tip);
        String labels = c.onClient(mc -> {
            StringBuilder sb = new StringBuilder();
            Object tab;
            try {
                tab = Mod.cls("gui.tab.LuckTab").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            for (Object w : (List<?>) Mod.call(tab, "searchScanWidgets")) {
                sb.append(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).append(" | ");
            }
            return sb.toString();
        });
        c.note("How Lucky Are You rows: " + labels);
        c.check(labels.contains("Drop Chat Line"), "the tab scan found no Drop Chat Line row: " + labels);
        c.check(!labels.toLowerCase(java.util.Locale.ROOT).contains("old mob"), "the tab still has the row: " + labels);

        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.field(CFG, "CONFIG_PATH"));
        String saved = c.onClient(mc -> {
            try {
                Mod.staticCall(LS, "drain");
                Mod.staticCall(LS, "load");
                Mod.call(Mod.staticCall(CFG, "getInstance"), "save");
                String json = java.nio.file.Files.readString(file);
                java.nio.file.Files.writeString(file, json.replaceFirst("\\{", "{\"hideOldMobs\": true,"));
                Mod.staticCall(CFG, "load");
                String with = java.nio.file.Files.readString(file);
                Mod.call(Mod.staticCall(CFG, "getInstance"), "save");
                return with + "\n----\n" + java.nio.file.Files.readString(file);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        String[] parts = saved.split("\n----\n");
        c.check(parts[0].contains("hideOldMobs"), "the old saved value was not written for the test");
        c.check(!parts[1].contains("hideOldMobs"), "a save still writes hideOldMobs");
        c.check(attempts(c, act) == now + 1_001, "after loading a file with the old switch on the Zealot kills read "
                + attempts(c, act) + ", want " + (now + 1_001));
        c.check(num(c, act + "|Enchanted Ender Pearl", "attempts") == now + 1_001, "the Zealot row reads "
                + num(c, act + "|Enchanted Ender Pearl", "attempts") + " kills, want " + (now + 1_001));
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
    // ---- 1213 (howlucky-rows) ----------------------------------------------------------------------------------------

    private static java.nio.file.Path luckFile() {
        return (java.nio.file.Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-luck.json");
    }

    private static void writeAndLoad(Session c, String json) {
        c.ctx().runOnClient(mc -> {
            try {
                if (json == null) {
                    java.nio.file.Files.deleteIfExists(luckFile());
                } else {
                    java.nio.file.Files.createDirectories(luckFile().getParent());
                    java.nio.file.Files.writeString(luckFile(), json);
                }
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            Mod.staticCall(CFG, "load");
            // The chest bonuses are kept with the records, not in this file.
            for (Object bucket : ((Map<?, ?>) Mod.field(LS, "PROFILES")).values()) {
                ((Map<?, ?>) Mod.field(bucket, "levels")).keySet().removeAll(List.of("treasure", "bossLuck"));
            }
        });
    }

    private static Object luckCfg() {
        return Mod.staticCall(CFG, "getInstance");
    }

    private static boolean announce(Session c) {
        return c.onClient(mc -> (Boolean) Mod.call(luckCfg(), "isAnnounce"));
    }

    private static final String OLD = "{\"enabled\":true,\"announce\":true,\"inventoryDrops\":false,\"chestOdds\":\"BASE\",\"mobKills\":\"OFF\"}";

    /** Fresh and old configs start with the drop line off, a manual on stays; no dye or Mob Kills row, dyes always count. */
    private static void defaults(Session c) {
        try {
            writeAndLoad(c, null);
            boolean fresh = announce(c);
            writeAndLoad(c, OLD);
            boolean old = announce(c);
            c.ctx().runOnClient(mc -> {
                Mod.call(luckCfg(), "setAnnounce", true);
                Mod.call(luckCfg(), "save");
                Mod.staticCall(CFG, "load");
            });
            boolean manual = announce(c);
            List<String> rows = c.onClient(mc -> {
                try {
                    Object tab = Mod.cls("gui.tab.LuckTab").getConstructor().newInstance();
                    Runnable nothing = () -> { };
                    List<String> out = new java.util.ArrayList<>();
                    for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 300, nothing)) {
                        out.add(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString());
                    }
                    return out;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.note("drop line: fresh " + fresh + ", old file " + old + ", manual on " + manual + "; rows " + rows);
            c.check(!fresh, "Drop Chat Line is on in a fresh config");
            c.check(!old, "an old saved default on was not turned off");
            c.check(manual, "a manual on did not survive a reload");
            c.check(rows.stream().anyMatch(r -> r.startsWith("Drop Chat Line")), "the tab rows were not read: " + rows);
            c.check(rows.stream().noneMatch(r -> r.contains("Dye") || r.startsWith("Mob Kills")), "a removed row is still there: " + rows);

            for (String json : new String[]{null, OLD}) {
                writeAndLoad(c, json);
                area(c, "§aHub");
                c.ctx().runOnClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                    Mod.staticCall(LD, "resetForTest");
                    mc.player.getInventory().setSelectedSlot(5);
                });
                c.hx().give(5, "minecraft:air");
                c.ctx().waitTicks(20);
                double g0 = num(c, "untracked|Pelt Dye", "got");
                c.hx().give(5, "minecraft:red_dye[custom_name={text:\"Pelt Dye\",italic:false},custom_data={id:\"DYE_PELT\",uuid:\"r-"
                        + System.nanoTime() + "\"}]");
                c.waitUntil("the Pelt Dye counted with " + (json == null ? "a fresh" : "an old") + " config",
                        mc -> num(c, "untracked|Pelt Dye", "got") == g0 + 1, 60);
                c.hx().give(5, "minecraft:air");
            }
        } finally {
            writeAndLoad(c, null);
        }
    }

    private static final String ZK = "mob:Zombie Knight";
    private static final String ZK_TAG = "[Lv104] ✯ Zombie Knight 800k❤";

    private static void deadHusk(Session c, boolean hit) {
        summon(c, ZK_TAG, 2.2, "luck1213", "1.0");
        if (hit) {
            implosion(c, 1);
            c.ctx().waitTicks(4);
        }
        c.server().command("kill @e[type=minecraft:husk]");
        c.ctx().waitTicks(4);
    }

    private static void share(Session c) {
        c.hx().chat("§e§lLOOT SHARE §fYou received loot for assisting §bSomeone§f!");
    }

    /** A kill he only got through LOOT SHARE counts once; one he also hit is not counted twice; no line, no count. */
    private static void lootShare(Session c) {
        try {
            area(c, "§cThe Catacombs §7(F7)");
            reset(c);
            long a0 = attempts(c, ZK);
            deadHusk(c, false);
            c.ctx().waitTicks(40);
            long noLine = attempts(c, ZK) - a0;
            deadHusk(c, false);
            share(c);
            c.ctx().waitTicks(40);
            long shared = attempts(c, ZK) - a0 - noLine;
            deadHusk(c, true);
            share(c);
            c.ctx().waitTicks(40);
            long both = attempts(c, ZK) - a0 - noLine - shared;
            c.note("no line +" + noLine + ", loot share +" + shared + ", hit and shared +" + both);
            c.check(noLine == 0, "a mob he never hit counted without a LOOT SHARE line");
            c.check(shared == 1, "the loot shared kill counted " + shared);
            c.check(both == 1, "a kill he hit and loot shared counted " + both);
        } finally {
            area(c, "§aHub");
            reset(c);
        }
    }

    /** A drop line with no death seen is itself the kill (once for both its lines); after a counted kill it adds nothing. */
    private static void dropLine(Session c) {
        try {
            area(c, "§cThe Catacombs §7(F7)");
            reset(c);
            c.ctx().waitTicks(80);
            long a0 = attempts(c, ZK);
            c.hx().chat("§6§lRARE DROP! §fZombie Knight Sword §b(+36 §bMagic Find)");
            c.hx().chat("§6§lRARE DROP! §fZombie Knight Leggings §b(+36 §bMagic Find)");
            c.ctx().waitTicks(30);
            long unseen = attempts(c, ZK) - a0;
            c.ctx().waitTicks(80);
            deadHusk(c, true);
            c.hx().chat("§6§lRARE DROP! §fZombie Knight Sword §b(+36 §bMagic Find)");
            c.ctx().waitTicks(30);
            long seen = attempts(c, ZK) - a0 - unseen;
            c.note("unseen drop +" + unseen + ", drop after a seen kill +" + seen);
            c.check(unseen == 1, "the two lines of an unseen kill counted " + unseen);
            c.check(seen == 1, "a seen kill and its drop counted " + seen);
        } finally {
            area(c, "§aHub");
            reset(c);
        }
    }

    private static String profile(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall("gui.profit.ProfitScope", "currentSkyblockProfile"));
    }

    private static int treasure(Session c, String profile) {
        return c.onClient(mc -> (Integer) Mod.call(luckCfg(), "treasure", profile));
    }

    /** Opening the Accessory Bag reads the Treasure accessory, and the chest odds rise with it. */
    private static void bagBonus(Session c) {
        try {
            writeAndLoad(c, null);
            area(c, "§aHub");
            String profile = profile(c);
            claimDelta(c, 300, "bag");
            double before = num(c, HANDLE, "expected");
            double chests = attempts(c, "chest:F7:Bedrock");
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.putString("id", "TREASURE_ARTIFACT");
            c.ctx().runOnClient(mc -> {
                var inv = mc.player.getInventory();
                var menu = net.minecraft.world.inventory.ChestMenu.sixRows(91, inv);
                var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD);
                stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                        net.minecraft.world.item.component.CustomData.of(tag));
                menu.getSlot(10).set(stack);
                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.ContainerScreen(
                        menu, inv, Component.literal("(1/6) Accessory Bag")));
            });
            c.ctx().waitTicks(30);
            c.ctx().runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
            double after = num(c, HANDLE, "expected");
            c.note("Treasure tier " + treasure(c, profile) + ", Handle expected " + before + " -> " + after + " over " + chests + " chests");
            c.check(treasure(c, profile) == 3, "the Treasure Artifact in the bag read as tier " + treasure(c, profile));
            c.check(after > before + 1e-7, "the chest odds did not rise with the Artifact");
        } finally {
            writeAndLoad(c, null);
        }
    }

    /** The profile API's Boss Luck perk is read and raises the odds; an old "S+ Max" choice still assumes both. */
    private static void bossLuck(Session c) {
        try {
            writeAndLoad(c, null);
            String profile = profile(c);
            claimDelta(c, 300, "luck");
            double before = num(c, HANDLE, "expected");
            UUID me = c.onClient(mc -> mc.getUser().getProfileId());
            com.google.gson.JsonObject body = com.google.gson.JsonParser.parseString("{\"profiles\":[{\"profile_id\":\"p\",\"cute_name\":\""
                    + profile + "\",\"selected\":true,\"members\":{\"" + me.toString().replace("-", "")
                    + "\":{\"player_data\":{\"perks\":{\"catacombs_boss_luck\":4}}}}}]}").getAsJsonObject();
            c.ctx().runOnClient(mc -> Mod.staticCall("luck.LuckBonuses", "read",
                    Mod.staticCall("profileviewer.data.SbProfile", "parseAll", body, me)));
            c.waitUntil("Boss Luck IV read", mc -> (Integer) Mod.call(luckCfg(), "bossLuck", profile) == 4, 60);
            double after = num(c, HANDLE, "expected");
            c.note("Handle expected " + before + " -> " + after);
            c.check(after > before + 1e-7, "the chest odds did not rise with Boss Luck");
            writeAndLoad(c, "{\"chestOdds\":\"MAX\"}");
            c.check(treasure(c, profile) == 3 && c.onClient(mc -> (Integer) Mod.call(luckCfg(), "bossLuck", profile)) == 4,
                    "an old S+ Max Bonuses choice was dropped");
        } finally {
            writeAndLoad(c, null);
        }
    }
}
