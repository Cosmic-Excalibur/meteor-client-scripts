# Meteor Client Scripts 用户指南

> 适用版本：项目 `v0.2.1-alpha` · 基础版本 Meteor Client 0.5.4 · Minecraft 1.20.1 / Fabric
>
> 作者：Astrageldon114 · 许可：GPL-3.0

本指南介绍 MCScript 脚本系统的安装与界面、脚本语言与运行模型、随仓库 `scripts/` 与发布脚本包分发的 4 个脚本及其参数与行为，以及使用限制与常见问题。宿主 API 的完整方法列表见 [SCRIPT_API.md](SCRIPT_API.md)。

---

## 1. 安装与脚本目录

### 1.1 安装

1. 备份并**移除** `.minecraft/mods/` 中的原版 `meteor-client-0.5.4.jar`。
2. 将发布包中的 `meteor-client-0.5.4-scripts.jar` 放入 `.minecraft/mods/`。
   - **不要同时保留**原版 `meteor-client-0.5.4.jar` 与本 jar：两者 mod id 都是 `meteor-client`，会冲突。
3. 保持 Fabric 环境匹配：Minecraft 1.20.1、Fabric Loader、Fabric API（版本见 README 的“环境要求”）；Baritone 已内嵌在 jar 中。
4. 启动游戏并进入世界。客户端只在脚本目录不存在时创建该目录（空），**不会**自动安装脚本或 `libs/`，也不会改写已有文件；随后把脚本包中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录，在 Scripts 页点击 **Refresh** → 勾选 → **Import Selected**（见 §1.2）。从旧版本升级时直接替换 jar 即可保留配置与已有脚本；`desert_sand_collector.mcs` 需手动替换为 3.2 后 Refresh（见 §1.2）。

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
- **jar 与脚本分离**：jar 内不含任何 `.mcs` 或 `assets/meteor-client/scripts/`；启动只在脚本目录不存在时创建该目录（空），不会自动安装脚本、不创建 `libs/`、不改写已有文件。已有脚本目录、`scripts.nbt` 中的导入记录与参数设置在升级后保留。
- **首次使用**：把发布脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录（保留 `libs/` 结构），再在 Scripts 页点击 **Refresh** → 勾选 → **Import Selected**；首次打开 Available (0) / Imported (0) 属正常。
- **只扫描这一层**的 `.mcs` 文件，不递归子目录；`libs/` 下的库不会出现在脚本列表里。
- 共享库放在 `scripts/libs/`，由脚本用顶层 `import "libs/common.mcs";` 引入；`loot_collector.mcs` 与 `string_duper_repair.mcs` 依赖 `libs/common.mcs`，复制脚本包时请保留 `scripts/libs/`。
- **升级脚本**：用发布脚本包（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）替换脚本目录里的旧文件后点 **Refresh**；已导入脚本的参数设置会保留，30 个参数无新增；其他脚本仍为 1.0，`libs/common.mcs` 未变，无需替换。
- 修改主脚本或 `libs/` 下的库后，在 **Scripts** 页面点击 **Refresh** 重新加载；运行中的脚本会被重启。

---

## 2. 界面与操作

### 2.1 Scripts 页面

点击 Meteor 菜单栏的 **Scripts** 打开脚本管理页：

- 顶部显示当前 `Folder:`（脚本目录），以及 `Refresh`、`Select All`、`Clear`、`Import Selected`。
- **空目录/首次使用**：Available (0) 与 Imported (0) 属正常；按 §1.2 把脚本包复制到 `Folder:` 指向的目录后点击 **Refresh**。页面会提示 “Copy .mcs files from the scripts package into this folder, then Refresh.”（脚本随包分发，不在 jar 内）。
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
.settings "script:desert_sand_collector" useStep false
.toggle "script:desert_sand_collector"
```

> `worldSeed` 是字符串（请加引号）；`depositPos` 等坐标参数建议直接使用设置页的 `Click` / `Set Here` 按钮设置。修改参数不会自动重启正在运行的脚本；重新激活后生效（或由脚本自行读取 `params`）。
>
> `useStep` 的语义、Step 高度上限与 1 格台阶行为见 §4.3.8；方块/实体选择器的字体、图标与搜索见 §2.6。

### 2.4 Baritone 控制（所有脚本生效）

脚本的移动基于 Baritone。在聊天栏输入 Baritone 命令时，**所有正在运行的脚本**都会响应：

| 命令（别名） | 效果 |
|---|---|
| `#stop` / `#cancel`（`#c`） | 停止全部运行中的脚本：清理移动与破坏、停用脚本模块 |
| `#pause`（`#p`、`#paws`） | 暂停全部运行中的脚本：脚本线程冻结、Baritone 路径暂停，移动/挖掘/Air Jump 等超时不计入暂停时间 |
| `#resume`（`#r`、`#unpause`、`#unpaws`） | 恢复被暂停的脚本与 Baritone 路径，超时从暂停处继续 |

- 暂停状态通过每 tick 轮询 Baritone 的暂停状态同步；因此 AutoEat / AutoGap 的 `pause-baritone`、宏、chatControl 等任何来源的 Baritone 暂停也会暂停脚本。
- 暂停期间 `sleep`、客户端调用、`world.mine`/`mineBatch`、`airJumpTo` 与 Baritone 移动都冻结；`#stop`/`#cancel` 随时可停止被暂停的脚本。
- 脚本运行到 `main()` 结束、出错、玩家死亡、断线或手动停用时自动清理本次脚本触发的移动/破坏/速度覆盖，并解除借用模块。
- 有脚本运行时，AutoEat 进食会暂停 Baritone 与脚本并在吃完后恢复；脚本会等待物品使用结束再切铲，避免切槽冲突。

### 2.5 多键 Bind

- 一条 Bind 是**任意按键组合**：所有组成键同时按住时触发（顺序无关，额外按键忽略）；例如 `M+C`、`Left Control+Left Shift+1`。
- 左/右 Ctrl、Alt、Shift、Super 严格区分（`Left Control` ≠ `Right Control`）。
- 支持 `Toggle on bind release`（松开组合键时切换）与 Chat Feedback。
- 每条绑定单独一行，可添加/清除/重置。

