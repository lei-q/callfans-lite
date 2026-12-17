package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * AI 机器人的模型配置：{@code <callfans.home>/config/ai-models.json}（权限 0600）。
 * 里面有各模型的 API key，所以：不进安装包、不进默认配置、不回显、日志里不出现取值。写法同 CloudConfigStore。
 */
public class AiModelStore {
    private static final ObjectMapper JSON = new ObjectMapper();

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Model {
        public String id;
        public String name;
        /** 目前只支持 openai（OpenAI 兼容接口） */
        public String provider = "openai";
        public String baseUrl;
        public String model;
        public String apiKey;
        /** 语音识别模型名（可选，如 whisper-1；接口需支持 /audio/transcriptions） */
        public String sttModel;
        /** 备注 */
        public String remark;
        /** 官网链接（仅用于界面跳转） */
        public String website;
        /**
         * 用平台登录令牌代替固定 API Key（企业版方案 A）：网关开了 JWT 认证后，
         * Lite 每次请求前用当前账号的 access token 现取现用，用户不需要配置 key。
         */
        public boolean platformAuth;

        public boolean hasKey() { return apiKey != null && !apiKey.isBlank(); }
        public Model copy() {
            Model m = new Model();
            m.id = id; m.name = name; m.provider = provider; m.baseUrl = baseUrl; m.model = model; m.apiKey = apiKey; m.sttModel = sttModel; m.remark = remark; m.website = website; m.platformAuth = platformAuth;
            return m;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Config {
        public String activeId;
        /** 语音输入用哪个模型的接口（空 = 当前模型，需要它填了 sttModel） */
        public String voiceId;
        public List<Model> models = new ArrayList<>();

        public Model find(String id) {
            if (id == null) return null;
            return models.stream().filter(m -> id.equals(m.id)).findFirst().orElse(null);
        }
        public Model active() { return find(activeId); }
    }

    public enum State { MISSING, OK, INSECURE, CORRUPT }

    public record Loaded(State state, Config config) { }

    private final Path file;

    public AiModelStore(Path home) { this.file = home.resolve("config").resolve("ai-models.json"); }

    public Path file() { return file; }

    private static boolean posix() { return java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix"); }

    public synchronized Loaded load() {
        if (!Files.exists(file)) return new Loaded(State.MISSING, new Config());
        try {
            if (posix()) {
                Set<PosixFilePermission> p = Files.getPosixFilePermissions(file);
                if (p.stream().anyMatch(x -> x.name().startsWith("GROUP") || x.name().startsWith("OTHERS")))
                    return new Loaded(State.INSECURE, new Config());
            }
            Config c = JSON.readValue(Files.readAllBytes(file), Config.class);
            if (c.models == null) c.models = new ArrayList<>();
            return new Loaded(State.OK, c);
        } catch (IOException | RuntimeException e) {
            return new Loaded(State.CORRUPT, new Config());
        }
    }

    /** 先写临时文件（0600）再原子替换。 */
    public synchronized void save(Config c) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling("ai-models." + ProcessHandle.current().pid() + ".tmp");
        if (posix()) {
            Files.deleteIfExists(tmp);
            Files.createFile(tmp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        }
        Files.write(tmp, JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(c));
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
