package com.kragnoth.mobrules;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class MobRulesAttachments {
    private static final DeferredRegister<AttachmentType<?>> TYPES = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, MobRules.MODID);

    private static final Codec<List<String>> IDS = Codec.STRING.listOf();

    /** Ids of the rules applied to a mob. Present (even if empty) once the mob has been checked. */
    public static final Supplier<AttachmentType<List<String>>> APPLIED = TYPES.register("applied",
            () -> AttachmentType.<List<String>>builder(() -> List.of()).serialize(new IAttachmentSerializer<List<String>>() {
                @Override
                public List<String> read(IAttachmentHolder holder, ValueInput input) {
                    // empty for mobs saved on 1.21.1, whose bare list doesn't reach here; EntityMixin restores those
                    return input.read("rules", IDS).orElse(List.of());
                }

                @Override
                public boolean write(List<String> ids, ValueOutput output) {
                    output.store("rules", IDS, ids);
                    return true;
                }
            }).build());

    /** No serializer: rebuilt whenever the mob is loaded. */
    static final Supplier<AttachmentType<MobRuntime>> RUNTIME = TYPES.register("runtime", () -> AttachmentType.builder(MobRuntime::new).build());

    static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }

    private MobRulesAttachments() {}
}