### 2.6 方块与实体选择器（字体、图标与搜索）

方块设置选择器、方块数据选择器、方块列表选择器（如 `containerBlocks`）与实体类型选择器已改进：

- **名称字体**：方块与实体名称改用 Minecraft 自带字体渲染，中文等翻译名称可正常显示（不再因 Meteor 自定义字体缺字而空白）。列表/分组标题（如 `Select entities`、`Animals`）与 Meteor 设置项仍为英文文案。
- **实体图标**：实体选择器每行显示**真实实体模型图标**，不使用刷怪蛋：玩家为通用 Steve 模型；巨人复用僵尸模型；`PAINTING`、`FALLING_BLOCK`、`MARKER`、`INTERACTION` 与三类 display 实体使用可见物品回退（画、沙、屏障、草方块、物品展示框、命名牌；创建失败时为屏障）。图标按 32×32 单元格缩放并裁剪到本格，只渲染可见行，不会遮挡相邻行。
- **搜索框**：仍为原有搜索框（没有新增输入框），占位提示 `Search name or ID`；**搜索框本身也改用 Minecraft 自带字体**（文本、占位符、选区与光标），英文及 `石头`、`僵尸` 等中文查询和占位符在框内均可见；占位符透明度有可读下限（alpha 150）。搜索同时匹配**当前语言名称与注册表 ID 的 path**：ID 搜索**忽略所有命名空间**（`minecraft:` 及其他命名空间均不参与匹配，查询里的命名空间也会被去掉），例如 `minecraft:stone` 等价于 `stone`、`create:zinc` 等价于 `zinc`；`minec` 只匹配 `minecart` 类 path，不会再匹配全部 `minecraft:*`。不区分大小写，空格视为下划线（`oak planks` ≡ `oak_planks`）；ID 匹配按精确 > 前缀 > 子串排序并排在仅名称匹配之前；名称搜索保留原有行为。
- **适用范围**：方块列表选择器（含 `containerBlocks` 等 LeftRight 类选择器）、方块设置选择器、方块数据选择器与实体类型选择器的搜索框；物品/声音等其他选择器仍只按名称搜索；Notebot、模块搜索与普通设置输入框仍用 Meteor 自定义字体。
- **已知限制**：ID 匹配只按 path 做精确/前缀/子串匹配，不做拼写模糊纠错；查询中的冒号一律视为命名空间分隔（如 `zinc:ore` 按 `ore` 匹配）。实体图标为实时渲染（未做纹理缓存），末影龙图标较小偏暗；图标只在可见行渲染，未做大范围 GPU 性能基准。列表/分组标题仍为英文。

---

## 3. 脚本语言与运行模型

### 3.1 元数据与参数

脚本文件是 UTF-8 文本，通常以注释和可选的 `script` 元数据块开头：

```text
script "My Script" {
    description: "一句话简介，显示在模块设置页顶部。";
    details: "可选的长描述，纯文本，用 \n\n 分段；显示在 What does it do? 页面。";
    author: "Astrageldon114";
    version: "1.0";
}

param interval: int = 20 "轮询间隔（tick）。" range 5..200;
param target: blockPos = [0, 64, 0] "目标位置。";
```

- `description` 是简短摘要；`details` 可选，纯文本、不用 Markdown。
- `param` 支持类型：`int`、`double`、`bool`、`string`、`item`、`itemList`、`blockPos`、`blockList`、`stringList`；可带描述与 `range`。运行期通过 `params.<name>` 读取/写入（写入会校验并持久化到 Meteor 设置）。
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
- 脚本结束、`fail`、出错、死亡、断线或手动停用时，会自动取消当前移动/挖掘/速度覆盖，并解除借用模块；脚本打开过的容器/合成界面会自动关闭。

### 3.4 错误处理

- 未捕获的错误、`fail(msg)`、`assert` 失败会在聊天栏显示 `[Meteor] [脚本名] 错误消息 + 调用栈`，模块自动取消激活，不会让客户端崩溃；错误同时**始终写入客户端日志**（即使 `debug=false`）。
- 错误可由 `try/catch` 捕获（`catch (e)` 中 `e` 为消息字符串）；`finally` 总会执行。
- 取消（手动停用、`self.disable()`、死亡、断线）不会被 `try/catch` 捕获。
- 常见错误：`Block at X, Y, Z is out of reach (move closer)`、`Chunk at ... is not loaded`、`Refusing to mine ...: removing it could release an adjacent fluid.`、工具/模块/容器相关错误等。

### 3.5 日志与调试

- 详细诊断日志由脚本的 `debug` 参数（若脚本声明）控制，默认 `false`：`log.info`、`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度禁用/恢复、Direct walk、挖掘阶段、选铲等）**不会**写入客户端日志。
- 无论 `debug` 是否开启，以下内容仍会记录：`log.warn`、`log.error`；启动/参数校验错误与运行时 `fail()`/未捕获错误（除日志外，游戏中仍在聊天栏显示）；脚本模块 `[Script: <标题>] Started (<文件> v<版本>).` / `Stopped (...)` 行（带时间戳）；少量状态行（Baritone 暂停/恢复、Baritone `#stop`、脚本目录）。
- 将 `debug` 设为 `true` 可恢复详细脚本与宿主日志；未声明 `debug` 参数的脚本只产生警告/错误与生命周期日志。
- `chat.*` 消息不受 `debug` 影响，游戏中仍会显示在聊天栏；需要向玩家展示的结果（如“已存入 N 个沙”）应使用 `chat.*`，`log.info` 仅作为调试日志。开启 `debug=true` 后日志可能包含世界种子、坐标等敏感信息，分享前请先脱敏。

---

## 4. 附带脚本

4 个附带脚本的作者均为 **Astrageldon114**。脚本随仓库 `scripts/` 与发布脚本包分发，jar 内不含脚本；首次使用需复制到脚本目录后 Refresh → Import Selected（见 §1）。

### 4.1 `demo_module_borrow.mcs` — 模块借用示例

