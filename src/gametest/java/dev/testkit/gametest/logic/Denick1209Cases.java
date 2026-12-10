package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.network.chat.Component;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * denick-1209 (the Denicker card): a nicked profile is flagged and a normal one never is; the party list read from
 * simulated chat lines names the real player; a lookup that gives the nick's skin hash resolves a nick among several;
 * conflicting signals say nothing; two agreeing signals read "very likely".
 * <ul>
 *   <li>1209-logic-denick-detect: Mojang says the nick's UUID has no account (nicked) and the real player's matches; one
 *       "Nicked player detected" line, none for the real player, and a real party member is never flagged.</li>
 *   <li>1209-logic-denick-party: the party list from chat lines (the tab never feeds it) and one missing name gives a
 *       "probably" guess; the dungeon class agreeing makes it "very likely".</li>
 *   <li>1209-logic-denick-skin: two nicks, two missing members; each nick's skin hash picks its member.</li>
 *   <li>1209-logic-denick-conflict: a skin that points to one member and a party that points to another says nothing.</li>
 * </ul>
 */
final class Denick1209Cases {
    private static final String F = "denicker.DenickerFeature";
    private static final String L = "denicker.DenickLogic";
    private static final String PT = "leapmenu.PartyTracker";

    private Denick1209Cases() {
    }

    private static UUID v4(int n) {
        return new UUID(0x1000000000004000L | ((long) n << 16), 0x8000000000000000L | n);
    }

    private static Object observed(UUID id, String name, String textures, String cls) throws Exception {
        Constructor<?> k = Mod.cls(F + "$Observed").getDeclaredConstructors()[0];
        return k.newInstance(id, name, textures, cls);
    }

