# nullCost 实机（真机）验证标准作业手册（SOP）

本文档是 `nullCost` 进行 **Android 真机验证** 的唯一权威操作规范。每当需要对 UI 交互、权限隔离、系统适配、SAF 存储、离线 OCR、生物识别或里程碑收口进行真机验证时，开发者与 Agent 均应严格按本文档步骤执行。

---

## 1. 适用时机与不可违反的安全红线

### 何时必须执行实机验证
- 里程碑（`M1`~`M6`）阶段性验收或重要 UI/导航交互重构后；
- 涉及真实硬件/系统能力的功能：离线 ML Kit OCR、相册选图、SAF 目录持久化授权（`Documents/NullCost/`）、生物识别锁、状态栏/手势导航避让、亮暗主题与系统字体缩放；
- 需要向用户交付可亲自体验的真实手机安装包前。

### 硬性安全红线（由脚本与门禁强制执行）
1. **Debug 物理隔离**：真机验证只能安装 `com.nullcost.app.debug`，绝不覆盖、清理或卸载正式版 `com.nullcost.app`。
2. **白名单 ADB 包装**：禁止对真机裸跑 `adb uninstall`、`adb shell pm clear` 或 `adb shell rm`；所有写操作必须经由 `scripts/adb-safe.ps1` 或 `scripts/verify-device.ps1`（硬编码锁定 `com.nullcost.app.debug`）。
3. **零联网双重审计**：
   - 安装前：由 `aapt2 dump permissions` 静态终检 APK 二进制；
   - 安装后：由 `adb-safe.ps1 -Action verify-permissions` 在真机端执行 `dumpsys package com.nullcost.app.debug`，二次确认零 `INTERNET` / `ACCESS_NETWORK_STATE` 权限。
4. **零外部存储破坏**：验证脚本绝不向手机 `/sdcard` 写入或删除文件；截屏与日志取证全部通过只读方式直接流式落盘到宿主机 `.harness/logs/`。
5. **严禁静默回落仿真器**：执行真机验证时使用 `scripts/verify-device.ps1`（或 `scripts/slow-gate.ps1 -PhysicalOnly`），若真机未就绪则明确报错并给出修复指引，绝不偷偷切回仿真器假装通过。

---

## 2. 真机连接准备

### 主路径：USB 数据线连接（推荐）
1. **开启开发者选项**：手机进入「设置 → 关于手机」，连续点击「版本号 / 系统版本」7 次，直至提示已进入开发者模式。
2. **开启 USB 调试**：进入「设置 → 系统/更多设置 → 开发者选项」，打开 **USB 调试**。
3. **国产 ROM 专项授权（按品牌核对）**：
   - **小米 / Redmi（HyperOS / MIUI）**：需同时开启 **USB 调试**、**USB 安装**、**USB 调试（安全设置）**；安装时若弹出确认框，在手机上点「继续安装」。
   - **OPPO / 一加 / 真我（ColorOS / OxygenOS）**：连接 USB 后选「传输文件」，在开发者选项开启 **禁止权限监控**（部分机型为「停用权限监控」）。
   - **vivo / iQOO（OriginOS）**：开启 USB 调试及 **允许通过 USB 安装应用**。
   - **华为 / 荣耀（HarmonyOS / MagicOS）**：开启 USB 调试及 **“仅充电”模式下允许 ADB 调试**，建议关闭「监控 ADB 安装应用」。
   - **三星（One UI）/ Google Pixel**：开启 USB 调试即可。
4. **连接电脑并授权**：用支持数据传输的 USB 线连接电脑，解锁手机屏幕，在弹出的「允许 USB 调试吗？」对话框勾选 **一律允许使用这台计算机进行调试** 并点「允许」。
5. **执行预检**：
   ```powershell
   pwsh -File ./scripts/verify-device.ps1 -CheckOnly
   ```
   看到 `[PREFLIGHT PASS]` 并输出机型、Android 版本（需 `API >= 26`）与包隔离状态即可进入第 3 节。

### 备选路径：Android 11+ 无线调试（免数据线）
当手头无数据线或需脱离桌面测试时，确保手机与电脑处于**同一局域网**：
1. 手机进入「开发者选项 → 无线调试」并打开开关。
2. **首次配对**：点击「使用配对码配对设备」，记录配对 IP/端口与 6 位配对码，在 PowerShell 执行：
   ```powershell
   adb pair <手机IP>:<配对端口>
   # 按提示输入 6 位配对码
   ```
