package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.social.api.config.api.dto.workstation.NamedOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.NetworkOptionVO;
import cn.callfans.social.api.config.api.dto.workstation.ViewPresetVO;
import cn.callfans.social.api.config.api.entities.AccountTag;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.repository.AccountTagRepository;
import cn.callfans.social.api.config.api.repository.ApplicationManagementRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import cn.callfans.social.api.config.api.service.workstation.IWorkstationFilterService;
import com.alibaba.fastjson2.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 筛选字典服务实现。
 *
 * @author lja
 * @since 2026-08-27
 */
@Slf4j
@Service
@DS(DB.SMA)
public class WorkstationFilterServiceImpl implements IWorkstationFilterService {

    @Resource
    private ApplicationManagementRepository applicationManagementRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private AccountTagRepository accountTagRepository;

    @Resource
    private IArmNodesService armNodesService;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 矩阵总览"保留视图"(筛选预设)缓存 key 前缀:
     * 按用户分 key {@code matrix:view:preset:{userId}},
     * 每次保存时 SET 一次该用户自己的 list(追加在尾部,不删已有数据)。
     */
    private static final String MATRIX_VIEW_PRESET_KEY_PREFIX = "matrix:view:preset:";

    /** 默认视图名称(用户未指定 name 时使用) */
    private static final String DEFAULT_VIEW_NAME = "default";

//    @Override
//    public List<AppOptionVO> listApps(String keyword) {
//        LambdaQueryWrapper<ApplicationManagement> q = Wrappers.<ApplicationManagement>lambdaQuery()
//                .eq(ApplicationManagement::getDeleted, 0)
//                .eq(ApplicationManagement::getApplicationStatus, 0)
//                .orderByAsc(ApplicationManagement::getOrderNum)
//                .orderByAsc(ApplicationManagement::getId)
//                .last("LIMIT 200");
//        if (keyword != null && !keyword.isBlank()) {
//            String kw = "%" + keyword + "%";
//            q.and(w -> w.like(ApplicationManagement::getApplicationName, kw)
//                    .or().like(ApplicationManagement::getProgramName, kw));
//        }
//        List<ApplicationManagement> rows = applicationManagementRepository.list(q);
//        if (rows.isEmpty()) return Collections.emptyList();
//
//        List<AppOptionVO> result = new ArrayList<>(rows.size());
//        for (ApplicationManagement a : rows) {
//            AppOptionVO vo = new AppOptionVO();
//            vo.setId(a.getId() == null ? null : a.getId().toString());
//            vo.setName(a.getApplicationName());
//            String icon = a.getLogoPath() == null ? "" : a.getLogoPath();
//            vo.setIcon(icon);
//            vo.setProgramName(a.getProgramName());
//            vo.setPackageName(a.getPackageName());
//            vo.setAppArea(a.getAppArea());
//            vo.setStatus(a.getApplicationStatus());
//            result.add(vo);
//        }
//        return result;
//    }

    @Override
    public List<NetworkOptionVO> listNetworks(String keyword) {
        LambdaQueryWrapper<MobileNetwork> q = Wrappers.<MobileNetwork>lambdaQuery()
                .eq(MobileNetwork::getDeleted, 0);
        if (keyword != null && !keyword.isBlank()) {
            q.like(MobileNetwork::getArea, "%" + keyword + "%");
        }
        List<MobileNetwork> all = mobileNetworkRepository.list(q);
        if (all.isEmpty()) return Collections.emptyList();

        Map<String, NetworkOptionVO> grouped = new LinkedHashMap<>();
        for (MobileNetwork n : all) {
            String key = (n.getArea() == null ? "" : n.getArea())
                    + "|" + (n.getNetworkStatus() == null ? "" : n.getNetworkStatus().name());
            NetworkOptionVO vo = grouped.computeIfAbsent(key, k -> {
                NetworkOptionVO x = new NetworkOptionVO();
                x.setRegion(n.getArea());
                x.setCountryCode("");
                x.setStatus(n.getNetworkStatus() == null ? "" : n.getNetworkStatus().name());
                x.setProxyCount(0);
                return x;
            });
            vo.setProxyCount(vo.getProxyCount() + 1);
        }
        List<NetworkOptionVO> result = new ArrayList<>(grouped.values());
        result.sort((a, b) -> Long.compare(b.getProxyCount(), a.getProxyCount()));
        if (result.size() > 200) result = result.subList(0, 200);
        return result;
    }

