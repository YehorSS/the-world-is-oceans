"""Generate high-detail 32x32 item sprites, 64x64 player costume overlays, 3D naval cannon model, and recipes."""
from pathlib import Path
import json
import math
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources"
ASSETS = ROOT / "assets/tidal_fleet"
DATA = ROOT / "data/tidal_fleet"

def write_png(path: Path, pixels):
    path.parent.mkdir(parents=True, exist_ok=True)
    h = len(pixels)
    w = len(pixels[0])
    raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in pixels)
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))

def blank(w, h):
    return [[(0, 0, 0, 0) for _ in range(w)] for _ in range(h)]

def px(img, x, y, c):
    if 0 <= x < len(img[0]) and 0 <= y < len(img):
        img[y][x] = c

def fill(img, x, y, w, h, c):
    for j in range(y, y + h):
        for i in range(x, x + w):
            px(img, i, j, c)

def line(img, x0, y0, x1, y1, c, thickness=1):
    steps = max(abs(x1 - x0), abs(y1 - y0), 1) * 2
    for s in range(steps + 1):
        t = s / steps
        cx = int(round(x0 + (x1 - x0) * t))
        cy = int(round(y0 + (y1 - y0) * t))
        for dy in range(-thickness // 2, (thickness + 1) // 2):
            for dx in range(-thickness // 2, (thickness + 1) // 2):
                px(img, cx + dx, cy + dy, c)

def add_outline(img, outline_color=(24, 18, 22, 255)):
    h, w = len(img), len(img[0])
    out = [row[:] for row in img]
    for y in range(h):
        for x in range(w):
            if img[y][x][3] > 0:
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < w and 0 <= ny < h and img[ny][nx][3] > 0:
                    out[y][x] = outline_color
                    break
    return out

# --- 1. CUTLASS (32x32 curved naval boarding saber with golden basket guard) ---
def make_cutlass():
    img = blank(32, 32)
    steel_hi = (238, 246, 255, 255)
    steel_mid = (176, 194, 212, 255)
    steel_dk = (104, 120, 140, 255)
    gold_hi = (255, 230, 128, 255)
    gold_mid = (224, 174, 58, 255)
    gold_dk = (146, 102, 28, 255)
    grip = (98, 52, 32, 255)
    grip_hi = (138, 78, 48, 255)

    # Curved broad blade from (11,20) up-right to (28,3)
    for t_i in range(120):
        t = t_i / 119.0
        # Slight upward curve
        bx = 11 + 17.5 * t - 2.2 * math.sin(t * math.pi)
        by = 20 - 17.0 * t - 2.4 * math.sin(t * math.pi)
        width = 2.6 if t < 0.78 else max(0.6, 2.6 * (1.0 - (t - 0.78) / 0.22))
        for w_i in range(-3, 4):
            if abs(w_i) > width:
                continue
            ix = int(round(bx + w_i * 0.7))
            iy = int(round(by + w_i * 0.7))
            if w_i <= -width + 0.8:
                c = steel_hi
            elif w_i >= width - 0.9:
                c = steel_dk
            else:
                c = steel_mid
            px(img, ix, iy, c)

    # Golden basket handguard & crossguard
    line(img, 7, 17, 14, 24, gold_mid, 2)
    line(img, 8, 17, 13, 22, gold_hi, 1)
    # Basket knuckle-bow curving down to pommel
    for a in range(20):
        t = a / 19.0
        gx = int(round(13 - 6 * t + 2.5 * math.sin(t * math.pi)))
        gy = int(round(23 + 5.5 * t + 1.5 * math.sin(t * math.pi)))
        px(img, gx, gy, gold_hi if t < 0.5 else gold_mid)
        px(img, gx + 1, gy, gold_dk)

    # Leather grip
    line(img, 6, 25, 10, 21, grip, 2)
    px(img, 7, 24, grip_hi)
    px(img, 9, 22, grip_hi)
    # Pommel
    fill(img, 4, 26, 3, 3, gold_mid)
    px(img, 4, 26, gold_hi)
    px(img, 6, 28, gold_dk)
    return add_outline(img)

# --- 2. RAPIER (32x32 slender fencing blade + ornate swept hilt) ---
def make_rapier():
    img = blank(32, 32)
    steel_hi = (244, 250, 255, 255)
    steel_mid = (182, 198, 218, 255)
    steel_dk = (112, 128, 150, 255)
    gold_hi = (255, 232, 140, 255)
    gold_mid = (218, 168, 62, 255)
    gold_dk = (138, 96, 28, 255)
    velvet = (152, 34, 44, 255)
    velvet_hi = (196, 56, 66, 255)

    # Long slender diamond-section blade from (11,20) to (29,2)
    for i in range(19):
        x = 11 + i
        y = 20 - i
        px(img, x, y, steel_hi)
        if i < 16:
            px(img, x + 1, y, steel_mid)
            px(img, x, y + 1, steel_dk)
    # Ricasso & ornate cup/swept hilt
    line(img, 6, 16, 15, 25, gold_mid, 1)
    line(img, 7, 16, 14, 23, gold_hi, 1)
    # Swept rings
    for dx, dy in ((10, 21), (11, 22), (12, 21), (11, 20), (12, 23), (10, 23), (9, 24), (8, 25), (7, 26)):
        px(img, dx, dy, gold_hi if (dx + dy) % 2 == 0 else gold_mid)
    px(img, 12, 22, gold_dk)
    # Crimson wrapped grip
    line(img, 5, 26, 10, 21, velvet, 2)
    px(img, 6, 25, velvet_hi)
    px(img, 8, 23, velvet_hi)
    # Gilded pommel
    fill(img, 3, 27, 3, 3, gold_mid)
    px(img, 3, 27, gold_hi)
    px(img, 5, 29, gold_dk)
    return add_outline(img)

# --- 3. CANNONBALL (32x32 cast-iron shaded sphere) ---
def make_cannonball():
    img = blank(32, 32)
    cx, cy, r = 15.5, 16.0, 9.5
    for y in range(32):
        for x in range(32):
            dx, dy = (x - cx) / r, (y - cy) / r
            d2 = dx * dx + dy * dy
            if d2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - d2))
            # Directional light from top-left
            dot = max(0.0, -dx * 0.55 - dy * 0.65 + nz * 0.52)
            spec = pow(max(0.0, -dx * 0.48 - dy * 0.58 + nz * 0.66), 12)
            grain = ((x * 13 + y * 29) % 7 - 3) * 2
            base = int(34 + dot * 78 + spec * 115 + grain)
            r_c = max(20, min(230, base))
            g_c = max(22, min(236, base + 4))
            b_c = max(28, min(246, base + 12))
            px(img, x, y, (r_c, g_c, b_c, 255))
    return add_outline(img, (16, 18, 24, 255))

