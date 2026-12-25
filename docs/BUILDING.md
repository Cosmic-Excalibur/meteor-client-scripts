# 构建与安装指南

> 项目：Meteor Client Scripts `v0.2.1-alpha`（基于 Meteor Client 0.5.4 / Minecraft 1.20.1 / Fabric；作者 Astrageldon114；仓库 [Cosmic-Excalibur/meteor-client-scripts](https://github.com/Cosmic-Excalibur/meteor-client-scripts)）。
>
> 本文档说明如何从源码构建、运行语言自测、验证并安装产物、打包脚本包，以及维护者发布清单。代码结构见 [ARCHITECTURE.md](ARCHITECTURE.md)，脚本 API 见 [SCRIPT_API.md](SCRIPT_API.md)，安装后使用见 [README.md](../README.md) 与 [USER_GUIDE.md](USER_GUIDE.md)。

## 1. 环境要求

| 项目 | 要求 |
|---|---|
| JDK | **Java 17**（`sourceCompatibility`/`targetCompatibility` 均为 17；请确认 `java -version` 与实际使用的 `JAVA_HOME`） |
| 构建工具 | 仓库自带 Gradle Wrapper **8.1.1**（`./gradlew` / `gradlew.bat`），无需单独安装 Gradle |
| Git | 用于克隆仓库、打标签与发布；使用源码压缩包也可构建 |
| 网络 | 首次构建需访问 Gradle 分发与 Maven 仓库（Meteor Maven、Modrinth Maven、VRAM、Maven Central）；并下载 Minecraft 1.20.1、Yarn 映射与 Fabric 依赖 |
| 运行环境 | Minecraft 1.20.1、Fabric Loader 0.14.21（构建值）、Fabric API 0.84.0+1.20.1、Java 17；Baritone 已内嵌在 jar 中 |

工具链版本记录在 `gradle.properties` 与 `build.gradle`：`minecraft_version=1.20.1`、`yarn_mappings=1.20.1+build.1`、`loader_version=0.14.21`、`fapi_version=0.84.0+1.20.1`、`mod_version=0.5.4`、`archives_base_name=meteor-client`；Fabric Loom 1.2-SNAPSHOT。

若系统中安装了多个 JDK，请先检查 `java -version`、把 `JAVA_HOME` 指向 JDK 17，再用 `./gradlew --version` 确认显示 Gradle 8.1.1 与 JDK 17。

## 2. 获取源码与构建

```bash
git clone https://github.com/Cosmic-Excalibur/meteor-client-scripts.git
cd meteor-client-scripts
./gradlew build
```

- `./gradlew build` 会编译主源码与 `src/test` 下的语言自测入口，并执行 Gradle 的 `test` 任务；仓库中的 `LangSelfTest` 是独立 `main` 程序而非 JUnit 测试，不会在 `build` 中自动运行（见 §3）。如需加快只出 jar 的构建，可用 `./gradlew build -x test`。
- 清理构建目录：`./gradlew clean`（删除 `build/`，不会删除源码、`scripts/` 或文档）。`build/`、`.gradle/` 已在 `.gitignore` 中，不要提交。
- Windows 使用 `gradlew.bat build` / `gradlew.bat clean`；其余命令相同。

构建产物位于 `build/libs/`，发布所用文件为：

```
build/libs/meteor-client-0.5.4-scripts.jar
```

- `build.gradle` 将 `remapJar` 的 `archiveFileName` 固定为 `${archives_base_name}-${mod_version}-scripts.jar`，即 `meteor-client-0.5.4-scripts.jar`；jar 内 `fabric.mod.json` 的 `id` 仍为 `meteor-client`，版本仍为 `0.5.4`。
- 同目录下可能同时出现 `meteor-client-0.5.4-all.jar`、`meteor-client-0.5.4-sources.jar` 等中间/附带产物；发布附件只使用 `meteor-client-0.5.4-scripts.jar` 与脚本包 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`。
- jar **不包含任何脚本**（无 `assets/meteor-client/scripts/` 或 `.mcs` 资源）；脚本包由仓库 `scripts/` 单独打包（见 §5）。

## 3. 语言自测（LangSelfTest）

语言层（`systems/scripts/lang`）纯 Java、不依赖 Minecraft，自测入口为 `src/test/java/meteordevelopment/meteorclient/systems/scripts/lang/LangSelfTest.java`。从仓库根目录执行：

```bash
rm -rf build/langtest && mkdir -p build/langtest
javac -d build/langtest \
    $(find src/main/java/meteordevelopment/meteorclient/systems/scripts/lang -name '*.java') \
    src/test/java/meteordevelopment/meteorclient/systems/scripts/lang/LangSelfTest.java
java -cp build/langtest meteordevelopment.meteorclient.systems.scripts.lang.LangSelfTest
```

预期输出（退出码 0）：

```
ALL TESTS PASSED: 50 passed, 0 failed
```

- 自测覆盖词法/语法错误定位、变量作用域、条件/循环/`switch`、函数与递归、列表/映射/字符串方法与内建函数、运算符与真值、`try/catch/finally`/`throw`/`fail`/`assert` 与调用栈、宿主值/原生函数调用、取消检查、参数声明解析等。
- 修改语言层后请同时运行 `./gradlew build` 与 `LangSelfTest`；自测不受 Minecraft 启动影响，可在无图形环境运行。自测产物位于 `build/langtest`，属于构建输出，不提交。

## 4. 验证产物与安装

验证 jar 名称、内容与模组标识：

```bash
ls -l build/libs/meteor-client-0.5.4-scripts.jar
unzip -l build/libs/meteor-client-0.5.4-scripts.jar | grep -E 'ScriptManager|ScriptsScreen|WVanillaTextBox|MovementStepMixin'
# 应无输出（jar 不含脚本）：
unzip -l build/libs/meteor-client-0.5.4-scripts.jar | grep -E '\.mcs|assets/meteor-client/scripts' || echo "no scripts in jar (expected)"
unzip -p build/libs/meteor-client-0.5.4-scripts.jar fabric.mod.json | head -n 8
```

应能看到脚本系统类（含 `WVanillaTextBox`、`MovementStepMixin` 等）以及 `"id": "meteor-client"`、`"version": "0.5.4"`；jar 内**不含**任何 `.mcs` 或 `assets/meteor-client/scripts/`（脚本随 `scripts/` 脚本包分发）。`fabric.mod.json` 声明依赖 Java ≥17、Minecraft 1.20/1.20.1、Fabric Loader ≥0.14.21，并内嵌 `fabric-resource-loader-v0` 与 Baritone。

安装步骤：

1. 备份世界；确认 Minecraft 1.20.1、Fabric Loader 与 Fabric API（0.84.0+1.20.1）环境已就绪。
2. 删除或移走 `.minecraft/mods/` 中的原版 `meteor-client-0.5.4.jar`。**不要同时保留**原版 jar 与本构建：两者 mod id 都是 `meteor-client`，会冲突。
3. 将 `build/libs/meteor-client-0.5.4-scripts.jar`（或 Release 附件）复制到 `.minecraft/mods/`；无需另装 Baritone。
4. 启动游戏。首次启动只会在脚本目录不存在时创建空目录（`versions/<mcVersion>/meteor-client/scripts` 或回退目录），**不会**自动安装脚本或 `libs/`、不会改写已有文件；把发布脚本包或仓库 `scripts/`（4 个 `.mcs` + `libs/common.mcs`）复制到该目录。
5. 在 Meteor 顶栏打开 **Scripts**，点击 **Refresh** → 勾选 → **Import Selected** 导入并启用脚本；空目录时 Available (0)/Imported (0) 属正常。
6. 只应在单人世界或允许客户端自动化的环境使用；脚本不会绕过服务端权限、领地保护或反作弊。

## 5. 脚本分发与打包（`scripts/`）

`scripts/` 既是附带脚本的编辑源，也是唯一的脚本分发源（仓库 `scripts/` 与发布脚本包）；脚本**不打包进 jar**，也不再与 `src/main/resources` 同步。`BUNDLED_SCRIPTS`/`BUNDLED_LIBS` 与启动自动安装逻辑已移除。

- **目录结构**：`scripts/` 下为 4 个 `.mcs` 与 `libs/common.mcs`；`libs/` 不列入 Available，脚本以顶层 `import "libs/common.mcs";` 引入。`scripts/` 目录结构即脚本包结构，复制到脚本目录时保留 `libs/`。
- **版本与元数据**：修改脚本后更新其 `script` 元数据（`version`、`description`/`details`、`author: "Astrageldon114"`）。当前附带脚本版本：`desert_sand_collector.mcs` **3.2**（30 个参数，无新增；含卸货返回与满背包中断续拾）、`loot_collector.mcs` 1.0、`string_duper_repair.mcs` 1.0、`demo_module_borrow.mcs` 1.0。公开仓库脚本使用脱敏占位默认值（`worldSeed = "0"`、`depositPos = [0, 64, 0]`，`loot_collector` 的 `pos1`/`pos2`、`string_duper_repair` 的 `pos1`/`pos2` 亦为占位坐标），不要提交真实世界种子、坐标或服务器信息。
- **打包**：脚本改动无需重新构建 jar；更新脚本包即可：

  ```bash
  zip -r meteor-client-scripts-v0.2.1-alpha-scripts.zip scripts
  ```

  验证 zip 含 `scripts/` 下的 4 个 `.mcs` 与 `scripts/libs/common.mcs`。
- **用户侧行为与升级**：启动只在脚本目录缺失时创建空目录，不自动安装脚本/`libs/`、不创建 `libs/`、不覆盖已有文件；新用户需复制脚本包后 Refresh → Import Selected（空目录时 Available(0)/Imported(0) 属正常）。升级脚本时替换对应 `.mcs` 后 Refresh，已导入参数设置保留；从旧版本升级时用 `desert_sand_collector.mcs` 3.2 替换旧文件，其他脚本与 `libs/common.mcs` 未变、无需替换。
- **新增/删除附带脚本**：同步更新 `scripts/`、脚本包、README、CHANGELOG 与 NOTICE；无需修改 `ScriptManager` 脚本列表（自动安装已移除）。

## 6. 发布检查清单（维护者）

1. **版本与元数据**：发布标签为 `v0.2.1-alpha`（预发布；与 README/CHANGELOG 一致）；jar 基础版本保持 `0.5.4`（`gradle.properties` 的 `mod_version`），mod id 为 `meteor-client`；作者元数据为 `Astrageldon114`；脚本自身版本（`desert_sand_collector` 3.2、30 个参数，其余 1.0）与脚本元数据一致；jar 内不含任何 `.mcs`/`assets/meteor-client/scripts/`。
2. **文档**：更新 `CHANGELOG.md`（`v0.2.1-alpha` 版本、日期、变更、升级说明与已知限制；保留 `v0.2.0-alpha` 与 `v0.1.0-alpha` 历史，不链接已撤下的 v0.1 Release）、`README.md`（当前版本、安装/升级、脚本分发、发布链接与附件名）、`NOTICE.md`（修改说明、脚本版本与 jar 不含脚本）；核对 `docs/` 下 USER_GUIDE、SCRIPT_API、ARCHITECTURE、BUILDING 与当前源码一致（选择器 path-only 搜索与 Minecraft 字体搜索框、脚本分发/空目录、v3.2 卸货返回与中断、Step/Baritone、速度限速、日志门控、`player.stepHeight`）。
3. **清理与脱敏**：确认脚本/文档/示例中不含私人服务器地址、端口、种子、坐标、账号、API key、内部路径、轮次标签、测试日志或其他本地环境信息；默认种子/坐标保持占位值（`worldSeed = "0"`、`depositPos = [0, 64, 0]`，`loot_collector` 的 `pos1`/`pos2`、`string_duper_repair` 的 `pos1`/`pos2` 同）；公开文档不提交截图或测试产物；公开文档与 Release 只写产品/用法/变更，不包含内部调查/测试记录；不写校验值章节、不发布校验值文件。
4. **脚本包**：`scripts/` 含 4 个 `.mcs` 与 `libs/common.mcs`；执行 §5 的打包命令并核对 zip 内容；jar 不含脚本资源。
5. **构建与自测**：在 JDK 17 下执行 `./gradlew clean build`；运行 §3 的 `LangSelfTest` 并确认 50/50 通过；确认 `build/libs/meteor-client-0.5.4-scripts.jar` 命名、内容（含 `ScriptLog`、`EntityIcons`/`EntityIconRenderer`、`WVanillaTextBox`、`MovementStepMixin`、`player.stepHeight`、`Utils.searchId`，且**无** `.mcs`/`assets/meteor-client/scripts/`）与 `fabric.mod.json` 正确。
6. **打标签与打包脚本**：从干净的发布提交创建附注标签（如 `git tag -a v0.2.1-alpha -m "v0.2.1-alpha"`）并推送；打包脚本包：
   ```bash
   zip -r meteor-client-scripts-v0.2.1-alpha-scripts.zip scripts
   ```
7. **创建 Release**：在 GitHub Releases 发布 `v0.2.1-alpha` 并勾选 **prerelease**；描述只列本次更新要点，使用简短要点列表，不写标题/副标题/校验值章节。上传 `meteor-client-0.5.4-scripts.jar` 与 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（含 `scripts/` 与 `libs/common.mcs`）两个附件；不发布校验值文件；确认 README 中的链接与下载文件名一致。
8. **发布后**：验证下载的 jar 可启动且不含脚本；全新 profile 启动后 Scripts 页为 Available(0)/Imported(0)（正常），复制脚本包并 Refresh → Import Selected 后可导入；核对脚本包内的 `desert_sand_collector.mcs` 为 3.2、`libs/common.mcs` 存在；不要上传 `build/`、`.gradle/`、本地日志或任何本地缓存/凭据。

## 7. 常见构建问题

| 现象 | 排查 / 处理 |
|---|---|
| `invalid source release: 17`、`Unsupported class file major version` 或 Gradle 在较新 JDK 上启动失败 | 使用 JDK 17：检查 `java -version`，把 `JAVA_HOME` 指向 JDK 17；执行 `./gradlew --stop` 停掉残留 daemon 后重试；`./gradlew --version` 应显示 JVM 17 |
| 依赖解析超时、`Could not resolve ...` | 首次构建需要稳定网络；配置可用的 HTTP(S) 代理（Gradle/JVM 代理参数或 `~/.gradle/gradle.properties`），重试；缓存完整时可尝试 `--offline`；`--refresh-dependencies` 可刷新缓存 |
| 构建结果异常、缓存损坏或残留输出 | `./gradlew --stop`、`./gradlew clean` 后重试；必要时清理 `~/.gradle/caches` 中对应模块缓存（会重新下载）；确认磁盘空间充足 |
| `./gradlew build` 在 test 任务失败 | 仓库没有 JUnit 测试；`LangSelfTest` 是独立程序，需按 §3 单独运行；只出 jar 可用 `./gradlew build -x test`，并检查 `src/test` 是否编译通过 |
| 产物名称不对或找不到 | 确认 `build.gradle` 中 `remapJar.archiveFileName` 未被改动；产物在 `build/libs/meteor-client-0.5.4-scripts.jar`；`build/` 与 `.gradle/` 不应提交 |
| 启动时报模组冲突 / 重复 mod id / mixin 错误 | 同一 `mods/` 目录中只能有一个 `meteor-client-*.jar`；移除原版 `meteor-client-0.5.4.jar` 与重复副本；检查 Fabric Loader/API 版本与 Minecraft 1.20.1 匹配 |
| `LangSelfTest` 编译失败或修改脚本后游戏内未生效 | 从仓库根目录按 §3 命令运行自测（确认 JDK 17，删除 `build/langtest` 后重试）；脚本不打包进 jar，修改后重新打包脚本包并替换脚本目录的 `.mcs`，在 Scripts 页点击 **Refresh**（启动不会覆盖已有文件） |
| 启动后 Scripts 页为空、没有自动出现脚本 | 正常：jar 不含脚本，启动只创建缺失的脚本目录（空）；把脚本包（或仓库 `scripts/`）中的 4 个 `.mcs` 与 `libs/common.mcs` 复制到 `Folder:` 目录后 Refresh → Import Selected；首次 Available(0)/Imported(0) 属正常 |
| 运行脚本时报缺少 `libs/common.mcs` | 复制脚本包时保留 `scripts/libs/` 结构；`loot_collector.mcs` 与 `string_duper_repair.mcs` 依赖该库 |
| 升级后仍看到旧脚本行为或缺少 v3.2 卸货返回/中断 | jar 不含脚本且不会自动覆盖：将 `meteor-client-scripts-v0.2.1-alpha-scripts.zip`（或仓库 `scripts/`）中的 `desert_sand_collector.mcs`（3.2）替换脚本目录里的旧文件后点 **Refresh**；已有 30 个参数设置保留；若脚本目录为空，先按 §4 复制完整 `scripts/` 再 Refresh → Import Selected |
| 设置 `debug=true` 后日志仍没有详细进度 | 确认修改的是当前运行脚本的 `debug` 参数；`debug=false` 时脚本 `log.info`/`log.debug` 与宿主任务诊断（含 v3.2 卸货返回/中断日志）不会写入日志（警告/错误、`Started`/`Stopped` 与少量状态行仍会记录） |
