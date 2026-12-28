# Meteor Client Scripts 架构说明

> 项目版本：`v0.2.3-alpha`；基础：Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric）；附带脚本 `desert_sand_collector.mcs` 3.14（37 个参数、7 个可折叠分组）；仓库：[Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)。
>
> 本文档描述当前源码结构、脚本生命周期、语言实现、运行时/宿主 API、traversal（高速移动）子系统、界面分层与扩展方式。API 用法见 [SCRIPT_API.md](SCRIPT_API.md)，构建与发布见 [BUILDING.md](BUILDING.md)，语言与使用说明见 [USER_GUIDE.md](USER_GUIDE.md)。

## 1. 总览与包结构

本项目在 Meteor Client 0.5.4 源码基础上新增 MCScript 脚本系统、高速移动（traversal）子系统、可折叠参数子分区与 Meteor GUI 分层能力；模组 ID 仍为 `meteor-client`，jar 名称为 `meteor-client-0.5.4-scripts.jar`。脚本系统与 Meteor 的模块、设置、事件总线、界面和 Baritone 集成，不引入独立脚本引擎或 Java 互操作。

| 位置 | 职责 |
|---|---|
| `systems/scripts/lang/` | 纯 Java（不依赖 Minecraft/Meteor）的 MCScript 语言实现：`Lexer`、`Parser`（含顶层 `group "标题";` 指令与 `blockPosList` 默认值）、`Expr`/`Stmt`/`FunctionDecl`、`Interpreter`、`Values`、`Environment`、`Builtins`/`BuiltinMethods`、`ParamDecl`（含 `group`）、`ScriptProgram`、宿主值接口、错误与取消异常、公开入口 `ScriptParser` |
| `systems/scripts/` | `ScriptManager`（发现、导入/启用/禁用/移除、扫描、持久化、tick/断线事件、Baritone 控制协调、调试日志门控判定）、`ScriptDefinition`、`ScriptModule`（Started/Stopped 生命周期日志、`What does it do?` 详情入口）、`ScriptRuntime`（取消/错误处理、始终记录的错误日志、脚本打开的容器界面追踪与关闭）、`ScriptParams`（`param`/`group` ↔ Meteor 设置、`blockPosList`、范围校验与回退、借用快照）、`ScriptImports`、`ScriptBaritoneControl`、`ScriptLog`（宿主任务诊断的 `debug` 门控） |
| `systems/scripts/api/` | 宿主 API 与运行时支撑：`ScriptApi`、`WorldApi`（`mine`/`mineBatch` 工具约束与每调用最坏情况预算、`placeBatch`、tick 分片 `surfaceSand`、`walkRoute` 测地线评估、`itemDrops` 过滤、`escapeInfo`）、`PlayerApi`（只读 `stepHeight`、`sleeping`/`sleepTimer`、`moveTo`/`moveToXZ` 的 `0..30` 速度、`walkTo`、`airJumpTo`、`airJumpPickup` 碰撞抬升/`maxLift`/`stuckTicks`）、`InventoryApi`（`bestToolFor` 新耐久语义、`compact`、`dropLeast`）、`ContainerApi`/`ContainerValue`（`take(itemId, count?)`、`swap`、界面分层识别）、`CraftApi`（批量 `make`、`grid`/`result`/`place`/`takeResult`/`clearGrid`）、`SystemApi`（`os`/`http`/`json`/`items`）、`ModuleValue`、`PosValue`/`VecValue`/`BlockValue`/`EntityValue`/`ItemValue`/`HttpResponseValue`、`ScriptClientTasks`、`ScriptMovement`、`ScriptSpeedControl`、`BaritoneSpeedFollower`、`SneakUtils`、`TpsTracker`、`SeedBiomeMap`（脚本工作线程计算 + 区域/采样会话缓存）、`ScriptValues` |
| `systems/traversal/` | 高速移动（traversal）子系统：`TraversalController`（控制来源判定、路线执行、重规划/让出/恢复、规划器设置与遥测）、`TraversalRoute`（由 Baritone `IPath` 构建的路线/节点/分段模型）、`TraversalJump`（速度感知跳跃弧线与落点可行性）、`TraversalDebug`（可选 JSONL 遥测）；待接入的外部取消/自定义目标观察位于 `mixin/baritone/` |
| `mixin/baritone/` | `MovementStepMixin`（可步进 1 格上升时清除 Baritone 强制的 JUMP，水/跑酷/立柱保留）；`CustomGoalProcessMixin`（观察自定义目标请求与规划，按需应用规划器设置）；`PathingBehaviorMixin`（观察外部 `#stop/#cancel` 取消）；`PathExecutorSpeedMixin`（在 `PathExecutor` tick 入口接入 traversal，未接管且未让出时交给后备跟随器，否则由 Baritone 原生执行）；注册于 `meteor-client-baritone.mixins.json` |
| `systems/modules/ModuleBorrow.java`、`systems/modules/movement/Step.java` | 模块借用：设置覆盖、事件订阅、激活判定、一次性执行；Step：步进高度与 Baritone `assumeStep`/`sprintAscends` 动态同步 |
| `gui/` 与 `utils/` | `ScriptsTab`、`ScriptsScreen`、`ScriptDetailsScreen`、`ModuleScreen` 的 Bind 区、`WMultiKeybind`、`KeyChord`、`WBlockPosEdit`；设置分组：`DefaultSettingsWidgetFactory.groupWithSubsections`、`WSection`、`WMeteorSection`（可折叠三角叠加）、`WMeteorHorizontalSeparator.rightGap`、`BlockPosListSetting`；界面分层：`utils/ScreenLayering`、`WidgetScreen.backgroundScreen`；方块/实体选择器：`WVanillaLabel`、`WItemWithLabel`（vanilla 字体）、`WEntityIcon`/`WEntityWithLabel`、`EntityIcons`、`EntityIconRenderer`、选择器搜索框 `WVanillaTextBox`（Minecraft 字体输入框）、搜索辅助 `Utils.searchId`（仅匹配 ID path）、`LeftRightListSettingScreen` 及方块/实体设置页；`Input` 原始按键状态 |
| `mixin/` | `ClientPlayNetworkHandlerMixin`（TPS 采样）、`MinecraftClientMixin`（`setScreen` 处接入 `ScreenLayering`，启动早期 `MeteorClient.mc` 未赋值时跳过）、`ClientPlayerEntityMixin`（`closeScreen` 头尾标记，用于区分底层容器关闭与 GUI 自身关闭）等宿主协同 Mixin |
| 宿主协同 | `AutoEat`（`pause-baritone` 与脚本运行协同）、`Freecam`（`toggle-on-damage` 延迟判定）、`Step`（步进与 Baritone 协同）、`ScreenLayering`（Meteor GUI 与 `HandledScreen` 分层）；`ScriptManager` 由 `Systems` 注册并初始化 `ScriptSpeedControl` 等运行时组件；`MeteorClient` 初始化 traversal 控制器 |
| 附带脚本与分发 | `scripts/`（4 个脚本 + `libs/common.mcs`）随仓库与发布脚本包分发，不打包进 jar；脚本默认值使用占位值 |

附带脚本：`desert_sand_collector.mcs`（**3.14**，37 个参数、7 个可折叠分组；`worldSeed` 默认为占位值 `"0"`，`depositPoints` 默认为空列表需用户配置，其他默认值同脚本）、`loot_collector.mcs`（1.0）、`string_duper_repair.mcs`（1.0）、`demo_module_borrow.mcs`（1.0）与共享库 `libs/common.mcs`。`scripts/` 可直接打包为脚本包或复制到脚本目录后 Refresh → Import Selected。

**附带脚本 `desert_sand_collector.mcs` 3.14 结构与流程**

