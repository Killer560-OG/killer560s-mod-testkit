package dev.testkit.server.hx.menu;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.testkit.server.hx.HxBridge;
import dev.testkit.server.hx.HxEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hypixel MAIN's menu close rules as measured from killer560's logger wire (invwalk-main-1201, 2026-12-01). R1: a server
 * menu is closed when the server takes in a MOVING position while that menu (that container, a fresh open starts again) is
 * {@code age} or more server ticks old. R2 ({@code inputClose}): a menu is closed 2 ticks after the player's input changes
 * while it is up.
 *
 * <pre>
 * menu.mainClose {on, age=8, inputClose=false}  -&gt; on    every close is a {@code menu.mainclose} event {containerId, age, why}
 * menu.mainClose.stats                         -&gt; {movingMaxAge, moving, closes, opens} since the last menu.mainClose
 * </pre>
 */
final class HxMainClose {

    private static volatile boolean on;
    private static volatile boolean inputClose;
    private static volatile int age = 8;
    private static final Map<UUID, AbstractContainerMenu> MENU = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> OPENED = new ConcurrentHashMap<>();
    private static final Map<UUID, Vec3> LAST = new ConcurrentHashMap<>();
    private static final Map<UUID, Input> INPUT = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> INPUT_CLOSE_AT = new ConcurrentHashMap<>();
    private static volatile int movingMaxAge;
    private static volatile int moving;
    private static volatile int closes;
    private static volatile int opens;

    private HxMainClose() {
    }

    static void register() {
        HxBridge.register("menu.mainClose", (s, a) -> {
            on = a.has("on") && a.get("on").getAsBoolean();
            age = a.has("age") ? a.get("age").getAsInt() : 8;
            inputClose = a.has("inputClose") && a.get("inputClose").getAsBoolean();
            MENU.clear();
            OPENED.clear();
            LAST.clear();
            INPUT.clear();
            INPUT_CLOSE_AT.clear();
            movingMaxAge = moving = closes = opens = 0;
            return new JsonPrimitive(on);
        });
        HxBridge.register("menu.mainClose.stats", (s, a) -> {
            JsonObject o = new JsonObject();
            o.addProperty("movingMaxAge", movingMaxAge);
            o.addProperty("moving", moving);
            o.addProperty("closes", closes);
            o.addProperty("opens", opens);
            if (a.has("reset") && a.get("reset").getAsBoolean()) {
                movingMaxAge = moving = closes = opens = 0;
            }
            return o;
        });
        ServerTickEvents.END_SERVER_TICK.register(HxMainClose::tick);
    }

    private static void tick(MinecraftServer s) {
        if (!on) {
            return;
        }
        int now = s.getTickCount();
        for (ServerPlayer p : s.getPlayerList().getPlayers()) {
            UUID id = p.getUUID();
            Vec3 pos = p.position();
            Vec3 last = LAST.put(id, pos);
            Input in = p.getLastClientInput();
            Input lastIn = INPUT.put(id, in);
            AbstractContainerMenu menu = p.containerMenu;
            if (menu == p.inventoryMenu) {
                MENU.remove(id);
                INPUT_CLOSE_AT.remove(id);
                continue;
            }
            if (MENU.get(id) != menu) {
                MENU.put(id, menu);
                OPENED.put(id, now);
                INPUT_CLOSE_AT.remove(id);
                opens++;
                continue;
            }
            int menuAge = now - OPENED.get(id);
            boolean moved = last != null && last.distanceToSqr(pos) > 1.0E-8;
            if (moved) {
                moving++;
                movingMaxAge = Math.max(movingMaxAge, menuAge);
            }
            if (inputClose && lastIn != null && !lastIn.equals(in) && !INPUT_CLOSE_AT.containsKey(id)) {
                INPUT_CLOSE_AT.put(id, now + 2);
            }
            Integer at = INPUT_CLOSE_AT.get(id);
            String why = moved && menuAge >= age ? "moved at age " + menuAge : at != null && now >= at ? "input changed" : null;
            if (why != null) {
                JsonObject d = new JsonObject();
                d.addProperty("containerId", menu.containerId);
                d.addProperty("age", menuAge);
                d.addProperty("why", why);
                p.closeContainer();
                MENU.remove(id);
                INPUT_CLOSE_AT.remove(id);
                closes++;
                HxEvents.custom("menu.mainclose", p, d);
            }
        }
    }
}
