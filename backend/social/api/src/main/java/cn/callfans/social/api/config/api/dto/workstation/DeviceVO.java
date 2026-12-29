package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 设备视图模型。所有 ID 字段为 String,防止 JS Number 丢精度。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class DeviceVO {
    /** 设备主键,字符串防 JS 丢精度 */
    private String id;

    /** 设备编号(mobile_device.con_idx) */
    private String conIdx;

    /** 设备型号(mobile_device.device_mode) */
    private String deviceModel;

    /** 设备宿主机 IP(mobile_device.device_ip) */
    private String deviceIp;

    /** 设备状态:ONLINE / OFFLINE,直接取 mobile_device.device_status 简化判定 */
    private DeviceStateEnum effectiveStatus;

    /** Android 版本(DEVICE_INFO 显示模式专用) */
    private String androidVersion;

//    /**
//     * 今日任务全量列表(所有状态:BE_EXECUTED / IN_EXECUTION / SUCCESS / FAIL / CANCEL /
//     * TIMEOUT / IN_QUEUE),来自 social_system_task。
//     * 上限 100 条;没有今日任务时为空列表(非 null),前端按"无任务"渲染。
//     * <p>设备卡底部单选徽标通过 {@link #taskSummary#getBadge()} 读取,具体任务名/时间/
//     * 失败数由前端从本列表自行聚合。
//     */
//    private List<DeviceTaskItemVO> tasks;

    /** 账号绑定(根据 displayMode 裁剪字段) */
    private List<BoundAccountVO> accounts;

    /** 网络摘要(仅 NETWORK 模式填充) */
    private NetworkSummaryVO network;

    /**
     * 是否被人工锁定(mobile_device.is_lock,varchar(20) default '0',业务上按 Boolean 解析)。
     * <p>true 表示该设备已被运维标记为锁定/隔离/不可用,前端可据此做禁用样式或悬停提示。
     * <p>矩阵总览所有展示模式(BINDING/ACCOUNT/NETWORK/NOTIFICATION/DEVICE_INFO)统一返回,
     * 避免前端在切模式时再发额外请求。
     */
    private Boolean isLock;

    /**
     * 当前用户对该设备是否有权限查看(基于 mobile_device_org 表)。
     * <p>派生口径:mobile_device_org.user_id = 当前登录用户(且 deleted=0)。
     * <ul>
     *   <li>true  —— 当前用户已被分配该设备,可看到完整信息(含账号、网络等敏感字段)</li>
     *   <li>false —— 当前用户未被分配该设备,卡片底色置灰、模糊处理,仅展示设备槽位与占用</li>
     * </ul>
     */
    private Boolean hasPermission;

    /**
     * 设备运行时状态(右上角运行状态)。叠加在老的 {@link #effectiveStatus} 上,
     * 后续由前端渐进迁移;老的 effectiveStatus(DeviceStateEnum)字段保留以兼容旧前端。
     */
    private DeviceRuntimeStatusVO runtime;

    /**
     * 设备可用性(整卡底色·不可用)+ 不可用原因列表。
     */
    private DeviceAvailabilityVO availability;

    /**
     * 设备任务摘要(卡片底部五态:异常 / 执行中 / 待执行 / 已完成 / 空闲)。
     * <p>老的 {@link #taskStatus} 字段保留以兼容旧前端。
     */
    private DeviceTaskSummaryVO taskSummary;

    /**
     * 设备卡右上角"提示"文案(后端已翻译为当前 locale,格式 "label: 说明"),命中即停(短路单值)。
     * <p>三种原因都独立于设备 runtime 状态(不判断关机/开机),按以下优先级命中:
     * <ol>
     *   <li>未新机: {@code mobile_device.deployed != true} → device.corner.hint.not.refreshed</li>
     *   <li>无代理: 设备不在已启用代理 phoneId 集合内 → device.corner.hint.no.proxy</li>
     *   <li>无响应: ADB 不通 → device.corner.hint.adb.unresponsive</li>
     * </ol>
     * <p>全绿时为 {@code null};前端仅需判断非空即显示问号 + hover 该文案。
     * <p>文案 key {@code device.corner.hint.*} 与 {@code availability.reason.*} 不同源,
     * 避免污染设备卡整卡底色 UnavailableReasonEnum 的原有展示。
     */
    private String cornerHintText;

    /**
     * 芯片类型编码(mobile_arm_server.chip_code),取值与 {@code ArmChipEnum#name()} 一致
     * (如 {@code ARM_3588} / {@code AIBOX_L02} / {@code CLOUD_PHONE})。
     * <p>与筛选项 {@code armChips}、芯片树 {@code chip} 同一口径,前端可直接回传筛选;
     * 节点找不到对应 ARM 服务器时为空串。
     */
    private String chipCode;

    /** 是否集群共享设备（来自其他节点） */
    private Boolean shared;

    /** 集群共享设备来源节点 id */
    private String sharedOwnerNodeId;

    /** 集群共享设备来源节点名称 */
    private String sharedOwnerNodeName;

    /** 集群共享设备来源节点是否在线 */
    private Boolean sharedOwnerOnline;
}