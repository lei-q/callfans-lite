package cn.callfans.mobile.server.impl.device.cloud;

import cn.hutool.core.util.StrUtil;
import com.jcraft.jsch.Channel;
import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UserInfo;
import lombok.extern.slf4j.Slf4j;

import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 云平台 ADB 网关的 SSH 连接与本地端口转发。
 * <p>
 * 平台的 ADB 通道要通过公开 SSH 网关建立：连接网关后把本地端口转发到网关侧的
 * {@code adb.target:4444}（{@code adb.target} 是网关侧解析的伪主机名，按登录用户名
 * 决定落到哪台云机），等价于命令行的 {@code ssh -L 127.0.0.1:5555:adb.target:4444}。
 * <p>
 * 这里用 JSch 在进程内完成，不依赖系统 ssh/sshpass：
 * <ul>
 *     <li>密码只存在于内存，不进命令行、不落盘、不写日志；</li>
 *     <li>主机密钥用平台随会话下发的公钥做钉死校验（{@link PinnedHostKeyRepository}），
 *     校验不通过直接断开，不会把密码发给身份不符的网关；</li>
 *     <li>本地监听地址可指定，因此同一台后端主机上每台云机可以各占一个回环地址，
 *     ADB 侧的端口保持 5555 不变。</li>
 * </ul>
 * <p>
 * <b>本地监听和 SSH 会话是分开的。</b>平台的网关会在客户端断开 ADB 之后（或空闲一段时间后）
 * 把 SSH 连接断掉，控制台里会话就显示「等待重连」。如果用 JSch 自带的
 * {@code setPortForwardingL}，SSH 一断本地监听端口就跟着消失，外部的 adb（RPA）连过来
 * 就是 {@code Connection refused} —— 表现就是日志里校验都通过、实际却用不了。
 * 所以这里自己监听端口：每来一个 ADB 客户端，先确保 SSH 会话在（不在就用原会话凭据
 * 重新连一次，平台允许在通道截止前重连），再按需打开一个 {@code direct-tcpip} 通道转发。
 * SSH 断开只影响正在转发的那几条连接，端口始终在监听。
 *
 * @author everyBody
 */
@Slf4j
public class CloudAdbSshGateway implements Closeable {

    /**
     * 云机容器内的 ADB 服务地址，{@code adb.target} 由网关侧解析
     */
    public static final String TARGET_HOST = "adb.target";

    /**
     * 等网关确认 SSH 通道建立的时间（毫秒），第一次尝试用这个值。
     * <p>
     * 平台网关打开 direct-tcpip 通道不是瞬间完成的：它要现连云机里的 adbd，
     * 实测要 1~3 秒。之前这里只等 800 毫秒，等于**每一次**客户端连接都会超时，
     * 于是每次都会走进「作废 SSH 会话」那条路 —— 而这条 SSH 会话是所有客户端共享的，
     * 作废它会把正在正常传输的连接一起打死（实测一个跑了 96 秒、传了 4.5MB 的会话，
     * 被另一个新连接的超时直接掐断），RPA 那边就表现为 adb 一直 offline。
     * <p>
     * 所以这里给足平台正常建通道的时间，让通道在第一次尝试就打开；
     * 万一还没打开，也只断自己这一条通道，不动共享的会话（见 {@link #forward(Socket)}）。
     */
    private static final long CHANNEL_OPEN_WAIT_MS = 3_000L;

    /**
     * 第一次没打开通道之后，再等一次的时间（毫秒）。
     * <p>
     * 这一段等待**不动共享的 SSH 会话**：会话是所有客户端共用的，
     * 为了自己这一条连接慢就把它作废掉，等于拿别的客户端陪葬。
     */
    private static final long CHANNEL_OPEN_RETRY_WAIT_MS = 3_000L;

    /**
     * 客户端断开后检查（必要时重建）SSH 会话的时间点（毫秒）。
     * <p>
     * 平台是在客户端断开之后才把 SSH 断掉的（控制台显示「等待重连」），
     * 断开的时刻可能比客户端断开晚几秒（要等通道关闭后平台才收尾），
     * 所以在这几个时间点各检查一次：会话活着就跳过，死了就重建。
     */
    private static final long[] WARM_UP_DELAYS_MS = {2_000L, 6_000L, 12_000L};

