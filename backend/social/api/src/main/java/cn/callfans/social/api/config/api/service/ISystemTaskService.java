package cn.callfans.social.api.config.api.service;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.dto.task.*;
import cn.callfans.social.api.config.api.vo.task.DownloadSystemTaskLogVO;
import cn.callfans.social.api.config.api.vo.task.TaskAddVO;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;
import java.util.Map;

public interface ISystemTaskService extends IService<SystemTask> {

    /**
     * 把任务素材（图片 / 视频）推送到设备本地目录，供 RPA 发帖使用。
     * <p>
     * 设备开机前后 IP 可能变化，必须在设备就绪后、RPA 下发前调用；
     * 若在派单阶段（设备尚未开机）推送，会连到旧 IP 上导致素材缺失。
     *
     * @param systemTask   任务（从 taskData 取 file / folder）
     * @param mobileDevice 执行设备（使用其最新 deviceIp）
     * @return 是否全部推送成功；非发帖类任务直接返回 true
     */
    boolean pushMaterialToDevice(SystemTask systemTask, MobileDevice mobileDevice);
    /**
     * 分页查询任务
     * @param taskPageDTO 分页参数
     * @return 结果
     */
    Page<JSONObject> findPage(TaskPageDTO taskPageDTO);

    Map<String, Long> failureSummary(TaskPageDTO criteria);

    /**
     * 保存任务
     * @param taskDTO 任务
     */
    TaskAddVO saveTaskAndExecute(TaskDTO taskDTO, Boolean ignoredExcuNow);

    /**
     * 保存任务
     * @param taskDTO 任务
     */
    TaskAddVO saveTaskAndExecute(TaskDTO taskDTO);

    /**
     * 立即执行任务
     *
     * @param taskDTO        任务参数
     * @param systemTask
     * @param systemTaskLogs
     */
    void executeNow(TaskDTO taskDTO, SystemTask systemTask, DynamicForm dynamicForm, List<SystemTaskLog> systemTaskLogs);

    /**
     * 批量删除任务
     * @param taskIds 任务id集合
     */
    void deleteBatchTask(List<String> taskIds);

    /**
     * 根据任务id查询任务
     * @param id 任务id
     * @return 结果
     */
    JSONObject getTaskById(String id);

    /**
     * 执行任务
     * @param taskPerformDTO 任务参数
     */
    void performTasks(TaskPerformDTO taskPerformDTO);


    /**
     * 计划任务查询应用和表单配置
     * @param systemTaskPlanDTO 查询参数
     * @return 结果
     */
    Page<JSONObject>  queryTaskPlanPage(SystemTaskPlanDTO systemTaskPlanDTO);

    /**
     * 更新任务
     * @param dto 更新参数
     */
    void updateBySystemTask(SystemTaskUpdateDTO dto);

    /**
     * 下载任务日志
     * @param taskLogDTO
     */
    List<DownloadSystemTaskLogVO> downloadTaskLog(DownloadTaskDTO taskLogDTO);
}
