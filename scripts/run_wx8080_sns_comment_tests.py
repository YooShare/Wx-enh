#!/usr/bin/env python3
"""Compatibility entry for the SNS comment production contract regression suite.

The old name-array helpers were replaced by a wire-proven immutable layout. Run
its production Java/Kotlin resolver and extracted feature helpers together. The
suite retains the previous strict boxed Int/Long, missing/malformed field, positive
decoy ID, Unicode/blank/embedded/repeated mark and identity checks, and adds dynamic
renaming, ambiguity, serializer cancellation, cold-cache and runtime-change checks.
All DTOs/reflection faults are synthetic JVM fixtures; no real WeChat execution,
APK/ART/DB, Gradle, signing, network, credentials, chat data or plugins are involved.
"""
import sys
sys.dont_write_bytecode = True
from run_sns_comment_dynamic_v2_tests import main


if __name__ == '__main__':
    main()
