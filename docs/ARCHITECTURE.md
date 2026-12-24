# Meteor Client Scripts 架构说明

> 项目版本：`v0.1.0-alpha`；基础：Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric）；作者：Astrageldon114；仓库：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)。
>
> 本文档描述当前源码结构、脚本生命周期、语言实现、运行时/宿主 API、界面与扩展方式。API 用法见 [SCRIPT_API.md](SCRIPT_API.md)，构建与发布见 [BUILDING.md](BUILDING.md)，语言与使用说明见 [USER_GUIDE.md](USER_GUIDE.md)。

## 1. 总览与包结构

本项目在 Meteor Client 0.5.4 源码基础上新增 MCScript 脚本系统；模组 ID 仍为 `meteor-client`，jar 名称为 `meteor-client-0.5.4-scripts.jar`。脚本系统与 Meteor 的模块、设置、事件总线、界面和 Baritone 集成，不引入独立脚本引擎或 Java 互操作。

| 位置 | 职责 |
|---|---|
| `systems/scripts/lang/` | 纯 Java（不依赖 Minecraft/Meteor）的 MCScript 语言实现：`Lexer`、`Parser`、`Expr`/`Stmt`/`FunctionDecl`、`Interpreter`、`Values`、`Environment`、`Builtins`/`BuiltinMethods`、`ParamDecl`、`ScriptProgram`、宿主值接口、错误与取消异常、公开入口 `ScriptParser` |
| `systems/scripts/` | `ScriptManager`（发现、导入/启用/禁用/移除、扫描、持久化、tick/断线事件、Baritone 控制协调）、`ScriptDefinition`、`ScriptModule`、`ScriptRuntime`、`ScriptParams`、`ScriptImports`、`ScriptBaritoneControl` |
| `systems/scripts/api/` | 宿主 API 与运行时支撑：`ScriptApi`、`WorldApi`、`PlayerApi`、`InventoryApi`、`ContainerApi`/`ContainerValue`、`CraftApi`、`SystemApi`（`os`/`http`/`json`/`items`）、`ModuleValue`、`PosValue`/`VecValue`/`BlockValue`/`EntityValue`/`ItemValue`/`HttpResponseValue`、`ScriptClientTasks`、`ScriptMovement`、`ScriptSpeedControl`、`SneakUtils`、`TpsTracker`、`SeedBiomeMap`、`ScriptValues` |
| `systems/modules/ModuleBorrow.java` | 模块借用：设置覆盖、事件订阅、激活判定、一次性执行；与 `Module`/`Modules`/`Setting` 的最小改动配合 |
| `gui/` 与 `utils/misc/` | `ScriptsTab`、`ScriptsScreen`、`ScriptDetailsScreen`、`ModuleScreen` 的 Bind 区、`WMultiKeybind`、`KeyChord`、`WBlockPosEdit`；`Input` 原始按键状态 |
| `mixin/ClientPlayNetworkHandlerMixin.java` | 世界时间更新包喂入 `TpsTracker`、`onGameJoin` 重置；供 `world.tps` 使用 |
| 宿主协同 | `AutoEat`（`pause-baritone` 与脚本运行协同）、`Freecam`（`toggle-on-damage` 延迟判定）；`ScriptManager` 由 `Systems` 注册并初始化 `ScriptSpeedControl` 等运行时组件 |
| 内置脚本与资源 | `scripts/`（4 个脚本 + `libs/common.mcs`）与 `src/main/resources/assets/meteor-client/scripts/` 保持一致；随 jar 打包，首次启动缺失时安装 |

内置脚本：`desert_sand_collector.mcs`（3.0，29 个参数）、`loot_collector.mcs`（1.0）、`string_duper_repair.mcs`（1.0）、`demo_module_borrow.mcs`（1.0）与共享库 `libs/common.mcs`。`scripts/` 与 resources 中的副本内容一致，`scripts/` 便于单独取用/审阅。

