from pathlib import Path as P
import json,zipfile,re,shutil
assert P.cwd().name=='26.3'
d=P('_upgrade')
z=zipfile.ZipFile('versions/26.3/paper-26.3.jar')
for p in P('world/datapacks').glob('mcwws_*'):
 for f in p.rglob('*.json'):
  a=json.loads(z.read(f.relative_to(p).as_posix()))
  if f.name=='overworld.json':a.update(height=2096,logical_height=2096,min_y=-64)
  else:
   for k in ('title','description'):a['display'][k]=json.loads(f.read_bytes())['display'][k]
  f.write_text(json.dumps(a,ensure_ascii=False,indent=2),encoding='utf8')
 f=p/'pack.mcmeta';a=json.loads(f.read_bytes());a['pack'].update(min_format=121,max_format=121);f.write_text(json.dumps(a,ensure_ascii=False,indent=2),encoding='utf8')
for x,y in json.loads((d/'map.json').read_bytes()).items():
 p=P(x);b=d/'old'/p;b.parent.mkdir(exist_ok=True,parents=True)
 if not b.exists():p.rename(b)
 shutil.copy2(d/y,p if p.suffix=='.zip' else p.with_name(y))
for p in [P('start.bat'),P('autostart-hidden.ps1'),P('tools/scripts/start-server-gui.ps1'),*P('tools').glob('mcwws-*/build.ps1')]:
 if 'client' in str(p) or 'android' in str(p):continue
 s=p.read_bytes()
 s=re.sub(rb'paper-api/[^/"]+/paper-api-[^"]+?\.jar',b'paper-api/26.3.build.273-stable/paper-api-26.3.build.273-stable.jar',s)
 s=re.sub(rb'paper-26\.2-\d+\.jar',b'paper-26.3-273.jar',s).replace(b'paper-26.2-',b'paper-26.3-').replace(b'Paper 26.2',b'Paper 26.3').replace(b'Server 26.2',b'Server 26.3')
 if p.name=='start-server-gui.ps1':s=b'$Root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)\n'+s.split(b'\n',1)[1]
 p.write_bytes(s)