    @Override
    public Map<String, String> saveViewPreset(Long userId, ViewPresetVO view) {
        if (userId == null) {
            return null;
        }
        ViewPresetVO v = (view == null) ? new ViewPresetVO() : view;
        v.setUserId(userId);
        if (v.getQuery() == null) {
            v.setQuery(new OverviewQueryDTO());
        }

        // 优先保留前端传入的 name(用户给视图起的名字);只有在前端没传 name
        // 时,才用 query 里"按 id 存"的筛选项翻译出中文名兜底,
        // 避免 Redis 里长期沉淀"账号标签:12"这种对用户不可读的 id 字面量。
        String incomingName = v.getName();
        if (incomingName == null || incomingName.isBlank()) {
            String rewritten = buildHumanReadableName(v.getQuery());
            v.setName(rewritten != null && !rewritten.isBlank() ? rewritten : resolveName(null));
        } else {
            v.setName(incomingName);
        }

        // 为该视图分配唯一 id(UUID);前端传入的 id 保留(允许幂等覆盖同一 id),
        // 但仍需保证非空(用于后续按 id 删除)。
        if (v.getId() == null || v.getId().isBlank()) {
            v.setId(UUID.randomUUID().toString());
        }

        String key = key(userId);
        List<ViewPresetVO> all = loadUserPresets(key);
        // 等效视图(name + query 业务筛选项一致)先剔除,保证 Redis 里只有一份,新条目追加在末尾。
        all = dedupByNameAndQuery(all, presetKey(v));
        // 兜底:同一 id 已存在时,先剔除旧条目,避免 list 里出现重复 id。
        final String newId = v.getId();
        all.removeIf(x -> newId.equals(x.getId()));
        all.add(v);
        persistUserPresets(key, all);
        // 把新视图的 id + 最终落库的 name 一起回给调用方,
        // 前端可基于此直接展示"已保存为:xxx"而无需再调 list 接口。
        Map<String, String> result = new LinkedHashMap<>(2);
        result.put("id", newId);
        result.put("name", v.getName());
        return result;
    }

    @Override
    public List<ViewPresetVO> listViewPresets(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        String redisKey = key(userId);
        List<ViewPresetVO> raw = loadUserPresets(redisKey);
        // 第一步:清理"前端可见 name 重复但 query 真值不同"的历史脏数据。
        // 旧版去重只按 name,导致 Redis 里存在同名多 query 的脏条目;
        // 合并策略:按 name 分桶,每桶只留最后一次出现的条目(列表尾部 = 最新一次保存)。
        List<ViewPresetVO> merged = dedupByVisibleNameKeepLatest(raw);
        // 第二步:按 (name + query 业务指纹) 再做一次去重,兜底并发 / 脏数据。
        List<ViewPresetVO> result = dedupByNameAndQuery(merged, null);
        // 若发生过合并,立即写回 Redis,下次 listViewPresets 直接读干净数据。
        if (merged.size() != raw.size() || result.size() != merged.size()) {
            persistUserPresets(redisKey, result);
        }
        // 懒重写 name:历史脏数据里残留 "账号标签:12" 这类按 id 字面量存的 name,
        // 这里用同一套 buildHumanReadableName 反查并就地刷新;只有当原 name 看起来
        // 像脏名(由旧版本按 ID 拼接出的 "<前缀>:<id>" 形式)时,才覆盖。
        // 用户在保存接口传入的真名(如"我的高优视图")不在脏名白名单内,
        // 一律保留 — 这正是 saveViewPreset 的契约。
        boolean nameDirty = false;
        for (ViewPresetVO v : result) {
            String rewritten = buildHumanReadableName(v.getQuery());
            if (rewritten == null || rewritten.isBlank()) {
                continue;
            }
            String currentName = resolveName(v.getName());
            if (rewritten.equals(currentName)) {
                continue;
            }
            if (!looksLikeDirtyIdLiteral(currentName)) {
                continue;
            }
            v.setName(rewritten);
            nameDirty = true;
        }
        if (nameDirty) {
            persistUserPresets(redisKey, result);
        }
        // 把"按 ID 存"的筛选项反查名称,回显给前端(空集合不查 DB)。
        enrichPresetDisplayNames(result);
        return result;
    }

