"""One-off maintenance: normalize slide DSL after the brace/color fixes."""
import glob
import os

SLIDES_DIR = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "docs", "member5-presentation", "slides",
)

for path in sorted(glob.glob(os.path.join(SLIDES_DIR, "*.slide"))):
    with open(path, encoding="utf-8") as fh:
        text = fh.read()

    text = text.replace(
        "'2px solid ' + '#D8E2F0'",
        "'2px solid #D8E2F0'",
    )

    if os.path.basename(path) == "04.slide":
        text = text.replace(
            "height: 88, background: '#FFFFFF', border:",
            "height: 122, background: '#FFFFFF', border:",
        )

    with open(path, "w", encoding="utf-8", newline="") as fh:
        fh.write(text)

    print("CLEANED", os.path.basename(path))
