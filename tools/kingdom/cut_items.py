"""Cuts the 24 kingdom item icons from the Gemini item sheet (project file kingdoms/concept/20-kingdom-items.png,
a 6 x 4 grid in the same order as make_items.ITEMS) into 16x16 textures with a dark outline.

Usage: python3 tools/kingdom/cut_items.py SHEET.png src/main/resources/assets/kingdom_core/textures/item
"""
import sys
from PIL import Image, ImageDraw
from collections import deque
names=["naga_steel","lichbound_silver","hydrafire_bronze","ghastglass_steel","frostforged_steel","crownmetal","ley_crystal","royal_seal","soul_ash","moonpetal","brass_gear","mana_crystal","poison_ward","blight_ward","shadow_ward","blood_ward","fire_ward","frost_ward","rune_of_vigor","rune_of_warding","rune_of_swiftness","rune_of_might","rune_of_reach","rune_of_fortune"]
im=Image.open(sys.argv[1]).convert('RGB'); W,H=im.size; out=sys.argv[2]
cw,ch=W/6,H/4
for i,n in enumerate(names):
    r,c=divmod(i,6)
    box=(int(c*cw+cw*0.17),int(r*ch+ch*0.17),int((c+1)*cw-cw*0.17),int((r+1)*ch-ch*0.17))
    cell=im.crop(box); w,h=cell.size; px=cell.load()
    bg=px[3,3]
    def isbg(p): return sum(abs(p[k]-bg[k]) for k in range(3))<70 and max(p)-min(p)<22
    mask=[[False]*h for _ in range(w)]
    q=deque([(0,0),(w-1,0),(0,h-1),(w-1,h-1)])
    for x,y in q: mask[x][y]=True
    while q:
        x,y=q.popleft()
        for nx,ny in ((x+1,y),(x-1,y),(x,y+1),(x,y-1)):
            if 0<=nx<w and 0<=ny<h and not mask[nx][ny] and isbg(px[nx,ny]):
                mask[nx][ny]=True; q.append((nx,ny))
    rgba=cell.convert('RGBA'); pa=rgba.load()
    for x in range(w):
        for y in range(h):
            if mask[x][y]: pa[x,y]=(0,0,0,0)
    bb=rgba.getbbox(); rgba=rgba.crop(bb)
    s=max(rgba.size); sq=Image.new('RGBA',(s,s),(0,0,0,0)); sq.paste(rgba,((s-rgba.size[0])//2,(s-rgba.size[1])//2))
    small=sq.resize((14,14),Image.BOX); sp=small.load()
    for x in range(14):
        for y in range(14):
            p=sp[x,y]
            sp[x,y]=(p[0],p[1],p[2],255) if p[3]>110 else (0,0,0,0)
    icon=Image.new('RGBA',(16,16),(0,0,0,0)); icon.paste(small,(1,1)); ip=icon.load()
    # dark outline around opaque pixels
    edge=[]
    for x in range(16):
        for y in range(16):
            if ip[x,y][3]==0 and any(0<=x+dx<16 and 0<=y+dy<16 and ip[x+dx,y+dy][3]==255 and ip[x+dx,y+dy][:3]!=(30,24,30) for dx,dy in ((1,0),(-1,0),(0,1),(0,-1))):
                edge.append((x,y))
    for x,y in edge: ip[x,y]=(30,24,30,255)
    icon.save(f"{out}/{n}.png")
