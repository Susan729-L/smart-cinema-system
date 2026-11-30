"""Export text evidence for public review. Never changes the raw input or test outcomes."""
from pathlib import Path
import argparse,re,hashlib,json,ipaddress
def sanitize(text):
    text=text.replace('\r\r\n','\n').replace('\r\n','\n').replace('\r','\n')
    text=re.sub(r'(?<![A-Za-z0-9_])[A-Za-z]:[\\/]+[^\s"\'<>\)\],;]+','<REDACTED_LOCAL_PATH>',text)
    text=re.sub(r'WIN-[A-Z0-9-]+','DEV-HOST',text)
    text=re.sub(r'(?i)\bAdministrator\b','DEV_USER',text)
    text=re.sub(r'(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}',lambda m:m.group() if m.group().endswith(('@users.noreply.github.com','@example.com')) else '<PRIVATE_EMAIL>',text)
    mapping={}
    def ip(match):
        value=match.group()
        try:a=ipaddress.ip_address(value)
        except ValueError:return value
        if a.is_loopback or value=='0.0.0.0':return value
        private=any(a in ipaddress.ip_network(n) for n in ['10.0.0.0/8','172.16.0.0/12','192.168.0.0/16','100.64.0.0/10','169.254.0.0/16'])
        if not private:return value
        if value not in mapping:mapping[value]='192.0.2.'+str(len(mapping)+1)
        return mapping[value]
    text=re.sub(r'\b(?:\d{1,3}\.){3}\d{1,3}\b',ip,text)
    text=re.sub(r'(?i)(?:Set-Cookie|Cookie):[^\r\n]+','Cookie: <REDACTED_SESSION>',text)
    text=re.sub(r'\beyJ[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}','<REDACTED_JWT>',text)
    text=re.sub(r'(?i)(Authorization\s*[:=]\s*Bearer\s+)[^\s"\'<>]+',r'\1<REDACTED_SERVICE_CREDENTIAL>',text)
    return text

def sanitize_document(text):
    """Redact decoded JSON values before encoding; replacing raw escaped paths can break JSON."""
    def visit(value):
        if isinstance(value,str):return sanitize(value)
        if isinstance(value,list):return [visit(item) for item in value]
        if isinstance(value,dict):return {key:visit(item) for key,item in value.items()}
        return value
    try:return json.dumps(visit(json.loads(text)),ensure_ascii=False,indent=2)+'\n'
    except json.JSONDecodeError:pass
    lines=[line for line in text.splitlines() if line.strip()]
    try:
        if lines:return '\n'.join(json.dumps(visit(json.loads(line)),ensure_ascii=False) for line in lines)+'\n'
    except json.JSONDecodeError:pass
    return sanitize(text)
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('input',type=Path);p.add_argument('--output',type=Path,required=True);a=p.parse_args()
    if a.input.resolve()==a.output.resolve() or a.output.exists():p.error('Output must be a new file, separate from private raw evidence')
    raw=a.input.read_bytes()
    try:text=raw.decode('utf-8-sig')
    except UnicodeDecodeError:text=raw.decode('gb18030',errors='replace')
    cleaned=sanitize_document(text).encode('utf-8');a.output.parent.mkdir(parents=True,exist_ok=True);a.output.write_bytes(cleaned)
    a.output.with_name(a.output.name+'.redaction.json').write_text(json.dumps({'sourceSha256':hashlib.sha256(raw).hexdigest(),'publishedSha256':hashlib.sha256(cleaned).hexdigest(),'policy':'paths, usernames, personal emails, sessions and private network addresses masked; test outcomes unchanged'},indent=2),encoding='utf-8')
    print('Exported public text evidence:',a.output.name)