- **参数与分组**：37 个参数分为 7 个可折叠分组——`World & Search`（`worldSeed`、`desertY`、`connectDistance`、`regionCellSize`、`maxRegionCells`、`scanRadius`）、`Storage`（`depositPoints`、`depositRadius`、`containerBlocks`、`searchShovelAtStorage`）、`Mining & Durability`（`reachLimit`、`minDurability`、`mineInterval`、`stageInterval`、`operationInterval`、`searchTimeout`）、`Roaming & Air Jump`（`speed`、`useStep`、`useAirJump`、`useJesus`、`airJumpBurstTicks`、`airJumpRecoverTicks`、`airJumpRoam`、`airJumpRoamMaxDistance`）、`Pickup`（`collectRadius`、`pickupInterval`、`pickupGiveUpAttempts`、`pickupGiveUpRadius`、`noFall`）、`Night Shelter`（`avoidNight`、`nightPickaxeMinDurability`、`dawnHighJump`、`dawnJumpHeight`、`dawnJumpMultiplier`）、`Cache & Logging`（`persistCache`、`cacheLifetime`、`debug`）。`minDurability` 默认 1，表示铲子允许达到的最小剩余耐久（停在该值、不再降低；只有剩余耐久 > 该值才开新块）；`nightPickaxeMinDurability` 默认 100，是夜间清理时独立的镐选择阈值。
- **启动与缓存（`initRun`、`initCache`）**：要求主世界、玩家处于沙漠群系、`world.isDesert([玩家 X, desertY, 玩家 Z], seed)` 为真，并用 `world.desertRegion` 建立区域格集合。区域已检查格缓存以 `desertRegion.key` 为键，可写入 `gameDir/meteor-client/scripts-cache/desert_sand_collector.json`（`persistCache=false` 时仅用 `cache` 内存键值）；每次激活使所有缓存区域的 `lifetime` 加一，达到 `cacheLifetime` 且期间无更新则清除；任何已检查格/卸货/发现进度更新会把当前区域 `lifetime` 清零。掉落物放弃状态存于 `cache` 的 `drop_states`，每次激活时会重置此前记录的已放弃标记以重新尝试一次。启动时还会校验 `containerBlocks`、初始化铲子、按 `useStep`/`useJesus` 借用或沿用 Step/Jesus。
- **主循环（`main`）**：每轮先调用一次 `world.escapeInfo()` 获取地下/洞穴/坑信息，然后依次：① 夜间规避检查（`avoidNight` 且在黄昏后到黎明前的时间窗、主世界沙漠、地表非洞穴/地下，每夜只触发一次，运行 `runNightShelter` 后回到循环）；② 若处于洞穴/地下，先 `ensureSafePosition` 脱困，失败则报错停止；③ 背包已满则进入 `handleDepositInterruption`（可正常结束或卸货后返回继续拾取）；④ 触及范围内已有可采沙则立即 `minePhase` → `collectDrops` → 满背包时卸货中断/返回 → 继续；⑤ 若检测到坑/竖井则先尝试 Air-Jump/步行脱困；⑥ 否则执行 `searchStep`（扫描、接近沙簇或前往未检查区域格）。
- **搜索与沙簇（`searchStep`、`chooseCluster`、`approachCluster`）**：每次用 `world.surfaceSand` 扫描 `scanRadius` 范围，按 8×8 方块粗簇聚合并过滤到当前沙漠区域格与 `world.isDesert`，优先最近沙簇（距离相同取沙量更大者）；忽略无法到达的簇并在该次搜索中尝试下一个簇。接近沙簇时先取其侧面约 1.8 格的地表站位，使用 `stopOnReachableSand` 在沙进入触及范围时提前停止；可主动 Air-Jump 爬高或对高沙柱走捷径；不向低于玩家 3.5 格以上的深坑/竖井下降。当前范围无沙时前往最近未检查区域格，到达后标记该格已检查；整区检查完后重置扫描。洞穴/地下移动会中止并先脱困。
- **游走与移动（`roamSmartTo`、`roamAttemptAir`、`roamAttemptWalk`、`roamLingerCheck`）**：统一用于搜索格、沙簇、卸货点、存储点、容器与夜间站点。先用 `world.walkRoute(..., geodesic: true)` 判断可行走路线是否接近 3D 测地线：接近则地面行走优先，否则 Air-Jump 优先（不可用或处于洞穴/遮挡时回退地面）。两种模式共享滞留窗口：玩家在一段时间内未离开锚点约 2.5 格即触发切换；地面模式在每次 `moveToXZ` 返回后检查滞留，Air-Jump 任务以 `stuckTicks` 在无 3D 进展时中止；模式间可多次切换，全部失败后做有界位置修正再尝试，仍失败才告警。Air-Jump 单段连续飞行由 `player.airJumpPickup` 完成（`label: "roam"`、`maxLift: 48`、`stuckTicks: 60`），不在中途落地等待；普通飞行按路径地形 + 2.5 巡航，仅在实际碰撞更高障碍时抬升到障碍顶 + 2.5（上限即 `maxLift` 决定的碰撞抬升上限）。地面与空中速度均受 `speed` 控制（Baritone 0..30；直走与 Air-Jump 截到 20；用户 Speed 优先）。
- **采矿与耐久预算（`minePhase`、`clearOtherSand`、`mineBatchSafely`、`ensureShovel`）**：采矿时玩家保持原地；先清空脚列外触及范围内的沙（最高层优先、按层批量、跳过下落中的沙等待落地），再以最多 3 块为一批向下挖脚列，单次下降至少 3 块后才允许因同层/更高处出现可采沙而暂停清场；遇到非沙底、空气/流体下方、流体不安全或已跳过块即结束该次下降。`ensureShovel` 按主手 → 快捷栏（仅切格）→ 主背包（移到快捷栏）→（可选）最近存储点搜索的顺序，选出效率 V 的钻石/下界合金铲且剩余耐久 > `minDurability`；找不到会报错而不是空手挖。所有批量挖掘都经 `mineBatchSafely` 按最坏情况拆分：当前耐久 `D`、待挖 `N`、停点 `M = minDurability`，若 `D - N >= M` 则整批一次 `world.mineBatch`；否则每子批 `k = D - M` 块（`k <= 0` 换备用铲或失败），子批之间等待服务端同步并重读耐久；`world.mineBatch` 的工具约束为效率 V 铲 + `toolMinDurability = minDurability`，宿主侧另按 `剩余耐久 - toolMinDurability` 做每调用预算和逐块复核，返回 `toolLost` 时脚本重新选铲并只重试剩余块。单块失败（服务端拒绝/保护/短暂超距）会重试并临时跳过一段时间，不中止脚本。
- **掉落物拾取（`collectDropsInner`、`pickupDropAirJump`、`digDownForDrop`、`tryWalkDrop`）**：用 `world.itemDrops(pos, collectRadius, [sand], { groundOnly: true, maxRelativeDepth: 3.5, maxCoverDepth: 8.0 })` 过滤洞穴与深埋掉落，只处理地面暴露或紧贴连续沙盖下的沙掉落。每个目标先按实体 ID 记录成功（掉落实体移除或堆叠数减少），不会把路过时拾到的其它沙误算为目标成功；满背包导致的中断不消耗失败次数、不标记放弃，而是延后到卸货后继续。容易到达的掉落先用 `walkRoute` 判断可步行并短距直走/`moveTo`；否则用 `airJumpPickup` 依次尝试掉落所在块中心与 8 个相邻 XZ 目标（`pickupGiveUpAttempts` 控制次数），落地后若仍未拾取则沿沙柱向下挖，后续重试可改为挖相邻沙/步行移动。每个目标记录已尝试的目标 XZ 与掉落位置；掉落移动超过 `pickupGiveUpRadius`（且不在已试目标上）会重置尝试；放弃后仅当掉落移动到未尝试位置时再重试。`noFall` 选项在拾取期间临时启用并恢复 No Fall，已有 No Fall 激活时直接沿用。
- **卸货与存储点（`depositOrFinish`、`handleDepositInterruption`、`ensureNearContainer`）**：满背包时按 3D 距离选择最近存储点；以 `depositRadius` 的 3D 范围筛选 `containerBlocks` 中选中的容器（`world.containersNear` 为立方体扫描，脚本再做 3D 过滤），并告警范围外/未选中的容器。逐箱走近到交互距离、打开、`deposit(sand)` 并检查 `spaceFor(sand)`；可多轮重试未满/未打开的容器。本次运行内验证已满的容器记入 `knownFullContainers`，后续卸货跳过（不再走近/打开）；容器不在当前候选集合时移除记忆。若所有选中容器已满且背包仍满则聊天提示收集完成并正常结束；若仍有容器未满且背包满则报错提示问题。满背包触发卸货时，先记录触发位置与当时未拾取沙掉落数：若触发时有待拾取掉落，卸货后无论区块是否卸载都返回触发位置继续拾取，拾取中再次满背包则再次卸货并返回；触发时没有待拾取掉落则直接开始新搜索。
- **夜间庇护所状态机（`runNightShelter`）**：
  - 触发与取料（`nightAcquireAll`、`nightVisitStorage`、`nightMineAtInterest`）：需要任意颜色的床 + 27 砂岩（不足时用 108 沙在 2×2 合成）。触发时若背包已有床，则在“最近表面沙兴趣点”与“最近未访问存储点”之间按水平距离选择较近者；若没有床则跳过搜索/挖掘阶段，只检查存储点（床与材料）。存储点按已访问集合逐个尝试，容器内先取床（`container.swap` 到空槽；满背包时先 `inv.compact(sand)` 合并，再把最少沙堆换出）、再取砂岩、最后取沙；取料/挖掘尝试次数有上限，背包在材料不足时变满会放弃。缺铲时的 `searchShovelAtStorage` 与夜间取料分开处理。
  - 合成（`nightCraftMissingSandstone`）：一次 `craft.make(sandstone, missing)` 批量补齐缺口；2×2 每份配方仍只产 1 个砂岩。每轮前检查砂岩容量（空槽按 64、已有砂岩按剩余空间计）；无空间时先 `inv.compact(sand)`，仍不足则 `inv.dropLeast(sand)`，若地面掉落被立即捡回则丢弃新捡到的非目标堆叠，持续发生则移动约 6 格后再试；批量异常时清网格重试，最多 8 轮；结束前再次清理网格。
  - 站点搜索（`findNightBedSite`、`nightMapBedSiteOk`、`nightMapStandCandidates`）：用一次局部 `world.findBlocks` 扫描玩家周围约 ±10 格、脚部高度 -3..+5 的方块并建占用映射；从玩家中心向外按环（0..8 格）贪心检查两格床站点，床高度尝试玩家所在层、低一层、高一层，床头取 4 个水平方向；只要求床下两格为实心非流体支撑、床/玩家/屋顶所需空间（床格及其上方 4 层）为空气/可替换、且映射中存在可站立点（站位脚部附近实心非流体、上方两格净空、与床脚距离 ≤4.1）；床周围的缺口或不平整不拒绝站点。选中首个同时具备两格支撑、净空和可用站位的站点。
  - 站位、放床与上床（`nightGoToBedStandSpot`、`nightPlaceBed`、`nightStepOnBed`）：优先短距 `walkTo` 到站位，失败回退 `roamSmartTo`，并要求与床脚保持足够距离；`ensureBedInHand` 把床放到主手，按目标床头方向设视角后用 `world.placeBlock(..., {sneak:true})` 放床，轮询识别实际床脚/床头（接受服务端实际朝向），最多 4 次尝试；随后用 `walkTo`/`moveTo` 走到床脚或床头上方并验证站在床上。
  - 外壳构建（`nightBuildShell`、`nightExtCells`）：最多 27 块砂岩、5 层——床下地面支撑层的 6 个地面扩展格为尽力而为（用 `placeBatch` 放置，失败/重试后仍缺也继续，不因地面缺口放弃；墙体可由床与下层墙支撑），床层到眼位的 6×3 墙体为必需（一次 `placeBatch({id: sandstone})`，失败位置重试一次；仍有失败则放弃建壳），屋顶为“床脚相邻扩展格上方的辅助块 + 床脚/床头上方两块”（按候选辅助块逐组 `placeBatch` 并重试），要求床脚与床头上方均闭合。脚本记录所有实际由自己放置的砂岩位置（含失败后延迟落成、在重试时补记的位置），已有/被跳过的方块不记录也不在黎明拆除。
  - 入睡与等待（`nightSleepUntilDawn`、`nightDayTime`）：交替朝床脚/床头右键（`lookAt(..., {wait:true})` + `useBlock`）并轮询 `player.sleeping`，最多 4 次尝试；因怪物或其它游戏睡眠限制无法入睡时**不放弃、不拆庇护所**，留在壳内等待。昼夜判断统一用 `nightDayTime()` 对 `world.timeOfDay` 取 24000 模；天亮后不再补睡，等待服务端唤醒并继续黎明清理。
  - 黎明清理（`nightMineShelterBlocks`、`nightCollectDrops`、`nightCleanupShelter`）：只挖 `nightPlacedSandstone` 记录的砂岩（按 Y 从高到低，逐个 `world.mine`，需在触及范围内；无进展时尝试走近）；优先选剩余耐久 ≥ `nightPickaxeMinDurability` 的镐（主手 → 快捷栏 → 背包，按耐久与材质评级），没有合格镐则切非工具手挖（砂岩无掉落）；随后切到非工具物品（优先快捷栏/背包非工具、空快捷栏、任意非镐物品）挖掉脚本放置的床。清理后立即开始拾取：先床后砂岩，固定以床脚为搜索中心、半径 24，使用放宽深度/覆盖过滤的 `itemDrops`；等待仍在下降或晚生成的掉落（落地前重采样位置），按当前物品是否需要空位决定是否腾位（`nightEnsureEmptySlot`：合并沙、丢最少沙堆、丢弃即时捡回物、必要时移开）；单个掉落按实体独立记录失败（最多 2 次），失败后先继续其它掉落；可达性依次尝试步行、`moveTo`、16 格内一律尝试 `airJumpPickup`（不再限制水平距离 >2）；空扫描窗口用于等待晚生成掉落（床 2、砂岩 4、终检 8）。砂岩可叠进已有堆，无需空背包位；床放不下时通过提示告知并继续处理砂岩。
  - 终检与放弃清理：`nightFinalDropSweep` 扫描床、砂岩、沙掉落并在发现存活掉落时继续拾取：清理后若已知仍有残留，会在高跳前先复扫；`finally` 中在清理/高跳之后无条件再调用终检，仍有剩余时在日志与聊天栏提示。任何原因放弃夜间流程都会记录首个原因（`nightAbort`）并在聊天栏说明；若已经放置床/外壳，`finally` 会拆除脚本自己的方块并拾取其掉落，然后继续普通采砂；当夜不再重试，下一夜再触发。睡眠失败不属于放弃，保留完整庇护所等待天亮后照常清理/高跳。
