package dev.testkit.mixin;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Who writes an Aspect of the Void into a hotbar slot (hopclick-flags-1203: one turned up in the stick's slot). At most 100 lines. */
@Mixin(Inventory.class)
public class MixinInventoryWriter {

    private static int testkit$lines;

    @Inject(method = "setItem", at = @At("HEAD"), require = 0, cancellable = true)
    private void testkit$who(int slot, ItemStack stack, CallbackInfo ci) {
        if (slot > 8 || stack.isEmpty() || testkit$lines >= 100 && slot != dev.testkit.harness.GhostSlot.keep
                || !stack.getComponents().toString().contains("ASPECT_OF_THE_VOID")) {
            return;
        }
        if (slot == dev.testkit.harness.GhostSlot.keep && ((Inventory) (Object) this).player.level().isClientSide()) {
            dev.testkit.harness.GhostSlot.refused++;
            ci.cancel();
            return;
        }
        testkit$lines++;
        StringBuilder sb = new StringBuilder("[invwrite] AOTV into slot " + slot + " (selected "
                + ((Inventory) (Object) this).getSelectedSlot() + ")");
        StackTraceElement[] st = Thread.currentThread().getStackTrace();
        for (int i = 2; i < Math.min(st.length, 22); i++) {
            sb.append(" < ").append(st[i].getClassName().replaceAll(".*[.]", "")).append('.').append(st[i].getMethodName());
        }
        System.out.println(sb);
    }
}
