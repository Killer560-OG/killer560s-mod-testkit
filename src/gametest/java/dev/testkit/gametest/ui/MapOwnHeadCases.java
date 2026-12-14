package dev.testkit.gametest.ui;

import static dev.testkit.gametest.ui.MapHeadCases.*;
import dev.testkit.gametest.mod.Mod;

import dev.testkit.gametest.ui.MapHeadCases.Cluster;
import dev.testkit.gametest.ui.MapHeadCases.Shot;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * map-own-head-only: with Player Heads and Only My Head on, only his marker is a face; a teammate whose skin is known is
 * an arrow on the Dungeon Map, the Interactive Map and the leap menu's map.
 */
final class MapOwnHeadCases {

    private MapOwnHeadCases() {
    }

    static void run(UiCase c) throws Exception {
        boolean has = hasMethod(Mod.cfg(CFG), "setOnlyMyHead");
        if (!has) {
            c.problem("this jar has no Only My Head setting");
        }
        double[] startPos = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        boolean hideGuiWas = c.onClient(mc -> dev.testkit.compat.McCompat.hudHidden(mc));
        List<AutoCloseable> restore = new ArrayList<>();
        double[] self = room(1, 1);
        double[] mate = room(3, 1);
        double[] other = room(1, 3);
        try {
            c.onClient(mc -> {
                restore.add(0, Mod.with("hud.HudConfig", "AutoScale", false));
                restore.add(0, Mod.with(CFG, "Enabled", true));
                restore.add(0, Mod.with(CFG, "ShowTeammates", true));
                restore.add(0, Mod.with(CFG, "PlayerHeads", true));
                restore.add(0, Mod.with(CFG, "IconScale", 1.5f));
                restore.add(0, Mod.with(CFG, "RoomPx", 20));
                restore.add(0, Mod.with(CFG, "MapBackground", GREEN_ROOM));
                if (has) {
                    restore.add(0, Mod.with(CFG, "OnlyMyHead", false));
                }
                @SuppressWarnings("unchecked")
                java.util.Set<String> members = (java.util.Set<String>) Mod.field("leapmenu.PartyTracker", "MEMBERS");
                List<String> was = new ArrayList<>(members);
                members.clear();
                restore.add(0, () -> {
                    members.clear();
                    members.addAll(was);
                });
                Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
                Mod.staticCall("livemap.LiveMapFeature", "resetGrid", "1213-ui-map-own-head start");
                dev.testkit.compat.McCompat.setHudHidden(mc, false);
                return null;
            });
            c.ticks(2);
            Shot base = baseShot(c, "base", GREEN_ROOM, new double[]{self[0], START - 48});
            int[] frame = frameBox(base.img(), GREEN_ROOM);
            if (frame == null) {
                c.problem("the map HUD did not draw");
                return;
            }
            placeMarkers(c, self, mate, other);
            int[] mateFace = expectedFace(c, HEAD_ID, false);
            int[] selfFace = expectedFace(c, null, true);
            c.check(mateFace != null && selfFace != null, "could not read the skins");

            // ---- the Dungeon Map ----
            for (boolean only : new boolean[]{false, true}) {
                set(c, has, only);
                Shot s = shot(c, "hud-only-" + only);
                Cluster[] m = assign(c, "HUD, Only My Head " + only, clusters(base.img(), s.img(), frame));
                if (m == null) {
                    continue;
                }
                int mine = findRotated(s.img(), m[0], selfFace).score();
                int theirs = findRotated(s.img(), m[1], mateFace).score();
                c.note("HUD, Only My Head " + only + ": his face " + mine + "/64, teammate's " + theirs + "/64");
                c.check(mine >= FACE_CELLS, "his own marker is not a head (" + mine + "/64)");
                c.check((theirs >= FACE_CELLS) != only, "Only My Head " + only + ": teammate's face " + theirs + "/64");
            }

            // ---- the Interactive Map ----
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CFG), "setEnabled", false);
                try {
                    dev.testkit.compat.McCompat.setScreen(mc, (Screen) Mod.cls("livemap.InteractiveMapScreen")
                            .getConstructor(boolean.class).newInstance(false));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            c.ticks(5);
            set(c, has, false);
            Shot imOff = shot(c, "im-off");
            set(c, has, true);
            Shot imOn = shot(c, "im-on");
            int before = 0;
            int after = 0;
            for (Cluster cl : clusters(imOff.img(), imOn.img(),
                    new int[]{0, 0, imOn.img().getWidth() - 1, imOn.img().getHeight() - 1})) {
                before = Math.max(before, findRotated(imOff.img(), cl, mateFace).score());
                after = Math.max(after, findRotated(imOn.img(), cl, mateFace).score());
            }
            c.note("Interactive Map teammate face: " + before + "/64 -> " + after + "/64");
            c.check(before >= FACE_CELLS && after < FACE_CELLS,
                    "Interactive Map teammate face " + before + " -> " + after);

            // ---- the leap menu's map ----
            for (boolean only : new boolean[]{false, true}) {
                set(c, has, only);
                LeapScreen screen = c.onClient(mc -> new LeapScreen());
                c.onClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, screen);
                    return null;
                });
                c.ticks(3);
                Shot s = shot(c, "leap-only-" + only);
                c.check(screen.heads != null && screen.heads.size() == 2,
                        "the leap map should hand back 2 targets: " + screen.heads);
                if (screen.heads == null) {
                    continue;
                }
                double gui = c.onClient(mc -> (double) mc.getWindow().getGuiScale());
                int best = 0;
                for (Object h : screen.heads) {
                    if (HEAD_NAME.equals(Mod.call(h, "name"))) {
                        Cluster box = new Cluster();
                        box.add((int) ((Integer) Mod.call(h, "x0") * gui), (int) ((Integer) Mod.call(h, "y0") * gui));
                        box.add((int) ((Integer) Mod.call(h, "x1") * gui), (int) ((Integer) Mod.call(h, "y1") * gui));
                        best = findFace(s.img(), box, mateFace).score();
                    }
                }
                c.note("leap map, Only My Head " + only + ": teammate's face " + best + "/64");
                c.check((best >= FACE_CELLS) != only, "leap map, Only My Head " + only + ": face " + best + "/64");
            }

            // ---- persistence ----
            if (has) {
                boolean kept = c.onClient(mc -> {
                    Mod.call(Mod.cfg(CFG), "setOnlyMyHead", true);
                    Mod.call(Mod.cfg(CFG), "save");
                    Mod.staticCall(CFG, "load");
                    return (Boolean) Mod.call(Mod.cfg(CFG), "isOnlyMyHead");
                });
                c.check(kept, "Only My Head did not survive a config reload");
            }
        } finally {
            c.onClient(mc -> {
                dev.testkit.compat.McCompat.setScreen(mc, null);
                removeTeammates(mc);
                for (AutoCloseable r : restore) {
                    try {
                        r.close();
                    } catch (Exception e) {
                        System.out.println("[1213-ui-map-own-head] restore failed: " + e);
                    }
                }
                Mod.call(Mod.cfg(CFG), "save");
                Mod.call(Mod.cfg("hud.HudConfig"), "save");
                Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
                dev.testkit.compat.McCompat.setHudHidden(mc, hideGuiWas);
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> server.getPlayerList().getPlayer(uuid)
                        .teleportTo(startPos[0], startPos[1], startPos[2]));
                return null;
            });
            c.ticks(5);
        }
    }

    static void set(UiCase c, boolean has, boolean only) {
        if (has) {
            c.onClient(mc -> {
                Mod.call(Mod.cfg(CFG), "setOnlyMyHead", only);
                return null;
            });
            c.ticks(3);
        }
    }

    /** Draws the leap menu's map view and keeps the click targets it hands back. */
    static final class LeapScreen extends Screen {
        volatile List<?> heads;

        LeapScreen() {
            super(Component.literal("leap map"));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
            int side = Math.min(width, height) - 20;
            heads = (List<?>) Mod.staticCall("livemap.LeapMapView", "draw", g, font,
                    new int[]{10, 10, 10 + side, 10 + side}, List.of(HEAD_NAME, ARROW_NAME), -1, -1);
        }
    }
}
