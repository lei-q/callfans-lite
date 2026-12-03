package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.entities.SystemPlanRel;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.toolkit.Db;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.Collection;
import java.util.List;

/**
 * <p>
 * 计划关联表 Mapper 接口
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
@DS(DB.CS)
public interface SystemPlanRelMapper extends BaseMapper<SystemPlanRel> {


    /**
     * 批量插入，适合大量数据插入
     *
     * @param entities 实体们
     */
    default Boolean insertOrUpdateBatch(Collection<SystemPlanRel> entities) {
        // 特殊：SQL Server 批量插入后，获取 id 会报错，因此通过循环处理
        return Db.saveOrUpdateBatch(entities);
    }


    default List<SystemPlanRel> getRelPlanIdsByTargetValue(String targetValue, String account) {
        if (StrUtil.isBlank(targetValue) && StrUtil.isBlank(account)) return null;
        List<SystemPlanRel> systemPlanRels = selectList(Wrappers.lambdaQuery(SystemPlanRel.class)
                .like(StrUtil.isNotBlank(targetValue), SystemPlanRel::getTargetValue, targetValue)
                .eq(StrUtil.isNotBlank(account), SystemPlanRel::getTargetId, account)
                .eq(SystemPlanRel::getDeleted, Boolean.FALSE));
        return systemPlanRels;
    }
}
