package cn.callfans.admin.lite;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 到设备端 scrcpy 服务端（只开控制通道，不传视频/音频）的一条会话，只用来读写设备剪贴板。
 * 消息格式取自 scrcpy v3.1 源码（server/.../control/ControlMessageReader.java 与 DeviceMessageWriter.java）：
 * <pre>
 *  GET_CLIPBOARD  : [8][copy_key:1]
 *  SET_CLIPBOARD  : [9][sequence:8][paste:1][len:4][utf8 text]
 *  设备 → 客户端   : [0][len:4][utf8 text]  剪贴板内容；  [1][sequence:8]  设置确认；  [2]… UHID 输出（本会话不会开启）
 * </pre>
 * 所有整数为大端。线程安全：同一时刻只允许一个请求。
 */
public final class ScrcpyControlSession implements Closeable {
    public static final int MAX_TEXT_BYTES = 256 * 1024;
    private static final int TYPE_GET_CLIPBOARD = 8, TYPE_SET_CLIPBOARD = 9;
    private static final int MSG_CLIPBOARD = 0, MSG_ACK_CLIPBOARD = 1;
    private static final AtomicLong SEQ = new AtomicLong(1);

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private volatile long lastUsed = System.currentTimeMillis();
    private volatile boolean closed;

    /** socket 必须已连接，且已经读掉服务端发来的那 1 个 dummy 字节。 */
    ScrcpyControlSession(Socket socket) throws IOException {
        this.socket = socket;
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    public boolean isClosed() { return closed || socket.isClosed(); }
    public long idleMillis() { return System.currentTimeMillis() - lastUsed; }

    // ------------------------------------------------------------------ 编码（纯函数，便于测试）

    static byte[] encodeGetClipboard(int copyKey) {
        return new byte[]{TYPE_GET_CLIPBOARD, (byte) copyKey};
    }

    static byte[] encodeSetClipboard(long sequence, String text, boolean paste) throws IOException {
        byte[] t = text.getBytes(StandardCharsets.UTF_8);
        if (t.length > MAX_TEXT_BYTES) throw new IllegalArgumentException("文本过长（最多 " + MAX_TEXT_BYTES / 1024 + " KB）");
        ByteArrayOutputStream bo = new ByteArrayOutputStream(14 + t.length);
        DataOutputStream d = new DataOutputStream(bo);
        d.writeByte(TYPE_SET_CLIPBOARD);
        d.writeLong(sequence);
        d.writeByte(paste ? 1 : 0);
        d.writeInt(t.length);
        d.write(t);
        return bo.toByteArray();
    }

    // ------------------------------------------------------------------ 请求

    /** 读取设备当前剪贴板文本；设备剪贴板为空/非文本时返回空串。 */
    public synchronized String getClipboard(int timeoutMs) throws IOException {
        touch();
        send(encodeGetClipboard(0));
        socket.setSoTimeout(timeoutMs);
        while (true) {
            int type = in.readUnsignedByte();
            if (type == MSG_CLIPBOARD) {
                int len = in.readInt();
                if (len < 0 || len > MAX_TEXT_BYTES * 2) throw new IOException("设备返回的剪贴板长度异常：" + len);
                byte[] b = new byte[len];
                in.readFully(b);
                return new String(b, StandardCharsets.UTF_8);
            } else if (type == MSG_ACK_CLIPBOARD) {
                in.readLong();                       // 之前请求遗留的确认，跳过
            } else {
                throw new IOException("无法识别的设备消息类型：" + type);
            }
        }
    }

    /** 写设备剪贴板；paste=true 时设备端随后执行一次粘贴（粘贴到当前焦点输入框）。 */
    public synchronized void setClipboard(String text, boolean paste, int timeoutMs) throws IOException {
        touch();
        long seq = SEQ.getAndIncrement();
        send(encodeSetClipboard(seq, text, paste));
        socket.setSoTimeout(timeoutMs);
        while (true) {
            int type = in.readUnsignedByte();
            if (type == MSG_ACK_CLIPBOARD) {
                if (in.readLong() == seq) return;
            } else if (type == MSG_CLIPBOARD) {
                int len = in.readInt();
                if (len < 0 || len > MAX_TEXT_BYTES * 2) throw new IOException("设备返回的剪贴板长度异常：" + len);
                in.skipBytes(len);                   // 自动同步产生的剪贴板消息，跳过
            } else {
                throw new IOException("无法识别的设备消息类型：" + type);
            }
        }
    }

    private void send(byte[] msg) throws IOException {
        try { out.write(msg); out.flush(); } catch (IOException e) { close(); throw e; }
    }

    private void touch() { lastUsed = System.currentTimeMillis(); }

    @Override public void close() {
        closed = true;
        try { socket.close(); } catch (IOException ignored) { }
    }
}
