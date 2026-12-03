package cn.callfans.admin.lite;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * 实时投屏的报文编解码（纯函数，便于测试）。scrcpy 3.1 控制消息格式取自源码 ControlMessageReader：
 * <pre>
 *  触摸  [2][action:1][pointerId:8][x:4][y:4][screenW:2][screenH:2][pressure:2][actionButton:4][buttons:4]
 *  按键  [0][action:1][keycode:4][repeat:4][metaState:4]
 *  滚动  [3][x:4][y:4][screenW:2][screenH:2][hscroll:2][vscroll:2][buttons:4]   （滚动量是 16 位定点数，±1.0）
 *  重置视频（请求新的关键帧） [17]
 * </pre>
 * 浏览器 → 后端（WebSocket 二进制）：{@code [1][action][x:i32][y:i32]} 触摸；{@code [2][action][keycode:i32]} 按键；
 * {@code [3][x][y][hscroll:i16][vscroll:i16]} 滚动；{@code [4]} 请求关键帧；{@code [5][paste:1][len:i32][utf8]} 键盘输入的文字（写剪贴板并粘贴）。坐标是视频帧坐标，整数大端。
 * 后端 → 浏览器：文本 JSON 元信息；二进制 {@code [type:1][ptsUs:8][payload]}，type 0=配置包(SPS/PPS)，1=关键帧，2=普通帧。
 */
final class LiteStreamProtocol {
    static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2;
    private static final long FLAG_CONFIG = 1L << 63, FLAG_KEY = 1L << 62;
    static final int MAX_TEXT_BYTES = 4096;
    private static final java.util.concurrent.atomic.AtomicLong SEQ = new java.util.concurrent.atomic.AtomicLong(1_000_000);

    private LiteStreamProtocol() { }

    // ------------------------------------------------------------------ 浏览器 → 设备

    /** 把浏览器发来的一条操作转成 scrcpy 控制消息；非法数据抛 IllegalArgumentException。frameW/H 是当前视频帧尺寸。 */
    static byte[] toControlMessage(byte[] in, int frameW, int frameH) throws IOException {
        if (in.length < 1) throw new IllegalArgumentException("空消息");
        ByteBuffer b = ByteBuffer.wrap(in);
        int op = b.get() & 0xff;
        ByteArrayOutputStream bo = new ByteArrayOutputStream(32);
        DataOutputStream d = new DataOutputStream(bo);
        switch (op) {
            case 1 -> {
                need(in, 10);
                int action = b.get() & 0xff, x = b.getInt(), y = b.getInt();
                if (action > ACTION_MOVE) throw new IllegalArgumentException("触摸动作非法");
                checkPos(x, y, frameW, frameH);
                d.writeByte(2);
                d.writeByte(action);
                d.writeLong(0);                                       // 指针 id：单指
                d.writeInt(x); d.writeInt(y); d.writeShort(frameW); d.writeShort(frameH);
                d.writeShort(action == ACTION_UP ? 0 : 0xffff);       // 压力：按下 1.0，抬起 0
                d.writeInt(0);                                        // actionButton
                d.writeInt(action == ACTION_UP ? 0 : 1);              // buttons：主键按下
            }
            case 2 -> {
                need(in, 6);
                int action = b.get() & 0xff, key = b.getInt();
                if (action > 1) throw new IllegalArgumentException("按键动作非法");
                if (key < 0 || key > 400) throw new IllegalArgumentException("keycode 超出范围");
                d.writeByte(0); d.writeByte(action); d.writeInt(key); d.writeInt(0); d.writeInt(0);
            }
            case 3 -> {
                need(in, 13);
                int x = b.getInt(), y = b.getInt(); short h = b.getShort(), v = b.getShort();
                checkPos(x, y, frameW, frameH);
                d.writeByte(3);
                d.writeInt(x); d.writeInt(y); d.writeShort(frameW); d.writeShort(frameH);
                d.writeShort(h); d.writeShort(v); d.writeInt(0);
            }
            case 4 -> d.writeByte(17);
            case 5 -> {
                // 键盘输入的文字：写设备剪贴板并粘贴（SET_CLIPBOARD），中文、英文、任意字符都可靠
                need(in, 6);
                int paste = b.get() & 0xff, len = b.getInt();
                if (paste > 1) throw new IllegalArgumentException("paste 标志非法");
                if (len < 1 || len > MAX_TEXT_BYTES || b.remaining() != len) throw new IllegalArgumentException("文字长度非法");
                byte[] text = new byte[len];
                b.get(text);
                d.writeByte(9);
                d.writeLong(SEQ.getAndIncrement());
                d.writeByte(paste);
                d.writeInt(len);
                d.write(text);
            }
            default -> throw new IllegalArgumentException("未知操作 " + op);
        }
        return bo.toByteArray();
    }

    private static void need(byte[] in, int n) { if (in.length < n) throw new IllegalArgumentException("消息太短"); }

    private static void checkPos(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("视频尚未就绪");
        if (x < 0 || y < 0 || x >= w || y >= h) throw new IllegalArgumentException("坐标超出画面");
    }

    // ------------------------------------------------------------------ 设备 → 浏览器

    /** scrcpy 包头里的 pts+标志位（64 位）和负载 → 发给浏览器的二进制帧。 */
    static byte[] toWire(long ptsAndFlags, byte[] payload) {
        int type = (ptsAndFlags & FLAG_CONFIG) != 0 ? 0 : (ptsAndFlags & FLAG_KEY) != 0 ? 1 : 2;
        long pts = type == 0 ? 0 : ptsAndFlags & (FLAG_KEY - 1);
        ByteBuffer out = ByteBuffer.allocate(9 + payload.length);
        out.put((byte) type).putLong(pts).put(payload);
        return out.array();
    }

    static int wireType(byte[] wire) { return wire[0]; }

    /** 视频参数：把请求值吸附到允许的档位，避免任意数值传给设备端。 */
    static int snapSize(int v) { return snap(v, new int[]{360, 480, 720, 1080, 1280, 1920}, 720); }
    static int snapFps(int v) { return snap(v, new int[]{10, 15, 24, 30, 60}, 30); }

    private static int snap(int v, int[] allowed, int dflt) {
        for (int a : allowed) if (a == v) return a;
        return dflt;
    }

    /** 码率（bit/s）：按分辨率档位和帧率给值。baseline 档（手机软解）没有 CABAC，压缩效率低，所以同分辨率要给得比 high 档更高，否则画面发糊、有块。 */
    static int bitrate(int size, int fps) {
        int base = size <= 360 ? 1_000_000 : size <= 480 ? 1_500_000 : size <= 720 ? 3_000_000 : size <= 1080 ? 5_000_000 : size <= 1280 ? 6_500_000 : 9_000_000;
        return fps >= 60 ? base * 8 / 5 : fps >= 30 ? base : base * 3 / 4;
    }
}
