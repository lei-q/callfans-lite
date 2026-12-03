package cn.callfans.social.api.config.api.service.dispatch;

import cn.callfans.social.api.config.api.dto.dispatch.*;
import cn.callfans.social.api.config.api.vo.dispatch.*;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;

public interface DispatchCoreService {
    /**
     * 新增项目
     *
     * @param dto 新增项目参数
     */
    String add(ProjectAddDTO dto);

    /**
     * 编辑项目
     *
     * @param dto 编辑项目参数
     */
    void edit(ProjectEditDTO dto);

    /**
     * 项目分页
     *
     * @param dto 项目分页参数
     * @return 项目分页结果
     */
    Page<ProjectPageVO> page(ProjectPageDTO dto);

    /**
     * 删除项目
     *
     * @param projectId 项目ID
     */
    void delete(String projectId);

    /**
     * 项目详情
     *
     * @param projectId 项目ID
     * @return 项目详情
     */
    ProjectPageVO detail(String projectId);

    /**
     * 查询项目设备池
     *
     * @param dto 查询参数
     * @return 设备池
     */
    Page<ProjectDevicePoolVO> queryDevicePool(ProjectDevicePoolQueryDTO dto);

    /**
     * 移除任务
     *
     * @param dto 移除任务参数
     */
    void removeTask(ProjectRemoveTaskDTO dto);

    /**
     * 分配挂载
     *
     * @param dto 分配挂载参数
     */
    void allocate(ProjectAllocateDTO dto);

    /**
     * 暂停任务
     *
     * @param dto 暂停任务参数
     */
    void pauseTask(ProjectStopTaskDTO dto);

    /**
     * 新增事件
     *
     * @param dto 新增事件参数
     */
    DispatchEventVO addEvent(DispatchEventAddDTO dto);

    /**
     * 删除事件
     *
     * @param dto 删除事件参数
     */
    void deleteEvent(DispatchEventDelDTO dto);

    /**
     * 修改事件
     *
     * @param dto 修改事件参数
     */
    void updateEvent(DispatchEventUpdateDTO dto);

    /**
     * 批量编辑事件
     *
     * @param dto 批量编辑事件参数
     * @return 被跳过事件（终态）的说明；无跳过返回 null
     */
    String batchUpdateEvent(DispatchEventBatchUpdateDTO dto);

    /**
     * 撤回最近一次操作
     *
     * @param projectId 项目ID
     */
    /** @return true=执行了撤销；false=undo 栈为空（无可撤销的操作） */
    boolean revokeEvent(String projectId);

    /**
     * 项目开始
     *
     * @param projectId 项目ID
     */
    void start(String projectId);

    /**
     * 事件暂停
     *
     * @param eventId 事件ID
     */
    void stopEvent(String eventId);

    /**
     * 项目终止
     *
     * @param projectId 项目ID
     */
    void terminate(String projectId);

    /**
     * 事件继续
     *
     * @param eventId 事件ID
     */
    void continueEvent(String eventId);

    /**
     * 事件终止：停止所有任务和job调度，状态设为已结束
     *
     * @param eventId 事件ID
     */
    void TerminationEvent(String eventId);

    /**
     * 刷新运行次数
     *
     * @param dto 刷新运行次数参数
     */
    String refreshRunCount(ProjectRefreshDTO dto);

    /**
     * 获取待命池设备
     *
     * @param dto 参数
     * @return 设备列表
     */
    Page<DevicePoolVO> getDevicePool(ProjectDeviceQueryDTO dto);

    /**
     * 根据事件查询设备待命池列表
     *
     * @param dto 查询参数
     * @return 设备列表
     */
    Page<DevicePoolVO> queryDevicePoolByEvent(ProjectDeviceByEventQueryDTO dto);

    /**
     * 获取设备状态数量
     *
     * @param dto 项目ID
     * @return 设备状态数量
     */
    DeviceStatusNumVO getDeviceStatusNum(ProjectDeviceQueryDTO dto);

