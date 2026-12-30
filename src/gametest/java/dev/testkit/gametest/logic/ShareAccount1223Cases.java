package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Share To Website and the in-game account switcher (boardtimes-account-1223). The relay credits whoever's token an upload
 * carries, so what waits for it goes out only while the account that played it is signed in. Each account has a token of its
 * own here, and every step asserts what the stub relay received under it.
 * <pre>
 * 1223-logic-boardtimes-account      board times that did not get through: never under the second account's token, sent under
 *                                    their own once the first account is back; the second account's run still uploads
 * 1223-logic-sharesite-account       the same for the run upload, and a kept terminal solve goes with its own account's run
 * 1223-logic-sharesite-delete-account a delete the relay never confirmed deletes the account that asked for it, not the one
 *                                    signed in at the retry; a config file from before that names nobody still deletes
 * </pre>
 */
final class ShareAccount1223Cases {

    private static final String SITE = ShareSiteCases.FEATURE;
    private static final String BOARDS = "sharesite.BoardTimes";
    private static final String NET = "killer560.net.sharesite-relay";
    private static final String ONE = "testkit-first-token";
    private static final String TWO = "testkit-second-token";

    private ShareAccount1223Cases() {
    }

    private interface Steps {
        void run(ShareSiteCases.Stub stub, User first, User second) throws Exception;
    }

    static void boardTimes(LogicCase c) throws Exception {
        withStub((stub, first, second) -> {
            relay(DiscordLinkCases.deadUrl());
            ModBoardsCases.run("F7", 400_000L, 5, true, "Terminals", 30_000L);
            c.check("the relay out of reach: f7 and p3 wait", waitFor(() -> idle() && boardsWaiting().size() == 2), "waiting " + boardsWaiting());

            signIn(second, TWO);
            relay(stub.url());
            join();
            ModBoardsCases.run("F7", 450_000L, 5, true);
            c.check("the second account's own time goes out under its token", waitFor(() -> stub.got(TWO, "\"ms\":450000", "\"cat\":\"f7\"")), stub.all());
            quiet();
            c.check("the first account's times stay off the second one's", !stub.got(TWO, "\"ms\":400000") && !stub.got(TWO, "\"ms\":30000"), stub.all());

            signIn(first, ONE);
            join();
            c.check("back on the first account they go out under its own", waitFor(() -> stub.got(ONE, "\"ms\":400000", "\"cat\":\"f7\"")
                    && stub.got(ONE, "\"ms\":30000", "\"cat\":\"p3\"")), stub.all());
            quiet();
            c.eq("nothing waits", 0, boardsWaiting().size());
        });
    }

    static void runs(LogicCase c) throws Exception {
        withStub((stub, first, second) -> {
            relay(DiscordLinkCases.deadUrl());
            solve("Panes");
            ModBoardsCases.run("F7", 400_000L, 5, true);
            c.check("the relay out of reach: the run waits with its solve", waitFor(() -> idle() && runsWaiting().contains("400000") && runsWaiting().contains("Panes")),
                    runsWaiting());
            solve("Rubix"); // of a run that never finished

            signIn(second, TWO);
            relay(stub.url());
            join();
            solve("Numbers");
            ModBoardsCases.run("F7", 450_000L, 5, true);
            c.check("the second account's run goes out under its token with its own solve",
                    waitFor(() -> stub.got(TWO, "\"batch\"", "\"ms\":450000", "Numbers")), stub.all());
            quiet();
            c.check("nothing of the first account does", !stub.got(TWO, "\"ms\":400000") && !stub.got(TWO, "Panes") && !stub.got(TWO, "Rubix"), stub.all());

            signIn(first, ONE);
            ModBoardsCases.run("F7", 410_000L, 5, true);
            c.check("back on the first account its waiting run goes out under its own", waitFor(() -> stub.got(ONE, "\"batch\"", "\"ms\":400000", "Panes")), stub.all());
            c.check("and the kept solve with its next run", waitFor(() -> stub.got(ONE, "\"batch\"", "\"ms\":410000", "Rubix")), stub.all());
        });
    }

