package dev.testkit.server.mixin;

import java.util.List;

import net.minecraft.server.ConsoleInput;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.util.Util;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code -Dtestkit.hold=true}, a server started ahead of the case that will use it: everything loads, the chunks around the
 * spawn too, and the first tick waits for the first console line. The case then finds the clock, the world and GrimAC as a
 * server started for it has them, however long the client took.
 */
@Mixin(MinecraftServer.class)
public class MixinHoldFirstTick {

    @Shadow
    private long nextTickTimeNanos;

    @Inject(method = "runServer", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/server/MinecraftServer;status:Lnet/minecraft/network/protocol/status/ServerStatus;"))
    private void testkit$hold(CallbackInfo ci) {
        if (Boolean.getBoolean("testkit.hold") && (Object) this instanceof DedicatedServer server) {
            List<ConsoleInput> lines = ((AccessorConsoleInput) server).testkit$consoleInput();
            server.managedBlock(() -> !lines.isEmpty());
            nextTickTimeNanos = Util.getNanos(); // the wait is no lag to catch up on
        }
    }
}
