package com.kragnoth.mobrules.mixin;

import com.kragnoth.mobrules.RuleManager;
import com.kragnoth.mobrules.rule.NamedMob;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The spawn event only says which vanilla mob spawned. This is where the list entry that was picked is still known. */
@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnerMixin {
    @ModifyExpressionValue(
            method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/NaturalSpawner;getMobForSpawn(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/EntityType;)Lnet/minecraft/world/entity/Mob;"))
    private static @Nullable Mob mobrules$markNamedMob(@Nullable Mob mob, @Local SpawnerData picked) {
        Identifier id = mob == null ? null : RuleManager.spawnEntry(picked);
        if (id != null) NamedMob.mark(mob, id);
        return mob;
    }
}
