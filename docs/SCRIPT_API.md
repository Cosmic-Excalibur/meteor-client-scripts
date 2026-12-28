# MCScript 脚本 API 参考

> 适用版本：Meteor Client Scripts `v0.2.3-alpha` 与附带脚本 3.14（基于 Meteor Client 0.5.4 / Minecraft 1.20.1 / Fabric；仓库 [Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)）。
>
> 本文档描述 MCScript 脚本可调用的宿主 API、参数与执行约定。语言语法、类型、控制流、内建函数与参数声明见 [USER_GUIDE.md](USER_GUIDE.md)；实现结构见 [ARCHITECTURE.md](ARCHITECTURE.md)。
>

## 1. 执行模型与通用约定

### 1.1 线程与客户端调用

- 每个激活的脚本模块运行在独立 daemon 工作线程中（名称形如 `Meteor-Script-<scriptId>`）；脚本不直接访问 Minecraft 对象：`world`、`player`、`inv`、`container`、`craft`、`modules`、`chat` 等宿主调用会调度到客户端主线程执行，脚本线程等待结果。语言不提供 Java 互操作、反射、类或线程创建。
- `sleep(ticks)` 按客户端 tick 等待（20 tick ≈ 1 秒）；`sleepMillis(ms)` 按毫秒等待；均可被停止/取消/死亡/断线立即唤醒。
- 脚本模块只有**已进入世界**才能激活；主菜单激活不会启动，加入世界后开始。激活后立即执行，不等待 GUI 关闭。单人暂停时集成服务端同时暂停、世界不推进；恢复后脚本继续。
- 种子群系/沙漠区域计算在脚本工作线程执行（客户端线程只做世界可用性检查并捕获原版数据包）；`world.surfaceSand` 在客户端线程按 tick 分片扫描，脚本线程等待完整结果（§4.3、§4.4）。
- 聊天栏、物品栏、多人暂停菜单与 Meteor 界面打开时脚本继续运行。Meteor GUI（`WidgetScreen`）打开时，容器、物品栏、工作台等原版 `HandledScreen` 会作为背景层渲染在 GUI 下方，而不是替换 GUI：
  - `Esc` 先关闭最上层 Meteor GUI（下方容器/物品栏保持打开），再按一次才关闭容器/物品栏；在 GUI 中未聚焦文本输入框时按 `E` 会打开玩家物品栏并置于 GUI 下方，已有背景容器/物品栏时按 `E` 会关闭背景层而保留 GUI。
  - 分层范围仅限 `HandledScreen` 类界面；聊天、暂停、死亡、主菜单等其它界面仍按原版行为替换当前界面。
- `container.open*`/`craft` 会先关闭当前非玩家容器界面；若 Meteor GUI 在最上层，新打开的容器或合成台会作为背景挂在 GUI 下方，GUI 保持可见，背景容器仍可正常取放与合成。脚本结束（正常或出错）时自动关闭**本次脚本打开过的**容器/合成界面（按 `syncId` 追踪），不关闭玩家自己的界面与 Meteor GUI；若当前开着非玩家容器界面（包括作为背景的容器/工作台界面），`inv.*` 的修改类调用与直接操作 2×2 玩家合成格的 `craft.*` 低层调用会报 `A container screen is open...`。

### 1.2 暂停语义

- 所有运行中脚本服从 Baritone 暂停状态：`#pause`（`#p`、`#paws`）或来自 AutoEat/AutoGap 的 `pause-baritone`、宏、Baritone `chatControl` 等其他来源的暂停都会生效；`#resume`（`#r`、`#unpause`、`#unpaws`）恢复。
- 暂停期间：`sleep`、`sleepMillis`、宿主调用与客户端 tick 任务冻结；`world.mine`、`world.mineBatch`、`world.placeBatch`、`moveTo`/`moveToXZ`、`airJumpTo`/`airJumpPickup` 的超时**不计暂停 tick**；`world.surfaceSand` 的分片扫描暂停、恢复后继续；`world.mineBatch` 暂停时取消当前方块破坏，恢复后继续同一块。客户端状态修改延后到恢复后执行。
- Baritone 路径（含 traversal 控制）随 Baritone 暂停；`walkTo` 与 Air Jump 任务暂停时停止水平运动并清除速度覆盖/空速，恢复后继续；移动结束/取消时清除速度覆盖与 traversal 控制。
- 取消/停止清理不受暂停影响，会立即在客户端线程执行；`#stop`/`#cancel` 可随时停止被暂停的脚本。
- 有脚本运行时，AutoEat 进食会暂停 Baritone 与脚本（`Scripts paused (Baritone paused)`）并在吃完后恢复，因此脚本不会与进食争抢主手槽位；脚本也会等待物品使用结束再切铲。

### 1.3 激活、结束、错误与取消

- 脚本按顺序执行**顶层语句**（顶层函数不会自动调用；惯例是定义 `function main()` 并在脚本末尾调用 `main();`）；顶层执行完毕：模块自动取消激活；用 `chat.info(...)` 等报告结果。
- 运行时错误、`fail(msg)`、未捕获异常：聊天栏显示 `[脚本标题] 错误消息 + 调用栈`，同时**始终写入日志**（即使 `debug=false`），模块自动取消激活；客户端不会崩溃。启动/参数检查错误同样始终写入日志并显示在聊天栏。
- 日志门控：默认 `debug=false` 时，脚本 `log.info`/`log.debug` 与宿主任务诊断不写入日志；`log.warn`/`log.error`、启动/停止、错误与少量状态行仍会记录（详见 §10.3）。
- `self.disable()`/`self.stop()`：安静停止（不显示错误），后续语句不执行，`finally` 仍会执行。
- 死亡：客户端 tick 检测到玩家死亡后，以 `Player died.` 中止脚本并取消激活；断线/退出世界时所有脚本停止、借用模块全部解除、客户端 tick 任务清空。
- 手动停用（再次左键模块、取消 Active、Scripts 页 Disable/Remove）：线程取消、等待唤醒，不显示错误。
- 以上所有结束路径都会取消当前移动（Baritone 路径与 traversal/后备跟随控制、`walkTo` 任务、速度覆盖、强制按键/移动输入、疾跑、水平速度、当前方块破坏），恢复 Baritone 的 `allowBreak`/`allowPlace`/`allowParkourPlace` 以及 traversal 临时应用的 `allowParkour`/`allowParkourAscend`/`maxFallHeightNoWater`，解除本脚本借用的模块，并关闭本次脚本打开的容器/合成界面（Meteor GUI 仍打开时只移除背景容器层，保留 GUI）。

### 1.4 位置、向量与值

| 写法 | 含义 |
|---|---|
| `[x, y, z]` | 列表字面量；多数位置/向量参数会按目标类型转为 `PosValue`（方块坐标）或 `VecValue`（浮点坐标）；要求 `PosValue` 的接口（如 `container.open`）请用 `pos(...)`/`blockPos(...)` 构造 |
| `pos(x, y, z)` / `blockPos(x, y, z)` | 构造 `PosValue` |
| `vec(x, y, z)` / `vec3(x, y, z)` | 构造 `VecValue` |
| `player.pos`、`entity.pos`、`drop.pos` / `player.blockPos`、`entity.blockPos`、`block.pos` | `VecValue` / `PosValue` |
| `.x` / `.y` / `.z` | 坐标分量；`PosValue` 为整数，`VecValue` 为浮点 |

- `PosValue` 还提供 `add(dx,dy,dz)`/`offset(...)`、`above(n?)`、`below(n?)`、`north(n?)`、`south(n?)`、`east(n?)`、`west(n?)`、`distanceTo(target)`；`VecValue` 提供 `add(...)`、`distanceTo(target)`、`length()`。
- 方块交互（`world.block`、`useBlock`、`placeBlock`、`placeBatch`、`attack`、`mine` 等）接受 `PosValue` 或 `[x,y,z]`；实体交互接受 `EntityValue`。
- `player.moveTo(pos)` 对 `PosValue` 以该方块为目标，对 `VecValue` 取其 `floor` 方块；`moveToXZ(x, z, ...)` 以 `(x+0.5, z+0.5)` 为水平中心。
- `param` 的 `blockPos` 类型值为 `PosValue`，`blockPosList` 类型值为 `PosValue` 列表（§10.2）。

### 1.5 物品 ID 与可达距离

- 物品、方块与实体 ID 使用带命名空间的字符串（如 `"minecraft:string"`、`"oak_planks"`）；省略命名空间时默认 `minecraft:`。
- 交互基准距离为 **4.5 格**（眼到目标中心）：
  - `player.inReach(target)` → ≤ 4.5；`player.inReach(target, margin)` → ≤ `4.5 + margin`。交互判定建议 `margin <= 0`；正 margin 只适合“接近中、准备移动”的启发式判断。
  - `useBlock`、`useOn`、`placeBlock`、`attack`、`attackEntity`、`interactEntity`、`container.open*` 按基准距离检查；`world.mine`/`world.mineBatch` 的 `opts.reach` 默认 **4.5**，范围 `> 0` 且 `<= 6.0`（**6.0 为服务端对方块破坏/交互的距离上限**）；`world.placeBatch` 的 `opts.reach` 同样默认 4.5，范围 `> 0` 且 `<= 6.0`。超出报 `... is out of reach (move closer)`。
  - `placeBlock`/`placeBatch` 还会检查目标相邻的支撑方块：实际点击的支撑方块可以在眼距约 5.4 格内（比目标位置远约 1 格），从平台边缘放置时通常无需额外前移；`placeBlock` 找不到支撑时抛错，`placeBatch` 把该位置记入 `failed`。
  - `reachableSand(reach)`/`hasReachableSand(reach)` 的 `reach` 是独立参数，允许 `0 < reach <= 8`，不要与 `inReach` 混用。

### 1.6 导入其他脚本（`import`）

- 顶层独立行：`import "libs/common.mcs";`（路径相对脚本根目录，缺省按 `.mcs` 处理，末尾分号可省略）。共享库放在 `scripts/libs/`；Scripts 页面只扫描脚本根目录这一层的 `.mcs`，`libs/` 不会列为脚本模块。脚本与 `libs/` 随仓库 `scripts/` 与发布脚本包分发，复制到脚本目录后 Refresh → Import Selected。
- 同一库只展开一次；循环导入、缺失文件、越界路径（`../`）报错；库内不允许 `script` 元数据块或 `param` 声明。
- 库内容在 import 位置内联，与主脚本处于同一全局作用域（无命名空间）；跨文件重复函数名报错；库语法/运行错误映射回原库文件名与行号（如 `at boom() libs/rt.mcs:3:5`）。修改主脚本或库文件后，在 Scripts 页点击 **Refresh** 重新加载（运行中的脚本会重启）；已导入脚本的参数设置保留。

### 1.7 Baritone 控制

| 命令（别名） | 行为 |
|---|---|
| `#stop` / `#cancel`（`#c`） | 停止全部运行中脚本：正常停用模块、清理移动/破坏/traversal 控制、关闭脚本打开的界面；聊天提示 `Stopped N running script(s) (Baritone #stop).` |
| `#pause`（`#p`、`#paws`） | 暂停全部运行中脚本；聊天提示 `Scripts paused (Baritone paused).` |
| `#resume`（`#r`、`#unpause`、`#unpaws`） | 恢复全部脚本；聊天提示 `Scripts resumed (Baritone resumed).` |

- 暂停状态每个客户端 tick 从 Baritone 暂停进程读取，因此 AutoEat/AutoGap 的 `pause-baritone`、宏或 `chatControl` 引起的暂停同样生效；`#stop`/`#cancel` 由聊天监听处理。手动 `#goto` 的 traversal/后备跟随执行在移动、下落与特殊移动中都能被 `#stop`/`#cancel` 立即取消。若只想让脚本停在当前阶段而不停用模块，请用 `#pause`。

## 2. 全局对象与函数

