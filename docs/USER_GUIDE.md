# Meteor Client Scripts 用户指南

> 适用版本：项目 `v0.2.2-alpha` · 基础版本 Meteor Client 0.5.4 · Minecraft 1.20.1 / Fabric
>
> 许可：GPL-3.0

本指南介绍 MCScript 脚本系统的安装与界面、脚本语言与运行模型、高速移动（traversal）与速度/Step、随仓库 `scripts/` 与发布脚本包分发的 4 个脚本及其参数与行为，以及使用限制与常见问题。宿主 API 的完整方法列表见 [SCRIPT_API.md](SCRIPT_API.md)。

---

## 1. 安装与脚本目录

### 1.1 安装

1. 备份世界并**移除原版 Meteor Client**：删除、移走或重命名 `.minecraft/mods/meteor-client-0.5.4.jar`（例如改为 `meteor-client-0.5.4.jar.disabled`），使游戏不再加载它。
2. 将发布包中的 `meteor-client-0.5.4-scripts.jar` 放入 `.minecraft/mods/`。
   - **不要同时保留**原版 `meteor-client-0.5.4.jar` 与本 jar：两者 mod id 都是 `meteor-client`，会冲突。
3. 保持 Fabric 环境匹配：Minecraft 1.20.1、Fabric Loader 0.14.21、Fabric API 0.84.0+1.20.1、Java 17；Baritone 已内嵌在 jar 中。
4. 启动游戏并进入世界。若脚本目录不存在，客户端会自动创建；把脚本包中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录，然后在 Scripts 页点击 **Refresh** → 勾选 → **Import Selected**（见 §1.2）。

> 本模组只运行在客户端，不要求服务端安装插件或模组。脚本的所有操作以普通玩家身份发送交互/移动/挖掘请求，服务端仍可拒绝。请只在允许客户端自动化的单人世界或服务器使用。

### 1.2 脚本目录

脚本放在当前版本目录下：

```
.minecraft/versions/<mcVersion>/meteor-client/scripts/*.mcs
```

例如 1.20.1 正式版：

```
.minecraft/versions/1.20.1/meteor-client/scripts/
```

- 若 `gameDir/versions/<mcVersion>/` 不存在，会退回 `gameDir/meteor-client/scripts/`；若该目录已存在，也会优先使用。
- **首次使用**：把发布脚本包 `meteor-client-scripts-v0.2.2-alpha-scripts.zip`（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录（保留 `libs/` 结构），再在 Scripts 页点击 **Refresh** → 勾选 → **Import Selected**。
- **只扫描这一层**的 `.mcs` 文件，不递归子目录；`libs/` 下的库不会出现在脚本列表里。
- 共享库放在 `scripts/libs/`，由脚本用顶层 `import "libs/common.mcs";` 引入；`loot_collector.mcs` 与 `string_duper_repair.mcs` 依赖 `libs/common.mcs`，复制脚本包时请保留 `scripts/libs/`。
- **更新脚本**：用脚本包（或仓库 `scripts/`）中的对应 `.mcs` 替换脚本目录中的文件后点 **Refresh**；已有参数设置保留。
- 修改主脚本或 `libs/` 下的库后，在 **Scripts** 页面点击 **Refresh** 重新加载；运行中的脚本会被重启。

---

## 2. 界面与操作

### 2.1 Scripts 页面

点击 Meteor 菜单栏的 **Scripts** 打开脚本管理页：

- 顶部显示当前 `Folder:`（脚本目录），以及 `Refresh`、`Select All`、`Clear`、`Import Selected`。
- **空目录/首次使用**：按 §1.2 把脚本包复制到 `Folder:` 指向的目录后点击 **Refresh**。
- **Refresh**：重新扫描脚本目录并重新加载已导入脚本（运行中的脚本会被重启）。
- **Select All / Clear**：勾选/清空 Available 列表。
- **Import Selected**：导入并**启用**勾选的脚本：为每个脚本创建模块、加入 **Modules > Scripts**，并立即开始运行。语法错误或参数非法的脚本不会被导入。
- **Available**：列出未导入的脚本，状态为 `Not imported` 或 `Error`（悬停显示解析错误）。
- **Imported**：列出已导入脚本，状态颜色：绿色=运行中、黄色=已启用空闲、灰色=已禁用、红色=错误。按钮：
  - **Settings**：打开脚本模块设置页；
  - **Disable**：取消激活并移除模块，但保留导入状态与参数设置；
  - **Enable**：重新创建模块并恢复参数设置；
  - **Remove**：移除导入记录与模块，**不删除** `.mcs` 文件；文件重新出现在 Available 中。
- 消息行会显示成功/失败信息与细节；失败时可悬停查看完整错误。
- 运行中的脚本被 Disable/Remove 会立即安静停止，不报错。

### 2.2 Modules > Scripts

Modules 页面新增 **Scripts** 分类；每个“已导入且启用”的脚本对应一个模块：

- 标题来自脚本 `script "..."` 的 `name`；简介来自 `description`。
- **左键**切换激活/取消激活；激活后脚本在独立线程运行，结束或出错时自动取消激活。
- **右键**打开脚本模块设置页。
- 模块被借用（`modules.attach`）期间显示为激活；脚本结束自动恢复原状态。

### 2.3 脚本模块设置页

从上到下：

1. **简短介绍**：来自脚本 `description`（约 3 行摘要）。
2. **Parameters**：由脚本 `param` 声明自动生成；可拖动滑块、输入数值、点击输入框、使用 `Click` / `Set Here` 设置方块坐标、用 `Select` 打开方块选择器等。每项右侧的重置按钮恢复默认值。
3. **File / Script ID / Author / Version**：分别显示文件名、`script:<id>`、`author`、`version`。
4. **`What does it do?`** 按钮：打开独立的纯文本详细说明页（内容来自脚本 `details` 元数据；没有 `details` 时显示 `description`）。详情页顶部同样分行显示 File/Script ID/Author/Version，正文为纯文本分段（不使用 Markdown），可滚动，底部 `Back` 返回；Esc 也可返回。
5. **Bind**：多键组合绑定（见 §2.5）。
6. **Chat Feedback** 与 **Active**。

参数也可以在聊天栏修改：

```mcfunction
.settings "script:desert_sand_collector" worldSeed "1234567890"
.settings "script:desert_sand_collector" desertY 256
.settings "script:desert_sand_collector" minDurability 100
.settings "script:desert_sand_collector" speed 12
.settings "script:desert_sand_collector" roamWalkFirst true
.settings "script:desert_sand_collector" useStep false
.toggle "script:desert_sand_collector"
```

> `worldSeed` 是字符串（请加引号）；`depositPos` 等坐标参数建议直接使用设置页的 `Click` / `Set Here` 按钮设置。修改参数不会自动重启正在运行的脚本；重新激活后生效（或由脚本自行读取 `params`）。
>
> `useStep` 的语义、Step 高度上限与 1 格台阶行为见 §4.3 与 §5.3.8；选择器的字体、图标与搜索见 §2.6。

### 2.4 Baritone 控制（所有脚本生效）

脚本的移动基于 Baritone。在聊天栏输入 Baritone 命令时，**所有正在运行的脚本**都会响应：

| 命令（别名） | 效果 |
|---|---|
| `#stop` / `#cancel`（`#c`） | 停止全部运行中的脚本：清理移动与破坏、停用脚本模块 |
| `#pause`（`#p`、`#paws`） | 暂停全部运行中的脚本：脚本线程冻结、Baritone 路径暂停，移动/挖掘/Air Jump 等超时不计入暂停时间 |
| `#resume`（`#r`、`#unpause`、`#unpaws`） | 恢复被暂停的脚本与 Baritone 路径，超时从暂停处继续 |

