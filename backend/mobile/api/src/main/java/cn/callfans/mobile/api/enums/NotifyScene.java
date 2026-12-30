package cn.callfans.mobile.api.enums;

import cn.callfans.commons.utils.EmptyUtil;

/**
 * 通知场景枚举（消除魔法值）。
 * <p>
 * 所有业务方调用 {@code NotifyFacade.notify(scene, ...)} 时必须传入本枚举常量，
 * 禁止使用字符串硬编码场景。新增场景只需在本枚举追加一行，监听器/门面 0 修改（开闭原则）。
 * <p>
 * 枚举携带三个维度信息，分别服务不同消费者：
 * <ul>
 *   <li>{@link #messageType}：消息受众（USER/SYSTEM）——给后端过滤「是否落 system_notify 表」用；</li>
 *   <li>{@link #businessDomain}：业务域（TASK/DEVICE/REPORT）——给前端按域分流渲染用；</li>
 *   <li>{@link #resultText}：结果中文描述（成功/失败/完成/取消/超时等）——前端直接展示，无需自行根据 sceneCode 映射；</li>
 * </ul>
 * <p>
 * 业务域分组：
 * <ul>
 *   <li>APK_*（APK 安装/卸载结果）→ {@link NotifyBusinessDomain#DEVICE}：APK 装在设备上，归设备面板</li>
 *   <li>TASK_*（任务派发/完成/失败/取消/超时）→ {@link NotifyBusinessDomain#TASK}</li>
 *   <li>DEVICE_*（设备分配/释放/上下线/账号绑定）→ {@link NotifyBusinessDomain#DEVICE}</li>
 *   <li>DISPATCH_EVENT_*（派发事件状态变更）→ {@link NotifyBusinessDomain#REPORT}</li>
 *   <li>PROJECT_*（项目生命周期）→ {@link NotifyBusinessDomain#REPORT}</li>
 *   <li>AIGC_*（AIGC 绘画任务结果）→ {@link NotifyBusinessDomain#TASK}：AIGC 本质是任务，归任务面板</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：禁止魔法值；枚举类必须放在 enums 包；命名使用 UpperCamelCase。
 *
 * @author lay
 * @since 2026-08-23
 */
public enum NotifyScene {

    // ============ APK 安装/卸载 → 设备域 ============
    APK_INSTALL_SUCCESS("apk_install_success", MessageType.USER, NotifyBusinessDomain.DEVICE, "安装成功"),
    APK_INSTALL_FAILED("apk_install_failed", MessageType.USER, NotifyBusinessDomain.DEVICE, "安装失败"),
    APK_UNINSTALL_SUCCESS("apk_uninstall_success", MessageType.USER, NotifyBusinessDomain.DEVICE, "卸载成功"),
    APK_UNINSTALL_FAILED("apk_uninstall_failed", MessageType.USER, NotifyBusinessDomain.DEVICE, "卸载失败"),

    // ============ 任务执行 → 任务域 ============
    TASK_DISPATCHED("task_dispatched", MessageType.USER, NotifyBusinessDomain.TASK, "已派发"),
    TASK_QUEUED("task_queued", MessageType.USER, NotifyBusinessDomain.TASK, "排队中"),
    TASK_STARTED("task_started", MessageType.USER, NotifyBusinessDomain.TASK, "开始执行"),
    TASK_COMPLETED("task_completed", MessageType.USER, NotifyBusinessDomain.TASK, "执行成功"),
    TASK_FAILED("task_failed", MessageType.USER, NotifyBusinessDomain.TASK, "执行失败"),
    TASK_CANCELED("task_canceled", MessageType.USER, NotifyBusinessDomain.TASK, "已取消"),
    TASK_TIMEOUT("task_timeout", MessageType.USER, NotifyBusinessDomain.TASK, "执行超时"),

