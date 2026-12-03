package cn.callfans.mobile.server.impl.mount;


import cn.callfans.mobile.server.impl.mount.mapper.DiskResourcesRelationMapper;
import cn.callfans.mobile.api.entities.DiskResourcesRelation;
import cn.callfans.mobile.api.service.mount.DiskResourcesRelationService;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

/**
 * <p>
 * 记录外部磁盘挂载信息 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-01-13
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class DiskResourcesRelationServiceImpl extends ServiceImpl<DiskResourcesRelationMapper, DiskResourcesRelation> implements DiskResourcesRelationService {

}
