package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.testkit.gametest.hx.HxCover1225Cases.*;
import static dev.testkit.gametest.hx.HxKit.*;

/** 1225-hx-breakeraura-deleted-default: picks saved before there were config files are copied into default.json once; deleted, it stays deleted. */
final class HxBreakerDefault1225Cases {

    private HxBreakerDefault1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-breakeraura-deleted-default", HxBreakerDefault1225Cases::breakerDeletedDefault);
    }

    private static void breakerDeletedDefault(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("Breaker Aura is a cheat feature");
            return;
        }
        try (Folder folder = new Folder(c)) {
            Path def = folder.dir.resolve("default.json");
            folder.gone();
            folder.oldPicks(List.of("1,60,1", "2,60,2"));
            run(c, () -> Mod.set(EXTRAS, "setBreakerAuraConfigFile", "default.json"));
            say(c, "/breakeraura reload", "Reloaded 2 picked blocks from default.json.");
            c.check(Files.exists(def), "the old saved picks made no default.json");
            say(c, "/breakeraura config new cov1225d", "Created and using cov1225d.json.");
            say(c, "/breakeraura config delete default", "Deleted default.json.");
            c.check(!Files.exists(def), "the deleted file is still there");
            say(c, "/breakeraura reload", "Reloaded 0 picked blocks from cov1225d.json.");
            c.check(!Files.exists(def), "the deleted default.json came back at the next load");
        }
    }
}
