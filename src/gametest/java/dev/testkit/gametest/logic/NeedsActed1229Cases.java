package dev.testkit.gametest.logic;

import dev.testkit.harness.Acted;

import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.world.InteractionHand;

import java.util.Map;

/** 1229-logic-needs-acted: a case in a family that must act proves nothing until the client sends something. */
final class NeedsActed1229Cases {
    private NeedsActed1229Cases() {
    }

    static void run(LogicCase c) {
        for (String name : new String[] {"1229-sim-probe", "1229-same-probe", "1229-boss-probe", "1229-hx-probe"}) {
            Map<String, Long> before = Acted.now();
            String idle = Acted.idle(name, before);
            c.check(name + " that sends nothing proves nothing", idle != null && idle.startsWith("PROVES NOTHING"), idle);
            Acted.sent(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
            c.check(name + " that swung has acted", Acted.idle(name, before) == null, Acted.idle(name, before));
        }
        c.check("a logic case needs no packet", Acted.idle("1229-logic-probe", Acted.now()) == null, "");
    }
}