- **黎明高跳（`runDawnHighJump`、`nightFindOpenSkyColumn`）**：`dawnHighJump` 开启时，在清理后从玩家所在列向外由近到远寻找可站立的地表列（列顶为实心非流体、站位高度与玩家接近），必要时短距直走/游走；目标高度为起始 Y + `dawnJumpHeight`，上限 312，差距不足 8 格则跳过。借用 `high-jump`（`jump-multiplier` = `dawnJumpMultiplier`，钳制 1..12）与 `no-fall`（`mode: packet`），每次只调用一次 `player.jump()` 并逐 tick 采样 Y：达到目标立即停止所有跳跃（即使仍在上升），否则只在明确开始下落且连续下落达到 `airJumpRecoverTicks`（6..20）后才允许再次起跳，或落地超过 2 tick 后重试；最多 80 跳、2400 tick。达到目标或达到上限后不再跳跃，等待落地（最多约 800 次检查），落地后才解除借用的 High Jump / No Fall。
- **模块借用、日志与节奏**：`useStep` 借用/沿用 Step（高度 1.0、`active-when: Always`、`safe-step: false`）；`useJesus` 借用 Jesus（已激活时直接沿用）；黎明高跳借用 High Jump/No Fall 并在结束时恢复；No Fall 拾取选项临时激活并恢复。`debug` 门控脚本 `log.info`/`debug` 与宿主任务诊断；`log.warn`/`error` 与放弃原因始终可见。

