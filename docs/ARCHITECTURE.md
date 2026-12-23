# nullCost 工程架构规范

## 1. 不可变底层契约

| 维度 | 固定值 | 说明 |
| --- | --- | --- |
| Application ID | `com.nullcost.app` | Debug 版追加 `.debug`（`com.nullcost.app.debug`）实现物理数据隔离 |
| Min / Compile / Target SDK | `26` / `35` / `35` | Android 8.0+ 原生支持 `java.time` 与现代生物识别 |
| 语言与 UI | Kotlin 2.0 + Jetpack Compose + Material 3 | 单 Activity 架构，Compose Navigation 驱动 |
| 数据库 | Room (SQLite) | 严禁破坏性迁移，强制导出 Schema |
| 依赖注入 | 纯 Kotlin `AppContainer` | 构造器注入，零注解生成开销，快门禁编译最快、单测替换假实现最直接 |
| 离线 OCR | `com.google.mlkit:text-recognition-chinese`（内置版） | 零 Play Services 依赖，纯 AOSP 离线运行；Manifest 显式移除网络权限 |
| 金额表示 | `Money(cents: Long)` | 单位为分，杜绝浮点对账误差 |

## 2. 10 模块分层与严格依赖 DAG

```text
Layer 3 (Shell)     :app
                      │
        ┌─────────────┼─────────────┬─────────────┐
        ▼             ▼             ▼             ▼
Layer 2 :feature:     :feature:     :feature:     :feature:
(Feat)   ledger        stats         assets        settings
        │             │             │             │
        └──────┬──────┴──────┬──────┴──────┬──────┘
               ▼             ▼             ▼
Layer 1 :core:database  :core:storage  :core:ui    :core:parser (Layer 0 JVM)
               │             │             │             │
               └─────────────┴──────┬──────┴─────────────┘
                                    ▼
Layer 0 (JVM)                  :core:model
```

### 强约束规则
- **Layer 0（纯 JVM）**：`:core:model` 与 `:core:parser` 使用 `kotlin("jvm")`，**零 Android SDK 依赖**，单测亚秒级执行。
- **Layer 1（Android Core）**：`:core:database`、`:core:storage`、`:core:ui` 只允许依赖 `:core:model`，彼此不交叉耦合。
- **Layer 2（Feature）**：`:feature:*` 只允许依赖 `:core:*`，**严禁 feature 之间直接依赖**；跨页面跳转通过 `:app` 的导航路由与轻量参数完成。
- **Layer 3（App Shell）**：`:app` 负责 `AppContainer` 组装、导航宿主、隐私锁外壳以及 `AndroidManifest.xml` 权限裁剪。

## 3. 测试策略

1. **纯 JVM 单元测试**（`:core:model`、`:core:parser`、各模块 ViewModel/UseCase）：极速运行，覆盖金额计算、对话解析、账单导入、查重、纠偏词典、净资产与统计口径。
2. **Robolectric + Compose UI 测试**（`:core:database`、`:core:storage`、`:core:ui`、`:feature:*`）：无需启动仿真器即可在快门禁验证 Room SQL、Compose 渲染与交互。
3. **设备/无头仿真器慢门禁**（`:app`）：验证真实 APK 零联网权限、安装、冷启动与无崩溃运行。
