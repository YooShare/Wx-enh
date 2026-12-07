#!/usr/bin/env python3
"""Run the shared Wx308 baseline plus the Wx309 click-detail source contracts.

MessageDetails309Contracts in scripts/tests/wx308_ui/test_source_contracts.py owns
the new assertions, so both entry points run the same complete inventory without
duplicating tests. Supports the same --include-product and --reference options.
No APK access, Gradle, Android, Compose, message runtime or network is executed.
"""
from run_wx308_ui_contract_tests import main


if __name__ == "__main__":
    raise SystemExit(main(release_label="Wx309"))
