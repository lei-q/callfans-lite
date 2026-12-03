package cn.callfans.mobile.server.impl.operator;


import cn.callfans.mobile.server.impl.operator.mapper.MobileOperatorMapper;
import cn.callfans.mobile.api.entities.MobileOperator;
import cn.callfans.mobile.api.service.operator.IMobileOperatorService;

import org.springframework.transaction.annotation.Transactional;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 运营商 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2026-03-18
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class MobileOperatorServiceImpl extends ServiceImpl<MobileOperatorMapper, MobileOperator> implements IMobileOperatorService {

}
