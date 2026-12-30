package dev.testkit.mixin.probe;

import dev.testkit.harness.DependentsProbe;

import net.minecraft.client.gui.components.AbstractWidget;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Shows {@link DependentsProbe} every {@code BaseTab.dependents} call. Targets the mod by name; inert without it. */
@Pseudo
@Mixin(targets = "com.killer560.hub.gui.tab.BaseTab", remap = false)
public abstract class ProbeBaseTab {

    @Inject(method = "dependents(Ljava/util/List;Ljava/lang/Runnable;Ljava/lang/String;Z[Ljava/lang/String;)V", at = @At("HEAD"), require = 0, remap = false)
    private static void testkit$dependents(List<AbstractWidget> widgets, Runnable rebuild, String parent, boolean on, String[] names, CallbackInfo ci) {
        DependentsProbe.call(widgets, parent, names);
    }
}
