# Meteor Client Scripts

**基于 Meteor Client 0.5.4 的 Minecraft 1.20.1 / Fabric 客户端构建，内置 MCScript 脚本模块系统；一组开箱即用的自动化脚本随仓库 `scripts/` 与发布脚本包单独分发（jar 内不含脚本）。**

**项目版本**：`v0.2.1-alpha` · **作者**：Astrageldon114 · **许可**：GPL-3.0 · **仓库**：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)

> [!WARNING]
> 这是项目的**第三个公开 alpha 版本**（预发布），功能、行为与文档仍可能调整。请先在单人世界或允许自动化的环境中验证，并自行承担使用风险。

---

## 项目简介

**Meteor Client Scripts** 是在 [Meteor Client](https://github.com/MeteorDevelopment/meteor-client) 0.5.4（Minecraft 1.20.1 / Fabric）基础上构建的客户端版本。它在保留 Meteor Client 原有功能的同时，新增了一套完整的游戏内脚本系统 **MCScript**：

- 将 `.mcs` 文本脚本导入为 Meteor 模块，像普通模块一样在 **Modules > Scripts** 中激活、绑定按键和配置参数；
- 在独立的 **Scripts** 页面管理脚本文件（导入、启用、禁用、移除、刷新）；
- 提供面向 Minecraft 客户端自动化的宿主 API，覆盖世界读取、种子生物群系查询、方块交互、Baritone 移动与 Step 步进、Air Jump、物品栏、容器、合成、模块借用、系统/网络/JSON 等能力；
- 提供 4 个示例/自动化脚本与一个共享库，随仓库 `scripts/` 与发布脚本包单独分发；jar 不内嵌脚本，启动时只在脚本目录缺失时创建空目录。

脚本是**客户端进程内的自动化逻辑**，不修改服务端，不需要服务端安装插件或模组。脚本能做什么、能否稳定工作，取决于服务器规则、反作弊、权限与世界保护；请只在允许自动化的单人世界或服务器中使用。

> 本项目与 Meteor Development、Mojang Studios、Microsoft 均无隶属或背书关系；“Meteor Client”及相关名称、代码版权归其各自权利人所有。详见 [NOTICE.md](NOTICE.md)。

---

## 当前版本：v0.2.1-alpha

`v0.2.1-alpha` 是 `v0.2.0-alpha` 之后的**第三个公开 alpha 版本（预发布）**，包含自 `v0.2.0-alpha` 以来的修复与改进：方块/实体选择器 ID 搜索改为仅匹配注册表 path（忽略命名空间），选择器搜索框改用 Minecraft 自带字体，jar 与脚本改为独立分发，`desert_sand_collector.mcs` 更新至 v3.2（卸货返回优先 speed + Air Jump、满背包卸货后按未拾取掉落物决定返回续拾或直接新搜索）。完整变更见 [CHANGELOG.md](CHANGELOG.md)。

| 交付物 | 说明 |
|---|---|
| `meteor-client-0.5.4-scripts.jar` | 构建好的客户端模组（基于 Meteor Client 0.5.4；mod id 仍为 `meteor-client`）；**不含任何脚本或 `libs/`** |
| 脚本包（`scripts/`） | 4 个脚本与 `libs/common.mcs`；与 jar 分离，不内嵌。发布附件为 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`；新安装需复制到脚本目录后 **Refresh → Import Selected** |
| 公开文档 | 本 README、[用户指南](docs/USER_GUIDE.md)、[脚本 API](docs/SCRIPT_API.md)、[架构说明](docs/ARCHITECTURE.md)、[构建指南](docs/BUILDING.md)、[变更日志](CHANGELOG.md)、[NOTICE](NOTICE.md) |

- 基础版本：Meteor Client **0.5.4**
- 游戏版本：Minecraft **1.20.1**（Fabric）
- 构建参数：Fabric Loader `0.14.21`、Fabric API `0.84.0+1.20.1`、Yarn `1.20.1+build.1`
- 运行环境：**Java 17**
- 脚本版本：`desert_sand_collector.mcs` **3.2**（30 个参数，无新增；宿主脚本 API 未变）；其余脚本 **1.0**
- 发布标签：`v0.2.1-alpha`（预发布，见 [GitHub Releases](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.1-alpha)）

> 项目发布版本（`v0.2.1-alpha`）与 jar 的基础版本号（`0.5.4`）是两套编号：jar 文件名中的 `0.5.4` 表示所基于的 Meteor Client 版本；游戏内模组 ID 仍为 `meteor-client`。

---

## 功能特性

### 脚本系统

- **MCScript 语言**：类 C / JavaScript 的小型脚本语言，支持 `function`、`let`、`if/else`、`while`、`for-in`、`switch`、`break/continue`、`return`、`try/catch/finally`、数组/映射、字符串与数学函数、`++` 等；不提供类、Java 互操作或反射。
- **脚本即模块**：导入并启用脚本后，每个脚本在 **Modules > Scripts** 中对应一个模块；左键激活后立即在独立工作线程执行，脚本结束或出错时模块自动取消激活。
- **脚本参数**：通过 `param` 声明生成 Meteor 设置控件（`int`、`double`、`bool`、`string`、`blockPos`、`vec3`、`item`、`itemList`、`blockList`、`stringList`），支持范围校验、持久化与 `.settings` 命令。
- **脚本设置页与详情页**：顶部显示简短摘要；`File` / `Script ID` / `Author` / `Version` 分行显示；**`What does it do?`** 按钮打开独立的纯文本详细说明页；下方为参数、Bind、Chat Feedback、Active。
- **多键 Bind**：模块支持任意键组合（如 `M+C`、`Left Control+Left Shift+1`），左右 Ctrl/Alt/Shift 严格区分，松开任一成员时触发。
- **模块借用（Borrow）**：脚本可临时借用其他 Meteor 模块（如 AutoEat、AutoClicker）的逻辑并覆盖其设置，而不改变模块真实的激活状态与设置；脚本结束自动解除。
- **脚本库导入**：通过 `import "libs/common.mcs";` 复用 `scripts/libs/` 下的共享函数；支持循环导入检测、重复声明报错与库文件行号映射。
- **Baritone 控制**：所有运行中的脚本统一响应 `#stop` / `#cancel` / `#pause` / `#resume`；暂停时冻结脚本等待与超时。
- **方块/实体选择器**：方块设置、方块数据、方块列表选择器与实体类型选择器使用 Minecraft 自带字体显示翻译名称（中文不再空白）；实体行显示真实实体模型图标（非刷怪蛋），按 32×32 裁剪并只渲染可见行。搜索框同样使用 Minecraft 自带字体（文本、占位符、选区与光标），英文及 `石头`、`僵尸` 等中文查询和占位提示 `Search name or ID` 在框内均可见；同时匹配当前语言名称与注册表 ID 的 **path**：ID 搜索忽略所有命名空间（`minecraft:stone` ≡ `stone`、`create:zinc` ≡ `zinc`，查询中的命名空间也会去掉），`minec` 只匹配矿车类 path（不再匹配全部 `minecraft:*`）；不区分大小写，空格按 `_` 处理；精确 > 前缀 > 子串并排在仅名称匹配之前。物品/声音等其他选择器仍仅按名称搜索；列表/分组标题仍为英文；仅选择器搜索框改用 MC 字体（Notebot 等其他输入框仍用 Meteor 字体）。
- **Step 与 Baritone 行走**：`desert_sand_collector` 的 `useStep`（默认 true）在 Meteor Step 已激活时始终视为启用并沿用其设置；否则脚本运行期间借用 Step（高度 1.0）以让 Baritone 直接走上 1 格完整方块而不跳。脚本在 1 格抬升时跳过主动 Air Jump；高沙柱仍用 Air Jump。Step 高度 >1 仅客户端可跨多格（2/5 格实测），Baritone 只规划 1 格，普通服务器会拒绝过高步进。
- **速度与 Baritone 边缘**：`ScriptSpeedControl` 增加同 tick 路径感知限速，在转向、变高度、下降/下落、跑酷/立柱前提前降速（Step 上升 8.0、跳跃上升/下降/转向 5.6、特殊移动 4.5；横偏 >0.40 格限 5.6）；开放直行保持请求速度且绝不超过请求。原有近目标减速/振荡回退保留；仍建议保守速度。
- **卸货返回与中断**：`desert_sand_collector` v3.2 返回 `depositPos`（以及满背包中断后返回触发位置）与搜索阶段游走一致：`speed > 0`、Air Jump 游走启用且目标在表面/露天时优先 speed + Air Jump（按 `airJumpRoamMaxDistance` 分步，空中也按 `speed`）；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone + speed；`speed=0` 时仅高处目标主动 Air Jump。满背包卸货视为流程中断：触发位置附近仍有未拾取沙掉落物（同拾取过滤）时，卸货后返回原位置继续拾取，完成后再开始新搜索；若掉落物已全部拾取则直接新搜索、不返回；恢复拾取再次满背包会再次卸货并返回。
- **日志与调试**：默认 `debug=false` 时，脚本 `log.info`/`log.debug` 与宿主任务诊断（AirJump 拾取、移动/速度、挖掘阶段、选铲等）不写入客户端日志；`log.warn`/`log.error`、启动/校验与运行时错误、脚本 `Started`/`Stopped`、Baritone 暂停/恢复/`#stop` 与脚本目录行仍会记录。`debug=true` 时恢复详细日志（含 v3.2 卸货返回/中断日志）；无 `debug` 参数的脚本只产生警告/错误与生命周期日志。
- **AutoEat 协同**：保持 `auto-eat` 的 `pause-baritone` 开启（默认）；只要有脚本在运行（含静止挖矿），AutoEat 进食会暂停 Baritone 与脚本，结束后恢复，避免切槽冲突。

### 宿主 API

- **世界**：方块读取、区块加载、光照、表面高度、流体安全判断、可采地表沙搜索、种子生物群系/沙漠区域、可达沙、可行走路线估计、洞坑与地下分析、实体/玩家/掉落物查询、方块与实体交互、批量挖掘、容器查找。
- **玩家与移动**：Baritone 寻路（`moveTo` / `moveToXZ`）、短距直走（`walkTo`）、Air Jump 攀爬与拾取飞行（`airJumpTo` / `airJumpPickup`）、可选移动速度覆盖与速度感知边缘限速、步进高度读取（`player.stepHeight`）、洞穴/地下移动保护、停止与清理。
- **物品栏与容器**：槽位读取/查找/交换/装备/丢弃；箱子、陷阱箱、木桶、潜影盒、漏斗、发射器、投掷器及驴/马/羊驼箱的打开、计数、取出与存入。
- **合成**：2×2 与 3×3 工作台合成（`RecipeType.CRAFTING`）。
- **模块管理**：查询、激活、配置、一次性运行与持续借用其他模块。
- **系统能力**：`os`（文件/环境/子进程）、`http`（GET/POST/通用请求/下载）、`json`、`items`、`cache` 与日志/聊天输出（`log.info`/`debug` 受脚本 `debug` 参数门控）。

### 附带自动化脚本

- **Desert Sand Collector v3.2**：沙漠地表沙子自动采集。基于世界种子的 1.20.1 沙漠区域搜索、最近沙簇优先、流水线批量挖掘、脚下竖井下降、步行/Air Jump 掉落物拾取与向下挖沙、容器卸货校验、耐久阈值保护、防洞穴与流体安全、AutoEat/Baritone 协同、Step 协同与速度感知的 Baritone 边缘限速；v3.2 卸货返回优先 speed + Air Jump，满背包卸货后按未拾取掉落物决定返回续拾或直接新搜索（30 个参数，`debug` 控制详细日志）。
- **Loot Collector v1.0**：从指定箱子取出目标物品；若箱子没有，则前往参考点附近最近的有箱驴处取物。
- **String Duper Repair v1.0**：轮询并修复落水式（falling-edge）拉杆绊线刷线机，自动放线、剪切、复位拉杆。
- **Module Borrow Demo v1.0**：演示借用 AutoEat 与 AutoClicker 并恢复其状态。
- **`libs/common.mcs`**：共享辅助库（`sleepTicks`、`moveWithRetry`、`openWithRetry`）。

---

## 包含的脚本

| 文件 | 版本 | 作用 | 需要配置 |
|---|---|---|---|
| `scripts/desert_sand_collector.mcs` | **3.2** | 在 1.20.1 沙漠中自动采集地表沙子、拾取掉落物、卸入容器（含卸货返回与满背包中断续拾） | `worldSeed`、`desertY`、`depositPos`、`containerBlocks`、`minDurability`、`useStep` 等（共 30 个参数） |
| `scripts/loot_collector.mcs` | 1.0 | 从箱子或最近的有箱驴处取出指定物品 | `pos1`、`pos2`、`item` 等 |
| `scripts/string_duper_repair.mcs` | 1.0 | 轮询并修复落水式绊线刷线机 | `pos1`、`pos2`、超时参数等 |
| `scripts/demo_module_borrow.mcs` | 1.0 | 演示 `modules.attach` / `detachAll` 与非侵入式设置覆盖 | 可按需调整阈值与时长 |
| `scripts/libs/common.mcs` | — | 共享辅助函数（不是独立脚本，不出现在 Available 列表） | — |

> 所有附带脚本的 `author` 元数据均为 **Astrageldon114**。
>
> 公开 `scripts/` 中的坐标、世界种子等**默认值均为脱敏占位值**：`worldSeed = "0"`、`depositPos = [0, 64, 0]`，`loot_collector.mcs` 的 `pos1 = [0, 64, 0]` / `pos2 = [4, 64, 0]`，`string_duper_repair.mcs` 的 `pos1 = [0, 64, 0]` / `pos2 = [1, 66, 0]`。首次使用前必须在脚本设置页或 `.settings` 命令中改成你自己的世界/机器/存储位置。

---

## 环境要求

| 项目 | 要求 |
|---|---|
| Minecraft | **1.20.1**（Java Edition） |
| 加载器 | Fabric Loader **0.14.21**（构建使用值；更高版本请自行验证） |
| Fabric API | **0.84.0+1.20.1**（构建使用值） |
| Java | **Java 17** |
| 基础客户端 | Meteor Client **0.5.4**（本 jar 已包含完整客户端与内嵌 Baritone，无需另装原版 Meteor） |
| 脚本 | 随发布脚本包（`meteor-client-scripts-v0.2.1-alpha-scripts.zip`）或仓库 `scripts/` 分发，不含在 jar 内；复制到脚本目录后 **Refresh → Import Selected** |
| 服务端 | 无需插件/模组；客户端功能，服务端仍需允许相应操作 |
| 其他 | 仅客户端；单人世界或允许自动化的多人服务器 |

> 本项目不保证与其他修改客户端、渲染优化或 Baritone 版本完全兼容；如遇冲突请先排除其他模组再反馈。

---

## 安装

1. **备份并移除原版 Meteor Client**：删除或移走 `.minecraft/mods/` 中的 `meteor-client-0.5.4.jar`。
2. **放入本构建**：将发布附件 `meteor-client-0.5.4-scripts.jar` 复制到 `.minecraft/mods/`。
   - **不要同时保留**原版 `meteor-client-0.5.4.jar` 与本 jar：两者 mod id 都是 `meteor-client`，会冲突。
3. **保持 Fabric 环境**：Minecraft 1.20.1、Fabric Loader 与 Fabric API 使用与上表匹配的版本；Baritone 已内嵌在 jar 中，无需额外安装。
4. **启动游戏**：首次启动只会在脚本目录不存在时创建空目录，**不会**自动安装脚本或 `libs/`，也不会改写已有文件。
5. **放入脚本包**：将发布脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录（保留 `libs/` 结构）；复制前首次打开 Scripts 页显示 Available (0) / Imported (0) 属正常。
6. **打开 Scripts 页面**：在 Meteor 菜单栏点击 **Scripts**，点击 **Refresh** 后勾选脚本，点击 **Import Selected** 导入并启用。
7. **从旧版本升级**：直接替换 jar 即可保留配置、脚本目录文件与已导入脚本；jar 不再内嵌脚本，也不会自动覆盖已有脚本。请用发布脚本包（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）替换脚本目录中的旧文件，再在 **Scripts** 页点击 **Refresh**；已有 30 个参数设置会保留，无需新增参数。详见[版本与发布](#版本与发布)。

> 请只在允许客户端自动化的环境使用。脚本不会绕过服务端权限、领地保护或反作弊；相关限制与风险见[安全与合规](#安全与合规)。

### 脚本目录

脚本存放位置：

```
.minecraft/versions/<mcVersion>/meteor-client/scripts/*.mcs
```

例如 1.20.1：

```
.minecraft/versions/1.20.1/meteor-client/scripts/
```

- 若版本目录不存在，会回退到 `.minecraft/meteor-client/scripts/`；若该旧布局目录已存在，也会优先使用。
- **jar 与脚本分离**：jar 内不含任何 `.mcs` 或 `assets/meteor-client/scripts/`；启动只在脚本目录不存在时创建该目录（空），不会自动安装脚本或 `libs/`，不会覆盖已有文件。
- Scripts 页面**只扫描这一层**的 `.mcs` 文件，不递归子目录；`libs/` 下的库不会被列为脚本。
- 共享库放在 `scripts/libs/`，用顶层 `import "libs/common.mcs";` 引入；`loot_collector.mcs` 与 `string_duper_repair.mcs` 依赖 `libs/common.mcs`，复制脚本包时请保留 `scripts/libs/`。
- **升级脚本**：用发布脚本包（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）覆盖脚本目录里的旧文件后点 **Refresh**；已导入脚本的参数设置会保留，30 个参数无新增；其他脚本仍为 1.0，`libs/common.mcs` 未变，无需替换。
- 修改主脚本或 `libs/` 下的库后，在 Scripts 页面点击 **Refresh** 重新加载（运行中的脚本会被重启）。

---

## 快速开始

下面以 **Desert Sand Collector v3.2** 为例，从零跑通一次沙漠采沙。所有坐标与种子均为占位示例，请替换成你自己的数据。

### 1. 准备

- 已按[安装](#安装)把脚本包复制到脚本目录，并在 Scripts 页点击 **Refresh**（新安装必需）。
- 准备一个 **1.20.1 主世界沙漠**（地表为沙；脚本只处理主世界地表沙，不处理洞穴/地下沙）。
- 背包中准备：
  - 一把 **效率 V 的钻石铲或下界合金铲**（主手工具）；
  - 至少一把**备用**效率 V 钻石/下界合金铲（推荐，避免到达耐久阈值后直接停止）；
  - 食物（推荐开启 Meteor AutoEat，并保持其 **`pause-baritone` 开启**）；
  - 足够的空物品栏空间，或提前放好箱子/木桶/潜影盒。
- 确认你的**世界种子**（十进制 64 位整数）与 **`desertY`**（1.20.1 用 `256` 或 `316`，不要用 `64`）。客户端拿不到服务端原始种子，必须自己填写。
- 在存储区附近选一个 `depositPos`，并在 `depositRadius` 范围内放好要用的容器；`containerBlocks` 默认包含箱子、陷阱箱、木桶与全部 17 种潜影盒，漏斗/发射器/投掷器需手动勾选。

### 2. 配置

在 **Scripts** 中导入 `desert_sand_collector.mcs`，然后打开设置页或执行命令修改占位值。示例：

```mcfunction
.settings "script:desert_sand_collector" worldSeed "1234567890"
.settings "script:desert_sand_collector" desertY 256
.settings "script:desert_sand_collector" depositPos [0, 64, 0]
.settings "script:desert_sand_collector" minDurability 100
```

> 以上 `"1234567890"` 与 `[0, 64, 0]` 均为**占位示例**。请填入你自己的世界种子与存储区坐标。
>
> 参数名使用脚本中声明的名称（如 `worldSeed`、`depositPos`）；也可以直接在设置页修改。`worldSeed` 是字符串，请带引号；`depositPos` 是方块坐标；`minDurability` 表示“剩余耐久低于该值时不再开始新方块”；`useStep` 默认 `true`，运行期间借用 Meteor Step（高度 1.0）让 Baritone 直接走上 1 格完整方块，不想脚本启用 Step 时设为 `false`（Meteor Step 已激活时仍会生效）。详见[用户指南](docs/USER_GUIDE.md)中的沙漠采集器章节。

### 3. 启动

1. 站在沙漠中、靠近你要采集的沙地，背包里带好铲子。
2. 打开 **Modules > Scripts**，左键激活 **Desert Sand Collector**；脚本会立即开始运行（无需关闭界面）。
3. 脚本会先校验：玩家位于沙漠群系、种子沙漠图与当前高度一致、背包中存在符合要求的效率 V 铲子。任一不满足会在聊天栏报错并停止。
4. 脚本自动搜索最近的露天沙簇，进入挖掘阶段；满了之后中断当前流程前往 `depositPos` 附近的选中容器卸货：若触发位置附近仍有未拾取沙掉落物，卸货后会先返回原位置继续拾取，再开始新一轮搜索；否则直接开始新搜索。返回优先 speed + Air Jump（需 `speed > 0`、目标在表面/露天）。全部容器已满且背包仍满时正常停止，并提示结果。
5. 需要临时暂停/停止时，在聊天栏输入 Baritone 命令：`#pause` / `#resume` / `#stop`（停止全部运行中的脚本）或直接关闭模块。

### 4. 使用 Scripts 页面（概览）

1. 点击顶栏 **Scripts**，确认顶部 `Folder:` 指向你的脚本目录；若 **Available** 为空，先把脚本包复制到该目录再点击 **Refresh**。
2. 在 **Available** 中勾选 `desert_sand_collector.mcs`，点击 **Import Selected**；导入后会立即启用并创建模块。
3. 在 **Imported** 行可点击 **Settings** 修改参数、**Disable** 移除模块但保留导入与设置、**Remove** 移除导入记录（不删除文件）。
4. 编辑 `.mcs` 或 `libs/` 后点击 **Refresh** 重新加载。
5. 在 **Modules > Scripts** 中左键切换运行、右键打开设置。

更完整的界面说明、脚本语言与全部附带脚本用法见 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

---

## 构建

需要 **JDK 17** 与可访问 Maven/Gradle 仓库的网络。在仓库根目录执行：

```bash
./gradlew build
# 或跳过测试：
./gradlew build -x test
```

构建产物：

```
build/libs/meteor-client-0.5.4-scripts.jar
```

- 构建脚本把 `remapJar` 的文件名固定为 `meteor-client-0.5.4-scripts.jar`；mod id 仍为 `meteor-client`，基础版本 `0.5.4`。
- 首次构建会下载 Gradle 8.1.1、Minecraft 1.20.1、Yarn 映射、Fabric Loader/API 与依赖库，耗时取决于网络。
- Windows 使用 `gradlew.bat build`。
- 更详细的构建参数、依赖版本、脚本包打包与发布流程见 [docs/BUILDING.md](docs/BUILDING.md)。

---

## 目录结构

```
.
├── build.gradle / settings.gradle / gradle.properties / gradlew / gradlew.bat
├── launch/                                # 启动辅助子项目（打包进 jar）
├── src/main/java/                         # 完整 Meteor Client 源码 + MCScript 实现
│   └── meteordevelopment/meteorclient/
│       ├── systems/scripts/lang/          # MCScript 词法/语法/解释器
│       ├── systems/scripts/               # 脚本管理、运行时、参数、导入、Baritone 控制、日志门控
│       ├── systems/scripts/api/           # 宿主 API、客户端 tick 任务、移动速度覆盖/限速
│       ├── systems/modules/ModuleBorrow.java
│       ├── systems/modules/movement/Step.java  # Step 与 Baritone 步进协同
│       ├── mixin/baritone/MovementStepMixin.java # 可步进上升时抑制强制跳跃
│       ├── gui/                           # Scripts 页面、详情页、多键 Bind、选择器字体/搜索框/实体图标
│       └── utils/                         # EntityIcons / EntityIconRenderer（实体选择器图标）
├── src/main/resources/
│   └── fabric.mod.json
├── scripts/                               # 4 个脚本与 libs/common.mcs（随仓库与脚本包分发，不打包进 jar）
├── docs/                                  # 用户指南、脚本 API、架构、构建文档
├── CHANGELOG.md
├── NOTICE.md
├── LICENSE                                # GPL-3.0 完整文本
└── README.md
```

---

## 版本与发布

- **发布标签**：`v0.2.1-alpha`
- **发布日期**：2026-12-25
- **发布类型**：公开预发布（GitHub prerelease）
- **发布渠道**：[GitHub Releases — v0.2.1-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.1-alpha)
- **Release 附件**：
  - `meteor-client-0.5.4-scripts.jar` —— 可直接放入 `.minecraft/mods/` 的客户端模组，不含脚本；
  - `meteor-client-scripts-v0.2.1-alpha-scripts.zip` —— 脚本包（`scripts/` 目录，含 4 个 `.mcs` 与 `libs/common.mcs`），与 jar 分离，供复制到脚本目录、审阅或升级脚本。
- **源码**：完整修改版 Meteor Client 源码随仓库提供（GPL-3.0）；构建说明见 [docs/BUILDING.md](docs/BUILDING.md)。
- **历史版本**：`v0.2.0-alpha` 的 Release 仍可访问（[v0.2.0-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.0-alpha)）；`v0.1.0-alpha` 仅保留源码标签与历史记录，不再提供 Release。

### 从旧版本升级

- 直接替换 `mods/` 中的 jar；不要同时保留原版 Meteor 或旧副本（mod id 冲突）。
- jar 不再内嵌脚本，也不会自动覆盖已有脚本；升级不会删除脚本目录或 `scripts.nbt` 中的导入记录与参数设置。
- 用发布脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）覆盖脚本目录里的旧文件，再在 Scripts 页点击 **Refresh**；已有 30 个参数设置会保留，无需新增参数。
- 其他脚本仍为 1.0，`libs/common.mcs` 未变，无需替换；`loot_collector.mcs`/`string_duper_repair.mcs` 依赖 `scripts/libs/common.mcs`，请保留 `scripts/libs/` 结构。
- 若从 `v0.1.0-alpha` 或更早版本升级且脚本目录为空：请先按[安装](#安装)复制完整 `scripts/` 再 Refresh → Import Selected。
- 详细变更与已知限制见 [CHANGELOG.md](CHANGELOG.md)。

### 版本号说明

| 名称 | 值 | 含义 |
|---|---|---|
| 项目发布版本 | `v0.2.1-alpha` | 本仓库的发布版本线；当前为第三个公开 alpha（预发布） |
| 基础 Meteor 版本 | `0.5.4` | 构建所基于的上游 Meteor Client 版本 |
| 模组 ID | `meteor-client` | 与原版 Meteor Client 相同，二者不可同时安装 |
| jar 文件名 | `meteor-client-0.5.4-scripts.jar` | 由 `build.gradle` 固定；便于识别和替换 |
| Desert Sand Collector | `3.2` | 脚本自身版本，显示在设置页与详情页 |
| 其他附带脚本 | `1.0` | 脚本自身版本 |

后续版本将根据反馈与兼容性需要调整；API 与脚本行为在 alpha 阶段可能变化，请阅读 [CHANGELOG.md](CHANGELOG.md)。反馈问题请通过 GitHub Issues 提交，并附上 Minecraft/Fabric/Java 版本、相关日志与脚本内容（**请先移除其中的服务器地址、种子、坐标等隐私信息**）。

---

## 安全与合规

- **仅客户端**：本模组不会修改服务端、不需要服务端插件；脚本的所有操作都以普通客户端玩家身份发送交互/移动/挖掘请求，服务端仍可拒绝。
- **遵守规则**：请只在**允许客户端自动化**的单人世界或服务器使用。自动挖沙、自动存取容器、自动刷线机等行为可能违反部分服务器的规则；使用前请确认所在服务器政策，并自行承担风险。
- **反作弊与服务器差异**：`speed` 移动速度覆盖、Air Jump、Step 高步进（高度 >1）、连续快速点击（Shift+Click）等依赖服务端接受相应移动/交互包；严格反作弊或自定义服务端可能拉回、拒绝或踢出。请从小范围、保守参数开始验证；不要把 Step 高度设得远高于 1。
- **日志与隐私**：默认 `debug=false` 时不会把脚本详细进度与宿主任务诊断写入客户端日志；开启 `debug=true` 后日志可能包含世界种子、坐标与操作细节。分享日志前请先移除服务器地址、种子、坐标等隐私信息。
- **脚本权限**：脚本在客户端进程内运行，能力等同于客户端模组：`os.exec` 可执行本机命令、`os.writeFile` 可写文件、`http` 可访问网络、`os.readFile` 可读取文件。**只运行你信任的 `.mcs` 文件**；不要导入来源不明的脚本。
- **模块借用**：`modules.attach` 会真实运行被借用模块的逻辑（如 AutoEat 进食、AutoClicker 点击），可能产生实际游戏操作与副作用；请在安全环境使用并在 overrides 中关闭不需要的副作用。
- **备份与测试**：自动化可能因服务端规则、地形、延迟或参数错误导致误挖、误放、物品损失或角色死亡。请先备份世界、在单人/测试环境验证，并从保守参数开始。
- **无担保**：本项目按 GPL-3.0 “按原样”提供，不附带任何明示或默示担保；作者不对使用造成的账号、存档或物品损失负责。
- **无关联声明**：本项目不是 Meteor Development 的官方版本，与 Mojang Studios / Microsoft 亦无关联。

---

## 文档

| 文档 | 内容 |
|---|---|
| [docs/USER_GUIDE.md](docs/USER_GUIDE.md) | 安装、脚本目录与导入、界面（选择器/搜索/日志）、脚本语言入门、附带脚本配置与行为、限制、FAQ |
| [docs/SCRIPT_API.md](docs/SCRIPT_API.md) | 宿主 API 参考：`world`、`player`（含 `stepHeight`）、`inv`、`container`、`craft`、`modules`、`self`、`log`、`os`、`http` 等 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 代码结构、运行模型、解释器、脚本管理与分发、选择器/搜索/图标、Step/速度、客户端任务与扩展方式 |
| [docs/BUILDING.md](docs/BUILDING.md) | 环境准备、Gradle 构建、输出产物、脚本包打包、发布检查 |
| [CHANGELOG.md](CHANGELOG.md) | `v0.2.1-alpha`、`v0.2.0-alpha` 与 `v0.1.0-alpha` 变更内容及已知限制 |
| [NOTICE.md](NOTICE.md) | 上游 Meteor Client 归属、修改说明与第三方组件 |
| [LICENSE](LICENSE) | GPL-3.0 完整许可证文本 |

---

## 致谢与许可

- 感谢 **Meteor Development** 与 Meteor Client 贡献者：本项目的客户端基础、模块系统、Baritone 集成与界面框架来自 [Meteor Client](https://github.com/MeteorDevelopment/meteor-client)（GPL-3.0）。
- 感谢 **Fabric**、**Baritone** 及所有上游依赖项目的维护者。
- MCScript 语言、脚本系统、宿主 API、附带脚本与相关界面扩展由 **Astrageldon114** 实现与维护。
- 本项目以 **GPL-3.0** 发布；完整许可证见 [LICENSE](LICENSE)，修改与归属说明见 [NOTICE.md](NOTICE.md)。
- 仓库地址：[https://github.com/Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)
