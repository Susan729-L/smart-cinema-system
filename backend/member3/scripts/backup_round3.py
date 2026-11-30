"""Create a private mysqldump backup outside the source tree and a public checksum/preflight report."""
from pathlib import Path
from runtime import evidence_dir
import argparse,subprocess,hashlib,json,datetime
ROOT=Path(__file__).resolve().parents[1]
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--backup-dir',type=Path,default=ROOT.parent/'05_运行数据'/'数据库备份');a=p.parse_args()
    directory=a.backup_dir.resolve()
    assert not directory.is_relative_to(ROOT),'Backups must remain outside source delivery'
    directory.mkdir(parents=True,exist_ok=True);stamp=datetime.datetime.now().strftime('%Y%m%d-%H%M%S');backup=directory/f'cinema-{stamp}.sql'
    with backup.open('xb') as output:
        r=subprocess.run(['docker','compose','exec','-T','mysql','sh','-c','exec mysqldump -uroot --password="$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --no-tablespaces cinema_schedule'],cwd=ROOT,stdout=output,stderr=subprocess.PIPE)
    assert r.returncode==0,r.stderr.decode(errors='replace');assert backup.stat().st_size>1000
    statement="SELECT 'counts',(SELECT COUNT(*) FROM movie),(SELECT COUNT(*) FROM hall),(SELECT COUNT(*) FROM showtime); SELECT 'layout_conflict',id FROM hall WHERE rows_count>50 OR seats_per_row>50 OR rows_count*seats_per_row>500; SELECT 'clearance_conflict',a.id,b.id FROM showtime a JOIN showtime b ON a.hall_id=b.hall_id AND a.id<b.id AND a.status='SCHEDULED' AND b.status='SCHEDULED' AND a.start_time<DATE_ADD(b.end_time,INTERVAL 15 MINUTE) AND b.start_time<DATE_ADD(a.end_time,INTERVAL 15 MINUTE);"
    r=subprocess.run(['docker','compose','exec','-T','mysql','sh','-c','exec mysql -uroot --password="$MYSQL_ROOT_PASSWORD" --batch cinema_schedule'],cwd=ROOT,input=statement.encode(),stdout=subprocess.PIPE,stderr=subprocess.PIPE);assert r.returncode==0
    report={'backupPath':str(backup),'bytes':backup.stat().st_size,'sha256':hashlib.sha256(backup.read_bytes()).hexdigest(),'preflight':r.stdout.decode('utf-8')}
    target=evidence_dir('round3')/f'preflight-backup-{stamp}.json';target.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8');print(target.name)
