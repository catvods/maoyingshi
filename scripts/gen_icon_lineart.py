#!/usr/bin/env python3
"""单线条猫脸设为陌奥影视默认图标 + 两个点赞图标进选择器。

源图 (1600x1600, AI 生成):
  默认  ~/workspace/branding/icons/batch2/media-generation-cat-icon-lineart-0-2d4b94f2-ad87-4e63-b927-fc45b107085d.webp
        单线条橘猫脸, 播放键当鼻子, 深靛蓝底
  选择器 ~/workspace/branding/icons/batch2/media-generation-cat-icon-chibi-film-0-705417db-24b1-4cdb-a173-9528087147a4.webp
        Q 版小橘猫扒胶片
  选择器 ~/workspace/branding/icons/batch4/media-generation-cat-icon-paw-play-0-2d311b01-b52b-4c43-9b9d-73614c28a8e3.webp
        猫爪按播放键

默认图标的几何 (与现有的橘猫默认图标同一套格式与尺寸, 但线条不能顶裁切区):
  - 线条内容实测 bbox: x 8.9%-91.4%, y 19.3%-80.7% (1600px 图上 142-1462 / 308-1291)。
  - 自适应图标只显示中央 72/108, 所以画作按 0.75 缩放贴在画布中央:
    内容落到画布 x 19.2%-81.1% (安全区 16.7%-83.3% 内, 各留约 2.5%),
    y 26.2%-73.8%。同一构图用于全部启动器表面 (前景/传统位图/圆图标/
    Play 商店图), 不像旧水墨脚本那样前景与传统位图两套构图。
  - 画布底色取画作自身的角落底色 #201A4C, 与自适应背景 #241A5E 只差几个
    单位, 贴合处无可见接缝 (前景是不透明满幅, 背景层实际不可见)。
  - 单色层不用 gen_icon_ink.py 的明度反相公式: 那个公式是为浅底水墨画
    写的 (深墨不透明、浅纸透明)。线条画是深底亮线, 照搬会得到 97%
    不透明的实心方块, 主题图标上只剩一条细缝。单色层改用与底色距离
    的 alpha (与横幅抠底同一算法): 线条本身不透明、底色透明, 主题
    图标上就是主题色的线条猫。

TV 横幅沿用现有版式: 纵向渐变 #1E1660 -> #4A298E + 画作等高贴右
(640x360 下画作 360x360 位于 x=280, 与现版逐像素比对确认)。画作底色
用距离阈值抠除后合到渐变上, 避免方形接缝。

用法: python3 scripts/gen_icon_lineart.py [输出根目录, 默认仓库根目录]
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

HOME = os.path.expanduser("~")
LINEART = os.path.join(HOME, "workspace/branding/icons/batch2/media-generation-cat-icon-lineart-0-2d4b94f2-ad87-4e63-b927-fc45b107085d.webp")
CHIBI = os.path.join(HOME, "workspace/branding/icons/batch2/media-generation-cat-icon-chibi-film-0-705417db-24b1-4cdb-a173-9528087147a4.webp")
PAW = os.path.join(HOME, "workspace/branding/icons/batch4/media-generation-cat-icon-paw-play-0-2d311b01-b52b-4c43-9b9d-73614c28a8e3.webp")

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

INDIGO = (0x20, 0x1A, 0x4C, 255)   # 线条画作自身的角落底色
SCALE = 0.75                        # 画作占画布比例 (安全区内缩)
BANNER_TOP = (0x1E, 0x16, 0x60)     # 横幅渐变上
BANNER_BOTTOM = (0x4A, 0x29, 0x8E)  # 横幅渐变下

MAIN_RES = "app/src/main/res"
DENSITIES = [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]
LEGACY_PX = {"mdpi": 128, "hdpi": 192, "xhdpi": 256, "xxhdpi": 384, "xxxhdpi": 512}
BANNER_SIZES = [("mdpi", 320, 180), ("hdpi", 480, 270), ("xhdpi", 640, 360),
                ("xxhdpi", 960, 540), ("xxxhdpi", 1280, 720)]


def save(img, rel, **kw):
    path = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, **kw)
    print(f"  {rel:58s} {img.size[0]}x{img.size[1]}")


def art_composed(art, size):
    """画作按 SCALE 贴在 INDIGO 画布中央 (全部启动器表面同一构图)。"""
    canvas = Image.new("RGBA", (size, size), INDIGO)
    inner = max(1, int(round(size * SCALE)))
    off = (size - inner) // 2
    canvas.alpha_composite(art.resize((inner, inner), Image.LANCZOS).convert("RGBA"), (off, off))
    return canvas


def rounded(img, ratio=0.22):
    img = img.convert("RGBA")
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, img.size[0] - 1, img.size[1] - 1],
                                        radius=int(img.size[0] * ratio), fill=255)
    img.putalpha(m)
    return img


def circle_crop(img):
    img = img.convert("RGBA")
    m = Image.new("L", img.size, 0)
    ImageDraw.Draw(m).ellipse([0, 0, img.size[0] - 1, img.size[1] - 1], fill=255)
    img.putalpha(m)
    return img


def mono_from(canvas):
    """线条猫的单色层: 线条本身不透明、底色透明 (见文件头说明)。

    注意不要照搬 gen_icon_ink.py 的明度反相 (alpha = 235 - 明度):
    那是为浅底水墨画写的; 用在深底亮线的画上会得到 97% 不透明的
    实心方块 (现版橘猫 ic_launcher_art_mono.png 的 alpha 分布与此
    一致: 均值 69、73% 像素透明, 主题图标上猫是镂空的)。线条图标
    的正确单色层是线条图案本身。
    """
    arr = np.asarray(canvas.convert("RGB")).astype(np.float32)
    bg = np.asarray(INDIGO[:3], dtype=np.float32)
    d = np.abs(arr - bg).sum(axis=2)
    alpha = np.clip((d - 12) / 50.0, 0, 1)
    mono = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    mono.putalpha(Image.fromarray((alpha * 255).astype(np.uint8), "L"))
    return mono


def bg_replace(art):
    """把画作底色抠成透明 (按与角落底色的距离), 供合到横幅渐变上。"""
    arr = np.asarray(art.convert("RGB")).astype(np.float32)
    bg = np.asarray(art.convert("RGB").getpixel((0, 0)), dtype=np.float32)
    d = np.abs(arr - bg).sum(axis=2)
    alpha = np.clip((d - 12) / 50.0, 0, 1)
    out = np.dstack([arr, alpha * 255]).astype(np.uint8)
    return Image.fromarray(out, "RGBA")


def vertical_gradient(w, h, top, bottom):
    col = np.zeros((h, 1, 3), dtype=np.uint8)
    for i, c in enumerate(zip(top, bottom)):
        col[:, 0, i] = np.linspace(c[0], c[1], h).astype(np.uint8)
    return Image.fromarray(np.repeat(col, w, axis=1), "RGB").convert("RGBA")


def banner(art, w, h):
    """16:9 横幅: 纵向渐变 + 画作等高贴右 (与现版版式一致)。"""
    img = vertical_gradient(w, h, BANNER_TOP, BANNER_BOTTOM)
    inner = bg_replace(art.resize((h, h), Image.LANCZOS))
    img.alpha_composite(inner, (w - h, 0))
    return img


def main():
    lineart = Image.open(LINEART).convert("RGB")
    chibi = Image.open(CHIBI).convert("RGB")
    paw = Image.open(PAW).convert("RGB")
    assert lineart.size[0] == lineart.size[1] == 1600
    assert chibi.size[0] == chibi.size[1] == 1600
    assert paw.size[0] == paw.size[1] == 1600

    print("[default: adaptive foreground + monochrome]")
    fg = art_composed(lineart, 864)
    save(fg, f"{MAIN_RES}/drawable-nodpi/ic_launcher_art.png", format="PNG")
    save(mono_from(fg), f"{MAIN_RES}/drawable-nodpi/ic_launcher_art_mono.png", format="PNG")

    print("[default: legacy launcher bitmaps + round]")
    for name, base in DENSITIES:
        save(rounded(art_composed(lineart, LEGACY_PX[name])),
             f"{MAIN_RES}/mipmap-{name}/ic_launcher.png", format="PNG")
        save(circle_crop(art_composed(lineart, base)),
             f"{MAIN_RES}/mipmap-{name}/ic_launcher_round.webp",
             format="WEBP", lossless=True, quality=100)

    print("[default: play store + favicon]")
    save(art_composed(lineart, 512), "app/src/main/ic_launcher-playstore.png", format="PNG")
    frames = [circle_crop(lineart.resize((px, px), Image.LANCZOS)) for px in (16, 32, 48)]
    save(frames[-1], "app/src/main/assets/favicon.ico", format="ICO",
         sizes=[(16, 16), (32, 32), (48, 48)], append_images=frames[:-1])

    print("[default: tv banner]")
    for name, w, h in BANNER_SIZES:
        save(banner(lineart, w, h), f"app/src/leanback/res/mipmap-{name}/ic_banner.png",
             format="PNG")

    print("[picker: alias drawables + flutter previews]")
    for art, slug in ((chibi, "chibi"), (paw, "paw")):
        save(art.resize((432, 432), Image.LANCZOS),
             f"{MAIN_RES}/drawable-nodpi/ic_launcher_{slug}.png", format="PNG")
        save(art.resize((192, 192), Image.LANCZOS),
             f"flutter_module/assets/app_icons/ic_{slug}.png", format="PNG")
    print("Done.")


if __name__ == "__main__":
    main()
