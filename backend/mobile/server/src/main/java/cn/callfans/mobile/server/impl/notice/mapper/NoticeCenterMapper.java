package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.NoticeCenterDO;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
@DS(DB.CS)
public interface NoticeCenterMapper extends BaseMapper<NoticeCenterDO> {
}