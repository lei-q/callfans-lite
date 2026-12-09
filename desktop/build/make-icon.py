# 【已停用】应用图标改用品牌设计稿（callfans_app_icon.svg）栅格化生成，icon.png / tray.png / icon.icns 均已替换。
# 保留本脚本仅作历史参考；重新运行会用旧的「C 环」图标覆盖品牌图标，请勿执行。
#
# 生成应用图标（纯 Python，无第三方依赖）：蓝紫渐变圆角方块 + 白色「C」环。输出 icon.png(1024)、tray.png(64)、icon.icns
import math, os, struct, subprocess, sys, zlib

def png(path, size, pix):
    def chunk(t, d):
        c = struct.pack('>I', len(d)) + t + d
        return c + struct.pack('>I', zlib.crc32(t + d) & 0xffffffff)
    raw = b''.join(b'\x00' + bytes(pix[y * size * 4:(y + 1) * size * 4]) for y in range(size))
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw, 9)) + chunk(b'IEND', b''))

def render(size, tray=False):
    pix = bytearray(size * size * 4)
    s = size; r_out = s * 0.2237          # macOS 图标圆角比例
    inset = s * 0.06 if not tray else 0
    cx = cy = s / 2
    for y in range(s):
        for x in range(s):
            # 圆角方块（超采样 2x2 抗锯齿）
            cov = 0.0
            for sy in (0.25, 0.75):
                for sx in (0.25, 0.75):
                    px, py = x + sx, y + sy
                    qx = abs(px - cx) - (s / 2 - inset - r_out); qy = abs(py - cy) - (s / 2 - inset - r_out)
                    d = math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - r_out
                    cov += 0.25 if d <= 0 else 0
            if cov == 0: continue
            t = (x + y) / (2 * s)
            R = int(59 + (139 - 59) * t); G = int(108 + (92 - 108) * t); B = int(246 + (246 - 246) * t)
            # 白色 C：环（外半径 .30s 内半径 .19s），右侧开口
            ring = 0.0
            for sy in (0.25, 0.75):
                for sx in (0.25, 0.75):
                    px, py = x + sx - cx, y + sy - cy
                    rr = math.hypot(px, py); ang = math.degrees(math.atan2(py, px))
                    if .19 * s <= rr <= .30 * s and abs(ang) > 38: ring += 0.25
            a = int(255 * cov)
            R = int(R * (1 - ring) + 255 * ring); G = int(G * (1 - ring) + 255 * ring); B = int(B * (1 - ring) + 255 * ring)
            i = (y * s + x) * 4
            pix[i:i + 4] = bytes((R, G, B, a))
    return pix

here = os.path.dirname(os.path.abspath(__file__))
png(os.path.join(here, 'icon.png'), 512, render(512))
png(os.path.join(here, 'tray.png'), 64, render(64, tray=True))
if sys.platform == 'darwin':
    iset = os.path.join(here, 'icon.iconset'); os.makedirs(iset, exist_ok=True)
    base = render(512)
    for name, sz in [('icon_16x16', 16), ('icon_16x16@2x', 32), ('icon_32x32', 32), ('icon_32x32@2x', 64), ('icon_128x128', 128), ('icon_128x128@2x', 256), ('icon_256x256', 256), ('icon_256x256@2x', 512), ('icon_512x512', 512)]:
        png(os.path.join(iset, name + '.png'), sz, render(sz))
    subprocess.check_call(['iconutil', '-c', 'icns', iset, '-o', os.path.join(here, 'icon.icns')])
    import shutil; shutil.rmtree(iset)
print('ok')
