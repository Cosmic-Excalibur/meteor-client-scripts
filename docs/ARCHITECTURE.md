# Meteor Client Scripts 架构说明

> 项目版本：`v0.2.2-alpha`；基础：Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric）；仓库：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)。
>
> 本文档描述当前源码结构、脚本生命周期、语言实现、运行时/宿主 API、traversal（高速移动）子系统、界面与扩展方式。API 用法见 [SCRIPT_API.md](SCRIPT_API.md)，构建与发布见 [BUILDING.md](BUILDING.md)，语言与使用说明见 [USER_GUIDE.md](USER_GUIDE.md)。

## 1. 总览与包结构

本项目在 Meteor Client 0.5.4 源码基础上新增 MCScript 脚本系统与高速移动（traversal）子系统；模组 ID 仍为 `meteor-client`，jar 名称为 `meteor-client-0.5.4-scripts.jar`。脚本系统与 Meteor 的模块、设置、事件总线、界面和 Baritone 集成，不引入独立脚本引擎或 Java 互操作。

| 位置 | 职责 |
|---|---|
| `systems/scripts/lang/` | 纯 Java（不依赖 Minecraft/Meteor）的 MCScript 语言实现：`Lexer`、`Parser`、`Expr`/`Stmt`/`FunctionDecl`、`Interpreter`、`Values`、`Environment`、`Builtins`/`BuiltinMethods`、`ParamDecl`、`ScriptProgram`、宿主值接口、错误与取消异常、公开入口 `ScriptParser` |
| `systems/scripts/` | `ScriptManager`（发现、导入/启用/禁用/移除、扫描、持久化、tick/断线事件、Baritone 控制协调、调试日志门控判定）、`ScriptDefinition`、`ScriptModule`（Started/Stopped 生命周期日志）、`ScriptRuntime`（取消/错误处理与始终记录的错误日志）、`ScriptParams`、`ScriptImports`、`ScriptBaritoneControl`、`ScriptLog`（宿主任务诊断的 `debug` 门控） |
| `systems/scripts/api/` | 宿主 API 与运行时支撑：`ScriptApi`、`WorldApi`（含 `mine`/`mineBatch` 工具约束与每调用最坏情况预算）、`PlayerApi`（含只读 `stepHeight`、`moveTo`/`moveToXZ` 的 `0..30` 速度、`walkTo`、`airJumpTo`/`airJumpPickup`）、`InventoryApi`、`ContainerApi`/`ContainerValue`、`CraftApi`、`SystemApi`（`os`/`http`/`json`/`items`）、`ModuleValue`、`PosValue`/`VecValue`/`BlockValue`/`EntityValue`/`ItemValue`/`HttpResponseValue`、`ScriptClientTasks`、`ScriptMovement`、`ScriptSpeedControl`（速度覆盖与 traversal 交接）、`BaritoneSpeedFollower`（后备的速度感知顺序跟随器）、`SneakUtils`、`TpsTracker`、`SeedBiomeMap`、`ScriptValues` |
| `systems/traversal/` | 高速移动（traversal）子系统：`TraversalController`（控制来源判定、路线执行、重规划/让出/恢复、规划器设置与遥测）、`TraversalRoute`（由 Baritone `IPath` 构建的路线/节点/分段模型）、`TraversalJump`（速度感知跳跃弧线与落点可行性）、`TraversalDebug`（可选 JSONL 遥测）；待接入的外部取消/自定义目标观察位于 `mixin/baritone/` |
| `mixin/baritone/` | `MovementStepMixin`（可步进 1 格上升时清除 Baritone 强制的 JUMP，水/跑酷/立柱保留）；`CustomGoalProcessMixin`（观察自定义目标请求与规划，按需应用规划器设置）；`PathingBehaviorMixin`（观察外部 `#stop/#cancel` 取消）；`PathExecutorSpeedMixin`（在 `PathExecutor` tick 入口接入 traversal，未接管且未让出时交给后备跟随器，否则由 Baritone 原生执行）；注册于 `meteor-client-baritone.mixins.json` |
| `systems/modules/ModuleBorrow.java`、`systems/modules/movement/Step.java` | 模块借用：设置覆盖、事件订阅、激活判定、一次性执行；Step：步进高度与 Baritone `assumeStep`/`sprintAscends` 动态同步 |
| `gui/` 与 `utils/` | `ScriptsTab`、`ScriptsScreen`、`ScriptDetailsScreen`、`ModuleScreen` 的 Bind 区、`WMultiKeybind`、`KeyChord`、`WBlockPosEdit`；方块/实体选择器：`WVanillaLabel`、`WItemWithLabel`（vanilla 字体）、`WEntityIcon`/`WEntityWithLabel`、`EntityIcons`、`EntityIconRenderer`、选择器搜索框 `WVanillaTextBox`（Minecraft 字体输入框）、搜索辅助 `Utils.searchId`（仅匹配 ID path）、`LeftRightListSettingScreen` 及方块/实体设置页；`Input` 原始按键状态 |
| `mixin/` | `ClientPlayNetworkHandlerMixin`（TPS 采样）等宿主协同 Mixin |
| 宿主协同 | `AutoEat`（`pause-baritone` 与脚本运行协同）、`Freecam`（`toggle-on-damage` 延迟判定）、`Step`（步进与 Baritone 协同）；`ScriptManager` 由 `Systems` 注册并初始化 `ScriptSpeedControl` 等运行时组件；`MeteorClient` 初始化 traversal 控制器 |
| 附带脚本与分发 | `scripts/`（4 个脚本 + `libs/common.mcs`）随仓库与发布脚本包分发，不打包进 jar；脚本默认值使用占位值 |

附带脚本：`desert_sand_collector.mcs`（**3.7**，31 个参数；含 traversal 协同、`roamWalkFirst`、`speed` 0..30、耐久最坏情况子批、记住已满容器、Air-Jump 飞行边界处理、卸货返回与中断续拾）、`loot_collector.mcs`（1.0）、`string_duper_repair.mcs`（1.0）、`demo_module_borrow.mcs`（1.0）与共享库 `libs/common.mcs`。`scripts/` 可直接打包为脚本包或复制到脚本目录后 Refresh → Import Selected。

**脚本 3.7（`desert_sand_collector.mcs`）要点**

