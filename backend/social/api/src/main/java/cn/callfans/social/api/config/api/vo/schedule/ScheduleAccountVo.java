package cn.callfans.social.api.config.api.vo.schedule;

import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import cn.callfans.social.api.config.api.vo.plan.PlanScheduleVo;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.type.JdbcType;

import java.util.Map;


/**
 * @描述：账号下日程信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月26日 9:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ScheduleAccountVo extends PlanScheduleVo {
    /**
     * 归属账号编号
     */
    private String accountId;
    /**
     * 用户昵称
     */
    private String nickName;
    /**
     * 设备IP
     */
    private String deviceIp;



    /**
     * 用户账号
     */
    private String appAccount;

    /**
     * 设备ID（用于设备重启任务）
     */
    private Long deviceId;

    /**
     * 任务分类（NORMAL-普通任务，DEVICE_RESTART-设备重启任务）
     */
    private String taskCategory;

    /**
     * 父任务ID（SystemTask.id，一次日程触发的总任务）
     */
    private String parentId;

    /**
     * 子任务ID（SystemTaskLog.id，当前账号/设备维度的实际执行任务）
     */
    private String taskId;

    /**
     * 持续时间
     */
    private Integer durationTime;
    /**
     * 任务数据
     */
    @Setter
    @Getter
    @TableField(typeHandler = MapJsonTypeHandler.class, jdbcType = JdbcType.JAVA_OBJECT)
    private Map<String,Object> taskData;

    public Object getTaskData() {
        if (null != this.get("task_data")) {
            return this.get("task_data");
        }
        return null;
    }

    public String getAccountId() {
        if (null != this.get("accountId")) {
            return this.get("accountId").toString();
        }
        return accountId;
    }

    public String getNickName() {
        if (null != this.get("nickName")) {
            return this.get("nickName").toString();
        }
        return nickName;
    }

    public String getDeviceIp() {
        if (null != this.get("deviceIp")) {
            return this.get("deviceIp").toString();
        }
        return deviceIp;
    }
}
