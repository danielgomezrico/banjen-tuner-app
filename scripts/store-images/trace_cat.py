"""Traces the brand cat of the store art. Writes cat.json, the four poses of the store images, and web/src/cat-head.json,
the head the cat of the landing wears.

    uv run --with numpy --with pillow --with scipy --with potracer python scripts/store-images/trace_cat.py
"""

import json
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import potrace
from PIL import Image, ImageDraw
from scipy import ndimage

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ART = ROOT / "docs/assets/ios/iphone-1284x2778"
ZOOM = 2
INK = 135
"""Outlines have small gaps between strokes. Closing them by this many pixels keeps the paper of the cat in."""
GAP = 5
GRID = 3
"""Points a unit of the scene. The scene draws the cat at 1/3."""

# Everything in pixels of the crop. `foot` is the point that stands on the string, `tall` the height in the scene.
POSES = {
    "stand": {
        "file": "1.png", "crop": (20, 1490, 545, 2320), "foot": (285, 792), "tall": 470,
        "head": [(80, 110), (160, 0), (310, 0), (365, 60), (370, 150), (445, 175), (445, 212), (405, 225), (378, 275), (352, 302), (300, 309), (262, 331), (215, 329), (110, 290)],
        "tail": [(25, 500), (115, 500), (128, 560), (112, 660), (130, 686), (160, 676), (172, 690), (170, 724), (140, 740), (25, 740)],
        "erase": [[(80, 778), (134, 778), (142, 800), (80, 812)], [(226, 774), (240, 751), (322, 751), (345, 766), (390, 775), (475, 762), (475, 802), (222, 802)]],
    },
    "dance": {
        "file": "2.png", "crop": (0, 1560, 524, 2250), "foot": (262, 662), "tall": 440,
        "head": [(140, 60), (200, 0), (365, 0), (365, 195), (340, 235), (312, 262), (285, 283), (255, 264), (205, 246), (160, 226)],
        "tail": [(10, 370), (110, 370), (112, 500), (130, 540), (165, 545), (198, 505), (200, 580), (170, 612), (10, 620)],
        "face": (226, 130, 345, 262),
        "hat": [(194, 86), (205, 106), (250, 119), (300, 113), (331, 96), (331, 68), (309, 64), (307, 14), (213, 14), (213, 76)],
    },
    "laugh": {
        "file": "3.png", "crop": (0, 1515, 514, 2210), "foot": (252, 668), "tall": 440, "erase": [[(510, 0), (514, 0), (514, 695), (510, 695)]],
        "head": [(80, 60), (130, 0), (310, 0), (312, 50), (345, 50), (392, 110), (375, 132), (335, 165), (347, 190), (322, 236), (300, 264), (270, 270), (235, 264), (180, 260), (125, 238), (95, 150)],
        "tail": [(5, 420), (100, 420), (105, 540), (125, 572), (165, 575), (205, 520), (207, 590), (180, 628), (5, 630)],
    },
    "sit": {
        "file": "4.png", "crop": (60, 1400, 554, 2150), "foot": (300, 676), "tall": 400,
        "head": [(90, 90), (150, 0), (330, 0), (365, 60), (440, 190), (440, 250), (395, 262), (365, 296), (342, 322), (305, 337), (255, 336), (195, 318), (110, 294)],
        "tail": [(10, 590), (80, 592), (95, 640), (110, 658), (150, 662), (200, 672), (230, 690), (230, 745), (10, 745)],
        "face": (200, 150, 362, 276),
        "hat": [(156, 106), (175, 130), (230, 144), (290, 136), (328, 108), (326, 74), (302, 70), (282, 14), (168, 14), (161, 88)],
    },
}


def region(shape, polygon):
    image = Image.new("1", shape[::-1])
    ImageDraw.Draw(image).polygon(polygon, fill=1)
    return np.asarray(image)


def outline(mask, foot, scale, dust):
    """The mask as one SVG path with 0,0 on the foot."""
    large = np.asarray(Image.fromarray(mask.astype("uint8") * 255).resize((mask.shape[1] * ZOOM, mask.shape[0] * ZOOM), Image.BICUBIC)) > 127
    return svg(large, foot, scale, dust)


