package cn.callfans.social.api.config.api.service;

import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.social.api.config.api.dto.suite.SuitePageDTO;
import cn.callfans.social.api.config.api.dto.suite.SuitePageForScreenProjectionMatrixDTO;
import cn.callfans.social.api.config.api.vo.suite.DeviceSuiteVo;
import cn.callfans.social.api.config.api.vo.suite.SuiteDetailVo;
import cn.callfans.social.api.config.api.vo.suite.SuitePageVo;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 * 设备组 服务类
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
public interface IMobileSuiteService extends IService<MobileSuite> {



    /**
     * 分页查询
     *
     * @param dto
     * @return
     */
    Page<SuitePageVo> getMobileSuitePage(SuitePageDTO dto);

    /**
     * 批量删除设备分组及关联关系
     * @param suiteIds
     * @return
     */
    Boolean delSuiteByIds(List<String> suiteIds);

    /**
     * 获取设备分组名
     * @param dtos
     * @return
     */
    List<DeviceSuiteVo> batchGetDeviceSuite(List<PageMobileDeviceDTO> dtos, String token);

    /**
     * 根据分组名模糊搜索分组关联信息
     * @param suitName 分组名
     * @return 关联关系
     */
    List<MobileSuiteOrg> list(String suitName, List<String> deviceStatuses);

    /**
     * 根据分组名查询系统分组信息
     * @param suitName
     * @return
     */
    List<MobileSuite> listProductSuiteBySuitName(String suitName);

    /**
     * 根据分组id获取分组详情信息
     * @param suiteId
     * @param deviceStatuses 设备状态
     * @return
     */
    SuiteDetailVo getSuiteDetail(String suiteId, List<String> deviceStatuses);

    /**
     * 获取分组列表（投屏矩阵）
     * @param dto 分组列表参数
     * @return 分组列表
     */
    Page<SuitePageVo> pageForScreenProjectionMatrix(SuitePageForScreenProjectionMatrixDTO dto);
}
