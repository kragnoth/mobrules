package com.kragnoth.mobrules.qa;

import com.google.gson.JsonParser;
import com.kragnoth.mobrules.MobRulesAttachments;
import com.kragnoth.mobrules.NamedMobCommands;
import com.kragnoth.mobrules.RuleEngine;
import com.kragnoth.mobrules.RuleManager;
import com.kragnoth.mobrules.WorldEvents;
import com.kragnoth.mobrules.entity.Doppelganger;
import com.kragnoth.mobrules.entity.MobRulesEntities;
import com.kragnoth.mobrules.rule.MobNbt;
import com.kragnoth.mobrules.rule.MobRef;
import com.kragnoth.mobrules.rule.NamedMob;
import com.kragnoth.mobrules.rule.Rule;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;

/** Server-side checks of rules, spawning and events, plus rough timings. Steps run in order, each after its delay. */
final class QaSuite {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int Y = 200;

    private record Step(int delay, String name, Runnable run) {}

    private final MinecraftServer server;
    private final ServerLevel level;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final BlockPos base;
    private int wait, pass, fail;
    private ServerPlayer player;

    QaSuite(MinecraftServer server) {
        this.server = server;
        level = server.overworld();
        BlockPos s = level.getRespawnData().pos();
        base = new BlockPos(s.getX(), Y, s.getZ());
        script();
        wait = steps.peek().delay;
    }

    /** Chunk generation lags behind ticks on a slow machine, so hold the script until the player's area really ticks. */
    private boolean ready() {
        if (player == null) return true;
        for (int x = -16; x <= 16; x += 16) for (int z = -16; z <= 16; z += 16) {
            if (!level.isPositionEntityTicking(player.blockPosition().offset(x, 0, z))) return false;
        }
        return true;
    }

    boolean tick() {
        if (!ready()) return false;
        while (!steps.isEmpty() && wait <= 0) {
            Step s = steps.poll();
            try {
                s.run.run();
            } catch (Throwable t) {
                fail++;
                LOG.error("[QA] FAIL {} threw", s.name, t);
            }
            if (!steps.isEmpty()) wait = steps.peek().delay;
        }
        wait--;
        if (!steps.isEmpty()) return false;
        LOG.info("[QA] RESULT {} passed, {} failed", pass, fail);
        return true;
    }

    private void step(int delay, String name, Runnable r) {
        steps.add(new Step(delay, name, r));
    }

    private void check(String what, boolean ok, Object detail) {
        if (ok) pass++;
        else fail++;
        if (ok) LOG.info("[QA] ok   {}", what);
        else LOG.error("[QA] FAIL {} ({})", what, detail);
    }

    private <T extends Mob> T spawn(EntityType<T> type, double dx, double dz, String... tags) {
        T m = type.create(level, EntitySpawnReason.COMMAND);
        m.snapTo(base.getX() + dx + 0.5, Y + 1, base.getZ() + dz + 0.5, 0, 0);
        for (String t : tags) m.addTag(t);
        level.addFreshEntity(m);
        return m;
    }

