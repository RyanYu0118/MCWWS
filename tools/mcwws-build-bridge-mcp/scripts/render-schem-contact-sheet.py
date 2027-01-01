from pathlib import Path
from collections import Counter
from functools import lru_cache
import csv
import json
import os
import re
import tempfile
import time
from uuid import uuid4
import math
import sys

import nbtlib
import numpy as np
from PIL import Image, ImageDraw, ImageFont

game = Path(os.environ.get('MCWWS_MINECRAFT_DIR', 'D:/Minecraft/游戏主体/.minecraft'))
vendor = Path(os.environ.get(
    'MCWWS_ATLAS_DIR', str(Path.home()/'AppData/Local/MCWWS/open-source/minecraft-build-design/scripts/mcbuild/vendor/atlas')
))
if not (vendor/'assets.py').is_file():
    raise SystemExit('找不到本地 Minecraft 方块模型渲染器。请设置 MCWWS_ATLAS_DIR。')
sys.path.insert(0, str(vendor))
from assets import Assets, NORMALS, face_vertices

class CurrentAssets(Assets):
    def tile(self, texture, textures):
        resolved = {key: value.get('sprite','missingno') if isinstance(value,dict) else value
                    for key,value in textures.items()}
        if isinstance(texture,dict):
            texture=texture.get('sprite','missingno')
        return super().tile(texture, resolved)

def load_assets():
    jar = Path(os.environ.get('MCWWS_PREVIEW_CLIENT_JAR', str(game/'versions'/'26.3'/'26.3.jar')))
    if not jar.is_file():
        raise ValueError('找不到 Minecraft 客户端 JAR。请设置 MCWWS_PREVIEW_CLIENT_JAR。')
    return CurrentAssets(jar, Path(tempfile.gettempdir())/'mcwws-schematic-preview'/'textures')

def get_shape(container):
    return tuple(int(container[key]) for key in ('Height','Length','Width'))

def xyz(position):
    return np.array([int(position[axis]) for axis in ('y','z','x')], dtype=int)

def read_boxes(path):
    root = nbtlib.load(path)
    if 'Regions' in root:
        if not root['Regions']:
            raise ValueError('empty Litematica schematic')
        data_version = int(root['MinecraftDataVersion'])
        author = str(root['Metadata'].get('Author',''))
        boxes = []
        for region in root['Regions'].values():
            signed_size = xyz(region['Size'])
            shape = tuple(abs(signed_size))
            count = math.prod(shape)
            if not 0 < count <= 8_000_000:
                raise ValueError('selection too large or empty')
            origin = xyz(region['Position']) + np.minimum(signed_size + 1, 0)
            palette = [(str(tag['Name']), tuple(sorted((str(key),str(value)) for key,value in tag.get('Properties',{}).items()))) for tag in region['BlockStatePalette']]
            bits = max(2,(len(palette)-1).bit_length())
            packed = np.array(region['BlockStates'], dtype=np.int64).view(np.uint64)
            index = np.arange(count, dtype=np.uint64)*bits
            word = index//64
            offset = index%64
            values = packed[word]>>offset
            cross = offset+bits>64
            values[cross] |= packed[word[cross]+1]<<(64-offset[cross])
            values = (values & ((1<<bits)-1)).astype(np.int32).reshape(shape)
            boxes.append((origin, palette, values))
        return data_version, author, boxes
    root = root.get('Schematic',root)
    data_version = int(root['DataVersion'])
    author = str(root.get('Metadata',{}).get('Author',''))
    shape = get_shape(root)
    if not 0 < math.prod(shape) <= 8_000_000:
        raise ValueError('selection too large or empty')
    block_data = root.get('Blocks',root)
    palette = [('minecraft:air', ())]*(max(map(int,block_data['Palette'].values()))+1)
    for block, entry in block_data['Palette'].items():
        name, _, properties = block.removesuffix(']').partition('[')
        palette[int(entry)] = (name, tuple(sorted(tuple(pair.split('=',1)) for pair in properties.split(',') if '=' in pair)))
    raw = np.asarray(block_data.get('BlockData',block_data.get('Data')), dtype=np.int8).view(np.uint8)
    if (raw<128).all():
        values = raw.astype(np.int32)
    else:
        values = []
        value = offset = 0
        for number in raw.tolist():
            value |= (number & 127)<<offset
            if number < 128:
                values.append(value)
                value = offset = 0
            else:
                offset += 7
        if offset:
            raise ValueError('incomplete block array')
        values = np.array(values,dtype=np.int32)
    return data_version, author, [(np.zeros(3,dtype=int), palette, values.reshape(shape))]

