"""Build original pixel art atlases for the bipeds in HarborNpcRenderer."""
from pathlib import Path
import struct
import zlib
from random import Random

root = Path(__file__).resolve().parents[1] / "src/main/resources/assets/tidal_fleet/textures/entity/harbor"
root.mkdir(exist_ok=True, parents=True)
size = 256

def rgb(s):
    return tuple(bytes.fromhex(s))

def shade(c, n):
    return tuple(min(255, max(0, v+n)) for v in c)

def rect(x,y,w,h,c,noise=0):
    for j in range(y,y+h):
        for i in range(x,x+w):
            canvas[j][i] = bytes((*shade(c, rng.randint(-noise,noise) if noise else 0),255))

def chunk(kind, raw):
    return struct.pack(">I",len(raw))+kind+raw+struct.pack(">I",zlib.crc32(kind+raw))

def write(path):
    raw=b"".join(bytes(1)+b"".join(row) for row in canvas)
    ihdr=struct.pack(">IIBBBBB",size,size,8,6,0,0,0)
    path.write_bytes(bytes.fromhex("89504E470D0A1A0A")+chunk(b"IHDR",ihdr)+
                     chunk(b"IDAT",zlib.compress(raw,9))+chunk(b"IEND",b""))

# Coat, accent, hat, two complexions, two hair shades, irises
roles=[
    "406762 b8522b 64351d c18154 f2bb90 65331d b05529 27767d",
    "137c73 e05134 9a2631 c6895e 905437 241921 251c2a 764528",
    "3e527b ab3332 492e57 d9a27a eab788 372320 8c4026 355999",
    "efe4c8 bb2a2a 20395b 965533 e6ab77 291513 ebae4c 347886",
    "472c4c ab354b 221b29 f1b68c a76143 b7a89c 2f1e25 4c7852",
    "c7741e f6c552 e7a72b b57c52 f1ba91 c6bbaa 6e3e28 4b8097",
    "1e375c b2212f 182237 f1b484 854b2e 714126 21181b 2c666b",
    "5f2863 9f233a 6e2344 e3aa76 c88758 e9d2ac 42252d 36528b"
]
gold,leather,cream,ink,metal,white = map(rgb,"ffc24b 713c23 fff0cb 211824 83c7cc fffefa".split())
for look in range(16):
    role,alt=divmod(look,2)
    canvas=[[bytes(4) for x in range(size)] for y in range(size)]
    rng=Random(469+look)
    colors=list(map(rgb,roles[role].split()))
    coat,accent,cap=colors[:3]
    skin,hair,iris=colors[3+alt],colors[5+alt],colors[7]
    if alt:
        coat=shade(coat,12)
        if role in [0,1,2,4,7]: coat,accent=accent,coat
    for i,c in enumerate([coat,accent,gold,leather,hair,cream,ink,skin,cap,metal]):
        rect(i%2*128,64+i//2*32,128,32,c,8)
    # Head, ears, shaded jaw, locks in the transparent hat layer.
    rect(0,0,64,32,hair,11)
    rect(32,0,16,16,shade(skin,-23),6)
    rect(16,16,16,16,skin,5)
    rect(16,30,16,2,shade(skin,-12),3)
    for x in [13,32]:
        rect(x,24,3,5,shade(skin,-12))
        rect(x+1,26,1,2,gold if role in [1,3,6] else shade(skin,-35))
    for i in range(16):
        rect(80+i,16,1,rng.randint(2,4)+(2 if i in (0,15) else 0),hair,8)
    for x in [16,30]:
        rect(x,17,2,6,hair,9)
        rect(x+64,18,1,7,hair,7)
    for x in [18,26]:
        rect(x,22,4,1,shade(hair,-28))
        rect(x,24,4,2,white)
        k=x+(2 if x==18 else 0)
        rect(k,24,2,2,iris)
        rect(k,24,2,1,ink)
        if alt:
            rect(x-1 if x==18 else x+4,23,1,2,ink)
            rect(x,27,3,1,shade(skin,-18))
    rect(23,26,2,1,shade(skin,-31))
    rect(22,29,4,1,rgb("98473d") if alt else shade(skin,-64))
    if not alt and role in (0,4,5,6,7):
        rect(17,30,14,2,hair,11)
        for x in [16,30]: rect(x,26,2,6,hair,10)
        rect(84,28,8,1,shade(hair,-14),6)
        for x in [83,90]: rect(x,29,2,1,hair)
    if role==2:
        for x in [81,89]:
            rect(x,23,6,1,ink)
            rect(x,26,6,1,ink)
            for dx in [0,5]:rect(x+dx,24,1,2,ink)
        rect(87,24,2,1,gold)
    # Legs and boots, sleeve cuffs and hands. Limb UVs are mirrored by HumanoidModel.
    rect(0,32,32,32,rgb("29364b"),8)
    rect(0,47,32,2,rgb("202234"),4)
    rect(0,53,32,11,shade(leather,-25),6)
    rect(0,53,32,2,leather,7)
    rect(0,62,32,2,ink,4)
    rect(8,55,2,2,gold)
    rect(80,32,32,32,coat,7)
    rect(80,57,32,7,skin,6)
    rect(80,54,32,3,accent,6)
    rect(80,56,32,1,gold)
    if role in [6,7]:
        rect(80,40,32,3,gold,9)
        rect(80,51,32,1,gold,9)
    if role==3:
        for y in range(43,54,4): rect(80,y,32,2,cap)
    rect(32,32,48,32,coat,8)
    rect(32,60,48,4,shade(coat,-15),7)
    rect(40,40,16,16,shade(coat,8),8)
    if role==3:
        for y in range(43,56,4): rect(32,y,48,2,cap)
    else:
        for j in range(7):
            rect(41+j,40+j,14-2*j,1,cream)
            rect(40+j,40+j,1,1,gold)
            rect(55-j,40+j,1,1,gold)
        for y in [48,51,54,61]:
            for x in [44,50]:rect(x,y,2,2,gold)
    rect(32,56,48,4,leather if role!=3 else accent,6)
    rect(45,56,6,4,gold)
    rect(46,57,4,2,ink)
    if role==0:
        for x in [42,52]:rect(x,40,2,9,leather)
    if role in [1,5,6]:
        for j in range(16): rect(40+j,54-j,2,3,accent if role==6 else leather)
    write(root/f"{look}.png")
