"""Regenerate rigging model JSON with the game texture palette."""
from pathlib import Path
import json

root = Path(__file__).resolve().parents[1] / "src/main/resources"
assets = root / "assets/tidal_fleet"
data = root / "data/tidal_fleet"

def write(path, obj):
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2)+"\n", encoding="utf-8")

def register(name, ru, en, pattern, ingredients, count, variants):
    for locale, text in [("ru_ru", ru), ("en_us", en)]:
        path = assets / f"lang/{locale}.json"
        lang = json.loads(path.read_text(encoding="utf-8"))
        lang["block.tidal_fleet."+name] = text
        write(path, lang)
    write(assets/f"items/{name}.json", {"model":{"type":"minecraft:model","model":f"tidal_fleet:block/{name}"}})
    write(assets/f"blockstates/{name}.json", {"variants":variants})
    write(data/f"recipe/{name}.json", {"type":"minecraft:crafting_shaped","category":"misc",
        "pattern":pattern,"key":ingredients,"result":{"id":"tidal_fleet:"+name,"count":count}})
    loot = (data/"loot_table/blocks/helm.json").read_text(encoding="utf-8")
    (data/f"loot_table/blocks/{name}.json").write_text(loot.replace(":helm",":"+name),encoding="utf-8")

textures = dict(wood="stripped_spruce_log",rim="dark_oak_planks",gold="gold_block",rope="stripped_oak_log",
                red="red_wool",cream="white_wool",shadow="light_gray_wool",edge="yellow_terracotta")
parts = []
def box(x,y,z,X,Y,Z,t):
    parts.append({"from":[x,y,z],"to":[X,Y,Z],
        "faces":{f:{"texture":"#"+t} for f in "up down north south east west".split()}})

def save(name, particle):
    values = {k:"minecraft:block/"+v for k,v in textures.items()}
    values["particle"] = "#"+particle
    write(assets/f"models/block/{name}.json",
        {"parent":"minecraft:block/block", "textures":values, "elements":parts})
    parts.clear()

register("mast","Мачта","Mast",["L","S","L"],{"L":"#minecraft:logs","S":"minecraft:string"},6,
    {"axis=y":{"model":"tidal_fleet:block/mast"},"axis=x":{"model":"tidal_fleet:block/mast","x":90,"y":90},
     "axis=z":{"model":"tidal_fleet:block/mast","x":90}})
box(5,0,5,11,16,11,"wood")
box(4.5,0,4.5,11.5,2,11.5,"rim")
box(4.4,1,4.4,11.6,1.5,11.6,"gold")
for y in [13,14,15]:
    box(4.6,y,4.6,11.4,y+0.85,11.4,"rope")
save("mast","wood")

register("spire","Шпиль мачты","Mast finial",["GR","M "],
    {"G":"minecraft:gold_nugget","R":"minecraft:red_wool","M":"tidal_fleet:mast"},1,
    {"":{"model":"tidal_fleet:block/spire"}})
box(4,0,4,12,2,12,"rim")
box(4.5,2,4.5,11.5,3,11.5,"gold")
box(6,3,6,10,7,10,"wood")
box(7,7,7,9,16,9,"gold")
box(6,13,6,10,15,10,"gold")
for i in range(6):
    z = [7,6.6,6.2,6.6,7,7.4][i]
    box(9+2*i,7+i*0.5,z,11+2*i,13-i*0.35,z+0.65,"red")
    box(9+2*i,12.5-i*0.35,z-0.05,11+2*i,13-i*0.35,z+0.7,"gold")
save("spire","gold")

variants = {}
for top,bottom,suffix in [(True,True,""),(True,False,"_top"),(False,False,"_middle"),(False,True,"_foot")]:
    name = "sail"+suffix
    for angle, direction in enumerate(["north","east","south","west"]):
        key = f"bottom={bottom},facing={direction},top={top}".lower()
        variants[key]={"model":"tidal_fleet:block/"+name,"y":90*angle}
    for i in range(8):
        bend = max(0, 7-i if bottom else 0, i if top else 0)
        z = round(2.5+4.5*(bend/7)**2,2)
        fabric = "red" if bottom and i in (0,1,2) or top and i==7 else "cream"
        box(0,i*2,z,16,i*2+2,z+1.6,fabric)
        box(0,i*2,z-0.18,0.55,i*2+2,z+1.78,"edge" if fabric=="red" else "shadow")
        if bottom and i==2 or top and i==7:
            y = i*2+(1.5 if bottom else 0)
            box(0,y,z-0.12,16,y+0.5,z+1.72,"gold")
    if top:
        for x in (2,12):
            box(x,15,7,x+1.5,23,8.5,"rope")
            box(x-0.25,15,6.6,x+1.75,16,8.8,"gold")
    save(name,"cream")
register("sail","Парус","Sail",["SSS","WWW"," R "],
    {"S":"minecraft:string","W":"minecraft:white_wool","R":"minecraft:red_wool"},8,variants)


def directed(name):
    return {"facing="+f:{"model":"tidal_fleet:block/"+name,"y":i*90}
            for i,f in enumerate(["north","east","south","west"])}

