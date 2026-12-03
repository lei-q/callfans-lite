package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfigDet;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigDetRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

/**
 * 水位配置明细子表仓库实现 —— 走 {@link BaseRepositoryImpl#getMapper()} /
 * {@link BaseRepositoryImpl#getService()} 反射注入。
 * <p>
 * bean 名约定：{@code dispatchWaterLevelConfigDetMapper} /
 * {@code dispatchWaterLevelConfigDetServiceImpl}，与
 * {@link DispatchWaterLevelConfigDetServiceImpl} 默认命名一致。
 *
 * @author lay
 */
@Service
@DS(DB.CS)
public class DispatchWaterLevelConfigDetRepositoryImpl
        extends BaseRepositoryImpl<DispatchWaterLevelConfigDet>
        implements DispatchWaterLevelConfigDetRepository {

    @Override
    public BaseMapper<DispatchWaterLevelConfigDet> getMapper() {
        return buildMapper(DispatchWaterLevelConfigDet.class);
    }

    @Override
    public IService<DispatchWaterLevelConfigDet> getService() {
        return buildService(DispatchWaterLevelConfigDet.class);
    }
}