invisible = {'air','cave_air','void_air','structure_void','__reserved__','barrier','light','jigsaw','structure_block',
             'moving_piston','tripwire','end_gateway','nether_portal'}
transparent = ('glass','ice','slime_block','honey_block')
normal_lookup = {name: np.array(value) for name,value in NORMALS.items()}
side_to_dir = {key: np.array([coord[1],coord[2],coord[0]]) for key,coord in normal_lookup.items()}
sun = np.array([-0.47, 0.82, 0.33])
sun /= np.linalg.norm(sun)

def font(size, bold=False):
    windows = Path(os.environ.get('WINDIR', 'C:/Windows'))/'Fonts'
    candidates = [windows/('msyhbd.ttc' if bold else 'msyh.ttc'),
                  Path('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc')]
    for candidate in candidates:
        if candidate.is_file():
            return ImageFont.truetype(candidate, size)
    return ImageFont.load_default(size)

def make_grid(path):
    version, _, boxes = read_boxes(path)
    low=np.min([origin for origin,_,_ in boxes], axis=0)
    high=np.max([origin+values.shape for origin,_,values in boxes], axis=0)
    if math.prod(high-low) > 8_000_000:
        raise ValueError('投影范围过大')
    grid=np.zeros(tuple(high-low), np.int32)
    states=[('minecraft:air',())]
    ids={states[0]:0}
    for origin,palette,values in boxes:
        lookup=[]
        for state in palette:
            if state[0].split(':')[-1] in invisible:
                lookup.append(0)
            else:
                if state not in ids:
                    ids[state]=len(states)
                    states.append(state)
                lookup.append(ids[state])
        target=grid[tuple(slice(start,start+length) for start,length in zip(origin-low,values.shape))]
        sub=np.asarray(lookup,dtype=np.int32)[values]
        np.copyto(target,sub,where=sub!=0)
    coords=np.where(grid!=0)
    if not coords[0].size:
        raise ValueError('投影没有可预览的方块')
    dimensions = grid.shape[::-1]
    grid=grid[tuple(slice(int(axis.min()),int(axis.max())+1) for axis in coords)]
    return grid, states, dimensions, version

def camera_basis(xsign,zsign):
    facing=np.array([xsign*.72, .74, zsign*.94])
    facing/=np.linalg.norm(facing)
    horizontal=np.cross([0,1,0], facing)
    horizontal/=np.linalg.norm(horizontal)
    vertical=np.cross(facing,horizontal)
    return np.array([horizontal,-vertical,facing]).T

def best_camera(grid, states):
    door_facing=Counter()
    for index, (name, properties) in enumerate(states):
        props=dict(properties)
        if name.endswith('_door') and not name.endswith('_trapdoor') and props.get('half')=='lower':
            mask=grid==index
            yy,zz,xx=np.where(mask)
            for y,z,x in zip(yy,zz,xx):
                direction=props.get('facing')
                if direction not in ('east','west','north','south'):
                    continue
                xside,zside=normal_lookup[direction][[0,2]]
                h,deep,wide=grid.shape
                wall_distance={'east':wide-x,'west':x+1,'south':deep-z,'north':z+1}[direction]
                if y < max(6,h*.43) and wall_distance < max(deep,wide)*.56:
                    clear=0
                    for step in range(1,6):
                        zi,xi=z+step*zside,x+step*xside
                        if zi<0 or xi<0 or zi>=deep or xi>=wide:
                            clear+=1
                        elif not grid[y,zi,xi]:
                            clear+=1
                    door_facing[direction]+=(1+clear)*max(.2,1-y/max(h,1))
    order=[(1,1),(1,-1),(-1,1),(-1,-1)]
    def score(option):
        x,z=option
        return door_facing['east' if x>0 else 'west']+1.25*door_facing['south' if z>0 else 'north']
    return max(order,key=score)

