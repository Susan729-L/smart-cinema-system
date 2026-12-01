"""Build a source + executable + evidence ZIP after mvn clean verify.
Only explicit deliverables are included; no Maven caches, .env files or target trees.
Usage: python scripts/package.py [--output directory]
"""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile
import xml.etree.ElementTree as ET
from html import escape

ROOT = Path(__file__).resolve().parents[1]

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--output',default=str(ROOT.parent / 'delivery'))
    parser.add_argument('--documents',action='store_true',help='Also regenerate editable Word/PPT files (requires python-docx/python-pptx)')
    args=parser.parse_args()
    output=Path(args.output)
    output.mkdir(parents=True,exist_ok=True)
    evidence=ROOT/'evidence'
    evidence.mkdir(exist_ok=True)
    reports=sorted((ROOT/'auth-service/target/surefire-reports').glob('TEST-*.xml'))
    required={'TEST-edu.cinema.auth.SecurityIntegrationTest.xml',
              'TEST-edu.cinema.auth.LoggingTest.xml',
              'TEST-edu.cinema.auth.ExternalBusinessTest.xml',
              'TEST-edu.cinema.auth.Member5AccountCompatibilityTest.xml',
              'TEST-edu.cinema.auth.FrontendOriginCompatibilityTest.xml',
              'TEST-edu.cinema.auth.NonWebSecurityAutoConfigurationTest.xml'}
    assert required.issubset({p.name for p in reports}), 'Run mvn clean verify first (including frontend and member5 compatibility tests)'
    suites=[]
    for p in reports:
        r=ET.parse(p).getroot()
        suite={'name':r.get('name'),**{k:int(r.get(k,'0')) for k in ['tests','failures','errors','skipped']}}
        assert suite['failures']==suite['errors']==0, 'Cannot package failing tests'
        suite['cases']=[{'name':t.get('name'),'status':'SKIPPED' if t.find('skipped') is not None else 'PASS'} for t in r.findall('testcase')]
        suites.append(suite)
    summary={'suites':suites,'total':sum(s['tests'] for s in suites),'skipped':sum(s['skipped'] for s in suites)}
    summary['passed']=summary['total']-summary['skipped']
    (evidence/'junit-summary.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
    html=['<!doctype html><meta charset="utf-8"><title>成员2实际测试报告</title>',
          '<style>body{font-family:system-ui;max-width:1000px;margin:40px auto;line-height:1.6}table{border-collapse:collapse;width:100%}td,th{padding:8px;border:1px solid #ccc}th{background:#eef3f8}</style>',
          f'<h1>成员 2 · JUnit 实际测试报告</h1><p>通过 {summary["passed"]}；跳过 {summary["skipped"]}；失败 0。</p>',
          '<p>订单夹具测试只证明本地契约；ExternalBusinessTest 未配置真实服务时跳过。不能据此宣称完整系统通过。</p>']
    for s in suites:
        html.append('<h2>'+escape(s['name'])+'</h2><table><tr><th>用例</th><th>结果</th></tr>')
        html.extend('<tr><td>'+escape(t['name'])+'</td><td>'+t['status']+'</td></tr>' for t in s['cases'])
        html.append('</table>')
    (evidence/'TEST-REPORT.html').write_text('\n'.join(html),encoding='utf-8')
    smoke=json.loads((evidence/'http-smoke.json').read_text(encoding='utf-8'))
    assert smoke['result']=='PASS','Run smoke.py successfully before packaging'
    bootstrap=json.loads((evidence/'checker-bootstrap-smoke.json').read_text(encoding='utf-8'))
    assert bootstrap['result']=='PASS','Run checker-bootstrap-smoke.py successfully before packaging'
    peer_http=json.loads((evidence/'member3-http-smoke.json').read_text(encoding='utf-8'))
    assert peer_http['result']=='PASS','Run member3-http-smoke.py successfully before packaging'
    peer_tests=json.loads((evidence/'member3-integration-tests.json').read_text(encoding='utf-8'))
    assert peer_tests['failures']==peer_tests['errors']==0,'Member3 integration tests must pass'
    if args.documents:
        import make_documents
        make_documents.word(ROOT/'docs/MEMBER2-REPORT.md',ROOT/'docs/member2-report.docx')
        make_documents.word(ROOT/'docs/TEAM-HANDOFF.md',ROOT/'docs/team-handoff.docx')
        make_documents.word(ROOT/'docs/MEMBER5-ALIGNMENT.md',ROOT/'docs/成员五对齐后的整合补充.docx')
        make_documents.word(ROOT/'docs/MEMBER3-ALIGNMENT.md',ROOT/'docs/成员三对齐后的整合补充.docx')
        make_documents.slides()
    jar=ROOT/'auth-service/target/auth-service-1.2.0.jar'
    assert jar.is_file()
    archive=output/'member2-team-handoff-v1.2.0.zip'
    files=[]
    for p in sorted(ROOT.rglob('*')):
        if not p.is_file():continue
        rel=p.relative_to(ROOT)
        if any(x in rel.parts for x in ['target','.git','__pycache__','.idea']):continue
        if p.name.startswith('.env') or (p.suffix=='.log' and rel.parts[0]!='evidence'):continue
        files.append((p,'member2/'+rel.as_posix()))
    for p in reports:
        files.append((p,'member2/evidence/surefire/'+p.name))
    for p in sorted((ROOT/'auth-service/target/surefire-reports').glob('*.txt')):
        files.append((p,'member2/evidence/surefire/'+p.name))
    files.append((jar,'member2/bin/'+jar.name))
    for module in ['cinema-security','cinema-observability']:
        p=ROOT/module/'target'/f'{module}-1.2.0.jar'
        assert p.is_file()
        files.append((p,'member2/bin/'+p.name))
    manifest='\n'.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+name for p,name in files)+'\n'
    with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
        for p,name in files:z.write(p,name)
        z.writestr('SHA256SUMS.txt',manifest)
    digest=hashlib.sha256(archive.read_bytes()).hexdigest()
    archive.with_suffix('.zip.sha256').write_text(digest+'  '+archive.name+'\n',encoding='ascii')
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None
        for p,name in files:assert hashlib.sha256(z.read(name)).hexdigest()==hashlib.sha256(p.read_bytes()).hexdigest()
    print(f'Created and verified {archive} ({archive.stat().st_size:,} bytes, {len(files)} files)')
    print(f'JUnit: {summary["passed"]} passed, {summary["skipped"]} skipped; HTTP smoke: {len(smoke["checks"])} passed')

if __name__=='__main__':main()