    @Override
    public int deleteViewPreset(Long userId, String id) {
        if (userId == null || id == null || id.isBlank()) {
            return 0;
        }
        String key = key(userId);
        List<ViewPresetVO> all = loadUserPresets(key);
        List<ViewPresetVO> kept = new ArrayList<>(all.size());
        int removed = 0;
        for (ViewPresetVO v : all) {
            if (id.equals(v.getId())) {
                removed++;
            } else {
                kept.add(v);
            }
        }
        if (removed > 0) {
            persistUserPresets(key, kept);
        }
        return removed;
    }

    /**
     * 拼接某用户的 Redis key。
     */
    private String key(Long userId) {
        return MATRIX_VIEW_PRESET_KEY_PREFIX + userId;
    }

    /**
     * 解析 name:空 / null 都按默认值 {@code "default"} 处理。
     */
    private String resolveName(String name) {
        return (name == null || name.isBlank()) ? DEFAULT_VIEW_NAME : name;
    }

    /**
     * 加载某用户的所有视图(从 Redis 反序列化)。
     */
    private List<ViewPresetVO> loadUserPresets(String key) {
        Object cached = redisTemplate.opsForValue().get(key);
        if (cached == null) {
            return new ArrayList<>();
        }
        List<ViewPresetVO> list = JSON.parseArray(cached.toString(), ViewPresetVO.class);
        return list == null ? new ArrayList<>() : list;
    }

    /**
     * 持久化某用户的所有视图。
     */
    private void persistUserPresets(String key, List<ViewPresetVO> all) {
        redisTemplate.opsForValue().set(key, JSON.toJSONString(all));
    }

    /**
     * 按 (name + query 业务筛选项指纹) 去重,保留最后一次出现的(列表尾部 = 最新)。
     * <p>name 相同但 query 不同的视为不同视图;name 不同但 query 相同的视为重复。
     * <p>{@code excludeKey} 非空时,等于该 key 的条目统一先清掉(供 saveViewPreset 用来
     * 模拟"覆盖等效视图"的语义),等于 null 时仅做去重不预剔除。
     * <p>列表顺序 = 入参顺序(去掉中间多余条目后)。
     */
    private List<ViewPresetVO> dedupByNameAndQuery(List<ViewPresetVO> source, String excludeKey) {
        if (source == null || source.isEmpty()) return source == null ? new ArrayList<>() : source;
        // 用 LinkedHashMap 保留下标映射,后写覆盖前写;最后按首次出现顺序遍历回收。
        Map<String, Integer> lastIdx = new LinkedHashMap<>();
        for (int i = 0; i < source.size(); i++) {
            lastIdx.put(presetKey(source.get(i)), i);
        }
        List<ViewPresetVO> result = new ArrayList<>(lastIdx.size());
        for (int i = 0; i < source.size(); i++) {
            ViewPresetVO v = source.get(i);
            String k = presetKey(v);
            if (excludeKey != null && excludeKey.equals(k)) continue;
            if (lastIdx.get(k) != i) continue; // 跳过被覆盖的旧条目
            result.add(v);
        }
        return result;
    }

    /**
     * 单条预设的去重 key:{@code name|<query 业务指纹>},其中 query 为 null 时指纹按空串算。
     */
    private String presetKey(ViewPresetVO v) {
        return presetKey(v.getName(), v.getQuery());
    }

