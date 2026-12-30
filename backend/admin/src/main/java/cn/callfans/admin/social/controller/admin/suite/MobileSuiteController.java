package cn.callfans.admin.social.controller.admin.suite;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.suite.*;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.vo.suite.SuiteDetailVo;
import cn.callfans.social.api.config.api.vo.suite.SuitePageVo;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.callfans.social.api.config.api.service.IMobileSuiteService;
import com.alibaba.excel.util.StringUtils;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 设备组 前端控制器
 *
 * @author author
 * @since 2024-07-11
 */
@RestController
@RequestMapping("/social/suite")
public class MobileSuiteController {

    private static final Logger log = LoggerFactory.getLogger(MobileSuiteController.class);

    /**
     * 设备分组基础服务
     */
    @Resource
    private IMobileSuiteService mobileSuiteService;
    /**
     * 设备分组详细服务
     */
    @Resource
    private IMobileSuiteOrgService mobileSuiteOrgService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService liteClusterDevices;

    private String rejectSharedMobiles(SuiteUpdDTO dto) {
        if (liteClusterDevices == null || dto == null || dto.getMobiles() == null) return null;
        java.util.List<String> ids = dto.getMobiles().stream()
                .map(SuiteUpdDTO.SuiteMobile::getDeviceId).filter(java.util.Objects::nonNull).toList();
        java.util.List<String> shared = liteClusterDevices.sharedIdsAmong(ids);
        return shared.isEmpty() ? null : "共享设备不支持在本机分组：" + String.join(",", shared);
    }

    /**
     * 获取设备分组列表
     *
     * @param dto 设备分组查询参数
     * @return 设备分组分页结果
     */
    @DataScope(userAlias = "ms")
    @GetMapping("/page")
    public AjaxResult<Page<SuitePageVo>> page(SuitePageDTO dto) {
        log.info("获取设备分组列表，req:[{}]", JSON.toJSONString(dto));
        Page<SuitePageVo> mobileSuitePage = mobileSuiteService.getMobileSuitePage(dto);
        log.info("获取设备分组列表结束，resp:[{}]", JSON.toJSONString(mobileSuitePage));
        return AjaxResult.success(mobileSuitePage);
    }

    /**
     * 获取设备分组列表（投屏矩阵）
     *
     * @param dto 分组列表参数
     * @return 设备分组列表
     */
    @DataScope(userAlias = "ms")
    @GetMapping("/screen-page")
    public AjaxResult<Page<SuitePageVo>> pageForScreenProjectionMatrix(SuitePageForScreenProjectionMatrixDTO dto) {
        log.info("获取设备分组列表，req:[{}]", JSON.toJSONString(dto));
        Page<SuitePageVo> mobileSuitePage = mobileSuiteService.pageForScreenProjectionMatrix(dto);
        log.info("获取设备分组列表结束，resp:[{}]", JSON.toJSONString(mobileSuitePage));
        return AjaxResult.success(mobileSuitePage);
    }

    /**
     * 分组追加设备（不清空已有设备，仅新增）
     *
     * @param suiteUpdDTO 分组与设备更新参数
     * @return 操作结果
     */
    @PostMapping("/device/add")
    public AjaxResult addDevice(@Validated @RequestBody SuiteUpdDTO suiteUpdDTO) {
        log.info("更新分组信息");
        String sharedReject = rejectSharedMobiles(suiteUpdDTO);
        if (sharedReject != null) return AjaxResult.error(sharedReject);
        MobileSuite mobileSuite = mobileSuiteService.getOne(Wrappers.<MobileSuite>lambdaQuery().eq(MobileSuite::getSuiteName, suiteUpdDTO.getSuiteName()));
        if (mobileSuite != null && !mobileSuite.getId().toString().equals(suiteUpdDTO.getSuiteId()))
            return AjaxResult.error("分组名称重复");
        if (StringUtils.isNotBlank(suiteUpdDTO.getSuiteId())) {
            log.info("更新设备分组信息：{}", JSON.toJSONString(suiteUpdDTO));
            MobileSuite suiteCon = mobileSuiteService.getById(suiteUpdDTO.getSuiteId());
            if (suiteCon == null) {
                return AjaxResult.error("设备分组不存在");
            }
            if (SuiteTypeEnum.PRODUCT.equals(suiteCon.getSuiteType()) && !SecurityUtils.getLoginUser().isAdmin()) {
                return AjaxResult.error("系统分组设备不可手动更改");
            }
            suiteCon.setSuiteDesc(suiteUpdDTO.getSuiteDesc());
            suiteCon.setSuiteName(suiteUpdDTO.getSuiteName());
            mobileSuiteService.updateById(suiteCon);
            if (null != suiteUpdDTO.getMobiles() && !suiteUpdDTO.getMobiles().isEmpty()) {
                List<MobileSuiteOrg> oriSuites = mobileSuiteOrgService.list(Wrappers.lambdaQuery(MobileSuiteOrg.class).eq(MobileSuiteOrg::getSuiteId, suiteCon.getId()));
                List<Long> list = oriSuites.stream().map(MobileSuiteOrg::getDeviceId).toList();
                List<SuiteUpdDTO.SuiteMobile> mobiles = suiteUpdDTO.getMobiles();
                if (!list.isEmpty()) {
                    mobiles.removeIf(mobile -> list.contains(Long.valueOf(mobile.getDeviceId())));
                }
                mobileSuiteOrgService.saveBatchMobilesOrgByDto(suiteCon.getId(), mobiles);
            }
        } else {
            log.info("新建设备分组信息：{}", JSON.toJSONString(suiteUpdDTO));
            MobileSuite suite = new MobileSuite().setSuiteName(suiteUpdDTO.getSuiteName())
                    .setSuiteDesc(suiteUpdDTO.getSuiteDesc()).setSuiteType(SuiteTypeEnum.USER)
                    .setAmount(suiteUpdDTO.getMobiles().size());
            if (mobileSuiteService.save(suite) && !suiteUpdDTO.getMobiles().isEmpty()) {
                mobileSuiteOrgService.saveBatchMobilesOrgByDto(suite.getId(), suiteUpdDTO.getMobiles());
            }
        }
        log.info("新建设备分组信息结束");
        return AjaxResult.success();
    }

