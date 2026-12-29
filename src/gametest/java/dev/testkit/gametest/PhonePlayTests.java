package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.level.block.Blocks;

import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;

import static dev.testkit.gametest.InvWalkCampaignTests.*;

/**
 * 1227-phone-play (mod phone-play-1227): the game played from the phone over a real direct line, headless Chrome at the other end, on the
 * GrimAC server. Each row must have acted and stayed clean. Movement, look, hotbar, digging, placing, dropping, the inventory by touch,
 * chat, the mod's menu; the line falling silent and breaking off lets go within 500 ms; a press on the PC takes the game and the phone
 * gets it back; End and the switch end it. SAME-TICK rows: the phone's walk and turn, hotbar and use, dig, and inventory click with the
 * PC player's own use, swap, dig and click put into the same server tick ({@link SameTick}). Run on default and experimental checks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PhonePlayTests implements FabricClientGameTest {

    private static final String NAME = "1227-phone-play", INPUT = "phonelink.PhoneInput", CFG = "phonelink.PhoneConfig";
    private static final int FWD = 1, JUMP = 16, SNEAK = 32, SPRINT = 64, ATTACK = 128, USE = 256;
    private static final int X = -11500, Z = -9000;

    private ClientGameTestContext ctx;
    private TestServer server;
    private Rows rows;
    private PhoneBrowser b;
    private PhoneKit phone;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        if (!Mod.has(INPUT) || !PhoneBrowser.here()) {
            Scenario.skipped(NAME, "needs a jar with the phone's input, and Chrome");
            return;
        }
        this.ctx = ctx;
        Scenario.run(ctx, NAME, (server, s) -> arena(server, X, Z), (server, s) -> {
            this.server = server;
            boolean gate = gateOff(ctx);
            rows = new Rows(ctx, server, s);
            WireCapture.describe = p -> p instanceof ServerboundChatPacket m ? "chat:" + m.message() : p instanceof ServerboundSetCarriedItemPacket c ? "slot:" + c.getSlot() : "";
            ctx.runOnClient(mc -> Mod.set(CFG, "setPlay", true));
            phone = PhoneKit.attach(ctx, false, false);
            try (PhoneBrowser browser = new PhoneBrowser(phone)) {
                b = browser;
                String no = b.connect(ctx, 6000);
                check(no == null, no);
                String log = java.nio.file.Files.readString(java.nio.file.Path.of("logs/latest.log"), java.nio.charset.StandardCharsets.UTF_8);
                String tried = log.lines().filter(l -> l.contains("direct line try:")).reduce((a, z) -> z).orElse("");
                check(tried.contains(": up after") && tried.contains("answer came, 1 later") && tried.contains(" srflx4;") && tried.contains("; tried") && !tried.contains("203.0.113"),
                        "the log's line about the try: " + tried);
                b.js(ctx, "st={k:'s',n:0,h:0,x:0,y:0},quiet=false,setInterval(()=>{if(!quiet&&chan.s.readyState=='open'){st.n++;chan.s.send(JSON.stringify(st))}},40),1", 200);
                watch(true);
                moving();
                weak();
                hands();
                screens();
                sameTick();
                lettingGo();
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            } finally {
                WireCapture.stop();
                WireCapture.describe = null;
                PhoneKit.clean(ctx);
                ctx.runOnClient(mc -> {
                    Mod.set(CFG, "setPlay", false);
                    Mod.call(Mod.staticCall(CFG, "getInstance"), "save");
                    McCompat.setScreen(mc, null);
                    Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                });
            }
            try {
                String all = java.nio.file.Files.readString(java.nio.file.Path.of("logs/latest.log"), java.nio.charset.StandardCharsets.UTF_8);
                check(all.contains("[PhoneApp] direct line, the last minute: picture "), "a line about the picture once a minute");
                String end = all.lines()
                        .filter(l -> l.contains("direct line ended after") && l.contains("held back by {")).findFirst().orElse("");
                System.out.println("[" + NAME + "] FACT " + end);
                check(end.matches(".*room after 5/10/30 s of picture [1-9]\\d*/[-\\d]+/[-\\d]+, highest [1-9]\\d*.*"), "and about how its estimate climbed");
                check(end.matches(".*picture \\d+x\\d+ typical, \\d+x\\d+ smallest; [1-9]\\d* fps typical.*sent [1-9]\\d* kbit/s.*room for [1-9]\\d* .*coarseness [1-9]\\d* of 51.*bandwidth=.*") && !end.contains("?"),
                        "the log's line about the picture: " + end);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            rows.finish(NAME);
        });
    }

    // ---- the phone ---------------------------------------------------------------------------------------------------------

    private void js(String code) { check(b.js(ctx, code + ",1", 400) != null, "the browser does not answer: " + code); }

    private void hold(int bits) { js("st.h=" + bits); }

    private void key(String id) { js("chan.o.send(JSON.stringify({k:'key',id:'" + id + "'}))"); }

    private void event(String o) { js("chan.o.send(JSON.stringify(" + o + "))"); }

    private java.util.Map<?, ?> numbers(Object line) {
        java.util.concurrent.CompletableFuture<java.util.Map<?, ?>> got = new java.util.concurrent.CompletableFuture<>();
        Mod.call(line, "numbers", (java.util.function.Consumer<java.util.Map<?, ?>>) got::complete);
        for (int i = 0; i < 2000 && !got.isDone(); i++) ctx.waitTick();
        return got.getNow(java.util.Map.of());
    }

    private static double by(java.util.Map<?, ?> from, java.util.Map<?, ?> to, String what) { return ((Number) to.get(what)).doubleValue() - ((Number) from.get(what)).doubleValue(); }

    /** What a weak signal does to a moving picture: the sender may use 500 kbit/s. */
    private void weak() {
        b.say(ctx, PhoneKit.body("view", "on", true, "fps", 60));
        ctx.getInput().resizeWindow(1280, 720);
        Object line = Mod.field(Mod.field("phonelink.PhoneDirect", "viewer"), "line");
        for (int most : new int[]{1_500_000, 500_000, 250_000, 6_000_000}) {
            Object sender = Mod.field(line, "sender"), p = Mod.call(sender, "getParameters");
            Mod.setField(((java.util.List<?>) Mod.field(p, "encodings")).get(0), "maxBitrate", most);
            Mod.call(sender, "setParameters", p);
            for (int part = 0; part < 2; part++) {
                java.util.Map<?, ?> from = numbers(line);
                long end = System.currentTimeMillis() + 7_000;
                while (System.currentTimeMillis() < end) {
                    ctx.runOnClient(mc -> mc.player.setYRot(mc.player.getYRot() + 3));
                    ctx.waitTick();
                }
                java.util.Map<?, ?> now = numbers(line);
                System.out.println("[" + NAME + "] FACT at " + most / 1000 + " kbit/s: " + now.get("frameWidth") + "x" + now.get("frameHeight") + ", " + Math.round(by(from, now, "framesEncoded") / 7) + " fps, sent "
                        + Math.round(by(from, now, "bytesSent") * 8 / 7000) + " kbit/s, coarseness " + Math.round(by(from, now, "qpSum") / by(from, now, "framesEncoded")) + " of 51, held back by " + now.get("qualityLimitationReason"));
            }
        }
        ctx.getInput().resizeWindow(854, 480);
        watch(true);
    }

    private void watch(boolean on) {
        b.say(ctx, PhoneKit.body("view", "on", on, "fps", 30));
        check(until(mc -> watched() == on, 100), "the picture did not go " + (on ? "on" : "off"));
    }

    private static boolean watched() { return (Boolean) Mod.staticCall(INPUT, "watched"); }

    private int told() {
        int last = -1;
        for (JsonObject o : b.got) if (PhoneKit.is(o, "play")) last = o.get("s").getAsInt();
        return last;
    }

    /** A tap in the open menu at a point of the GUI. */
    private void tap(double gx, double gy, int button, boolean shift) {
        double[] at = at(gx, gy);
        String xy = String.format(Locale.ROOT, "x:%.5f,y:%.5f", at[0], at[1]);
        event("{k:'down'," + xy + ",b:" + button + ",shift:" + shift + "}");
        event("{k:'up'," + xy + "}");
        ctx.waitTicks(4);
    }

    private double[] at(double gx, double gy) {
        return ctx.computeOnClient(mc -> new double[]{gx / mc.getWindow().getGuiScaledWidth(), gy / mc.getWindow().getGuiScaledHeight()});
    }

    private void tapSlot(int slot, int button, boolean shift) {
        int[] g = ctx.computeOnClient(mc -> {
            var scr = (AbstractContainerScreen<?>) McCompat.screen(mc);
            var s = scr.getMenu().slots.get(slot);
            return new int[]{(int) Mod.field(scr, "leftPos") + s.x + 8, (int) Mod.field(scr, "topPos") + s.y + 8};
        });
        tap(g[0], g[1], button, shift);
    }

    // ---- the game ----------------------------------------------------------------------------------------------------------

    private boolean until(Predicate<Minecraft> ok, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (ctx.computeOnClient(ok::test)) return true;
            ctx.waitTick();
        }
        return ctx.computeOnClient(ok::test);
    }

    private <T> T on(Function<Minecraft, T> f) { return ctx.computeOnClient(f::apply); }

    private double[] pos() { return on(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()}); }

    private void home(float pitch) {
        server.command(String.format(Locale.ROOT, "tp %s %.1f %d %.1f -90 %.1f", name(ctx), X + 0.5, SURFACE_Y, Z + 0.5, pitch));
        ctx.waitTicks(20);
    }

    private void kit() {
        String p = name(ctx);
        server.command("clear " + p);
        server.command("item replace entity " + p + " hotbar.0 with minecraft:diamond_shovel");
        server.command("item replace entity " + p + " hotbar.1 with minecraft:stone 32");
        server.command("item replace entity " + p + " hotbar.4 with minecraft:blaze_rod");
        server.command("item replace entity " + p + " hotbar.5 with minecraft:blaze_rod");
        server.command("item replace entity " + p + " inventory.0 with minecraft:dirt 16");
        ctx.waitTicks(5);
    }

    private static String item(Minecraft mc, int menuSlot) {
        var i = mc.player.inventoryMenu.slots.get(menuSlot).getItem();
        return i.isEmpty() ? "-" : i.getItem() + "*" + i.getCount();
    }

    private void row(String label, boolean acted, String detail) { rows.end(label, acted, detail, null); }

    private void moving() {
        home(0);
        rows.begin();
        double[] p0 = pos();
        hold(FWD | SPRINT);
        ctx.waitTicks(20);
        boolean sprint = on(mc -> mc.player.isSprinting());
        hold(0);
        boolean up = until(mc -> !mc.options.keyUp.isDown(), 20);
        ctx.waitTicks(10);
        double[] p1 = pos();
        ctx.waitTicks(5);
        row("walk and sprint", p1[0] - p0[0] > 3 && sprint && up && Math.abs(pos()[0] - p1[0]) < 0.01,
                String.format(Locale.ROOT, "%.2f blocks, sprint %s", p1[0] - p0[0], sprint));

        home(0);
        rows.begin();
        float[] l0 = on(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        js("st.x+=200,st.y+=40");
        ctx.waitTicks(10);
        float[] l1 = on(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        double count = on(mc -> Math.pow(mc.options.sensitivity().get() * 0.6 + 0.2, 3) * 8 * 0.15);
        row("look", Math.abs((l1[0] - l0[0]) / count - 200) < 1 && Math.abs((l1[1] - l0[1]) / count - 40) < 1,
                String.format(Locale.ROOT, "%.1f / %.1f mouse counts", (l1[0] - l0[0]) / count, (l1[1] - l0[1]) / count));

        home(0);
        rows.begin();
        hold(JUMP);
        boolean jumped = until(mc -> mc.player.getY() > SURFACE_Y + 0.8, 30);
        hold(SNEAK);
        boolean sneaked = until(mc -> mc.player.isShiftKeyDown() && mc.player.onGround(), 40);
        hold(0);
        row("jump and sneak", jumped && sneaked && until(mc -> !mc.player.isShiftKeyDown(), 20), "jumped " + jumped + ", sneaked " + sneaked);
    }

    private void hands() {
        kit();
        home(60);
        rows.begin();
        WireCapture.start();
        key("s2");
        boolean slot = until(mc -> mc.player.getInventory().getSelectedSlot() == 1, 20);
        hold(USE);
        ctx.waitTicks(3);
        hold(0);
        ctx.waitTicks(5);
        long placed = on(mc -> blocks(mc));
        boolean wire = WireCapture.snapshot().stream().anyMatch(s -> s.text().equals("slot:1"));
        row("hotbar and place", slot && wire && placed > 0, placed + " block(s) placed, slot on the wire " + wire);

        rows.begin();
        key("s1");
        hold(ATTACK);
        boolean dug = until(mc -> blocks(mc) < placed || !mc.level.getBlockState(BlockPos.containing(mc.player.position()).east().below()).is(Blocks.STONE), 200);
        hold(0);
        row("dig", dug, "dug " + dug);

        rows.begin();
        key("s2");
        ctx.waitTicks(4);
        int n0 = on(mc -> mc.player.getInventory().getItem(1).getCount());
        key("drop");
        ctx.waitTicks(10);
        int n1 = on(mc -> mc.player.getInventory().getItem(1).getCount());
        row("drop one", n0 - n1 == 1, n0 + " to " + n1);
        arena(server, X, Z);
        ctx.waitTicks(20);
    }

    private static long blocks(Minecraft mc) {
        return BlockPos.betweenClosedStream(BlockPos.containing(mc.player.position()).offset(-4, 0, -4), BlockPos.containing(mc.player.position()).offset(4, 1, 4))
                .filter(p -> !mc.level.getBlockState(p).isAir()).count();
    }

    private void screens() {
        kit();
        home(0);
        rows.begin();
        key("inv");
        boolean open = until(mc -> McCompat.screen(mc) instanceof InventoryScreen, 20);
        check(open, "the inventory did not open");
        ctx.waitTicks(5);
        boolean menuTold = PhoneKit.waitFor(ctx, () -> (told() & 1) == 1, 20);
        double[] p0 = pos();
        hold(FWD);
        tapSlot(9, 0, false);
        boolean carried = on(mc -> mc.player.inventoryMenu.getCarried().getCount() == 16);
        tapSlot(20, 1, false);
        tapSlot(21, 0, false);
        tapSlot(37, 0, true);
        boolean still = Math.abs(pos()[0] - p0[0]) < 0.01;
        hold(0);
        String got = on(mc -> item(mc, 9) + " " + item(mc, 20) + " " + item(mc, 21) + " " + item(mc, 37));
        key("esc");
        boolean closed = until(mc -> McCompat.screen(mc) == null, 20);
        row("inventory by touch", menuTold && carried && still && closed && got.equals("minecraft:stone*32 minecraft:dirt*1 minecraft:dirt*15 -"),
                got + ", carried " + carried + ", stood still " + still + ", told " + menuTold);

        rows.begin();
        WireCapture.start();
        key("chat");
        key("cmd");
        ctx.waitTicks(6);
        boolean shut = on(mc -> McCompat.screen(mc) == null);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
        event("{k:'text',t:'/warp hub'}");
        key("enter");
        ctx.waitTicks(6);
        boolean typed = WireCapture.snapshot().stream().anyMatch(s -> s.className().matches(".*ServerboundChat(Command\\w*)?Packet"));
        key("esc");
        boolean left = until(mc -> McCompat.screen(mc) == null, 20);
        // Neither a key nor a click of the phone's switches it on.
        boolean kept = ctx.computeOnClient(mc -> {
            Mod.set(CFG, "setChat", true);
            return !(Boolean) Mod.get(CFG, "isChat");
        });
        row("chat with its switch off", shut && !typed && left && kept, "stayed shut " + shut + ", sent " + typed + ", left by Esc " + left + ", switch kept off " + kept);
        chatKeybind(false);
        profile();
        rows.begin();
        letIn();

        rows.begin();
        WireCapture.start();
        Mod.setField(Mod.staticCall(CFG, "getInstance"), "chat", true);
        chatKeybind(true);
        rows.begin();
        WireCapture.start();
        key("chat");
        check(until(mc -> McCompat.screen(mc) instanceof ChatScreen, 20), "the chat did not open");
        boolean typing = PhoneKit.waitFor(ctx, () -> (told() & 3) == 3, 20);
        event("{k:'text',t:'hello from my phoneX'}");
        key("back");
        ctx.waitTicks(3);
        key("enter");
        ctx.waitTicks(10);
        var said = WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(t -> t.startsWith("chat:")).toList();
        row("chat", typing && said.equals(java.util.List.of("chat:hello from my phone")) && on(mc -> McCompat.screen(mc) == null), said + ", told of the text box " + typing);

        rows.begin();
        key("menu");
        boolean mod = until(mc -> McCompat.screen(mc) != null && McCompat.screen(mc).getClass().getSimpleName().equals("ModScreen"), 20);
        ctx.waitTicks(5);
        key("esc");
        row("the mod's menu", mod && until(mc -> McCompat.screen(mc) == null, 40), "opened " + mod);
    }

    private static final String KB = "commandkeybinds.CommandKeybindsConfig", PM = "profiles.ProfileManager", FILE = "killer560smod-phonelink.json", KB_FILE = "killer560smod-commandkeybinds.json";

    private static void bind(Object kb) {
        Mod.call(kb, "addBind");
        java.util.List<?> all = (java.util.List<?>) Mod.call(kb, "binds");
        Object one = all.get(all.size() - 1);
        Mod.setField(one, "key", -100); // the left mouse button
        Mod.setField(one, "text", "from a bind");
        Mod.setField(one, "enabled", true);
    }

    /** A Chat Keybind on the button the phone digs with. */
    private void chatKeybind(boolean allowed) {
        rows.begin();
        ctx.runOnClient(mc -> {
            Object kb = Mod.cfg(KB);
            Mod.call(kb, "setEnabled", true);
            bind(kb);
        });
        ctx.waitTicks(3);
        WireCapture.start();
        hold(ATTACK);
        ctx.waitTicks(12);
        hold(0);
        ctx.waitTicks(6);
        long sent = WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter("chat:from a bind"::equals).count();
        boolean swung = WireCapture.snapshot().stream().anyMatch(s -> s.className().contains("Swing") || s.className().contains("PlayerAction") || s.className().contains("Punch"));
        ctx.runOnClient(mc -> {
            Object kb = Mod.cfg(KB);
            ((java.util.List<?>) Mod.call(kb, "binds")).clear();
            Mod.call(kb, "setEnabled", false);
        });
        row("Chat Keybind with chat " + (allowed ? "on" : "off"), swung && sent == (allowed ? 1 : 0), "pressed " + swung + ", sent " + sent);
    }

    /** A profile that holds the phone's switches, all on, applied while the phone plays; and one that comes as a zip. */
    private void profile() {
        rows.begin();
        String name = "phone test", from = "phone import";
        String[] got = ctx.computeOnClient(mc -> {
            try {
                Object cfg = Mod.staticCall(CFG, "getInstance");
                Mod.call(cfg, "save");
                Object kb = Mod.cfg(KB);
                Mod.call(kb, "setEnabled", true);
                Mod.call(kb, "save");
                Mod.staticCall("shared.SharedWriter", "drainSettings", 10_000L);
                String saved = ok(Mod.staticCall(PM, "saveCurrentAsProfile", name));
                java.nio.file.Path dir = ((java.nio.file.Path) Mod.field(PM, "PROFILES_DIR"));
                String on = "{\"enabled\":true,\"control\":true,\"chat\":true,\"play\":true,\"port\":true}";
                boolean had = java.nio.file.Files.exists(dir.resolve(name).resolve(FILE));
                java.nio.file.Files.writeString(dir.resolve(name).resolve(FILE), on);
                Mod.call(kb, "setEnabled", false);
                Mod.call(kb, "save");
                Mod.staticCall("shared.SharedWriter", "drainSettings", 10_000L);
                String applied = ok(Mod.staticCall(PM, "applyProfile", name));
                String kept = "" + Mod.call(Mod.cfg(KB), "isEnabledRaw");
                String live = java.nio.file.Files.readString((java.nio.file.Path) Mod.field(CFG, "FILE"));
                Mod.staticCall(CFG, "load"); // the next start
                String after = "";
                for (String s : new String[]{"isControl", "isChat", "isPort"}) after += Mod.get(CFG, s) + " ";
                java.nio.file.Path zip = java.nio.file.Path.of("phone-test.zip").toAbsolutePath();
                try (var z = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(zip))) {
                    for (String f : new String[]{FILE, KB_FILE}) {
                        z.putNextEntry(new java.util.zip.ZipEntry(f));
                        z.write(f.equals(FILE) ? on.getBytes() : java.nio.file.Files.readAllBytes(dir.resolve(name).resolve(f)));
                        z.closeEntry();
                    }
                }
                String imported = ok(Mod.staticCall(PM, "importProfile", zip.toString(), from));
                boolean other = java.nio.file.Files.exists(dir.resolve(from).resolve(KB_FILE)), came = java.nio.file.Files.exists(dir.resolve(from).resolve(FILE));
                java.nio.file.Files.delete(zip);
                java.nio.file.Files.writeString(dir.resolve(name).resolve(FILE), on);
                String exported = ok(Mod.staticCall(PM, "exportProfile", name));
                boolean out = false;
                java.nio.file.Path made = ((java.nio.file.Path) Mod.staticCall(PM, "shareFolder")).resolve(name + ".zip");
                try (var z = new java.util.zip.ZipFile(made.toFile())) {
                    out = z.getEntry(FILE) != null;
                }
                java.nio.file.Files.delete(made);
                return new String[]{saved + applied + imported + exported, kept, after.trim(), "" + (had || came || out), "" + other, live.replaceAll("\\s+", "")};
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            } finally {
                Mod.staticCall(PM, "deleteProfile", from);
                Mod.staticCall(PM, "deleteProfile", name);
                Mod.call(Mod.cfg(KB), "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            }
        });
        row("a profile with the phone's switches on", got[0].equals("okokokok") && got[1].equals("true") && got[2].equals("false false false") && got[3].equals("false")
                && got[4].equals("true") && watched(), "calls " + got[0] + ", its other settings came " + got[1] + ", after a restart control, chat, port " + got[2] + ", carried by a profile " + got[3]
                + ", the rest of a zip came " + got[4] + ", on the disk " + got[5]);
    }

    private static String ok(Object result) { return (Boolean) Mod.call(result, "success") ? "ok" : String.valueOf(Mod.call(result, "message")); }

    /** The app of a phone that plays lets nobody in. */
    private void letIn() {
        String crypto = "phonelink.PhoneCrypto";
        Object pair = Mod.staticCall(crypto, "keyPair");
        JsonObject o = PhoneKit.body("dev.add", "id", 77, "pub", (String) Mod.staticCall(crypto, "b64", (Object) (byte[]) Mod.staticCall(crypto, "rawPublic", pair)),
                "n", (String) Mod.staticCall(crypto, "b64", (Object) new byte[16]), "name", "Stranger");
        int before = ((java.util.List<?>) Mod.staticCall(PhoneKit.APP, "paired")).size();
        phone.say(o);
        String[] code = {null};
        PhoneKit.waitFor(ctx, () -> {
            for (var all : java.util.List.of(b.got, phone.got)) for (JsonObject r : all) if (PhoneKit.is(r, "result") && r.get("id").getAsLong() == 77) code[0] = r.get("code").getAsString();
            return code[0] != null;
        }, 100);
        int after = ((java.util.List<?>) Mod.staticCall(PhoneKit.APP, "paired")).size();
        row("letting in another device", "refused".equals(code[0]) && after == before, code[0] + ", devices " + before + " to " + after);
    }

    private interface Step { void run(int i); }

    private void same(String label, SameTick.Act act, int every, Predicate<Packet<?>> phone, int ticks, Step step) {
        rows.begin();
        int[] step0 = {0};
        SameTick st = on(mc -> {
            SameTick t = SameTick.start(act, every, phone, 4, 5);
            if (act == SameTick.Act.KEY_OPEN_CLICK) t.armedBy(() -> step0[0] > 15 && mc.options.keyUp.isDown());
            return t;
        });
        // Until his action and the phone's met in three server ticks: a turn of chance alone left some runs with none.
        int want = act == SameTick.Act.KEY_OPEN_CLICK ? 1 : 3;
        for (int i = 0; i < ticks || i < ticks * 5 && st.both() < want; i++) {
            step.run(i);
            step0[0] = i;
            ctx.waitTick();
        }
        hold(0);
        ctx.waitTicks(4);
        on(mc -> {
            st.close();
            return null;
        });
        row(label, st.both() > 0, st.report());
    }

    private static boolean turned(Packet<?> p) { return p instanceof ServerboundMovePlayerPacket m && m.hasRotation() && m.hasPosition(); }

    private static boolean used(Packet<?> p) { return p instanceof ServerboundUseItemPacket || p instanceof ServerboundUseItemOnPacket; }

    private void sameTick() {
        kit();
        for (SameTick.Act act : new SameTick.Act[]{SameTick.Act.USE_CLICK, SameTick.Act.SWAP, SameTick.Act.KEY_OPEN_CLICK}) {
            home(0);
            key("s5");
            ctx.waitTicks(4);
            // The turn goes out every second tick (each step waits for the browser): a swap every second tick could miss all of them.
            same("walk and turn + his " + act, act, act == SameTick.Act.SWAP ? 1 : 2, PhonePlayTests::turned, 40, i -> {
                if (i == 0) hold(FWD | SPRINT);
                js("st.x+=60");
            });
        }
        // Without the phone: his own walk with a menu opened and clicked in one tick's end flags too, which no real key press can do.
        home(0);
        rows.begin();
        ctx.getInput().holdKey((net.minecraft.client.Options o) -> o.keyUp);
        ctx.waitTicks(10);
        SameTick alone = on(mc -> SameTick.start(SameTick.Act.OPEN_CLICK, 2, p -> p instanceof ServerboundMovePlayerPacket m && m.hasPosition(), 4, 5));
        ctx.waitTicks(20);
        ctx.getInput().releaseKey((net.minecraft.client.Options o) -> o.keyUp);
        on(mc -> {
            alone.close();
            return null;
        });
        rows.end("control: no phone, his OPEN_CLICK", alone.playerWindows() > 0, alone.report(), "MultiActionsC");
        ctx.waitTicks(70);
        home(0);
        key("s5");
        ctx.waitTicks(4);
        same("use + his SWAP", SameTick.Act.SWAP, 1, PhonePlayTests::used, 40, i -> {
            if (i == 0) hold(USE);
        });
        home(60);
        server.command("item replace entity " + name(ctx) + " hotbar.4 with minecraft:diamond_shovel");
        server.command("item replace entity " + name(ctx) + " hotbar.5 with minecraft:diamond_shovel");
        ctx.waitTicks(4);
        same("dig + his USE_CLICK", SameTick.Act.USE_CLICK, 7, p -> p instanceof ServerboundPlayerActionPacket, 80, i -> {
            if (i == 0) hold(ATTACK);
            js("st.x+=8");
        });
        arena(server, X, Z);
        ctx.waitTicks(20);
        kit();
        home(0);
        rows.begin();
        key("inv");
        check(until(mc -> McCompat.screen(mc) instanceof InventoryScreen, 20), "the inventory did not open");
        rows.end("open the inventory", true, "", null);
        // His click is on hotbar slot 9, the phone's on the dirt.
        same("inventory click + his CLICK", SameTick.Act.CLICK, 1, p -> p instanceof ServerboundContainerClickPacket c && c.slotNum() < 40, 40, i -> {
            if (i % 8 == 0) tapSlot(9 + i / 8 % 27, 0, false);
        });
        key("esc");
        until(mc -> McCompat.screen(mc) == null, 20);

        // The very tick in which the PC takes over: the phone holds a walk, a turn and a dig while his keys go down.
        for (int k = 0; k < 2; k++) {
            home(60);
            rows.begin();
            hold(FWD | ATTACK);
            boolean held = until(mc -> mc.options.keyUp.isDown() && mc.options.keyAttack.isDown(), 20);
            js("st.x+=80");
            ctx.getInput().holdKey(k == 0 ? (net.minecraft.client.Options o) -> o.keyDown : o -> o.keyUse);
            boolean off = on(mc -> !mc.options.keyUp.isDown() && !mc.options.keyAttack.isDown());
            ctx.waitTicks(3);
            ctx.getInput().releaseKey(k == 0 ? (net.minecraft.client.Options o) -> o.keyDown : o -> o.keyUse);
            hold(0);
            row("the PC takes over with " + (k == 0 ? "a step back" : "a use"), held && off, "held " + held + ", let go at once " + off);
            ctx.waitTicks(65);
        }
    }

    private void lettingGo() {
        home(0);
        rows.begin();
        hold(FWD);
        boolean held = until(mc -> mc.options.keyUp.isDown(), 20);
        js("quiet=true");
        long t = System.nanoTime();
        boolean off = until(mc -> !mc.options.keyUp.isDown(), 40);
        long ms = (System.nanoTime() - t) / 1_000_000;
        js("quiet=false");
        row("the line falls silent", held && off && ms <= 500, "let go after " + ms + " ms");

        home(0);
        rows.begin();
        held = until(mc -> mc.options.keyUp.isDown(), 20);
        ctx.getInput().pressKey(o -> o.keyJump);
        off = on(mc -> !mc.options.keyUp.isDown());
        boolean pcTold = PhoneKit.waitFor(ctx, () -> (told() & 4) != 0, 20);
        ctx.waitTicks(20);
        boolean kept = on(mc -> !mc.options.keyUp.isDown());
        t = System.nanoTime();
        boolean back = until(mc -> mc.options.keyUp.isDown(), 80);
        hold(0);
        row("a press on the PC wins", held && off && pcTold && kept && back, "held " + held + ", let go " + off + ", told " + pcTold + ", stayed off " + kept + ", back " + back);

        home(0);
        rows.begin();
        hold(FWD);
        held = until(mc -> mc.options.keyUp.isDown(), 20);
        ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.end").getValue());
        off = on(mc -> !mc.options.keyUp.isDown() && !watched());
        boolean ended = PhoneKit.waitFor(ctx, () -> b.got.stream().anyMatch(o -> PhoneKit.is(o, "viewend")), 40);
        key("inv");
        ctx.waitTicks(15);
        boolean nothing = on(mc -> !mc.options.keyUp.isDown() && McCompat.screen(mc) == null);
        row("End ends it", held && off && ended && nothing, "held " + held + ", over " + off + ", told " + ended + ", nothing after " + nothing);

        rows.begin();
        watch(true);
        held = until(mc -> mc.options.keyUp.isDown(), 20);
        ctx.runOnClient(mc -> Mod.set(CFG, "setPlay", false));
        off = until(mc -> !mc.options.keyUp.isDown() && !watched(), 40);
        b.say(ctx, PhoneKit.body("view", "on", true, "fps", 30));
        ctx.waitTicks(20);
        boolean refused = on(mc -> !watched() && !mc.options.keyUp.isDown());
        row("the switch ends it", held && off && refused, "held " + held + ", over " + off + ", refused after " + refused);

        home(0);
        rows.begin();
        ctx.runOnClient(mc -> Mod.set(CFG, "setPlay", true));
        ctx.waitTicks(5);
        watch(true);
        held = until(mc -> mc.options.keyUp.isDown(), 20);
        t = System.nanoTime();
        js("pc.close()");
        off = until(mc -> !mc.options.keyUp.isDown(), 40);
        ms = (System.nanoTime() - t) / 1_000_000;
        row("the line breaks off", held && off && ms <= 500, "let go after " + ms + " ms");
    }
}