- 参数与配置：`worldSeed`/`desertY`/`depositPos`/`containerBlocks` 等由用户配置；`speed` 0..30（Baritone/traversal 全用，直走/Air-Jump 截到 20）；`roamWalkFirst` 默认 `true`。
- `roamTravelTo()`：先用 `world.walkRoute` 判定简单/复杂路线；简单路线直接走（短距 `walkTo`，长距 `roamMoveXZ`）；复杂路线在 `roamWalkFirst=true` 时先 `roamMoveXZ`（Baritone/traversal），失败再 `roamAirFlightTo`；`roamWalkFirst=false` 时复杂路线直接 Air-Jump 飞行。主动 Air-Jump 爬高与高沙柱捷径保留为回退/补充。
- 耐久：所有挖沙阶段统一走最坏情况子批（`D - N >= M - 1` 整批，否则每子批 `D - M + 1`，子批间等待服务器同步并重读耐久）；`D - M + 1 <= 0` 时切换备用铲或报错；宿主侧 `mineBatch` 预算与逐块复核作为第二道保护。
- 容器：`depositOrFinish()` 按 `containerBlocks` 与 `depositRadius` 选择容器，逐箱填满并检查 `spaceFor(sand)==0`；本次运行内记住已满容器并在后续卸货跳过；满背包中断时按触发位置附近未拾取掉落物决定是否返回续拾。
- 卸货返回与中断：`roamReturnTo()` 统一处理脱困与返回（`speed > 0` 且 Air Jump 游走启用、目标在表面/露天时优先 speed + Air-Jump；否则 Baritone + speed）；`handleDepositInterruption()` 统计触发位置未拾取沙掉落物并在卸货后返回或直接新搜索。
- 拾取：`walkRoute` 判定简单路线优先步行；其余地面掉落物使用 `airJumpPickup`（巡航、9 列净空采样、撞边先爬升、末段冻结视角、落地跳或 No Fall），落地后仍未拾取则 `digDownForDrop` 与邻位重试；按 `tried` xyz 与 `pickupGiveUpAttempts` 放弃。
- 安全与节奏：洞穴/地下移动中止与脱困、流体安全、`useStep` 借用 Step、AutoEat 暂停协同、`persistCache`/`cacheLifetime`、`debug` 日志门控均按当前脚本实现。

```
命令/界面 ──► ScriptManager ──► ScriptModule ──► ScriptRuntime（脚本线程）
                    │                                  ├─ Interpreter ─► 宿主对象（world/player/...）
                    │                                  ├─ callOnClient ─► 客户端线程
                    │                                  ├─ ScriptClientTasks ─► tick 任务（挖掘/AirJump/直走/拾取）
                    ├─ ScriptImports（import 展开）     ├─ ModuleBorrow（模块借用）
                    ├─ ScriptParams（param ↔ 设置）     ├─ ScriptMovement / ScriptSpeedControl（移动清理/速度）
                    ├─ scripts.nbt（导入/启用/设置）     ├─ ScriptLog（宿主诊断 debug 门控）
                    ├─ ScriptBaritoneControl（#stop/#pause/#resume）
                    └─ ScriptModule（Started/Stopped）  └─ AutoEat / Freecam / Step / Baritone

Baritone 规划 ──► CustomGoalProcessMixin / PathingBehaviorMixin（观察目标/取消）
                         │
                         ▼
              PathExecutorSpeedMixin（PathExecutor tick 入口）
                         │
        ┌────────────────┴─────────────────┐
        ▼                                  ▼
TraversalController（主引擎）        BaritoneSpeedFollower（后备）
  ├─ TraversalRoute（路线/节点/分段）    └─ 普通/特殊移动顺序跟随
  ├─ TraversalJump（跳跃/落点）             （非 Vanilla Speed 等）
  ├─ 委托 Baritone / 让出（水、PILLAR、滑翔、攀爬、载具）
  ├─ 重规划/取消/失败（有界）
  └─ 规划器设置 + 可选 TraversalDebug 遥测
```

**宿主协同要点**

- `AutoEat`：`pause-baritone` 开启时，只要 Baritone 在寻路**或**任一脚本处于激活状态（`ScriptManager.hasRunningScripts()`），开始进食就向 Baritone 发送 `pause`，结束进食后仅在本次由 AutoEat 发出暂停时 `resume`；若 Baritone 已被其他来源暂停（如手动 `#pause`）则跳过，不抢占也不自动恢复。
- `Step` 与 `MovementStepMixin`：`Step` 激活时记录原 `stepHeight`/Baritone `assumeStep`/`sprintAscends`；`onTick` 按 `active-when`/`safe-step` 判断当前是否真正可步进且 `height >= 1`，仅在可步进时设置玩家 `stepHeight`、Baritone `assumeStep=true`、`sprintAscends=false`，否则恢复激活时记录的原值（`onDeactivate` 全部恢复）。`MovementStepMixin` 在 Baritone `Movement.update` 返回时，对“着地、非水/岩浆、实际 stepHeight ≥ 1、非 Parkour/Pillar、上升 1..floor(stepHeight)”的移动清除被强制的 JUMP；水上升、跑酷与立柱保留跳跃。脚本 `useStep` 通过借用/沿用 Step 启用该能力。
- `ScriptSpeedControl`：BARITONE 模式下由 traversal 接管脚本速度（`TraversalController.handlesScriptSpeed()` 为 true 时 `ScriptSpeedControl` 跳过自身水平向量覆盖）；DIRECT/AIR 模式仍由 `ScriptSpeedControl` 以 LOWEST 优先级在 Meteor Speed 之后应用；用户 Speed 模块激活时始终优先。用户 Speed Vanilla 时 traversal 只做限流（同方向缩小 Speed 的水平向量），不写 Speed 设置。
- `Freecam`：`toggle-on-damage` 收到伤害事件后先记录生命/伤害吸收基线，最多等待 4 个客户端 tick；只有生命或吸收实际下降才关闭 Freecam 并提示 `Toggled off because you took damage.`，无生命损失（如 No Fall 生效）时静默忽略；死亡消息（`toggle-on-death`）与离开世界（`toggle-on-log`）分别关闭 Freecam。
- TPS：`ClientPlayNetworkHandlerMixin` 在 `onWorldTimeUpdate` 调用 `TpsTracker.onWorldTime`，按世界时间更新包间隔估计服务端 TPS，并在 `onGameJoin` 重置；`world.clientTps` 由 `ScriptManager` 的 tick 采样计算。上游 `.server`/`.tps` 命令保持原样，与脚本 TPS 估计互不影响。

## 2. 脚本生命周期

### 2.1 发现、目录与脚本分发

