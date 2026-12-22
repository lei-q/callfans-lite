package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * 平台能力底图的构建与持久化：读取随包菜单目录 menus.json、用户手册章节，与自动扫描的平台操作目录一起生成 {@link PlatformMap}，
 * 并把快照（含内容哈希）写入 {@code ~/.callfans/ai-skills/platform-map.json}，供自动学习比较平台功能是否更新。
 */
@Component
public class PlatformMapService {
    private static final Logger log = LoggerFactory.getLogger(PlatformMapService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PlatformOperationCatalog catalog;
    private final Path home;
    private volatile String menusJson;
    private volatile List<String> manualOutline;

    @Autowired
    public PlatformMapService(PlatformOperationCatalog catalog, Environment env) {
        this(catalog, Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans")));
    }

    public PlatformMapService(PlatformOperationCatalog catalog, Path home) {
        this.catalog = catalog;
        this.home = home;
    }

    public PlatformMap build() {
        return PlatformMap.build(catalog, menusJson(), manualOutline(), AiSkillStore.nowText());
    }

    public Path mapFile() {
        return home == null ? null : home.resolve("ai-skills").resolve("platform-map.json");
    }

    /** 读取上次保存的平台快照（不存在/损坏返回 null）。 */
    public JsonNode readStored() {
        Path f = mapFile();
        if (f == null || !Files.isRegularFile(f)) return null;
        try {
            return JSON.readTree(Files.readString(f, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    public void save(PlatformMap map) {
        Path f = mapFile();
        if (f == null || map == null) return;
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(map.toJson()), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("保存平台能力底图失败：{}", e.getClass().getSimpleName());
        }
    }

    /** 快照元信息（给技能管理页显示）。 */
    public Map<String, Object> storedMeta() {
        Map<String, Object> out = new LinkedHashMap<>();
        JsonNode stored = readStored();
        if (stored != null) {
            out.put("hash", stored.path("hash").asText(""));
            out.put("builtAt", stored.path("builtAt").asText(""));
            out.put("operationCount", stored.path("operationCount").asInt(0));
            out.put("menuCount", stored.path("menuCount").asInt(0));
            out.put("exists", true);
        } else {
            PlatformMap current = build();
            out.put("hash", current.hash());
            out.put("builtAt", "");
            out.put("operationCount", current.operationCount());
            out.put("menuCount", current.menus().size());
            out.put("exists", false);
        }
        return out;
    }

    public Map<String, Object> search(String query, int limit) {
        return build().search(query, limit);
    }

    private String menusJson() {
        String m = menusJson;
        if (m != null) return m;
        try (InputStream in = PlatformMapService.class.getResourceAsStream("/lite/menus.json")) {
            m = in == null ? "[]" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            m = "[]";
        }
        menusJson = m;
        return m;
    }

    private List<String> manualOutline() {
        List<String> o = manualOutline;
        if (o != null) return o;
        try {
            String html = DocSearch.loadManual(List.of());
            if (html != null) o = List.copyOf(new DocSearch(List.of(), html).outline());
        } catch (Exception ignored) { }
        if (o == null) o = List.of();
        manualOutline = o;
        return o;
    }
}
