package com.kragnoth.mobrules.rule;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Set;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.neoforged.neoforge.event.EventHooks;

/**
 * {@code "rider": {"mob": "minecraft:skeleton", "chance": 0.25}} - spawns a mob riding this one.
 * The rider spawns as a jockey (spawn type "jockey"), so other rules can target it; riders never get riders.
 */
public final class Rider {
    private final MobRef mob;
    private final double chance;

    private Rider(MobRef mob, double chance) {
        this.mob = mob;
        this.chance = chance;
    }

    public static Rider parse(JsonElement e, String path) {
        JsonObject o = e.isJsonPrimitive() ? new JsonObject() : Json.object(e, path);
        if (e.isJsonPrimitive()) o.add("mob", e);
        Json.checkKeys(o, path, Set.of("mob", "chance"));
        String id = Json.string(o, "mob", path);
        if (id == null) throw new RuleException(path, "needs \"mob\"");
        return new Rider(MobRef.parse(id, path + ".mob"), Json.number(o, "chance", 1.0, path));
    }

    public void apply(MobContext c) {
        if (c.mob.getSpawnType() == EntitySpawnReason.JOCKEY || c.mob.isVehicle()) return;
        if (chance < 1 && c.random.nextDouble() >= chance) return;
        Mob rider = mob.create(c.level, EntitySpawnReason.JOCKEY);
        if (rider == null) return;
        rider.snapTo(c.mob.getX(), c.mob.getY(), c.mob.getZ(), c.mob.getYRot(), 0f);
        EventHooks.finalizeMobSpawn(rider, c.level, c.difficulty(), EntitySpawnReason.JOCKEY, null);
        rider.startRiding(c.mob, true, true);
        c.level.addFreshEntity(rider);
    }
}