| 名称 | 说明 |
|---|---|
| `world` | 世界状态、方块/区块/实体/掉落物查询、种子群系、交互与挖掘（§4） |
| `player` | 玩家状态、视角、移动、traversal、速度与 Air Jump（§5） |
| `inv` | 玩家物品栏（§6） |
| `container` | 打开并操作箱子、木桶、潜影盒、漏斗、发射器、投掷器与驴/马/羊驼箱（§7） |
| `craft` | 合成（§8） |
| `modules` | 查询/管理其他模块、借用其功能（§9） |
| `self` | 当前脚本模块自身（§10） |
| `params` | 当前脚本参数，读写即读写对应模块设置（§10） |
| `chat` | 聊天栏：`info/warn/error(msg)`、`send/say(msg)`、`command/cmd(cmd)` |
| `log` | 客户端日志/控制台：`info/warn/error/debug(...)`，多个参数以空格连接；`info`/`debug` 仅在脚本 `debug` 参数为 true 时写入，`warn`/`error` 始终写入（§10.3） |
| `cache` | 按脚本 ID 隔离的内存字符串缓存（§10） |
| `os` / `http` / `json` / `items` | 系统调用、HTTP 客户端、`json.parse(text)`/`json.stringify(value, pretty?)`、物品注册表查询（§11） |
| `sleep(ticks)` / `sleepMillis(ms)` | 按 tick / 毫秒等待，可取消 |
| `pos(x,y,z)` / `blockPos(...)`、`vec(x,y,z)` / `vec3(...)` | 构造 `PosValue` / `VecValue` |
| `fail(msg)` / `assert(cond, msg?)` | 抛出运行时错误（也是内建函数；§12） |

> `chat.*` 与 `self.info/warn/error` 的聊天前缀为脚本标题（`[标题] 消息`）；`log.*` 前缀为 `[Script: 标题]`。`chat.command` 自动去掉前导 `/`。`cache` 的值为字符串，`set(key, null)` 删除键。`log.info`/`log.debug` 受 `debug` 参数门控；`chat.*` 消息不受 `debug` 影响。

## 3. 内建函数与语言

- 类型/长度：`len(x)`（字符串长度、列表元素数或映射键数）、`str(x)`、`int(x)`、`double(x)`、`bool(x)`、`typeof(x)`。
- 数学：`abs(x)`、`floor(x)`、`ceil(x)`、`round(x)`、`sqrt(x)`、`pow(a,b)`、`min(a,b,...)`、`max(a,b,...)`、`clamp(x,min,max)`、`random()`（[0,1)）、`randInt(min,max)`、`range(end | start,end | start,end,step)`（结束值不含；step 不能为 0）。
- 字符串/集合：`join(list, sep)`、`split(text, sep)`、`contains(container, value)`、`keys(map)`、`values(map)`。
- 错误：`fail(msg)`；`assert(cond, msg?)`（默认消息 `Assertion failed`）。
- 语法、类型与真值规则、运算符、`let`/`function`、`if`/`while`/`for-in`/`for(;;)`、`switch`、`try/catch/finally`、`throw`、字符串/列表/映射方法、`param` 与 `script` 元数据块、`group` 参数分组与 `blockPosList` 类型等，详见 [USER_GUIDE.md](USER_GUIDE.md) 与 §10.2。
- `async`/`await` 只是可读性标记：脚本没有真正的并发，`await` 仅求值其操作数。函数不是一等值（不能赋给变量或作为参数传递），也没有闭包；函数在顶层环境词法作用域中定义，可直接递归/互相调用；嵌套调用有最大深度限制。
- 语言没有类、模块命名空间、Java 互操作或反射；外部能力均来自本文档列出的宿主对象。

## 4. `world` — 世界、方块、实体与交互

### 4.1 状态属性（属性，无括号）

以下均为属性（无括号）：`dimension`（维度 ID，如 `minecraft:overworld`）、`difficulty`（`peaceful`/`easy`/`normal`/`hard`）、`timeOfDay`（世界时间，跨日可能超过 24000；按一天内时间判断时对 24000 取模）、`gameTime`、`day`（`gameTime / 24000`）、`weather`（`clear`/`rain`/`thunder`）、`raining`、`thundering`、`tps`（服务端 TPS 估计，按世界时间更新包间隔）、`clientTps`（客户端 TPS 估计，滚动 tick 采样平滑）、`ping`（毫秒）、`fps`。需要按一天内时间判断昼夜时请对 `timeOfDay` 取 24000 的模（如脚本的 `nightDayTime()`）。

### 4.2 读取世界、区块与表面

| 调用 | 返回 | 说明 |
|---|---|---|
| `world.biome(pos)` | string | 群系 ID；**区块未加载时报错** `Chunk at ... is not loaded` |
| `world.light(pos)` | int | 光照等级 |
| `world.chunkLoaded(pos)` / `world.chunkLoaded(x, z)` | bool | 区块是否已加载（按客户端区块管理器判断） |
| `world.waitChunk(pos, timeoutTicks?)` | bool | 等待区块加载，默认 200 tick；超时返回 false |
| `world.block(pos)` / `getBlock(pos)`、`world.blockId(pos)` | `BlockValue` / string / null | 未加载返回 null |
| `world.hasBlock(pos, blockId)` 或 `world.hasBlock(pos, blockIds)` | bool | 是否为指定方块（或 ID 列表之一）；未加载返回 false |
| `world.surfaceY(x, z)` / `world.surfaceY(pos)` | int | 该列最高阻挡移动方块的 Y（heightmap）；未加载返回 -1；整列为空返回世界底部下方 |
| `world.isExposedSurface(pos)`（别名 `isOpenSurface`） | bool | 点是否暴露于天空：`y >= 列顶 + 0.45`；未加载返回 false |
| `world.isSafeToMine(pos)`（别名 `safeToMine`） | bool | 挖掉该方块是否不会释放流体（§4.6）；未加载返回 false |

### 4.3 种子生物群系（1.20.1 主世界）

客户端不会从服务端获得原始世界种子，必须由脚本/用户显式传入 `seed`（十进制有符号 64 位整数）。查询使用客户端内置的 1.20.1 原版 multi-noise 世界生成数据，直接按种子计算主世界群系，**不要求区块已加载，仅支持主世界**。

| 调用 | 返回 | 说明 |
|---|---|---|
| `world.seedBiome(pos, seed)`（别名 `biomeFromSeed`） | string | 种子在 `pos` 处的原版群系 ID；`pos` 的 Y 参与采样 |
| `world.isDesert(pos, seed)` | bool | `seedBiome(pos, seed) == "minecraft:desert"` |
| `world.desertRegion(pos, seed, opts?)` | map | 以 `pos` 所在粗网格为中心，对种子沙漠图做连通区域 BFS |

- **采样高度**：地表群系请使用 `y=256` 或 `y=316`，不要用 `y=64`（高地势下方可能落入地下群系）。`seedBiome`/`isDesert` 使用传入 `pos` 的 Y；`desertRegion` 使用 `opts.y`（默认 256）。
- **线程与缓存**：`seedBiome`/`isDesert`/`desertRegion` 只在客户端线程做世界可用性检查并获取客户端内置原版数据包；种子/群系计算、首次 worldgen 注册表加载与 `desertRegion` 的连通区域 BFS 均在**脚本工作线程**执行，不占用渲染线程。`desertRegion` 按 `seed`/`y`/`cellSize`/`connectDistance`/`maxCells` 维护最多 12 个键的区域结果 LRU 缓存（同一键下可保存多个起始格的结果）：若起始粗网格落在已缓存区域内，直接返回缓存结果而不再泛洪采样；同一 seed 的 worldgen 采样会话另有最近 4 个的缓存。`seedBiome`/`isDesert` 不缓存单点结果（每次查询都很轻量）。
- `desertRegion` 的 `opts`：`cellSize` 默认 32（8..256）、`connectDistance` 默认 64（0..1024）、`maxCells` 默认 4000（1..20000）、`y` 默认 256。返回 `{ key, seed, cellSize, connectDistance, y, minGx, maxGx, minGz, maxGz, minX, maxX, minZ, maxZ, cells, truncated }`：`minX = minGx*cellSize`、`maxX = (maxGx+1)*cellSize`（Z 同理），`cells` 为 `[[gx,gz], ...]` 升序，达到 `maxCells` 时 `truncated=true`；结果始终包含起始粗网格；附近找不到沙漠时报错。使用前应显式检查（例如比较 `world.biome(pos)` 与 `world.isDesert([pos.x, desertY, pos.z], seed)`）再查询。

### 4.4 搜索、分析与掉落物

| 调用 | 返回 | 说明 |
|---|---|---|
| `world.findBlocks(minPos, maxPos, blockIds?)` | `BlockValue[]` | 在闭区间立方体内按 ID 查找，默认按距玩家由近到远排序；不传 `blockIds` 返回所有非空气方块；跳过未加载区块；总体积上限 **1,000,000** |
| `world.surfaceSand(minPos, maxPos)` | map[] | 可采地表沙段（见下）：列顶为沙的连续沙段，或向下最多 40 格内、顶部/侧面有露天空气的沙段；剔除流体不安全块。返回 `{x,z,topY,bottomY,count,top}`；**整段**须位于 `[minPos.y,maxPos.y]` 内才返回（不裁剪；同一 `(x,z)` 可多段）；请求矩形列数上限 **262,144**；跳过未加载区块；按 tick 分片扫描 |
| `world.reachableSand(reach, opts?)` | `PosValue[]` | 眼到方块中心 ≤ `reach`（`0 < reach <= 8`）的可采地表沙；按 Y 从高到低、同层按距眼睛由近到远排序；`opts.ignoreFalling` 默认 **true**（跳过正被 `falling_block` 覆盖的沙）；跳过未加载区块 |
| `world.hasReachableSand(reach)` | bool | 是否存在 `reachableSand(reach)` 中的可采沙；用于移动提前停止（`0 < reach <= 8`） |
| `world.escapeInfo(opts?)` | map | 分析地下/洞穴/坑/脱困目标；`opts.maxRadius` 默认 32（4..48）。返回 `{underground, cave, pit, exit, target, targetDistance, climb, ceilingBlocked, maxRadius}`：`exit` 为最近可达开放天空空气格 `[x,y,z]` 或 null；`target` 为最近坑沿 `[tx, feetY, tz, surfaceY]`（`feetY = surfaceY + 1`）或 null；无目标时 `targetDistance=-1`、`climb=0.0` |
| `world.walkRoute(from, to, opts?)`（别名 `walkableRoute`） | map | 在 `from`/`to` 附近可站立地表列上做 8 邻域 Dijkstra 近似（每步最多升降 1 格；见下）；返回 `{ok, reason, length, straight, detour, geodesic, geodesicDetour, yDiff, vertical, startTop, targetTop, nodes}` |
| `world.containersNear(center, radius?)` | `BlockValue[]` | 半径内可打开的容器：箱子/陷阱箱、木桶、潜影盒、漏斗、发射器、投掷器；以 `center` 为中心的立方体扫描（含角）；双箱只保留一侧；按距 `center` 由近到远；`radius` 默认 4（0..32）；跳过未加载区块 |
| `world.entities()` / `world.entitiesNear(pos, radius?)` | `EntityValue[]` | 当前世界全部实体 / 半径内实体（默认 16，按距 `pos` 排序） |
| `world.entitiesOfType(type, pos?, radius?)` | `EntityValue[]` | `type` 可为字符串、字符串列表或 `"*"`；默认中心玩家、半径 16 |
| `world.nearestEntity(type, pos?, radius?)` | `EntityValue` / null | 最近的存活匹配实体；`type` 传 `null` 或 `"*"` 表示任意；默认中心为玩家、半径 16 |
| `world.players()` / `world.nearestPlayer(pos?, radius?)` | `EntityValue[]` / `EntityValue` / null | 其他在线玩家（不含自己，按距离排序）/ 最近的其他玩家（默认半径 32） |
| `world.itemDrops(pos?, radius?, ids?, opts?)`（别名 `itemsNear`） | `EntityValue[]` | 掉落物实体；`pos` 默认玩家位置，`radius` 默认 8，`ids` 可筛选物品；按距中心排序。`opts` 见下 |

