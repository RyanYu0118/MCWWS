exec(open(__import__('os').environ['TEMP']+'/mc263.py',encoding='utf-8-sig').read().split('jobs=')[0])
def ci(t):
 n,url=t
 try:
  a=data(url+'/lastSuccessfulBuild/api/json')
  files=[i['relativePath'] for i in a['artifacts'] if i['fileName'].endswith('.jar') and not any(x in i['fileName'] for x in ['sources','javadoc','original-'])]
  print(n,a['number'],files[:4],flush=True)
  if len(files)==1:
   p=d/P(files[0]).name;p.write_bytes(get(url+'/'+str(a['number'])+'/artifact/'+files[0]));assert zipfile.is_zipfile(p)
 except Exception as e:print(n,e)
with cf.ThreadPoolExecutor(6) as pool:list(pool.map(ci,[(n,'https://ci.citizensnpcs.co/job/'+n) for n in ['Citizens2','Sentinel']]+[(n,'https://ci.citizensnpcs.co/job/'+n) for n in ['Denizen','Depenizen']]+[('ProtocolLib','https://ci.dmulloy2.net/job/ProtocolLib'),('DenizenDev','https://ci.denizenscript.com/job/Denizen_Developmental'),('DepenizenDev','https://ci.denizenscript.com/job/Depenizen')]))
