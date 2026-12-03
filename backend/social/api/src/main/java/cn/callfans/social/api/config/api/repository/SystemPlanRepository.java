package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.dto.account.AccountBatchJoinPlanDTO;
import cn.callfans.social.api.config.api.dto.account.AccountJoinPlanDTO;
import cn.callfans.social.api.config.api.dto.plan.*;
import cn.callfans.social.api.config.api.vo.plan.PlanAccountsVo;
import cn.callfans.social.api.config.api.vo.plan.PlanDetailVo;
import cn.callfans.social.api.config.api.vo.plan.PlanPageVo;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;

/**
 * @描述：计划任务组件
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface SystemPlanRepository extends BaseRepository<SystemPlan> {

    /**
     * 新增或更新任务计划
     * @param systemPlan
     * @return
     */
    String addOrUpdateSystemPlan(PlanUpdDTO systemPlan);

    /**
     * 计划任务分页查询
     * @param pageDto
     * @return
     */
    IPage<PlanPageVo> pageSystemPlan(PlanPageDTO pageDto);

    /**
     * 获取计划下账号分页查询
     * @param pageDto
     * @return
     */
    Page<PlanAccountsVo> pageAccountSystemPlan(PlanAccountPageDTO pageDto);
    /**
     * 获取计划下账号分页查询
     * @param pageDto
     * @return
     */
    IPage<PlanAccountsVo> pageAccountJoinSystemPlan(PlanAccountJoinPageDTO pageDto);
    /**
     * 账号页面计划分页查询
     * @param pageDto
     * @return
     */
    IPage<PlanPageVo> accountPlanPage(PlanPageDTO pageDto);

    /**
     * 获取计划详情
     * @param detailDTO 计划
     * @return
     */
    PlanDetailVo getPlanDetailByPlanIdAndTime(PlanDetailDTO detailDTO);

    /**
     * 获取计划下关联的账号编号集合
     * @param planId 计划编号
     * @return
     */
    PlanAccountListDTO getPlanAccounts(String planId);


    /**
     * 新建账号计划关联关系
     * @param joinPlanDTO
     */
    void addOrUpdatePlanRel(AccountJoinPlanDTO joinPlanDTO);

    /**
     * 批量新建账号计划关联关系
     * @param joinPlanDTO
     */
    void batchAddPlanRel(AccountBatchJoinPlanDTO joinPlanDTO);

    /**
     * 退出计划
     * @param rltIds
     */
    void quitPlan(List<String> rltIds);

    /**
     * 启用或停用计划
     * @param dto 计划编号
     */
    void startOrStopJobTask(PlanDisOrEnableDTO dto);

    /**
     * 复制计划及计划下任务
     * @param planId
     * @return
     */
    Long copyPlanByPlanId(String planId);

    /**
     * 批量删除计划
     * @param planIds 计划编号
     */
    void delBatchPlan(List<String> planIds);

    /**
     * 账号加入计划
     * @param dto 账号编号
     */
    void joinPlan(AccountJoinPlansDTO dto);

    /**
     * 账号退出计划
     * @param accountId 账号编号
     */
    void quitAccountPlan(String accountId);
}
