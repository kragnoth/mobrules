package com.kragnoth.mobrules.mixin;

import com.kragnoth.mobrules.ClientCompat;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener;
import net.neoforged.neoforge.network.ConfigurationInitialization;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A client without Mob Rules would be refused for not having the doppelganger type. */
@Mixin(value = ConfigurationInitialization.class, remap = false)
abstract class ConfigurationInitializationMixin {
    @ModifyArg(method = "configureEarlyTasks", at = @At(value = "INVOKE", target = "Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"))
    private static Object mobrules$syncRegistries(Object task, @Local(argsOnly = true) ServerConfigurationPacketListener listener) {
        return ClientCompat.hasMod(listener) ? task : new ClientCompat.SyncWithoutDoppelganger();
    }
}
