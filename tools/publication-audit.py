"""Audit the Git submission without printing secret values. Standard library only."""
from pathlib import Path
import argparse, subprocess, re, json, sys

parser=argparse.ArgumentParser()
parser.add_argument('--env-file',action='append',type=Path,default=[])
parser.add_argument('--output',type=Path)
args=parser.parse_args()
root=Path(__file__).resolve().parents[1]
git=['git','-c','safe.directory='+root.as_posix(),'-C',str(root)]
names=subprocess.check_output(git+['ls-files','-z','--cached','--others','--exclude-standard']).decode().split('\0')
forbidden={'target','node_modules','unpackage','.local','__pycache__','_local_tools','_shared_packages','.idea','.vscode'}
secrets=[]
for file in args.env_file:
    for line in file.read_text(encoding='utf-8-sig').splitlines():
        if '=' in line:
            key,value=line.split('=',1)
            if any(x in key.upper() for x in ['PASSWORD','TOKEN','SECRET']) and len(value)>20:
                secrets.append(value.encode())
patterns=[('github-token',rb'(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,})'),('jwt',rb'eyJ[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}'),('private-key',rb'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----')]
findings=[];count=0
for name in sorted(set(names)):
    if not name:continue
    file=root/name
    if not file.is_file():continue
    rel=Path(name);count+=1
    if any(p in forbidden for p in rel.parts) or file.name=='.env' or (file.name.startswith('.env.') and file.name!='.env.example') or file.suffix.lower() in {'.jar','.zip','.pyc','.log'}:
        findings.append({'path':name,'reason':'private-state-or-build-artifact'})
    data=file.read_bytes()
    if any(secret in data for secret in secrets):findings.append({'path':name,'reason':'matches-local-secret'})
    for kind,pattern in patterns:
        if re.search(pattern,data):findings.append({'path':name,'reason':kind})
report={'filesChecked':count,'localSecretFilesUsed':len(args.env_file),'findings':findings,'passed':not findings}
if args.output:args.output.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(report,ensure_ascii=False,indent=2));sys.exit(1 if findings else 0)
