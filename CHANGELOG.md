# Changelog

本文件记录 Meteor Client Scripts 的公开版本变更。当前版本为 `v0.2.1-alpha`；历史版本为 `v0.2.0-alpha`（Release 仍可用）与 `v0.1.0-alpha`（仅保留源码历史，无 Release）。

## [v0.2.1-alpha] - 2026-12-25

**第三个公开 alpha 版本（预发布）。** 基于 Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric），在 `v0.2.0-alpha` 基础上改进选择器搜索与字体、将脚本改为与 jar 分离分发，并更新 `desert_sand_collector.mcs` v3.2 的卸货返回与中断续拾行为；宿主脚本 API 未变。

### 选择器与搜索

- ID 搜索改为**仅匹配注册表 ID 的 path**，忽略所有命名空间（目标与查询两侧）：`minecraft:stone` 等价于 `stone`，`create:zinc` 等价于 `zinc`；`minec` 只匹配矿车类 path（`minecart`），不再匹配全部 `minecraft:*`。不区分大小写，空格按 `_` 处理；精确 > 前缀 > 子串排序，名称匹配保留原行为。适用于方块列表、方块设置、方块数据与实体类型选择器；物品/声音等其他选择器仍仅按名称搜索。
- 选择器搜索框改用 **Minecraft 自带字体**（文本、占位符、选区、光标）：英文与中文查询（如 `石头`、`僵尸`）及占位符 `Search name or ID` 在框内均可见；占位符透明度有可读下限（150）。仅方块/实体选择器搜索框（方块列表等 LeftRight 选择器、方块设置、方块数据、实体列表）改用，Notebot/其他输入框仍为 Meteor 字体。
- 列表/分组标题与 Meteor 设置项仍为英文；v0.2.0 的选择器真实实体模型图标等改动保留。

### 脚本分发与启动行为

