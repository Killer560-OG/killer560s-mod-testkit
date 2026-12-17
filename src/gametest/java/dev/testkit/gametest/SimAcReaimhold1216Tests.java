package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** <b>1216-sim-ac-reaimhold</b>: see {@link SimAcAudit1216Kit}. */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcReaimhold1216Tests implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, "1216-sim-ac-reaimhold", SimAcAudit1216Kit::reaimhold);
    }
}