- **`surfaceSand` 扫描语义**：列顶（motion-blocking 最高方块）为沙时只取该连续沙段；否则自顶向下最多 40 格寻找有露天暴露的沙段（沙段顶部上方，或沙段顶部/顶部上方一格的四个水平邻格中存在开放天空空气格）。同一连续沙段从顶部向下扫描，遇到流体不安全块后其下方所有块一并排除；沙段上方仅隔空气/可替换方块存在流体时整段排除（§4.6 的流体安全规则）。扫描在客户端 tick 任务中分片执行：首次执行时枚举请求范围内**当前已加载区块**的列；每个 tick 约 3 ms 扫描预算（按列分批检查预算），完成前脚本线程等待；扫描开始后新加载的区块不纳入该次扫描，结果是该时刻已加载列的快照。`-Dtraversal.debug=true` 时可输出分片扫描诊断。
- **`itemDrops` 的 `opts`**：`maxDropDepth` 默认 **3.0**（0..24）；`maxRelativeDepth` 默认 0.0（0..16）；`maxCoverDepth` 默认 8.0（0..16）；`exposedOnly`（bool）；`groundOnly`（bool）。
  - 不传 `exposedOnly`/`groundOnly` 时：仅保留 `y >= center.y - maxDropDepth` 的掉落物（默认 `maxDropDepth=3.0` 仍生效）。
  - `exposedOnly: true`：在上述 `maxDropDepth` 过滤之外，还要求掉落物所在列暴露于天空（`y >= 列顶 + 0.45`）；浅坑（1×1 洞口、上方露天）中不超过 `maxDropDepth` 的掉落仍可命中。
  - `groundOnly: true`（优先于 `exposedOnly`，且**不再应用** `maxDropDepth`）：在地面掉落物与“沙盖正下方”掉落物之间筛选——位于列顶上方（`y >= 列顶 + 0.45`）的掉落物默认接受，但若其周围 8 列中至少 6 列的列顶比掉落物高 `maxRelativeDepth` 以上（深窄竖井/沟壑），则排除（`maxRelativeDepth <= 0` 时不检查此项）；低于列顶的掉落物仅当从掉落块上方一格到列顶**全部是连续沙方块**（无空气间隙、无非沙方块），且沙盖厚度 `列顶 - 掉落块 Y <= maxCoverDepth` 时接受；洞穴内、非沙屋顶下、空气间隙下方或过深地下的掉落物均被排除。`groundOnly` 适合“沙盖住掉落物后挖下去拾取”和过滤洞穴掉落。
  - 不传 `opts` 时仍应用 `maxDropDepth` 默认值 3.0；需要收集更深的露天掉落时显式提高 `maxDropDepth`（上限 24），或使用 `groundOnly` 并配合 `maxRelativeDepth`/`maxCoverDepth`。
- **`walkRoute` 语义与选项**：可站立的列要求其列顶（`surfaceY`）已加载、非空气、非流体、有碰撞形状且上方无流体；起点脚高须与 `startTop + 1` 相差 ≤1.2（否则 `ok=false`，玩家不在起点表面）；目标 `to.y` 须在 `targetTop - 0.1 .. targetTop + 1.8` 内（掉落物被沙盖埋住或悬空时 `ok=false`）；`|to.y - from.y|` 超过 `maxY` 或水平距离超过 `radius + 0.6` 也返回 `ok=false`。路线在 `from`/`to` 外扩的矩形内搜索，每步允许 8 邻域移动且高度变化 ≤1 格。`opts`：`maxDetour` 默认 1.6（1.0..4.0）、`maxY` 默认 1.5（0..64）、`radius` 默认 24（1..128）、`maxNodes` 默认 12000（100..50000）、`geodesic` 默认 false。默认模式按 XZ 距离评估（步长 1 或 √2，探索上限 `straight × maxDetour + 0.75`，`ok` 比较 `detour = length/straight`）；`geodesic: true` 时每步代价计入高差（`sqrt(step² + dy²)`），探索上限与 `ok` 改用 3D 测地距离 `geodesic = hypot(straight, yDiff)` 与 `geodesicDetour = length/geodesic`（`straight`/`detour` 仍按 XZ 报告以保持兼容）。返回字段：`length` 为路线长度，`detour`/`geodesicDetour` 找不到路线时为 -1，`vertical = targetTop - startTop`，`nodes` 为展开列数。`ok=true` 仅表示**近似可步行**且绕行在限制内，并非 Baritone 实际寻路结果。
- **`escapeInfo` 判定要点**：脚列取玩家 AABB 覆盖的列（`floor(x±0.3)`、`floor(z±0.3)`，最多 4 列），避免踩方块边界时误判。`underground` 表示无法从脚部/头部空气连通到开放天空空气格（开放天空的坑/竖井、孤立浮空方块下方不算地下）；`cave` 表示所有脚列头顶近处有实心遮挡且玩家低于周围地表（洞穴口/隧道也按 `cave` 处理）；`pit` 表示某一圈 8 个方向的地表都明显高于玩家（约 2 格）且头顶无实心遮挡；`exit` 为最近可达开放天空空气格，可直接作为 `moveTo` 目标；`ceilingBlocked` 仅当所有脚列在脚部到目标高度之间均被堵住时为 true（无 `target` 时恒为 false）。该调用在客户端线程一次完成分析与目标选择（脚本常用于替代大量逐列 `surfaceY` 调用）；`-Dtraversal.debug=true` 且耗时 ≥4 ms 时输出耗时诊断。
- **区块加载**：`biome` 与 `container.openBlock` 在未加载区块报错；`block` 返回 null，`surfaceY` 返回 -1，`isSafeToMine`/`isExposedSurface` 返回 false，搜索/扫描类 API 跳过未加载区块。判断区块请用 `world.chunkLoaded`/`waitChunk`。

### 4.5 宿主值：`EntityValue`、`BlockValue`、`ItemValue`

- `EntityValue`：`id`/`type`、`entityId`、`uuid`、`name`、`customName`、`pos`、`blockPos`、`eyePos`、`velocity`、`alive`、`removed`、`onGround`、`isPlayer`、`isItem`、`item`（掉落物的 `ItemValue`）、`itemCount`、`hasChest`、`health`、`maxHealth`、`age`、`distanceTo(target)`。`world.*` 返回客户端实体快照；交互前应重新检查 `alive`。
- `BlockValue`：`id`/`block`、`pos`、`properties`/`props`、`prop(name)`/`get(name)`/`property(name)`、`hasProp(name)`、`is(id)`、`air`、`replaceable`、`solid`、`hardness`、`fluid`（流体 ID 或 null）。
- `ItemValue`：`id`/`itemId`、`count`、`slot`、`name`、`empty`、`maxCount`、`maxDurability`、`damage`、`durability`（剩余耐久，无耐久物品为 -1）、`isTool`、`isArmor`、`isFood`、`isBlock`、`unbreakable`、`miningSpeed(block)`、`suitableFor(block)`、`hasEnchantment(id)`、`enchantmentLevel(id)`、`enchantments()`。

### 4.6 方块与实体交互

| 调用 | 说明 |
|---|---|
| `world.useBlock(pos, opts?)`（别名 `interact`） | 右键方块。`opts`：`face`（`north/south/east/west/up/down`，默认朝向玩家）、`hand`（`main`/`off`，默认 `main`）、`sneak`（bool，默认 **false**）。默认强制不潜行（即使玩家正按 Shift 或手持方块），结束后恢复原潜行状态；`sneak: true` 可强制潜行 |
| `world.useOn(clickPos, face, opts?)` | 以指定面右键方块；`opts.hand`、`opts.sneak`（默认 false，强制不潜行，结束后恢复） |
| `world.placeBlock(pos, opts?)` | 在 `pos` 放置主手（或 `opts.hand`）物品；目标须为空气/可替换/流体。自动寻找实心支撑并点击朝向 `pos` 的面（`opts.face` 可指定优先面）。默认**强制潜行**，避免误触相邻拉杆/活板门/箱子；`opts.sneak: false` 可覆盖。不会移动玩家，调用前需在可达距离内 |
| `world.placeBatch(positions, opts?)`（别名 `placeBlocks`） | 依次放置最多 **128** 个方块并逐块验证（客户端 tick 任务）。`opts`：`id` 期望方块 ID（用于判定 `existing` 与验证成功；建议传入）、`hand`（`main`/`off`，默认 `main`）、`face?`（只用该方向寻找支撑）、`sneak` 默认 **true**、`reach` 默认 4.5（`>0` 且 `<=6.0`）、`timeoutTicks` 单块 2..40（默认 6）。返回 `{placed, existing, skipped, failed}`，每项为 `[x,y,z]` 列表 |
| `world.attack(pos, opts?)`（别名 `leftClick`） | 左键点击方块一次（不等待破坏）；`opts.face?`。适合瞬间破坏（火把、线等） |
| `world.mine(pos, opts?)`（别名 `breakBlock`） | 持续挖掘直到方块消失/改变，返回 bool。`opts`：`timeoutTicks` 默认 240（扣暂停 tick）、`face?`、`reach` 默认 4.5（`>0` 且 `<=6.0`），以及工具约束（下）。目标初始为空气/不存在时返回 false；流体不安全或主手不满足工具约束时取消破坏并抛错；超时返回 false |
| `world.mineBatch(positions, opts?)`（别名 `breakBlocks`） | 批量流水线挖掘，最多 **2048** 个位置。`opts`：`id` 目标方块 ID（默认 `minecraft:sand`）、`reach` 默认 4.5（`>0` 且 `<=6.0`）、`intervalTicks` 0..200（默认 0）、`timeoutTicks` 单块 2..400（默认 40），以及工具约束。返回 `{mined, skipped, failed, failedPositions, unsafe, unsafePositions, toolLost, remaining, ticks, cancelled}`；玩家/世界不可用时含 `error` |
| `world.attackEntity(entity)` / `world.interactEntity(entity, opts?)` | 左键攻击实体一次（需在实体交互距离内）/ 右键实体；`opts.hand?`、`opts.sneak?`（默认 false 强制不潜行；`true` 强制潜行，适合驴/马等实体），结束后恢复原潜行状态 |
| `world.useItem(opts?)` / `world.stopUsingItem()` | 使用当前主手/副手物品（如进食；`opts.hand?`）/ 停止使用物品 |

- **潜行自动管理**：`useBlock`/`useOn`、`container.openBlock`、`craft` 打开工作台时临时取消潜行；`placeBlock`、`placeBatch`（默认 `sneak: true`）、`container.open(entity)`（驴/马/羊驼）、`world.interactEntity(..., {sneak:true})` 临时潜行；操作后恢复玩家原来的潜行状态。需要持续潜行时用 `player.sneak(true/false)`（不受自动恢复影响）。
- **`placeBatch` 行为**：按传入顺序逐块处理；每块先检查是否已加载（未加载 → `failed`）、是否已是 `id`（`existing`）、是否被不可替换且非流体的方块占据（`skipped`）、眼到目标中心是否超过 `reach`（`failed`）、是否有可用的相邻支撑（找不到支撑 → `failed`）。否则点击支撑并在 `timeoutTicks` 内等待目标出现：出现记 `placed`；超时后重新寻找支撑并重试一次，再等待 `timeoutTicks`，仍未出现记 `failed`。支撑查找顺序为下、北、南、西、东、上（传 `face` 时只用该方向），要求支撑已加载、有非空碰撞形状，且眼到支撑中心 ≤5.4 格。前一块放好的方块、已有方块都可以成为后续方块的支撑（如按 `[辅助块, 屋顶脚, 屋顶头]` 顺序放置）；整批在单次脚本调用内完成，不移动玩家。`timeoutTicks` 只按未暂停 tick 计；取消/脚本结束时任务终止（future 以 `Script stopped while placing blocks` 结束；脚本线程按取消处理）；玩家死亡或世界不可用时返回已完成的部分结果（不抛错）。`existing` 仅在提供 `id` 且目标已是该方块时判定；不传 `id` 时，非空气目标要么在占据检查中记 `skipped`，要么放置后以“目标非空气”判定完成，无法区分“已存在”与“刚放置”。
- **工具约束（`mine`/`mineBatch`）与耐久语义**：只有提供 `opts.toolIds`（字符串或非空物品 ID 列表）时才启用工具约束；省略 `toolIds` 时 `toolEfficiency`/`toolMinDurability` 不生效。`opts.toolEfficiency` 为最低 Efficiency 等级 0..10（默认 0 = 不检查）；`opts.toolMinDurability` 是**工具允许达到的最小剩余耐久值**，范围 0..10000，默认 **1**（保留至少 1 点剩余耐久，不允许用坏）；`0` 表示不检查耐久。启用时主手须匹配 `toolIds`、Efficiency ≥ `toolEfficiency`，且（`toolMinDurability > 0` 时）剩余耐久 **严格大于** `toolMinDurability` 才允许开始下一块：
  - 剩余耐久 **>** `toolMinDurability` 时可以开始一块；挖掉这一块后耐久可以降到 `toolMinDurability`，但不会更低。剩余耐久 **≤** `toolMinDurability` 时不会开始任何新块。例如 `toolMinDurability=2` 时，耐久 3 的工具可以再挖 1 块并停在 2；耐久正好 2 时不再开始新块；默认 1 时停在 1，工具不会因继续开新块而用坏。
  - **宿主侧每调用预算与逐块复核**：`world.mineBatch` 在本次调用首次开始挖块时捕获主手剩余耐久（只捕获一次），按最坏情况（每块最多损失 1 点）计算本次最多可启动的块数 `剩余耐久 - toolMinDurability`，并在每块开始前重新检查主手是否匹配、预算是否耗尽；达到上限或工具不再匹配（剩余耐久降到 `toolMinDurability`、切换主手、工具损坏等）时取消当前破坏并结束，返回 `toolLost=true`、`remaining`（当前块 + 未处理块数，不计 `failed`）。`world.mine` 在开始前与挖掘途中执行同一规则：开始前不满足则抛 `required tool is not in the main hand.`，途中不再满足则取消破坏并抛 `required tool is no longer in the main hand.`。`toolMinDurability=0` 时不做耐久检查。
  - `toolLost=true` 不必然表示工具损坏，也可能是耐久达到允许的最小值或主手被切换；脚本应重新选择满足条件的工具并只重试剩余方块。
