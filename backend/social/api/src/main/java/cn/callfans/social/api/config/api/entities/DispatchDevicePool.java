package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_device_pool")
public class DispatchDevicePool extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 项目ID
     */
    private Long projectId;
    /**
     * 设备ID
     */
    private String deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 账号ID
     */
    private String accountId;
    /**
     * 账号名称
     */
    private String accountName;
    /**
     * 账号状态 空闲 蓝色/活动中 绿色/队列中 黄色/禁用 灰色/异常状态 红色
     */
    private ProjectAccountStatusEnum accountStatus = ProjectAccountStatusEnum.IDLE;
    /**
     * 运行次数
     */
    private Integer operationNum = 0;
}