    private String presetKey(String name, OverviewQueryDTO query) {
        String fp = query == null ? "" : query.fingerprint();
        return resolveName(name) + "|" + fp;
    }

    /**
     * 按"前端可见的 name 字符串"分组去重,保留最后一次出现的(列表尾部 = 最新保存)。
     * <p>用于清理历史脏数据:旧版本只按 name 去重,导致 Redis 里出现
     * 同 name 但 query 字段真值不同的多份预设;
     * 合并时保留最新一条(用户最后保存的内容),写入 Redis 后由 dedupByNameAndQuery 兜底。
     */
    private List<ViewPresetVO> dedupByVisibleNameKeepLatest(List<ViewPresetVO> source) {
        if (source == null || source.isEmpty()) return source == null ? new ArrayList<>() : source;
        // LinkedHashMap 顺序保留 = 入参顺序;后写覆盖前写 → 每 name 仅保留最后一次出现。
        Map<String, Integer> lastIdx = new LinkedHashMap<>();
        for (int i = 0; i < source.size(); i++) {
            lastIdx.put(resolveName(source.get(i).getName()), i);
        }
        List<ViewPresetVO> result = new ArrayList<>(lastIdx.size());
        for (int i = 0; i < source.size(); i++) {
            ViewPresetVO v = source.get(i);
            if (lastIdx.get(resolveName(v.getName())) == i) {
                result.add(v);
            }
        }
        return result;
    }

    // ============================================================
    // id → name 反查与 name 重写
    // ============================================================

    /**
     * 给一组视图预设补"按 ID 存"的筛选项的名称:
     * <ul>
     *   <li>chipId(已废弃单值) + chipNodeIds(多值) → chipOptions(mobile_arm_node.node_name)</li>
     *   <li>appId → appOptions(social_application_management.application_name)</li>
     *   <li>suiteIds → suiteOptions(social_mobile_suite.suite_name)</li>
     *   <li>accountTags → tagOptions(social_account_tag.tag_name)</li>
     * </ul>
     * 每个字段的 ID 集合做合并去重后单次 in 查询,避免 N+1;查不到的 id 不伪造空串,name 留空。
     */
    private void enrichPresetDisplayNames(List<ViewPresetVO> presets) {
        if (presets == null || presets.isEmpty()) return;

        // chipId(单值,已废弃) + chipNodeIds(多值)合并收集
        Set<Long> chipIdSet = new HashSet<>();
        for (ViewPresetVO v : presets) {
            OverviewQueryDTO q = v.getQuery();
            if (q == null) continue;
            if (q.getChipId() != null && !q.getChipId().isBlank()) {
                Long id = parseLongSafe(q.getChipId());
                if (id != null) chipIdSet.add(id);
            }
            if (q.getChipNodeIds() != null) {
                for (String nid : q.getChipNodeIds()) {
                    Long id = parseLongSafe(nid);
                    if (id != null) chipIdSet.add(id);
                }
            }
        }
        Map<Long, String> chipNameById = chipIdSet.isEmpty() ? Collections.emptyMap()
                : armNodesService.listByIds(chipIdSet).stream()
                .filter(n -> n.getId() != null && n.getNodeName() != null)
                .collect(Collectors.toMap(n -> n.getId(), n -> n.getNodeName(), (a, b) -> a));

        // appId(单值,按 application_name 精确匹配)
        Set<String> appIdSet = new HashSet<>();
        for (ViewPresetVO v : presets) {
            OverviewQueryDTO q = v.getQuery();
            if (q != null && q.getAppId() != null && !q.getAppId().isBlank()) {
                appIdSet.add(q.getAppId().trim());
            }
        }
        Map<String, ApplicationManagement> appByName = appIdSet.isEmpty() ? Collections.emptyMap()
                : applicationManagementRepository.list(
                        Wrappers.<ApplicationManagement>lambdaQuery()
                                .in(ApplicationManagement::getApplicationName, appIdSet)
                ).stream().collect(Collectors.toMap(
                        a -> a.getApplicationName() == null ? "" : a.getApplicationName(),
                        a -> a, (x, y) -> x));

        // suiteIds(多值)
        Set<Long> suiteIdSet = new HashSet<>();
        for (ViewPresetVO v : presets) {
            OverviewQueryDTO q = v.getQuery();
            if (q != null && q.getSuiteIds() != null) {
                for (String sid : q.getSuiteIds()) {
                    Long id = parseLongSafe(sid);
                    if (id != null) suiteIdSet.add(id);
                }
            }
        }
        Map<Long, String> suiteNameById = suiteIdSet.isEmpty() ? Collections.emptyMap()
                : mobileSuiteRepository.list(
                        Wrappers.lambdaQuery(MobileSuite.class)
                                .in(MobileSuite::getId, suiteIdSet)
                ).stream()
                .filter(s -> s.getId() != null && s.getSuiteName() != null)
                .collect(Collectors.toMap(s -> s.getId(), s -> s.getSuiteName(), (a, b) -> a));

        // accountTags(多值)
        Set<Long> tagIdSet = new HashSet<>();
        for (ViewPresetVO v : presets) {
            OverviewQueryDTO q = v.getQuery();
            if (q != null && q.getAccountTags() != null) {
                for (String tid : q.getAccountTags()) {
                    Long id = parseLongSafe(tid);
                    if (id != null) tagIdSet.add(id);
                }
            }
        }
        Map<Long, String> tagNameById = tagIdSet.isEmpty() ? Collections.emptyMap()
                : accountTagRepository.list(
                        Wrappers.lambdaQuery(AccountTag.class)
                                .in(AccountTag::getId, tagIdSet)
                ).stream()
                .filter(t -> t.getId() != null && t.getTagName() != null)
                .collect(Collectors.toMap(t -> t.getId(), t -> t.getTagName(), (a, b) -> a));

        for (ViewPresetVO v : presets) {
            OverviewQueryDTO q = v.getQuery();
            v.setChipOptions(buildChipOptions(q, chipNameById));
            v.setAppOptions(buildAppOptions(q, appByName));
            v.setSuiteOptions(buildIdListOptions(q == null ? null : q.getSuiteIds(), suiteNameById));
            v.setTagOptions(buildIdListOptions(q == null ? null : q.getAccountTags(), tagNameById));
        }
    }