- jar 不再内嵌任何脚本或 `assets/meteor-client/scripts/`；脚本改为随仓库 `scripts/` 与发布脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip` 单独分发（4 个 `.mcs` + `libs/common.mcs`）。
- 启动只在脚本目录不存在时创建该目录（空），**不会**自动安装脚本或 `libs/`、不创建 `libs/`、不改写已有文件；已有脚本目录与导入设置不受影响。
- 新用户需把脚本包复制到脚本目录，再在 Scripts 页点击 **Refresh** → 勾选 → **Import Selected**；首次打开 Scripts 页 Available(0)/Imported(0) 属正常。

### 附带脚本

- `desert_sand_collector.mcs` **v3.2**（30 个参数，无新增；宿主脚本 API 未变）：
  - 返回 `depositPos`（及满背包中断后返回触发位置）与搜索阶段游走一致：`speed > 0`、Air Jump 游走启用且目标在表面/露天时优先 speed + Air Jump（按 `airJumpRoamMaxDistance` 分步，空中同样按 `speed`）；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone + speed；`speed=0` 时仅高处目标主动 Air Jump。日志：`Return (deposit point): prioritizing speed + Air Jump...`、`Air Jump roam (deposit point)`。
  - 满背包卸货视为当前流程中断：触发位置附近仍有未拾取沙掉落物（与拾取相同的 `collectRadius`/地面/放弃过滤）时，卸货后返回触发位置继续拾取，完成后再开始新搜索；若拾取中再次满背包则再次卸货并返回；若触发时已无未拾取掉落物，则卸货后直接开始新搜索、不返回。日志：`Deposit: interrupting current stage ...; unpicked sand drops=N.`、`returning to (...) to continue pickup`、`no unpicked sand drops remain ... starting a new search without returning.`。
  - 限制：Air Jump 优先仅用于表面/露天且目标低于玩家不超过 1 格；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone+speed；`collectRadius` 外、已放弃或洞穴内掉落物不计数；返回失败仅警告并在 deposit 区域继续拾取；长距离或复杂地形下的返回与多次连续中断建议先在测试环境验证。
- 其他附带脚本仍为 **1.0**：`loot_collector.mcs`、`string_duper_repair.mcs`、`demo_module_borrow.mcs` 与 `libs/common.mcs`。
- 公开 `scripts/` 使用脱敏占位默认值：`worldSeed = "0"`、`depositPos = [0, 64, 0]`、`loot_collector` 的 `pos1`/`pos2`、`string_duper_repair` 的 `pos1`/`pos2` 均为占位值，使用前需自行配置。

### 升级说明

- 直接替换 jar 即可保留配置、脚本目录文件与已导入脚本；不要同时保留原版 Meteor 或旧副本（mod id 冲突）。
- jar 不再内嵌脚本且不会自动覆盖：用发布脚本包（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）覆盖脚本目录里的旧文件，再在 Scripts 页点击 **Refresh**；已有 30 个参数设置保留，无需新增参数。
- 其他附带脚本与 `libs/common.mcs` 未变，无需替换；`loot_collector.mcs`/`string_duper_repair.mcs` 依赖 `scripts/libs/common.mcs`，复制脚本包时请保留 `scripts/libs/`。
- 全新安装（或脚本目录为空）：先复制完整 `scripts/`，再 Refresh → Import Selected。

### 已知限制

- 选择器：ID 搜索只按 path 做精确/前缀/子串匹配（无模糊拼写纠错；查询中的冒号一律视为命名空间分隔）；仅方块/实体选择器支持 ID 搜索；仅选择器搜索框改用 MC 字体（Notebot/其他输入框仍为自定义字体），占位符 alpha 下限 150；列表/分组标题仍为英文；实体图标为实时渲染（仅可见行），玩家为通用 Steve、末影龙较小偏暗、巨人复用僵尸、少数类型使用可见物品回退；未做 GPU 性能基准。
- 脚本分发：jar 不含脚本；启动不会自动补全缺失脚本或 `libs/`，需手动复制脚本包后 Refresh → Import Selected（无文件选择器）；空目录时 Scripts 页 Available(0)/Imported(0) 属正常。
- 沙漠采集器 v3.2：Air Jump 优先仅用于表面/露天且目标低于玩家不超过 1 格；目标被遮挡/在地下/低于玩家 >1 格或失败时回退 Baritone+speed；`speed=0` 仅高处目标主动 Air Jump；未拾取掉落物仅统计触发位置 `collectRadius` 内合格且未放弃的掉落物（洞穴/超半径不计）；返回失败仅警告并在 deposit 区域继续拾取。
- `v0.2.0-alpha` 的 Step、速度限速、日志门控等限制与 `v0.1.0-alpha` 的已知限制继续适用，详见下方对应条目与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

### 获取

- 发布页：[GitHub Releases — v0.2.1-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.1-alpha)（预发布）
- 附件：`meteor-client-0.5.4-scripts.jar`、`meteor-client-scripts-v0.2.1-alpha-scripts.zip`
- 安装说明、脚本配置与已知问题见 [README.md](README.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

## [v0.2.0-alpha] - 2026-12-25

**历史版本（第二个公开 alpha，预发布）。** 基于 Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric），在 `v0.1.0-alpha` 基础上改进方块/实体选择器、Baritone 步进与自定义速度的边缘处理，并精简默认日志输出。

### 选择器与搜索

- 方块设置、方块数据、方块列表选择器与实体类型选择器的名称改用 **Minecraft 自带字体**，中文等翻译名称可正常显示；此前 Meteor 自定义 GUI 字体缺字导致翻译名称空白的问题已修复。列表/分组标题（如 `Select entities`、`Animals`）与 Meteor 设置项仍为英文文案。
- 实体选择器每行显示**真实实体模型图标**（不使用刷怪蛋）：玩家使用通用 Steve 模型；巨人复用僵尸模型；`PAINTING`、`FALLING_BLOCK`、`MARKER`、`INTERACTION` 与三类 display 实体使用可见物品回退（画、沙、屏障、草方块、物品展示框、命名牌；创建失败→屏障）。图标按 32×32 单元格缩放并用 GL scissor 裁剪到本格，只渲染可见行，不遮挡相邻行。
- 原有搜索框（无新增输入框，占位提示 `Search name or ID`）现在同时匹配**当前语言名称与注册表 ID**：ID 搜索不区分大小写，支持不带命名空间的 path（`oak_planks`、`stone`、`zombie`、`zombie_villager`）和完整 ID（`minecraft:stone`、`minecraft:oak_planks`），空格按 `_` 处理（`oak planks`）；ID 匹配按精确 > 前缀 > 子串排序并排在仅名称匹配之前，名称搜索行为保留。适用于方块列表、方块设置选择器、方块数据选择器与实体类型选择器；物品等其他选择器仍仅按名称搜索。（`v0.2.1-alpha` 起改为忽略命名空间、仅匹配 path，见上。）
- 已知限制：CJK 搜索词可正确过滤结果，但搜索框本身仍使用 Meteor 自定义字体，输入的中文可能显示为空白（结果仍正常过滤；`v0.2.1-alpha` 已改用 Minecraft 字体，见上）；末影龙图标较小偏暗；图标为实时渲染（未做纹理缓存，仅渲染可见行），未做 GPU 性能基准。

### Step、Baritone 与移动

- Step 模块与 Baritone 协同：Step 每个 tick 按“当前是否真正允许完整方块步进”同步 Baritone 的 `assumeStep`/`sprintAscends`（safe-step/active-when 关闭步进时恢复原值）；新增 `MovementStepMixin` 在可步进的 1 格上升时清除 Baritone 强制的 JUMP（水上升、跑酷与立柱保留跳跃）。Baritone 遇到 1 格完整方块可直接走上去而不再跳。
- `desert_sand_collector.mcs` **v3.1** 新增 `useStep`（默认 `true`）：Meteor Step 已激活时始终视为启用并沿用其 `height`/`safe-step` 设置；否则 `useStep=true` 时脚本运行期间借用 Step（高度 1.0、始终生效、关闭 safe-step；不修改真实设置，停止/失败自动归还）；`useStep=false` 且 Step 未激活则禁用。脚本在约 1 格抬升时跳过主动 Air Jump；≥1.5 格高沙柱仍使用 Air Jump。
- Step 高度 >1 的能力：实测高度 2 可一步走上 2 格平台、高度 5 可走上 5 格平台（客户端侧、无跳跃）；高度 100 对 100 格墙会被普通 Paper 服务器以 `moved too quickly` 拉回，不能依赖。Baritone 的寻路仍只规划 1 格上升，普通服务器也可能限制较大步进。
- 速度感知的 Baritone 边缘处理：`ScriptSpeedControl` 增加同 tick 路径感知限速，在转向、变高度、下降/下落、跑酷/立柱前提前降速：特殊移动 4.5、跳跃上升/下降/转向 5.6、Step 上升 8.0 方块/秒；偏离当前移动线 >0.40 格时限制为 5.6；开放直行保持请求速度，且绝不超过请求值。原有近目标减速、振荡时撤掉 Speed 并跳一下、恢复后还原速度仍作为第二层。已在 `speed=12` 下验证 1 格墙（有/无 Step）、1 格平台接近/拾取与基线跳跃，未出现速度禁用/振荡事件；仍建议保守速度，极高速度或复杂地形可能需要降低。
- 新增 `player.stepHeight`（只读）：当前真实自动步进高度（`getStepHeight()`；默认约 0.6，Step 或脚本借用 Step 激活时可为 1..N）。

### 日志与调试

- 日志精简：默认 `debug=false` 时，脚本 `log.info`/`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度禁用/恢复、Direct walk、挖掘阶段、选铲等）不再写入客户端日志。
- 仍会写入：`log.warn`、`log.error`；启动/参数校验错误与运行时 `fail()`/未捕获错误（除日志外，游戏中仍在聊天栏显示）；脚本模块 `[Script: <标题>] Started (<文件> v<版本>).` / `Stopped (...)` 行（带时间戳）；少量状态行（Baritone 暂停/恢复、Baritone `#stop`、脚本目录）。
- `debug=true` 时恢复详细脚本与宿主日志；未声明 `debug` 参数的脚本只产生警告/错误与生命周期日志。
- 附带脚本 `debug` 参数说明、[docs/SCRIPT_API.md](docs/SCRIPT_API.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md) 已同步更新；开启 `debug=true` 后日志可能包含种子与坐标，分享前请脱敏。

