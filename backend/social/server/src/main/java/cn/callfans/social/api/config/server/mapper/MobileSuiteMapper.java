package cn.callfans.social.api.config.server.mapper;

import cn.callfans.social.api.config.api.vo.suite.SuitePageVo;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.server.impl.MobileSuiteServiceImpl;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 设备组 Mapper 接口
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
public interface MobileSuiteMapper extends BaseMapper<MobileSuite> {

    Page<SuitePageVo> selectPage(Page<SuitePageVo> page, @Param(Constants.WRAPPER) MobileSuiteServiceImpl.SuitePageDto dto);

}
