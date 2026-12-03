package cn.callfans.mobile.server.impl.app.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.entities.InstallRecord;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Mapper
public interface AppInstallRecordMapper extends BaseMapper<InstallRecord> {

    Page<PageInstallRecordDTO> selectInstallRecordPage(@Param("page") IPage<PageInstallRecordDTO> page, @Param(Constants.WRAPPER) PageInstallRecordParam req);
}
