"""Assemble member2 ZIP + reviewed member3 working-copy source (not the original handoff).
All peer binaries remain reproducible via Maven; no target trees or private env files ship.
"""
import argparse
import hashlib
from pathlib import Path
import shutil
import zipfile

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--member3-working-copy',required=True)
    parser.add_argument('--output',default=str(ROOT.parent/'delivery'))
    args=parser.parse_args()
    output=Path(args.output).resolve();source=Path(args.member3_working_copy).resolve()
    target=output/'member2-final-integration-v1.2.0'
    assert not target.exists(),'Use a new destination; no delivery is overwritten'
    target.mkdir(parents=True)
    with zipfile.ZipFile(output/'member2-team-handoff-v1.2.0.zip') as z:
        for n in z.namelist():assert (target/n).resolve().is_relative_to(target)
        z.extractall(target)
    peer=target/'member3-compatible'
    shutil.copytree(source,peer,ignore=shutil.ignore_patterns('target','.git','.env','__pycache__','*.log','SHA256SUMS.txt'))
    readme=peer/'README.md';old=readme.read_text(encoding='utf-8')
    readme.write_text('# 本目录是成员三安全兼容副本（成员二1.2.0）\n\n'
        '请先读 ../member2/docs/MEMBER3-ALIGNMENT.md 和 ../00-START-HERE.txt。先安装成员二，再用 -Pmember2-compat 构建；运行也要启用同名Spring profile。'
        '已升级三个可选公共依赖、增加受控内部身份桥、更新旧阻塞测试。原README下文及历史evidence保留作来源记录，其中旧版本/阻塞结论不代表本副本当前结果。'
        '校验以组合根目录SHA256SUMS.txt为准，原始成员三清单不适用于改过的副本。\n\n'+old,encoding='utf-8')
    shutil.copyfile(ROOT/'integration/FINAL-HANDOFF.txt',target/'00-START-HERE.txt')
    paths=sorted(p for p in target.rglob('*') if p.is_file() and p!=target/'SHA256SUMS.txt')
    lines=[hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(target).as_posix() for p in paths]
    (target/'SHA256SUMS.txt').write_text('\n'.join(lines)+'\n',encoding='utf-8')
    archive=output/'member2-member3-integration-v1.2.0.zip'
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
        for p in paths+[target/'SHA256SUMS.txt']:z.write(p,p.relative_to(target).as_posix())
    archive.with_suffix('.zip.sha256').write_text(hashlib.sha256(archive.read_bytes()).hexdigest()+'  '+archive.name+'\n',encoding='ascii')
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None
        for line in lines:
            digest,n=line.split('  ',1);assert hashlib.sha256(z.read(n)).hexdigest()==digest
    print('Final integration folder:',target)
    print('Combined ZIP:',archive,'files:',len(paths)+1,'bytes:',archive.stat().st_size)

if __name__=='__main__':main()