- **`mineBatch` 结果与行为**：目标方块在到达时已不是 `id`（被破坏或改变）或区块未加载 → `skipped`；超出 `reach` 或在 `timeoutTicks` 内未破坏 → `failed`/`failedPositions`；流体不安全 → `unsafe`/`unsafePositions`（尚未开始的块同时计入 `skipped`）；被取消时 `cancelled=true` 并取消当前破坏；`mined` 表示已不再是目标方块的块数（含被破坏/改变）；`remaining` 为当前块 + 未处理块数（不计 `failed`/`skipped`；工具在开始某块前失效时该位置不计入，调用方应以自己的待处理列表为准）。`intervalTicks` 为块间额外等待 tick；`timeoutTicks` 按非暂停 tick 计；暂停时取消当前破坏、恢复后继续同一块；每块开始前复核工具与预算；`ticks` 为非暂停 tick 数。
- **`mine` 行为**：开始前检查区块、`reach`、流体安全与工具；目标初始为空气/不存在返回 false；每 tick 检查方块是否消失/改变（是则返回 true）、工具是否仍满足条件（否则取消破坏并抛错）、流体是否变得不安全（否则取消破坏并抛错），超时按活动 tick（扣除暂停）计算并返回 false。
- **流体安全（`isSafeToMine`/`mine`/`mineBatch`）**：满足任一条件即不安全——目标 3×3×3 邻域内存在流体（不含自身）；连续沙柱中某块不安全时其下方所有块都不安全；沙段上方仅隔空气/可替换方块（最多 8 格）存在流体。`mine` 会取消破坏并抛 `Refusing to mine <pos>: removing it could release an adjacent fluid.`；`mineBatch` 对尚未开始的块跳过并计入 `unsafe`/`unsafePositions`/`skipped`，破坏途中变得不安全时取消并计入 `unsafe`/`unsafePositions`；`surfaceSand`/`reachableSand` 已剔除不安全块。
- **脚本耐久预算（`desert_sand_collector` 3.14）**：脚本参数 `minDurability`（默认 1，范围 1..10000）采用与 `toolMinDurability` 相同的语义——工具允许达到的最小剩余耐久，停在 `minDurability` 且不会更低；只有剩余耐久 **>** `minDurability` 的铲子才会开新块（例如 `minDurability=2` 时耐久 3 的铲子可挖 1 块到 2，耐久 2 不再开新块；默认 1 时停在 1）。脚本按最坏情况（每块最多消耗 1 点耐久）拆分子批：当前耐久 `D`、待挖 `N` 块、停点 `M = minDurability` 时，若 `D - N >= M` 则整批一次调用；否则每子批 `k = D - M` 块（`k <= 0` 时切换备用铲或报错停止，不会空手挖），子批间等待服务端同步后重读耐久；宿主 `mineBatch` 的 `剩余耐久 - toolMinDurability` 预算与逐块复核作为第二道保护。脚本选工具要求效率 V 的钻石/下界合金铲且剩余耐久 > `minDurability`（`inv.bestToolFor` 要求剩余耐久 > `minDurability`，默认 1 即至少 2）；`nightPickaxeMinDurability`（默认 100）是夜间清理时选择镐的独立选择阈值（镐剩余耐久 ≥ 该值才用于挖脚本放置的砂岩；没有合格镐则手挖、无掉落），不是 `toolMinDurability` 的停点。脚本用法见 [USER_GUIDE.md](USER_GUIDE.md)。
- **TOCTTOU**：所有交互都是“检查 → 发送 → 返回”，网络延迟后服务端仍可能改变结果。操作后应重新读取状态验证（如 `world.block(pos)`、`block.prop("powered")`、`inv.count(...)`），重试时基于当前状态。原版没有可直接设置拉杆 `powered` 的交互，应采用“读取 → 判断 → 切换 → 重新读取验证”的模式。

## 5. `player` — 玩家状态与移动

### 5.1 状态属性（属性，无括号）

`pos`、`blockPos`、`eyePos`、`x`、`y`、`z`、`health`、`maxHealth`、`absorption`、`food`、`saturation`、`air`、`xpLevel`、`dead`、`alive`、`onGround`、`stepHeight`、`sneaking`、`sprinting`、`usingItem`、`sleeping`、`sleepTimer`、`inWater`、`inLava`、`fallDistance`、`yaw`、`pitch`、`facing`（`north/south/east/west/up/down`）、`gameMode`（`survival/creative/adventure/spectator`）、`selectedSlot`、`heldItem`（`ItemValue`/null）、`offhandItem`（`ItemValue`/null）。

> `food` 为饥饿值、`saturation` 为饱和度。`sleeping` 为是否正在睡觉（`isSleeping()`），`sleepTimer` 为睡眠计时器（`getSleepTimer()`，可用于观察入睡进度）。`player.stepHeight` 是只读的当前真实自动步进高度（`getStepHeight()`；默认约 0.6，Meteor Step 或脚本借用 Step 激活时可为 1..N），可用于判断约 1 格抬升能否直接走上去；修改步进高度请通过 Step 模块。`player.heldItem`/`player.offhandItem` 是**属性**；`inv.heldItem()`/`inv.offhandItem()` 是**函数**，需要括号（§6）。

### 5.2 查询、视角与动作

| 调用 | 说明 |
|---|---|
| `player.distanceTo(target)` / `player.inReach(posOrEntity, margin?)` | 到位置/实体/向量的距离（从脚部计）/ 眼到目标中心 ≤ `4.5 + margin`（交互判定建议 `margin <= 0`） |
| `player.lookAt(target, opts?)` / `player.look(yaw, pitch)` | 转向目标（`opts.wait: true` 等待 1 tick，同步发送视角与落地状态包）/ 直接设置视角并同步服务端 |
| `player.jump()` | 跳跃一次；**空中也可调用**（与 Meteor Air Jump 相同物理，可用于续跳/爬升） |
| `player.sneak(on)` / `player.sprint(on)` / `player.swing()` | 切换潜行/疾跑并同步输入与服务端按键包 / 挥手动画 |

### 5.3 移动（Baritone / traversal）与跳跃

#### 5.3.1 通用约定与速度来源

- 移动基于 Baritone；`moveTo`/`moveToXZ` 期间临时关闭 `allowBreak`、`allowPlace`、`allowParkourPlace`，结束/超时/取消/失败时恢复并取消路径。`walkTo` 与 Air Jump 为独立的客户端 tick 任务。
- **脚本速度与 traversal**：`moveTo`/`moveToXZ` 传入 `opts.speed > 0` 时，宿主把它作为脚本速度来源。若用户启用了 Meteor `Speed` 模块，则始终以用户 Speed 为准；其中 Speed 为 **Vanilla** 且关闭 `only-on-ground` 时，traversal 以限流方式按用户 Speed 跟随 Baritone 路线（同方向缩小 Speed 的水平向量，不修改 Speed 设置或垂直物理）；Speed 为其他模式（如 Strafe、only-on-ground 开启）时由后备的速度感知顺序跟随器执行。用户未启用 Speed 时，traversal 直接按脚本 `speed` 驱动水平速度（`0..30` 方块/秒），垂直跳跃/下落仍为原版物理。无速度来源时使用 Baritone 原生执行器。
- **traversal 接入范围**：只处理 Baritone 自定义目标路径（`moveTo`/`moveToXZ` 的 `GoalNear`/`GoalNearXZ` 以及 `#goto`/`#goal` 等）。`GoalNear`/`GoalNearXZ` 不会触发仅针对 `GoalBlock` 的合成坑跳跃回退；跑酷与 Air-Jump 回退由脚本层处理。
- **traversal 执行**：关键节点、转弯、起跳/落地与方块目标精确到方块中心/边缘；到达判定遵循 Baritone 目标语义（方块目标需在目标块上且在地面成立；范围目标按范围判定）；跑酷使用速度感知跳跃弧线 + 空中转向/刹车；下落/下降空中转向落点；破坏/放置/Pillar/Downward 委托 Baritone；水/PILLAR/滑翔/攀爬/载具让回 Baritone；击退/传送/偏离/振荡从当前位置有界重规划；`allowParkour`/`allowParkourAscend`/`maxFallHeightNoWater` 仅在控制期间应用并在所有退出路径恢复。玩家支撑几何按 0.6 宽碰撞箱：站立支撑范围 `-0.3..+1.3`（中心 ±0.8），严格 AABB 重叠才算支撑，落点余量 0.8，空中飞越后不回头瞄准，起跳使用真实支撑边缘。
- **移动清理**：脚本无论以何种方式结束（正常完成、`self.disable()`、出错/`fail`、死亡、断线、手动停用），都会立即取消当前移动、traversal/后备控制、速度覆盖并恢复 Baritone 设置；`player.stopMoving()` 只停止移动，不退出脚本。

| 调用 | 说明 |
|---|---|
| `player.moveTo(target, range?, timeoutTicks?, opts?)`（别名 `moveNear`、`goto`） | Baritone `GoalNear` 移动到目标范围内。`range` 默认 1（0..64；`0` 表示精确站到目标方块）；`timeoutTicks` 默认 600，**`<= 0` 表示无超时**；`opts` 见下。返回 bool |
| `player.moveToXZ(x, z, range?, timeoutTicks?, opts?)`（别名 `gotoXZ`） | 水平移动（Baritone `GoalNearXZ`），只约束 X/Z 距离，由 Baritone 选择地表 Y；`range` 默认 1，`timeoutTicks` 默认 600（`<=0` 无超时）；`opts` 同上 |
| `player.walkTo(target, opts?)`（别名 `moveDirect`） | 不寻路的短距离直线直走，适合 ≤8 格、大致同层的目标；`opts` 见下。返回 bool |
| `player.airJumpTo(target, opts?)`（别名 `jumpTo`） | Air Jump 爬升/移动，返回 bool；见下 |
| `player.airJumpPickup(target, opts?)`（别名 `pickupJump`） | 直线 Air Jump 飞向掉落物方块中心并落地，返回 bool；见下 |
| `player.moveTo` / `moveToXZ` / `walkTo` | 开始前若玩家已在 `underground`/`cave` 中，默认拒绝启动并返回 false；移动途中进入任一状态立即中止并返回 false |
| `player.stopMoving()` | 停止移动：取消 Baritone 路径与 traversal/后备控制、`walkTo` 任务、清除速度覆盖、清空强制按键/移动输入、停止疾跑、水平速度归零、取消方块破坏；返回 null |

**`moveTo` / `moveToXZ` 的 `opts`**

| 选项 | 默认 | 说明 |
|---|---|---|
| `stopOnReachableSand` | 关闭 | 数字 `0.1..8`（`true` 等价 4.5，`false`/0 关闭）。寻路途中一旦有可采地表沙进入该距离，立即停止路径并返回 `true` |
| `stallTicks` | 0 | 0..600；`>0` 时若连续该 tick 数位移 `< 0.3` 格则提前中止并返回 false（从移动开始即计时，原地不动也会触发） |
| `speed` | 0 | **0..30 方块/秒**，0 = 关闭；越界报 `speed must be 0..30 blocks/second (0 = off)`。由 traversal 执行（用户 Speed 优先；用户未启用 Speed 时按脚本速度直接驱动；其他 Speed 模式使用后备跟随器），细节见 §5.3.1。短距 `walkTo` 与 Air-Jump 的 `speed`/`speedBps` 仍限制 `0..20` |
| `allowUnderground` | false | bool；默认拒绝在洞穴/地下启动，进入即中止。设为 `true` 仅用于脱困/出口步行（可从洞穴内启动并走出） |

