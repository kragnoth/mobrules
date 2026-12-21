package com.kragnoth.mobrules;

import com.kragnoth.mobrules.rule.MobRef;
import com.kragnoth.mobrules.rule.NamedMob;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;

/** {@code /mobrules mob list | summon | egg | spawner}: ways to get a {@link NamedMob} into the world. */
public final class NamedMobCommands {
    private NamedMobCommands() {}

    static RequiredArgumentBuilder<CommandSourceStack, String> id() {
        return Commands.argument("mob", StringArgumentType.string())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(RuleManager.mobs().keySet().stream().sorted().map(k -> "\"" + k + "\""), b));
    }

    @Nullable
    private static NamedMob mob(CommandContext<CommandSourceStack> c) {
        String s = StringArgumentType.getString(c, "mob");
        Identifier id = Identifier.tryParse(s);
        NamedMob m = id == null ? null : RuleManager.mobs().get(id);
        if (m == null) c.getSource().sendFailure(Component.literal("No named mob '" + s + "'. Try /mobrules mob list."));
        return m;
    }

    static int list(CommandContext<CommandSourceStack> c) {
        var all = RuleManager.mobs();
        c.getSource().sendSuccess(() -> Component.literal(all.size() + " named mob(s) loaded"), false);
        all.keySet().stream().sorted().forEach(id -> {
            NamedMob m = all.get(id);
            c.getSource().sendSuccess(() -> Component.literal("  " + id + "  (" + BuiltInRegistries.ENTITY_TYPE.getKey(m.type()) + ")"
                    + (m.spawns().isEmpty() ? "" : "  spawns naturally in " + m.spawns().size() + " way(s)")), false);
        });
        return all.size();
    }

    static int summon(CommandContext<CommandSourceStack> c, Vec3 at) {
        NamedMob m = mob(c);
        if (m == null) return 0;
        ServerLevel level = c.getSource().getLevel();
        Mob e = spawn(m, level, at, c.getSource().getRotation().y);
        if (e == null) {
            c.getSource().sendFailure(Component.literal("Couldn't spawn " + m.id()));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal("Spawned " + m.id()), true);
        return 1;
    }

    /** Spawns it with its changes applied right away. */
    @Nullable
    public static Mob spawn(NamedMob m, ServerLevel level, Vec3 at, float yaw) {
        Mob e = new MobRef(m.type(), m.id()).create(level, EntitySpawnReason.COMMAND);
        if (e == null) return null;
        e.snapTo(at.x, at.y, at.z, yaw, 0f);
        EventHooks.finalizeMobSpawn(e, level, level.getCurrentDifficultyAt(e.blockPosition()), EntitySpawnReason.COMMAND, null);
        if (!level.tryAddFreshEntityWithPassengers(e)) return null;
        RuleEngine.applyRules(e, null);
        return e;
    }

    private static CompoundTag tags(NamedMob m) {
        ListTag list = new ListTag();
        list.add(StringTag.valueOf(NamedMob.tag(m.id())));
        CompoundTag t = new CompoundTag();
        t.put("Tags", list);
        return t;
    }

    /** An ordinary spawn egg that carries the mob's tag. */
    public static ItemStack eggOf(NamedMob m) {
        ItemStack egg = SpawnEggItem.byId(m.type()).map(ItemStack::new).orElseGet(() -> new ItemStack(Items.ZOMBIE_SPAWN_EGG));
        egg.set(DataComponents.ENTITY_DATA, TypedEntityData.of(m.type(), tags(m)));
        egg.set(DataComponents.ITEM_NAME, Component.literal(m.title() + " Spawn Egg"));
        return egg;
    }

    static int egg(CommandContext<CommandSourceStack> c, ServerPlayer to) {
        NamedMob m = mob(c);
        if (m == null) return 0;
        to.getInventory().placeItemBackInInventory(eggOf(m));
        c.getSource().sendSuccess(() -> Component.literal("Gave " + to.getScoreboardName() + " a spawn egg for " + m.id()), true);
        return 1;
    }

    static int spawner(CommandContext<CommandSourceStack> c, BlockPos pos) {
        NamedMob m = mob(c);
        if (m == null) return 0;
        placeSpawner(m, c.getSource().getLevel(), pos);
        c.getSource().sendSuccess(() -> Component.literal("Placed a spawner for " + m.id()), true);
        return 1;
    }

    public static void placeSpawner(NamedMob m, ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, Blocks.SPAWNER.defaultBlockState());
        if (!(level.getBlockEntity(pos) instanceof SpawnerBlockEntity be)) return;
        CompoundTag entity = tags(m);
        entity.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(m.type()).toString());
        CompoundTag data = new CompoundTag(), next = new CompoundTag();
        next.put("entity", entity);
        data.put("SpawnData", next);
        be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        be.setChanged();
        level.sendBlockUpdated(pos, be.getBlockState(), be.getBlockState(), 3);
    }
}
