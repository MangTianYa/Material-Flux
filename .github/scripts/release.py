#!/usr/bin/env python3
"""Version bumper & detailed Chinese changelog generator for Material Flux."""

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

SEMVER_RE = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)$")
CONVENTIONAL_RE = re.compile(
    r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]+)\))?(?P<breaking>!)?:\s*(?P<desc>.+)$"
)
RELEASE_COMMIT_RE = re.compile(r"^chore\(release\):", re.IGNORECASE)

CATEGORIES = [
    ("breaking", "💥", "破坏性变更"),
    ("feat", "✨", "新增功能"),
    ("fix", "🐛", "问题修复"),
    ("perf_refactor", "⚡", "性能优化与重构"),
    ("style", "🎨", "界面与交互"),
    ("test_ci", "🧪", "测试与构建"),
    ("docs_other", "📝", "文档与其他"),
]

MODULES = [
    ("数据与网络层", ("app/src/main/java/com/anomaly/currency/data/",)),
    ("界面与交互层", ("app/src/main/java/com/anomaly/currency/ui/", "app/src/main/java/com/anomaly/currency/MainActivity.kt", "app/src/main/res/")),
    ("工具与清单配置", ("app/src/main/java/com/anomaly/currency/util/", "app/src/main/AndroidManifest.xml")),
    ("单元测试", ("app/src/test/",)),
    ("构建与发布配置", (".github/", "gradle/", "build.gradle.kts", "app/build.gradle.kts", "settings.gradle.kts", "app/proguard-rules.pro")),
    ("项目文档", ("README.md", "CHANGELOG.md", "DISCLAIMER.md", "LICENSE")),
]


@dataclass
class Commit:
    full_hash: str
    short_hash: str
    subject: str
    author: str
    date: str
    body: str
    ctype: str
    scope: str
    breaking: bool
    description: str


def git(*args: str, check: bool = True) -> str:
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
    nm = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    cm = re.search(r"versionCode\s*=\s*(\d+)", text)
    if not nm or not cm:
        raise RuntimeError(f"无法从 {GRADLE_FILE} 读取 versionName / versionCode")
    return nm.group(1), int(cm.group(1))


def parse_semver(raw: str) -> tuple[int, int, int]:
    m = SEMVER_RE.match(raw.strip())
    if not m:
        raise ValueError(f"无效版本号: {raw!r}")
    return int(m.group(1)), int(m.group(2)), int(m.group(3))


def bump_semver(ver: str, level: str) -> str:
    major, minor, patch = parse_semver(ver)
    if level == "major":
        return f"{major + 1}.0.0"
    if level == "minor":
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


def existing_tags() -> list[str]:
    raw = git("tag", "--list", "v*", "--sort=-v:refname", check=False)
    return [line.strip() for line in raw.splitlines() if line.strip()]


def collect_commits(prev_tag: str, head_ref: str = "HEAD") -> list[Commit]:
    rev = f"{prev_tag}..{head_ref}" if prev_tag else head_ref
    fmt = "%H%x1f%h%x1f%s%x1f%an%x1f%ad%x1f%b%x1e"
    raw = git("log", "--no-merges", "--date=short", f"--format={fmt}", rev, check=False)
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
                ctype=ctype,
                scope=scope,
                breaking=breaking,
                description=desc,
            )
        )
    return commits


def classify(c: Commit) -> str:
    if c.breaking:
        return "breaking"
    if c.ctype == "feat":
        return "feat"
    if c.ctype == "fix":
        return "fix"
    if c.ctype in ("perf", "refactor"):
        return "perf_refactor"
    if c.ctype in ("style", "ui"):
        return "style"
    if c.ctype in ("test", "build", "ci"):
        return "test_ci"
    return "docs_other"


def collect_diff(prev_tag: str, head_ref: str = "HEAD") -> tuple[int, int, int, dict[str, list[str]]]:
    if prev_tag:
        raw = git("diff", "--numstat", prev_tag, head_ref, check=False)
    else:
        raw = git("log", "--numstat", "--pretty=format:", head_ref, check=False)

    seen: set[str] = set()
    added = 0
    deleted = 0
    by_module: dict[str, list[str]] = defaultdict(list)

    for line in raw.splitlines():
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        ins_s, del_s, path = parts[0], parts[1], parts[2]
        if path in seen:
            continue
        seen.add(path)
        if ins_s.isdigit():
            added += int(ins_s)
        if del_s.isdigit():
            deleted += int(del_s)

        placed = False
        for mod_name, prefixes in MODULES:
            if any(path.startswith(p) or path == p for p in prefixes):
                by_module[mod_name].append(path)
                placed = True
                break
        if not placed:
            by_module["其他文件"].append(path)

    return len(seen), added, deleted, by_module


