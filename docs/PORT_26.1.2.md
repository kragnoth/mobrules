# Mob Rules: 1.21.1 -> 26.1.2

Branch `26.1.2`. Minecraft 26.1.2, NeoForge 26.1.2.130, Java 25, ModDevGradle 2.0.150, Gradle 9.2.1.
Started from `modkit convert` (Portworks: 340 -> 127 javac errors), finished by hand. Type-checks against the
26.1.2 classpath with no errors. **Not run in game yet.**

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

## Worlds upgraded from 1.21.1

- The list of rules applied to a mob is stored differently, so with `processExisting` on (the default) existing mobs
  are checked again. Attribute changes replace the 1.21.1 ones instead of stacking; random gear and names are rolled again.
- World events that were running are forgotten.

## Test in game

1. Editor: mob preview (upright, lit, transparent background, armor), item icons, resource pack switch.
2. `/mobrules doppelganger <player>`: skin, slim arms, armor, bow pose, custom name.
3. A rule with `nbt`, one with `slime_size`, and a spawner without `persistent`: the mob keeps its gear and health.
4. `/mobrules event start`: title, sound, boss bar; save and reload while it runs.
5. Dedicated server start, `/reload`, `/mobrules errors`.