- 暂停状态通过每 tick 轮询 Baritone 的暂停状态同步；因此 AutoEat / AutoGap 的 `pause-baritone`、宏、chatControl 等任何来源的 Baritone 暂停也会暂停脚本。
- 暂停期间 `sleep`、客户端调用、`world.mine`/`mineBatch`、`airJumpTo` 与 Baritone 移动都冻结；`#stop`/`#cancel` 随时可停止被暂停的脚本。
- 脚本运行到 `main()` 结束、出错、玩家死亡、断线或手动停用时自动清理本次脚本触发的移动/破坏/速度覆盖与 traversal 控制，并解除借用模块。
- 有脚本运行时，AutoEat 进食会暂停 Baritone 与脚本并在吃完后恢复；脚本会等待物品使用结束再切铲，避免切槽冲突。

### 2.5 多键 Bind

- 一条 Bind 是**任意按键组合**：所有组成键同时按住时触发（顺序无关，额外按键忽略）；例如 `M+C`、`Left Control+Left Shift+1`。
- 左/右 Ctrl、Alt、Shift、Super 严格区分（`Left Control` ≠ `Right Control`）。
- 支持 `Toggle on bind release`（松开组合键时切换）与 Chat Feedback。
- 每条绑定单独一行，可添加/清除/重置。

### 2.6 方块与实体选择器（字体、图标与搜索）

方块设置选择器、方块数据选择器、方块列表选择器（如 `containerBlocks`）与实体类型选择器提供以下能力：

- **名称字体**：方块与实体名称使用 Minecraft 自带字体渲染，中文等翻译名称可正常显示。列表/分组标题（如 `Select entities`、`Animals`）与 Meteor 设置项为英文文案。
- **实体图标**：实体选择器每行显示**真实实体模型图标**，不使用刷怪蛋：玩家为通用 Steve 模型；巨人复用僵尸模型；`PAINTING`、`FALLING_BLOCK`、`MARKER`、`INTERACTION` 与三类 display 实体使用可见物品回退（画、沙、屏障、草方块、物品展示框、命名牌；创建失败时为屏障）。图标按 32×32 单元格缩放并裁剪到本格，只渲染可见行，不会遮挡相邻行。
- **搜索框**：使用 Minecraft 自带字体渲染文本、占位符、选区与光标，英文及 `石头`、`僵尸` 等中文查询和占位符在框内均可见；占位提示为 `Search name or ID`，占位符透明度有可读下限（alpha 下限 150）。搜索同时匹配**当前语言名称与注册表 ID 的 path**：ID 搜索**忽略所有命名空间**（`minecraft:` 及其他命名空间均不参与匹配，查询里的命名空间也会被去掉），例如 `minecraft:stone` 等价于 `stone`、`create:zinc` 等价于 `zinc`；`minec` 只匹配 `minecart` 类 path，不会匹配全部 `minecraft:*`。不区分大小写，空格视为下划线（`oak planks` ≡ `oak_planks`）；ID 匹配按精确 > 前缀 > 子串排序并排在仅名称匹配之前。
- **适用范围**：方块列表选择器（含 `containerBlocks` 等 LeftRight 类选择器）、方块设置选择器、方块数据选择器与实体类型选择器的搜索框；物品/声音等其他选择器只按名称搜索；Notebot、模块搜索与普通设置输入框使用 Meteor 自定义字体。
- **已知限制**：ID 匹配只按 path 做精确/前缀/子串匹配，不做拼写模糊纠错；查询中的冒号一律视为命名空间分隔（如 `zinc:ore` 按 `ore` 匹配）。实体图标为实时渲染（未做纹理缓存），末影龙图标较小偏暗；图标只在可见行渲染，未做大范围 GPU 性能基准。列表/分组标题仍为英文。

---

## 3. 脚本语言与运行模型

### 3.1 元数据与参数

脚本文件是 UTF-8 文本，通常以注释和可选的 `script` 元数据块开头：

```text
script "My Script" {
    description: "一句话简介，显示在模块设置页顶部。";
    details: "可选的长描述，纯文本，用 \n\n 分段；显示在 What does it do? 页面。";
    author: "YourName";
    version: "1.0";
}

param interval: int = 20 "轮询间隔（tick）。" range 5..200;
param target: blockPos = [0, 64, 0] "目标位置。";
```

- `description` 是简短摘要；`details` 可选，纯文本、不用 Markdown。
- `param` 支持类型：`int`、`double`、`bool`、`string`、`item`、`itemList`、`blockPos`、`blockList`、`stringList`；可带描述与 `range`。运行期通过 `params.<name>` 读取/写入（写入会检查并持久化到 Meteor 设置）。
- 脚本中 `main()` 是入口；结尾调用 `main();`。脚本在独立工作线程运行，不会阻塞客户端线程。

### 3.2 语法与内建

MCScript 是类 C / JavaScript 的小型语言：

- 声明/语句：`function`（仅顶层）、`let`、`if/else`、`while`、`for (let x in list)`、`switch/case`、`break`/`continue`、`return`、`try/catch/finally`、`throw`、`fail(msg)`、`assert(cond, msg?)`。
- 表达式：算术、比较、逻辑、三元、字符串拼接、数组 `[...]`、映射 `{ key: value }`、成员/下标访问、`++`/`--`。
- 内建函数：`len`、`str`、`int`、`double`、`bool`、`typeof`、`abs`、`floor`、`ceil`、`round`、`sqrt`、`pow`、`min`、`max`、`clamp`、`random`、`randInt`、`range`、`join`、`split`、`contains`、`keys`、`values`。
- 不提供类、Java 互操作或反射。需要复用代码时使用顶层 `import "libs/xxx.mcs";`：库内函数与主脚本共享全局作用域；同一库只展开一次；循环导入、越界路径、重复函数名、库内 `script`/`param` 都会报错；库中的错误会映射回原文件名与行号。
- `async` / `await` 只是可读性标记；脚本没有真正的并发、回调或 Promise。

### 3.3 宿主对象与等待

脚本通过宿主对象访问客户端功能（完整列表见 [SCRIPT_API.md](SCRIPT_API.md)）：

```text
world  player  inv  container  craft  modules  self  params
chat   log     cache  os  http  json  items
sleep(ticks)  sleepMillis(ms)  pos/blockPos  vec/vec3  fail  assert
```

- 所有 `world`/`player`/`inv`/`container` 等调用都会被调度到客户端主线程执行，脚本线程等待结果。
- `sleep(ticks)` 按客户端 tick 等待（20 tick ≈ 1 秒），可被取消；暂停期间不推进。
- 脚本可以直接运行，也可以在游戏内打开聊天栏、物品栏、暂停菜单或 Meteor 界面时继续运行；但脚本与手动操作同一容器/物品栏可能冲突。
- 脚本结束、`fail`、出错、死亡、断线或手动停用时，会自动取消当前移动/挖掘/速度覆盖、停止 traversal 控制，并解除借用模块；脚本打开过的容器/合成界面会自动关闭。

### 3.4 错误处理

- 未捕获的错误、`fail(msg)`、`assert` 失败会在聊天栏显示 `[Meteor] [脚本名] 错误消息 + 调用栈`，模块自动取消激活，不会让客户端崩溃；错误同时**始终写入客户端日志**（即使 `debug=false`）。
- 错误可由 `try/catch` 捕获（`catch (e)` 中 `e` 为消息字符串）；`finally` 总会执行。
- 取消（手动停用、`self.disable()`、死亡、断线）不会被 `try/catch` 捕获。
- 常见错误：`Block at X, Y, Z is out of reach (move closer)`、`Chunk at ... is not loaded`、`Refusing to mine ...: removing it could release an adjacent fluid.`、工具/模块/容器相关错误等。

### 3.5 日志与调试

