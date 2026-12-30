package dev.testkit.harness;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Did a case do anything? Counts what left the client and what opened during each case. A passing case whose family in
 * {@code test-needs.json} names kinds under {@code acted}, and that produced none of them, PROVES NOTHING: it fails when
 * the family says {@code enforce}, and is only listed otherwise. One hook in {@link Report}, so no runner can skip it.
 */
public final class Acted {

    private static final Map<String, AtomicLong> COUNTS = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, Long>> STARTED = new HashMap<>();
    private static final Pattern WORD = Pattern.compile("\\d+[a-z]?-([a-z]+)");
    private static volatile float yaw;
    private static volatile float pitch;
    private static JsonObject table;

    static {
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> count("screen"));
    }

    private Acted() {
    }

    private static void count(String kind) {
        COUNTS.computeIfAbsent(kind, k -> new AtomicLong()).incrementAndGet();
    }

    /** Every packet the client sends, in singleplayer too. */
    public static void sent(Packet<?> packet) {
        if (packet instanceof ServerboundMovePlayerPacket move) {
            if (move.hasRotation() && (move.getYRot(yaw) != yaw || move.getXRot(pitch) != pitch)) {
                yaw = move.getYRot(yaw);
                pitch = move.getXRot(pitch);
                count("turn");
            }
            return;
        }
        String kind = switch (packet.getClass().getSimpleName()) {
            case "ServerboundUseItemPacket", "ServerboundUseItemOnPacket" -> "use";
            case "ServerboundInteractPacket", "ServerboundAttackPacket" -> "attack";
            case "ServerboundPlayerActionPacket" -> "dig";
            case "ServerboundSwingPacket" -> "swing";
            case "ServerboundContainerClickPacket", "ServerboundContainerButtonClickPacket" -> "click";
            case "ServerboundSetCarriedItemPacket" -> "swap";
            case "ServerboundChatPacket", "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket" -> "chat";
            case "ServerboundPlayerInputPacket", "ServerboundPlayerCommandPacket" -> "key";
            default -> null;
        };
        if (kind != null) {
            count(kind);
        }
    }

    /** The counts so far, to hand to {@link #idle}. */
    public static Map<String, Long> now() {
        Map<String, Long> out = new HashMap<>();
        COUNTS.forEach((k, v) -> out.put(k, v.get()));
        return out;
    }

    static synchronized void started(String name) {
        STARTED.put(name, now());
    }

    /**
     * Null when the passed case acted, needs no proof, or its family is only listed (then it is written down);
     * the failure text when it proves nothing and its family enforces.
     */
    static synchronized String finished(String name) {
        Map<String, Long> before = STARTED.remove(name);
        String why = before == null ? null : idle(name, before);
        if (why == null) {
            return null;
        }
        Map.Entry<String, JsonElement> family = family(name);
        JsonObject row = family.getValue().getAsJsonObject();
        if (row.has("enforce") && row.get("enforce").getAsBoolean()) {
            return why;
        }
        System.out.println("[needs] " + name + " would fail: " + why);
        write(Report.dir().resolve("needs.tsv"), name + "\t" + family.getKey() + "\n");
        Path logs = Path.of(System.getProperty("user.home"), "killer560s-mod-logs");
        if (Files.isDirectory(logs)) {
            write(logs.resolve("needs-found.tsv"),
                    java.time.LocalDateTime.now().withNano(0) + "\t" + name + "\t" + family.getKey() + "\n");
        }
        return null;
    }

    /** Null when the client did one of the things the case's family asks for since {@code before}, or it asks for none. */
    public static String idle(String name, Map<String, Long> before) {
        if (table() == null) {
            return null;
        }
        Map.Entry<String, JsonElement> family = family(name);
        if (family == null || !family.getValue().getAsJsonObject().has("acted")
                || table.getAsJsonObject("quiet").keySet().stream().anyMatch(name::contains)) {
            return null;
        }
        JsonObject row = family.getValue().getAsJsonObject();
        Map<String, Long> after = now();
        for (JsonElement kind : row.getAsJsonArray("acted")) {
            if (after.getOrDefault(kind.getAsString(), 0L) > before.getOrDefault(kind.getAsString(), 0L)) {
                return null;
            }
        }
        return "PROVES NOTHING (" + family.getKey() + "): the client sent and opened none of "
                + row.getAsJsonArray("acted");
    }

    private static void write(Path file, String line) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.out.println("[needs] could not write " + file + ": " + e);
        }
    }

    /** The same rule as km-scripts/testneeds.py: names first, then the word after the case number. */
    private static Map.Entry<String, JsonElement> family(String name) {
        var families = table.getAsJsonObject("families").entrySet();
        for (var e : families) {
            for (JsonElement part : e.getValue().getAsJsonObject().getAsJsonArray("names")) {
                if (name.contains(part.getAsString())) {
                    return e;
                }
            }
        }
        Matcher m = WORD.matcher(name);
        if (m.lookingAt()) {
            for (var e : families) {
                for (JsonElement word : e.getValue().getAsJsonObject().getAsJsonArray("words")) {
                    if (word.getAsString().equals(m.group(1))) {
                        return e;
                    }
                }
            }
        }
        return null;
    }

    private static JsonObject table() {
        if (table == null) {
            var in = Thread.currentThread().getContextClassLoader().getResourceAsStream("test-needs.json");
            if (in == null) {
                in = Acted.class.getResourceAsStream("/test-needs.json");
            }
            if (in != null) {
                try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    table = JsonParser.parseReader(r).getAsJsonObject();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }
        }
        return table;
    }
}
