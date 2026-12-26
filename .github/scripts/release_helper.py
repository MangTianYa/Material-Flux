#!/usr/bin/env python3
"""
Release helper for Material Flux.

Handles:
1. Automatic semantic version bumping (auto / patch / minor / major / none / custom)
   and versionCode incrementing in app/build.gradle.kts.
2. Detailed Chinese changelog & GitHub Release notes generation from git history.
3. Optional synchronization of repository-level CHANGELOG.md.
"""

from __future__ import annotations

import argparse
import datetime
import os
import re
import subprocess
import sys
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

GRADLE_FILE = Path("app/build.gradle.kts")
CST = datetime.timezone(datetime.timedelta(hours=8))

SEMVER_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)(?:-[0-9A-Za-z.-]+)?$")
CONVENTIONAL_RE = re.compile(
    r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]+)\))?(?P<breaking>!)?:\s*(?P<desc>.+)$"
)
RELEASE_COMMIT_RE = re.compile(r"^chore\(release\):", re.IGNORECASE)

# Ordered display categories (Chinese)
CATEGORY_ORDER = [
    ("breaking", "破坏性变更"),
    ("feat", "新增功能"),
    ("fix", "问题修复"),
    ("perf_refactor", "性能优化与重构"),
    ("style", "界面与交互优化"),
    ("test_ci", "测试与构建工程"),
    ("docs_other", "文档与其他变更"),
]

CATEGORY_EMOJI = {
    "breaking": "💥",
    "feat": "✨",
    "fix": "🐛",
    "perf_refactor": "⚡",
    "style": "🎨",
    "test_ci": "🧪",
    "docs_other": "📝",
}

AREA_RULES = [
    ("数据与汇率引擎", ("app/src/main/java/com/anomaly/currency/data/",)),
    ("界面与交互", ("app/src/main/java/com/anomaly/currency/ui/", "app/src/main/java/com/anomaly/currency/MainActivity.kt", "app/src/main/res/")),
    ("计算与格式化工具", ("app/src/main/java/com/anomaly/currency/util/",)),
    ("单元测试", ("app/src/test/",)),
    ("CI 与构建脚本", (".github/", "gradle/", "build.gradle.kts", "app/build.gradle.kts", "settings.gradle.kts", "app/proguard-rules.pro")),
    ("项目文档与许可", ("README.md", "CHANGELOG.md", "DISCLAIMER.md", "LICENSE")),
]


@dataclass
class Commit:
    full_hash: str
    short_hash: str
    subject: str
    author: str
    date: str
    body: str
    commit_type: str
    scope: str
    breaking: bool
    description: str


