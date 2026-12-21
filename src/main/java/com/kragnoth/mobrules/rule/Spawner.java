package com.kragnoth.mobrules.rule;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;
import org.jspecify.annotations.Nullable;

/**
 * A custom spawner: every so often, near each player, tries to spawn the mob at spots where the
 * rule's conditions pass (structures, biomes, light, near blocks...). Searches several floor levels,
 * so it works inside mazes, dungeons and caves.
 * <pre>
 * "spawner": {
 *   "mob": "minecraft:zombie",
 *   "interval": 200,               // ticks between tries per player (20 ticks = 1 second)
 *   "attempts": 4,                 // spots tried each time
 *   "chance": 0.5,                 // per spot
 *   "distance": { "min": 24, "max": 64 },   // from the player, horizontally
 *   "vertical_range": 24,          // floors searched above and below the player
 *   "group": [1, 3],
 *   "max_nearby": { "count": 6, "radius": 64 },
 *   "placement": "ground",         // ground | water | air
 *   "apply_to_others": false,      // also apply this rule to matching mobs the spawner didn't make
 *   "vanilla_checks": true         // also obey the mob's own spawn rules (darkness for monsters...)
 * }
 * </pre>
 * Spawned mobs count as natural spawns and get the rest of this rule. Other mobs that meet the conditions don't,
 * unless {@code "apply_to_others": true}.
 */
public final class Spawner {
    public final EntityType<?> mob;
    int interval = 600, attempts = 2, verticalRange = 24, maxNearby = 3;
    boolean persistent;
    /** Off: the rule is only for the mobs this spawner makes. */
    public boolean applyToOthers;
    double chance = 1, minDist = 24, maxDist = 64, nearbyRadius = 64;
    NumberSpec group = NumberSpec.constant(1);
    String placement = "ground";
    boolean vanillaChecks = true;
    /** Only players with all of these scoreboard tags (and none of lacksTags) get spawns. */
    java.util.List<String> playerHasTags = java.util.List.of(), playerLacksTags = java.util.List.of();

    private Spawner(EntityType<?> mob) {
        this.mob = mob;
    }