    private static String textures(String hash) {
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /** Mojang's answer per UUID (true = the shown name is the account's), and a skin per name. */
    private static void fakes(List<String> lines, Map<UUID, Boolean> real, Map<String, String> skins) {
        Mod.setField(F, "sink", (Consumer<String>) lines::add);
        Class<?> check = Mod.cls(F + "$Check");
        Mod.setField(F, "check", Proxy.newProxyInstance(check.getClassLoader(), new Class<?>[]{check}, (p, m, a) -> {
            @SuppressWarnings("unchecked") Consumer<Boolean> done = (Consumer<Boolean>) a[2];
            done.accept(real.get((UUID) a[0]));
            return null;
        }));
        Mod.setField(F, "texturesLookup", (BiConsumer<String, Consumer<String>>) (name, done) -> {
            String hash = skins.get(name);
            if (hash != null) done.accept(textures(hash));
        });
    }

    private static void scan(List<Object> players, List<String> party, Function<String, String> classOf) {
        Mod.staticCall(F, "scan", players, party, "Me", classOf);
    }

    private static long count(List<String> lines, String start) {
        return lines.stream().filter(l -> l.startsWith(start)).count();
    }

    static void detect(LogicCase c) throws Exception {
        Mod.staticCall(F, "resetForTest");
        List<String> lines = new ArrayList<>();
        UUID real = v4(1), nick = v4(2);
        fakes(lines, Map.of(real, true, nick, false), Map.of());
        List<Object> players = List.of(observed(real, "RealOne", null, null), observed(nick, "Quasar", null, null));
        scan(players, List.of("Me", "RealOne"), n -> null);
        scan(players, List.of("Me", "RealOne"), n -> null);
        c.check("the nick is flagged", Boolean.TRUE.equals(Mod.staticCall(F, "nickedFor", "Quasar")), "" + Mod.staticCall(F, "nickedFor", "Quasar"));
        c.check("the real party member is never flagged", Boolean.FALSE.equals(Mod.staticCall(F, "nickedFor", "RealOne")), "" + Mod.staticCall(F, "nickedFor", "RealOne"));
        c.check("one detected line for the nick, said once over two passes", count(lines, "Nicked player detected: Quasar") == 1, "" + lines);
        c.check("none for the real player", count(lines, "Nicked player detected: RealOne") == 0, "" + lines);
        c.check("no real name is guessed with nobody missing from the party", count(lines, "Quasar is ") == 0, "" + lines);
        Mod.staticCall(F, "resetForTest");
        lines.clear();
        scan(List.of(observed(real, "RealOne", null, null)), List.of("Me", "RealOne", "Away"), n -> null);
        c.check("a real player with a member missing says nothing at all", lines.isEmpty(), "" + lines);
    }

    static void party(LogicCase c) throws Exception {
        Mod.staticCall(PT, "clearParty");
        for (String line : new String[]{"Party Members (3)", "Party Leader: [MVP+] Me ●", "Party Members: [VIP] RealOne ● [MVP] TrueIgn ●"}) {
            Mod.staticCall(PT, "feed", Component.literal(line));
        }
        @SuppressWarnings("unchecked") List<String> names = (List<String>) Mod.staticCall(PT, "chatNames");
        c.check("the party list from chat names all three", names.containsAll(List.of("Me", "RealOne", "TrueIgn")), "" + names);
        Mod.staticCall(F, "resetForTest");
        List<String> lines = new ArrayList<>();
        UUID real = v4(1), nick = v4(2);
        fakes(lines, Map.of(real, true, nick, false), Map.of());
        List<Object> players = List.of(observed(real, "RealOne", null, null), observed(nick, "Quasar", null, "HEALER"));
        scan(players, names, n -> null);
        c.check("party list alone: probably", lines.contains("Quasar is probably TrueIgn (party list)"), "" + lines);
        Mod.staticCall(F, "resetForTest");
        lines.clear();
        scan(players, names, n -> "TrueIgn".equals(n) ? "HEALER" : null);
        c.check("party list and class agreeing: very likely", lines.contains("Quasar is very likely TrueIgn (party list + class)"), "" + lines);
        Mod.staticCall(F, "resetForTest");
        lines.clear();
        scan(players, names, n -> "TrueIgn".equals(n) ? "MAGE" : null);
        c.check("a different class says nothing", count(lines, "Quasar is ") == 0, "" + lines);
        Mod.staticCall(PT, "clearParty");
        c.check("a party left clears the names", ((List<?>) Mod.staticCall(PT, "chatNames")).isEmpty(), "");
    }

    static void skin(LogicCase c) throws Exception {
        Mod.staticCall(F, "resetForTest");
        List<String> lines = new ArrayList<>();
        UUID n1 = v4(3), n2 = v4(4);
        fakes(lines, Map.of(n1, false, n2, false), Map.of("Alpha", "aaaa1111", "Beta", "bbbb2222"));
        List<Object> players = List.of(observed(n1, "Nova", textures("bbbb2222"), null), observed(n2, "Pulsar", textures("aaaa1111"), null));
        List<String> party = List.of("Me", "Alpha", "Beta");
        scan(players, party, n -> null);
        scan(players, party, n -> null);
        c.check("Nova wears Beta's skin", lines.contains("Nova is probably Beta (skin match)"), "" + lines);
        c.check("Pulsar wears Alpha's skin", lines.contains("Pulsar is probably Alpha (skin match)"), "" + lines);
        c.check("the skin hash reads from a textures value", "abc123".equals(Mod.staticCall(L, "skinHash", textures("abc123"))) && Mod.staticCall(L, "skinHash", "!!") == null, "");
    }

    static void conflict(LogicCase c) throws Exception {
        Mod.staticCall(F, "resetForTest");
        List<String> lines = new ArrayList<>();
        UUID n1 = v4(5), n2 = v4(6);
        fakes(lines, Map.of(n1, false, n2, false), Map.of("Alpha", "aaaa1111", "Beta", "bbbb2222"));
        List<Object> one = List.of(observed(n1, "Nova", textures("aaaa1111"), null));
        scan(one, List.of("Me", "Alpha", "Beta"), n -> null);
        c.check("a skin match among two missing members: probably, by the skin", lines.contains("Nova is probably Alpha (skin match)"), "" + lines);
        Mod.staticCall(F, "resetForTest");
        lines.clear();
        scan(one, List.of("Me", "Alpha"), n -> null);
        c.check("the skin and the party list agree: very likely", lines.contains("Nova is very likely Alpha (party list + skin match)"), "" + lines);
        Mod.staticCall(F, "resetForTest");
        lines.clear();
        List<Object> two = List.of(observed(n1, "Nova", textures("aaaa1111"), "HEALER"), observed(n2, "Pulsar", null, "MAGE"));
        Function<String, String> classes = n -> "Alpha".equals(n) ? "MAGE" : "Beta".equals(n) ? "HEALER" : null;
        scan(two, List.of("Me", "Alpha", "Beta"), classes);
        c.check("skin says Alpha, class pairing says Beta: no guess for Nova", count(lines, "Nova is ") == 0, "" + lines);
        Mod.staticCall(F, "resetForTest");
    }
}