### 附带脚本

- `desert_sand_collector.mcs` **v3.1**：30 个参数（新增 `useStep`），保留 v3.0 的种子沙漠区域搜索、最近沙簇优先、流水线批量挖掘与脚下竖井、耐久阈值/最坏情况安全分块、备用铲切换、步行/Air Jump 拾取、向下挖沙/邻位重试、容器卸货校验、防洞穴与流体安全、正常游走无超时/卡住纠正、AutoEat/Baritone 协同等；新增 Step 协同与 1 格抬升不主动 Air Jump、速度感知的 Baritone 边缘限速、`debug` 详细日志开关。
- 其他附带脚本仍为 **1.0**：`loot_collector.mcs`、`string_duper_repair.mcs`、`demo_module_borrow.mcs` 与 `libs/common.mcs`。
- 公开 `scripts/` 使用脱敏占位默认值：`worldSeed = "0"`、`depositPos = [0, 64, 0]`、`loot_collector` 的 `pos1`/`pos2`、`string_duper_repair` 的 `pos1`/`pos2` 均为占位值，使用前需自行配置。

### 升级说明

- 从 `v0.1.0-alpha` 升级到 `v0.2.0-alpha`：用 `meteor-client-scripts-v0.2.0-alpha-scripts.zip` 中的 `desert_sand_collector.mcs`（3.1）替换脚本目录里的旧文件，再在 Scripts 页点击 **Refresh**。
- 已导入脚本的参数设置会保留；旧版 29 个参数继续兼容，新增的 `useStep` 默认为 `true`。其他附带脚本与 `libs/common.mcs` 未变，无需替换。
- 直接替换 jar 即可保留配置与脚本；不要同时保留原版 Meteor 或旧副本（mod id 冲突）。（`v0.2.1-alpha` 起 jar 不再内嵌脚本，升级方式见上。）