@lru_cache(maxsize=22000)
def model_faces(state):
    name, props=state
    block=name.split(':')[-1]
    nbt={'Name':name,'Properties':dict(props)}
    faces=assets.faces(nbt)
    if not faces and block not in invisible:
        # Render blocks whose appearance a block entity supplies with a simple material swatch.
        detail = next((word for word in ['chest','banner','sign','head','skull','bed','bell','pot'] if word in block),None)
        if detail:
            tint={'chest':(143,102,56),'banner':(131,112,85),'sign':(152,115,68),'bell':(170,129,54),
                  'pot':(141,88,61),'head':(154,138,119),'skull':(154,138,119),'bed':(148,106,95)}[detail]
            extent=(.10,.0,.10),(.90,.65,.90)
            if detail in ('sign','banner'):
                extent=(.25,.10,.45),(.75,.95,.55)
            faces=tuple((np.array(face_vertices(side,*extent)),normal,None,-1,None,False) for side,normal in normal_lookup.items())
        else:
            return (), False
    alpha_block=any(block.endswith(suffix) or suffix+'_pane' in block for suffix in transparent)
    full= (len(faces)==6 and {f[4] for f in faces}==set(NORMALS) and
           all(assets.alphas.get(f[3],False) for f in faces) and not alpha_block)
    ranges=[]
    for verts,normal,uv,tile,cull,tinted in faces:
        rgb=np.asarray(assets.averages.get(tile,(.55,.50,.43)))
        if tile==-1:
            rgb=np.asarray(tint)/255
        if tinted and block not in ('cherry_leaves','azalea_leaves','flowering_azalea_leaves','pale_oak_leaves'):
            rgb=rgb*np.asarray(assets.tint(nbt,'minecraft:plains'))
        if tile==0:
            rgb=np.array([.50,.43,.35])
        if alpha_block and 'glass' in block:
            rgb=rgb*.55+np.array([.18,.25,.27])
        shade=.68+.29*max(0,float(normal@sun))+.08*max(0,normal[1])
        rgb=tuple(np.clip((rgb*shade+.025)*255,0,255).astype(int))
        ranges.append((verts,normal,cull,rgb))
    return tuple(ranges),full

def block_offsets(grid, direction):
    output=np.zeros(grid.shape,dtype=grid.dtype)
    axis, = np.flatnonzero(side_to_dir[direction])
    step=side_to_dir[direction][axis]
    src=[slice(None)]*3
    dest=[slice(None)]*3
    src[axis]=slice(1,None) if step>0 else slice(0,-1)
    dest[axis]=slice(0,-1) if step>0 else slice(1,None)
    output[tuple(dest)]=grid[tuple(src)]
    return output

def render(path, width, height):
    grid, states, dimensions, version = make_grid(path)
    options=best_camera(grid,states)
    basis=camera_basis(*options)
    definitions=[model_faces(state) if index else ((),False) for index,state in enumerate(states)]
    opaque=np.array([definition[1] for definition in definitions])
    visible_directions=[key for key,normal in normal_lookup.items() if (normal@basis)[2]>.0]
    near={key:block_offsets(grid,key) for key in visible_directions}
    packed=[]
    for index in np.unique(grid):
        if not index:
            continue
        positions=np.column_stack(np.where(grid==index))
        points=positions[:,[2,0,1]] @ basis
        for vertices,normal,cull,rgb in definitions[index][0]:
            if (normal@basis)[2] <= 1e-5:
                continue
            projected=vertices @ basis
            if cull in near:
                neighbors=near[cull][tuple(positions.T)]
                hide=opaque[neighbors] | (neighbors==index)
                shown=points[~hide]
            else:
                shown=points
            if shown.size:
                packed.append((shown,projected,rgb))
    if not packed:
        raise ValueError(f'Unable to display {path}')
    vert=np.concatenate([base[:,None,:]+face[None,:,:] for base,face,_ in packed],axis=0)
    colors=np.asarray([rgb for base, _,rgb in packed for _ in range(len(base))],dtype=np.uint8)
    flat=vert.reshape(-1,3)
    low=flat.min(axis=0); high=flat.max(axis=0)
    ratio=min((width-18)/(high[0]-low[0]),(height-18)/(high[1]-low[1]))
    supersample=2
    image=Image.new('RGBA',(width*supersample,height*supersample))
    draw=ImageDraw.Draw(image)
    points=vert[:,:,:2]*(ratio*supersample)
    points+=np.array([width/2,height/2] )*supersample-(low[:2]+high[:2])*.5*ratio*supersample
    points=np.round(points).astype(int)
    for index in np.argsort(vert[:,:,2].mean(axis=1),kind='stable'):
        draw.polygon([tuple(pair) for pair in points[index].tolist()],fill=tuple(colors[index].tolist())+(255,))
    return image.resize((width,height),Image.Resampling.LANCZOS), dimensions, version