- 参数：`eatHealth`（15.0）、`eatHunger`（16）、`clickDelay`（4）、`duration`（100 tick）。
- 借用 `auto-eat`（阈值模式 any，关闭 pause-auras/baritone）与 `auto-clicker`（左键 press，delay=`clickDelay`，右键 disabled），等待 `duration` tick 后 `detachAll()`。
- 借用期间不改变两个模块的真实激活状态与设置；结束后校验并报告状态未变。
- 需要 AutoEat/AutoClicker 满足触发条件才能观察到实际效果；不满足时脚本仍正常运行并保持状态不变。

### 4.2 `loot_collector.mcs` — 搜刮物品

- 参数：`pos1`（箱子位置，默认占位 `[0, 64, 0]`）、`pos2`（驴搜索参考点，默认占位 `[4, 64, 0]`）、`item`（目标物品，默认 `minecraft:string`）、`moveRange`（2）、`moveTimeout`（600）、`donkeyRadius`（8）、`retries`（3）。
- 流程：移动到 `pos1` → 检查方块为箱子/陷阱箱/木桶 → 打开并取出全部目标物品 → 若箱子没有目标物品，移动到 `pos2`，找最近存活且带箱的驴/骡/羊驼并打开其物品栏取物。
- 每次取物都校验数量；背包空间不足、容器打不开、没有带箱驴、目标物品不存在、移动/打开重试耗尽等都会在聊天栏报错并停止。
- 需要在设置页把 `pos1` / `pos2` 改为你自己的箱子与驴所在位置。

### 4.3 `desert_sand_collector.mcs` — 沙漠沙子采集器（3.2）

在沙漠中用**效率 V 的钻石铲或下界合金铲**自动收集地表沙并存入容器。激活前必须满足：玩家在沙漠群系、种子沙漠图与当前高度一致、背包中有满足 `minDurability` 的效率 V 铲子且未被占用/死亡。3.2 在 v3.1 的 `useStep`（与 Baritone 步进协同）、速度感知的 Baritone 边缘限速与 `debug` 日志门控基础上，更新了卸货返回与满背包中断续拾行为（见 §4.3.6）。

#### 4.3.1 首次使用前的配置

1. 准备一个 1.20.1 主世界沙漠（只处理主世界地表沙，不处理洞穴/地下沙）。
2. 在设置页填入：
   - `worldSeed`：你的世界种子（十进制 64 位字符串）。客户端拿不到服务端原始种子，必须手动填写；默认值 `0` 是占位符。
   - `desertY`：1.20.1 用 `256` 或 `316`，**不要用 64**。
   - `depositPos`：存储区坐标（默认 `[0, 64, 0]` 是占位符；用 `Click`/`Set Here` 或手动填写）。
   - `containerBlocks`：默认为箱子、陷阱箱、木桶与全部 17 种潜影盒；需要时可在方块选择器中加入漏斗、发射器、投掷器。
3. 在 `depositRadius` 范围内放好容器；建议准备至少一把备用效率 V 铲子。
4. 推荐开启 Meteor 的 `AutoEat` 并保持其 `pause-baritone` 开启（避免进食时切槽冲突）；`NoFall` 可选。
5. 步进：默认 `useStep=true`，脚本运行期间借用 Meteor Step（高度 1.0）以便 Baritone 直接走上 1 格完整方块；Meteor Step 已激活时沿用其设置并始终生效。不想脚本启用 Step 时设 `useStep=false`（Step 已激活时仍会生效）；不要把 Step 高度当成爬柱手段，详见 §4.3.8。

#### 4.3.2 参数（30 个，v3.2 无新增）

| 分组 | 参数与默认值 | 说明 |
|---|---|---|
| 种子/区域 | `worldSeed`（`"0"`，占位符）、`desertY`（256）、`connectDistance`（64）、`regionCellSize`（32）、`maxRegionCells`（4000） | 种子沙漠图与连通区域；`desertY` 用 256/316；`connectDistance` 合并相邻沙漠格；`regionCellSize`/`maxRegionCells` 控制粗网格与 BFS 上限 |
| 采掘/拾取 | `reachLimit`（6.0）、`minDurability`（1）、`scanRadius`（64）、`collectRadius`（24）、`searchTimeout`（1200）、`pickupGiveUpAttempts`（3）、`pickupGiveUpRadius`（1.5） | `reachLimit` 为玩家侧触及上限（实际取 `min(6.0, reachLimit)`）；`minDurability` 为耐久阈值（见 §4.3.4）；`scanRadius`/`collectRadius` 控制搜索与拾取范围；`searchTimeout` 仅用于脱困/局部移动，正常游走无超时；`pickupGiveUpAttempts`/`pickupGiveUpRadius` 控制掉落物放弃与重试 |
| 容器 | `depositPos`（`[0, 64, 0]`，占位符）、`depositRadius`（8）、`containerBlocks`（20 种默认容器） | `depositPos` 为存放入口；`depositRadius` 内选中容器都会被填满；`containerBlocks` 是 Meteor 方块选择器，默认 20 种（箱/陷阱箱/木桶+全部潜影盒），可加漏斗/发射器/投掷器 |
| 缓存 | `persistCache`（true）、`cacheLifetime`（5） | 每个连通沙漠区域记录已检查格；每次激活生命周期 +1，达到 `cacheLifetime` 清除；`persistCache=false` 时仅用内存缓存 |
| 节奏 | `mineInterval`（0）、`pickupInterval`（0）、`stageInterval`（0）、`operationInterval`（0） | 额外间隔 tick，默认 0（最快）；竖直挖沙固定 0；`mineInterval` 只作用于水平清沙批次；`operationInterval` 作用于移动/开箱/存入等操作之间 |
| Air Jump/速度 | `useAirJump`（true）、`airJumpBurstTicks`（50）、`airJumpRecoverTicks`（10）、`airJumpRoam`（true）、`airJumpRoamMaxDistance`（24）、`noFall`（false）、`speed`（0.0） | `useAirJump` 控制 Air Jump 及智能拾取；`airJumpBurstTicks`/`airJumpRecoverTicks` 为 Burst 循环（50/10，位于服务器浮空踢出阈值之下）；`airJumpRoam`/`airJumpRoamMaxDistance` 控制游走高台/高沙柱抄近路；`noFall` 在拾取时临时启用 No Fall；`speed` 为可选移速（格/秒，0=关，1..20，作用于地面与空中游走/飞行；Baritone 边缘/转向会提前限速，见 §4.3.7） |
| 步进 | `useStep`（true） | 启用 1 格完整方块步进；Meteor Step 已激活时始终生效并沿用其设置；`useStep=false` 且 Step 未激活时禁用；详见 §4.3.8 |
| 调试 | `debug`（false） | 写入详细诊断日志（脚本 `log.info` 与宿主任务日志）；为 false 时只记录警告/错误、启动/停止与少量状态行（见 §3.5） |

