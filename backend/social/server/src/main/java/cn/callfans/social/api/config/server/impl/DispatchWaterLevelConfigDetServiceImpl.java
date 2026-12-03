package cn.callfans.social.api.config.server.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfigDet;
import cn.callfans.social.api.config.server.mapper.DispatchWaterLevelConfigDetMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * 水位配置明细子表 Service 实现 —— 仅承载 MyBatis-Plus 默认 CRUD，无业务方法。
 * <p>
 * append-only 写入语义，所有写入口都在 {@code WaterLevelConfigPersistenceService}
 * 与 {@code WaterLevelLogPersistenceService}，不直接对外暴露。
 *
 * @author lay
 */
@Service
@DS(DB.CS)
public class DispatchWaterLevelConfigDetServiceImpl
        extends ServiceImpl<DispatchWaterLevelConfigDetMapper, DispatchWaterLevelConfigDet> {
}