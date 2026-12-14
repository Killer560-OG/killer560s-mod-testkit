package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1118-logic-runsecrets (playersecrets-1118): replays API timelines through Run Stats' secret counting
 * ({@code runstats.SecretRun}). The owner's own row is the Stats block's exact "Secrets Found"; everyone else is a
 * lifetime-total delta shown only once own + deltas == the tab list's team total. In his 36 logged runs the old
 * delta was wrong for him in 18 (stale start/end reads, failed requests read as 0).
 */
final class RunSecretsCases {

    private RunSecretsCases() {
    }

    private static Object fresh(String me) {
        Mod.staticCall("runstats.RunStatsTracker", "resetRun");
        Object run = Mod.staticCall("runstats.RunStatsTracker", "secretRun");
        Mod.call(run, "setSelf", me);
        return run;
    }

    private static int secrets(Object run, String name) {
        return ((Number) Mod.call(run, "secrets", name)).intValue();
    }

    private static boolean flag(Object run, String m) {
        return (Boolean) Mod.call(run, m);
    }

    static void run(LogicCase c) {
        // 1. A stale end read first (the API still holds the pre-run total), then the fresh one.
        Object r = fresh("PsMe1");
        Mod.call(r, "gotStart", "PsA1", 100L);
        Mod.call(r, "gotStart", "PsB1", 200L);
        Mod.call(r, "markEnded", 9);
        Mod.call(r, "setOwn", 5);
        Mod.call(r, "gotEnd", "PsA1", 100L);
        Mod.call(r, "gotEnd", "PsB1", 200L);
        c.check("stale end reads are not shown as 0", secrets(r, "PsA1") == -1);
        c.eq("the player's own count is exact at once", 5, secrets(r, "PsMe1"));
        Mod.call(r, "gotEnd", "PsA1", 103L);
        c.check("one player caught up, the sum still falls short", secrets(r, "PsB1") == -1);
        Mod.call(r, "gotEnd", "PsB1", 201L);
        c.check("own 5 + 3 + 1 == team 9 reconciles", flag(r, "reconciled"));
        c.eq("player A", 3, secrets(r, "PsA1"));
        c.eq("player B", 1, secrets(r, "PsB1"));

        // 2. A start read that missed the previous run's secrets is lifted to the total already seen for that player.
        Object prev = fresh("PsMe2");
        Mod.call(prev, "gotEnd", "PsA2", 150L);
        Object r2 = fresh("PsMe2");
        Mod.call(r2, "gotStart", "PsA2", 120L);
        Mod.call(r2, "markEnded", 6);
        Mod.call(r2, "setOwn", 4);
        Mod.call(r2, "gotEnd", "PsA2", 152L);
        c.check("stale start lifted: 4 + (152 - 150) == 6", flag(r2, "reconciled") && secrets(r2, "PsA2") == 2);

        // 3. A start that stayed stale-low can never be fixed by an end read: hopeless, shown as "?", never a wrong number.
        Object r3 = fresh("PsMe3");
        Mod.call(r3, "gotStart", "PsA3", 100L);
        Mod.call(r3, "gotStart", "PsB3", 50L); // a third player, so 9 - 5 cannot be pinned on PsA3 alone
        Mod.call(r3, "markEnded", 9);
        Mod.call(r3, "setOwn", 5);
        Mod.call(r3, "gotEnd", "PsA3", 130L);
        c.check("sum over the team total is hopeless", flag(r3, "hopeless")
                && secrets(r3, "PsA3") == -1 && secrets(r3, "PsMe3") == 5);

        // 4. A late joiner / failed start (no start read) is never reconciled, however the sums fall.
        Object r4 = fresh("PsMe4");
        Mod.call(r4, "gotStart", "PsA4", 10L);
        c.check("asks a never-read player", (Boolean) Mod.call(r4, "wantStart", "PsC4", 0L));
        Mod.call(r4, "markEnded", 7);
        Mod.call(r4, "setOwn", 5);
        Mod.call(r4, "gotEnd", "PsA4", 12L);
        c.check("5 + 2 == 7 but PsC4 was never measured: not reconciled", !flag(r4, "reconciled") && secrets(r4, "PsA4") == -1);
        Mod.call(r4, "gotStart", "PsC4", 5L);
        c.check("a start read after the run ended is refused", secrets(r4, "PsC4") == -1 && !flag(r4, "reconciled"));

        // 5. A failed request is retried 30 s later, at most 6 times.
        Object r5 = fresh("PsMe5");
        boolean t0 = (Boolean) Mod.call(r5, "wantStart", "PsA5", 0L);
        boolean t10 = (Boolean) Mod.call(r5, "wantStart", "PsA5", 10_000L);
        boolean t30 = (Boolean) Mod.call(r5, "wantStart", "PsA5", 30_000L);
        c.check("retry spacing: now yes, +10 s no, +30 s yes", t0 && !t10 && t30);
        int asked = 2;
        for (int i = 2; i < 12; i++) {
            if ((Boolean) Mod.call(r5, "wantStart", "PsA5", i * 30_000L)) asked++;
        }
        c.eq("six tries and no more", 6, asked);

        // 6. Back to back: the next run starts empty and the finished one keeps its numbers.
        Object done = fresh("PsMe6");
        Mod.call(done, "gotStart", "PsA6", 1L);
        Mod.call(done, "markEnded", 4);
        Mod.call(done, "setOwn", 3);
        Mod.call(done, "gotEnd", "PsA6", 2L);
        Object next = fresh("PsMe6");
        c.check("old run stays reconciled, new run knows nothing", flag(done, "reconciled") && secrets(done, "PsA6") == 1
                && !flag(next, "reconciled") && secrets(next, "PsA6") == -1 && secrets(next, "PsMe6") == -1);

        // 7. A player who found nothing reconciles (start == end is a real 0 once the sum matches).
        Object r7 = fresh("PsMe7");
        Mod.call(r7, "gotStart", "PsA7", 50L);
        Mod.call(r7, "markEnded", 3);
        Mod.call(r7, "setOwn", 3);
        Mod.call(r7, "gotEnd", "PsA7", 50L);
        c.check("0 + 3 == 3 shows the real 0", flag(r7, "reconciled") && secrets(r7, "PsA7") == 0);
    }

