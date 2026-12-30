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

    /** The mod's two looks are called here instead of waited for (they run once a second). */
    private final boolean quick;

    /** A game that is ready now. {@code real}: its end is the game's. */
    public PhoneAwayKit(ClientGameTestContext ctx, String mark, boolean real) {
        this(ctx, mark, real, false);
    }

    public PhoneAwayKit(ClientGameTestContext ctx, String mark, boolean real, boolean quick) {
        this.ctx = ctx;
        this.quick = quick;
        mark(mark);
        ctx.runOnClient(mc -> {
            Mod.set(PhoneKit.CFG, "setEnabled", true);
            Mod.set(PhoneKit.CFG, "setCloseAway", true);
            Mod.staticCall(AWAY, "forTest", (LongSupplier) clock::get, real ? null : (Runnable) closes::incrementAndGet);
        });
        if (quick) {
            ctx.runOnClient(mc -> Mod.staticCall(AWAY, "look", false)); // the mark, as the link's thread reads it
            tick();
        } else {
            ctx.waitTicks(45);
        }
    }

    private void tick() { ctx.runOnClient(mc -> Mod.staticCall(AWAY, "tick", mc)); }

    /** Moves the clock and waits for the game's own tick to close it: the one look that proves the tick is wired. */
    public int closedByItself(int minutes, int seconds) {
        clock.addAndGet((minutes * 60L + seconds) * 1000);
        ctx.waitFor(mc -> closes.get() > 0, 100);
        return closes.get();
    }

    /** The link's own thread has said so. */
    public void awaitConnected(boolean want) {
        ctx.waitFor(mc -> ((boolean[]) Mod.staticCall(AWAY, "stateForTest"))[1] == want, 100);
        tick();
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
        if (quick) tick();
        else ctx.waitTicks(45);
        return closes.get();
    }

    /** The phone locks or loses the network: what the relay says then. */
    public void leaves(PhoneKit p) {
        p.to.accept("{\"t\":\"peer\",\"on\":false}");
        if (quick) awaitConnected(false);
        else ctx.waitTicks(45);
    }

    public void comes(PhoneKit p) {
        p.hello();
        if (quick) awaitConnected(true);
        else ctx.waitTicks(45);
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
