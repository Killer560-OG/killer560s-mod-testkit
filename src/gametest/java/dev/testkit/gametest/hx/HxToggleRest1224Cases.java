package dev.testkit.gametest.hx;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

/**
 * {@code 1224-hx-toggle-*}: the features that press or let go of attack, use, sneak or sprint, with that control on Toggle,
 * where setDown(false) does nothing and a second setDown(true) lets go. Each drives the feature's own code and reads the key.
 * GrimAC must say nothing. Run with experimental checks too.
 */
final class HxToggleRest1224Cases {

    private HxToggleRest1224Cases() {
    }

    static void register(Session s) {
        s.test("1224-hx-toggle-freecam", c -> releases(c, Which.ATTACK_USE, mc -> Mod.set("freecam.FreecamConfig", "setEnabled", true)));
        s.test("1224-hx-toggle-pet-swallow", c -> releases(c, Which.ATTACK_USE,
                mc -> Mod.staticCall("petwheel.PetSummoner", "swallowKeys", mc.options)));
        s.test("1224-hx-toggle-leap-use", c -> releases(c, Which.USE,
                mc -> {
                    Mod.staticCall("fastleap.LeapManager", "suppressUseInput", mc);
                    Mod.setField("fastleap.LeapManager", "useInputSuppressed", false); // or it goes on into later cases
                }));
        s.test("1224-hx-toggle-invsort-sneak", c -> releases(c, Which.SNEAK,
                mc -> Mod.staticCall("invsort.InventorySorterExecutor", "blockMovementKeys", mc)));
        s.test("1224-hx-toggle-skipclick", c -> releases(c, Which.ATTACK, mc -> {
            KeyMapping.click(InputConstants.getKey(mc.options.keyAttack.saveString()));
            if (!(Boolean) Mod.staticCall("autoroutes.RouteExecutor", "takeSkipClick", mc)) {
                throw new AssertionError("the route did not take the click - nothing tested");
            }
        }));
        s.test("1224-hx-toggle-walkkeys", c -> holds(c, Which.SPRINT,
                (mc, on) -> Mod.staticCall("autopuzzles.AutoTeleportMaze", "forward", mc, on)));
        s.test("1224-hx-toggle-creep", c -> holds(c, Which.SNEAK,
                (mc, on) -> Mod.staticCall("autopuzzles.AutoBoulder", "creep", mc, on)));
        s.test("1224-hx-toggle-fallback", c -> holds(c, Which.SNEAK_SPRINT,
                (mc, on) -> Mod.staticCall("util.HeldKeys", "set", mc, false, false, false, false, false, on, on)));
    }

    private enum Which {
        ATTACK(o -> List.of(o.toggleAttack()), o -> List.of(o.keyAttack)),
        USE(o -> List.of(o.toggleUse()), o -> List.of(o.keyUse)),
        ATTACK_USE(o -> List.of(o.toggleAttack(), o.toggleUse()), o -> List.of(o.keyAttack, o.keyUse)),
        SNEAK(o -> List.of(o.toggleCrouch()), o -> List.of(o.keyShift)),
        SPRINT(o -> List.of(o.toggleSprint()), o -> List.of(o.keySprint)),
        SNEAK_SPRINT(o -> List.of(o.toggleCrouch(), o.toggleSprint()), o -> List.of(o.keyShift, o.keySprint));

        final Function<Options, List<OptionInstance<Boolean>>> options;
        final Function<Options, List<KeyMapping>> keys;

        Which(Function<Options, List<OptionInstance<Boolean>>> options, Function<Options, List<KeyMapping>> keys) {
            this.options = options;
            this.keys = keys;
        }
    }

    interface Hold {
        void set(Minecraft mc, boolean on);
    }

    /** The key toggled down by him, then {@code act}: it must be up. */
    private static void releases(Session c, Which w, Consumer<Minecraft> act) {
        toggled(c, w, () -> {
            boolean before = c.onClient(mc -> {
                w.keys.apply(mc.options).forEach(k -> k.setDown(true));
                return w.keys.apply(mc.options).stream().allMatch(KeyMapping::isDown);
            });
            c.check(before, "the toggled key was not down before - nothing tested");
            c.onClient(mc -> {
                act.accept(mc);
                return null;
            });
            c.ctx().waitTicks(5);
            expect(c, w, false, "after the feature let go");
        });
    }

    /** {@code hold} on two ticks running (the key stays down), then off (it comes up). */
    private static void holds(Session c, Which w, Hold hold) {
        toggled(c, w, () -> {
            for (int i = 1; i <= 2; i++) {
                c.onClient(mc -> {
                    hold.set(mc, true);
                    return null;
                });
                expect(c, w, true, "after press " + i);
            }
            c.ctx().waitTicks(3);
            c.onClient(mc -> {
                hold.set(mc, false);
                return null;
            });
            expect(c, w, false, "after the release");
        });
    }

    private static void expect(Session c, Which w, boolean down, String when) {
        String keys = c.onClient(mc -> w.keys.apply(mc.options).stream()
                .map(k -> k.getName() + (k.isDown() ? "=down" : "=up")).toList().toString());
        c.note(when + ": " + keys);
        boolean ok = c.onClient(mc -> w.keys.apply(mc.options).stream().allMatch(k -> k.isDown() == down));
        c.check(ok, when + " want " + (down ? "down" : "up") + ": " + keys);
    }

    private static void toggled(Session c, Which w, Runnable body) {
        if (!Mod.isCheat()) {
            c.skipLegit("these features are cheat build only");
            return;
        }
        List<Boolean> was = c.onClient(mc -> w.options.apply(mc.options).stream().map(OptionInstance::get).toList());
        int flags0 = c.scenario().flags().size();
        try {
            c.onClient(mc -> {
                w.options.apply(mc.options).forEach(o -> o.set(true));
                return null;
            });
            body.run();
            c.ctx().waitTicks(10);
            List<String> flags = c.scenario().flags();
            c.check(flags.size() == flags0, "GrimAC flagged: " + List.copyOf(flags.subList(flags0, flags.size())));
        } finally {
            c.onClient(mc -> {
                Mod.set("freecam.FreecamConfig", "setEnabled", false);
                w.keys.apply(mc.options).forEach(k -> {
                    k.setDown(false);
                    if (k.isDown()) {
                        k.setDown(true);
                    }
                });
                List<OptionInstance<Boolean>> options = w.options.apply(mc.options);
                for (int i = 0; i < options.size(); i++) {
                    options.get(i).set(was.get(i));
                }
                return null;
            });
        }
    }
}