#### 4.3.3 搜索与游走

- **种子沙漠图**：`world.seedBiome` / `world.desertRegion` 以 1.20.1 原版 multi-noise 逻辑由种子离线判定生物群系（不需要区块已加载）；粗网格 BFS 得到连通沙漠区域。种子或 `desertY` 填错会判定为“不在沙漠”并报错。
- **最近优先 + 触及即挖**：每轮先检查地下/坑；只要触及范围内存在合格地表沙就立即进入挖掘。否则扫描 `scanRadius` 内的合格沙并按 8×8 分簇，只按“离玩家最近”选簇（沙更多只在距离相同时作为 tie-break）。
- **接近**：定位到沙柱侧下方地面，不定位沙顶；移动过程中一旦有合格沙进入触及范围立刻停止寻路并开挖。目标地面更高/Baritone 卡住时可用 Air Jump 抄近路或兜底。**1 格台阶**：Step 可用时（`useStep=true` 或 Meteor Step 已激活），Baritone 会直接走上 1 格完整方块而不跳，脚本也会跳过约 1 格抬升的主动 Air Jump；更高的沙柱/高台仍可能用 Air Jump 抄近路（≥1.5 格，见 §4.3.8）。
- **合格沙**：列顶为沙的连续沙层，或列顶非沙时向下最多 40 格内找到的、顶部/侧面有露天空气的沙层；孤立悬浮沙石下方不算露天；流体不安全（3×3×3 邻域有流体、沙柱塌落可能释放流体、沙层上方 ≤8 格隔空气有流体）一律不挖。
- **搜索/接近/存沙点/容器走位都没有时间上限**：只有玩家在同一处持续停留约 7 秒（140 tick）时，才做位置修正（头顶/墙角被堵先脱困；否则跳一下并往侧/后方空地挪一格；再不行 Air Jump），每次修正重新计时，最多 2 次；仍几乎不动才报 `Stuck while roaming near (...) ...`。`searchTimeout` 只用于脱困/出口行走与局部容器移动。

#### 4.3.4 挖掘与耐久阈值

- 挖矿时玩家保持静止：先清除脚下所在列之外的可及沙（最高层优先，`mineBatch` 流水线；`mineInterval` 控制每块额外间隔），再挖脚下竖井；下落中的沙实体先不挖，等待其落地。
- **脚下竖井**：每轮至少下降 3 格（或直到非沙/不安全/虚空）；每批最多 3 格连续安全沙自上而下一次挖完（竖直间隔固定 0），然后玩家落一次；到 3 格后若还有同高/更高可及沙会暂停下降先清沙。竖井下方为空气/流体或沙紧邻流体时停止下降。
- **耐久阈值（`minDurability`）**：挖掘**停在刚好低于阈值**，即 `minDurability - 1`（例如阈值 1130 → 1129），不会更低；允许跨过阈值的那一块。
  - 每次挖矿调用前只读**一次**当前主手铲子耐久，按最坏情况计算安全块数：`安全块数 = 当前耐久 - (minDurability - 1)`。即使每一块都掉 1 点耐久，最多也只会到 `minDurability - 1`。
  - 整批 ≤ 安全块数 → 整批全挖；否则只挖这个安全块，下一轮**再读一次**耐久，继续用同一把铲，直到实际耐久降到 `minDurability - 1`。
  - Unbreaking 是概率掉耐久（每块 1/(等级+1)），脚本不按期望值一次性放大预算，而是通过重复安全分块自动计入（期望总块数 = `(当前耐久 - (minDurability - 1)) × (Unbreaking + 1)`）；耐久只在每个安全分块边界读一次，**不会每块读**。
  - 到达 `minDurability - 1` 后，下一次挖掘会切到耐久 ≥ `minDurability` 的备用效率 V 铲子；没有备用则报 `Durability threshold reached ...` 并停止，不会空手挖。
  - 宿主在每个方块前也检查“剩余耐久 < `minDurability` 就不再开新块”，作为第二道防线。
  - 注意：默认 `minDurability=1` 时“刚好低于阈值”是 0，跨阈值那一下可能把铲子用坏（随后切备用或报错）；需要保护铲子时把阈值设高一些并准备备用。
- **非网络挖矿失败**：某个沙块因服务器拒绝/保护/短暂够不到而未挖完（不是网络故障）时，先重试几次，仍不行则临时跳过该块（约 10 秒后自动重试），继续处理其他沙或下一阶段；不会因此中止脚本。网络断开/取消仍会停止。
- 工具损坏且无备用铲、或所有备用都低于阈值时会报错停止；工具每次损坏/切槽都会重新选择。

#### 4.3.5 掉落物拾取