- 脚本根目录解析顺序：`<gameDir>/versions/<mcVersion>/meteor-client/scripts`（存在时优先）；否则若 `<gameDir>/meteor-client/scripts` 已存在则使用它；两者都不存在时，若 `versions/<mcVersion>` 目录存在则使用版本目录路径，否则使用 `<gameDir>/meteor-client/scripts`。
- `ScriptManager.init()` 确保脚本目录存在，随后读取 `scripts.nbt`、扫描文件，并为已导入且启用的脚本注册模块。`Scripts` 页面只扫描根目录这一层的 `.mcs`；`libs/` 下的库不列为脚本模块。
- **脚本分发**：脚本随仓库 `scripts/` 与发布脚本包 `meteor-client-scripts-v0.2.2-alpha-scripts.zip` 分发（4 个 `.mcs` + `libs/common.mcs`）；用户复制到脚本目录后 Refresh → Import Selected。
- 每个 `.mcs` 文件解析为 `ScriptDefinition`（文件、ID、解析结果 `ScriptProgram`、导入展开后的行映射、错误、导入/启用状态、关联 `ScriptModule`）。导入展开由 `ScriptImports` 完成：路径相对脚本根目录、同库一次、拒绝循环/越界/缺失、库内禁止 `script`/`param`，并保留原始文件/行号映射；语法或库错误不注册模块，状态显示为 `Error`。

### 2.2 导入、启用、禁用、移除与刷新

- **导入**（`importScript`）：检查解析与参数声明，成功后创建 `ScriptModule`、加入 `Modules` 的 `Scripts` 分类、启用并保存。已导入但被禁用的脚本再次导入会重新启用。
- **禁用**（`disableScript`）：停用并移除模块，但保留导入记录与模块状态快照（设置、Binds 等）；重新启用时恢复参数与绑定，不自动恢复运行。
- **移除**（`removeScript`）：删除导入记录、模块与保存的状态；**不删除磁盘 `.mcs` 文件**。
- **刷新**（`refresh`）：保存状态、快照运行中模块的设置与激活标记、停止并移除全部脚本模块，重新扫描/解析文件，再按导入记录与启用状态重建模块并恢复设置；运行中的脚本会被重启。
- **重命名/缺失处理**：已导入脚本文件暂时缺失时保留占位（仍可恢复导入记录）；未导入的缺失文件不会保留。

| 界面状态 | 含义 | 进入方式 |
|---|---|---|
| `Not imported` / `Error` | 文件存在但未导入，或解析/参数检查失败 | 扫描到新文件 / 导入失败 |
| `Enabled` | 已导入并启用，模块在 `Modules > Scripts` 中，但当前未运行 | 导入、启用、正常结束 |
| `Running` / `Paused` | 脚本线程执行中 / 因 Baritone 暂停而冻结 | 激活模块、`#pause` |
| `Disabled` | 已导入但模块被移除，设置与 Binds 保留 | Disable、运行时手动停用 |
| `Removed` | 导入记录、模块与保存的设置均清除，磁盘文件保留 | Remove |

### 2.3 持久化与参数映射

- `ScriptManager` 是 Meteor 的 `System<ScriptManager>`（`scripts`），状态存于 `<gameDir>/meteor-client/scripts.nbt`（与 Meteor 其他 System 同目录；随 profile 保存/加载）。
- 持久化内容：导入顺序与启用标记（`scripts` 列表）；禁用或暂时缺失脚本的模块标签快照（`tags`，含参数、Binds、Chat Feedback、Active 等）。已启用脚本的模块状态同时由 Meteor 的 `Modules` 系统写入 `modules.nbt`；重启后已启用脚本在 `ScriptManager.init()` 中重新注册，`Modules` 恢复其 Active 标记并在加入世界时激活脚本（主菜单中不启动）。禁用时快照中的 `active` 被置为 false，重新启用/刷新时优先恢复快照，不自动运行。
- `ScriptParams` 把 `param` 声明映射为 Meteor 设置（`int`→整型、`double`→双精度、`bool`、`string`、`blockPos`、`vec3`、`item`、`itemList`、`blockList`、`stringList`），自动生成设置控件并做默认值/范围检查；非法默认值或范围在解析阶段报错，不注册模块。运行中 `params` 读写直接检查并持久化到对应设置；非法写入被拒绝。
- 模块设置页由 Meteor 的 `ModuleScreen` 自动渲染参数、Bind、Chat Feedback、Active；`ScriptModule.getWidget` 追加 `File`/`Script ID`/`Author`/`Version` 与 **`What does it do?`** 按钮，打开 `ScriptDetailsScreen`（读取元数据 `details`，缺省回退 `description`）。

### 2.4 运行、暂停与结束

- 激活 `ScriptModule` 时：`ScriptParams.validateCurrent` 检查当前参数；创建 `ScriptRuntime` 并在 daemon 线程 `Meteor-Script-<scriptId>` 中运行解释器。脚本按顺序执行顶层语句；顶层函数不会自动调用（附带脚本的惯例是定义 `function main()` 并在顶层调用 `main();`）。
- `ScriptRuntime` 负责：客户端线程调度（`callOnClient`）、可取消的 tick/毫秒等待、Baritone 暂停感知、取消与错误汇报、自动停用。脚本线程不直接接触 Minecraft 对象。
- 正常结束：自动取消激活，不显示错误。错误/`fail`/未捕获异常：格式化消息与调用栈（含导入库原文件/行号），聊天栏输入并写日志（即使 `debug=false` 也始终记录），随后自动取消激活。`self.disable()`/`self.stop()` 静默停止。玩家死亡时由 `ScriptManager.onTick` 以 `Player died.` 中止；断线时停止所有脚本并清理运行时。
- 所有结束路径统一执行：取消脚本移动（Baritone、traversal/后备跟随、直走、Air Jump、速度覆盖、输入/疾跑/水平速度、当前方块破坏），恢复 Baritone 的 `allowBreak`/`allowPlace`/`allowParkourPlace` 与 traversal 规划器设置，解除借用模块，关闭本次脚本打开的容器/合成界面；`finally` 仍会执行（但取消不会被 `catch` 捕获）。
- 暂停：`ScriptManager.onTick` 每 tick 读取 `ScriptBaritoneControl.isBaritonePaused()`（Baritone 暂停进程 `Pause/Resume Commands`），同步所有运行中 runtime 的暂停状态并写日志/聊天；暂停期间等待、宿主调用与客户端 tick 任务冻结，超时扣除暂停 tick，`callOnClient` 若在暂停后到达客户端线程则延后为一次性 tick 任务；清理回调 `callOnClientCleanup` 仍立即执行。
- **模块借用生命周期**：`modules.attach` 首次调用时快照模块设置并合并 overrides，必要时订阅事件总线并调用 `onActivate()`；借用期间设置读取走覆盖值，禁止修改/切换该模块；脚本结束、取消、死亡、断线或 `detach`/`detachAll` 时恢复真实订阅与设置；`modules.run` 只执行一次 tick 级逻辑并在结束后还原运行状态。

