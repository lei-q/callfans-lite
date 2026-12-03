package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.dto.account.AccountJoinPlanPageDTO;
import cn.callfans.social.api.config.api.vo.plan.PlanAccountsVo;
import cn.callfans.social.api.config.api.entities.Account;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 应用账号表 Mapper 接口
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
public interface AccountMapper extends BaseMapper<Account> {

    Page<PlanAccountsVo> pageList(Page<PlanAccountsVo> page, @Param("con") AccountJoinPlanPageDTO dto);
}
