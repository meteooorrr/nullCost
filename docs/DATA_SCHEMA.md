# nullCost 数据模型与本地目录规范

## 1. 双层本地存储设计

1. **内部存储（Room / SQLite）**：负责多年度毫秒级统计、筛选、关联查询与事务一致性。
   - 位置：App 私有目录（Debug 与 Release 因包名不同天然物理隔离）。
   - 升级铁律：严禁 `fallbackToDestructiveMigration()`，所有版本升级必须提供显式 `Migration` 并在 `core/database/schemas/` 留存 Schema JSON。
2. **公开规范目录（Android SAF `OPEN_DOCUMENT_TREE`）**：用户授权一次（推荐 `Documents/NullCost/`），文件管理器一眼可见，换机直接拷贝。
   - **只增不删铁律**：App 永不自动删除任何历史记录、备份包、图表或截图。

```text
Documents/NullCost/
├── records/    # 按年份同步的 UTF-8 BOM 明文 CSV（2024.csv, 2025.csv, 2026.csv）
├── backups/    # 换机迁移一键完整备份包（nullcost_backup_YYYYMMDD_HHMMSS.zip）
├── charts/     # 导出的周/月/年统计高清 PNG 图片
├── imports/    # 待导入的历史账单目录（可选放置）
└── receipts/   # 主动留存的记账截图附件，按 receipts/YYYY/MM/ 分层存放
```

## 2. 核心实体规划（M1~M6 逐步落地）

| 表名 | 说明 | 关键防错字段 |
| --- | --- | --- |
| `transactions` | 流水主表 | `amountCents: Long`, `type`, `excludeFromStats`, `refundOfId`, `importBatchId`, `deletedAt`（软删除） |
| `categories` | 一级快捷分类 | `type(EXPENSE/INCOME)`, `iconKey`, `colorArgb`, `sortOrder`, `archived` |
| `tags` / `transaction_tags` | 可选标签与多对多关联 | 支持跨分类多维打标 |
| `accounts` | 存款与负债账户 | `accountType`, `balanceCents: Long`, `isLiability`, `creditLimitCents`, `billingDay`, `dueDay`, `archived` |
| `savings_plans` / `plan_accounts` | 专项存款计划及计入账户 | `targetCents: Long`, `targetDateEpochDay`, 自由勾选账户 |
| `loans` / `loan_repayments` | 借出/借入台账与分次核销 | `direction(LEND/BORROW)`, `counterparty`, `principalCents`, `settled` |
| `correction_rules` | 本地纠偏词典 | `pattern`, `matchType(MERCHANT/KEYWORD)`, `targetCategoryId`, `hitCount` |
| `import_batches` | 历史导入批次审计 | `source(WECHAT/ALIPAY/CUSTOM)`, `fileName`, `importedCount`, `revertedAt` |

## 3. 统计口径约定

- **日常净支出** = `EXPENSE` 流水（未删除、未标不计入收支） − 关联 `REFUND` 冲抵金额。
- **内部资金流**（转账 `TRANSFER`、还信用卡/花呗 `DEBT_REPAYMENT`、余额校准 `BALANCE_ADJUSTMENT`）默认**不计入**日常收入与支出，仅按需影响账户余额。
- **历史导入**默认**仅补录流水，不回溯修改当前账户余额**。