    private List<Mob> tagged(String tag) {
        List<Mob> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e instanceof Mob m && m.isAlive() && m.entityTags().contains(tag)) out.add(m);
        return out;
    }

    private void clear() {
        List<Entity> all = new ArrayList<>();
        level.getAllEntities().forEach(all::add);
        for (Entity e : all) if (!(e instanceof ServerPlayer)) e.discard();
    }

    private void script() {
        step(0, "arena", () -> {
            for (int x = -16; x <= 16; x++) for (int z = -16; z <= 16; z++) level.setBlock(base.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 2);
            for (int i = 0; i < 2; i++) level.setBlock(base.offset(-14 + i, 0, -14), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "qa_player"), false);
            player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
            Connection c = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(c);
            server.getPlayerList().placeNewPlayer(c, player, cookie);
            player.setGameMode(GameType.CREATIVE);
            player.teleportTo(base.getX() + 0.5, Y + 1, base.getZ() + 0.5);
            setTime(6000);
        });
        rules();
        spawning();
        named();
        events();
        timings();
        registryList();
    }

    private void setTime(long t) {
        var clock = level.dimensionType().defaultClock().orElseThrow();
        server.clockManager().setTotalTicks(clock, t);
    }

    // ------------------------------------------------------------------ rules on mobs

    private Zombie stats, nbt, fighter, sun;
    private Slime slime;
    private Villager villager;
    private Mob mount, near, far, pig;
    private UUID nbtId;

    private void rules() {
        step(20, "load", () -> {
            check("QA rules load without errors", RuleManager.errors().isEmpty() && WorldEvents.errors().isEmpty(), RuleManager.errors() + " " + WorldEvents.errors());
            int ok = 0;
            List<String> bad = new ArrayList<>();
            Path root = Path.of(System.getProperty("mobrules.qa.examples"));
            try (var files = Files.walk(root)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".json") && !root.relativize(p).toString().matches(".*mobrules_(events|mobs).*")).toList()) {
                    try {
                        Rule.parseAll(Identifier.parse("examples:x"), JsonParser.parseString(Files.readString(f)), server.registryAccess());
                        ok++;
                    } catch (Exception ex) {
                        bad.add(f.getFileName() + ": " + ex.getMessage());
                    }
                }
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
            check("example rules parse (" + ok + "), only broken_example fails", ok > 10 && bad.size() == 1 && bad.get(0).startsWith("broken_example"), bad);
        });
        step(1, "spawn mobs", () -> {
            stats = spawn(EntityType.ZOMBIE, -10, 10, "qa_stats");
            stats.getAttribute(Attributes.MAX_HEALTH).addPermanentModifier(new AttributeModifier(
                    Identifier.parse("mobrules_qa:stats/minecraft.generic.max_health/multiply"), 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            nbt = spawn(EntityType.ZOMBIE, -10, 5, "qa_nbt", "keep_me");
            nbt.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            nbt.setHealth(7);
            nbt.setPersistenceRequired();
            nbtId = nbt.getUUID();
            slime = spawn(EntityType.SLIME, 10, 10, "qa_size");
            villager = spawn(EntityType.VILLAGER, 10, 5, "qa_villager");
            mount = spawn(EntityType.SPIDER, 5, 10, "qa_rider");
            near = spawn(EntityType.PIG, -9, -14, "qa_near");
            far = spawn(EntityType.PIG, 14, 14, "qa_near");
            pig = spawn(EntityType.PIG, 0, 12, "qa_stats");
            pig.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            for (Mob m : new Mob[]{stats, nbt, mount, near, far, pig, villager}) m.setNoAi(true);
        });
        step(4, "check rules", () -> {
            check("1.21.1 attribute names, old modifier replaced", stats.getMaxHealth() == 40 && stats.getHealth() == 40, stats.getMaxHealth() + " " + stats.getHealth());
            check("armor and scale", stats.getAttributeValue(Attributes.ARMOR) >= 6 && Math.abs(stats.getScale() - 1.5) < 1e-3, stats.getAttributeValue(Attributes.ARMOR) + " " + stats.getScale());
            RuleEngine.applyRules(stats, RuleManager.get("mobrules_qa:stats"));
            check("applying twice doesn't stack", stats.getMaxHealth() == 40 && Math.abs(stats.getScale() - 1.5) < 1e-3, stats.getMaxHealth());
            ItemStack head = stats.getItemBySlot(EquipmentSlot.HEAD);
            check("helmet: dye, trim, unbreakable, enchant, name", head.is(Items.LEATHER_HELMET) && head.has(DataComponents.DYED_COLOR) && head.has(DataComponents.TRIM)
                    && head.has(DataComponents.UNBREAKABLE) && head.isEnchanted() && head.getHoverName().getString().equals("Lid"), head);
            check("SNBT components", stats.getMainHandItem().getDamageValue() == 10, stats.getMainHandItem().getComponentsPatch());
            check("name and effect", stats.getName().getString().equals("QA Zombie") && stats.getActiveEffects().size() == 1, stats.getName());
            check("clear keeps the saddle", pig.getItemBySlot(EquipmentSlot.SADDLE).is(Items.SADDLE), pig.getItemBySlot(EquipmentSlot.SADDLE));
            check("nbt applied", nbt.canBreakDoors(), "");
            check("nbt keeps gear, health, tags, persistence, id", nbt.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) && nbt.getHealth() == 7
                    && nbt.entityTags().contains("keep_me") && nbt.isPersistenceRequired() && nbt.getUUID().equals(nbtId) && nbt.isNoAi(), MobNbt.save(nbt));
            check("slime size", slime.getSize() == 4 && slime.getHealth() == slime.getMaxHealth() && slime.getMaxHealth() == 16, slime.getSize() + " " + slime.getHealth());
            var vd = villager.getVillagerData();
            check("villager profession and type", vd.profession().getRegisteredName().equals("minecraft:farmer") && vd.type().getRegisteredName().equals("minecraft:taiga"), vd);
            check("rider", mount.getPassengers().size() == 1 && mount.getFirstPassenger().getType() == EntityType.SKELETON, mount.getPassengers());
            check("near_blocks", near.entityTags().contains("qa_near_ok") && !far.entityTags().contains("qa_near_ok"), near.entityTags() + " " + far.entityTags());
            CompoundTag saved = MobNbt.save(stats);
            Zombie copy = EntityType.ZOMBIE.create(level, EntitySpawnReason.LOAD);
            MobNbt.load(copy, saved);
            check("applied rules survive save and load", copy.getData(MobRulesAttachments.APPLIED).contains("mobrules_qa:stats") && copy.getMaxHealth() == 40, copy.getData(MobRulesAttachments.APPLIED));
            // the same mob as 1.21.1 saved it
            net.minecraft.nbt.ListTag old = new net.minecraft.nbt.ListTag();
            old.add(net.minecraft.nbt.StringTag.valueOf("mobrules_qa:stats"));
            saved.getCompoundOrEmpty("neoforge:attachments").put("mobrules:applied", old);
            Zombie upgraded = EntityType.ZOMBIE.create(level, EntitySpawnReason.LOAD);
            MobNbt.load(upgraded, saved);
            check("applied rules from a 1.21.1 world are kept", upgraded.hasData(MobRulesAttachments.APPLIED) && upgraded.getData(MobRulesAttachments.APPLIED).equals(List.of("mobrules_qa:stats"))
                    && RuleEngine.rulesOf(upgraded).size() == 1, upgraded.getData(MobRulesAttachments.APPLIED));
            clear();
            far = spawn(EntityType.PIG, 4, 4, "qa_only");
            near = spawn(EntityType.PIG, 8, 4, "qa_others");
        });
        step(3, "spawner rules", () -> {
            check("a spawner rule leaves other matching mobs alone", !far.entityTags().contains("qa_only_hit"), far.entityTags());
            check("apply_to_others brings them in", near.entityTags().contains("qa_others_hit"), near.entityTags());
            clear();
        });
        step(2, "reload", () -> {
            stats = spawn(EntityType.ZOMBIE, -10, 10, "qa_fight");
            stats.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN)); // no sunburn while measuring regen
            stats.setNoAi(true);
        });
        step(3, "reload", () -> server.reloadResources(server.getPackRepository().getSelectedIds()).join());
        step(2, "after reload", () -> {
            stats.setHealth(5);
            check("rules work on after /reload", RuleEngine.rulesOf(stats).size() == 1 && RuleManager.errors().isEmpty() && RuleManager.mobs().size() == 2, RuleEngine.rulesOf(stats).size());
        });
        step(12, "after reload", () -> {
            check("ticking continues after /reload", stats.getHealth() >= 7, stats.getHealth());
            clear();
        });
        step(2, "fight", () -> {
            fighter = spawn(EntityType.ZOMBIE, 0, 8, "qa_fight");
            fighter.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN)); // no sunburn while measuring regen
            fighter.setNoAi(true);
            sun = spawn(EntityType.ZOMBIE, 8, 8, "qa_sun");
            sun.setNoAi(true);
        });
        step(4, "combat", () -> {
            Zombie other = spawn(EntityType.ZOMBIE, 3, 8);
            other.setNoAi(true);
            float before = fighter.getHealth();
            fighter.hurtServer(level, level.damageSources().arrow(null, null), 6);
            check("projectile damage blocked", fighter.getHealth() == before, fighter.getHealth());
            fighter.getAttribute(Attributes.ARMOR).setBaseValue(0);
            fighter.hurtServer(level, level.damageSources().mobAttack(other), 8);
            check("damage_taken by attacker", Math.abs(before - fighter.getHealth() - 4) < 0.01, before - fighter.getHealth());
            check("thorns", other.getHealth() < other.getMaxHealth(), other.getHealth());
            fighter.setHealth(10);
            other.invulnerableTime = 0;
            other.getAttribute(Attributes.ARMOR).setBaseValue(0);
            other.hurtServer(level, level.damageSources().mobAttack(fighter), 6);
            check("lifesteal and on-hit effect", Math.abs(fighter.getHealth() - 13) < 0.01 && other.getActiveEffects().size() == 1, fighter.getHealth() + " " + other.getActiveEffects());
            sun.igniteForSeconds(8);
        });
        step(12, "ticking", () -> {
            check("regen ticks", fighter.getHealth() >= 15, fighter.getHealth());
            check("sun_immune clears fire in daylight", !sun.isOnFire(), sun.getRemainingFireTicks() + " ticks " + sun.tickCount + " sky " + level.canSeeSky(sun.blockPosition()) + " bright " + level.isBrightOutside() + " time " + level.getOverworldClockTime() + " rules " + RuleEngine.rulesOf(sun).size());
            setTime(18000);
        });
        step(3, "night fire", () -> sun.igniteForSeconds(8));
        step(3, "death", () -> {
            check("sun_immune leaves other fire alone at night", sun.isOnFire(), "");
            setTime(6000);
            fighter.invulnerableTime = 0;
            fighter.hurtServer(level, level.damageSources().playerAttack(player), 1000);
        });
        step(3, "drops", () -> {
            AABB box = new AABB(base).inflate(16);
            check("on_death summon", level.getEntitiesOfClass(Mob.class, box, m -> m.getType() == EntityType.CAVE_SPIDER).size() == 2, "");
            var items = level.getEntitiesOfClass(ItemEntity.class, box);
            check("loot replaced", items.size() == 1 && items.get(0).getItem().is(Items.EMERALD) && items.get(0).getItem().getCount() == 3, items);
            Doppelganger d = MobRulesEntities.DOPPELGANGER.get().create(level, EntitySpawnReason.COMMAND);
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            d.copy(player);
            Doppelganger e = MobRulesEntities.DOPPELGANGER.get().create(level, EntitySpawnReason.LOAD);
            MobNbt.load(e, MobNbt.save(d));
            check("doppelganger copies gear and remembers its owner", e.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE) && player.getUUID().equals(e.getOwnerUUID()), e.getOwnerUUID());
            doppelgangerForClients();
            clear();
        });
    }

    // ------------------------------------------------------------------ clients without the mod

    private String saved(Entity e) {
        var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
        e.saveWithoutId(out);
        return out.buildResult().toString();
    }

    /** Through real bytes, like a remote client. */
    private <T> T wire(net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.RegistryFriendlyByteBuf, T> codec, T packet) {
        var buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        codec.encode(buf, packet);
        return codec.decode(buf);
    }

    private void doppelgangerForClients() {
        Doppelganger d = MobRulesEntities.DOPPELGANGER.get().create(level, EntitySpawnReason.COMMAND);
        d.snapTo(base.getX() + 0.5, Y + 1, base.getZ() + 0.5, 0, 0);
        d.copy(player);
        List<net.minecraft.network.protocol.Packet<?>> sent = new ArrayList<>();
        var tracker = new net.minecraft.server.level.ServerEntity(level, d, 1, false, new net.minecraft.server.level.ServerEntity.Synchronizer() {
            @Override
            public void sendToTrackingPlayers(net.minecraft.network.protocol.Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> p) {
                sent.add(p);
            }

            @Override
            public void sendToTrackingPlayersAndSelf(net.minecraft.network.protocol.Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> p) {
                sent.add(p);
            }

            @Override
            public void sendToTrackingPlayersFiltered(net.minecraft.network.protocol.Packet<? super net.minecraft.network.protocol.game.ClientGamePacketListener> p, java.util.function.Predicate<ServerPlayer> who) {
                sent.add(p);
            }
        });
        tracker.sendPairingData(player, sent::add);
        var seen = new net.minecraft.world.entity.decoration.Mannequin[1];
        Runnable receive = () -> {
            for (var p : sent) {
                if (p instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket a) {
                    Entity e = wire(net.minecraft.network.protocol.game.ClientboundAddEntityPacket.STREAM_CODEC, a).getType().create(level, EntitySpawnReason.LOAD);
                    if (e instanceof net.minecraft.world.entity.decoration.Mannequin m) seen[0] = m;
                } else if (p instanceof net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket a) {
                    seen[0].getEntityData().assignValues(wire(net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket.STREAM_CODEC, a).packedItems());
                }
            }
            sent.clear();
        };
        try {
            receive.run();
            var m = seen[0];
            check("clients see a mannequin with the player's skin", m != null && m.getProfile().partialProfile().id().equals(player.getUUID()) && m.getHealth() == d.getHealth()
                    && m.getName().getString().equals(d.getName().getString()) && saved(m).contains("hide_description"), m);
            d.setAggressive(true);
            d.setLeftHanded(true);
            d.setHealth(7);
            tracker.sendChanges();
            receive.run();
            check("later changes reach the mannequin", m.getHealth() == 7 && m.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT && m.getProfile().partialProfile().id().equals(player.getUUID()), m.getHealth());
        } catch (Exception ex) {
            LOG.error("mannequin", ex);
            check("clients see a mannequin with the player's skin", false, ex);
        }
        String chat = net.minecraft.network.chat.ComponentSerialization.CODEC.encodeStart(level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), d.getDisplayName()).getOrThrow().toString();
        check("chat about it is readable without the mod", !chat.contains("mobrules:") && chat.contains("fallback"), chat);

        var old = MobNbt.save(d);
        old.remove("Profile");
        old.store("CustomName", net.minecraft.network.chat.ComponentSerialization.CODEC, net.minecraft.network.chat.Component.translatable("entity.mobrules.doppelganger.of", "Bob"));
        old.putString("id", "mobrules:doppelganger");
        Entity back = EntityType.loadEntityRecursive(old, level, EntitySpawnReason.LOAD, x -> x);
        check("saved doppelgangers from older versions load", back instanceof Doppelganger b && player.getUUID().equals(b.getOwnerUUID()) && b.getName().getString().equals("Bob's Doppelganger")
                && back.getType() == MobRulesEntities.DOPPELGANGER.get() && MobNbt.save(b).toString().contains("fallback"), old);

        for (boolean mod : new boolean[]{true, false}) {
            var listener = (net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener) java.lang.reflect.Proxy.newProxyInstance(QaSuite.class.getClassLoader(),
                    new Class<?>[]{net.minecraft.network.protocol.configuration.ServerConfigurationPacketListener.class}, (o, method, args) -> switch (method.getName()) {
                        case "hasChannel" -> mod || !String.valueOf(args[0]).contains("mobrules");
                        case "getConnection" -> new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
                        default -> null;
                    });
            List<Object> tasks = new ArrayList<>();
            net.neoforged.neoforge.network.ConfigurationInitialization.configureEarlyTasks(listener, tasks::add);
            check(mod ? "a client with the mod gets the normal registry list" : "a client without it gets one it knows",
                    tasks.size() == 1 && (tasks.get(0) instanceof com.kragnoth.mobrules.ClientCompat.SyncWithoutDoppelganger) != mod, tasks);
        }
        var stats = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<net.minecraft.stats.Stat<?>>();
        stats.put(net.minecraft.stats.Stats.ENTITY_KILLED.get(MobRulesEntities.DOPPELGANGER.get()), 3);
        stats.put(net.minecraft.stats.Stats.ENTITY_KILLED.get(EntityType.ZOMBIE), 2);
        check("kill counts leave it out", com.kragnoth.mobrules.ClientCompat.withoutDoppelganger(stats).size() == 1, "");
    }

    /** Applies the list a client without the mod gets to this game's own registries, so it has to come last. */
    private void registryList() {
        step(2, "registry list", () -> {
            int id = BuiltInRegistries.ENTITY_TYPE.getId(MobRulesEntities.DOPPELGANGER.get()), size = BuiltInRegistries.ENTITY_TYPE.size();
            java.util.Map<Identifier, net.neoforged.neoforge.registries.RegistrySnapshot> list = new java.util.HashMap<>();
            for (var p : com.kragnoth.mobrules.ClientCompat.payloads()) list.put(p.registryName(), p.snapshot());
            boolean names = list.values().stream().anyMatch(x -> x.getIds().values().stream().anyMatch(n -> n.getNamespace().equals("mobrules")));
            check("nothing from Mob Rules in it", !names && list.get(net.minecraft.core.registries.Registries.ENTITY_TYPE.identifier()).getIds().size() == size, list.keySet());
            try {
                var missing = net.neoforged.neoforge.registries.RegistryManager.applySnapshot(list, false);
                int n = 0;
                for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) if (t != null && t != MobRulesEntities.DOPPELGANGER.get()) n++;
                check("a client can apply it", missing.isEmpty() && n == size && BuiltInRegistries.ENTITY_TYPE.byId(id) == EntityType.MANNEQUIN, missing + " " + n + "/" + size);
            } catch (Exception ex) {
                check("a client can apply it", false, ex);
            } finally {
                net.neoforged.neoforge.registries.RegistryManager.revertToFrozen();
            }
        });
    }

    // ------------------------------------------------------------------ spawning

    private void spawning() {
        step(2, "blocked spawns", () -> {
            int orphans = 0, slipped = 0;
            for (int i = 0; i < 300; i++) {
                Mob husk = EntityType.HUSK.create(level, EntitySpawnReason.NATURAL);
                husk.snapTo(base.getX() + 0.5, Y + 1, base.getZ() + 6.5, 0, 0);
                EventHooks.finalizeMobSpawn(husk, level, level.getCurrentDifficultyAt(husk.blockPosition()), EntitySpawnReason.NATURAL, null);
                if (!husk.isSpawnCancelled()) slipped++;
                if (level.addFreshEntity(husk)) slipped++;
            }
            for (Entity e : level.getAllEntities()) if (e.getType() == EntityType.CAMEL_HUSK || e.getType() == EntityType.PARCHED) orphans++;
            check("spawn.block stops natural husks", slipped == 0, slipped);
            check("a blocked husk leaves no camel or parched behind", orphans == 0, orphans + " orphans");
            Mob egg = EntityType.HUSK.create(level, EntitySpawnReason.SPAWN_ITEM_USE);
            egg.snapTo(base.getX() + 0.5, Y + 1, base.getZ() + 6.5, 0, 0);
            EventHooks.finalizeMobSpawn(egg, level, level.getCurrentDifficultyAt(egg.blockPosition()), EntitySpawnReason.SPAWN_ITEM_USE, null);
            check("spawn eggs still work", !egg.isSpawnCancelled(), "");
            clear();
            level.getGameRules().set(GameRules.SPAWN_MONSTERS, false, server);
            player.addTag("qa_spawner");
        });
        step(100, "spawner off", () -> {
            check("custom spawners obey spawn_monsters=false", tagged("qa_spawned").isEmpty(), tagged("qa_spawned").size());
            clear();
            level.getGameRules().set(GameRules.SPAWN_MONSTERS, true, server);
        });
        step(200, "spawner on", () -> {
            List<Mob> m = tagged("qa_spawned");
            check("custom spawner spawns up to its cap", m.size() >= 8 && m.size() <= 14, m.size());
            check("spawned mobs: rule applied, not persistent, reason natural", m.stream().allMatch(x -> x.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET)
                    && x.getMaxHealth() >= 30 && !x.isPersistenceRequired() && x.getSpawnType() == EntitySpawnReason.NATURAL), m);
            player.removeTag("qa_spawner");
            clear();
            // a real night on the ground
            BlockPos ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.offset(40, 0, 40));
            player.teleportTo(ground.getX() + 0.5, ground.getY() + 1, ground.getZ() + 0.5);
            setTime(18000);
        });
        step(600, "natural", () -> {
            StringBuilder un = new StringBuilder();
            int monsters = 0, marked = 0;
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof Mob m) || m.getType().getCategory() != net.minecraft.world.entity.MobCategory.MONSTER || m.getSpawnType() != EntitySpawnReason.NATURAL || m.getY() > 150) continue; // not on the arena
                monsters++;
                if (m.entityTags().contains("qa_natural")) marked++;
                else un.append(m).append(m.getVehicle()).append(m.tickCount).append(m.getData(MobRulesAttachments.APPLIED)).append("; ");
            }
            check("vanilla natural spawns get rules (" + marked + "/" + monsters + ")", monsters > 5 && marked == monsters, un);
            clear();
            player.teleportTo(base.getX() + 0.5, Y + 1, base.getZ() + 0.5);
        });
    }

    // ------------------------------------------------------------------ named mobs

    private static final Identifier MAZE = Identifier.parse("mobrules_qa:maze_zombie");

    private boolean isMaze(Mob m) {
        return m.getType() == EntityType.ZOMBIE && MAZE.equals(NamedMob.idOf(m)) && m.getMaxHealth() == 33 && m.getName().getString().equals("Maze Zombie")
                && m.getMainHandItem().is(Items.GOLDEN_SWORD) && m.entityTags().contains("qa_is_maze") && m.entityTags().contains("qa_picked")
                && !m.entityTags().contains("qa_other_rule") && m.getData(MobRulesAttachments.APPLIED).contains("mobrules_qa:maze_zombie");
    }

    private List<Mob> mobs(EntityType<?> type) {
        List<Mob> out = new ArrayList<>();
        for (Entity e : level.getAllEntities()) if (e.getType() == type && e instanceof Mob m && m.isAlive() && m.getY() > Y - 10) out.add(m);
        return out;
    }

    private String parseError(String json) {
        try {
            NamedMob.parse(Identifier.parse("t:t"), JsonParser.parseString(json), server.registryAccess());
            return "none";
        } catch (Exception ex) {
            return ex.getMessage();
        }
    }

    private void named() {
        step(2, "named mobs", () -> {
            check("named mobs load", RuleManager.mobs().size() == 2 && RuleManager.errors().isEmpty(), RuleManager.mobs().keySet() + " " + RuleManager.errors());
            try {
                Identifier ghoul = Identifier.parse("examples:mine_ghoul");
                String json = java.nio.file.Files.readString(java.nio.file.Path.of("../examples/mobrules_examples/data/examples/mobrules_mobs/mine_ghoul.json"));
                check("example named mob", NamedMob.parse(ghoul, JsonParser.parseString(json), server.registryAccess()).spawns().size() == 2, "");
            } catch (Exception ex) {
                check("example named mob", false, ex);
            }
            check("clear errors", parseError("{}").contains("needs \"mob\"") && parseError("{\"mob\":\"minecraft:arrow\"}").contains("is not a mob")
                    && parseError("{\"mob\":\"minecraft:zombie\",\"conditions\":{}}").contains("spawns") && parseError("{\"mob\":\"minecraft:zombie\",\"spawns\":[{\"chance\":1}]}").contains("chance"),
                    parseError("{\"mob\":\"minecraft:zombie\",\"spawns\":[{\"chance\":1}]}"));
            Mob m = NamedMobCommands.spawn(RuleManager.mobs().get(MAZE), level, new net.minecraft.world.phys.Vec3(base.getX() + 5.5, Y + 1, base.getZ() + 5.5), 0);
            check("summon command", m != null && isMaze(m), m == null ? "null" : MobNbt.save(m));
            clear();
            EntityType.ZOMBIE.spawn(level, NamedMobCommands.eggOf(RuleManager.mobs().get(MAZE)), player, base.offset(5, 1, 5), EntitySpawnReason.SPAWN_ITEM_USE, false, false);
            Mob sk = new MobRef(EntityType.SKELETON, Identifier.parse("mobrules_qa:open_skeleton")).create(level, EntitySpawnReason.COMMAND);
            sk.snapTo(base.getX() - 5.5, Y + 1, base.getZ() + 5.5, 0, 0);
            level.addFreshEntity(sk);
            fighter = spawn(EntityType.ZOMBIE, 0, 9, "qa_named_refs");
            fighter.setNoAi(true);
        });
        step(4, "named mobs", () -> {
            List<Mob> z = mobs(EntityType.ZOMBIE);
            z.remove(fighter);
            check("spawn egg", z.size() == 1 && isMaze(z.get(0)), z);
            check("rider by name", fighter.getFirstPassenger() instanceof Mob r && r.entityTags().contains("mobrules.mob.mobrules_qa:open_skeleton") && r.getMaxHealth() == 27, fighter.getPassengers());
            check("other_rules lets rules in, but its own file wins", mobs(EntityType.SKELETON).stream().allMatch(s -> s.entityTags().contains("qa_other_rule") && s.getMaxHealth() == 27), mobs(EntityType.SKELETON));
            var saved = MobNbt.save(z.get(0));
            saved.putString("id", "minecraft:zombie");
            z.forEach(Entity::discard);
            Entity back = EntityType.loadEntityRecursive(saved, level, EntitySpawnReason.LOAD, e -> e);
            level.addFreshEntity(back);
            check("save and load", back instanceof Mob b && isMaze(b), saved);
            back.discard();
            try {
                var build = Class.forName("com.kragnoth.mobrules.editor.RegistryExport").getDeclaredMethod("build", net.minecraft.server.MinecraftServer.class);
                build.setAccessible(true);
                Object o = build.invoke(null, server);
                java.nio.file.Files.writeString(java.nio.file.Path.of("registries.json"), o.toString());
                check("editor lists named mobs", o.toString().contains("\"base\":\"minecraft:zombie\""), "");
            } catch (Exception ex) {
                check("editor lists named mobs", false, ex);
            }
            fighter.hurtServer(level, level.damageSources().playerAttack(player), 1000);
        });
        step(4, "named mobs", () -> {
            List<Mob> z = mobs(EntityType.ZOMBIE);
            check("summon by name", z.size() == 2 && z.stream().allMatch(this::isMaze), z);
            clear();
            setTime(18000);
            NamedMobCommands.placeSpawner(RuleManager.mobs().get(MAZE), level, base.offset(8, 1, 8));
        });
        step(300, "named mobs", () -> {
            List<Mob> z = mobs(EntityType.ZOMBIE);
            check("spawner block", !z.isEmpty() && z.stream().allMatch(this::isMaze), z);
            level.removeBlock(base.offset(8, 1, 8), false);
            clear();
            WorldEvents.start(level, WorldEvents.defs().get("mobrules_qa:maze_night"));
            BlockPos ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.offset(40, 0, 40));
            player.teleportTo(ground.getX() + 0.5, ground.getY() + 1, ground.getZ() + 0.5);
            setTime(18000);
        });
        step(600, "named mobs", () -> {
            int maze = 0, bad = 0, other = 0;
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof Mob m) || m.getType().getCategory() != net.minecraft.world.entity.MobCategory.MONSTER || m.getY() > 150 || m.getSpawnType() != EntitySpawnReason.NATURAL) continue;
                if (m.getType() != EntityType.ZOMBIE || NamedMob.idOf(m) == null) other++;
                else if (isMaze(m)) maze++;
                else bad++;
            }
            check("natural spawns through vanilla's list (" + maze + ")", maze > 5 && bad == 0, maze + " good, " + bad + " bad");
            check("exclusive keeps other monsters out; a zombie block doesn't touch it", other == 0, other);
            WorldEvents.stop(level, "mobrules_qa:maze_night");
            clear();
            setTime(6000);
            player.teleportTo(base.getX() + 0.5, Y + 1, base.getZ() + 0.5);
        });
    }

    // ------------------------------------------------------------------ world events

    private void events() {
        step(5, "event", () -> {
            var def = WorldEvents.defs().get("mobrules_qa:moon");
            check("event starts once", WorldEvents.start(level, def) && !WorldEvents.start(level, def), "");
        });
        step(60, "event running", () -> {
            check("event active", WorldEvents.isActive(level, "mobrules_qa:moon"), "");
            level.getDataStorage().saveAndJoin();
            check("event state saved", Files.exists(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("dimensions/minecraft/overworld/data/mobrules/events.dat"))
                    || Files.exists(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/mobrules/events.dat")), "no file");
        });
        step(380, "event over", () -> check("event ends by itself", !WorldEvents.isActive(level, "mobrules_qa:moon"), ""));
    }

    // ------------------------------------------------------------------ timings (compare runs on the same machine)

    private void timings() {
        step(5, "timings", () -> {
            List<Mob> plain = new ArrayList<>();
            for (int i = 0; i < 500; i++) {
                Mob z = EntityType.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
                z.snapTo(base.getX() + 0.5, Y + 1, base.getZ() + 0.5, 0, 0);
                z.setData(MobRulesAttachments.APPLIED, i % 10 == 0 ? List.of("mobrules_qa:fight") : List.of());
                plain.add(z);
            }
            time("entity tick event, 500 mobs", 400, () -> {
                for (Mob z : plain) NeoForge.EVENT_BUS.post(new EntityTickEvent.Post(z));
                return 500;
            });
            var diff = level.getCurrentDifficultyAt(base);
            Mob z = plain.get(1);
            time("finalize spawn event", 400, () -> {
                for (int i = 0; i < 200; i++) NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent(z, level, z.getX(), z.getY(), z.getZ(), diff, EntitySpawnReason.NATURAL, null, null));
                return 200;
            });
            time("rules check on a new mob", 200, () -> {
                for (int i = 0; i < 100; i++) RuleEngine.applyRules(z, null);
                return 100;
            });
            z.addTag("qa_near");
            z.snapTo(base.getX() + 10.5, Y + 1, base.getZ() + 10.5, 0, 0);
            time("rules check with near_blocks (radius 9)", 100, () -> {
                for (int i = 0; i < 10; i++) RuleEngine.applyRules(z, null);
                return 10;
            });
            // never accepts a spot, so this is the cost of a full failed try at ground level
            Rule sp = RuleManager.get("mobrules_qa:bench");
            clear();
            BlockPos ground = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base);
            for (int y = Y - 1; y > level.getMinY() && level.getBlockState(ground).isAir(); y--) ground = ground.atY(y);
            player.snapTo(ground.getX() + 0.5, ground.getY() + 1, ground.getZ() + 0.5, 0, 0);
            while ((level.getGameTime() + player.getId() * 7L) % 20 != 0) player.setId(player.getId() + 1);
            player.addTag("qa_bench");
            time("custom spawner try, 4 spots", 200, () -> {
                sp.spawner.tick(level, player, sp);
                return 1;
            });
            player.removeTag("qa_bench");
            clear();
        });
    }

    private void time(String what, int rounds, Supplier<Integer> r) {
        for (int i = 0; i < rounds; i++) r.get();
        long n = 0, t = System.nanoTime();
        for (int i = 0; i < rounds; i++) n += r.get();
        t = System.nanoTime() - t;
        LOG.info("[QA] TIME {}: {} ns each", what, n == 0 ? "-" : t / n);
    }
}
