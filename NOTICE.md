# NOTICE

本文件说明 **Meteor Client Scripts**（仓库：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)，项目版本 `v0.2.3-alpha`）的归属、上游来源、修改内容与第三方组件信息。

## 1. 项目与版权

- **项目名称**：Meteor Client Scripts
- **项目作者 / 维护者**：Astrageldon114（GitHub：[Cosmic-Excalibur](https://github.com/Cosmic-Excalibur)）
- **许可证**：GNU General Public License 第 3 版（GPL-3.0）。完整许可证文本见仓库根目录 [LICENSE](LICENSE)。
- **版权声明**：本项目新增的 MCScript 语言实现、脚本系统、宿主 API、traversal（高速移动）子系统、界面扩展、文档与附带脚本，版权归 Astrageldon114 及相应贡献者所有，并按 GPL-3.0 发布；上游 Meteor Client 及其贡献者的版权归其各自权利人所有。

本项目是在 **Meteor Client 0.5.4** 的基础上构建的修改版本，并非 Meteor Development 的官方发布，也未获得其背书。仓库包含修改后的完整 Meteor Client 源码，以满足 GPL-3.0 对对应源代码提供的要求。

## 2. 上游项目

### Meteor Client

- **项目**：Meteor Client
- **仓库**：<https://github.com/MeteorDevelopment/meteor-client>
- **网站**：<https://meteorclient.com>
- **许可**：GPL-3.0
- **基础版本**：0.5.4（Minecraft 1.20.1 / Fabric）
- **版权与作者**：Copyright (c) Meteor Development；Meteor Client 作者包括 MineGame159、squidoodly、seasnail 及其他贡献者。
- **说明**：本项目保留了 Meteor Client 源码文件中的原始版权与许可证声明。仓库中的客户端主体、模块系统、设置/界面框架、事件总线、Baritone 集成、Mixin 配置、访问拓宽（access widener）、构建脚本与资源，均以上游 Meteor Client 0.5.4 为基础。

上游 Meteor Client 自身包含或依赖的其他项目（例如 Baritone、Fabric API、Orbit、Starscript 等）的版权与许可，归其各自作者与项目所有；相关声明以对应项目的源码、发布包与仓库为准。

## 3. 本项目的主要修改与新增

本项目在 Meteor Client 0.5.4 源码基础上新增或扩展了以下内容（以仓库当前源码为准）：

- **MCScript 语言实现**（`systems/scripts/lang/`）：词法分析、递归下降语法分析、AST/解释器、作用域与环境、内建函数、宿主值接口、运行时错误与取消机制、参数声明解析（含 `group` 参数分组指令、`blockPosList` 坐标列表类型与范围声明）；纯 Java 实现，不依赖脚本引擎，不提供 Java 互操作。
- **脚本管理与运行时**（`systems/scripts/`）：脚本发现/导入/启用/禁用/移除、脚本目录解析与创建缺失目录、`scripts.nbt` 持久化、脚本参数到 Meteor 设置的映射与范围检查（含参数分组到可折叠设置子分区、展开状态持久化与列表参数控件）、库导入展开与行号映射、独立脚本工作线程、暂停/恢复、脚本模块、Baritone 聊天控制；调试日志门控（`ScriptLog`；脚本 `log.info`/`log.debug` 与宿主任务诊断仅在 `debug=true` 时写入，`log.warn`/`log.error`、启动/停止、错误与少量状态行始终记录）。
- **宿主 API**（`systems/scripts/api/`）：`world`（含 `walkRoute`、`containersNear`、按 tick 分片的 `surfaceSand` 扫描、`mine`/`mineBatch` 的工具约束与按最坏情况拆分子批、`placeBatch`/`placeBlocks` 批量放置、在脚本工作线程计算并缓存的 `seedBiome`/`isDesert`/`desertRegion`）、`player`（含只读 `stepHeight`、`moveTo`/`moveToXZ` 的 `0..30` 速度、`airJumpTo`/`airJumpPickup`（`maxLift` 0..64、碰撞按需抬升、`stuckTicks`）、`walkTo`、`sleeping`/`sleepTimer`）、`inv`（含 `bestToolFor(block, minDurability)`、`compact`、`dropLeast`）、`container`、`craft`（批处理 `craft.make`、中断重试与腾位）、`modules`、`self`、`params`、`chat`、`log`、`cache`、`os`、`http`、`json`、`items` 及辅助值类型；Air Jump、直走、拾取飞行等客户端 tick 任务；移动清理、脚本速度覆盖与 Air-Jump 飞行控制、潜行自动管理与服务器 TPS 采样；Step 与 Baritone 步进协同（`Step` 同步 `assumeStep`/`sprintAscends`，`MovementStepMixin` 在可步进 1 格上升时抑制强制跳跃）；后备的速度感知顺序路径跟随器（`BaritoneSpeedFollower`）。
- **耐久语义**：脚本 `minDurability`（默认 1）与宿主 `world.mine`/`world.mineBatch` 的 `toolMinDurability`（默认 1；0 为不检查）均表示工具允许达到的最小剩余耐久；只有剩余耐久大于该值才开新块，`inv.bestToolFor(block, minDurability)` 同样要求剩余耐久大于该值（默认 1）；脚本侧的 `nightPickaxeMinDurability` 是独立的夜间清理选镐阈值（默认 100），不是 `minDurability` 的停点。
- **traversal（高速移动）子系统**（`systems/traversal/`：`TraversalController`、`TraversalRoute`、`TraversalJump`、`TraversalDebug`）：与 Baritone 规划器协作，在 Meteor Speed（Vanilla 且关闭 `only-on-ground`）或脚本 `speed` 生效时按顺序执行自定义目标路径；支持精确节点/转弯/起跳/落地/终点到达、玩家支撑几何（0.6 宽、支撑范围 `-0.3..+1.3`、严格 AABB 重叠、落点余量 0.8）、跑酷与下落空中转向、破坏/放置/Pillar/Downward 委托、水/PILLAR/滑翔/攀爬/载具让出、击退/传送/偏离/振荡检测与有界重规划；规划器设置（`allowParkour`、`allowParkourAscend`、`maxFallHeightNoWater`）仅在控制期间应用并在退出时恢复；可选遥测（默认关闭，启用时写入本地 JSONL 文件）。
- **Baritone 集成 Mixin**（`mixin/baritone/`）：在可步进上升时抑制强制跳跃（`MovementStepMixin`）；观察自定义目标请求与规划（`CustomGoalProcessMixin`）、外部取消（`PathingBehaviorMixin`）；在 `PathExecutor` 的 tick 入口按速度来源接入 traversal，并在不适合接管时交给后备跟随器或 Baritone 原生执行（`PathExecutorSpeedMixin`）。
- **模块借用**（`systems/modules/ModuleBorrow.java` 及相关设置重定向）：在不改变其他模块真实激活状态与设置的前提下，允许脚本临时运行模块逻辑并覆盖设置；脚本停止或取消时由宿主清理本次借用（例如 `jesus`、`high-jump`、`no-fall`、`step`）。
- **界面扩展**：`Scripts` 标签页与脚本管理页面（含复制脚本包提示）、脚本模块设置页（`What does it do?` 与参数/Bind 等）、独立脚本详情页、多键 Bind 编辑控件（`KeyChord`、`WMultiKeybind`），以及 `Modules > Scripts` 分类；参数分组与可折叠子分区（`Setting.section`、`DefaultSettingsWidgetFactory.groupWithSubsections`、`WSection`、`SettingGroup.sectionExpandedStates`），分组标题居中、各分组共享标签列宽以保持控件对齐；`BlockPosListSetting` 与 `WBlockPosEdit` 列表编辑（X/Y/Z、Click、Set Here、Add、Reset）；分层 Meteor GUI（`ScreenLayering`、`WidgetScreen.backgroundScreen`、`MinecraftClientMixin`/`ClientPlayerEntityMixin`）：Meteor GUI 保持在自动打开的容器/物品栏之上，`Esc` 先关闭顶层 GUI，`E` 打开/关闭背景物品栏，仅 `HandledScreen` 子类参与，并在正常启动期对客户端实例判空；方块/实体选择器名称使用 Minecraft 自带字体（`WVanillaLabel`、`WItemWithLabel` 的 vanilla 字体模式、`WEntityWithLabel`），实体选择器显示真实实体模型图标（`EntityIcons`、`EntityIconRenderer`、`WEntityIcon`；按 32×32 裁剪、不使用刷怪蛋），选择器搜索框使用 Minecraft 字体（`WVanillaTextBox`，含占位符、选区、光标与中文查询），搜索同时匹配当前语言名称与注册表 ID 的 path（`Utils.searchId`，忽略命名空间；`LeftRightListSettingScreen` 及方块/实体选择器接入）；同时包含与脚本运行协同相关的宿主行为调整（例如 AutoEat 在脚本运行时的暂停协同、Freecam 的延迟伤害判定、设置窗口坐标编辑与标签页重载行为等）。
- **附带脚本与库**（`scripts/`，随仓库与发布脚本包分发，**不打包进 jar**；jar 内无 `assets/meteor-client/scripts/` 或 `.mcs` 资源）：
  - `desert_sand_collector.mcs`（Desert Sand Collector **3.14**，37 个参数、7 个可折叠分组；含夜间庇护所与黎明高跳、`depositPoints` 存储点列表、Air-Jump 优先游走与高速行走、批量合成/放置、拾取与清理、`minDurability` 停点语义（默认 1；只有剩余耐久大于该值才开新块）以及 `nightPickaxeMinDurability` 独立选镐阈值（默认 100）；默认 `worldSeed="0"` 与 `depositPoints=[]` 为占位值）
  - `loot_collector.mcs`（Loot Collector 1.0）
  - `string_duper_repair.mcs`（String Duper Repair 1.0）
  - `demo_module_borrow.mcs`（Module Borrow Demo 1.0）
  - `libs/common.mcs`（共享辅助库）
  以上脚本与库按 GPL-3.0 发布；公开仓库中的脚本使用占位默认值。
- **文档与构建标识**：公开文档（`README.md`、`README_CN.md`、`CHANGELOG.md`、`NOTICE.md`、`docs/`）；`build.gradle` 将可发布的 remap 产物命名为 `meteor-client-0.5.4-scripts.jar`（模组 ID 仍为 `meteor-client`，基础版本仍为 `0.5.4`）；发布版本 `v0.2.3-alpha` 为预发布，脚本包附件为 `meteor-client-scripts-v0.2.3-alpha-scripts.zip`。

对上游文件的修改保留了原始文件头与版权声明；新增文件同样以 GPL-3.0 发布。

## 4. 第三方组件与运行环境

本项目的构建与运行依赖若干第三方组件；它们各自遵循其项目许可证，本项目不改变这些许可证，也不对其作出额外担保。主要组件包括：

| 组件 | 用途 | 说明 / 项目 |
|---|---|---|
| Minecraft | 游戏本体 | Mojang Studios / Microsoft；本项目不包含游戏本体，仅以模组形式运行 |
| Fabric Loader / Fabric API / Yarn | 模组加载、API 与映射 | <https://fabricmc.net>；各自许可证以项目为准 |
| Baritone | 寻路与移动 | 通过 Meteor Client 集成；<https://github.com/MeteorDevelopment/baritone> |
| Gradle / Fabric Loom | 构建 | <https://gradle.org>、<https://fabricmc.net> |
| MixinExtras、Orbit、Starscript、Discord IPC、Reflections、Netty | 上游 Meteor Client 使用的库 | 以各项目仓库与产物声明为准 |
| Sodium、Lithium、Iris、Indium | 可选的兼容目标（`modCompileOnly`，不随本项目分发） | 以各项目仓库与许可证为准 |

> 仓库的构建配置声明了上游 Meteor Client 的依赖集合；具体版本见 `gradle.properties` 与 `gradle/wrapper/gradle-wrapper.properties`。若项目在后续版本调整依赖或集成方式，以当次发布的源码与构建文件为准。
>
> traversal 子系统与 Baritone Mixin 基于 Meteor Client 内嵌的 Baritone 集成及 Minecraft 客户端自带的物理实现；实体选择器图标使用 Minecraft 客户端自带的实体模型渲染，不随项目分发额外素材。traversal 的可选遥测仅在显式启用时写入本地文件。

## 5. GPL-3.0 与源代码提供

- 本项目整体以 **GPL-3.0** 发布。你可以依据 GPL-3.0 的条款使用、研究、修改与再分发本项目；再分发时必须保留许可证与版权声明、提供对应源代码，并遵循其他 GPL-3.0 义务。
- 本仓库包含修改后的完整 Meteor Client 源码、构建脚本、资源与文档，构成发布 jar 的对应源代码；`scripts/` 中的附带脚本与文档同样随仓库提供，脚本不随 jar 分发。
- 完整许可证文本见 [LICENSE](LICENSE)。
- 本文件不修改、不替代 GPL-3.0；若本文件与 [LICENSE](LICENSE) 存在不一致，以 GPL-3.0 文本为准。

## 6. 免责声明

本项目按“原样”提供，不附带任何明示或默示担保，包括但不限于适销性、特定用途适用性与非侵权担保。使用本项目（尤其是自动化脚本、模块借用、高速移动、`os.exec`、文件读写与网络访问）可能违反部分服务器规则，或造成账号、存档、物品与数据损失；使用者应自行评估并承担全部风险。

本项目与 Meteor Development、Mojang Studios、Microsoft、Fabric 或 Baritone 的维护者不存在隶属、合作或背书关系。所有商标与名称归其各自权利人所有。

## 7. 联系与反馈

- 仓库与问题反馈：<https://github.com/Cosmic-Excalibur/meteor-client-scripts>
- 上游 Meteor Client：<https://github.com/MeteorDevelopment/meteor-client>
- 如发现归属或声明遗漏，请通过仓库 Issues 联系维护者补充。