    /**
     * 修改水位（单值 DTO，兼容旧接口）
     *
     * @param dto 修改水位参数
     */
    void updateWaterLevel(DispatchWaterLevelUpdateDTO dto);

    /**
     * 批量更新水位阶梯配置 —— 支持"水位阶梯增长"语义。
     * <p>
     * 完全替换语义：本次提交的项目阶梯配置会替换该项目所有旧阶梯点。
     *
     * @param dto 阶梯配置（项目ID + 固定配置 + 阶梯点列表）
     */
    void addWaterLevelSteps(DispatchWaterLevelStepsUpdateDTO dto);

    /**
     * 移除单个水位阶梯点 —— 按子表主键 ID 逻辑删除。
     * <p>
     * 对应 {@code social_dispatch_water_level_config_det} 一行写 {@code deleted=1}。
     * 幂等：id 不存在或已删 → 静默忽略。历史明细保留,detail 接口下次查询时不再返回该行。
     *
     * @param dto 子表阶梯点主键 ID
     */
    void removeWaterLevelStep(DispatchWaterLevelStepDelDTO dto);

    /**
     * 事件和设备解绑
     *
     * @param dto 解绑参数
     */
    void unbind(DispatchUnbindDTO dto);

    /**
     * 查询项目配置字段
     *
     * @param projectId 项目ID
     * @return 项目配置字段
     */
    List<ProjectConfigVO> queryProjectConfig(String projectId);

    /**
     * 数据统计
     *
     * @param projectId 项目ID
     * @return 数据统计
     */
    DataStatisticsVO dataStatistics(String projectId);

    /**
     * 查询项目列表
     *
     * @param dto 查询参数
     * @return 项目列表
     */
    List<ProjectPageVO> queryList(ProjectListDTO dto);

    /**
     * 查询事件列表
     *
     * @param dto 查询参数
     * @return 事件列表
     */
    List<DispatchEventVO> queryEventList(DispatchEventQueryDTO dto);

    /**
     * 查询项目执行时间
     *
     * @param projectId 项目ID
     * @return 项目时间信息
     */
    ProjectTimeVO queryProjectTime(String projectId);

    /**
     * 暂停项目
     *
     * @param dto 暂停项目参数
     */
    void pauseProject(ProjectDelOrQueryDTO dto);

    /**
     * 继续项目
     *
     * @param projectId 项目ID
     */
    void continueProject(String projectId);

    /**
     * 清空项目事件
     *
     * @param projectId 项目ID
     */
    void clearEvent(String projectId);

    /**
     * 屏幕 Dominance
     *
     * @param dto 事件ID
     */
    void screenDominance(DispatchEventDelDTO dto);

    /**
     * 取消霸屏：结束当前正在执行的RPA任务，重置霸屏状态
     *
     * @param dto 事件ID
     */
    void cancelScreenDominance(DispatchEventDelDTO dto);

    /**
     * 检测标签设备
     * @param dto 参数
     * @return 是否匹配
     */
    boolean checkLabelDevice(DispatchCheckLabelDTO dto);

    /**
     * 查询设备池标签
     *
     * @param dto 参数
     * @return 标签列表
     */
    List<DevicePoolLabelVO> queryDevicePoolLabel(ProjectDelOrQueryDTO dto);

    /**
     * 查询项目级默认策略（behaviorStrategy / riskStrategy / contentStrategy；未保存过则返回常量默认）。
     */
    java.util.Map<String, Object> queryProjectStrategy(String projectId);

    /**
     * 保存项目级默认策略（仅对之后新建的事件生效；风控失败率阈值非法值回落默认）。
     */
    void saveProjectStrategy(String projectId, java.util.Map<String, Object> strategy);

    /**
     * 复制项目（配置/设备池/默认策略/时间轴事件），返回新项目 id。
     */
    String copyProject(String projectId, String projectName);

    /**
     * 重做（撤销的反向操作）；栈空时无操作。
     */
    /** @return true=执行了重做；false=redo 栈为空（无可重做的操作） */
    boolean redoEvent(String projectId);
}