    /** 1212-logic-sharedsecrets (runstats-share-1212): teammates' own counts shared by their mod, and Party Interop's trust order. */
    static void shared(LogicCase c) {
        // 1. API off: one teammate shares, the other is the team total minus the exact ones.
        Object r = fresh("SsMe1");
        Mod.call(r, "markEnded", 15);
        Mod.call(r, "setOwn", 8);
        Mod.call(r, "addPlayer", "SsB1");
        Mod.call(r, "setShared", "SsA1", 4);
        c.eq("shared count is exact", 4, secrets(r, "SsA1"));
        c.eq("last one is 15 - 8 - 4", 3, secrets(r, "SsB1"));

        // 2. A shared count over the team total is ignored.
        Object r2 = fresh("SsMe2");
        Mod.call(r2, "markEnded", 10);
        Mod.call(r2, "setOwn", 5);
        Mod.call(r2, "addPlayer", "SsB2");
        Mod.call(r2, "addPlayer", "SsC2");
        Mod.call(r2, "setShared", "SsA2", 20);
        c.check("20 > team 10 is not shown", secrets(r2, "SsA2") == -1);
        c.check("two open players stay unknown without the API", secrets(r2, "SsB2") == -1 && secrets(r2, "SsC2") == -1);

        // 3. Shares and API deltas together: a shared player's wrong delta is not used, the others reconcile.
        Object r3 = fresh("SsMe3");
        Mod.call(r3, "gotStart", "SsA3", 100L);
        Mod.call(r3, "gotStart", "SsB3", 200L);
        Mod.call(r3, "gotStart", "SsC3", 300L);
        Mod.call(r3, "markEnded", 12);
        Mod.call(r3, "setOwn", 5);
        Mod.call(r3, "gotEnd", "SsA3", 109L);
        Mod.call(r3, "gotEnd", "SsB3", 202L);
        Mod.call(r3, "gotEnd", "SsC3", 301L);
        c.check("premise: 5 + 9 + 2 + 1 != 12 without the share", !flag(r3, "reconciled"));
        Mod.call(r3, "setShared", "SsA3", 4);
        c.check("5 + 4 (shared) + 2 + 1 == 12 reconciles", flag(r3, "reconciled"));
        c.check("rows 4 / 2 / 1", secrets(r3, "SsA3") == 4 && secrets(r3, "SsB3") == 2 && secrets(r3, "SsC3") == 1);

        // 4. Two-player party, nobody shares, API off: the teammate is the team total minus your own.
        Object r4 = fresh("SsMe4");
        Mod.call(r4, "addPlayer", "SsA4");
        Mod.call(r4, "setOwn", 6);
        c.check("team total unknown: no number", secrets(r4, "SsA4") == -1);
        Mod.call(r4, "markEnded", 9);
        c.eq("9 - 6", 3, secrets(r4, "SsA4"));

        // 5. Party Interop's trust order for a player's count: relay over a mod socket, the same source only climbs.
        String st = "interop.PartyInteropState";
        Object relay = Mod.enumValue("interop.InteropSource", "RELAY");
        Object socket = Mod.enumValue("interop.InteropSource", "SOCKET");
        Mod.staticCall(st, "reset");
        c.check("socket 9 taken", (Boolean) Mod.staticCall(st, "offerPlayerSecrets", "SsA5", 9, socket));
        c.check("relay 4 replaces the less trusted 9", (Boolean) Mod.staticCall(st, "offerPlayerSecrets", "SsA5", 4, relay));
        c.check("socket 10 refused under relay", !(Boolean) Mod.staticCall(st, "offerPlayerSecrets", "SsA5", 10, socket));
        c.check("relay 3 refused (only climbs)", !(Boolean) Mod.staticCall(st, "offerPlayerSecrets", "SsA5", 3, relay));
        c.check("relay 5 taken", (Boolean) Mod.staticCall(st, "offerPlayerSecrets", "ssa5", 5, relay));
        Object fact = Mod.staticCall(st, "playerSecrets", "SSA5");
        c.check("held 5 from the relay, by any case", fact != null && ((Number) Mod.call(fact, "value")).intValue() == 5
                && relay.equals(Mod.call(fact, "source")));
        c.check("a negative count refused", !(Boolean) Mod.staticCall(st, "offerPlayerSecrets", "SsB5", -1, relay));
        Mod.staticCall(st, "reset");
        c.check("reset clears it", Mod.staticCall(st, "playerSecrets", "SsA5") == null);
    }
}