- 详细诊断日志由脚本的 `debug` 参数（若脚本声明）控制，默认 `false`：`log.info`、`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度、Direct walk、挖掘阶段、选铲等）**不会**写入客户端日志。
- 无论 `debug` 是否开启，以下内容仍会记录：`log.warn`、`log.error`；启动/参数检查错误与运行时 `fail()`/未捕获错误（除日志外，游戏中仍在聊天栏显示）；脚本模块 `[Script: <标题>] Started (<文件> v<版本>).` / `Stopped (...)` 行（带时间戳）；少量状态行（Baritone 暂停/恢复、Baritone `#stop`、脚本目录）。
- 将 `debug` 设为 `true` 可恢复详细脚本与宿主日志；未声明 `debug` 参数的脚本只产生警告/错误与生命周期日志。
- `chat.*` 消息不受 `debug` 影响，游戏中仍会显示在聊天栏；需要向玩家展示的结果（如“已存入 N 个沙”）应使用 `chat.*`，`log.info` 仅作为调试日志。开启 `debug=true` 后日志可能包含世界种子、坐标等敏感信息，分享前请先脱敏。

---

## 4. 高速移动（traversal）、速度与 Step

本节说明宿主层的高速移动引擎、脚本速度与 Step 协同。各脚本如何使用这些能力见 §5。

### 4.1 何时由 traversal 接管

traversal 只处理 **Baritone 自定义目标路径**（`#goto`、`#goal` 与 `player.moveTo`/`player.moveToXZ`）；当存在可用的速度来源时，它接管路径执行：

| 速度来源 | 行为 |
|---|---|
| 用户启用 Meteor `Speed` 模块，模式为 **Vanilla** 且关闭 `only-on-ground` | traversal 跟随路径，只对 Speed 自身的水平向量做限流：同方向缩小，绝不超过配置的 Speed；不修改 Speed 的设置，不改变垂直物理。**用户 Speed 始终优先。** |
| 用户未启用 Speed，脚本向 `moveTo`/`moveToXZ` 传入 `speed > 0` | traversal 直接按请求的水平速度驱动；跳跃/下落仍为原版物理；`ScriptSpeedControl` 让出覆盖，避免双重写入。 |
| 用户启用 Speed 但为其他模式（如 Strafe，或 Vanilla 且开启 `only-on-ground`） | 由后备的速度感知顺序跟随器执行；用户 Speed 仍优先。 |
| 无速度来源 | Baritone 原生执行器运行。 |

- `player.moveTo`/`moveToXZ` 的 `speed` 允许 `0..30` 方块/秒（`0` 关闭）。`player.walkTo` 与 Air-Jump 的 `speedBps` 仍为 `0..20`；脚本传入更大值时会自动截到 20。
- 脚本 `moveTo`/`moveToXZ` 期间会临时关闭 Baritone 的 `allowBreak`、`allowPlace`、`allowParkourPlace`，并在结束/取消时恢复；因此脚本寻路不会主动挖穿或搭桥，必要时应回退到 Air-Jump 或调整目标。
- `moveTo`/`moveToXZ` 使用 `GoalNear`/`GoalNearXZ`，不会触发仅针对 `GoalBlock` 的合成坑跳跃回退；跑酷与 Air-Jump 回退仍可用于脚本层。

### 4.2 执行行为

- **精确到达**：关键节点、转弯、起跳/落点与方块目标精确到方块中心/边缘；到达判定遵循 Baritone 的 `goal.isInGoal(feet)` 语义——方块目标需站在目标块且在地面成立，范围目标按范围判定。
- **跑酷与下落**：跑酷缺口使用速度感知的跳跃弧线与空中转向/刹车；下落与下降在空中转向落点。垂直跳跃/下落轨迹仍为原版物理（起跳初速度与重力）。
- **委托与让出**：破坏/放置/Pillar/Downward 段委托 Baritone 的原生移动逻辑；水、PILLAR、滑翔、攀爬与载具段让回 Baritone 原生执行器，不与之对抗；让出后回到安全地面再重新接管。
- **玩家支撑几何**：玩家碰撞箱宽 0.6，中心可越出方块边缘 0.3；相对方块坐标的站立支撑范围是 `-0.3..+1.3`（中心 ±0.8）。只有边界贴面、AABB 零重叠不算支撑。落点余量 0.8；节点/落点到达使用严格 AABB 支撑；空中飞越后不回头瞄准；起跳使用真实支撑边缘，而不是方块边界。
- **有界恢复**：击退、传送、过期路径、偏离路线与振荡会被检测，并从玩家当前位置重新规划；每个目标的重规划次数与卡住恢复次数有界，仍无法完成时以失败或有界取消结束，不会无限追逐原路径。
- **规划器设置**：`allowParkour`、`allowParkourAscend` 与 `maxFallHeightNoWater` 只在 traversal 控制自定义目标路径期间临时应用，并在结束、取消、失败、让出或退出世界时恢复原值。
- **速度不被改写**：traversal 不会修改用户 Speed 模块的设置，也不会对脚本 `speed` 做隐藏降速；高速度下的过冲/边缘由前进控制、刹车与支撑判定处理。若路线无法安全执行，会有界失败并返回 `false`，交由脚本回退（例如 Air-Jump）。

### 4.3 Step 与 Baritone 步进

- Meteor 的 `Step` 模块激活时会同步玩家的真实步进高度与 Baritone 的 `assumeStep` / `sprintAscends`：只有真正允许完整方块步进（`height >= 1` 且未被 `active-when`/`safe-step` 关闭）才设置，否则恢复进入前的值。
- 一个 Baritone 移动 Mixin 在可步进的 1 格上升时清除被强制的 JUMP；水上升、跑酷与立柱保留跳跃。这样 Baritone 遇到 1 格完整方块可以直接走上去而不跳。
- `player.stepHeight` 暴露当前真实自动步进高度（默认约 0.6；Step 或脚本借用 Step 激活时可为 1..N）。
- Step 的 `height` >1 时，客户端确实能一次跨多格；但 Baritone 寻路只规划 1 格上升，普通服务器也会限制较大的 step-up（过大的步进可能被服务端拉回）。不要依赖高步进爬柱；`desert_sand_collector` 的路径与步进也按 1 格处理，高沙柱使用 Air Jump。

### 4.4 限制与建议

- **路线选择仍由 Baritone 决定**：traversal 不切角、不改选路线；Baritone 的规划会受背包物品（方块、镐、食物等）影响，同一目的地在不同背包下可能得到不同路线。
- **仅在 Speed Vanilla 且关闭 `only-on-ground` 时由主 traversal 引擎接管**；Strafe 等其他 Speed 模式走后备跟随器。脚本 `speed` 仅在用户未启用 Speed 模块时直接驱动。
- **低净空挖穿**：破坏/放置段交由 Baritone 执行，是否挖穿取决于 Baritone 的 `allowBreak`/`allowPlace` 设置以及背包中是否有合适的镐；脚本 `moveTo`/`moveToXZ` 期间这两个设置被临时关闭，因此脚本移动不会主动挖穿低净空。
- **水/PILLAR 让出**：相关路段交回 Baritone，可能按 Baritone 的正常速度花费数秒。
- **摔落伤害**：traversal 控制期间临时把 Baritone 的 `maxFallHeightNoWater` 设为 4 并在退出时恢复；约 4 格以内的落差可能不寻找落水点。生存模式下建议关闭摔落伤害或准备防护后再验证；`MaxFallHeightNoWater` 行为可能造成摔落伤害。
- **未对所有地形/服务器组合验证**：自然不规则地形、极端高度差、低饥饿、特殊方块、跨维度与高延迟环境的表现可能不同；请从保守速度开始，在单人/允许自动化的环境中验证。
- **反作弊**：`speed`、Air Jump、高步进与高速移动都是客户端行为，严格反作弊服务器可能拉回、拒绝或踢出；请遵守服务器规则。

