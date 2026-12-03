package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfig;
import cn.callfans.social.api.config.server.mapper.DispatchWaterLevelConfigMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * 水位配置主表 Service 实现 —— 仅承载 MyBatis-Plus 默认 CRUD，无业务方法。
 * <p>
 * 业务入口都在调用方（{@code DispatchCoreServiceImpl.updateWaterLevel}、
 * {@code WaterLevelConfigPersistenceService} 等），不直接对外暴露。
 *
 * @author lay
 */
@Service
@DS(DB.CS)
public class DispatchWaterLevelConfigServiceImpl
        extends ServiceImpl<DispatchWaterLevelConfigMapper, DispatchWaterLevelConfig> {
}