```
命令/界面 ──► ScriptManager ──► ScriptModule ──► ScriptRuntime（脚本线程）
                    │                                  ├─ Interpreter ─► 宿主对象（world/player/...）
                    │                                  ├─ callOnClient ─► 客户端线程
                    │                                  ├─ ScriptClientTasks ─► tick 任务（挖掘/AirJump/直走/拾取）
                    ├─ ScriptImports（import 展开）     ├─ ModuleBorrow（模块借用）
                    ├─ ScriptParams（param ↔ 设置）     ├─ ScriptMovement / ScriptSpeedControl（移动清理/速度）
                    ├─ scripts.nbt（导入/启用/设置）     └─ AutoEat / Freecam / Baritone
                    └─ ScriptBaritoneControl（#stop/#pause/#resume）
```

**宿主协同要点**

- `AutoEat`：`pause-baritone` 开启时，只要 Baritone 在寻路**或**任一脚本处于激活状态（`ScriptManager.hasRunningScripts()`），开始进食就向 Baritone 发送 `pause`，结束进食后仅在本次由 AutoEat 发出暂停时 `resume`；若 Baritone 已被其他来源暂停则跳过，不抢占。
- `Freecam`：`toggle-on-damage` 收到伤害事件后先记录生命/伤害吸收基线，最多等待 4 个客户端 tick；只有生命或吸收实际下降才关闭 Freecam 并提示 `Toggled off because you took damage.`，无生命损失（如 No Fall 生效）时静默忽略；死亡消息（`toggle-on-death`）与离开世界（`toggle-on-log`）分别关闭 Freecam。
- TPS：`ClientPlayNetworkHandlerMixin` 在 `onWorldTimeUpdate` 调用 `TpsTracker.onWorldTime`，按世界时间更新包间隔估计服务端 TPS，并在 `onGameJoin` 重置；`world.clientTps` 由 `ScriptManager` 的 tick 采样计算。上游 `.server`/`.tps` 命令（`ServerCommand`、`TickRate`）保持原样，与脚本 TPS 估计互不影响。

## 2. 脚本生命周期

### 2.1 发现、目录与内置安装

- 脚本根目录解析顺序：`<gameDir>/versions/<mcVersion>/meteor-client/scripts`（存在时优先）；否则若 `<gameDir>/meteor-client/scripts` 已存在则使用它；两者都不存在时，若 `versions/<mcVersion>` 目录存在则使用版本目录路径，否则使用 `<gameDir>/meteor-client/scripts`。
- `ScriptManager.init()` 创建目录（如缺失），安装内置脚本与 `libs/common.mcs`（**仅当目标文件不存在**，不覆盖用户已有文件），再读取 `scripts.nbt`、扫描文件，并为已导入且启用的脚本注册模块。`Scripts` 页面只扫描根目录这一层的 `.mcs`；`libs/` 下的库不列为脚本模块。
- 每个 `.mcs` 文件解析为 `ScriptDefinition`（文件、ID、解析结果 `ScriptProgram`、导入展开后的行映射、错误、导入/启用状态、关联 `ScriptModule`）。导入展开由 `ScriptImports` 完成：路径相对脚本根目录、同库一次、拒绝循环/越界/缺失、库内禁止 `script`/`param`，并保留原始文件/行号映射；语法或库错误不注册模块，状态显示为 `Error`。

### 2.2 导入、启用、禁用、移除与刷新

- **导入**（`importScript`）：校验解析与参数声明，成功后创建 `ScriptModule`、加入 `Modules` 的 `Scripts` 分类、启用并保存。已导入但被禁用的脚本再次导入会重新启用。
- **禁用**（`disableScript`）：停用并移除模块，但保留导入记录与模块状态快照（设置、Binds 等）；重新启用时恢复参数与绑定，不自动恢复运行。
- **移除**（`removeScript`）：删除导入记录、模块与保存的状态；**不删除磁盘 `.mcs` 文件**。
- **刷新**（`refresh`）：保存状态、快照运行中模块的设置与激活标记、停止并移除全部脚本模块，重新扫描/解析文件，再按导入记录与启用状态重建模块并恢复设置；运行中的脚本会被重启。
- **重命名/缺失处理**：已导入脚本文件暂时缺失时保留占位（仍可恢复导入记录）；未导入的缺失文件不会保留。

