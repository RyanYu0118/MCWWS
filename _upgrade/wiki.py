from pathlib import Path as P
import json,zipfile,re
p=P('WIKI.md');s=p.read_text(encoding='utf8')
for a,b in [('Paper **26.2**','Paper **26.3**'),('26.2 v2.6.4','26.3 v2.6.5'),('26.2 v1.2.20','26.3 v2.0.1'),('3.0.27','3.0.31'),('1.2.15','1.3.0'),('1.3.7','1.3.18'),('1.0.17','1.0.19'),('MC 26.2','MC 26.3'),('MC26.2','MC26.3')]:
 s='\n'.join(l.replace(a,b) if any(k in l for k in ['Terralith','Terratonic','Nullscape','Structory','Amplified Nether','AxiomPaper','本服是 Paper']) else l for l in s.split('\n'))
for f in P('plugins').glob('*.jar'):
 if f.name not in json.loads(P('_upgrade/map.json').read_bytes()).values() and not f.name.startswith(('Citizens-','Denizen-','ProtocolLib')):continue
 z=zipfile.ZipFile(f);y=z.read('paper-plugin.yml' if 'paper-plugin.yml' in z.namelist() else 'plugin.yml').decode()
 def field(k):return re.search('(?m)^'+k+': *(.+)',y)[1].strip().strip(chr(34)+chr(39))
 n=field('name');v=field('version')
 if '$' not in v and n!='AxiomPaper':s=re.sub(r'(?m)^\| '+re.escape(n)+r' \| [^|]+ \|',lambda m:'| '+n+' | '+v+' |',s)
p.write_text(s,encoding='utf8')
p=P('README.md');p.write_bytes(p.read_bytes().replace(b'26.2',b'26.3'))
