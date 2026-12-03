package cn.callfans.admin.lite;

/** 从 Annex-B 的 H.264 配置包里解出 SPS 并算出画面宽高（只实现常见 profile 需要的部分；解不出就返回 null，调用方保留旧尺寸）。 */
final class H264Sps {
    private H264Sps() { }

    static int[] parseSize(byte[] annexB) {
        int i = 0, n = annexB.length;
        while (i + 4 < n) {
            int sc = startCode(annexB, i);
            if (sc == 0) { i++; continue; }
            int nal = i + sc;
            int end = nal + 1;
            while (end + 3 < n && startCode(annexB, end) == 0) end++;
            if (end + 3 >= n) end = n;
            if ((annexB[nal] & 0x1f) == 7) return parseSps(unescape(annexB, nal + 1, end));
            i = end;
        }
        return null;
    }

    private static int startCode(byte[] b, int i) {
        if (i + 3 < b.length && b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1) return 3;
        if (i + 4 < b.length && b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 0 && b[i + 3] == 1) return 4;
        return 0;
    }

    /** 去掉防竞争字节 00 00 03 → 00 00。 */
    private static byte[] unescape(byte[] b, int from, int to) {
        byte[] out = new byte[to - from];
        int o = 0, zeros = 0;
        for (int i = from; i < to; i++) {
            if (zeros >= 2 && b[i] == 3) { zeros = 0; continue; }
            out[o++] = b[i];
            zeros = b[i] == 0 ? zeros + 1 : 0;
        }
        return java.util.Arrays.copyOf(out, o);
    }

    private static final class Bits {
        final byte[] d; int pos;
        Bits(byte[] d) { this.d = d; }
        int bit() { int v = (d[pos >> 3] >> (7 - (pos & 7))) & 1; pos++; return v; }
        int bits(int n) { int v = 0; for (int i = 0; i < n; i++) v = (v << 1) | bit(); return v; }
        int ue() { int z = 0; while (bit() == 0 && z < 32) z++; return z == 0 ? 0 : (1 << z) - 1 + bits(z); }
        int se() { int k = ue(); return (k & 1) == 1 ? (k + 1) / 2 : -(k / 2); }
    }

    private static int[] parseSps(byte[] r) {
        try {
            Bits b = new Bits(r);
            int profile = b.bits(8); b.bits(8); b.bits(8);
            b.ue();                                              // sps id
            int chroma = 1;
            if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83 || profile == 86 || profile == 118 || profile == 128 || profile == 138 || profile == 139 || profile == 134 || profile == 135) {
                chroma = b.ue();
                if (chroma == 3) b.bit();
                b.ue(); b.ue(); b.bit();
                if (b.bit() == 1) { int cnt = chroma != 3 ? 8 : 12; for (int i = 0; i < cnt; i++) if (b.bit() == 1) skipScaling(b, i < 6 ? 16 : 64); }
            }
            b.ue();                                              // log2_max_frame_num
            int pocType = b.ue();
            if (pocType == 0) b.ue();
            else if (pocType == 1) { b.bit(); b.se(); b.se(); int c = b.ue(); for (int i = 0; i < c; i++) b.se(); }
            b.ue(); b.bit();
            int wMbs = b.ue() + 1, hMapUnits = b.ue() + 1;
            int frameMbsOnly = b.bit();
            if (frameMbsOnly == 0) b.bit();
            b.bit();
            int cl = 0, cr = 0, ct = 0, cb = 0;
            if (b.bit() == 1) { cl = b.ue(); cr = b.ue(); ct = b.ue(); cb = b.ue(); }
            int subW = chroma == 1 || chroma == 2 ? 2 : 1, subH = chroma == 1 ? 2 : 1;
            int cropUnitX = chroma == 0 ? 1 : subW, cropUnitY = (chroma == 0 ? 1 : subH) * (2 - frameMbsOnly);
            int w = wMbs * 16 - (cl + cr) * cropUnitX;
            int h = (2 - frameMbsOnly) * hMapUnits * 16 - (ct + cb) * cropUnitY;
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void skipScaling(Bits b, int size) {
        int last = 8, next = 8;
        for (int j = 0; j < size; j++) {
            if (next != 0) { next = (last + b.se() + 256) % 256; }
            last = next == 0 ? last : next;
        }
    }
}
