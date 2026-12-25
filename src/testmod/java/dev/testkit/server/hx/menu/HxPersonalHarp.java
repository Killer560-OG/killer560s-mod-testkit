package dev.testkit.server.hx.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.testkit.server.hx.HxBridge;
import dev.testkit.server.hx.HxChestMenu;
import dev.testkit.server.hx.HxEvents;
import dev.testkit.server.hx.HxPrimitives;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * A fake Personal Harp (harp-repeat-1222), after killer560's log of 2026-12-22: invisible armor stands close together in front
 * of him; a use of one opens the song list "Melody ♫" (its items come 5 ticks later), a click on a song says so in chat and
 * opens "Harp - X" 2 ticks later ({@link HxHarp}), the server closes a finished song and says its score, and a song he leaves
 * is "cancelled" and counts for nothing.
 * <ul>
 *   <li>{@code menu.pharp}: {@code songs} [[name, best % (-1 never tried, -2 locked until the song before it is at 90),
 *       completions, perfect completions], ...], {@code steps}, {@code late} (HxHarp's), {@code miss} [the runs, from 1, in which the
 *       click for note {@code missNote} (from 0; default 1) never reaches the server], {@code lore} (best score and completions shown; default true),
 *       {@code open} (a public harp: a use opens the first song at once), {@code busy} (a use only says so in chat). The
 *       stands go two blocks ahead of him.</li>
 *   <li>{@code menu.pharp.busy} {on}, {@code menu.pharp.state}, {@code menu.pharp.clear}.</li>
 * </ul>
 * Events: {@code pharp.use}, {@code pharp.list}, {@code pharp.pick} {slot, button, input, song}, {@code pharp.score} {song,
 * score}, {@code pharp.cancel} {song, step}.
 */
final class HxPersonalHarp {

    private static final String SCRIPT = "hx.pharp";
    /** Server ticks from a use to the list, from the list to its items, and from a click on a song to its window. */
    private static final int LIST_TICKS = 1;
    private static final int ITEM_TICKS = 5;
    private static final int SONG_TICKS = 2;

    private static final class Song {
        String name;
        int slot;
        int best;
        int completions;
        int perfect;
    }

    private static final List<ArmorStand> STANDS = new ArrayList<>();
    private static final List<Song> SONGS = new ArrayList<>();
    private static JsonObject spec = new JsonObject();
    private static boolean busy;
    private static int runs;
    private static int lastUse = -1;
    private static boolean starting;
    private static Song selected;

    private HxPersonalHarp() {
    }

