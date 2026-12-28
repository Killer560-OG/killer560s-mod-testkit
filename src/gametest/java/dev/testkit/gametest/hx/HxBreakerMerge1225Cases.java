package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static dev.testkit.gametest.hx.HxCover1225Cases.*;
import static dev.testkit.gametest.hx.HxKit.*;

/** 1225-hx-breakeraura-outside-edit: a pick added to the Breaker Aura file outside the game is drawn and broken after the next save. */
final class HxBreakerMerge1225Cases {

    private HxBreakerMerge1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-breakeraura-outside-edit", HxBreakerMerge1225Cases::breakerOutsideEdit);
    }

    private static void breakerOutsideEdit(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("Breaker Aura is a cheat feature");
            return;
        }
        try (Folder folder = new Folder(c)) {
            say(c, "/breakeraura config new cov1225c", "Created and using cov1225c.json.");
            pick(c, "10,70,10");
            drain(c);
            c.check(used(c) == 1, "premise: " + used(c) + " blocks in use, not 1");
            Path f = folder.dir.resolve("cov1225c.json");
            Files.writeString(f, file("10,70,10", "11,70,10"), StandardCharsets.UTF_8);
            pick(c, "12,70,10");
            drain(c);
            String text = Files.readString(f, StandardCharsets.UTF_8);
            c.check(text.contains("11,70,10") && text.contains("12,70,10"), "premise: the save did not merge the file: " + text);
            c.check(picks(c).size() == 3, "the merged pick is not in memory: " + picks(c));
            c.check(used(c) == 3, "the pick added outside the game is on the list but not used: " + used(c) + " of 3 blocks");
        }
    }
}