def svg(large, foot, scale, dust):
    place = lambda p: (round((p.x / ZOOM - foot[0]) * scale * GRID), round((p.y / ZOOM - foot[1]) * scale * GRID))
    parts, start = [], (0, 0)

    def step(command, *points):
        """Counted from the last point: half the size of saying where on the page."""
        numbers = [n for x, y in points for n in (x - at[0], y - at[1])]
        parts.append(command + "".join(f"{'' if n < 0 or not i else ' '}{n}" for i, n in enumerate(numbers)))
        return points[-1]

    # potracer takes True for paper.
    for curve in potrace.Bitmap(~large).trace(turdsize=dust, alphamax=1.15, opttolerance=1.0):
        at = start
        at = start = step("m", place(curve.start_point))
        for s in curve.segments:
            points = [place(p) for p in ((s.c, s.end_point) if s.is_corner else (s.c1, s.c2, s.end_point))]
            if s.is_corner:
                at = step("l", points[0])
                at = step("l", points[1])
            else:
                at = step("c", *points)
        parts.append("z")
    return "".join(parts)


def trace(name):
    pose = POSES[name]
    crop = Image.open(ART / pose["file"]).convert("RGB").crop(pose["crop"])
    rgb = np.asarray(crop).astype(float)
    ink = rgb @ [0.3, 0.59, 0.11] < INK
    for polygon in pose.get("erase", []):
        ink &= ~region(ink.shape, polygon)
    parts, _ = ndimage.label(ink, np.ones((3, 3)))
    middle = parts[:, 60:-60]
    whole = parts == np.bincount(middle[middle > 0]).argmax()
    walls = ndimage.binary_closing(np.pad(whole, 20), iterations=GAP)[20:-20, 20:-20] | whole
    outside, _ = ndimage.label(~walls)
    edge = np.unique(np.concatenate([outside[0], outside[-1], outside[:, 0], outside[:, -1]]))
    body = ~np.isin(outside, edge[edge > 0])
    blue = ndimage.binary_opening(rgb[..., 2] - rgb[..., 0] > 12, iterations=2)
    body &= ~blue
    body[:, -4:] = False
    body = ndimage.binary_erosion(body, iterations=1) | whole
    keep = np.unique(parts[ndimage.binary_dilation(body, iterations=2) & (parts > 0)])
    ink = np.isin(parts, keep)

    # Traced larger from the greys of the drawing, not from its black and white: smoother lines.
    big = crop.resize((crop.width * ZOOM, crop.height * ZOOM), Image.LANCZOS)
    fine = np.asarray(big).astype(float) @ [0.3, 0.59, 0.11] < INK
    fine &= np.kron(ndimage.binary_dilation(ink, iterations=1), np.ones((ZOOM, ZOOM), bool))

    top = np.nonzero(whole.any(axis=1))[0][0]
    scale = pose["tall"] / (pose["foot"][1] - top)
    head, tail = region(ink.shape, pose["head"]), region(ink.shape, pose["tail"])
    face = np.zeros_like(ink)
    if "face" in pose:
        left, up, right, down = pose["face"]
        inside = [i for i, box in enumerate(ndimage.find_objects(parts), 1) if box and box[1].start >= left and box[0].start >= up and box[1].stop <= right and box[0].stop <= down]
        face = np.isin(parts, inside)
    large = lambda mask: np.kron(mask, np.ones((ZOOM, ZOOM), bool))
    around_face = ndimage.binary_dilation(face, iterations=2)
    layers = {
        "tail": (tail, tail),
        "body": (~tail & ~head, ~tail & (~head | ndimage.binary_dilation(~head, iterations=26))),
        "head": (head & ~around_face, head),
    }
    drawn = {
        layer: {"ink": svg(fine & large(lines), pose["foot"], scale, 26), "paper": outline(body & paper, pose["foot"], scale, 60)}
        for layer, (lines, paper) in layers.items()
    }
    if "hat" in pose:
        hat = region(ink.shape, pose["hat"])
        drawn["head"]["ink"] = svg(fine & large(head & ~around_face & ~hat), pose["foot"], scale, 26)
        drawn["hat"] = {"ink": svg(fine & large(hat), pose["foot"], scale, 26), "paper": outline(body & hat, pose["foot"], scale, 60)}
    if face.any():
        drawn["face"] = {"ink": svg(fine & large(around_face), pose["foot"], scale, 26), "paper": ""}
    return name, drawn


if __name__ == "__main__":
    with ProcessPoolExecutor(4) as pool:
        cat = dict(pool.map(trace, POSES))
    write = lambda path, poses: path.write_text(json.dumps(poses, separators=(",", ":")) + "\n")
    write(HERE / "cat.json", cat)
    write(ROOT / "web/src/cat-head.json", {part: cat["sit"][part] for part in ("head", "hat", "face")})
    print({name: sum(len(p["ink"]) + len(p["paper"]) for p in parts.values()) // 1024 for name, parts in cat.items()}, "KB")
