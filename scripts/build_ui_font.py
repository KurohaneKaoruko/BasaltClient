"""Build the bundled UI font from the full Noto Sans SC variable TTF.

Requires fontTools (a development tool only). Run:
    python scripts/build_ui_font.py path/to/NotoSansSC-variable.ttf

Keep the font's complete Unicode coverage so new Chinese labels do not mix
the UI font with Minecraft's fallback glyphs. The OFL is bundled in resources.
"""

import argparse
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "core/common/src/main/resources/assets/basalt-client/font/ui.ttf"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    args = parser.parse_args()
    with TTFont(args.source, recalcTimestamp=False) as source:
        font = instantiateVariableFont(source, {"wght": 500}, inplace=False, updateFontNames=True)
    coverage = font.getBestCmap()
    required = set()
    for path in (ROOT / "core/common/src/main").rglob("*"):
        if path.suffix in (".java", ".json", ".js", ".html"):
            required.update(ord(char) for char in path.read_text(encoding="utf-8")
                            if 0x3400 <= ord(char) <= 0x9FFF)
    missing = required - coverage.keys()
    if missing:
        raise ValueError("Missing UI characters: " + ", ".join(f"U+{point:04X}" for point in sorted(missing)))
    if "fvar" in font:
        raise ValueError("The Minecraft UI requires a static font")
    font.recalcTimestamp = False
    font.save(OUTPUT)
    font.close()
    print(f"Built {OUTPUT.name}: {len(coverage)} Unicode characters, all {len(required)} UI Chinese characters covered")


if __name__ == "__main__":
    main()
