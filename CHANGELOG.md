# Changelog

本文件记录 Meteor Client Scripts 的公开版本变更。

## [v0.2.2-alpha] - 2026-12-28

本次更新主要改进高速移动与沙漠采集脚本，并同步脚本 API 与文档。

### 高速移动

- Baritone 继续负责选路与命令；当 Meteor Speed（Vanilla 且关闭 `only-on-ground`）或脚本 `speed` 生效时，宿主按实际速度执行 `#goto` 与脚本移动的自定义目标路径。
- 转弯、起跳/落点与方块目标精确到达，支持跑酷与下落转向、破坏/放置/Pillar 委托、水/Pillar 让出，以及击退、传送、过期路径与离路后的有界重规划。
- 用户 Speed 始终优先：Speed Vanilla 下只做同向限流（不超过配置的 Speed，不修改 Speed 设置与垂直物理）；用户未启用 Speed 时，脚本 `speed` 直接驱动；其他 Speed 模式使用后备执行器。
- 玩家支撑按 0.6 宽碰撞箱计算：可站立范围为相对方块坐标 `-0.3..+1.3`（中心 ±0.8），零重叠贴面不算支撑；落点与起跳使用真实支撑边缘；修复高速下落飞越台阶后的回指与边缘抖动。
- 脚本 `speed` 对 Baritone 移动支持 `0..30` 方块/秒；直走 `walkTo` 与 Air-Jump 仍为 `0..20`。
- 可选遥测：启动参数 `-Dtraversal.debug=true` 或环境变量 `TRAVERSAL_DEBUG=1`；`-Dtraversal.debug.file=<path>` 可指定输出文件，默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`。遥测可能包含坐标，分享前请移除。

### 宿主 API

- `player.moveTo` / `player.moveToXZ` 的 `opts.speed` 范围为 **`0..30` 方块/秒**（越界报 `speed must be 0..30 blocks/second (0 = off)`）；脚本移动由 traversal 执行。`player.walkTo`、`player.airJumpTo`、`player.airJumpPickup` 的速度仍为 `0..20`。
- `player.airJumpPickup` 新增可选 `label`（默认 `"pickup"`，最长 32 字符），用于日志前缀 `AirJump <label>`。
- Air-Jump 飞行在接近目标时按剩余距离收敛、撞到方块边缘时先爬升、末段平滑视角；`requireGround`、`stuckTicks` 与 Air-Jump 的连续跳跃/恢复节奏按文档规则工作。
- `world.mine` / `world.mineBatch` 增加耐久保护：按最坏情况（每块最多损失 1 点耐久）限制一次调用能启动的块数，并在每块前复核主手是否匹配以及是否仍高于阈值；具体预算与返回值见 [docs/SCRIPT_API.md](docs/SCRIPT_API.md)。
- 其余宿主 API（`player.stepHeight`、`world.walkRoute`、`world.itemDrops`、`container`、`modules` 借用、`self`/`params`、`os`/`http`/`json`/`items`/`cache` 等）按 [docs/SCRIPT_API.md](docs/SCRIPT_API.md) 提供。

### `desert_sand_collector.mcs`

- **新增 `roamWalkFirst`（bool，默认 `true`）**：复杂游走路线先尝试 Baritone/traversal 行走，失败后再使用 Air-Jump 飞行；设为 `false` 时优先 Air-Jump。简单/可步行路线（绕行 ≤1.6 倍直线、落差 ≤1.5）仍直接步行。
- **`speed` 支持 `0..30` 方块/秒**：Baritone/traversal 移动使用完整范围；短距直走与 Air-Jump 截到 `20`；不影响挖矿与挖沙柱。
- **耐久保护**：每个方块按最多损失 1 点耐久估计，按最坏情况拆分安全子批，并在子批之间等服务器同步后再读取耐久；耐久低于阈值时停止开新块并切换备用铲，无备用则报错。假设把阈值设为 2，那么耐久用到 1 就会停止挖掘；默认阈值 1 时停点为 0，最后一块可能用坏铲子。
- **记住已满容器**：本次运行中验证存满的容器会被记住，后续卸货直接跳过；不再属于当前 `depositRadius` 候选的容器会被遗忘；手动清空后请重启脚本。
- **卸货与中断**：满背包触发卸货视为当前流程中断；触发位置附近仍有未拾取沙掉落物时，卸货后返回触发位置继续拾取，完成后再开始新搜索；否则直接开始新搜索。返回 `depositPos` 与中断触发位置在 `speed > 0`、Air Jump 可用时优先 speed + Air-Jump，否则回退 Baritone + speed。
- **掉落物拾取**：可行走路线简单时步行；其余地面掉落物使用直线 Air-Jump 飞行，落地后仍未拾取则向下挖沙并尝试相邻位置；按已尝试位置与放弃半径决定放弃。洞穴/地下/深竖井掉落物忽略。
- **默认值**：公开脚本中的世界种子与坐标使用占位值，使用前需配置。

### 脚本包

- `meteor-client-scripts-v0.2.2-alpha-scripts.zip` 包含 `scripts/` 下的 4 个 `.mcs` 与 `libs/common.mcs`：`desert_sand_collector.mcs` 3.7（31 个参数）、`loot_collector.mcs` 1.0、`string_duper_repair.mcs` 1.0、`demo_module_borrow.mcs` 1.0。

### 已知限制

- **路线仍由 Baritone 规划**：不会切角或改选路线；背包中的方块、镐、食物等会影响规划，同一目的地可能得到不同路线。未对所有地形/服务器验证；请从保守速度与安全环境开始。
- **仅 Speed Vanilla 且关闭 `only-on-ground` 时由高速移动引擎接管**；其他 Speed 模式使用后备执行器。脚本 `speed` 仅在用户未启用 Speed 时直接驱动；用户 Speed 始终优先。
- **低净空挖穿**依赖 Baritone 的破坏/放置设置与背包中是否有合适的镐；脚本 `moveTo`/`moveToXZ` 期间会临时关闭破坏/放置，因此脚本移动不会主动挖穿低净空。
- **水/PILLAR 让出**会把控制交回 Baritone，相关路段可能需要数秒；滑翔、攀爬与载具段同样由 Baritone 处理。
- **摔落伤害**：控制期间会临时将 Baritone 的 `maxFallHeightNoWater` 设为 4 并在退出时恢复；约 4 格以内的落差可能不寻找落水点。生存模式建议关闭摔落伤害或准备防护。
- **脚本目标**：`player.moveTo`/`moveToXZ` 使用 `GoalNear`/`GoalNearXZ`，不会触发仅针对方块目标的合成坑跳跃回退；跑酷与 Air-Jump 回退仍适用。
- **通用限制**：Air-Jump 为直线飞行，不绕障；`walkRoute` 是可行走地表近似，不是 Baritone 实际规划；`minDurability` 停点为 `minDurability - 1`，默认 1 时最后一块可能用坏铲子；被沙覆盖的掉落物可能无法拾取。
- **日志与安全**：`debug=false` 时不写详细脚本/宿主诊断；`debug=true` 日志可能包含种子与坐标；脚本可执行本地命令、读写文件与访问网络，仅运行可信脚本；`modules.attach` 会真正执行被借用模块的逻辑。
- 本项目为公开 alpha 预发布，API、脚本行为与文档可能继续调整；不保证与其他客户端修改、渲染优化或 Baritone 版本完全兼容；不对使用造成的账号、存档或物品损失负责。

### 获取

- 发布页：[GitHub Releases — v0.2.2-alpha](https://github.com/Cosmic-Excalibur/meteor-client-scripts/releases/tag/v0.2.2-alpha)（预发布）
- 附件：`meteor-client-0.5.4-scripts.jar`、`meteor-client-scripts-v0.2.2-alpha-scripts.zip`
- 安装、脚本配置与常见问题见 [README.md](README.md)、[README_CN.md](README_CN.md) 与 [docs/USER_GUIDE.md](docs/USER_GUIDE.md)。
