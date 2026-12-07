#!/usr/bin/env python3
"""Offline source contracts for the four Wx-enh 3.0.8 settings pages.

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


def main() -> int:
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
    classes = [module.UiSourceContracts]
    if args.reference is not None:
        classes.append(module.UpstreamOptionContracts)
    if args.include_product:
        classes.append(module.ProductIntegrationContracts)
    tests = unittest.TestSuite(unittest.defaultTestLoader.loadTestsFromTestCase(cls) for cls in classes)
    result = unittest.TextTestRunner(verbosity=2).run(tests)
    print(f"Wx308 UI source contracts: ran={result.testsRun}; failures={len(result.failures)}; "
          f"errors={len(result.errors)}; skipped={len(result.skipped)}; "
          f"product={args.include_product}; reference={args.reference is not None}; "
          "Android/Compose/device=not run")
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
