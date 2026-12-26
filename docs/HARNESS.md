# nullCost Harness 运作手册

本仓库采用 **I-T-E-S-F** 工程 Harness 架构，确保任意新 Session / Agent 都能快速冷启动、遵循硬底线、通过自动化反馈闭环逐条交付。

## 1. 六大核心组件

| 组件 | 文件/目录 | 职责 |
| --- | --- | --- |
| **I (Instructions)** | `AGENTS.md` + `.githooks/` + `scripts/check-guards.ps1` | 100~150 行根约束 + 不可绕过的自动化红线拦截 |
| **T (Tools)** | `scripts/adb-safe.ps1`, `scripts/verify-device.ps1`, `scripts/setup-emulator.ps1`, `scripts/start-emulator.ps1`, `scripts/init-release-keystore.ps1` | JDK 17、Android SDK 35、白名单 ADB、一键真机验证、按需 `aosp_atd` 仿真器与仓库外正式签名密钥初始化 |
| **E (Environment)** | `scripts/env.ps1`, `gradle.properties` | 统一环境变量（Windows 全落 `E:\Android\`；兼容 Linux GitHub Actions Runner）、可选镜像开关、日志目录 `.harness/logs/` |
| **S (Status)** | 各子模块 `AGENTS.md`、`PROGRESS.md`、`docs/`（含 `docs/RELEASE_GUIDE.md`） | 模块不变契约 + 跨 Session 进度 + 架构/数据/发布 SOP 文档 |
| **F (Feedback)** | `scripts/fast-gate.ps1`, `scripts/slow-gate.ps1`, `scripts/verify-release-apk.ps1`, `.github/workflows/release.yml` | 快门禁 + 慢门禁 + Release 审计门禁 + 云端自动发布流水线（日志统一落盘 `.harness/logs/`） |
| **Cold Start & Queue** | `init.ps1` / `init.sh`, `feature_list.json` | `<2s` 只读冷启动 + 原子化 One-by-One 任务闭环 |

## 2. 标准单次 Session 工作流（One-by-One）

```text
1. 冷启动:    pwsh -File ./init.ps1        (或 ./init.sh)
2. 定位任务:  取 feature_list.json 中第一条 passes=false 的任务，阅读对应模块 AGENTS.md
3. 增量开发:  仅实现当前任务范围，边改边跑定向快门禁：
              pwsh -File ./scripts/fast-gate.ps1 -Module :<module>
4. 全量验证:  完成编码后跑全量快门禁：
              pwsh -File ./scripts/fast-gate.ps1
              若该条目 gate_level == "slow" 或涉及 Manifest/UI/设备交互，再跑慢门禁：
              pwsh -File ./scripts/slow-gate.ps1