def run_git(*args: str, check: bool = True) -> str:
    proc = subprocess.run(
        ["git", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if check and proc.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} failed: {proc.stderr.strip()}")
    return proc.stdout.strip()


def read_gradle_version() -> tuple[str, int]:
    text = GRADLE_FILE.read_text(encoding="utf-8")
    name_match = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    code_match = re.search(r"versionCode\s*=\s*(\d+)", text)
    if not name_match or not code_match:
        raise RuntimeError(f"Failed to read versionName/versionCode from {GRADLE_FILE}")
    return name_match.group(1), int(code_match.group(1))


def parse_semver(raw: str) -> tuple[int, int, int]:
    m = SEMVER_RE.match(raw.strip())
    if not m:
        raise ValueError(f"Invalid semantic version: {raw!r}")
    return int(m.group(1)), int(m.group(2)), int(m.group(3))


def latest_tag(exclude_tag: str | None = None) -> str:
    raw = run_git("tag", "--list", "v*", "--sort=-v:refname", check=False)
    tags = [line.strip() for line in raw.splitlines() if line.strip()]
    for tag in tags:
        if exclude_tag and tag == exclude_tag:
            continue
        return tag
    return ""


def collect_commits(prev_tag: str, head_ref: str = "HEAD") -> list[Commit]:
    rev_range = f"{prev_tag}..{head_ref}" if prev_tag else head_ref
    fmt = "%H%x1f%h%x1f%s%x1f%an%x1f%ad%x1f%b%x1e"
    raw = run_git(
        "log",
        "--no-merges",
        "--date=short",
        f"--format={fmt}",
        rev_range,
        check=False,
    )
    commits: list[Commit] = []
    for record in raw.split("\x1e"):
        record = record.strip("\r\n")
        if not record:
            continue
        parts = record.split("\x1f")
        if len(parts) < 5:
            continue
        full_hash, short_hash, subject, author, date = [p.strip() for p in parts[:5]]
        body = parts[5].strip() if len(parts) > 5 else ""
        if RELEASE_COMMIT_RE.match(subject):
            continue

        m = CONVENTIONAL_RE.match(subject)
        if m:
            ctype = m.group("type").lower()
            scope = (m.group("scope") or "").strip()
            breaking = bool(m.group("breaking")) or ("BREAKING CHANGE" in body)
            desc = m.group("desc").strip()
        else:
            ctype = "other"
            scope = ""
            breaking = "BREAKING CHANGE" in body
            desc = subject

        commits.append(
            Commit(
                full_hash=full_hash,
                short_hash=short_hash,
                subject=subject,
                author=author,
                date=date,
                body=body,
                commit_type=ctype,
                scope=scope,
                breaking=breaking,
                description=desc,
            )
        )
    return commits


def classify_commit(c: Commit) -> str:
    if c.breaking:
        return "breaking"
    if c.commit_type == "feat":
        return "feat"
    if c.commit_type == "fix":
        return "fix"
    if c.commit_type in ("perf", "refactor"):
        return "perf_refactor"
    if c.commit_type in ("style", "ui"):
        return "style"
    if c.commit_type in ("test", "build", "ci"):
        return "test_ci"
    return "docs_other"


def detect_auto_bump(commits: list[Commit]) -> tuple[str, str]:
    if any(c.breaking for c in commits):
        return "major", "检测到破坏性变更提交，自动递增主版本号 (major)"
    if any(c.commit_type == "feat" for c in commits):
        return "minor", "检测到新功能提交 (feat)，自动递增次版本号 (minor)"
    return "patch", "检测到修复或维护提交，自动递增修订号 (patch)"


def bump_semver(version: str, level: str) -> str:
    major, minor, patch = parse_semver(version)
    if level == "major":
        return f"{major + 1}.0.0"
    if level == "minor":
        return f"{major}.{minor + 1}.0"
    if level == "patch":
        return f"{major}.{minor}.{patch + 1}"
    return f"{major}.{minor}.{patch}"


def diff_stats(prev_tag: str, head_ref: str = "HEAD") -> tuple[int, int, int, dict[str, int]]:
    if prev_tag:
        raw = run_git("diff", "--numstat", prev_tag, head_ref, check=False)
    else:
        raw = run_git("log", "--numstat", "--pretty=format:", head_ref, check=False)

    files_seen: set[str] = set()
    added = 0
    deleted = 0
    area_counts: dict[str, set[str]] = defaultdict(set)

    for line in raw.splitlines():
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        ins_s, del_s, path = parts[0], parts[1], parts[2]
        if path in files_seen:
            continue
        files_seen.add(path)
        if ins_s.isdigit():
            added += int(ins_s)
        if del_s.isdigit():
            deleted += int(del_s)

        matched = False
        for area, prefixes in AREA_RULES:
            if any(path.startswith(prefix) or path == prefix for prefix in prefixes):
                area_counts[area].add(path)
                matched = True
                break
        if not matched:
            area_counts["其他文件"].add(path)

    return len(files_seen), added, deleted, {k: len(v) for k, v in area_counts.items()}


def write_github_output(values: dict[str, str]) -> None:
    out_path = os.environ.get("GITHUB_OUTPUT")
    if out_path:
        with open(out_path, "a", encoding="utf-8") as f:
            for key, val in values.items():
                if "\n" in val:
                    delim = "EOF_MATERIAL_FLUX"
                    f.write(f"{key}<<{delim}\n{val}\n{delim}\n")
                else:
                    f.write(f"{key}={val}\n")
    else:
        for key, val in values.items():
            print(f"{key}={val}")


def format_size(size_bytes: int) -> str:
    if size_bytes <= 0:
        return ""
    kb = size_bytes / 1024.0
    if kb < 1024.0:
        return f"{kb:.0f} KB"
    return f"{kb / 1024.0:.2f} MB"


def cmd_plan(args: argparse.Namespace) -> None:
    current_version, current_code = read_gradle_version()
    now = datetime.datetime.now(CST)
    date_compact = now.strftime("%Y%m%d")
    date_readable = now.strftime("%Y-%m-%d %H:%M UTC+8")

    mode = args.mode
    custom_version = (args.custom_version or "").strip()
    ref_tag = (args.ref_tag or "").strip()

    if mode == "tag":
        if not ref_tag:
            raise RuntimeError("--ref-tag is required when --mode=tag")
        expected_tag = f"v{current_version}"
        if ref_tag != expected_tag:
            raise RuntimeError(
                f"标签 {ref_tag} 与 app/build.gradle.kts 中的 versionName ({current_version}) 不一致"
            )
        prev = latest_tag(exclude_tag=ref_tag)
        next_version = current_version
        next_code = current_code
        should_bump = False
        bump_reason = f"由标签 {ref_tag} 触发发布，直接使用当前版本"
    else:
        prev = latest_tag()
        commits = collect_commits(prev)
        if custom_version:
            cleaned = custom_version.lstrip("vV")
            parse_semver(cleaned)
            next_version = cleaned
            should_bump = next_version != current_version
            next_code = current_code + 1 if should_bump else current_code
            bump_reason = f"使用手动指定的版本号 v{next_version}"
        elif mode == "none":
            next_version = current_version
            next_code = current_code
            should_bump = False
            bump_reason = "按配置保持当前版本号不变"
        elif mode in ("patch", "minor", "major"):
            next_version = bump_semver(current_version, mode)
            next_code = current_code + 1
            should_bump = True
            labels = {
                "patch": "修订号 (patch)",
                "minor": "次版本号 (minor)",
                "major": "主版本号 (major)",
            }
            bump_reason = f"按指定策略递增{labels[mode]}：{current_version} → {next_version}"
        else:
            # auto mode
            prev_ver = parse_semver(prev) if prev else None
            curr_ver = parse_semver(current_version)
            if prev_ver is not None and curr_ver > prev_ver:
                next_version = current_version
                next_code = current_code
                should_bump = False
                bump_reason = (
                    f"app/build.gradle.kts 中的版本 ({current_version}) 已高于最新标签 ({prev})，直接采用该版本"
                )
            else:
                level, reason = detect_auto_bump(commits)
                next_version = bump_semver(current_version, level)
                next_code = current_code + 1
                should_bump = True
                bump_reason = f"{reason}：{current_version} → {next_version}"

    tag = f"v{next_version}"
    apk_name = f"MaterialFlux-{next_version}-{date_compact}.apk"

    outputs = {
        "prev_tag": prev,
        "current_version": current_version,
        "current_code": str(current_code),
        "version": next_version,
        "code": str(next_code),
        "tag": tag,
        "should_bump": "true" if should_bump else "false",
        "bump_reason": bump_reason,
        "date": date_compact,
        "date_readable": date_readable,
        "apk": apk_name,
    }
    write_github_output(outputs)


def cmd_apply_bump(args: argparse.Namespace) -> None:
    new_version = args.version.strip().lstrip("vV")
    parse_semver(new_version)
    new_code = int(args.code)

    text = GRADLE_FILE.read_text(encoding="utf-8")
    updated, n_code = re.subn(
        r"(versionCode\s*=\s*)\d+",
        rf"\g<1>{new_code}",
        text,
        count=1,
    )
    updated, n_name = re.subn(
        r'(versionName\s*=\s*")[^"]+(")',
        rf'\g<1>{new_version}\g<2>',
        updated,
        count=1,
    )
    if n_code != 1 or n_name != 1:
        raise RuntimeError(f"Failed to update version fields in {GRADLE_FILE}")

    GRADLE_FILE.write_text(updated, encoding="utf-8")
    print(f"Updated {GRADLE_FILE}: versionName={new_version}, versionCode={new_code}")


def format_commit_body(body: str) -> list[str]:
    lines: list[str] = []
    for raw in body.splitlines():
        line = raw.strip()
        if not line:
            continue
        lower = line.lower()
        if lower.startswith(("signed-off-by:", "co-authored-by:", "reviewed-by:")):
            continue
        if line.startswith(("-", "*")):
            line = line[1:].strip()
        lines.append(f"  - {line}")
    return lines[:5]


def build_changelog_sections(
    version: str,
    code: str,
    tag: str,
    prev_tag: str,
    repo: str,
    date_readable: str,
    bump_reason: str,
    head_ref: str,
    include_release_footer: bool,
    commit_sha: str,
    apk_name: str,
    apk_size: int,
    sha256: str,
    signed_with_release_key: bool,
) -> tuple[str, str]:
    commits = collect_commits(prev_tag, head_ref=head_ref)
    file_count, added, deleted, area_counts = diff_stats(prev_tag, head_ref=head_ref)

    grouped: dict[str, list[Commit]] = defaultdict(list)
    for commit in commits:
        grouped[classify_commit(commit)].append(commit)

    repo_url = f"https://github.com/{repo}" if repo else ""
    range_label = f"{prev_tag} → {tag}" if prev_tag else f"初始版本 → {tag}"

    # ── Core Chinese changelog body (used both in CHANGELOG.md and Release notes)
    core_lines: list[str] = []
    core_lines.append("### 变更概览")
    core_lines.append(f"- **版本**：`v{version}`（versionCode `{code}`）")
    core_lines.append(f"- **变更范围**：`{range_label}`")
    if bump_reason:
        core_lines.append(f"- **版本说明**：{bump_reason}")
    core_lines.append(f"- **构建时间**：{date_readable}")
    if commits:
        core_lines.append(
            f"- **变更统计**：共 `{len(commits)}` 次提交，涉及 `{file_count}` 个文件（`+{added}` / `-{deleted}` 行）"
        )
    else:
        core_lines.append("- **变更统计**：本次发布无新增代码提交（重新构建或元信息更新）")
    core_lines.append("")

    core_lines.append("### 详细更新日志")
    if not commits:
        core_lines.append("- 例行维护构建与打包验证。")
        core_lines.append("")
    else:
        for key, label in CATEGORY_ORDER:
            items = grouped.get(key)
            if not items:
                continue
            emoji = CATEGORY_EMOJI[key]
            core_lines.append(f"#### {emoji} {label}（{len(items)}）")
            for c in items:
                scope_prefix = f"**[{c.scope}]** " if c.scope else ""
                if repo_url:
                    hash_ref = f"[`{c.short_hash}`]({repo_url}/commit/{c.full_hash})"
                else:
                    hash_ref = f"`{c.short_hash}`"
                core_lines.append(
                    f"- {scope_prefix}{c.description}（{hash_ref} · {c.author} · {c.date}）"
                )
                for detail_line in format_commit_body(c.body):
                    core_lines.append(detail_line)
            core_lines.append("")

    if area_counts:
        core_lines.append("### 涉及模块分布")
        for area, count in sorted(area_counts.items(), key=lambda kv: (-kv[1], kv[0])):
            core_lines.append(f"- **{area}**：{count} 个文件")
        core_lines.append("")

    if prev_tag and repo_url:
        core_lines.append(
            f"**完整代码对比**：[{prev_tag}...{tag}]({repo_url}/compare/{prev_tag}...{tag})"
        )
        core_lines.append("")

    changelog_entry = "\n".join(core_lines).strip() + "\n"

    # ── Full Release Notes (adds download, checksum, signature & disclaimer)
    release_lines = [changelog_entry.rstrip(), ""]
    if include_release_footer:
        release_lines.append("### 安装包与校验信息")
        if apk_name:
            size_str = format_size(apk_size)
            size_suffix = f"（{size_str}）" if size_str else ""
            release_lines.append(f"- **安装包**：`{apk_name}`{size_suffix}")
        if commit_sha:
            release_lines.append(f"- **提交哈希**：`{commit_sha}`")
        sign_note = (
            "正式 Release 签名（APK Signature Scheme v2 + v3）"
            if signed_with_release_key
            else "⚠️ 未配置正式签名密钥，当前使用 Debug 密钥签名（仅限测试，不可用于正式分发）"
        )
        release_lines.append(f"- **签名状态**：{sign_note}")
        release_lines.append("- **系统要求**：Android 7.0（API 24）及以上")
        if sha256:
            release_lines.append("")
            release_lines.append("SHA-256 校验和：")
            release_lines.append("```text")
            release_lines.append(sha256)
            release_lines.append("```")
        release_lines.append("")
        release_lines.append("### 汇率数据说明")
        release_lines.append(
            "以欧洲央行（ECB）每日参考汇率为基准，EUR → USD 重基在应用内完成以保留完整精度；"
            "长尾法币、贵金属与数字资产来自对应公开行情源。所有汇率为中间市场参考价，不含银行点差，仅供参考。"
        )
        release_lines.append("")

    return changelog_entry, "\n".join(release_lines).strip() + "\n"


def update_changelog_md(changelog_path: Path, tag: str, date_str: str, entry: str) -> None:
    header = "# 更新日志\n\n本文件记录 Material Flux 各版本的功能更新、问题修复与工程变更。\n"
    section_heading = f"## {tag}（{date_str}）"
    new_section = f"{section_heading}\n\n{entry.strip()}\n"

    if changelog_path.exists():
        existing = changelog_path.read_text(encoding="utf-8")
        if section_heading in existing:
            # Replace existing section for idempotency
            pattern = re.compile(
                rf"{re.escape(section_heading)}\n.*?(?=\n## v|\Z)",
                re.DOTALL,
            )
            updated = pattern.sub(new_section.rstrip(), existing, count=1)
        else:
            marker = "\n## "
            idx = existing.find(marker)
            if idx != -1:
                updated = (
                    existing[:idx].rstrip()
                    + "\n\n"
                    + new_section
                    + "\n"
                    + existing[idx + 1 :]
                )
            else:
                updated = existing.rstrip() + "\n\n" + new_section
    else:
        updated = header + "\n" + new_section

    changelog_path.write_text(updated, encoding="utf-8")


def cmd_changelog(args: argparse.Namespace) -> None:
    entry, release_notes = build_changelog_sections(
        version=args.version,
        code=args.code,
        tag=args.tag,
        prev_tag=args.prev_tag or "",
        repo=args.repo or "",
        date_readable=args.date_readable,
        bump_reason=args.bump_reason or "",
        head_ref=args.head_ref,
        include_release_footer=args.release_footer,
        commit_sha=args.commit_sha or "",
        apk_name=args.apk_name or "",
        apk_size=int(args.apk_size or 0),
        sha256=args.sha256 or "",
        signed_with_release_key=(args.signed_with_release_key == "true"),
    )

    if args.output:
        Path(args.output).write_text(release_notes, encoding="utf-8")
    else:
        print(release_notes)

    if args.update_changelog_file:
        date_short = datetime.datetime.now(CST).strftime("%Y-%m-%d")
        update_changelog_md(Path(args.update_changelog_file), args.tag, date_short, entry)

    if args.step_summary:
        summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary_path:
            with open(summary_path, "a", encoding="utf-8") as f:
                f.write(f"## Material Flux {args.tag} 构建与更新摘要\n\n")
                f.write(release_notes)
                f.write("\n")


def main() -> None:
    parser = argparse.ArgumentParser(description="Material Flux CI version & changelog helper")
    sub = parser.add_subparsers(dest="command", required=True)

    p_plan = sub.add_parser("plan", help="Compute target version and release metadata")
    p_plan.add_argument("--mode", choices=["auto", "patch", "minor", "major", "none", "tag"], default="auto")
    p_plan.add_argument("--custom-version", default="")
    p_plan.add_argument("--ref-tag", default="")
    p_plan.set_defaults(func=cmd_plan)

    p_apply = sub.add_parser("apply-bump", help="Write versionName and versionCode into app/build.gradle.kts")
    p_apply.add_argument("--version", required=True)
    p_apply.add_argument("--code", required=True)
    p_apply.set_defaults(func=cmd_apply_bump)

    p_log = sub.add_parser("changelog", help="Generate detailed Chinese changelog / release notes")
    p_log.add_argument("--version", required=True)
    p_log.add_argument("--code", required=True)
    p_log.add_argument("--tag", required=True)
    p_log.add_argument("--prev-tag", default="")
    p_log.add_argument("--repo", default="")
    p_log.add_argument("--date-readable", required=True)
    p_log.add_argument("--bump-reason", default="")
    p_log.add_argument("--head-ref", default="HEAD")
    p_log.add_argument("--release-footer", action="store_true")
    p_log.add_argument("--commit-sha", default="")
    p_log.add_argument("--apk-name", default="")
    p_log.add_argument("--apk-size", default="0")
    p_log.add_argument("--sha256", default="")
    p_log.add_argument("--signed-with-release-key", default="false")
    p_log.add_argument("--output", default="")
    p_log.add_argument("--update-changelog-file", default="")
    p_log.add_argument("--step-summary", action="store_true")
    p_log.set_defaults(func=cmd_changelog)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"::error::{exc}", file=sys.stderr)
        sys.exit(1)
