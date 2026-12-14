package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceCheckRequest;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceHit;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceMatchResponse;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @描述：内容合规词库匹配服务（第一层，确定性匹配，命中即最高风险）
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Service
public class ComplianceLexiconService {

    /**
     * 各规则域的词库版本号，启动时从词库文件读取（两域各自维护，避免后加载的域覆盖先加载的）
     */
    private final Map<String, String> domainVersions = new java.util.concurrent.ConcurrentHashMap<>(2);

    private static final String DOMAIN_DOMESTIC = "domestic";

    private static final String DOMAIN_OVERSEAS = "overseas";

    private static final String SOURCE_LEXICON = "lexicon";

    private static final String LEVEL_CRITICAL = "critical";

    private static final String CATEGORY_CONTACT = "联系方式";

    /**
     * 类别中文展示名
     */
    private static final Map<String, String> CATEGORY_NAMES = Map.of(
            "diversion", "站外导流",
            "contact", "联系方式",
            "politics", "政治敏感",
            "porn", "色情低俗",
            "weapons", "涉枪涉爆",
            "drugs", "毒品",
            "terrorism", "暴恐"
    );

    /**
     * 级别权重，用于重叠裁决
     */
    private static final Map<String, Integer> LEVEL_WEIGHTS = Map.of(
            "critical", 4,
            "high", 3,
            "medium", 2,
            "low", 1
    );

    /**
     * 句界符：保留为断点，匹配不得跨越（需求 §4.1.1 可确定性判定）
     */
    private static final String BOUNDARY_CHARS = "，。！？；：、\n\r\t";

    /**
     * 句界哨兵：写入归一化文本，阻止词条跨句拼接
     */
    private static final char BOUNDARY_SENTINEL = '\u0000';

    /**
     * 中文数字/谐音数字连续出现的最短个数：达到联系方式最短位数（QQ 5 位）才转换，
     * 避免把“一九四九年”“大陆”“散步”等普通文本改写成数字
     */
    private static final int CONTACT_DIGIT_RUN_MIN = 5;