- **结束条件**：进入目标（`goal.isInGoal`；traversal 下对方块目标还要求在地面上满足）、达到时限、`stallTicks` 触发、连续 20 tick Baritone 无活动、移动后在一段窗口内无净进展（相对锚点净位移 <1.2 格，窗口为 `max(24, stallTicks > 0 ? stallTicks : 32)` tick；速度不会被修改或关闭，而是结束本次移动供调用方回退），或进入洞穴/地下（未允许时）。`timeoutTicks <= 0` 不设时间上限；暂停期间冻结，超时按实际活动 tick 计算（扣除暂停 tick）。
- 脚本速度由 traversal 按实际速度执行路线与刹车，不通过修改或关闭用户 Speed 来适应边缘；无法安全执行时会有界失败并返回 false。`walkTo` 直走不使用 traversal，仍按距离自适应减速与振荡保护。
- 返回 `true` 后仍建议检查 `distanceTo`/`inReach`，尤其是在 `range > 0` 或目标附近地形复杂时。

**`walkTo(target, opts?)`**

- `opts`：`range` 默认 0.6（0..8）、`timeoutTicks` 默认 80（1..600）、`speed` 默认 0（**0..20 方块/秒**；0 → 5.6，即原版疾跑速度）、`jump` 默认 true、`stallTicks` 默认 20（0..100；0 关闭）。
- 开始前先取消 Baritone 移动；由客户端 tick 任务转向并用速度覆盖朝目标推进，重力与跳跃仍为原版行为。接近目标时步长自适应（`min(speed/20, max(0.06, 水平距离*0.5))`）；仅当目标高度不低于玩家约 0.35 格且在地面撞到障碍时起跳，下台阶/进入低处靠重力。
- 振荡/卡住时结束并返回 false（不使用跳+前推）；检测到进入洞穴/地下立即中止并返回 false。
- 到达条件：水平距离 ≤ `range` 且 `|dy| ≤ 1.2`。超时、卡住、振荡、进入洞穴、取消或 `#stop` 返回 false；暂停时冻结并清除速度覆盖与水平速度，恢复后继续；结束时始终清除速度覆盖与水平动量。不做寻路、不绕障；远距离或复杂地形请用 `moveTo`/`moveToXZ`。

**`airJumpTo(target, opts?)`**

- `opts`：`speed` 默认 0.20（0.05..0.28 格/tick）；`speedBps` 默认 0（**0..20 方块/秒**，`>0` 时覆盖 `speed`，取 `bps/20` 并钳制 0.05..1.0 格/tick）；`jumpTicks` 默认 8（1..20；`>=7` 为安全连续节奏，每周期含下落包，`jumpTicks=8` 约 1 格/8 tick；`<7` 为快速 burst 模式）；`burstTicks` 默认 50（10..70）；`recoverTicks` 默认 10（6..20，等待下落包重置服务端漂浮计数）；`range` 默认 0.9（0.2..4）；`timeoutTicks` 默认 300（**`0` 表示无超时**，否则 20..2400）；`requireGround` 默认 false（true 时还须真正落地且在目标高度范围 `target.y - 0.05 .. target.y + 0.75` 内）；`stuckTicks` 默认 0（0 关闭，20..200；相对锚点 3D 位移连续该 tick 数 `< 0.9` 格则提前中止并返回 false，3D 判定避免把竖直爬柱误判为卡住）。
- 到达条件：水平距离 ≤ `range` 且玩家 Y ≥ `target.y - 0.05`（`requireGround` 另有上面约束）；到达后等待落地并保持水平速度为 0；超时/卡住/取消返回 false。
- 飞行控制：接近目标时水平步长按剩余距离夹紧（`min(speed, max(0.01, hd*0.5))`）；任意高度撞到方块边缘时先停止水平推力并跳跃爬升，碰撞解除后继续；末段接近目标或撞边时冻结视角，其余时候视角使用死区（2.5°）与限速（20°/tick）平滑；水平飞行由速度向量决定，不影响航线。跳跃节奏由客户端 tick 任务精确执行：`jumpTicks >= 7` 每周期至少包含一次下落包；`jumpTicks < 7` 按 `burstTicks`/`recoverTicks` 循环。部分服务端对连续漂浮 tick 有踢出限制（约 81 tick），不要在没有恢复周期的情况下持续逐 tick 跳跃；`airJumpTo` 开始与失败时也会清理 Baritone 移动状态，跳跃期间不要同时调用 `moveTo`/`moveToXZ`。
- Air Jump 是直线移动，不绕障；目标被障碍遮挡或超出跳跃能力时返回 false，由脚本改用寻路或垫高。

**`airJumpPickup(target, opts?)`**

- 从当前位置沿直线 XZ 飞向目标方块中心（XZ 取 `floor+0.5`，Y 为传入目标 Y），只在必要时用安全 burst 跳跃维持巡航高度，对准后下降并落地；在目标 XZ 落地后返回 true；超时、取消、进入洞穴/死亡/断线返回 false。
- `opts`：`speed` 默认 0.28（0.05..0.28 格/tick）；`speedBps` 默认 0（**0..20 方块/秒**，>0 覆盖 `speed` 并钳制 0.05..1.0 格/tick）；`alignRange` 默认 0.25（0.05..0.8）；`maxLift` 默认 10（0..64）；`timeoutTicks` 默认 600（20..2400）；`noFall` 默认 false；`landingJump` 默认 true（`noFall=true` 时强制关闭）；`jumpTicks` 默认 1（1..20）；`burstTicks` 默认 50（10..70）；`recoverTicks` 默认 10（6..20）；`stuckTicks` 默认 0（0 关闭，20..200）；`cruiseY` 可选（-64..320，不传时自动）；`label` 默认 `"pickup"`（去空格后为空则回退 `"pickup"`，最长 32 字符；用于日志前缀 `AirJump <label>`）。
- 开始前会取消当前 Baritone 路径/视角与脚本速度覆盖，避免与飞行转向冲突。
- **巡航与碰撞抬升**：自动 `cruiseY = max(dropY + 2.0, pathMaxSurface + 2.5)`，其中 `pathMaxSurface` 为起点到目标直线按 ≤0.35 格步长、并检查两侧共 9 列（中心及 ±0.42、±0.30 偏移）得到的最高地表顶；`maxCruiseY = max(cruiseY, startY, dropY) + maxLift`。常规飞行只按该巡航高度飞行，`maxLift` 不会预先提高巡航高度。仅当 `y < cruiseY - 0.15` 或实际 `horizontalCollision` 时跳跃；水平移动中撞到边缘时先停止水平推力并跳跃爬升，碰撞解除后继续。
  - **按需越障**：巡航中若实际 `horizontalCollision`（已飞 >3 tick、距上次抬升至少 2 tick、且 `cruiseY < maxCruiseY`），扫描前方 0.7/1.2/1.8/2.4 格、横向 0/±0.45/±0.8 格范围内、从玩家脚下一格到 `min(maxCruiseY + 2, 世界顶部 Y - 1)` 的最高实心碰撞体；当该障碍顶达到/超过当前巡航高度（≥ `cruiseY - 0.6`）或玩家已接近巡航高度（`y >= cruiseY - 0.85`）时，把 `cruiseY` 抬到 `max(cruiseY + 1.5, obstacleTop + 2.5)`，不超过 `maxCruiseY`，并记录日志 `terrain blocking ahead ... raising cruiseY ...`。障碍低于当前巡航高度且玩家仍在低处爬升时只继续爬升、不额外抬升；碰撞解除后恢复向目标推进。
- **下降与落地**：水平距 ≤ `alignRange` 进入下降阶段，停止水平推进（仅保留微小对准步长 `min(0.10, hd*0.5)`），动态地面 `groundY = surfaceYAt(玩家所在列) + 1`。`landingJump` 生效且无 `noFall` 时：下落中若 `velocity.y < 0` 且 `y - groundY <= 1.7`，执行**一次** `player.jump()` 重置摔落距离；`noFall=true` 或 `landingJump=false` 时直接落地（`noFall` 本身不激活 No Fall 模块，只跳过落地跳；需要免摔伤时由调用方启用 No Fall，附带脚本在 `noFall` 参数开启时会另行启用并恢复该模块）。`onGround` 即返回 true。
- **卡住、安全与暂停**：`stuckTicks > 0` 时，相对锚点 3D 位移连续 `stuckTicks` 个 tick 不足 0.9 格即中止并返回 false（进度 ≥0.9 格时重置锚点），便于脚本切换移动方式。飞行/下降途中若玩家进入 `underground` 或覆盖型地下（`cave`），立即中止并返回 false；`#pause` 期间冻结（水平速度清零、暂停 tick 不计超时），恢复后继续；取消/脚本结束/超时清理水平速度；超时日志 `AirJump <label> timed out at (...)`。
- Air Jump 拾取为直线飞行、不绕障；巡航高度只按路径地形与有限碰撞抬升处理（`maxLift` 是碰撞抬升上限，脚本游走常用 48、拾取常用 10），超过 `maxCruiseY` 的障碍或完全封顶的掉落仍可能失败，需由调用方设置 `stuckTicks` 回退或改用 `moveTo`/`moveToXZ`/先走到可达位置。

## 6. `inv` — 玩家物品栏

### 6.1 槽位索引

| 索引 | 含义 |
|---|---|
| `0..8` / `9..35` | 快捷栏（`0` 为当前选中槽位）/ 主背包（27 格） |
| `36` / `37` / `38` / `39` | 靴子（feet）/ 护腿（legs）/ 胸甲（chest）/ 头盔（head） |
| `40` | 副手 |

`ItemValue.slot` 使用以上原始索引；`armor("head"/"chest"/"legs"/"feet")` 会自动映射。

### 6.2 读取

| 调用 | 返回 | 说明 |
|---|---|---|
| `inv.size()` | int | 总槽位数（41） |
| `inv.slots(includeArmor?)`（别名 `contents`、`items`） | `ItemValue[]` | 非空槽位；`includeArmor` 默认 true；`slots(false)` 跳过护甲槽 36..39（仍包含 0..35 与副手 40） |
| `inv.get(index)` | `ItemValue` / null | 指定索引（0..40） |
| `inv.find(itemId)` | `ItemValue` / null | 全物品栏查找（快捷栏 → 主背包 → 副手 → 护甲） |
| `inv.findHotbar(itemId)` / `inv.findInventory(itemId)` | `ItemValue` / null | 仅快捷栏 0..8 / 仅主背包 9..35 |
| `inv.findAll(itemId)` / `inv.count(itemId)` | `ItemValue[]` / int | 所有匹配堆叠 / 0..40 中该物品总数 |
| `inv.held()` / `inv.heldItem()` / `inv.mainHand()`、`inv.offhandItem()` | `ItemValue` / null | 当前主手物品 / 副手物品（均为函数） |
| `inv.heldSlot()` / `inv.freeSlots()` / `inv.emptySlots()` | int / int / int[] | 当前快捷栏选中索引 0..8 / 0..35 中空槽位数 / 空槽位索引 |
| `inv.isFull()` / `inv.spaceFor(itemId)` / `inv.canAccept(itemId)` | bool / int / bool | 0..35 是否全部非空 / 0..35 还能容纳多少个该物品（空槽按最大堆叠数计，已有同类堆叠按剩余空间计） / 是否至少能放 1 个 |
| `inv.bestToolFor(blockOrId, minDurability?)`（别名 `bestTool`） | `ItemValue` / null | 在 0..35 中筛选 `suitableFor` 该方块且满足耐久要求的工具，按挖掘速度最高、剩余耐久最高排序。`minDurability` 默认 **1**，必须 ≥0；可耐久工具要求剩余耐久 **严格大于** `minDurability`（默认 1 即至少 2，能再挖 1 块并停在 1）；无耐久/不可破坏物品不受该耐久条件限制 |
| `inv.armor(slot)` | `ItemValue` / null | `slot` 为 `head/chest/legs/feet`（或 `helmet/chestplate/leggings/boots`）或 `0..3`（0=head..3=feet） |
| `inv.armorSlots()` | `ItemValue[]` | 护甲槽非空物品 |
| `inv.compact(itemId)`（别名 `merge`） | map | 把 0..35 中该物品的多堆合并为尽量少的堆（仅移动堆叠数量，不丢物品；不触碰 2×2 网格、副手与护甲）。返回 `{before, after, freed, freeSlots}`：合并前后该物品堆数、释放槽位数、当前 0..35 空槽数 |
| `inv.dropLeast(itemId)` | map / null | 丢弃 0..35 中该物品数量最少的一整堆。返回 `{slot, count}`（被丢槽位与数量）；没有该物品时返回 null |

