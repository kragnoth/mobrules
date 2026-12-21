package com.kragnoth.mobrules;

import com.google.gson.JsonElement;
import com.kragnoth.mobrules.rule.NamedMob;
import com.kragnoth.mobrules.rule.Rule;
import com.kragnoth.mobrules.rule.RuleException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import org.jspecify.annotations.Nullable;

/** Loads {@code data/<ns>/mobrules/**.json} and {@code data/<ns>/mobrules_mobs/**.json} on world load and /reload. */
public final class RuleManager extends SimplePreparableReloadListener<RuleManager.Files> {
    private static volatile List<Rule> rules = List.of();
    private static volatile Map<String, Rule> byId = Map.of();
    private static volatile List<String> errors = List.of();
    private static volatile Map<String, JsonElement> sources = Map.of();
    /** Rules applied by the editor's test spawn before they are saved; cleared on reload. */
    private static final Map<String, Rule> OVERLAY = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile int generation;

    /** Rules that need looking at outside a mob's first check, picked out once per load. */
    private static volatile List<Rule> spawners = List.of(), affixes = List.of();
    /** Rules that could match a mob type, going by its id, tags and category. Server thread only. */
    private static final Map<EntityType<?>, List<Rule>> BY_TYPE = new IdentityHashMap<>(), SPAWN_BY_TYPE = new IdentityHashMap<>();

    /** Custom mobs by id, their base types (known before the files are parsed) and their vanilla spawn list entries. */
    private static volatile Map<Identifier, NamedMob> mobs = Map.of();
    private static volatile Map<Identifier, EntityType<?>> namedTypes = Map.of();
    private static volatile Map<MobCategory, List<NamedMob.Spawn>> spawns = Map.of();
    /** The exact list entry of each spawn, to recognise the one vanilla picked. */
    private static volatile Map<SpawnerData, Identifier> spawnEntries = Map.of();

    record Files(Map<Identifier, JsonElement> rules, Map<Identifier, JsonElement> mobs) {}

    @Override
    protected Files prepare(ResourceManager manager, ProfilerFiller profiler) {
        Files f = new Files(new HashMap<>(), new HashMap<>());
        SimpleJsonResourceReloadListener.scanDirectory(manager, FileToIdConverter.json("mobrules"), makeConditionalOps(), ExtraCodecs.JSON, f.rules);
        SimpleJsonResourceReloadListener.scanDirectory(manager, FileToIdConverter.json("mobrules_mobs"), makeConditionalOps(), ExtraCodecs.JSON, f.mobs);
        return f;
    }

    private static void fail(List<String> errs, String what, Identifier id, Exception ex) {
        String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        if (!msg.startsWith(id.toString())) msg = id + ": " + msg;
        errs.add(msg);
        MobRules.LOGGER.error("[Mob Rules] Skipping {} {}", what, msg);
    }

    /** Named mobs first, as rules and other mobs refer to them. */
    private void loadMobs(Map<Identifier, JsonElement> files, List<String> errs) {
        Map<Identifier, EntityType<?>> types = new HashMap<>();
        Map<Identifier, JsonElement> good = new TreeMap<>();
        files.forEach((id, json) -> {
            try {
                if (!json.isJsonObject()) throw new RuleException(id.toString(), "must be a JSON object");
                if (BuiltInRegistries.ENTITY_TYPE.containsKey(id)) throw new RuleException(id.toString(), "a real mob already has this id");
                types.put(id, NamedMob.baseType(json.getAsJsonObject(), id.toString()));
                good.put(id, json);
            } catch (Exception ex) {
                fail(errs, "mob", id, ex);
            }
        });
        namedTypes = Map.copyOf(types);
        Map<Identifier, NamedMob> loaded = new HashMap<>();
        Map<MobCategory, List<NamedMob.Spawn>> lists = new EnumMap<>(MobCategory.class);
        Map<SpawnerData, Identifier> entries = new IdentityHashMap<>();
        good.forEach((id, json) -> {
            try {
                NamedMob m = NamedMob.parse(id, json, getRegistryLookup());
                if (m == null) return;
                loaded.put(id, m);
                for (NamedMob.Spawn s : m.spawns()) {
                    lists.computeIfAbsent(m.type().getCategory(), k -> new ArrayList<>()).add(s);
                    entries.put(s.entry().value(), id);
                }
            } catch (Exception ex) {
                fail(errs, "mob", id, ex);
            }
        });
        mobs = Map.copyOf(loaded);
        spawns = lists;
        spawnEntries = entries;
    }

