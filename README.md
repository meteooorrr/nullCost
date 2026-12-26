<p align="center">
  <a href="README.md">简体中文</a> |
  <a href="docs/README-EN.md">English</a>
</p>

<div align="center">

# nullCost

**100% 纯离线 Android 个人收支与资产记账应用——零摩擦记录、整数分精确对账、数据完全归你所有。**

[![Version](https://img.shields.io/badge/version-v1.0.0--beta.1-blue.svg)](https://github.com/meteooorrr/nullCost/releases)
[![Download](https://img.shields.io/badge/download-APK%20(Releases)-2ea44f.svg?logo=android&logoColor=white)](https://github.com/meteooorrr/nullCost/releases)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--35)-3DDC84.svg?logo=android&logoColor=white)](app/build.gradle.kts)
[![Offline](https://img.shields.io/badge/network-100%25%20离线%20(零网络权限)-success.svg)](app/src/main/AndroidManifest.xml)
[![Stack](https://img.shields.io/badge/Kotlin%202.0-Jetpack%20Compose%20%7C%20Material%203-7F52FF.svg?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Progress](https://img.shields.io/badge/V1%20功能进度-31%2F31%20全部通过-brightgreen.svg)](feature_list.json)
[![License](https://img.shields.io/badge/license-MIT-orange.svg)](LICENSE)

</div>

---

**nullCost** 是一款隐私优先、严格纯离线的原生 Android 个人记账与资产管理应用，基于 Kotlin 与 Jetpack Compose（Material 3）构建。应用**零网络权限**、**零统计埋点/广告/云同步**，全链路采用 `Long` 整数分（`Money`）避免任何浮点对账误差，并将导出文件规范透明地保存在本地 `Documents/NullCost/` 目录中。

> **当前进度**：**V1（`1.0.0`）全部 `31 / 31` 项规划功能已落地并验收通过**（覆盖纯 JVM 单测、Robolectric Compose UI 测试、静态隐私与架构守卫、APK 零网络权限双检、Android 35 仿真器全流程巡检及 Android 14 物理真机端到端实测），当前进入公开内测 **`v1.0.0-beta.1`** 阶段。

## 下载安装（内测版）

- **APK 下载入口**：前往 [GitHub Releases](https://github.com/meteooorrr/nullCost/releases) 下载对应版本的 `nullCost-v1.0.0-beta.1.apk`（附带 `SHA256SUMS.txt` 校验文件；内测阶段为 Pre-release，转正发布 `v1.0.0` 后将启用 `/releases/latest` 直达链接）。
- **兼容与安全**：支持 Android 8.0+（`arm64-v8a` / `armeabi-v7a`），包名 `com.nullcost.app`，零网络权限；后续 `beta.2` 与正式版 `v1.0.0` 沿用同一签名密钥，直接覆盖安装即可无损保留全部数据。
- **安装提示**：首次侧载安装请按系统提示允许“安装未知来源应用”，建议开启后在「设置 → 数据与备份」绑定 `Documents/NullCost/`。

## 界面演示

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/ledger-dark.png" width="210" alt="首页流水（暗色模式）" /><br />
      <sub><b>首页流水（暗色模式）</b><br />按日分组汇总与回收站角标</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/privacy-mask.png" width="210" alt="隐私小眼睛遮罩" /><br />
      <sub><b>隐私小眼睛遮罩</b><br />全局金额一键脱敏为 ****</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/ocr-confirm.png" width="210" alt="截图离线 OCR 识别" /><br />
      <sub><b>截图离线 OCR 识别</b><br />内置 ML Kit 与本地纠偏词典</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/stats-charts.png" width="210" alt="多维度图表统计" /><br />
      <sub><b>收支趋势与分类占比</b><br />Canvas 折线图、环形图与排行</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/assets-overview.png" width="210" alt="净资产与账户明细" /><br />
      <sub><b>净资产与账户明细</b><br />资产/负债/存款计划/借支台账</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/bill-import.png" width="210" alt="历史账单导入向导" /><br />
      <sub><b>历史账单导入向导</b><br />微信/支付宝解析、查重与分类映射</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/saf-backup.png" width="210" alt="SAF 规范目录与迁移备份" /><br />
      <sub><b>SAF 目录与换机迁移备份</b><br />年度 CSV 与 SHA-256 完整备份</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/exported-report.png" width="210" alt="导出高清 PNG 统计报表" /><br />
      <sub><b>导出高清 PNG 报表</b><br />含同比环比、趋势、占比与日历热力图</sub>
    </td>
  </tr>
</table>

## 已实现与支持功能

### 1. 日常记账与流水管理
- **手动快捷记账**：支持**支出、收入、转账、还信用卡/花呗**四种类型，4 列快捷分类图标网格“点选即记”，支持自定义日期时间、备注、可选多标签与紧凑数字键盘。
- **账户混合联动**：记账时可不选账户；若选择账户则自动增减余额；转账与还款支持双边账户联动，且默认不计入日常收支统计。
- **首页按日分组流水**：按日期倒序展示，每天顶部展示当日收入、支出与结余汇总条，配套月度概览卡、月份快速切换器及详情查看/编辑能力。
- **退款冲抵与报销标记**：支持对已有支出登记全部或部分退款，统计按净支出冲抵且账户余额同步回退；支持标记“报销/不计入收支”避免虚增个人日常消费。
- **回收站防误删**：删除流水默认软删除进入回收站并安全回滚关联账户余额；支持一键恢复，仅在回收站经用户二次确认才可彻底删除，系统永不自动清空。
- **自定义分类与标签**：内置常用收支分类种子数据（升级不覆盖用户修改），支持新增/编辑名称、图标、颜色、排序与停用（不影响历史统计）；支持多标签管理及已归档标签的二次确认彻底删除。

### 2. 存款、负债、存款计划与借支台账
- **存款与负债账户明细**：支持银行卡、支付宝、微信、现金、信用卡、花呗及自定义等 9 类账户，负债账户可选记录信用额度、账单日、还款日与可用额度；支持归档、恢复，以及已归档账户经引用校验与二次确认后的彻底删除。
- **净资产汇总与手动余额校准**：顶部实时汇总总资产、总负债与净资产；支持对任意账户执行手动余额校准，自动生成独立 `BALANCE_ADJUSTMENT` 校准记录，绝不篡改历史流水且不计入日常消费。
- **多专项存款计划**：支持并行创建多个存款目标（目标名称、目标金额、目标日期、自由勾选计入账户），实时计算已存金额、完成进度百分比与剩余月均储蓄缺口。
- **借支台账（借出/借入）**：拆分“借出应收（别人欠我）”与“借入应付（我欠别人）”，支持分次还款核销、一键全额结清、可选联动账户资金流，并实时汇总至资产/负债明细与净资产。

### 3. 多维度可视化统计与高清报表导出
- **周/月/年多周期引擎**：支持周、月、年三态切换，并可自由回看任意往年/往月/往周（`1970–2100`），统一遵循净支出统计口径。
- **交互式收支趋势图与同比环比**：纯 Compose Canvas 绘制周/月/年折线图与柱状图，点击节点查看精确数值，并展示当期收支结余及同比/环比增减百分比卡片。
- **分类占比与月度每日分布**：提供支出/收入分类占比环形图与降序排行（点击可下钻查看分类明细），以及月度每日收支热力图/柱状图分布切换。
- **统计报表高清 PNG 导出**：离屏渲染 1080p 高清统计报表 PNG（完整遵循隐私小眼睛遮罩状态），支持写入 `Documents/NullCost/charts/` 或调用系统另存为保存。

### 4. 纯离线对话记账、截图 OCR 与本地自动纠偏
- **纯离线自然语言对话解析**：纯 JVM 中文口语解析器，支持单条及多条混合输入（如“午饭28 奶茶15”、“买菜 35.5 微信”、“昨天打车18”、“工资 8000 招商”），自动识别中文口语金额单位、相对/具体日期、收支方向、账户线索与备注。
- **微信/支付宝截图离线 OCR**：调用系统 Photo Picker 选图（不申请全部相册权限），内置纯离线 ML Kit 中文 OCR（`com.google.mlkit:text-recognition-chinese`，无 Play Services 下载依赖，已剔除传递性 `datatransport` 组件），结构化抽取支付成功页与账单详情页的金额、商户、时间、支付方式与方向。
- **批量确认卡片与本地纠偏学习**：解析结果先弹出可编辑确认卡片（支持一次确认多条）；用户更改分类后会立即写入本地关键词/商户纠偏词典并提示“已记住偏好”，后续自动按用户习惯归类。

### 5. 历史账单导入与按批次撤销
- **官方与自定义账单解析**：内置微信支付官方账单（CSV/XLSX）、支付宝官方账单（自动探测 UTF-8 与 GBK/GB18030 编码 CSV/XLSX）及自定义 CSV/XLSX 列映射引擎（支持多工作表及 XXE/ZIP 炸弹防护）。
- **智能查重与分类映射**：基于时间窗口、金额、方向与摘要相似度识别疑似重复项（默认勾选跳过），预览阶段支持将未知分类映射到已有分类或一键新建分类。
- **不改当前余额与按批次撤销**：历史账单导入默认仅补录流水、绝不回溯改动当前账户余额；每次导入记录批次号，支持在导入历史页一键整批软删除撤销。

### 6. 本地目录规范、换机迁移包与隐私锁
- **SAF 规范公开目录（只增不删）**：通过 Android SAF（`OPEN_DOCUMENT_TREE`）一次授权绑定 `Documents/NullCost/`，自动维护 `records/`、`backups/`、`charts/`、`imports/`、`receipts/` 五个子目录并提供健康检查，严格遵守只增不删原则。
- **按年份明文 CSV 导出**：按年份导出标准 UTF-8 BOM 明文 CSV（`records/2024.csv`、`2025.csv`...），Excel 打开无乱码。
- **一键换机迁移备份与校验恢复**：在 `backups/` 生成带时间戳与 SHA-256 校验和的完整迁移 ZIP 包（含全部 11 张 Room 数据表及回收站）；恢复前自动校验完整性，并在覆盖非空库前自动生成恢复前安全快照。
- **本地生物识别 / PIN 隐私锁与金额遮罩**：支持应用启动及切回前台自动锁定，支持指纹/面部（BiometricPrompt）与本地加盐 PBKDF2-HMAC-SHA256 PIN 兜底；提供全局小眼睛金额遮罩（`****`）与可选 `FLAG_SECURE` 防截屏/防最近任务缩略图泄漏开关。

## 里程碑进度

| 里程碑 | 核心内容 | 状态 |
| --- | --- | --- |
| **M0** | 工程 Harness 框架（`AGENTS.md`、静态守卫、快慢门禁、Git Hooks）与 10 模块 Gradle 骨架 | 已完成（`2/2`） |
| **M1** | 整数分核心模型、Room V1 数据库、Material 3 主题与小眼睛遮罩、分类标签、快捷记账、日汇总流水、退款冲抵、回收站 | 已完成（`8/8`） |
| **M2** | 存款与负债账户明细、净资产汇总与余额校准、多专项存款计划、借支台账与分次核销 | 已完成（`4/4`） |
| **M3** | 周/月/年统计引擎、趋势折线/柱图与同比环比、分类占比饼图/排行与月度热力图、高清 PNG 导出 | 已完成（`4/4`） |
| **M4** | 纯离线中文对话解析器、本地纠偏词典引擎、对话确认卡片交互、内置离线 ML Kit 截图 OCR | 已完成（`4/4`） |
| **M5** | 微信账单解析、支付宝 GBK/UTF-8 账单解析、自定义列映射与查重算法、历史账单导入向导与批次撤销 | 已完成（`4/4`） |
| **M6** | SAF `Documents/NullCost/` 目录管理、按年明文 CSV 导出、SHA-256 换机迁移备份/恢复、生物识别/PIN 隐私锁、V1 全链路验收 | 已完成（`5/5`） |

> 详细验收标准与历次验证记录见 [feature_list.json](feature_list.json) 与 [PROGRESS.md](PROGRESS.md)。

## 隐私与数据安全红线

- **零网络权限**：静态守卫严禁声明 `INTERNET` / `ACCESS_NETWORK_STATE`，[AndroidManifest.xml](app/src/main/AndroidManifest.xml) 显式使用 `tools:node="remove"` 剥离传递权限，并通过 `aapt2` 与真机 `dumpsys` 双重审计。
- **整数分精确计算**：全部金额字段与账本运算使用 `Money(cents: Long)`，杜绝 `Float` / `Double` 浮点误差。
- **严禁破坏性迁移**：Room 严禁调用 `fallbackToDestructiveMigration()`，所有表结构升级均需显式 `Migration` 并导出 Schema JSON。
- **永不自动删数据**：流水删除默认软删除进回收站，`Documents/NullCost/` 严格只增不删，静态守卫拦截未审批的物理删除 API。
- **Debug / Release 数据隔离**：Debug 构建强制追加 `.debug` 包名后缀（`com.nullcost.app.debug`），测试数据与正式数据物理隔离。

## 架构与目录结构

nullCost 采用严格的 10 模块单向依赖 DAG 与纯 Kotlin 构造器依赖注入（`AppContainer`，零 Hilt/Dagger/KAPT 开销）：

```text
nullCost/
├── app/                   # Layer 3：应用壳层、AppContainer DI、Compose 导航、隐私锁宿主、Manifest 权限剥离
├── feature/               # Layer 2：业务模块（严禁 feature 之间互相依赖）
│   ├── ledger/            #   快捷记账、对话记账、截图 OCR、首页日分组流水、退款冲抵、回收站
│   ├── stats/             #   多周期统计引擎、Compose Canvas 图表、高清 PNG 报表渲染与导出
│   ├── assets/            #   账户管理、净资产汇总、余额校准、存款计划、借支台账
│   └── settings/          #   分类与标签管理、历史账单导入向导、SAF 与迁移备份恢复、隐私锁设置
├── core/                  # Layer 1（Android Core）与 Layer 0（纯 JVM）
│   ├── model/             #   Layer 0（纯 JVM）：Money(Long 分)、领域模型与账本计算器
│   ├── parser/            #   Layer 0（纯 JVM）：对话解析、纠偏引擎、OCR 抽取、微信/支付宝/自定义账单解析与查重
│   ├── database/          #   Layer 1：Room V1 数据库、11 张表、DAO、Schema 导出与显式迁移注册
│   ├── storage/           #   Layer 1：SAF Documents/NullCost/ 管理、按年 CSV 导出、图表/凭证落盘、SHA-256 备份编解码
│   └── ui/                #   Layer 1：Material 3 主题、隐私小眼睛遮罩、MoneyText、DailySummaryBar 与通用弹窗
├── scripts/               # 自动化门禁与设备脚本（check-guards、fast-gate、slow-gate、adb-safe、verify-device、仿真器启动）
└── docs/                  # 架构规范、数据模型、Windows 命令行环境指南、Harness 门禁手册、真机验证 SOP 与截图资源
```

### 公开本地目录规范（`Documents/NullCost/`）

```text
Documents/NullCost/
├── records/    # 按年份同步的 UTF-8 BOM 明文 CSV（2024.csv, 2025.csv, 2026.csv）
├── backups/    # 带时间戳与 SHA-256 校验的换机迁移完整备份包（nullcost_backup_YYYYMMDD_HHMMSS.zip）
├── charts/     # 导出的周/月/年高清 PNG 统计报表（stats_YYYY_MM.png, stats_YYYY_Www.png, stats_YYYY.png）
├── imports/    # 待导入的历史微信/支付宝/自定义账单目录（可选放置）
└── receipts/   # 主动留存的记账截图凭证，按 receipts/YYYY/MM/ 分层存放
```

## 依赖环境

- **JDK**：JDK 17 LTS
- **Android SDK**：`compileSdk = 35`、`targetSdk = 35`、`minSdk = 26`、Build Tools `35.0.0`
- **构建工具**：Gradle `8.11.1` Wrapper、Android Gradle Plugin `8.7.3`、Kotlin `2.0.21`、KSP `2.0.21-1.0.28`
- **核心库**：
  - Jetpack Compose BOM `2024.12.01`、Material 3、Navigation Compose `2.8.5`
  - Room `2.6.1`（SQLite）、Kotlinx Coroutines `1.9.0`、Kotlinx Serialization JSON `1.7.3`
  - AndroidX Biometric `1.1.0`、DocumentFile `1.0.1`
  - 内置离线 ML Kit 中文文字识别 `16.0.1`
- **质量与测试**：ktlint `12.1.2`、detekt `1.23.7`、JUnit 4、Robolectric `4.14.1`、Compose UI Test

## 构建与验证

### 1. 环境准备

可使用 Android Studio，也可采用极简命令行方案（仅需 **JDK 17 + Android Command-line Tools**，无需安装 Android Studio）。Windows 详细配置指南见 [docs/ENV_SETUP.md](docs/ENV_SETUP.md)。

### 2. 克隆与冷启动检查

```powershell
git clone https://github.com/meteooorrr/nullCost.git
cd nullCost

# 检查工具链、Git Hooks 与项目状态
pwsh -File ./init.ps1

# （可选）启用本地 Git Hooks（commit-msg、pre-commit、pre-push）
pwsh -File ./scripts/setup-hooks.ps1
```

### 3. 运行快门禁（静态守卫 + 代码规范 + 编译 + 全部单测与 UI 测试）

```powershell
# 全量 10 模块快门禁
pwsh -File ./scripts/fast-gate.ps1

# 针对单个模块执行（如 :core:parser）
pwsh -File ./scripts/fast-gate.ps1 -Module :core:parser
```

### 4. 构建 Debug APK 与零联网审计

```powershell
# 构建 Debug APK（com.nullcost.app.debug）并执行 aapt2 零网络权限与包名审计
pwsh -File ./scripts/slow-gate.ps1 -ApkOnly

# 完整慢门禁：构建 + APK 审计 + 安全 ADB 安装、冷启动与日志/权限巡检
pwsh -File ./scripts/slow-gate.ps1

# 构建 Release APK（R8 压缩 + 零网络权限/ABI/签名审计 + SHA256SUMS.txt）
pwsh -File ./scripts/verify-release-apk.ps1

# 标准 Gradle 构建（Debug APK 产物位于 app/build/outputs/apk/debug/app-debug.apk）
./gradlew :app:assembleDebug
```

### 5. 真机与仿真器验证

```powershell
# 物理 Android 真机验证（仅锁定实体机，详见 docs/REAL_DEVICE_VERIFICATION.md）
pwsh -File ./scripts/verify-device.ps1

# 启动 Android 35 图形界面仿真器并自动编译安装启动
pwsh -File ./scripts/start-emulator.ps1 -Build -InstallAndLaunch
```

> 提示：若网络访问 Google/Maven Central 较慢，可在 Gradle 命令后附加 `-Pnullcost.useAliyunMirror=true` 启用镜像源。

## 项目文档

- [docs/README-EN.md](docs/README-EN.md) — English README（英文文档）
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 10 模块架构边界、`AppContainer` 装配与测试策略
- [docs/DATA_SCHEMA.md](docs/DATA_SCHEMA.md) — Room 数据表设计、迁移铁律与 `Documents/NullCost/` 目录规范
- [docs/ENV_SETUP.md](docs/ENV_SETUP.md) — Windows 轻量 Android 命令行开发环境配置指南
- [docs/HARNESS.md](docs/HARNESS.md) — 快慢门禁流水线、静态守卫与工程协作流程
- [docs/REAL_DEVICE_VERIFICATION.md](docs/REAL_DEVICE_VERIFICATION.md) — Android 实体真机验证标准操作规程（SOP）
- [docs/RELEASE_GUIDE.md](docs/RELEASE_GUIDE.md) — Release 发布规范、多机密钥备份、GitHub Actions Secrets 配置与发版清单

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
