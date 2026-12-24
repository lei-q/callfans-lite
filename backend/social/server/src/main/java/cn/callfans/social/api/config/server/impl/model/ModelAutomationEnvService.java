package cn.callfans.social.api.config.server.impl.model;

import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.server.forest.PlatformConfigClient;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.dtflys.forest.http.ForestResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 将平台 model-automation.json 配置转换为 RPA 任务临时环境变量。
 * <p>
 * 环境变量约定：
 * <ul>
 *     <li>MODEL_AUTOMATION_CONFIG：整份配置 JSON</li>
 *     <li>MODEL_AUTOMATION_KEYS：所有配置项原始 key（逗号分隔）</li>
 *     <li>MODEL_AUTOMATION_{KEY}_NAME / _MODEL_NAME / _BASE_URL / _API_KEY</li>
 *     <li>MODEL_AUTOMATION_{KEY}_{自定义字段键}：customFields 展开</li>
 * </ul>
 */
@Slf4j
@Service
public class ModelAutomationEnvService {

    private static final int PLATFORM_SUCCESS_CODE = 100000;
    private static final String ENV_PREFIX = "MODEL_AUTOMATION_";
    private static final String ENV_CONFIG = ENV_PREFIX + "CONFIG";
    private static final String ENV_KEYS = ENV_PREFIX + "KEYS";

    @Resource
    private PlatformConfigClient platformConfigClient;

    /**
     * 为发往 RPA 的任务填充临时环境变量；获取失败时忽略，不影响任务下发。
     */
    public void applyTo(RunJobBody body) {
        if (body == null) {
            return;
        }
        Map<String, String> modelEnv = buildEnv();
        if (modelEnv.isEmpty()) {
            return;
        }
        Map<String, String> env = body.getEnv();
        if (env == null) {
            env = new LinkedHashMap<>();
            body.setEnv(env);
        }
        env.putIfAbsent(ENV_CONFIG, modelEnv.get(ENV_CONFIG));
        env.putIfAbsent(ENV_KEYS, modelEnv.get(ENV_KEYS));
        Map<String, String> existing = env;
        modelEnv.forEach((key, value) -> {
            if (!ENV_CONFIG.equals(key) && !ENV_KEYS.equals(key)) {
                existing.putIfAbsent(key, value);
            }
        });
    }

    /**
     * 调用平台配置中心获取自动化模型配置并转换为环境变量映射。
     */
    public Map<String, String> buildEnv() {
        Map<String, String> env = new LinkedHashMap<>();
        JSONArray items;
        try {
            ForestResponse<String> response = platformConfigClient.getModelAutomationConfig();
            if (response == null) {
                log.warn("获取平台自动化模型配置失败：无响应");
                return env;
            }
            if (!response.isSuccess()) {
                log.warn("获取平台自动化模型配置失败, status={}", response.getStatusCode());
                return env;
            }
            String content = response.getContent();
            if (StrUtil.isBlank(content)) {
                log.warn("获取平台自动化模型配置失败：返回为空");
                return env;
            }
            JSONObject json = JSONUtil.parseObj(content);
            if (!Objects.equals(json.getInt("code"), PLATFORM_SUCCESS_CODE)) {
                log.warn("获取平台自动化模型配置失败, code={}, msg={}",
                        json.getInt("code"), json.getStr("msg"));
                return env;
            }
            items = json.getJSONArray("data");
        } catch (Exception e) {
            log.warn("获取平台自动化模型配置异常，本次不注入临时环境变量: {}", e.getMessage());
            return env;
        }
        if (items == null) {
            return env;
        }

        env.put(ENV_CONFIG, items.toString());
        Set<String> keys = new LinkedHashSet<>();
        Set<String> usedPrefixes = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (item == null) {
                continue;
            }
            String rawKey = StrUtil.trimToEmpty(item.getStr("key"));
            if (StrUtil.isNotBlank(rawKey)) {
                keys.add(rawKey);
            }
            String token = normalizeToken(rawKey);
            if (token.isEmpty()) {
                token = "ITEM_" + i;
            }
            String prefix = ENV_PREFIX + token;
            String uniquePrefix = prefix;
            int seq = 2;
            while (!usedPrefixes.add(uniquePrefix)) {
                uniquePrefix = prefix + "_" + seq++;
            }
            if (!uniquePrefix.equals(prefix)) {
                log.warn("自动化模型配置 key 规范化后冲突, key={}, 使用前缀={}", rawKey, uniquePrefix);
            }
            put(env, uniquePrefix + "_NAME", item.getStr("name"));
            put(env, uniquePrefix + "_MODEL_NAME", item.getStr("modelName"));
            put(env, uniquePrefix + "_BASE_URL", item.getStr("providerBaseUrl"));
            put(env, uniquePrefix + "_API_KEY", item.getStr("providerApiKey"));

            JSONArray customFields = item.getJSONArray("customFields");
            if (customFields == null) {
                continue;
            }
            for (int j = 0; j < customFields.size(); j++) {
                JSONObject field = customFields.getJSONObject(j);
                if (field == null) {
                    continue;
                }
                String fieldToken = normalizeToken(field.getStr("fieldKey"));
                if (fieldToken.isEmpty()) {
                    continue;
                }
                String envName = uniquePrefix + "_" + fieldToken;
                if (env.containsKey(envName)) {
                    log.warn("自动化模型配置自定义字段环境变量名冲突，已忽略, env={}", envName);
                    continue;
                }
                put(env, envName, field.getStr("fieldValue"));
            }
        }
        env.put(ENV_KEYS, String.join(",", keys));
        if (log.isDebugEnabled()) {
            log.debug("已生成 RPA 自动化模型环境变量 {} 个, keys={}", env.size(), keys);
        }
        return env;
    }

    private void put(Map<String, String> env, String key, String value) {
        env.put(key, value == null ? "" : value);
    }

    /**
     * 按 POSIX 环境变量命名规则规范化：大写、非字母数字转下划线、去除首尾下划线、数字开头补下划线。
     */
    static String normalizeToken(String raw) {
        if (StrUtil.isBlank(raw)) {
            return "";
        }
        String token = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
        token = token.replaceAll("^_+|_+$", "");
        if (token.isEmpty()) {
            return "";
        }
        if (Character.isDigit(token.charAt(0))) {
            token = "_" + token;
        }
        return token;
    }
}
