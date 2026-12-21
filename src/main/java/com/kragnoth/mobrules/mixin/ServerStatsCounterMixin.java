package com.kragnoth.mobrules.mixin;

import com.kragnoth.mobrules.ClientCompat;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ServerStatsCounter.class)
abstract class ServerStatsCounterMixin {
    @ModifyArg(method = "sendStats", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundAwardStatsPacket;<init>(Lit/unimi/dsi/fastutil/objects/Object2IntMap;)V"))
    private Object2IntMap<Stat<?>> mobrules$stats(Object2IntMap<Stat<?>> stats, @Local(argsOnly = true) ServerPlayer player) {
        return ClientCompat.hasMod(player.connection) ? stats : ClientCompat.withoutDoppelganger(stats);
    }
}
