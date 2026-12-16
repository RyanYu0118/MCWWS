exec(open('_upgrade/ci.py').read().split('with cf.')[0])
base='https://ci.citizensnpcs.co'
def load(n):
 try:
  url=base+re.findall('href="([^"]+jar)"',get(base+'/job/'+n+'/').decode())[0] if n!='ProtocolLib' else 'https://ci.dmulloy2.net/job/ProtocolLib/779/artifact/build/libs/ProtocolLib.jar'
  p=d/P(url).name;p.write_bytes(get(url));z=zipfile.ZipFile(p);print(p,[x for x in z.namelist() if '26_3' in x][:1],z.read('plugin.yml')[:120])
 except Exception as e:print(n,e)
with cf.ThreadPoolExecutor(4) as pool:list(pool.map(load,['Denizen_Developmental','Citizens2','ProtocolLib']))
