package cn.callfans.social.api.config.api.vo.template;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
@Builder
public class TemplateLibraryVO{
    /**
     * 主键id
     */
    private String id;

    /**
     * 模板名称
     */
    private String templateName;

    /**
     * 触发时间
     */
    private String triggerTime;

    /**
     * 上次执行结束时间
     */
    private LocalDateTime lastEndTime;

    /**
     * 执行次数
     */
    private Integer executionTimes;

    /**
     * 模板状态
     */
    private Integer templateStatus;

    /**
     * 模板组件集合
     */
    private List<Map<String, Object>> assembles;

    /**
     * 模板连接
     */
    private List<Object> connections;


    @Builder
    public TemplateLibraryVO(String id, String templateName, String triggerTime, LocalDateTime lastEndTime, Integer executionTimes, Integer templateStatus,List<Map<String, Object>> assembles,List<Object> connections) {
        this.id = id;
        this.templateName = templateName;
        this.triggerTime = triggerTime;
        this.lastEndTime = lastEndTime;
        this.executionTimes = executionTimes;
        this.templateStatus = templateStatus;
        this.assembles = assembles;
        this.connections = connections;
    }
}