| 结束路径 | 行为 |
|---|---|
| 顶层语句执行完 | 自动取消激活；不显示错误 |
| 未捕获错误、`fail`/`assert` 失败 | 聊天栏 `[标题] 消息 + 调用栈`、始终写日志、自动取消激活 |
| `self.disable()` / `self.stop()` | 静默停止并取消激活；`finally` 仍执行 |
| 玩家死亡 | 以 `Player died.` 中止并取消激活 |
| 断线/退出世界 | 全部脚本停止、tick 任务清空、借用全部解除 |
| 手动停用 / `#stop`/`#cancel` | 线程取消；`#stop` 统计并提示停止数量 |
| 以上任意路径 | 取消移动/traversal 控制与破坏、恢复 Baritone 设置、解除借用、关闭脚本打开的界面 |

### 2.5 日志与调试（`ScriptLog`）

- **宿主任务诊断**：`ScriptLog.info(...)` 仅在 `ScriptManager.isDebugLoggingEnabled()` 为 true 时写入 `MeteorClient.LOG`；该判定为“存在任一已激活/运行中且自身 `debug` 参数为 true 的脚本”（另检查 runtime）。`PlayerApi` 中 AirJump 拾取、移动/速度、Direct walk 等诊断均走 `ScriptLog.info`。`ScriptLog` 不处理 `warn`/`error`；需要始终记录的日志直接调用 `MeteorClient.LOG`。
- **脚本 `log` 对象**（`ScriptApi.LogValue`）：`log.info`/`log.debug` 按当前 runtime 的 `isDebugEnabled()`（来自该脚本模块的 `debug` 参数）门控，`log.debug` 与 `log.info` 同为 info 级；`log.warn`/`log.error`（别名 `warning`/`err`）始终写入。前缀 `[Script: 标题]`，多个参数以空格连接。
- **始终写入的日志**：
  - `ScriptModule` 在 `onActivate`/`onDeactivate` 写 `[Script: <标题>] Started (<文件> v<版本>).` / `Stopped (...)`；
  - 启动/参数检查错误（`ScriptModule.sendScriptError`）与运行时错误/`fail`/未捕获异常（`ScriptRuntime.sendError`）先 `LOG.error`（游戏中再发聊天），不受 `debug` 影响；
  - `ScriptManager` 的 `Scripts folder: ...`、`Baritone paused/resumed: N running script(s) ...`、`Baritone #stop: ...` 及参数重置等警告；
  - 脚本详细进度（挖掘阶段、选铲、缓存、拾取等）由脚本自身 `log.info` 输出，因此默认 `debug=false` 时同样不写入，只有警告/错误、生命周期与上述状态行保留。
- 开启 `debug=true` 后恢复详细脚本与宿主日志。由于宿主诊断是全局门控，只要有一个运行中脚本开启 `debug`，其他运行中脚本触发的宿主诊断也会被记录；脚本自身的 `log.info`/`log.debug` 仍只按该脚本自己的 `debug` 决定。

## 3. 语言实现（`systems/scripts/lang`）

- 流程：`Lexer`（Token 与位置）→ 递归下降 `Parser` → AST（`Expr`/`Stmt`、`FunctionDecl`、`ParamDecl`、元数据）→ `ScriptProgram` → `Interpreter`。`ScriptParser.parse` 是入口。

```
.mcs 文件 ─► ScriptImports 展开（libs/、行号映射）─► Lexer ─► Parser ─► ScriptProgram(AST+元数据+param)
                                                                         └─► Interpreter ─► 宿主 API / 结果
```

- 值：整数（`Long`）、浮点（`Double`）、布尔、字符串、`null`、列表、映射、宿主值（实现 `ScriptHostValue`）与原生函数（`ScriptNativeFunction`）；相等、真值、类型名与显示由 `Values` 统一处理。
- 作用域：`Environment` 链式作用域，支持块级 `let`、条件/循环/`switch`/`catch`/函数作用域；函数只能声明在顶层，**不是一等值、无闭包**，可递归与互相调用；调用深度上限 256。`try/catch/finally` 中取消异常绕过 `catch` 但仍执行 `finally`。
- 语法包含 `function`、`let`、`if/else`、`while`、`for-in`、`for(;;)`、`switch`、`break/continue`、`return`、`try/catch/finally`、`throw`、`++`/`--`、复合赋值、三元、`??`、成员/下标访问等；`async`/`await` 仅为可读性标记，解释器直接求值操作数，不创建并发。字符串/列表/映射方法由 `BuiltinMethods` 实现，全局内建由 `Builtins` 实现。
- `import` 在解析前由 `ScriptImports` 做源码级展开（`LineMap` 保留原始文件/行号），因此解释器只看到单一程序；库与主脚本共享全局作用域。
- 错误：`ScriptRuntimeError` 携带消息/抛出值与调用栈（`file:line:col`）；`ScriptCancelledException` 用于取消；宿主错误以脚本错误形式抛出，非法宿主调用（未知成员、越界、超时等）给出明确错误提示。
- 无类、无模块命名空间、无 Java 互操作/反射/线程创建；所有外部能力通过宿主对象暴露。

## 4. 运行时与宿主 API