    /**
     * 把单个视图预设的 query 翻译成人类可读 name:
     * <ul>
     *   <li>chipId(1) / chipNodeIds=[1,2] → {@code "节点:<n1>,<n2>"}</li>
     *   <li>appId("TikTok") → {@code "App:TikTok"}</li>
     *   <li>suiteIds=[1,2] → {@code "分组:<n1>,<n2>"}</li>
     *   <li>accountTags=[12] → {@code "账号标签:<n>"}</li>
     *   <li>同时多个 → 用 {@code " | "} 连接</li>
     * </ul>
     * 查不到的 id 仍保留原 id 字面量,避免出现空段;
     * 4 类都没命中时返回 null(让调用方走默认值 / 原 name 兜底)。
     */
    private String buildHumanReadableName(OverviewQueryDTO q) {
        if (q == null) return null;

        // 一次拉齐所需的 id→name 映射
        Set<Long> chipIds = new HashSet<>();
        Set<Long> suiteIds = new HashSet<>();
        Set<Long> tagIds = new HashSet<>();
        // chipId(单值,已废弃) + chipNodeIds(多值)合并
        if (q.getChipId() != null && !q.getChipId().isBlank()) {
            Long id = parseLongSafe(q.getChipId());
            if (id != null) chipIds.add(id);
        }
        if (q.getChipNodeIds() != null) {
            for (String nid : q.getChipNodeIds()) {
                Long id = parseLongSafe(nid);
                if (id != null) chipIds.add(id);
            }
        }
        if (q.getSuiteIds() != null) {
            for (String s : q.getSuiteIds()) {
                Long id = parseLongSafe(s);
                if (id != null) suiteIds.add(id);
            }
        }
        if (q.getAccountTags() != null) {
            for (String t : q.getAccountTags()) {
                Long id = parseLongSafe(t);
                if (id != null) tagIds.add(id);
            }
        }
        Map<Long, String> chipNameById = chipIds.isEmpty() ? Collections.emptyMap()
                : armNodesService.listByIds(chipIds).stream()
                .filter(n -> n.getId() != null && n.getNodeName() != null)
                .collect(Collectors.toMap(n -> n.getId(), n -> n.getNodeName(), (a, b) -> a));
        Map<Long, String> suiteNameById = suiteIds.isEmpty() ? Collections.emptyMap()
                : mobileSuiteRepository.list(
                        Wrappers.lambdaQuery(MobileSuite.class).in(MobileSuite::getId, suiteIds))
                .stream()
                .filter(s -> s.getId() != null && s.getSuiteName() != null)
                .collect(Collectors.toMap(s -> s.getId(), s -> s.getSuiteName(), (a, b) -> a));
        Map<Long, String> tagNameById = tagIds.isEmpty() ? Collections.emptyMap()
                : accountTagRepository.list(
                        Wrappers.lambdaQuery(AccountTag.class).in(AccountTag::getId, tagIds))
                .stream()
                .filter(t -> t.getId() != null && t.getTagName() != null)
                .collect(Collectors.toMap(t -> t.getId(), t -> t.getTagName(), (a, b) -> a));

        List<String> segments = new ArrayList<>(4);

        // chipId(单值) + chipNodeIds(多值)合并展示
        if (!chipIds.isEmpty()) {
            segments.add("节点:" + joinChipNames(chipIds, chipNameById));
        }
        // appId(按 application_name 精确查一次即可)
        if (q.getAppId() != null && !q.getAppId().isBlank()) {
            String appKey = q.getAppId().trim();
            String appName = appKey;
            try {
                List<ApplicationManagement> apps = applicationManagementRepository.list(
                        Wrappers.<ApplicationManagement>lambdaQuery()
                                .eq(ApplicationManagement::getApplicationName, appKey));
                if (!apps.isEmpty() && apps.get(0).getApplicationName() != null) {
                    appName = apps.get(0).getApplicationName();
                }
            } catch (Exception ignore) {
                // 查不到就保留原 appKey
            }
            segments.add("App:" + appName);
        }
        // suiteIds
        if (q.getSuiteIds() != null && !q.getSuiteIds().isEmpty()) {
            segments.add("分组:" + joinNames(q.getSuiteIds(), suiteNameById));
        }
        // accountTags
        if (q.getAccountTags() != null && !q.getAccountTags().isEmpty()) {
            segments.add("账号标签:" + joinNames(q.getAccountTags(), tagNameById));
        }

        if (segments.isEmpty()) return null;
        return String.join(" | ", segments);
    }

