package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.suite.DeviceSortDTO;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 * 设备组关联关系表 服务类
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
public interface IMobileSuiteOrgService extends IService<MobileSuiteOrg> {


    void saveBatchMobilesOrgByDto(Long id, List<SuiteUpdDTO.SuiteMobile> mobiles);


    void saveOrUpdateBatchMobilesOrgByDto(Long id, List<String> mobiles);

    /**
     * 设备分组排序
     *
     * @param dto 设备分组排序参数
     */
    void updateDeviceSort(DeviceSortDTO dto);
}