### 已知限制

- 选择器：列表/分组标题与 Meteor 设置项仍为英文；中文搜索词能过滤结果但搜索框输入的中文可能显示为空白（`v0.2.1-alpha` 已改用 Minecraft 字体，见上）；实体图标为实时渲染（仅可见行），玩家为通用 Steve、末影龙图标较小偏暗、巨人复用僵尸、少数类型使用可见物品回退；未做 GPU 性能基准。
- Step：Baritone 寻路只规划 1 格上升；高度 >1 仅具备客户端跨多格能力（2/5 格实测），普通服务器会限制较大 step-up（100 格会被 Paper `moved too quickly` 拉回），不要依赖；`useStep=true` 默认会借用 Step，不想脚本启用且 Meteor Step 未开启时需设 `useStep=false`；脚本仅在约 1 格抬升时抑制主动 Air Jump，≥1.5 格高柱仍用 Air Jump。
- 速度限速：只在宿主同 tick 按当前/下一移动、转向、高度变化与横偏限速，不改变 Baritone 的寻路代价、落地预测或格级几何；极高 speed、连续急转或复杂地形仍可能需要降低 speed；未重跑长距离自然沙漠全流程。
- 日志：`debug=false` 时详细进度/任务诊断不可见；开启 `debug=true` 后日志可能包含世界种子、坐标等敏感信息。
- 本次验证集中于选择器、Step/速度限速与日志；未逐一重跑所有旧场景。`v0.1.0-alpha` 的已知限制（种子沙漠图、地表 Dijkstra 近似、`minDurability`、被沙覆盖掉落物、`speed`/Air Jump 服务端限制、容器同 tick Shift+Click、刷线机等待水冲走无超时、合成/容器范围、`os`/`http` 无沙箱、`async/await` 无并发等）仍然适用，详见下方 `v0.1.0-alpha` 条目与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

### 获取

