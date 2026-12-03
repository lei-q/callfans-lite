package cn.callfans.ingest.server.dao.mapper;

import cn.callfans.ingest.server.dao.entity.RxConfigVersionDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/**
 * 配置版本表 Mapper
 */
@Mapper
public interface RxConfigVersionMapper extends BaseMapper<RxConfigVersionDO> {

    /**
     * 获取最新版本配置
     */
    @Select("SELECT * FROM rx_config_version ORDER BY config_version DESC LIMIT 1")
    RxConfigVersionDO findLatest();
}