| 界面状态 | 含义 | 进入方式 |
|---|---|---|
| `Not imported` / `Error` | 文件存在但未导入，或解析/参数校验失败 | 扫描到新文件 / 导入失败 |
| `Enabled` | 已导入并启用，模块在 `Modules > Scripts` 中，但当前未运行 | 导入、启用、正常结束 |
| `Running` / `Paused` | 脚本线程执行中 / 因 Baritone 暂停而冻结 | 激活模块、`#pause` |
| `Disabled` | 已导入但模块被移除，设置与 Binds 保留 | Disable、运行时手动停用 |
| `Removed` | 导入记录、模块与保存的设置均清除，磁盘文件保留 | Remove |

### 2.3 持久化与参数映射

- `ScriptManager` 是 Meteor 的 `System<ScriptManager>`（`scripts`），状态存于 `<gameDir>/meteor-client/scripts.nbt`（与 Meteor 其他 System 同目录；随 profile 保存/加载）。
- 持久化内容：导入顺序与启用标记（`scripts` 列表）；禁用或暂时缺失脚本的模块标签快照（`tags`，含参数、Binds、Chat Feedback、Active 等）。已启用脚本的模块状态同时由 Meteor 的 `Modules` 系统写入 `modules.nbt`；重启后已启用脚本在 `ScriptManager.init()` 中重新注册，`Modules` 恢复其 Active 标记并在加入世界时激活脚本（主菜单中不启动）。禁用时快照中的 `active` 被置为 false，重新启用/刷新时优先恢复快照，不自动运行。
- `ScriptParams` 把 `param` 声明映射为 Meteor 设置（`int`→整型、`double`→双精度、`bool`、`string`、`blockPos`、`vec3`、`item`、`itemList`、`blockList`、`stringList`），自动生成设置控件并做默认值/范围校验；非法默认值或范围在解析阶段报错，不注册模块。运行中 `params` 读写直接校验并持久化到对应设置；非法写入被拒绝。
- 模块设置页由 Meteor 的 `ModuleScreen` 自动渲染参数、Bind、Chat Feedback、Active；`ScriptModule.getWidget` 追加 `File`/`Script ID`/`Author`/`Version` 与 **`What does it do?`** 按钮，打开 `ScriptDetailsScreen`（读取元数据 `details`，缺省回退 `description`）。

### 2.4 运行、暂停与结束

- 激活 `ScriptModule` 时：`ScriptParams.validateCurrent` 校验当前参数；创建 `ScriptRuntime` 并在 daemon 线程 `Meteor-Script-<scriptId>` 中运行解释器。脚本按顺序执行顶层语句；顶层函数不会自动调用（内置脚本的惯例是定义 `function main()` 并在顶层调用 `main();`）。
- `ScriptRuntime` 负责：客户端线程调度（`callOnClient`）、可取消的 tick/毫秒等待、Baritone 暂停感知、取消与错误汇报、自动停用。脚本线程不直接接触 Minecraft 对象。
- 正常结束：自动取消激活，不显示错误。错误/`fail`/未捕获异常：格式化消息与调用栈（含导入库原文件/行号），聊天栏输入并写日志，随后自动取消激活。`self.disable()`/`self.stop()` 静默停止。玩家死亡时由 `ScriptManager.onTick` 以 `Player died.` 中止；断线时停止所有脚本并清理运行时。
- 所有结束路径统一执行：取消脚本移动（Baritone、直走、Air Jump、速度覆盖、输入/疾跑/水平速度、当前方块破坏），恢复 Baritone 的 `allowBreak`/`allowPlace`/`allowParkourPlace`，解除借用模块，关闭本次脚本打开的容器/合成界面；`finally` 仍会执行（但取消不会被 `catch` 捕获）。
- 暂停：`ScriptManager.onTick` 每 tick 读取 `ScriptBaritoneControl.isBaritonePaused()`（Baritone 暂停进程 `Pause/Resume Commands`），同步所有运行中 runtime 的暂停状态并写日志/聊天；暂停期间等待、宿主调用与客户端 tick 任务冻结，超时扣除暂停 tick，`callOnClient` 若在暂停后到达客户端线程则延后为一次性 tick 任务；清理回调 `callOnClientCleanup` 仍立即执行。
- **模块借用生命周期**：`modules.attach` 首次调用时快照模块设置并合并 overrides，必要时订阅事件总线并调用 `onActivate()`；借用期间设置读取走覆盖值，禁止修改/切换该模块；脚本结束、取消、死亡、断线或 `detach`/`detachAll` 时恢复真实订阅与设置；`modules.run` 只执行一次 tick 级逻辑并恢复现场。

