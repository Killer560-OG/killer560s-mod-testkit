package dev.testkit.server.mixin;

import java.util.List;

import net.minecraft.server.ConsoleInput;
import net.minecraft.server.dedicated.DedicatedServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(DedicatedServer.class)
public interface AccessorConsoleInput {

    @Accessor("consoleInput")
    List<ConsoleInput> testkit$consoleInput();
}
