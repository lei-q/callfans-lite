package cn.callfans.mobile.server.impl.notice.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.NoticeDO;
import cn.callfans.mobile.api.service.notice.param.NoticePageReqVO;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
@DS(DB.CS)
public interface NoticeMapper extends BaseMapper<NoticeDO> {

    default Page<NoticeDO> selectPage(NoticePageReqVO reqVO) {
        return null /*selectPage(reqVO, new LambdaQueryWrapper<>(NoticeDO.class)
                .like(NoticeDO::getTitle, reqVO.getTitle())
                .eq(NoticeDO::getStatus, reqVO.getStatus())
                .orderByDesc(NoticeDO::getId))*/;
    }
}
