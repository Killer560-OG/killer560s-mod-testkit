package dev.testkit.server.hx.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.arguments.StringArgumentType;

import dev.testkit.server.hx.HxBridge;
import dev.testkit.server.hx.HxChestMenu;
import dev.testkit.server.hx.HxEvents;
import dev.testkit.server.hx.HxModule;
import dev.testkit.server.hx.HxPrimitives;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionHand;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WP3's Hx module: Hypixel menus, terminals and experiments. Ops (all {@code menu.*}):
 *
 * <pre>
 * menu.status                          -&gt; "wp3"
 * menu.terminal {type, seed=1, count?, letter?, color?, target?, interval=10, closeOnSolve=true}
 *                                      -&gt; {containerId, title, grid, remaining, board, ...}   (HxTerminals)
 * menu.terminal.state                  -&gt; the last terminal: solved, clicks, wrong, maxClicksPerTick, remaining
 * menu.experiment {game, tier, seed, rounds, watch, hold, pairs, clicks, rewards?}   (HxExperiments)
 * menu.experiment.state                -&gt; the last experiment
 * menu.show {title|titleJson, rows=6, slots, fill?, on?, sell?}   -&gt; {containerId}       (HxMenuSpec)
 * menu.set {slot, stack|{item,...}}    replace one slot of the open Hx menu
 * menu.beacon {mode, beacon, mine, onStep}   fake Moonglade Beacon beat menu (HxBeacon); menu.beacon.state
 * menu.close                           close the player's open container server-side
 * menu.current                         -&gt; {containerId, title, hx}
 * menu.anvil {preview=true, claim=slot|direct, previewOverride?}  Hypixel's Anvil (HxAnvil)
 * menu.anvil.state                     -&gt; the last anvil: combines [{left,right,result}], inserts, claims
 * menu.onUse {id, menu, delay=0}      using an item whose custom_data.id is {@code id} opens {@code menu} (a
 *                                      menu.show spec) - e.g. a Spirit Leap. {id:null} clears it.
 * menu.onInvClick {id, menu}           a click on that item in his own inventory (container 0) opens {@code menu}
 *                                      at once, as main opens the SkyBlock Menu from its star; a close of 0 after it shuts it.
 * menu.onEntity {name, menu}           using an entity custom-named {@code name} opens {@code menu} (an NPC)
 * menu.onCommand {name, menu}          /name (with any args) opens {@code menu}; the command is still recorded
 * menu.mainClose {on, age, inputClose} Hypixel main's menu close rules (HxMainClose); menu.mainClose.stats
 * </pre>
 * Events added to the stream: menu.opened, terminal.opened/click/solved, experiment.opened/click/round/pair/over,
 * menu.action, sell.sold, menu.use, anvil.insert/combine/claim.
 */
public final class HxMenuModule implements HxModule {

    /** Skyblock ids of the leap items: an ender pearl stack Hypixel never lets fly. */
    private static final java.util.Set<String> LEAP_IDS = java.util.Set.of("SPIRIT_LEAP", "INFINITE_SPIRIT_LEAP");
    private static final Map<String, JsonObject> ON_USE = new ConcurrentHashMap<>();
    private static final Map<String, JsonObject> ON_COMMAND = new ConcurrentHashMap<>();
    private static final Map<String, JsonObject> ON_ENTITY = new ConcurrentHashMap<>();
    private static final Map<java.util.UUID, Integer> LAST_ENTITY_OPEN = new ConcurrentHashMap<>();

    @Override
    public String name() {
        return "menu";
    }

