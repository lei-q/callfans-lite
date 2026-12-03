package cn.callfans.mobile.api.service.app;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import cn.callfans.mobile.api.entities.InstallRecord;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
public interface IAppInstallRecordService extends IService<InstallRecord> {

    Page<PageInstallRecordDTO> selectPage(IPage<PageInstallRecordDTO> page, PageInstallRecordParam req);
}