### 4.5 遥测与排查

排查 traversal 行为时，可在启动参数中加入 `-Dtraversal.debug=true`（或设置环境变量 `TRAVERSAL_DEBUG=1`）输出遥测；`-Dtraversal.debug.file=<path>` 可指定输出文件，默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`。遥测默认关闭，可能包含坐标与路径信息；分享前请先脱敏，排查后关闭即可。

---

## 5. 附带脚本

脚本随仓库 `scripts/` 与发布脚本包分发；复制到脚本目录后 Refresh → Import Selected（见 §1）。

### 5.1 `demo_module_borrow.mcs` — 模块借用示例

- 参数：`eatHealth`（15.0）、`eatHunger`（16）、`clickDelay`（4）、`duration`（100 tick）。
- 借用 `auto-eat`（阈值模式 any，关闭 pause-auras/baritone）与 `auto-clicker`（左键 press，delay=`clickDelay`，右键 disabled），等待 `duration` tick 后 `detachAll()`。
- 借用期间不改变两个模块的真实激活状态与设置；结束后检查并报告状态未变。
- 需要 AutoEat/AutoClicker 满足触发条件才能观察到实际效果；不满足时脚本仍正常运行并保持状态不变。

### 5.2 `loot_collector.mcs` — 搜刮物品

- 参数：`pos1`（箱子位置，默认占位 `[0, 64, 0]`）、`pos2`（驴搜索参考点，默认占位 `[4, 64, 0]`）、`item`（目标物品，默认 `minecraft:string`）、`moveRange`（2）、`moveTimeout`（600）、`donkeyRadius`（8）、`retries`（3）。
- 流程：移动到 `pos1` → 检查方块为箱子/陷阱箱/木桶 → 打开并取出全部目标物品 → 若箱子没有目标物品，移动到 `pos2`，找最近存活且带箱的驴/骡/羊驼并打开其物品栏取物。
- 每次取物都检查数量；背包空间不足、容器打不开、没有带箱驴、目标物品不存在、移动/打开重试耗尽等都会在聊天栏报错并停止。
- 需要在设置页把 `pos1` / `pos2` 改为你自己的箱子与驴所在位置。

### 5.3 `desert_sand_collector.mcs` — 沙漠沙子采集器（3.7）

在沙漠中用**效率 V 的钻石铲或下界合金铲**自动收集地表沙并存入容器。激活前必须满足：玩家在沙漠群系、种子沙漠图与当前高度一致、背包中有满足 `minDurability` 的效率 V 铲子且未被占用/死亡。3.7 支持高速 traversal、`roamWalkFirst` 复杂路线优先行走、`speed` 0..30、耐久最坏情况子批、记住已满容器以及既有卸货返回与中断续拾行为（见下文）。

#### 5.3.1 首次使用前的配置

1. 准备一个 1.20.1 主世界沙漠（只处理主世界地表沙，不处理洞穴/地下沙）。
2. 在设置页填入：
   - `worldSeed`：你的世界种子（十进制 64 位字符串）。客户端拿不到服务端原始种子，必须手动填写；默认值 `"0"` 是占位符。
   - `desertY`：1.20.1 用 `256` 或 `316`，**不要用 64**。
   - `depositPos`：存储区坐标（默认 `[0, 64, 0]` 是占位符；用 `Click`/`Set Here` 或手动填写）。
   - `containerBlocks`：默认为箱子、陷阱箱、木桶与全部 17 种潜影盒；需要时可在方块选择器中加入漏斗、发射器、投掷器。
3. 在 `depositRadius` 范围内放好容器；建议准备至少一把备用效率 V 铲子。
4. 推荐开启 Meteor 的 `AutoEat` 并保持其 `pause-baritone` 开启（避免进食时切槽冲突）；`NoFall` 可选。
5. 步进：默认 `useStep=true`，脚本运行期间借用 Meteor Step（高度 1.0）以便 Baritone 直接走上 1 格完整方块；Meteor Step 已激活时沿用其设置并始终生效。不想脚本启用 Step 时设 `useStep=false`（Step 已激活时仍会生效）；不要把 Step 高度当成爬柱手段，详见 §5.3.8。
6. 速度：`speed=0` 关闭；设为 `1..30` 时启用。Baritone/traversal 移动使用完整范围；直走与 Air-Jump 自动截到 20。用户 Meteor `Speed` 模块激活时以用户 Speed 为准。

#### 5.3.2 参数（31 个）

| 分组 | 参数与默认值 | 说明 |
|---|---|---|
| 种子/区域 | `worldSeed`（`"0"`，占位符）、`desertY`（256）、`connectDistance`（64）、`regionCellSize`（32）、`maxRegionCells`（4000） | 种子沙漠图与连通区域；`desertY` 用 256/316；`connectDistance` 合并相邻沙漠格；`regionCellSize`/`maxRegionCells` 控制粗网格与 BFS 上限 |
| 采掘/拾取 | `reachLimit`（6.0）、`minDurability`（1）、`scanRadius`（64）、`collectRadius`（24）、`searchTimeout`（1200）、`pickupGiveUpAttempts`（3）、`pickupGiveUpRadius`（1.5） | `reachLimit` 为玩家侧触及上限（实际取 `min(6.0, reachLimit)`）；`minDurability` 为耐久阈值（见 §5.3.4）；`scanRadius`/`collectRadius` 控制搜索与拾取范围；`searchTimeout` 仅用于脱困/出口行走与局部容器移动，正常游走无超时；`pickupGiveUpAttempts`/`pickupGiveUpRadius` 控制掉落物放弃与重试 |
| 容器 | `depositPos`（`[0, 64, 0]`，占位符）、`depositRadius`（8）、`containerBlocks`（20 种默认容器） | `depositPos` 为存放入口；`depositRadius` 内选中容器都会被填满；`containerBlocks` 是 Meteor 方块选择器，默认 20 种（箱/陷阱箱/木桶+全部潜影盒），可加漏斗/发射器/投掷器 |
| 缓存 | `persistCache`（true）、`cacheLifetime`（5） | 每个连通沙漠区域记录已检查格；每次激活生命周期 +1，达到 `cacheLifetime` 清除；`persistCache=false` 时仅用内存缓存；开启时写 `gameDir/meteor-client/scripts-cache` |
| 节奏 | `mineInterval`（0）、`pickupInterval`（0）、`stageInterval`（0）、`operationInterval`（0） | 额外间隔 tick，默认 0（最快）；竖直挖沙固定 0；`mineInterval` 只作用于水平清沙批次；`operationInterval` 作用于移动/开箱/存入等操作之间 |
| Air Jump/速度 | `useAirJump`（true）、`airJumpBurstTicks`（50）、`airJumpRecoverTicks`（10）、`airJumpRoam`（true）、`roamWalkFirst`（true）、`airJumpRoamMaxDistance`（24）、`noFall`（false）、`speed`（0.0） | `useAirJump` 控制 Air Jump 及智能拾取；`airJumpBurstTicks`/`airJumpRecoverTicks` 为 Burst 循环（50/10，位于服务器浮空踢出阈值之下）；`airJumpRoam`/`airJumpRoamMaxDistance` 控制游走与高沙柱/高台抄近路；`roamWalkFirst` 控制复杂游走路线是否先尝试 Baritone/traversal 行走；`noFall` 在拾取时临时启用 No Fall；`speed` 为可选移速（格/秒，0=关，1..30；直走与 Air-Jump 截到 20） |
| 步进 | `useStep`（true） | 启用 1 格完整方块步进；Meteor Step 已激活时始终生效并沿用其设置；`useStep=false` 且 Step 未激活时禁用；详见 §5.3.8 |
| 调试 | `debug`（false） | 写入详细诊断日志（脚本 `log.info` 与宿主任务日志）；为 false 时只记录警告/错误、启动/停止与少量状态行（见 §3.5） |

> 范围约束：`desertY` 64..316、`connectDistance` 0..512、`regionCellSize` 8..128、`maxRegionCells` 100..20000、`reachLimit` 2.0..6.0、`minDurability` 1..10000、`scanRadius` 16..128、`collectRadius` 4..64、`depositRadius` 2..24、`containerBlocks` 1..64、`cacheLifetime` 1..100、`searchTimeout` 40..6000、`mineInterval` 0..20、`pickupInterval` 0..40、`pickupGiveUpAttempts` 1..10、`pickupGiveUpRadius` 0.25..8.0、`speed` 0.0..30.0、`stageInterval` 0..100、`operationInterval` 0..40、`airJumpBurstTicks` 10..70、`airJumpRecoverTicks` 6..20、`airJumpRoamMaxDistance` 4..64。

#### 5.3.3 搜索与游走

- **种子沙漠图**：`world.seedBiome` / `world.desertRegion` 以 1.20.1 原版 multi-noise 逻辑由种子离线判定生物群系（不需要区块已加载）；粗网格 BFS 得到连通沙漠区域。种子或 `desertY` 填错会判定为“不在沙漠”并报错。
- **最近优先 + 触及即挖**：每轮先检查地下/坑；只要触及范围内存在合格地表沙就立即进入挖掘。否则扫描 `scanRadius` 内的合格沙并按 8×8 分簇，只按“离玩家最近”选簇（沙更多只在距离相同时作为 tie-break）。
- **接近**：定位到沙柱侧下方地面，不定位沙顶；移动过程中一旦有合格沙进入触及范围立刻停止寻路并开挖。**1 格台阶**：Step 可用时（`useStep=true` 或 Meteor Step 已激活），Baritone 会直接走上 1 格完整方块而不跳，脚本也会跳过约 1 格抬升的主动 Air Jump；更高的沙柱/高台仍可能用 Air Jump 抄近路（≥1.5 格，见 §5.3.8）。
- **游走走/飞（`roamWalkFirst`）**：搜索单元与沙簇接近先做可行走路线判定（绕行 ≤1.6 倍直线、落差 ≤1.5）：
  - **简单路线**：直接走（短距直走，长距 Baritone/traversal，`speed` 生效）。
  - **复杂路线**：`roamWalkFirst=true`（默认）时先由 Baritone/traversal 尝试走通；走不通再改用类似拾取的 Air-Jump 飞行（腾空、在 XZ 平面接近目标、再下落，按 `airJumpRoamMaxDistance` 分步，空中同样按 `speed`）。`roamWalkFirst=false` 时复杂路线直接优先 Air-Jump 飞行。
  - 主动 Air-Jump 爬高（目标更高时）与高沙柱/高台捷径仍作为补充/回退保留；`airJumpRoam=false` 可关闭游走 Air-Jump。
- **合格沙**：列顶为沙的连续沙层，或列顶非沙时向下最多 40 格内找到的、顶部/侧面有露天空气的沙层；孤立悬浮沙石下方不算露天；流体不安全（3×3×3 邻域有流体、沙柱塌落可能释放流体、沙层上方 ≤8 格隔空气有流体）一律不挖。
- **搜索/接近/存沙点/容器走位都没有时间上限**：只有玩家在同一处持续停留约 7 秒（140 tick）时，才做位置修正（头顶/墙角被堵先脱困；否则跳一下并往侧/后方空地挪一格；再不行 Air Jump），每次修正重新计时，最多 2 次；仍几乎不动才报 `Stuck while roaming near (...) ...`。`searchTimeout` 只用于脱困/出口行走与局部容器移动。

#### 5.3.4 挖掘与耐久阈值

- 挖矿时玩家保持静止：先清除脚下所在列之外的可及沙（最高层优先，`mineBatch` 流水线；`mineInterval` 控制每块额外间隔），再挖脚下竖井；下落中的沙实体先不挖，等待其落地。
- **脚下竖井**：每轮至少下降 3 格（或直到非沙/不安全/虚空）；每批最多 3 格连续安全沙自上而下一次挖完（竖直间隔固定 0），然后玩家落一次；到 3 格后若还有同高/更高可及沙会暂停下降先清沙。竖井下方为空气/流体或沙紧邻流体时停止下降。
- **耐久阈值（`minDurability`）**：`minDurability` 是“不再开始挖下一块”的耐久下限：剩余耐久低于它时，脚本不会再开新块，因此实际会停在 `minDurability - 1`；跨过阈值的那一块允许挖完。举例来说，假设把阈值设为 2，那么耐久用到 1 就会停止挖掘。
  - **按最坏情况分批**：为了不必每挖一块就读一次耐久，脚本假设每个方块最多损失 1 点耐久。设当前剩余耐久为 `D`、这一批要挖 `N` 块、阈值为 `M`：当 `D - N >= M - 1` 时（即使每块都掉 1 点，也仍不会低于停止点），整批一次挖完；否则只先挖当前耐久能安全覆盖的 `D - M + 1` 块。这个数不大于 0 时，说明耐久已经到/低于停止点，先切换备用铲；没有备用就报错。
  - 子批之间会等待服务器同步耐久，再读取当前耐久、继续处理剩余方块。Unbreaking 只是概率减少耐久损失，不会让脚本挖过下限；脚本只在子批边界读取耐久，不逐块读取。
  - 到达 `minDurability - 1` 后，下一次挖掘会切到耐久 ≥ `minDurability` 的备用效率 V 铲子；没有备用则报 `Durability threshold reached ...` 并停止，不会空手挖。
  - 宿主在 `mineBatch` 每个方块前也检查“剩余耐久 < `minDurability` 就不再开新块”，并按每调用最坏情况预算限制启动块数；`world.mine` 单块调用同样在开始前与挖掘中复核工具和阈值。
  - 默认 `minDurability=1` 时，停点是 0；也就是说最后一块可能把铲子用坏（随后切换备用或报错）。如果不希望冒这个风险，请把阈值设高一些并准备备用铲。
- **非网络挖矿失败**：某个沙块因服务器拒绝/保护/短暂够不到而未挖完（不是网络故障）时，先重试几次，仍不行则临时跳过该块（约 10 秒后自动重试），继续处理其他沙或下一阶段；不会因此中止脚本。网络断开/取消仍会停止。
- 工具损坏且无备用铲、或所有备用都低于阈值时会报错停止；工具每次损坏/切槽都会重新选择。

#### 5.3.5 掉落物拾取

- 只捡 `collectRadius` 内的**地面**沙掉落物；洞穴、地下、深竖井/深沟、屋檐下等掉落物忽略。
- **能走就走**：掉落物与玩家 y 差 ≤1.5 且可行走地表路线绕行 ≤1.6×直线时，直接走过去（水平 ≤10 格用直走，更远用 Baritone/traversal），不会飞。
- **否则 Air Jump 直线飞行**：巡航到地形/掉落物 y 之上（巡航高度按飞行线及两侧共 9 列地形采样，取 `max(掉落物 y+2, 最高地表+2.5)`；只有接近巡航高度仍被挡才抬升），对准掉落物方块中心后下降；任意高度撞到方块边缘时先停止水平推力并跳跃爬升，末段接近目标时冻结视角以防边缘抖动；无 No Fall 时在落地前做一次 Air Jump 重置摔落距离，有 No Fall（启用 `noFall` 或 Meteor No Fall 已开启）时直接落地。
- 落地后若掉落物仍被沙覆盖：从脚下沿连续沙柱自上而下挖（玩家上方被非重力方块/空气隔开的上段不会挖），挖到非沙/流体不安全时停止；若仍未拾取，尝试附近一格 XZ（走/挖邻格沙移动或再飞）重试，最多 `pickupGiveUpAttempts` 个位置；除非掉落物移动到未尝试过的 xyz 并离开失败位置超过 `pickupGiveUpRadius`，否则放弃该掉落物。
- 按掉落物实体记录尝试状态，同一客户端会话内停用再激活仍保留；只有目标实体被捡起才算成功（顺路捡到其他沙不会误判）。
- 被覆盖的掉落物有时会因原版把物品从沙块中挤出/弹飞而无法通过向下挖取回；脚本会在挖到非沙时停止并尝试邻格/放弃，不会卡死。

#### 5.3.6 容器与转存

- 背包满时：若背包没有沙则报错；否则走到 `depositPos` 附近，对 `depositRadius` 内每个选中容器先走到可交互距离再打开。
- 每个容器用同一 tick 内连续 Shift+Click 填入所有沙堆，等服务器结算后继续，直到容器无法再放沙、背包无沙或连续点击无进展。
- **记住已满容器**：本次运行中确认放不下沙的容器会被记住；后续卸货直接跳过（不走近、不打开），仍计入已满数量；若容器不再属于当前 `depositRadius` 内的选中候选（被拆/超出范围）则遗忘。手动清空已满容器后请重启脚本；记忆只在本次运行有效。
- 只有**所有选中容器**都确认放不下沙且背包仍满时才正常停止；打不开/仍有余量的容器会报错停止，不会假报“全部满”。
- 未选中或超出 `depositRadius` 的容器会记录并跳过。
- **返回存沙点**：前往 `depositPos` 时，若 `speed > 0` 且 Air Jump 游走启用、目标在表面/露天，优先用 **speed + Air Jump** 返回（按 `airJumpRoamMaxDistance` 分步，空中同样按 `speed`，与搜索阶段游走一致）；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone + `speed`；`speed=0` 时仅高处目标主动 Air Jump。
- **满背包卸货是流程中断**：若触发卸货时，触发位置附近仍有未拾取沙掉落物（按 §5.3.5 的 `collectRadius`/地面/洞穴/放弃过滤统计），卸货后会返回原触发位置（同样优先 speed + Air Jump），继续拾取阶段；拾取完成后才开始新一轮搜索。若恢复拾取时再次满背包，会再次卸货并返回。若触发时已无未拾取掉落物，则卸货后直接开始新一轮搜索、不返回。
- **限制**：Air Jump 优先仅用于表面/露天且目标低于玩家不超过 1 格；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone+speed；`collectRadius` 外、已放弃或洞穴内掉落物不计数，因此不会触发返回；返回 `depositPos` 失败会停止脚本；满背包中断后返回触发位置失败仅警告，并在 deposit 区域继续拾取。

#### 5.3.7 Air Jump、Step、洞穴与速度

- **Air Jump**：快速 Burst 循环（默认连续跳 50 tick、停跳恢复 10 tick 以产生下落包重置服务器浮空计数），用于爬高、脱困、游走/接近与拾取；只在向上/卡住时使用，绝不用于向下。
- **Step 与 1 格台阶**：`useStep=true`（默认）且 Meteor Step 未激活时，脚本运行期间借用 Meteor Step（高度 1.0、始终生效、关闭 safe-step；不修改你的 Step 真实设置，停止/失败自动归还）；若 Meteor Step 已激活，则沿用其 `height`/`safe-step` 设置且始终视为启用。Step 会同步 Baritone 的 `assumeStep`/`sprintAscends`，并在真正可步进时清除被强制的 JUMP，因此 Baritone 遇到 1 格完整方块会直接走上去而不跳；脚本也会跳过约 1 格抬升的主动 Air Jump。高沙柱仍用 Air Jump（见 §5.3.8）。
- **洞穴安全**：进入洞穴/地下时移动立即中止并走回最近露天出口或坑沿；找不到出口则报错停止；深沙柱/深竖井/坑底不做下降；掉落物与沙柱筛选会忽略深/洞穴目标。
- **`speed`（格/秒，0=关，1..30）**：作为脚本速度作用于地面游走、接近、存沙点、直走拾取与空中 Air Jump 飞行；挖矿/挖沙柱不受影响。Baritone/traversal 移动可使用完整 `0..30`：用户启用 Meteor `Speed` 时以用户模块为准；用户未启用 Speed 时由 traversal 按脚本速度直接驱动，精确跟随 Baritone 路线。短距直走与 Air-Jump 的 `speed` 自动截到 20。仍建议从保守值开始；极高速度、连续急转或复杂地形可能需要降低 `speed`。严格反作弊服务器可能拉回或拒绝。
- **AutoEat**：保持 `auto-eat` 的 `pause-baritone` 开启（默认开启）。脚本运行期间 AutoEat 开吃会暂停 Baritone 与脚本（包括静止挖矿时），吃完恢复，避免切铲/切食物冲突。

#### 5.3.8 Step 高度与限制

- **`useStep` 判定**：只要 `useStep=true`、脚本已借用 Step，或 Meteor `Step` 模块已激活，步进就视为启用；Meteor Step 已激活时无论 `useStep` 取何值都生效并沿用其设置。
- **Step 高度 >1**：Meteor Step 的 `height` 大于 1 时，客户端确实能一次跨多格（例如高度 2 可一步走上 2 格平台、高度 5 可走上 5 格平台）；但过大的步进会被普通服务器限制或拉回，不能依赖。
- **Baritone 限制**：Baritone 的寻路只规划 1 格上升；脚本的路径规划与步进也只按 1 格处理，高沙柱/高台继续使用 Air Jump。普通服务器也可能限制较大的 step-up；不要把 Step 高度设得远高于 1。
- **不想启用 Step**：设 `useStep=false`；此时若 Meteor Step 未激活则恢复普通跳跃，若 Step 已激活则仍使用 Step。

### 5.4 `string_duper_repair.mcs` — 刷线机修复

- 参数：`pos1`（绊线位置，默认占位 `[0, 64, 0]`）、`pos2`（拉杆位置，默认占位 `[1, 66, 0]`）、`interval`（60 tick）、`waterTimeout`（160，硬超时）、`attachTimeout`（200，硬超时）、`stateTimeout`（20）、`cutSettle`（2）、`moveRange`（2）、`moveTimeout`（300）、`retries`（3）。
- 支持的是**落水式（falling-edge）拉杆刷线机**：拉杆 ON → 活板门打开 → 水路阻断、`pos1` 变干；拉杆 OFF → 活板门关闭 → 水约 10 tick 后到达 `pos1`，冲刷绊线产生额外线。
- 每轮：轮询 `pos1`，若已有绊线则跳过；确保 `pos2` 是拉杆并设为 ON（已 ON 则不动）；等待 `pos1` 无水（`waterTimeout` 硬超时）；放入线并等待 attached（`attachTimeout` 硬超时）；用剪刀剪切并验证 disarmed=true；立即把拉杆切回 OFF 放水；等待绊线被冲走（**此等待无超时**，因为水何时到达取决于机器状态）；冲刷后若出现意外方块则报错，若为水/空气则本轮完成。
- 等待水冲走期间若绊线提前恢复为未剪切状态，会再次剪切。
- 放置方块时 API 会临时潜行，使用拉杆/活板门/容器时临时取消潜行，操作后恢复原状态。
- 任何缺失/类型错误/硬超时/交互失败都会在聊天栏报错并停用脚本；若机器水路被堵或拉杆被外部关闭导致线永远不被冲走，脚本会一直等待，需要手动取消激活。
- 请把 `pos1`/`pos2` 改为你的刷线机位置；不同服务端/版本的绊线机制可能有差异。

---

## 6. 安全与限制

### 6.1 安全

- 脚本在客户端进程内运行，能力等同于客户端模组：**`os.exec` 可执行本机命令，`os.writeFile` 可写文件，`http` 可访问网络，`os.readFile` 可读取文件**。只导入/运行你信任的 `.mcs` 文件。
- `modules.attach` 会真实运行被借用模块的逻辑（如 AutoEat 进食、AutoClicker 点击），可能产生实际游戏操作；请在安全环境使用，并在 overrides 中关闭危险行为。
- 自动化可能因服务端规则、地形、延迟或参数错误导致误挖、误放、物品损失或角色死亡；请先备份世界，在单人/允许自动化的环境验证，并从保守参数开始。
- 请只在允许客户端自动化的服务器/单人世界使用；不要用于违反服务器规则或破坏他人游戏体验的用途。本项目按 GPL-3.0 “按原样”提供，不附带任何担保。

### 6.2 限制与已知取舍

- 只支持脚本根目录单层 `.mcs`；没有递归脚本发现、命名空间、模块对象或条件导入；`async`/`await` 只是标记。
- 合成仅支持工作台配方（2×2/3×3）；不支持熔炼、切石、锻造、交易等。容器仅支持箱子/陷阱箱/木桶/潜影盒/漏斗/发射器/投掷器以及驴/马/羊驼箱；不支持熔炉、酿造台、附魔台等。
- 寻路依赖 Baritone；复杂地形或危险环境可能失败。脚本控制移动时不要同时手动控制。
- **traversal**：路线选择仍由 Baritone 决定（不切角；背包物品会影响规划）；仅在 Speed Vanilla 且关闭 `only-on-ground` 时接管，其他 Speed 模式走后备跟随器；低净空挖穿依赖 Baritone 的 `allowBreak`/`allowPlace` 与合适镐（脚本移动期间这两个设置被临时关闭）；水/PILLAR 让出可能耗费数秒；控制期间 `maxFallHeightNoWater` 临时为 4，生存模式可能摔伤；`GoalNear`/`GoalNearXZ` 不触发合成坑跳跃回退；未对所有地形/服务器验证。
- 脚本不会绕过服务端反作弊、领地保护或权限；`speed`、Air Jump、Step 高步进（高度 >1）、连续 Shift+Click 等可能被严格服务端拒绝或拉回。
- **Step**：Baritone 只规划 1 格上升；Step 高度 >1 仅具备客户端跨多格能力，普通服务器会限制较大 step-up，不要依赖；`useStep=true` 默认会借用 Step，不想脚本启用且 Meteor Step 未开启时设 `useStep=false`；脚本只在约 1 格抬升时抑制主动 Air Jump，≥1.5 格高柱仍用 Air Jump。
- **速度**：脚本 `speed` 对 Baritone/traversal 支持 `0..30`，直走/Air-Jump 截到 20；高速度下的实际通过性取决于地形、转向与服务器；仍建议从保守值开始并在单人环境验证。
- **选择器/搜索**：ID 搜索只按注册表 ID 的 path 做精确/前缀/子串匹配，不做模糊拼写纠错；查询中的冒号一律视为命名空间分隔。只有方块列表、方块设置、方块数据与实体类型选择器支持 ID 搜索，物品/声音等其他选择器仍仅按名称。仅选择器搜索框使用 Minecraft 字体（Notebot、模块搜索与普通设置输入框仍为 Meteor 自定义字体）；占位符透明度若设得过低会被抬到 alpha 150 以保证可读。列表/分组标题与 Meteor 设置项仍为英文；实体图标为实时渲染（只渲染可见行，未做纹理缓存/GPU 基准），玩家为通用 Steve、末影龙较小偏暗、巨人复用僵尸、少数类型使用可见物品回退（画/沙/屏障/草方块/物品框/命名牌）。
- **沙漠采集器**：Air Jump 为直线飞行，不绕障；`walkRoute` 是可行走地表 Dijkstra 近似，不是 Baritone 实际规划；卸货返回优先 Air Jump 仅用于表面/露天且目标低于玩家不超过 1 格，`speed=0` 时仅高处目标主动 Air Jump；未拾取掉落物只统计触发位置 `collectRadius` 内合格且未放弃的掉落物（洞穴/超半径不计）；返回 `depositPos` 失败会停止脚本；满背包中断后返回触发位置失败仅警告并在 deposit 区域继续拾取；长距离或复杂地形下的返回与多次连续中断建议先在安全环境验证。
- `modules.run` 是一次性 tick 执行，仅适合无状态/短动作；持续行为用 `modules.attach`；不要对同一模块同时 attach + run。
- 修改参数不会自动重启正在运行的脚本；重新激活后生效。
- 脚本默认在聊天栏/物品栏/多人暂停菜单/Meteor 界面打开时继续运行；单人暂停菜单会同时暂停集成服务端。脚本与手动操作同一容器/物品栏可能冲突。
- 多键 Bind 要求所有组合键同时按住；左/右修饰键严格区分。
- 停用/出错会取消脚本触发的移动、破坏、速度覆盖与 traversal 控制，但不会把玩家传送回原位；空中停用会保留竖直下落。
- `#stop/#cancel` 会停止全部运行中的脚本（需手动重新激活）；`#pause/#resume` 暂停/恢复全部运行中脚本。
- **日志**：`debug=false` 时脚本详细进度与宿主任务诊断不会出现在客户端日志中；开启 `debug=true` 后日志可能包含世界种子、坐标等敏感信息。`log.warn`/`log.error`、启动/停止、错误与少量状态行始终记录。
- 沙漠采集器只支持主世界 1.20.1 种子沙漠图；种子/`desertY` 错误会直接报错。查找/挖沙只处理露天合格沙；深沙柱、坑底、洞穴内沙与掉落物会被保守忽略。
- 沙漠采集器对 `minDurability` 的停点是 `minDurability - 1`；默认 1 时最后一块可能用坏铲子；没有备用铲达到阈值后会报错停止（不会空手或继续挖低耐久）。
- 被覆盖的掉落物向下挖取并非总能成功（原版会把沙内物品挤出/弹飞）；掉落物卡在不可达缝隙时会在尝试若干位置后放弃。
- 刷线机修复依赖 1.20.1 落水式绊线机制；不同版本/服务端核心可能不同。等待水冲走无超时，机器卡住时需手动停用。
- 未实现脚本签名/加密/沙箱；不要运行来源不明的脚本。当前为 alpha 版本，行为与 API 可能调整；不对使用造成的账号、存档或物品损失负责。

