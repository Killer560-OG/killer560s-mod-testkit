package dev.testkit.gametest.hx;

/** Registers the feature-sweep HUD cases that hang off this class. */
final class HxFeatG1109Cases {

    private HxFeatG1109Cases() {
    }

    static void register(Session s) {
        HxCarry1213Cases.register(s);
        HxCarryPaid1223Cases.register(s);
        HxBloodRushHud1210Cases.register(s);
        s.register20(HxBeaconHud1125Cases::register);
    }
}
