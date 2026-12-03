package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import lombok.Data;

@Data
public class ProjectDeviceQueryDTO extends Page<DispatchDevicePool> {

    /**
     * 项目ID
     */
    private String projectId;

    /**
     * 账号状态 空闲 蓝色/活动中 绿色/队列中 黄色/禁用 灰色/异常状态 红色
     */
    private ProjectAccountStatusEnum accountStatus;

    /**
     * 事件ID
     */
    private String eventId;

    @Override
    public DispatchDevicePool toEntity() {
        return super.convert2entity(this, DispatchDevicePool.class);
    }
}
