package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@TableName("social_dispatch_event_device")
@AllArgsConstructor
@NoArgsConstructor
public class DispatchEventDevice extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 关联项目id
     */
    private Long projectId;
    /**
     * 关联调度事件id
     */
    private Long eventId;
    /**
     * 关联设备id
     */
    private Long deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;
}
