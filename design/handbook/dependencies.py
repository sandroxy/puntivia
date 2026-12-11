"""Install pinned browser-only dependencies into the ignored handbook build area."""
from __future__ import annotations

import json
import shutil
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
INSTALL = ROOT / '.build/design-handbook-webdeps'


def package():
    expected = json.loads((HERE / 'package.json').read_text())['dependencies']['html2canvas-pro']
    installed = INSTALL / 'node_modules/html2canvas-pro'
    metadata = installed / 'package.json'
    if not metadata.is_file() or json.loads(metadata.read_text())['version'] != expected:
        raise ValueError('Browser sampler is missing or outdated; run python3 design/handbook/dependencies.py')
    return installed


def install():
    INSTALL.mkdir(parents=True, exist_ok=True)
    for name in ('package.json', 'package-lock.json'):
        shutil.copy2(HERE / name, INSTALL / name)
    cache = INSTALL / 'install-cache'
    try:
        subprocess.run(['npm', 'ci', '--prefix', str(INSTALL), '--ignore-scripts', '--no-audit', '--no-fund', '--cache', str(cache)], check=True)
        package()
    finally:
        if cache.exists():
            shutil.rmtree(cache)


if __name__ == '__main__':
    install()
