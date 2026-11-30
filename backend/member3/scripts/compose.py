"""Guard against treating reserved future profiles as an implemented complete system."""
from runtime import ROOT
import argparse,subprocess
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('profile');p.add_argument('action',choices=['up','stop','ps','logs'],default='up',nargs='?');a=p.parse_args()
    if a.profile not in ('schedule','apps'):p.error('Only schedule/apps are integrated. order/ticket/frontend/full remain reserved; Mock requires its explicit overlay.')
    cmd=['docker','compose','--profile',a.profile,a.action]
    if a.action=='up':cmd+=['-d']
    raise SystemExit(subprocess.run(cmd,cwd=ROOT).returncode)
