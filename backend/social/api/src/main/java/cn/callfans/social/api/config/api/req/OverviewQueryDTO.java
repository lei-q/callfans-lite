package cn.callfans.social.api.config.api.req;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.enums.workstation.AvailabilityFilterEnum;
import cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 矩阵总览查询请求(字段全部平铺 + Page 包装)。
 * <p>
 * 对应接口 {@code POST /social/workstation/matrix/page},
 * 前端以 {@code @RequestBody} 方式直接提交。
 * <p>
 * 继承 {@link Page} 拿分页参数:{@code current}(页码,默认 1)/ {@code size}(每页条数,默认 10),
 * 分页作用于**节点**(mobile_arm_node),不是设备。
 * <p>
 * 除 displayMode / chipId / chipNodeIds 外的筛选项都是"设备级"过滤:先在全候选节点上筛出命中的设备,
 * 再据此决定展示哪些节点(节点下没有命中设备则该节点不展示,分页 total 同步收敛)。
 * 各字段的实际过滤链路见 {@code MatrixQueryServiceImpl#getOverview} 的 1.0 ~ 1.4(节点级)与
 * 2.5 ~ 2.18(设备级)步。
 * <p>
 * 分组相关字段的优先级(与 {@code MobileController.page} 对齐):
 * {@code deviceIds} > {@code suiteIds} > {@code suiteId} > {@code suiteName},
 * 任一命中后即停,前者会绕过后续解析;{@code deviceStatuses} / {@code deviceIdx}
 * 与分组字段相互独立,可叠加。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Accessors(chain = true)
public class OverviewQueryDTO extends Page<ChipVO> {

    /**
     * 卡片中部显示模式,必填。为 null 时 Service 抛 BusinessException。
     * <p>决定 DeviceVO 里哪些字段被装配(accounts / network / androidVersion 等)。
     */
    private DisplayModeEnum displayMode = DisplayModeEnum.BINDING;

    // ============ 条件查询:模糊搜索(与账号数据) ============

    /**
     * 模糊搜索关键字。
     * <p>匹配字段:与名称、与编号、与 IP、账号名、芯片名称;任一命中即保留设备。
     * <p>实现见 {@code MatrixQueryServiceImpl#filterDevicesByKeyword},三段匹配:
     * ① 设备级(内存):device_name / device_code / device_ip;
     * ② 芯片级(内存):所属 ARM 服务器的 arm_name;
     * ③ 账号级(DB):social_account.nick_name / app_account。
     * <p>关键字不空且三段全不命中时返回空集,触发 4.0.1 节点级裁剪,前端展示 0 chip / 0 device。
     */
    private String keyword;

    // ============ 关联中心/系统分配 ============

    /**
     * 关联用户:对 sys_user 的 user_name / nick_name 模糊匹配,
     * 再经 mobile_device_org.user_id 反查设备,保留分配给该用户的设备。
     */
    private String userName;

    /**
     * 节点 ID 多选(mobile_arm_node.id)。
     * <p>命中则只查这些节点;多个节点之间是 IN 关系。
     * <p>与 {@link #armChips} 是 AND 关系:armChips 先按 chipCode 反查到候选 nodeId 集合,
     * 再与本集合求交;两者都为空时 = 不过滤。
     * <p>本字段为"节点级"裁剪(在 chipQuery 阶段生效),与设备级筛选器(节点行保留 / 设备裁掉)语义不同。
     * <p>前端传字符串数组(防 JS 长整数丢精度);后端按 Long 解析,非法值静默跳过。
     * <p>二级菜单数据源:前端从 {@code GET /social/workstation/matrix/chip-tree} 拉菜单,
     * 把选中节点的 {@code id} 数组回填到本字段。
     */
    private List<String> chipNodeIds;

    /**
     * 节点 ID 单值(mobile_arm_node.id)。命中则只查这一个节点。
     * <p><b>已废弃</b>:为兼容老前端 / 老 Redis 中已存的"保留视图",仍保留作为单值入口;
     * 服务端把 {@code chipId} 与 {@link #chipNodeIds} 合并去重后一起用于 IN 过滤。
     * 新代码请直接用 {@link #chipNodeIds} 多选。
     *
     * @deprecated since 2026-10-08, use {@link #chipNodeIds} for multi-select.
     */
    @Deprecated
    private String chipId;

    /**
     * 镜像区域:null=全部;
     * {@link cn.callfans.social.api.config.api.enums.MirrorRegionEnum#CN} 国内 /
     * {@link cn.callfans.social.api.config.api.enums.MirrorRegionEnum#OVERSEAS} 国外。
     * <p>匹配 mobile_arm_server.arm_area 字段(枚举 name() 与列值一致)。
     */
    private MirrorRegionEnum mirrorRegion;

    /**
     * 芯片类型多选:匹配 mobile_arm_server.chip_code,null/空=全部。
     * <p>链路:Service 端拼成 IN 子句,每个枚举同时匹配 {@code name()} 与 {@code toLowerCase()} 两种写法,
     * 兼容历史脏数据(列值偶有 "arm_3588" 这种小写)。
     * <p>该筛选为"节点级":在 chipQuery 阶段就把不命中的节点裁掉,
     * 避免节点行还在但设备全被裁掉的"空壳"卡片。
     * <p>可与 {@link #chipNodeIds} 组合使用(AND 关系),典型场景:先按芯片类型大范围圈选,再按具体节点精确到几台。
     */
    private List<ArmChipEnum> armChips;

    /**
     * 设备状态单选:null=全部。
     * <p>按设计 §九,共 3 类,互斥:可用 / 不可用 / 异常。
     * <ul>
     *   <li>{@link AvailabilityFilterEnum#AVAILABLE}  —— 通过全部就绪检查
     *       (deployed=true 且 isLock=false 且已配置并开启代理,且无近期任务失败)</li>
     *   <li>{@link AvailabilityFilterEnum#UNAVAILABLE}—— 结构性不可用:任一命中即落入
     *       (未一键新机 / 人工标注 / 无代理 / ADB 无响应)</li>
     *   <li>{@link AvailabilityFilterEnum#ANOMALY}    —— 结构 OK,但最近 7 天内最近一条
     *       SystemTask=FAIL</li>
     * </ul>
     * <p>与顶部统计卡「可用 / 异常」互斥 3 分口径一致,保证用户从概览下钻时数字对得上。
     * 实现见 {@code MatrixQueryServiceImpl#filterDevicesByAvailability}。
     */
    private AvailabilityFilterEnum availability;

    // ============ 任务服务 ============

    /**
     * 任务状态单值:null=全部。设备下<b>最近 7 天内</b>任一任务命中即保留该设备,
     * 匹配 social_system_task.task_status / social_system_task_log.task_status。
     * <p>7 天之前的历史任务不参与筛选(create_time >= now - 7d)。
     * <p>枚举见 {@link TaskStatusEnum}:
     * BE_EXECUTED(待执行) / IN_EXECUTION(执行中) / SUCCESS(已完成) /
     * FAIL(失败) / CANCEL(取消) / IN_QUEUE(队列中) / TIMEOUT(超时)。
     */
    private TaskStatusEnum taskStatus;

    // ============ 已支持平台清单 ============

    /**
     * 社媒 App 单选(TikTok / 小红书 / 微博 / 抖音 / Instagram / Facebook / YouTube 等)。
     * <p>取值是**应用名称**,精确匹配 social_application_management.application_name
     * (即 AppOptionVO.name),不是平台编码、也不是应用主键 id。
     * 再经 social_account.app_id 反查设备。
     */
    private String appId;

    /**
     * 账号风险等级单选:匹配 social_account.risk_level,null=全部。
     * <p>取值见 {@link RiskLevel}:UNUSED(未使用) / NONE(无风险) / LOW(低风险) /
     * HIGH(高风险) / DISABLE(已禁用)。设备下任一账号命中即保留。
     */
    private RiskLevel accountRisk;

    // ============ 社媒账号服务 ============

    /**
     * 账号登录状态多选(社媒账号服务面板):null/空=全部。
     * <p>枚举见 {@link LoginStatusEnum}:
     * LOGINED(已登录) / NOT_LOGIN(未登录) / LOGIN_FAILE(登录失败) /
     * BE_LOGIN(登陆中) / REALPHONE_LOGIN(真机登陆)。
     * <p>链路:Service 端拼成 IN 子句,匹配 social_account.login_status 列值
     * (列值与 {@link LoginStatusEnum#name()} 一致),任一账号命中即保留设备。
     * 实现见 {@code MatrixQueryServiceImpl#filterDevicesByLoginStatus}。
     */
    private List<LoginStatusEnum> loginStatus;

    /**
     * 账号标签 ID 多选:取值是标签主键 ID 字符串(social_account_tag.id,数字字符串)。
     * <p>二跳链路 social_account_tag_org → social_account,
     * 任一标签命中即保留账号,账号任一命中即保留设备。
     * 不再经 tag_name 反查,前端下拉框直接传标签 id(用 String 防止 JS 长整数丢精度)。
     */
    private List<String> accountTags;

    // ============ 社媒中心账号标签 / 后台代理池 ============

    /**
     * 网络地区多选(后台代理池级联选择:国家 / 地区 / 城市 / 代理地区)。
     * <p>取值是地区名(social_mobile_network.area,即 NetworkOptionVO.region),
     * 经 social_mobile_network_association.phone_id 反查设备,任一地区命中即保留。
     */
    private List<String> networkRegions;

    /**
     * 设备分组 ID 多选:匹配 social_mobile_suite_org.suite_id,
     * 命中即保留设备(任一 suite 命中即可)。
     * <p>优先级:与 {@link #deviceIds} / {@link #suiteId} / {@link #suiteName} 共用一条筛选链,
     * 命中更高优先级字段后本字段被忽略(见类级 Javadoc)。
     */
    private List<String> suiteIds;

    /**
     * 设备 ID 白名单:非空时直接当白名单过滤,跳过 {@link #suiteIds} / {@link #suiteId} /
     * {@link #suiteName} 解析(与 {@code MobileController.page} 语义一致)。
     * <p>前端传字符串数组(防 JS 长整数丢精度),后端按 Long 命中 mobile_device.id。
     * <p>与分组字段互斥,但与 {@link #deviceStatuses} / {@link #deviceIdx} 可叠加。
     */
    private List<String> deviceIds;

    /**
     * 所属分组(单值 ID):{@link #suiteIds} 为空时本字段会被折叠为 1 元素 list;
     * 非空时本字段被忽略。
     * <p>典型场景:前端单选分组时只传 {@code suiteId},与 {@code suiteIds} 等价。
     */
    private String suiteId;

    /**
     * 所属分组名(模糊):{@link #deviceIds} / {@link #suiteIds} / {@link #suiteId} 都为空时生效,
     * 按 social_mobile_suite.suite_name LIKE → suiteId → 设备归属;
     * 实现见 {@code MatrixQueryServiceImpl#filterDevicesBySuiteName}。
     */
    private String suiteName;

    /**
     * 设备状态多选:匹配 mobile_device.device_status(ONLINE / OFFLINE / SHUTDOWN 等),
     * 与分组字段独立,可叠加。
     * <p>取值与 {@link cn.callfans.social.api.config.api.enums.DeviceStateEnum#name()} 一致,
     * 兼容历史脏数据(列值可能含大小写差异)。
     * <p>兼容说明:为避免前端误传 String(如 {@code "deviceStatuses":"ONLINE"})导致整个
     * 筛选项被 Jackson 静默丢弃,改用 {@link #setDeviceStatuses(Object)} 单 setter 内分发,
     * 详见该方法 Javadoc。
     */
    private List<String> deviceStatuses;

    /**
     * 兼容 JSON {@code "deviceStatuses":"ONLINE"} 这类单值入参,以及标准
     * {@code ["ONLINE","OFFLINE"]} 数组入参。
     * <p>实现要点:参数声明为 {@link Object},Jackson 总会匹配到本 setter
     * (参数最宽),内部按 {@code instanceof} 分发,避免依赖 setter overload 解析;
     * Lombok 因为 {@code @Accessors(chain=true)} 生成的
     * {@code setDeviceStatuses(List<String>)} 返回 DTO 自身,与 String/Object setter
     * 共存时 Jackson 在某些版本下会优先匹配到链式 setter 并报"无法把 String 转为 List"。
     * <p>分发规则:null → 字段置 null;List → 各元素 toString 收集;
     * String(非空)→ 包成 1 元素 List(trim);其他 → null。
     */
    public void setDeviceStatuses(Object value) {
        if (value == null) {
            this.deviceStatuses = null;
        } else if (value instanceof java.util.List<?> list) {
            java.util.List<String> v = new java.util.ArrayList<>(list.size());
            for (Object o : list) {
                v.add(o == null ? null : String.valueOf(o));
            }
            this.deviceStatuses = v;
        } else if (value instanceof String s) {
            if (s.isBlank()) {
                this.deviceStatuses = null;
            } else {
                this.deviceStatuses = new java.util.ArrayList<>(java.util.List.of(s.trim()));
            }
        } else {
            this.deviceStatuses = null;
        }
    }

    /**
     * 设备编号(模糊):只匹配 mobile_device.device_aliases LIKE '%value%',
     * 纯内存匹配,无 DB IO,大小写不敏感。
     * <p>不再匹配 con_idx(卡面编号)/ device_idx(组合序号 con_idx-device_no-arm_idx)/
     * device_no(一代裸编号),避免裸数字误命中内嵌全局裸编号 device_no 的无关设备。
     * <p>与分组字段独立,可叠加;实现见 {@code MatrixQueryServiceImpl#filterDevicesByDeviceIdx}。
     */
    private String deviceIdx;

    /**
     * 所属服务器(节点 IP 多选,设备级筛选):匹配 mobile_device.node_ip LIKE '%value%',
     * 内存判定,无 DB IO;节点行保留,只裁掉不命中设备的 chip(配合
     * {@code MatrixQueryServiceImpl} 的 needNodeCrop 裁掉空 chip)。
     * <p>字段语义与 {@code MobileController.page /device/page} 的 server 字段对齐
     * (XML: {@code tmd.node_ip LIKE CONCAT('%', #{con.server}, '%')}),
     * 两端以"设备所属节点 IP"为查询口径。早期版本曾误将本字段实现为
     * mobile_arm_server.address 的 chip-level,后已纠正。
     * <p>多值语义:与 {@code MobileController.page} 不同,本字段为真正多查询 —
     * 任一 IP 命中即保留设备(OR);空集合 / 全空字符串视为未传,不过滤。
     * <p>兼容说明:支持 {@code "server":"10.13.1"} 单值入参与
     * {@code "server":["10.13.1","10.13.2"]} 数组入参,详见
     * {@link #setServer(Object)}。
     * <p>与 {@link #keyword} / {@link #deviceIp} 同属设备级,与分组字段 /
     * {@link #deviceStatuses} / {@link #deviceIdx} 独立可叠加;
     * 实现见 {@code MatrixQueryServiceImpl#filterDevicesByServer}。
     */
    private List<String> server;

    /**
     * 兼容 JSON {@code "server":"10.13"} 这类单值入参与 {@code ["10.13.1","10.13.2"]}
     * 数组入参;空 / 空白 / null 视为未传,字段保持 null。
     * <p>实现要点:参数声明为 {@link Object},Jackson 总会匹配到本 setter
     * (参数最宽),内部按 {@code instanceof} 分发,与 {@link #setDeviceStatuses(Object)}
     * 同模式 — 避免依赖 setter overload 解析;
     * Lombok 因为 {@code @Accessors(chain=true)} 生成的
     * {@code setServer(List<String>)} 返回 DTO 自身,与 String/Object setter
     * 共存时 Jackson 在某些版本下会优先匹配到链式 setter 并报"无法把 String 转为 List"。
     */
    public void setServer(Object value) {
        if (value == null) {
            this.server = null;
        } else if (value instanceof java.util.List<?> list) {
            java.util.List<String> v = new java.util.ArrayList<>(list.size());
            for (Object o : list) {
                v.add(o == null ? null : String.valueOf(o));
            }
            this.server = v;
        } else if (value instanceof String s) {
            if (s.isBlank()) {
                this.server = null;
            } else {
                this.server = new java.util.ArrayList<>(java.util.List.of(s.trim()));
            }
        } else {
            this.server = null;
        }
    }

    /**
     * 设备 IP(模糊):匹配 mobile_device.device_ip LIKE '%value%',纯内存匹配,无 DB IO,
     * 大小写不敏感。
     * <p>与 {@link #keyword} 语义重叠(后者已覆盖 device_ip),但作为单独字段可让前端在不做
     * 关键字搜索时直接按 IP 圈选,避免与名称 / 账号名模糊匹配串台。
     * <p>与分组字段 / {@link #deviceStatuses} / {@link #deviceIdx} 独立,可叠加;
     * 实现见 {@code MatrixQueryServiceImpl#filterDevicesByIp}。
     */
    private String deviceIp;

    /**
     * 计算"业务筛选项指纹":仅纳入 UI 上的过滤条件,
     * 忽略 {@code Page<ChipVO>} 继承的分页字段({@code current / size / orders})
     * 与 {@link #displayMode} 默认值。
     * <p>用于"保留视图"按 (name + 业务筛选项) 维度做去重:
     * 同 name 但筛选项不同的两条预设视为不同视图;
     * 不同 name 但筛选项相同的两条预设视为重复,保留最新一条。
     * <p>字段清单与 {@code MatrixController#isEmptyForSave} 对齐,
     * 任一处变动需同步修改。
     */
    public String fingerprint() {
        StringBuilder sb = new StringBuilder();
        appendIfPresent(sb, "kw", keyword);
        appendIfPresent(sb, "userName", userName);
        appendCollectionIfPresent(sb, "chipNodeIds", chipNodeIds);
        appendIfPresent(sb, "chipId", chipId);
        appendIfPresent(sb, "appId", appId);
        appendIfPresent(sb, "mirrorRegion", mirrorRegion);
        appendCollectionIfPresent(sb, "armChips", armChips);
        appendIfPresent(sb, "availability", availability);
        appendIfPresent(sb, "taskStatus", taskStatus);
        appendIfPresent(sb, "accountRisk", accountRisk);
        appendCollectionIfPresent(sb, "loginStatus", loginStatus);
        appendCollectionIfPresent(sb, "accountTags", accountTags);
        appendCollectionIfPresent(sb, "networkRegions", networkRegions);
        appendCollectionIfPresent(sb, "suiteIds", suiteIds);
        appendCollectionIfPresent(sb, "deviceIds", deviceIds);
        appendIfPresent(sb, "suiteId", suiteId);
        appendIfPresent(sb, "suiteName", suiteName);
        appendCollectionIfPresent(sb, "deviceStatuses", deviceStatuses);
        appendIfPresent(sb, "deviceIdx", deviceIdx);
        appendIfPresent(sb, "deviceIp", deviceIp);
        appendCollectionIfPresent(sb, "server", server);
        return sb.toString();
    }

    private static void appendIfPresent(StringBuilder sb, String key, Object value) {
        if (value == null) return;
        if (value instanceof CharSequence cs && cs.length() == 0) return;
        sb.append(key).append('=').append(value).append('|');
    }

    private static void appendCollectionIfPresent(StringBuilder sb, String key, java.util.Collection<?> value) {
        if (value == null || value.isEmpty()) return;
        sb.append(key).append('=').append(value).append('|');
    }

}