    static void register() {
        HxChestMenu.registerScript(SCRIPT, HxPersonalHarp::onPick);
        HxBridge.register("menu.pharp", HxPersonalHarp::build);
        HxBridge.register("menu.pharp.busy", (s, a) -> new JsonPrimitive(busy = a.get("on").getAsBoolean()));
        HxBridge.register("menu.pharp.clear", (s, a) -> {
            clear();
            return new JsonPrimitive(true);
        });
        HxBridge.register("menu.pharp.state", (s, a) -> {
            JsonObject o = new JsonObject();
            for (Song song : SONGS) {
                JsonArray v = new JsonArray();
                v.add(song.best);
                v.add(song.completions);
                v.add(song.perfect);
                o.add(song.name, v);
            }
            return o;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> !level.isClientSide()
                && entity instanceof ArmorStand && STANDS.contains(entity) ? InteractionResult.FAIL : InteractionResult.PASS); // his attack breaks none
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !(entity instanceof ArmorStand) || !STANDS.contains(entity)) {
                return InteractionResult.PASS;
            }
            int tick = sp.level().getServer().getTickCount();
            if (hand == InteractionHand.MAIN_HAND && tick != lastUse) {
                lastUse = tick;
                HxEvents.custom("pharp.use", sp, new JsonObject());
                if (busy) {
                    say(sp, "[Harp] Notch is already using the Harp!");
                } else if (flag("open", false)) {
                    HxMenus.laterBy(SONG_TICKS, () -> play(sp, SONGS.get(0)));
                } else {
                    HxMenus.laterBy(LIST_TICKS, () -> list(sp));
                }
            }
            return InteractionResult.SUCCESS;
        });
    }

    private static boolean flag(String key, boolean def) {
        return spec.has(key) ? spec.get(key).getAsBoolean() : def;
    }

    private static void clear() {
        STANDS.forEach(ArmorStand::discard);
        STANDS.clear();
        SONGS.clear();
        spec = new JsonObject();
        selected = null;
        busy = false;
        starting = false;
        runs = 0;
    }

    private static JsonElement build(MinecraftServer server, JsonObject a) {
        clear();
        spec = a;
        busy = flag("busy", false);
        for (JsonElement e : a.getAsJsonArray("songs")) {
            JsonArray v = e.getAsJsonArray();
            Song song = new Song();
            song.name = v.get(0).getAsString();
            song.slot = 10 + SONGS.size() + SONGS.size() / 7 * 2;
            song.best = v.get(1).getAsInt();
            song.completions = v.get(2).getAsInt();
            song.perfect = v.get(3).getAsInt();
            SONGS.add(song);
        }
        ServerPlayer p = HxPrimitives.player(server, a);
        ServerLevel level = (ServerLevel) p.level();
        double yaw = Math.toRadians(p.getYRot());
        for (int i = -1; i <= 1; i++) {
            ArmorStand s = new ArmorStand(level, p.getX() - Math.sin(yaw) * 2 + Math.cos(yaw) * i * 0.6, p.getY(),
                    p.getZ() + Math.cos(yaw) * 2 + Math.sin(yaw) * i * 0.6);
            s.setNoGravity(true);
            s.setInvisible(true);
            level.addFreshEntity(s);
            STANDS.add(s);
        }
        return new JsonPrimitive(STANDS.size());
    }

    private static void say(ServerPlayer p, String text) {
        p.connection.send(new ClientboundSystemChatPacket(Component.literal(text), false));
    }

    private static JsonObject event(Song song) {
        JsonObject e = new JsonObject();
        e.addProperty("song", song.name);
        return e;
    }

    private static boolean locked(int i) {
        return SONGS.get(i).best == -2 && SONGS.get(i - 1).best < 90;
    }

    private static void list(ServerPlayer p) {
        HxChestMenu menu = HxMenus.open(p, 5, Component.literal("Melody ").append(Component.literal("♫")
                .withStyle(ChatFormatting.LIGHT_PURPLE)), List.of(), SCRIPT, null);
        HxEvents.custom("pharp.list", p, new JsonObject());
        HxMenus.laterBy(ITEM_TICKS, () -> {
            if (HxMenus.current(p) == menu) {
                List<ItemStack> items = HxMenus.filled(p.level().getServer(), 5);
                for (int i = 0; i < SONGS.size(); i++) {
                    items.set(SONGS.get(i).slot, item(p.level().getServer(), i));
                }
                items.set(40, HxMenus.named(p.level().getServer(), "minecraft:barrier", "§cClose"));
                for (int i = 0; i < items.size(); i++) {
                    menu.items().setItem(i, items.get(i));
                }
                menu.broadcastFullState();
            }
        });
    }

    private static ItemStack item(MinecraftServer server, int i) {
        Song s = SONGS.get(i);
        if (locked(i)) {
            return HxMenus.named(server, "minecraft:note_block", "§cMystery Song", "§7Score 90% on previous song!");
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7Difficulty: §aEasy");
        if (s.best < 0) {
            lore.addAll(List.of("", "§7Rewards:", "§b+7 SkyBlock XP §7(90%)", "§b+1 Intelligence §7(100%)", "", "§eClick for your first attempt!"));
        } else {
            if (flag("lore", true)) {
                lore.add("§7Best Score: §a" + s.best + "%");
                lore.add("§7Completions: §a" + String.format(java.util.Locale.ROOT, "%,d", s.completions));
                lore.add("§7Perfect Completions: §a" + String.format(java.util.Locale.ROOT, "%,d", s.perfect));
            }
            lore.add("");
            lore.add(s == selected ? "§aSong is selected!" : "§eClick to select song!");
            if (s == selected) {
                lore.add("§eClick to play!");
            }
        }
        return HxMenus.named(server, "minecraft:book", "§a" + s.name, lore.toArray(new String[0]));
    }

    private static void onPick(HxChestMenu menu, ServerPlayer p, int slot, int button, ContainerInput input) {
        for (int i = 0; i < SONGS.size(); i++) {
            Song s = SONGS.get(i);
            if (s.slot == slot && !locked(i) && !starting) {
                starting = true;
                selected = s;
                JsonObject e = event(s);
                e.addProperty("slot", slot);
                e.addProperty("button", button);
                e.addProperty("input", input.name());
                HxEvents.custom("pharp.pick", p, e);
                say(p, "[Harp] Selected song: " + s.name);
                HxMenus.laterBy(SONG_TICKS, () -> play(p, s));
            }
        }
    }

    private static void play(ServerPlayer p, Song s) {
        starting = false;
        runs++;
        JsonObject song = spec.deepCopy();
        boolean miss = false;
        for (JsonElement m : spec.has("miss") ? spec.getAsJsonArray("miss") : new JsonArray()) {
            miss |= m.getAsInt() == runs;
        }
        if (miss) {
            JsonArray lost = new JsonArray();
            lost.add(spec.has("missNote") ? spec.get("missNote").getAsInt() : 1);
            song.add("lost", lost);
        }
        boolean[] finished = new boolean[1];
        HxChestMenu menu = HxHarp.start(p.level().getServer(), p, s.name, song, over -> HxMenus.later(() -> {
            finished[0] = true;
            p.closeContainer();
            int score = over.score();
            s.best = Math.max(s.best, score);
            s.completions++;
            s.perfect += score == 100 ? 1 : 0;
            say(p, "[Harp] Song completed!");
            say(p, "[Harp] You scored " + score + "% on " + s.name + "!");
            JsonObject e = event(s);
            e.addProperty("score", score);
            HxEvents.custom("pharp.score", p, e);
        }));
        HxHarp harp = HxMenus.state(menu.containerId, HxHarp.class);
        menu.closeHook = who -> {
            if (!finished[0]) {
                say(p, "[Harp] Song cancelled! (19%)");
                JsonObject e = event(s);
                e.addProperty("step", harp.step());
                HxEvents.custom("pharp.cancel", p, e);
            }
        };
    }
}