| 结束路径 | 行为 |
|---|---|
| 顶层语句执行完 | 自动取消激活；不显示错误 |
| 未捕获错误、`fail`/`assert` 失败 | 聊天栏 `[标题] 消息 + 调用栈`、写日志、自动取消激活 |
| `self.disable()` / `self.stop()` | 静默停止并取消激活；`finally` 仍执行 |
| 玩家死亡 | 以 `Player died.` 中止并取消激活 |
| 断线/退出世界 | 全部脚本停止、tick 任务清空、借用全部解除 |
| 手动停用 / `#stop`/`#cancel` | 线程取消；`#stop` 统计并提示停止数量 |
| 以上任意路径 | 取消移动与破坏、恢复 Baritone 设置、解除借用、关闭脚本打开的界面 |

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
- **客户端 tick 任务**：`ScriptClientTasks` 维护每 tick 任务队列，由 `ScriptManager.onTick` 驱动，断线清空。承载 `MineBatchTask`（批量流水线挖掘、工具约束、流体安全/超时/暂停）、`AirJumpTask`（安全连续或 burst 节奏）、`AirJumpPickupTask`（直线飞行/巡航/下降/落地跳与 No Fall）、`DirectWalkTask`（短距直走、自适应步长、边缘轻推、振荡/卡住/洞穴中止）。任务在暂停时冻结，取消/结束时清理破坏、速度与状态。
- **移动**：`MoveSession` 在脚本线程循环调用客户端快照并驱动 Baritone `GoalNear`/`GoalNearXZ`，处理到达、超时（`<=0` 无限制）、`stallTicks`、`stopOnReachableSand`、速度、净进展/振荡保护、洞穴/地下拒绝与中止；`ScriptMovement.cancel` 统一取消 Baritone、强制按键、移动输入、疾跑、水平速度与破坏；`ScriptSpeedControl` 以 `PlayerMoveEvent` 覆盖 BARITONE/DIRECT/AIR 水平速度并在结束时清除，用户 `Speed` 模块在 Baritone 模式下优先。
- **安全机制**：统一可达距离检查（默认 4.5；`mine`/`mineBatch` 上限 6.0）；客户端区块管理器判断加载；3×3×3 邻域/沙柱塌落/上方流体的流体安全；`escapeInfo` 与 `MoveSession`/`DirectWalkTask`/`AirJumpPickupTask` 的洞穴/地下保护；工具约束与 `toolMinDurability` 阈值（允许跨线块，最低到 `M-1`，失配返回 `toolLost`/抛错；脚本层再按最坏情况分块，读取一次耐久后每批最多挖 `D-(M-1)` 块，到阈值后切备用铲）；`SneakUtils` 自动潜行并恢复；脚本打开的容器/合成界面按 `syncId` 追踪并自动关闭。
- **数据与查询**：`SeedBiomeMap` 使用客户端内置的 1.20.1 主世界 multi-noise 数据按种子计算群系与沙漠连通区域；`WorldApi` 提供地表沙段、可采沙、`walkRoute`、`containersNear`、`itemDrops` 等分析；`InventoryApi`/`ContainerApi` 直接操作玩家与容器槽位；`CraftApi` 选择工作台配方并自动开台/收尾。`cache` 是按脚本 ID 隔离的进程内字符串映射，`ModuleBorrow` 通过 `Setting` 重定向与事件总线实现借用，不污染真实状态。

## 5. 界面

