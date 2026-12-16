from pathlib import Path as P
import zipfile,json,re,hashlib
names={}
for p in P('plugins').glob('*.jar'):
 z=zipfile.ZipFile(p);s=z.read('paper-plugin.yml' if 'paper-plugin.yml' in z.namelist() else 'plugin.yml').decode('utf8','ignore')
 n=re.search('(?m)^name: *(.+)',s)[1].strip()
 if n in names:print('duplicate',n)
 names[n]=p.name
 m=re.search('(?m)^main: *(.+)',s)[1].strip().strip(chr(34)+chr(39)).replace('.','/')+'.class'
 if m not in z.namelist():print('missing',p,m)
print('plugins',len(names))
for x,y in json.loads(P('_upgrade/map.json').read_bytes()).items():
 p=P(x);f=p if x.endswith('.zip') else p.with_name(y)
 if 'UltimateShop-' in y:continue
 if f.read_bytes()!=(P('_upgrade')/y).read_bytes():print('mismatch',f)
 if x.endswith('.zip'):print(y,zipfile.ZipFile(f).testzip())
