#!/usr/bin/env python3
"""Derive a current Yoo R8 mapping from the immutable signed 1.1.0 mapping.

This mapping guides new dev.yoo bytecode to the established obfuscated public ABI;
it does not rewrite the historical signed baseline. Only module-owned names rooted
at h.Hchat/h/Hchat are translated, including their nested descriptor types.
"""
from pathlib import Path
import argparse
import re

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "app/compat/public-api-1.1.0.map"
DEFAULT_OUTPUT = ROOT / "app/compat/public-api-yoo-1.4.0.map"
OWNED_TYPE = re.compile(r"(?<![A-Za-z0-9_$])h([./])Hchat((?:[./$][A-Za-z0-9_$]+)*)")
OWNED_DESCRIPTOR = re.compile(r"(?<=L)h/Hchat((?:/[A-Za-z0-9_$]+|\$[A-Za-z0-9_$]+)*)")


def rename_owned(match: re.Match[str]) -> str:
    separator = match.group(1)
    tail = match.group(2).replace("Hchat", "Yoo").replace("hchat", "yoo")
    return ("dev.yoo" if separator == "." else "dev/yoo") + tail


def generate(source: Path) -> str:
    text = source.read_text(encoding="utf-8")
    output = OWNED_TYPE.sub(rename_owned, text)
    output = OWNED_DESCRIPTOR.sub(lambda match: "dev/yoo" + match.group(1).replace("Hchat", "Yoo").replace("hchat", "yoo"), output)
    if "h.Hchat" in output or "h/Hchat" in output:
        raise ValueError("New mapping still contains legacy owned package names")
    if not output.strip() or len(output.splitlines()) != len(text.splitlines()):
        raise ValueError("Mapping transformation unexpectedly changed line structure")
    return output


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=SOURCE)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    output = args.output.resolve()
    if not source.is_relative_to(ROOT.resolve()) or not output.is_relative_to(ROOT.resolve()):
        parser.error("Mapping source and output must remain inside the repository")
    if output.exists():
        raise FileExistsError(f"Refusing to overwrite existing mapping: {output}")
    text = generate(source)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("x", encoding="utf-8", newline="") as stream:
        stream.write(text)
    print(f"Derived Yoo mapping from immutable historical baseline: {output}")
    print(f"Entries: {len(text.splitlines())}; package occurrences: {len(re.findall(r'h\\.Hchat|h/Hchat', source.read_text(encoding='utf-8')))} → 0")


if __name__ == "__main__":
    main()
