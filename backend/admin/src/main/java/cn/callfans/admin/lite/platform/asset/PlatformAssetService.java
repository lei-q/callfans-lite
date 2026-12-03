package cn.callfans.admin.lite.platform.asset;

import cn.callfans.admin.mobile.controller.admin.operator.OperatorController;
import cn.callfans.admin.mobile.controller.device.MobileDeviceController;
import cn.callfans.admin.social.controller.admin.account.AccountController;
import cn.callfans.admin.social.controller.admin.account.user.UserAccountController;
import cn.callfans.admin.social.controller.admin.allocation.UserNetworkController;
import cn.callfans.admin.social.controller.admin.application.ApplicationManagementController;
import cn.callfans.admin.social.controller.admin.dict.DictAdminController;
import cn.callfans.admin.social.controller.admin.network.MobileNetworkController;
import cn.callfans.admin.social.controller.admin.suite.AccountSuiteController;
import cn.callfans.admin.social.controller.admin.suite.MobileSuiteController;
import cn.callfans.admin.social.controller.admin.suite.ProxySuiteController;
import cn.callfans.admin.social.controller.admin.upload.UploadRecordsController;
import cn.callfans.admin.social.controller.device.MobileController;
import cn.callfans.commons.core.domain.AjaxResult;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.text.Collator;
import java.util.*;

/**
 * Platform「关联配置 / 账号池 / 代理池 / 容器池」在 Lite 本机的实现。
 * <p>
 * platform 里这些接口是「通过 Forest 远程调用 social / mobile / sso，再叠加自己的关联表」；Lite 里账号、代理、设备、分组都在本机库，
 * 所以这里直接调用本机已有的 social / mobile 控制器（同进程，沿用它们的业务规则与数据范围），再把返回体整理成 platform 前端期望的字段。
 * platform 自己的关联关系（账号-设备、代理-设备）在本机就是 social_account.device_id 与 social_mobile_network_association，不需要额外的表；
 * 只有「设备置顶」需要一张小表（platform_top_device，V11）。
 */
@Service
public class PlatformAssetService {
    private static final Logger log = LoggerFactory.getLogger(PlatformAssetService.class);
    /** social 约定的成功码 */
    private static final int OK = 200;
    private static final String UNSUPPORTED = "Lite 本机不支持该操作（依赖真机或远程云服务）";

    private final ObjectMapper om;
    private final JdbcTemplate jdbc;
    private final AccountController account;
    private final MobileNetworkController network;
    private final MobileController socialDevice;
    private final MobileDeviceController mobileDevice;
    private final MobileSuiteController deviceSuite;
    private final AccountSuiteController accountSuite;
    private final ProxySuiteController proxySuite;
    private final UserAccountController userAccount;
    private final UserNetworkController userNetwork;
    private final ApplicationManagementController applications;
    private final DictAdminController dict;
    private final OperatorController operators;
    private final UploadRecordsController uploadRecords;

    public PlatformAssetService(ObjectMapper baseMapper, JdbcTemplate jdbc, AccountController account,
                                MobileNetworkController network, MobileController socialDevice,
                                MobileDeviceController mobileDevice, MobileSuiteController deviceSuite,
                                AccountSuiteController accountSuite, ProxySuiteController proxySuite,
                                UserAccountController userAccount, UserNetworkController userNetwork,
                                ApplicationManagementController applications, DictAdminController dict,
                                OperatorController operators, UploadRecordsController uploadRecords) {
        this.om = baseMapper.copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .configure(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY, true)
                .configure(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL, true);
        this.jdbc = jdbc;
        this.account = account;
        this.network = network;
        this.socialDevice = socialDevice;
        this.mobileDevice = mobileDevice;
        this.deviceSuite = deviceSuite;
        this.accountSuite = accountSuite;
        this.proxySuite = proxySuite;
        this.userAccount = userAccount;
        this.userNetwork = userNetwork;
        this.applications = applications;
        this.dict = dict;
        this.operators = operators;
        this.uploadRecords = uploadRecords;
    }

    // ───────────────────────── 工具 ─────────────────────────