- `ScriptApi` 为每次运行构建全局对象（`world`/`player`/`inv`/`container`/`craft`/`modules`/`self`/`params`/`chat`/`log`/`cache`/`os`/`http`/`json`/`items` 与 `sleep`/`sleepMillis`/`pos`/`blockPos`/`vec`/`vec3`）；`ScriptValues` 统一参数转换（坐标、ID、列表/映射、布尔/数字等）。各命名空间由独立类实现：`WorldApi`、`PlayerApi`、`InventoryApi`、`ContainerApi`、`CraftApi`、`SystemApi`、`ModuleValue`。
- **客户端线程调度**：`ScriptRuntime.callOnClient` 检查取消与暂停，把任务提交到客户端线程并等待结果；暂停在任务真正执行前发生时延后到恢复后；错误/取消经 future 回传。`callOnClientCleanup` 用于取消后的清理。
- **客户端 tick 任务**：`ScriptClientTasks` 维护每 tick 任务队列，由 `ScriptManager.onTick` 驱动，断线清空。承载 `MineBatchTask`（批量流水线挖掘、工具约束与每调用最坏情况耐久预算、逐块复核、流体安全/超时/暂停）、`AirJumpTask`（安全连续或 burst 节奏、按剩余距离夹紧、撞边爬升、视角死区/限速）、`AirJumpPickupTask`（直线飞行/巡航、9 列净空采样、撞边先爬升、末段冻结视角、落地跳与 No Fall）、`DirectWalkTask`（短距直走、自适应步长、低目标不起跳、振荡/卡住/洞穴中止）。任务在暂停时冻结，取消/结束时清理破坏、速度与状态。
- **移动与速度**：`MoveSession` 在脚本线程循环调用客户端快照并驱动 Baritone `GoalNear`/`GoalNearXZ`，处理到达、超时（`<=0` 无限制）、`stallTicks`、`stopOnReachableSand`、净进展/振荡保护、洞穴/地下拒绝与中止；移动期间临时关闭 `allowBreak`/`allowPlace`/`allowParkourPlace`。`ScriptMovement.cancel` 统一取消 Baritone、traversal/后备控制、强制按键、移动输入、疾跑、水平速度与破坏。`ScriptSpeedControl` 以 `PlayerMoveEvent`（LOWEST 优先级）在 Meteor Speed 之后处理 DIRECT/AIR 覆盖；BARITONE 由 traversal 接管（用户 Speed 激活时 traversal 只做限流；脚本速度时 traversal 直控，`ScriptSpeedControl` 让出覆盖）。速度在移动结束/超时/失败/取消时清除。
- **traversal 集成**：`PlayerApi.parseMoveSpeed` 接受 `0..30`；`MoveSession` 在 `speed > 0` 时调用 `ScriptSpeedControl.beginBaritone(speed)` 并设置自定义目标；`CustomGoalProcessMixin`/`PathingBehaviorMixin` 观察目标、规划与外部取消；`PathExecutorSpeedMixin` 在 `PathExecutor` tick 入口调用 traversal，随后按 `isYielding()`/后备跟随器/原生执行器回退。详见 §5。
- **Step 与 Baritone**：`PlayerApi` 暴露只读 `stepHeight`（`getStepHeight()`）。`Step` 每 tick 同步玩家 `stepHeight` 与 Baritone `assumeStep`/`sprintAscends`（仅真实可步进且 `height >= 1` 时设置，否则恢复进入前值；`onDeactivate` 全恢复）；`MovementStepMixin` 在 `Movement.update` 返回时清除可步进 1 格上升的强制 JUMP，水上升/跑酷/立柱保留跳跃。脚本 `useStep` 借用/沿用 Step，并通过 `player.stepHeight` 判断 1 格抬升是否可直接走上。
- **日志**：宿主任务诊断走 `ScriptLog.info`，脚本侧走 `ScriptApi.LogValue`；详细日志的 `debug` 门控、始终记录的错误/生命周期/状态行见 §2.5。错误路径（`sendScriptError`/`sendError`）在 `debug=false` 时仍写日志并在游戏中发聊天。
- **安全机制**：统一可达距离检查（默认 4.5；`mine`/`mineBatch` 上限 6.0）；客户端区块管理器判断加载；3×3×3 邻域/沙柱塌落/上方流体的流体安全；`escapeInfo` 与 `MoveSession`/`DirectWalkTask`/`AirJumpPickupTask` 的洞穴/地下保护；工具约束、`toolMinDurability` 阈值与 `mineBatch` 每调用最坏情况预算（允许跨线块，最低到 `M-1`，失配/预算耗尽返回 `toolLost`/抛错）；`SneakUtils` 自动潜行并恢复；脚本打开的容器/合成界面按 `syncId` 追踪并自动关闭；traversal 规划器设置在退出时恢复。
- **数据与查询**：`SeedBiomeMap` 使用客户端内置的 1.20.1 主世界 multi-noise 数据按种子计算群系与沙漠连通区域；`WorldApi` 提供地表沙段、可采沙、`walkRoute`、`containersNear`、`itemDrops` 等分析；`InventoryApi`/`ContainerApi` 直接操作玩家与容器槽位；`CraftApi` 选择工作台配方并自动开台/收尾。`cache` 是按脚本 ID 隔离的进程内字符串映射，`ModuleBorrow` 通过 `Setting` 重定向与事件总线实现借用，不污染真实状态。

## 5. 高速移动（traversal）子系统

### 5.1 目标、控制来源与优先级

traversal 的设计目标：Baritone 继续负责选路与命令，宿主以实际速度精确执行 Baritone 规划出的自定义目标路径，避免原版动量执行器在高速下的过冲、边缘振荡、远走与假到达。

`TraversalController` 只对 **Baritone 自定义目标路径**工作（`#goto`、`#goal`、`player.moveTo`/`moveToXZ` 等）。控制来源与优先级：

1. **用户 `Speed` 模块（Vanilla 且 `only-on-ground` 关闭）**：`moduleSource` 为真；traversal 以**限流**方式执行：只按系数 `[0,1]` 缩小 Speed 产生的水平向量（同方向、不超过配置的 Speed），不修改 Speed 设置、不改变垂直物理。
2. **脚本速度（用户未启用 Speed）**：`scriptSource` 为真（`ScriptSpeedControl.isBaritoneSpeedActive()`）；traversal 按 `ScriptSpeedControl.getBaritoneSpeed()/20` 直接设置水平向量，`ScriptSpeedControl` 在 `handlesScriptSpeed()` 时跳过自身覆盖，避免双重写入。
3. **用户 Speed 为其他模式**（如 Strafe、only-on-ground 开启）：`controlAvailable` 为假，traversal 不接管；`PathExecutorSpeedMixin` 交给后备 `BaritoneSpeedFollower`。
4. **无速度来源**：原版 `PathExecutor` 执行；`BaritoneSpeedFollower` 也不接管。

用户 Speed 模块始终优先：`scriptSource` 在用户 Speed 激活时直接返回 false。

### 5.2 路线模型与执行