```
命令/界面 ──► ScriptManager ──► ScriptModule ──► ScriptRuntime（脚本线程）
                    │                                  ├─ Interpreter ─► 宿主对象（world/player/inv/container/craft/...）
                    │                                  ├─ callOnClient ─► 客户端线程
                    │                                  ├─ ScriptClientTasks ─► tick 任务（mineBatch/placeBatch/surfaceSand/AirJump/直走）
                    ├─ ScriptImports（import 展开）     ├─ ModuleBorrow（模块借用）
                    ├─ ScriptParams（param/group ↔ 设置）├─ ScriptMovement / ScriptSpeedControl（移动清理/速度）
                    ├─ scripts.nbt（导入/启用/设置）     ├─ ScriptLog（宿主诊断 debug 门控）
                    ├─ ScriptBaritoneControl（#stop/#pause/#resume）└─ AutoEat / Freecam / Step / Baritone
                    └─ ScriptModule（Started/Stopped）

界面分层：MinecraftClientMixin.setScreen ──► ScreenLayering ──► WidgetScreen.backgroundScreen
          ContainerApi / CraftApi / ScriptRuntime ◄── ScreenLayering.isHandledScreenVisible()/visibleHandledScreen()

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
- `TPS`：`ClientPlayNetworkHandlerMixin` 在 `onWorldTimeUpdate` 调用 `TpsTracker.onWorldTime`，按世界时间更新包间隔估计服务端 TPS，并在 `onGameJoin` 重置；`world.clientTps` 由 `ScriptManager` 的 tick 采样计算。上游 `.server`/`.tps` 命令保持原样，与脚本 TPS 估计互不影响。
- `ScreenLayering`：Meteor `WidgetScreen` 打开期间出现的 `HandledScreen`（容器/物品栏/工作台等）被拦截并挂为背景层；`WidgetScreen` 负责渲染、尺寸与未消费输入转发，`Esc` 先关顶层 GUI，`E` 在无背景时把玩家物品栏挂到 GUI 下方、已有背景时交给背景界面关闭；`ContainerApi`/`CraftApi`/`ScriptRuntime` 通过 `ScreenLayering` 识别背景容器。启动早期 `MeteorClient.mc` 尚未赋值时不做拦截。详见 §6。

## 2. 脚本生命周期

### 2.1 发现、目录与脚本分发

- 脚本根目录解析顺序：`<gameDir>/versions/<mcVersion>/meteor-client/scripts`（存在时优先）；否则若 `<gameDir>/meteor-client/scripts` 已存在则使用它；两者都不存在时，若 `versions/<mcVersion>` 目录存在则使用版本目录路径，否则使用 `<gameDir>/meteor-client/scripts`。
- `ScriptManager.init()` 确保脚本目录存在，随后读取 `scripts.nbt`、扫描文件，并为已导入且启用的脚本注册模块。`Scripts` 页面只扫描根目录这一层的 `.mcs`；`libs/` 下的库不列为脚本模块。
- **脚本分发**：脚本随仓库 `scripts/` 与发布脚本包 `meteor-client-scripts-v0.2.3-alpha-scripts.zip` 分发（4 个 `.mcs` + `libs/common.mcs`，其中 `desert_sand_collector.mcs` 为 3.14）；用户复制到脚本目录后 Refresh → Import Selected。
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
- `ScriptParams` 把 `param` 声明映射为 Meteor 设置：`int`→整型、`double`→双精度、`bool`、`string`、`blockPos`、`blockPosList`→`BlockPosListSetting`、`vec3`、`item`、`itemList`、`blockList`、`stringList`，自动生成设置控件并做默认值/范围检查；非法默认值或范围在解析阶段报错，不注册模块。`group "标题";` 指令为后续参数写入 `ParamDecl.group`，构建设置时赋给 `Setting.section`（`group` 不是保留字，只在顶层且后跟字符串字面量时按指令解析；标题不能为空、每组至少一个参数）。
- **范围与持久化**：`range` 可用于 `int`/`double`、`string`（长度）、`itemList`/`blockList`/`stringList`（长度）与 `blockPosList`（长度）；`bool`/`blockPos`/`vec3`/`item` 不支持。列表/字符串范围通过设置的 `onChanged` 回调校验并回退到上一个有效值（记录警告 `Parameter 'x' was reset: ...`）；`int`/`double` 使用带范围的控件；脚本写入（`params`/`self.setParam`/`modules.setSetting`）越界时抛错且不修改设置。
- **`blockPosList`**：默认值为 `[x, y, z]` 整数列表的列表（可为空）；NBT 序列化为若干 `{ pos: [x, y, z] }` 复合标签；命令赋值解析 `x,y,z;x,y,z`；`BlockPosListSetting` 在设置页按行提供 `WBlockPosEdit`（X/Y/Z、Click、Set Here）与删除按钮，底部 `Add`（以玩家当前位置或安全默认值新增）与 `Reset`，编辑即时写回设置。运行中 `params` 读写为 `PosValue` 列表。
- **可折叠子分区**：`SettingGroup` 除主分组 `sectionExpanded` 外，新增 `sectionExpandedStates`（`Map<String, Boolean>`），随模块 NBT 持久化；`DefaultSettingsWidgetFactory` 在组内存在非空 `Setting.section` 时进入 `groupWithSubsections` 路径，按首次出现顺序分组渲染嵌套可折叠 `WSection`；未分组设置归入 `General`。展开状态由子分区的 `WSection.action` 写回 `sectionExpandedStates`，主分组仍写回 `sectionExpanded`。附带脚本的 `Parameters` 组因此显示为 7 个可折叠子分区。
- 模块设置页由 Meteor 的 `ModuleScreen` 自动渲染参数、Bind、Chat Feedback、Active；`ScriptModule.getWidget` 追加 `File`/`Script ID`/`Author`/`Version` 与 **`What does it do?`** 按钮，打开 `ScriptDetailsScreen`（读取元数据 `details`，缺省回退 `description`）。参数分区的渲染与折叠细节见 §6。

### 2.4 运行、暂停与结束

- 激活 `ScriptModule` 时：`ScriptParams.validateCurrent` 检查当前参数；创建 `ScriptRuntime` 并在 daemon 线程 `Meteor-Script-<scriptId>` 中运行解释器。脚本按顺序执行顶层语句；顶层函数不会自动调用（附带脚本的惯例是定义 `function main()` 并在顶层调用 `main();`）。
- `ScriptRuntime` 负责：客户端线程调度（`callOnClient`）、可取消的 tick/毫秒等待、Baritone 暂停感知、取消与错误汇报、自动停用、脚本打开的容器/合成界面追踪（`syncId` 集合）与关闭。脚本线程不直接接触 Minecraft 对象。
- **执行位置**：普通宿主调用在客户端线程执行；`world.seedBiome`/`isDesert`/`desertRegion` 只在客户端线程做世界/数据包检查，实际种子计算与区域 BFS 在脚本工作线程进行；`world.surfaceSand` 在客户端 tick 任务中分片扫描，脚本线程等待完成；`placeBatch`/`mineBatch`/Air-Jump/直走等长操作由 `ScriptClientTasks` 的每 tick 任务在客户端线程推进。
- **界面**：脚本不等待 GUI 关闭即可启动与运行；Meteor GUI 打开时，脚本打开的容器/工作台作为背景层显示在 GUI 下方，`Esc` 先关闭 GUI，`E` 可打开/关闭背景物品栏（§6）。
- 正常结束：自动取消激活，不显示错误。错误/`fail`/未捕获异常：格式化消息与调用栈（含导入库原文件/行号），聊天栏输入并写日志（即使 `debug=false` 也始终记录），随后自动取消激活。`self.disable()`/`self.stop()` 静默停止。玩家死亡时由 `ScriptManager.onTick` 以 `Player died.` 中止；断线时停止所有脚本、清空 `ScriptClientTasks` 并清理运行时。
- 所有结束路径统一执行：取消脚本移动（Baritone、traversal/后备跟随、直走、Air Jump、速度覆盖、输入/疾跑/水平速度、当前方块破坏），恢复 Baritone 的 `allowBreak`/`allowPlace`/`allowParkourPlace` 与 traversal 规划器设置，解除借用模块，关闭本次脚本打开的容器/合成界面（按 `syncId` 追踪；Meteor GUI 仍打开时只移除背景容器层，GUI 保留；玩家自己打开的界面不关闭）；`finally` 仍会执行（但取消不会被 `catch` 捕获）。
- 暂停：`ScriptManager.onTick` 每 tick 读取 `ScriptBaritoneControl.isBaritonePaused()`（Baritone 暂停进程 `Pause/Resume Commands`），同步所有运行中 runtime 的暂停状态并写日志/聊天；暂停期间等待、宿主调用与客户端 tick 任务冻结，超时扣除暂停 tick，`callOnClient` 若在暂停后到达客户端线程则延后为一次性 tick 任务；清理回调 `callOnClientCleanup` 仍立即执行。`SurfaceSandTask` 暂停时保留已扫描进度、恢复后继续；`MineBatchTask` 暂停时取消当前方块破坏，恢复后继续同一块；`PlaceBatchTask` 暂停时冻结等待与超时；Air Jump/直走任务暂停时停止水平运动并清空速度覆盖。
- **模块借用生命周期**：`modules.attach` 首次调用时快照模块设置并合并 overrides，必要时订阅事件总线并调用 `onActivate()`；借用期间设置读取走覆盖值，禁止修改/切换该模块；脚本结束、取消、死亡、断线或 `detach`/`detachAll` 时恢复真实订阅与设置；`modules.run` 只执行一次 tick 级逻辑并在结束后还原运行状态。

| 结束路径 | 行为 |
|---|---|
| 顶层语句执行完 | 自动取消激活；不显示错误 |
| 未捕获错误、`fail`/`assert` 失败 | 聊天栏 `[标题] 消息 + 调用栈`、始终写日志、自动取消激活 |
| `self.disable()` / `self.stop()` | 静默停止并取消激活；`finally` 仍执行 |
| 玩家死亡 | 以 `Player died.` 中止并取消激活 |
| 断线/退出世界 | 全部脚本停止、tick 任务清空、借用全部解除 |
| 手动停用 / `#stop`/`#cancel` | 线程取消；`#stop` 统计并提示停止数量 |
| 以上任意路径 | 取消移动/traversal 控制与破坏、恢复 Baritone 设置、解除借用、关闭脚本打开的界面（保留 Meteor GUI 与玩家自己的界面） |

### 2.5 日志与调试（`ScriptLog`）

