package dev.testkit.gametest.hx;

import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * 1223-hx-banstore-thread (firstuse-1223): the first tick after every Hypixel join read and wrote the launcher's ban
 * status file on the client thread (7 to 13 ms in killer560's logs). The store's own clock, asked between its read and its
 * write, says which thread it is on, and stops the write: the file is the launcher's real one.
 *
 * <p>Then the ban report (hitches-1223): a Hypixel ban screen read every setting file and scrubbed the whole session log on the
 * client thread (a 310 ms frame on 12-24). The screen is only constructed, with no connection pending, so the launcher's file is
 * left alone.
 */
final class HxBanStore1223Cases {

    private static final String STATUS = "accounts.core.HypixelBanStatus", PENDING = "accounts.PendingConnection";
    private static final String REPORT = "banreport.BanReportFeature", REPORTS = "banreport.BanReportConfig";
    private static final String BAN = "You are temporarily banned for 29d 23h 59m 58s from this server!\n\n"
            + "Reason: Cheating through the use of unfair game advantages.\n"
            + "Find out more: https://www.hypixel.net/appeal\n\n"
            + "Ban ID: #7F3A9C21\n"
            + "Sharing your Ban ID may affect the processing of your appeal!";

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
        List<String> problems = new ArrayList<>();
        if (by.get() == null) {
            problems.add("the join was not recorded");
        }
        if (client.equals(by.get())) {
            problems.add("the ban status file is read and written on the client thread (" + client + ")");
        }
        report(c, problems);
        c.check(problems.isEmpty(), String.join("; ", problems));
    }

    private static void report(Session c, List<String> problems) {
        boolean wasOn = c.onClient(mc -> (Boolean) Mod.get(REPORTS, "isEnabled"));
        int reports;
        List<FileCalls.Call> calls;
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(REPORTS), "setEnabled", true);
                Mod.staticCall(REPORT, "clearForTest");
                Mod.staticCall(REPORT, "noteConnect", "mc.hypixel.net");
            });
            FileCalls recording = FileCalls.start();
            try {
                c.ctx().runOnClient(mc -> new DisconnectedScreen(new TitleScreen(), Component.literal("Disconnected"), Component.literal(BAN)));
                reports = ((List<?>) Mod.staticCall(REPORT, "attemptsForTest")).size();
            } finally {
                calls = recording.stop();
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(REPORTS), "setEnabled", wasOn);
                Mod.staticCall(REPORT, "clearForTest");
                Mod.staticCall(REPORT, "noteJoinedForTest");
                Mod.call(Mod.cfg(REPORTS), "save");
            });
        }
        List<FileCalls.Call> build = calls.stream().filter(x -> x.in("BanReportFeature.buildPayload")).toList();
        long onClient = build.stream().filter(FileCalls.Call::onRenderThread).count();
        c.note(reports + " ban report(s) built with " + build.size() + " file calls, " + onClient + " of them on the client thread");
        if (reports != 1 || build.isEmpty()) {
            problems.add("control: the ban screen built " + reports + " report(s) with " + build.size() + " file calls");
        }
        if (onClient > 0) {
            problems.add("the ban report is built on the client thread (" + onClient + " file calls there)");
        }
    }
}
