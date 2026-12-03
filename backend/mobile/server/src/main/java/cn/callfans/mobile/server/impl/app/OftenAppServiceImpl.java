package cn.callfans.mobile.server.impl.app;


import cn.callfans.mobile.api.entities.OftenApp;
import cn.callfans.mobile.api.service.app.param.PageOftenAppParam;
import cn.callfans.mobile.server.impl.app.mapper.OftenAppMapper;
import cn.callfans.mobile.api.service.app.IOftenAppService;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class OftenAppServiceImpl extends ServiceImpl<OftenAppMapper, OftenApp> implements IOftenAppService {

    @Resource
    private OftenAppMapper oftenAppMapper;


    @Override
    public Page<OftenApp> getOftenAppPage(PageOftenAppParam pageReq) {
        return oftenAppMapper.selectPage(pageReq);
    }
}