---

## 7. 常见问题

**Q：脚本目录在哪里？为什么我改了 `.mcs` 没生效？**
A：看 Scripts 页顶部 `Folder:`（通常是 `.minecraft/versions/<版本>/meteor-client/scripts/`）。修改主脚本或 `libs/` 后需要点 **Refresh**；运行中的脚本会被重启。

**Q：把原版 Meteor 和这个 jar 一起放会怎样？**
A：两者 mod id 都是 `meteor-client`，会冲突。请只保留 `meteor-client-0.5.4-scripts.jar`。

**Q：为什么沙漠采集器激活就报错“不在沙漠/种子不符”？**
A：需要玩家在沙漠群系、`worldSeed` 正确填写、`desertY` 为 256 或 316、并处于 1.20.1 主世界。种子填错或用了 64 都会判定失败。

**Q：`minDurability` 到底怎么停？会每块读耐久吗？**
A：不会逐块读。`minDurability` 是“不再开始挖下一块”的耐久下限：剩余耐久低于它时脚本不再开新块，因此会停在 `minDurability - 1`（跨过阈值的那一块会挖完）。举个例子，假设把阈值设为 2，那么耐久用到 1 就会停止挖掘。为了避免每块都读耐久，脚本按最坏情况分批，并在子批之间等待服务器同步后再读取耐久；分批公式、备用铲切换与默认值的完整说明见 §5.3.4。

