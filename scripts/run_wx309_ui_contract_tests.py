#!/usr/bin/env python3
"""Run shared UI contracts, Wx309 click details and anti-recall badge contracts.

MessageDetails309Contracts and AntiRecallRowBadgeContracts in the shared source
suite own the new assertions, so both entry points run the same inventory without
duplicating tests. Supports the same --include-product and --reference options.
No APK access, Gradle, Android, Compose, message runtime or network is executed.
"""
from run_wx308_ui_contract_tests import main


if __name__ == "__main__":
    raise SystemExit(main(release_label="Wx309"))
