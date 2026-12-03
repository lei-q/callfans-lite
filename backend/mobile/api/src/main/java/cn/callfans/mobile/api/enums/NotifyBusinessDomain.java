package cn.callfans.mobile.api.enums;

/**
 * 通知业务域分类（用于前端按域分流渲染）。
 * <p>
 * 与 {@link MessageType}（USER / SYSTEM）正交：
 * <ul>
 *   <li>{@link MessageType} 描述「消息受众」——用户可见还是系统内部；</li>
 *   <li>{@link NotifyBusinessDomain} 描述「消息所属业务域」——前端按此字段决定路由到
 *       任务面板 / 设备面板 / 报表面板。</li>
 * </ul>
 * <p>
 * 设计目标：解决前端「一条 WS 连接接收多业务域消息」的分流需求。
 * 前端按 {@code businessDomain} 字段把消息分发到不同 UI 区域：
 * <ul>
 *   <li>{@link #TASK} → 任务面板（任务派发/完成/失败/超时/AIGC 结果）</li>
 *   <li>{@link #DEVICE} → 设备面板（设备分配/释放/上下线/APK 安装卸载）</li>
 *   <li>{@link #REPORT} → 报表面板（派发事件状态变更/项目生命周期）</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：枚举类放在 enums 包；命名 UpperCamelCase；魔法值统一收敛到枚举。
 *
 * @author lay
 * @since 2026-09-16
 */
public enum NotifyBusinessDomain {

    /** 任务域：任务派发、完成、失败、取消、超时、AIGC 绘画结果 */
    TASK("task"),

    /** 设备域：设备分配/释放/上下线/账号绑定、APK 安装/卸载结果 */
    DEVICE("device"),

    /** 报表域：派发事件状态变更、项目生命周期（结束/删除） */
    REPORT("report"),
    ;

    /** 业务域 code（推送帧 businessDomain 字段值，前端按此字符串分流） */
    private final String code;

    NotifyBusinessDomain(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
