package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxDiagSampleDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 诊断采样 Mapper（默认禁正文，仅 killswitch 开启时写入）
 */
@Mapper
public interface RxDiagSampleMapper extends BaseMapper<RxDiagSampleDO> {
}
