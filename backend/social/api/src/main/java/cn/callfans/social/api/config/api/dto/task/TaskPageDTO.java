package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.SystemTask;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class TaskPageDTO extends Page<SystemTask> {

    /**
     * 主键id
     */
    private String id;
    /**
     * 应用ID
     */
    private List<String> appIds;

    /**
     * 任务标题
     */
    private String title;

    /**
     * 任务类型
     */
    private List<Long> taskTypeIds;

    /**
     * 分组id
     */
    private String groupId;

    /**
     * 账号分组ID
     */
    private String accGroupId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 任务状态
     */
    private String taskStatus;

    /**
     * 失败原因关键字
     */
    private String failReason;
    private String failureCategory;

    /**
     * 开始时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime endTime;

    /**
     * 时间范围
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private List<LocalDateTime> executionTimeRange;

    /**
     * 应用功能id
     */
    private String programId;
    /**
     * 账号
     */
    private String accName;

    /**
     * 用户名
     */
    private String userName;

    /**
     * 所属项目（用于筛选任务归属）：
     * <ul>
     *     <li>{@code null} —— 忽略该条件</li>
     *     <li>{@code 0} —— 日常任务（{@code social_system_task.project_id} 为空）</li>
     *     <li>非零 —— 调度中心项目 id（按 {@code project_id = ?} 精确匹配）</li>
     * </ul>
     */
    private Long projectAffiliation;

    /**
     * 设备id
     */
    private List<String> deviceIds;

    /**
     * 任务 id 多选。
     * <p>走 {@code id IN (...)} 过滤;与其它筛选项 {@code AND} 组合。
     * <p>三种语义:
     * <ul>
     *   <li>{@code null} / 空集合 —— 忽略该条件;</li>
     *   <li>含至少 1 个非空字符串 —— IN 过滤,空串/纯空白串静默丢弃;</li>
     *   <li>原始输入非空但全部是空串/纯空白 —— 视为"用户明确指定过滤但无匹配",返空分页
     *       (与矩阵总览 {@code chipNodeIds} 修复对称,避免"条件不成立却返回全量")。</li>
     * </ul>
     */
    private List<String> taskIds;


    @Override
    public SystemTask toEntity() {
        return super.convert2entity(this, SystemTask.class);
    }
}