    @Override
    public void register() {
        HxTerminals.register();
        HxHarp.register();
        HxExperiments.register();
        HxMenuSpec.register();
        HxBeacon.register();
        HxAnvil.register();
        HxStorage.register();
        HxMainClose.register();
        ServerTickEvents.END_SERVER_TICK.register(HxMenus::tick);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (player instanceof ServerPlayer sp && !level.isClientSide()) {
                ItemStack stack = player.getItemInHand(hand);
                var data = stack.get(DataComponents.CUSTOM_DATA);
                String id = data == null ? "" : data.copyTag().getStringOr("id", "");
                JsonObject spec = id.isEmpty() ? null : ON_USE.get(id);
                if (spec != null) {
                    JsonObject e = new JsonObject();
                    e.addProperty("id", id);
                    HxEvents.custom("menu.use", sp, e);
                    // queueleap-1119: menu.onUse {delay: N} opens it N server ticks after the use (Hypixel's reply time)
                    int delay = spec.has("_delay") ? spec.get("_delay").getAsInt() : 0;
                    HxMenus.laterBy(Math.max(0, delay), () -> {
                        if (spec.has("_withTp")) { // a teleport in the same server tick as the menu (same-tick accept)
                            JsonObject tp = spec.getAsJsonObject("_withTp");
                            sp.teleportTo(sp.level(), tp.get("x").getAsDouble(), tp.get("y").getAsDouble(), tp.get("z").getAsDouble(),
                                    java.util.Set.<net.minecraft.world.entity.Relative>of(), sp.getYRot(), sp.getXRot(), false);
                        }
                        HxMenuSpec.open(sp.level().getServer(), sp, spec);
                    });
                }
                // A Spirit Leap is an ender pearl to the client, but Hypixel never throws it: the use opens the leap menu
                // (or nothing) and the item stays. Left to vanilla, every leap use threw a real pearl whose landing
                // teleported the player mid-case: GroundSpoof "claimed true" in 1342 (final-1034, 11:47:20), about a
                // second after the "not in the menu" use. Refuse the throw and send the slot back, since the client
                // predicted the pearl as consumed.
                if (LEAP_IDS.contains(id)) {
                    // Recorded here: a FAIL ahead of HxEvents' own use listener would skip its use_item record.
                    JsonObject use = new JsonObject();
                    use.addProperty("hand", hand.name());
                    use.addProperty("item", net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(player.getItemInHand(hand).getItem()).toString());
                    HxEvents.custom("use_item", sp, use);
                    sp.inventoryMenu.broadcastFullState();
                    return InteractionResult.FAIL;
                }
            }
            return InteractionResult.PASS;
        });

        // menu.onEntity: using (right-clicking) an entity whose custom name is exactly {name} opens {menu} - a Croesus NPC.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player instanceof ServerPlayer sp && !level.isClientSide() && hand == InteractionHand.MAIN_HAND
                    && entity.getCustomName() != null) {
                JsonObject spec = ON_ENTITY.get(entity.getCustomName().getString());
                if (spec != null) {
                    // One interact sends INTERACT_AT and INTERACT; open once per click.
                    int tick = sp.level().getServer().getTickCount();
                    Integer last = LAST_ENTITY_OPEN.put(sp.getUUID(), tick);
                    if (last != null && tick - last < 5) {
                        return InteractionResult.SUCCESS;
                    }
                    JsonObject e = new JsonObject();
                    e.addProperty("name", entity.getCustomName().getString());
                    HxEvents.custom("menu.entity", sp, e);
                    HxMenus.later(() -> HxMenuSpec.open(sp.level().getServer(), sp, spec));
                    return InteractionResult.SUCCESS;
                }
            }
            return InteractionResult.PASS;
        });
        HxBridge.register("menu.onEntity", (s, a) -> {
            String name = a.get("name").getAsString();
            if (a.has("menu") && !a.get("menu").isJsonNull()) {
                ON_ENTITY.put(name, a.getAsJsonObject("menu"));
            } else {
                ON_ENTITY.remove(name);
            }
            return new JsonPrimitive(ON_ENTITY.size());
        });

        HxBridge.register("menu.status", (s, a) -> new JsonPrimitive("wp3"));
        HxBridge.register("menu.terminal", HxTerminals::open);
        HxBridge.register("menu.terminal.state", HxTerminals::state);
        HxBridge.register("menu.terminal.melody", HxTerminals::melody);
        HxBridge.register("menu.terminal.drop", HxTerminals::drop);
        HxBridge.register("menu.experiment", HxExperiments::open);
        HxBridge.register("menu.experiment.state", HxExperiments::state);
        HxBridge.register("menu.show", HxMenuSpec::show);
        HxBridge.register("menu.anvil", HxAnvil::open);
        HxBridge.register("menu.anvil.state", HxAnvil::state);
        HxBridge.register("menu.set", (s, a) -> {
            ServerPlayer p = HxPrimitives.player(s, a);
            HxChestMenu m = HxMenus.current(p);
            if (m == null) {
                throw new IllegalStateException("no Hx menu open");
            }
            JsonElement stack = a.has("stack") ? a.get("stack") : a.get("item");
            m.setItem(a.get("slot").getAsInt(), HxMenuSpec.slot(s, stack));
            return new JsonPrimitive(m.containerId);
        });
        HxBridge.register("menu.close", (s, a) -> {
            ServerPlayer p = HxPrimitives.player(s, a);
            int id = p.containerMenu.containerId;
            p.closeContainer();
            return new JsonPrimitive(id);
        });
        HxBridge.register("menu.current", (s, a) -> {
            ServerPlayer p = HxPrimitives.player(s, a);
            JsonObject o = new JsonObject();
            o.addProperty("containerId", p.containerMenu.containerId);
            HxChestMenu m = HxMenus.current(p);
            o.addProperty("hx", m != null);
            o.addProperty("title", m == null ? "" : m.title());
            return o;
        });
        HxBridge.register("menu.onUse", (s, a) -> {
            String id = a.get("id").getAsString();
            if (a.has("menu") && !a.get("menu").isJsonNull()) {
                JsonObject spec = a.getAsJsonObject("menu").deepCopy();
                if (a.has("delay")) {
                    spec.addProperty("_delay", a.get("delay").getAsInt());
                }
                if (a.has("withTp")) {
                    spec.add("_withTp", a.get("withTp"));
                }
                ON_USE.put(id, spec);
            } else {
                ON_USE.remove(id);
            }
            return new JsonPrimitive(ON_USE.size());
        });
        HxBridge.register("menu.onCommand", HxMenuModule::onCommand);
        HxBridge.register("menu.onInvClick", (s, a) -> {
            String id = a.get("id").getAsString();
            if (a.has("menu") && !a.get("menu").isJsonNull()) {
                ON_INV_CLICK.put(id, a.getAsJsonObject("menu").deepCopy());
            } else {
                ON_INV_CLICK.remove(id);
            }
            return new JsonPrimitive(ON_INV_CLICK.size());
        });
    }

    private static final Map<String, JsonObject> ON_INV_CLICK = new ConcurrentHashMap<>();

    /** From the container-click hook (server thread, before the click is handled): see menu.onInvClick. */
    public static void onInvClick(ServerPlayer sp, int containerId, int slot) {
        if (containerId != 0 || ON_INV_CLICK.isEmpty() || slot < 0 || slot >= sp.inventoryMenu.slots.size()) {
            return;
        }
        var data = sp.inventoryMenu.slots.get(slot).getItem().get(DataComponents.CUSTOM_DATA);
        JsonObject spec = data == null ? null : ON_INV_CLICK.get(data.copyTag().getStringOr("id", ""));
        if (spec != null) {
            HxMenuSpec.open(sp.level().getServer(), sp, spec);
        }
    }

    /** From a menu action {@code rebind: {name, menu}}: what /name opens from now on (null menu: nothing). Lets one click
     *  change a later page, as Hypixel's do (a claimed auction is gone from Manage Auctions the next time). */
    static void rebind(String name, JsonObject menu) {
        if (menu == null) {
            ON_COMMAND.remove(name);
        } else {
            ON_COMMAND.put(name, menu);
        }
    }

    static JsonObject commandMenu(String name) {
        return ON_COMMAND.get(name);
    }

    private static JsonElement onCommand(MinecraftServer s, JsonObject a) {
        String name = a.get("name").getAsString();
        if (a.has("menu") && !a.get("menu").isJsonNull()) {
            ON_COMMAND.put(name, a.getAsJsonObject("menu"));
        } else {
            ON_COMMAND.remove(name);
        }
        var dispatcher = s.getCommands().getDispatcher();
        com.mojang.brigadier.Command<CommandSourceStack> answer = ctx -> {
            JsonObject spec = ON_COMMAND.get(name);
            ServerPlayer p = ctx.getSource().getPlayer();
            if (spec != null && p != null) {
                HxMenus.later(() -> HxMenuSpec.open(s, p, spec));
            }
            return 1;
        };
        dispatcher.register(Commands.literal(name).executes(answer)
                .then(Commands.argument("args", StringArgumentType.greedyString()).executes(answer)));
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            s.getCommands().sendCommands(p);
        }
        JsonArray out = new JsonArray();
        ON_COMMAND.keySet().forEach(out::add);
        return out;
    }
}