def clipped(text, draw, typeface, width):
    if draw.textlength(text,font=typeface)<=width:
        return text
    while text and draw.textlength(text+'…',font=typeface)>width:
        text=text[:-1]
    return text.rstrip()+'…'


FORMATS = {'.schem', '.litematic'}
JAVA_VERSIONS = {
    3465:'1.20.1', 3700:'1.20.4', 3839:'1.20.6',
    3953:'1.21', 3955:'1.21.1', 4080:'1.21.2', 4082:'1.21.3', 4189:'1.21.4',
    4325:'1.21.5', 4435:'1.21.6', 4438:'1.21.7', 4440:'1.21.8', 4554:'1.21.9',
    4556:'1.21.10', 4671:'1.21.11', 4786:'26.1', 4788:'26.1.1', 4790:'26.1.2',
    4903:'26.2', 5023:'26.3', 5136:'26.4', 5141:'26.4.1',
}

def select_files(request):
    root=Path(request['root']).resolve(strict=True)
    paths={}
    directory=request.get('directory')
    numbers=request.get('numbers') or []
    if numbers and not directory:
        raise ValueError('按编号选取时请同时指定投影目录')
    if directory:
        folder=(root/directory).resolve(strict=True)
        if not folder.is_dir() or not folder.is_relative_to(root):
            raise ValueError('请指定投影库内的目录')
        catalog_path=folder/'投影清单.csv'
        catalog={}
        if catalog_path.is_file():
            with catalog_path.open(encoding='utf-8-sig',newline='') as stream:
                for row in csv.DictReader(stream):
                    relative=row['投影文件'].replace('\\','/')
                    file=(folder/relative).resolve()
                    match=re.match(r'^(\d+) ',file.name)
                    if file.is_relative_to(folder) and match and file.suffix.lower() in FORMATS:
                        catalog[int(match[1])]=(file,row['建筑名称'])
        if numbers:
            for number in numbers:
                if number not in catalog:
                    raise ValueError(f'投影清单中没有编号 {number:03d}')
                file,title=catalog[number]
                paths.setdefault(file,(number,title))
        else:
            for number,(file,title) in sorted(catalog.items()):
                if file.is_file():
                    paths.setdefault(file,(number,title))
            for file in sorted(folder.rglob('*'),key=lambda item:item.as_posix().casefold()):
                if file.suffix.lower() in FORMATS and file.is_file():
                    file=file.resolve()
                    if file.is_relative_to(root):
                        paths.setdefault(file,(None,file.stem))
                    if len(paths)>120:
                        raise ValueError('每张图最多 120 份投影，请指定子目录或编号')
    for entry in request.get('paths') or []:
        file=(root/entry).resolve(strict=True)
        if not file.is_relative_to(root):
            raise ValueError('请选取本地投影库内的文件')
        paths.setdefault(file,(None,file.stem))
    if not paths or len(paths)>120:
        raise ValueError('请选取 1 到 120 份投影')
    for file in paths:
        if file.suffix.lower() not in FORMATS or not file.is_file():
            raise ValueError(f'找不到有效的 .schem 或 .litematic 文件 {file.name}')
    return [(file,number,title) for file,(number,title) in paths.items()]

