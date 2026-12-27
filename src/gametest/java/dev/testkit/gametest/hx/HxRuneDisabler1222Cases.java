package dev.testkit.gametest.hx;

import com.mojang.authlib.GameProfile;
import dev.testkit.harness.AmbientParticles;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * rune-disabler-1222 (killer560 12-22: "select any given rune in the game and turn it off for its cosmetics"): Rune
 * Disabler. The effects are the server's own particle, sound and entity packets; what is drawn is counted in the client's
 * particle engine, and the mod's count of hidden effects proves a packet that was not drawn did arrive.
 * <ul>
 *   <li>1222-hx-rune-own: every worn rune with a known look: ON is drawn, OFF is not, for each particle it has; an effect
 *       away from him, one another worn rune he kept shares, one after the rune came off, Your Runes OFF and the feature OFF
 *       are all drawn; another reader still gets a hidden packet</li>
 *   <li>1222-hx-rune-arrow: the trail follows his arrow and nothing else</li>
 *   <li>1222-hx-rune-kill: hidden where a mob dies, played (a moment late) where none does; sound and lightning bolt too</li>
 *   <li>1222-hx-rune-others: another player's by the look that goes along with him, never one he stands in, never in a
 *       dungeon unless his item's lore names the rune</li>
 *   <li>1222-hx-rune-keep: with every rune OFF and worn the mage beam, Ender Node particles, wide clouds, mobs, items, armor
 *       stands and wither skulls stay</li>
 *   <li>1222-hx-rune-cost: time and garbage per particle packet</li>
 * </ul>
 */
final class HxRuneDisabler1222Cases {

    private static final String K = "runedisabler.RuneDisabler", R = "runedisabler.Rune";
    private static final String[] SLOTS = {"armor.feet", "armor.chest", "armor.head", "weapon.mainhand", "weapon.mainhand", "weapon.mainhand"};
    private static final String[] ITEMS = {"leather_boots", "leather_chestplate", "leather_helmet", "bow", "iron_sword", "iron_axe"};
    private static final double[] HEIGHT = {0.1, 1.0, 2.2};
    /** By look bit, lowest first: a particle of that family. */
    private static final String[] KINDS = {"dripping_lava", "happy_villager", "cloud", "smoke", "entity_effect{color:[0.3,0.5,1.0,1.0]}",
            "dust{color:[1.0,1.0,0.0],scale:1.0}", "dripping_water", "item_snowball", "item_slime", "mycelium",
            "block{block_state:\"minecraft:ice\"}", "cherry_leaves", "soul", "firework", "flame", "witch", "enchant", "heart", "note",
            "crit", "item{item:\"minecraft:villager_spawn_egg\"}"};
    /** An axe rune that is in nobody's hand here. */
    private static final String SPARE = "AXE_SOUL_SLICE";
    private static final int FEET = 0, BODY = 1, HEAD = 2, ARROW = 3, KILL = 4, CHOP = 5;

