# nullCost Release 发布指南（可复用 SOP）

本指南固化了 `nullCost` 从**内测版（Pre-release）**到**正式版（Latest Release）**的完整发布流程，涵盖本地密钥初始化、多机安全备份、GitHub Actions 全自动签发与 R8 混淆排障。

---

## 1. 核心原则

1. **单密钥终身制**：内测版（如 `v1.0.0-beta.1`）与正式版（`v1.0.0`）**必须使用同一把正式 `.jks` 密钥**签名，绝不要把 `app-debug.apk` 发给内测用户。
2. **数据隔离与无损覆盖升级**：
   - 正式/内测包包名：`com.nullcost.app`
   - 本地开发调试包包名：`com.nullcost.app.debug`（可同时安装在同一台手机上互不干扰）
   - 只要**包名相同 + 签名密钥相同 + `versionCode` 严格递增**，用户直接覆盖安装即可无损保留所有账单、账户与备份配置。
3. **密钥绝不入库**：签名密钥统一存放在仓库外（Windows 默认 `E:\Android\signing\nullcost-release.jks`），根目录 `keystore.properties` 已被 `.gitignore` 与 `.githooks/pre-commit` 双重拦截。
4. **真机架构瘦身单包**：Release 构建仅打包 `arm64-v8a` 与 `armeabi-v7a`（剔除模拟器 `x86` / `x86_64` 原生库），保持单一 APK 让用户无需纠结选包；Debug 构建保留全架构兼容本地模拟器。
5. **Pre-release 与 Latest 自动判定**：
   - Tag 含 `-`（如 `v1.0.0-beta.1`、`v1.0.0-rc.1`）→ GitHub Actions 自动勾选 **Pre-release**。
   - 正式 Tag（如 `v1.0.0`、`v1.0.1`）→ 自动勾选 **Latest**。

---

## 2. 首次初始化签名密钥与多机安全备份

### 2.1 在本机生成密钥（仅需做一次）

在仓库根目录打开 PowerShell 运行：

```powershell
pwsh -File ./scripts/init-release-keystore.ps1
```

脚本会引导你：
1. **亲自输入强密码**（至少 8 位，输入过程静默不回显、不进日志、不经聊天记录）；
2. 在仓库外生成 `E:\Android\signing\nullcost-release.jks`（RSA 4096，PKCS12，有效期 10000 天）；
3. 在仓库根目录生成已被忽略的 `keystore.properties`；
4. 在 `E:\Android\signing\ANDROID_KEYSTORE_BASE64.txt` 生成单行 Base64 字符串（并自动尝试复制到剪贴板）。

> **警告**：如果 `nullcost-release.jks` 丢失，已经安装该应用的手机将**无法再通过覆盖安装升级**！

### 2.2 多机器安全备份与恢复

生成后**立刻**把以下 4 项存入你的密码管理器（Bitwarden / 1Password / KeePassXC）或加密离线 U 盘：
- 附件：`nullcost-release.jks`
- `storePassword` / `keyPassword`（PKCS12 模式下二者相同）
- `keyAlias`（默认 `nullcost-release`）

换到另一台开发机时：
- **日常发版**：无需在本机放密钥，直接推 Tag 让 GitHub Actions 云端签发即可。
- **需要在新电脑本地打 Release 包真机调试**：从密码管理器把 `.jks` 放到仓库外目录（如 `E:\Android\signing\nullcost-release.jks`），再在仓库根目录手动创建 `keystore.properties`（注意路径用正斜杠 `/`）：
  ```properties
  storeFile=E:/Android/signing/nullcost-release.jks
  storePassword=<你的密码>
  keyAlias=nullcost-release
  keyPassword=<你的密码>
  ```
- 若以后需要重新导出 Base64 文本，运行：
  ```powershell
  pwsh -File ./scripts/init-release-keystore.ps1 -ExportBase64Only
  ```

---

## 3. 首次配置 GitHub 公开仓库与 Actions 4 个 Secrets

1. **公开仓库（如需要对外直接下载）**：
   - 打开 GitHub 仓库 → **Settings** → 拉到底部 **Danger Zone** → **Change repository visibility** → 切换为 **Public**。
2. **添加 4 个加密 Secrets**（即使仓库设为 Public，Secrets 也对所有人完全不可见）：
   - 打开 GitHub 仓库 → **Settings** → 左侧菜单 **Secrets and variables** → **Actions** → 点击 **New repository secret**。
   - 依次新建以下 4 个条目：

