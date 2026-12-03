package cn.callfans.admin.social.controller.admin.application;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationIdsDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementAddOrUpdateDTO;
import cn.callfans.social.api.config.api.dto.appllication.ApplicationManagementDTO;
import cn.callfans.social.api.config.api.vo.app.ApplicationManagementVO;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.entities.ResultResp;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.vo.app.appInfoVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 应用管理前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/application/management")
public class ApplicationManagementController {
    @Resource
    private IApplicationManagementService applicationManagementService;

    /**
     * 查询应用管理分页
     *
     * @param applicationManagementDTO 查询条件
     * @return 分页结果
     */
//    @DataScope
    @PostMapping("/page")
    public AjaxResult<Page<ApplicationManagementVO>> findPage(@RequestBody ApplicationManagementDTO applicationManagementDTO) {
        Page<ApplicationManagementVO> page = applicationManagementService.findPage(applicationManagementDTO);
        return AjaxResult.success(page);
    }

    /**
     * 保存应用管理
     *
     * @param applicationManagementAddDTO 保存条件
     * @return 保存结果
     */
    @PutMapping
    public AjaxResult<?> save(@RequestBody ApplicationManagementAddOrUpdateDTO applicationManagementAddDTO, HttpServletRequest request) {
        applicationManagementService.save(applicationManagementAddDTO, request);
        return AjaxResult.success();
    }

    /**
     * 删除应用管理
     *
     * @param applicationIdsDTO 删除条件
     * @return 删除结果
     */
    @PreAuthorize("@ss.hasPermi('application:del')")
    @DeleteMapping
    public AjaxResult<?> delete(@RequestBody ApplicationIdsDTO applicationIdsDTO, HttpServletRequest request) {
        applicationManagementService.delete(applicationIdsDTO.getCheckIds(), request);
        return AjaxResult.success();
    }

    /**
     * 更新应用管理
     *
     * @param applicationManagementAddOrUpdateDTO 更新条件
     * @return 结果
     */
    @PostMapping
    public AjaxResult<?> update(@RequestBody ApplicationManagementAddOrUpdateDTO applicationManagementAddOrUpdateDTO, HttpServletRequest request) {
        applicationManagementService.update(applicationManagementAddOrUpdateDTO, request);
        return AjaxResult.success();
    }

    /**
     * 更新应用管理状态
     *
     * @param id 根据id更新
     * @return 结果
     */
    @PostMapping("/{id}/{status}")
    public AjaxResult<?> updateStatus(@PathVariable("id") Long id, @PathVariable("status") Integer status, HttpServletRequest request) {
        applicationManagementService.updateStatus(id, status, request);
        return AjaxResult.success();
    }

    /**
     * 获取脚本列表
     *
     * @return 脚本列表
     */
    @GetMapping("/script")
    public AjaxResult<List<ResultResp>> getScript() {
        List<ResultResp> ScriptList = applicationManagementService.getScript();
        return AjaxResult.success(ScriptList);
    }

    /**
     * 获取应用类型
     *
     * @param applicationDTO 查询条件
     * @return 结果
     */
    @PostMapping("/type")
    public AjaxResult<List<ApplicationTypeVO>> getAppType(@RequestBody ApplicationDTO applicationDTO) {
        List<ApplicationTypeVO> appType = applicationManagementService.getAppType(applicationDTO);
        return AjaxResult.success(appType);
    }

    /**
     * 获取应用类型去重（按应用管理id分组返回）
     *
     * @param applicationDTO 查询条件（ids 传多个应用管理id；不传则回退到单 id 字段）
     * @return 按应用管理id分组的应用类型列表
     */
    @PostMapping("/duplicate")
    public AjaxResult<Map<Long, List<ApplicationTypeVO>>> getAppTypeDuplicate(@RequestBody ApplicationDTO applicationDTO) {
        Map<Long, List<ApplicationTypeVO>> appType = applicationManagementService.listAppType(applicationDTO);
        return AjaxResult.success(appType);
    }

    /**
     * 根据id查询应用管理
     *
     * @param id 应用id
     * @return 应用管理详情
     */
    @GetMapping("/{id}")
    public AjaxResult<ApplicationManagementVO> getById(@PathVariable("id") String id) {
        ApplicationManagementVO applicationManagementVO = applicationManagementService.getAppById(id);
        return AjaxResult.success(applicationManagementVO);
    }

    /**
     * 查询用户分配菜单的应用（分页）
     *
     * @param current 当前页
     * @param size 每页大小
     * @return 应用分页信息
     */
    @GetMapping("/user/menu")
    public AjaxResult<Page<appInfoVO>> getUserMenuApp(@RequestParam(defaultValue = "1") Long current,
                                                        @RequestParam(defaultValue = "10") Long size) {
        Page<appInfoVO> applicationManagementVO = applicationManagementService.getUserMenuApp(current, size);
        return AjaxResult.success(applicationManagementVO);
    }
}
