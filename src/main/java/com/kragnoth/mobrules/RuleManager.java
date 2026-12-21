package com.kragnoth.mobrules;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.kragnoth.mobrules.rule.Rule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import org.jspecify.annotations.Nullable;

/** Loads {@code data/<ns>/mobrules/**.json} on world load and /reload. */
public final class RuleManager extends SimpleJsonResourceReloadListener<JsonElement> {
    private static final Gson GSON = new GsonBuilder().create();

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

    public RuleManager() {
        super(net.minecraft.util.ExtraCodecs.JSON, net.minecraft.resources.FileToIdConverter.json("mobrules"));
    }

    @Override
    protected void apply(Map<Identifier, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        List<Rule> loaded = new ArrayList<>();
        List<String> errs = new ArrayList<>();
        for (Map.Entry<Identifier, JsonElement> f : files.entrySet()) {
            try {
                loaded.addAll(Rule.parseAll(f.getKey(), f.getValue(), getRegistryLookup()));
            } catch (Exception ex) {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                if (!msg.startsWith(f.getKey().toString())) msg = f.getKey() + ": " + msg;
                errs.add(msg);
                MobRules.LOGGER.error("[Mob Rules] Skipping rule {}", msg);
            }
        }
        loaded.sort(Comparator.comparingInt((Rule r) -> -r.priority).thenComparing(r -> r.id.toString()));
        Map<String, Rule> ids = new HashMap<>();
        for (Rule r : loaded) ids.put(r.id.toString(), r);
        Map<String, JsonElement> src = new HashMap<>();
        for (Map.Entry<Identifier, JsonElement> f : files.entrySet()) src.put(f.getKey().toString(), f.getValue());
        rules = List.copyOf(loaded);
        spawners = loaded.stream().filter(r -> r.spawner != null).toList();
        affixes = loaded.stream().filter(r -> r.affix != null).toList();
        byId = Map.copyOf(ids);
        sources = Map.copyOf(src);
        OVERLAY.clear();
        errors = List.copyOf(errs);
        generation++;
        clearTypeCache();
        MobRules.LOGGER.info("[Mob Rules] Loaded {} rule(s){}", loaded.size(), errs.isEmpty() ? "" : ", " + errs.size() + " with errors");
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

    /** The JSON a loaded rule came from (any datapack). */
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