| Secret Name | 填写内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `E:\Android\signing\ANDROID_KEYSTORE_BASE64.txt` 中的整段单行 Base64 字符串 |
| `ANDROID_KEYSTORE_PASSWORD` | 生成 `.jks` 时设置的强密码 |
| `ANDROID_KEY_ALIAS` | `nullcost-release`（或你自定义的 `-KeyAlias`） |
| `ANDROID_KEY_PASSWORD` | 与 `ANDROID_KEYSTORE_PASSWORD` 相同的强密码 |

3. **清理临时 Base64 文件**：确认 4 个 Secret 保存完毕后，手动删除 `E:\Android\signing\ANDROID_KEYSTORE_BASE64.txt`。
4. **（可选）安全演练**：在 GitHub **Actions** → **Release Android APK** → **Run workflow**，保持 `publish_release = false`，即可先做一次不公开发布的云端演练，确认绿色通过。

---

## 4. 每次发布新版本的标准 5 步 Checklist

适用于 `v1.0.0-beta.1` → `v1.0.0-beta.2` → `v1.0.0` → `v1.0.1` 的所有版本迭代：

1. **更新版本号**（[app/build.gradle.kts](../app/build.gradle.kts)）：
   - `versionCode` 严格 `+1`（例如 `1` → `2` → `3`）；
   - `versionName` 改为目标版本（例如 `"1.0.0-beta.2"` 或 `"1.0.0"`）。
   - 参考节奏：
     | 阶段 | `versionCode` | `versionName` | Git Tag | Release 类型 |
     | --- | --- | --- | --- | --- |
     | 内测第 1 版 | `1` | `1.0.0-beta.1` | `v1.0.0-beta.1` | Pre-release |
     | 内测修复版 | `2` | `1.0.0-beta.2` | `v1.0.0-beta.2` | Pre-release |
     | 正式稳定版 | `3` | `1.0.0` | `v1.0.0` | Latest |
   - **当发布第一个正式版 `v1.0.0` 时**，顺手把 `README.md` 与 `docs/README-EN.md` 的下载链接升级为 `https://github.com/meteooorrr/nullCost/releases/latest`（Pre-release 期间该链接会返回 404，所以内测期指向 `/releases`）。
2. **编写发布说明**（可选但推荐）：
   - 新增 `docs/releases/v<versionName>.md`。若未创建，GitHub Actions 会自动回退为 `--generate-notes` 自动汇总提交列表。
3. **本地全量校验与真机烟测**：
   ```powershell
   pwsh -File ./scripts/fast-gate.ps1
   pwsh -File ./scripts/verify-release-apk.ps1
   ```
   - 产物位于 `app/build/outputs/release-dist/nullCost-v<versionName>.apk` 与 `SHA256SUMS.txt`；日志位于 `.harness/logs/release-gate-*.log`。
   - **首次开启 R8 或改动 Room / Kotlinx Serialization / ML Kit 依赖后，务必先将该正式签名 APK 安装到实体手机实测**：记账（含对话记账）、截图离线 OCR、换机备份与恢复、隐私锁/指纹解锁，确保零闪退。
   - 若本机暂未配置密钥，可运行 `pwsh -File ./scripts/verify-release-apk.ps1 -AllowUnsigned` 做 R8 预检。
4. **提交并推送到 `master`**：
   ```powershell
   git add <改动文件>
   git commit -m "chore(app): [H-001] prepare release v<versionName>"
   git push origin master
   ```
5. **打 Tag 并推送触发自动发布**：
   ```powershell
   git tag -a v<versionName> -m "Release v<versionName>"
   git push origin v<versionName>
   ```
   - 推送后打开 GitHub 仓库 **Actions** 页面等待 **Release Android APK** 跑绿；
   - 完成后刷新仓库主页右侧 **Releases**，即可看到新版本、发布说明、`nullCost-v<versionName>.apk` 与 `SHA256SUMS.txt`。

> **提示**：不要删除或强推已发布的 Git Tag；发现问题请递增 `versionCode` 发下一个新版本（如 `beta.2` 或 `v1.0.1`）。

---

## 5. R8 混淆崩溃排查（`mapping.txt`）

Release 构建开启了 `isMinifyEnabled = true` 与 `isShrinkResources = true`，崩溃堆栈中的类名/方法名会被混淆。

1. GitHub Actions 每次发布都会把 `app/build/outputs/mapping/release/mapping.txt` 保存为 Workflow Artifact（名称 `r8-mapping-<tag>`，保留 **90 天**）。
2. 若内测用户反馈崩溃堆栈，先下载对应版本的 `mapping.txt`，再使用 Android SDK 自带的 `retrace` 还原可读堆栈：
   ```powershell
   E:\Android\Sdk\cmdline-tools\latest\bin\retrace.bat mapping.txt stacktrace.txt
   ```
