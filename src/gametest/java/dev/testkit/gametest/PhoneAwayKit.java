package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Close Game When Phone Leaves (mod phone-autoclose-1228) with a clock of the test's own and an end that is only counted. */
public final class PhoneAwayKit {

    public static final String AWAY = "phonelink.PhoneAway";
    public final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
    public final AtomicInteger closes = new AtomicInteger();
    private final ClientGameTestContext ctx;

    /** A game that is ready now. {@code real}: its end is the game's. */
    public PhoneAwayKit(ClientGameTestContext ctx, String mark, boolean real) {
        this.ctx = ctx;
        mark(mark);
        ctx.runOnClient(mc -> {
            Mod.set(PhoneKit.CFG, "setEnabled", true);
            Mod.set(PhoneKit.CFG, "setCloseAway", true);
            Mod.staticCall(AWAY, "forTest", (LongSupplier) clock::get, real ? null : (Runnable) closes::incrementAndGet);
        });
        ctx.waitTicks(45);
    }

    /** What the helper on the PC writes for a game a phone opened: this process. */
    public static String mine(long off) {
        return ProcessHandle.current().pid() + " " + (ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli() + off);
    }

    public static Path file(String folder, String name) { return ((Path) Mod.staticCall("shared.SharedRecords", "beside", folder)).resolve(name); }

    private static void mark(String text) {
        try {
            Path f = file("phone-helper", "started.txt");
            Files.createDirectories(f.getParent());
            if (text == null) Files.deleteIfExists(f);
            else Files.writeString(f, text);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private boolean state(int i) { return ctx.computeOnClient(mc -> ((boolean[]) Mod.staticCall(AWAY, "stateForTest"))[i]); }

    public boolean fromPhone() { return state(0); }

    public boolean connected() { return state(1); }

    /** So much later, after the game has looked at the clock twice. @return how often it was closed */
    public int later(int minutes, int seconds) {
        clock.addAndGet((minutes * 60L + seconds) * 1000);
        ctx.waitTicks(45);
        return closes.get();
    }

    /** The phone locks or loses the network: what the relay says then. */
    public void leaves(PhoneKit p) {
        p.to.accept("{\"t\":\"peer\",\"on\":false}");
        ctx.waitTicks(45);
    }

    public void comes(PhoneKit p) {
        p.hello();
        ctx.waitTicks(45);
    }

    public static void clean(ClientGameTestContext ctx) {
        mark(null);
        ctx.runOnClient(mc -> {
            Mod.set(PhoneKit.CFG, "setCloseAway", true);
            Mod.staticCall(AWAY, "forTest", null, null);
        });
        PhoneKit.clean(ctx);
    }
}
