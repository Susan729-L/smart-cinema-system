"""Apply/recheck V3 on Docker MySQL. Requires a verified preflight backup; no table/data deletion."""
from pathlib import Path
from runtime import evidence_dir
import subprocess,json,hashlib,sys,argparse,datetime
ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('version',nargs='?',default='V3',choices=['V3','V4']);parser.add_argument('--backup-report',type=Path,required=True);ARGS=parser.parse_args();VERSION=ARGS.version
assert VERSION in ('V3','V4')
SQL=ROOT/'database/migrations'/({'V3':'V3__stable_seats_lifecycle.sql','V4':'V4__operation_results.sql'}[VERSION])
def mysql(sql):
    result=subprocess.run(['docker','compose','exec','-T','mysql','sh','-c','exec mysql --default-character-set=utf8mb4 -uroot --password="$MYSQL_ROOT_PASSWORD" --batch --skip-column-names cinema_schedule'],cwd=ROOT,input=sql.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if result.returncode:raise RuntimeError(result.stderr.decode(errors='replace'))
    return result.stdout.decode('utf-8').strip()
if __name__=='__main__':
    report=json.loads(ARGS.backup_report.read_text(encoding='utf-8'))
    backup=Path(report['backupPath']);assert hashlib.sha256(backup.read_bytes()).hexdigest()==report['sha256'],'Backup missing or changed'
    checksum=hashlib.sha256(SQL.read_bytes()).hexdigest()
    mysql('CREATE TABLE IF NOT EXISTS schema_migration(version VARCHAR(32) PRIMARY KEY,checksum CHAR(64) NOT NULL,applied_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3));')
    prior=mysql(f"SELECT checksum FROM schema_migration WHERE version='{VERSION}'")
    assert not prior or prior==checksum,'Applied migration checksum differs; create a new migration instead'
    before=mysql('SELECT COUNT(*),COALESCE(SUM(id),0) FROM seat') if prior else None
    mysql(SQL.read_text(encoding='utf-8'))
    mysql(f"INSERT INTO schema_migration(version,checksum) VALUES('{VERSION}','{checksum}') ON DUPLICATE KEY UPDATE checksum=VALUES(checksum);")
    after=mysql('SELECT COUNT(*),COALESCE(SUM(id),0) FROM seat')
    if before:assert before==after,'Repeat migration changed stable seats'
    result={'status':'PASS','repeat':bool(prior),'checksum':checksum,'seatCountAndIdSum':after,'businessCounts':mysql('SELECT (SELECT COUNT(*) FROM movie),(SELECT COUNT(*) FROM hall),(SELECT COUNT(*) FROM showtime)')}
    target=evidence_dir('round3')/(('migration-repeat.json' if prior else 'migration-first.json') if VERSION=='V3' else ('V4-repeat.json' if prior else 'V4-first.json'))
    if target.exists():target=target.with_name(target.stem+'-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S')+'.json')
    target.write_text(json.dumps(result,indent=2),encoding='utf-8');print(result)