- 只捡 `collectRadius` 内的**地面**沙掉落物；洞穴、地下、深竖井/深沟、屋檐下等掉落物忽略。
- **能走就走**：掉落物与玩家 y 差 ≤1.5 且可行走地表路线绕行 ≤1.6×直线时，直接走过去（水平 ≤10 格用直走，更远用 Baritone），不会飞。
- **否则 Air Jump 直线飞行**：巡航到地形/掉落物 y 之上（只有接近巡航高度仍被挡才抬升），对准掉落物方块中心后下降；无 No Fall 时在落地前做一次 Air Jump 重置摔落距离，有 No Fall（启用 `noFall` 或 Meteor No Fall 已开启）时直接落地。
- 落地后若掉落物仍被沙覆盖：从脚下沿连续沙柱自上而下挖（玩家上方被非重力方块/空气隔开的上段不会挖），挖到非沙/流体不安全时停止；若仍未拾取，尝试附近一格 XZ（走/挖邻格沙移动或再飞）重试，最多 `pickupGiveUpAttempts` 个位置；除非掉落物移动到未尝试过的 xyz 并离开失败位置超过 `pickupGiveUpRadius`，否则放弃该掉落物。
- 按掉落物实体记录尝试状态，同一客户端会话内停用再激活仍保留；只有目标实体被捡起才算成功（顺路捡到其他沙不会误判）。
- 被覆盖的掉落物有时会因原版把物品从沙块中挤出/弹飞而无法通过向下挖取回；脚本会在挖到非沙时停止并尝试邻格/放弃，不会卡死。

#### 4.3.6 容器与转存

- 背包满时：若背包没有沙则报错；否则走到 `depositPos` 附近，对 `depositRadius` 内每个选中容器先走到可交互距离再打开。
- 每个容器用同一 tick 内连续 Shift+Click 填入所有沙堆，等服务器结算后继续，直到容器无法再放沙、背包无沙或连续点击无进展。
- 只有**所有选中容器**都确认放不下沙且背包仍满时才正常停止；打不开/仍有余量的容器会报错停止，不会假报“全部满”。
- 未选中或超出 `depositRadius` 的容器会记录并跳过。
- **返回存沙点（v3.2）**：前往 `depositPos` 时，若 `speed > 0` 且 Air Jump 游走启用、目标在表面/露天，优先用 **speed + Air Jump** 返回（按 `airJumpRoamMaxDistance` 分步，空中同样按 `speed`，与搜索阶段游走一致）；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone + `speed`；`speed=0` 时仅高处目标主动 Air Jump。日志：`Return (deposit point): prioritizing speed + Air Jump...`、`Air Jump roam (deposit point)`。
- **满背包卸货是流程中断（v3.2）**：若触发卸货时，触发位置附近仍有未拾取沙掉落物（按 §4.3.5 的 `collectRadius`/地面/洞穴/放弃过滤统计），卸货后会返回原触发位置（同样优先 speed + Air Jump），继续拾取阶段；拾取完成后才开始新一轮搜索。若恢复拾取时再次满背包，会再次卸货并返回。若触发时已无未拾取掉落物，则卸货后直接开始新一轮搜索、不返回。日志：`Deposit: interrupting current stage ...; unpicked sand drops=N.`、`returning to (...) to continue pickup` 或 `no unpicked sand drops remain ... starting a new search without returning.`。
- **限制**：Air Jump 优先仅用于表面/露天且目标低于玩家不超过 1 格；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone+speed；`collectRadius` 外、已放弃或洞穴内掉落物不计数，因此不会触发返回；返回失败时脚本警告并在 deposit 区域继续拾取（不会停止脚本）。

#### 4.3.7 Air Jump、Step、洞穴与速度

- **Air Jump**：快速 Burst 循环（默认连续跳 50 tick、停跳恢复 10 tick 以产生下落包重置服务器浮空计数），用于爬高、脱困、游走/接近与拾取；只在向上/卡住时使用，绝不用于向下。
- **Step 与 1 格台阶**：`useStep=true`（默认）且 Meteor Step 未激活时，脚本运行期间借用 Meteor Step（高度 1.0、始终生效、关闭 safe-step；不修改你的 Step 真实设置，停止/失败自动归还）；若 Meteor Step 已激活，则沿用其 `height`/`safe-step` 设置且始终视为启用。Step 会同步 Baritone 的 `assumeStep`/`sprintAscends`，并在真正可步进时清除被强制的 JUMP，因此 Baritone 遇到 1 格完整方块会直接走上去而不跳；脚本也会跳过约 1 格抬升的主动 Air Jump。高沙柱仍用 Air Jump（见 §4.3.8）。
- **洞穴安全**：进入洞穴/地下时移动立即中止并走回最近露天出口或坑沿；找不到出口则报错停止；深沙柱/深竖井/坑底不做下降；掉落物与沙柱筛选会忽略深/洞穴目标。
- **`speed`（格/秒，0=关，1..20）**：按 Meteor Speed Vanilla 风格的水平速度覆盖，作用于地面游走/接近/存沙点/直走拾取与空中 Air Jump 飞行；挖矿/挖沙柱不受影响。Baritone 的移动判定（对齐阈值、落地预测、上升/下落时机、跑酷/立柱）按原版速度设计，因此脚本会在同一 tick 读取当前/下一 Baritone 移动并提前限速：跑酷/立柱/下落 ≤4.5，下降/转向/跳跃上升 ≤5.6，Step 上升 ≤8.0 格/秒；偏离当前移动线 >0.40 格时 ≤5.6；开放直行保持请求速度，且绝不超过请求值。原有近目标减速、振荡时撤掉 Speed 并跳一下、恢复后还原速度仍保留；恢复条件为离开卡点 ≥1.5 格且 ≥8 tick。仍建议从保守值开始；极高速度、连续急转或复杂地形可能需要降低 `speed`。严格反作弊服务器可能拉回或拒绝。
- **AutoEat**：保持 `auto-eat` 的 `pause-baritone` 开启（默认开启）。脚本运行期间 AutoEat 开吃会暂停 Baritone 与脚本（包括静止挖矿时），吃完恢复，避免切铲/切食物冲突。

#### 4.3.8 Step 高度与限制

