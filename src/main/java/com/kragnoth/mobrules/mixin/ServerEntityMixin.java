package com.kragnoth.mobrules.mixin;

import com.kragnoth.mobrules.entity.Doppelganger;
import java.util.List;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Clients see a doppelganger as a mannequin, so its synced data has to be a mannequin's too. */
@Mixin(ServerEntity.class)
abstract class ServerEntityMixin {
    @Shadow @Final private Entity entity;

    @ModifyArg(method = "sendPairingData", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundSetEntityDataPacket;<init>(ILjava/util/List;)V"))
    private List<SynchedEntityData.DataValue<?>> mobrules$allData(List<SynchedEntityData.DataValue<?>> values) {
        return entity instanceof Doppelganger d ? d.dataForClients(values, true) : values;
    }

    @ModifyArg(method = "sendDirtyEntityData", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundSetEntityDataPacket;<init>(ILjava/util/List;)V"))
    private List<SynchedEntityData.DataValue<?>> mobrules$changedData(List<SynchedEntityData.DataValue<?>> values) {
        return entity instanceof Doppelganger d ? d.dataForClients(values, false) : values;
    }
}