3. **建立连接**：返回「无线调试」主界面查看连接 IP 与端口（注意与配对端口不同），执行：
   ```powershell
   adb connect <手机IP>:<连接端口>
   ```
4. **执行预检**：
   ```powershell
   pwsh -File ./scripts/verify-device.ps1 -CheckOnly
   ```
   （结束后可执行 `adb disconnect <手机IP>:<连接端口>` 断开无线连接。）

---

## 3. 标准 6 步实机验证 SOP

```text
Step 1 预检真机      -> pwsh -File ./scripts/verify-device.ps1 -CheckOnly
Step 2 一键部署复核  -> pwsh -File ./scripts/verify-device.ps1 [-RunFastGate] [-Serial <id>]
Step 3 零联网机端核查 -> 系统「应用信息 → 权限」核对零网络权限 + 可选飞行模式实测
Step 4 手工交互验收  -> 照第 4 节基线清单 + 本次变更增量项逐条实操
Step 5 异常只读取证  -> 若遇崩溃/UI异常，导出日志与截屏至 .harness/logs/
Step 6 收尾与记录    -> 保留/清理 Debug 数据 + 更新 PROGRESS.md 记录机型与结果
```

### Step 1：真机连接预检
```powershell
pwsh -File ./scripts/verify-device.ps1 -CheckOnly
```
- 核对要点：
  - 目标设备非 `emulator-*`；
  - 状态为已授权（若显示 `unauthorized`，请解锁手机并点击「允许 USB 调试」）；
  - `ApiLevel >= 26`（Android 8.0+）；
  - `com.nullcost.app`（正式版）状态明确标识为 untouched。

### Step 2：一键构建、静态审计、安全安装与运行时复核
```powershell
# 标准实机部署与自动复核（推荐）
pwsh -File ./scripts/verify-device.ps1

# 可选参数组合：
# -RunFastGate   : 部署前先跑全量快门禁（check-guards + ktlint + detekt + 全模块单测）
# -SkipBuild     : 复用已编译的 app/build/outputs/apk/debug/app-debug.apk
# -SkipInstall   : 手机端已手动装好 Debug APK（如 OEM 拦截 adb install 时），直接执行拉起与机端双检
# -CleanInstall  : 显式清空 com.nullcost.app.debug 旧测试数据后冷启动（默认保留数据）
# -Serial <id>   : 同时接入多台真机时指定目标序列号
# -CaptureLog    : 启动校验后自动保存一份完整 logcat 到 .harness/logs/
# -Screenshot    : 启动校验后自动截屏保存到 .harness/logs/
```
也可以在自动化慢门禁中强制锁定真机：
```powershell
pwsh -File ./scripts/slow-gate.ps1 -PhysicalOnly
```
**通过标准**：终端输出 `[REAL-DEVICE AUTOMATED CHECKS PASS]`，包含：
- `aapt2` 静态审计：`package=com.nullcost.app.debug`，零 `INTERNET` / `ACCESS_NETWORK_STATE`；
- `adb-safe.ps1 install` 与 `launch` 成功；
- `logcat-check` 确认进程存活且零 Fatal 崩溃；
- `verify-permissions` 确认真机端 `dumpsys package com.nullcost.app.debug` 零联网权限。

### Step 3：机端零联网与离线实证
1. 在手机「系统设置 → 应用管理 → nullCost（Debug）」查看权限页：确认**未申请网络访问权限**。
2. （推荐）打开手机**飞行模式**后再执行第 4 节手工操作，验证所有功能 100% 离线流畅运行。

### Step 4：照表执行手工交互验收
参照下方 **第 4 节（当前 M1 基线清单）** 及 **第 5 节（后续里程碑增量项）** 在真机上亲自操作。

