# `:core:parser` Module Contract

## Role
Layer 0 pure-JVM offline parsing & intelligence engine:
- Natural-language chat quick-entry parser (single & multi-item Chinese input).
- Offline OCR structured receipt text extractor (WeChat / Alipay payment & bill pages).
- Local keyword/merchant auto-correction dictionary matcher.
- WeChat / Alipay / custom CSV & XLSX bill importers and duplicate detection.

## Dependency Rules
- **Allowed project dependencies**: `:core:model` ONLY.
- **Forbidden**: Any Android plugin/SDK imports (keep tests sub-second pure JVM).

## Invariants
- 100% offline deterministic logic; zero network calls.
- All parsed amounts MUST output `Money` (`Long` cents), never `Float`/`Double`.
- Must handle UTF-8 BOM (WeChat) and GBK/GB18030 (Alipay) cleanly.

## Verification
- Targeted fast gate: `pwsh -File ./scripts/fast-gate.ps1 -Module :core:parser`