- **宿主任务诊断**：`ScriptLog.info(...)` 仅在 `ScriptManager.isDebugLoggingEnabled()` 为 true 时写入 `MeteorClient.LOG`；该判定为“存在任一已激活/运行中且自身 `debug` 参数为 true 的脚本”（另检查 runtime）。`PlayerApi` 中 AirJump 拾取/爬升（含 `terrain blocking ahead ... raising cruiseY ...`）、移动/速度、Direct walk 等诊断均走 `ScriptLog.info`；`WorldApi` 的 `surfaceSand` 分片与 `escapeInfo` 耗时、`SeedBiomeMap` 区域计算耗时在 `-Dtraversal.debug=true` 时输出诊断行；`ScriptLog` 不处理 `warn`/`error`，需要始终记录的日志直接调用 `MeteorClient.LOG`。
- **脚本 `log` 对象**（`ScriptApi.LogValue`）：`log.info`/`log.debug` 按当前 runtime 的 `isDebugEnabled()`（来自该脚本模块的 `debug` 参数）门控，`log.debug` 与 `log.info` 同为 info 级；`log.warn`/`log.error`（别名 `warning`/`err`）始终写入。前缀 `[Script: 标题]`，多个参数以空格连接。
- **始终写入的日志**：
  - `ScriptModule` 在 `onActivate`/`onDeactivate` 写 `[Script: <标题>] Started (<文件> v<版本>).` / `Stopped (...)`；
  - 启动/参数检查错误（`ScriptModule.sendScriptError`）与运行时错误/`fail`/未捕获异常（`ScriptRuntime.sendError`）先 `LOG.error`（游戏中再发聊天），不受 `debug` 影响；
  - `ScriptManager` 的 `Scripts folder: ...`、`Baritone paused/resumed: N running script(s) ...`、`Baritone #stop: ...` 及参数重置等警告；
  - 脚本详细进度（游走、选铲、缓存、拾取、夜间取料/建壳/清理/高跳等）由脚本自身 `log.info`/`log.warn` 输出，默认 `debug=false` 时 `log.info` 不写入，只有警告/错误、生命周期与上述状态行保留；放弃夜间流程的原因还会通过 `chat.info` 提示玩家。
- 开启 `debug=true` 后恢复详细脚本与宿主日志。由于宿主诊断是全局门控，只要有一个运行中脚本开启 `debug`，其他运行中脚本触发的宿主诊断也会被记录；脚本自身的 `log.info`/`log.debug` 仍只按该脚本自己的 `debug` 决定。

## 3. 语言实现（`systems/scripts/lang`）

- 流程：`Lexer`（Token 与位置）→ 递归下降 `Parser` → AST（`Expr`/`Stmt`、`FunctionDecl`、`ParamDecl`、元数据）→ `ScriptProgram` → `Interpreter`。`ScriptParser.parse` 是入口。
- **参数声明与分组**：`Parser` 识别 `param name: type = default "说明" [range min..max];` 与顶层上下文指令 `group "标题";`；`ParamDecl` 携带 `group`。`group` 不是关键字，只有位于顶层且后跟字符串字面量时才作为分组指令；空标题、组内无参数都会报解析错误。支持 `int`、`double`、`bool`、`string`、`blockPos`、`blockPosList`、`vec3`、`item`、`itemList`、`blockList`、`stringList`；`blockPosList` 默认值校验为 `[x,y,z]` 整数列表的列表，支持 `range`（列表长度）；字符串/列表范围仅允许整数边界。

```
.mcs 文件 ─► ScriptImports 展开（libs/、行号映射）─► Lexer ─► Parser ─► ScriptProgram(AST+元数据+param+group)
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
- **客户端线程调度**：`ScriptRuntime.callOnClient` 检查取消与暂停，把任务提交到客户端线程并等待结果；暂停在任务真正执行前发生时延后到恢复后；错误/取消经 future 回传。`callOnClientCleanup` 用于取消后的清理。涉及容器/工作台的 API（`ContainerApi.waitForContainer`/`currentHandlerOrNull`、`CraftApi.waitForTable`、`ScriptRuntime.closeContainerScreenIfOpen`）通过 `ScreenLayering` 识别当前可见的 `HandledScreen`（含背景层），点击仍走 `currentScreenHandler`。
- **客户端 tick 任务**：`ScriptClientTasks` 维护每 tick 任务队列，由 `ScriptManager.onTick` 驱动，断线清空。承载：
  - `MineBatchTask`：批量流水线挖掘、工具约束与每调用最坏情况耐久预算（`剩余耐久 - toolMinDurability`）、逐块复核、流体安全、超时/暂停（暂停时取消当前破坏并恢复后继续同一块）、`toolLost`/`remaining`/`cancelled`/`error` 结果。
  - `PlaceBatchTask`：最多 128 个位置按序放置并逐块验证；`existing`/`skipped`/`failed` 分类，无支撑/超出 `reach`/未加载直接失败，等待超时后重试一次；前一块放好的方块可作为后续支撑；暂停冻结、取消时任务以异常结束、玩家死亡/世界不可用返回部分结果。
  - `SurfaceSandTask`：`world.surfaceSand` 的 tick 分片扫描；首次 tick 枚举请求范围内已加载区块的列，每 tick 以约 3 ms 预算扫描（每 48 列检查一次预算），完成后通过 future 返回；暂停冻结、取消时以异常结束任务；结果只覆盖扫描开始时的已加载列。
  - `AirJumpTask`（`airJumpTo`）与 `AirJumpPickupTask`（`airJumpPickup`）：安全连续或 burst/recover 跳跃节奏；`AirJumpTask` 支持 `requireGround`、`stuckTicks`、撞边爬升；`AirJumpPickupTask` 支持直线 XZ 巡航、`maxLift` 碰撞抬升上限、障碍前向扫描与按需抬升、`cruiseY`/`alignRange`、`stuckTicks`、洞穴/覆盖地下中止、末段冻结视角、一次落地跳或直接落地（`noFall`/`landingJump`）。
  - `DirectWalkTask`（`walkTo`）：短距直走、自适应步长、低目标不起跳、振荡/卡住/洞穴中止、暂停冻结与速度覆盖清理。
- **移动与速度**：`MoveSession` 在脚本线程循环调用客户端快照并驱动 Baritone `GoalNear`/`GoalNearXZ`，处理到达、超时（`<=0` 无限制）、`stallTicks`、`stopOnReachableSand`、净进展/振荡保护（窗口 `max(24, stallTicks>0 ? stallTicks : 32)` tick）、洞穴/地下拒绝与中止；移动期间临时关闭 `allowBreak`/`allowPlace`/`allowParkourPlace`。`ScriptMovement.cancel` 统一取消 Baritone、traversal/后备控制、强制按键、移动输入、疾跑、水平速度与破坏。`ScriptSpeedControl` 以 `PlayerMoveEvent`（LOWEST 优先级）在 Meteor Speed 之后处理 DIRECT/AIR 覆盖；BARITONE 由 traversal 接管（用户 Speed 激活时 traversal 只做限流；脚本速度时 traversal 直控，`ScriptSpeedControl` 让出覆盖）。速度在移动结束/超时/失败/取消时清除。
- **traversal 集成**：`PlayerApi.parseMoveSpeed` 接受 `0..30`；`MoveSession` 在 `speed > 0` 时调用 `ScriptSpeedControl.beginBaritone(speed)` 并设置自定义目标；`CustomGoalProcessMixin`/`PathingBehaviorMixin` 观察目标、规划与外部取消；`PathExecutorSpeedMixin` 在 `PathExecutor` tick 入口调用 traversal，随后按 `isYielding()`/后备跟随器/原生执行器回退。详见 §5。
- **Step 与 Baritone**：`PlayerApi` 暴露只读 `stepHeight`（`getStepHeight()`）。`Step` 每 tick 同步玩家 `stepHeight` 与 Baritone `assumeStep`/`sprintAscends`（仅真实可步进且 `height >= 1` 时设置，否则恢复进入前值；`onDeactivate` 全恢复）；`MovementStepMixin` 在 `Movement.update` 返回时清除可步进 1 格上升的强制 JUMP，水上升/跑酷/立柱保留跳跃。脚本 `useStep` 借用/沿用 Step，并通过 `player.stepHeight` 判断 1 格抬升是否可直接走上。
- **界面与脚本**：`ContainerApi`/`CraftApi`/`ScriptRuntime` 使用 `ScreenLayering` 识别背景容器；脚本通过 `markScriptScreen(syncId)` 记录自己打开的容器/工作台，结束/出错时仅关闭这些 `syncId` 对应的界面（若为背景则只清除背景层）；玩家自己打开的容器/物品栏/Meteor GUI 不会被关闭。相关界面细节见 §6。
- **日志**：宿主任务诊断走 `ScriptLog.info`，脚本侧走 `ScriptApi.LogValue`；详细日志的 `debug` 门控、始终记录的错误/生命周期/状态行见 §2.5。错误路径（`sendScriptError`/`sendError`）在 `debug=false` 时仍写日志并在游戏中发聊天。
- **安全机制**：统一可达距离检查（基准 4.5；`mine`/`mineBatch`/`placeBatch` 的 `reach` 上限 6.0；`placeBlock`/`placeBatch` 的支撑点击允许眼距约 5.4）；客户端区块管理器判断加载；3×3×3 邻域/连续沙柱/上方流体的流体安全；`escapeInfo` 与 `MoveSession`/`DirectWalkTask`/`AirJumpPickupTask` 的洞穴/地下保护。工具约束与耐久：`toolMinDurability` 是**工具允许达到的最小剩余耐久**（默认 1；0 表示不检查），只有剩余耐久 > 该值才开新块；`mineBatch` 每调用按最坏情况（每块最多 1 点）预算 `剩余耐久 - toolMinDurability` 并逐块复核，失配/预算耗尽返回 `toolLost`；`mine` 在开始前与途中执行同一规则并抛错；`inv.bestToolFor` 要求剩余耐久 > `minDurability`（默认 1，即至少 2）；脚本 `minDurability` 与之同义（停在 `minDurability`），`nightPickaxeMinDurability` 是独立的选择阈值。`SneakUtils` 自动潜行并恢复；脚本打开的容器/合成界面按 `syncId` 追踪并自动关闭；traversal 规划器设置在退出时恢复。
- **数据与查询**：`SeedBiomeMap` 使用客户端内置 1.20.1 主世界 multi-noise 数据按种子计算群系与沙漠连通区域；**在脚本工作线程执行**（客户端线程只捕获 `DefaultResourcePack`），`session(seed, pack)` 按需加载 worldgen 注册表与 `NoiseConfig`（最多 4 个 seed 会话），`desertRegion` 另有最多 12 个键的区域结果 LRU 缓存（按 `seed/y/cellSize/connectDistance/maxCells` 建键，同一键下可保存多个起始格的结果；起始格落在已缓存区域内直接复用）。`WorldApi` 提供 tick 分片 `surfaceSand`、可采沙、`walkRoute`（XZ 或含高差的 3D 测地评估）、`containersNear`、`itemDrops`（`maxDropDepth`/`exposedOnly`/`groundOnly`/`maxRelativeDepth`/`maxCoverDepth`）、`escapeInfo` 等分析；`InventoryApi` 直接操作玩家槽位并提供 `bestToolFor`/`compact`/`dropLeast`；`ContainerApi`/`ContainerValue` 提供 `take(itemId, count?)`、`swap` 与批量 `deposit`；`CraftApi` 选择工作台配方并自动开台/收尾，支持批量 `make` 与低层 2×2 `grid`/`result`/`place`/`takeResult`/`clearGrid`。`cache` 是按脚本 ID 隔离的进程内字符串映射，`ModuleBorrow` 通过 `Setting` 重定向与事件总线实现借用，不污染真实状态。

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

- 默认关闭。启动参数 `-Dtraversal.debug=true`（或环境变量 `TRAVERSAL_DEBUG=1`）启用；`-Dtraversal.debug.file=<path>` 指定输出文件，默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`。该开关同时启用 `SeedBiomeMap`/`surfaceSand`/`escapeInfo` 的诊断输出（§4、§2.5）。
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