- `bestToolFor` 只检查 0..35，不检查副手/护甲；`minDurability` 为负会报错。脚本 `minDurability` 与此一致：铲子剩余耐久必须 > `minDurability`（默认 1，即至少 2）才会被选中；`nightPickaxeMinDurability` 是夜间清理时独立的选择阈值（§4.6）。
- 读取类调用（`slots`/`get`/`find*`/`count`/`held*`/`spaceFor`/`bestToolFor` 等）直接读取玩家物品栏，不要求当前界面为玩家物品栏；修改类调用见 §6.3。

### 6.3 修改

| 调用 | 返回 | 说明 |
|---|---|---|
| `inv.select(hotbarSlot)`（别名 `selectHotbar`） | bool | 选择快捷栏 0..8 并同步服务端 |
| `inv.swap(a, b)` | bool | 交换 0..40 中任意两个索引（快捷栏与非快捷栏用 SWAP 包，其余用三次点击）；结束时验证光标为空 |
| `inv.moveToHotbar(index, hotbarSlot?)` | int | `index` 为 0..40：0..8 直接选中；9..40 移到快捷栏并选中（省略 `hotbarSlot` 时选首个空快捷栏，全满用当前槽）。返回快捷栏索引，失败 -1 |
| `inv.hold(itemId)`（别名 `holdItem`） | int | 快捷栏有则选中；否则从主背包移到快捷栏并选中；找不到返回 -1 |
| `inv.equipArmor(itemId)` | bool | 从 0..35 找匹配护甲并装备到对应护甲槽，返回是否成功 |
| `inv.compact(itemId)`（别名 `merge`） | map | 见 §6.2；合并 0..35 中同类堆叠，不丢物品；完成后把光标残留放回空槽；需玩家自身物品栏界面 |
| `inv.dropLeast(itemId)` | map / null | 见 §6.2；丢弃 0..35 中数量最少的一整堆；需玩家自身物品栏界面 |
| `inv.dropSlot(index, all?)` / `inv.drop(itemId, all?)` | bool | 丢弃该槽位物品 / 丢弃 0..35 中匹配物品；`all` 默认 true（false 只丢 1 个） |

- 聊天栏/物品栏/暂停菜单/Meteor 界面打开时脚本继续运行，物品栏修改也可用；但修改类调用要求当前 screen handler 是玩家自身物品栏 handler：若当前开着容器/工作台界面（包括作为 Meteor GUI 背景的容器/工作台界面），会报 `A container screen is open; close it before using inv operations`（或 `...before using the 2x2 crafting grid`），请先 `container.close()` 或按 `E`/`Esc` 移除背景层；玩家物品栏界面（包括 Meteor GUI 下方的背景物品栏）下可用。修改后应读取 `inv.count`/`inv.heldItem()` 等确认服务端结果。

## 7. `container` — 容器与驴箱

| 调用 | 返回 | 说明 |
|---|---|---|
| `container.open(target, opts?)` | `ContainerValue` | `target` 须为 `PosValue`（如 `params.pos1`/`pos(x,y,z)`）或 `EntityValue`；`opts.timeoutTicks` 默认 60。先关闭当前非玩家容器界面，再交互并等待服务端打开界面 |
| `container.openBlock(pos, timeoutTicks?)` / `container.openEntity(entity, timeoutTicks?)` | `ContainerValue` | 仅方块容器（接受 `PosValue` 或 `[x,y,z]`；区块未加载报 `Chunk at ... is not loaded`）/ 仅实体容器（需 `EntityValue`；对驴/马/羊驼等自动潜行交互，避免骑乘）；默认超时 60 tick |
| `container.close()` / `container.isOpen()` | null / bool | 关闭当前非玩家容器界面 / 当前是否打开着脚本可识别的容器界面（含玩家自己打开的、以及位于 Meteor GUI 下方的背景容器；玩家物品栏不算容器） |

- 支持的方块：箱子/陷阱箱（含双箱）、木桶、潜影盒、漏斗、发射器、投掷器。支持的界面：通用容器、潜影盒、马/驴箱、漏斗、3×3 容器；其他界面（熔炉、玩家背包、GUI）会报 `Unexpected screen opened` 或超时。
- 打开容器会先关闭当前非玩家容器；若当前是 Meteor GUI（`WidgetScreen`），容器会通过 `ScreenLayering` 作为背景渲染在 GUI 下方，GUI 不会被关闭（按 `Esc` 先关闭 GUI，再按一次才关闭容器；有背景容器时按 `E` 会关闭背景容器而保留 GUI）。`container.close()` 关闭当前非玩家容器界面；`ContainerValue.close()` 只在该容器仍是当前界面时关闭它。若被关闭的界面是 Meteor GUI 下方的背景层，则只移除背景层，GUI 保留。脚本结束/出错时自动关闭本次脚本打开过的容器界面（按 `syncId` 追踪），玩家自己打开的箱子不会被关闭。
- 驴箱：`container.openEntity`/`container.open(donkey)` 会自动处理潜行与恢复；无箱驴潜行右键也会打开只有鞍/护甲槽的马界面，脚本应先检查 `donkey.hasChest`。
- 打开/操作容器时脚本仍可运行；容器界面在 Meteor GUI 下方时点击仍通过 `currentScreenHandler` 生效。操作容器期间不要同时调用 `world.*` 交互或手动点击界面槽位。

`ContainerValue` 成员（放入使用 `deposit`）：

| 成员/调用 | 说明 |
|---|---|
| `kind`（别名 `type`）、`pos` / `blockPos`、`entity` | `chest` / `barrel` / `shulker_box` / `hopper` / `dispenser` / `dropper` / `entity_chest` / `container`；方块容器位置与实体容器 `EntityValue`（另一项为 null） |
| `size` / `capacity`、`slots()` / `contents` | 容器自身槽位数（不含玩家背包；马界面含鞍/护甲/箱子槽）/ 非空槽位 `ItemValue[]`（`slot` 为容器内索引 0..size-1） |
| `get(index)`、`find(itemId)`、`count(itemId)`、`freeSlots()` | 读取容器槽位/查找/计数/空位数 |
| `spaceFor(itemId)`、`isFull(itemId?)` | 还能容纳多少；不传参数判断是否所有槽位都满堆叠，传 itemId 判断 `spaceFor(itemId)==0` |
| `take(itemId, count?)` | 将容器中该物品收入玩家背包，返回实际转移数量。省略 `count` 或 `count < 0` 时取走全部匹配堆叠；`count >= 0` 时最多取 `count` 个：整堆用一次 `QUICK_MOVE`，需要部分时拾取整堆、逐件右键放入玩家槽位后把余量放回原容器槽，并清理光标；循环尝试直到达到数量、容器中没有该物品或连续无进展（不保证严格服务端一定成功）。`count=0` 返回 0 |
| `swap(containerSlot, inventoryIndex)` | 交换容器槽 `0..size-1` 与玩家原始背包索引 `0..35`；要求光标为空；两个槽都为空时返回 false；发送点击后等待 2 tick 并验证光标为空，成功返回 true。越界/光标非空/无法映射玩家槽位时报错 |
| `deposit(itemId)` | 将玩家背包（0..35）中所有该物品移入容器，返回实际转移数量；同一客户端 tick 内对全部匹配堆叠连续 Shift+Click，最多 8 轮（连续 2 轮无进展停止），随后等待数量与空间稳定（最多 12 tick）；严格服务端可能只处理部分点击，调用后应检查 |
| `close()` | 关闭该容器（仅当它仍是当前界面；同 `container.close()` 的背景层规则） |

- 操作容器期间不要同时调用 `world.*` 交互或手动点击界面槽位。`take`/`deposit` 会等待并多次尝试，但服务端可能只应用部分点击（延迟、保护、界面切换等）；若结果不满足需求，请检查 `count`/`spaceFor` 后再次调用或按脚本逻辑处理。
- **脚本层说明（`desert_sand_collector` 3.14）**：存储点由 `depositPoints` 列表配置（`blockPosList`，最多 16 个，默认空）；满背包或需要取料时总是选择最近的存储点，`depositRadius` 以该点为中心按 3D 距离筛选 `containerBlocks` 中的容器。卸货时脚本把流程视为中断：逐箱 `deposit` 并检查 `spaceFor==0`，本次运行中确认存满的容器会被记住、后续直接跳过；若触发时触发位置附近仍有未拾取沙掉落物（与拾取相同的 `collectRadius`/地面过滤/放弃状态），卸货后会返回触发位置继续拾取（即使离开期间区块卸载），拾取中再次满背包则再次卸货并返回；触发时已无未拾取掉落物则直接开始新搜索。夜间庇护所会访问最近存储点取床、砂岩与沙（`take(itemId, count)`、`swap`），缺铲且开启 `searchShovelAtStorage` 时会去最近存储点找可用的效率 V 铲子并交换或放入空槽。完整行为与限制见 [USER_GUIDE.md](USER_GUIDE.md)。

## 8. `craft` — 合成

| 调用 | 返回 | 说明 |
|---|---|---|
| `craft.canMake(itemId, count?)` | bool | 按当前物品栏与 8 格内是否有合成台，模拟判断能否合成 `count` 个（默认 1）；不改变状态 |
| `craft.make(itemId, count?)`（别名 `craft`） | int | 一次调用批量合成最多 `count` 个（默认 1），返回实际合成出的数量；每份配方仍按配方自身产出（例如 2×2 砂岩配方 4 沙 → 1 砂岩）；自动选择可制作的配方（2×2 玩家合成格或附近的合成台），需用合成台时打开它（须在 4.5 格交互距离内，否则报错），完成后关闭 |
| `craft.grid()` | `ItemValue[]` | 当前 2×2 玩家合成格中的非空物品（`slot` 为界面槽位 1..4）；要求当前是玩家自身 handler，否则报 `A container screen is open; close it before using the 2x2 crafting grid` |
| `craft.result()` | `ItemValue` / null | 当前 2×2 结果槽物品（`slot` 为 0）；空时返回 null |
| `craft.place(itemId, count?)` | int | 向空的 2×2 合成格逐格放入 1 个该物品，最多 `count` 格（默认 4，1..4）；一次拾取 + 逐格右键 + 余量放回；要求光标为空；返回实际放入格数；结果留在结果槽、不取走 |
| `craft.takeResult()` | int | 若背包有空位/可叠空间，用单次 `QUICK_MOVE` 取走 2×2 结果并等待结果槽与网格清空（最多 6 tick/轮，最多 4 轮）；返回取走数量；结果为空或无空间时返回 0 且不点击，未稳定/失败时也返回 0，调用方应检查 `craft.result()`/`grid()` 后再决定是否重试 |
| `craft.clearGrid()` | int | 尽力把 2×2 网格中的余料放回玩家背包（每轮处理网格中的至多 4 格，最多 4 轮）；返回实际执行清理的轮数（网格为空时 0） |
| `craft.close()` | null | 关闭当前合成台界面（若当前 handler 为合成台） |

- 仅支持 `RecipeType.CRAFTING`（有序/无序工作台配方）；不支持熔炼、锻造、切石与交易。合成台搜索范围为玩家周围 8 格内最近的 `crafting_table`；实际打开要求眼到方块中心 ≤ 4.5 格，超出会报 `Crafting table at ... is out of reach (move closer)`（需先走近），未命中不会自动寻路。
- **`craft.make` 批量与重试**：一次调用内循环合成直到达到 `count` 或材料不足/连续失败。每轮按配方形状/无序配方放置材料；同一物品的多个放置格合并为“一次拾取 + 逐格右键 + 一次放回”，随后逐 tick 轮询验证材料放置（最多 8 次等待），再用**单次 Shift+Click（`QUICK_MOVE`）**把结果放入背包，并逐 tick 等待结果槽、网格与光标清空（最多 8 tick）。放置/验证/结果/清空任一步中断或超时都会清空光标与网格（`recoverCraft`）并重试（连续失败达到上限即最多 4 次后停止或抛错）；2×2 合成中途若出现容器/工作台界面会先关闭它（玩家物品栏界面可直接继续），3×3 合成要求当前 handler 为合成台，否则进入失败计数与重试、连续失败后停止；目标配方需要合成台时打开并等待（最多 60 tick，超时抛 `Timed out opening the crafting table`），结束后关闭脚本打开的合成台。背包无空间时清理网格并返回已合成数量，调用方可腾位后再次调用。
- 开始前无可用配方、材料不足或缺少/够不到合成台时抛出明确错误（如 `No crafting recipe found for '...'`、`Crafting '...' requires a nearby crafting table (within 8 blocks)`、`Not enough ingredients to craft '...'`）；合成过程中材料耗尽或连续失败则停止并返回已合成数量。
- 2×2 合成使用玩家自身 handler（若当前是容器界面会先关闭；若 Meteor GUI 在上层则保留 GUI、移除背景容器）；3×3 会打开工作台（若 Meteor GUI 在上层则位于其下方），结束后关闭脚本打开的合成台界面。低层 `grid`/`result`/`place`/`takeResult`/`clearGrid` 只操作 2×2 玩家合成格，要求玩家自身 handler。