    /**
     * 云机容器内的 ADB 服务端口
     */
    public static final int TARGET_PORT = 4444;

    /**
     * SSH 用户名（平台下发，形如 {@code adb_22932256456704}）
     */
    private final String username;

    /**
     * SSH 密码（平台下发的一次性密码，只在内存里保留）
     */
    private final String password;

    /**
     * SSH 网关地址
     */
    private final String host;

    /**
     * SSH 网关端口
     */
    private final int port;

    /**
     * 平台钉住的主机公钥（{@code ssh-ed25519 AAAA...}）
     */
    private final String hostKey;

    /**
     * 保护会话与监听端口的生命周期切换
     */
    private final Object lock = new Object();

    /**
     * 串行化「预热建会话」，与 {@link #lock} 分开：
     * 建会话的两秒不能占着 {@link #lock}（会把赶到的客户端挡住）
     */
    private final Object warmUpLock = new Object();

    /**
     * 当前有没有预热在建会话（客户端撞上时等它一下，别自己再建一条）
     */
    private volatile boolean warmUpRunning;

    /**
     * 当前 SSH 会话，断开后由下一个客户端连接按需重建
     */
    private volatile Session session;

    /**
     * 当前正在转发的客户端连接数。
     * <p>
     * 只用来记日志：作废 SSH 会话会连带打死会话上所有在途通道，
     * 出了问题要能看出「当时还有几条连接在跑」。
     */
    private final AtomicInteger activeForwards = new AtomicInteger();

    /**
     * 本地监听端口
     */
    private volatile ServerSocket listener;

    /**
     * 监听线程
     */
    private volatile Thread acceptThread;

    /**
     * 是否已经关闭（关闭后不再接受新连接）
     */
    private volatile boolean closed;

    /**
     * 本地监听地址，日志与重建会话时用
     */
    private volatile String bindHost = "127.0.0.1";

    /**
     * 本地监听端口，日志用
     */
    private volatile int bindPort;

    /**
     * SSH 连接超时（毫秒）
     */
    private volatile int connectTimeoutMs = 10_000;

    /**
     * SSH server-alive 间隔（毫秒），0 表示不启用
     */
    private volatile int keepAliveMs;

    /**
     * 客户端断开后要不要预热 SSH 会话
     */
    private volatile boolean warmUpEnabled = true;

    /**
     * 开关：客户端断开后预热 SSH 会话。
     *
     * @param warmUpEnabled true 表示预热
     */
    public void setWarmUpEnabled(boolean warmUpEnabled) {
        this.warmUpEnabled = warmUpEnabled;
    }

    public CloudAdbSshGateway(String username, String password, String host, int port, String hostKey) {
        this.username = username;
        this.password = password;
        this.host = host;
        this.port = port;
        this.hostKey = hostKey;
    }

    /**
     * 启动本地监听并连接网关。
     * <p>
     * 重复调用时只有 SSH 会话会重新建立，已经bind好的本地端口保持不动，
     * 外面的 adb 不会因为重连出现 {@code Connection refused}。
     *
     * @param bindHost          本地监听地址（对外发布时是 0.0.0.0，其余方案是回环地址）
     * @param bindPort          本地监听端口
     * @param connectTimeoutMs  连接超时（毫秒）
     * @param keepAliveMs       SSH 保活间隔（毫秒），用于尽早发现断链
     * @throws JSchException 监听失败或 SSH 连接失败时抛出
     */
    public void connect(String bindHost, int bindPort, int connectTimeoutMs, int keepAliveMs) throws JSchException {
        this.bindHost = bindHost;
        this.bindPort = bindPort;
        this.connectTimeoutMs = connectTimeoutMs;
        this.keepAliveMs = keepAliveMs;
        synchronized (lock) {
            if (closed) {
                throw new JSchException("ADB 网关连接已关闭");
            }
            openListener(bindHost, bindPort);
            openSession();
        }
    }

    /**
     * 只重建 SSH 会话，本地监听端口保持不动。
     * <p>
     * 平台在客户端断开后会把 SSH 断掉（控制台显示「等待重连」），但会话本身在通道截止前
     * 仍然有效，用原账号密码重连即可，不需要新建平台会话。
     *
     * @throws JSchException 重连失败时抛出
     */
    public void reconnect() throws JSchException {
        synchronized (lock) {
            if (closed) {
                throw new JSchException("ADB 网关连接已关闭");
            }
            invalidateSession();
            openSession();
        }
    }