### 6.1 Scripts 页面、模块设置页与详情页

- **顶层 Scripts 页面**（`gui/tabs/builtin/ScriptsTab` → `ScriptsScreen`）：显示脚本目录，工具栏提供 `Refresh`、`Select All`、`Clear`、`Import Selected`；Available 列表显示未导入脚本与解析状态，Imported 列表显示 `Running`/`Enabled`/`Disabled`/`Error` 及 `Settings`/`Enable`/`Disable`/`Remove`；刷新保留顶栏；页面提示从脚本包复制脚本后 Refresh。
- **模块设置页**：`Modules > Scripts` 中每个脚本是 `ScriptModule`；左键切换运行、右键打开设置。`ModuleScreen` 的 Bind 区使用 `WMultiKeybind`（多键组合逐行显示、可添加/删除/重置），参数由 `ScriptParams` 自动生成；参数 `group` 对应设置子分区（§6.2）。
- **详情页**：`ScriptDetailsScreen` 由 `What does it do?` 打开，标题为 `<标题> - Description`，显示元数据与纯文本段落（`\n\n` 分段），提供全宽 `Back`。
- **多键 Bind**：`KeyChord` 表示一个或多个键盘键/鼠标按钮的组合，按精确 GLFW 键码匹配（左右 Ctrl/Alt/Shift 区分），所有成员同时按下即触发（额外键忽略），最多 8 个输入；捕获逻辑在 `Modules` 中，按键状态来自 `Input` 原始状态；序列化为 `{ keys: [{ isKey, value }, ...] }` 并兼容单键迁移。`WBlockPosEdit` 提供坐标输入框实时写回与安全回退。

### 6.2 可折叠参数分组与设置子分区

- **数据模型**：`Setting.section` 是可选 UI 子分区标题；脚本 `param` 通过 `group "标题";` 把分组写入 `ParamDecl.group`，`ScriptParams.buildSettings` 再赋给 `Setting.section`。`SettingGroup` 保留主分组折叠状态 `sectionExpanded`，并新增 `sectionExpandedStates`（`Map<String, Boolean>`）记录各命名子分区的展开状态；两者随模块 NBT 保存与恢复（`SettingGroup.toTag`/`fromTag`）。
- **渲染路径**：`DefaultSettingsWidgetFactory.group` 先检查组内是否存在非空 `Setting.section`；没有则沿用单一表格路径（无 `Setting.section` 的普通模块）。存在非空 `section` 时进入 `groupWithSubsections`：
  - 主分组仍是 `theme.section(group.name, group.sectionExpanded)` 的 `WSection`；其下按首次出现顺序为每个子分区标题创建嵌套 `WSection`，初始展开状态取 `sectionExpandedStates.getOrDefault(title, true)`，点击标题时把 `isExpanded()` 写回 `sectionExpandedStates`。
  - 未指定 `section` 的设置在有其它子分区时归入 `General` 子分区。
  - 每个子分区拥有独立 `WTable`，但所有子分区共享全局最大标签列宽（`theme.textWidth` 最大值作为 `labelCell.minWidth`），保证跨分区控件列对齐；标签 tooltip 仍为设置说明（含脚本范围说明）。
  - 设置搜索按 `setting.title` 过滤：无匹配项的子分区不渲染；无任何可见设置时整组不渲染。隐藏设置（`Setting.isVisible()`）不进入子分区布局。无子分区路径仍用 `RemoveInfo` 行移除机制处理隐藏设置。
- **折叠标题样式**：`WSection` 负责展开/收起动画、裁剪渲染与事件传播（折叠时子控件不接收事件）。`WMeteorSection` 把折叠三角叠加绘制在标题行右侧，而不是占用流式布局宽度；`WMeteorHorizontalSeparator.rightGap` 让水平分隔线在三角位置前结束，同时标题仍按整行居中。含自定义 `headerWidget` 的分区保留右侧布局空间；无 `headerWidget` 的分区通过 `rightGap` 预留三角宽度。
- **效果**：带 `group` 的脚本设置页显示 `Parameters` 主分组及 7 个可折叠子分区；展开状态随模块配置保存，重新打开设置页或重启后保持。`BlockPosListSetting` 的行内编辑器见 §6.4。

### 6.3 界面分层（`ScreenLayering`）

- **目标**：Meteor GUI（所有 `WidgetScreen` 及其子类，如模块设置页、Scripts 页面）打开时，原版 `HandledScreen`（容器、物品栏、工作台等）不再替换 GUI，而是作为背景层渲染在 GUI 下方，GUI 保持可交互且置顶。
- **拦截与挂载**：
  - `MinecraftClientMixin` 在 `setScreen` HEAD 处先处理 `OpenScreenEvent`，随后（仅当 `MeteorClient.mc != null`）调用 `ScreenLayering.interceptSetScreen(screen)`，返回 true 时取消原版替换。正常启动时 `MinecraftClient.<init>` 早期就会调用 `setScreen`，而 `MeteorClient.mc` 在其构造尾部才赋值；该守卫与 `ScreenLayering` 入口的判空一起避免启动期访问未初始化客户端。
  - 当前为未关闭的 `WidgetScreen` 且 `next` 为 `HandledScreen` 时，`ScreenLayering.attachBackground` 把 `HandledScreen` 设为 `WidgetScreen.backgroundScreen`，调用 `onDisplayed()` 与 `init(client, scaledWidth, scaledHeight)`，并取消原版替换（`currentScreen` 仍是 Meteor GUI）。
  - 当前为 `WidgetScreen` 且 `next` 为另一个 `WidgetScreen` 时，把背景层转移到新 `WidgetScreen`（`takeBackgroundScreen`/`setBackgroundScreen`），保持容器在页面跳转期间不丢失。
  - 当前为 `WidgetScreen` 且有背景层、`next == null` 时，用 `ScreenLayering.beginHandledScreenClose`/`endHandledScreenClose` 标记（由 `ClientPlayerEntityMixin` 在 `closeScreen` 头尾设置）区分两种来源：底层容器被关闭（脚本/`E`/服务端）→ 只清除背景层并保留 GUI；GUI 自身关闭（例如关闭按钮触发 `setScreen(null)`）→ 让 `WidgetScreen` 正常关闭，`removed()` 恢复背景 `HandledScreen`。
  - 范围仅限 `HandledScreen` 子类；聊天、暂停、死亡、主菜单等其它界面仍按原版替换当前界面。
