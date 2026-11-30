#!/usr/bin/env python3
"""Static checks for idj1 plugin sources (the `harness/idj.mjs` validate the spec mentions is not public).

Usage:
  python3 scripts/plugins/validate.py            # every plugins-src/<name>/
  python3 scripts/plugins/validate.py missav     # one

Checks, all of which the host enforces at install or run time:
  - manifest fields (schema/id/name/version/entry/type/capabilities/minAppVersion/permissions)
  - forbidden JS constructs (eval, new Function, fetch, XHR, require, import, document/window)
  - `export default {…}` present, capability functions actually implemented
  - every https:// host written in the script is covered by permissions.http / media
"""
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "plugins-src"

REQUIRED_BY_TYPE = {
    "video": ["detail", "play"],
    "shortdrama": ["detail", "play"],
    "comic": ["detail", "pages"],
    "music": ["play"],
    "live": [],
}
FORBIDDEN = [
    (r"\beval\s*\(", "eval("),
    (r"new\s+Function\s*\(", "new Function("),
    (r"\bfetch\s*\(", "fetch("),
    (r"XMLHttpRequest", "XMLHttpRequest"),
    (r"\brequire\s*\(", "require("),
    (r"^\s*import\s", "import 语句"),
    (r"\bdocument\.", "document."),
    (r"\bwindow\.", "window."),
    (r"module\.exports", "module.exports"),
    (r"process\.", "process."),
]
HOSTS = re.compile(r"https?://([A-Za-z0-9][A-Za-z0-9.-]*)")


def rule_matches(rule: str, host: str) -> bool:
    rule = rule.lower().strip()
    host = host.lower()
    if rule.startswith("*."):
        suffix = rule[2:]
        return host == suffix or host.endswith("." + suffix)
    return host == rule


def check_manifest(m: dict) -> list:
    p = []
    if m.get("schema") != 1:
        p.append("schema 必须为 1")
    pid = str(m.get("id", ""))
    if len(pid) > 100 or not re.fullmatch(r"[a-z0-9]+(\.[a-z0-9-]+){2,}", pid):
        p.append("id 必须是反向域名（小写，至少三段）")
    name = str(m.get("name", ""))
    if not name.strip() or len(name) > 40:
        p.append("name 不能为空且不超过 40 字")
    if not re.fullmatch(r"\d+\.\d+\.\d+", str(m.get("version", ""))):
        p.append("version 必须是 x.y.z")
    if not str((m.get("author") or {}).get("name", "")).strip():
        p.append("author.name 不能为空")
    if not re.fullmatch(r"[0-9.]+", str(m.get("minAppVersion", ""))):
        p.append("minAppVersion 格式不对")
    if not re.fullmatch(r"[A-Za-z0-9_-]+\.js", str(m.get("entry", ""))):
        p.append("entry 必须是同目录 .js")
    ptype = m.get("type")
    if ptype not in REQUIRED_BY_TYPE:
        p.append("type 只能是 video/shortdrama/comic/live/music")
    if not isinstance(m.get("adult"), bool):
        p.append("adult 必须显式 true/false")
    perms = m.get("permissions") or {}
    http = perms.get("http") or []
    if not http:
        p.append("permissions.http 至少一个域名")
    for d in http + (perms.get("media") or []):
        if not re.fullmatch(r"(\*\.)?[a-z0-9-]+(\.[a-z0-9-]+)+", str(d)):
            p.append(f"域名格式不对：{d}")
    caps = m.get("capabilities") or []
    for req in REQUIRED_BY_TYPE.get(ptype, []):
        if req not in caps:
            p.append(f"type={ptype} 必须声明并实现 {req}")
    for s in m.get("settings") or []:
        if not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]{0,31}", str(s.get("key", ""))):
            p.append(f"settings.key 不合法：{s.get('key')}")
        if s.get("type") not in ("text", "select", "secret"):
            p.append(f"settings.type 不合法：{s.get('key')}")
    return p


def check_script(js: str, m: dict) -> list:
    p = []
    for pattern, label in FORBIDDEN:
        if re.search(pattern, js, re.MULTILINE):
            p.append(f"脚本里有禁用写法：{label}")
    if not re.search(r"^\s*export\s+default\s+", js, re.MULTILINE):
        p.append("入口脚本必须 export default 一个对象")
    if len(re.findall(r"^\s*export\s+", js, re.MULTILINE)) > 1:
        p.append("只能有一个 export default")
    caps = m.get("capabilities") or []
    for cap in caps:
        if not re.search(r"^\s*(async\s+)?" + re.escape(cap) + r"\s*\(", js, re.MULTILINE):
            p.append(f"capabilities 声明了 {cap}，但脚本里没有同名函数")
    perms = m.get("permissions") or {}
    allowed = list(perms.get("http") or []) + list(perms.get("media") or [])
    hosts = sorted({h for h in HOSTS.findall(js)})
    for host in hosts:
        if not any(rule_matches(r, host) for r in allowed):
            p.append(f"脚本里写死了未授权的域名：{host}")
    return p


def node_syntax(js: str) -> str:
    with tempfile.NamedTemporaryFile("w", suffix=".mjs", delete=False, encoding="utf-8") as fh:
        fh.write(js)
        path = fh.name
    try:
        out = subprocess.run(["node", "--check", path], capture_output=True, text=True)
        if out.returncode != 0:
            first = (out.stderr or "").strip().splitlines()
            return " | ".join(first[:4])
        return ""
    except FileNotFoundError:
        return ""
    finally:
        Path(path).unlink(missing_ok=True)


def main() -> int:
    names = sys.argv[1:] or [d.name for d in sorted(SRC.iterdir()) if (d / "manifest.json").is_file()]
    failed = 0
    for name in names:
        d = SRC / name
        m = json.loads((d / "manifest.json").read_text(encoding="utf-8"))
        js = (d / m.get("entry", "main.js")).read_text(encoding="utf-8")
        problems = check_manifest(m) + check_script(js, m)
        syntax = node_syntax(js)
        if syntax:
            problems.append("语法错误：" + syntax)
        if problems:
            failed += 1
            print(f"✗ {name}")
            for item in problems:
                print("   -", item)
        else:
            caps = ",".join(m.get("capabilities") or [])
            print(f"✓ {name}  ({m['id']} v{m['version']} {m['type']}) caps={caps} js={len(js)}B")
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