### Step 5：异常取证（发现问题时执行）
无需在手机端装任何工具，直接从宿主机只读采集到 `.harness/logs/`：
```powershell
# 1. 检查是否发生未捕获崩溃
pwsh -File ./scripts/adb-safe.ps1 -Action logcat-check -Serial <serial>

# 2. 导出完整设备日志（落盘 .harness/logs/device-logcat-*.log）
pwsh -File ./scripts/adb-safe.ps1 -Action capture-logcat -Serial <serial>

# 3. 截取当前真机屏幕（落盘 .harness/logs/device-screen-*.png，不写手机存储）
pwsh -File ./scripts/adb-safe.ps1 -Action screenshot -Serial <serial>
```

### Step 6：验证收尾与安全清理
根据需要三选一（所有清理仅影响 `com.nullcost.app.debug`，绝不触碰正式版或公共目录）：
```powershell
# 选项 A：保留测试包与测试数据以便后续继续体验（无需操作）

# 选项 B：仅清空 Debug 包测试数据，保留安装包
pwsh -File ./scripts/adb-safe.ps1 -Action clear-debug -Serial <serial>

# 选项 C：卸载 Debug 测试包
pwsh -File ./scripts/adb-safe.ps1 -Action uninstall-debug -Serial <serial>
```
并在 `PROGRESS.md` 中简明记录本次真机型号、Android/API 版本、验证范围与结论。

---

## 4. M1 基线手工回归清单（覆盖已实现能力 `F-001`~`F-006`）

> 每次真机验证时按需勾选；若执行增量功能验证，除勾选对应新功能外，建议至少快扫「系统级 + 首页核心流 + 进程重启持久化」。

### A. 安装隔离、系统适配与主题（`H-002` + `F-003`）
- [ ] **应用可见与独立**：桌面出现独立 Debug 应用图标，冷启动无白屏卡死、无闪退。
- [ ] **全面屏与边到边避让**：顶部状态栏/挖孔区、底部手势指示条/导航栏与底部 4 个 Tab（记账 / 统计 / 资产 / 设置）无重叠遮挡。
- [ ] **亮暗模式切换**：切换手机系统深色模式，Material 3 配色与文字对比度清晰可读。
- [ ] **零联网核查**：系统应用信息页确认无网络权限；开启飞行模式后全程无异常。

### B. 分类与标签管理（`F-004`）
- [ ] **默认种子数据**：进入「设置 → 分类管理」，确认首次启动自动生成 12 个支出分类与 6 个收入分类，图标与配色正常显示。
- [ ] **分类增改排序停用**：新增 1 个自定义分类（自定义名称/图标/颜色）、修改排序、停用后可恢复；返回记账页确认变更即时生效。
- [ ] **标签管理**：进入「设置 → 标签管理」，新增与编辑标签，记账页可选中该标签。

### C. 手动快捷记账与混合联动（`F-005`）
- [ ] **四种类型切换**：在「记账」页点「记一笔」进入快捷记账页，验证「支出 / 收入 / 转账 / 还款」四类型切换顺畅。
- [ ] **快捷分类网格点选即记**：输入带小数金额（如 `12.34`、`0.05`）后点击分类图标直接入账，数字键盘无卡顿、无浮点精度误差（如 `12.34` 不会显示为 `12.339999`）。
- [ ] **附加属性**：测试修改日期/时间、填写备注、挂载标签，以及「不选账户」的轻量记账流程。

### D. 首页按日分组流水、汇总与编辑（`F-006`）
- [ ] **按日倒序分组与日汇总条**：首页流水按日期倒序分组，每日顶部 `DailySummaryBar` 的当日支出/收入/结余与明细笔数严格对齐（精确到分）。
- [ ] **月汇总与月份切换**：月汇总卡片数据正确；点击 `<` / `>` 切换上月/下月，点击年月标题打开选择弹窗并测试「回到本月」。
- [ ] **详情弹窗与编辑回写**：点击某笔流水打开详情弹窗，进入编辑页修改金额/分类/备注并保存，首页列表与日/月汇总即时重算。
- [ ] **系统返回键/侧滑手势**：在快捷记账页、编辑页等二级子页面触发系统返回手势，正确返回首页而非直接退出 App。

### E. 全局小眼睛隐私遮罩与数据持久化（`F-003` + `F-002` + `F-006`）
- [ ] **全局隐私遮罩**：点击顶部小眼睛开关，首页月汇总、日汇总、单笔金额、详情弹窗、编辑页及 Snackbar 中的金额全部切换为 `****`；再次点击完整恢复。
- [ ] **冷重启持久化**：从系统最近任务列表彻底划掉 `nullCost` 进程后重新打开，已录入流水、编辑记录与自定义分类/标签完整留存，未丢失、未重复初始化种子。