    static void delete(LogicCase c) throws Exception {
        withStub((stub, first, second) -> {
            relay(DiscordLinkCases.deadUrl());
            ShareSiteCases.ctx.runOnClient(mc -> Mod.staticCall(SITE, "setEnabled", false));
            c.check("the relay out of reach: the delete waits", waitFor(() -> idle() && ShareSiteCases.pendingDelete()));
            Mod.staticCall(ShareSiteCases.CONFIG, "load"); // a restart in between

            signIn(second, TWO);
            relay(stub.url());
            join();
            quiet();
            c.check("the second account's stats are not deleted", !stub.got(TWO, "DELETE"), stub.all());

            signIn(first, ONE);
            c.check("the first account's delete still waits after a restart", ShareSiteCases.pendingDelete());
            join();
            c.check("and goes out under its own token", waitFor(() -> stub.got(ONE, "DELETE /site/stats") && !ShareSiteCases.pendingDelete()), stub.all());

            // The relay thread clears the delete before it saves; this waits for its lock, or its save lands on the old file.
            Mod.staticCall(SITE, "sentForTest");

            JsonObject old = JsonParser.parseString("{\"enabled\":false,\"pendingDelete\":true,\"noticeShown\":true}").getAsJsonObject();
            Files.writeString(ShareSiteCases.file(), old.toString());
            Mod.staticCall(ShareSiteCases.CONFIG, "load");
            stub.lines.clear();
            join();
            c.check("a waiting delete in an older file goes to the signed-in account", waitFor(() -> stub.got(ONE, "DELETE /site/stats") && !ShareSiteCases.pendingDelete()),
                    stub.all());
        });
    }

    // ---- the switch and the relay --------------------------------------------------------------------------------------

    /** Sharing on for two accounts, the first signed in; both and the config are put back after. */
    private static void withStub(Steps steps) throws Exception {
        User first = ShareSiteCases.ctx.computeOnClient(Minecraft::getUser);
        User second = new User("TkBravo", UUID.fromString("b2b2b2b2-0000-4000-8000-000000001223"), "0", Optional.empty(), Optional.empty());
        byte[] saved = Files.exists(ShareSiteCases.file()) ? Files.readAllBytes(ShareSiteCases.file()) : null;
        try (ShareSiteCases.Stub stub = new ShareSiteCases.Stub()) {
            ModBoardsCases.begin(stub);
            try {
                signIn(first, ONE);
                stub.lines.clear();
                steps.run(stub, first, second);
            } finally {
                relay(stub.url());
                signIn(first, ShareSiteCases.TOKEN);
                ModBoardsCases.end();
                waitFor(() -> idle() && !ShareSiteCases.pendingDelete());
            }
        } finally {
            if (saved != null) Files.write(ShareSiteCases.file(), saved);
            else Files.deleteIfExists(ShareSiteCases.file());
            Mod.staticCall(ShareSiteCases.CONFIG, "load");
        }
    }

    /** What the account switcher does as far as the relay and the records go: another signed-in user with another token. */
    private static void signIn(User user, String token) {
        ShareSiteCases.ctx.runOnClient(mc -> {
            try {
                Field f = Minecraft.class.getDeclaredField("user");
                f.setAccessible(true);
                if (f.get(mc) != user) {
                    f.set(mc, user);
                    Mod.staticCall("shared.SharedRecords", "accountChanged");
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            Mod.staticCall(ShareSiteCases.CALLS, "setTokenForTest", token);
        });
    }

    private static void relay(String url) {
        System.setProperty(NET, url);
    }

    /** The flush of a world join. */
    private static void join() {
        ShareSiteCases.ctx.runOnClient(mc -> Mod.staticCall(SITE, "flush"));
    }

    private static void solve(String terminal) {
        ShareSiteCases.ctx.runOnClient(mc -> Mod.staticCall(SITE, "onTerminalSolved", terminal, 4.25));
    }

    private static boolean idle() {
        return !(Boolean) Mod.field(SITE, "inFlight") && !(Boolean) Mod.field(BOARDS, "inFlight");
    }

    private static List<?> boardsWaiting() {
        return (List<?>) Mod.staticCall(SITE, "boardsPendingForTest");
    }

    private static String runsWaiting() {
        return (String) Mod.staticCall(SITE, "pendingForTest");
    }

    /** No request running, for a second: "never sent" is not just "not yet". */
    private static void quiet() {
        ShareSiteCases.ctx.waitTicks(20);
        waitFor(ShareAccount1223Cases::idle);
        ShareSiteCases.ctx.waitTicks(20);
    }

    private static boolean waitFor(BooleanSupplier ok) {
        return ModBoardsCases.waitFor(ok, 10_000);
    }
}
