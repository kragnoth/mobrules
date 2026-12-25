# Changelog

## 0.10.0 (Minecraft 26.1.2)
- **Armor on illagers.** Pillagers, vindicators, evokers and illusioners show the armor they wear, vanilla or modded, on clients
  that have Mob Rules. Vanilla never draws it. Turn it off with `illagerArmor` in `config/mobrules-client.toml`.
- Equipment with `"mode": "fill_empty"` no longer lowers the drop chance of a piece the mob keeps and is sure to drop, such as a
  raid captain's banner.

## 0.9.0 (Minecraft 26.1.2)
- **Named mobs**: define a custom mob once in `data/<ns>/mobrules_mobs/` and use its id in natural spawns, spawners, riders,
  summons, reinforcements, eggs and commands. It is a normal mob underneath, so clients need nothing extra. See the README.
- `/mobrules mob list|summon|egg|spawner`.
- **Clients no longer need the mod.** Before, NeoForge refused players without it, because the doppelganger is a registered
  mob. Clients now see it as a vanilla mannequin with the player's skin, also when that player is offline. On the server it is
  still `mobrules:doppelganger`: rules, tags, commands, scripts and saved ones work as before.
- Condition `named_mobs`. Ordinary rules skip named mobs without it, unless the mob sets `other_rules`.
- Editor: "New named mob", with its own spawn list and a spawn egg button.

## 0.8.0 (Minecraft 26.1.2)
- Ported to Minecraft 26.1.2 / NeoForge 26.1.2.130 (Java 25). Same features; see `docs/PORT_26.1.2.md`.
- 1.21.1 rules keep working: `generic.` / `player.` attribute ids and the `spawn_egg` spawn type are still accepted.
- `nbt` is merged into the mob's saved data; on 26.1 loading it alone would reset everything it doesn't mention.
- **Changed:** a rule with a `spawner` now only applies to the mobs that spawner makes. Before, every other mob that met
  its conditions got the rule too. For the old behaviour, including rules made with the editor's "Also spawn extra ones"
  checkbox, add `"apply_to_others": true` inside `spawner`.
- Mobs in worlds from 1.21.1 keep the rules they had, instead of being checked again and re-rolling gear and names.
- Custom spawners obey the new `spawn_monsters` gamerule.
- Blocking a spawn no longer leaves its mount or rider behind (camel husks, zombie nautiluses, jockeys).
- `sun_immune` follows 26.1's `monsters_burn` environment attribute.
- Faster spawn checks, `near_blocks` and custom spawners.
- `./gradlew runQaServer`: headless server tests.

## 0.7.1
- Spawner `players` filter: `has_tags` / `lacks_tags` on the player the spawner runs around.

## 0.7.0
- `mobrules:doppelganger`: a copy of a player with their skin and copies of their equipped gear (never dropped); melee, or a bow if it holds one.
- `/mobrules doppelganger <player> [pos] [tag]`.

## 0.6.1
- `affix_set`: many affixes in one rule file, each loaded as `<file id>/<name>`, with shared pool and conditions.
- `"affix": "Name"` shorthand.

## 0.6.0
- Affixes: affix rules plus `affixes` rollers, with names built from the rolled affixes.
- Abilities: leap, charge, pull, blink, web, summon, slam, shield and buff, each with a wind-up telegraph.
- World events (`data/<ns>/mobrules_events/`), the `events` condition and `/mobrules event start|stop|list`.
- Nemesis: mobs that kill a player level up, get a name, taunt their victims and pay out rewards.
- Editor: Powers tab and a "During events" condition.

## 0.5.2
- Simple tab protects hand-written rules it can't edit (mob lists and tags, height ranges with both ends, non-multiply stats) and lists other settings.

## 0.5.1
- Simple tab handles block rules (`spawn.block`).

## 0.5.0 and earlier
- Datapack JSON rules for conditions, attributes, equipment, effects, identity, riders, combat, behavior, loot, boss bars, spawn control and an optional spawner.
- Localhost browser editor with in-game previews, presets and in-place editing of datapacks and kubejs/data.
