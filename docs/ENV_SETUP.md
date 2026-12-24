# nullCost 安卓本地轻量开发与打包环境配置指南（Windows）

本文档适用于 **不安装庞大的 Android Studio**，仅通过 **JDK 17 + Android Command-line Tools + Gradle** 在本地编译打包原生 Android（Kotlin + Jetpack Compose）APK，并直接通过 `adb` 安装到真机测试的方案。

> **本机现状核对**
> - `git`：已安装（`D:\Git\cmd\git.exe`）
> - `adb`：已安装（`E:\platform-tools\adb.exe`，版本 `37.0.1`）
> - `winget`：已安装
> - 磁盘空间：D 盘剩余 ~926 GB，E 盘剩余 ~675 GB
> - 需补充安装：**JDK 17**、**Android Command-line Tools** 及最小 SDK 编译组件（总占用约 **1.5 ~ 2.0 GB**）

---

## 一、推荐目录规划（全部放非系统盘）

为避免占用 C 盘并方便以后管理或清理，建议统一放在 `E:\Android\` 下（若偏好 D 盘，将下文所有 `E:\Android` 替换为 `D:\Android` 即可）：

```text
E:\Android\
├── jdk-17\                     # JDK 17 LTS
├── gradle-home\                # Gradle 缓存目录（可选，避免依赖下到 C:\Users\...\.gradle）
└── Sdk\                        # ANDROID_HOME 根目录
    ├── cmdline-tools\
    │   └── latest\             # 必须有 latest 这一层目录！
    │       ├── bin\sdkmanager.bat
    │       └── lib\
    ├── platforms\              # 编译目标平台（android-35）
    ├── build-tools\            # 构建工具（35.0.0）
    └── platform-tools\         # SDK 自带 adb/fastboot
