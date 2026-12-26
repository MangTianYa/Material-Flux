# 更新日志

本文件记录 Material Flux 各版本的功能更新、问题修复与工程变更。

## v1.3.2（2026-12-26）

### 版本概览
- **版本号**：`v1.3.2`（versionCode `6`）
- **变更范围**：`v1.3.1 → v1.3.2`
- **版本策略**：检测到修复或工程变更，自动递增修订号 (patch)：1.3.1 → 1.3.2
- **构建时间**：2026-12-26 19:49 UTC+8
- **代码统计**：共 `4` 次提交，涉及 `4` 个文件（`+590` / `-897` 行）

### 详细更新日志
#### 🐛 问题修复（1）
- **[ci]** preserve single-line commits when parsing git log in release_helper [skip release]（[`532cc9c`](https://github.com/MangTianYa/Material-Flux/commit/532cc9c2c60c6c228f3916b7b99591313a113a08) · MangTianYa · 2026-12-26）

#### 🧪 测试与构建（2）
- add clean Release build with Chinese changelog and auto publish to Releases（[`0378425`](https://github.com/MangTianYa/Material-Flux/commit/037842552d771fde7c4f4de3ac7ef34d4babaa44) · MangTianYa · 2026-12-26）
- enforce release keystore signing for official releases [skip release]（[`15bb423`](https://github.com/MangTianYa/Material-Flux/commit/15bb423e5ae1de68cb708617c47b62b971cb71da) · MangTianYa · 2026-12-26）

#### 📝 文档与其他（1）
- remove existing GitHub CI workflows for clean rewrite（[`278306f`](https://github.com/MangTianYa/Material-Flux/commit/278306f9f6c5432d29b2ba9b784582f66707733d) · MangTianYa · 2026-12-26）

### 涉及模块与文件
- **构建与发布配置**：`release.py`、`release_helper.py`、`ci-release.yml`、`release.yml`（4 个文件）

**完整代码对比**：[v1.3.1...v1.3.2](https://github.com/MangTianYa/Material-Flux/compare/v1.3.1...v1.3.2)

## v1.3.1（2026-12-26）

### 变更概览
- **版本**：`v1.3.1`（versionCode `5`）
- **变更范围**：`v1.3.0 → v1.3.1`
- **版本说明**：检测到修复或维护提交，自动递增修订号 (patch)：1.3.0 → 1.3.1
- **构建时间**：2026-12-26 19:35 UTC+8
- **变更统计**：本次发布无新增代码提交（重新构建或元信息更新）

### 详细更新日志
- 例行维护构建与打包验证。

### 涉及模块分布
- **界面与交互**：4 个文件
- **CI 与构建脚本**：2 个文件
- **数据与汇率引擎**：2 个文件
- **其他文件**：1 个文件

**完整代码对比**：[v1.3.0...v1.3.1](https://github.com/MangTianYa/Material-Flux/compare/v1.3.0...v1.3.1)

## v1.3.0（2026-12-26）

### 变更概览
- **版本**：`v1.3.0`（versionCode `4`）
- **变更范围**：`v1.2.0 → v1.3.0`
- **版本说明**：检测到新功能提交 (feat)，自动递增次版本号 (minor)：1.2.0 → 1.3.0
- **构建时间**：2026-12-26 19:24 UTC+8
- **变更统计**：共 `3` 次提交，涉及 `38` 个文件（`+3123` / `-248` 行）

### 详细更新日志
#### ✨ 新增功能（1）
- search UI, metals and crypto, CI/release workflows（[`ce6845f`](https://github.com/MangTianYa/Material-Flux/commit/ce6845f4f514de57471337d4897d19c79b0a474c) · MangTianYa · 2026-09-04）
  - Currency coverage 166 -> 190:
  - Add the four ISO 4217 precious-metal codes from api.gold-api.com, which
  - quotes USD per troy ounce, so a USD-based rate is the reciprocal.
  - Add 20 digital assets from Coinbase's keyless exchange-rates endpoint,
  - already USD-based. Curated by liquidity; the endpoint serves 600+

#### 🧪 测试与构建工程（1）
- use a PKCS12 release keystore with v2+v3 signing（[`8f17cdc`](https://github.com/MangTianYa/Material-Flux/commit/8f17cdcfb23ea7b040fa49a0ea4ce61e88e1be3e) · MangTianYa · 2026-09-04）
  - Default the store path to keystore/release.jks and the type to PKCS12;
  - JKS is a proprietary format keytool itself warns about. Enable v3
  - explicitly (it carries the rotation proof) and disable v1, which is only
  - consulted below API 24 and our minSdk floor is 24.
  - In CI, pass every secret through the environment rather than interpolating

#### 📝 文档与其他变更（1）
- relicense under GPL-3.0（[`b22fecb`](https://github.com/MangTianYa/Material-Flux/commit/b22fecb14d9e9da0c69a1530be660421b3d6679d) · MangTianYa · 2026-09-04）
  - The previous license was not in the SPDX list, so GitHub reported it as
  - NOASSERTION and tooling treated the project as unlicensed. It also rested
  - on a copyright claim that most jurisdictions do not grant for AI-generated
  - output, which undercuts the grant itself.
  - GPL-3.0 keeps derivatives open, so nobody can repackage this closed-source

### 涉及模块分布
- **界面与交互**：14 个文件
- **数据与汇率引擎**：11 个文件
- **CI 与构建脚本**：4 个文件
- **单元测试**：4 个文件
- **项目文档与许可**：3 个文件
- **其他文件**：1 个文件
- **计算与格式化工具**：1 个文件

**完整代码对比**：[v1.2.0...v1.3.0](https://github.com/MangTianYa/Material-Flux/compare/v1.2.0...v1.3.0)
