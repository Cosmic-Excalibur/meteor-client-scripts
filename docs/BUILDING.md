# 构建与安装指南

本文档说明如何从源码构建 **Meteor Client Scripts**、运行语言自测、验证产物、安装、打包附带脚本以及维护者发布步骤。脚本 API 见 [SCRIPT_API.md](SCRIPT_API.md)，行为与用法见 [USER_GUIDE.md](USER_GUIDE.md)，实现结构见 [ARCHITECTURE.md](ARCHITECTURE.md)。

## 1. 环境要求

| 项目 | 要求 |
|---|---|
| 操作系统 | Linux / macOS / Windows（下文命令以 Linux shell 为例） |
| JDK | **Java 17**（`JAVA_HOME` 指向 JDK 17） |
| 构建工具 | 仓库自带 Gradle Wrapper（`./gradlew`） |
| 网络 | 首次构建需要访问 Fabric/Mojang/Maven 仓库；依赖缓存齐全后可加 `--offline` |
| 目标环境 | Minecraft 1.20.1、Fabric Loader `0.14.21`、Fabric API `0.84.0+1.20.1` |

项目基于 Meteor Client 0.5.4；依赖版本见 `gradle.properties` 与 `gradle/wrapper/gradle-wrapper.properties`。

## 2. 获取源码与构建

```bash
git clone https://github.com/Cosmic-Excalibur/meteor-client-scripts.git
cd meteor-client-scripts

export JAVA_HOME=/path/to/jdk-17
./gradlew build
```

- 首次构建会由 Gradle/Loom 生成 Minecraft 与 Baritone 的映射缓存，耗时取决于网络。
- 仅编译或已缓存依赖时可用 `./gradlew build --offline`。
- 常用任务：`./gradlew compileJava`、`./gradlew build`、`./gradlew clean build`。

构建产物位于 `build/libs/`：

| 文件 | 说明 |
|---|---|
| `meteor-client-0.5.4-scripts.jar` | 可发布的 remap 客户端模组（`build.gradle` 固定 `remapJar` 文件名） |
| `meteor-client-0.5.4-all.jar` | 未 remap 的 shadow 产物（本地开发用） |
| `meteor-client-0.5.4-sources.jar` | 源码包 |

`build.gradle` 将可发布产物命名为 `${archives_base_name}-${mod_version}-scripts.jar`，即 `meteor-client-0.5.4-scripts.jar`；`fabric.mod.json` 的 `id` 为 `meteor-client`，基础版本为 `0.5.4`。

## 3. 语言自测（LangSelfTest）

语言层（`systems/scripts/lang`）纯 Java、不依赖 Minecraft。自测入口 `LangSelfTest` 位于测试源码目录 `src/test` 下的对应包中。从仓库根目录执行：

```bash
rm -rf build/langtest && mkdir -p build/langtest
javac -d build/langtest \
    $(find src/main/java/meteordevelopment/meteorclient/systems/scripts/lang -name '*.java') \
    $(find src/test -name 'LangSelfTest.java')
java -cp build/langtest meteordevelopment.meteorclient.systems.scripts.lang.LangSelfTest
```

预期以退出码 0 结束，并输出形如 `ALL TESTS PASSED: <N> passed, 0 failed` 的结果。

- 自测覆盖词法/语法错误定位、变量作用域、条件/循环/`switch`、函数与递归、列表/映射/字符串方法与内建函数、运算符与真值、`try/catch/finally`/`throw`/`fail`/`assert` 与调用栈、宿主值/原生函数调用、取消检查、参数声明解析（含 `group` 分组与 `blockPosList` 类型）等。
- 修改语言层后请同时运行 `./gradlew build` 与 `LangSelfTest`；自测不需要启动 Minecraft。自测产物位于 `build/langtest`，属于构建输出，不提交。

## 4. 验证产物与安装

确认产物名称、主要内容与模组标识：

```bash
ls -l build/libs/meteor-client-0.5.4-scripts.jar
unzip -l build/libs/meteor-client-0.5.4-scripts.jar | grep -E 'ScriptManager|ScriptsScreen|WVanillaTextBox|TraversalController|MovementStepMixin|ScreenLayering|BlockPosListSetting|SurfaceSandTask'
unzip -p build/libs/meteor-client-0.5.4-scripts.jar fabric.mod.json | head -n 8
```

应能看到脚本系统、脚本页面、界面分层、参数列表与 traversal 类（如 `ScriptManager`、`ScriptsScreen`、`WVanillaTextBox`、`TraversalController`、`MovementStepMixin`、`ScreenLayering`、`BlockPosListSetting`、`SurfaceSandTask` 等）以及 `"id": "meteor-client"`、`"version": "0.5.4"`。`fabric.mod.json` 声明依赖 Java ≥17、Minecraft 1.20/1.20.1、Fabric Loader ≥0.14.21，并内嵌 `fabric-resource-loader-v0` 与 Baritone。jar 内不含 `.mcs` 脚本；脚本由脚本包单独分发（`unzip -l build/libs/meteor-client-0.5.4-scripts.jar | grep '\.mcs'` 应无输出）。

安装步骤：

