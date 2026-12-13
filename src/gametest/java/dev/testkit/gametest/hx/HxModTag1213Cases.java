package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.gametest.TestEnemy;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import java.util.List;
import java.util.UUID;
import static dev.testkit.gametest.hx.HxKit.*;

/**
 * modtag-1213 (killer560, 2026-12-13: "I am not seeing my friends mod user tag either in tab or above their head and they
 * cannot see mine either"). Mod Tag learned who uses the mod only from the main relay socket, which ran only for Mod Chat,
 * party data or Song Tag, in whatever room Mod Chat picked; two friends in one party whose party-room hashes differed, or
 * one of them with Mod Chat off, never met. Both cases fail on origin 24960c6a7.
 * <ul>
 *   <li>1213-hx-modtag-alone: Mod Chat, Song Tag and party data all off, Mod Tag on: the relay goes to the lobby room,
 *       sends the hello, and a mod user there gets the K over his head and in his tab row.</li>
 *   <li>1213-hx-modtag-party-lobby: his setup (Mod Chat on in Party mode, partied): the main socket sits in the party room
 *       and the lobby link still joins the lobby room for Mod Tag, sends a hello, and a mod user seen only there is
 *       tagged; Show Me off re-sends the hello there.</li>
 * </ul>
 */
final class HxModTag1213Cases {
    private HxModTag1213Cases() { }

    private static final String MUC = "modusers.ModUserConfig";
    private static final String TAGC = "spotify.SongShareConfig";
    private static final String MCC = "modchat.ModChatConfig";
    private static final String PT = "leapmenu.PartyTracker";

    static void register(Session s) {
        s.test("1213-hx-modtag-alone", HxModTag1213Cases::alone);
        s.test("1213-hx-modtag-party-lobby", HxModTag1213Cases::partyLobby);
    }

    private static Settings base(Session c, boolean modChat) {
        return HxSpotifyDocCases.noData(new Settings(c)).with(MCC, "Enabled", modChat)
                .with(MCC, "RoomMode", Mod.enumValue("relay.RelayRoom$Mode", "PARTY"))
                .with(TAGC, "ShareSong", false).with(TAGC, "ShowOthers", false)
                .with(MUC, "SeeOthers", true).with(MUC, "Share", true).with(MUC, "ShareAs", "legit")
                .with("supporters.SupportersConfig", "ShowSupporterNames", false)
                .with("namechanger.NameChangerConfig", "RandomizeOthers", false)
                .with("namechanger.NameChangerConfig", "Enabled", false)
                .custom(() -> {
                    Mod.setField("relay.HypixelLocation", "lastLevel", Minecraft.getInstance().level);
                    Mod.setField("relay.HypixelLocation", "serverId", "mini1213MT");
                }, () -> Mod.setField("relay.HypixelLocation", "serverId", null));
    }

    private static String tagOf(Session c, String name) {
        return c.onClient(mc -> {
            for (Player p : mc.level.players()) {
                if (p.getGameProfile().name().equals(name)) {
                    Component tag = mc.getEntityRenderDispatcher().extractEntity(p, 1f).nameTag;
                    return tag == null ? null : tag.getString();
                }
            }
            return "(not in the world)";
        });
    }

    private static String tabOf(Session c, UUID id) {
        return c.onClient(mc -> {
            PlayerInfo info = mc.getConnection().getPlayerInfo(id);
            return info == null ? "(no tab row)" : HxCosmeticNameCases.nameForDisplay(mc, info).getString();
        });
    }

    private static UUID uuidOf(Session c, String name) {
        return c.onClient(mc -> {
            for (Player p : mc.level.players()) {
                if (p.getGameProfile().name().equals(name)) {
                    return p.getUUID();
                }
            }
            return null;
        });
    }

    private static List<JsonObject> hellos(FakeRelay relay) {
        return relay.sent().stream().filter(p -> p.has("type") && "hello".equals(p.get("type").getAsString())).toList();
    }

    /** The K shows over {@code name}'s head and in his tab row. */
    private static void tagged(Session c, String name, UUID id, String where) {
        c.ctx().waitTicks(3);
        String tag = tagOf(c, name);
        String tab = tabOf(c, id);
        c.note(where + ": name tag '" + tag + "', tab row '" + tab + "', mod users "
                + c.onClient(mc -> String.valueOf(Mod.staticCall("modusers.ModUsers", "names"))));
        c.check(tag != null && tag.startsWith("K "), where + ": no K over " + name + "'s head: '" + tag + "'");
        c.check(tab.startsWith("K "), where + ": no K in " + name + "'s tab row: '" + tab + "'");
    }

