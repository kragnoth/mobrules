# Mob Rules: 1.21.1 -> 26.1.2

Branch `26.1.2`. Minecraft 26.1.2, NeoForge 26.1.2.130, Java 25, ModDevGradle 2.0.150, Gradle 9.2.1.
Started from `modkit convert` (Portworks: 340 -> 127 javac errors), finished by hand. Type-checks against the
26.1.2 classpath with no errors. `./gradlew runQaServer` passes on a headless server; the client side (editor previews,
doppelganger rendering) has not been run.

## Changed

- **Attribute ids:** 26.1 dropped `generic.` / `player.` / `zombie.`. Short names mean `minecraft:<name>`; the old ids
  still resolve, in rules and in the editor.
- **Spawn types:** `spawn_egg` is now `spawn_item_use`; the old name is accepted. New: `load`, `dimension_travel`.
- **Mob saved data** (`rule/MobNbt`): save/load use ValueOutput / ValueInput, and a load resets keys it doesn't find.
  `nbt` and the non-persistent spawner reset are merged into a full save first, as `/data merge` does.
- **`slime_size`:** calls `setSize` / `setPhantomSize` instead of editing saved data.
- **Gear:** `clear` and `drop_chance: all` skip the new saddle slot, so rules don't strip saddles.
- **Time and moon:** day, time and moon phase come from the overworld clock in every dimension, as before.
- **World event state:** a codec-based SavedData, `mobrules:events`.
- **Editor previews and icons** (`editor/OffscreenRenderer`): rewritten on the 26.1 GPU API with the same setup as
  vanilla's picture-in-picture renderers. The PNG comes back asynchronously, so the methods return futures.
- **Doppelganger renderer:** render-state based (`AvatarRenderState`, `PlayerModel`), slim or wide per skin.
- **Editor pack:** `pack.mcmeta` uses `min_format` / `max_format`; packs written by the 1.21.1 editor are updated.

## Spawning on 26.1

- **`spawn_monsters`:** 26.1 split this gamerule off `spawn_mobs`. Custom spawners obey both for monsters.
- **Blocked spawns skip `finalizeSpawn`:** husks (camel husk + parched), drowned (zombie nautilus) and baby
  zombies add their mount or rider to the world there, so blocking only the mob left the rest behind.
- **Sunburn:** vanilla now reads the `gameplay/monsters_burn` environment attribute. `sun_immune` follows it, so it
  works in dimensions that turn burning on or off.
- **New natural spawns** that existing rules may meet: parched, camel husk, zombie horse, zombie nautilus, nautilus.
  Mounts spawned with a husk or drowned carry that mob's spawn type (`natural`), not `jockey`.

## Performance pass

`runQaServer` prints timings. Medians of three runs each on one (noisy) machine, straight port -> now:

| What | Before | Now | How |
|---|---|---|---|
| spawn event, per attempt | 344 ns | 66 ns | rules with spawn control indexed by mob type |
| `near_blocks`, radius 9 | 306 us | 1.8 us | skips chunk sections whose palette has no match |
| custom spawner try, 4 spots | 155 us | 39 us | place conditions before building a mob; collision test only until one passes |
| rules check on a new mob | 0.8 us | 0.8 us | no measurable change with the QA pack's 12 rules; rules are indexed by mob type, `chance` rolls before slow lookups |
| entity tick event | 28 ns | 32 ns | no measurable change; five weak maps became one unsaved attachment on the mob |

- Local difficulty is looked up only when a rule uses it (26.1 made it read an environment attribute).
- Mob counts stop at the cap instead of collecting every mob in range.
- After `/reload`, loaded mobs pick up added or removed ticking parts and boss bars without reloading.
- Rules parse with the reload's own registry lookup; `getRegistryAccess()` is marked for removal.

## Worlds upgraded from 1.21.1

- The list of rules applied to a mob was a bare list; attachments must be compounds now. `mixin/EntityMixin` reads the
  old list when a mob loads, so old mobs aren't checked again. NeoForge may log one type warning per old mob, the first
  time it loads.
- If such a mob is rechecked by hand, attribute changes replace the 1.21.1 ones instead of stacking.
- World events that were running are forgotten.

## Test in game

1. Editor: mob preview (upright, lit, transparent background, armor), item icons, resource pack switch.
2. `/mobrules doppelganger <player>`: skin, slim arms, armor, bow pose, custom name.
3. A rule with `nbt`, one with `slime_size`, and a spawner without `persistent`: the mob keeps its gear and health.
4. `/mobrules event start`: title, sound, boss bar; save and reload while it runs.
5. Dedicated server start, `/reload`, `/mobrules errors`.
6. Armor on a pillager, vindicator, evoker and illusioner: standing, walking, aiming, attacking, casting, riding, arms folded;
   dyed, trimmed and enchanted pieces; a modded suit; `illagerArmor = false`.
