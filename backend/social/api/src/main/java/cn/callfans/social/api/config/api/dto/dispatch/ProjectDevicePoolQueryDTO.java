package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;

import java.util.List;

@Data
public class ProjectDevicePoolQueryDTO extends Page<DispatchDevicePool> {

    /**
     * 项目id
     */
    private String projectId;

    /**
     * 应用id
     */
    private String appId;

    /**
     * 条件(支持 设备编号,设备分组，设备ip，用户名称，用户昵称)
     */
    private String condition;

    /**
     * 设备状态
     */
    private DeviceStateEnum deviceStatus;

    /**
     * 任务状态
     */
    private TaskStatusEnum eventTaskStatus;

    /**
     * 标签id集合
     */
    private List<String> tagId;

    /**
     * 健康过滤。默认关闭：开启后会 fork curl + adb 在 parallelStream 内做冷路径探测,
     * 重启后第一次查询因为 libc / ForkJoinPool / TLS 链路冷启动全 false → 0 条返回。
     * 默认 false 让列表页直接拿结果,需要时前端显式传 true。
     */
    private Boolean healthFilter = false;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;

    /**
     * 事件关联项目id
     */
    private String eventProjectId;

    /**
     * 分组id集合
     */
    private List<String> suiteIds;

    @Override
    public DispatchDevicePool toEntity() {
        return super.convert2entity(this, DispatchDevicePool.class);
    }
}