- **路线构建**：`TraversalRoute` 由 Baritone `IPath` 的节点与移动段构建，识别 `TRAVERSE`、`DIAGONAL`、`ASCEND`、`DESCEND`、`FALL`、`PARKOUR`、`PILLAR`、`DOWNWARD` 等类型，并标记关键节点、需要破坏/放置、特殊移动与合成段。`TraversalJump` 用原版跳跃弧线计算给定速度下可跨越距离，并检查候选落点与支撑。
- **速度与输入**：控制器只设置视角与 Baritone 输入（前进/跳跃/刹车），水平速度来自 Speed 或脚本速度；它不写 Speed 设置、不修改垂直物理。`TraversalController` 用 `PlayerMoveEvent` 等事件观察实际速度，并在有需要时对 Speed 的输出做同方向限流（脚本速度时直接设定水平向量）。
- **精确到达**：节点/转弯/起跳/落地/终点按方块中心与真实支撑边缘处理；终点只有在地面满足 `goal.isInGoal(feet)` 时才算完成。玩家 0.6 宽：站立支撑相对方块坐标为 `-0.3..+1.3`（中心 ±0.8），严格 AABB 重叠（`EDGE_OVERLAP_EPS`）才算支撑，边界仅贴面不算；`TraversalJump.LANDING_SLACK = 0.80`；节点/落点到达使用 `supportedOnBlock` 的严格支撑；空中飞越的非关键平地节点在“已越过且正在下落”时计入到达，且 aim 不会在前方尚有节点时回指已越过节点；跳跃起跳使用真实支撑边缘。
- **跑酷与下落**：`PARKOUR` 段由 `TraversalJump` 判断可行性与最大可跨越距离；到达起跳边缘时按速度感知的跳跃弧线起跳，空中转向/刹车落到目标块中心附近。`FALL`/`DESCEND` 段在空中按落点与速度转向，保持原版垂直物理。对不可行的 `PARKOUR`，控制器可切换 `parkourFallback` 并请求 Baritone 重新规划（`allowParkour=false`，由 Baritone 选择搭桥/绕行等方案）。
- **委托**：`needBreak`/`needPlace`、`PILLAR`、`DOWNWARD` 等段交由 Baritone 原生移动逻辑执行（当前段在控制器中记为 `DELEGATE`，限制步长与超时；是否允许破坏/放置由 Baritone 设置决定）。
- **让出**：遇到水、PILLAR、滑翔、攀爬、载具或其他当前速度控制无法可靠驱动的物理状态时，控制器进入 `yield`：不清空 Baritone 输入、不改视角，让原版 `PathExecutor` 接管当前路径；等回到安全地面/可控制状态并达到稳定 tick 后退出让出，按执行器索引或最近节点重新接回。`isYielding()` 同时抑制后备跟随器抢占。
- **规划器设置**：`CustomGoalProcessMixin` 在自定义目标请求与规划时通知控制器；控制器在控制期间临时设置 Baritone 的 `allowParkour`（非 parkour fallback）、`allowParkourAscend`（非 fallback 且速度足够）与 `maxFallHeightNoWater = 4`，并在让出、结束、取消、失败、断线时恢复原值（`restorePlannerSettings`）。
- **映射到公共 API**：`PlayerApi.moveTo`/`moveToXZ` 使用 `GoalNear`/`GoalNearXZ`。控制器对这两类目标正常跟随与到达，但 `TraversalJump` 的合成填坑跳跃只针对 `GoalBlock` 规划；因此脚本层不应依赖 traversal 合成跳跃跨越大缺口，应保留跑酷/Air-Jump 回退。

### 5.3 恢复、重规划与失败

- **击退/传送**：单 tick 位移超过 Speed + 原版物理可解释范围，或竖直跳变 >2 格时，判定为击退/传送，不追逐原路径，按玩家当前位置重新规划（有界）。
- **过期路径**：新规划路径的起点若与实际位置差距过大（原起点/过期规划）会被拒绝并重新规划；让出后接回允许使用执行器索引提示。
- **偏离与振荡**：离路线距离超过阈值并持续一定 tick、短窗口内净位移不足、或重复出现相同路径/位置时触发重新规划；重规划次数按目标有界（`MAX_REPLANS_PER_GOAL`），卡住恢复次数有界（`STUCK_RECOVER_LIMIT`），等待路径超时也有界。达到上限后取消当前路径并让 Baritone 重新规划或失败退出，不会无限循环。
- **取消**：`PathingBehaviorMixin` 观察 `cancelEverything`/`forceCancel`；`#stop`/`#cancel` 与 `stopMoving()` 会取消当前段并清除控制状态；控制器在移动/下落/特殊移动中均可安全取消。
- **失败**：目标在有限重规划内仍不可达、路径持续无效或无法重新接管时，控制器退出，`MoveSession` 返回 false，由脚本回退（Air-Jump、重试等）。所有退出路径都会恢复规划器设置并清理输入/速度。

### 5.4 遥测（`TraversalDebug`）

- 默认关闭。启动参数 `-Dtraversal.debug=true`（或环境变量 `TRAVERSAL_DEBUG=1`）启用；`-Dtraversal.debug.file=<path>` 指定输出文件，默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`。
- 遥测按 JSONL 记录路径/节点/进度/控制状态/规划器设置/让出/重规划/击退等事件，用于排查路线执行问题；内容可能包含坐标与路径信息，属于诊断数据，分享前请脱敏，日常使用保持关闭。

### 5.5 后备跟随器（`BaritoneSpeedFollower`）

- 位于 `systems/scripts/api/`，在 traversal 未接管（例如 Speed 为 Strafe 或其他非 Vanilla 模式）时由 `PathExecutorSpeedMixin` 调用；也用于非自定义目标的普通 Baritone 路径。
- 它按实际速度顺序跟随路径：普通移动（Traverse/Diagonal/Descend/Ascend/Fall≤3）按玩家实际位置推进、Step/JUMP 处理上升、按原版物理下落；特殊移动（破坏/放置、门/梯/水/冰/台阶/栅栏、safeMode 下降、Pillar/Downward、高坠落）逐个交给 Baritone 原生移动逻辑；Parkour 使用速度感知的起跳与落点处理。
- 它**不修改速度**，只设置视角/输入与刹车；对 1×1 高台边缘、浅台阶与深坠分别做落地/刹车处理；不可达/击落/无进展时取消当前段，让 Baritone 重新规划。`GoalNear`/`GoalNearXZ` 不触发合成跳跃，缺口交由 Baritone 的 parkour 或脚本 Air-Jump 回退。
- traversal 让出当前路径时，`isYielding()` 为真，后备跟随器不会抢占原版 `PathExecutor`。

### 5.6 集成点与扩展

- 新增/调整 traversal 行为时，注意以下接口约定：
  - `CustomGoalProcessMixin` 的 `setGoal` 观察新目标，`path()` 观察规划；`path()` 不能重置每个目标的状态（parkour fallback、重规划/循环上限），只应用当前 fallback 的规划器设置。
  - `PathingBehaviorMixin` 观察外部取消；取消后控制器必须释放输入/状态并允许新目标从头开始。
  - `PathExecutorSpeedMixin` 的返回值是 Baritone 的“可安全取消”契约；自定义执行器在移动/下落/特殊移动期间应保持可取消，使 `#stop`/`#cancel` 可以立即生效。
  - 速度来源切换、悬停/让出与重新接管必须保持幂等；规划器设置与速度覆盖在任意退出路径上都要恢复。
