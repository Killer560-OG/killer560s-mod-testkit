package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.fabricmc.fabric.impl.command.client.ClientCommandInternals;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * custom-open-command (menu session, `200-menu-session:,1213-menu-cmdprefix-opencommand`): the Custom Open Command opens
 * the menu and runs mod commands (also with its symbol, or the Alternate Prefix) and none of those lines reach the server.
 */
final class CmdPrefixOpen1213Cases {

    private static final String CFG = "commandprefix.CommandPrefixConfig";
    private static final String FEATURE = "commandprefix.CommandPrefixFeature";
    private static final String OWN = "killer560smod-open ";

    private CmdPrefixOpen1213Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1213-menu-cmdprefix-opencommand", CmdPrefixOpen1213Cases::run);
    }

    private static Object cfg(Session c, String method, Object... args) {
        return c.onClient(mc -> Mod.call(Mod.cfg(CFG), method, args));
    }

    /** Types {@code line} into a chat screen and presses it through; the screen afterwards (its title box included). */
    private static String say(Session c, String line) {
        c.ctx().runOnClient(mc -> {
            ChatScreen chat = new ChatScreen("", false);
            McCompat.setScreen(mc, chat);
            chat.handleChatInput(line, false);
        });
        c.ctx().waitTicks(4);
        String seen = c.onClient(mc -> {
            if (McCompat.screen(mc) == null) {
                return "none";
            }
            StringBuilder out = new StringBuilder(McCompat.screen(mc).getClass().getSimpleName());
            for (Object w : McCompat.screen(mc).children()) {
                if (w instanceof EditBox box && !(McCompat.screen(mc) instanceof ChatScreen) && !box.getValue().isEmpty()) {
                    out.append('|').append(box.getValue());
                }
            }
            return out.toString();
        });
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        c.ctx().waitTicks(2);
        return seen;
    }

    private static List<String> wire() {
        return WireCapture.snapshot().stream().map(WireCapture.Sent::text).filter(t -> !t.equals("-") && !t.equals("cmd:pl")).toList();   // /pl is the Leap Order screen asking for the party
    }

    private static void expect(Session c, String line, String screen) {
        String got = say(c, line);
        c.check(got.startsWith(screen), "'" + line + "' gave " + got + ", wanted " + screen);
    }

    /** Every mod command and subcommand on the live dispatcher resolves through the hook's own lookup. */
    private static int walk(Session c) {
        return c.onClient(mc -> {
            List<String> bad = new ArrayList<>();
            int n = 0;
            for (CommandNode<?> root : ClientCommandInternals.getActiveDispatcher().getRoot().getChildren()) {
                String cls = (String) Mod.staticCall("gui.SearchCommands", "handlerClass", root);
                if (cls == null || !cls.startsWith("com.killer560.")) {
                    continue;
                }
                List<String> lines = new ArrayList<>(List.of(root.getName()));
                for (CommandNode<?> child : root.getChildren()) {
                    if (child instanceof LiteralCommandNode<?>) {
                        lines.add(root.getName() + " " + child.getName());
                    }
                }
                for (String line : lines) {
                    n++;
                    // Symbol / Alternate Prefix form: the command itself.
                    Object plain = Mod.staticCall(FEATURE, "commandFor", line, false, false);
                    // After the open command: a /killer560 subcommand of the same name wins.
                    Object after = Mod.staticCall(FEATURE, "commandFor", line, true, false);
                    if (!Objects.equals(plain, line) || !(Objects.equals(after, line) || Objects.equals(after, OWN + line))) {
                        bad.add(line + " -> " + plain + " / " + after);
                    }
                }
                if (root.getName().equals("killer560")) {
                    for (CommandNode<?> child : root.getChildren()) {
                        n++;
                        Object after = Mod.staticCall(FEATURE, "commandFor", child.getName() + " a b", true, false);
                        Object plain = Mod.staticCall(FEATURE, "commandFor", child.getName(), false, false);
                        if (!Objects.equals(after, OWN + child.getName() + " a b") || plain == null) {
                            bad.add("sub " + child.getName() + " -> " + plain + " / " + after);
                        }
                    }
                }
            }
            if (!bad.isEmpty() || n < 20) {
                throw new AssertionError(n + " mod command lines, unresolved: " + bad);
            }
            return n;
        });
    }

    static void run(Session c) throws Exception {
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-commandprefix.json"));
        byte[] saved = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            // A saved typed character becomes the open command; a preset stays a prefix.
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"altEnabled\": true, \"altChar\": \"~\"}");
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            c.check(cfg(c, "openCommand").equals("~killer560") && (Boolean) cfg(c, "isOpenOn") && !(Boolean) cfg(c, "isAltOn")
                    && cfg(c, "altChar").equals("."), "migrated to " + cfg(c, "openCommand") + " / " + cfg(c, "altChar"));
            Files.delete(file);
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            c.check(!(Boolean) cfg(c, "isOpenOn"), "Custom Open Command is not off by default");
            for (String bad : new String[]{"", "  ", "...", "hi", "GG", "/killer560", "/bugreport", "/help"}) {
                c.check(cfg(c, "setOpenCommand", bad) != null, "'" + bad + "' was accepted");
            }

            WireCapture.describe = p -> p instanceof ServerboundChatPacket m ? "chat:" + m.message()
                    : p instanceof ServerboundChatCommandPacket m ? "cmd:" + m.command()
                    : p instanceof ServerboundChatCommandSignedPacket m ? "cmd:" + m.command() : "-";
            WireCapture.start();
            c.check(cfg(c, "setOpenCommand", " .hi ") == null, ".hi was refused");
            cfg(c, "setOpenOn", true);
            // No name switch on: the custom text does not depend on them.
            cfg(c, "setNameOn", "killer560", false);
            expect(c, ".hi", "ModScreen");
            expect(c, " .HI ", "ModScreen");
            expect(c, ".hi leaporder", "LeapOrderScreen");
            expect(c, ".hi bugreport The Note here", "BugReportScreen|The Note here");
            expect(c, ".bugreport Second note", "BugReportScreen|Second note");
            expect(c, ".leaporder", "LeapOrderScreen");
            cfg(c, "setNameOn", "killer560", true);
            c.check(cfg(c, "setOpenCommand", ".killer560") == null, ".killer560 was refused");
            expect(c, ".killer560", "ModScreen");
            expect(c, ".killer560 bugreport Third", "BugReportScreen|Third");
            expect(c, ".bugreport", "BugReportScreen");
            c.check(cfg(c, "setOpenCommand", "/menu") == null, "/menu was refused");
            expect(c, "/menu", "ModScreen");
            expect(c, "/Menu bugreport Fourth", "BugReportScreen|Fourth");
            expect(c, "/leaporder", "LeapOrderScreen");
            c.check(cfg(c, "setOpenCommand", "zzmenu") == null, "zzmenu was refused");
            expect(c, "zzmenu", "ModScreen");
            expect(c, "zzmenu leaporder", "LeapOrderScreen");
            cfg(c, "setOpenOn", false);
            cfg(c, "setAltOn", true);
            cfg(c, "setAltChar", "!");
            expect(c, "!bugreport Fifth", "BugReportScreen|Fifth");
            expect(c, "!killer560 leaporder", "LeapOrderScreen");
            c.check(wire().isEmpty(), "a mod line reached the server: " + wire());
            int walked = walk(c);

            // Ordinary chat and real commands still go out.
            cfg(c, "setOpenOn", true);
            cfg(c, "setOpenCommand", ".hi");
            List<String> chat = List.of(".hello there", ". lol", ".hix", "hello .hi", "zzmenu", "...", "!nothing here");
            for (String line : chat) {
                expect(c, line, "ChatScreen"); // say() does not close the chat it typed in; a sent line leaves it up
            }
            expect(c, "/help", "ChatScreen");
            cfg(c, "setOpenOn", false);
            expect(c, ".hi", "ChatScreen");
            List<String> want = new ArrayList<>(chat.stream().map(l -> "chat:" + l).toList());
            want.add("cmd:help");
            want.add("chat:.hi");
            c.check(wire().equals(want), "wire " + wire() + ", wanted " + want);
            WireCapture.stop();

            cfg(c, "setOpenOn", true);
            cfg(c, "save");
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            c.check((Boolean) cfg(c, "isOpenOn") && cfg(c, "openCommand").equals(".hi"), "lost after save and load");
            c.note("opencommand: " + walked + " mod command lines resolve; custom, symbol, / and prefix forms ran and sent "
                    + "nothing; " + want.size() + " other lines went out");
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            if (saved == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, saved);
            }
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        }
    }
}
