package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * Mod databot-1216 (audit-bot-1216 #14). 1216-logic-relay-ping: the Mod Chat / lobby keep-alive is exactly
 * {"type":"ping"}, the text the relay Room answers by auto-response without waking (relay src/room.ts PING). The old
 * ping carried a timestamp, so every client woke its room 4 times a minute.
 */
final class RelayPing1216Cases {

    private RelayPing1216Cases() {
    }

    static void ping(LogicCase c) throws Exception {
        String wire = String.valueOf(Mod.staticCall("relay.RelayClient", "ping"));
        c.check("the keep-alive is exactly {\"type\":\"ping\"} (got " + wire + ")", "{\"type\":\"ping\"}".equals(wire));
    }
}
