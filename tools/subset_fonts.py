#!/usr/bin/env python3
"""
アプリ同梱用フォント（app/ui/src/commonMain/composeResources/font/）をサブセット化する。

正本は docs/assets/fonts/ のフルセット TTF。
JIS X 0208 第1水準漢字（全2,965字）・ひらがな・カタカナ・ASCII・主要記号に加え、
strings.xml / Kotlin ソース / docs/wording.md に出現する全文字を自動収集して含める。

実行例:
  uv run --with fonttools python3 tools/subset_fonts.py
"""

from pathlib import Path
from fontTools.subset import Subsetter, Options, load_font, save_font

REPO_ROOT = Path(__file__).resolve().parent.parent
SRC_DIR = REPO_ROOT / "docs" / "assets" / "fonts"
DST_DIR = REPO_ROOT / "app" / "ui" / "src" / "commonMain" / "composeResources" / "font"

TARGET_FONTS = [
    "shippori_mincho_bold.ttf",
    "ibm_plex_sans_jp_regular.ttf",
    "ibm_plex_sans_jp_bold.ttf",
]


def collect_jis_level1_kanji() -> set[int]:
    """JIS X 0208 第1水準漢字（16〜47区）の全コードポイントを返す。"""
    codepoints: set[int] = set()
    for ku in range(16, 48):
        for ten in range(1, 95):
            raw = bytes([ku + 0xA0, ten + 0xA0])
            try:
                ch = raw.decode("euc_jp")
                if len(ch) == 1:
                    codepoints.add(ord(ch))
            except UnicodeDecodeError:
                pass
    return codepoints


def collect_base_codepoints() -> set[int]:
    codepoints: set[int] = set()
    ranges = [
        (0x0020, 0x007E),  # Basic Latin (ASCII)
        (0x00A0, 0x00FF),  # Latin-1 Supplement (±, ×, ÷ など)
        (0x2000, 0x206F),  # General Punctuation (…, —, ‘, ’ など)
        (0x2190, 0x21FF),  # Arrows
        (0x2200, 0x22FF),  # Mathematical Operators
        (0x25A0, 0x25FF),  # Geometric Shapes (▲, △, ●, ○ など)
        (0x2600, 0x26FF),  # Miscellaneous Symbols (★, ☆ など)
        (0x3000, 0x303F),  # CJK Symbols and Punctuation
        (0x3040, 0x309F),  # Hiragana
        (0x30A0, 0x30FF),  # Katakana
        (0xFF00, 0xFFEF),  # Halfwidth and Fullwidth Forms
    ]
    for start, end in ranges:
        codepoints.update(range(start, end + 1))
    codepoints.update(collect_jis_level1_kanji())
    return codepoints


def collect_repo_codepoints() -> set[int]:
    """アプリ内の全リソース・Kotlin ソース・文言表から使用文字を漏れなく抽出する。"""
    codepoints: set[int] = set()
    files: list[Path] = []
    strings_xml = REPO_ROOT / "app" / "ui" / "src" / "commonMain" / "composeResources" / "values" / "strings.xml"
    wording_md = REPO_ROOT / "docs" / "wording.md"
    if strings_xml.exists():
        files.append(strings_xml)
    if wording_md.exists():
        files.append(wording_md)
    files.extend((REPO_ROOT / "app").rglob("*.kt"))

    for path in files:
        if "/build/" in str(path):
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        for ch in text:
            cp = ord(ch)
            if cp >= 0x20:
                codepoints.add(cp)
    return codepoints


def subset_font(src: Path, dst: Path, unicodes: set[int]) -> tuple[int, int]:
    before = src.stat().st_size
    options = Options()
    options.layout_features = ["*"]
    options.hinting = True
    options.desubroutinize = False
    font = load_font(str(src), options)
    subsetter = Subsetter(options=options)
    subsetter.populate(unicodes=unicodes)
    subsetter.subset(font)
    save_font(font, str(dst), options)
    font.close()
    after = dst.stat().st_size
    return before, after


def main() -> None:
    unicodes = collect_base_codepoints() | collect_repo_codepoints()
    print(f"Collected {len(unicodes)} unique codepoints (JIS L1 + base + repo texts).")
    total_before = 0
    total_after = 0
    for name in TARGET_FONTS:
        src = SRC_DIR / name
        dst = DST_DIR / name
        before, after = subset_font(src, dst, unicodes)
        total_before += before
        total_after += after
        print(f"  {name}: {before / 1024 / 1024:.2f} MB -> {after / 1024 / 1024:.2f} MB ({(1 - after / before) * 100:.1f}% saved)")
    print(f"Total: {total_before / 1024 / 1024:.2f} MB -> {total_after / 1024 / 1024:.2f} MB (saved {(total_before - total_after) / 1024 / 1024:.2f} MB)")


if __name__ == "__main__":
    main()