    /**
     * 只作废 SSH 会话，本地监听端口保持不动。
     * <p>
     * 保活写失败这类「会话已经不可信」的场景用它：下一个客户端连进来时
     * 网关会按需重连，不需要把本地端口一起关掉（关掉会让外部 adb 撞上
     * {@code Connection refused}）。
     */
    public void invalidateSession() {
        synchronized (lock) {
            Session old = session;
            session = null;
            if (old != null) {
                if (activeForwards.get() > 0) {
                    // 作废会话会连带打断会话上所有在途通道（客户端会看到 adb 传输断掉、变成 offline）
                    log.warn("作废 ADB 网关 SSH 会话，当前还有 {} 条客户端连接在转发，它们会一起断掉",
                            activeForwards.get());
                }
                try {
                    old.disconnect();
                } catch (Exception e) {
                    log.debug("断开失效的 ADB 网关连接异常：{}", e.getMessage());
                }
            }
        }
    }

    /**
     * 预热 SSH 会话：会话不在或者已经断了，就用原凭据重建一条。
     * <p>
     * <b>为什么要有预热</b>：平台在 ADB 客户端断开之后会把 SSH 断掉
     * （控制台显示「等待重连」）。下一个客户端连进来就得从头建会话
     * （TCP + 认证 ≈ 2 秒，再加平台建通道的 1~3 秒），
     * 这几秒正好压在 ADB 的握手预算上：客户端握手超时就判成 {@code offline}，
     * 之后 {@code adb connect} 只会回 {@code already connected}，设备一直离线。
     * <p>
     * 预热就是把这段开销挪到客户端不在的时候：会话先建好，
     * 下一个客户端进来时通道是热的（百来毫秒就能通）。
     * <p>
     * 会话还活着时什么都不做 —— 平台会话是同一个，重连不占额外的并发额度
     * （用的是原账号密码，平台明确允许在通道有效期内重连）。
     *
     * @return true 表示会话可用
     */
    public boolean warmUpSession() {
        Session current = session;
        if (current != null && current.isConnected()) {
            return true;
        }
        if (closed) {
            return false;
        }
        // 预热**不占着 lock**：建一条 SSH 会话要两秒上下，占着 lock 会把正好赶到的
        // 客户端一起挡住 —— 那等于把「客户端自己承担重建」换成「客户端等我们重建」，
        // 握手预算照样被吃光。锁只用来串行化「同时只建一条」和最后装会话那一步。
        synchronized (warmUpLock) {
            warmUpRunning = true;
            try {
                current = session;
                if (current != null && current.isConnected()) {
                    return true;
                }
                Session created;
                try {
                    created = createSession();
                } catch (Exception e) {
                    log.debug("ADB 本地转发[{}]预热 SSH 会话失败：{}", bindPort, e.getMessage());
                    return false;
                }
                synchronized (lock) {
                    if (closed) {
                        disconnectQuietly(created);
                        return false;
                    }
                    Session existing = session;
                    if (existing != null && existing.isConnected()) {
                        // 这期间已经有别的连接把会话建好了（客户端自己建的那条）：
                        // 把它留着，别作废 —— 作废共享会话会把正在传输的连接一起打死
                        disconnectQuietly(created);
                        return true;
                    }
                    session = created;
                    disconnectQuietly(existing);
                }
                return true;
            } finally {
                warmUpRunning = false;
            }
        }
    }

    /**
     * 断开一条 SSH 会话，失败只记日志。
     *
     * @param target 会话
     */
    private void disconnectQuietly(Session target) {
        if (target == null) {
            return;
        }
        try {
            target.disconnect();
        } catch (Exception e) {
            log.debug("断开 ADB 网关连接异常：{}", e.getMessage());
        }
    }

