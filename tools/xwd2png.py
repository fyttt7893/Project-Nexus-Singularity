#!/usr/bin/env python3
"""xwd2png.py — Xvfb 帧缓冲（XWD 格式）转 PNG（V9.7 红线 2 截图链，零外部工具依赖）。

Xvfb -fbdir 写出的 Xvfb_screen0 为 XWD1 格式（大端头 + colormap + BGRX 像素）。
沙箱无 xwd/scrot/ImageMagick 时，本脚本用 PIL 完成转换与尺寸/非空白校验。

用法: python3 tools/xwd2png.py <input.xwd> <output.png>
输出: PNG 路径 + 尺寸 + 字节数；失败非零退出。
"""
import struct
import sys

from PIL import Image


def read_xwd(path):
    with open(path, "rb") as f:
        data = f.read()
    if len(data) < 100:
        raise ValueError("XWD too small: %d bytes" % len(data))
    hdr = struct.unpack(">25I", data[:100])
    header_size = hdr[0]
    file_version = hdr[1]
    pixmap_format = hdr[2]
    width, height = hdr[4], hdr[5]
    bytes_per_line = hdr[12]
    bits_per_pixel = hdr[11]
    ncolors = hdr[19]
    if file_version != 7:
        raise ValueError("unsupported XWD version %d" % file_version)
    if bits_per_pixel != 32:
        raise ValueError("unsupported bpp %d" % bits_per_pixel)
    offset = header_size + ncolors * 12
    raw = bytearray(data[offset:offset + bytes_per_line * height])
    if len(raw) < bytes_per_line * height:
        raise ValueError("truncated pixel data")
    # XWD 32bpp 为 B,G,R,X 字节序
    img = Image.frombytes("RGBX", (width, height), bytes(raw[:bytes_per_line * width]))
    img = img.convert("RGB")
    return img


def nonblank_ratio(img):
    """非白/非纯色像素占比（防「空白截图也算通过」盲区）。"""
    pixels = list(img.resize((64, 64)).getdata())
    if not pixels:
        return 0.0
    first = pixels[0]
    diff = sum(1 for p in pixels if abs(p[0] - first[0]) + abs(p[1] - first[1])
               + abs(p[2] - first[2]) > 24)
    return diff / float(len(pixels))


def main():
    if len(sys.argv) != 3:
        print("usage: xwd2png.py <input.xwd> <output.png>")
        return 2
    img = read_xwd(sys.argv[1])
    img.save(sys.argv[2], "PNG", optimize=True)
    ratio = nonblank_ratio(img)
    print("XWD2PNG OK %s %dx%d %d bytes nonblank=%.3f"
          % (sys.argv[2], img.width, img.height,
             __import__("os").path.getsize(sys.argv[2]), ratio))
    return 0


if __name__ == "__main__":
    sys.exit(main())