# --- 4. COAT ITEM SPRITES (32x32 detailed naval outfits) ---
def make_coat_item(primary, secondary, trim, shirt, sash):
    img = blank(32, 32)
    # Shoulders & torso
    for y in range(6, 27):
        half = 6 if y < 16 else (6 + (y - 15) // 3)
        for x in range(16 - half, 16 + half):
            c = primary
            if x < 16 - half + 2:
                c = tuple(min(255, v + 18) for v in primary[:3]) + (255,)
            elif x >= 16 + half - 2:
                c = tuple(max(0, v - 22) for v in primary[:3]) + (255,)
            px(img, x, y, c)
    # Sleeves
    for y in range(7, 22):
        for side in (-1, 1):
            sx = 16 + side * (7 + (y - 7) // 5)
            for w in range(3):
                c = primary if y < 19 else trim
                px(img, sx + (w if side > 0 else -w), y, c)
    # Epaulettes
    fill(img, 7, 6, 4, 2, trim)
    fill(img, 21, 6, 4, 2, trim)
    # Open front V-shirt & lapels
    for y in range(6, 18):
        span = max(1, 3 - (y - 6) // 4)
        for x in range(16 - span, 16 + span):
            px(img, x, y, shirt)
        px(img, 16 - span - 1, y, secondary)
        px(img, 16 + span, y, secondary)
    # Belt / sash
    fill(img, 10, 17, 12, 3, sash)
    fill(img, 14, 17, 4, 3, trim)
    px(img, 15, 18, (40, 28, 18, 255))
    # Brass buttons
    for by in (10, 13, 16, 21, 24):
        px(img, 13, by, trim)
        px(img, 18, by, trim)
    # Coat split at bottom
    for y in range(21, 27):
        px(img, 15, y, (0, 0, 0, 0))
        px(img, 16, y, (0, 0, 0, 0))
    return add_outline(img)

# --- 5. PLAYER 64x64 COSTUME OVERLAY TEXTURES ---
def make_player_costume(primary, secondary, trim, shirt, sash, hat_color, striped=False):
    img = blank(64, 64)
    dark = tuple(max(0, v - 28) for v in primary[:3]) + (255,)
    light = tuple(min(255, v + 22) for v in primary[:3]) + (255,)
    boot = (46, 32, 24, 255)
    boot_hi = (74, 52, 38, 255)

    # Head overlay (hat layer: 32..64, 0..16) — naval hat / tricorne / sailor cap
    fill(img, 40, 0, 8, 8, hat_color)       # Hat top
    fill(img, 32, 8, 32, 3, hat_color)      # Hat brim & sides
    fill(img, 32, 10, 32, 1, trim)          # Gold hat band
    fill(img, 43, 8, 2, 2, secondary)       # Cockade / emblem

    # Torso (16..40, 20..32) + Jacket overlay (16..40, 36..48)
    for y_off in (20, 36):
        fill(img, 16, y_off, 24, 12, primary)
        # Front torso (20..28)
        for y in range(y_off, y_off + 12):
            for x in range(20, 28):
                if striped and 21 <= x <= 26 and y < y_off + 9:
                    px(img, x, y, shirt if (y % 2 == 0) else (28, 62, 122, 255))
                elif 22 <= x <= 25 and y < y_off + 7:
                    px(img, x, y, shirt)
        # Lapels & buttons
        for y in range(y_off + 1, y_off + 9):
            px(img, 21, y, secondary)
            px(img, 26, y, secondary)
            if y % 2 == 0:
                px(img, 22, y, trim)
                px(img, 25, y, trim)
        # Belt & buckle
        fill(img, 16, y_off + 8, 24, 2, sash)
        fill(img, 23, y_off + 8, 2, 2, trim)
        # Back shading
        fill(img, 32, y_off, 8, 12, dark)
        fill(img, 32, y_off + 8, 8, 2, sash)

    # Right arm (40..56, 20..32 & 36..48) and Left arm (32..48, 52..64 & 48..64, 52..64)
    for (ax, ay) in ((40, 20), (40, 36), (32, 52), (48, 52)):
        fill(img, ax, ay, 16, 10, primary)
        fill(img, ax, ay, 16, 2, trim)          # Epaulette shoulder trim
        fill(img, ax, ay + 8, 16, 2, trim)      # Gold cuff
        fill(img, ax, ay + 7, 16, 1, secondary)

    # Legs / breeches & sea boots (Right: 0..16, 20..32; Left: 16..32, 52..64)
    for (lx, ly) in ((0, 20), (0, 36), (16, 52), (0, 52)):
        fill(img, lx, ly, 16, 6, light)         # Breeches
        fill(img, lx, ly + 6, 16, 6, boot)      # Tall boots
        fill(img, lx, ly + 6, 16, 1, trim)      # Boot cuff trim
        fill(img, lx + 4, ly + 7, 2, 4, boot_hi)
    return img

# --- 6. NAVAL CANNON 32x32 BLOCK TEXTURE + DETAILED 3D MODEL ---
def make_cannon_texture():
    img = blank(32, 32)
    # 0..16, 0..16: dark cast iron barrel with metallic grain & specular highlight
    for y in range(16):
        for x in range(16):
            band = int(14 * math.sin(y / 15.0 * math.pi))
            grain = ((x * 17 + y * 31) % 9 - 4) * 2
            v = max(24, min(110, 42 + band + grain))
            px(img, x, y, (v, v + 3, v + 8, 255))
    # 16..32, 0..16: burnished bronze/brass rings
    for y in range(16):
        for x in range(16, 32):
            shine = int(28 * math.sin((y / 15.0) * math.pi))
            px(img, x, y, (min(255, 178 + shine), min(255, 134 + shine), max(0, 46 + shine // 2), 255))
    # 0..16, 16..32: rich oak naval carriage planks
    for y in range(16, 32):
        for x in range(16):
            plank = 0 if y % 4 == 0 else (((x * 7 + y * 13) % 7) - 3) * 3
            px(img, x, y, (max(50, min(160, 118 + plank)), max(30, min(115, 74 + plank)), max(16, min(70, 40 + plank)), 255))
    # 16..32, 16..32: iron-rimmed wheel face
    for y in range(16, 32):
        for x in range(16, 32):
            dx, dy = x - 23.5, y - 23.5
            d = math.hypot(dx, dy)
            if d > 6.5:
                px(img, x, y, (46, 50, 58, 255))
            elif d < 2.2:
                px(img, x, y, (196, 152, 56, 255))
            else:
                px(img, x, y, (98, 60, 32, 255))
    return img

def write_json(path: Path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

def build_cannon_model():
    iron = {"uv": [0, 0, 8, 8], "texture": "#0"}
    brass = {"uv": [8, 0, 16, 8], "texture": "#0"}
    wood = {"uv": [0, 8, 8, 16], "texture": "#0"}
    wheel = {"uv": [8, 8, 16, 16], "texture": "#0"}
    def faces(f):
        return {d: f for d in ("north", "south", "east", "west", "up", "down")}

    elements = [
        # 4 truck wheels
        {"from": [2, 0, 3], "to": [4, 4, 7], "faces": faces(wheel)},
        {"from": [12, 0, 3], "to": [14, 4, 7], "faces": faces(wheel)},
        {"from": [2, 0, 10], "to": [4, 4, 14], "faces": faces(wheel)},
        {"from": [12, 0, 10], "to": [14, 4, 14], "faces": faces(wheel)},
        # Axles & carriage bed
        {"from": [3, 1.5, 4], "to": [13, 3.5, 6], "faces": faces(wood)},
        {"from": [3, 1.5, 11], "to": [13, 3.5, 13], "faces": faces(wood)},
        {"from": [4, 3, 3], "to": [12, 5, 14], "faces": faces(wood)},
        # Stepped oak side cheeks
        {"from": [3.5, 4, 2.5], "to": [5.5, 9, 13.5], "faces": faces(wood)},
        {"from": [10.5, 4, 2.5], "to": [12.5, 9, 13.5], "faces": faces(wood)},
        {"from": [3.5, 9, 3], "to": [5.5, 11, 9], "faces": faces(wood)},
        {"from": [10.5, 9, 3], "to": [12.5, 11, 9], "faces": faces(wood)},
        # Elevation wedge (quoin)
        {"from": [6.5, 5, 10], "to": [9.5, 7, 13], "faces": faces(brass)},
        # Cast-iron barrel (facing north = -Z)
        {"from": [5.5, 7.5, 7], "to": [10.5, 12.5, 14.5], "faces": faces(iron)},
        {"from": [6, 8, 0.5], "to": [10, 12, 7], "faces": faces(iron)},
        # Muzzle flare
        {"from": [5.5, 7.5, -1], "to": [10.5, 12.5, 1], "faces": faces(iron)},
        # Breech cascabel knob
        {"from": [7, 9, 14.5], "to": [9, 11, 16], "faces": faces(brass)},
        # Reinforcing bronze rings & trunnions
        {"from": [5.2, 7.2, 6.5], "to": [10.8, 12.8, 7.5], "faces": faces(brass)},
        {"from": [5.2, 7.2, 12.5], "to": [10.8, 12.8, 13.5], "faces": faces(brass)},
        {"from": [3, 9.2, 5.5], "to": [13, 10.8, 7], "faces": faces(iron)},
    ]
    write_json(ASSETS / "models/block/cannon.json", {
        "parent": "minecraft:block/block",
        "textures": {"0": "tidal_fleet:block/cannon", "particle": "tidal_fleet:block/cannon"},
        "elements": elements,
    })
    write_json(ASSETS / "blockstates/cannon.json", {
        "variants": {
            "facing=north": {"model": "tidal_fleet:block/cannon", "y": 0},
            "facing=east": {"model": "tidal_fleet:block/cannon", "y": 90},
            "facing=south": {"model": "tidal_fleet:block/cannon", "y": 180},
            "facing=west": {"model": "tidal_fleet:block/cannon", "y": 270},
        }
    })
    write_json(ASSETS / "items/cannon.json", {
        "model": {"type": "minecraft:model", "model": "tidal_fleet:block/cannon"}
    })

def build_item_models():
    for name, parent in [
        ("cutlass", "minecraft:item/handheld"),
        ("rapier", "minecraft:item/handheld"),
        ("cannonball", "minecraft:item/generated"),
        ("captain_coat", "minecraft:item/generated"),
        ("pirate_coat", "minecraft:item/generated"),
        ("sailor_coat", "minecraft:item/generated"),
    ]:
        write_json(ASSETS / f"models/item/{name}.json", {
            "parent": parent,
            "textures": {"layer0": f"tidal_fleet:item/{name}"}
        })
        write_json(ASSETS / f"items/{name}.json", {
            "model": {"type": "minecraft:model", "model": f"tidal_fleet:item/{name}"}
        })

def build_recipes():
    recipes = {
        "cannon": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["IIB", "II ", "P P"],
            "key": {"I": "minecraft:iron_block", "B": "minecraft:gold_ingot", "P": "#minecraft:planks"},
            "result": {"id": "tidal_fleet:cannon", "count": 1}
        },
        "cannonball": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": [" I ", "IGI", " I "],
            "key": {"I": "minecraft:iron_ingot", "G": "minecraft:gunpowder"},
            "result": {"id": "tidal_fleet:cannonball", "count": 4}
        },
        "cutlass": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["  I", " I ", "GS "],
            "key": {"I": "minecraft:iron_ingot", "G": "minecraft:gold_ingot", "S": "minecraft:stick"},
            "result": {"id": "tidal_fleet:cutlass", "count": 1}
        },
        "rapier": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["  I", " G ", "S  "],
            "key": {"I": "minecraft:iron_ingot", "G": "minecraft:gold_ingot", "S": "minecraft:stick"},
            "result": {"id": "tidal_fleet:rapier", "count": 1}
        },
        "captain_coat": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["GWG", "BWB", "BBB"],
            "key": {"B": "minecraft:blue_wool", "W": "minecraft:white_wool", "G": "minecraft:gold_ingot"},
            "result": {"id": "tidal_fleet:captain_coat", "count": 1}
        },
        "pirate_coat": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["RWR", "RLR", "R R"],
            "key": {"R": "minecraft:red_wool", "W": "minecraft:white_wool", "L": "minecraft:leather"},
            "result": {"id": "tidal_fleet:pirate_coat", "count": 1}
        },
        "sailor_coat": {
            "type": "minecraft:crafting_shaped", "category": "equipment",
            "pattern": ["BWB", "WBW", "BBB"],
            "key": {"B": "minecraft:blue_wool", "W": "minecraft:white_wool"},
            "result": {"id": "tidal_fleet:sailor_coat", "count": 1}
        },
    }
    for name, data in recipes.items():
        write_json(DATA / f"recipe/{name}.json", data)

if __name__ == "__main__":
    write_png(ASSETS / "textures/item/cutlass.png", make_cutlass())
    write_png(ASSETS / "textures/item/rapier.png", make_rapier())
    write_png(ASSETS / "textures/item/cannonball.png", make_cannonball())
    write_png(ASSETS / "textures/block/cannon.png", make_cannon_texture())

    # Outfits
    gold = (242, 198, 72, 255)
    cream = (244, 238, 224, 255)
    crimson = (168, 34, 42, 255)
    navy = (28, 50, 92, 255)
    dark_navy = (20, 32, 58, 255)
    charcoal = (42, 34, 40, 255)
    leather = (118, 66, 36, 255)

    write_png(ASSETS / "textures/item/captain_coat.png", make_coat_item(navy, gold, gold, cream, crimson))
    write_png(ASSETS / "textures/item/pirate_coat.png", make_coat_item(crimson, charcoal, gold, cream, leather))
    write_png(ASSETS / "textures/item/sailor_coat.png", make_coat_item(navy, cream, gold, cream, charcoal))

    write_png(ASSETS / "textures/entity/costume/captain.png", make_player_costume(navy, gold, gold, cream, crimson, dark_navy))
    write_png(ASSETS / "textures/entity/costume/pirate.png", make_player_costume(crimson, charcoal, gold, cream, leather, charcoal))
    write_png(ASSETS / "textures/entity/costume/sailor.png", make_player_costume(navy, cream, gold, cream, charcoal, cream, striped=True))

    build_cannon_model()
    build_item_models()
    build_recipes()
    print("Generated armory & costume assets successfully.")
