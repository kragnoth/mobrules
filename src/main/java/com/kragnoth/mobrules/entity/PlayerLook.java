package com.kragnoth.mobrules.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.Level;

/**
 * Turns a doppelganger's synced data into a vanilla mannequin's, which is what clients see it as. Both share everything up to
 * LivingEntity; the rest is replaced. Never created: it only extends Mannequin to reach the ids of its data.
 */
final class PlayerLook extends Mannequin {
    private static final int FIRST_OWN = DATA_PLAYER_MAIN_HAND.id();
    /** Mannequin's own is private: profile, immovable, description. */
    private static final EntityDataAccessor<Optional<Component>> DESCRIPTION = new EntityDataAccessor<>(DATA_PROFILE.id() + 2, EntityDataSerializers.OPTIONAL_COMPONENT);
    private static final byte ALL_LAYERS = 0x7F;

    private PlayerLook(Level level) {
        super(level);
    }

    /** Everything a client needs when the doppelganger comes into view. */
    static List<DataValue<?>> all(Doppelganger d, List<DataValue<?>> values) {
        List<DataValue<?>> out = shared(values);
        out.add(DataValue.create(DATA_PLAYER_MAIN_HAND, d.getMainArm()));
        out.add(DataValue.create(DATA_PLAYER_MODE_CUSTOMISATION, ALL_LAYERS));
        out.add(DataValue.create(DATA_PROFILE, d.profile()));
        out.add(DataValue.create(DESCRIPTION, Optional.empty()));
        return out;
    }

    static List<DataValue<?>> changes(Doppelganger d, List<DataValue<?>> values, int ownerId) {
        List<DataValue<?>> out = shared(values);
        if (out.size() == values.size()) return out;
        out.add(DataValue.create(DATA_PLAYER_MAIN_HAND, d.getMainArm()));
        if (values.stream().anyMatch(v -> v.id() == ownerId)) out.add(DataValue.create(DATA_PROFILE, d.profile()));
        return out;
    }

    private static List<DataValue<?>> shared(List<DataValue<?>> values) {
        List<DataValue<?>> out = new ArrayList<>(values.size() + 4);
        for (DataValue<?> v : values) if (v.id() < FIRST_OWN) out.add(v);
        return out;
    }
}