    private HxRuneDisabler1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-rune-own", HxRuneDisabler1222Cases::own);
        s.test("1222-hx-rune-arrow", HxRuneDisabler1222Cases::arrow);
        s.test("1222-hx-rune-kill", HxRuneDisabler1222Cases::kill);
        s.test("1222-hx-rune-others", HxRuneDisabler1222Cases::others);
        s.test("1222-hx-rune-keep", HxRuneDisabler1222Cases::keep);
        s.test("1222-hx-rune-cost", HxRuneDisabler1222Cases::cost);
    }

    // ---- setup -------------------------------------------------------------------------------------------------------

    private static Object cfg() {
        return Mod.field(K, "CFG");
    }

    private static Object[] runes() {
        return (Object[]) Mod.field(R, "ALL");
    }

    private static Object rune(String id) {
        return Mod.enumValue(R, id);
    }

    private static String key(Object rune) {
        return (String) Mod.field(rune, "key");
    }

    private static int place(Object rune) {
        return ((Enum<?>) Mod.field(rune, "place")).ordinal();
    }

    private static int looks(Object rune) {
        return (Integer) Mod.field(rune, "looks");
    }

    /**
     * The feature on in the hub with all particles drawn and every rune shown but {@link #SPARE}; everything put back on
     * close. With no rune off the mod reads no gear at all, so one that no case holds stays off.
     */
    private static Settings on(Session c) {
        for (String type : new String[]{"zombie", "arrow", "lightning_bolt"}) {
            c.server().command("kill @e[type=" + type + "]");
        }
        hub(c);
        c.waitUntil("IslandDetector reads HUB", mc -> "HUB".equals(Mod.staticCall("pathfinding.IslandDetector", "graphIsland")), 100);
        Settings s = new Settings(c);
        List<String> keys = c.onClient(mc -> {
            List<String> all = new ArrayList<>(List.of("enabled", "own", "others"));
            for (Object r : runes()) {
                all.add(key(r));
            }
            return all;
        });
        for (String k : keys) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg(), "on", k));
            boolean want = !k.startsWith("off_") || k.equals("off_" + SPARE);
            if (was != want) {
                s.custom(() -> Mod.call(cfg(), "set", k, want), () -> Mod.call(cfg(), "set", k, was));
            }
        }
        net.minecraft.server.level.ParticleStatus before = c.onClient(mc -> mc.options.particles().get());
        s.custom(() -> Minecraft.getInstance().options.particles().set(net.minecraft.server.level.ParticleStatus.ALL),
                () -> Minecraft.getInstance().options.particles().set(before));
        s.custom(() -> AmbientParticles.off = true, () -> AmbientParticles.off = false);
        c.ctx().waitTicks(3);
        return s;
    }

    private static void set(Session c, String key, boolean value) {
        c.onClient(mc -> Mod.call(cfg(), "set", key, value));
        c.ctx().waitTicks(2); // the END tick works out what may be hidden now
    }

    private static void off(Session c, String id, boolean hide) {
        set(c, "off_" + id, hide);
    }

    private static void offAll(Session c, boolean hide) {
        c.onClient(mc -> {
            for (Object r : runes()) {
                Mod.call(cfg(), "set", key(r), hide);
            }
            return null;
        });
        c.ctx().waitTicks(2);
    }

    private static Object last(int place) {
        return ((Object[]) Mod.field(K, "LAST"))[place];
    }

    private static void wear(Session c, String id) {
        int p = c.onClient(mc -> place(rune(id)));
        c.server().command("item replace entity @p " + SLOTS[p] + " with minecraft:" + ITEMS[p] + "[custom_data={id:\"RUNE_TEST\",runes:{" + id + ":3}}]");
        c.waitUntil("the mod reads the " + id + " rune", mc -> last(p) == rune(id), 60);
    }

    /** Takes everything off and waits until the mod has forgotten it. */
    private static void bare(Session c) {
        for (String slot : new String[]{"armor.feet", "armor.chest", "armor.head", "weapon.mainhand"}) {
            c.server().command("item replace entity @p " + slot + " with air");
        }
        c.waitUntil("the runes are off him and forgotten", mc -> {
            for (int i = 0; i <= CHOP; i++) {
                if (last(i) != null) {
                    return false;
                }
            }
            return true;
        }, 120);
    }

    private static Vec3 me(Session c) {
        return c.onClient(mc -> mc.player.position());
    }

    // ---- counting ----------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static int drawn(Minecraft mc) {
        try {
            Field f = net.minecraft.client.particle.ParticleEngine.class.getDeclaredField("particles");
            Field q = net.minecraft.client.particle.ParticleGroup.class.getDeclaredField("particles");
            Field a = net.minecraft.client.particle.ParticleEngine.class.getDeclaredField("particlesToAdd");
            f.setAccessible(true);
            q.setAccessible(true);
            a.setAccessible(true);
            int n = ((Queue<Object>) a.get(mc.particleEngine)).size();
            for (Object g : ((Map<Object, Object>) f.get(mc.particleEngine)).values()) {
                n += ((Collection<Object>) q.get(g)).size();
            }
            return n;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static int hidden() {
        int n = 0;
        for (int h : (int[]) Mod.field(K, "HIDDEN")) {
            n += h;
        }
        return n;
    }

    /** What one burst came to: particles drawn, effects hidden. */
    private record Seen(int drawn, int hidden) {
    }

    private static String cmd(String kind, double x, double y, double z) {
        return String.format(Locale.ROOT, "particle %s %.3f %.3f %.3f 0 0 0 0 1 force", kind, x, y, z);
    }

    /** Runs the commands, which send {@code n} single particles, and waits until every one was drawn or hidden. */
    private static Seen burst(Session c, int n, String... commands) {
        int before = c.onClient(mc -> {
            mc.particleEngine.clearParticles();
            return hidden();
        });
        for (String s : commands) {
            c.server().command(s);
        }
        int most = 0, gone = 0;
        for (int i = 0; i < 40 && most + gone < n; i++) {
            c.ctx().waitTicks(1);
            most = Math.max(most, c.onClient(HxRuneDisabler1222Cases::drawn));
            gone = c.onClient(mc -> hidden()) - before;
        }
        c.ctx().waitTicks(2);
        return new Seen(Math.max(most, c.onClient(HxRuneDisabler1222Cases::drawn)), c.onClient(mc -> hidden()) - before);
    }

    private static void want(Session c, String what, Seen s, int drawn, int hidden) {
        c.check(s.drawn == drawn && s.hidden == hidden, what + ": " + s.drawn + " drawn and " + s.hidden + " hidden, want "
                + drawn + " and " + hidden);
    }

    private static List<String> kinds(int looks, String id) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < KINDS.length; i++) {
            if ((looks >> i & 1) != 0) {
                out.add(id.equals("REDSTONE") && KINDS[i].startsWith("dust") ? "dust{color:[1.0,0.0,0.0],scale:1.0}" : KINDS[i]);
            }
        }
        return out;
    }

    private static Seen at(Session c, double dx, double dy, double dz, String... kinds) {
        Vec3 p = me(c);
        String[] cmds = new String[kinds.length];
        for (int i = 0; i < kinds.length; i++) {
            cmds[i] = cmd(kinds[i], p.x + dx, p.y + dy, p.z + dz);
        }
        return burst(c, kinds.length, cmds);
    }

    // ---- 1222-hx-rune-own --------------------------------------------------------------------------------------------

    private static void own(Session c) {
        // Leaves near him that drop some of their own: what the world makes by itself is not counted, on any seed.
        String leaves = c.onClient(mc -> {
            BlockPos p = mc.player.blockPosition().offset(3, 5, 3);
            return "fill " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + (p.getX() + 4) + " " + p.getY() + " " + (p.getZ() + 4) + " ";
        });
        try (Settings set = on(c)) {
            c.server().command(leaves + "cherry_leaves[persistent=true]");
            AmbientParticles.off = false;
            c.waitUntil("the leaves drop some", mc -> drawn(mc) > 0, 200);
            AmbientParticles.off = true;
            List<String> worn = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object r : runes()) {
                    if (place(r) <= HEAD && looks(r) != 0 && (Boolean) Mod.field(r, "named")) {
                        out.add(((Enum<?>) r).name());
                    }
                }
                return out;
            });
            c.check(worn.size() >= 15, "only " + worn.size() + " worn runes with a known look");
            int place = FEET, effects = 0;
            for (String id : worn) {
                int p = c.onClient(mc -> place(rune(id)));
                if (p != place) {
                    bare(c);
                    place = p;
                }
                wear(c, id);
                String[] kinds = kinds(c.onClient(mc -> looks(rune(id))), id).toArray(new String[0]);
                want(c, id + " ON", at(c, 0.3, HEIGHT[p], 0.2, kinds), kinds.length, 0);
                off(c, id, true);
                want(c, id + " OFF", at(c, 0.3, HEIGHT[p], 0.2, kinds), 0, kinds.length);
                off(c, id, false);
                effects += kinds.length;
            }
            c.note(worn.size() + " worn runes, " + effects + " particle kinds: each drawn while ON and none while OFF");

            bare(c);
            wear(c, "HOT");
            off(c, "HOT", true);
            want(c, "lava 4 blocks away with Hot OFF", at(c, 4, 0.1, 0, "dripping_lava"), 1, 0);
            want(c, "lava over his head with Hot OFF", at(c, 0, 2.5, 0, "dripping_lava"), 1, 0);
            want(c, "flame at his feet with Hot OFF", at(c, 0, 0.1, 0, "flame"), 1, 0);
            set(c, "own", false);
            want(c, "Your Runes OFF", at(c, 0, 0.1, 0, "dripping_lava"), 1, 0);
            set(c, "own", true);
            set(c, "enabled", false);
            want(c, "the feature OFF", at(c, 0, 0.1, 0, "dripping_lava"), 1, 0);
            set(c, "enabled", true);
            want(c, "back ON", at(c, 0, 0.1, 0, "dripping_lava"), 0, 1);
            bare(c);
            want(c, "after the boots came off", at(c, 0, 0.1, 0, "dripping_lava"), 1, 0);

            // A rune he kept that looks the same at the same height keeps the particle.
            wear(c, "ENCHANT");
            wear(c, "SPELLBOUND");
            off(c, "SPELLBOUND", true);
            want(c, "letters that could be Enchant's", at(c, 0, 2.2, 0, "enchant"), 1, 0);
            want(c, "letters above the chestplate's", at(c, 0, 3.0, 0, "enchant"), 0, 1);
            off(c, "ENCHANT", true);
            want(c, "both OFF", at(c, 0, 2.2, 0, "enchant"), 0, 1);
            bare(c);

            // No particle on record: his own only, and only what it can be made of.
            wear(c, "FLOWING_FALL");
            off(c, "FLOWING_FALL", true);
            want(c, "an unrecorded rune's leaves and dust", at(c, 0, 0.1, 0, "cherry_leaves", KINDS[5]), 0, 2);
            want(c, "flame with an unrecorded rune OFF", at(c, 0, 0.1, 0, "flame"), 1, 0);
            bare(c);
            wear(c, "HARMONY");
            off(c, "HARMONY", true);
            want(c, "a rune nobody described", at(c, 0, 1, 0, "enchant"), 1, 0);

            // Another reader has had the packet by then: the Egglocator's trail.
            wear(c, "SNAKE");
            off(c, "SNAKE", true);
            String egg = "chocolatefactory.egg.LocatorTrail";
            c.onClient(mc -> Mod.staticCall(egg, "onUse", System.currentTimeMillis()));
            want(c, "green stars at his feet", at(c, 0.2, 0.3, 0, "happy_villager"), 0, 1);
            int read = c.onClient(mc -> (Integer) Mod.call(Mod.field(egg, "FITTER"), "count"));
            c.onClient(mc -> Mod.staticCall(egg, "clearGuess", "test"));
            c.check(read == 1, "the Egglocator read " + read + " of 1 hidden packets");
        } finally {
            c.server().command(leaves + "air");
            bare(c);
        }
    }

    // ---- 1222-hx-rune-arrow ------------------------------------------------------------------------------------------

    private static void arrow(Session c) {
        try (Settings set = on(c)) {
            for (String id : new String[]{"GEM", "BITE", "FIRE_SPIRAL"}) {
                wear(c, id);
                String[] kinds = kinds(c.onClient(mc -> looks(rune(id))), id).toArray(new String[0]);
                for (boolean hide : new boolean[]{false, true}) {
                    off(c, id, hide);
                    c.server().command("execute at @p run summon arrow ~ ~2 ~1 {NoGravity:1b,Motion:[0.0d,0.0d,0.3d],Tags:[\"runearrow\"]}");
                    c.waitUntil("the arrow is in the world", mc -> count(mc, AbstractArrow.class) == 1, 60);
                    String[] cmds = new String[kinds.length];
                    for (int i = 0; i < kinds.length; i++) {
                        cmds[i] = "execute at @e[tag=runearrow] run particle " + kinds[i] + " ~ ~ ~-0.5 0 0 0 0 1 force";
                    }
                    want(c, id + (hide ? " OFF" : " ON"), burst(c, kinds.length, cmds), hide ? 0 : kinds.length, hide ? kinds.length : 0);
                    want(c, id + ": 5 blocks beside the arrow", burst(c, 1, "execute at @e[tag=runearrow] run particle " + kinds[0]
                            + " ~5 ~ ~ 0 0 0 0 1 force"), 1, 0);
                    c.server().command("kill @e[tag=runearrow]");
                    c.waitUntil("the arrow is gone", mc -> count(mc, AbstractArrow.class) == 0, 60);
                }
                want(c, id + ": no arrow in the air", at(c, 0, 2, 1, kinds), kinds.length, 0);
                off(c, id, false);
            }
        } finally {
            c.server().command("kill @e[tag=runearrow]");
            bare(c);
        }
    }

    private static int count(Minecraft mc, Class<?> type) {
        int n = 0;
        for (Entity e : mc.level.entitiesForRendering()) {
            n += type.isInstance(e) ? 1 : 0;
        }
        return n;
    }

    // ---- 1222-hx-rune-kill -------------------------------------------------------------------------------------------

    private static Vec3 zombie(Session c) {
        c.server().command("execute at @p run summon zombie ~4 ~ ~ {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"runemob\"]}");
        c.waitUntil("the zombie is in the world", mc -> count(mc, Zombie.class) == 1, 60);
        c.ctx().waitTicks(3);
        return me(c).add(4, 0, 0);
    }

    private static void noZombie(Session c) {
        c.server().command("kill @e[tag=runemob]");
        c.waitUntil("the zombie is gone", mc -> count(mc, Zombie.class) == 0, 80);
        c.ctx().waitTicks(65); // the kill spot is forgotten
    }

    private static void kill(Session c) {
        List<String> heard = new ArrayList<>();
        SoundEventListener ear = (sound, set, range) -> heard.add(String.valueOf(sound));
        c.onClient(mc -> {
            mc.getSoundManager().addListener(ear);
            return null;
        });
        try (Settings set = on(c)) {
            for (String id : new String[]{"HEARTS", "SNOW", "SPIRIT"}) {
                wear(c, id);
                String[] kinds = kinds(c.onClient(mc -> looks(rune(id))), id).toArray(new String[0]);
                for (boolean hide : new boolean[]{false, true}) {
                    off(c, id, hide);
                    Vec3 z = zombie(c);
                    String[] cmds = new String[kinds.length];
                    for (int i = 0; i < kinds.length; i++) {
                        cmds[i] = cmd(kinds[i], z.x, z.y + 1, z.z);
                    }
                    want(c, id + ": beside a mob that lives" + (hide ? ", OFF" : ""), burst(c, kinds.length, cmds), kinds.length, 0);
                    String[] kill = java.util.Arrays.copyOf(cmds, kinds.length + 1);
                    kill[kinds.length] = "kill @e[tag=runemob]";
                    int before = c.onClient(mc -> hidden());
                    c.onClient(mc -> {
                        mc.particleEngine.clearParticles();
                        return null;
                    });
                    for (String s : kill) {
                        c.server().command(s);
                    }
                    int most = 0;
                    for (int i = 0; i < 12; i++) { // the poof of a dead mob comes a second later
                        c.ctx().waitTicks(1);
                        most = Math.max(most, c.onClient(HxRuneDisabler1222Cases::drawn));
                    }
                    want(c, id + (hide ? " OFF" : " ON") + ": as the mob dies", new Seen(most, c.onClient(mc -> hidden()) - before),
                            hide ? 0 : kinds.length, hide ? kinds.length : 0);
                    noZombie(c);
                    want(c, id + ": no mob there", burst(c, kinds.length, cmds), kinds.length, 0);
                }
                off(c, id, false);
            }

            // Music: the notes and their sound.
            wear(c, "MUSIC");
            off(c, "MUSIC", true);
            String play = "playsound minecraft:block.note_block.harp master @a %.3f %.3f %.3f 1 1 1";
            Vec3 z = zombie(c);
            c.onClient(mc -> {
                heard.clear();
                return null;
            });
            c.server().command(String.format(Locale.ROOT, play, z.x, z.y + 1, z.z));
            c.ctx().waitTicks(10);
            int alive = notes(c, heard);
            int before = c.onClient(mc -> hidden());
            c.server().command(String.format(Locale.ROOT, play, z.x, z.y + 1, z.z));
            c.server().command("kill @e[tag=runemob]");
            c.ctx().waitTicks(10);
            int dead = notes(c, heard);
            c.check(alive == 1 && dead == 0 && c.onClient(mc -> hidden()) == before + 1, "note sounds heard: " + alive
                    + " beside a mob that lives (want 1), " + dead + " as it dies (want 0), hidden " + (c.onClient(mc -> hidden()) - before));
            noZombie(c);

            // Lightning: the bolt itself, sent as Hypixel's packet so nothing here burns.
            wear(c, "LIGHTNING");
            for (boolean hide : new boolean[]{false, true}) {
                off(c, "LIGHTNING", hide);
                Vec3 s = zombie(c);
                bolt(c, s);
                c.waitUntil("a bolt beside a mob that lives is drawn" + (hide ? " with the rune OFF" : ""),
                        mc -> count(mc, LightningBolt.class) == 1, 6);
                c.waitUntil("the bolt is over", mc -> count(mc, LightningBolt.class) == 0, 100);
                c.server().command("kill @e[tag=runemob]");
                c.waitUntil("the zombie is dying", mc -> {
                    for (Entity e : mc.level.entitiesForRendering()) {
                        if (e instanceof Zombie q && q.isDeadOrDying()) {
                            return true;
                        }
                    }
                    return false;
                }, 60);
                bolt(c, s);
                int most = 0;
                for (int i = 0; i < 6; i++) {
                    most = Math.max(most, c.onClient(mc -> count(mc, LightningBolt.class)));
                    c.ctx().waitTicks(1);
                }
                c.check(most == (hide ? 0 : 1), "Lightning " + (hide ? "OFF" : "ON") + ": " + most + " bolts drawn on the dying mob");
                noZombie(c);
            }
        } finally {
            c.onClient(mc -> {
                mc.getSoundManager().removeListener(ear);
                return null;
            });
            c.server().command("kill @e[tag=runemob]");
            bare(c);
        }
    }

    private static int notes(Session c, List<String> heard) {
        return c.onClient(mc -> {
            int n = (int) heard.stream().filter(s -> s.contains("note_block")).count();
            heard.clear();
            return n;
        });
    }

    private static void bolt(Session c, Vec3 at) {
        c.onClient(mc -> {
            mc.getConnection().handleAddEntity(new ClientboundAddEntityPacket(1222_001, UUID.randomUUID(), at.x, at.y, at.z, 0f, 0f,
                    EntityTypes.LIGHTNING_BOLT, 0, Vec3.ZERO, 0d));
            return null;
        });
    }

    // ---- 1222-hx-rune-others -----------------------------------------------------------------------------------------

    private static final int OTHER = 1222_002;

    private static void other(Session c, Vec3 at, String lore) {
        c.onClient(mc -> {
            RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "TkRuneGuy"));
            p.setId(OTHER);
            ItemStack boots = new ItemStack(Items.LEATHER_BOOTS);
            if (lore != null) {
                boots.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("§7Defense: §a+10"), Component.literal(lore))));
            }
            p.setItemSlot(EquipmentSlot.FEET, boots);
            p.setPos(at.x, at.y, at.z);
            mc.level.addEntity(p);
            return null;
        });
        c.ctx().waitTicks(25); // other players' gear is read once a second
    }

    private static void noOther(Session c) {
        c.onClient(mc -> {
            mc.level.removeEntity(OTHER, Entity.RemovalReason.DISCARDED);
            return null;
        });
        c.ctx().waitTicks(2);
    }

    /** Lava at the other player's feet, {@code n} times, him moving {@code step} blocks between them. */
    private static Seen walk(Session c, Vec3 from, double step, int n) {
        int drawn = 0, hid = 0;
        for (int i = 0; i < n; i++) {
            Vec3 at = from.add(0, 0, i * step);
            c.onClient(mc -> {
                mc.level.getEntity(OTHER).setPos(at.x, at.y, at.z);
                return null;
            });
            Seen s = burst(c, 1, cmd("dripping_lava", at.x, at.y + 0.1, at.z));
            drawn += s.drawn;
            hid += s.hidden;
        }
        return new Seen(drawn, hid);
    }

    private static void others(Session c) {
        Vec3 spot = me(c).add(5, 0, 0);
        try (Settings set = on(c)) {
            off(c, "HOT", true);
            other(c, spot, null);
            want(c, "lava another player stands in", walk(c, spot, 0, 10), 10, 0);
            noOther(c);
            other(c, spot, null);
            Seen s = walk(c, spot, 1, 10);
            c.check(s.drawn >= 1 && s.drawn <= 5 && s.hidden == 10 - s.drawn, "lava that goes along with another player: " + s.drawn
                    + " drawn and " + s.hidden + " hidden of 10, want it hidden once he moved three blocks");
            c.note("another player's Hot Rune by its look: " + s.drawn + " drawn, then " + s.hidden + " hidden");
            set(c, "others", false);
            want(c, "Other Players' Runes OFF", walk(c, spot, 1, 3), 3, 0);
            set(c, "others", true);
            off(c, "HOT", false);
            off(c, "TIDAL", true);
            want(c, "Hot ON", walk(c, spot, 1, 5), 5, 0);
            off(c, "TIDAL", false);
            off(c, "HOT", true);
            noOther(c);

            dungeon(c);
            c.ctx().waitTicks(12);
            other(c, spot, null);
            want(c, "in a dungeon, by look alone", walk(c, spot, 1, 8), 8, 0);
            noOther(c);
            other(c, spot, "§c◆ Hot Rune III");
            want(c, "in a dungeon, named in the item's lore", walk(c, spot, 0, 3), 0, 3);
        } finally {
            noOther(c);
            hub(c);
        }
    }

    // ---- 1222-hx-rune-keep -------------------------------------------------------------------------------------------

    private static void keep(Session c) {
        BlockPos feet = c.onClient(mc -> mc.player.blockPosition());
        try (Settings set = on(c)) {
            offAll(c, true);
            wear(c, "SPARKLING");
            wear(c, "PRIMAL_FEAR");
            wear(c, "SPELLBOUND");
            wear(c, "WHITE_SPIRAL");
            want(c, "white sparkles at his feet in the hub", at(c, 0, 0.1, 0, "firework"), 0, 1);

            // The mage beam: fireworks from his eye outwards, and past another player.
            dungeon(c);
            c.ctx().waitTicks(12);
            Vec3 p = me(c);
            String[] beam = new String[16];
            for (int i = 0; i < beam.length; i++) {
                beam[i] = cmd("firework", p.x, p.y + 1.5 - i * 0.09, p.z + i * 0.5);
            }
            want(c, "the mage beam in a dungeon", burst(c, beam.length, beam), beam.length, 0);
            wear(c, "HOT");
            want(c, "his own Hot Rune in a dungeon", at(c, 0, 0.1, 0, "dripping_lava"), 0, 1);
            c.server().command(String.format(Locale.ROOT, "particle dripping_lava %.3f %.3f %.3f 1.5 0.2 1.5 0 6 force", p.x, p.y + 0.1, p.z));
            c.ctx().waitTicks(4);
            c.check(c.onClient(HxRuneDisabler1222Cases::drawn) >= 6, "a wide cloud of lava around him was hidden");
            want(c, "an explosion and end rod dust", at(c, 0, 1, 0, "explosion", "end_rod", "portal"), 3, 0);

            // Things are never hidden, only effects.
            for (String s : new String[]{"zombie ~2 ~ ~ {NoAI:1b,Tags:[\"runekeep\"]}", "item ~2 ~1 ~1 {Item:{id:\"minecraft:gold_nugget\",count:1},NoGravity:1b,Tags:[\"runekeep\"]}",
                    "armor_stand ~2 ~ ~2 {NoGravity:1b,Tags:[\"runekeep\"]}", "wither_skull ~ ~8 ~ {Tags:[\"runekeep\"],Motion:[0.0d,0.0d,0.0d]}"}) {
                c.server().command("execute at @p run summon " + s);
            }
            c.waitUntil("the zombie, item, armor stand and wither skull are all in the world", mc -> count(mc, Zombie.class) >= 1
                    && count(mc, ItemEntity.class) >= 1 && count(mc, ArmorStand.class) >= 1
                    && count(mc, net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull.class) >= 1, 60);
            c.server().command("kill @e[tag=runekeep]");

            // Ender Nodes: witch and portal particles a quarter block off a block's face, beside his feet.
            hub(c);
            bare(c);
            sidebar(c, "template", "hub");
            tab(c, "template", "area", "area", "The End");
            c.waitUntil("IslandDetector reads THE_END", mc -> "THE_END".equals(Mod.staticCall("pathfinding.IslandDetector", "graphIsland")), 100);
            wear(c, "ENDERSNAKE");
            c.ctx().waitTicks(12);
            double x = feet.getX() + 0.5, y = feet.getY() + 0.25, z = feet.getZ() + 0.5;
            want(c, "an Ender Node's particles at his feet", burst(c, 2, cmd("witch", x, y, z), cmd("portal", x, y, z)), 2, 0);
            want(c, "Endersnake's own", burst(c, 1, cmd("witch", x + 0.1, y - 0.1, z + 0.1)), 0, 1);
        } finally {
            c.server().command("kill @e[tag=runekeep]");
            bare(c);
            hub(c);
        }
    }

    // ---- 1222-hx-rune-cost -------------------------------------------------------------------------------------------

    private static ClientboundLevelParticlesPacket packet(ParticleOptions o, Vec3 at) {
        for (Constructor<?> k : ClientboundLevelParticlesPacket.class.getConstructors()) {
            Class<?>[] t = k.getParameterTypes();
            if (t.length < 9) {
                continue;
            }
            Object[] a = new Object[t.length];
            double[] xyz = {at.x, at.y, at.z};
            int d = 0;
            for (int i = 0; i < t.length; i++) {
                a[i] = t[i] == boolean.class ? (Object) (i < 3) : t[i] == double.class ? (Object) xyz[d++] : t[i] == float.class ? (Object) 0f
                        : t[i] == int.class ? (Object) 1 : t[i].isInstance(o) || t[i] == ParticleOptions.class ? o : null;
            }
            try {
                return (ClientboundLevelParticlesPacket) k.newInstance(a);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("no particle packet constructor");
    }

    private static final int CALLS = 400_000;

    /** {ns, bytes} per call of the packet hook. */
    private static double[] time(Session c, ParticleOptions o, Vec3 at, boolean hide) {
        return c.onClient(mc -> {
            try {
                MethodHandle h = MethodHandles.lookup().findStatic(Mod.cls(K), "onParticles",
                        MethodType.methodType(boolean.class, ClientboundLevelParticlesPacket.class));
                ClientboundLevelParticlesPacket p = packet(o, at);
                com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
                double[] best = {1e9, 1e9};
                for (int round = 0; round < 8; round++) {
                    int hits = 0;
                    long bytes = bean.getCurrentThreadAllocatedBytes(), t = System.nanoTime();
                    for (int i = 0; i < CALLS; i++) {
                        hits += (boolean) h.invokeExact(p) ? 1 : 0;
                    }
                    best[0] = Math.min(best[0], (System.nanoTime() - t) / (double) CALLS);
                    best[1] = Math.min(best[1], (bean.getCurrentThreadAllocatedBytes() - bytes) / (double) CALLS);
                    if (hits != (hide ? CALLS : 0)) {
                        throw new AssertionError(hits + " of " + CALLS + " hidden, want " + (hide ? "all" : "none"));
                    }
                }
                return best;
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void cost(Session c) {
        List<Integer> ids = new ArrayList<>();
        try (Settings set = on(c)) {
            Vec3 p = me(c);
            c.onClient(mc -> {
                for (int i = 0; i < 60; i++) {
                    RemotePlayer q = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "TkCrowd" + i));
                    q.setId(1222_100 + i);
                    q.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
                    q.setPos(p.x + 6 + i % 8, p.y, p.z + i / 8);
                    mc.level.addEntity(q);
                    ids.add(q.getId());
                }
                return null;
            });
            wear(c, "HOT");
            set(c, "enabled", false);
            double[] offCost = time(c, ParticleTypes.DRIPPING_LAVA, p, false);
            set(c, "enabled", true);
            off(c, SPARE, false);
            double[] none = time(c, ParticleTypes.DRIPPING_LAVA, p, false);
            off(c, "HOT", true);
            c.ctx().waitTicks(25);
            double[] otherLook = time(c, ParticleTypes.FLAME, p, false);
            double[] hit = time(c, ParticleTypes.DRIPPING_LAVA, p, true);
            double[] miss = time(c, ParticleTypes.DRIPPING_LAVA, p.add(0, 8, 0), false);
            wear(c, "ZAP");
            off(c, "ZAP", true);
            double[] dust = time(c, new DustParticleOptions(0xFF0000, 1f), p, false);
            c.note(String.format(Locale.ROOT, "per particle packet with 60 players around, ns / bytes: feature OFF %.1f / %.2f, ON with no rune off %.1f / %.2f,"
                            + " a look no disabled rune has %.1f / %.2f, his own hidden %.1f / %.2f, same look elsewhere %.1f / %.2f, dust of another color %.1f / %.2f", offCost[0], offCost[1],
                    none[0], none[1], otherLook[0], otherLook[1], hit[0], hit[1], miss[0], miss[1], dust[0], dust[1]));
            for (double[] r : new double[][]{offCost, none, otherLook, hit, miss, dust}) {
                c.check(r[1] < 1, "a particle packet allocates " + r[1] + " bytes");
            }
            c.check(offCost[0] < 100 && otherLook[0] < 200 && miss[0] < 5000, "a particle packet costs " + offCost[0] + " / " + otherLook[0]
                    + " / " + miss[0] + " ns");
        } finally {
            c.onClient(mc -> {
                ids.forEach(id -> mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED));
                return null;
            });
            bare(c);
        }
    }
}
