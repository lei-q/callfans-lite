package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_event_strategy", autoResultMap = true)
public class EventStrategy extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 关联事件ID
     */
    private Long eventId;
    /**
     * 策略类型 行为策略、内容策略、风险策略
     */
    private EventStrategyEnum strategyType;
    /**
     * 策略参数
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> content;

    /**
     * 是否霸屏
     */
    private Boolean isFullScreen;

    /**
     * 失败次数（用于计算事件级失败率，分母为 DispatchEvent.totalDevices）
     */
    private Integer failureCount;
}