    // ============ 设备相关 → 设备域 ============
    DEVICE_ASSIGNED("device_assigned", MessageType.USER, NotifyBusinessDomain.DEVICE, "已分配"),
    DEVICE_RELEASED("device_released", MessageType.USER, NotifyBusinessDomain.DEVICE, "已释放"),
    DEVICE_OFFLINE("device_offline", MessageType.SYSTEM, NotifyBusinessDomain.DEVICE, "离线"),
    DEVICE_ACCOUNT_BOUND("device_account_bound", MessageType.USER, NotifyBusinessDomain.DEVICE, "绑定成功"),
    DEVICE_ACCOUNT_UNBOUND("device_account_unbound", MessageType.USER, NotifyBusinessDomain.DEVICE, "解绑成功"),

    // ============ 派发事件 → 报表域 ============
    DISPATCH_EVENT_STARTED("dispatch_event_started", MessageType.SYSTEM, NotifyBusinessDomain.REPORT, "开始执行"),
    DISPATCH_EVENT_FINISHED("dispatch_event_finished", MessageType.SYSTEM, NotifyBusinessDomain.REPORT, "执行完成"),
    DISPATCH_EVENT_FAILED("dispatch_event_failed", MessageType.SYSTEM, NotifyBusinessDomain.REPORT, "执行失败"),

    // ============ 项目生命周期 → 报表域 ============
    PROJECT_FINISHED("project_finished", MessageType.SYSTEM, NotifyBusinessDomain.REPORT, "已完成"),
    PROJECT_DELETED("project_deleted", MessageType.SYSTEM, NotifyBusinessDomain.REPORT, "已删除"),

    // ============ AIGC 绘画 → 任务域 ============
    AIGC_TASK_COMPLETED("aigc_task_completed", MessageType.USER, NotifyBusinessDomain.TASK, "完成"),
    AIGC_TASK_FAILED("aigc_task_failed", MessageType.USER, NotifyBusinessDomain.TASK, "失败"),

    // ============ 集群共享 → 设备域 ============
    CLUSTER_NODE_OFFLINE("cluster_node_offline", MessageType.USER, NotifyBusinessDomain.DEVICE, "节点离线"),
    CLUSTER_NODE_ONLINE("cluster_node_online", MessageType.USER, NotifyBusinessDomain.DEVICE, "节点上线"),
    CLUSTER_DEVICE_USED("cluster_device_used", MessageType.USER, NotifyBusinessDomain.DEVICE, "共享设备被执行任务"),
    CLUSTER_PEER_REMOVED("cluster_peer_removed", MessageType.USER, NotifyBusinessDomain.DEVICE, "节点已移除"),
    ;

    /** 场景 code（用于日志/DB 字段，唯一标识一个场景） */
    private final String code;

    /** 消息类型：USER 用户可见 / SYSTEM 系统内部 */
    private final MessageType messageType;

    /** 业务域：前端按此字段分流到不同 UI 区域 */
    private final NotifyBusinessDomain businessDomain;

    /** 结果中文描述（前端直接展示，如「安装成功」「执行失败」） */
    private final String resultText;

    NotifyScene(String code, MessageType messageType, NotifyBusinessDomain businessDomain, String resultText) {
        this.code = code;
        this.messageType = messageType;
        this.businessDomain = businessDomain;
        this.resultText = resultText;
    }

    public String getCode() {
        return code;
    }

    public MessageType getMessageType() {
        return messageType;
    }

    public NotifyBusinessDomain getBusinessDomain() {
        return businessDomain;
    }

    public String getResultText() {
        return resultText;
    }

    /**
     * 根据 code 反查枚举（用于监听器/反序列化场景）。
     *
     * @param code 场景 code
     * @return 对应枚举；code 为空或未匹配返回 null
     */
    public static NotifyScene ofCode(String code) {
        if (EmptyUtil.isNullOrEmpty(code)) return null;
        for (NotifyScene scene : values()) {
            if (scene.code.equals(code)) return scene;
        }
        return null;
    }
}
