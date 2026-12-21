package com.kragnoth.mobrules.rule;

import com.kragnoth.mobrules.RuleManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/** A mob to spawn: a normal one, or a {@link NamedMob} by its id. */
public record MobRef(EntityType<?> type, @Nullable Identifier named) {
    static MobRef parse(String id, String path) {
        Identifier rl = Identifier.tryParse(id);
        if (rl == null) throw new RuleException(path, "bad mob id '" + id + "'");
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type != null) return new MobRef(type, null);
        type = RuleManager.namedType(rl);
        if (type == null) throw new RuleException(path, "unknown mob '" + id + "'");
        return new MobRef(type, rl);
    }

    /** Creates it, not yet in the world. A named mob gets its changes once it joins. */
    @Nullable
    public Mob create(ServerLevel level, EntitySpawnReason reason) {
        Entity e = type.create(level, reason);
        if (!(e instanceof Mob m)) {
            if (e != null) e.discard();
            return null;
        }
        if (named != null) NamedMob.mark(m, named);
        return m;
    }

    public boolean is(Mob m) {
        return m.getType() == type && (named == null || named.equals(NamedMob.idOf(m)));
    }
}
