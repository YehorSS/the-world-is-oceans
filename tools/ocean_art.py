"""Generate 32x32 HD sprites for sea treasures and worldgen JSONs for ocean landmarks."""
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
    h, w = len(pixels), len(pixels[0])
    raw = b"".join(b"\x00" + b"".join(bytes(p) for p in row) for row in pixels)
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))

def blank():
    return [[(0, 0, 0, 0) for _ in range(32)] for _ in range(32)]

def outline(img, c=(24, 20, 28, 255)):
    out = [row[:] for row in img]
    for y in range(32):
        for x in range(32):
            if img[y][x][3] > 0:
                continue
            for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < 32 and 0 <= ny < 32 and img[ny][nx][3] > 0:
                    out[y][x] = c
                    break
    return out

def make_pearl():
    img = blank()
    cx, cy, r = 15.5, 16.0, 9.0
    for y in range(32):
        for x in range(32):
            dx, dy = (x - cx) / r, (y - cy) / r
            d2 = dx * dx + dy * dy
            if d2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - d2))
            dot = max(0.0, -dx * 0.5 - dy * 0.6 + nz * 0.62)
            spec = pow(max(0.0, -dx * 0.45 - dy * 0.55 + nz * 0.7), 14)
            irid = math.sin((dx + dy) * 3.5) * 14
            rc = int(max(120, min(255, 175 + dot * 55 + spec * 75 + irid)))
            gc = int(max(130, min(255, 185 + dot * 55 + spec * 70 - irid * 0.4)))
            bc = int(max(150, min(255, 205 + dot * 45 + spec * 65 + irid * 0.8)))
            img[y][x] = (rc, gc, bc, 255)
    return outline(img, (42, 54, 72, 255))

def make_doubloon():
    img = blank()
    cx, cy, r = 15.5, 16.0, 10.5
    for y in range(32):
        for x in range(32):
            dx, dy = (x - cx) / r, (y - cy) / r
            d = math.hypot(dx, dy)
            if d > 1.0:
                continue
            rim = d > 0.78
            emboss = (abs(dx) < 0.14 and -0.5 < dy < 0.5) or (abs(dy + 0.1) < 0.14 and -0.35 < dx < 0.35)
            light = max(0.0, -dx * 0.45 - dy * 0.55 + 0.7)
            base = 175 + int(light * 65) + (22 if emboss else 0) - (20 if rim else 0)
            rc = max(140, min(255, base))
            gc = max(100, min(230, int(base * 0.78)))
            bc = max(24, min(115, int(base * 0.25)))
            img[y][x] = (rc, gc, bc, 255)
    return outline(img, (72, 46, 14, 255))

def make_amber():
    img = blank()
    cx, cy = 15.5, 16.5
    for y in range(32):
        for x in range(32):
            dx = (x - cx) / 8.5
            dy = (y - cy) / 10.5
            # Teardrop/nugget crystal shape
            w = 1.0 - 0.25 * dy
            d2 = (dx / max(0.3, w)) ** 2 + dy * dy
            if d2 > 1.0:
                continue
            nz = math.sqrt(max(0.0, 1.0 - d2))
            glow = max(0.0, -dx * 0.4 - dy * 0.5 + nz * 0.75)
            spec = pow(max(0.0, -dx * 0.5 - dy * 0.6 + nz * 0.62), 10)
            rc = int(max(145, min(255, 185 + glow * 65 + spec * 60)))
            gc = int(max(70, min(235, 95 + glow * 85 + spec * 80)))
            bc = int(max(12, min(110, 18 + glow * 35 + spec * 65)))
            img[y][x] = (rc, gc, bc, 255)
    return outline(img, (68, 32, 10, 255))

def write_json(path: Path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    write_png(ASSETS / "textures/item/sea_pearl.png", make_pearl())
    write_png(ASSETS / "textures/item/ancient_doubloon.png", make_doubloon())
    write_png(ASSETS / "textures/item/sea_amber.png", make_amber())
    for name in ("sea_pearl", "ancient_doubloon", "sea_amber"):
        write_json(ASSETS / f"models/item/{name}.json", {
            "parent": "minecraft:item/generated",
            "textures": {"layer0": f"tidal_fleet:item/{name}"}
        })
        write_json(ASSETS / f"items/{name}.json", {
            "model": {"type": "minecraft:model", "model": f"tidal_fleet:item/{name}"}
        })
    write_json(DATA / "worldgen/configured_feature/ocean_landmark.json", {
        "type": "tidal_fleet:ocean_landmark", "config": {}
    })
    write_json(DATA / "worldgen/placed_feature/ocean_landmark.json", {
        "feature": "tidal_fleet:ocean_landmark",
        "placement": [
            {"type": "minecraft:heightmap", "heightmap": "WORLD_SURFACE_WG"},
            {"type": "minecraft:biome"}
        ]
    })
    print("Generated ocean treasure sprites & worldgen JSONs.")
