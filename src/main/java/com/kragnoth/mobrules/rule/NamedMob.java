package com.kragnoth.mobrules.rule;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.random.Weighted;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import org.jspecify.annotations.Nullable;

/**
 * A custom mob with an id of its own, from {@code data/<ns>/mobrules_mobs/<name>.json}:
 * <pre>
 * { "mob": "minecraft:zombie",             // what it really is, so players don't need the mod
 *   "name": "Maze Zombie", "attributes": {...}, "equipment": {...}, "loot": {...},   // anything a rule can change
 *   "other_rules": false,                  // also let ordinary rules change it
 *   "spawns": [ { "structures": "pack:maze", "weight": 100, "group": [1, 3], "exclusive": true } ] }
 * </pre>
 * The id works wherever a rule names a mob to spawn. A mob is one of these if it has the scoreboard tag
 * {@code mobrules.mob.<id>}, so spawner blocks, spawn eggs, structure files and /summon can make them too.
 */
public record NamedMob(Identifier id, EntityType<?> type, Rule rule, boolean otherRules, List<Spawn> spawns) {
    private static final String TAG = "mobrules.mob.";
    /** What a place on the vanilla spawn list can ask for: nothing about the mob, as there isn't one yet. */
    private static final Set<String> PLACE = Set.of("dimensions", "biomes", "structures", "height", "light", "sees_sky", "weather",
            "time", "moon_phases", "day", "difficulty", "local_difficulty", "distance_from_spawn", "near_blocks", "events");

    /** One entry on the vanilla spawn list, wherever its conditions pass. */
    public record Spawn(Identifier mob, Conditions where, boolean exclusive, Weighted<SpawnerData> entry) {
        public boolean at(ServerLevel level, BlockPos pos) {
            return where.testPlace(level, pos);
        }
    }

    /** @return null if disabled */
    @Nullable
    public static NamedMob parse(Identifier id, JsonElement e, HolderLookup.Provider registries) {
        String p = id.toString();
        JsonObject o = Json.object(e, p).deepCopy();
        EntityType<?> type = baseType(o, p);
        boolean others = Json.bool(o, "other_rules", false, p);
        List<Spawn> spawns = new ArrayList<>();
        int i = 0;
        for (JsonElement x : Json.list(o.get("spawns"))) spawns.add(parseSpawn(id, type, x, p + ".spawns[" + i++ + "]"));
        for (String k : List.of("mob", "spawns", "other_rules")) o.remove(k);
        for (String k : List.of("conditions", "spawner", "spawn", "affix", "priority", "group", "stop")) {
            if (o.has(k)) throw new RuleException(p + "." + k, "belongs in a rule, not in a named mob" + (k.equals("conditions") ? "; put where it spawns under \"spawns\"" : ""));
        }
        Rule rule = Rule.parse(id, o, registries);
        return rule == null ? null : new NamedMob(id, type, rule, others, List.copyOf(spawns));
    }

    /** Only the vanilla mob it is based on, so files can refer to each other before they are all read. */
    public static EntityType<?> baseType(JsonObject o, String path) {
        String base = Json.string(o, "mob", path);
        if (base == null) throw new RuleException(path, "needs \"mob\", the mob it is based on, e.g. \"minecraft:zombie\"");
        Identifier bid = Identifier.tryParse(base);
        EntityType<?> type = bid == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(bid).orElse(null);
        if (type == null) throw new RuleException(path + ".mob", "unknown mob '" + base + "'");
        if (!DefaultAttributes.hasSupplier(type) || type == EntityType.PLAYER || type == EntityType.ARMOR_STAND) {
            throw new RuleException(path + ".mob", "'" + base + "' is not a mob");
        }
        return type;
    }

    private static Spawn parseSpawn(Identifier id, EntityType<?> type, JsonElement e, String p) {
        JsonObject o = Json.object(e, p).deepCopy();
        int weight = (int) Json.number(o, "weight", 50, p), min = 1, max = 1;
        if (weight < 1) throw new RuleException(p + ".weight", "must be 1 or more");
        if (o.has("group")) {
            JsonElement g = o.get("group");
            try {
                JsonArray a = g.isJsonArray() ? g.getAsJsonArray() : null;
                min = a == null ? g.getAsInt() : a.get(0).getAsInt();
                max = a == null ? min : a.get(1).getAsInt();
            } catch (RuntimeException ex) {
                throw new RuleException(p + ".group", "use a number or [min, max]");
            }
            if (min < 1 || max < min) throw new RuleException(p + ".group", "use a number or [min, max], from 1 up");
        }
        boolean exclusive = Json.bool(o, "exclusive", false, p);
        for (String k : List.of("weight", "group", "exclusive")) o.remove(k);
        Json.checkKeys(o, p, PLACE);
        return new Spawn(id, Conditions.parse(o, p), exclusive, new Weighted<>(new SpawnerData(type, min, max), weight));
    }

    public static String tag(Identifier id) {
        return TAG + id;
    }

    public static void mark(Entity e, Identifier id) {
        e.addTag(tag(id));
    }

    /** The id this mob was made with, whether or not a file for it still exists. */
    @Nullable
    public static Identifier idOf(Entity e) {
        for (String t : e.entityTags()) if (t.startsWith(TAG)) return Identifier.tryParse(t.substring(TAG.length()));
        return null;
    }

    /** "Maze zombie", from the id. */
    public String title() {
        String s = id.getPath().substring(id.getPath().lastIndexOf('/') + 1).replace('_', ' ');
        return s.isEmpty() ? id.toString() : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
