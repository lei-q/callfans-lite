package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class LiteStreamProtocolTest {
    private static byte[] touch(int action, int x, int y) {
        return ByteBuffer.allocate(10).put((byte) 1).put((byte) action).putInt(x).putInt(y).array();
    }

    @Test void touchBecomesScrcpyInjectTouchEvent() throws Exception {
        byte[] m = LiteStreamProtocol.toControlMessage(touch(0, 100, 200), 720, 1280);
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(m));
        assertEquals(2, d.readUnsignedByte());           // TYPE_INJECT_TOUCH_EVENT
        assertEquals(0, d.readUnsignedByte());           // ACTION_DOWN
        d.readLong();                                    // pointer id
        assertEquals(100, d.readInt());
        assertEquals(200, d.readInt());
        assertEquals(720, d.readUnsignedShort());
        assertEquals(1280, d.readUnsignedShort());
        assertEquals(0xffff, d.readUnsignedShort());     // 压力 1.0
        assertEquals(0, d.readInt());
        assertEquals(1, d.readInt());                    // 主键按下
        assertEquals(-1, d.read());
        assertEquals(32, m.length);                      // 1+1+8+12+2+4+4
        byte[] up = LiteStreamProtocol.toControlMessage(touch(1, 100, 200), 720, 1280);
        assertEquals(0, ((up[up.length - 4] & 0xff) << 24) | (up[up.length - 1] & 0xff));   // buttons=0
    }

    @Test void keyScrollAndResetVideo() throws Exception {
        byte[] k = LiteStreamProtocol.toControlMessage(ByteBuffer.allocate(6).put((byte) 2).put((byte) 0).putInt(3).array(), 720, 1280);
        assertEquals(14, k.length);                      // 1+1+4+4+4
        assertEquals(0, k[0]);
        assertEquals(3, k[5]);                           // keycode 3 = HOME（大端最低字节）
        byte[] s = LiteStreamProtocol.toControlMessage(ByteBuffer.allocate(13).put((byte) 3).putInt(5).putInt(6).putShort((short) 0).putShort((short) -4000).array(), 720, 1280);
        assertEquals(3, s[0]);
        assertEquals(21, s.length);                      // 1+12+2+2+4
        assertArrayEquals(new byte[]{17}, LiteStreamProtocol.toControlMessage(new byte[]{4}, 720, 1280));
    }

    @Test void typedTextBecomesSetClipboardWithPaste() throws Exception {
        byte[] text = "你好a".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] in = ByteBuffer.allocate(6 + text.length).put((byte) 5).put((byte) 1).putInt(text.length).put(text).array();
        byte[] m = LiteStreamProtocol.toControlMessage(in, 720, 1280);
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(m));
        assertEquals(9, d.readUnsignedByte());                       // TYPE_SET_CLIPBOARD
        d.readLong();                                                // sequence
        assertEquals(1, d.readUnsignedByte());                       // paste
        int len = d.readInt();
        assertEquals(7, len);
        assertEquals("你好a", new String(d.readNBytes(len), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(-1, d.read());
        // 序号递增（设备端用它回 ACK）
        byte[] m2 = LiteStreamProtocol.toControlMessage(in, 720, 1280);
        assertTrue(ByteBuffer.wrap(m2, 1, 8).getLong() > ByteBuffer.wrap(m, 1, 8).getLong());
        // 文字消息不依赖视频尺寸
        assertDoesNotThrow(() -> LiteStreamProtocol.toControlMessage(in, 0, 0));
    }

    @Test void rejectsBadTextMessages() {
        for (byte[] bad : new byte[][]{
                {5}, {5, 1, 0, 0, 0, 0},                                                                   // 空文字
                ByteBuffer.allocate(8).put((byte) 5).put((byte) 2).putInt(2).put(new byte[]{65, 66}).array(),           // paste=2
                ByteBuffer.allocate(8).put((byte) 5).put((byte) 1).putInt(9).put(new byte[]{65, 66}).array(),           // 长度与实际不符
                ByteBuffer.allocate(6 + 4097).put((byte) 5).put((byte) 1).putInt(4097).put(new byte[4097]).array()}) {  // 超长
            assertThrows(IllegalArgumentException.class, () -> LiteStreamProtocol.toControlMessage(bad, 720, 1280));
        }
    }

    @Test void rejectsBadClientMessages() {
        for (byte[] bad : new byte[][]{new byte[0], {9}, {1, 0, 0}, touch(5, 1, 1), touch(0, -1, 5), touch(0, 720, 5), touch(0, 5, 1280),
                ByteBuffer.allocate(6).put((byte) 2).put((byte) 0).putInt(9999).array(), ByteBuffer.allocate(6).put((byte) 2).put((byte) 3).putInt(3).array()}) {
            assertThrows(IllegalArgumentException.class, () -> LiteStreamProtocol.toControlMessage(bad, 720, 1280));
        }
        assertThrows(IllegalArgumentException.class, () -> LiteStreamProtocol.toControlMessage(touch(0, 1, 1), 0, 0));   // 视频尚未就绪
    }

    @Test void wireFormatFlags() {
        long config = 1L << 63, key = 1L << 62;
        byte[] c = LiteStreamProtocol.toWire(config, new byte[]{1, 2});
        assertEquals(0, c[0]);
        assertEquals(11, c.length);
        byte[] k = LiteStreamProtocol.toWire(key | 123456L, new byte[]{9});
        assertEquals(1, k[0]);
        assertEquals(123456L, ByteBuffer.wrap(k, 1, 8).getLong());
        byte[] p = LiteStreamProtocol.toWire(777L, new byte[0]);
        assertEquals(2, p[0]);
        assertEquals(777L, ByteBuffer.wrap(p, 1, 8).getLong());
    }

    @Test void parameterSnapping() {
        assertEquals(720, LiteStreamProtocol.snapSize(12345));
        assertEquals(480, LiteStreamProtocol.snapSize(480));
        assertEquals(30, LiteStreamProtocol.snapFps(-1));
        assertEquals(15, LiteStreamProtocol.snapFps(15));
        assertTrue(LiteStreamProtocol.bitrate(1080, 30) > LiteStreamProtocol.bitrate(360, 30));
    }

    /** 用独立的 Python 位写入器按 H.264 规范构造的 SPS（含裁剪、high/baseline profile）；真机的 SPS 在联调时再对照一次。 */
    @Test void spsSizeParsing() {
        Object[][] cases = {
            {"p66_640x480", 640, 480, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x42, (byte) 0xC0, 0x1F, (byte) 0xDA, 0x02, (byte) 0x80, (byte) 0xF6, 0x40, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
            {"p66_720x1280", 720, 1280, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x42, (byte) 0xC0, 0x1F, (byte) 0xDA, 0x02, (byte) 0xD0, 0x28, 0x64, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
            {"p100_1080x1920", 1080, 1920, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x1F, (byte) 0xAC, (byte) 0xE8, 0x04, 0x40, 0x3C, 0x79, 0x74, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
            {"p100_1920x1080", 1920, 1080, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x1F, (byte) 0xAC, (byte) 0xE8, 0x07, (byte) 0x80, 0x22, 0x7E, 0x54, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
            {"p100_368x640", 368, 640, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x1F, (byte) 0xAC, (byte) 0xE8, 0x17, 0x05, 0x19, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
            {"p100_1080x2400", 1080, 2400, new byte[]{0x00, 0x00, 0x00, 0x01, 0x67, 0x64, 0x00, 0x1F, (byte) 0xAC, (byte) 0xE8, 0x04, 0x40, 0x12, (byte) 0xDE, 0x5D, 0x00, 0x00, 0x00, 0x01, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80}},
        };
        for (Object[] c : cases) {
            int[] wh = H264Sps.parseSize((byte[]) c[3]);
            assertNotNull(wh, (String) c[0]);
            assertEquals((int) (Integer) c[1], wh[0], c[0] + " 宽");
            assertEquals((int) (Integer) c[2], wh[1], c[0] + " 高");
        }
        assertNull(H264Sps.parseSize(new byte[]{1, 2, 3}));
        assertNull(H264Sps.parseSize(new byte[0]));
    }
}