def compose(entries, title):
    count=len(entries)
    width=max(1280, min(5120, math.ceil(math.sqrt(count)*500/16)*16))
    height=width*9//16
    edge,gap,header=32,12,112
    available_width=width-2*edge
    available_height=height-header-edge

    def card_layout(columns):
        lines=math.ceil(count/columns)
        card_w=(available_width-(columns-1)*gap)//columns
        card_h=(available_height-(lines-1)*gap)//lines
        return lines,card_w,card_h

    def score(columns):
        lines,card_w,card_h=card_layout(columns)
        return min(card_w, max(0,card_h-61)*1.25)*(1-.035*(lines*columns-count)/count)

    columns=max(range(1,min(count,19)+1),key=score)
    _,card_w,card_h=card_layout(columns)
    sheet=Image.new('RGB',(width,height),'#e9e4d9')
    draw=ImageDraw.Draw(sheet)
    draw.rectangle((0,0,width,91),fill='#283b33')
    headline=font(32,True)
    draw.text((edge,12),clipped(title,draw,headline,available_width),font=headline,fill='#f7f2e6')
    draw.text((edge,58),f'{count} 份投影  ·  尺寸为 X × Y × Z（方块）',font=font(17),fill='#d4ded1')
    font_title,font_info,font_badge=font(16,True),font(14),font(14,True)
    failed=[]
    for ordinal,(file,number,name) in enumerate(entries):
        x=edge+(ordinal%columns)*(card_w+gap)
        y=header+(ordinal//columns)*(card_h+gap)
        draw.rounded_rectangle((x,y,x+card_w-1,y+card_h-1),radius=9,fill='#f9f6ee',outline='#d6d0c3')
        version_label='—'
        dimensions_label='—'
        try:
            pic,dimensions,version=render(file,card_w-12,card_h-64)
            sheet.paste(pic,(x+6,y+7),pic)
            version_label=JAVA_VERSIONS.get(version,f'Data {version}')
            dimensions_label=' × '.join(map(str,dimensions))
        except (OSError,ValueError,KeyError,IndexError,TypeError,OverflowError) as error:
            failed.append({'file':file.name,'error':str(error)})
            draw.text((x+card_w/2,y+(card_h-61)/2),'无法预览',font=font_title,anchor='mm',fill='#795c46')
        tick='#36594a' if version_label.startswith('26.') else '#535c67'
        draw.rounded_rectangle((x+10,y+10,x+52,y+33),radius=6,fill=tick)
        draw.text((x+31,y+21),f'{number or ordinal+1:03d}',font=font_badge,fill='#ffffff',anchor='mm')
        divider=y+card_h-55
        draw.line((x+12,divider,x+card_w-12,divider),fill='#ddd8c9')
        draw.text((x+12,divider+6),clipped(name,draw,font_title,card_w-24),fill='#242d27',font=font_title)
        draw.text((x+12,divider+28),dimensions_label,fill='#5a6257',font=font_info)
        draw.text((x+card_w-12,divider+28),version_label,fill=tick,font=font_info,anchor='ra')
    return sheet,failed

def main():
    global assets
    request=json.load(sys.stdin)
    entries=select_files(request)
    title=request.get('title') or 'Minecraft 投影总览'
    output=Path(os.environ.get('MCWWS_PREVIEW_DIR','D:/Minecraft/服务器/概念设计图'))
    output.mkdir(parents=True,exist_ok=True)
    name=request.get('name') or ('schematic_contact_sheet_'+uuid4().hex[:10])
    if not re.fullmatch(r'[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}',name) or name.lower() in {
        'con','prn','aux','nul',*(f'com{i}' for i in range(1,10)),*(f'lpt{i}' for i in range(1,10))
    }:
        raise ValueError('输出名称只接受字母、数字、下划线或连字符')
    destination=output/(name+'.png')
    if destination.exists():
        raise ValueError('已有同名预览，请使用另一个输出名称')
    assets=load_assets()
    image,failed=compose(entries,title)
    if len(failed)==len(entries):
        raise ValueError('全部投影预览失败：'+failed[0]['error'])
    with tempfile.TemporaryDirectory(dir=output,prefix='.schem-preview-') as temp:
        staged=Path(temp)/'image.part'
        image.save(staged,format='PNG',optimize=True)
        for attempt in range(6):
            try:
                if os.name=='nt':
                    staged.rename(destination)
                else:
                    os.link(staged,destination)
                break
            except OSError as exc:
                if getattr(exc,'winerror',None) not in (5,32) or attempt==5:
                    raise
                time.sleep(.1*(attempt+1))
    print(json.dumps({'path':str(destination.resolve()),'count':len(entries),'rendered':len(entries)-len(failed),
                      'width':image.width,'height':image.height,'failed':failed},ensure_ascii=False))

if __name__=='__main__':
    try:
        main()
    except (OSError,ValueError,KeyError) as exc:
        raise SystemExit(str(exc)) from exc