- **`useStep` 判定**：只要 `useStep=true`、脚本已借用 Step，或 Meteor `Step` 模块已激活，步进就视为启用；Meteor Step 已激活时无论 `useStep` 取何值都生效并沿用其设置。
- **Step 高度 >1**：Meteor Step 的 `height` 大于 1 时，客户端确实能一次跨多格——实测高度 2 可一步走上 2 格平台、高度 5 可走上 5 格平台（客户端侧、无跳跃）。但高度 100 对 100 格墙会被普通 Paper 服务器以 `moved too quickly` 拉回，不能依赖。
- **Baritone 限制**：Baritone 的寻路只规划 1 格上升；脚本的路径规划与步进也只按 1 格处理，高沙柱/高台继续使用 Air Jump。普通服务器也可能限制较大的 step-up；不要把 Step 高度设得远高于 1，更不要期望“100 格柱子直接走上去”。
- **不想启用 Step**：设 `useStep=false`；此时若 Meteor Step 未激活则恢复普通跳跃，若 Step 已激活则仍使用 Step。

### 4.4 `string_duper_repair.mcs` — 刷线机修复

- 参数：`pos1`（绊线位置，默认占位 `[0, 64, 0]`）、`pos2`（拉杆位置，默认占位 `[1, 66, 0]`）、`interval`（60 tick）、`waterTimeout`（160，硬超时）、`attachTimeout`（200，硬超时）、`stateTimeout`（20）、`cutSettle`（2）、`moveRange`（2）、`moveTimeout`（300）、`retries`（3）。
- 支持的是**落水式（falling-edge）拉杆刷线机**：拉杆 ON → 活板门打开 → 水路阻断、`pos1` 变干；拉杆 OFF → 活板门关闭 → 水约 10 tick 后到达 `pos1`，冲刷绊线产生额外线。
- 每轮：轮询 `pos1`，若已有绊线则跳过；确保 `pos2` 是拉杆并设为 ON（已 ON 则不动）；等待 `pos1` 无水（`waterTimeout` 硬超时）；放入线并等待 attached（`attachTimeout` 硬超时）；用剪刀剪切并验证 disarmed=true；立即把拉杆切回 OFF 放水；等待绊线被冲走（**此等待无超时**，因为水何时到达取决于机器状态）；冲刷后若出现意外方块则报错，若为水/空气则本轮完成。
- 等待水冲走期间若绊线提前恢复为未剪切状态，会再次剪切。
- 放置方块时 API 会临时潜行，使用拉杆/活板门/容器时临时取消潜行，操作后恢复原状态。
- 任何缺失/类型错误/硬超时/交互失败都会在聊天栏报错并停用脚本；若机器水路被堵或拉杆被外部关闭导致线永远不被冲走，脚本会一直等待，需要手动取消激活。
- 请把 `pos1`/`pos2` 改为你的刷线机位置；不同服务端/版本的绊线机制可能有差异。

---

## 5. 安全与限制

### 5.1 安全

- 脚本在客户端进程内运行，能力等同于客户端模组：**`os.exec` 可执行本机命令，`os.writeFile` 可写文件，`http` 可访问网络，`os.readFile` 可读取文件**。只导入/运行你信任的 `.mcs` 文件。
- `modules.attach` 会真实运行被借用模块的逻辑（如 AutoEat 进食、AutoClicker 点击），可能产生实际游戏操作；请在安全环境使用，并在 overrides 中关闭危险行为。
- 自动化可能因服务端规则、地形、延迟或参数错误导致误挖、误放、物品损失或角色死亡；请先备份世界，在单人/允许自动化的环境验证，并从保守参数开始。
- 请只在允许客户端自动化的服务器/单人世界使用；不要用于违反服务器规则或破坏他人游戏体验的用途。本项目按 GPL-3.0 “按原样”提供，不附带任何担保。

### 5.2 限制与已知取舍