5. 状态收口:  全部通过后将对应条目的 passes 置为 true，更新 PROGRESS.md
6. 原子提交:  git add & git commit -m "feat(<scope>): [<ID>] <summary>"
```

## 3. 快慢门禁分层

### 快门禁（`scripts/fast-gate.ps1`）
- **开发期必跑**，支持 `-Module :core:parser` 定向提速与全量收口：
  1. `scripts/check-guards.ps1`：静态安全与架构红线扫描；
  2. `ktlintCheck` + `detekt`：代码风格与静态缺陷检查；
  3. Kotlin 编译 + JVM 单元测试 + Robolectric Compose UI 测试。
- 失败时只向终端输出精简定位信息，完整 Gradle 日志保存在 `.harness/logs/fast-gate-*.log`。

### 慢门禁（`scripts/slow-gate.ps1`）
- **按需 / 里程碑 / Manifest 与设备能力闭环时触发**：
  1. 编译 `assembleDebug`；
  2. 使用 `aapt2 dump permissions` 终检 APK 二进制，确保零 `INTERNET` / `ACCESS_NETWORK_STATE` 权限；
  3. 参数 `-ApkOnly` 可在无设备/未装仿真器时完成前两步校验；
  4. 完整模式下通过 `scripts/adb-safe.ps1` 优先检测已连真机（支持 `-PhysicalOnly` 严禁回落仿真器，或 `-Serial <id>` 显式锁机）；若无真机且未传 `-PhysicalOnly`，则自动启动 `E:\Android\avd` 下的无头 `aosp_atd` 仿真器，安装 `com.nullcost.app.debug`、启动主 Activity、检查 `logcat` 崩溃日志与机端 `dumpsys` 零联网权限，结束后自动关闭由其拉起的仿真器。

### 真机（实机）验证入口（`scripts/verify-device.ps1`）
- 当需要连接实体安卓手机进行验证时，**必须遵循** [`docs/REAL_DEVICE_VERIFICATION.md`](./REAL_DEVICE_VERIFICATION.md)：
  - 预检连接、授权状态、`API >= 26` 与包隔离：`pwsh -File ./scripts/verify-device.ps1 -CheckOnly`
  - 一键构建、`aapt2` 静态审计、安全安装冷启动、机端崩溃与零联网权限双检：`pwsh -File ./scripts/verify-device.ps1`
  - 严禁静默回落仿真器，并严格将所有写操作限定在 `com.nullcost.app.debug`。

## 4. 仿真器安装、启动与注意事项

### 常用指令
- **首次按需安装（需用户明确批准）**：
  ```powershell
  pwsh -File ./scripts/setup-emulator.ps1 -ConfirmInstall
  ```
  组件严格安装到 `E:\Android\Sdk\emulator`、`E:\Android\Sdk\system-images\android-35\aosp_atd\x86_64` 与 `E:\Android\avd\nullcost_api35_atd.avd`，并自动将 `config.ini` 配置为交互友好的手机参数（`1080×2400`、`420 dpi`、`4G RAM`、`4 vCPU`、`hw.gpu.enabled=yes`、`hw.keyboard=yes`）。
- **启动可交互窗口并安装拉起 `nullCost`**：
  ```powershell
  pwsh -File ./scripts/start-emulator.ps1 -InstallAndLaunch
  ```
  - 加 `-Build`：先执行 `:app:assembleDebug` 再安装拉起。
  - 加 `-Headless`：以无头模式启动（`-no-window -no-audio -gpu swiftshader_indirect`）。
  - 若已有 `emulator-*` 在线，脚本会自动复用而不会重复拉起第二个实例。
- **优雅关闭仿真器**：
  ```powershell
  adb -s emulator-5554 emu kill
  ```

### 关键注意事项与排障
1. **`aosp_atd` 窗口模式黑屏陷阱（核心）**：
   - `aosp_atd`（Automated Test Device）镜像为无头自动化测试默认设置 `debug.hwui.drawing_enabled=0`（跳过像素绘制），直接拉起 GUI 窗口会显示纯黑屏且 `screencap` 全黑。
   - `scripts/start-emulator.ps1` 在非 `-Headless` 模式下启动完成后会自动执行 `adb root`、`setprop debug.hwui.drawing_enabled 1` 与亮度设置，确保画面正常渲染。
   - 若手动通过 `emulator.exe` 冷启动该 AVD，需在系统 `sys.boot_completed=1` 后手动补执行：
     ```powershell
     adb -s emulator-5554 root
     adb -s emulator-5554 shell setprop debug.hwui.drawing_enabled 1
     ```
2. **GPU 渲染模式选择**：
   - 窗口交互模式默认使用 `-gpu auto`（宿主机存在独立显卡/Vulkan 驱动时自动走硬件加速）；
   - 无头慢门禁（`scripts/slow-gate.ps1`）使用 `-gpu swiftshader_indirect`，避免依赖宿主机桌面会话。
3. **快照与冷启动稳定性**：
   - 统一传入 `-no-boot-anim -no-snapshot-save`，避免残留损坏快照导致启动卡死或黑屏。
4. **Agent / 子 Shell 进程生命周期注意**：
   - 在自动化 Agent 会话中，普通非守护子命令退出时会回收其子进程树，导致刚拉起的仿真器窗口被立刻关闭。
   - 需要持续留存桌面窗口供人工交互时，必须使用独立进程（用户终端直接运行 `scripts/start-emulator.ps1`，或 Agent 通过守护进程模式拉起），关闭时优先使用 `adb -s <serial> emu kill`。
5. **与慢门禁的协同**：
   - 运行 `pwsh -File ./scripts/slow-gate.ps1` 时，如果已有真机或已启动的仿真器在线，慢门禁会直接复用当前目标且**不会**在结束时关闭它；仅当无设备在线、由慢门禁自行拉起无头仿真器时才会在结束时自动回收。

## 5. 安全与防误删红线（`scripts/check-guards.ps1`）

1. **零联网**：禁止在任何 Manifest/源码中声明 `INTERNET`、`ACCESS_NETWORK_STATE` 或引入网络客户端。
2. **禁止破坏性迁移**：Room 配置禁止出现 `fallbackToDestructiveMigration`。
3. **禁止浮点金额**：金额相关字段/参数禁止使用 `Float` / `Double`。
4. **禁止未授权删除**：源码中禁止裸调 `File.delete()` / `deleteRecursively()` / `DocumentFile.delete()`（仅允许在缓存或回收站用户二次确认路径通过 `// SAFETY_ALLOW_DELETE: <reason>` 显式放行并接受审计）。
5. **模块依赖方向**：严格校验 `build.gradle.kts`，禁止反向依赖与 `:feature:*` 互依。
6. **清单完整性**：校验 `feature_list.json` JSON 合法性及必填字段。