    @Override
    protected void apply(Files data, ResourceManager manager, ProfilerFiller profiler) {
        Map<Identifier, JsonElement> files = data.rules;
        List<Rule> loaded = new ArrayList<>();
        List<String> errs = new ArrayList<>();
        loadMobs(data.mobs, errs);
        for (Map.Entry<Identifier, JsonElement> f : files.entrySet()) {
            try {
                for (Rule r : Rule.parseAll(f.getKey(), f.getValue(), getRegistryLookup())) {
                    if (mobs.containsKey(r.id)) throw new RuleException(r.id.toString(), "a named mob already has this id; rename one of them");
                    loaded.add(r);
                }
            } catch (Exception ex) {
                fail(errs, "rule", f.getKey(), ex);
            }
        }
        loaded.sort(Comparator.comparingInt((Rule r) -> -r.priority).thenComparing(r -> r.id.toString()));
        Map<String, Rule> ids = new HashMap<>();
        for (Rule r : loaded) ids.put(r.id.toString(), r);
        mobs.forEach((id, m) -> ids.put(id.toString(), m.rule()));
        Map<String, JsonElement> src = new HashMap<>();
        for (Map.Entry<Identifier, JsonElement> f : files.entrySet()) src.put(f.getKey().toString(), f.getValue());
        data.mobs.forEach((id, json) -> src.put("@" + id, json));
        rules = List.copyOf(loaded);
        spawners = loaded.stream().filter(r -> r.spawner != null).toList();
        affixes = loaded.stream().filter(r -> r.affix != null).toList();
        byId = Map.copyOf(ids);
        sources = Map.copyOf(src);
        OVERLAY.clear();
        errors = List.copyOf(errs);
        generation++;
        clearTypeCache();
        MobRules.LOGGER.info("[Mob Rules] Loaded {} rule(s) and {} named mob(s){}", loaded.size(), mobs.size(), errs.isEmpty() ? "" : ", " + errs.size() + " with errors");
    }

    public static List<Rule> rules() {
        return rules;
    }

    static List<Rule> spawners() {
        return spawners;
    }

    static List<Rule> affixes() {
        return affixes;
    }

    /** Rules to test on a new mob of this type, in order. Leaves out affixes (only ever rolled) and rules that are just for their own spawner's mobs. */
    static List<Rule> forType(EntityType<?> type) {
        List<Rule> l = BY_TYPE.get(type);
        if (l == null) BY_TYPE.put(type, l = rules.stream().filter(r -> !r.onlyOnRequest() && r.conditions.couldMatch(type)).toList());
        return l;
    }

    /** Rules with spawn control that could affect this type. */
    static List<Rule> spawnControl(EntityType<?> type) {
        List<Rule> l = SPAWN_BY_TYPE.get(type);
        if (l == null) SPAWN_BY_TYPE.put(type, l = rules.stream().filter(r -> r.spawn != null && r.conditions.couldMatch(type)).toList());
        return l;
    }

    /** Entity tags are bound after rules load, so this also runs when tags change. */
    static void clearTypeCache() {
        BY_TYPE.clear();
        SPAWN_BY_TYPE.clear();
    }

    @Nullable
    public static Rule get(String id) {
        Rule r = OVERLAY.get(id);
        return r != null ? r : byId.get(id);
    }

    public static Map<Identifier, NamedMob> mobs() {
        return mobs;
    }

    /** What a named mob is based on, or null if there is no such mob. Known while files are still loading. */
    @Nullable
    public static EntityType<?> namedType(Identifier id) {
        return namedTypes.get(id);
    }

    /** The named mob this mob is, or null. */
    @Nullable
    static NamedMob named(Mob mob) {
        Identifier id = mobs.isEmpty() ? null : NamedMob.idOf(mob);
        return id == null ? null : mobs.get(id);
    }

    static List<NamedMob.Spawn> spawns(MobCategory category) {
        return spawns.getOrDefault(category, List.of());
    }

    /** The named mob behind an entry vanilla picked from its spawn list, or null for an ordinary one. */
    @Nullable
    public static Identifier spawnEntry(SpawnerData entry) {
        return spawnEntries.get(entry);
    }

    /** The JSON a loaded rule came from (any datapack); named mobs are listed as "@id". */
    @Nullable
    public static JsonElement source(String id) {
        return sources.get(id);
    }

    public static java.util.Set<String> sourceIds() {
        return sources.keySet();
    }

    public static void putOverlay(Rule rule) {
        OVERLAY.put(rule.id.toString(), rule);
    }

    public static List<String> errors() {
        return errors;
    }

    public static int generation() {
        return generation;
    }
}
