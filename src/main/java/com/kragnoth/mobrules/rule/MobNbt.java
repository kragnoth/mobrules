package com.kragnoth.mobrules.rule;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/** Saved-data access. 26.1 resets every key a load doesn't find, so changes are merged into a full save first (as /data merge does). */
public final class MobNbt {
    private MobNbt() {}

    public static CompoundTag save(Entity e) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
        e.saveWithoutId(out);
        return out.buildResult();
    }

    public static void load(Entity e, CompoundTag tag) {
        e.load(TagValueInput.create(ProblemReporter.DISCARDING, e.registryAccess(), tag));
    }

    public static void merge(Entity e, CompoundTag extra) {
        CompoundTag all = save(e);
        var id = e.getUUID();
        all.merge(extra);
        load(e, all);
        e.setUUID(id);
    }
}
