package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;

/**
 * One behavior case each for small features only the menu and config sweeps touched (covgap-smallfeatures-1223):
 * <pre>
 * 1223-boss-p3nav-draws       P3 Nav in P3 section 2: which stands it marks per switch, and that boxes and gate are drawn
 * 1223-boss-discordrpc-lines  the two Discord lines and the activity JSON for a boss, an island, hidden details (never enabled:
 *                             it would talk to the Discord running on this PC)
 * 1223-boss-motionblur-mix    the first frame after a turn still holds the last view with blur on, and not with it off
 * 1223-boss-updatecheck-offline  a check with no network answers on the client thread with an error and says nothing in chat
 * </pre>
 */
final class CovGap1223Cases {

    private static final String NAV = "p3nav.P3NavFeature";
    private static final String NAV_CFG = "p3nav.P3NavConfig";
    private static final String RPC_CFG = "discordrpc.DiscordRpcConfig";
    private static final String RPC = "discordrpc.DiscordRpcPresence";
    private static final String BLUR = "motionblur.MotionBlurRenderer";
    private static final String BLUR_CFG = "motionblur.MotionBlurConfig";
    /** Section 2's gate probe block (P3NavFeature.GATES). */
    private static final BlockPos PROBE = new BlockPos(17, 134, 135);
    private static final String STAND = "summon armor_stand %s {NoGravity:1b,Invisible:1b,Tags:[\"covgap1223\"],CustomName:\"%s\"}";