- **渲染与输入转发**：`WidgetScreen.render` 先渲染背景 `HandledScreen`，再按缩放系数渲染自身；`resize` 同步转发给背景；鼠标点击/释放/移动/拖拽、按键释放、字符输入等未被 GUI 消费时转发给背景；`scroll` 不转发（保持 GUI 滚动）。`WidgetScreen.keyPressed` 的特殊规则：
  - 有背景层时，`Esc`（且 `shouldCloseOnEsc()`）无条件先关闭顶层 Meteor GUI；关闭路径恢复背景容器，背景容器保持打开。
  - 未消费的按键先交给背景 `HandledScreen`；因此有背景容器/物品栏时按 `E` 会由背景界面处理（关闭背景容器/物品栏），而 GUI 保留。
  - 无背景层时，若未聚焦文本输入框、`!locked`、游戏可更新，且按键匹配物品栏键（默认 `E`），则把新的 `InventoryScreen` 作为背景挂到当前 GUI 下方；在文本输入框聚焦时 `E` 仍用于输入字符。
  - `TAB` 文本框焦点切换、复制/粘贴等 GUI 自身快捷键保持原行为。
- **背景容器的识别与脚本接入**：
  - `ScreenLayering.visibleHandledScreen()` 返回当前 `HandledScreen`（若当前就是）或 `WidgetScreen.backgroundScreen`（若为 `HandledScreen`）；`isHandledScreenVisible()` 为对应布尔值。
  - `ContainerApi.waitForContainer` 在确认 `isHandledScreenVisible()` 且 `currentScreenHandler` 为受支持容器时才返回 `ContainerValue`，并在成功时 `markScriptScreen(syncId)`；`currentHandlerOrNull()` 同样用 `isHandledScreenVisible()` 判断 `isOpen` 与 `craft` 协作。
  - `CraftApi.waitForTable` 用 `isHandledScreenVisible()` 判断合成台是否打开；工作台作为背景时仍可正常合成。
  - `ScriptRuntime.closeContainerScreenIfOpen` 只在 `isHandledScreenVisible()` 且当前 `syncId` 属于本脚本打开的集合时调用 `closeHandledScreen()`；若为背景容器，则只清除背景层，Meteor GUI 保留；玩家自己打开的容器不在集合中，不会被关闭。
  - 由于容器/工作台点击始终走 `player.currentScreenHandler`，位于 GUI 下方的背景容器仍可正常取放与合成；`inv.*` 修改类调用与直接操作 2×2 玩家合成格的 `craft.*` 低层调用要求玩家自身 handler，在容器/工作台为当前 handler 时仍会报 `A container screen is open...`，与 GUI 是否显示无关。
  - `container.close()` 关闭当前非玩家容器、`craft.close()` 关闭当前合成台；若其为背景层则只清除背景，GUI 保持打开。

### 6.4 方块列表坐标编辑（`BlockPosListSetting`）

- `BlockPosListSetting` 保存 `List<BlockPos>`，默认值可为空；`DefaultSettingsWidgetFactory` 为它注册 `blockPosListW`，在表格中嵌入 `BlockPosListSetting.fillTable` 生成的子表。
- 每个坐标一行：`WBlockPosEdit`（X/Y/Z 三个文本输入框；可更新时提供 `Click` 取点与 `Set Here` 设为玩家当前方块位置）与删除按钮；修改在 `actionOnRelease` 时写回新列表并触发设置校验。底部提供 `Add`（以玩家当前方块位置或默认坐标新增一行）与 `Reset`（恢复默认列表并重建行）。
- NBT 以 `{ pos: [x, y, z] }` 列表保存；命令赋值按 `x,y,z;x,y,z` 解析；越界列表长度由 `ScriptParams` 的 `onChanged` 回退并记录警告（§2.3）。

### 6.5 方块/实体选择器字体与图标

- `WVanillaLabel` 用 `mc.textRenderer` 测量并通过 `GuiRenderer.vanillaText` 在 post-render 阶段以 `DrawContext.drawText`（2× 缩放、无阴影）绘制；`WItemWithLabel` 增加 vanilla 字体模式，供方块列表/方块设置/方块数据设置使用；实体类型列表使用 `WEntityWithLabel`（`theme.entityWithLabel`）。`EntityIcons` 按 `EntityType` 创建并缓存不加入世界的实体实例（玩家用 `OtherClientPlayerEntity`/Steve；`GIANT` 复用僵尸；物品实体/物品框设沙堆；`PAINTING`/`FALLING_BLOCK`/`MARKER`/`INTERACTION`/三类 display 用可见物品回退，创建失败→屏障；不使用刷怪蛋）。`EntityIconRenderer` 用 `EntityRenderDispatcher` 渲染真实模型（固定 35° yaw、age 0），按包围盒缩放适配 32×32 单元格（鱿鱼特殊缩小、小鱼/物品最小分母），以与父 scissor 相交的 GL scissor 裁剪到本格，并保存/恢复深度测试状态、掩码、cull、blend 与 shader colour，避免影响后续 GUI 文字；异常只写 debug 日志不崩界面。`WEntityIcon` 仅渲染窗口内可见行；图标为实时渲染（按实体类型缓存实例，未做纹理缓存），未做 GPU 性能基准。

### 6.6 名称/ID 搜索与搜索框字体

- `LeftRightListSettingScreen` 增加 `getValueId`/`getSearchPlaceholder` 扩展点；`Utils.searchId(Identifier, filter)` 仅匹配 **ID 的 path**（目标命名空间忽略；查询先 trim/lowercase，若含 `:` 则取冒号后的 path，空格→下划线），返回 3=精确、2=前缀、1=子串、0；名称搜索保留原有词/Levenshtein 行为，ID 命中（1000+分数）排在名称匹配之前。`BlockListSettingScreen` 覆盖 `getValueId`/占位符，`BlockSettingScreen`、`BlockDataSettingScreen` 与 `EntityTypeListSettingScreen` 直接调用 `searchId`；占位提示 `Search name or ID`；物品/其他列表选择器保持原样（仅名称）。搜索框使用 `WVanillaTextBox extends WMeteorTextBox`（`gui/themes/meteor/widgets/input/WVanillaTextBox.java`）：以 `mc.textRenderer` 2× 测宽/定高，经 `GuiRenderer.vanillaText` 绘制文本、占位符、选区与光标（占位符 RGB 保留，alpha 下限 150），由 `GuiTheme.vanillaTextBox`/`MeteorGuiTheme` 创建；`LeftRightListSettingScreen`（方块列表等 LeftRight 选择器）、`EntityTypeListSettingScreen`、`BlockSettingScreen`、`BlockDataSettingScreen` 接入，Notebot/模块搜索/普通设置输入框仍用 Meteor 字体。已知限制：ID 仅 path 精确/前缀/子串（无模糊拼写；查询中的冒号一律视为命名空间分隔）；仅方块/实体选择器支持 ID 搜索；仅选择器搜索框改用 MC 字体；列表/分组标题仍为英文。

## 7. 构建与兼容

- Gradle 8.1.1 wrapper；Fabric Loom 1.2-SNAPSHOT；Java 17；Minecraft 1.20.1、Yarn `1.20.1+build.1`、Fabric Loader 0.14.21、Fabric API 0.84.0+1.20.1；内嵌 Baritone（`modInclude`）与 `launch` 子项目（shadow）。
- `build.gradle` 将 `remapJar` 产物固定命名为 `meteor-client-0.5.4-scripts.jar`（`mod_version=0.5.4`、`archives_base_name=meteor-client`）；`fabric.mod.json` 的 `id` 仍为 `meteor-client`，版本 0.5.4。
- `MovementStepMixin`、`CustomGoalProcessMixin`、`PathingBehaviorMixin`、`PathExecutorSpeedMixin` 注册在 `src/main/resources/meteor-client-baritone.mixins.json`（`required: true`、`compatibilityLevel: JAVA_17`）；界面分层与生命周期标记使用的 `MinecraftClientMixin`、`ClientPlayerEntityMixin` 注册在主 `meteor-client.mixins.json`；`GuiRenderer`/`GuiTheme` 增加 vanilla 文字/实体图标/搜索框入口，`SettingsWidgetFactory`/`DefaultSettingsWidgetFactory` 增加 `BlockPosListSetting` 与设置子分区渲染。项目发布版本 `v0.2.3-alpha`（预发布）独立于基础版本 `0.5.4`；发布附件为 `meteor-client-0.5.4-scripts.jar` 与 `meteor-client-scripts-v0.2.3-alpha-scripts.zip`。
- jar 不包含脚本资源（无 `assets/meteor-client/scripts/`）；`scripts/` 随仓库与发布脚本包分发，无需与 `src/main/resources` 同步；`processResources` 展开 `fabric.mod.json` 版本字段；`jar` 打包 LICENSE。完整构建与发布流程见 [BUILDING.md](BUILDING.md)。

## 8. 扩展方式与限制

