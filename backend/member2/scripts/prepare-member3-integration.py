"""Copy original member3 to a NEW destination and apply reviewed optional security overlay.
Usage: python scripts/prepare-member3-integration.py --source PATH --output NEW_PATH
Does not mutate the original handoff. Refuses an existing destination.
"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil

ROOT=Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--source',required=True)
    parser.add_argument('--output',required=True)
    args=parser.parse_args()
    source=Path(args.source).resolve();dest=Path(args.output).resolve()
    assert (source/'cinema-schedule-service/pom.xml').is_file(),'Select the member3 directory containing pom.xml'
    assert not dest.exists(),'Use a new output directory; originals are never overwritten'
    assert not dest.is_relative_to(source),'Output must be outside original member3'
    shutil.copytree(source,dest,ignore=shutil.ignore_patterns('target','.env','.git','__pycache__'))
    original_pom=source/'cinema-schedule-service/pom.xml'
    pom=dest/'cinema-schedule-service/pom.xml'
    content=pom.read_text(encoding='utf-8')
    before='<artifactId>cinema-security</artifactId><version>1.0.0</version>'
    assert before in content,'Peer POM changed: review dependency before applying'
    pom.write_text(content.replace(before,'<artifactId>cinema-security</artifactId><version>1.2.0</version>'),encoding='utf-8')
    overlay=ROOT/'integration/member3-overlay'
    changes=[{'path':'cinema-schedule-service/pom.xml','originalSha256':hashlib.sha256(original_pom.read_bytes()).hexdigest()}]
    for module in ['cinema-consumer-demo','cinema-coordinator']:
        peer_pom=source/module/'pom.xml';target_pom=dest/module/'pom.xml'
        text=target_pom.read_text(encoding='utf-8')
        old='<artifactId>cinema-observability</artifactId><version>1.0.0</version>'
        assert old in text,'Peer observability dependency changed: review '+module
        target_pom.write_text(text.replace(old,'<artifactId>cinema-observability</artifactId><version>1.2.0</version>'),encoding='utf-8')
        changes.append({'path':module+'/pom.xml','originalSha256':hashlib.sha256(peer_pom.read_bytes()).hexdigest()})
    for p in sorted(overlay.rglob('*')):
        if not p.is_file():continue
        relative=p.relative_to(overlay);target=dest/relative
        changes.append({'path':relative.as_posix(),'originalSha256':hashlib.sha256(target.read_bytes()).hexdigest() if target.exists() else None,
                        'overlaySha256':hashlib.sha256(p.read_bytes()).hexdigest()})
        target.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(p,target)
    evidence={'original':str(source),'workingCopy':str(dest),'member2Version':'1.2.0','changes':changes,
              'limits':'Only scoped internal authorization bridge, dependency bump and compatibility acceptance test updated. No business changes.'}
    (ROOT/'evidence/member3-overlay-provenance.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2),encoding='utf-8')
    print('Prepared integration copy:',dest)
    print('Next: install member2, then mvn -Pmember2-compat clean verify in this working copy')

if __name__=='__main__':main()
