## zaffchrimis

Minecraft (Spigot) plugin that supports **separate inventory “profiles”** per player (e.g. `survival` vs `creative`) and a small config-backed authorization list.

This repo currently contains the **inventory/profile management infrastructure** plus **testing commands**. Teleport/region logic can be layered on top later by calling the profile manager API.

## Features

- **Config JSON** (`config.json`)
  - Stores `authorized_users_of_zaff` as an array of strings
- **Inventory profile system** (per player UUID)
  - Stores/restores:
    - inventory, armor, offhand, ender chest
    - XP (level/total/progress)
    - health + absorption
    - food level + saturation
    - potion effects
    - selected hotbar slot
  - **Crash-safe writes**: writes to `*.tmp` then moves into place
  - **Per-player locking**: prevents interleaved saves/loads/swaps for the same UUID
  - **History**: keeps the most recent **50** snapshots per profile
  - **Restart-safe active state**: persists active profile in `state.json`
  - **Map artwork carryover**:
    - map items are carried between profiles during profile switching
    - if switching between different worlds (via `/ztp`), the plugin copies missing `map_#.dat` files between world `data/` folders so maps render correctly

## File layout (plugin data folder)

When the plugin runs, it writes files under:

- **`plugins/zaffchrimis/config.json`**
  - `{ "authorized_users_of_zaff": ["name1", "name2"] }`

- **`plugins/zaffchrimis/inventories/<uuid>/<profile>.json`**
  - Current saved snapshot for that profile

- **`plugins/zaffchrimis/inventories/<uuid>/<profile>_history/<epochMillis>.json`**
  - Rolling backups (latest 50)

- **`plugins/zaffchrimis/inventories/<uuid>/state.json`**
  - The player’s current active profile (restart-safe)

- **`plugins/zaffchrimis/default_locations.json`**
  - Fallback teleport locations for `survival` and `creative` (used by `/ztp` when a profile has no last location)

## Commands

See `commands.md` for full documentation and examples.

## Building

This project uses Maven and shades Gson into the final jar.

Build:

```powershell
cd "C:\Users\ultra\Desktop\vscode\java\minecraft plugins\zaff_chrimis_miracle\zaffchrimis"
mvn clean package
```

Output jar:
- `target/zaffchrimis-1.0.0.jar`

## Development notes

- Inventory profiles should be switched via `InventoryProfileManager.switchToProfile(...)` for production logic.
- The debug commands include “escape hatch” operations (`swap`, `swapforce`) that can overwrite profiles if used incorrectly—use `switch` in normal operation.


