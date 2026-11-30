#!/usr/bin/env python3
"""Pack plugins-src/<name>/ into an idj1 `.idjplugin` bundle under assets/plugins/.

Usage:
  python3 scripts/plugins/pack.py            # all sources
  python3 scripts/plugins/pack.py missav     # one source

The bundle is the idj1 single-file JSON form: {"manifest": {...}, "files": {"main.js": "..."}}.
Integrity hashes are injected for every file so the host can verify what it installs.
"""
import base64
import hashlib
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "plugins-src"
OUT = ROOT / "android/app/src/main/assets/plugins"


def file_hash(data: bytes) -> str:
    return "sha256-" + base64.b64encode(hashlib.sha256(data).digest()).decode()


def pack(plugin_dir: Path) -> Path:
    manifest = json.loads((plugin_dir / "manifest.json").read_text(encoding="utf-8"))
    entry = manifest["entry"]
    files = {}
    hashes = {}
    for path in sorted(plugin_dir.iterdir()):
        if path.name == "manifest.json" or not path.is_file():
            continue
        data = path.read_bytes()
        files[path.name] = data.decode("utf-8")
        hashes[path.name] = file_hash(data)
    if entry not in files:
        raise SystemExit(f"{plugin_dir.name}: manifest.entry {entry} 不存在")
    if hashes:
        manifest["integrity"] = {"files": hashes}
    OUT.mkdir(parents=True, exist_ok=True)
    target = OUT / f"{plugin_dir.name}.idjplugin"
    target.write_text(json.dumps({"manifest": manifest, "files": files}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    return target


def main() -> int:
    names = sys.argv[1:] or [p.name for p in sorted(SRC.iterdir()) if (p / "manifest.json").is_file()]
    for name in names:
        target = pack(SRC / name)
        print(f"packed {name} -> {target.relative_to(ROOT)} ({target.stat().st_size} B)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