- 只支持脚本根目录单层 `.mcs`；没有递归脚本发现、命名空间、模块对象或条件导入；`async`/`await` 只是标记。
- 合成仅支持工作台配方（2×2/3×3）；不支持熔炼、切石、锻造、交易等。容器仅支持箱子/陷阱箱/木桶/潜影盒/漏斗/发射器/投掷器以及驴/马/羊驼箱；不支持熔炉、酿造台、附魔台等。
- 寻路依赖 Baritone；复杂地形或危险环境可能失败。脚本控制移动时不要同时手动控制。
- 脚本不会绕过服务端反作弊、领地保护或权限；`speed`、Air Jump、Step 高步进（高度 >1）、连续 Shift+Click 等可能被严格服务端拒绝或拉回。
- **Step**：Baritone 只规划 1 格上升；Step 高度 >1 仅具备客户端跨多格能力（实测 2/5 格可一步走上平台），普通服务器会限制较大 step-up（100 格会被 Paper 以 `moved too quickly` 拉回），不要依赖；`useStep=true` 默认会借用 Step，不想脚本启用且 Meteor Step 未开启时设 `useStep=false`；脚本只在约 1 格抬升时抑制主动 Air Jump，≥1.5 格高柱仍用 Air Jump。
- **速度限速**：自定义 `speed` 的边缘/转向/升降/横偏限速只在宿主同一 tick 内完成，不改变 Baritone 的寻路代价、落地预测或格级几何；极高 speed、连续急转或复杂地形仍可能需要降低 `speed`。
- **选择器/搜索**：ID 搜索只按注册表 ID 的 path 做精确/前缀/子串匹配，不做模糊拼写纠错；查询中的冒号一律视为命名空间分隔。只有方块列表、方块设置、方块数据与实体类型选择器支持 ID 搜索，物品/声音等其他选择器仍仅按名称。仅选择器搜索框使用 Minecraft 字体（Notebot、模块搜索与普通设置输入框仍为 Meteor 自定义字体）；占位符透明度若设得过低会被抬到 alpha 150 以保证可读。列表/分组标题与 Meteor 设置项仍为英文；实体图标为实时渲染（只渲染可见行，未做纹理缓存/GPU 基准），玩家为通用 Steve、末影龙较小偏暗、巨人复用僵尸、少数类型使用可见物品回退（画/沙/屏障/草方块/物品框/命名牌）。
- **脚本分发**：jar 不含脚本与 `libs/`；启动只创建缺失的脚本目录（空），不自动安装脚本或 `libs/`，也不改写已有文件；新用户需手动复制脚本包后 Refresh → Import Selected（无文件选择器）；空目录时 Scripts 页 Available(0)/Imported(0) 属正常。`loot_collector.mcs`/`string_duper_repair.mcs` 需要 `scripts/libs/common.mcs` 存在。
- **卸货返回/中断（v3.2）**：Air Jump 优先仅用于表面/露天且目标低于玩家不超过 1 格；目标被遮挡/在地下/低于玩家 >1 格或 Air Jump 失败时回退 Baritone+speed；`speed=0` 时仅高处目标主动 Air Jump。未拾取掉落物只统计触发位置 `collectRadius` 内、合格且未放弃的掉落物（洞穴/超半径不计），因此不会触发返回；返回失败仅警告并在 deposit 区域继续拾取；长距离或复杂地形下的返回与多次连续中断建议先在测试环境验证。
- `modules.run` 是一次性 tick 执行，仅适合无状态/短动作；持续行为用 `modules.attach`；不要对同一模块同时 attach + run。
- 修改参数不会自动重启正在运行的脚本；重新激活后生效。
- 脚本默认在聊天栏/物品栏/多人暂停菜单/Meteor 界面打开时继续运行；单人暂停菜单会同时暂停集成服务端。脚本与手动操作同一容器/物品栏可能冲突。
- 多键 Bind 要求所有组合键同时按住；左/右修饰键严格区分。
- 停用/出错会取消脚本触发的移动、破坏与速度覆盖，但不会把玩家传送回原位；空中停用会保留竖直下落。
- `#stop/#cancel` 会停止全部运行中的脚本（需手动重新激活）；`#pause/#resume` 暂停/恢复全部运行中脚本。
- **日志**：`debug=false` 时脚本详细进度与宿主任务诊断不会出现在客户端日志中；开启 `debug=true` 后日志可能包含世界种子、坐标等敏感信息。`log.warn`/`log.error`、启动/停止、错误与少量状态行始终记录。
- 沙漠采集器只支持主世界 1.20.1 种子沙漠图；种子/`desertY` 错误会直接报错。查找/挖沙只处理露天合格沙；深沙柱、坑底、洞穴内沙与掉落物会被保守忽略。
- 沙漠采集器对 `minDurability` 的停点是 `minDurability - 1`；默认 1 时最后一块可能用坏铲子；没有备用铲达到阈值后会报错停止（不会空手或继续挖低耐久）。
- 被覆盖的掉落物向下挖取并非总能成功（原版会把沙内物品挤出/弹飞）；掉落物卡在不可达缝隙时会在尝试若干位置后放弃。
- 刷线机修复依赖 1.20.1 落水式绊线机制（如 MC-129055 相关行为）；不同版本/服务端核心可能不同。等待水冲走无超时，机器卡住时需手动停用。
- 本次发布改动集中在选择器搜索与字体、脚本分发方式与沙漠采集器 v3.2 卸货行为；`v0.2.0-alpha` 的 Step、速度限速、日志门控等改动与 `v0.1.0-alpha` 的脚本行为与限制继续适用，未逐一重跑全部旧场景。
- 未实现脚本签名/加密/沙箱；不要运行来源不明的脚本。当前为 alpha 版本，行为与 API 可能调整。

---

## 6. 常见问题

**Q：脚本目录在哪里？为什么我改了 `.mcs` 没生效？**
A：看 Scripts 页顶部 `Folder:`（通常是 `.minecraft/versions/<版本>/meteor-client/scripts/`）。修改主脚本或 `libs/` 后需要点 **Refresh**；运行中的脚本会被重启。

**Q：把原版 Meteor 和这个 jar 一起放会怎样？**
A：两者 mod id 都是 `meteor-client`，会冲突。请只保留 `meteor-client-0.5.4-scripts.jar`。

**Q：从 v0.2.0-alpha / v0.1.0-alpha 升级后脚本怎么更新？旧参数会丢吗？**
A：直接替换 jar；jar 不再内嵌脚本，也不会自动覆盖或删除脚本目录里的文件。用发布脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）替换脚本目录里的旧文件，再在 Scripts 页点 **Refresh**。已导入脚本的参数设置与 30 个参数会保留（无新增参数）；其他脚本仍为 1.0，`libs/common.mcs` 未变，无需替换。若脚本目录为空，先把完整 `scripts/`（含 `libs/common.mcs`）复制进去再 Refresh → Import Selected。

**Q：装好 jar 后 Scripts 页是空的、也没有自动出现脚本，是坏了吗？**
A：不是。jar 不含脚本；启动只会在脚本目录不存在时创建空目录（不自动安装脚本，也不创建 `libs/`、不改写已有文件）。把发布脚本包（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到脚本目录，再在 Scripts 页点 **Refresh** → 选中 → **Import Selected**。首次打开时 Available (0) / Imported (0) 属正常；页面会提示 “Copy .mcs files from the scripts package into this folder, then Refresh.”。

**Q：为什么沙漠采集器激活就报错“不在沙漠/种子不符”？**
A：需要玩家在沙漠群系、`worldSeed` 正确填写、`desertY` 为 256 或 316、并处于 1.20.1 主世界。种子填错或用了 64 都会判定失败。

**Q：`minDurability` 到底怎么停？会每块读耐久吗？**
A：不会逐块读。阈值 1130 时停在 1129，不会更低（允许跨阈值的那一块）。每次挖矿前只读一次耐久，按最坏情况安全块 `耐久 - (minDurability - 1)` 挖；整批放不下就只挖安全块，下一轮再读一次继续用同一把铲，直到实际耐久到 `minDurability - 1`，然后切耐久 ≥ 阈值的备用铲或报错。Unbreaking 通过多分块自动计入，不会因一次按期望算太多而挖过头。默认 `minDurability=1` 时停点在 0（可能用坏铲子）。

**Q：为什么明明显存很多沙，脚本还停在“没有备用铲”？**
A：到阈值后只会选择耐久 ≥ `minDurability` 的效率 V 钻石/下界合金铲；没有符合条件的备用就会报错，这是为了避免继续使用过低耐久的铲子。请准备备用铲或降低 `minDurability`。

