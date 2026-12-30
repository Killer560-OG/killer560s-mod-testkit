package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.multiplayer.chat.GuiMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Coverage gaps in client commands and party "!" commands (covgap-commands): each case drives the real typed or
 * party-chat path and asserts what the command did (a command at the server, a config value, a screen, a chat line).
 * <ul>
 *   <li>1206-cov-pc-info-replies: !fps !time !holding !cf !coinflip !8ball !dice !boop !help !location.</li>
 *   <li>1206-cov-pc-leader-commands: !warptransfer !allinvite !invite !kick !k !kickoffline !demote !promote !ptme !pt
 *       !f1 !m3 !t5, with a stranger and !t6 as controls.</li>
 *   <li>1206-cov-pc-downtime: !dt and !undt.</li>
 *   <li>1206-cov-cmd-posmsg, -translate, -bzflip, -bazaarflip, -social, -screens, -reparty.</li>
 * </ul>
 */
final class HxCovCommands1206Cases {

    private static final String PC = "partycommands.PartyCommandsConfig";
    private static final String PCF = "partycommands.PartyCommandsFeature";

    private HxCovCommands1206Cases() {
    }

    static void register(Session s) {
        s.test("1206-cov-pc-info-replies", HxCovCommands1206Cases::infoReplies);
        s.test("1206-cov-pc-leader-commands", HxCovCommands1206Cases::leaderCommands);
        s.test("1206-cov-pc-downtime", HxCovCommands1206Cases::downtime);
        s.test("1206-cov-cmd-posmsg", HxCovCommands1206Cases::posmsg);
        s.test("1206-cov-cmd-translate", HxCovCommands1206Cases::translate);
        s.test("1206-cov-cmd-bzflip", HxCovCommands1206Cases::bzflip);
        s.test("1206-cov-cmd-bazaarflip", HxCovCommands1206Cases::bazaarflip);
        s.test("1206-cov-cmd-social", HxCovCommands1206Cases::social);
        s.test("1206-cov-cmd-screens", HxCovCommands1206Cases::screens);
        s.test("1206-cov-cmd-reparty", HxCovCommands1206Cases::reparty);
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private static void party(Session c, String who, String text) {
        c.hx().chat("§9Party §8> §b[MVP§c+§b] " + who + "§f: " + text);
    }

    /** A guild line: a party line would itself prove membership (the party tracker learns members from party chat). */
    private static void guild(Session c, String who, String text) {
        c.hx().chat("§2Guild > §b[MVP§c+§b] " + who + "§f: " + text);
    }

    /** Party Commands on, the Party and Guild channels on and every named command on, restored on close. */
    private static Settings partyOn(Session c, String... commands) {
        Object cfg = c.onClient(mc -> Mod.cfg(PC));
        Object partyCh = c.onClient(mc -> Mod.enumValue(PC + "$Channel", "PARTY"));
        boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", partyCh));
        Object guildCh = c.onClient(mc -> Mod.enumValue(PC + "$Channel", "GUILD"));
        boolean wasGuild = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", guildCh));
        c.hx().stub(null, "gc");
        Settings set = new Settings(c).with(PC, "Enabled", true)
                .custom(() -> Mod.call(cfg, "setChannelOn", partyCh, true), () -> Mod.call(cfg, "setChannelOn", partyCh, wasCh))
                .custom(() -> Mod.call(cfg, "setChannelOn", guildCh, true), () -> Mod.call(cfg, "setChannelOn", guildCh, wasGuild));
        for (String name : commands) {
            Object cmd = c.onClient(mc -> Mod.enumValue(PC + "$Command", name));
            boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", cmd));
            set.custom(() -> Mod.call(cfg, "setOn", cmd, true), () -> Mod.call(cfg, "setOn", cmd, was));
        }
        return set;
    }

    /** {@code who} says {@code line} in party chat; the next new command starting with {@code prefix} is returned. */
    private static String ask(Session c, String who, String line, String prefix) {
        int before = commandsStarting(c, prefix).size();
        party(c, who, line);
        c.waitUntil(who + "'s " + line + " -> a /" + prefix + "... command at the server",
                mc -> commandsStarting(c, prefix).size() > before, 80);
        List<String> now = commandsStarting(c, prefix);
        // Vanilla kicks a player for spamming when commands come faster than one a second.
        c.ctx().waitTicks(20);
        return now.get(now.size() - 1);
    }

    private static void expect(Session c, String who, String line, String exact) {
        String got = ask(c, who, line, exact);
        c.check(got.equals(exact), line + " sent /" + got + ", expected /" + exact);
    }

    @SuppressWarnings("unchecked")
    private static int chatCount(Session c, String needle) {
        return c.onClient(mc -> {
            int n = 0;
            for (GuiMessage g : (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages")) {
                // Lines carry raw color codes between the words.
                if (net.minecraft.ChatFormatting.stripFormatting(g.content().getString()).contains(needle)) {
                    n++;
                }
            }
            return n;
        });
    }

    /** Types {@code line} and waits for a NEW chat line holding {@code needle}. */
    private static void typeExpectChat(Session c, String line, String needle) {
        int before = chatCount(c, needle);
        type(c, line);
        c.waitUntil(line + " -> a chat line with '" + needle + "'", mc -> chatCount(c, needle) > before, 60);
    }

    /** Types {@code line}, waits for the mod screen {@code simpleName} and closes it. */
    private static void typeExpectScreen(Session c, String line, String simpleName) {
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        // A real Enter press runs inside a client task, so a command's client.execute runs after the chat screen closed.
        c.ctx().runOnClient(mc -> mc.schedule(() -> {
            net.minecraft.client.gui.screens.ChatScreen chat = new net.minecraft.client.gui.screens.ChatScreen("", false);
            McCompat.setScreen(mc, chat);
            chat.handleChatInput(line, true);
            McCompat.setScreen(mc, null);
        }));
        c.waitUntil(line + " -> " + simpleName, mc -> McCompat.screen(mc) != null
                && McCompat.screen(mc).getClass().getSimpleName().equals(simpleName), 40);
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
        c.ctx().waitTicks(2);
    }

    /** True when {@code root} is a client command; a legit jar without it skips, a cheat jar without it fails. */
    private static boolean need(Session c, String root) {
        boolean there = c.onClient(mc -> {
            var d = net.fabricmc.fabric.impl.command.client.ClientCommandInternals.getActiveDispatcher();
            return d != null && d.getRoot().getChild(root) != null;
        });
        if (!there) {
            if (Mod.isCheat()) {
                c.check(false, "/" + root + " is not registered");
            } else {
                c.skipLegit("legit jar: no /" + root);
            }
        }
        return there;
    }

    // ---- party commands ---------------------------------------------------------------------------------------

    private static void infoReplies(Session c) {
        try (Settings set = partyOn(c, "FPS", "TIME", "HOLDING", "COINFLIP", "EIGHT_BALL", "DICE", "BOOP", "HELP", "LOCATION")) {
            dungeon(c);
            String fps = ask(c, "HxMateA", "!fps", "pc Current FPS");
            c.check(fps.matches("pc Current FPS: \\d+"), "!fps -> /" + fps);
            String time = ask(c, "HxMateA", "!time", "pc Current Time");
            c.check(time.matches("pc Current Time: \\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d .+"), "!time -> /" + time);
            String held = c.onClient(mc -> mc.player.getMainHandItem().getHoverName().getString());
            expect(c, "HxMateA", "!holding", "pc Holding: " + held);
            for (String w : new String[]{"!cf", "!coinflip"}) {
                int heads = commandsStarting(c, "pc heads").size();
                int tails = commandsStarting(c, "pc tails").size();
                party(c, "HxMateA", w);
                c.waitUntil(w + " -> /pc heads or /pc tails", mc -> commandsStarting(c, "pc heads").size()
                        + commandsStarting(c, "pc tails").size() > heads + tails, 80);
            }
            String[] answers = (String[]) c.onClient(mc -> Mod.field("partycommands.InfoReplies", "EIGHT_BALL_RESPONSES"));
            int pcBefore = commandsStarting(c, "pc ").size();
            party(c, "HxMateA", "!8ball will it pass");
            c.waitUntil("!8ball -> a /pc reply", mc -> commandsStarting(c, "pc ").size() > pcBefore, 80);
            List<String> pcs = commandsStarting(c, "pc ");
            String ball = pcs.get(pcs.size() - 1).substring(3);
            c.check(List.of(answers).contains(ball), "!8ball answered '" + ball + "', not one of its " + answers.length + " lines");
            int diceBefore = commandsStarting(c, "pc ").size();
            party(c, "HxMateA", "!dice");
            c.waitUntil("!dice -> a /pc reply", mc -> commandsStarting(c, "pc ").size() > diceBefore, 80);
            pcs = commandsStarting(c, "pc ");
            String dice = pcs.get(pcs.size() - 1);
            c.check(dice.matches("pc [1-6]"), "!dice -> /" + dice);
            expect(c, "HxMateA", "!boop HxMateB", "boop HxMateB");
            String help = ask(c, "HxMateA", "!help", "pc Commands: ");
            c.check(help.contains("!fps") || help.contains("fps"), "!help does not list fps: /" + help);
            // A stranger gets no reply at all.
            int all = c.commands().size();
            guild(c, "HxStranger", "!fps");
            c.ctx().waitTicks(30);
            c.check(c.commands().size() == all, "a stranger's !fps was answered: " + c.commands().subList(all, c.commands().size()));
            // The same line from a teammate is answered there, so the silence above is the gate and not a dead channel.
            guild(c, "HxMateA", "!fps");
            c.waitUntil("a teammate's !fps in guild -> /gc", mc -> !commandsStarting(c, "gc Current FPS").isEmpty(), 80);
            // !location reads the tab's Area line; your own party line is answered like anyone's.
            hub(c);
            c.waitUntil("an Area line in the tab", mc -> {
                Object loc = Mod.enumValue(PC + "$Command", "LOCATION");
                return Mod.staticCall("partycommands.InfoReplies", "reply", loc) != null;
            }, 100);
            expect(c, self(c), "!location", "pc Location: Hub");
            c.note("fps, time, holding '" + held + "', cf, coinflip, 8ball '" + ball + "', " + dice + ", boop, help, location answered");
        }
    }

    private static void leaderCommands(Session c) {
        try (Settings set = partyOn(c, "WARP_TRANSFER", "ALL_INVITE", "INVITE", "KICK", "KICK_OFFLINE", "DEMOTE", "PROMOTE",
                "TRANSFER", "QUEUE_INSTANCE").with("creationcooldown.CreationCooldownConfig", "BlockCreation", false)) {
            dungeon(c);
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "knownNotLeader")),
                    "premise: the client is known not to lead the party");
            int all = c.commands().size();
            guild(c, "HxStranger", "!kick HxMateB");
            guild(c, "HxStranger", "!allinvite");
            c.ctx().waitTicks(30);
            c.check(c.commands().size() == all, "a stranger's party command ran: " + c.commands().subList(all, c.commands().size()));

            int warps = commandsStarting(c, "p warp").size();
            expect(c, "HxMateA", "!warptransfer", "p transfer HxMateA");
            c.check(commandsStarting(c, "p warp").size() == warps + 1, "!warptransfer did not warp first: " + c.commands());
            c.check(c.commands().lastIndexOf("p warp") < c.commands().lastIndexOf("p transfer HxMateA"),
                    "!warptransfer transferred before the warp: " + c.commands());
            expect(c, "HxMateA", "!allinvite", "p settings allinvite");
            expect(c, "HxMateA", "!invite CovGuest1206", "p invite CovGuest1206");
            expect(c, "HxMateA", "!kick HxMateB", "p kick HxMateB");
            int kicks = commandsStarting(c, "p kick HxMateB").size();
            party(c, "HxMateB", "!k hxmatea");
            c.waitUntil("!k hxmatea -> /p kick HxMateA", mc -> commandsStarting(c, "p kick HxMateA").size() == 1, 80);
            c.check(commandsStarting(c, "p kick HxMateB").size() == kicks, "!k hxmatea kicked HxMateB again");
            expect(c, "HxMateA", "!kickoffline", "p kickoffline");
            expect(c, "HxMateA", "!demote", "p demote HxMateA");
            expect(c, "HxMateB", "!promote", "p promote HxMateB");
            int transfers = commandsStarting(c, "p transfer HxMateA").size();
            party(c, "HxMateA", "!ptme");
            c.waitUntil("!ptme -> /p transfer HxMateA", mc -> commandsStarting(c, "p transfer HxMateA").size() > transfers, 80);
            expect(c, "HxMateA", "!pt HxMateB", "p transfer HxMateB");
            expect(c, "HxMateA", "!f1", "joininstance catacombs_floor_one");
            expect(c, "HxMateA", "!m3", "joininstance master_catacombs_floor_three");
            expect(c, "HxMateA", "!t5", "joininstance kuudra_infernal");
            int joins = commandsStarting(c, "joininstance").size();
            party(c, "HxMateA", "!t6");
            c.ctx().waitTicks(30);
            c.check(commandsStarting(c, "joininstance").size() == joins, "!t6 queued something: " + c.commands());
            c.note("stranger ignored; warptransfer, allinvite, invite, kick, k, kickoffline, demote, promote, ptme, pt, f1, m3, t5 sent; t6 nothing");
        }
    }

    @SuppressWarnings("unchecked")
    private static void downtime(Session c) {
        try (Settings set = partyOn(c, "DOWNTIME", "UN_DOWNTIME")) {
            dungeon(c);
            Map<String, String> map = (Map<String, String>) c.onClient(mc -> Mod.field(PCF, "DOWNTIME"));
            c.ctx().runOnClient(mc -> map.clear());
            try {
                int set1 = chatCount(c, "Reminder set for the end of the run");
                party(c, "HxMateA", "!dt cov1206 food");
                c.waitUntil("!dt stored a reminder", mc -> "cov1206 food".equals(map.get("HxMateA")), 60);
                c.waitUntil("!dt chat line", mc -> chatCount(c, "Reminder set for the end of the run") > set1, 40);
                int dup = chatCount(c, "already has a reminder");
                party(c, "HxMateA", "!downtime again");
                c.waitUntil("second !downtime refused", mc -> chatCount(c, "already has a reminder") > dup, 60);
                c.check("cov1206 food".equals(c.onClient(mc -> map.get("HxMateA"))), "a second !downtime replaced the reason");
                int removed = chatCount(c, "Reminder removed!");
                party(c, "HxMateA", "!undt");
                c.waitUntil("!undt removed the reminder", mc -> map.isEmpty(), 60);
                c.waitUntil("!undt chat line", mc -> chatCount(c, "Reminder removed!") > removed, 40);
                c.check(commandsStarting(c, "pc ").isEmpty(), "!dt or !undt wrote in party chat: " + c.commands());
                c.note("!dt stored 'cov1206 food', a second one was refused, !undt removed it; nothing sent to party chat");
            } finally {
                c.ctx().runOnClient(mc -> map.clear());
            }
        }
    }

    // ---- client commands ------------------------------------------------------------------------------------------

    private static void posmsg(Session c) {
        if (!need(c, "posmsg")) {
            return;
        }
        hub(c);
        Object cfg = c.onClient(mc -> Mod.cfg("posmsg.PosmsgConfig"));
        String name = "cov1206 ring";
        try {
            c.check(c.onClient(mc -> Mod.call(cfg, "byName", name)) == null, "premise: a Posmsg entry named '" + name + "' exists");
            type(c, "/posmsg add " + name + " 11 72 -13 4.5");
            c.waitUntil("/posmsg add made the entry", mc -> Mod.call(cfg, "byName", name) != null, 40);
            Object e = c.onClient(mc -> Mod.call(cfg, "byName", name));
            double[] v = c.onClient(mc -> new double[]{(Double) Mod.field(e, "x"), (Double) Mod.field(e, "y"),
                    (Double) Mod.field(e, "z"), (Double) Mod.field(e, "radius")});
            c.check(v[0] == 11 && v[1] == 72 && v[2] == -13 && v[3] == 4.5, "entry is at " + java.util.Arrays.toString(v));
            c.waitUntil("/posmsg add sent the line", mc -> commandsStarting(c, "pc " + name).size() == 1, 60);
            type(c, "/posmsg send " + name);
            c.waitUntil("/posmsg send sent it again", mc -> commandsStarting(c, "pc " + name).size() == 2, 60);
            type(c, "/posmsg send cov1206 nosuch");
            type(c, "/posmsg add cov1206 bad 1 2 x");
            c.ctx().waitTicks(20);
            c.check(commandsStarting(c, "pc ").size() == 2, "an unknown name or bad numbers sent a line: " + c.commands());
            c.check(c.onClient(mc -> Mod.call(cfg, "byName", "cov1206 bad")) == null, "bad numbers made an entry");
            c.note("/posmsg add -> entry at 11 72 -13 r4.5 + /pc line; send -> second line; unknown name and bad numbers -> nothing");
        } finally {
            c.ctx().runOnClient(mc -> {
                Object e = Mod.call(cfg, "byName", name);
                if (e != null) {
                    Mod.call(cfg, "remove", Mod.field(e, "id"));
                    Mod.call(cfg, "save");
                }
            });
        }
    }

    private static String langCode(Session c, String name) {
        return c.onClient(mc -> {
            Optional<?> lang = (Optional<?>) Mod.staticCall("translate.TranslateLanguages", "findByName", name);
            return lang.isPresent() ? (String) Mod.call(lang.get(), "code") : null;
        });
    }

    private static void translate(Session c) {
        if (!need(c, "translate") || !need(c, "language")) {
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg("translate.TranslateConfig"));
        String wasCode = (String) c.onClient(mc -> Mod.call(cfg, "getTargetLanguageCode"));
        boolean wasOn = (Boolean) c.onClient(mc -> Mod.field(cfg, "enabled"));
        String spanish = langCode(c, "Spanish");
        String french = langCode(c, "French");
        c.check(spanish != null && french != null && !spanish.equals(french), "premise: Spanish/French codes " + spanish + "/" + french);
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setEnabled", false);
                Mod.call(cfg, "setTargetLanguageCode", french);
            });
            type(c, "/translate Spanish");
            c.waitUntil("/translate Spanish set the language and the switch",
                    mc -> spanish.equals(Mod.call(cfg, "getTargetLanguageCode")) && (Boolean) Mod.field(cfg, "enabled"), 40);
            type(c, "/language French");
            c.waitUntil("/language French set the language", mc -> french.equals(Mod.call(cfg, "getTargetLanguageCode")), 40);
            type(c, "/translate Cov1206nolang");
            c.ctx().waitTicks(10);
            c.check(french.equals(c.onClient(mc -> Mod.call(cfg, "getTargetLanguageCode"))), "an unknown language changed the setting");
            c.note("/translate Spanish -> " + spanish + " + ON; /language French -> " + french + "; unknown name -> unchanged");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setTargetLanguageCode", wasCode);
                Mod.call(cfg, "setEnabled", wasOn);
                Mod.call(cfg, "save");
            });
        }
    }

    private static void bzflip(Session c) {
        if (!need(c, "bzflip")) {
            return;
        }
        String k = "bazaaradvisor.BazaarAdvisorConfig";
        Object cfg = c.onClient(mc -> Mod.cfg(k));
        Object[] was = c.onClient(mc -> new Object[]{Mod.call(cfg, "getMode"), Mod.call(cfg, "getGoal"),
                Mod.call(cfg, "getBuyMethod"), Mod.call(cfg, "getSellMethod"), Mod.call(cfg, "isEnabledRaw")});
        String[][] steps = {
                {"npc", "getMode", "NPC"}, {"bazaar", "getMode", "BAZAAR"},
                {"percent", "getGoal", "PROFIT_PERCENT"}, {"total", "getGoal", "TOTAL_PROFIT"},
                {"order", "getBuyMethod", "BUY_ORDER"}, {"insta", "getBuyMethod", "INSTA_BUY"},
                {"offer", "getSellMethod", "SELL_OFFER"}, {"instasell", "getSellMethod", "INSTA_SELL"}};
        try {
            for (String[] st : steps) {
                type(c, "/bzflip " + st[0]);
                c.waitUntil("/bzflip " + st[0] + " -> " + st[1] + " " + st[2], mc -> st[2].equals(String.valueOf(Mod.call(cfg, st[1]))), 40);
            }
            type(c, "/bzflip off");
            c.waitUntil("/bzflip off", mc -> !(Boolean) Mod.call(cfg, "isEnabledRaw"), 40);
            type(c, "/bzflip on");
            c.waitUntil("/bzflip on", mc -> (Boolean) Mod.call(cfg, "isEnabledRaw"), 40);
            typeExpectScreen(c, "/bzflip", "BazaarAdvisorSetupScreen");
            c.note("/bzflip npc, bazaar, percent, total, order, insta, offer, instasell, off, on each set their value; /bzflip opened the setup screen");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setMode", was[0]);
                Mod.call(cfg, "setGoal", was[1]);
                Mod.call(cfg, "setBuyMethod", was[2]);
                Mod.call(cfg, "setSellMethod", was[3]);
                Mod.call(cfg, "setEnabled", was[4]);
                Mod.call(cfg, "save");
            });
        }
    }

    private static void bazaarflip(Session c) {
        if (!Mod.isCheat()) {
            boolean any = c.onClient(mc -> {
                var d = net.fabricmc.fabric.impl.command.client.ClientCommandInternals.getActiveDispatcher();
                return d.getRoot().getChild("bazaarflip") != null || d.getRoot().getChild("bzscan") != null;
            });
            c.check(!any, "legit jar registers /bazaarflip or /bzscan");
            c.skipLegit("legit jar: Bazaar Flip is cheat-only");
            return;
        }
        if (!need(c, "bazaarflip") || !need(c, "bzscan")) {
            return;
        }
        // /bazaarflip and /bzscan only answer while the Bazaar Flipper, and the Flipper card over it, are on.
        Object hub = c.onClient(mc -> Mod.staticCall("fliphub.FlipHubConfig", "getInstance"));
        Object hubWas = c.onClient(mc -> Mod.field(hub, "enabled"));
        c.ctx().runOnClient(mc -> HxKit.setInstanceField(hub, "enabled", Boolean.TRUE));
        try (Settings on = new Settings(c).with("bazaarflip.BazaarFlipConfig", "Enabled", true)) {
            typeExpectChat(c, "/bazaarflip", "/bzscan [n]");
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning")), "premise: Bazaar Flip is running");
            typeExpectChat(c, "/bazaarflip stop", "Not running.");
            // No Purse line in the dungeon sidebar: the scan must say so instead of pricing with a made-up purse.
            dungeon(c);
            c.check(c.onClient(mc -> Mod.staticCall("bazaarflip.BazaarFlipFeature", "readPurse")) == null, "premise: a purse was read in the dungeon");
            typeExpectChat(c, "/bzscan", "Couldn't read your purse");
            typeExpectChat(c, "/bzscan 5", "Couldn't read your purse");
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning")), "a command started Bazaar Flip");
        } finally {
            c.ctx().runOnClient(mc -> HxKit.setInstanceField(hub, "enabled", hubWas));
        }
        c.note("/bazaarflip printed its help, stop said Not running, /bzscan and /bzscan 5 refused without a purse");
    }

    private static void social(Session c) {
        if (!need(c, "fl") || !need(c, "flcustom") || !need(c, "bf")) {
            return;
        }
        Object fl = c.onClient(mc -> Mod.cfg("social.FriendsListConfig"));
        boolean wasOn = (Boolean) c.onClient(mc -> Mod.call(fl, "isEnabled"));
        try {
            c.ctx().runOnClient(mc -> Mod.call(fl, "setEnabled", false));
            type(c, "/fl");
            c.waitUntil("Friends List off: /fl goes to the server", mc -> commandsStarting(c, "fl").size() == 1, 40);
            type(c, "/fl 2");
            c.waitUntil("Friends List off: /fl 2 goes to the server", mc -> c.commands().contains("fl 2"), 40);
            typeExpectScreen(c, "/flcustom", "FriendsListScreen");
            Mod.setField("social.FriendsListSync", "lastCommandAtMs", 0L);
            type(c, "/flcustom add CovFriend1206");
            c.waitUntil("/flcustom add -> /f add", mc -> c.commands().contains("f add CovFriend1206"), 40);
            // Inside the 1.5 s spacing a second request is refused.
            typeExpectChat(c, "/flcustom remove CovFriend1206", "Please wait a moment");
            c.check(!c.commands().contains("f remove CovFriend1206"), "a second friend command went inside the spacing");
            Mod.setField("social.FriendsListSync", "lastCommandAtMs", 0L);
            type(c, "/flcustom remove CovFriend1206");
            c.waitUntil("/flcustom remove -> /f remove", mc -> c.commands().contains("f remove CovFriend1206"), 40);
            // Other subcommands are Hypixel's (accept, best, list...), so they go on to the server as /fl.
            type(c, "/flcustom cov1206bogus");
            c.waitUntil("/flcustom cov1206bogus -> /fl cov1206bogus", mc -> c.commands().contains("fl cov1206bogus"), 40);
            c.ctx().runOnClient(mc -> Mod.call(fl, "setEnabled", true));
            typeExpectScreen(c, "/fl", "FriendsListScreen");
            typeExpectScreen(c, "/bf", "BestFriendsScreen");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(fl, "setEnabled", wasOn));
        }
        boolean streamer = c.onClient(mc -> {
            var d = net.fabricmc.fabric.impl.command.client.ClientCommandInternals.getActiveDispatcher();
            return d.getRoot().getChild("streamermode") != null;
        });
        if (streamer) {
            boolean was = (Boolean) c.onClient(mc -> Mod.staticCall("streamer.StreamerMode", "active"));
            try {
                type(c, "/streamermode");
                c.waitUntil("/streamermode flipped Streamer Mode", mc -> (Boolean) Mod.staticCall("streamer.StreamerMode", "active") != was, 40);
            } finally {
                if ((Boolean) c.onClient(mc -> Mod.staticCall("streamer.StreamerMode", "active")) != was) {
                    type(c, "/streamermode");
                }
            }
            c.waitUntil("/streamermode flipped it back", mc -> (Boolean) Mod.staticCall("streamer.StreamerMode", "active") == was, 40);
        } else {
            c.check(!Mod.isCheat(), "/streamermode is not registered on a cheat jar");
        }
        c.note("/fl forwarded while off and opened the list while on; /flcustom opened, added, spaced, removed, passed another option to the server; /bf opened; /streamermode "
                + (streamer ? "flipped and back" : "absent (legit)"));
    }

    private static void screens(Session c) {
        if (!need(c, "online") || !need(c, "luck") || !need(c, "pf") || !need(c, "teammate") || !need(c, "autokick")) {
            return;
        }
        dungeon(c);
        typeExpectScreen(c, "/online", "OnlineScreen");
        typeExpectScreen(c, "/luck", "LuckScreen");
        // /pf and /partyfinder exist only while Custom Party Finder is on.
        try (Settings pf = new Settings(c).with("lfg.LfgConfig", "Enabled", true)) {
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall("lfg.LfgFeature", "isListed")), "premise: a party finder listing is live");
            typeExpectChat(c, "/pf unlist", "You have no listing.");
            typeExpectChat(c, "/partyfinder unlist", "You have no listing.");
        }
        typeExpectChat(c, "/teammate HxMateB", ">> HxMateB: ");
        int own = chatCount(c, ">> " + self(c) + ": ");
        type(c, "/teammate " + self(c));
        typeExpectChat(c, "/autokick populate Cov1206Nobody", "Cov1206Nobody's");
        c.check(chatCount(c, ">> " + self(c) + ": ") == own, "/teammate printed a ledger line for yourself");
        c.note("/online and /luck opened; /pf and /partyfinder unlist said no listing; /teammate printed HxMateB's line and none for yourself; /autokick populate started its lookup");
    }

    private static void reparty(Session c) {
        if (!need(c, "rp") || !need(c, "reparty")) {
            return;
        }
        String rp = "reparty.RepartyFeature";
        hub(c);
        c.ctx().runOnClient(mc -> Mod.staticCall(rp, "reset"));
        try (Settings off = new Settings(c).with("reparty.RepartyConfig", "Enabled", false)) {
            // Off: the command is not the mod's, so it goes to the server like any other (fcb6c11108).
            c.hx().stub(null, "rp");
            type(c, "/rp");
            c.waitUntil("/rp goes to the server while Reparty is off", mc -> c.commands().contains("rp"), 40);
            c.ctx().waitTicks(20);
            c.check(commandsStarting(c, "party list").isEmpty(), "/rp ran while Reparty is off: " + c.commands());
        }
        try (Settings on = new Settings(c).with("reparty.RepartyConfig", "Enabled", true)) {
            for (String word : new String[]{"/rp", "/reparty"}) {
                int before = commandsStarting(c, "party list").size();
                type(c, word);
                c.waitUntil(word + " -> /party list", mc -> commandsStarting(c, "party list").size() == before + 1, 80);
                c.ctx().runOnClient(mc -> Mod.staticCall(rp, "reset"));
                c.ctx().waitTicks(5);
            }
            c.note("/rp while off went to the server and started nothing; /rp and /reparty each started the job (/party list)");
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(rp, "reset"));
        }
    }
}