textures.update(glass="lapis_block",light="ochre_froglight_side",black="polished_blackstone",jade="oxidized_copper")
def turn(deg,y=9):
    if deg:
        parts[-1]["rotation"]={"axis":"z","origin":[8,y,8],"angle":deg}

def wheel(radius,y,z):
    k=radius/6
    for angle in [0,45]:
        for x1,y1,x2,y2 in [(-8,-.4,8,.4),(-.4,-8,.4,8)]:
            box(8+x1*k,y+y1*k,z,8+x2*k,y+y2*k,z+0.9,"wood")
            turn(angle,y)
        for side in (-1,1):
            px=8+side*5.7*k
            py=y+side*5.7*k
            box(px-.58*k,y-2.6*k,z-.3,px+.58*k,y+2.6*k,z+1.25,"rim")
            turn(angle,y)
            box(8-2.6*k,py-.58*k,z-.3,8+2.6*k,py+.58*k,z+1.25,"rim")
            turn(angle,y)
            for x1,y1 in [(8+side*7.6*k,y),(8,y+side*7.6*k)]:
                box(x1-.56*k,y1-.56*k,z-.28,x1+.56*k,y1+.56*k,z+1.15,"gold")
                turn(angle,y)
    box(8-1.6*k,y-1.6*k,z-.6,8+1.6*k,y+1.6*k,z+1.8,"gold")
    box(8-k,y-k,z-1,8+k,y+k,z-.5,"glass")

box(2,0,4,14,1.5,15,"rim")
box(4,1.5,6,12,2,13,"gold")
box(6,2,7,10,11,12,"wood")
box(5.5,8,6,10.5,12,13,"rim")
box(6,9,3,10,11,14,"gold")
wheel(6.7,10,3)
save("helm","wood")
write(assets/"blockstates/helm.json",{"variants":directed("helm")})

register("winch","Лебёдка парусов","Sail winch",["SSS","IMI","PPP"],
    {"S":"minecraft:string","I":"minecraft:iron_ingot","M":"tidal_fleet:mast","P":"#minecraft:planks"},1,directed("winch"))
box(0,0,1,16,2,15,"rim")
for x in [1,12]:
    box(x,2,4,x+3,10,13,"wood")
    box(x-.2,9,x*0+4,x+3.2,10,13,"gold")
box(0,6,7,16,8,10,"black")
for x in [4,11]:
    box(x,3,4,x+1,11,13,"rim")
for i in range(6):
    box(5+i,4,5,5.87+i,10,12,"rope")
box(7,6,2,9,8,6,"gold")
wheel(4,7,1.5)
box(2.4,6.6,-1,3.35,7.4,2,"jade")
box(2,6,-1,3.6,8,0,"rim")
save("winch","wood")

register("gallery","Кормовое окно","Gallery window",["PPP","GAG","PPP"],
    {"G":"minecraft:glass_pane","A":"minecraft:gold_nugget","P":"#minecraft:planks"},4,directed("gallery"))
box(0,0,2,16,16,16,"rim")
box(1,2,1.5,15,14,2,"glass")
for x in [1,6,11]:
    box(x,3,1.15,x+4,13,1.6,"light")
    box(x+1.8,3,0.9,x+2.2,13,1.15,"rope")
for x in [0,5,10,15]:
    box(x,1,0,x+1,15,2,"wood")
    box(x-.25,12.5,-.4,x+1.25,14,1,"gold")
for y in [1,14]:
    box(0,y,-.6,16,y+1,3,"gold")
box(0,8,.45,16,9,2,"rim")
box(0,0,-1,16,1,4,"jade")
save("gallery","rim")

register("rail","Резной фальшборт","Carved rail",["PPP","SGS","PPP"],
    {"P":"#minecraft:planks","S":"minecraft:stick","G":"minecraft:gold_nugget"},8,directed("rail"))
box(0,0,6,16,3,10,"rim")
for x in [1,5,9,13]:
    box(x,3,7,x+2,12,9,"wood")
    box(x-.4,4,6.6,x+2.4,6,9.4,"rope")
    box(x-.2,10,6.8,x+2.2,11,9.2,"gold")
box(0,12,5.5,16,14,10.5,"rim")
box(0,14,5.3,16,14.7,10.7,"gold")
save("rail","wood")

register("shroud","Ванты","Ratlines",["S S","SSS","S S"],{"S":"minecraft:string"},8,directed("shroud"))
for x in [2,13]: box(x,0,7,x+1,16,8,"rim")
for y in [2,7,12]: box(1,y,6.6,15,y+.75,7.7,"rope")
save("shroud","rope")
register("pump","Трюмная помпа","Bilge pump",[" I ","RBR","PPP"],
    {"I":"minecraft:iron_ingot","R":"minecraft:redstone","B":"minecraft:bucket","P":"#minecraft:planks"},1,directed("pump"))
