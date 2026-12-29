package cn.callfans.social.api.config.api.dto.workstation;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 单台设备详情(右栏)。对应接口 {@code GET /social/workstation/matrix/devices/{id}}。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class DeviceDetailVO {
    /**
     * 设备本身的快照信息
     */
    private DeviceSnapshotVO device;

    /**
     * 代理信息
     */
    private BoundProxyVO proxy;

    /**
     * 芯片名称(mobile_arm_server.arm_name)
     */
    private String chipName;

    /**
     * 该设备的近期任务列表,来自 social_dispatch_job_task,按 trigger_time 倒序
     */
    private List<RecentTaskItemVO> recentTasks;

    /** 是否集群共享设备（来自其他节点） */
    private Boolean shared;

    /** 集群共享设备来源节点 id */
    private String sharedOwnerNodeId;

    /** 集群共享设备来源节点名称 */
    private String sharedOwnerNodeName;

    /** 集群共享设备来源节点是否在线 */
    private Boolean sharedOwnerOnline;

    /**
     * 设备快照,字段取自 mobile_device。
     */
    @Data
    @Accessors(chain = true)
    public static class DeviceSnapshotVO {
        /**
         * 设备主键,字符串防 JS 丢精度
         */
        private String id;

        /**
         * 设备编号(con_idx)
         */
        private String conIdx;

        /**
         * 设备宿主机 IP(device_ip)
         */
        private String deviceIp;

        /**
         * Android 系统版本(system_version)
         */
        private String androidVersion;

        /**
         * 设备型号(brand)
         */
        private String brand;

        /**
         * 设备地区
         */
        private String region;

        /**
         * 在线状态:ONLINE 或 device_status 原始值
         */
        private String online;

        /**
         * 该设备绑定的账号列表,按 ACCOUNT 模式装配(含 handle / avatarUrl / riskLevel)
         */
        private List<BoundAccountVO> accounts;

        /**
         * 连接 ip
         */
        private String connIp;

        /**
         * 连接端口
         */
        private String connPort;
    }

    /**
     * 近期任务条目,取自 social_system_task(近七天 create_time)。
     */
    @Data
    @Accessors(chain = true)
    public static class RecentTaskItemVO {
        /**
         * 任务主键(social_system_task.id)
         */
        private String taskId;

        /**
         * 任务状态名,取值同 TaskStatusEnum;为 null 时返回空串
         */
        private String taskStatus;

        /**
         * 任务创建时间(create_time)
         * <p>序列化为 "M-d HH:mm"(数字简化,前端直接渲染)
         */
        @JsonFormat(pattern = "MM-dd HH:mm")
        private LocalDateTime triggerTime;

        /**
         * 任务标题(social_system_task.title)
         */
        private String programName;

        /**
         * 任务所属应用 ID(social_system_task.app_id),字符串防 JS 丢精度
         */
        private String appId;

        /**
         * 应用名(social_application_management.application_name);查不到时回退 social_system_task.app_name
         */
        private String appName;

        /**
         * 应用图标(social_application_management.logo_path);查不到或无 logo 时为空串
         */
        private String appIcon;
    }

    @Data
    @Accessors(chain = true)
    public static class BoundProxyVO {
        /**
         * 代理id
         */
        private String proxyId;

        /**
         * 代理ip
         */
        private String proxyIp;

        /**
         * 代理区域
         */
        private String proxyArea;
    }
}