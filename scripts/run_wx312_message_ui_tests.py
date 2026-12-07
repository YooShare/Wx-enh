#!/usr/bin/env python3
"""Focused message-page source contracts; no Android rendering, Gradle or user data."""
from pathlib import Path
import sys
import unittest

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
sys.path.insert(0, str(ROOT / "scripts/tests/wx308_ui"))
sys.path.insert(0, str(ROOT / "scripts/tests/wx312_message_ui"))

from test_source_contracts import MessageDetails309Contracts, UiSourceContracts
from test_message_style import MessageStyleContracts


def main():
    loader = unittest.TestLoader()
    suite = loader.loadTestsFromTestCase(MessageStyleContracts)
    # Reuse unchanged behavior contracts; Wx312-specific row names/gates/reset are
    # covered in MessageStyleContracts rather than bypassing their assertions.
    for name in loader.getTestCaseNames(MessageDetails309Contracts):
        if name not in {
            "test_click_gate_preserves_all_twelve_style_inputs_when_click_is_off",
            "test_reset_restores_click_true_without_committing_any_style_draft",
        }:
            suite.addTest(MessageDetails309Contracts(name))
    for name in (
        "test_message_reads_and_saves_thirteen_upstream_keys_plus_one_apk_key",
        "test_message_master_is_immediate_without_committing_style_drafts",
        "test_message_preserves_templates_presets_custom_formats_and_ranges",
    ):
        suite.addTest(UiSourceContracts(name))
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    return 0 if result.wasSuccessful() else 1


if __name__ == "__main__":
    raise SystemExit(main())