    /**
     * 后台预热 SSH 会话。
     * <p>
     * 平台是在客户端断开之后才断 SSH 的，断开的时刻不一定正好是客户端断开的那一刻
     * （可能要等通道关闭后平台才收尾），所以这里分几次检查：
     * 会话活着就什么都不做，死了就重建。
     * 多检查几次是为了覆盖平台收尾的那几秒延迟 ——
     * 漏掉一次就意味着下一个客户端要自己承担重建会话的两三秒。
     */
    public void warmUpAsync() {
        if (!warmUpEnabled) {
            return;
        }
        Thread thread = new Thread(() -> {
            long waited = 0;
            for (long delay : WARM_UP_DELAYS_MS) {
                try {
                    Thread.sleep(delay - waited);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                waited = delay;
                warmUpSession();
            }
        }, "cloud-adb-warmup-" + bindPort);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 监听本地端口，并启动接受连接的线程。
     *
     * @param bindHost 监听地址
     * @param bindPort 监听端口
     * @throws JSchException 监听失败时抛出
     */
    private void openListener(String bindHost, int bindPort) throws JSchException {
        if (listener != null && !listener.isClosed()) {
            return;
        }
        ServerSocket server = null;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(bindHost, bindPort));
        } catch (IOException e) {
            closeQuietly(server);
            throw new JSchException("监听本地端口[" + bindHost + ":" + bindPort + "]失败：" + hint(e), e);
        }
        listener = server;
        ServerSocket bound = server;
        Thread thread = new Thread(() -> acceptLoop(bound), "cloud-adb-forward-" + bindPort);
        thread.setDaemon(true);
        thread.start();
        acceptThread = thread;
    }

    /**
     * 建立一条 SSH 会话（调用方需持有 {@link #lock}）。
     *
     * @throws JSchException 连接失败、主机密钥校验不通过时抛出
     */
    private void openSession() throws JSchException {
        Session newSession = createSession();
        this.session = newSession;
    }

    /**
     * 连一条 SSH 会话并返回，不装到当前会话上。
     * <p>
     * 预热走这条路：建会话的两秒不能占着 {@link #lock}，
     * 否则正好赶到的客户端会被挡住 —— 那等于把「客户端自己承担重建」
     * 换成「客户端等我们重建」，握手预算照样被吃光。
     *
     * @return 连好的会话
     * @throws JSchException 连接失败、主机密钥校验不通过时抛出
     */
    private Session createSession() throws JSchException {
        JSch jsch = new JSch();
        jsch.setHostKeyRepository(new PinnedHostKeyRepository(host, hostKey));
        Session newSession = jsch.getSession(username, host, port);
        newSession.setPassword(password);
        // 只认平台钉住的主机公钥，校验不通过直接失败
        newSession.setConfig("StrictHostKeyChecking", "yes");
        // 只用密码认证，用户名本身不能完成认证
        newSession.setConfig("PreferredAuthentications", "password");
        newSession.setConfig("PubkeyAuthentication", "no");
        newSession.setDaemonThread(true);
        // keepAliveMs=0 时不启用：平台网关不回应 server-alive 全局请求时，
        // JSch 会累计「无应答」并在约 90 秒后主动断开（30s × 3），
        // 通道就会周期性地变成「等待重连」。断链由保活任务检测。
        if (keepAliveMs > 0) {
            newSession.setServerAliveInterval(keepAliveMs);
            newSession.setServerAliveCountMax(3);
        }
        newSession.connect(connectTimeoutMs);
        log.debug("ADB 网关[{}:{}]连接成功，本地转发[{}:{}] -> {}:{}",
                host, port, bindHost, bindPort, TARGET_HOST, TARGET_PORT);
        return newSession;
    }

    /**
     * 接受本地 ADB 客户端连接，每个连接单独开线程转发。
     *
     * @param server 监听端口
     */
    private void acceptLoop(ServerSocket server) {
        while (!closed && !server.isClosed()) {
            Socket client;
            try {
                client = server.accept();
            } catch (SocketException e) {
                if (!closed) {
                    log.warn("ADB 本地转发[{}]监听异常：{}", server.getLocalPort(), e.getMessage());
                }
                return;
            } catch (IOException e) {
                if (!closed) {
                    log.warn("ADB 本地转发[{}]接受连接失败：{}", server.getLocalPort(), e.getMessage());
                }
                continue;
            }
            Thread thread = new Thread(() -> forward(client), "cloud-adb-forward-client-" + server.getLocalPort());
            thread.setDaemon(true);
            thread.start();
        }
    }

