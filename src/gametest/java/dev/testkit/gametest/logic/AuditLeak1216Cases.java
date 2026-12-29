package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

/**
 * Mod auditleak-1216 (audit-leaks-1216 findings 1-5).
 * <ul>
 *   <li>cfdata: Chocolate Factory's record is read on the shared writer; with the store's file lock held (another game
 *       writing) {@code CfData.get()} on the client thread returns at once, and the saved record lands after.</li>
 *   <li>runhistory: Run History's reads and an account switch return at once with its file lock held; the history then
 *       loads on its writer. No shared-store read runs on the client thread meanwhile.</li>
 *   <li>garden: the Profile Viewer's NEU garden page no longer feeds the fetched garden's plot list into ExtraTables'
 *       never-cleared identity cache (read off the class bytes).</li>
 *   <li>hasadvanced: ModScreen.reloadTabs (Mark tested / Mark bugged) forgets the old tabs in its drawer map.</li>
 *   <li>fplang: a Fingerprint readback resolves with vanilla en_us on its own thread only; another thread meanwhile
 *       still sees the player's Language and no readback.</li>
 * </ul>
 */
final class AuditLeak1216Cases {

    static ClientGameTestContext ctx;

    private static final String SR = "shared.SharedRecords";
    private static final String CAT = "shared.RecordCatalog";
    private static final String SF = "shared.SharedFile";
    private static final String WRITER = "shared.SharedWriter";
    private static final String CF = "chocolatefactory.CfData";
    private static final String RH = "runsummary.RunHistoryStore";
    private static final long LOCK_WAIT = 3000L;

    private AuditLeak1216Cases() {
    }

    /** Holds the OS lock of {@code kind}'s shared file in this JVM, so the mod's next read waits {@link #LOCK_WAIT}. */
    private static FileLock hold(String kind) throws Exception {
        Path file = (Path) Mod.staticCall(SR, "pathOf", Mod.field(CAT, kind));
        Path lock = file.toAbsolutePath().normalize().resolveSibling(file.getFileName() + ".lock");
        Files.createDirectories(lock.getParent());
        FileChannel ch = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        return ch.lock();
    }

    private static void release(FileLock l) throws Exception {
        l.release();
        l.channel().close();
    }

