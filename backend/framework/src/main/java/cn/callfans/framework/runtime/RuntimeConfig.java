package cn.callfans.framework.runtime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 高性能模式运行时配置（{@code ~/.callfans/config/runtime.json}，schemaVersion=1）。
 * 只是数据结构，不含任何逻辑；凭据字段（password / secretKey / adminPassword / accessToken）只存在于该 0600 文件里。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RuntimeConfig {
    public static final int SCHEMA_VERSION = 1;
    public static final String SECRET_MASK = "******";

    public int schemaVersion = SCHEMA_VERSION;
    public Cache cache = new Cache();
    public Job job = new Job();
    public Storage storage = new Storage();
    public Db db = new Db();
    /** 最近一次「应用」的时间（ISO-8601） */
    public String switchedAt;
    /** 最近一次「应用」时实际生效的配置（即当前运行的配置）；用于下次应用时生成 previous。 */
    public RuntimeConfig lastApplied;
    /** 上一份可回退的完整配置快照（启动失败自动还原、手动「还原」时使用）。 */
    public RuntimeConfig previous;

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Cache {
        /** local | redis */
        public String mode = "local";
        public String host;
        public Integer port = 6379;
        public Integer database = 2;
        public String password;
        public Boolean ssl = false;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Job {
        /** local | xxl */
        public String mode = "local";
        public String adminAddresses;
        public String adminUser;
        public String adminPassword;
        public String accessToken;
        public String executorIp;
        public Integer executorPort = 9997;
        public Integer groupId;
        public String appname;
        /** 切换到 XXL-JOB 时的提示（本机动态任务不会被带到调度中心）；mode=local 时为空 */
        public String warning;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Storage {
        /** 目前只允许 local（待实施：需迁移向导） */
        public String mode = "local";
        public String endpoint;
        public String accessKey;
        public String secretKey;
        public String bucketPrefix;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Db {
        /** 目前只允许 sqlite（待实施：需迁移向导） */
        public String mode = "sqlite";
        public String host;
        public Integer port = 3306;
        public String username;
        public String password;
        public Map<String, String> dbNames = defaultDbNames();

        public static Map<String, String> defaultDbNames() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("standard", "callfans-standard");
            m.put("gateway", "gy_gateway");
            m.put("rx", "callfans_rx");
            return m;
        }
    }
}
