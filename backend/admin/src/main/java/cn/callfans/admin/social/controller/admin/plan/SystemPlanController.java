package cn.callfans.admin.social.controller.admin.plan;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.plan.*;
import cn.callfans.social.api.config.api.repository.SystemPlanRepository;
import cn.callfans.social.api.config.api.vo.plan.PlanAccountsVo;
import cn.callfans.social.api.config.api.vo.plan.PlanDetailVo;
import cn.callfans.social.api.config.api.vo.plan.PlanPageVo;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;


/**
 * 系统计划 前端控制器
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
@RestController
@RequestMapping("/social/system-plan")
public class SystemPlanController {

    private final Logger logger = LoggerFactory.getLogger(SystemPlanController.class);

    @Resource
    private SystemPlanRepository planRepository;


    /**
     * 一键启停用账号计划
     *
     * @param planDto 启停参数
     * @return 操作结果
     */
    @PutMapping({"/publish"})
    public AjaxResult<?> enable(@RequestBody PlanDisOrEnableDTO planDto) {
        logger.info("开始操作计划状态：req:{}", planDto);
        planRepository.startOrStopJobTask(planDto);
        logger.info("操作计划状态结束");
        return AjaxResult.success();
    }

    /**
     * 更新计划信息
     *
     * @param updDto 计划更新参数
     * @return 计划id
     */
    @PostMapping("update")
    public AjaxResult<String> update(@Valid @RequestBody PlanUpdDTO updDto) {
        logger.info("开始更新任务计划,req:[{}]", JSON.toJSONString(updDto));
        String planId = planRepository.addOrUpdateSystemPlan(updDto);
        logger.info("更新任务计划完成");
        return AjaxResult.success(planId);
    }

    /**
     * 计划分页列表
     *
     * @param pageDto 计划分页查询参数
     * @return 计划分页结果
     */
    @DataScope
    @GetMapping("/page")
    public AjaxResult<IPage<PlanPageVo>> page(PlanPageDTO pageDto) {
        logger.info("开始查询任务计划分页，req: [{}]", JSON.toJSONString(pageDto));
        IPage<PlanPageVo> result = planRepository.pageSystemPlan(pageDto);
        logger.info("查询任务计划分页结束");
        return AjaxResult.success(result);
    }

    /**
     * 计划维度账号信息分页列表
     *
     * @param pageDto 计划账号分页查询参数
     * @return 账号分页结果
     */
    @DataScope
    @GetMapping("/account/page")
    public AjaxResult<IPage<PlanAccountsVo>> accountPage(PlanAccountPageDTO pageDto) {
        logger.info("开始查询计划下账号分页，req: [{}]", JSON.toJSONString(pageDto));
        IPage<PlanAccountsVo> result = planRepository.pageAccountSystemPlan(pageDto);
        logger.info("查询计划下账号分页结束");
        return AjaxResult.success(result);
    }

    /**
     * 计划维度账号信息分页列表(计划相关)
     *
     * @param pageDto 计划账号加入分页查询参数
     * @return 加入计划的账号分页结果
     */
    @GetMapping("/join/page")
    public AjaxResult<IPage<PlanAccountsVo>> accountJoinPlanPage(PlanAccountJoinPageDTO pageDto) {
        logger.info("开始查询计划下账号分页，req: [{}]", JSON.toJSONString(pageDto));
        IPage<PlanAccountsVo> result = planRepository.pageAccountJoinSystemPlan(pageDto);
        logger.info("查询计划下账号分页结束");
        return AjaxResult.success(result);
    }


    /**
     * 计划详情
     *
     * @param detailDTO 计划详情查询参数
     * @return 计划详情
     */
    @GetMapping("/detail")
    public AjaxResult<PlanDetailVo> detail(PlanDetailDTO detailDTO) {
        logger.info("开始获取计划详情req: [{}]", JSON.toJSONString(detailDTO));
        PlanDetailVo plan = planRepository.getPlanDetailByPlanIdAndTime(detailDTO);
        logger.info("获取计划详情结束 : [{}]", JSON.toJSONString(plan));
        return AjaxResult.success(plan);
    }


    /**
     * 获取计划下账号信息主键集合
     *
     * @param planId 计划编号
     * @return 计划下账号列表
     */
    @GetMapping("/detail/{planId}")
    public AjaxResult<PlanAccountListDTO> detail(@PathVariable("planId") String planId) {
        logger.info("开始获取计划下关联的账户编号 req: [{}]", (planId));
        PlanAccountListDTO plan = planRepository.getPlanAccounts(planId);
        logger.info("获取计划详情结束 : [{}]", JSON.toJSONString(plan));
        return AjaxResult.success(plan);
    }

    /**
     * 删除任务计划
     *
     * @param delReq 计划删除参数（含计划编号列表）
     * @return 操作结果
     */
    @DeleteMapping("/del")
    public AjaxResult<?> del(@RequestBody PlanDelDTO delReq) {
        logger.info("开始删除计划任务req: [{}]", JSON.toJSONString(delReq));
        planRepository.delBatchPlan(delReq.getPlanIds());
        logger.info("删除计划任务结束");
        return AjaxResult.success();
    }

    /**
     * 复制计划
     * @param planId 复制的计划编号
     * @return 新计划编号
     */
    @PutMapping("/copy/{planId}")
    public AjaxResult<?> copy(@PathVariable("planId") String planId) {
        return AjaxResult.success(planRepository.copyPlanByPlanId(planId));
    }

    /**
     * 账号加入计划
     * @param dto 账号加入计划
     * @return 账号加入计划结果
     */
    @PostMapping("/join")
    public AjaxResult<?> joinPlan(@RequestBody AccountJoinPlansDTO dto) {
        planRepository.joinPlan(dto);
        return AjaxResult.success();
    }

    /**
     * 解除账号加入计划
     *
     * @param dto 账号计划参数
     * @return 操作结果
     */
    @PutMapping("/quit")
    public AjaxResult<?> quitAccountPlan(@RequestBody AccountJoinPlansDTO dto) {
        planRepository.quitAccountPlan(dto.getAccountId());
        return AjaxResult.success();
    }
}
