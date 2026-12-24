package dev.testkit.server;

import java.util.concurrent.CompletableFuture;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Ends this server with the client that started it. On Windows a child outlives its parent, so the server of a client that
 * crashed or was killed kept its port and the run folder.
 */
public class ClientWatch implements PreLaunchEntrypoint {

    @Override
    public void onPreLaunch() {
        Long client = Long.getLong("testkit.client");
        if (client != null) {
            ProcessHandle.of(client).map(ProcessHandle::onExit).orElse(CompletableFuture.completedFuture(null))
                    .thenRun(() -> Runtime.getRuntime().halt(1));
        }
    }
}