def write_output(data: dict[str, str]) -> None:
    out_path = os.environ.get("GITHUB_OUTPUT")
    if out_path:
        with open(out_path, "a", encoding="utf-8") as f:
            for k, v in data.items():
                f.write(f"{k}={v}\n")
    else:
        for k, v in data.items():
            print(f"{k}={v}")


def format_size(num_bytes: int) -> str:
    if num_bytes <= 0:
        return ""
    kb = num_bytes / 1024.0
    if kb < 1024.0:
        return f"{kb:.0f} KB"
    return f"{kb / 1024.0:.2f} MB"


def cmd_bump(args: argparse.Namespace) -> None:
    current_ver, current_code = read_gradle_version()
    tags = existing_tags()
    prev_tag = tags[0] if tags else ""
    tag_set = set(tags)
    commits = collect_commits(prev_tag)

    mode = args.bump
    if mode == "auto":
        if any(c.breaking for c in commits):
            level = "major"
            reason = "检测到破坏性变更，自动递增主版本号 (major)"
        elif any(c.ctype == "feat" for c in commits):
            level = "minor"
            reason = "检测到新功能提交 (feat)，自动递增次版本号 (minor)"
        else:
            level = "patch"
            reason = "检测到修复或工程变更，自动递增修订号 (patch)"
    else:
        level = mode
        reason = f"按指定方式递增版本 ({mode})"

    # Ensure we always move strictly past both gradle version and latest tag
    base_ver = current_ver
    if prev_tag:
        prev_clean = prev_tag.lstrip("vV")
        if parse_semver(prev_clean) > parse_semver(base_ver):
            base_ver = prev_clean

    next_ver = bump_semver(base_ver, level)
    while f"v{next_ver}" in tag_set:
        next_ver = bump_semver(next_ver, "patch")

    next_code = current_code + 1
    tag = f"v{next_ver}"

    # Write updated versionName & versionCode into app/build.gradle.kts
    text = GRADLE_FILE.read_text(encoding="utf-8")
    text, nc = re.subn(r"(versionCode\s*=\s*)\d+", rf"\g<1>{next_code}", text, count=1)
    text, nn = re.subn(r'(versionName\s*=\s*")[^"]+(")', rf'\g<1>{next_ver}\g<2>', text, count=1)
    if nc != 1 or nn != 1:
        raise RuntimeError(f"更新 {GRADLE_FILE} 版本号失败")
    GRADLE_FILE.write_text(text, encoding="utf-8")

    now = datetime.datetime.now(CST)
    date_compact = now.strftime("%Y%m%d")
    date_readable = now.strftime("%Y-%m-%d %H:%M UTC+8")

    write_output(
        {
            "prev_tag": prev_tag,
            "version": next_ver,
            "code": str(next_code),
            "tag": tag,
            "reason": f"{reason}：{base_ver} → {next_ver}",
            "date": date_compact,
            "date_readable": date_readable,
            "apk": f"MaterialFlux-{next_ver}-{date_compact}.apk",
        }
    )


def format_body_lines(body: str) -> list[str]:
    result: list[str] = []
    for raw in body.splitlines():
        line = raw.strip()
        if not line:
            continue
        if line.lower().startswith(("signed-off-by:", "co-authored-by:", "reviewed-by:")):
            continue
        if line.startswith(("-", "*")):
            line = line[1:].strip()
        result.append(f"  - {line}")
    return result[:6]


def update_changelog_file(path: Path, tag: str, date_short: str, entry: str) -> None:
    header = "# 更新日志\n\n本文件记录 Material Flux 各版本的正式发布更新内容。\n"
    heading = f"## {tag}（{date_short}）"
    block = f"{heading}\n\n{entry.strip()}\n"

    if path.exists():
        old = path.read_text(encoding="utf-8")
        marker = "\n## "
        idx = old.find(marker)
        if idx != -1:
            updated = old[:idx].rstrip() + "\n\n" + block + "\n" + old[idx + 1 :]
        else:
            updated = old.rstrip() + "\n\n" + block
    else:
        updated = header + "\n" + block

    path.write_text(updated, encoding="utf-8")


