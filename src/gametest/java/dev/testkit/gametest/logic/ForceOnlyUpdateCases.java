package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1211-modules-forceonly-update (mod force-only-autoupdate): Descriptions and Correction Alarm are optional modules, Auto
 * Update is in every jar. Each Home card agrees with its module; without Descriptions nothing can hide the one-line texts,
 * without Correction Alarm no siren is wired.
 */
final class ForceOnlyUpdateCases {

    static final String NAME = "1211-modules-forceonly-update";

    private ForceOnlyUpdateCases() {
    }

    static void run(LogicCase c) {
        List<String> home = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Home")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    home.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        boolean desc = Mod.has("descriptions.DescriptionsModule");
        boolean alarm = Mod.has("correctionalarm.CorrectionAlarmModule");
        c.eq("Modules.installed(descriptions) agrees with its class", desc, Mod.staticCall("modules.Modules", "installed", "descriptions"));
        c.eq("Modules.installed(correctionalarm) agrees with its class", alarm, Mod.staticCall("modules.Modules", "installed", "correctionalarm"));
        c.check("Auto Update is in Home in every jar", home.contains("Auto Update"), home.toString());
        c.eq("the Descriptions card is in Home iff its module is", desc, home.contains("Descriptions"));
        c.eq("the Correction Alarm card is in Home iff its module is and this is a cheat jar", alarm && Mod.isCheat(), home.contains("Correction Alarm"));
        Object volume = Mod.staticField("util.ModSounds", "alarmVolume");
        c.eq("the alarm is wired iff its module is in the jar", alarm, volume != null);
        Object cfg = Mod.staticCall("gui.DescriptionConfig", "getInstance");
        boolean was = (Boolean) Mod.call(cfg, "isEnabled");
        try {
            Mod.call(cfg, "setEnabled", false);
            c.eq("switching Descriptions off hides the card texts iff the module is in the jar", !desc, Mod.call(cfg, "menuShown"));
            c.eq("switching Descriptions off hides the editor hints iff the module is in the jar", !desc, Mod.call(cfg, "editorShown"));
        } finally {
            Mod.call(cfg, "setEnabled", was);
        }
        c.note("Home cards " + home + "; descriptions " + desc + ", correctionalarm " + alarm);
    }
}