textures.update(metal="iron_block",lamp="redstone_block")
box(0,0,0,16,2,16,"rim")
box(2,2,2,14,4,14,"black")
box(3,4,4,10,13,12,"jade")
for y in [4,10,13]:
    box(2.6,y,3.6,10.4,y+1,12.4,"gold")
box(5,14,7,8,16,9,"metal")
box(10,6,6,14,10,10,"metal")
box(11,7,5,15,14,11,"rim")
box(11,10,1,15,14,6,"metal")
box(11.5,10.5,0.9,14.5,13.5,1.1,"black")
box(4,6,3,9,10,4,"black")
box(5,7,2.7,8,9,3.2,"lamp")
save("pump","jade")

# The port has no facing property. Its counter faces the channel (+Z).
textures.update(teal="cyan_wool", paper="sandstone_top")
def anchor(z):
    for x,y,X,Y in [(7.4,4,8.6,11.5),(5.5,9,10.5,10),(6,3.8,10,5),
                    (4.4,4.6,6.2,5.8),(9.8,4.6,11.6,5.8),
                    (3.8,5.7,5.1,7.3),(10.9,5.7,12.2,7.3),
                    (6.6,11,7.5,13.2),(8.5,11,9.4,13.2),(7.5,12.4,8.5,13.2)]:
        box(x,y,z,X,Y,z+.58,"gold")

box(0,0,0,16,2,16,"rim")
box(.6,2,.6,15.4,13,15.4,"wood")
box(0,13,0,16,14,16,"gold")
box(0,14,0,16,15,16,"rim")
for x in [0,14]:
    box(x,2,0,x+2,13,16,"rim")
    for y in [2,11.7]: box(x-.1,y,-.1,x+2.1,y+.8,16.1,"gold")
box(2,2,15.4,14,13,15.8,"teal")
box(2,2,15.8,14,2.7,16,"gold")
anchor(15.8)
box(1,15,5,12,15.6,13,"red")
for x in [1.4,6.7]:
    box(x,15.6,5.3,x+4.9,16.4,12.7,"paper")
    for z in [7,8,9,10,11]:
        box(x+.65,16.4,z,x+3.8,16.48,z+.25,"wood")
box(12.3,15,2,15,17,5,"glass")
box(12.8,17,2.4,14.6,17.4,4.6,"gold")
for i in range(5):
    box(13-i*.6,17.4+i,3,14.2-i*.6,18.4+i,4,"cream")
box(12.5,15,10,15,16,13,"red")
box(13,16,10.5,14.5,18,12.5,"gold")
save("port","wood")

register("harbor_sign","Вывеска гавани","Harbor sign",["I I","PCP"," G "],
    {"I":"minecraft:iron_nugget","P":"#minecraft:planks","C":"minecraft:cyan_wool",
     "G":"minecraft:gold_nugget"},2,directed("harbor_sign"))
for x in [2,13]:
    box(x,12,7,x+1,16,9,"black")
    box(x-.4,14,6.5,x+1.4,15,9.5,"gold")
box(.5,2,6.5,15.5,14,9.5,"rim")
for z in [6.15,9.5]:
    box(1.25,2.75,z,14.75,13.4,z+.35,"teal")
for y in [2.4,13.6]: box(.5,y,6,15.5,y+.45,10,"gold")
anchor(5.58)
anchor(9.85)
save("harbor_sign","rim")

register("bollard","Швартовая тумба","Mooring bollard",[" S ","SIS","PPP"],
    {"I":"minecraft:iron_ingot","S":"minecraft:string","P":"#minecraft:planks"},2,directed("bollard"))
box(1,0,1,15,1.5,15,"rim")
box(2,1.5,2,14,2,14,"black")
for x in [2,12]:
    for z in [2,12]: box(x,2,z,x+2,2.6,z+2,"gold")
box(5,2,5,11,11,11,"black")
for y in [3,4.5,6]:
    box(3.9,y,3.9,12.1,y+1.22,12.1,"rope")
box(2,8,5,14,10,11,"black")
box(4,11,4,12,12,12,"gold")
box(4.5,12,4.5,11.5,12.6,11.5,"black")
box(4,2,2,5.5,5,4,"rope")
box(4,2,1,11,3.3,2.5,"rope")
save("bollard","black")

register("anchor","Становой якорь","Bower anchor",[" C "," I ","IBI"],
    {"I":"minecraft:iron_ingot","C":"minecraft:iron_chain","B":"minecraft:iron_block"},1,directed("anchor"))
box(0,0,1,16,2,15,"rim")
for x in [1,12]:
    box(x,2,5,x+3,11,13,"wood")
    box(x-.2,9,4.7,x+3.2,11,13.3,"gold")
box(0,6,8,16,8,10,"black")
for i in range(4):box(4+i*2,3,5,5.9+i*2,11,13,"metal" if i%2 else "black")
box(7,3,1,9,15,3,"black")
box(3,10,.9,13,12,3.1,"gold")
box(4,3,1,12,5,3,"black")
for x in [2,11]:
    box(x,4,1,x+3,6,3,"black")
    box(x,6,1,x+3,7,3,"metal")
box(6,13,1,10,16,3,"gold")
save("anchor","black")
