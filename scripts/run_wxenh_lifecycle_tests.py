#!/usr/bin/env python3
"""Offline deterministic tests for owner-bound UI result lifecycle."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    utility = ROOT / 'app/src/main/java/h/Hchat/utils/lifecycle/PendingUiResult.java'
    test = ROOT / 'scripts/tests/lifecycle/PendingUiResultContractTest.java'
    with tempfile.TemporaryDirectory(prefix='wxenh-lifecycle-') as directory:
        classes = Path(directory) / 'classes'
        classes.mkdir()
        subprocess.run(['javac', '-encoding', 'UTF-8', '-source', '17', '-target', '17',
                        '-d', str(classes), str(utility), str(test)], check=True)
        subprocess.run(['java', '-cp', str(classes),
                        'h.Hchat.utils.lifecycle.PendingUiResultContractTest'], check=True)


if __name__ == '__main__':
    main()