    public static Spawner parse(JsonElement e, String path) {
        JsonObject o = Json.object(e, path);
        Json.checkKeys(o, path, Set.of("mob", "interval", "attempts", "chance", "distance", "vertical_range", "group",
                "max_nearby", "placement", "vanilla_checks", "persistent", "players", "apply_to_others"));
        String id = Json.string(o, "mob", path);
        if (id == null) throw new RuleException(path, "needs \"mob\"");
        Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id));
        if (type.isEmpty()) throw new RuleException(path + ".mob", "unknown mob '" + id + "'");
        Spawner s = new Spawner(type.get());
        s.interval = Math.max(20, (int) Json.number(o, "interval", 600, path));
        s.attempts = Math.max(1, Math.min(16, (int) Json.number(o, "attempts", 2, path)));
        s.persistent = Json.bool(o, "persistent", false, path);
        s.chance = Json.number(o, "chance", 1, path);
        if (o.has("distance")) {
            Range r = Range.parse(o.get("distance"), path + ".distance");
            s.minDist = Double.isInfinite(r.min()) ? 24 : r.min();
            s.maxDist = Double.isInfinite(r.max()) ? 64 : r.max();
        }
        s.verticalRange = (int) Json.number(o, "vertical_range", 24, path);
        if (o.has("group")) s.group = NumberSpec.parse(o.get("group"), path + ".group");
        if (o.has("max_nearby")) {
            JsonObject m = Json.object(o.get("max_nearby"), path + ".max_nearby");
            s.maxNearby = (int) Json.number(m, "count", 3, path + ".max_nearby");
            s.nearbyRadius = Json.number(m, "radius", 64, path + ".max_nearby");
        }
        String p = Json.string(o, "placement", path);
        if (p != null) {
            s.placement = p.toLowerCase(Locale.ROOT);
            if (!Set.of("ground", "water", "air").contains(s.placement)) throw new RuleException(path + ".placement", "use ground, water or air");
        }
        s.applyToOthers = Json.bool(o, "apply_to_others", false, path);
        s.vanillaChecks = Json.bool(o, "vanilla_checks", true, path);
        if (o.has("players")) {
            JsonObject pl = Json.object(o.get("players"), path + ".players");
            Json.checkKeys(pl, path + ".players", Set.of("has_tags", "lacks_tags"));
            s.playerHasTags = Json.strings(pl.get("has_tags"), path + ".players.has_tags");
            s.playerLacksTags = Json.strings(pl.get("lacks_tags"), path + ".players.lacks_tags");
        }
        return s;
    }

    public void tick(ServerLevel level, ServerPlayer player, Rule rule) {
        if (player.isSpectator()) return;
        for (String t : playerHasTags) if (!player.entityTags().contains(t)) return;
        for (String t : playerLacksTags) if (player.entityTags().contains(t)) return;
        if ((level.getGameTime() + player.getId() * 7L) % interval != 0) return;
        // for monsters: not peaceful, and both spawn_mobs and 26.1's spawn_monsters on
        if (mob.getCategory() == MobCategory.MONSTER ? !level.isSpawningMonsters() : !level.getGameRules().get(GameRules.SPAWN_MOBS)) return;
        RandomSource r = level.getRandom();
        int cap = com.kragnoth.mobrules.MobRulesConfig.SPAWNER_CAP.get();
        if (atLeast(level, player.getBoundingBox().inflate(128), cap, m -> m.getPersistentData().getBooleanOr("mobrules_spawner", false))) return;
        for (int a = 0; a < attempts; a++) {
            if (chance < 1 && r.nextDouble() >= chance) continue;
            double ang = r.nextDouble() * Math.PI * 2, dist = minDist + r.nextDouble() * Math.max(0, maxDist - minDist);
            int x = (int) Math.floor(player.getX() + Math.cos(ang) * dist), z = (int) Math.floor(player.getZ() + Math.sin(ang) * dist);
            if (!level.isLoaded(new BlockPos(x, (int) player.getY(), z))) continue;
            BlockPos at = pickSpot(level, x, z, (int) Math.floor(player.getY()), r);
            if (at == null) continue;
            if (level.getNearestPlayer(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, minDist, false) != null) continue;
            if (maxNearby >= 0 && atLeast(level, new AABB(at).inflate(nearbyRadius), maxNearby, m -> m.getType() == mob)) return;
            if (!rule.conditions.testPlace(level, at)) continue;
            if (vanillaChecks && !SpawnPlacements.checkSpawnRules(mob, level, EntitySpawnReason.NATURAL, at, r)) continue;
            spawnGroup(level, at, rule, r);
        }
    }

    private void spawnGroup(ServerLevel level, BlockPos first, Rule rule, RandomSource r) {
        BlockPos at = first;
        int n = 1;
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                at = first.offset(r.nextInt(5) - 2, 0, r.nextInt(5) - 2);
                if (!isFloor(level, at) || !hasRoom(level, at)) continue;
            }
            Entity e = mob.create(level, EntitySpawnReason.NATURAL);
            if (!(e instanceof Mob m)) {
                if (e != null) e.discard();
                return;
            }
            m.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, r.nextFloat() * 360f, 0f);
            if (vanillaChecks && !m.checkSpawnRules(level, EntitySpawnReason.NATURAL)) {
                m.discard();
                continue;
            }
            if (!m.checkSpawnObstruction(level)) {
                m.discard();
                continue;
            }
            EventHooks.finalizeMobSpawn(m, level, level.getCurrentDifficultyAt(at), EntitySpawnReason.NATURAL, null);
            MobContext ctx = new MobContext(m, level);
            if (m.isSpawnCancelled() || !rule.conditions.test(ctx)) {
                m.discard();
                if (i == 0) return; // the spot itself doesn't qualify
                continue;
            }
            if (i == 0) n = Math.max(1, Math.min(16, group.evalInt(ctx)));
            m.getPersistentData().putBoolean("mobrules_spawner", true);
            level.addFreshEntityWithPassengers(m);
            com.kragnoth.mobrules.RuleEngine.applyRules(m, null, rule);
            if (!persistent) {
                // spawner mobs despawn like normal ones, even if a rule made them persistent
                CompoundTag t = new CompoundTag();
                t.putBoolean("PersistenceRequired", false);
                MobNbt.merge(m, t);
            }
        }
    }

    /** Are there at least n such mobs in the box? Stops counting there. */
    static boolean atLeast(ServerLevel level, AABB box, int n, Predicate<? super Mob> test) {
        if (n <= 0) return true;
        List<Mob> found = new ArrayList<>();
        level.getEntities(EntityTypeTest.forClass(Mob.class), box, test, found, n);
        return found.size() >= n;
    }

    /**
     * Picks one of the valid floors in the column at random, so underground mazes and caves count. Looks for floors
     * first and only runs the costly collision test on random ones until one passes.
     */
    @Nullable
    private BlockPos pickSpot(ServerLevel level, int x, int z, int py, RandomSource r) {
        List<BlockPos> spots = new ArrayList<>();
        int lo = Math.max(level.getMinY() + 1, py - verticalRange), hi = Math.min(level.getMaxY() - 1, py + verticalRange);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = lo; y <= hi; y++) {
            if (isFloor(level, p.set(x, y, z))) spots.add(p.immutable());
        }
        while (!spots.isEmpty()) {
            int i = r.nextInt(spots.size());
            BlockPos at = spots.get(i);
            if (hasRoom(level, at)) return at;
            spots.set(i, spots.getLast());
            spots.removeLast();
        }
        return null;
    }

    private boolean hasRoom(ServerLevel level, BlockPos pos) {
        return level.noCollision(mob.getSpawnAABB(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
    }

    private boolean isFloor(ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        boolean water = here.getFluidState().is(FluidTags.WATER);
        switch (placement) {
            case "water" -> {
                if (!water) return false;
            }
            case "air" -> {
                if (!here.getFluidState().isEmpty()) return false;
            }
            default -> {
                if (!here.getFluidState().isEmpty()) return false;
                BlockPos below = pos.below();
                if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
            }
        }
        return true;
    }
}