- **已知限制**：路线选择仍由 Baritone 决定（不切角；背包中的方块/镐/食物等会影响规划与可行性）；仅 Speed Vanilla + `only-on-ground` 关闭时由主 traversal 引擎接管；脚本移动期间 `allowBreak`/`allowPlace`/`allowParkourPlace` 被关闭，低净空挖穿需要 Baritone 允许破坏/放置并持有合适镐（手动 Baritone 场景）；水/PILLAR 让出可能耗时数秒；控制期间 `maxFallHeightNoWater=4`，生存模式可能摔伤；`GoalNear`/`GoalNearXZ` 不触发合成坑跳跃回退；未对所有地形/服务器验证；高饥饿消耗、低净空、特殊方块与极端速度下的路线规划仍有取舍。

## 6. 界面

- **顶层 Scripts 页面**（`gui/tabs/builtin/ScriptsTab` → `ScriptsScreen`）：显示脚本目录，工具栏提供 `Refresh`、`Select All`、`Clear`、`Import Selected`；Available 列表显示未导入脚本与解析状态，Imported 列表显示 `Running`/`Enabled`/`Disabled`/`Error` 及 `Settings`/`Enable`/`Disable`/`Remove`；刷新保留顶栏；页面提示从脚本包复制脚本后 Refresh。
- **模块设置页**：`Modules > Scripts` 中每个脚本是 `ScriptModule`；左键切换运行、右键打开设置。`ModuleScreen` 的 Bind 区使用 `WMultiKeybind`（多键组合逐行显示、可添加/删除/重置），参数由 `ScriptParams` 自动生成。
- **详情页**：`ScriptDetailsScreen` 由 `What does it do?` 打开，标题为 `<标题> - Description`，显示元数据与纯文本段落（`\n\n` 分段），提供全宽 `Back`。
- **多键 Bind**：`KeyChord` 表示一个或多个键盘键/鼠标按钮的组合，按精确 GLFW 键码匹配（左右 Ctrl/Alt/Shift 区分），所有成员同时按下即触发（额外键忽略），最多 8 个输入；捕获逻辑在 `Modules` 中，按键状态来自 `Input` 原始状态；序列化为 `{ keys: [{ isKey, value }, ...] }` 并兼容单键迁移。`WBlockPosEdit` 提供坐标输入框实时写回与安全回退。
- **方块/实体选择器字体与图标**：`WVanillaLabel` 用 `mc.textRenderer` 测量并通过 `GuiRenderer.vanillaText` 在 post-render 阶段以 `DrawContext.drawText`（2× 缩放、无阴影）绘制；`WItemWithLabel` 增加 vanilla 字体模式，供方块列表/方块设置/方块数据设置使用；实体类型列表使用 `WEntityWithLabel`（`theme.entityWithLabel`）。`EntityIcons` 按 `EntityType` 创建并缓存不加入世界的实体实例（玩家用 `OtherClientPlayerEntity`/Steve；`GIANT` 复用僵尸；物品实体/物品框设沙堆；`PAINTING`/`FALLING_BLOCK`/`MARKER`/`INTERACTION`/三类 display 用可见物品回退，创建失败→屏障；不使用刷怪蛋）。`EntityIconRenderer` 用 `EntityRenderDispatcher` 渲染真实模型（固定 35° yaw、age 0），按包围盒缩放适配 32×32 单元格（鱿鱼特殊缩小、小鱼/物品最小分母），以与父 scissor 相交的 GL scissor 裁剪到本格，并保存/恢复深度测试状态、掩码、cull、blend 与 shader colour，避免影响后续 GUI 文字；异常只写 debug 日志不崩界面。`WEntityIcon` 仅渲染窗口内可见行；图标为实时渲染（按实体类型缓存实例，未做纹理缓存），未做 GPU 性能基准。
- **名称/ID 搜索与搜索框字体**：`LeftRightListSettingScreen` 增加 `getValueId`/`getSearchPlaceholder` 扩展点；`Utils.searchId(Identifier, filter)` 仅匹配 **ID 的 path**（目标命名空间忽略；查询先 trim/lowercase，若含 `:` 则取冒号后的 path，空格→下划线），返回 3=精确、2=前缀、1=子串、0；名称搜索保留原有词/Levenshtein 行为，ID 命中（1000+分数）排在名称匹配之前。`BlockListSettingScreen` 覆盖 `getValueId`/占位符，`BlockSettingScreen`、`BlockDataSettingScreen` 与 `EntityTypeListSettingScreen` 直接调用 `searchId`；占位提示 `Search name or ID`；物品/其他列表选择器保持原样（仅名称）。搜索框使用 `WVanillaTextBox extends WMeteorTextBox`（`gui/themes/meteor/widgets/input/WVanillaTextBox.java`）：以 `mc.textRenderer` 2× 测宽/定高，经 `GuiRenderer.vanillaText` 绘制文本、占位符、选区与光标（占位符 RGB 保留，alpha 下限 150），由 `GuiTheme.vanillaTextBox`/`MeteorGuiTheme` 创建；`LeftRightListSettingScreen`（方块列表等 LeftRight 选择器）、`EntityTypeListSettingScreen`、`BlockSettingScreen`、`BlockDataSettingScreen` 接入，Notebot/模块搜索/普通设置输入框仍用 Meteor 字体。已知限制：ID 仅 path 精确/前缀/子串（无模糊拼写；查询中的冒号一律视为命名空间分隔）；仅方块/实体选择器支持 ID 搜索；仅选择器搜索框改用 MC 字体；列表/分组标题仍为英文。

