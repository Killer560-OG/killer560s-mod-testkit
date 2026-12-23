package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.ClientChain;
import dev.testkit.harness.Report;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Proves run-chain.ps1's client reuse (docs/client-reuse.md): that a used client is put back to a fresh one's state, and that one
 * which cannot be is replaced. Registered only with TESTKIT_CHAIN_TEST set, because two of them fail on purpose.
 *
 * <pre>
 * 1223-chain-leak     finds everything as in a fresh client, then leaves two settings, a file and a test hook changed
 * 1223-chain-used     fails in a client an earlier run used, passes in a fresh one
 * 1223-chain-record   leaves a record file changed: the client must not run again
 * 1223-chain-broken   always fails
 * </pre>
 */
final class ChainSelfCases {

    private static final String MEMORY_ONLY = "denicker.DenickerConfig";
    private static final String HOOK = "killer560.testkit.chain";
    private static final Path RECORD = Path.of("killer560smod-shared", "testkit-chain.json");

    private ChainSelfCases() {
    }

    static void register(ClientGameTestContext ctx) {
        if (System.getenv("TESTKIT_CHAIN_TEST") == null) {
            return;
        }
        LogicCase.run(ctx, "1223-chain-leak", ChainSelfCases::leak);
        LogicCase.run(ctx, "1223-chain-used", c -> c.check("this client is fresh", !ClientChain.reused()));
        LogicCase.run(ctx, "1223-chain-record", c -> {
            c.check("no record of an earlier run", !Files.exists(RECORD));
            Files.createDirectories(RECORD.getParent());
            Files.writeString(RECORD, "{}");
        });
        LogicCase.run(ctx, "1223-chain-broken", c -> c.check("fails on purpose", false));
    }

    private static void leak(LogicCase c) throws Exception {
        Path saved = ShareExtra1211Cases.file();
        c.note(ClientChain.reused() ? "in a used client" : "in a fresh client");
        c.eq("no earlier run's row in this report", List.of(), Report.rows().stream().filter(r -> r.name().startsWith("1223-")).toList());
        c.eq("a setting only memory held is at its default", false, Mod.get(MEMORY_ONLY, "isEnabled"));
        c.check("a setting that was saved is at its default", !ShareExtra1211Cases.enabled());
        c.check("and its file is gone", !Files.exists(saved));
        c.eq("the test hook is gone", null, System.getProperty(HOOK));
        Mod.set(MEMORY_ONLY, "setEnabled", true);
        ShareExtra1211Cases.setEnabled(true);
        System.setProperty(HOOK, "left behind");
        c.check("all of it is changed now", (Boolean) Mod.get(MEMORY_ONLY, "isEnabled") && ShareExtra1211Cases.enabled()
                && Files.exists(saved));
    }
}