    /** Client-thread shared reads so far; -1 on a jar without the counter. */
    private static int clientLoads() {
        try {
            return ctx.computeOnClient(mc -> ((Number) Mod.staticCall(SR, "clientThreadLoads")).intValue());
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Ticks the client (its queued tasks run only while the test waits a tick) until {@code ok} or about {@code ms}. */
    private static boolean waitFor(java.util.function.BooleanSupplier ok, long ms) {
        for (long t = 0; t < ms; t += 50) {
            if (ok.getAsBoolean()) {
                return true;
            }
            ctx.waitTick();
        }
        return ok.getAsBoolean();
    }

    private static void trySet(String cls, String field, Object v) {
        try {
            Mod.setField(cls, field, v);
        } catch (Throwable ignored) {
            // an older jar has no such field
        }
    }

    // ---- 1

    static void cfdata(LogicCase c) throws Exception {
        Object oldWait = Mod.field(SF, "lockWaitMs");
        Path file = (Path) Mod.staticCall(SR, "pathOf", Mod.field(CAT, "CHOCOLATE"));
        Mod.staticCall(WRITER, "drain", 5000L);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"totalRabbits\":77,\"strayCount\":{\"Golden\":2}}", StandardCharsets.UTF_8);
        ctx.runOnClient(mc -> {
            Mod.setField(CF, "instance", null);
            trySet(CF, "pending", null);
        });
        int loads0 = clientLoads();
        FileLock lock = hold("CHOCOLATE");
        try {
            Mod.setField(SF, "lockWaitMs", LOCK_WAIT);
            long t0 = System.nanoTime();
            Object got = ctx.computeOnClient(mc -> Mod.staticCall(CF, "get"));
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            c.check("CfData.get() on the client thread returns while another game holds the store's lock", ms < 500, ms + " ms");
            c.check("it hands back a record meanwhile (never null)", got != null, "");
            if (loads0 >= 0) {
                c.eq("no shared-store read ran on the client thread", loads0, clientLoads());
            }
        } finally {
            release(lock);
        }
        boolean landed = waitFor(() -> ctx.computeOnClient(mc -> Mod.field(CF, "instance") != null), 15_000);
        c.check("the saved record lands once the lock is free", landed, "");
        if (landed) {
            Object d = ctx.computeOnClient(mc -> Mod.staticCall(CF, "get"));
            c.eq("the landed record is the saved one (Rabbits)", 77, ((Number) Mod.field(d, "totalRabbits")).intValue());
            c.eq("its strays are the saved counters", 2L, ((Map<?, ?>) Mod.field(d, "strayCount")).get("Golden"));
        }
        Mod.setField(SF, "lockWaitMs", oldWait);
        ctx.runOnClient(mc -> {
            Mod.setField(CF, "instance", null);
            trySet(CF, "pending", null);
        });
        Mod.staticCall(WRITER, "drain", 5000L);
        Files.deleteIfExists(file);
    }

    // ---- 2

    static void runhistory(LogicCase c) throws Exception {
        Object oldWait = Mod.field(SF, "lockWaitMs");
        Mod.staticCall(WRITER, "drain", 5000L);
        ctx.computeOnClient(mc -> Mod.staticCall(RH, "runs"));
        waitFor(() -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> Mod.field(RH, "loaded"))), 15_000);
        List<?> before = ctx.computeOnClient(mc -> (List<?>) Mod.staticCall(RH, "runs"));
        ctx.runOnClient(mc -> Mod.setField(RH, "loaded", false));
        trySet(RH, "loading", false);
        int loads0 = clientLoads();
        FileLock lock = hold("RUN_HISTORY");
        try {
            Mod.setField(SF, "lockWaitMs", LOCK_WAIT);
            long t0 = System.nanoTime();
            ctx.computeOnClient(mc -> Mod.staticCall(RH, "runs"));
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            c.check("RunHistoryStore.runs() on the client thread returns while another game holds its lock", ms < 500, ms + " ms");
            t0 = System.nanoTime();
            ctx.runOnClient(mc -> Mod.staticCall(SR, "accountChanged"));
            ms = (System.nanoTime() - t0) / 1_000_000L;
            c.check("an account switch returns at once (the stores follow it off the switching thread)", ms < 500, ms + " ms");
            if (loads0 >= 0) {
                c.eq("no shared-store read ran on the client thread", loads0, clientLoads());
            }
        } finally {
            release(lock);
        }
        boolean landed = waitFor(() -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> Mod.field(RH, "loaded"))), 20_000);
        c.check("the history loads on its writer once the lock is free", landed, "");
        Mod.setField(SF, "lockWaitMs", oldWait);
        Mod.staticCall(WRITER, "drain", 10_000L);
        c.eq("the loaded history is the saved one", before.size(),
                ctx.computeOnClient(mc -> ((List<?>) Mod.staticCall(RH, "runs")).size()));
    }

    // ---- 3

    /** mod lazystores-1216: every lazy shared store's prefetch reads on the shared writer and the store ends loaded with
     *  no client-thread shared read (the stores read their first time at world join, not on the frame that first uses them). */
    static void lazystores(LogicCase c) throws Exception {
        String[] stores = {"experiments.ExperimentsProfitTracker", "bazaarflip.BazaarFlipProfitLog", "bazaarflip.BazaarFlipNpcLimit",
                "chocolatefactory.egg.EggTracker", "partyinvites.GuildMembers", "rngmeter.RngItemLog", "luck.LuckStore",
                "social.BestFriendsStore"};
        Mod.staticCall(WRITER, "drain", 5000L);
        for (String s : stores) {
            ctx.runOnClient(mc -> Mod.setField(s, "loaded", false));
            int loads0 = clientLoads();
            Mod.staticCall(s, "prefetch");
            boolean landed = waitFor(() -> Boolean.TRUE.equals(ctx.computeOnClient(mc -> Mod.field(s, "loaded"))), 10_000);
            c.check(s + " loads through prefetch", landed, "");
            c.check(s + ": no shared-store read on the client thread", loads0 >= 0 && loads0 == clientLoads(),
                    loads0 + " -> " + clientLoads());
        }
    }

    static void garden(LogicCase c) throws Exception {
        byte[] bytes;
        try (InputStream in = Mod.cls("profileviewer.screen.ExtraPages").getClassLoader()
                .getResourceAsStream("com/killer560/hub/profileviewer/screen/ExtraPages.class")) {
            c.check("the ExtraPages class bytes are readable", in != null, "");
            if (in == null) {
                return;
            }
            bytes = in.readAllBytes();
        }
        int[] calls = {0};
        List<String> bad = new java.util.ArrayList<>();
        new org.objectweb.asm.ClassReader(bytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    String lastLdc;
                    int since = 99;

                    @Override
                    public void visitLdcInsn(Object v) {
                        lastLdc = String.valueOf(v);
                        since = 0;
                    }

                    @Override
                    public void visitMethodInsn(int op, String owner, String mname, String mdesc, boolean itf) {
                        if (owner.endsWith("profileviewer/data/ExtraTables") && mname.startsWith("table")) {
                            calls[0]++;
                            if (since <= 3 && API_KEYS.contains(lastLdc)) {
                                bad.add(name + ": " + mname + "(\"" + lastLdc + "\")");
                            }
                        }
                        since++;
                    }
                };
            }
        }, 0);
        c.check("ExtraPages reads tables through the identity cache at all (the scan saw them)", calls[0] > 0, calls[0] + " calls");
        c.check("no fetched profile field goes into ExtraTables' never-cleared identity cache", bad.isEmpty(), String.join(", ", bad));
    }

    /** Fetched (per profile) garden fields; only the bundled tables may be cached by identity. */
    private static final java.util.Set<String> API_KEYS = java.util.Set.of("unlocked_plots_ids", "resources_collected",
            "crop_upgrade_levels", "garden_upgrades", "commission_data");

    // ---- 4

    @SuppressWarnings("unchecked")
    static void hasadvanced(LogicCase c) {
        List<?> leaves = (List<?>) Mod.staticCall("gui.ModScreen", "allLeaves");
        c.check("the menu has tabs", leaves != null && !leaves.isEmpty(), "");
        if (leaves == null || leaves.isEmpty()) {
            return;
        }
        Map<Object, Boolean> map = (Map<Object, Boolean>) Mod.field("gui.ModScreen", "hasAdvanced");
        Object old = leaves.get(0);
        map.put(old, true);
        Mod.staticCall("gui.ModScreen", "reloadTabs");
        c.check("reloadTabs forgets the old tab objects in the drawer map", !map.containsKey(old), map.size() + " kept");
        c.check("the rebuilt menu has new tab objects", ((List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")).get(0) != old, "");
    }

    // ---- 5

    static void fplang(LogicCase c) throws Exception {
        Language mine = Language.getInstance();
        Object[] seen = new Object[4];
        Object probe = new Object() {
            @Override
            public String toString() {
                seen[0] = Language.getInstance();
                seen[1] = Mod.staticCall("privacy.Fingerprint", "readingBack");
                Thread other = new Thread(() -> {
                    seen[2] = Language.getInstance();
                    seen[3] = Mod.staticCall("privacy.Fingerprint", "readingBack");
                }, "testkit-fplang");
                other.start();
                try {
                    other.join(5000);
                } catch (InterruptedException ignored) {
                }
                return "x";
            }
        };
        boolean was = Boolean.TRUE.equals(Mod.staticCall("privacy.Fingerprint", "active"));
        Mod.staticCall("privacy.Fingerprint", "setForTest", true);
        String out;
        try {
            out = (String) Mod.staticCall("privacy.Fingerprint", "readback", Component.translatable("chat.type.text", probe, "y"));
        } finally {
            Mod.staticCall("privacy.Fingerprint", "setForTest", was);
        }
        c.eq("the readback is what vanilla en_us sends", "<x> y", out);
        c.check("the readback thread resolves with the vanilla language", seen[0] != null && seen[0] != mine, String.valueOf(seen[0]));
        c.eq("the readback thread sees readingBack", Boolean.TRUE, seen[1]);
        c.check("another thread meanwhile keeps the player's language", seen[2] == mine, String.valueOf(seen[2]));
        c.eq("another thread meanwhile sees no readback (keys read normally)", Boolean.FALSE, seen[3]);
        c.check("the player's language is back after the readback", Language.getInstance() == mine, "");
    }
}