    /**
     * 把一个 ADB 客户端连接转发到网关侧的 {@code adb.target:4444}。
     * <p>
     * SSH 会话已经断掉时先按需重连再转发：平台允许在通道截止前用原凭据重连，
     * 所以本地端口不用跟着 SSH 一起消失。
     *
     * @param client 本地 ADB 客户端连接
     */
    private void forward(Socket client) {
        long started = System.currentTimeMillis();
        CountingInputStream fromClient = null;
        CountingOutputStream toClient = null;
        ChannelDirectTCPIP channel = null;
        boolean opened = false;
        int concurrent = activeForwards.incrementAndGet();
        try {
            client.setTcpNoDelay(true);
            fromClient = new CountingInputStream(client.getInputStream());
            toClient = new CountingOutputStream(client.getOutputStream());
            // ChannelDirectTCPIP#connect 只把「打开通道」的请求发出去，确认要等网关；
            // 所以先等一会儿拿结果。
            channel = openChannel(client, fromClient, toClient, true);
            opened = awaitChannelOpen(channel, CHANNEL_OPEN_WAIT_MS);
            if (!opened && !client.isClosed()) {
                handleChannelOpenTimeout(channel, concurrent);
                channel = openChannel(client, fromClient, toClient, false);
                opened = awaitChannelOpen(channel, CHANNEL_OPEN_RETRY_WAIT_MS);
            }
            if (opened) {
                log.debug("ADB 本地转发[{}] SSH 通道已建立，开始向 {}:{} 转发", bindPort, TARGET_HOST, TARGET_PORT);
            } else {
                log.warn("ADB 本地转发[{}] 重试后通道仍没建立（closed={}），客户端连接会被关闭",
                        bindPort, channel.isClosed());
            }
            // 数据由 JSch 在通道与 client 的流之间搬运，这里只等任意一端结束。
            // 通道还在打开中时不要提前关客户端：交给 JSch 的连接超时兜底。
            while (!channel.isClosed() && !client.isClosed()) {
                opened |= channel.isConnected();
                Thread.sleep(200L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("ADB 本地转发[{}] 转发失败：{}", bindPort, e.toString());
        } finally {
            if (channel != null) {
                channel.disconnect();
            }
            closeQuietly(client);
            activeForwards.decrementAndGet();
            // 客户端断开后平台会把 SSH 断掉，下一个客户端再连进来就得自己承担
            // 「建 SSH 会话」的两三秒（正好压在 adb 的握手预算上，握手超时就判成 offline）。
            // 这里断开之后马上把会话预热好，等下一个客户端进来时通道是热的。
            warmUpAsync();
            long spent = System.currentTimeMillis() - started;
            if (opened) {
                // 上下行字节数是判断问题停在哪一段的直接证据：adb 已经把握手包发出来了、
                // 下行却一个字节都没有，说明卡在 SSH 通道后面的云机 adbd / 平台目标端
                log.debug("ADB 本地转发[{}] 客户端连接结束：上行 {} 字节，下行 {} 字节，持续 {} 毫秒",
                        bindPort, fromClient == null ? 0L : fromClient.count(),
                        toClient == null ? 0L : toClient.count(), spent);
            } else {
                log.debug("ADB 本地转发[{}] 客户端连接结束（通道没建立）：上行 {} 字节，持续 {} 毫秒",
                        bindPort, fromClient == null ? 0L : fromClient.count(), spent);
            }
        }
    }

    /**
     * 通道第一次没打开时的处理。
     * <p>
     * 关键点：**只断自己这一条通道，不作废共享的 SSH 会话**。
     * 这一条连接没打开，<b>不等于</b>共享的 SSH 会话坏了 —— 之前这里会作废整条会话，
     * 而会话是所有客户端共享的，作废它会把正在正常传输的连接一起打死
     * （实测一个跑了 96 秒、传了 4.5MB 的会话被另一个新连接的超时直接掐断），
     * RPA 那边就表现为 adb 一直 offline。
     * <p>
     * 只有会话本身确实断了，才作废它，好让下面那次重试按需重建。
     *
     * @param channel     没打开的通道
     * @param concurrent  当前在途的客户端连接数（只用于日志）
     */
    void handleChannelOpenTimeout(ChannelDirectTCPIP channel, int concurrent) {
        log.warn("ADB 本地转发[{}] SSH 通道 {} 毫秒内没建立（closed={}），"
                        + "只断开本条通道，不动共享的 SSH 会话（当前在途连接 {} 条）",
                bindPort, CHANNEL_OPEN_WAIT_MS, channel.isClosed(), concurrent);
        channel.disconnect();
        if (!isConnected()) {
            // 会话确实断了：作废它，让下面这次重试按需重建
            invalidateSession();
        }
    }

    /**
     * 等网关确认 SSH 通道打开。
     *
     * @param channel 转发通道
     * @param waitMs  最长等待时间（毫秒）
     * @return true 表示通道已建立
     * @throws InterruptedException 等待被中断
     */
    private boolean awaitChannelOpen(ChannelDirectTCPIP channel, long waitMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + waitMs;
        while (!channel.isConnected() && !channel.isClosed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L);
        }
        return channel.isConnected();
    }

    /**
     * 打开到 {@code adb.target:4444} 的转发通道。
     * <p>
     * SSH 会话可能在这中间被平台断掉（表现为打开通道失败），这时重建一次会话再试一次。
     *
     * @param client ADB 客户端连接
     * @param in     客户端输入流（JSch 从这里读数据发给网关）
     * @param out    客户端输出流（JSch 把网关回来的数据写到这里）
     * @param retry  是否允许重建会话后重试
     * @return 转发通道
     * @throws Exception 打开失败
     */
    private ChannelDirectTCPIP openChannel(Socket client, InputStream in, OutputStream out, boolean retry)
            throws Exception {
        Session current = ensureSession();
        try {
            return openChannel(current, client, in, out);
        } catch (Exception e) {
            if (!retry) {
                throw e;
            }
            log.info("ADB 本地转发[{}] 打开 SSH 通道失败（{}），用原会话凭据重连 SSH 后重试一次",
                    bindPort, e.getMessage());
            synchronized (lock) {
                Session stale = session;
                if (stale != null) {
                    try {
                        stale.disconnect();
                    } catch (Exception ignored) {
                        // 已经断了，忽略
                    }
                }
                session = null;
            }
            return openChannel(ensureSession(), client, in, out);
        }
    }

    /**
     * 在指定会话上打开一个 {@code direct-tcpip} 通道。
     *
     * @param current SSH 会话
     * @param client  ADB 客户端连接
     * @param in      客户端输入流
     * @param out     客户端输出流
     * @return 转发通道
     * @throws Exception 打开失败（SSH 通道打开失败或取客户端流失败）
     */
    private ChannelDirectTCPIP openChannel(Session current, Socket client, InputStream in, OutputStream out)
            throws Exception {
        Channel opened = current.openChannel("direct-tcpip");
        if (!(opened instanceof ChannelDirectTCPIP)) {
            // openChannel 内部异常时返回 null（JSch 自己吞了异常），这里补一句能定位的报错
            throw new JSchException("SSH 网关没有打开 direct-tcpip 通道");
        }
        ChannelDirectTCPIP channel = (ChannelDirectTCPIP) opened;
        // dontclose：通道打不开时要换一条通道重试，客户端的流不能跟着被 JSch 关掉；
        // 客户端 socket 由这里自己关
        channel.setInputStream(in, true);
        channel.setOutputStream(out, true);
        channel.setHost(TARGET_HOST);
        channel.setPort(TARGET_PORT);
        channel.setOrgIPAddress(client.getInetAddress() == null
                ? "127.0.0.1" : client.getInetAddress().getHostAddress());
        channel.setOrgPort(client.getPort());
        channel.connect(connectTimeoutMs);
        return channel;
    }

    /**
     * 确保 SSH 会话可用，断了就用原凭据重连。
     *
     * @return 可用的 SSH 会话
     * @throws JSchException 重连失败
     */
    private Session ensureSession() throws JSchException {
        Session current = session;
        if (current != null && current.isConnected()) {
            return current;
        }
        // 预热正在建会话时等它一下：直接自己再建一条会变成两条 SSH 连接同时建，
        // 而且客户端的握手预算本来就不够，多等这一会儿反而更快
        awaitWarmUp();
        current = session;
        if (current != null && current.isConnected()) {
            return current;
        }
        synchronized (lock) {
            current = session;
            if (current != null && current.isConnected()) {
                return current;
            }
            if (closed) {
                throw new JSchException("ADB 网关连接已关闭");
            }
            openSession();
            return session;
        }
    }

    /**
     * 等正在进行的预热结束。
     * <p>
     * 预热已经把会话建好时，客户端直接用那条热的会话，
     * 不用自己再花两秒重建 —— 客户端的握手预算经不起再来一次重建。
     */
    private void awaitWarmUp() {
        if (!warmUpRunning) {
            return;
        }
        synchronized (warmUpLock) {
            // 拿到锁说明预热已经结束（或者还没开始），这里什么都不用做
        }
    }

    /**
     * 把监听端口失败的底层原因翻译成一句能直接定位问题的提示。
     * <p>
     * 最常见的一种是 {@code EADDRNOTAVAIL}（Cannot assign requested address）：
     * macOS/BSD 的回环网卡只有 127.0.0.1，绑定 127.0.0.2 这类地址必然失败；
     * Linux 的 lo 挂着整个 127.0.0.0/8，没有这个问题。
     *
     * @param e 监听失败异常
     * @return 提示信息
     */
    private static String hint(Exception e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        Throwable cause = e.getCause();
        if (cause != null && cause.getMessage() != null) {
            message = message + " / " + cause.getMessage();
        }
        if (message.contains("Cannot assign requested address")
                || message.contains("assign requested address")
                || message.contains("EADDRNOTAVAIL")) {
            return message + "（当前系统不允许绑定 127.0.0.0/8 内的其它回环地址，"
                    + "macOS/BSD 只提供 127.0.0.1，请把后端跑在 Linux 容器上）";
        }
        return message;
    }

    /**
     * SSH 会话是否仍然可用。
     * <p>
     * 断开不代表隧道不可用：本地端口还在监听，下一个客户端连过来会自动重连 SSH。
     * 判断隧道能不能对外提供地址要用 {@link #isListening()}。
     *
     * @return true 表示 SSH 连接还在
     */
    public boolean isConnected() {
        return session != null && session.isConnected();
    }

    /**
     * 当前正在转发的客户端连接数（只用于日志与排查）。
     *
     * @return 在途连接数
     */
    public int activeForwardCount() {
        return activeForwards.get();
    }

    /**
     * 本地监听端口是否还在。
     *
     * @return true 表示端口还在监听，外部 adb 可以连进来
     */
    public boolean isListening() {
        ServerSocket current = listener;
        return current != null && !current.isClosed();
    }

    /**
     * 发一个 SSH_MSG_IGNORE 保活包。
     * <p>
     * 平台网关不回应 server-alive 全局请求，所以 JSch 的 {@code setServerAliveInterval}
     * 不能开（见 {@link #openSession} 的说明）。但空闲的 TCP 连接会被中间的 NAT / 防火墙
     * 静默回收，而 JSch 的 {@code isConnected()} 只知道自己有没有主动断，发现不了。
     * IGNORE 报文不需要对方回应，网关会正常处理，定时发一次即可保持连接活跃。
     *
     * @throws JSchException 会话不存在、已断开或写失败
     */
    public void keepAlive() throws JSchException {
        Session current = session;
        if (current == null || !current.isConnected()) {
            throw new JSchException("SSH 会话已断开");
        }
        try {
            current.sendIgnore();
        } catch (Exception e) {
            throw new JSchException("SSH 保活写失败：" + e.getMessage(), e);
        }
    }

    /**
     * 关闭本地监听与 SSH 会话。
     */
    @Override
    public void close() {
        closed = true;
        ServerSocket server = listener;
        listener = null;
        if (server != null) {
            try {
                server.close();
            } catch (IOException e) {
                log.debug("关闭 ADB 本地转发端口异常：{}", e.getMessage());
            }
        }
        Session current;
        synchronized (lock) {
            current = session;
            session = null;
        }
        if (current != null) {
            try {
                current.disconnect();
            } catch (Exception e) {
                log.warn("断开 ADB 网关连接异常：{}", e.getMessage());
            }
        }
        Thread thread = acceptThread;
        acceptThread = null;
        if (thread != null) {
            thread.interrupt();
        }
    }

    /**
     * 关闭资源，异常只记日志。
     *
     * @param closeable 要关闭的资源
     */
    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 关闭失败无影响
        }
    }

    /**
     * 只认一个固定主机公钥的仓库。
     * <p>
     * 平台在创建会话时下发 {@code gateway.hostKey}（Ed25519 公钥），这里把它作为唯一可信的
     * 主机密钥返回给 JSch，JSch 在密钥交换阶段比对不一致就判定主机密钥被篡改并中断连接。
     */
    private static final class PinnedHostKeyRepository implements HostKeyRepository {

        /**
         * 仓库标识
         */
        private static final String REPOSITORY_ID = "cloud-adb-pinned-host-key";

        /**
         * 目标主机
         */
        private final String host;

        /**
         * 钉住的主机公钥（SSH 公钥 blob 原始字节）
         */
        private final byte[] keyBlob;

        /**
         * 钉住的主机密钥对象
         */
        private final HostKey pinned;

        PinnedHostKeyRepository(String host, String hostKey) throws JSchException {
            this.host = host;
            this.keyBlob = decodeHostKey(hostKey);
            this.pinned = new HostKey(host, keyBlob);
        }

        @Override
        public String getKnownHostsRepositoryID() {
            return REPOSITORY_ID;
        }

        @Override
        public HostKey[] getHostKey(String host, String type) {
            // 类型不一致说明平台换用了另一种主机密钥算法，直接判定为不匹配
            if (StrUtil.isNotBlank(type) && !type.equals(pinned.getType())) {
                return new HostKey[0];
            }
            return new HostKey[]{pinned};
        }

        @Override
        public HostKey[] getHostKey() {
            return new HostKey[]{pinned};
        }

        @Override
        public void remove(String host, String type, byte[] key) {
            // 钉死的密钥不允许被删除
        }

        @Override
        public void remove(String host, String type) {
            // 钉死的密钥不允许被删除
        }

        @Override
        public void add(HostKey hostKey, UserInfo userInfo) {
            // 不落库，只认平台下发的这一个公钥
        }

        @Override
        public int check(String host, byte[] key) {
            // 0：一致；1：不一致（主机密钥被替换）
            return MessageDigest.isEqual(key, keyBlob) ? 0 : 1;
        }

        /**
         * 解析平台下发的主机公钥。
         * <p>
         * 格式为 {@code ssh-ed25519 AAAAC3...}，只有 base64 部分是公钥 blob。
         *
         * @param hostKey 平台下发的主机公钥
         * @return 公钥 blob 字节
         */
        private static byte[] decodeHostKey(String hostKey) {
            if (StrUtil.isBlank(hostKey)) {
                throw new IllegalArgumentException("云平台未下发 SSH 网关主机公钥，无法校验网关身份");
            }
            String value = hostKey.trim();
            int space = value.indexOf(' ');
            if (space > 0) {
                value = value.substring(space + 1).trim();
            }
            try {
                return Base64.getDecoder().decode(value);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("云平台下发的 SSH 网关主机公钥不是合法的 base64："
                        + StrUtil.sub(hostKey, 0, 32));
            }
        }
    }

    /**
     * 统计 ADB 客户端向隧道里写了多少字节。
     * <p>
     * 只为了在日志里说清楚「adb 到底有没有把数据发进隧道」：
     * 握手包发出去了、网关那边一个字节都没回，问题就在 SSH 通道后面。
     */
    private static final class CountingInputStream extends FilterInputStream {

        private final AtomicLong count = new AtomicLong();

        private CountingInputStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count.incrementAndGet();
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                count.addAndGet(read);
            }
            return read;
        }

        private long count() {
            return count.get();
        }
    }

    /**
     * 统计隧道往 ADB 客户端回了多少字节（见 {@link CountingInputStream}）。
     */
    private static final class CountingOutputStream extends FilterOutputStream {

        private final AtomicLong count = new AtomicLong();

        private CountingOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int value) throws IOException {
            out.write(value);
            count.incrementAndGet();
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            out.write(buffer, offset, length);
            count.addAndGet(length);
        }

        private long count() {
            return count.get();
        }
    }
}
