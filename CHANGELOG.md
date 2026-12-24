# Changelog

本文件记录 Meteor Client Scripts 的公开版本变更。当前仅包含首个公开 alpha 版本。

## [v0.1.0-alpha] - 2026-12-25

**Meteor Client Scripts 的首个公开 alpha 版本。**

基于 Meteor Client 0.5.4（Minecraft 1.20.1 / Fabric），新增完整的 MCScript 脚本模块系统、脚本管理界面、宿主 API 与内置自动化脚本。发布附件包含 `meteor-client-0.5.4-scripts.jar` 与脚本包（`scripts/`）。请先在单人世界或允许自动化的环境验证。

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

### 内置脚本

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

### 获取

- 发布页：[GitHub Releases — v0.1.0-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.1.0-alpha)
- 安装说明、脚本配置与已知问题见 [README.md](README.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。
