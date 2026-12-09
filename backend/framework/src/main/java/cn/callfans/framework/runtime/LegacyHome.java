package cn.callfans.framework.runtime;

import java.io.IOException;
import java.nio.file.*;

/**
 * 数据目录从 {@code ~/CallFans} 改为 {@code ~/.callfans}。桌面外壳启动时已经迁过；这里管「直接运行 jar」的情况
 * （开发/服务器），规则与 desktop/home-dir.js 一致：新目录不存在、旧目录是真实目录 → 整体改名，并在原位置留符号链接；
 * 失败就继续用旧目录，绝不丢数据。只在没有显式指定 callfans.home / CALLFANS_HOME 时调用。
 */
public final class LegacyHome {
    private LegacyHome() { }

    /** @return 实际应使用的数据目录 */
    public static Path resolve(Path userHome) {
        Path next = userHome.resolve(".callfans"), legacy = userHome.resolve("CallFans");
        if (Files.exists(next)) return next;
        if (!Files.isDirectory(legacy, LinkOption.NOFOLLOW_LINKS)) return next;
        try {
            Files.move(legacy, next, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            return legacy;
        }
        try {
            if (!System.getProperty("os.name", "").toLowerCase().contains("win")) Files.createSymbolicLink(legacy, next);
        } catch (IOException | RuntimeException ignored) {
            // 留不下符号链接不影响使用
        }
        return next;
    }
}
