# Meteor Client Scripts

**A Minecraft 1.20.1 / Fabric client build based on Meteor Client 0.5.4 with the MCScript scripting system, plus a set of ready-to-use automation scripts.**

**Project version**: `v0.2.2-alpha` · **Author**: Astrageldon114 · **License**: GPL-3.0 · **Repository**: [Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)

> [!WARNING]
> This is a public alpha prerelease; features, behavior and documentation may change. Validate it in a single-player world or in an environment where automation is allowed, and use it at your own risk.

---

## Table of Contents

- [Overview](#overview)
- [Current Version](#current-version)
- [Included Scripts](#included-scripts)
- [Requirements](#requirements)
- [Installation](#installation)
  - [Script Folder](#script-folder)
- [Quick Start: Desert Sand Collector](#quick-start-desert-sand-collector)
  - [1. Preparation](#1-preparation)
  - [2. Configuration](#2-configuration)
  - [3. Start](#3-start)
- [Using the Scripts Page](#using-the-scripts-page)
- [Documentation](#documentation)
- [Security and Compliance](#security-and-compliance)
- [License and Credits](#license-and-credits)

---

## Overview

**Meteor Client Scripts** is a client build on top of [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) 0.5.4 (Minecraft 1.20.1 / Fabric). It keeps Meteor Client's existing features and adds:

- **MCScript**, an in-game scripting system: import `.mcs` text scripts as Meteor modules, then activate, configure, bind and manage them like other modules;
- **A Scripts page** for importing, enabling, disabling, removing and refreshing scripts;
- **Automation support** for world inspection, block and container interaction, inventory, crafting, movement and Baritone pathing;
- **High-speed movement** for Baritone routes used by `#goto` and script movement (details in the [User Guide](docs/USER_GUIDE.md));
- **4 bundled automation scripts and one shared library**, distributed through the release script package and the repository `scripts/` directory.

Scripts are **automation logic inside the client process**. They do not modify the server and require no server-side plugin or mod. What a script can do, and whether it works reliably, depends on the server's rules, anti-cheat, permissions and world protection; use automation only in a single-player world or on a server where it is allowed.

> This project is not affiliated with or endorsed by Meteor Development, Mojang Studios or Microsoft. "Meteor Client" and related names and code belong to their respective owners. See [NOTICE.md](NOTICE.md).

---

## Current Version

`v0.2.2-alpha` is the current public alpha prerelease (released 2026-12-28). This release improves high-speed movement for `#goto` and script movement, updates `desert_sand_collector.mcs`, and updates the scripting APIs and documentation. See [CHANGELOG.md](CHANGELOG.md) for the details.

| Deliverable | Description |
|---|---|
| `meteor-client-0.5.4-scripts.jar` | Built client mod (based on Meteor Client 0.5.4; mod id `meteor-client`) |
| Script package (`scripts/`) | 4 scripts and `libs/common.mcs` in `meteor-client-scripts-v0.2.2-alpha-scripts.zip`; copy into the script folder, then **Refresh → Import Selected** |
| Documentation | This README, [README_CN.md](README_CN.md), [User Guide](docs/USER_GUIDE.md), [Script API](docs/SCRIPT_API.md), [Architecture](docs/ARCHITECTURE.md), [Building](docs/BUILDING.md), [Changelog](CHANGELOG.md) and [Notice](NOTICE.md) |

- Base version: Meteor Client **0.5.4**
- Game version: Minecraft **1.20.1** (Fabric)
- Runtime: **Java 17**
- Release: [GitHub Releases — v0.2.2-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.2-alpha) (prerelease)

---

## Included Scripts

| File | Purpose | Required configuration |
|---|---|---|
| `scripts/desert_sand_collector.mcs` | Automatically collects surface sand in a 1.20.1 desert and stores it in containers | `worldSeed`, `desertY`, `depositPos`, container and durability settings |
| `scripts/loot_collector.mcs` | Takes a target item from a chest, or from the nearest chested donkey | `pos1`, `pos2`, `item` |
| `scripts/string_duper_repair.mcs` | Keeps a falling-edge tripwire string duper repaired | `pos1`, `pos2`, timeout settings |
| `scripts/demo_module_borrow.mcs` | Example: borrows AutoEat/AutoClicker without changing their real settings | Thresholds and duration as needed |
| `scripts/libs/common.mcs` | Shared helper library (not a standalone script) | — |

> Coordinates and world seeds in the public scripts are placeholders; set your own values before use. See the [User Guide](docs/USER_GUIDE.md) for detailed usage, parameters and limitations of each script.

---

## Requirements

| Item | Requirement |
|---|---|
| Minecraft | **1.20.1** (Java Edition) |
| Loader | Fabric Loader **0.14.21** (build value; verify newer versions yourself) |
| Fabric API | **0.84.0+1.20.1** (build value) |
| Java | **Java 17** |
| Base client | Meteor Client **0.5.4** (this jar already contains the full client and embedded Baritone; do not install the upstream Meteor jar alongside it) |
| Scripts | Distributed in the release script package (`meteor-client-scripts-v0.2.2-alpha-scripts.zip`) or the repository `scripts/`; copy them into the script folder, then **Refresh → Import Selected** |
| Server | No server plugin/mod required; the server must still permit the actions a script performs |
| Other | Client-side only; use in a single-player world or on a server where automation is allowed |

> Compatibility with other client modifications, rendering optimizations or Baritone versions is not guaranteed. If you encounter conflicts, remove other mods first before reporting.

---

## Installation

1. **Back up your world and remove the upstream Meteor Client**: delete, move, or rename `.minecraft/mods/meteor-client-0.5.4.jar` so the game will not load it — for example, rename it to `meteor-client-0.5.4.jar.disabled`.
2. **Install this build**: copy `meteor-client-0.5.4-scripts.jar` from the release into `.minecraft/mods/`.
   - **Do not keep** the upstream `meteor-client-0.5.4.jar` alongside this jar: both use the mod id `meteor-client` and will conflict.
3. **Keep the Fabric environment matched**: Minecraft 1.20.1, Fabric Loader and Fabric API matching the versions above; Baritone is embedded in the jar and needs no separate install.
4. **Start the game**: the client creates the script folder automatically if it does not exist.
5. **Add the script package**: copy the 4 `.mcs` files and `libs/common.mcs` from `meteor-client-scripts-v0.2.2-alpha-scripts.zip` (or the repository `scripts/`) into the script folder, keeping the `libs/` structure.
6. **Open the Scripts page**: click **Scripts** in the Meteor menu bar, click **Refresh**, select the scripts and click **Import Selected** to import and enable them.

> Use this only where client automation is allowed. Scripts do not bypass server permissions, land protection or anti-cheat; see [Security and Compliance](#security-and-compliance) for limits and risks.

### Script Folder

Scripts live under the current version directory:

```
.minecraft/versions/<mcVersion>/meteor-client/scripts/*.mcs
```

For example, for 1.20.1:

```
.minecraft/versions/1.20.1/meteor-client/scripts/
```

- If the version directory does not exist, the client falls back to `.minecraft/meteor-client/scripts/`; if that fallback directory already exists, it is used first.
- The Scripts page scans **only this single level** of `.mcs` files and does not recurse into subdirectories; libraries under `libs/` are not listed as scripts.
- Shared libraries live in `scripts/libs/` and are imported with a top-level `import "libs/common.mcs";`. `loot_collector.mcs` and `string_duper_repair.mcs` depend on `libs/common.mcs`, so keep `scripts/libs/` when copying the script package.
- To update a script, replace its `.mcs` file in the script folder and click **Refresh**; existing parameter settings are kept. After editing a library under `libs/`, click **Refresh** as well (running scripts restart).

---

## Quick Start: Desert Sand Collector

The example below runs **Desert Sand Collector** from scratch. All coordinates and seeds are placeholders; replace them with your own values.

### 1. Preparation

- The script package is copied into the script folder and **Refresh** has been clicked on the Scripts page.
- A **1.20.1 Overworld desert** is ready (the script handles Overworld surface sand only, not cave/underground sand).
- Your inventory has:
  - an **Efficiency V diamond or netherite shovel** as the main-hand tool;
  - a **spare** Efficiency V diamond/netherite shovel (recommended, so reaching the durability threshold does not immediately stop the script);
  - food (enabling Meteor AutoEat and keeping its **`pause-baritone`** option enabled is recommended);
  - enough free inventory slots, or containers placed in advance.
- You know your **world seed** (decimal 64-bit integer) and **`desertY`** (use `256` or `316` for 1.20.1; do not use `64`). The client cannot obtain the raw server seed, so you must enter it yourself.
- Choose a `depositPos` near your storage area and place the containers within `depositRadius`. `containerBlocks` defaults to chests, trapped chests, barrels and all shulker boxes; select hoppers, dispensers and droppers manually if you want to use them.

### 2. Configuration

Import `desert_sand_collector.mcs` on the **Scripts** page, then open its settings page or use commands to replace the placeholders. Example:

```mcfunction
.settings "script:desert_sand_collector" worldSeed "1234567890"
.settings "script:desert_sand_collector" desertY 256
.settings "script:desert_sand_collector" depositPos [0, 64, 0]
.settings "script:desert_sand_collector" minDurability 100
.settings "script:desert_sand_collector" speed 12
```

> The seed and coordinates above are **placeholder examples**. Enter your own world seed and storage position. Parameter names match the script declarations; you can also edit them in the settings page. `worldSeed` is a string and needs quotes, while `depositPos` is a block position. See the [User Guide](docs/USER_GUIDE.md) for parameter meanings, defaults and limits.

### 3. Start

1. Stand in the desert near the sand you want to collect, with shovels in your inventory.
2. Open **Modules > Scripts** and left-click **Desert Sand Collector**; the script starts immediately.
3. The script first checks that you are in a desert biome, that the seed-based desert map agrees with the current height, and that a matching Efficiency V shovel is in the inventory. If a check fails, it reports an error in chat and stops.
4. The script searches for the nearest exposed sand cluster and starts mining. When your inventory fills, it goes to a selected container near `depositPos`. If unpicked sand drops remain near the spot where the inventory filled, it returns there after depositing to continue pickup, then resumes searching. If every selected container is full and your inventory is still full, it stops normally and reports the result.
5. To pause or stop temporarily, use `#pause` / `#resume` in chat, or `#stop` to stop all running scripts; you can also deactivate the module.

---

## Using the Scripts Page

1. Click **Scripts** in the top bar and confirm that `Folder:` points to your script folder. If **Available** is empty, copy the script package into that folder and click **Refresh**.
2. Select `desert_sand_collector.mcs` under **Available** and click **Import Selected**; it is enabled immediately and a module is created.
3. On an **Imported** row, **Settings** edits parameters, **Disable** removes the module but keeps the import and settings, and **Remove** removes the import record without deleting the file.
4. After editing `.mcs` files or `libs/`, click **Refresh** to reload.
5. In **Modules > Scripts**, left-click toggles running and right-click opens settings.

For the full interface description, script language, movement features, bundled scripts, limits and FAQ, see [docs/USER_GUIDE.md](docs/USER_GUIDE.md).

---

## Documentation

| Document | Content |
|---|---|
| [README_CN.md](README_CN.md) | Chinese version of this README |
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | Installation, script folder and import, interface, script language, high-speed movement, bundled scripts, limits and FAQ |
| [docs/SCRIPT_API.md](docs/SCRIPT_API.md) | Host API reference for script authors (`world`, `player`, `inv`, `container`, `craft`, `modules`, `self`, `log`, `os`, `http` and more) |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Code structure, runtime model, interpreter, traversal subsystem, UI extensions and extension points |
| [docs/BUILDING.md](docs/BUILDING.md) | Environment setup, Gradle build, output artifacts, script packaging and release checklist |
| [CHANGELOG.md](CHANGELOG.md) | Current release changes and known limitations |
| [NOTICE.md](NOTICE.md) | Upstream Meteor Client attribution, modifications and third-party components |
| [LICENSE](LICENSE) | Full GPL-3.0 license text |


---

## Security and Compliance

- **Client-side only**: this mod does not modify the server and requires no server plugin. Script actions are sent as ordinary client interactions and movement, which the server may still reject.
- **Follow the rules**: use this only in a single-player world or on a server that **allows client automation**. Automatic sand mining, container access, string-duper repair and similar actions may violate some servers' rules; check your server's policy first and use at your own risk.
- **Anti-cheat and server differences**: custom movement speed, Air Jump, large Step heights and rapid clicks rely on the server accepting the corresponding actions; strict anti-cheat or custom servers may pull you back, reject actions or kick you. Start with small, conservative settings.
- **Logs and privacy**: with the default `debug=false`, detailed script progress and host task diagnostics are not written to the client log; with `debug=true`, logs may contain the world seed, coordinates and operation details. Remove server addresses, seeds and coordinates before sharing logs.
- **Script permissions**: scripts run inside the client process with the same capabilities as the mod. They can run local commands, read and write files and access the network through the provided APIs. **Only run `.mcs` files you trust**; do not import scripts from untrusted sources.
- **Module borrowing**: borrowing runs the other module's real logic (for example AutoEat eating or AutoClicker clicking) and may produce real in-game actions; use it in a safe environment and disable unwanted side effects through overrides.
- **Backups and validation**: automation may mis-mine, mis-place, lose items or kill the player due to server rules, terrain, latency or wrong parameters. Back up your world first, validate in a single-player or safe environment, and start with conservative parameters.
- **No warranty**: this project is provided "as is" under GPL-3.0, without any express or implied warranty; the author is not responsible for account, world or item loss.
- **No affiliation**: this project is not an official version of Meteor Development and is not affiliated with Mojang Studios or Microsoft.

---

## License and Credits

- Thanks to **Meteor Development** and Meteor Client contributors: the client base, module system, Baritone integration and UI framework come from [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) (GPL-3.0).
- Thanks to **Fabric**, **Baritone** and all upstream dependency maintainers.
- The MCScript scripting system, bundled scripts and related extensions are implemented and maintained by **Astrageldon114**.
- This project is released under **GPL-3.0**; see [LICENSE](LICENSE) for the full text and [NOTICE.md](NOTICE.md) for modifications and attribution.
- Repository: [https://github.com/Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)
