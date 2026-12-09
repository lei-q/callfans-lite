package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * 安装包「历史 / 常用 App」库（Lite 本地）。
 * 社会版把安装包放在 MinIO、常用列表存在 MySQL；Lite 没有这些服务，直接放在
 * {@code ~/.callfans/lite/apk/}：每个安装包一个文件，元数据写在 index.json。
 * 上传过的安装包记进历史，用户可以设为常用、随时重装或删除（只删本地文件，不动设备上已装的 App）。
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteApkLibrary {
    private static final Log log = LogFactory.getLog(LiteApkLibrary.class);

    /** 安装包元数据；appIcon 是前端解析 APK 得到的 data URL（不超过 ICON_MAX 字符）。 */
    public static class Apk {
        public String id;
        public String fileName;
        public String appName;
        public String packageName;
        public String versionName;
        public String sha256;
        public long size;
        public long uploadedAt;
        public long lastUsedAt;
        public int installCount;
        public boolean often;
        public String appIcon;
    }

    static final int ICON_MAX = 100_000;
    private static final int NAME_MAX = 120;
    private static final String ICON_PREFIX = "data:image/";

    private final Path dir;
    private final ObjectMapper json;
    private final Object lock = new Object();

    public LiteApkLibrary(ObjectMapper json, @Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.dir = Paths.get(home, "lite", "apk");
        this.json = json;
    }

    private Path indexPath() { return dir.resolve("index.json"); }

    // ------------------------------------------------------------------ 元数据

    /** 前端传来的名称/版本等：去掉控制字符、限长；空串视为没有。 */
    static String meta(String s, int max) {
        if (s == null) return "";
        String v = s.replaceAll("\\p{Cntrl}", " ").trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    /** 只接受前端 canvas / app-info-parser 生成的 png、jpeg、webp data URL，且不能太大。 */
    static String icon(String dataUrl) {
        if (dataUrl == null) return "";
        String v = dataUrl.trim();
        if (!v.startsWith(ICON_PREFIX) || v.length() > ICON_MAX) return "";
        int comma = v.indexOf(',');
        if (comma < 0 || !v.substring(0, comma).endsWith(";base64")) return "";
        String mime = v.substring(ICON_PREFIX.length(), comma - ";base64".length());
        return switch (mime) {
            case "png", "jpeg", "jpg", "webp" -> v;
            default -> "";
        };
    }

    private List<Apk> load() {
        try {
            if (!Files.isRegularFile(indexPath())) return new ArrayList<>();
            Apk[] arr = json.readValue(indexPath().toFile(), Apk[].class);
            List<Apk> list = new ArrayList<>(Arrays.asList(arr));
            list.removeIf(a -> a == null || a.id == null || !Files.isRegularFile(dir.resolve(a.id + ".apk")));
            return list;
        } catch (IOException e) {
            log.warn("安装包索引读取失败，按空列表处理：" + e.getMessage());
            return new ArrayList<>();
        }
    }

    private void saveIndex(List<Apk> list) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("index.json.tmp");
            json.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), list);
            Files.move(tmp, indexPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new IllegalStateException("安装包索引写入失败：" + e.getMessage(), e);
        }
    }

    static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ 对外

    /** 历史（全部）+ 常用（often=true），都按最近使用时间倒序。 */
    public List<Apk> list() {
        synchronized (lock) {
            List<Apk> all = load();
            all.sort(Comparator.comparingLong((Apk a) -> Math.max(a.lastUsedAt, a.uploadedAt)).reversed());
            return all;
        }
    }

    public List<Apk> often() {
        return list().stream().filter(a -> a.often).toList();
    }

    public Path file(String id) {
        synchronized (lock) {
            Apk a = find(id);
            if (a == null) throw new LiteDeviceToolsService.BadRequest("安装包不存在或已删除");
            return dir.resolve(a.id + ".apk");
        }
    }

    /**
     * 存一个安装包进历史（同一个文件按 sha256 去重，只更新名称/图标等元数据）。
     * 返回落库后的条目；调用方负责安装和 {@link #used(String)}。
     */
    public Apk save(Path src, String fileName, String appName, String packageName, String versionName, String appIcon) {
        synchronized (lock) {
            List<Apk> all = load();
            String sha;
            try {
                sha = sha256(src);
            } catch (IOException e) {
                throw new LiteDeviceToolsService.BadRequest("读取安装包失败：" + e.getMessage());
            }
            String name = LiteApkLibrary.meta(fileName, NAME_MAX);
            Apk exist = all.stream().filter(a -> Objects.equals(a.sha256, sha)).findFirst().orElse(null);
            if (exist != null) {
                applyMeta(exist, name, appName, packageName, versionName, appIcon);
                if (!Files.isRegularFile(dir.resolve(exist.id + ".apk"))) copy(src, dir.resolve(exist.id + ".apk"));
                saveIndex(all);
                return exist;
            }
            Apk a = new Apk();
            a.id = newId();
            a.sha256 = sha;
            a.size = sizeOf(src);
            a.uploadedAt = Instant.now().toEpochMilli();
            a.lastUsedAt = a.uploadedAt;
            applyMeta(a, name, appName, packageName, versionName, appIcon);
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                throw new IllegalStateException("创建设备安装包目录失败：" + e.getMessage(), e);
            }
            copy(src, dir.resolve(a.id + ".apk"));
            all.add(0, a);
            saveIndex(all);
            log.info("安装包已存入历史：" + a.id + " " + a.appName + "（" + a.size + " 字节）");
            return a;
        }
    }

    private static void applyMeta(Apk a, String fileName, String appName, String packageName, String versionName, String appIcon) {
        String n = meta(appName, NAME_MAX);
        a.appName = n.isEmpty() ? fileName.replaceAll("(?i)\\.apk$", "") : n;
        a.fileName = fileName;
        String pkg = meta(packageName, NAME_MAX);
        if (!pkg.isEmpty() && LiteDeviceToolsService.PKG.matcher(pkg).matches()) a.packageName = pkg;
        else if (a.packageName == null) a.packageName = "";
        String ver = meta(versionName, 60);
        if (!ver.isEmpty()) a.versionName = ver;
        else if (a.versionName == null) a.versionName = "";
        String icon = icon(appIcon);
        if (!icon.isEmpty()) a.appIcon = icon;
        else if (a.appIcon == null) a.appIcon = "";
    }

    private static void copy(Path src, Path dst) {
        try {
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("保存安装包失败：" + e.getMessage(), e);
        }
    }

    private static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    /** 记录一次「安装/使用」。 */
    public void used(String id) {
        synchronized (lock) {
            List<Apk> all = load();
            Apk a = all.stream().filter(x -> x.id.equals(id)).findFirst().orElse(null);
            if (a == null) return;
            a.lastUsedAt = Instant.now().toEpochMilli();
            a.installCount++;
            saveIndex(all);
        }
    }

    public void setOften(String id, boolean often) {
        synchronized (lock) {
            List<Apk> all = load();
            Apk a = all.stream().filter(x -> x.id.equals(id)).findFirst().orElse(null);
            if (a == null) throw new LiteDeviceToolsService.BadRequest("安装包不存在或已删除");
            a.often = often;
            saveIndex(all);
        }
    }

    public void delete(String id) {
        synchronized (lock) {
            List<Apk> all = load();
            Apk a = all.stream().filter(x -> x.id.equals(id)).findFirst().orElse(null);
            if (a == null) return;
            all.remove(a);
            saveIndex(all);
            try {
                Files.deleteIfExists(dir.resolve(a.id + ".apk"));
            } catch (IOException e) {
                log.warn("删除安装包文件失败：" + e.getMessage());
            }
        }
    }

    private Apk find(String id) {
        return load().stream().filter(a -> Objects.equals(a.id, id)).findFirst().orElse(null);
    }

    private static String newId() {
        return Integer.toString((int) (System.currentTimeMillis() / 1000), 36)
                + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}