package cn.callfans.mobile.server.impl.app.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.entities.OftenApp;
import cn.callfans.mobile.api.service.app.param.PageOftenAppParam;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Mapper
public interface OftenAppMapper extends BaseMapper<OftenApp> {

    default Page<OftenApp> selectPage(PageOftenAppParam param) {
        LambdaQueryWrapper<OftenApp> wrapper = new LambdaQueryWrapper<>(OftenApp.class);
        wrapper.like(param.getAppName() != null && !param.getAppName().isEmpty(), OftenApp::getAppName, param.getAppName())
                .like(param.getPackageName() != null && !param.getPackageName().isEmpty(), OftenApp::getPackageName, param.getPackageName())
                .orderByDesc(OftenApp::getCreateTime);
        return selectPage(new Page<>(param.getPageNum(), param.getPageSize()), wrapper);
    }
}
