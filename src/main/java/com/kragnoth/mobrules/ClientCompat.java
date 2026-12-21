package com.kragnoth.mobrules;

import com.kragnoth.mobrules.entity.MobRulesEntities;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.stats.Stat;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.configuration.SyncRegistries;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.payload.FrozenRegistryPayload;
import net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload;
import net.neoforged.neoforge.network.payload.FrozenRegistrySyncStartPayload;
import net.neoforged.neoforge.registries.RegistryManager;
import net.neoforged.neoforge.registries.RegistrySnapshot;

/** Lets players without Mob Rules join: the doppelganger type is the only thing in it a client would have to know about. */
public final class ClientCompat {
    /** Never sent. It is an optional channel, so having it means the client has Mob Rules. */
    private record Marker() implements CustomPacketPayload {
        static final Type<Marker> TYPE = new Type<>(Identifier.fromNamespaceAndPath(MobRules.MODID, "installed"));

        @Override
        public Type<Marker> type() {
            return TYPE;
        }
    }

    private ClientCompat() {}

    static void register(IEventBus modBus) {
        modBus.addListener(RegisterPayloadHandlersEvent.class,
                e -> e.registrar("1").optional().commonToClient(Marker.TYPE, StreamCodec.unit(new Marker()), (payload, context) -> {}));
    }

    public static boolean hasMod(ICommonPacketListener listener) {
        return listener.hasChannel(Marker.TYPE);
    }

    /** NeoForge's registry sync, for a client that doesn't know the doppelganger. */
    public record SyncWithoutDoppelganger() implements ICustomConfigurationTask {
        @Override
        public void run(Consumer<CustomPacketPayload> sender) {
            sender.accept(new FrozenRegistrySyncStartPayload(RegistryManager.getRegistryNamesForSyncToClient()));
            payloads().forEach(sender);
            sender.accept(FrozenRegistrySyncCompletedPayload.INSTANCE);
        }

        @Override
        public Type type() {
            return SyncRegistries.TYPE;
        }
    }

    public static List<FrozenRegistryPayload> payloads() {
        return RegistryManager.generateRegistryPackets(false).stream()
                .map(p -> p.registryName().equals(Registries.ENTITY_TYPE.identifier()) ? new FrozenRegistryPayload(p.registryName(), hide(p.snapshot())) : p)
                .toList();
    }

    /** The doppelganger's number has to stay taken, as a hole breaks the client's registry, so it means a mannequin there. */
    private static RegistrySnapshot hide(RegistrySnapshot full) {
        Identifier ours = BuiltInRegistries.ENTITY_TYPE.getKey(MobRulesEntities.DOPPELGANGER.get());
        Identifier shown = BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.MANNEQUIN);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeMap(full.getIds(), FriendlyByteBuf::writeVarInt, (b, id) -> b.writeIdentifier(id.equals(ours) ? shown : id));
            buf.writeMap(full.getAliases(), FriendlyByteBuf::writeIdentifier, FriendlyByteBuf::writeIdentifier);
            return RegistrySnapshot.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    /** Kill counts are sent with the mob's type, which a client without the mod can't read. */
    public static Object2IntMap<Stat<?>> withoutDoppelganger(Object2IntMap<Stat<?>> stats) {
        Object2IntMap<Stat<?>> out = new Object2IntOpenHashMap<>(stats);
        out.keySet().removeIf(s -> s.getValue() == MobRulesEntities.DOPPELGANGER.get());
        return out;
    }
}