## 7. 构建与兼容

- Gradle 8.1.1 wrapper；Fabric Loom 1.2-SNAPSHOT；Java 17；Minecraft 1.20.1、Yarn `1.20.1+build.1`、Fabric Loader 0.14.21、Fabric API 0.84.0+1.20.1；内嵌 Baritone（`modInclude`）与 `launch` 子项目（shadow）。
- `build.gradle` 将 `remapJar` 产物固定命名为 `meteor-client-0.5.4-scripts.jar`（`mod_version=0.5.4`、`archives_base_name=meteor-client`）；`fabric.mod.json` 的 `id` 仍为 `meteor-client`，版本 0.5.4。
- `MovementStepMixin`、`CustomGoalProcessMixin`、`PathingBehaviorMixin`、`PathExecutorSpeedMixin` 注册在 `src/main/resources/meteor-client-baritone.mixins.json`（`required: true`、`compatibilityLevel: JAVA_17`）；`GuiRenderer`/`GuiTheme` 增加 vanilla 文字/实体图标/搜索框入口。项目发布版本 `v0.2.2-alpha`（预发布）独立于基础版本 `0.5.4`；发布附件为 `meteor-client-0.5.4-scripts.jar` 与 `meteor-client-scripts-v0.2.2-alpha-scripts.zip`。
- jar 不包含脚本资源（无 `assets/meteor-client/scripts/`）；`scripts/` 随仓库与发布脚本包分发，无需与 `src/main/resources` 同步；`processResources` 展开 `fabric.mod.json` 版本字段；`jar` 打包 LICENSE。完整构建与发布流程见 [BUILDING.md](BUILDING.md)。

## 8. 扩展方式与限制

- **新增脚本**：在 `scripts/` 放置 `.mcs`（可复用 `libs/`），随仓库/脚本包分发，用户复制到脚本目录后通过 Scripts 页刷新/导入；`script` 元数据与 `param` 声明决定标题、摘要/详情与设置控件；脚本不打包进 jar，新增/修改脚本无需重新编译 Java，若随版本发布则重新打包脚本 zip 并更新版本元数据。
- **新增宿主 API**：在 `systems/scripts/api/` 对应命名空间实现成员，或由 `ScriptApi.createGlobals` 注册新全局；客户端状态访问统一走 `api.client(...)`，参数用 `ScriptValues` 转换，错误抛 `ScriptRuntimeError`，取消由 runtime 检查；复杂/跨 tick 逻辑放入 `ScriptClientTasks.TickTask` 并实现暂停冻结与取消清理。
- **新增参数类型**：在 `ScriptParams` 中补充类型枚举、默认值转换、范围检查与设置映射，并在语言 `ParamDecl`/`Parser` 中允许对应关键字。
- **新增模块借用/界面**：借用通过 `ModuleBorrow` 与设置重定向实现；新界面遵循现有 `TabScreen`/`WindowScreen`/`WMultiKeybind` 结构；选择器行可用 `WEntityWithLabel` / `WItemWithLabel(vanillaFont)` / `WVanillaLabel`，需要 Minecraft 字体搜索框时用 `theme.vanillaTextBox(...)`，需要 ID 搜索时覆盖 `LeftRightListSettingScreen.getValueId` 与 `getSearchPlaceholder`（并调用 `Utils.searchId`）。
- **调整 traversal/后备跟随器**：补充移动类型或新场景时，先在 `TraversalRoute` 中正确分类并在 `TraversalController` 中处理委托/让出/到达判定；保持精确支撑几何（`-0.3..+1.3`、严格 AABB 重叠、落点余量 0.8）与规划器设置恢复；`TraversalJump` 的可行性需与当前 `Speed`/脚本速度一致。后备 `BaritoneSpeedFollower` 仅用于 traversal 不支持的 Speed 模式与普通路径，不修改速度，并保持可安全取消与特殊移动委托。
- **调整步进/速度**：Step 侧需同时维护 Baritone `assumeStep`/`sprintAscends` 与 `MovementStepMixin` 的跳跃抑制条件；`ScriptSpeedControl` 的 DIRECT/AIR 覆盖与 traversal 的脚本速度直控必须互斥（`handlesScriptSpeed()`），用户 Speed 始终优先；速度范围在 `PlayerApi.parseMoveSpeed`（0..30）、`ScriptSpeedControl.MAX_BARITONE_BPS`（30）与 `walkTo`/Air-Jump（0..20）之间保持一致。
- **已知限制**：种子群系仅支持 1.20.1 主世界；语言无 Java 互操作/类/闭包，`async/await` 无并发；`modules.run` 为单 tick 近似；合成仅工作台配方，容器仅支持所列类型；`walkRoute` 是近似地表 Dijkstra，非 Baritone 实际寻路；traversal 路线选择仍由 Baritone 决定（不切角，背包影响规划），仅 Speed Vanilla + `only-on-ground` 关闭时主引擎接管，低净空挖穿依赖 Baritone 破坏/放置与合适镐，水/PILLAR 让出可能耗时数秒，`maxFallHeightNoWater=4` 在生存模式可能摔伤，`GoalNear`/`GoalNearXZ` 不触发合成坑跳跃回退，未对所有地形/服务器验证；脚本 `speed` 为客户端速度控制（Baritone/traversal 0..30，直走/Air-Jump 0..20），Air Jump 为直线 burst 跳跃，Step 高度 >1 仅客户端跨多格能力（Baritone 只规划 1 格、普通服务器会限制过大 step-up），严格服务端可能拒绝；选择器 ID 搜索仅按 path 精确/前缀/子串（忽略命名空间、无模糊拼写，查询中的冒号视为命名空间分隔），仅方块/实体选择器支持 ID 搜索，仅选择器搜索框改用 MC 字体（占位符 alpha 下限 150），列表/分组标题仍为英文，实体图标为实时渲染（仅可见行、无纹理缓存/GPU 基准），玩家用通用 Steve、末影龙较小偏暗、巨人复用僵尸、少数类型使用可见物品回退（无刷怪蛋）；`debug=false` 时脚本 `log.info`/`log.debug` 与宿主任务诊断不写入日志（警告/错误、Started/Stopped、错误与少量状态行保留）；`os`/文件/`http` 无沙箱；部分容器/拾取行为（同 tick 连续 Shift+Click、被沙覆盖掉落物）依赖服务端与地形，脚本需检查结果并处理失败。