- 发布页：[GitHub Releases — v0.2.0-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.0-alpha)（预发布）
- 安装说明、脚本配置与已知问题见 [README.md](README.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。

## [v0.1.0-alpha] - 2026-12-25

**历史版本（Meteor Client Scripts 的首个公开 alpha）。**

基于 Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric），新增完整的 MCScript 脚本模块系统、脚本管理界面、宿主 API 与附带自动化脚本。发布附件包含 `meteor-client-0.5.4-scripts.jar` 与脚本包（`scripts/`）。请先在单人世界或允许自动化的环境验证。

### 脚本系统

- 新增 **MCScript** 脚本语言：类 C / JavaScript 语法，支持 `function`、`let`、`if/else`、`while`、`for-in`、`switch`、`break/continue`、`return`、`try/catch/finally`、数组/映射、字符串与数学函数、`++`、`throw`；不提供类、Java 互操作或反射。
- 新增脚本元数据块 `script "名称" { description / details / author / version }`；`details` 用于设置页的独立详细说明页，纯文本分段。
- 新增 `param` 参数声明：`int`、`double`、`bool`、`string`、`blockPos`、`vec3`、`item`、`itemList`、`blockList`、`stringList`，支持默认值、描述与范围校验，自动生成模块设置控件并持久化。
- 新增顶层 `import "libs/common.mcs";` 库导入：相对脚本根目录解析、同一库只展开一次、循环导入与重复函数声明报错、库语法/运行错误映射回原文件与行号；库文件不允许包含 `script` 或 `param`。
- 新增脚本模块：导入并启用的脚本在 **Modules > Scripts** 中显示为模块；激活后立即在独立工作线程运行，正常结束或出错自动取消激活；模块设置页显示简短摘要、`File` / `Script ID` / `Author` / `Version`、**`What does it do?`** 按钮、参数与 Bind/Chat Feedback/Active。
- 新增 **Scripts** 页面：显示脚本目录、**Refresh**、**Select All** / **Clear**、**Import Selected**；Available 列表（`Not imported` / `Error`）与 Imported 列表（`Running` / `Enabled` / `Disabled` / `Error`，含 Settings / Disable / Enable / Remove）；Remove 不删除磁盘文件。
- 新增独立脚本详情页（`<script> - Description`）：元数据分行、Description 分隔条、纯文本段落与 Back 返回。
- 新增多键 Bind 支持：任意键组合、左右 Ctrl/Alt/Shift 严格区分、松开任一成员触发、每条绑定单独一行；支持 `Toggle on bind release` 与 Chat Feedback。
- 新增脚本参数命令：`.settings "script:<id>" <param> <value>` 与 `.toggle "script:<id>"`。

### 宿主 API

- 新增 `world`：世界状态/F3 信息、方块读取、区块加载与等待、光照、表面高度、实体/玩家/掉落物查询、方块与实体交互、`mine`、`mineBatch`、流体安全判断、可采地表沙搜索、种子生物群系、沙漠区域、`escapeInfo`、`walkRoute`、`containersNear`、`itemDrops` 等。
- 新增种子生物群系查询（1.20.1 主世界 multi-noise 逻辑）：`seedBiome` / `isDesert` / `desertRegion`，不需要区块已加载。
- 新增 `player`：状态属性、视角、`moveTo` / `moveToXZ`（Baritone）、`walkTo` 直走、`airJumpTo`、`airJumpPickup`、`jump`、`stopMoving`，支持移动速度、提前停止、卡住检测与洞穴/地下保护。
- 新增 `inv`、`container`（含驴箱）、`craft`、`modules`、`self`、`params`、`chat`、`log`、`cache` 与 `os` / `http` / `json` / `items` 命名空间。
- 新增模块借用 `modules.attach` / `detach` / `detachAll` 与一次性 `modules.run`：借用期间覆盖设置、运行被借用模块的真实逻辑，不修改其真实激活状态与设置；脚本结束自动解除。
- 新增脚本内存缓存 `cache`（按脚本 ID 隔离、字符串值、同一客户端会话内跨停用/激活保留）。
- 新增辅助函数与内建：`sleep`、`sleepMillis`、`pos`/`blockPos`、`vec`/`vec3`、`fail`、`assert`，以及 `len`/`str`/`int`/`double`/`bool`/`typeof`/数学/`range`/`join`/`split`/`contains`/`keys`/`values` 等。

### 运行与界面协同

- 脚本激活后立即开始执行，不等待界面关闭；聊天栏、物品栏、多人暂停菜单与 Meteor 界面打开时脚本继续运行（单人暂停仍受集成服务端暂停影响）。
- 脚本停止、取消、出错、死亡或断线时自动清理：取消 Baritone 路径、直走任务、移动输入、速度覆盖与当前破坏；恢复 `allowBreak` / `allowPlace` / `allowParkourPlace`；自动解除借用模块。
- 所有脚本统一响应 Baritone 命令：`#stop` / `#cancel` 停止运行中的脚本；`#pause` / `#resume` 暂停/恢复并冻结脚本等待与超时；Baritone 被其他来源暂停时同样生效。
- AutoEat 的 `pause-baritone` 开启时，只要有脚本在运行（含静止挖掘），进食会暂停 Baritone 与脚本，结束后恢复，避免切槽冲突。
- 脚本打开过的容器/合成界面在结束或出错时自动关闭；不会关闭玩家自己的界面。
- 潜行状态由 API 自动管理：放置方块时临时潜行，使用方块/容器/工作台时临时取消潜行，操作后恢复原状态。
- Freecam 的 `toggle-on-damage` 采用延迟伤害判定：仅在生命值或伤害吸收实际下降时关闭，No Fall 等无伤跌落不会误关。
- 修复 Scripts 页面刷新/导入等重载后顶部标签栏消失的问题。

### 附带脚本

- `desert_sand_collector.mcs` **v3.0**：沙漠地表沙子自动采集器，29 个参数，涵盖种子沙漠区域搜索、最近沙簇优先、流水线批量挖掘、脚下竖井下降（每批最多 3 格、间隔 0、每轮至少 3 格）、耐久阈值与最坏情况安全分块、备用铲切换、步行/Air Jump 掉落物拾取、向下挖沙与邻位重试、容器卸货校验、防洞穴与流体安全、Air Jump burst 攀爬、`speed` 速度覆盖、非网络挖矿失败重试/临时跳过、正常游走无超时与卡住纠正、Baritone 控制、AutoEat 协同等。默认种子/坐标均为占位值，使用前需配置。
- `loot_collector.mcs` **v1.0**：从 `pos1` 的箱子/陷阱箱/木桶取出目标物品；若没有，则前往 `pos2` 附近最近的有箱驴处取物；移动/打开重试并校验数量，异常时报错停止。
- `string_duper_repair.mcs` **v1.0**：轮询落水式（falling-edge）拉杆绊线刷线机，放线、等待 attached、剪切、复位拉杆并监视重剪；除“等待线被水冲走”外所有等待均为硬超时。
- `demo_module_borrow.mcs` **v1.0**：借用 AutoEat 与 AutoClicker 并覆盖设置，等待指定 tick 后 `detachAll()` 并校验激活状态未变。
- `libs/common.mcs`：共享辅助库，提供 `sleepTicks`、`moveWithRetry`、`openWithRetry`。

### 已知限制

- 仅支持 **Minecraft 1.20.1 主世界**的种子沙漠图；需要用户提供正确的世界种子与采样高度（`desertY` = 256 或 316）。
- 沙漠采集的可行走路线判断是地表 Dijkstra 近似，并非 Baritone 的实际规划；Air Jump 拾取为直线飞行，仅在需要时抬升。
- `minDurability` 的语义是“停在恰低于阈值（`minDurability - 1`）”：默认 `minDurability = 1` 时最后一块可能把铲子用坏，随后切换备用或报错；无备用铲时会明确停止。
- 被沙子覆盖的掉落物向下挖掘并非总能成功（沙子下落可能把物品挤出或弹飞）；卡在不可达缝隙的掉落物在尝试若干相邻位置后会被放弃。
- `speed` 为客户端水平速度覆盖；Air Jump 为连续 burst 跳跃；严格反作弊或 `allow-flight=false` 的服务器可能限制、拉回或踢出，请保守使用。
- 容器存入依赖服务端接受同一 tick 内连续 Shift+Click；严格服务器可能只处理部分点击，脚本会校验并重试，仍可能报错。
- 刷线机脚本依赖原版 1.20.1 落水式绊线机制（含 MC-129055 行为）；自定义服务端核心或不同红石布局可能表现不同，需自行调整参数与验证。等待线被冲走无超时，机器卡住时脚本会一直等待，需手动停用。
- 合成仅支持工作台配方（2×2 / 3×3），不支持熔炼、切石、锻造与交易；容器仅支持箱子/陷阱箱/木桶/潜影盒/漏斗/发射器/投掷器与驴/马/羊驼箱。
- `os.exec`、文件读写与 `http` 能力等同于客户端进程权限，**没有沙箱**；只运行可信脚本。
- `async` / `await` 仅为可读性标记，脚本没有真正的并发；`modules.run` 仅执行一次 tick 级逻辑。
- 这是首个 alpha 版本，API、脚本行为与文档可能变化；不提供任何担保，请先在单人环境验证并备份。

### 历史说明

- `v0.1.0-alpha` 是首个公开 alpha 版本；该版本的 GitHub Release 已撤下，源码历史保留在标签 `v0.1.0-alpha` 与仓库历史中。安装说明、脚本配置与已知问题见 [README.md](README.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。