    /**
     * 把 List&lt;String&gt; id 列表翻译成 "name1,name2" 形式;查不到的 id 保留原 id 字面量。
     */
    /**
     * 判断一个 name 是不是旧版按 id 字面量拼出来的脏名。
     * <p>匹配规则:整段(允许多段以 {@code " | "} 连接)均由 {@code "<前缀>:<id>"} 组成,
     * 其中前缀取自 {@link #buildHumanReadableName} 输出的四类(节点/App/分组/账号标签),
     * {@code id} 段是纯数字 — 这种由"按 ID 存"反查失败的旧脏数据才允许被翻译结果覆盖;
     * 用户在保存接口传入的真名(如"我的高优视图")不会命中,原样保留。
     */
    private static boolean looksLikeDirtyIdLiteral(String name) {
        if (name == null || name.isBlank()) return false;
        // resolveName 已经把 null/blank 替换成 "default",这里再额外拦一道。
        if ("default".equals(name)) return false;
        String[] segments = name.split("\\s*\\|\\s*");
        if (segments.length == 0) return false;
        for (String seg : segments) {
            int colon = seg.indexOf(':');
            if (colon <= 0 || colon == seg.length() - 1) return false;
            String prefix = seg.substring(0, colon);
            String idPart = seg.substring(colon + 1).trim();
            if (!isKnownDirtyPrefix(prefix)) return false;
            // id 段允许内部再以逗号细分(joinNames 出来的 "name1,name2"),逐项都得是数字。
            for (String one : idPart.split(",")) {
                String t = one.trim();
                if (t.isEmpty()) return false;
                if (!t.matches("\\d+")) return false;
            }
        }
        return true;
    }

