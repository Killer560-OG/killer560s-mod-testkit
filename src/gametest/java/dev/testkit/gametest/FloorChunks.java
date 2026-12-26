package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.util.Mth;

/** Waits for the chunks under a sim floor (11 x 11 cells: 6 rooms and 5 door strips a side) to be on the client. */
final class FloorChunks {

    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final int LAST_CELL = 11 * 11 - 1;
    private static final int LIMIT_TICKS = 1800;

    private FloorChunks() {
    }

    /**
     * Until every chunk the server sends him is there, at most 90 s. The server goes by the render distance the client told it
     * at the login: one raised inside the world changes nothing, and the chunks past it are only counted here. A case that
     * needs the whole floor sets the distance to 16 before the world opens.
     */
    static void await(ClientGameTestContext ctx) {
        int[] missing = {-1, 0};
        int waited = 0;
        for (; waited < LIMIT_TICKS; waited += 10) {
            missing = ctx.computeOnClient(FloorChunks::missing);
            if (missing[0] == 0) {
                break;
            }
            ctx.waitTicks(10);
        }
        System.out.println("[floor] floor chunks on the client: " + (missing[0] != 0 ? missing[0] + " still missing after 90 s"
                : missing[1] == 0 ? "all, after " + waited / 20.0 + " s"
                : "all in view, after " + waited / 20.0 + " s; " + missing[1] + " lie past the render distance and never come"));
    }

    /** Chunks that are still to come, and those the server will not send while he stands here. */
    private static int[] missing(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var player = server.getPlayerList().getPlayer(mc.player.getUUID());
        if (player == null) {
            return new int[]{-1, 0};
        }
        int view = Mth.clamp(player.requestedViewDistance(), 2, server.getPlayerList().getViewDistance());
        var at = player.chunkPosition();
        BlockPos first = cell(0);
        BlockPos last = cell(LAST_CELL);
        int[] n = {0, 0};
        for (int cx = (first.getX() - 16) >> 4; cx <= (last.getX() + 16) >> 4; cx++) {
            for (int cz = (first.getZ() - 16) >> 4; cz <= (last.getZ() + 16) >> 4; cz++) {
                if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
                    n[ChunkTrackingView.isInViewDistance(at.x(), at.z(), view, cx, cz) ? 0 : 1]++;
                }
            }
        }
        return n;
    }

    private static BlockPos cell(int index) {
        return (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{index});
    }
}
