exec(open('_upgrade/ci.py').read().split('with cf.')[0])
a=data(next(v['url'] for v in data('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json')['versions'] if v['id']=='26.3'))
h=data(a['assetIndex']['url'])['objects']['minecraft/lang/zh_cn.json']['hash']
p=next(P('../..').glob('*/.minecraft/assets/objects/'+h[:2]+'/'+h),None)
b=p.read_bytes() if p else get('https://resources.download.minecraft.net/'+h[:2]+'/'+h)
assert hashlib.sha1(b).hexdigest()==h
print(len(json.loads(b)),h)
(d/'zh_cn.json').write_bytes(b)
