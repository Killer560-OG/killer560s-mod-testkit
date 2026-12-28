package dev.testkit.warp;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Java agent of a sped-up test client: a loaded class that calls the JDK's clock, sleep or scheduler gets {@link TimeWarp}'s in
 * its constant pool, so its code, and with it its stack maps, stay as they are. It sees a class after Mixin is done with it.
 */
public final class WarpAgent {

    /** What runs on the client's clock; Netty for the delays put on packets. The report keeps real seconds; logs and libraries keep the PC's time. */
    private static final List<String> WARPED = List.of("com/killer560/", "net/minecraft/", "com/mojang/", "dev/testkit/", "net/fabricmc/", "io/netty/");
    private static final List<String> REAL = List.of("dev/testkit/warp/", "dev/testkit/harness/Report", "dev/testkit/harness/ClientChain", "dev/testkit/harness/Speed");
    private static final String TO = "dev/testkit/warp/TimeWarp";

    /** Owner and name of a static method, to TimeWarp's name for it; only an overload TimeWarp has too is moved. */
    private static final Map<String, String> CALLS = Map.ofEntries(
            Map.entry("java/lang/System.nanoTime", "nanoTime"), Map.entry("java/lang/System.currentTimeMillis", "currentTimeMillis"),
            Map.entry("org/lwjgl/sdl/SDLTimer.SDL_GetTicksNS", "nanoTime"), Map.entry("org/lwjgl/glfw/GLFW.glfwGetTime", "seconds"),
            Map.entry("java/lang/Thread.sleep", "sleep"), Map.entry("java/util/concurrent/locks/LockSupport.parkNanos", "parkNanos"),
            Map.entry("java/time/Instant.now", "now"), Map.entry("java/time/LocalDateTime.now", "localDateTime"),
            Map.entry("java/time/LocalTime.now", "localTime"), Map.entry("java/time/LocalDate.now", "localDate"),
            Map.entry("java/time/ZonedDateTime.now", "zonedDateTime"),
            Map.entry("java/util/concurrent/CompletableFuture.delayedExecutor", "delayedExecutor"),
            Map.entry("java/util/concurrent/Executors.newSingleThreadScheduledExecutor", "newSingleThreadScheduledExecutor"),
            Map.entry("java/util/concurrent/Executors.newScheduledThreadPool", "newScheduledThreadPool"));

    private static final Set<String> HAVE = Arrays.stream(TimeWarp.class.getMethods())
            .map(m -> m.getName() + MethodType.methodType(m.getReturnType(), m.getParameterTypes()).toMethodDescriptorString())
            .collect(Collectors.toSet());

    private WarpAgent() {
    }

    /** The jar names itself as Boot-Class-Path, so the game, the mod and the cases find this one TimeWarp from every loader. */
    public static void premain(String none, Instrumentation jvm) {
        // JDK 26 lets each HttpClient wait for the network on a virtual thread. The thread that carries it always runs for Java and shows
        // only its own stack, so TimeWarp could not tell that it waits.
        System.setProperty("jdk.internal.httpclient.tcp.selector.useVirtualThreads", "never");
        Set<Module> own = Set.of(TimeWarp.class.getModule());
        jvm.redefineModule(Object.class.getModule(), Set.of(), Map.of(), Map.of("java.lang", own, "java.util.concurrent", own), Set.of(), Map.of());
        ModuleLayer.boot().findModule("java.net.http").ifPresent(http ->
                jvm.redefineModule(http, Set.of(), Map.of(), Map.of("jdk.internal.net.http", own), Set.of(), Map.of()));
        jvm.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> old, ProtectionDomain domain, byte[] code) {
                if (loader == null || name == null || WARPED.stream().noneMatch(name::startsWith) || REAL.stream().anyMatch(name::startsWith)) {
                    return null;
                }
                try {
                    return patch(code);
                } catch (Throwable t) {
                    t.printStackTrace();
                    throw new IllegalStateException("time warp: " + name, t);
                }
            }
        });
    }

    /** The class with its clock calls moved to TimeWarp, null when it has none. */
    static byte[] patch(byte[] code) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(code);
        int count = in.getShort(8) & 0xFFFF;
        int[] at = new int[count];
        int pos = 10;
        for (int i = 1; i < count; i++) {
            at[i] = pos;
            switch (code[pos]) {
                case 1 -> pos += 3 + (in.getShort(pos + 1) & 0xFFFF);
                case 3, 4, 9, 10, 11, 12, 17, 18 -> pos += 5;
                case 5, 6 -> {
                    pos += 9;
                    i++;
                }
                case 7, 8, 16, 19, 20 -> pos += 3;
                case 15 -> pos += 4;
                default -> throw new IOException("constant " + code[pos]);
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream added = new DataOutputStream(bytes);
        int next = count;
        int owner = 0;
        byte[] out = null;
        for (int i = 1; i < count; i++) {
            if (at[i] == 0 || code[at[i]] != 10) {
                continue;
            }
            int nameType = at[in.getShort(at[i] + 3) & 0xFFFF];
            String to = CALLS.get(text(in, at, at[in.getShort(at[i] + 1) & 0xFFFF] + 1) + "." + text(in, at, nameType + 1));
            if (to == null || !HAVE.contains(to + text(in, at, nameType + 3))) {
                continue;
            }
            if (out == null) {
                out = code.clone();
                added.writeByte(1);
                added.writeUTF(TO);
                added.writeByte(7);
                added.writeShort(next);
                owner = next + 1;
                next += 2;
            }
            added.writeByte(1);
            added.writeUTF(to);
            added.writeByte(12);
            added.writeShort(next);
            added.writeShort(in.getShort(nameType + 3));
            ByteBuffer.wrap(out).putShort(at[i] + 1, (short) owner).putShort(at[i] + 3, (short) (next + 1));
            next += 2;
        }
        if (out == null) {
            return null;
        }
        byte[] result = new byte[code.length + bytes.size()];
        System.arraycopy(out, 0, result, 0, pos);
        System.arraycopy(bytes.toByteArray(), 0, result, pos, bytes.size());
        System.arraycopy(out, pos, result, pos + bytes.size(), code.length - pos);
        ByteBuffer.wrap(result).putShort(8, (short) next);
        return result;
    }

    /** The text the entry index at {@code ref} leads to. */
    private static String text(ByteBuffer in, int[] at, int ref) {
        int entry = at[in.getShort(ref) & 0xFFFF];
        return new String(in.array(), entry + 3, in.getShort(entry + 1) & 0xFFFF, StandardCharsets.UTF_8);
    }
}