    /**
     * 手机号：中国大陆 11 位，允许国码与短横/空格分隔
     */
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?<![0-9])(?:\\+?[0-9]{1,3}[\\s-]?)?1[3-9][0-9]{9}(?![0-9])");

    /**
     * 国际号码
     */
    private static final Pattern INTL_PHONE_PATTERN = Pattern.compile(
            "\\+(?:[0-9][\\s\\-|·.]*){7,15}[0-9]");

    /**
     * 邮箱
     */
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    /**
     * 网址
     */
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(?:https?://|www\\.)[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+");

    /**
     * QQ 号：关键字后 5~11 位数字
     */
    private static final Pattern QQ_PATTERN = Pattern.compile(
            "(?i)(?:qq|扣扣)\\s*[:：]?\\s*[1-9][0-9]{4,10}");

    /**
     * 微信号简写：v / 加v / +v 后接 5~15 位数字（如 v2224857287）
     */
    private static final Pattern WECHAT_ID_PATTERN = Pattern.compile(
            "(?i)(?<![a-z0-9])(?:加\\s*)?[vｖ]\\s*[:：+＋]?\\s*[1-9][0-9]{4,14}(?![0-9])");

    /**
     * 社交账号：平台关键字 + 账号
     */
    private static final Pattern IM_PATTERN = Pattern.compile(
            "(?i)(?:whatsapp|telegram|line|zalo|wechat|weixin|vx|wx|微信|威信|薇信|v信|加微)"
                    + "\\s*[:：]?\\s*[A-Za-z0-9_.\\-]{3,}");

    /**
     * 各规则域的前缀树
     */
    private final Map<String, TrieNode> domainTrees = new HashMap<>(2);

    /**
     * 各规则域加载的词条数量
     */
    private final Map<String, Integer> domainEntryCounts = new HashMap<>(2);

    /**
     * 启动时加载词库，加载失败只记录日志，不影响应用启动
     */
    @PostConstruct
    public void init() {
        loadDomain(DOMAIN_DOMESTIC, "compliance/domestic.json");
        loadDomain(DOMAIN_OVERSEAS, "compliance/overseas.json");
    }

    /**
     * 词库匹配
     *
     * @param req 匹配入参
     * @return 匹配结果
     */
    public ComplianceMatchResponse match(ComplianceCheckRequest req) {
        ComplianceMatchResponse response = new ComplianceMatchResponse();
        response.setHits(new ArrayList<>());

        String domain = normalizeDomain(req == null ? null : req.getDomain());
        response.setLexiconVersion(getVersion(domain));
        response.setUnavailable(isUnavailable(domain));
        if (response.isUnavailable() || req == null || StrUtil.isBlank(req.getText())) {
            return response;
        }

        String text = req.getText();
        String platform = req.getPlatform() == null ? "" : req.getPlatform().trim();
        List<ComplianceHit> hits = new ArrayList<>();

        NormalizedText normalized = normalize(text, true);
        if (!normalized.getText().isEmpty()) {
            TrieNode root = domainTrees.get(domain);
            int[] originalIndexes = normalized.getOriginalIndexes();
            for (Candidate candidate : collectCandidates(normalized.getText(), root, platform)) {
                int start = originalIndexes[candidate.getStart()];
                int end = originalIndexes[candidate.getEnd() - 1] + 1;
                hits.add(buildHit(text, start, end, candidate.getEntry()));
            }
        }

        // 格式类（联系方式）无法用前缀树覆盖，单独正则检测后与词库命中合并裁决
        hits.addAll(detectContacts(text, domain));
        response.setHits(resolveHitOverlaps(hits));
        return response;
    }

    /**
     * 指定规则域的词库是否不可用
     *
     * @param domain 规则域
     * @return true 表示未加载成功或该域无词库
     */
    public boolean isUnavailable(String domain) {
        String key = normalizeDomain(domain);
        Integer count = domainEntryCounts.get(key);
        return domainTrees.get(key) == null || count == null || count <= 0;
    }

    /**
     * 获取词库版本号
     *
     * @return 版本号
     */
    public String getVersion() {
        return getVersion(DOMAIN_DOMESTIC);
    }

    /**
     * 获取指定规则域的词库版本号
     *
     * @param domain 规则域
     * @return 版本号，未加载时返回空串
     */
    public String getVersion(String domain) {
        return domainVersions.getOrDefault(normalizeDomain(domain), "");
    }

    /**
     * 加载单个规则域的词库
     *
     * @param domain 规则域
     * @param path   资源路径
     */
    private void loadDomain(String domain, String path) {
        TrieNode root = new TrieNode();
        int count = 0;
        try (InputStream inputStream = new ClassPathResource(path).getInputStream()) {
            String json = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            JSONObject jsonRoot = JSON.parseObject(json);
            String version = jsonRoot == null ? null : jsonRoot.getString("version");
            if (StrUtil.isNotBlank(version)) {
                domainVersions.put(domain, version);
            }
            JSONArray entryArray = jsonRoot == null ? null : jsonRoot.getJSONArray("entries");
            List<LexiconEntry> entries = entryArray == null ? null : entryArray.toJavaList(LexiconEntry.class);
            if (entries != null) {
                for (LexiconEntry entry : entries) {
                    if (entry == null || StrUtil.isBlank(entry.getWord()) || Boolean.FALSE.equals(entry.getEnabled())) {
                        continue;
                    }
                    String word = normalize(entry.getWord(), true).getText();
                    if (word.isEmpty()) {
                        continue;
                    }
                    prepareEntry(entry, word);
                    insert(root, word, entry);
                    count++;
                }
            }
            domainTrees.put(domain, root);
            domainEntryCounts.put(domain, count);
            log.info("合规词库加载完成：domain={}, entries={}", domain, count);
        } catch (Exception e) {
            log.error("合规词库加载失败：domain={}, path={}", domain, path, e);
            domainTrees.put(domain, new TrieNode());
            domainEntryCounts.put(domain, 0);
        }
    }

    /**
     * 预处理词条：标记纯拉丁词（需要单词边界）、归一化排除语境
     */
    private void prepareEntry(LexiconEntry entry, String normalizedWord) {
        boolean latin = true;
        for (int i = 0; i < normalizedWord.length(); i++) {
            char c = normalizedWord.charAt(i);
            if (!isAsciiAlnum(c)) {
                latin = false;
                break;
            }
        }
        entry.setLatinWord(latin);

        List<String> excludes = entry.getExcludes();
        if (excludes == null || excludes.isEmpty()) {
            entry.setNormalizedExcludes(new ArrayList<>());
            return;
        }
        List<String> normalizedExcludes = new ArrayList<>(excludes.size());
        for (String exclude : excludes) {
            if (StrUtil.isBlank(exclude)) {
                continue;
            }
            String normalizedExclude = normalize(exclude, true).getText();
            if (!normalizedExclude.isEmpty()) {
                normalizedExcludes.add(normalizedExclude);
            }
        }
        entry.setNormalizedExcludes(normalizedExcludes);
    }

    /**
     * 将词条写入前缀树
     */
    private void insert(TrieNode root, String word, LexiconEntry entry) {
        TrieNode node = root;
        for (int i = 0; i < word.length(); i++) {
            node = node.computeChild(word.charAt(i));
        }
        node.addEntry(entry);
    }

    /**
     * 扫描归一化文本，收集所有候选命中
     */
    private List<Candidate> collectCandidates(String normalizedText, TrieNode root, String platform) {
        List<Candidate> candidates = new ArrayList<>();
        if (root == null) {
            return candidates;
        }
        int length = normalizedText.length();
        for (int start = 0; start < length; start++) {
            if (normalizedText.charAt(start) == BOUNDARY_SENTINEL) {
                continue;
            }
            TrieNode node = root;
            for (int end = start; end < length; end++) {
                char c = normalizedText.charAt(end);
                if (c == BOUNDARY_SENTINEL) {
                    break;
                }
                node = node.child(c);
                if (node == null) {
                    break;
                }
                List<LexiconEntry> entries = node.getEntries();
                if (entries == null) {
                    continue;
                }
                for (LexiconEntry entry : entries) {
                    if (!matchesPlatform(entry, platform)) {
                        continue;
                    }
                    if (entry.isLatinWord() && !atWordBoundary(normalizedText, start, end + 1)) {
                        continue;
                    }
                    if (excludedByContext(normalizedText, start, end + 1, entry)) {
                        continue;
                    }
                    candidates.add(new Candidate(start, end + 1, entry));
                }
            }
        }
        return candidates;
    }

    /**
     * 纯拉丁/数字词条要求整词命中，避免 wx 命中 wxyz
     */
    private boolean atWordBoundary(String text, int start, int end) {
        char before = start > 0 ? text.charAt(start - 1) : '\0';
        char after = end < text.length() ? text.charAt(end) : '\0';
        return !isAsciiAlnum(before) && !isAsciiAlnum(after);
    }

    /**
     * 排除语境：命中区间与排除串在归一化文本中重叠则丢弃
     */
    private boolean excludedByContext(String text, int start, int end, LexiconEntry entry) {
        List<String> excludes = entry.getNormalizedExcludes();
        if (excludes == null || excludes.isEmpty()) {
            return false;
        }
        for (String exclude : excludes) {
            int length = exclude.length();
            int from = Math.max(0, start - length + 1);
            int index = text.indexOf(exclude, from);
            while (index >= 0 && index < end) {
                if (index + length > start) {
                    return true;
                }
                index = text.indexOf(exclude, index + 1);
            }
        }
        return false;
    }

    /**
     * 联系方式格式检测（手机号、邮箱、网址、QQ、社交账号）。
     * 邮箱/网址依赖 @ . / 等字符，只能查原文；手机号/QQ/微信号/社交账号再查一遍归一化文本，
     * 这样“188 1755 8372”“188**1755@#%8372”这类用分隔符拆开的写法也能识别。
     */
    private List<ComplianceHit> detectContacts(String text, String domain) {
        List<ComplianceHit> hits = new ArrayList<>();
        collectMatched(text, PHONE_PATTERN, "手机号", domain, hits);
        collectMatched(text, INTL_PHONE_PATTERN, "国际号码", domain, hits);
        collectMatched(text, EMAIL_PATTERN, "邮箱", domain, hits);
        collectMatched(text, URL_PATTERN, "网址", domain, hits);
        // 原文再查一遍：全角冒号等字符在归一化时会变成句界哨兵
        collectMatched(text, QQ_PATTERN, "QQ号", domain, hits);
        collectMatched(text, WECHAT_ID_PATTERN, "微信号", domain, hits);
        collectMatched(text, IM_PATTERN, "社交账号", domain, hits);
        // 联系方式专用归一化：句界符也一并吞掉，识别“188#@$17！@#55%$%^8372”这类拆写
        NormalizedText contacts = normalize(text, false);
        if (!contacts.getText().isEmpty()) {
            collectMatched(text, contacts, PHONE_PATTERN, "手机号", domain, hits);
            collectMatched(text, contacts, QQ_PATTERN, "QQ号", domain, hits);
            collectMatched(text, contacts, WECHAT_ID_PATTERN, "微信号", domain, hits);
            collectMatched(text, contacts, IM_PATTERN, "社交账号", domain, hits);
        }
        return hits;
    }

    private void collectMatched(String text, Pattern pattern, String label, String domain, List<ComplianceHit> hits) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            if (matcher.end() <= matcher.start()) {
                continue;
            }
            addContactHit(text, matcher.start(), matcher.end(), label, domain, hits);
        }
    }

    /**
     * 在归一化文本上匹配，再把下标映射回原文，命中的片段会覆盖被吞掉的分隔符。
     */
    private void collectMatched(String original, NormalizedText normalized, Pattern pattern,
                                String label, String domain, List<ComplianceHit> hits) {
        Matcher matcher = pattern.matcher(normalized.getText());
        int[] originalIndexes = normalized.getOriginalIndexes();
        while (matcher.find()) {
            if (matcher.end() <= matcher.start()) {
                continue;
            }
            int start = originalIndexes[matcher.start()];
            int end = originalIndexes[matcher.end() - 1] + 1;
            addContactHit(original, start, end, label, domain, hits);
        }
    }

    private void addContactHit(String text, int start, int end, String label,
                               String domain, List<ComplianceHit> hits) {
        ComplianceHit hit = new ComplianceHit();
        hit.setStart(start);
        hit.setEnd(end);
        hit.setSnippet(text.substring(start, end));
        hit.setCategory(CATEGORY_CONTACT);
        hit.setLevel(LEVEL_CRITICAL);
        hit.setSource(SOURCE_LEXICON);
        hit.setReason("命中联系方式格式：" + label);
        hit.setBasis(contactBasis(domain));
        hits.add(hit);
    }

    private String contactBasis(String domain) {
        return DOMAIN_OVERSEAS.equals(domain)
                ? "海外平台社区规范 · 垃圾信息与站外导流（零容忍）"
                : "国内平台社区规范 · 站外导流（零容忍）";
    }

    /**
     * 重叠裁决：长词优先，同长度取级别高者，同区间去重，最终按 start 升序
     */
    private List<ComplianceHit> resolveHitOverlaps(List<ComplianceHit> hits) {
        Comparator<ComplianceHit> comparator = Comparator
                .comparingInt((ComplianceHit hit) -> hit.getEnd() - hit.getStart()).reversed()
                .thenComparing(Comparator.comparingInt(
                        (ComplianceHit hit) -> levelWeight(hit.getLevel())).reversed())
                .thenComparingInt(ComplianceHit::getStart);
        hits.sort(comparator);

        List<ComplianceHit> kept = new ArrayList<>();
        for (ComplianceHit hit : hits) {
            boolean overlapped = false;
            for (ComplianceHit selected : kept) {
                if (hit.getStart() < selected.getEnd() && selected.getStart() < hit.getEnd()) {
                    overlapped = true;
                    break;
                }
            }
            if (!overlapped) {
                kept.add(hit);
            }
        }
        kept.sort(Comparator.comparingInt(ComplianceHit::getStart));
        return kept;
    }

    /**
     * 构建词库命中项
     */
    private ComplianceHit buildHit(String text, int start, int end, LexiconEntry entry) {
        String categoryName = CATEGORY_NAMES.getOrDefault(entry.getCategory(), "其他违规");
        ComplianceHit hit = new ComplianceHit();
        hit.setStart(start);
        hit.setEnd(end);
        hit.setSnippet(text.substring(start, end));
        hit.setCategory(categoryName);
        hit.setLevel(StrUtil.blankToDefault(entry.getLevel(), LEVEL_CRITICAL));
        hit.setSource(SOURCE_LEXICON);
        hit.setReason("命中词库「" + entry.getWord() + "」（" + categoryName + "）");
        hit.setBasis(entry.getBasis());
        hit.setReplacement(StrUtil.isBlank(entry.getReplacement()) ? null : entry.getReplacement());
        return hit;
    }

    /**
     * 词条平台匹配：词条未配置平台表示通用
     */
    private boolean matchesPlatform(LexiconEntry entry, String platform) {
        if (StrUtil.isBlank(entry.getPlatform())) {
            return true;
        }
        return StrUtil.isNotBlank(platform) && entry.getPlatform().trim().equalsIgnoreCase(platform);
    }

    private int levelWeight(String level) {
        return LEVEL_WEIGHTS.getOrDefault(level, 0);
    }

    private boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z');
    }

    /**
     * 规则域归一化：非 overseas 一律按 domestic 处理
     */
    private String normalizeDomain(String domain) {
        return DOMAIN_OVERSEAS.equalsIgnoreCase(domain == null ? "" : domain.trim())
                ? DOMAIN_OVERSEAS : DOMAIN_DOMESTIC;
    }

    /**
     * 文本归一化并维护「归一化后下标 -> 原文下标」映射，用于防绕过与原文高亮。
     * 句界符保留为哨兵，匹配不得跨越，避免跨句拼出词条。
     */
    private NormalizedText normalize(String text, boolean preserveBoundary) {
        StringBuilder builder = new StringBuilder(text.length());
        int[] indexes = new int[text.length()];
        int size = 0;
        for (int i = 0; i < text.length(); i++) {
            char original = text.charAt(i);
            // 1. 丢弃零宽/方向控制符
            if (isInvisible(original)) {
                continue;
            }
            // 2. 句界符：关键词匹配保留断点防止跨句拼接；联系方式检测可吞掉以识别拆写号码
            if (preserveBoundary && isBoundary(original)) {
                builder.append(BOUNDARY_SENTINEL);
                indexes[size++] = i;
                continue;
            }
            // 3. 全角转半角
            char c = original;
            if (c >= '\uFF01' && c <= '\uFF5E') {
                c = (char) (c - 0xFEE0);
            } else if (c == '\u3000') {
                c = ' ';
            }
            // 4. 按码点判断是否保留：代理对（生僻字 / emoji）需整体处理
            boolean supplementary = Character.isHighSurrogate(c)
                    && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1));
            int codePoint = supplementary ? Character.toCodePoint(c, text.charAt(i + 1)) : c;
            if (!isMatchCodePoint(codePoint)) {
                if (supplementary) {
                    i++;
                }
                continue;
            }
            // 5. 补充平面字母（如 CJK 扩展 B 区生僻字）整对保留，emoji 等符号仍按填充符丢弃
            if (supplementary) {
                builder.append(c);
                builder.append(text.charAt(i + 1));
                indexes[size++] = i;
                indexes[size++] = i + 1;
                i++;
            } else {
                builder.append(Character.toLowerCase(c));
                indexes[size++] = i;
            }
        }
        if (!preserveBoundary) {
            // 联系方式专用：把中文数字/谐音数字还原成阿拉伯数字（1:1 替换，不影响下标映射）
            convertContactDigitRuns(builder);
        }
        return new NormalizedText(builder.toString(), Arrays.copyOf(indexes, size));
    }

    /**
     * 将连续的中文数字/谐音数字还原为阿拉伯数字。
     * 只转换包含至少 {@link #CONTACT_DIGIT_RUN_MIN} 个中文数字字符的连续段：
     * 普通语句中的单个数词不会被改写，也不会把紧邻合法号码的中文数字并入号码。
     */
    private void convertContactDigitRuns(StringBuilder text) {
        int length = text.length();
        int start = 0;
        while (start < length) {
            if (!isContactDigitChar(text.charAt(start))) {
                start++;
                continue;
            }
            int end = start;
            int mappedCount = 0;
            while (end < length && isContactDigitChar(text.charAt(end))) {
                if (contactDigit(text.charAt(end)) != 0) {
                    mappedCount++;
                }
                end++;
            }
            if (mappedCount >= CONTACT_DIGIT_RUN_MIN) {
                for (int i = start; i < end; i++) {
                    char digit = contactDigit(text.charAt(i));
                    if (digit != 0) {
                        text.setCharAt(i, digit);
                    }
                }
            }
            start = end;
        }
    }

    private boolean isContactDigitChar(char c) {
        return (c >= '0' && c <= '9') || contactDigit(c) != 0;
    }

    /**
     * 中文数字与常见谐音/黑话数字映射，未收录返回 0
     */
    private char contactDigit(char c) {
        return switch (c) {
            case '洞', '零', '〇' -> '0';
            case '幺', '一', '壹' -> '1';
            case '二', '两', '贰' -> '2';
            case '三', '叁', '散' -> '3';
            case '四', '肆' -> '4';
            case '五', '伍' -> '5';
            case '六', '陆' -> '6';
            case '七', '柒', '拐' -> '7';
            case '八', '捌' -> '8';
            case '九', '玖' -> '9';
            default -> 0;
        };
    }

    private boolean isBoundary(char c) {
        return BOUNDARY_CHARS.indexOf(c) >= 0;
    }

    private boolean isInvisible(char c) {
        return c == '\u200B' || c == '\u200C' || c == '\u200D'
                || c == '\u200E' || c == '\u200F' || c == '\uFEFF';
    }

    /**
     * 是否参与匹配的码点：字母、数字与组合附加符号保留，其余标点/特殊符号/空白均作为填充字符丢弃
     */
    private boolean isMatchCodePoint(int codePoint) {
        if (Character.isLetterOrDigit(codePoint)) {
            return true;
        }
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    /**
     * 词条结构
     */
    @Data
    public static class LexiconEntry {

        private String word;

        private String category;

        private String domain;

        private String level;

        private String basis;

        private Boolean enabled;

        private String platform;

        private String replacement;

        private String source;

        private String updatedAt;

        /**
         * 排除语境：命中区间与其重叠时丢弃该候选
         */
        private List<String> excludes;

        /**
         * 是否为纯拉丁/数字词条（需要整词边界）
         */
        private boolean latinWord;

        /**
         * 归一化后的排除语境
         */
        private List<String> normalizedExcludes;
    }

    /**
     * 归一化文本及下标映射
     */
    private static class NormalizedText {

        private final String text;

        private final int[] originalIndexes;

        private NormalizedText(String text, int[] originalIndexes) {
            this.text = text;
            this.originalIndexes = originalIndexes;
        }

        private String getText() {
            return text;
        }

        private int[] getOriginalIndexes() {
            return originalIndexes;
        }
    }

    /**
     * 前缀树节点
     */
    private static class TrieNode {

        private Map<Character, TrieNode> children;

        private List<LexiconEntry> entries;

        private TrieNode child(char c) {
            return children == null ? null : children.get(c);
        }

        private TrieNode computeChild(char c) {
            if (children == null) {
                children = new HashMap<>(4);
            }
            return children.computeIfAbsent(c, key -> new TrieNode());
        }

        private void addEntry(LexiconEntry entry) {
            if (entries == null) {
                entries = new ArrayList<>(1);
            }
            entries.add(entry);
        }

        private List<LexiconEntry> getEntries() {
            return entries;
        }
    }

    /**
     * 候选命中（归一化下标区间）
     */
    private static class Candidate {

        private final int start;

        private final int end;

        private final LexiconEntry entry;

        private Candidate(int start, int end, LexiconEntry entry) {
            this.start = start;
            this.end = end;
            this.entry = entry;
        }

        private int getStart() {
            return start;
        }

        private int getEnd() {
            return end;
        }

        private LexiconEntry getEntry() {
            return entry;
        }
    }
}