**Q：为什么明明显存很多沙，脚本还停在“没有备用铲”？**
A：到阈值后只会选择耐久 ≥ `minDurability` 的效率 V 钻石/下界合金铲；没有符合条件的备用就会报错，这是为了避免继续使用过低耐久的铲子。请准备备用铲或降低 `minDurability`。

**Q：为什么有沙掉落物不捡？**
A：洞穴/地下/深竖井/深沟/屋檐下的掉落物会被忽略；距离超过 `collectRadius` 的也不捡。卡在不可达缝隙的掉落物会在尝试 `pickupGiveUpAttempts` 个位置后放弃。

**Q：为什么挖矿时会停一下或跳过某块沙？**
A：可能是沙正在下落（等待落地）、紧邻流体（安全跳过）、或其他沙块遮挡。若某个沙块因服务端拒绝/保护未挖完，脚本会重试几次后临时跳过（约 10 秒后重试），不会中止整个脚本。

**Q：AutoEat 和脚本会抢物品栏/铲子吗？**
A：保持 AutoEat 的 `pause-baritone` 开启（默认），AutoEat 进食时会暂停 Baritone 与脚本（包括静止挖矿时），吃完恢复；脚本也会等待物品使用结束再切铲，避免切槽冲突。

**Q：为什么 `debug=false` 时日志里看不到脚本的挖矿阶段/选铲/拾取进度？**
A：默认 `debug=false` 只记录 `log.warn`/`log.error`、启动/参数检查与运行时错误（除日志外，游戏中仍在聊天栏显示）、脚本模块 `Started`/`Stopped` 行，以及少量状态行（Baritone 暂停/恢复、`Baritone #stop`、脚本目录）；脚本 `log.info`/`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度、Direct walk、挖掘阶段、选铲等）只有在 `debug=true` 时才写入。把对应脚本的 `debug` 设为 `true` 后重新激活即可看到详细日志；未声明 `debug` 参数的脚本只产生警告/错误与生命周期日志。分享日志前请先脱敏（可能含种子/坐标）。

**Q：搜索框怎么按 ID 找方块/实体？中文能显示吗？**
A：方块列表、方块设置、方块数据与实体类型选择器的搜索框同时匹配当前语言名称与注册表 ID 的 **path**：ID 搜索忽略所有命名空间，`stone`、`oak_planks`、`oak planks`、`minecraft:stone` 均等价，`create:zinc` 等价于 `zinc`；`minec` 只匹配矿车类 path（`minecart`），不会匹配全部 `minecraft:*`。不区分大小写，空格按 `_` 处理；ID 匹配按精确 > 前缀 > 子串排序并排在仅名称匹配之前。物品/声音等其他选择器只按名称搜索。搜索框使用 Minecraft 自带字体，英文与中文查询（如 `石头`、`僵尸`）及占位符在框内均可见；Notebot、模块搜索与普通设置输入框使用 Meteor 字体；列表/分组标题为英文。详见 §2.6。

**Q：deposit 阶段为什么有时飞回 depositPos？去卸货后发现还有掉落物会怎样？**
A：返回 `depositPos` 和满背包中断后返回触发位置都优先 speed + Air Jump（与搜索阶段游走一致）：只要 `speed > 0`、Air Jump 游走启用且目标在表面/露天，就先按 `airJumpRoamMaxDistance` 分步用 Air Jump + speed 返回；目标被遮挡、在地下、低于玩家 >1 格或 Air Jump 失败时回退 Baritone + speed；`speed=0` 时仅高处目标主动 Air Jump。满背包触发卸货时，若触发位置附近仍有未拾取沙掉落物（按拾取规则统计），卸货后会先返回原触发位置继续拾取，完成后再开始新一轮搜索；若触发时掉落物已全部拾取，则卸货后直接开始新一轮搜索、不返回；恢复拾取时再次满背包会再次卸货并返回。详见 §5.3.6。

**Q：高速移动（traversal）什么时候生效？为什么 Speed 用 Strafe 时不走 traversal？**
A：traversal 主引擎在 Speed 模块为 **Vanilla** 且关闭 `only-on-ground` 时接管；用户未启用 Speed 而脚本传 `speed` 时也由它直接驱动。Strafe 或其他 Speed 模式会使用后备的速度感知顺序跟随器；用户 Speed 模块始终优先。脚本 `moveTo`/`moveToXZ` 使用 `GoalNear`/`GoalNearXZ`，不会触发仅针对方块目标的合成坑跳跃回退。详见 §4。

**Q：`roamWalkFirst` 是什么？复杂路线怎么走？**
A：搜索单元与沙簇接近先判断可行走路线：绕行 ≤1.6 倍直线且落差 ≤1.5 的简单路线直接走（短距直走、长距 Baritone/traversal）；复杂路线在 `roamWalkFirst=true`（默认）时先由 Baritone/traversal 尝试走通，失败再用 Air-Jump 飞行；设为 `false` 时复杂路线直接优先 Air-Jump 飞行。主动 Air-Jump 爬高与高沙柱捷径仍作为补充/回退保留。

**Q：高速移动会不会摔伤？**
A：traversal 控制期间会临时把 Baritone 的 `maxFallHeightNoWater` 设为 4 并在退出时恢复，因此约 4 格以内的落差可能不会寻找落水点；跳跃/下落仍为原版物理，生存模式下可能受到摔落伤害。建议关闭摔落伤害或准备防护后再验证，并避免从高处直接开始路线。

**Q：Step 能一次跨过很高的柱子吗？`useStep` 什么时候生效？**
A：不能。Meteor Step 的 `height` 大于 1 时客户端可一次跨多格，但过大的步进会被普通服务器限制或拉回，且 Baritone 寻路只规划 1 格上升。`useStep` 默认 `true`，Meteor Step 已激活时无论开关都生效并沿用其设置；否则 `useStep=true` 时脚本运行期间借用 Step（高度 1.0），`useStep=false` 且 Step 未激活才禁用。脚本在约 1 格抬升时跳过主动 Air Jump，高沙柱仍用 Air Jump。详见 §5.3.8。

**Q：卡在角落里一直动不了怎么办？**
A：正常游走没有时间上限；脚本会在同一处停留约 7 秒时尝试脱困/侧移/Air Jump，最多 2 次修正，仍不动会报 `Stuck while roaming ...` 并停止。可手动挪开或调整地形后重新激活。

**Q：可以用在哪些服务器？**
A：只在你被允许使用客户端自动化的单人世界或服务器使用。自动挖沙、自动存取、自动刷线机等行为可能违反服务器规则；严格反作弊可能拉回速度/Air Jump/快速点击。使用风险自负。

**Q：刷线机脚本一直卡在等水？**
A：等待线被冲走没有超时；如果水路被堵、拉杆被外部关闭或机器结构不对，会一直等。请检查 `pos1`/`pos2` 与机器状态，必要时手动取消激活。`waterTimeout`/`attachTimeout` 只约束“排干水”和“放线附着”这两步。

**Q：如何排查 traversal 行为？**
A：可在启动参数中加入 `-Dtraversal.debug=true`（或环境变量 `TRAVERSAL_DEBUG=1`）输出遥测；`-Dtraversal.debug.file=<path>` 可指定文件，默认写入 Meteor 目录下的 `traversal-telemetry.jsonl`。遥测可能含坐标等敏感信息，分享前请脱敏，排查后关闭。

---

## 8. 相关文档

- [README.md](../README.md)：项目简介、安装、快速开始、构建与发布（英文）
- [README_CN.md](../README_CN.md)：README 中文版
- [SCRIPT_API.md](SCRIPT_API.md)：宿主 API 完整参考
- [ARCHITECTURE.md](ARCHITECTURE.md)：代码结构与运行架构
- [BUILDING.md](BUILDING.md)：从源码构建与发布流程
- [CHANGELOG.md](../CHANGELOG.md)、[NOTICE.md](../NOTICE.md)、[LICENSE](../LICENSE)