**Q：为什么有沙掉落物不捡？**
A：洞穴/地下/深竖井/深沟/屋檐下的掉落物会被忽略；距离超过 `collectRadius` 的也不捡。卡在不可达缝隙的掉落物会在尝试 `pickupGiveUpAttempts` 个位置后放弃。

**Q：为什么挖矿时会停一下或跳过某块沙？**
A：可能是沙正在下落（等待落地）、紧邻流体（安全跳过）、或其他沙块遮挡。若某个沙块因服务端拒绝/保护未挖完，脚本会重试几次后临时跳过（约 10 秒后重试），不会中止整个脚本。

**Q：AutoEat 和脚本会抢物品栏/铲子吗？**
A：保持 AutoEat 的 `pause-baritone` 开启（默认），AutoEat 进食时会暂停 Baritone 与脚本（包括静止挖矿时），吃完恢复；脚本也会等待物品使用结束再切铲，避免切槽冲突。

**Q：为什么 `debug=false` 时日志里看不到脚本的挖矿阶段/选铲/拾取进度？**
A：默认 `debug=false` 只记录 `log.warn`/`log.error`、启动/参数校验与运行时错误（除日志外，游戏中仍在聊天栏显示）、脚本模块 `Started`/`Stopped` 行，以及少量状态行（Baritone 暂停/恢复、`Baritone #stop`、脚本目录）；脚本 `log.info`/`log.debug` 与宿主任务诊断（AirJump 拾取、移动、速度禁用/恢复、Direct walk、挖掘阶段、选铲、v3.2 卸货返回/中断日志等）只有在 `debug=true` 时才写入。把对应脚本的 `debug` 设为 `true` 后重新激活即可看到详细日志；未声明 `debug` 参数的脚本只产生警告/错误与生命周期日志。分享日志前请先脱敏（可能含种子/坐标）。

**Q：搜索框怎么按 ID 找方块/实体？中文能显示吗？**
A：方块列表、方块设置、方块数据与实体类型选择器的搜索框（占位提示 `Search name or ID`）同时匹配当前语言名称与注册表 ID 的 **path**：ID 搜索忽略所有命名空间，`stone`、`oak_planks`、`oak planks`、`minecraft:stone` 均等价，`create:zinc` 等价于 `zinc`；`minec` 只匹配矿车类 path（`minecart`），不会匹配全部 `minecraft:*`。不区分大小写，空格按 `_` 处理；ID 匹配按精确 > 前缀 > 子串排序并排在仅名称匹配之前，名称搜索保持不变。物品/声音等其他选择器仍只按名称搜索。搜索框本身也改用 Minecraft 自带字体，英文与中文查询（如 `石头`、`僵尸`）及占位符在框内均可见；Notebot、模块搜索与普通设置输入框仍为 Meteor 字体；列表/分组标题仍为英文。详见 §2.6。

**Q：deposit 阶段为什么有时飞回 depositPos？去卸货后发现还有掉落物会怎样？**
A：返回 `depositPos` 和满背包中断后返回触发位置都优先 speed + Air Jump（与搜索阶段游走一致）：只要 `speed > 0`、Air Jump 游走启用且目标在表面/露天，就先按 `airJumpRoamMaxDistance` 分步用 Air Jump + speed 返回；目标被遮挡、在地下、低于玩家 >1 格或 Air Jump 失败时回退 Baritone + speed；`speed=0` 时仅高处目标主动 Air Jump。满背包触发卸货时，若触发位置附近仍有未拾取沙掉落物（按拾取规则统计），卸货后会先返回原触发位置继续拾取，完成后再开始新一轮搜索；若触发时掉落物已全部拾取，则卸货后直接开始新一轮搜索、不返回；恢复拾取时再次满背包会再次卸货并返回。日志会打印 `unpicked sand drops=N`、`returning to (...) to continue pickup` 或 `no unpicked sand drops remain ... starting a new search without returning`。详见 §4.3.6。

**Q：Step 能直接走上 100 格高的柱子吗？`useStep` 什么时候生效？**
A：不能。Meteor Step 的 `height` 大于 1 时客户端可一次跨多格（实测高度 2 走上 2 格平台、高度 5 走上 5 格平台，无跳跃），但高度 100 对 100 格墙会被普通 Paper 服务器以 `moved too quickly` 拉回；且 Baritone 寻路只规划 1 格上升。`useStep` 默认 `true`，Meteor Step 已激活时无论开关都生效并沿用其设置；否则 `useStep=true` 时脚本运行期间借用 Step（高度 1.0），`useStep=false` 且 Step 未激活才禁用。脚本在约 1 格抬升时跳过主动 Air Jump，高沙柱仍用 Air Jump。详见 §4.3.8。

**Q：卡在角落里一直动不了怎么办？**
A：正常游走没有时间上限；脚本会在同一处停留约 7 秒时尝试脱困/侧移/Air Jump，最多 2 次修正，仍不动会报 `Stuck while roaming ...` 并停止。可手动挪开或调整地形后重新激活。

**Q：可以用在哪些服务器？**
A：只在你被允许使用客户端自动化的单人世界或服务器使用。自动挖沙、自动存取、自动刷线机等行为可能违反服务器规则；严格反作弊可能拉回速度/Air Jump/快速点击。使用风险自负。

**Q：刷线机脚本一直卡在等水？**
A：等待线被冲走没有超时；如果水路被堵、拉杆被外部关闭或机器结构不对，会一直等。请检查 `pos1`/`pos2` 与机器状态，必要时手动取消激活。`waterTimeout`/`attachTimeout` 只约束“排干水”和“放线附着”这两步。

---

## 7. 相关文档

- [README.md](../README.md)：项目简介、安装、快速开始、构建与发布
- [SCRIPT_API.md](SCRIPT_API.md)：宿主 API 完整参考
- [ARCHITECTURE.md](ARCHITECTURE.md)：代码结构与运行架构
- [BUILDING.md](BUILDING.md)：从源码构建与维护者发布流程
- [CHANGELOG.md](../CHANGELOG.md)、[NOTICE.md](../NOTICE.md)、[LICENSE](../LICENSE)
