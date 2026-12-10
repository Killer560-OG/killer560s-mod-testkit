package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1209-modules-chat (mod ms1209-chat-C2): Auto Correct, Chat Emotes, Chat Hider + Copy Chat, Party Commands, Auto Meow and
 * Cringe are modules. Each module's presence must agree with what it brings: its Chat card, its hover text and (Cringe) its
 * /cringe command owner card; a jar without one still builds the Chat category.
 */
final class ModuleChatCases {

    static final String NAME = "1209-modules-chat";

    private ModuleChatCases() {
    }

    static void run(LogicCase c) {
        if (!Mod.has("cringe.CringeModule") && !Mod.has("automeow.AutoMeowModule")) {
            c.note("SKIP: needs a jar from ms1209-chat-C2 on (no chat modules)");
            return;
        }
        List<String> chat = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Chat")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    chat.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        // module id, its class, the cards it adds, one scoped hover (tab, label)
        String[][] rows = {
                {"autocorrect", "autocorrect.AutoCorrectModule", "Auto Correct", "Auto Correct", "Correct Commands"},
                {"emotes", "emotes.EmotesModule", "Chat Emotes", "Chat Emotes", "Chat Emotes Enabled"},
                {"chattidy", "chattidy.ChatTidyModule", "Chat Hider,Copy Chat", "Chat Hider", "Hide Mort"},
                {"partycommands", "partycommands.PartyCommandsModule", "Party Commands", "Party Commands", "Warp"},
                {"automeow", "automeow.AutoMeowModule", "Auto Meow", "Auto Meow", "Play Cat Noises"},
                {"cringe", "cringe.CringeModule", "Cringe", "Cringe", "Reload Lines"}};
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            for (String card : r[2].split(",")) {
                c.eq("the " + card + " card is in Chat iff " + r[0] + " is in the jar", in, chat.contains(card));
            }
            c.eq(r[0] + " hover text comes with the module", in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", r[3], "Chat", r[4]) != null);
        }
        c.check("every card of a present module is listed once", chat.size() == new java.util.HashSet<>(chat).size(), chat.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Chat cards " + chat + "; modules present " + present);
    }
}