- **顶层 Scripts 页面**（`gui/tabs/builtin/ScriptsTab` → `ScriptsScreen`）：显示脚本目录，工具栏提供 `Refresh`、`Select All`、`Clear`、`Import Selected`；Available 列表显示未导入脚本与解析状态，Imported 列表显示 `Running`/`Enabled`/`Disabled`/`Error` 及 `Settings`/`Enable`/`Disable`/`Remove`；刷新保留顶栏。
- **模块设置页**：`Modules > Scripts` 中每个脚本是 `ScriptModule`；左键切换运行、右键打开设置。`ModuleScreen` 的 Bind 区使用 `WMultiKeybind`（多键组合逐行显示、可添加/删除/重置），参数由 `ScriptParams` 自动生成。
- **详情页**：`ScriptDetailsScreen` 由 `What does it do?` 打开，标题为 `<标题> - Description`，显示元数据与纯文本段落（`\n\n` 分段），提供全宽 `Back`。
- **多键 Bind**：`KeyChord` 表示一个或多个键盘键/鼠标按钮的组合，按精确 GLFW 键码匹配（左右 Ctrl/Alt/Shift 区分），所有成员同时按下即触发（额外键忽略），最多 8 个输入；捕获逻辑在 `Modules` 中，按键状态来自 `Input` 原始状态；序列化为 `{ keys: [{ isKey, value }, ...] }` 并兼容单键迁移。`WBlockPosEdit` 提供坐标输入框实时写回与安全回退。

## 6. 构建与兼容

- Gradle 8.1.1 wrapper；Fabric Loom 1.2-SNAPSHOT；Java 17；Minecraft 1.20.1、Yarn `1.20.1+build.1`、Fabric Loader 0.14.21、Fabric API 0.84.0+1.20.1；内嵌 Baritone（`modInclude`）与 `launch` 子项目（shadow）。
- `build.gradle` 将 `remapJar` 产物固定命名为 `meteor-client-0.5.4-scripts.jar`（`mod_version=0.5.4`、`archives_base_name=meteor-client`）；`fabric.mod.json` 的 `id` 仍为 `meteor-client`，版本 0.5.4。
- `src/main/resources/assets/meteor-client/scripts/` 与仓库 `scripts/` 保持同步；`processResources` 展开 `fabric.mod.json` 版本字段；`jar` 打包 LICENSE。完整构建与发布流程见 [BUILDING.md](BUILDING.md)。

## 7. 扩展方式与限制

- **新增脚本**：在 `scripts/` 放置 `.mcs`（可复用 `libs/`），通过 Scripts 页导入/刷新；`script` 元数据与 `param` 声明决定标题、摘要/详情与设置控件；无需重新编译 Java。
- **新增宿主 API**：在 `systems/scripts/api/` 对应命名空间实现成员，或由 `ScriptApi.createGlobals` 注册新全局；客户端状态访问统一走 `api.client(...)`，参数用 `ScriptValues` 转换，错误抛 `ScriptRuntimeError`，取消由 runtime 检查；复杂/跨 tick 逻辑放入 `ScriptClientTasks.TickTask` 并实现暂停冻结与取消清理。
- **新增参数类型**：在 `ScriptParams` 中补充类型枚举、默认值转换、范围校验与设置映射，并在语言 `ParamDecl`/`Parser` 中允许对应关键字。
- **新增模块借用/界面**：借用通过 `ModuleBorrow` 与设置重定向实现；新界面遵循现有 `TabScreen`/`WindowScreen`/`WMultiKeybind` 结构。
- **已知限制**：种子群系仅支持 1.20.1 主世界；语言无 Java 互操作/类/闭包，`async/await` 无并发；`modules.run` 为单 tick 近似；合成仅工作台配方，容器仅支持所列类型；`walkRoute` 是近似地表 Dijkstra，非 Baritone 实际寻路；`speed` 是客户端速度覆盖，Air Jump 为连续 burst 跳跃，严格服务端可能限制；`os`/文件/`http` 无沙箱；部分容器/拾取行为（同 tick 连续 Shift+Click、被沙覆盖掉落物）依赖服务端与地形，脚本需校验结果并处理失败。