def cmd_notes(args: argparse.Namespace) -> None:
    commits = collect_commits(args.prev_tag, head_ref=args.head_ref)
    file_count, added, deleted, by_module = collect_diff(args.prev_tag, head_ref=args.head_ref)

    grouped: dict[str, list[Commit]] = defaultdict(list)
    for c in commits:
        grouped[classify(c)].append(c)

    repo_url = f"https://github.com/{args.repo}" if args.repo else ""
    range_str = f"{args.prev_tag} → {args.tag}" if args.prev_tag else f"首次发布 → {args.tag}"

    core: list[str] = [
        "### 版本概览",
        f"- **版本号**：`v{args.version}`（versionCode `{args.code}`）",
        f"- **变更范围**：`{range_str}`",
        f"- **版本策略**：{args.reason}",
        f"- **构建时间**：{args.date_readable}",
        f"- **代码统计**：共 `{len(commits)}` 次提交，涉及 `{file_count}` 个文件（`+{added}` / `-{deleted}` 行）",
        "",
        "### 详细更新日志",
    ]

    if not commits:
        core.append("- 正式版本重新构建与发布。")
        core.append("")
    else:
        for key, emoji, title in CATEGORIES:
            items = grouped.get(key)
            if not items:
                continue
            core.append(f"#### {emoji} {title}（{len(items)}）")
            for c in items:
                scope_txt = f"**[{c.scope}]** " if c.scope else ""
                hash_txt = (
                    f"[`{c.short_hash}`]({repo_url}/commit/{c.full_hash})"
                    if repo_url
                    else f"`{c.short_hash}`"
                )
                core.append(f"- {scope_txt}{c.description}（{hash_txt} · {c.author} · {c.date}）")
                core.extend(format_body_lines(c.body))
            core.append("")

    if by_module:
        core.append("### 涉及模块与文件")
        for mod_name, files in sorted(by_module.items(), key=lambda kv: (-len(kv[1]), kv[0])):
            sample = "、".join(f"`{Path(p).name}`" for p in sorted(files)[:6])
            more = f" 等共 {len(files)} 个文件" if len(files) > 6 else f"（{len(files)} 个文件）"
            core.append(f"- **{mod_name}**：{sample}{more}")
        core.append("")

    if args.prev_tag and repo_url:
        core.append(f"**完整代码对比**：[{args.prev_tag}...{args.tag}]({repo_url}/compare/{args.prev_tag}...{args.tag})")
        core.append("")

    changelog_entry = "\n".join(core).strip() + "\n"

    size_str = format_size(int(args.apk_size or 0))
    size_part = f"（{size_str}）" if size_str else ""

    release_body = "\n".join(
        [
            changelog_entry.rstrip(),
            "",
            "### 安装包与签名校验",
            f"- **正式安装包**：`{args.apk_name}`{size_part}",
            "- **签名方式**：正式 Release 密钥签名（APK Signature Scheme v2 + v3）",
            f"- **提交哈希**：`{args.commit_sha}`",
            "- **系统要求**：Android 7.0（API 24）及以上",
            "",
            "SHA-256 校验和：",
            "```text",
            args.sha256,
            "```",
            "",
            "### 汇率数据说明",
            "以欧洲央行（ECB）每日参考汇率为基准，EUR → USD 重基在应用内完成以保留完整精度；"
            "长尾法币、贵金属与数字资产来自公开行情源。所有汇率为中间市场参考价，不含银行点差，仅供参考。",
            "",
        ]
    )

    Path(args.output).write_text(release_body, encoding="utf-8")

    if args.update_changelog:
        date_short = datetime.datetime.now(CST).strftime("%Y-%m-%d")
        update_changelog_file(Path(args.update_changelog), args.tag, date_short, changelog_entry)

    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as f:
            f.write(f"## Material Flux {args.tag} 发布摘要\n\n")
            f.write(release_body)


def main() -> None:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_bump = sub.add_parser("bump")
    p_bump.add_argument("--bump", choices=["auto", "patch", "minor", "major"], default="auto")
    p_bump.set_defaults(func=cmd_bump)

    p_notes = sub.add_parser("notes")
    p_notes.add_argument("--version", required=True)
    p_notes.add_argument("--code", required=True)
    p_notes.add_argument("--tag", required=True)
    p_notes.add_argument("--prev-tag", default="")
    p_notes.add_argument("--reason", default="")
    p_notes.add_argument("--repo", default="")
    p_notes.add_argument("--date-readable", required=True)
    p_notes.add_argument("--head-ref", default="HEAD")
    p_notes.add_argument("--commit-sha", required=True)
    p_notes.add_argument("--apk-name", required=True)
    p_notes.add_argument("--apk-size", default="0")
    p_notes.add_argument("--sha256", required=True)
    p_notes.add_argument("--output", required=True)
    p_notes.add_argument("--update-changelog", default="")
    p_notes.set_defaults(func=cmd_notes)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"::error::{exc}", file=sys.stderr)
        sys.exit(1)