## 9. `modules` — 模块管理与借用

### 9.1 查询与管理

| 调用 | 说明 |
|---|---|
| `modules.get(name)` / `modules.find(query)` | 返回 `ModuleValue` / 匹配的 `ModuleValue[]`；`name` 可用模块名（如 `"auto-clicker"`）、脚本模块名（`"script:<id>"`）、脚本 ID/文件名或标题（不区分大小写）；未知模块报错并列出可用名称 |
| `modules.exists(name)`、`modules.list(category?)`（别名 `all`）、`modules.byCategory(category)` | 是否存在 / 所有模块（可按分类名过滤，如 `"Scripts"`、`"Player"`，按模块名排序）/ 某分类模块列表 |
| `modules.active(name)`（别名 `isActive`） / `modules.toggle(name)` | 模块当前是否激活（被当前脚本借用的模块返回 true）/ 切换激活状态（被借用的模块会报错） |
| `modules.activate(name)` / `modules.deactivate(name)` | 激活/取消激活其他模块，返回其激活状态；对已激活模块不重复切换；对脚本模块会启动/停止其运行时 |
| `modules.getSetting(name, setting)`（别名 `getParam`） / `modules.getRawSetting(name, setting)`（别名 `getRawParam`） | 读取设置**当前生效值**（借用期间返回覆盖值）/ 读取真实存储值（忽略借用覆盖） |
| `modules.setSetting(name, setting, value)` / `modules.set(...)`（别名 `setParam`） | 设置参数/设置（类型/范围检查；模块被借用时禁止，需先 `detach`；返回设置后的生效值） |
| `modules.run(name, overrides?)` | 让模块执行一次 tick 级逻辑（一次性借用，不改变激活状态），结束后恢复设置并清理按键/进行中状态；不支持脚本模块 |
| `modules.attach(name, overrides?)`、`modules.detach(name)`、`modules.detachAll()` | 持续借用模块（§9.2） / 解除本脚本对某模块或全部模块的借用（脚本结束时也会自动执行） |

`ModuleValue` 成员：`name`、`title`、`description`、`category`、`active`（可写：`m.active = true/false`）、`borrowed`、`script`、`scriptId`、`file`、`running`、`settings`/`settingNames`/`params`、`get(setting)`/`getParam(setting)`、`getRaw(setting)`、`set(setting, value)`、`has(setting)`、`activate()`、`deactivate()`、`toggle()`、`run(overrides?)`、`attach(overrides?)`、`detach()`、`info/warn/error(msg)`。

### 9.2 借用（Borrow）语义

`modules.attach(moduleName, overrides)` 让脚本持续执行另一个模块的功能，同时不改变该模块的真实激活状态与真实设置：

1. 首次 attach 时记录模块原本是否激活，并对其所有设置做完整快照，再合并 `overrides`；借用期间模块内所有 `Setting.get()` 读取这份临时值（`getRaw` 仍可查看真实值）。
2. 若原本未激活：将模块订阅到事件总线（不修改真实 `active` 字段），调用 `onActivate()`；`modules.active(name)` 与 `m.active` 因借用返回 true。若原本已激活：保持其正常订阅，不重复 `onActivate`，只应用覆盖值。
3. 借用期间模块的 `@EventHandler` 正常运行，并按 `overrides` 工作。对借用中的模块调用 `m.set(...)`/`modules.setSetting` 会报错；`m.active = false`、`m.toggle()`、`activate/deactivate` 也会被阻止。其他脚本尝试 attach 同一模块会报 `already attached by another script`。
4. `modules.detach(name)` / `modules.detachAll()` / 脚本结束 / 取消 / 死亡 / 断线时：若原本未激活，取消订阅并调用 `onDeactivate()`；若原本已激活，恢复原订阅。覆盖设置全部清除，真实 `active` 与真实设置保持不变。
5. 借用会真实执行模块逻辑并可能触发其副作用（如 AutoEat 的 `pause-auras`/`pause-baritone`）；应在 overrides 中显式关闭不需要的副作用（示例脚本传入 `"pause-auras": false, "pause-baritone": false`）。借用期间模块的 tick 会照常运行，不要同时再手动 `run`；`attach`/`run` 只支持内置模块，不能借用脚本模块。

`modules.run` 为一次性执行：若模块原本未激活，会临时走 `onActivate()` → 执行一次 handler → `onDeactivate()` 清理；若原本已激活，会临时退订事件总线避免重复 tick，执行后重新订阅；不改变真实 `active` 字段。

## 10. `self`、`params`、`chat`、`log`、`cache`

### 10.1 `self`

脚本元数据块 `script "<标题>" { ... }` 允许字段：`description`（简短摘要）、`details`（可选的长纯文本说明，供设置页的 `What does it do?` 详情页使用，`\n\n` 分段，无 Markdown；未声明时详情页回退 `description`）、`author`、`version`。未知或重复字段报错。

| 成员/调用 | 说明 |
|---|---|
| `self.name` / `self.id` / `self.scriptId` | 模块名（`script:<id>`）/ 脚本 ID（文件名去 `.mcs`） |
| `self.title` / `self.description` / `self.file`、`self.params` | 元数据标题、摘要、文件名；参数命名空间（同全局 `params`） |
| `self.active` / `self.running`、`self.module` | 运行中恒为 true；当前脚本模块的 `ModuleValue`（`script=true`） |
| `self.info(msg)` / `self.warn(msg)` / `self.error(msg)` | 以脚本标题为前缀发聊天消息（灰/黄/红） |
| `self.disable()` / `self.stop()` | 安静停止当前脚本并取消激活；后续语句不执行，`finally` 仍执行 |
| `self.getParam(name)` / `self.setParam(name, value)` / `self.paramNames()` | 读写参数；`setParam` 检查类型/范围并持久化 |

### 10.2 `params` 与参数声明

- 脚本顶部用 `param name: type = default "说明" [range min..max];` 声明；运行时 `params.<name>` 或 `params["name"]` 读取；写入 `params.<name> = value` 会立即检查类型/范围并修改对应 Meteor 设置（持久化）。不支持运行时新增/删除参数。
- 支持类型：`int`、`double`、`bool`、`string`、`blockPos`、`blockPosList`、`vec3`、`item`、`itemList`、`blockList`、`stringList`；自动生成设置控件并持久化。`blockPos` 为单个 `PosValue`；`blockPosList` 为 `PosValue` 列表；`item`/`itemList` 使用物品 ID；`blockList` 使用方块 ID；`vec3` 为 `VecValue`。
- **`blockPosList`**：默认值必须是 `[x, y, z]` 整数列表的列表（可为空 `[]`，例如 `param depositPoints: blockPosList = [] "..." range 0..16;`）；运行时读写 `PosValue` 列表，写入时接受 `PosValue`/`[x,y,z]` 列表；在模块设置页按行显示坐标编辑器（X/Y/Z 输入框、`Click`、`Set Here`、删除按钮，底部 `Add` 与 `Reset`），修改即时写回设置；NBT 以每个坐标的 `pos` int 数组保存，命令赋值格式为 `x,y,z;x,y,z`（逗号分隔坐标、分号分隔多个点）。附带脚本的 `depositPoints` 即此类型（最多 16 个，默认空；允许为空但无法卸货/存储搜索）。
- **`group` 分组**：脚本顶层可写 `group "标题";`（`group` 不是保留字；仅当顶层 `group` 后紧跟字符串字面量时按分组指令解析）；其后声明的参数归属该组，直到下一个 `group`；标题不能为空；每个组必须至少包含一个参数。脚本没有显式分组的参数在有其它分组时归入 `General` 子分区。附带脚本按 7 个分组组织 37 个参数；参数设置页中每个分组为可折叠子分区，展开/收起状态随模块配置持久化——分组标题写入对应设置的 `Setting.section`，子分区状态保存在 `SettingGroup.sectionExpandedStates`（主分组折叠状态为 `SettingGroup.sectionExpanded`）。实现细节见 [ARCHITECTURE.md](ARCHITECTURE.md) §6。
- **范围 `range min..max`**：默认值类型与范围在解析/导入时检查，非法默认值或范围不注册模块。`range` 支持 `int`、`double`、`string`（字符串长度）、`itemList`/`blockList`/`stringList`（列表长度）与 `blockPosList`（列表长度）；`bool`/`blockPos`/`vec3`/`item` 不允许声明 `range`。对列表/字符串范围，设置页中的越界修改会被回退到上一个有效值并记录警告；`int`/`double` 由带范围的控件约束；`params.<name> = ...`/`self.setParam` 写入越界值时抛错且不改变设置。未声明 `range` 时不附加额外的参数范围限制（`int`/`double` 无滑块）。
- 参数设置也可从模块设置页修改；脚本读到当前设置值。修改参数不会重载/重启运行中的脚本；若脚本在启动时已把参数缓存到全局变量，需要重新激活才会重新读取；库文件修改后需 Refresh（§1.6）。
- 非法默认值、未知类型、重复参数名、空分组、分组无参数等在解析/导入阶段报错，不注册模块。

### 10.3 `chat`、`log` 与 `cache`

- `chat.info(msg)` / `chat.warn(msg)` / `chat.error(msg)`（`warning`/`err` 为别名）：聊天栏消息，前缀为脚本标题；`chat.send(msg)`（别名 `say`）发送玩家聊天；`chat.command(cmd)`（别名 `cmd`）发送命令（自动去掉前导 `/`）。
- `log.info(...)` / `log.debug(...)`：写入客户端日志/控制台，前缀 `[Script: 标题]`，多个参数以空格连接；**仅当该脚本的 `debug` 参数为 `true` 时写入**（`log.debug` 与 `log.info` 一样输出 info 级日志；未声明 `debug` 参数的脚本不输出）。
- `log.warn(...)` / `log.error(...)`：**始终写入**（不受 `debug` 影响）；`warning`/`err` 为别名。
- 日志门控与始终记录的日志：默认 `debug=false` 时，脚本 `log.info`/`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度、Direct walk 等）不会写入客户端日志。以下内容始终写入：
  - `log.warn`、`log.error`；
  - 启动/参数检查错误与运行时 `fail()`/未捕获错误（除日志外，游戏中仍在聊天栏显示）；
  - 脚本模块 `[Script: <标题>] Started (<文件> v<版本>).` 与 `Stopped (...)` 行（日志自带时间戳）；
  - 少量状态行：Baritone 暂停/恢复、`Baritone #stop`、脚本目录。
- 宿主任务诊断只在至少一个运行中脚本开启 `debug` 时写入；将 `debug` 设为 `true` 可恢复详细脚本与宿主日志。开启后日志可能包含世界种子、坐标等敏感信息，分享前请脱敏。`chat.*` 消息不受 `debug` 影响；需要玩家可见的结果请使用 `chat.*`，`log.info` 默认只作为调试日志。
- `desert_sand_collector` 3.14 的详细进度与返回/中断日志（如 `Roam ...`、`Deposit: interrupting current stage ...`、`Night shelter: ...`、`Night cleanup: ...` 等）属脚本 `log.info`/`log.warn`：`log.info` 受该脚本 `debug` 参数门控，`log.warn`/`log.error` 始终记录；放弃夜间流程的原因还会同时通过 `chat.info` 提示玩家。
- `cache`：按脚本 ID 命名空间隔离的**字符串**键值缓存。`get(key)`（别名 `read`）、`set(key, value)`（别名 `write`；`value` 为 null 时删除）、`delete(key)`（别名 `remove`，返回是否删除）、`has(key)`、`keys()`、`clear()`。仅存于客户端内存：同一客户端会话内跨脚本停用/重新激活保留，客户端重启/退出后清空，不写磁盘；需要跨重启持久化时使用 `os.writeFile`/`os.readFile`。附带脚本用 `cache` 保存掉落物放弃状态；区域已检查格缓存可通过 `persistCache` 写入 `os.gameDir()` 下的 `meteor-client/scripts-cache/` 文件（关闭时仅存内存）。

## 11. `os`、`http`、`json`、`items`

### 11.1 `os`

`os` 下所有成员都是函数，必须带括号调用（如 `os.gameDir()`、`os.time()`）。相对路径以客户端 gameDir 为基准。

