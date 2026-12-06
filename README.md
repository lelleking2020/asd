# Basehunter (Fabric, Minecraft 1.21.11)

Client-side mod for anarchy servers: **ESP**, **Sus Chunks** (base finder with a percentage), and **Freecam**.
Everything can be toggled in the settings screen, and every key can be rebound.

## Build
- **GitHub:** push this folder to a repo. The included Actions workflow builds it; download the jar from the run's *Artifacts*.
- **Locally:** `./gradlew build` (Java 21). The jar ends up in `build/libs/`.

Put the jar plus **Fabric API** into `.minecraft/mods` and launch with Fabric Loader 0.18.1+.

## Default keys
Rebind any of them in *Options → Controls → Key Binds → Basehunter*, or through **Edit keybinds...** in the mod menu.

| Key | Action |
|---|---|
| Right Ctrl | Open settings |
| J | Toggle entity ESP |
| I | Toggle block ESP |
| K | Toggle sus chunks |
| U | Toggle freecam |
| `=` / `-` | Freecam speed up/down (only while flying) |
| (unbound) | Toggle tracers, toggle radar, clear sus-chunk cache |

## Features
**ESP:** forces the vanilla glow outline (visible through walls) on players, hostiles, passives, items, and other entities, with a color for each category. Optional HUD tracers and name/distance labels. Range is adjustable.

**Block ESP:** wireframe boxes on block entities, which the server sends with each chunk. You can turn the box, the tracer and the color on or off for each type in *Blocks & tracers...*. Defaults:

| Block | Box | Tracer |
|---|---|---|
| Shulker boxes, ender chests, spawners, beacons | on | on |
| Chests (incl. trapped), barrels | on | off |
| Hoppers, dispensers/droppers, furnaces, beds | off | off |

**Sus chunks:** scans loaded chunks a few per tick. *What to flag...* lets you switch each signal on or off and set its weight from 0 to 300%:
- **Placed stuff:** storage, shulkers/ender chests, utility blocks, beds/anchors, redstone, build blocks, signs/banners, valuable blocks, portals/obsidian, torches/lights, item frames/armor stands/crystals
- **Rotated deepslate:** worldgen only places deepslate upright, so sideways deepslate means a player put it there
- **Fully grown kelp:** kelp tops at age 24-25. Worldgen tops out lower, so higher ages mean the kelp grew while players kept the chunk loaded
- **Grown amethyst:** geodes generate clusters and bud sizes in similar numbers. Each cluster beyond the number of buds counts as growth
- **Grown crops:** mature wheat, carrots, potatoes, beetroot and nether wart
- **Old chunks (off by default):** stone above y=0 with no copper ore, which means the terrain was generated before 1.17
- **Natural dampeners:** bells, spawners and cobwebs lower the score

In detail, the placed-block signals include:
- shulkers, ender chests, beacons, anvils, enchanting tables, chests, hoppers, beds, signs, banners, redstone, concrete, glass, and other player blocks
- item frames, armor stands, and end crystals

Probability = `1 − e^(−score / sensitivity)`. Bells, spawners, and cobwebs lower the score so villages, dungeons, and mineshafts aren't flagged as often.
Every chunk at or above *Min chance* gets a red square drawn in the world at the height where the stuff was found, with a label like `BASE 87%` and its top reasons (`12 chests, 3 shulkers`). There's also a radar in the top right.
Chunks are rescanned every *Rescan* seconds. Results can be kept after a chunk unloads.

**Freecam:** the camera detaches and flies with your normal movement keys. Sprint makes it faster, jump/sneak move it up and down. Your real player stays put, so the server sees nothing. Your own body stays visible.

## Notes
- The squares, tracers, and labels are drawn on the HUD by projecting world positions through the camera. They don't track dynamic FOV changes (sprinting, speed effects), so set *Accessibility → FOV Effects* to 0% to keep them lined up.
- Scoring only uses what the server actually sends you, so a base hidden underground but inside render distance is still detected, as long as the server doesn't run an anti-xray that masks blocks.
- Weights are in `SusChunks.weightFor()`. Tune them there if you get false positives.