    private static boolean isKnownDirtyPrefix(String prefix) {
        return "节点".equals(prefix)
                || "App".equals(prefix)
                || "分组".equals(prefix)
                || "账号标签".equals(prefix);
    }

    /**
     * 把 List<String> id 列表翻译成 "name1,name2" 形式;查不到的 id 保留原 id 字面量。
     */
    private String joinNames(List<String> rawIds, Map<Long, String> nameById) {
        List<String> parts = new ArrayList<>(rawIds.size());
        for (String sid : rawIds) {
            Long id = parseLongSafe(sid);
            String name = (id == null) ? null : nameById.get(id);
            parts.add(name != null ? name : sid);
        }
        return String.join(",", parts);
    }

    /**
     * chip 专用 join:入参已是 Long 集合(由 chipId + chipNodeIds 合并去重而来),
     * 输出 "name1,name2" 形式,查不到的 id 保留原 id 字面量。
     */
    private String joinChipNames(Set<Long> ids, Map<Long, String> nameById) {
        List<String> parts = new ArrayList<>(ids.size());
        for (Long id : ids) {
            String name = nameById.get(id);
            parts.add(name != null ? name : String.valueOf(id));
        }
        return String.join(",", parts);
    }

    /**
     * 节点选项列表:合并 chipId(已废弃单值)+ chipNodeIds(多值)产出 List<NamedOptionVO>。
     * 全部为空时返 null。查不到 name 时 name 留空,不伪造空串。
     */
    private List<NamedOptionVO> buildChipOptions(OverviewQueryDTO q, Map<Long, String> nameById) {
        if (q == null) return null;
        Set<Long> ids = new LinkedHashSet<>();
        if (q.getChipId() != null && !q.getChipId().isBlank()) {
            Long id = parseLongSafe(q.getChipId());
            if (id != null) ids.add(id);
        }
        if (q.getChipNodeIds() != null) {
            for (String nid : q.getChipNodeIds()) {
                Long id = parseLongSafe(nid);
                if (id != null) ids.add(id);
            }
        }
        if (ids.isEmpty()) return null;
        List<NamedOptionVO> list = new ArrayList<>(ids.size());
        for (Long id : ids) {
            list.add(new NamedOptionVO().setId(String.valueOf(id)).setName(nameById.get(id)));
        }
        return list;
    }

    private List<NamedOptionVO> buildAppOptions(OverviewQueryDTO q, Map<String, ApplicationManagement> appByName) {
        if (q == null || q.getAppId() == null || q.getAppId().isBlank()) return null;
        String key = q.getAppId().trim();
        ApplicationManagement a = appByName.get(key);
        List<NamedOptionVO> list = new ArrayList<>(1);
        list.add(new NamedOptionVO().setId(key).setName(a == null ? null : a.getApplicationName()));
        return list;
    }

    /**
     * 把 List&lt;String&gt; id + id→name 映射装配成 NamedOptionVO 列表,
     * 保留入参顺序,跳过非法 id;若入参为空返回 null(不写空数组,前端 Jackson 不出现)。
     */
    private List<NamedOptionVO> buildIdListOptions(List<String> rawIds, Map<Long, String> nameById) {
        if (rawIds == null || rawIds.isEmpty()) return null;
        List<NamedOptionVO> list = new ArrayList<>(rawIds.size());
        for (String sid : rawIds) {
            Long id = parseLongSafe(sid);
            if (id == null) continue;
            list.add(new NamedOptionVO().setId(String.valueOf(id)).setName(nameById.get(id)));
        }
        return list.isEmpty() ? null : list;
    }

    private static Long parseLongSafe(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }
}