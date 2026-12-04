"""Draws the MoniTool icon (gradient tile + pulse line) into agent/icon.ico and android/../ic_launcher-playstore.png."""
from pathlib import Path
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parent.parent

def draw(size: int) -> Image.Image:
    s = 4  # supersample
    W = size * s
    img = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    grad = Image.new("RGBA", (W, W))
    gp = grad.load()
    a, b = (216, 67, 58), (44, 110, 99)
    for y in range(W):
        for x in range(W):
            t = (x + y) / (2 * W)
            gp[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3)) + (255,)
    mask = Image.new("L", (W, W), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, W - 1, W - 1], radius=W // 4.5, fill=255)
    img.paste(grad, (0, 0), mask)
    d = ImageDraw.Draw(img)
    pts = [(0.14, 0.56), (0.34, 0.56), (0.43, 0.32), (0.56, 0.78), (0.66, 0.44), (0.73, 0.56), (0.86, 0.56)]
    d.line([(x * W, y * W) for x, y in pts], fill=(255, 255, 255, 255), width=max(2, W // 14), joint="curve")
    return img.resize((size, size), Image.LANCZOS)

big = draw(256)
big.save(root / "agent" / "icon.ico", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
draw(512).save(root / "docs" / "icon-512.png")
print("ok")
