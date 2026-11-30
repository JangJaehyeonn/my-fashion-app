"""Draws the FR-32 sample closet illustrations (flat single-colour PNGs) with the standard library only.

The PNGs are committed under backend/src/main/resources/sample-closet/ and copied into each user's storage when the
sample closet is created. They are drawn here from simple polygons, so no photo or third-party image is involved.

    python3 tools/sample_closet/draw_images.py
"""
from __future__ import annotations

import struct
import zlib
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "backend" / "src" / "main" / "resources" / "sample-closet"
WIDTH, HEIGHT = 240, 300
BACKGROUND = (0xF5, 0xF0, 0xE8)
OUTLINE_PX = 3

Point = tuple[float, float]
Rgb = tuple[int, int, int]

# Silhouettes in a 0..100 x 0..125 box (scaled to the image). Several polygons per piece are unioned.
SHAPES: dict[str, list[list[Point]]] = {
    "shirt": [[(30, 20), (42, 14), (50, 20), (58, 14), (70, 20), (92, 45), (82, 55), (72, 45), (72, 110),
               (28, 110), (28, 45), (18, 55), (8, 45)]],
    "knit": [[(30, 18), (42, 14), (58, 14), (70, 18), (90, 40), (94, 100), (82, 102), (74, 50), (74, 108),
              (26, 108), (26, 50), (18, 102), (6, 100), (10, 40)]],
    "tee": [[(30, 22), (42, 16), (58, 16), (70, 22), (92, 40), (84, 54), (72, 46), (72, 108), (28, 108),
             (28, 46), (16, 54), (8, 40)]],
    "straight": [[(28, 12), (72, 12), (74, 115), (54, 115), (50, 45), (46, 115), (26, 115)]],
    "wide": [[(30, 12), (70, 12), (84, 115), (54, 115), (50, 48), (46, 115), (16, 115)]],
    "jacket": [[(28, 16), (44, 12), (50, 40), (56, 12), (72, 16), (90, 36), (96, 108), (82, 110), (76, 52),
                (76, 114), (24, 114), (24, 52), (18, 110), (4, 108), (10, 36)]],
    "sneakers": [[(8, 70), (40, 62), (56, 74), (88, 80), (92, 94), (8, 94)]],
    "loafers": [[(10, 76), (46, 66), (70, 74), (90, 82), (92, 94), (10, 94)]],
}

# key -> (shape, fill colour). Must match the keys in sample-closet.json.
ITEMS: dict[str, tuple[str, Rgb]] = {
    "top-white-shirt": ("shirt", (0xFF, 0xFF, 0xFF)),
    "top-navy-knit": ("knit", (0x1F, 0x2A, 0x44)),
    "top-gray-tee": ("tee", (0x9A, 0x9A, 0x9A)),
    "bottom-blue-denim": ("straight", (0x3B, 0x5B, 0x8C)),
    "bottom-beige-slacks": ("wide", (0xD9, 0xC7, 0xA7)),
    "outer-black-jacket": ("jacket", (0x22, 0x22, 0x22)),
    "shoes-white-sneakers": ("sneakers", (0xFF, 0xFF, 0xFF)),
    "shoes-brown-loafers": ("loafers", (0x6B, 0x4A, 0x2E)),
}


def inside(polygons: list[list[Point]], x: float, y: float) -> bool:
    """Even-odd test per polygon, unioned over the polygons."""
    for polygon in polygons:
        hit = False
        for i, (x1, y1) in enumerate(polygon):
            x2, y2 = polygon[i - 1]
            if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
                hit = not hit
        if hit:
            return True
    return False


def mask(shape: str) -> list[list[bool]]:
    sx, sy = WIDTH / 100, HEIGHT / 125
    polygons = [[(x * sx, y * sy) for x, y in polygon] for polygon in SHAPES[shape]]
    return [[inside(polygons, x + 0.5, y + 0.5) for x in range(WIDTH)] for y in range(HEIGHT)]


def darker(color: Rgb) -> Rgb:
    r, g, b = (int(c * 0.6) for c in color)
    return r, g, b


def is_edge(m: list[list[bool]], x: int, y: int) -> bool:
    for dy in range(-OUTLINE_PX, OUTLINE_PX + 1):
        for dx in range(-OUTLINE_PX, OUTLINE_PX + 1):
            nx, ny = x + dx, y + dy
            if not (0 <= nx < WIDTH and 0 <= ny < HEIGHT) or not m[ny][nx]:
                return True
    return False


def pixels(shape: str, fill: Rgb) -> list[list[Rgb]]:
    m = mask(shape)
    outline = darker(fill) if fill != (0xFF, 0xFF, 0xFF) else (0xB8, 0xB2, 0xA8)
    rows: list[list[Rgb]] = []
    for y in range(HEIGHT):
        row: list[Rgb] = []
        for x in range(WIDTH):
            if not m[y][x]:
                row.append(BACKGROUND)
            else:
                row.append(outline if is_edge(m, x, y) else fill)
        rows.append(row)
    return rows


def png(rows: list[list[Rgb]]) -> bytes:
    def chunk(kind: bytes, data: bytes) -> bytes:
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    raw = b"".join(b"\x00" + bytes(c for px in row for c in px) for row in rows)
    header = struct.pack(">IIBBBBB", WIDTH, HEIGHT, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    for key, (shape, fill) in ITEMS.items():
        (OUT / f"{key}.png").write_bytes(png(pixels(shape, fill)))
        print(f"wrote {key}.png")


if __name__ == "__main__":
    main()
