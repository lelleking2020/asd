# ◆ Amethyst (Fabric, Minecraft 1.21.11)

Anarchy client mod: entity ESP, block ESP, sus-chunk base finder, freecam, and a custom click GUI.

## Build & install
1. Push this folder's contents to a GitHub repo (`build.gradle` at the top level, including the `.github` folder).
2. Open **Actions → Build mod**. When it's green, download **amethyst-jar** under Artifacts.
3. Put `amethyst-x.x.x.jar` and **Fabric API** (1.21.11) in `.minecraft/mods`, then launch with Fabric Loader 1.21.11.

You can also build locally with `./gradlew build` (Java 21). The jar ends up in `build/libs/`.

## Keys (all rebindable in the menu: Settings → Keybinds)
| Key | Action |
|---|---|
| Right Ctrl | Open the Amethyst menu |
| J | Entity ESP |
| I | Block ESP |
| K | Sus Chunks |
| U | Freecam |
| N | Freecam: switch between flying the camera and walking your player |
| `=` / `-` | Freecam speed |
| Z (hold) | Zoom |
| (unbound) | Fullbright, Spotify HUD, tracers, radar, clear cache |

In the menu, click a key chip and press a new key to rebind it. Esc unbinds it, and a mouse button also works.

## Menu
- **Visuals:** Entity ESP, Block ESP (box, tracer and color for each block type)
- **World:** Sus Chunks plus **Detection flags** (turn each signal on or off and set its weight from 0 to 300%)
- **Camera:** Freecam
- **Finds:** every suspicious area with %, coordinates, distance and reasons. Buttons: **Track** (tracer + highlight), **Copy** (coordinates to clipboard), **Ignore**
- **HUD:** watermark, module list, radar
- **Settings:** accent color, keybinds, open the config folder
- Search box: searches every module and setting

## Block ESP: any block
Go to **Visual → Block ESP → Choose blocks...**. It opens a picker with every block in the game:
- The search box at the top right filters by name or id (e.g. `shulker`, `ancient_debris`).
- Click a tile to add or remove that block. Tiles show the block's icon, and you can hover for its name.
- The **Selected** list sets the color and tracer for each block. ✕ removes it.
- **Defaults** restores shulkers, ender chests, spawners, beacons, chests and barrels.

Loaded chunks are rescanned continuously, so placed or broken blocks update within a few seconds.

## Visuals
- **Entity ESP:** glow outline, 2D box or corner box, health bar, labels with distance and HP, tracers
- **Fullbright:** client-side night vision that never touches real potion effects
- **Zoom:** hold Z, with adjustable FOV and smooth camera
- **Theme → Layout → Glow under ESP lines:** a soft glow behind every line

## HUD
- **Spotify:** shows what's playing in the Spotify desktop app, with no login.
  - Windows reads the Spotify window title and shows an animated equalizer.
  - macOS and Linux (playerctl) also show a progress bar.
  - Corner and offset are adjustable.
- **Notifications:** animated pop-ups when a module is turned on or off, a base is found, or a player enters (or leaves) your render distance. Corner, duration and sound are adjustable.

## Sus Chunks: how it works
1. Each scanned chunk gets a score from the enabled flags:
   - **Placed blocks:** storage, shulkers/ender chests, utility, beds, redstone, build blocks, signs/banners, valuables, portals, lights, ice roads (packed/blue ice in the Nether or End)
   - **Entities:** item frames, armor stands, paintings, leads, pets and named mobs, animal farms (8+ of one animal), villager trading halls, dropped items (off by default)
   - **Players seen here:** chunks where you've watched other players move around
   - **Loaded for a long time:** rotated deepslate, kelp grown past worldgen age, geodes with more clusters than buds, grown crops, old pre-1.17 chunks (off by default)
2. **Structure filter:** chunks with bells, spawners, trial chambers, end portal frames, ancient-city blocks, suspicious sand/gravel, crying obsidian, gilded blackstone, or dragon heads keep only *Structure filter keeps*% of their score. That cuts false positives from villages, dungeons, pyramids, ruined portals and bastions.
3. Neighboring suspicious chunks are **merged into one area**, since bases usually span several chunks.
   Area chance = `1 − e^(−total score / sensitivity)`.
4. Every area at or above *Min chance* gets a red square, a beam, and a label (`BASE 87% · 340m` plus its reasons).
   **Underground bases:** the square sits on the ground surface. A dashed shaft runs down to the stuff, and the label says **↓ dig to Y 40 (24 blocks down)**. The Finds page shows the same depth.
5. When an area reaches *Notify at*, you get a chat message with coordinates and a sound, and it's appended to `config/amethyst/finds.txt`.

Entity evidence only exists within entity tracking range, so each chunk remembers it and fades it slowly instead of dropping it when you walk away.

## Freecam
- **Camera mode:** WASD, jump and sneak fly the camera. Your player stays still, so the server sees nothing.
- **Player mode (press N):** WASD walks your real player while the camera stays detached.
  - *Camera follows player* moves the camera along with you.
  - *Mouse turns player* lets you aim and mine while watching from the camera.

## Notes
- Squares, tracers and labels are drawn on the HUD by projecting through the camera. Set *Accessibility → FOV Effects* to 0% so sprinting doesn't shift them.
- Config: `config/amethyst/config.json`. Finds log: `config/amethyst/finds.txt`.