    private CovGap1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-boss-p3nav-draws", CovGap1223Cases::p3nav);
        s.test("1223-boss-discordrpc-lines", CovGap1223Cases::discord);
        s.test("1223-boss-motionblur-mix", CovGap1223Cases::motionBlur);
        s.test("1223-boss-updatecheck-offline", CovGap1223Cases::updateCheck);
    }

    /** A stone floor in P3 section 2, him on it at (25.5, 124, 127.5). */
    private static void arena(Session c, float yaw) {
        c.server().command("forceload add 16 122 47 137");
        c.server().sync(20);
        c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
        c.server().command("fill 21 124 123 30 129 131 minecraft:air");
        c.ctx().waitTicks(10); // the floor reaches the client before he is put on it
        TerminalAuraCases.tp(c, 25.5, 124, 127.5, yaw);
        c.ctx().waitTicks(20);
        c.check(c.onClient(mc -> mc.player.onGround()), "not standing on the arena floor");
    }

    private static void enterP3(Session c) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
        c.hx().chat(TerminalAuraCases.GOLDOR);
        c.waitUntil("Floor7Tracker phase P3",
                mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
    }

    /** Sets a config field through its setter; the old value goes on {@code undo}. */
    private static void set(Session c, List<AutoCloseable> undo, String cfg, String field, Object value) {
        undo.add(c.onClient(mc -> {
            String setter = "set" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
            Object old = Mod.field(Mod.cfg(cfg), field);
            Mod.set(cfg, setter, value);
            return (AutoCloseable) () -> Mod.set(cfg, setter, old);
        }));
    }

    private static void end(Session c, List<AutoCloseable> undo) {
        c.onClient(mc -> {
            for (int i = undo.size() - 1; i >= 0; i--) {
                try {
                    undo.get(i).close();
                } catch (Exception e) {
                    System.out.println("[covgap] restore failed: " + e);
                }
            }
            return null;
        });
        c.server().command("kill @e[type=armor_stand,tag=covgap1223]");
        c.server().command("setblock 17 134 135 minecraft:air");
        c.server().command("fill 21 123 123 30 129 131 minecraft:air");
        c.server().command("forceload remove 16 122 47 137");
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
    }

    private static void look(Session c, float yaw) {
        c.onClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.yRotO = yaw;
            mc.player.setXRot(0f);
            mc.player.xRotO = 0f;
            return null;
        });
    }

    private static BufferedImage shot(Session c, String tag) throws Exception {
        Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(c.name() + "-" + tag));
        return javax.imageio.ImageIO.read(p.toFile());
    }

    /** Pixels of the middle of the view (no hotbar, sidebar or chat) that differ clearly between two shots. */
    private static int changed(BufferedImage a, BufferedImage b) {
        int n = 0;
        for (int y = a.getHeight() / 5; y < a.getHeight() * 7 / 10; y++) {
            for (int x = a.getWidth() / 4; x < a.getWidth() * 7 / 10; x++) {
                int p = a.getRGB(x, y);
                int q = b.getRGB(x, y);
                if (Math.abs((p >> 16 & 255) - (q >> 16 & 255)) > 24 || Math.abs((p >> 8 & 255) - (q >> 8 & 255)) > 24
                        || Math.abs((p & 255) - (q & 255)) > 24) {
                    n++;
                }
            }
        }
        return n;
    }

    // ---- P3 Nav --------------------------------------------------------------------------------------------------------

    /** The stands P3 Nav marked in its last frame, as "x,y,z". */
    private static List<String> marked(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object o : (List<?>) Mod.field(NAV, "STANDS")) {
                ArmorStand st = (ArmorStand) o;
                out.add(st.getBlockX() + "," + st.getBlockY() + "," + st.getBlockZ());
            }
            return out;
        });
    }

    static void p3nav(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        String near = "31,124,127";    // section 2 by its box, straight ahead of him
        String listed = "40,124,123";  // section 2, a spot of the terminal table
        String other = "18,123,93";    // section 3, a spot of the table
        String lever = "29,125,130";   // section 2 device
        try {
            arena(c, -90f);
            c.server().command("forceload add 16 88 31 95");
            enterP3(c);
            for (String f : new String[]{"gateHighlight", "terminalEsp", "deviceEsp"}) {
                set(c, undo, NAV_CFG, f, false);
            }
            set(c, undo, NAV_CFG, "terminalCurrentSectionOnly", true);
            set(c, undo, NAV_CFG, "gateHideDestroyed", true);
            c.server().command(String.format(STAND, "31.5 124 127.5", "Inactive Terminal"));
            c.server().command(String.format(STAND, "40.5 124 123.5", "Inactive Terminal"));
            c.server().command(String.format(STAND, "18.5 123 93.5", "Inactive Terminal"));
            c.server().command(String.format(STAND, "29.5 125 130.5", "Not Activated"));
            c.waitUntil("the four stands on the client", mc -> {
                int n = 0;
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof ArmorStand st && st.getCustomName() != null && st.getBlockY() >= 123 && st.getBlockY() <= 125) {
                        n++;
                    }
                }
                return n >= 4;
            }, 200);

            c.onClient(mc -> {
                Mod.setField(NAV, "standsTick", -7L);
                return null;
            });
            BufferedImage off = shot(c, "off");
            c.ctx().waitTicks(5);
            int noise = changed(off, shot(c, "off2"));
            c.check(c.onClient(mc -> (Long) Mod.field(NAV, "standsTick")) == -7L, "stands are gathered with every switch off");

            set(c, undo, NAV_CFG, "terminalEsp", true);
            c.ctx().waitTicks(2);
            int drawn = changed(off, shot(c, "terminals"));
            List<String> own = marked(c);
            c.note("terminal box: " + drawn + " changed pixels, " + noise + " without it; marked " + own);
            c.check(own.contains(near) && own.contains(listed), "section 2's terminals are not marked: " + own);
            c.check(!own.contains(other), "a section 3 terminal is marked with Current Section Only on: " + own);
            c.check(!own.contains(lever), "a lever is marked by Terminal Highlight: " + own);
            c.check(drawn > 500 && drawn > noise * 4, "no box drawn on the terminal ahead: " + drawn + " changed pixels, noise " + noise);

            set(c, undo, NAV_CFG, "terminalCurrentSectionOnly", false);
            set(c, undo, NAV_CFG, "deviceEsp", true);
            c.ctx().waitTicks(2);
            shot(c, "all");
            List<String> all = marked(c);
            c.check(all.contains(other) && all.contains(lever) && all.contains(near), "not every stand is marked: " + all);

            // Hypixel renames the stand when the terminal is done.
            c.server().command("execute as @e[type=armor_stand,tag=covgap1223,x=31.5,y=124,z=127.5,distance=..1] run data merge entity @s "
                    + "{CustomName:\"Terminal Active\"}");
            c.ctx().waitTicks(10);
            shot(c, "done");
            List<String> done = marked(c);
            c.check(!done.contains(near) && done.contains(listed), "a finished terminal stays marked: " + done);
            set(c, undo, NAV_CFG, "terminalEsp", false);
            set(c, undo, NAV_CFG, "deviceEsp", false);

            // The gate: its box while the probe block stands, nothing once it is gone.
            c.server().command("setblock 17 134 135 minecraft:cracked_stone_bricks");
            c.waitUntil("the gate's probe block on the client", mc -> mc.level.getBlockState(PROBE).is(Blocks.CRACKED_STONE_BRICKS), 100);
            look(c, 90f);
            c.ctx().waitTicks(5);
            BufferedImage gateOff = shot(c, "gate-off");
            set(c, undo, NAV_CFG, "gateHighlight", true);
            c.ctx().waitTicks(2);
            int gate = changed(gateOff, shot(c, "gate-on"));
            c.server().command("setblock 17 134 135 minecraft:air");
            c.waitUntil("the gate gone on the client", mc -> mc.level.getBlockState(PROBE).isAir(), 100);
            c.ctx().waitTicks(2);
            int gone = changed(gateOff, shot(c, "gate-gone"));
            c.note("gate box: " + gate + " changed pixels, " + gone + " after the gate is destroyed");
            c.check(gate > 2000, "no gate box drawn: " + gate + " changed pixels");
            c.check(gone * 4 < gate, "the gate box is still drawn after the gate is destroyed: " + gone + " of " + gate);
        } finally {
            c.server().command("forceload remove 16 88 31 95");
            end(c, undo);
        }
    }

    // ---- Discord Rich Presence -----------------------------------------------------------------------------------------

    /** {details, state, activity JSON} for right now. */
    private static Object[] presence(Session c) {
        return c.onClient(mc -> {
            Object key = Mod.staticCall(RPC, "current", Mod.cfg(RPC_CFG));
            return new Object[]{Mod.call(key, "details"), Mod.call(key, "state"), Mod.staticCall(RPC, "toActivity", key, 1_700_000_123_456L),
                    Mod.staticCall(RPC, "describe", key)};
        });
    }

    static void discord(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.check(!c.onClient(mc -> (Boolean) Mod.get(RPC_CFG, "isEnabled")), "Discord presence is on in a test client");
            arena(c, 0f);
            set(c, undo, RPC_CFG, "hideDetails", false);
            set(c, undo, RPC_CFG, "showDungeonInfo", true);
            set(c, undo, RPC_CFG, "showArea", true);
            set(c, undo, RPC_CFG, "showElapsed", true);
            set(c, undo, RPC_CFG, "smallImageKey", "");
            enterP3(c);
            Object[] boss = presence(c);
            JsonObject json = (JsonObject) boss[2];
            c.note("boss: " + boss[0] + " / " + boss[1] + " / " + json);
            c.check("The Catacombs - F7".equals(boss[0]) && "Boss - P3".equals(boss[1]), "boss lines: " + boss[0] + " / " + boss[1]);
            c.check("The Catacombs - F7".equals(json.get("details").getAsString()) && "Boss - P3".equals(json.get("state").getAsString())
                    && json.getAsJsonObject("timestamps").get("start").getAsLong() == 1_700_000_123L, "activity: " + json);
            c.check(!json.has("assets") || !json.getAsJsonObject("assets").has("small_image"), "an empty image key is sent: " + json);

            set(c, undo, RPC_CFG, "showElapsed", false);
            set(c, undo, RPC_CFG, "hideDetails", true);
            Object[] hidden = presence(c);
            JsonObject bare = (JsonObject) hidden[2];
            c.check(hidden[0] == null && hidden[1] == null && !bare.has("details") && !bare.has("state") && !bare.has("timestamps"),
                    "Hide Details still tells Discord something: " + bare);
            c.check(String.valueOf(hidden[3]).contains("hidden"), "the settings line does not say hidden: " + hidden[3]);

            set(c, undo, RPC_CFG, "hideDetails", false);
            c.hx().sidebar("SKYBLOCK", "§712/14/26 §8m190CG", "", " §7⏣ §eVillage");
            c.waitUntil("out of the dungeon, in the Village", mc -> !((Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"))
                    && "Village".equals(Mod.staticCall("pathfinding.IslandDetector", "scoreboardArea")), 200);
            Object[] hub = presence(c);
            c.note("hub: " + hub[0] + " / " + hub[1]);
            c.check("Village".equals(hub[1]) && hub[0] != null && !String.valueOf(hub[0]).contains("Catacombs"),
                    "island lines: " + hub[0] + " / " + hub[1]);
            set(c, undo, RPC_CFG, "showArea", false);
            Object[] plain = presence(c);
            c.check("Playing SkyBlock".equals(plain[0]) && plain[1] == null, "with Show Area off: " + plain[0] + " / " + plain[1]);
        } finally {
            end(c, undo);
        }
    }

    // ---- Motion Blur ---------------------------------------------------------------------------------------------------

    /** Mean brightness (0-255) of the middle of the view. */
    private static double brightness(Session c, String tag) throws Exception {
        BufferedImage img = shot(c, tag);
        long sum = 0;
        int n = 0;
        for (int y = img.getHeight() * 2 / 5; y < img.getHeight() * 3 / 5; y++) {
            for (int x = img.getWidth() * 2 / 5; x < img.getWidth() * 3 / 5; x++) {
                int p = img.getRGB(x, y);
                sum += (p >> 16 & 255) + (p >> 8 & 255) + (p & 255);
                n += 3;
            }
        }
        return (double) sum / n;
    }

    static void motionBlur(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            arena(c, -90f);
            c.server().command("fill 30 124 123 30 129 131 minecraft:glowstone");
            c.server().command("fill 21 124 123 21 129 131 minecraft:black_concrete");
            c.waitUntil("both walls on the client", mc -> mc.level.getBlockState(new BlockPos(30, 125, 127)).is(Blocks.GLOWSTONE)
                    && !mc.level.getBlockState(new BlockPos(21, 125, 127)).isAir(), 100);
            set(c, undo, BLUR_CFG, "enabled", false);
            set(c, undo, BLUR_CFG, "strength", 100);
            set(c, undo, BLUR_CFG, "blurGui", false);
            c.ctx().waitTicks(20);
            double bright = brightness(c, "glowstone");
            look(c, 90f);
            double offTurn = brightness(c, "off-turn");
            c.ctx().waitTicks(40);
            double offStill = brightness(c, "off-still");
            c.check(bright > offStill + 60, "the two walls are too alike to tell a mix: " + bright + " and " + offStill);
            c.check(Math.abs(offTurn - offStill) < 6, "off: the turn's first frame is already mixed: " + offTurn + " vs " + offStill);
            c.check(c.onClient(mc -> Mod.field(BLUR, "chain")) == null, "off: the blur effect is loaded");

            look(c, -90f);
            set(c, undo, BLUR_CFG, "enabled", true);
            c.ctx().waitTicks(40);
            look(c, 90f);
            double onTurn = brightness(c, "on-turn");
            float blend = c.onClient(mc -> (Float) Mod.field(BLUR, "lastWrittenBlend"));
            c.ctx().waitTicks(80);
            double onStill = brightness(c, "on-still");
            c.note(String.format("brightness: glowstone %.1f, black %.1f; first frame after the turn %.1f off, %.1f on (blend %.2f); on and still %.1f",
                    bright, offStill, offTurn, onTurn, blend, onStill));
            c.check(c.onClient(mc -> (Boolean) Mod.get(BLUR_CFG, "isEnabled")), "Motion Blur switched itself off: it failed to load");
            c.check(c.onClient(mc -> Mod.field(BLUR, "chain")) != null && blend > 0f, "the blur effect never ran (blend " + blend + ")");
            c.check(onTurn > offStill + 15, "on: the first frame after the turn holds nothing of the last view: " + onTurn + " vs " + offStill);
            c.check(Math.abs(onStill - offStill) < 8, "on: the trail never fades: " + onStill + " vs " + offStill);

            set(c, undo, BLUR_CFG, "enabled", false);
            shot(c, "off-again");
            c.check(c.onClient(mc -> Mod.field(BLUR, "chain")) == null, "off again: the blur effect keeps its screen-size targets");
        } finally {
            end(c, undo);
        }
    }

    // ---- Check for updates ---------------------------------------------------------------------------------------------

    /** The address is fixed when the class loads, so a fake GitHub cannot stand in at run time: only the no-network answer is testable. */
    static void updateCheck(Session c) {
        Object[] got = new Object[1];
        boolean[] onClient = new boolean[1];
        c.onClient(mc -> {
            Consumer<Object> callback = r -> {
                onClient[0] = mc.isSameThread();
                got[0] = r;
            };
            Mod.staticCall("updatecheck.UpdateCheckFeature", "checkForUpdateAsync", callback);
            return null;
        });
        c.waitUntil("the update check's answer", mc -> got[0] != null, 400);
        String own = FabricLoader.getInstance().getModContainer("killer560smod").orElseThrow().getMetadata().getVersion().getFriendlyString();
        c.note("answer: " + got[0]);
        c.check(onClient[0], "the answer came off the client thread");
        c.check(Boolean.FALSE.equals(Mod.call(got[0], "updateAvailable")) && Mod.call(got[0], "error") != null,
                "no network, but the check says: " + got[0]);
        c.check(own.equals(Mod.call(got[0], "currentVersion")), "the check compares against " + Mod.call(got[0], "currentVersion") + ", not " + own);
    }
}
