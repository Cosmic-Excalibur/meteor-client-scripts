# Meteor Client Scripts

**基于 Meteor Client 0.5.4 的 Minecraft 1.20.1 / Fabric 客户端构建，内置 MCScript 脚本系统，并附带一组开箱即用的自动化脚本。**

**项目版本**：`v0.2.2-alpha` · **作者**：Astrageldon114 · **许可**：GPL-3.0 · **仓库**：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)

> [!WARNING]
> 这是公开 alpha 预发布版本；功能、行为与文档仍可能调整。请先在单人世界或允许自动化的环境中验证，并自行承担使用风险。

---

## 目录

- [项目简介](#项目简介)
- [当前版本](#当前版本)
- [包含的脚本](#包含的脚本)
- [环境要求](#环境要求)
- [安装](#安装)
  - [脚本目录](#脚本目录)
- [快速开始](#快速开始)
  - [1. 准备](#1-准备)
  - [2. 配置](#2-配置)
  - [3. 启动](#3-启动)
- [使用 Scripts 页面](#使用-scripts-页面)
- [文档](#文档)
- [安全与合规](#安全与合规)
- [许可与致谢](#许可与致谢)

---

## 项目简介

**Meteor Client Scripts** 是在 [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) 0.5.4（Minecraft 1.20.1 / Fabric）基础上构建的客户端版本。它在保留 Meteor Client 原有功能的同时增加了：

- **MCScript 游戏内脚本系统**：将 `.mcs` 文本脚本导入为 Meteor 模块，然后像普通模块一样激活、配置、绑定和删除；
- **Scripts 页面**：用于导入、启用、禁用、移除和刷新脚本；
- **自动化支持**：覆盖世界查询、方块与容器交互、物品栏、合成、移动与 Baritone 寻路；
- **高速移动**：为 `#goto` 与脚本移动提供更快、更精确的移动（详见[用户指南](docs/USER_GUIDE.md)）；
- **4 个附带自动化脚本与一个共享库**：随发布脚本包与仓库 `scripts/` 目录分发。

脚本是**客户端进程内的自动化逻辑**，不会修改服务端，也不需要服务端安装插件或模组。脚本能做什么、能否稳定工作，取决于服务器规则、反作弊、权限与世界保护；请只在单人世界或允许自动化的服务器上使用。

> 本项目与 Meteor Development、Mojang Studios、Microsoft 均无隶属或背书关系；“Meteor Client”及相关名称、代码版权归其各自权利人所有。详见 [NOTICE.md](NOTICE.md)。

---

## 当前版本

`v0.2.2-alpha` 是当前的公开 alpha 预发布版本（发布于 2026-12-28）。本次更新改进了 `#goto` 与脚本移动的高速移动，更新了 `desert_sand_collector.mcs`，并更新了脚本 API 与文档。详细变更见 [CHANGELOG.md](CHANGELOG.md)。

| 交付物 | 说明 |
|---|---|
| `meteor-client-0.5.4-scripts.jar` | 构建好的客户端模组（基于 Meteor Client 0.5.4；mod id 为 `meteor-client`） |
| 脚本包（`scripts/`） | 4 个脚本与 `libs/common.mcs`，发布附件为 `meteor-client-scripts-v0.2.2-alpha-scripts.zip`；复制到脚本目录后 **Refresh → Import Selected** |
| 文档 | 本 README、[README.md](README.md)（英文）、[用户指南](docs/USER_GUIDE.md)、[脚本 API](docs/SCRIPT_API.md)、[架构说明](docs/ARCHITECTURE.md)、[构建指南](docs/BUILDING.md)、[变更记录](CHANGELOG.md) 与 [声明](NOTICE.md) |

- 基础版本：Meteor Client **0.5.4**
- 游戏版本：Minecraft **1.20.1**（Fabric）
- 运行环境：**Java 17**
- 发布页：[GitHub Releases — v0.2.2-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.2-alpha)（预发布）

---

## 包含的脚本

| 文件 | 用途 | 需要配置 |
|---|---|---|
| `scripts/desert_sand_collector.mcs` | 在 1.20.1 沙漠中自动采集地表沙子并存入容器 | `worldSeed`、`desertY`、`depositPos`、容器与耐久设置 |
| `scripts/loot_collector.mcs` | 从箱子或最近的带箱驴身上取出指定物品 | `pos1`、`pos2`、`item` |
| `scripts/string_duper_repair.mcs` | 持续修复基于绊线的下落沿刷线机 | `pos1`、`pos2`、超时设置 |
| `scripts/demo_module_borrow.mcs` | 示例：借用 AutoEat/AutoClicker 且不改变其真实设置 | 按需调整阈值与时长 |
| `scripts/libs/common.mcs` | 共享辅助库（不是独立脚本） | — |

> 公开脚本中的坐标与世界种子为占位值，使用前请设置为你自己的值。各脚本的详细用法、参数与限制见[用户指南](docs/USER_GUIDE.md)。

---

## 环境要求

| 项目 | 要求 |
|---|---|
| Minecraft | **1.20.1**（Java 版） |
| 加载器 | Fabric Loader **0.14.21**（构建值；更高版本请自行验证） |
| Fabric API | **0.84.0+1.20.1**（构建值） |
| Java | **Java 17** |
| 基础客户端 | Meteor Client **0.5.4**（本 jar 已包含完整客户端与内嵌 Baritone；不要与原版 Meteor jar 同时安装） |
| 脚本 | 随发布脚本包（`meteor-client-scripts-v0.2.2-alpha-scripts.zip`）或仓库 `scripts/` 分发；复制到脚本目录后 **Refresh → Import Selected** |
| 服务端 | 不需要服务端插件/模组；但服务端仍须允许脚本执行的操作 |
| 其他 | 仅客户端生效；请在单人世界或允许自动化的服务器中使用 |

> 不保证与其他客户端修改、渲染优化或 Baritone 版本完全兼容；如遇冲突请先排除其他模组再反馈。

---

## 安装

1. **备份世界并移除原版 Meteor Client**：删除、移走或重命名 `.minecraft/mods/meteor-client-0.5.4.jar`，使游戏不再加载它——例如重命名为 `meteor-client-0.5.4.jar.disabled`。
2. **放入本构建**：将发布中的 `meteor-client-0.5.4-scripts.jar` 复制到 `.minecraft/mods/`。
   - **不要同时保留**原版 `meteor-client-0.5.4.jar` 与本 jar：两者 mod id 都是 `meteor-client`，会冲突。
3. **保持 Fabric 环境匹配**：Minecraft 1.20.1、Fabric Loader 与 Fabric API 使用与上表匹配的版本；Baritone 已内嵌在 jar 中，无需额外安装。
4. **启动游戏**：客户端会在脚本目录不存在时自动创建该目录。
5. **放入脚本包**：将发布脚本包 `meteor-client-scripts-v0.2.2-alpha-scripts.zip`（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录（保留 `libs/` 结构）。
6. **打开 Scripts 页面**：在 Meteor 菜单栏点击 **Scripts**，点击 **Refresh** 后勾选脚本，点击 **Import Selected** 导入并启用。

> 请只在允许客户端自动化的环境中使用。脚本不会绕过服务端权限、领地保护或反作弊；相关限制与风险见[安全与合规](#安全与合规)。

### 脚本目录

脚本存放位置：

```
.minecraft/versions/<mcVersion>/meteor-client/scripts/*.mcs
```

例如 1.20.1：

```
.minecraft/versions/1.20.1/meteor-client/scripts/
```

- 若版本目录不存在，会回退到 `.minecraft/meteor-client/scripts/`；若该回退目录已存在，也会优先使用。
- Scripts 页面**只扫描这一层**的 `.mcs` 文件，不递归子目录；`libs/` 下的库不会被列为脚本。
- 共享库放在 `scripts/libs/`，用顶层 `import "libs/common.mcs";` 引入；`loot_collector.mcs` 与 `string_duper_repair.mcs` 依赖 `libs/common.mcs`，复制脚本包时请保留 `scripts/libs/`。
- 更新脚本时，替换脚本目录中的 `.mcs` 文件后点击 **Refresh**；已有参数设置会保留。修改 `libs/` 下的库后同样点击 **Refresh**（运行中的脚本会重启）。

---

## 快速开始

下面的示例从零开始运行**沙漠采集器**。所有坐标与种子均为占位值，请替换为你自己的值。

### 1. 准备

- 已将脚本包复制到脚本目录，并在 Scripts 页面点击过 **Refresh**。
- 已准备好一个 **1.20.1 主世界沙漠**（脚本只处理主世界地表沙子，不处理洞穴/地下沙子）。
- 背包中已有：
  - 主手使用的**效率 V 钻石铲或下界合金铲**；
  - 一把**备用**效率 V 钻石/下界合金铲（推荐，避免到达耐久阈值后脚本直接停止）；
  - 食物（推荐启用 Meteor AutoEat 并保持其 **`pause-baritone`** 选项开启）；
  - 足够的空物品栏，或提前放好容器。
- 你知道自己的**世界种子**（十进制 64 位整数）与 **`desertY`**（1.20.1 使用 `256` 或 `316`，不要用 `64`）。客户端无法获取服务器原始种子，因此需要你自行填写。
- 选择靠近仓库区的 `depositPos`，并在 `depositRadius` 范围内放好容器。`containerBlocks` 默认选中箱子、陷阱箱、木桶与所有潜影盒；如需使用漏斗、发射器或投掷器，请手动勾选。

### 2. 配置

在 **Scripts** 页面导入 `desert_sand_collector.mcs`，然后打开设置页或用命令替换占位值。示例：

```mcfunction
.settings "script:desert_sand_collector" worldSeed "1234567890"
.settings "script:desert_sand_collector" desertY 256
.settings "script:desert_sand_collector" depositPos [0, 64, 0]
.settings "script:desert_sand_collector" minDurability 100
.settings "script:desert_sand_collector" speed 12
```

> 上面的种子与坐标只是**占位示例**，请填写你自己的世界种子与存沙位置。参数名与脚本中声明的一致，也可以直接在设置页修改。`worldSeed` 是字符串，需要带引号；`depositPos` 是方块坐标。各参数的含义、默认值与限制见[用户指南](docs/USER_GUIDE.md)。

### 3. 启动

1. 站在沙漠中、靠近想采集的沙子，背包中带好铲子。
2. 打开 **Modules > Scripts**，左键点击**沙漠采集器**；脚本会立即开始运行。
3. 脚本会先检查：玩家是否在沙漠群系、种子沙漠图是否与当前高度一致、背包中是否有符合条件的效率 V 铲。任一检查失败都会在聊天栏报错并停止。
4. 脚本会搜索最近的裸露沙簇并开始挖掘。背包满时，它会前往 `depositPos` 附近的选中容器。若背包满的位置附近还有未拾取的沙掉落物，它会在卸货后返回该位置继续拾取，然后再恢复搜索。若所有选中容器都已满且背包仍然满，脚本会正常停止并报告结果。
5. 需要暂停或停止时，在聊天栏输入 `#pause` / `#resume`，或用 `#stop` 停止所有运行中的脚本；也可以直接停用该模块。

---

## 使用 Scripts 页面

1. 点击顶栏的 **Scripts**，确认 `Folder:` 指向你的脚本目录。若 **Available** 为空，把脚本包复制到该目录后点击 **Refresh**。
2. 在 **Available** 下勾选 `desert_sand_collector.mcs`，点击 **Import Selected**；脚本会立即启用并创建对应模块。
3. 在 **Imported** 行中，**Settings** 用于修改参数，**Disable** 会移除模块但保留导入记录与设置，**Remove** 会移除导入记录但不会删除文件。
4. 修改 `.mcs` 文件或 `libs/` 后，点击 **Refresh** 重新加载。
5. 在 **Modules > Scripts** 中，左键切换运行状态，右键打开设置。

界面、脚本语言、移动功能、附带脚本、限制与常见问题详见 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

---

## 文档

| 文档 | 内容 |
|---|---|
| [README.md](README.md) | 本 README 的英文版 |
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | 安装、脚本目录与导入、界面、脚本语言、高速移动、附带脚本、限制与常见问题 |
| [docs/SCRIPT_API.md](docs/SCRIPT_API.md) | 脚本作者使用的宿主 API 参考（`world`、`player`、`inv`、`container`、`craft`、`modules`、`self`、`log`、`os`、`http` 等） |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 代码结构、运行时模型、解释器、traversal 子系统、界面扩展与扩展点 |
| [docs/BUILDING.md](docs/BUILDING.md) | 环境要求、Gradle 构建、产物、脚本打包与发布检查清单 |
| [CHANGELOG.md](CHANGELOG.md) | 当前版本的变更与已知限制 |
| [NOTICE.md](NOTICE.md) | 上游 Meteor Client 归属、修改说明与第三方组件 |
| [LICENSE](LICENSE) | GPL-3.0 完整许可文本 |


---

## 安全与合规

- **仅客户端生效**：本模组不会修改服务端，也不需要服务端插件。脚本操作以普通客户端交互与移动的形式发送，服务端仍可能拒绝。
- **遵守规则**：请只在单人世界或**允许客户端自动化**的服务器上使用。自动挖沙、访问容器、修复刷线机等操作可能违反某些服务器的规则；请先确认服务器政策，风险自负。
- **反作弊与服务器差异**：自定义移动速度、Air Jump、较大的 Step 高度与快速点击都依赖服务端接受相应操作；严格的反作弊或自定义服务端可能将你拉回、拒绝操作或踢出。请从小而保守的设置开始。
- **日志与隐私**：默认 `debug=false` 时，详细的脚本进度与宿主任务诊断不会写入客户端日志；开启 `debug=true` 后，日志可能包含世界种子、坐标与操作细节。分享日志前请移除服务器地址、种子与坐标。
- **脚本权限**：脚本与模组运行在同一客户端进程中，可通过提供的 API 执行本地命令、读写文件与访问网络。**只运行你信任的 `.mcs` 文件**，不要导入来源不明的脚本。
- **模块借用**：借用会真正运行其他模块的逻辑（例如 AutoEat 进食或 AutoClicker 点击），可能产生实际游戏操作；请在安全环境中使用，并通过覆盖设置关闭不需要的副作用。
- **备份与验证**：由于服务器规则、地形、延迟或参数错误，自动化可能挖错、放错、丢失物品或导致角色死亡。请先备份世界，在单人世界或安全环境中验证，并从保守参数开始。
- **无担保**：本项目按 GPL-3.0 “按原样”提供，不附带任何明示或默示担保；作者不对账号、存档或物品损失负责。
- **无隶属关系**：本项目不是 Meteor Development 的官方版本，与 Mojang Studios 或 Microsoft 也无隶属关系。

---

## 许可与致谢

- 感谢 **Meteor Development** 与 Meteor Client 的贡献者：客户端基础、模块系统、Baritone 集成与界面框架来自 [Meteor Client](https://github.com/MeteorDevelopment/meteor-client)（GPL-3.0）。
- 感谢 **Fabric**、**Baritone** 及所有上游依赖的维护者。
- MCScript 脚本系统、附带脚本与相关扩展由 **Astrageldon114** 实现与维护。
- 本项目以 **GPL-3.0** 发布；完整许可文本见 [LICENSE](LICENSE)，修改说明与归属见 [NOTICE.md](NOTICE.md)。
- 仓库：[https://github.com/Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)
