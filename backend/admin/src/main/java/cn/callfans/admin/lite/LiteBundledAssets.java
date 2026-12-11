package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * 把随安装包提供的资源释放到数据目录：
 * <ul>
 *   <li>应用图标：{@code classpath:lite/applogo/*} → {@code <home>/storage/social-media/}（已存在则不覆盖；V21 迁移把应用的 logo_path 指向这些文件）；</li>
 *   <li>应用功能图标：{@code classpath:lite/functionlogo/fn-*.png} → 同一目录（V26 迁移按功能类别把 logo_path 指过去）；</li>
 *   <li>自动化脚本：{@code classpath:lite/scripts/by-id/<脚本id>.py} → {@code <home>/runtime/scripts/by-id/}
 *       （一个脚本一个文件，文件名就是 rpa_process 的 id；内容不同才覆盖，随版本更新）。
 *       旧的按平台/名称分目录的脚本库（{@code <home>/runtime/scripts/script/}）已作废，启动时清掉；
 *       该目录正是 {@link LiteScriptRunner} 在未配置 callfans.lite.script.home 时的脚本来源。</li>
 * </ul>
 * 释放失败只记日志，不影响启动。
 */
@Component
@Order(10)
public class LiteBundledAssets implements ApplicationRunner {
    private static final Log log = LogFactory.getLog(LiteBundledAssets.class);
    private static final String LOGO_ROOT = "classpath*:lite/applogo/";
    private static final String FUNCTION_LOGO_ROOT = "classpath*:lite/functionlogo/";
    private static final String SCRIPT_ROOT = "classpath*:lite/scripts/by-id/";
    private static final String SCRIPT_MARK = "lite/scripts/by-id/";

    private final Path home;

    public LiteBundledAssets(@Value("${callfans.home:}") String home) { this.home = home == null || home.isBlank() ? null : Path.of(home).toAbsolutePath().normalize(); }

    @Override
    public void run(ApplicationArguments args) {
        if (home == null) return;                      // 非 Lite 运行（没有数据目录）
        try { logos(); } catch (Exception e) { log.warn("释放应用图标失败：" + e.getMessage()); }
        try { scripts(); } catch (Exception e) { log.warn("释放自动化脚本失败：" + e.getMessage()); }
    }

    private void logos() throws IOException {
        Path dir = home.resolve("storage/social-media");
        Files.createDirectories(dir);
        int apps = copyLogos(LOGO_ROOT, dir);
        int functions = copyLogos(FUNCTION_LOGO_ROOT, dir);
        if (apps > 0) log.info("已释放应用图标 " + apps + " 个 → " + dir);
        if (functions > 0) log.info("已释放应用功能图标 " + functions + " 个 → " + dir);
    }

    /** 把 classpath 下的 png 图标释放到数据目录；同名文件已存在时不覆盖（用户上传的图标优先） */
    private int copyLogos(String root, Path dir) throws IOException {
        int n = 0;
        for (Resource r : new PathMatchingResourcePatternResolver().getResources(root + "*.png")) {
            String name = r.getFilename();
            if (name == null) continue;
            Path f = dir.resolve(name);
            if (Files.exists(f)) continue;
            try (InputStream in = r.getInputStream()) { Files.copy(in, f); n++; }
        }
        return n;
    }

    private void scripts() throws IOException {
        Path root = home.resolve("runtime/scripts/by-id").normalize();
        Files.createDirectories(root);
        cleanupLegacy(home.resolve("runtime/scripts/script"));
        int n = 0;
        for (Resource r : new PathMatchingResourcePatternResolver().getResources(SCRIPT_ROOT + "**/*.py")) {
            String url = r.getURL().toString();
            int i = url.lastIndexOf(SCRIPT_MARK);
            if (i < 0) continue;
            Path f = root.resolve(url.substring(i + SCRIPT_MARK.length())).normalize();
            if (!f.startsWith(root)) continue;            // 防路径穿越
            byte[] bytes;
            try (InputStream in = r.getInputStream()) { bytes = in.readAllBytes(); }
            if (Files.isRegularFile(f) && Arrays.equals(Files.readAllBytes(f), bytes)) continue;
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.write(tmp, bytes);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            n++;
        }
        if (n > 0) log.info("已释放/更新自动化脚本 " + n + " 个 → " + root);
    }

    /** 删除旧版释放出来的「按脚本名分目录」脚本库；失败不影响启动 */
    private void cleanupLegacy(Path dir) {
        Path legacy = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(legacy)) return;
        try (var walk = Files.walk(legacy)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
            log.info("已清理旧脚本库：" + legacy);
        } catch (IOException e) { log.warn("清理旧脚本库失败（" + legacy + "）：" + e.getMessage()); }
    }
}