- **新增脚本**：在 `scripts/` 放置 `.mcs`（可复用 `libs/`），随仓库/脚本包分发，用户复制到脚本目录后通过 Scripts 页刷新/导入；`script` 元数据与 `param`/`group` 声明决定标题、摘要/详情、设置控件与可折叠分区；脚本不打包进 jar，新增/修改脚本无需重新编译 Java，若随版本发布则重新打包脚本 zip 并更新版本元数据。
- **新增宿主 API**：在 `systems/scripts/api/` 对应命名空间实现成员，或由 `ScriptApi.createGlobals` 注册新全局；客户端状态访问统一走 `api.client(...)`，参数用 `ScriptValues` 转换，错误抛 `ScriptRuntimeError`，取消由 runtime 检查；复杂/跨 tick 逻辑放入 `ScriptClientTasks.TickTask` 并实现暂停冻结与取消清理。耗时且不依赖逐 tick 状态的纯计算可放脚本线程或拆为分片任务（参考 `SeedBiomeMap` 与 `SurfaceSandTask`）；涉及界面识别时使用 `ScreenLayering`。
- **新增参数类型/参数 UI**：在 `ScriptParams` 中补充类型枚举、默认值转换、范围校验与设置映射，在语言 `ParamDecl`/`Parser` 中允许对应关键字，并按需增加 `Setting` 子类与 `DefaultSettingsWidgetFactory` 工厂；脚本分组通过 `group` → `Setting.section` 复用可折叠子分区，不需改脚本 API。
- **新增模块借用/界面**：借用通过 `ModuleBorrow` 与设置重定向实现；新界面遵循现有 `TabScreen`/`WindowScreen`/`WMultiKeybind` 结构；新设置页沿用 `DefaultSettingsWidgetFactory`/`WSection` 的折叠机制，注意 `WMeteorSection` 的三角叠加与 `rightGap`；选择器行可用 `WEntityWithLabel` / `WItemWithLabel(vanillaFont)` / `WVanillaLabel`，需要 Minecraft 字体搜索框时用 `theme.vanillaTextBox(...)`，需要 ID 搜索时覆盖 `LeftRightListSettingScreen.getValueId` 与 `getSearchPlaceholder`（并调用 `Utils.searchId`）。新增 `HandledScreen` 交互时优先通过 `ScreenLayering.visibleHandledScreen()` 判断当前可见界面。
- **调整 traversal/后备跟随器**：补充移动类型或新场景时，先在 `TraversalRoute` 中正确分类并在 `TraversalController` 中处理委托/让出/到达判定；保持精确支撑几何（`-0.3..+1.3`、严格 AABB 重叠、落点余量 0.8）与规划器设置恢复；`TraversalJump` 的可行性需与当前 `Speed`/脚本速度一致。后备 `BaritoneSpeedFollower` 仅用于 traversal 不支持的 Speed 模式与普通路径，不修改速度，并保持可安全取消与特殊移动委托。
- **调整步进/速度**：Step 侧需同时维护 Baritone `assumeStep`/`sprintAscends` 与 `MovementStepMixin` 的跳跃抑制条件；`ScriptSpeedControl` 的 DIRECT/AIR 覆盖与 traversal 的脚本速度直控必须互斥（`handlesScriptSpeed()`），用户 Speed 始终优先；速度范围在 `PlayerApi.parseMoveSpeed`（0..30）、`ScriptSpeedControl.MAX_BARITONE_BPS`（30）与 `walkTo`/Air-Jump（0..20）之间保持一致。
- **已知限制**：
  - 种子群系仅支持 1.20.1 主世界，依赖客户端内置原版 worldgen 数据；首次调用需加载注册表；区域缓存最多 12 个参数组合键、采样会话最多 4 个 seed；`surfaceSand` 只覆盖首次执行时已加载的列，按 tick 分片完成且列数上限 262,144，Y 范围只返回完整落入的沙段。
  - `walkRoute` 是近似地表 Dijkstra（8 邻域、每步升降 ≤1 格），不是 Baritone 实际寻路；`geodesic` 模式把高差计入路线代价并以 3D 测地距离评估绕行；目标被沙盖埋住/悬空或玩家不在起点表面时返回 `ok=false`。
  - 语言无 Java 互操作/类/闭包，`async/await` 无并发；`modules.run` 为单 tick 近似；合成仅支持 crafting 配方（2×2 与工作台），容器仅支持所列类型；`os`/文件/`http` 无沙箱。
  - 容器/合成依赖服务端确认与同步（`QUICK_MOVE`/点击序列、批量合成、`take`/`deposit`），严格服务端或高延迟下可能只部分生效；`craft.make` 每份配方仍只产出配方自身数量，无空间时清理网格并返回已合成数量；低层 `grid`/`result`/`place`/`takeResult`/`clearGrid` 仅操作 2×2 玩家合成格。
  - `placeBatch` 最多 128 个位置，按序逐块验证、不移动玩家、不寻路；无支撑/超出 `reach`/未加载直接失败，等待超时后重试一次；`id` 有助于区分 `existing` 与验证成功；大批量放置需调用方分批并准备支撑。
  - 工具约束：`toolMinDurability` 是允许达到的最小剩余耐久（默认 1，停在 1，不会更低），只有剩余耐久 > 该值才开新块；`mineBatch` 按每块最多 1 点耐久做每调用预算，`mine` 单块前/中复核；`inv.bestToolFor` 要求剩余耐久 > `minDurability`（默认 1，即至少 2）；脚本 `minDurability` 同义，`nightPickaxeMinDurability` 是夜间清理的独立选择阈值；服务端拒绝/保护/延迟仍可能导致单块失败或超时，需按 `failedPositions`/`toolLost` 处理。
  - Air Jump 为直线 burst 跳跃，不绕障；`airJumpPickup` 只按路径地形 + 有限碰撞抬升（`maxLift` 默认 10、上限 64；脚本游走 48、拾取 10）规划巡航高度，过高/封顶/超出上限的障碍仍可能失败，需配合 `stuckTicks` 回退；部分服务端对连续漂浮 tick 有踢出限制，burst/recover 与跳跃节奏不能无限延长；高跳依赖 High Jump 倍率与客户端状态修改，受服务器反作弊与游戏睡眠限制影响。
  - traversal 路线选择仍由 Baritone 决定（不切角，背包影响规划），仅 Speed Vanilla + `only-on-ground` 关闭时主引擎接管，低净空挖穿依赖 Baritone 破坏/放置与合适镐，水/PILLAR 让出可能耗时数秒，`maxFallHeightNoWater=4` 在生存模式可能摔伤，`GoalNear`/`GoalNearXZ` 不触发合成坑跳跃回退，未对所有地形/服务器验证；脚本 `speed` 为客户端速度控制（Baritone/traversal 0..30，直走/Air-Jump 0..20），Step 高度 >1 仅客户端跨多格能力（Baritone 只规划 1 格、普通服务器会限制过大 step-up），严格服务端可能拒绝。
  - 界面分层仅覆盖 `HandledScreen` 子类；聊天、暂停、死亡等其它界面仍按原版替换；`Esc`/`E` 的转发依赖背景 `HandledScreen` 的按键处理，文本输入框聚焦时不触发 `E` 打开物品栏；背景容器下 `inv.*` 修改类操作与直接操作 2×2 玩家合成格的 `craft.*` 低层调用仍需先关闭容器或移除背景层。设置子分区依赖 `Setting.section`；`blockPosList` 的越界回退基于 `onChanged`（列表/字符串），`int`/`double` 由范围控件约束；`Click` 取点依赖 Marker 交互。
  - 选择器 ID 搜索仅按 path 精确/前缀/子串（忽略命名空间、无模糊拼写，查询中的冒号视为命名空间分隔），仅方块/实体选择器支持 ID 搜索，仅选择器搜索框改用 MC 字体（占位符 alpha 下限 150），列表/分组标题仍为英文，实体图标为实时渲染（仅可见行、无纹理缓存/GPU 基准），玩家用通用 Steve、末影龙较小偏暗、巨人复用僵尸、少数类型使用可见物品回退（无刷怪蛋）。
  - `debug=false` 时脚本 `log.info`/`log.debug` 与宿主任务诊断不写入日志（警告/错误、Started/Stopped、错误与少量状态行保留）；开启 `debug` 后日志可能包含种子/坐标等敏感信息。脚本 3.14 仅处理主世界沙漠地表沙；夜间庇护所依赖床与 27 砂岩（或 108 沙）、受游戏睡眠限制影响；清理/拾取可能因背包无法容纳或掉落被封死/超出重试范围而保留剩余掉落并提示；`os`/文件/`http` 无沙箱；部分容器/拾取行为（同 tick 连续 Shift+Click、被沙覆盖掉落物、批量合成）依赖服务端与地形，脚本需检查结果并处理失败；严格反作弊服务器可能拒绝高速移动、Air Jump 或高跳，请仅在允许自动化的环境中使用。
