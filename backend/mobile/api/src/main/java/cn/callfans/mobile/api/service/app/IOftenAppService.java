package cn.callfans.mobile.api.service.app;


import cn.callfans.mobile.api.entities.OftenApp;
import cn.callfans.mobile.api.service.app.param.PageOftenAppParam;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 * 服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
public interface IOftenAppService extends IService<OftenApp> {

    Page<OftenApp> getOftenAppPage(PageOftenAppParam pageReq);
}