## 6. Git Hooks

首次拉取或初始化后运行一次：
```powershell
pwsh -File ./scripts/setup-hooks.ps1
```
- `commit-msg`：强校验 `<type>(<scope>): [<ID>] <summary>` 格式。
- `pre-commit`：秒级执行 `check-guards.ps1` 与敏感密钥文件防提交检查。
- `pre-push`：执行全量 `fast-gate.ps1`。

## 7. Release 发布门禁与版本迭代规范

完整操作步骤与零基础 Secrets 配置见 [`docs/RELEASE_GUIDE.md`](./RELEASE_GUIDE.md)。所有正式包与内测包（`beta` / `rc`）发布均遵循以下可复用闭环：

1. **单密钥终身制与隔离**：正式包与内测包统一使用仓库外 `E:\Android\signing\nullcost-release.jks` 签名（包名 `com.nullcost.app`），与 `com.nullcost.app.debug` 物理隔离；绝不提交密钥或 `keystore.properties`。
2. **版本演进与 Tag 对齐**：`app/build.gradle.kts` 中的 `versionCode` 必须严格单调递增，Git Tag 必须严格等于 `v<versionName>`（如 `v1.0.0-beta.1` → `v1.0.0-beta.2` → `v1.0.0`）。
3. **Release 审计门禁（`scripts/verify-release-apk.ps1`）**：
   - 本地与 CI 均校验：Tag 与 `versionName` 一致 → R8 混淆与资源压缩通过 → `aapt2` 验证 `package=com.nullcost.app` 且零网络权限 → ZIP 校验仅含真机架构（`arm64-v8a`、`armeabi-v7a`，无 `x86`/`x86_64`）→ `apksigner` 验签 → 生成 `SHA256SUMS.txt`；日志统一写入 `.harness/logs/release-gate-*.log`。
   - 无本地密钥时可传 `-AllowUnsigned` 执行 R8 预检。
4. **首次及大改 R8 真机烟测**：首次启用 R8 或变更序列化/Room/ML Kit 依赖时，必须先将本地签名后的 Release APK 安装到实体手机验证核心流程（记账、截图 OCR、备份恢复、隐私锁），再推送 Tag。
5. **CI 自动发布（`.github/workflows/release.yml`）**：
   - 推送 `v*.*.*` Tag 自动复用跨平台 `scripts/check-guards.ps1` 与全量快门禁、从 4 个 Secrets 还原密钥签发 Release APK、上传 90 天 R8 `mapping.txt` Artifact，并创建 GitHub Release。
   - Tag 含 `-`（如 `-beta.1`、`-rc.1`）自动标记为 **Pre-release**，正式 Tag 自动设为 **Latest**；发布说明优先读取 `docs/releases/<tag>.md`，缺省回退 GitHub 自动生成变更列表。
