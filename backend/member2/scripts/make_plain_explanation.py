"""Generate the requested plain-language Word and distribute the teammate TXT."""
from pathlib import Path
import shutil
import zipfile
from docx import Document
from make_documents import word

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT.parent / 'delivery'
OUT.mkdir(exist_ok=True)
source = ROOT / 'docs/成员2_大白话说明.md'
report = OUT / '成员2_大白话情况说明.docx'
guide = OUT / '其他组员_使用与统一集成说明.txt'
word(source, report)
shutil.copyfile(ROOT / 'docs/组员使用与统一集成说明.txt', guide)

doc = Document(report)
text = '\n'.join(p.text for p in doc.paragraphs)
assert len(doc.paragraphs) > 70
for phrase in ['Spring Security', 'JUnit', 'Logback', '23', '14', '两分钟讲解稿', '成员 6']:
    assert phrase in text, phrase
assert guide.read_text(encoding='utf-8').startswith('成员 2 交付')
for p in [report]:
    with zipfile.ZipFile(p) as z:
        assert z.testzip() is None

# Keep the original code delivery unchanged; provide a separate supplement.
bundle = OUT / '成员2_大白话说明与组员使用说明.zip'
with zipfile.ZipFile(bundle, 'w', zipfile.ZIP_DEFLATED) as z:
    z.write(report, report.name)
    z.write(guide, guide.name)
with zipfile.ZipFile(bundle) as z:
    assert z.testzip() is None
print('Word:', report, 'paragraphs:', len(doc.paragraphs))
print('TXT:', guide, 'UTF-8, bytes:', guide.stat().st_size)
print('Supplement ZIP:', bundle)