    private <T> T conv(Object src, Class<T> type) {
        return om.convertValue(src == null ? new HashMap<String, Object>() : src, type);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> m(Object o) {
        if (o == null) return new LinkedHashMap<>();
        if (o instanceof Map<?, ?> mm) return new LinkedHashMap<>((Map<String, Object>) mm);
        return om.convertValue(o, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    private List<Map<String, Object>> list(Object o) {
        if (o == null) return new ArrayList<>();
        return om.convertValue(o, new TypeReference<List<Map<String, Object>>>() {});
    }

    private List<String> strs(Object o) {
        if (o == null) return new ArrayList<>();
        List<Object> raw = om.convertValue(o, new TypeReference<List<Object>>() {});
        List<String> out = new ArrayList<>();
        for (Object x : raw) if (x != null && !String.valueOf(x).isBlank()) out.add(String.valueOf(x));
        return out;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static long num(Object o) {
        if (o == null) return 0;
        try {
            return new java.math.BigDecimal(String.valueOf(o).trim()).longValue();
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** 取 AjaxResult 的 data；失败码抛 PlatformAssetException（401 改成 500，免得前端当成登录失效）。 */
    private Object data(AjaxResult<?> r) {
        if (r == null) throw new PlatformAssetException("本机服务无响应");
        if (r.getCode() != OK) {
            int code = r.getCode() == 401 ? 500 : r.getCode();
            throw new PlatformAssetException(code, blank(r.getMsg()) ? "操作失败" : r.getMsg());
        }
        return r.getData();
    }

    private Object dataRaw(Object r) {
        if (r instanceof AjaxResult<?> a) return data(a);
        return r;
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes s ? s.getRequest() : null;
    }

    private Map<String, Object> pageOf(Object page, List<Map<String, Object>> records, long fallbackCurrent, long fallbackSize) {
        Map<String, Object> p = m(page);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records);
        out.put("total", num(p.get("total")));
        out.put("current", p.get("current") == null ? fallbackCurrent : num(p.get("current")));
        out.put("size", p.get("size") == null ? fallbackSize : num(p.get("size")));
        return out;
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> mm = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) mm.put(String.valueOf(kv[i]), kv[i + 1]);
        return mm;
    }

    private static long cur(Map<String, Object> body, String key, long dft) {
        long v = num(body.get(key));
        return v <= 0 ? dft : v;
    }

    // ───────────────────────── 汇总 / 统计 ─────────────────────────

    private Set<String> boundDeviceIds() {
        Set<String> used = new HashSet<>();
        for (Map<String, Object> a : list(data(account.findDeviceNum()))) {
            String id = str(a.get("deviceId"));
            if (!blank(id) && !"-".equals(id)) used.add(id);
        }
        used.addAll(strs(m(data(network.selectProxyBindDeviceList())).get("deviceIds")));
        return used;
    }

    private int deviceRiskNum() {
        return (int) num(data(socialDevice.riskCount()));
    }

    public Map<String, Object> accountNum() {
        Map<String, Object> n = m(data(account.findAccountNum()));
        return mapOf("accountTotalNum", str(num(n.get("accountTotalNum"))), "accountUsedNum", str(num(n.get("accountUsedNum"))),
                "accountWaitNum", str(num(n.get("accountWaitNum"))), "accountRiskNum", str(num(n.get("accountRiskNum"))));
    }

    public Map<String, Object> proxyNum() {
        Map<String, Object> n = m(data(network.selectProxyNum()));
        long risk = num(n.get("proxyRiskNum"));
        return mapOf("proxyTotalNum", str(num(n.get("proxyTotalNum"))), "proxyUsedNum", str(Math.max(num(n.get("proxyUsedNum")) - risk, 0)),
                "proxyWaitNum", str(num(n.get("proxyWaitNum"))), "proxyRiskNum", str(risk));
    }

    public Map<String, Object> containerNum() {
        long total = num(data(mobileDevice.count()));
        long usedAll = boundDeviceIds().size();
        long risk = deviceRiskNum();
        return mapOf("deviceTotalNum", str(total), "deviceUsedNum", str(Math.max(usedAll - risk, 0)),
                "deviceWaitingNum", str(Math.max(total - usedAll, 0)), "deviceRiskNum", str(risk));
    }

    public Map<String, Object> summary() {
        Map<String, Object> c = containerNum();
        Map<String, Object> a = accountNum();
        Map<String, Object> p = proxyNum();
        Long users = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE del_flag = '0'", Long.class);
        Long usedUsers = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (SELECT CAST(user_id AS TEXT) u FROM social_user_account WHERE deleted = 0 "
                        + "UNION SELECT CAST(user_id AS TEXT) FROM social_user_network WHERE deleted = 0 "
                        + "UNION SELECT CAST(user_id AS TEXT) FROM mobile_device_org WHERE device_id IS NOT NULL)", Long.class);
        return mapOf("deviceTotalNum", c.get("deviceTotalNum"), "deviceUsedNum", c.get("deviceUsedNum"),
                "accountTotalNum", a.get("accountTotalNum"), "accountUsedNum", a.get("accountUsedNum"),
                "proxyTotalNum", p.get("proxyTotalNum"), "proxyUsedNum", p.get("proxyUsedNum"),
                "userTotalNum", str(users == null ? 0 : users), "userUsedNum", str(usedUsers == null ? 0 : usedUsers));
    }

    public Object enums() {
        try {
            Object d = data(dict.getCategoryForArray(null, null));
            return d == null ? new HashMap<>() : d;
        } catch (Exception e) {
            log.warn("资产枚举获取失败，降级为空字典: {}", e.getMessage());
            return new HashMap<>();
        }
    }

    public Map<String, Object> appList(Map<String, Object> body) {
        var dto = conv(body, cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementDTO.class);
        Object page = data(applications.findPage(dto));
        return pageOf(page, list(m(page).get("records")), cur(body, "current", 1), cur(body, "size", 100));
    }

    public List<Map<String, Object>> groups() {
        var dto = new cn.callfans.social.api.config.api.dto.suite.SuitePageDTO();
        dto.setCurrent(1);
        dto.setSize(10000);
        Object page = data(deviceSuite.page(dto));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : list(m(page).get("records"))) {
            if (blank(str(r.get("id")))) continue;
            out.add(mapOf("id", str(r.get("id")), "suiteName", r.get("suiteName"), "suiteDesc", r.get("suiteDesc"),
                    "amount", r.get("amount") == null ? 0 : num(r.get("amount")),
                    "accAmount", r.get("accAmount") == null ? 0 : num(r.get("accAmount")),
                    "proxyAmount", r.get("proxyAmount") == null ? 0 : num(r.get("proxyAmount"))));
        }
        return out;
    }

    /** 代理地区树：本机地区是自由文本，「国家-省市」拆成两级，其余作为一级。叶子名称与库里的 area 一致，筛选时按 like 匹配。 */
    public List<Map<String, Object>> proxyRegionTree() {
        List<String> areas = jdbc.queryForList(
                "SELECT DISTINCT area FROM social_mobile_network WHERE deleted = 0 AND area IS NOT NULL AND TRIM(area) <> ''", String.class);
        Collator zh = Collator.getInstance(Locale.CHINA);
        TreeMap<String, TreeSet<String>> top = new TreeMap<>(zh);
        for (String raw : areas) {
            String a = raw.trim();
            int i = a.indexOf('-');
            if (i > 0 && i < a.length() - 1) {
                top.computeIfAbsent(a.substring(0, i).trim(), k -> new TreeSet<>(zh)).add(a);
            } else {
                top.computeIfAbsent(a, k -> new TreeSet<>(zh));
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : top.entrySet()) {
            List<Map<String, Object>> kids = new ArrayList<>();
            for (String c : e.getValue()) kids.add(mapOf("name", c, "level", 2, "children", new ArrayList<>()));
            out.add(mapOf("name", e.getKey(), "level", 1, "children", kids));
        }
        return out;
    }

    // ───────────────────────── 账号 ─────────────────────────

    public Map<String, Object> accountPage(Map<String, Object> body) {
        var q = conv(body, cn.callfans.social.api.config.api.dto.account.AccountQueryDTO.class);
        if (q.getCurrent() <= 0) q.setCurrent(1);
        if (q.getSize() <= 0) q.setSize(20);
        Object page = data(account.accountList(q));
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> a : list(m(page).get("records"))) {
            String id = str(a.get("id")) != null ? str(a.get("id")) : str(a.get("accountId"));
            records.add(mapOf("platform", a.get("appName"), "appId", str(a.get("appId")), "inputTime", a.get("createTime"),
                    "account", a.get("appAccount"), "accountId", id, "userAccount", a.get("appAccount"),
                    "accountPassword", a.get("accountPasswd"), "email", a.get("emailAddr"), "emailPassword", a.get("emailPasswd"),
                    "proxy", a.get("proxyIp"), "remark", a.get("remark"), "suiteId", a.get("suiteId"), "suiteName", a.get("suiteName"),
                    "logoPath", a.get("logoPath"), "color", a.get("color"), "nickName", a.get("nickName"), "isLock", a.get("isLock"),
                    "riskTips", a.get("riskLevel"), "twiceCheck", a.get("twiceCheck"), "deviceIp", a.get("deviceIp"),
                    "deviceId", a.get("deviceId"), "loginStatus", a.get("loginStatus"), "loginStatusName", a.get("loginStatusName")));
        }
        return pageOf(page, records, q.getCurrent(), q.getSize());
    }

    public Object accountDetail(String accountId) {
        Map<String, Object> d = m(data(account.detail(accountId)));
        // platform 的账号表单里分组是单选：取第一个
        List<String> ids = strs(d.get("suiteId"));
        List<String> names = strs(d.get("suiteName"));
        d.put("suiteId", ids.isEmpty() ? null : ids.get(0));
        d.put("suiteName", names.isEmpty() ? null : names.get(0));
        return d;
    }

    public void addAccount(Map<String, Object> body) {
        data(account.update(conv(body, cn.callfans.social.api.config.api.dto.account.AccountUpdateDTO.class)));
    }

    public void addAccountRemark(Map<String, Object> body) {
        data(account.addRemark(conv(body, cn.callfans.social.api.config.api.dto.account.AccountRemarkDTO.class)));
    }

    public void batchDelAccount(Map<String, Object> body) {
        data(account.delAccounts(conv(body, cn.callfans.social.api.config.api.dto.account.AccountDelDTO.class)));
    }

    public void batchUpdateAccount(Map<String, Object> body) {
        List<String> ids = strs(body.get("accountIds"));
        if (ids.isEmpty()) throw new PlatformAssetException("请选择账号");
        for (String id : ids) {
            var dto = new cn.callfans.social.api.config.api.dto.account.AccountUpdateDTO();
            dto.setId(id);
            dto.setRemark(str(body.get("remark")));
            if (!blank(str(body.get("loginStatus")))) dto.setLoginStatus(str(body.get("loginStatus")));
            if (!blank(str(body.get("riskLevel")))) {
                dto.setRiskLevel(conv(mapOf("v", body.get("riskLevel")), RiskHolder.class).v);
            }
            data(account.update(dto));
        }
    }

    /** 仅用来借 Jackson 把字符串转成 RiskLevel 枚举 */
    public static class RiskHolder {
        public cn.callfans.social.api.config.api.enums.RiskLevel v;
    }

    public void lockAccount(Map<String, Object> body) {
        data(account.lockAccount(conv(body, cn.callfans.social.api.config.api.dto.account.AccountLockDTO.class)));
    }

    public void addAccountGroup(Map<String, Object> body) {
        data(accountSuite.addAccountToSuite(conv(body, cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO.class)));
    }

    public void batchUnbindAccount(Map<String, Object> body) {
        data(account.batchUnbind(conv(body, cn.callfans.social.api.config.api.dto.account.AccountBatchUnbindDTO.class)));
    }

    public void accountUnbind(Map<String, Object> body) {
        Map<String, Object> b = new HashMap<>(body);
        b.put("bind", "UNBINDING");
        data(account.unbinding(conv(b, cn.callfans.social.api.config.api.dto.device.UnOrBindDeviceDTO.class)));
    }

    public Object importAccount(MultipartFile file, String appId) {
        return data(account.accountUploadForExcel(file, appId));
    }

    public void downloadAccountTemplate(HttpServletResponse response) throws java.io.IOException {
        uploadRecords.downloadTemp(response);
    }

    // ───────────────────────── 代理 ─────────────────────────

    private static boolean expired(Object surplusDays) {
        String s = str(surplusDays);
        if (blank(s)) return false;
        try {
            return new java.math.BigDecimal(s.trim()).signum() < 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private Boolean deriveAvailable(String status) {
        if (blank(status)) return null;
        return switch (status) {
            case "ARREARAGE", "INVALID" -> Boolean.FALSE;
            case "LEISURE", "BINDING" -> Boolean.TRUE;
            default -> null;
        };
    }

    public Map<String, Object> proxyPage(Map<String, Object> body) {
        Map<String, Object> b = new HashMap<>(body);
        if (b.get("area") != null) b.put("areas", b.remove("area"));
        Boolean expiredFilter = b.get("expired") == null ? null : Boolean.valueOf(String.valueOf(b.remove("expired")));
        long reqCurrent = cur(body, "current", 1), reqSize = cur(body, "size", 20);
        if (expiredFilter != null) {
            // 本机不支持按过期状态过滤：取回全量后在这里过滤并重新分页（与 platform 一致）
            b.put("current", 1);
            b.put("size", 10000);
        } else {
            b.put("current", reqCurrent);
            b.put("size", reqSize);
        }
        var q = conv(b, cn.callfans.social.api.config.api.dto.network.MobileNetworkPageDTO.class);
        Object page = data(network.findPage(q));
        List<Map<String, Object>> src = list(m(page).get("records"));
        long total = num(m(page).get("total"));
        if (expiredFilter != null) {
            List<Map<String, Object>> filtered = new ArrayList<>();
            for (Map<String, Object> r : src) if (expired(r.get("surplusDays")) == expiredFilter) filtered.add(r);
            total = filtered.size();
            int from = (int) Math.min(Math.max((reqCurrent - 1) * reqSize, 0), total);
            int to = (int) Math.min(from + reqSize, total);
            src = filtered.subList(from, to);
        }
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> r : src) {
            List<Map<String, Object>> phones = list(r.get("phones"));
            List<String> ips = new ArrayList<>();
            for (Map<String, Object> ph : phones) if (!blank(str(ph.get("phoneIp")))) ips.add(str(ph.get("phoneIp")));
            String status = str(r.get("networkStatus"));
            Object protocol = r.get("agreement") != null ? r.get("agreement") : r.get("agreementName");
            records.add(mapOf("proxyId", str(r.get("id")), "area", r.get("area"), "inputTime", r.get("createTime"),
                    "protocol", protocol, "agreementName", r.get("agreementName"), "ip", r.get("ip"),
                    "proxyLinkIp", r.get("proxyLinkIp"), "proxyLinkPort", r.get("proxyLinkPort"),
                    "username", r.get("username"), "password", r.get("password"), "link", r.get("networkLink"),
                    "expireTime", r.get("expirationTime"), "networkStatus", status, "networkStatusName", r.get("networkStatusName"),
                    "isNearExpire", r.get("isNearExpire"), "remark", r.get("remark"), "deviceIp", ips,
                    "appAccounts", ips.isEmpty() ? new ArrayList<>() : r.get("appAccounts"),
                    "riskTips", r.get("riskTips"), "color", r.get("color"), "surplusDays", r.get("surplusDays"),
                    "surplusDaysColor", r.get("surplusDaysColor"),
                    "bandingCount", r.get("bandingCount") == null ? 0 : (int) num(r.get("bandingCount")),
                    "suiteId", r.get("suiteId"), "suiteName", r.get("suiteName"),
                    "available", r.get("available") != null ? r.get("available") : deriveAvailable(status),
                    "operationStatus", r.get("operationStatus"), "phones", phones));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records);
        out.put("total", total);
        out.put("current", expiredFilter != null ? reqCurrent : (m(page).get("current") == null ? reqCurrent : num(m(page).get("current"))));
        out.put("size", expiredFilter != null ? reqSize : (m(page).get("size") == null ? reqSize : num(m(page).get("size"))));
        return out;
    }

    public void addProxy(Map<String, Object> body) {
        data(network.saveNetwork(conv(body, cn.callfans.social.api.config.api.dto.network.MobileNetworkSaveDTO.class)));
    }

    public void addProxyRemark(Map<String, Object> body) {
        data(network.addRemark(conv(mapOf("networkId", body.get("proxyId"), "remark", body.get("remark")),
                cn.callfans.social.api.config.api.dto.network.MobileNetworkRemarkDTO.class)));
    }

    public void batchDelProxy(Map<String, Object> body) {
        data(network.deleteNetwork(conv(mapOf("ids", body.get("proxyIds")), cn.callfans.social.api.config.api.dto.network.MobileNetworkDelDTO.class)));
    }

    public void batchUnbindProxy(Map<String, Object> body) {
        data(network.batchUnbindProxy(conv(body, cn.callfans.social.api.config.api.dto.network.BatchUnbindProxyDTO.class)));
    }

    public void batchUpdateProxy(Map<String, Object> body) {
        List<String> ids = strs(body.get("proxyIds"));
        if (ids.isEmpty()) throw new PlatformAssetException("请选择代理");
        boolean renew = Boolean.parseBoolean(String.valueOf(body.get("isRenew")));
        for (String id : ids) {
            Map<String, Object> upd = new HashMap<>();
            upd.put("id", id);
            if (!blank(str(body.get("area")))) upd.put("area", body.get("area"));
            if (!blank(str(body.get("agreement")))) upd.put("agreement", body.get("agreement"));
            if (!blank(str(body.get("expirationTime")))) upd.put("expirationTime", body.get("expirationTime"));
            data(network.updateNetwork(conv(upd, cn.callfans.social.api.config.api.dto.network.MobileNetworkUpdateDTO.class)));
            if (renew) data(network.renewNetwork(conv(mapOf("id", id), cn.callfans.social.api.config.api.dto.network.MobileNetworkRenewDTO.class)));
        }
    }

    public void proxyUnbind(Map<String, Object> body) {
        Map<String, Object> b = mapOf("id", body.get("proxyId"), "assIds", body.get("assId") == null ? new ArrayList<>() : List.of(body.get("assId")));
        data(network.unbindNetwork(conv(b, cn.callfans.social.api.config.api.dto.network.MobileNetworkUnbindDTO.class)));
    }

    public void addProxyGroup(Map<String, Object> body) {
        data(proxySuite.addAccountToSuite(conv(body, cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO.class)));
    }

    public void updateProxyGroup(Map<String, Object> body) {
        data(proxySuite.updateAccountToSuite(conv(body, cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO.class)));
    }

    public Object networkTest(Map<String, Object> body) {
        return data(network.testNetwork(conv(body, cn.callfans.social.api.config.api.dto.network.MobileNetworkTestDTO.class)));
    }

    public Object recognizeProxy(Map<String, Object> body) {
        return data(network.splitLink(conv(body, cn.callfans.social.api.config.api.dto.network.NetworkLinkDTO.class)));
    }

    public Object importProxy(MultipartFile file) {
        return data(network.importCsv(file));
    }

    public void downloadProxyTemplate(HttpServletResponse response) {
        network.downloadTemp(response);
    }

    public void dedicatedLine(Map<String, Object> body, boolean cancel) {
        var dto = conv(body, cn.callfans.social.api.config.api.dto.network.DedicatedLineDTO.class);
        if (cancel || blank(dto.getRouteIp())) {
            dto.setRouteIp(null);
            data(network.cancelDedicatedLine(dto));
        } else {
            data(network.dedicatedLine(dto));
        }
    }

    // ───────────────────────── 容器（设备） ─────────────────────────

    private List<String> topIds() {
        return jdbc.queryForList("SELECT device_id FROM platform_top_device ORDER BY create_time DESC", String.class);
    }

    public Map<String, Object> containerPage(Map<String, Object> body) {
        Map<String, Object> b = new HashMap<>(body);
        // 关键词是纯号码时按手机号查（search 条件不含手机号）
        String keyword = str(b.get("search"));
        if (!blank(keyword)) {
            keyword = keyword.trim();
            if (keyword.startsWith("+")) keyword = keyword.substring(1);
            if (keyword.matches("^\\d{5,}$")) {
                b.put("phoneNumber", keyword);
                b.remove("search");
            }
        }
        List<String> top = topIds();
        if (!top.isEmpty()) b.put("lockIds", top);
        b.put("current", cur(body, "current", 1));
        b.put("size", cur(body, "size", 20));
        var q = conv(b, cn.callfans.social.api.config.api.dto.device.MobilePageDTO.class);
        Object page = dataRaw(socialDevice.page(q));
        Set<String> topSet = new HashSet<>(top);
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> r : list(m(page).get("records"))) {
            String deviceId = str(r.get("deviceId"));
            String relation = str(r.get("relationStatus"));
            String armArea = str(r.get("armArea"));
            List<Object> accountInfos = new ArrayList<>();
            try {
                if (!blank(deviceId)) {
                    Object infos = data(account.getAccountInfoByDeviceId(deviceId));
                    if (infos != null) accountInfos.addAll(list(infos));
                }
            } catch (Exception e) {
                log.debug("查询设备 {} 的账号失败: {}", deviceId, e.getMessage());
            }
            records.add(mapOf("server", r.get("server"), "inputTime", r.get("createTime"), "chip", r.get("chipCode"),
                    "romVersion", r.get("systemVersion"), "phoneBrand", r.get("brand"), "brand", r.get("brand"),
                    "phoneModel", r.get("phoneModel"), "operator", r.get("operator"), "phoneNum", r.get("phoneNumber"),
                    "suiteNames", r.get("suiteName"), "remark", r.get("remark"), "accountNames", r.get("accountNames"),
                    "deviceIp", r.get("deviceIp"), "deviceNum", r.get("deviceNum"), "deviceAliases", r.get("deviceAliases"),
                    "connIp", r.get("connIp"), "connPort", r.get("connPort"), "manuallyDisabled", false,
                    "hasDedicatedLine", !blank(str(r.get("routeIp"))), "routeIp", r.get("routeIp"),
                    "deviceVersion", "国内".equals(armArea) || "国外".equals(armArea) ? armArea : null,
                    "deviceId", deviceId, "deviceIdx", r.get("deviceIdx"), "deviceStatus", r.get("deviceStatus"),
                    "proxy", r.get("proxy"), "assId", r.get("assId"), "proxyIp", r.get("networkIp"),
                    "riskColor", blank(str(r.get("riskColor"))) ? "gray" : r.get("riskColor"),
                    "riskTip", blank(str(r.get("riskTip"))) ? "未使用" : r.get("riskTip"),
                    "area", r.get("area"), "proxyId", r.get("proxyId"), "isLock", r.get("isLock"),
                    "deviceStatusName", switch (relation == null ? "" : relation) {
                        case "INUSE" -> "使用中";
                        case "UNUSED" -> "未使用";
                        case "TOBEREFESHED" -> "待刷新";
                        default -> null;
                    },
                    "riskStatus", r.get("riskStatus"), "proxyStatus", r.get("proxyStatus"),
                    "accountInfos", accountInfos, "isTop", topSet.contains(deviceId)));
        }
        return pageOf(page, records, q.getCurrent(), q.getSize());
    }

    /** 设备选择列表（代理绑定设备时用） */
    public Map<String, Object> deviceList(Map<String, Object> body) {
        Map<String, Object> b = new HashMap<>();
        b.put("pageNum", cur(body, "current", 1));
        b.put("pageSize", cur(body, "size", 20));
        if (body.get("deviceIp") != null) b.put("phoneIp", body.get("deviceIp"));
        var q = conv(b, cn.callfans.social.api.config.api.dto.network.MobileNetworkNodeDTO.class);
        Object d = data(network.selectNodes(q));
        Map<String, Object> p = m(d);
        List<Map<String, Object>> records = list(p.get("records"));
        return mapOf("records", records, "total", p.get("total") == null ? records.size() : num(p.get("total")),
                "current", p.get("current") == null ? 1 : num(p.get("current")),
                "size", p.get("size") == null ? records.size() : num(p.get("size")));
    }

    public void addDeviceRemark(Map<String, Object> body) {
        String remark = body.get("remark") == null ? "" : str(body.get("remark"));
        data(mobileDevice.addRemark(conv(mapOf("deviceId", body.get("deviceId"), "remark", remark),
                cn.callfans.admin.mobile.controller.device.req.AddMobileDeviceRemarkReq.class)));
    }

    public void lockDevice(Map<String, Object> body) {
        var req = conv(body, cn.callfans.admin.mobile.controller.device.req.LockMobileDeviceReq.class);
        data(mobileDevice.lock(req));
        if (Boolean.TRUE.equals(req.getIsLock()) && req.getDeviceIds() != null) {
            // 锁定设备时关闭它绑定的代理
            for (String deviceId : req.getDeviceIds()) {
                try {
                    Map<String, Object> bound = m(data(network.selectProxyBindProxyByDevice(
                            conv(mapOf("deviceId", deviceId), cn.callfans.social.api.config.api.dto.network.ProxyBindByDeviceDTO.class))));
                    String assId = str(bound.get("assId")), proxyId = str(bound.get("proxyId"));
                    if (!blank(assId)) {
                        data(network.disableProxy(conv(mapOf("networkId", proxyId, "assIds", List.of(assId), "operationStatus", false),
                                cn.callfans.social.api.config.api.dto.network.MobileNetworkProxyDTO.class)));
                    }
                } catch (Exception e) {
                    log.warn("锁定设备 {} 后关闭代理失败: {}", deviceId, e.getMessage());
                }
            }
        }
    }

    public void addDeviceGroup(Map<String, Object> body) {
        data(deviceSuite.addDevice(conv(body, cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO.class)));
    }

    public void top(List<String> deviceIds, boolean add) {
        for (String id : deviceIds) {
            if (blank(id)) continue;
            if (add) {
                jdbc.update("INSERT OR REPLACE INTO platform_top_device(device_id, create_time) VALUES (?, datetime('now','localtime'))", id);
            } else {
                jdbc.update("DELETE FROM platform_top_device WHERE device_id = ?", id);
            }
        }
    }

    /**
     * 容器重置：解绑设备上的账号与代理、清掉绑定数据、把设备置为「未使用」。
     * 本机没有「远程重置设备系统」的能力，所以不会真的重刷设备；返回信息里会说明。
     */
    public String resetContainers(List<String> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) throw new PlatformAssetException("请选择要重置的设备");
        data(account.batchUnbindByProxyOrAccount(conv(mapOf("deviceIds", deviceIds, "type", "ALL", "isDel", true),
                cn.callfans.social.api.config.api.dto.account.BatchUnbindDTO.class)));
        for (String deviceId : deviceIds) {
            data(network.deleteBindData(conv(mapOf("deviceId", deviceId), cn.callfans.social.api.config.api.dto.network.DelMobileNetworkDelDTO.class)));
            data(mobileDevice.updateBind(conv(mapOf("deviceId", deviceId, "isBind", "UNUSED"),
                    cn.callfans.admin.mobile.controller.device.req.UpdateMobileDeviceBindReq.class)));
        }
        return "已解除所选设备的账号与代理关联并置为未使用（本机不执行设备系统重置）";
    }

    // ───────────────────────── 关联 ─────────────────────────

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> deviceEnables(Map<String, Object> body) {
        Object v = body.get("deviceEnables");
        if (!(v instanceof List<?> l) || l.isEmpty()) throw new PlatformAssetException("请选择设备");
        return (List<Map<String, Object>>) (List<?>) l;
    }

    /** 正式启用：按设备绑定账号与代理，全部成功后启用代理；任一步失败回滚本次改动。 */
    public void enable(Map<String, Object> body) {
        List<String> rollback = new ArrayList<>();
        Set<String> proxiesToEnable = new LinkedHashSet<>();
        try {
            for (Map<String, Object> de : deviceEnables(body)) {
                String deviceId = str(de.get("deviceId")), deviceIp = str(de.get("deviceIp")), proxyId = str(de.get("proxyId"));
                List<String> accountIds = strs(de.get("accountIds"));
                if (blank(deviceId)) throw new PlatformAssetException("设备标识缺失");
                if (!accountIds.isEmpty()) {
                    List<String> bound = new ArrayList<>();
                    try {
                        bound = strs(m(data(network.selectDeviceBindAccount(conv(mapOf("deviceIds", List.of(deviceId)),
                                cn.callfans.social.api.config.api.dto.network.DeviceBindDTO.class)))).get("accountIds"));
                    } catch (Exception ignore) {
                        // 查不到已绑定的就当都没绑定
                    }
                    List<String> need = new ArrayList<>();
                    for (String id : accountIds) if (!bound.contains(id)) need.add(id);
                    if (!need.isEmpty()) {
                        data(account.unbinding(conv(mapOf("deviceId", deviceId, "accountIds", need, "bind", "BINDING"),
                                cn.callfans.social.api.config.api.dto.device.UnOrBindDeviceDTO.class)));
                        rollback.add("ACCOUNT:" + deviceId + ":" + String.join(",", need));
                    }
                }
                if (!blank(proxyId)) {
                    Map<String, Object> cur = m(data(network.selectProxyBindProxyByDevice(
                            conv(mapOf("deviceId", deviceId), cn.callfans.social.api.config.api.dto.network.ProxyBindByDeviceDTO.class))));
                    if (!proxyId.equals(str(cur.get("proxyId")))) {
                        data(network.bindNetwork(conv(mapOf("id", proxyId, "phones", List.of(mapOf("phoneId", deviceId, "phoneIp", deviceIp))),
                                cn.callfans.social.api.config.api.dto.network.MobileNetworkBindDTO.class)));
                        rollback.add("PROXY_BIND:" + proxyId + ":" + deviceId);
                    }
                    proxiesToEnable.add(proxyId);
                }
            }
            for (String proxyId : proxiesToEnable) {
                rollback.add("PROXY_ENABLE:" + proxyId);
                data(network.updateProxy(conv(mapOf("networkId", proxyId, "operationStatus", true),
                        cn.callfans.social.api.config.api.dto.network.MobileNetworkProxyDTO.class)));
            }
        } catch (Exception e) {
            log.error("正式启用失败，回滚本次绑定: {}", e.getMessage());
            rollback(rollback);
            String reason = e instanceof PlatformAssetException ? e.getMessage() : "";
            throw new PlatformAssetException("启用失败，已回滚本次改动" + (blank(reason) ? "" : "：" + reason));
        }
    }

    private void rollback(List<String> logs) {
        for (int i = logs.size() - 1; i >= 0; i--) {
            String l = logs.get(i);
            try {
                if (l.startsWith("ACCOUNT:")) {
                    String[] p = l.substring("ACCOUNT:".length()).split(":");
                    data(account.unbinding(conv(mapOf("deviceId", p[0], "accountIds", p.length > 1 ? Arrays.asList(p[1].split(",")) : List.of(),
                            "bind", "UNBINDING"), cn.callfans.social.api.config.api.dto.device.UnOrBindDeviceDTO.class)));
                } else if (l.startsWith("PROXY_BIND:")) {
                    String[] p = l.substring("PROXY_BIND:".length()).split(":");
                    Map<String, Object> cur = m(data(network.selectProxyBindProxyByDevice(
                            conv(mapOf("deviceId", p[1]), cn.callfans.social.api.config.api.dto.network.ProxyBindByDeviceDTO.class))));
                    if (!blank(str(cur.get("assId")))) {
                        data(network.unbindNetwork(conv(mapOf("id", p[0], "assIds", List.of(str(cur.get("assId")))),
                                cn.callfans.social.api.config.api.dto.network.MobileNetworkUnbindDTO.class)));
                    }
                } else if (l.startsWith("PROXY_ENABLE:")) {
                    data(network.updateProxy(conv(mapOf("networkId", l.substring("PROXY_ENABLE:".length()), "operationStatus", false),
                            cn.callfans.social.api.config.api.dto.network.MobileNetworkProxyDTO.class)));
                }
            } catch (Exception e) {
                log.error("回滚失败: {}", e.getMessage());
            }
        }
    }

    /** 绑定前校验：有风险/冲突时返回 500511 + 提示文案，前端弹确认框。 */
    public void checkAccountDevice(Map<String, Object> body) {
        deviceEnables(body);
        AjaxResult<?> r = account.checkAccountAndDevice(conv(body, cn.callfans.social.api.config.api.dto.account.AccountCheckDTO.class));
        if (r == null || r.getCode() == OK) return;
        String msg = r.getData() != null && !blank(String.valueOf(r.getData())) ? String.valueOf(r.getData()) : r.getMsg();
        throw new PlatformAssetException(r.getCode() == 401 ? 500 : r.getCode(), blank(msg) ? "校验未通过" : msg);
    }

    public Object reverseQuery(Map<String, Object> body) {
        Map<String, Object> d = m(data(account.reverse(conv(body, cn.callfans.social.api.config.api.dto.account.ReverseDTO.class))));
        return mapOf("accountInfos", d.get("accountInfos") == null ? new ArrayList<>() : d.get("accountInfos"),
                "proxyInfos", d.get("proxyInfos") == null ? new ArrayList<>() : d.get("proxyInfos"),
                "deviceInfos", d.get("deviceInfos") == null ? new ArrayList<>() : d.get("deviceInfos"));
    }

    public void batchUnbind(Map<String, Object> body) {
        data(account.batchUnbindByProxyOrAccount(conv(body, cn.callfans.social.api.config.api.dto.account.BatchUnbindDTO.class)));
    }

    /** 用户分配：设备 → 设备授权表，代理 → 用户代理表，账号 → 用户账号表。 */
    public void userAllocation(Map<String, Object> body) {
        List<String> deviceIds = strs(body.get("deviceIds")), networkIds = strs(body.get("networkIds")),
                accountIds = strs(body.get("accountIds")), userIds = strs(body.get("userIds"));
        if (deviceIds.isEmpty() && networkIds.isEmpty() && accountIds.isEmpty()) throw new PlatformAssetException("请选择设备、代理或账号");
        if (userIds.isEmpty()) throw new PlatformAssetException("请选择用户");
        if (!deviceIds.isEmpty()) {
            data(mobileDevice.update(conv(mapOf("deviceIds", deviceIds, "userIds", userIds, "bindDirection", true),
                    cn.callfans.admin.mobile.controller.device.req.AddDeviceOrgReq.class)));
        }
        if (!networkIds.isEmpty()) {
            data(userNetwork.allocation(conv(mapOf("networkIds", networkIds, "userIds", userIds, "bindDirection", true),
                    cn.callfans.social.api.config.api.dto.allocation.AllocationNetworkDTO.class)));
        }
        if (!accountIds.isEmpty()) {
            Map<String, List<String>> byApp = new LinkedHashMap<>();
            for (String id : accountIds) {
                Map<String, Object> d = m(data(account.detail(id)));
                byApp.computeIfAbsent(str(d.get("appId")), k -> new ArrayList<>()).add(id);
            }
            for (var e : byApp.entrySet()) {
                data(userAccount.bandAccount(conv(mapOf("accountIds", e.getValue(), "userIds", userIds, "bindDirection", "1", "appId", e.getKey()),
                        cn.callfans.social.api.config.api.dto.user.AccountBandUserDTO.class), currentRequest()));
            }
        }
    }

    // ───────────────────────── 设备能力（透传本机 /mcc/api/device） ─────────────────────────

    public Object operators() {
        return data(operators.listOperator());
    }

    public Object genDeviceInfo(Map<String, Object> body) throws java.io.IOException {
        return data(mobileDevice.generate(conv(mapOf("id", body.get("operatorId")),
                cn.callfans.admin.mobile.controller.device.req.GenerateDeviceInfo.class)));
    }

    public Object deviceBrands() throws java.io.IOException {
        return data(mobileDevice.getMobileBrand());
    }

    public Object cloudBrands() throws java.io.IOException {
        return data(mobileDevice.getCloudFutureMobileBrand());
    }

    public Object deviceDetail(String deviceId) {
        return data(mobileDevice.detail(deviceId));
    }

    public Object updateDeviceInfo(Map<String, Object> body) {
        return data(mobileDevice.update(conv(body, cn.callfans.admin.mobile.controller.device.req.UpdateMobileDeviceReq.class), null));
    }

    public PlatformAssetException unsupported() {
        return new PlatformAssetException(UNSUPPORTED);
    }
}