| 调用 | 说明 |
|---|---|
| `os.time()` / `os.now()` / `os.timeNanos()`、`os.sleep(ms)` | 当前 Unix 毫秒时间戳 / `System.nanoTime()`；睡眠（可取消） |
| `os.env(name)` / `os.getenv(name)` | 环境变量，不存在返回 null |
| `os.cwd()` / `os.gameDir()`、`os.home()`、`os.platform()` / `os.osName()` | 客户端 gameDir 绝对路径（相对路径解析基准）/ 用户 home / 操作系统名 |
| `os.exists(path)` / `os.isFile(path)` / `os.isDir(path)`、`os.listDir(path)` | 路径存在/类型判断；列出目录项名称 |
| `os.readFile(path)` | 读取 UTF-8 文本；不存在或文件过大报错 |
| `os.writeFile(path, text)` / `os.appendFile(path, text)`、`os.mkdirs(path)` / `os.delete(path)`（别名 `remove`） | 写入/追加 UTF-8（自动创建父目录）；创建目录 / 删除文件或空目录（返回 bool） |
| `os.exec(command, timeoutMs?)`（别名 `shell`） | 通过 `/bin/sh -c` 执行命令，工作目录为 gameDir；`timeoutMs` 默认 30000。返回 `{ exitCode, stdout, stderr, timedOut }`；超时强制结束并置 `timedOut=true`、`exitCode=-1` |

> `os.exec`、文件读写与 `http` 的能力等同于客户端进程权限，**没有沙箱**；只运行可信脚本。`os.exec` 会阻塞脚本线程，不阻塞客户端。

### 11.2 `http`

| 调用 | 说明 |
|---|---|
| `http.get(url, opts?)` | GET 请求；`opts`：`headers`（映射）、`proxy`（代理 URL 字符串）、`timeoutMs`（默认 15000，限制在 100..600000） |
| `http.post(url, body?, opts?)` | POST；`body` 为字符串或映射/列表（映射/列表自动序列化为 JSON 并设置 `Content-Type: application/json`）；`opts` 同上 |
| `http.request(method, url, body?, opts?)` | 通用请求；3 号参数可为 `opts`（其中可含 `body`/`json`）或请求体，4 号参数为 `opts`。`opts`：`headers`、`body`、`json`、`proxy`、`timeoutMs` |
| `http.download(url, path, opts?)` | 下载响应并写入 UTF-8 文本文件；非 2xx 状态报错 |

- 网络请求在脚本线程阻塞，可被取消；代理需显式传入 `proxy` 或通过 JVM 系统属性配置。
- 返回 `HttpResponse` 值：`status`/`statusCode`、`ok`/`success`（2xx）、`body`/`text`、`headers`（映射，键小写）、`json()`（解析响应体为脚本值；非 JSON 报错）。

### 11.3 `json` 与 `items`

- `json.parse(text)` → 脚本值（映射、列表、数字、字符串、bool、null；整数/浮点规则同语言）；`json.stringify(value, pretty?)` → 字符串（`pretty` 为 true 时缩进；不支持循环引用）。
- `items.exists(id)`：是否为已注册物品；`items.id(id)`/`items.normalize(id)`：规范化为 `minecraft:xxx`（未知物品报错）；`items.name(id)`：显示名；`items.maxCount(id)`：最大堆叠数；`items.maxDurability(id)`：最大耐久（无耐久物品为 0）。

## 12. 错误处理与常见错误

### 12.1 错误、`throw` 与取消

```mcs
let chest = null;
try {
    chest = container.open(params.pos1, { timeoutTicks: 80 });
    if (chest.count("minecraft:string") > 0) chest.take("minecraft:string");
} catch (e) {
    fail("Loot failed: " + e);
} finally {
    if (chest != null) chest.close();
}
```

- `fail(msg)`、`assert(cond, msg?)`、宿主错误与 `throw expr` 都会产生运行时错误，可由 `try/catch` 捕获：`catch (e)` 中 `e` 为错误消息字符串（`throw expr` 保留原值）；`fail`/`assert` 同样可被捕获。
- **取消**（`self.disable()`/`self.stop()`、手动停用、死亡、断线、`#stop`）不会被 `try/catch` 捕获；`finally` 仍会执行。若 `finally` 中继续调用阻塞 API，可能再次被取消。
- 未捕获错误的聊天/日志格式：`[脚本标题] <message>`，随后跟随调用栈行（如 `at fn() file.mcs:line:col`、`at <top-level> file.mcs:line:col`）；导入库中的错误会映射回原库文件名与行号。错误会**始终写入日志**（即使 `debug=false`），游戏中同时显示在聊天栏；不会让客户端崩溃。`os.exec`/文件/网络等宿主错误也以脚本错误形式抛出。

### 12.2 常见错误文案

- `Block at ... is out of reach (move closer; reach ...)` / `Container at ... is out of reach (move closer)`：超出可达距离；先靠近或调整 `reach`（≤6.0）。
- `Chunk at ... is not loaded`：区块未加载；先 `waitChunk` 或移动。
- `Refusing to mine ...: removing it could release an adjacent fluid.`：流体安全拒绝（§4.6）；改用安全位置或跳过。
- `Refusing to mine ...: required tool is not in the main hand.` / `... required tool is no longer in the main hand.`：主手不满足 `mine` 的工具约束（含剩余耐久 ≤ `toolMinDurability`）；切换工具或重试剩余方块。
- `world.placeBatch: too many positions (N, max 128)` / `world.placeBatch: reach must be > 0 and <= 6.0` / `world.placeBatch: timeoutTicks must be 2..40`：`placeBatch` 参数越界；分批并检查位置数量/选项。
- `world.walkRoute: maxY must be 0..64` / `world.walkRoute: maxDetour must be 1.0..4.0` / `world.walkRoute: radius must be 1..128`：`walkRoute` 选项越界。
- `speed must be 0..30 blocks/second (0 = off)`：`moveTo`/`moveToXZ` 的 `opts.speed` 越界；`walkTo`/Air-Jump 的 `speed`/`speedBps` 仍为 0..20。
- `airJumpPickup: label must be at most 32 characters` / `airJumpPickup: maxLift must be 0..64` / `airJumpPickup: stuckTicks must be 0 (off) or 20..200` / `airJumpTo: speedBps must be 0..20 blocks/second` / `airJumpPickup: speedBps must be 0..20 blocks/second`：Air Jump 选项越界。
- `A container screen is open; close it before using inv operations` / `A container screen is open; close it before using the 2x2 crafting grid` / `Cursor is not empty; cannot place ingredients`：当前打开着容器/工作台界面（含 Meteor GUI 下方背景容器）或光标不空；先关闭容器/清理光标再操作。
- `Unknown module 'x'` / `Module 'x' has no setting 'y' (available: ...)` / `Module 'x' is currently borrowed by a script; detach it before changing its settings`：模块或设置名无法解析，或借用中的模块禁止修改；用 `modules.list()`/`settings` 查看，修改前先 `detach`。
- `Unknown parameter 'x' (available: ...)` / `Parameter 'x': list size N is out of range ...` / `Parameter 'x' was reset: ...`：参数名不存在、脚本写入越界，或设置页越界修改被回退。
- `Group 'x' must contain at least one parameter` / `Group title must not be blank` / `Unknown parameter type ...`：参数分组或类型声明错误；修正脚本后 Refresh。
- `Unknown member 'x' on ... (available: ...)` / `Player died.`：成员名错误；或玩家死亡自动中止。

### 12.3 使用注意

- 所有交互都要验证结果；机器判断请读方块/物品/位置状态，不要依赖聊天栏反馈。`world.findBlocks` 扫描体积上限 1,000,000、`surfaceSand` 列数上限 262,144；`surfaceSand` 按 tick 分片（约 3 ms/帧预算）完成，范围越大等待越久，请限制搜索范围。连续挖大量方块用 `world.mineBatch`，批量放置用 `world.placeBatch`（每次最多 128 个，可按依赖顺序先支撑后上层，`failed` 位置按需分批重试），不要逐块调用。
- `world.mineBatch` 的耐久保护是宿主侧每调用最坏情况预算（`剩余耐久 - toolMinDurability`），`world.mine` 为单块前/中复核；`toolMinDurability` 与脚本 `minDurability` 都是**允许达到的最小剩余耐久**（默认 1，停在 1，不会更低），只有剩余耐久 > 该值才开新块；`inv.bestToolFor` 要求剩余耐久 > `minDurability`（默认 1，即至少 2）。脚本若要连续挖矿，仍应按每块最多 1 点耐久规划子批、在子批间读取耐久，并在 `toolLost` 或 `remaining` 非零时重新选工具后只重试剩余方块。`nightPickaxeMinDurability` 是夜间清理时选择镐的独立选择阈值，不要与 `toolMinDurability`/`minDurability` 混用。
- 种子群系查询在脚本工作线程执行，`desertRegion` 结果按参数组合与起始格缓存（最多 12 组区域结果）；首次调用会加载原版 1.20.1 worldgen 数据，可能耗时较长。`walkRoute` 是可行走地表近似（单步升降 ≤1 格），不是 Baritone 实际寻路；`geodesic: true` 会把高差计入步长并以 3D 测地距离评估绕行；掉落物被埋/悬空或玩家不在起点表面时返回 `ok=false`。`itemDrops` 的 `groundOnly` 适合过滤洞穴与沙盖下的掉落，默认 `maxDropDepth=3.0` 会排除低于搜索中心超过 3 格的掉落。
- `airJumpPickup` 的 `maxLift`（0..64，默认 10）是碰撞抬升上限而非预巡航高度：普通飞行按路径地表 +2.5 巡航，只有真实撞到前方更高障碍时才按障碍顶抬升；过高、封顶或超出 `maxCruiseY` 的障碍仍可能失败。用 `stuckTicks`（0 或 20..200）让任务在持续无进展时提前返回，便于脚本切换地面移动。
- `moveTo`/`moveToXZ` 的高速移动由 traversal 执行：路线仍由 Baritone 规划（不切角，背包物品会影响规划）；仅 Speed Vanilla 且关闭 `only-on-ground` 时主引擎接管，其他 Speed 模式走后备跟随器；`GoalNear`/`GoalNearXZ` 不触发合成坑跳跃回退。低净空挖穿依赖 Baritone 的 `allowBreak`/`allowPlace` 与合适镐（脚本移动期间这两个设置被临时关闭）；水/PILLAR 让出可能耗时数秒；控制期间 `maxFallHeightNoWater` 临时为 4，生存模式可能摔伤；未对所有地形/服务器验证，请从保守速度开始。
- 排查 traversal 时可在启动参数加 `-Dtraversal.debug=true`（或环境变量 `TRAVERSAL_DEBUG=1`）；`-Dtraversal.debug.file=<path>` 可指定遥测输出文件（默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`）。该开关同时输出 `seedBiome`/`desertRegion` 的工作线程耗时、`surfaceSand` 分片扫描与 `escapeInfo` 耗时诊断。遥测可能包含坐标，分享前请脱敏。
- 排查脚本时把 `debug` 设为 `true` 可恢复 `log.info`/`log.debug` 与宿主任务诊断；默认 `debug=false` 只保留警告/错误、启动/停止、错误与少量状态行（§10.3）。分享日志前请先移除种子、坐标与服务器地址等隐私信息。
- Meteor GUI 打开时：按 `Esc` 先关闭顶层 GUI；按 `E` 可在 GUI 下打开物品栏（已有背景容器/物品栏时则关闭背景层）；`container.*`/`craft.make` 可操作 GUI 下方的背景容器/工作台，但 `inv.*` 修改类调用与直接操作 2×2 玩家合成格的 `craft.*` 低层调用在容器界面打开时仍会报错。分层仅覆盖 `HandledScreen` 类界面；聊天、暂停、死亡等界面仍按原版替换。
- `placeBatch`/`placeBlock` 不会移动玩家；`placeBatch` 不探路、不自动搭支撑，需要调用方准备站位和放置顺序。`container`/`craft` 依赖服务端确认与同步，严格服务端或高延迟下可能只部分生效，调用后应检查 `count`/`spaceFor`/`grid()`/`result()`；`craft.make` 每份配方仍只产出配方自身的产物数量（2×2 砂岩配方每份 1 个砂岩）。
- 合成仅支持 crafting 配方（2×2 玩家合成格与工作台）；容器仅支持 §7 所列类型；`modules.run` 仅执行一次 tick 级逻辑；`async/await` 无并发；Air Jump 为直线飞行，不绕障；Air Jump 与高速移动依赖客户端状态修改，严格反作弊服务器可能拒绝。
