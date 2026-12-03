package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfig;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

/**
 * 水位配置主表仓库实现 —— 走 {@link BaseRepositoryImpl#getMapper()} /
 * {@link BaseRepositoryImpl#getService()} 反射注入。
 * <p>
 * bean 名约定：{@code dispatchWaterLevelConfigMapper} /
 * {@code dispatchWaterLevelConfigServiceImpl}（按
 * {@code lowerFirst(simpleName) + "Mapper"/"ServiceImpl"} 反射），与
 * {@link DispatchWaterLevelConfigServiceImpl} 上的
 * {@code @Service} 默认命名一致，无需显式指定 bean 名。
 *
 * @author lay
 */
@Service
@DS(DB.CS)
public class DispatchWaterLevelConfigRepositoryImpl
        extends BaseRepositoryImpl<DispatchWaterLevelConfig>
        implements DispatchWaterLevelConfigRepository {

    @Override
    public BaseMapper<DispatchWaterLevelConfig> getMapper() {
        return buildMapper(DispatchWaterLevelConfig.class);
    }

    @Override
    public IService<DispatchWaterLevelConfig> getService() {
        return buildService(DispatchWaterLevelConfig.class);
    }
}