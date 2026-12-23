package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * 1223-hx-banstore-thread (firstuse-1223): the first tick after every Hypixel join read and wrote the launcher's ban
 * status file on the client thread (7 to 13 ms in killer560's logs). The store's own clock, asked between its read and its
 * write, says which thread it is on, and stops the write: the file is the launcher's real one.
 */
final class HxBanStore1223Cases {

    private static final String STATUS = "accounts.core.HypixelBanStatus", PENDING = "accounts.PendingConnection";

    private HxBanStore1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-banstore-thread", HxBanStore1223Cases::thread);
    }

    private static void thread(Session c) {
        AtomicReference<String> by = new AtomicReference<>();
        LongSupplier probe = () -> {
            by.compareAndSet(null, Thread.currentThread().getName());
            throw new IllegalStateException("planted by 1223-hx-banstore-thread: nothing is written in a test");
        };
        LongSupplier real = System::currentTimeMillis;
        String client = c.onClient(mc -> Thread.currentThread().getName());
        c.check(c.onClient(mc -> mc.getConnection().getServerData().ip).contains("hypixel.net"), "control: the server is not labeled Hypixel");
        try {
            c.ctx().runOnClient(mc -> {
                Mod.setField(STATUS, "clock", probe);
                Mod.staticCall(PENDING, "markPending");
            });
            for (int i = 0; i < 40 && by.get() == null; i++) {
                c.ctx().waitTick();
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(PENDING, "clear");
                Mod.staticCall("shared.SharedWriter", "drain", 10_000L); // a write still queued meets the planted clock
                Mod.setField(STATUS, "clock", real);
            });
        }
        c.note("the ban status store ran on: " + by.get());
        c.check(by.get() != null, "the join was not recorded");
        c.check(!client.equals(by.get()), "the ban status file is read and written on the client thread (" + client + ")");
    }
}