    private static void alone(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        double[] at = c.scenario().playerPosition();
        HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        HxCosmeticNameCases.look(c, 0f, -12f);
        TestEnemy bot = TestEnemy.named("Mt", "N").at(at[0], at[1], at[2] + 5).frozen(true).spawn(c.ctx(), c.server());
        String botName = bot.name();
        FakeRelay relay = null;
        try (Settings s = base(c, false)) {
            c.waitUntil("the bot in the client world", mc -> mc.level.players().stream().anyMatch(p -> p.getGameProfile().name().equals(botName)), 100);
            UUID id = uuidOf(c, botName);
            c.check(id != null, "the bot is not in the world (premise)");
            String self = c.onClient(mc -> mc.player.getGameProfile().name());
            c.waitUntil("the relay wants the lobby room with only Mod Tag on", mc -> FakeRelay.wantedRoom().startsWith("lobby:"), 120);
            relay = FakeRelay.install(List.of(self, botName));
            FakeRelay r = relay;
            c.waitUntil("a hello into the lobby room", mc -> !hellos(r).isEmpty(), 60);
            JsonObject hello = hellos(relay).get(0);
            c.note("Mod Tag alone: room '" + relay.room() + "', hello " + hello);
            c.check(hello.get("share").getAsBoolean() && "legit".equals(hello.get("shareAs").getAsString()),
                    "the hello does not show this player: " + hello);
            c.check(relay.sent().stream().noneMatch(p -> "chat".equals(p.has("type") ? p.get("type").getAsString() : "")),
                    "Mod Chat is off but a chat line went out");
            String before = tagOf(c, botName);
            c.check(before == null || !before.startsWith("K "), "the bot carries a K before it showed: '" + before + "'");
            relay.presence("mod", botName, "legit");
            tagged(c, botName, id, "Mod Tag alone");
        } finally {
            if (relay != null) {
                relay.close();
            }
            c.onClient(mc -> Mod.staticCall("modusers.ModUsers", "onWelcome", (Object) null));
            bot.remove();
        }
        c.ctx().waitTicks(30);
    }

    private static void partyLobby(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        double[] at = c.scenario().playerPosition();
        HxCosmeticNameCases.camera(c, CameraType.FIRST_PERSON);
        HxCosmeticNameCases.look(c, 0f, -12f);
        HxCosmeticNameCases.clearChat(c);
        TestEnemy mate = TestEnemy.named("Mp", "N").at(at[0] + 8, at[1], at[2] - 8).frozen(true).spawn(c.ctx(), c.server());
        TestEnemy friend = TestEnemy.named("Mf", "N").at(at[0], at[1], at[2] + 5).frozen(true).spawn(c.ctx(), c.server());
        String mateName = mate.name();
        String friendName = friend.name();
        FakeRelay party = null;
        FakeRelay lobby = null;
        try (Settings s = base(c, true)) {
            c.waitUntil("the friend in the client world", mc -> mc.level.players().stream().anyMatch(p -> p.getGameProfile().name().equals(friendName)), 100);
            UUID friendId = uuidOf(c, friendName);
            c.check(friendId != null, "the friend is not in the world (premise)");
            String self = c.onClient(mc -> mc.player.getGameProfile().name());
            c.hx().chat("§eYou have joined §b[MVP§c+§b] " + mateName + "'s §eparty!");
            c.waitUntil("PartyTracker lists the mate", mc -> ((List<?>) Mod.staticCall(PT, "teammates")).contains(mateName), 60);
            c.waitUntil("the party room wanted", mc -> FakeRelay.wantedRoom().startsWith("party:"), 120);
            party = FakeRelay.install(List.of(self, mateName));
            c.ctx().waitTicks(50); // past the next room check (every 40 ticks)
            String tapRoom = c.onClient(mc -> FakeRelay.wantedTapRoom());
            c.note("partied, Mod Chat in Party mode: main room '" + party.room() + "', lobby link wants '" + tapRoom + "'");
            c.check(tapRoom.startsWith("lobby:"), "partied with Mod Chat in Party mode, Mod Tag keeps no lobby room: '" + tapRoom
                    + "', so a mod user whose party room differs is never seen");
            lobby = FakeRelay.installTap(List.of(self, friendName));
            FakeRelay tap = lobby;
            c.waitUntil("a hello into the lobby room", mc -> !hellos(tap).isEmpty(), 60);
            c.check(hellos(tap).get(0).get("share").getAsBoolean(), "the lobby hello does not show this player: " + hellos(tap).get(0));

            // The friend shows only in the lobby room (his party room hash differs): still tagged.
            tap.presence("mod", friendName, "cheat");
            tagged(c, friendName, friendId, "friend seen in the lobby room only");

            // Show Me off: the lobby room hears it too.
            int before = hellos(tap).size();
            c.onClient(mc -> {
                Mod.set(MUC, "setShare", false);
                Mod.staticCall("modusers.ModUsers", "announce");
                return null;
            });
            c.waitUntil("a second hello into the lobby room", mc -> hellos(tap).size() > before, 60);
            JsonObject off = hellos(tap).get(hellos(tap).size() - 1);
            c.check(!off.get("share").getAsBoolean(), "Show Me off still shows in the lobby room: " + off);

            // He leaves the lobby room: the tag goes.
            tap.presence("leave", friendName, null);
            c.ctx().waitTicks(3);
            String gone = tagOf(c, friendName);
            c.check(gone == null || !gone.startsWith("K "), "the friend left the lobby room but keeps the K: '" + gone + "'");
        } finally {
            if (lobby != null) {
                lobby.close();
            }
            if (party != null) {
                party.close();
            }
            c.onClient(mc -> {
                Mod.staticCall("modusers.ModUsers", "onWelcome", (Object) null);
                Mod.staticCall(PT, "clearParty");
                return null;
            });
            mate.remove();
            friend.remove();
        }
        c.ctx().waitTicks(30);
    }
}
