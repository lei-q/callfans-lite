package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import lombok.Data;

@Data
public class ProjectDeviceByEventQueryDTO extends Page<DispatchDevicePool> {

    /**
     * 事件id
     */
    private String eventId;

    @Override
    public DispatchDevicePool toEntity() {
        return super.convert2entity(this, DispatchDevicePool.class);
    }
}