1. 备份世界；确认 Minecraft 1.20.1、Fabric Loader 与 Fabric API（0.84.0+1.20.1）环境已就绪。
2. 移除 `.minecraft/mods/` 中的原版 `meteor-client-0.5.4.jar`：删除、移走或重命名它（例如改为 `meteor-client-0.5.4.jar.disabled`）。**不要同时保留**原版 jar 与本构建：两者 mod id 都是 `meteor-client`，会冲突。
3. 将 `build/libs/meteor-client-0.5.4-scripts.jar`（或 Release 附件）复制到 `.minecraft/mods/`；Baritone 已内嵌，无需另装。
4. 启动游戏，将发布脚本包或仓库 `scripts/`（4 个 `.mcs` + `libs/common.mcs`）复制到脚本目录（`versions/<mcVersion>/meteor-client/scripts` 或回退目录），保留 `libs/` 结构。
5. 在 Meteor 顶栏打开 **Scripts**，点击 **Refresh** → 勾选 → **Import Selected** 导入并启用脚本。
6. 只应在单人世界或允许客户端自动化的环境使用；脚本不会绕过服务端权限、领地保护或反作弊。

## 5. 脚本分发与打包（`scripts/`）

`scripts/` 是附带脚本的编辑源与分发源（仓库 `scripts/` 与发布脚本包）；脚本不打包进 jar。

- **目录结构**：`scripts/` 下为 4 个 `.mcs` 与 `libs/common.mcs`；`libs/` 不列入 Available，脚本以顶层 `import "libs/common.mcs";` 引入。`scripts/` 目录结构即脚本包结构，复制到脚本目录时保留 `libs/`。
- **版本与元数据**：修改脚本后更新其 `script` 元数据（`version`、`description`/`details`）。当前附带脚本：`desert_sand_collector.mcs` **3.14**（37 个参数、7 个可折叠分组；含夜间庇护所与黎明高跳、`depositPoints` 存储点列表、Air-Jump 优先游走与高速行走、批量合成/放置、拾取/清理与 `minDurability` 停点语义）、`loot_collector.mcs` **1.0**、`string_duper_repair.mcs` **1.0**、`demo_module_borrow.mcs` **1.0**。公开脚本默认值使用占位值（`desert_sand_collector` 的 `worldSeed="0"`、`depositPoints=[]`，以及 `loot_collector`/`string_duper_repair` 的坐标）。
- **打包**：脚本改动无需重新构建 jar；更新脚本包即可：

  ```bash
  zip -r meteor-client-scripts-v0.2.3-alpha-scripts.zip scripts
  ```

  核对 zip 含 `scripts/` 下的 4 个 `.mcs` 与 `scripts/libs/common.mcs`。
- **更新脚本**：替换脚本目录中的 `.mcs` 后点击 **Refresh**；已导入脚本的参数设置保留。
- **新增/删除附带脚本**：同步更新 `scripts/`、脚本包、README、CHANGELOG 与 NOTICE。

## 6. 发布检查清单（维护者）

1. **版本与元数据**：发布标签与 README/CHANGELOG 一致；jar 基础版本保持 `0.5.4`（`gradle.properties` 的 `mod_version`），mod id 为 `meteor-client`；脚本版本与脚本元数据一致（`desert_sand_collector` 3.14、37 个参数、7 个分组，其余 1.0）；脚本包与标签使用 `v0.2.3-alpha`。
2. **文档**：更新 `CHANGELOG.md`（仅保留当前版本条目、变更与已知限制）、`README.md`/`README_CN.md`（当前版本、安装、脚本、文档入口与安全提醒）、`NOTICE.md`，并核对 `docs/` 与源码一致：语言/API/traversal/速度 0..30/Air-Jump/Step/脚本 3.14；参数分组与折叠、`blockPosList`/`depositPoints`、GUI 分层与 Esc/E；`minDurability` 停点语义（默认 1；只有剩余耐久大于该值才开新块）、宿主 `toolMinDurability`/`inv.bestToolFor` 同步，以及 `nightPickaxeMinDurability` 独立选镐阈值。
3. **构建与自测**：从干净检出执行 `./gradlew clean build`；运行 `LangSelfTest` 并确认全部通过；在客户端加载 jar 并做一次 `#goto` 与脚本冒烟测试。
4. **脚本包**：`scripts/` 含 4 个 `.mcs` 与 `libs/common.mcs`；执行 §5 的打包命令并核对 zip 内容；确认 jar 内不含 `.mcs`。
5. **标签与 Release**：在 `main` 上创建带注释的标签 `v0.2.3-alpha` 并推送；创建 GitHub prerelease，附件只放 `meteor-client-0.5.4-scripts.jar` 与 `meteor-client-scripts-v0.2.3-alpha-scripts.zip`；Release 描述只列本次更新的简短要点。
6. **发布后验证**：确认 Release 页与附件可下载、tag 指向发布提交、仓库工作区干净；验证下载的 jar 可启动，脚本包内 `desert_sand_collector.mcs` 为 3.14、`libs/common.mcs` 存在。
7. **不要提交**：`build/`、`.gradle/`、本地日志、缓存、凭据、服务器地址、世界种子或坐标；公开文档只写产品、用法、架构与变更。

## 7. 常见构建问题

| 现象 | 处理 |
|---|---|
| Gradle 依赖下载失败或超时 | 检查网络/代理后重试；依赖已缓存时使用 `--offline`；删除损坏缓存后重新构建 |
| `Unsupported class file major version` 或 Java 编译错误 | 确认使用 JDK 17（`java -version` 与 `JAVA_HOME` 一致） |
| 游戏启动后模组冲突或未加载 | 只保留一个 `meteor-client` jar（本构建或原版二选一）；检查 Fabric Loader/API 版本与日志 |
| `Scripts` 页没有出现脚本 | 将脚本包中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到页面显示的 `Folder:` 目录，再点 **Refresh** → 选中 → **Import Selected** |
| 脚本解析/参数错误 | 查看脚本模块红色状态或悬停错误；修正 `.mcs` 后 **Refresh** 重新导入 |
| 修改脚本后游戏内未生效 | 非运行中的文件不会自动重载；在 **Scripts** 页点 **Refresh**，运行中的脚本会重启 |