---

## 5. 后续里程碑（M1 后续 ~ M6）实机专项扩展模板

随着后续功能落地，在此处按里程碑补充真机专属验收项：

| 里程碑 | 功能 ID | 真机必测专项 |
| --- | --- | --- |
| **M1 后续** | `F-007`~`F-008` | 退款冲抵原支出与余额回退、报销/不计入收支标记、软删除入回收站及回收站恢复/二次确认彻底清除 |
| **M2 资产** | `F-009`~`F-012` | 多账户（储蓄/支付宝/微信/信用卡/花呗）余额校准、净资产总览、借支部分归还、存款计划与隐私遮罩 |
| **M3 统计** | `F-013`~`F-016` | 多周期图表触控交互流畅度、无失真高清长图导出至 `Documents/NullCost/Charts/` 并在系统相册可见 |
| **M4 离线识别** | `F-017`~`F-020` | 真实微信/支付宝/美团支付截图选图、纯离线（飞行模式）ML Kit 中文 OCR 速度与准确率、本地纠偏词典命中 |
| **M5 账单导入** | `F-021`~`F-024` | 真实大体积微信/支付宝 CSV 账单通过 SAF 选择导入、编码识别、自动查重与按批次一键撤销 |
| **M6 迁移与隐私** | `F-025`~`F-029` | SAF `Documents/NullCost/` 持久化目录权限重启不丢失、ZIP 全量迁移包导出/新机还原、系统指纹/面容隐私锁 |

---

## 6. 常见实机故障排查表（FAQ）

| 现象 / 报错 | 常见原因 | 解决方案 |
| --- | --- | --- |
| `verify-device.ps1` 提示 `state: unauthorized` | 手机未点允许 USB 调试授权弹窗，或锁屏挡住了弹窗 | 解锁手机屏幕，点击「允许 USB 调试」并勾选「一律允许」；若无弹窗，拔插数据线或在开发者选项点击「撤销 USB 调试授权」后重连 |
| `verify-device.ps1` 提示 `state: offline` | 数据线接触不良、仅充电线或无线调试端口已变更 | 更换支持传输数据的 USB 线并切换连接模式为「传输文件」；无线调试需重新 `adb connect <ip>:<新端口>` |
| `INSTALL_FAILED_USER_RESTRICTED` 或 `adb install` 45 秒超时无弹窗 | 国产 ROM（如 OPPO/一加 ColorOS 14 `OplusPackageInstallInterceptManager`、小米/HyperOS）拦截了命令行静默安装 | 1) 开启开发者选项「禁止权限监控」/「USB 安装」并关闭安全安装检测；2) 若固件仍静默拦截，走安全兜底路径：<br>`pwsh -File ./scripts/adb-safe.ps1 -Action push-debug-apk -Serial <serial> -ApkPath app\build\outputs\apk\debug\app-debug.apk`<br>在手机「文件管理 → 下载」点 `nullcost-debug.apk` 安装后，执行：<br>`pwsh -File ./scripts/verify-device.ps1 -SkipBuild -SkipInstall -Serial <serial>` |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 手机上已有不同电脑 debug keystore 签名的 `com.nullcost.app.debug` | 运行 `pwsh -File ./scripts/adb-safe.ps1 -Action uninstall-debug -Serial <serial>` 卸载旧 Debug 包后重装 |
| `adb server version doesn't match` | 电脑存在多份不同版本的 `adb.exe` | 检查 `(Get-Command adb).Source` 仅指向 `E:\Android\Sdk\platform-tools\adb.exe`，执行 `adb kill-server` 后重试 |
| 真机与仿真器同时在线 | `emulator-5554` 正在后台运行 | `verify-device.ps1` 会自动忽略 `emulator-*`；若跑 `slow-gate.ps1`，建议加 `-PhysicalOnly` 或 `-Serial <真机序列号>` |
| 冷启动正常但手机息屏看不到界面 | 设备处于锁屏状态，Activity 被锁屏遮挡 | 解锁手机屏幕即可看到已拉起的 `nullCost` 首页 |
