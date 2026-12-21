package com.kragnoth.mobrules.mixin;

import com.kragnoth.mobrules.MobRulesAttachments;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Worlds from 1.21.1: the list of rules applied to a mob was saved as a bare list. Attachments must be compounds now,
 * and NeoForge drops anything else before our serializer sees it, so read the old list here. Without it every old mob
 * would be checked again and get new random gear.
 */
@Mixin(Entity.class)
abstract class EntityMixin {
    @Unique
    private static final Codec<Either<List<String>, CompoundTag>> MOBRULES$OLD_OR_NEW = Codec.either(Codec.STRING.listOf(), CompoundTag.CODEC);

    @Inject(method = "load", at = @At("TAIL"))
    private void mobrules$readOldAppliedRules(ValueInput input, CallbackInfo ci) {
        if (!((Object) this instanceof Mob mob)) return;
        input.child("neoforge:attachments").flatMap(a -> a.read("mobrules:applied", MOBRULES$OLD_OR_NEW)).flatMap(e -> e.left())
                .ifPresent(ids -> mob.setData(MobRulesAttachments.APPLIED, List.copyOf(ids)));
    }
}
