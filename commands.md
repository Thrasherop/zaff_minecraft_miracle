## Commands

All commands below are defined in `src/main/resources/plugin.yml`.

Note: Bukkit may also show namespaced forms like `/zaffchrimis:zaff` — that’s normal.

## `/zaff` (OP-only)

Manages the `authorized_users_of_zaff` list stored in `plugins/zaffchrimis/config.json`.

### Subcommands

- **`/zaff add <player>`**
  - **Effect**: adds `<player>` to `authorized_users_of_zaff` and saves config
  - **Example**: `/zaff add Zaffiro`

- **`/zaff remove <player>`**
  - **Effect**: removes `<player>` from `authorized_users_of_zaff` and saves config
  - **Example**: `/zaff remove Zaffiro`

- **`/zaff list`**
  - **Effect**: prints the list
  - **Example**: `/zaff list`

## `/invtest` (OP-only)

Testing utilities for the inventory profile system (no teleport logic required).

### Core operations

- **`/invtest save <profile> [player]`**
  - **Effect**: saves the target’s current state into `<profile>.json`
  - **Also**: writes a history snapshot and keeps latest 50
  - **Example**: `/invtest save creative`

- **`/invtest load <profile> [player]`**
  - **Effect**: loads `<profile>.json` and applies it
  - **If missing**: creates a blank profile and applies it
  - **Example**: `/invtest load survival`

- **`/invtest switch <to> [player]`** (recommended)
  - **Effect**:
    - reads active profile from `inventories/<uuid>/state.json`
    - saves current state into that active profile
    - loads `<to>`
    - updates `state.json` to `<to>`
  - **Example**: `/invtest switch creative`

- **`/invtest switchforce <to> [player]`**
  - Same as `switch`, but bypasses safety checks (use carefully).
  - **Example**: `/invtest switchforce survival`

### Debug / escape hatch operations

- **`/invtest swap <from> <to> [player]`** (debug)
  - **Effect**: saves current state into `<from>` then loads `<to>`
  - **Safety**: will refuse if persisted active profile != `<from>`
  - **Example**: `/invtest swap survival creative`

- **`/invtest swapforce <from> <to> [player]`** (debug)
  - **Effect**: same as `swap` but bypasses the active-profile guard (use carefully)
  - **Example**: `/invtest swapforce survival creative`

### State / introspection

- **`/invtest active [player]`**
  - **Effect**: prints active profile from `state.json`
  - **Example**: `/invtest active`

- **`/invtest setactive <profile> [player]`**
  - **Effect**: writes `state.json` to the given profile (no inventory changes)
  - **Example**: `/invtest setactive survival`

- **`/invtest listprofiles [player]`**
  - **Effect**: lists available `<profile>.json` files for that player UUID
  - **Example**: `/invtest listprofiles`

- **`/invtest listhistory <profile> [count] [player]`**
  - **Effect**: lists the most recent history snapshot filenames for the profile
  - **Example**: `/invtest listhistory creative 10`

- **`/invtest restore <profile> [latest|filename] [player]`**
  - **Effect**: restores the profile from history and applies it
  - **Examples**:
    - `/invtest restore creative latest`
    - `/invtest restore creative 1700000000000.json`

## `/getinvprofile`

Shows the player’s current active inventory profile (restart-safe).

### Usage

- **Authorized users** (must be listed in `authorized_users_of_zaff`): `/getinvprofile`
  - prints your active profile
- **Authorized OPs**: `/getinvprofile <player>`
  - prints another online player’s active profile (must be online)
- **Console**: `/getinvprofile <player>`

## `/ztp`

Toggles an authorized player between `survival` and `creative`.

- **Access**: player must be listed in `config.json -> authorized_users_of_zaff`
- **Effect**:
  - saves current state into the active profile
  - loads the other profile
  - switches gamemode to match the target profile (`SURVIVAL`/`CREATIVE`)
  - teleports to the other profile’s last known location (if present)
  - otherwise teleports to the fallback location in `default_locations.json`
  - carries map items between profiles and (if crossing worlds) copies `map_#.dat` data so artwork comes with you
  - if the destination profile has no space (inventory/offhand/ender), extra map copies are skipped (you’ll need to free space and toggle again)

### Examples

- `/ztp`


