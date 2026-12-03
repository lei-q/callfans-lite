package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LiteDeviceScreenServiceTest {
    @Test void tapSwipeKeyText() {
        assertEquals(java.util.List.of("input", "tap", "100", "200"), LiteDeviceScreenService.buildInput("tap", Map.of("x", 100, "y", 200)));
        assertEquals(java.util.List.of("input", "swipe", "1", "2", "3", "4", "300"), LiteDeviceScreenService.buildInput("swipe", Map.of("x", 1, "y", 2, "x2", 3, "y2", 4)));
        assertEquals(java.util.List.of("input", "swipe", "5", "6", "5", "6", "800"), LiteDeviceScreenService.buildInput("longpress", Map.of("x", 5, "y", 6)));
        assertEquals(java.util.List.of("input", "keyevent", "4"), LiteDeviceScreenService.buildInput("key", Map.of("key", "back")));
        assertEquals(java.util.List.of("input", "text", "hello%sworld_1"), LiteDeviceScreenService.buildInput("text", Map.of("text", "hello world_1")));
    }

    @Test void rejectsBadInput() {
        for (Map<String, Object> bad : java.util.List.<Map<String, Object>>of(
                Map.of("type", "tap", "x", "1; reboot", "y", 2), Map.of("type", "tap", "x", -1, "y", 2), Map.of("type", "tap", "x", 99999, "y", 2),
                Map.of("type", "tap", "x", 1), Map.of("type", "key", "key", "REBOOT"), Map.of("type", "rm"),
                Map.of("type", "text", "text", "a;reboot"), Map.of("type", "text", "text", "$(id)"), Map.of("type", "text", "text", "a`b"),
                Map.of("type", "text", "text", "中文"), Map.of("type", "text", "text", ""), Map.of("type", "swipe", "x", 1, "y", 2, "x2", 3, "y2", 4, "duration", 99999))) {
            assertThrows(IllegalArgumentException.class, () -> LiteDeviceScreenService.buildInput(String.valueOf(bad.get("type")), bad), bad.toString());
        }
    }

    @Test void encodesAndScalesPng() throws Exception {
        BufferedImage img = new BufferedImage(1080, 2400, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageIO.write(img, "png", bo);
        LiteDeviceScreenService.Frame f = LiteDeviceScreenService.encode(bo.toByteArray(), 540, 65);
        assertEquals(1080, f.nativeWidth());
        assertEquals(2400, f.nativeHeight());
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(f.jpeg()));
        assertEquals(540, out.getWidth());
        assertEquals(1200, out.getHeight());
        assertEquals(1080, ImageIO.read(new ByteArrayInputStream(LiteDeviceScreenService.encode(bo.toByteArray(), 0, 65).jpeg())).getWidth());
        assertThrows(java.io.IOException.class, () -> LiteDeviceScreenService.encode("nope".getBytes(), 540, 65));
    }

    private static byte[] raw(int w, int h, int header, int fmt) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(header + w * h * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(w).putInt(h).putInt(fmt);
        if (header == 16) b.putInt(0);
        for (int i = 0; i < w * h; i++) { b.put((byte) 255).put((byte) 0).put((byte) 0).put((byte) 255); }   // 纯红 RGBA
        return b.array();
    }

    @Test void parsesRawScreencapWithBothHeaderSizes() throws Exception {
        for (int header : new int[]{12, 16}) {
            LiteDeviceScreenService.Frame f = LiteDeviceScreenService.encodeRaw(raw(100, 200, header, 1), 50, 80);
            assertEquals(100, f.nativeWidth());
            assertEquals(200, f.nativeHeight());
            BufferedImage out = ImageIO.read(new ByteArrayInputStream(f.jpeg()));
            assertEquals(50, out.getWidth());
            int rgb = out.getRGB(10, 10);
            assertTrue(((rgb >> 16) & 0xff) > 200 && (rgb & 0xff) < 60, "应为红色：" + Integer.toHexString(rgb));
        }
    }

    @Test void rawScreencapRejectsBadData() {
        assertThrows(java.io.IOException.class, () -> LiteDeviceScreenService.encodeRaw(new byte[8], 50, 80));
        assertThrows(java.io.IOException.class, () -> LiteDeviceScreenService.encodeRaw(raw(10, 10, 12, 4), 50, 80));          // 非 RGBA8888
        byte[] truncated = java.util.Arrays.copyOf(raw(10, 10, 12, 1), 100);
        assertThrows(java.io.IOException.class, () -> LiteDeviceScreenService.encodeRaw(truncated, 50, 80));
        assertThrows(java.io.IOException.class, () -> LiteDeviceScreenService.encodeRaw("not an image at all......".getBytes(), 50, 80));
    }
}
