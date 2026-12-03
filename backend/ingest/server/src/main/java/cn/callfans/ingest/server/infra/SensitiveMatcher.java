package cn.callfans.ingest.server.infra;

import cn.hutool.core.util.StrUtil;
import cn.hutool.dfa.WordTree;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 敏感词 DFA 检测器（infrastructure）
 * 使用 Hutool {@link WordTree} 做 AC 自动机多模式匹配。
 *
 * <p>关键词来源：技术设计 §3.4 硬编码词表 + 可扩展的 {@link #addKeywords(String...)} 接口；
 * 线上应从配置中心/数据库加载，这里提供一个合理默认集。</p>
 */
@Slf4j
@Component
public class SensitiveMatcher {

    /** 技术设计 §3.4 默认敏感词表 */
    private static final List<String> DEFAULT_KEYWORDS = Collections.unmodifiableList(Arrays.asList(
            "验证码", "校验码", "短信码",
            "银行卡", "卡号", "信用卡",
            "密码", "登录密码", "支付密码",
            "password", "passwd",
            "otp", "two-factor", "2fa",
            "身份证号", "身份证",
            "支付金额", "转账"
    ));

    private final WordTree wordTree = new WordTree();

    @PostConstruct
    public void init() {
        for (String kw : DEFAULT_KEYWORDS) {
            wordTree.addWord(kw);
        }
        log.info("[SensitiveMatcher] 初始化完成，默认关键词数量={}", DEFAULT_KEYWORDS.size());
    }

    /** 外部（如 ConfigService 定时刷新）调用以热更新词典 */
    public void addKeywords(String... keywords) {
        if (keywords != null) {
            for (String kw : keywords) {
                if (StrUtil.isNotBlank(kw)) {
                    wordTree.addWord(kw.trim());
                }
            }
        }
    }

    /**
     * 扫描文本，返回命中的敏感词列表（去重、按首次出现位置排序）。
     * 无命中返回空列表，永远不返回 null。
     */
    public List<String> findHits(String text) {
        if (StrUtil.isBlank(text)) {
            return Collections.emptyList();
        }
        List<String> hits = wordTree.matchAll(text, -1, false, false);
        if (hits == null) {
            return Collections.emptyList();
        }
        return new ArrayList<>(hits);
    }

    /** 便捷判断：是否命中任意敏感词 */
    public boolean hasSensitive(String text) {
        return !findHits(text).isEmpty();
    }

    /**
     * 扫描多个字段的合并敏感词命中（用于事件 title/text/bigText/messages 的联合检测）
     */
    public List<String> findHitsInFields(String... fields) {
        List<String> all = new ArrayList<>();
        for (String f : fields) {
            if (StrUtil.isNotBlank(f)) {
                all.addAll(findHits(f));
            }
        }
        return new ArrayList<>(new java.util.LinkedHashSet<>(all));
    }
}