```

---

## 二、安装步骤

### 步骤 1：安装 JDK 17（LTS）

Android Gradle Plugin（AGP 8.x / 9.x）与 `sdkmanager` 均以 **JDK 17** 为标准基准版本。推荐下载 **ZIP 绿色解压版**，完全可控、不写 C 盘。

1. 打开 Eclipse Temurin 官方下载页（任选其一）：
   - 官方页面：<https://adoptium.net/temurin/releases/?version=17&os=windows&arch=x64&package=jdk>
   - 清华镜像（国内更快）：<https://mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/windows/>
2. 下载 **`OpenJDK17U-jdk_x64_windows_hotspot_17.x.x_x.zip`**（注意选 `jdk` 而不是 `jre`，选 `.zip` 而不是 `.msi`）。
3. 解压后，把最里层的 `jdk-17.x.x+x` 文件夹重命名/移动到：
   ```text
   E:\Android\jdk-17
   ```
4. **确认路径正确**：检查 `E:\Android\jdk-17\bin\java.exe` 是否存在（不要多套一层 `jdk-17\jdk-17.x.x\bin`）。

---

### 步骤 2：下载并解压 Android Command-line Tools

1. 打开 Android 官方下载页，滚动到页面下方的 **“仅限命令行工具（Command line tools only）”**：
   - 国内直连官方站（推荐）：<https://developer.android.google.cn/studio#command-line-tools-only>
   - 国际官方站：<https://developer.android.com/studio#command-line-tools-only>
2. 下载 Windows 平台压缩包：`commandlinetools-win-xxxxxxxx_latest.zip`（约 150 MB）。
3. 创建目录 `E:\Android\Sdk\cmdline-tools\latest\`。
4. 将压缩包内 `cmdline-tools\` 里的全部内容（`bin`、`lib`、`NOTICE.txt`、`source.properties`）解压到 `latest` 目录中。
5. **关键核对**：必须确保以下文件存在，否则 `sdkmanager` 会报错 `Could not determine SDK root`：
   ```text
   E:\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat
   ```

---

### 步骤 3：配置 Windows 环境变量

以下二选一即可（推荐方式 A，一条 PowerShell 脚本完成用户级变量设置，无需管理员权限）。

#### 方式 A：PowerShell 命令设置（推荐）

打开 PowerShell，复制执行：

```powershell
# 1. 设置核心环境变量（用户级）
[Environment]::SetEnvironmentVariable("JAVA_HOME", "E:\Android\jdk-17", "User")
[Environment]::SetEnvironmentVariable("ANDROID_HOME", "E:\Android\Sdk", "User")
[Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", "E:\Android\Sdk", "User")
# 可选：将 Gradle 缓存也放到 E 盘，避免占用 C 盘空间
[Environment]::SetEnvironmentVariable("GRADLE_USER_HOME", "E:\Android\gradle-home", "User")

# 2. 追加到用户 Path（自动去重）
$currentPath = [Environment]::GetEnvironmentVariable("Path", "User")
$entriesToAdd = @(
    "E:\Android\jdk-17\bin",
    "E:\Android\Sdk\cmdline-tools\latest\bin",
    "E:\Android\Sdk\platform-tools"
)
$pathList = @()
if ($currentPath) {
    $pathList = $currentPath.Split(';', [System.StringSplitOptions]::RemoveEmptyEntries)
}
foreach ($entry in $entriesToAdd) {
    if ($pathList -notcontains $entry) {
        $pathList += $entry
    }
}
[Environment]::SetEnvironmentVariable("Path", ($pathList -join ';'), "User")
Write-Host "环境变量已写入，请关闭当前窗口并重新打开一个 PowerShell 验证！" -ForegroundColor Green
```

#### 方式 B：图形界面手动设置

1. 按 `Win + S` 搜索 **“编辑账户的环境变量”** 打开。
2. 在上方 **用户变量** 中点击“新建”，依次添加：
   - 变量名 `JAVA_HOME` → 变量值 `E:\Android\jdk-17`
   - 变量名 `ANDROID_HOME` → 变量值 `E:\Android\Sdk`
   - 变量名 `ANDROID_SDK_ROOT` → 变量值 `E:\Android\Sdk`
   - 变量名 `GRADLE_USER_HOME` → 变量值 `E:\Android\gradle-home`（可选）
3. 双击用户变量中的 **`Path`** → 新建并加入以下三条：
   - `%JAVA_HOME%\bin`
   - `%ANDROID_HOME%\cmdline-tools\latest\bin`
   - `%ANDROID_HOME%\platform-tools`
4. 一路点“确定”保存。

> **重要**：配置完环境变量后，**必须关闭并重新打开一个新的 PowerShell 窗口**才会生效。

---

### 步骤 4：安装最小编译组件

重新打开 PowerShell 后，依次执行（最新版 `cmdline-tools` 已内置新版 `android` CLI，包名使用 `/` 分隔）：

```powershell
# 1. 验证 Java 与 Android CLI 是否就绪
java -version
android --version

# 2. 同意全部 SDK 许可协议（按提示一路输入 y 并回车）
sdkmanager --licenses

# 3. 仅安装编译 APK 必需的最小组件（约 1.2~1.5 GB，不含模拟器）
android sdk install platforms/android-35 build-tools/35.0.0 platform-tools
```

> **提示**：新版 Android CLI 首次运行时会在 `C:\Users\你的用户名\.android\` 缓存约 258 MB 的 CLI 运行时与 `adbkey`（固定开销，不会随项目增长），而所有 SDK 平台和构建工具本体均严格安装在 `E:\Android\Sdk\`。

---

### 步骤 5：安卓手机真机调试或本地仿真器准备

#### 方式 A：安卓手机真机调试（推荐）

1. **开启开发者选项**：手机「设置 → 关于手机」，连续点击「版本号 / 系统版本」7 次，直到提示已开启开发者模式。
2. **开启 USB 调试**：进入「设置 → 系统/更多设置 → 开发者选项」，打开 **USB 调试**。
   - **小米 / Redmi（HyperOS / MIUI）**：需额外开启 **USB 安装** 和 **USB 调试（安全设置）**。
   - **OPPO / vivo / 荣耀 / 华为**：建议关闭“监控 ADB 安装应用”或连接时选择“文件传输”模式并在弹窗允许安装。
3. **验证连接**：用数据线连接手机与电脑，在手机弹出的“允许 USB 调试吗？”对话框勾选“一律允许”并确认，随后在 PowerShell 执行：
   ```powershell
   adb devices
   ```
   看到类似 `<设备序列号>    device` 即表示连接成功。随后可直接运行工程预检与一键部署脚本（完整真机 SOP、Android 11+ 无线调试与手工验收清单见 `docs/REAL_DEVICE_VERIFICATION.md`）：
   ```powershell
   pwsh -File ./scripts/verify-device.ps1 -CheckOnly
   pwsh -File ./scripts/verify-device.ps1
   ```

#### 方式 B：按需安装轻量本地仿真器（全部落盘 `E:\Android\`）

若无真机或需要本机快速验证 UI，可使用仓库内置脚本安装 Android 35 `aosp_atd` 仿真器（约 `2.5 ~ 3.5 GB`，全部安装在 `E:\Android\Sdk` 与 `E:\Android\avd`）：

```powershell
# 1. 安装 emulator + android-35 aosp_atd 镜像并创建 AVD（自动配置 1080x2400 / 4G RAM / GPU auto）
pwsh -File ./scripts/setup-emulator.ps1 -ConfirmInstall

# 2. 启动桌面仿真器窗口并自动安装拉起 nullCost 调试版（自动修复 aosp_atd 默认黑屏开关）
pwsh -File ./scripts/start-emulator.ps1 -InstallAndLaunch

# 3. 结束测试时优雅关闭仿真器
adb -s emulator-5554 emu kill
```

> **注意**：`aosp_atd` 镜像默认关闭 HWUI 绘制（`debug.hwui.drawing_enabled=0`），若不使用 `scripts/start-emulator.ps1` 而是手动运行 `emulator.exe`，冷启动后需执行 `adb -s emulator-5554 root` 与 `adb -s emulator-5554 shell setprop debug.hwui.drawing_enabled 1` 才能正常显示画面。更多排障细节见 `docs/HARNESS.md`。

---

## 三、环境配置完成自检脚本

全部步骤做完后，新开一个 PowerShell 窗口运行下面这段命令：

```powershell
Write-Host "=== 1. Java ===" -ForegroundColor Cyan
java -version
javac -version

Write-Host "`n=== 2. Env Vars ===" -ForegroundColor Cyan
Write-Host "JAVA_HOME        = $env:JAVA_HOME"
Write-Host "ANDROID_HOME     = $env:ANDROID_HOME"
Write-Host "GRADLE_USER_HOME = $env:GRADLE_USER_HOME"

Write-Host "`n=== 3. Installed Android SDK Packages ===" -ForegroundColor Cyan
sdkmanager --list_installed

Write-Host "`n=== 4. ADB ===" -ForegroundColor Cyan
(Get-Command adb).Source
adb version
adb devices
```

**达标标准**：
- `java -version` 和 `javac -version` 均输出 `17.x.x`。
- `ANDROID_HOME` 指向 `E:\Android\Sdk`。
- `sdkmanager --list_installed` 中能看到 `platforms;android-35` 和 `build-tools;35.0.0`。
- `adb version` 正常输出（若连了手机，`adb devices` 显示 `device`）。

---

## 四、后续开发时的常用命令速查（供参考）

项目代码创建后，无需安装 Gradle 本身（项目自带 `./gradlew` 包装脚本），常用命令仅 3 条：

```powershell
# 编译调试版 APK（输出到 app\build\outputs\apk\debug\app-debug.apk）
.\gradlew.bat assembleDebug

# 通过工程白名单安全脚本部署到已连接真机并校验零联网与无崩溃（推荐，严禁对非 debug 包裸跑 adb 写操作）
pwsh -File ./scripts/verify-device.ps1

# 编译正式发布版 APK（后续配置签名密钥后使用）
.\gradlew.bat assembleRelease
```

---

## 五、常见问题排查（FAQ）

1. **运行 `sdkmanager` 报 `Could not determine SDK root`**
   - 原因：解压路径不对，少了 `latest` 这一层目录。
   - 解决：确认路径为 `E:\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat`。

2. **运行 `adb` 报 `adb server version (xx) doesn't match this client (yy)`**
   - 原因：你电脑原本已有 `E:\platform-tools\adb.exe`，新装了 `E:\Android\Sdk\platform-tools\adb.exe` 后如果两套混用可能触发版本不一致警告。
   - 解决：在系统/用户 `Path` 中只保留其中一条（推荐保留 `E:\Android\Sdk\platform-tools`），执行 `adb kill-server` 后再 `adb devices` 即可。

3. **后续执行 `.\gradlew.bat` 首次下载依赖很慢**
   - 原因：Gradle 首次需要下载 Gradle 发行版和 Kotlin/Jetpack 依赖到 `GRADLE_USER_HOME`。
   - 解决：我们建项目时会在 `settings.gradle.kts` 中把官方仓库配好，也可按需在 `E:\Android\gradle-home\gradle.properties` 中配置本地 HTTP 代理或阿里云 Maven 镜像。

4. **不需要单独下载 Gradle 吗？**
   - 不需要。标准 Android 项目内置 `Gradle Wrapper`（`gradlew.bat`），首次编译时会自动下载与项目精确匹配的 Gradle 版本并缓存在 `E:\Android\gradle-home\` 中。
