package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ScrcpyControlSessionTest {
    @Test void encodesMessagesLikeScrcpy31() throws Exception {
        assertArrayEquals(new byte[]{8, 0}, ScrcpyControlSession.encodeGetClipboard(0));
        byte[] m = ScrcpyControlSession.encodeSetClipboard(0x0102030405060708L, "你好a", true);
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(m));
        assertEquals(9, d.readUnsignedByte());
        assertEquals(0x0102030405060708L, d.readLong());
        assertEquals(1, d.readUnsignedByte());
        int len = d.readInt();
        assertEquals(7, len);                                  // 「你好」各 3 字节 + a
        assertEquals("你好a", new String(d.readNBytes(len), StandardCharsets.UTF_8));
        assertEquals(-1, d.read());
        assertThrows(IllegalArgumentException.class, () -> ScrcpyControlSession.encodeSetClipboard(1, "x".repeat(ScrcpyControlSession.MAX_TEXT_BYTES + 1), false));
    }

    /** 用本机 ServerSocket 扮演设备端 scrcpy 服务：先发 1 个 dummy 字节，然后按协议应答。 */
    @Test void roundTripAgainstFakeDevice() throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            AtomicReference<String> gotText = new AtomicReference<>();
            AtomicReference<Boolean> gotPaste = new AtomicReference<>();
            Thread dev = new Thread(() -> {
                try (Socket c = ss.accept()) {
                    DataInputStream in = new DataInputStream(c.getInputStream());
                    DataOutputStream out = new DataOutputStream(c.getOutputStream());
                    out.write(0); out.flush();                                  // dummy 字节
                    String clip = "设备里的文本";
                    while (true) {
                        int type = in.read();
                        if (type < 0) return;
                        if (type == 8) {
                            in.readUnsignedByte();                              // copy_key
                            out.write(1); out.writeLong(99); out.flush();       // 先来一条无关的 ACK，客户端应当跳过
                            byte[] b = clip.getBytes(StandardCharsets.UTF_8);
                            out.write(0); out.writeInt(b.length); out.write(b); out.flush();
                        } else if (type == 9) {
                            long seq = in.readLong();
                            gotPaste.set(in.readUnsignedByte() == 1);
                            byte[] b = new byte[in.readInt()]; in.readFully(b);
                            gotText.set(new String(b, StandardCharsets.UTF_8));
                            clip = gotText.get();
                            out.write(1); out.writeLong(seq); out.flush();
                        }
                    }
                } catch (IOException ignored) { }
            });
            dev.setDaemon(true);
            dev.start();

            Socket s = new Socket(java.net.InetAddress.getLoopbackAddress(), ss.getLocalPort());
            assertEquals(0, s.getInputStream().read());
            try (ScrcpyControlSession session = new ScrcpyControlSession(s)) {
                assertEquals("设备里的文本", session.getClipboard(2000));
                session.setClipboard("hello 世界\n第二行", true, 2000);
                assertEquals("hello 世界\n第二行", gotText.get());
                assertEquals(Boolean.TRUE, gotPaste.get());
                assertEquals("hello 世界\n第二行", session.getClipboard(2000));
            }
        }
    }

    @Test void timeoutWhenDeviceSilent() throws Exception {
        try (ServerSocket ss = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            Thread dev = new Thread(() -> { try (Socket c = ss.accept()) { c.getOutputStream().write(0); Thread.sleep(3000); } catch (Exception ignored) { } });
            dev.setDaemon(true); dev.start();
            Socket s = new Socket(java.net.InetAddress.getLoopbackAddress(), ss.getLocalPort());
            s.getInputStream().read();
            try (ScrcpyControlSession session = new ScrcpyControlSession(s)) {
                assertThrows(IOException.class, () -> session.getClipboard(300));
            }
        }
    }

    @Test void serverRuntimeRejectsWrongHash(@TempDir Path dir) {
        assertThrows(IOException.class, () -> ScrcpyServerRuntime.verifyAndStore("not the real jar".getBytes(), dir));
        assertFalse(Files.exists(ScrcpyServerRuntime.jarPath(dir)));
    }

    @Test void pinnedHashIsWellFormed() {
        assertTrue(ScrcpyServerRuntime.SHA256.matches("[0-9a-f]{64}"));
        assertEquals("3.1", ScrcpyServerRuntime.VERSION);
    }
}
