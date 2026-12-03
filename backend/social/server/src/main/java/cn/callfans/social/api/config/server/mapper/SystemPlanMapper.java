package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.plan.PlanDetailDTO;
import cn.callfans.social.api.config.api.vo.plan.PlanScheduleVo;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * 计划表 Mapper 接口
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
public interface SystemPlanMapper extends BaseMapper<SystemPlan> {

    List<PlanScheduleVo> list(@Param(Constants.WRAPPER) PlanDetailDTO dto);

    List<PlanScheduleVo> planScheduleList(@Param(Constants.WRAPPER) PlanDetailDTO dto);

}