    /**
     * 更新设备分组（先全量替换已有设备再新增）
     *
     * @param suiteUpdDTO 分组与设备更新参数
     * @return 分组编号
     */
    @PostMapping("/update")
    public AjaxResult<String> update(@Validated @RequestBody SuiteUpdDTO suiteUpdDTO) {
        log.info("更新分组信息");
        String sharedReject = rejectSharedMobiles(suiteUpdDTO);
        if (sharedReject != null) return AjaxResult.error(sharedReject);
        MobileSuite mobileSuite = mobileSuiteService.getOne(Wrappers.<MobileSuite>lambdaQuery().eq(MobileSuite::getSuiteName, suiteUpdDTO.getSuiteName()));
        if (mobileSuite != null && !mobileSuite.getId().toString().equals(suiteUpdDTO.getSuiteId()))
            return AjaxResult.error("分组名称重复");

        Long suiteId = null;
        if (StringUtils.isNotBlank(suiteUpdDTO.getSuiteId())) {
            log.info("更新设备分组信息：{}", JSON.toJSONString(suiteUpdDTO));
            MobileSuite suiteCon = mobileSuiteService.getById(suiteUpdDTO.getSuiteId());
            if (suiteCon == null) {
                return AjaxResult.error("设备分组不存在");
            }
            if (SuiteTypeEnum.PRODUCT.equals(suiteCon.getSuiteType()) && !SecurityUtils.getLoginUser().isAdmin()) {
                return AjaxResult.error("系统分组设备不可手动更改");
            }
            suiteCon.setSuiteDesc(suiteUpdDTO.getSuiteDesc());
            suiteCon.setSuiteName(suiteUpdDTO.getSuiteName());
            mobileSuiteService.updateById(suiteCon);
            mobileSuiteOrgService.remove(Wrappers.lambdaUpdate(MobileSuiteOrg.class).eq(MobileSuiteOrg::getSuiteId, suiteCon.getId()));
            if (null != suiteUpdDTO.getMobiles() && !suiteUpdDTO.getMobiles().isEmpty()) {
                mobileSuiteOrgService.saveBatchMobilesOrgByDto(suiteCon.getId(), suiteUpdDTO.getMobiles());
            }
            suiteId = suiteCon.getId();
        } else {
            log.info("新建设备分组信息：{}", JSON.toJSONString(suiteUpdDTO));
            MobileSuite suite = new MobileSuite().setSuiteName(suiteUpdDTO.getSuiteName())
                    .setSuiteDesc(suiteUpdDTO.getSuiteDesc()).setSuiteType(SuiteTypeEnum.USER)
                    .setAmount(suiteUpdDTO.getMobiles().size());
            if (mobileSuiteService.save(suite) && !suiteUpdDTO.getMobiles().isEmpty()) {
                mobileSuiteOrgService.saveBatchMobilesOrgByDto(suite.getId(), suiteUpdDTO.getMobiles());
            }
            suiteId = suite.getId();
        }
        log.info("更新设备分组信息结束");
        // 返回分组id
        return AjaxResult.success(null, String.valueOf(suiteId));
    }


    /**
     * 批量删除设备分组信息
     *
     * @param delDto 分组id列表
     * @return 操作结果
     */
    @DeleteMapping("/del")
    public AjaxResult del(@Validated @RequestBody SuiteDelDTO delDto) {
        log.info("开始删除设备分组：{}", JSON.toJSONString(delDto));
        mobileSuiteService.delSuiteByIds(delDto.getSuiteIds());
        log.info("删除设备分组成功");
        return AjaxResult.success();
    }

    /**
     * 获取所有设备分组的名称列表
     *
     * @return 分组名称集合
     */
    @GetMapping("/list")
    public AjaxResult<List<String>> getSuiteList() {
        // 查询所有分组
        List<MobileSuite> suiteList = mobileSuiteService.list();
        // 将分组名称收集到list集合
        List<String> suiteNameList = suiteList.stream().map(MobileSuite::getSuiteName).toList();
        return AjaxResult.success(suiteNameList);
    }

    /**
     * 获取分组详情
     *
     * @param suiteId 分组编号
     * @return 分组详情
     */
    @GetMapping("/detail/{suiteId}")
    public AjaxResult<SuiteDetailVo> detail(@PathVariable String suiteId) {
        return AjaxResult.success(mobileSuiteService.getSuiteDetail(suiteId, null));
    }

    /**
     * 设备拖动排序（更新设备在分组内的顺序）
     *
     * @param dto 设备排序参数
     * @return 操作结果
     */
    @PostMapping("/device/sort")
    public AjaxResult<?> sortDevice(@Validated @RequestBody DeviceSortDTO dto) {
        log.info("更新设备排序，req:[{}]", JSON.toJSONString(dto));
        MobileSuite suiteCon = mobileSuiteService.getById(dto.getSourceSuiteId());
        if (suiteCon == null) {
            return AjaxResult.error("分组不存在,请重新选择分组");
        }
        mobileSuiteOrgService.updateDeviceSort(dto);
        log.info("更新设备排序成功");
        return AjaxResult.success();
    }
}
