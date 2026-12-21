package com.kragnoth.mobrules.rule;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/** Everything conditions and number formulas need about a mob, computed once per evaluation. */
public final class MobContext {
    public final Mob mob;
    public final ServerLevel level;
    public final BlockPos pos;
    public final RandomSource random;

    @Nullable private DifficultyInstance difficulty;
    private long day = -1;
    private double distance = -1;

    public MobContext(Mob mob, ServerLevel level) {
        this.mob = mob;
        this.level = level;
        this.pos = mob.blockPosition();
        this.random = mob.getRandom();
    }

    /** In-game day number (0 on the first day). */
    public long day() {
        if (day < 0) day = level.getOverworldClockTime() / 24000L;
        return day;
    }

    /** Horizontal distance from the world spawn point, in blocks. */
    public double distanceFromSpawn() {
        if (distance < 0) {
            distance = distanceFromSpawn(level, pos);
        }
        return distance;
    }

    static double distanceFromSpawn(ServerLevel level, BlockPos pos) {
        BlockPos spawn = level.getRespawnData().pos();
        double dx = pos.getX() - spawn.getX(), dz = pos.getZ() - spawn.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Looked up on first use: it reads the chunk and, since 26.1, the moon's environment attribute. */
    public DifficultyInstance difficulty() {
        if (difficulty == null) difficulty = level.getCurrentDifficultyAt(pos);
        return difficulty;
    }

    /** Vanilla local difficulty (roughly 0.75 to 6.75). */
    public float localDifficulty() {
        return difficulty().getEffectiveDifficulty();
    }

    /** 0 = full moon ... 7 = waxing gibbous, counted from the overworld clock in every dimension. */
    public static int moonPhase(ServerLevel level) {
        return (int) Math.floorMod(level.getOverworldClockTime() / 24000L, 8L);
    }
}
