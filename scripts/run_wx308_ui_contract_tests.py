#!/usr/bin/env python3
"""Offline contracts preserving Wx308 pages, Wx309 details and recall style.

The shared suite also checks the Wx309 click-detail addition from Hchat 6.2.2 APK;
b9863a7 remains the separate 13-key/15-token/5-preset baseline, without a click key.
No Gradle, Android, host access or downloads. --include-product additionally checks
lead-owned catalog/home/enablement wiring. --reference checks the local b9863a7 UI
option inventory without changing that worktree. Source checks are not rendering,
Compose execution or device-runtime evidence.
"""
from __future__ import annotations

import argparse
import importlib.util
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]


def main(release_label: str = "Wx308/Wx309") -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--include-product", action="store_true")
    parser.add_argument("--reference", type=Path)
    args = parser.parse_args()
    suite_path = ROOT / "scripts/tests/wx308_ui/test_source_contracts.py"
    spec = importlib.util.spec_from_file_location("wx308_ui_contracts", suite_path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Cannot load source contracts: {suite_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.REFERENCE = args.reference
    classes = [module.UiSourceContracts, module.MessageDetails309Contracts,
               module.AntiRecallRowBadgeContracts]
    if args.reference is not None:
        classes.append(module.UpstreamOptionContracts)
    if args.include_product:
        classes.append(module.ProductIntegrationContracts)
    tests = unittest.TestSuite(unittest.defaultTestLoader.loadTestsFromTestCase(cls) for cls in classes)
    result = unittest.TextTestRunner(verbosity=2).run(tests)
    print(f"{release_label} UI source contracts: ran={result.testsRun}; failures={len(result.failures)}; "
          f"errors={len(result.errors)}; skipped={len(result.skipped)}; "
          f"product={args.include_product}; reference={args.reference is not None}; "
          "Android/Compose/device=not run")
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
