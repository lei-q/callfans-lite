package cn.callfans.mobile.server.impl.notify.mapper;


import cn.callfans.mobile.api.entities.NotifyTemplateDO;
import cn.callfans.mobile.api.service.notify.param.template.NotifyTemplatePageParam;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface NotifyTemplateMapper extends BaseMapper<NotifyTemplateDO> {

    default NotifyTemplateDO selectByCode(String code) {
        return selectOne(Wrappers.lambdaQuery(NotifyTemplateDO.class)
                .eq(NotifyTemplateDO::getCode, code));
    }

    default Page<NotifyTemplateDO> selectPage(NotifyTemplatePageParam reqVO) {
        return null /* selectPage(reqVO, new LambdaQueryWrapper<NotifyTemplateDO>()
                .likeIfPresent(NotifyTemplateDO::getCode, reqVO.getCode())
                .likeIfPresent(NotifyTemplateDO::getName, reqVO.getName())
                .eqIfPresent(NotifyTemplateDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(NotifyTemplateDO::getCreateTime, reqVO.getCreateTime())
                .orderByDesc(NotifyTemplateDO::getId))*/;
    }

}
