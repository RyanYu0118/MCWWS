import json
import struct
import sys
from pathlib import Path
import numpy as np

# Sample the original 16-block cells at their centers, including claim cutouts.
grid = np.zeros((441, 120, 440), dtype=np.uint8)
origin = np.array([-3500, 1, -2739])
colors = [0, 0x506064, 0x45454b, 0x35353b, 0x99999b, 0xbac2c7, 0x86eaff]
with open("../../logs/engine-16x/jobs.jsonl", encoding="utf8") as jobs:
    for line in jobs:
        job = json.loads(line)
        block = job["block"]
        color = next((i for name, i in (("terracotta",1), ("polished",2), ("deepslate",3),
                      ("andesite",4), ("light_gray",5), ("lantern",6), ("ice",6)) if name in block), 4)
        lo, hi = [(np.array([job[a + n] for a in "xyz"]) - origin + offset)//16
                  for n, offset in (("1",7), ("2",8))]
        grid[tuple(map(slice, lo, hi))] = color

# Keep a representative sample per 4x2x4 group. Merge coplanar runs.
grid = np.pad(grid[:,20:,:], ((0,3),(0,0),(0,0))).reshape(111,4,50,2,110,4).max((1,3,5))
edges = [np.minimum(o + np.arange(n+1)*step, limit) for o,n,step,limit in
         zip((-3500,320,-2739),grid.shape,(64,32,64),(3556,1921,4301))]
faces = bytearray()
for axis in range(3):
    u, v = (axis+1)%3, (axis+2)%3
    layers = grid.transpose(axis,u,v)
    for sign in (-1,1):
        for h, layer in enumerate(layers):
            neighbor = layers[h+sign] if 0 <= h+sign < len(layers) else 0
            mask = np.where(neighbor == 0, layer, 0)
            for a,b in zip(*mask.nonzero()):
                c = mask[a,b]
                if not c:
                    continue
                end = b+1
                while end < mask.shape[1] and mask[a,end] == c:
                    end += 1
                stop = a+1
                while stop < mask.shape[0] and np.all(mask[stop,b:end] == c):
                    stop += 1
                mask[a:stop,b:end] = 0
                shade = (0.83, 1 if sign>0 else 0.6, 0.72)[axis]
                rgb = sum(int(((colors[c]>>i)&255)*shade)<<i for i in (0,8,16))
                faces.extend(struct.pack(">I", 0xff000000|rgb))
                corners = [(a,b),(stop,b),(stop,end),(a,end)]
                for i,j in (corners if sign>0 else reversed(corners)):
                    p = [0]*3
                    p[axis],p[u],p[v] = edges[axis][h+int(sign>0)],edges[u][i],edges[v][j]
                    faces.extend(struct.pack(">hhh",*p))
assert 0 < len(faces) < 2000000
(Path(sys.argv[1]) / "engine.bin").write_bytes(faces)
print(len(faces)//28, "quads", len(faces), "bytes")
