package cn.callfans.admin.social.controller.admin.component;

import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.component.ComponentDelDTO;
import cn.callfans.social.api.config.api.dto.component.ComponentListDTO;
import cn.callfans.social.api.config.api.dto.component.ComponentUpdDTO;
import cn.callfans.social.api.config.api.vo.component.ComponentDetailVo;
import cn.callfans.social.api.config.api.vo.component.ComponentPageVo;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.service.ISystemComponentService;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static cn.callfans.commons.constants.ServiceStatus.SUCCESS;

/**
 * 系统组件 前端控制器
 *
 * @author zhuyakang
 * @since 2025-05-23
 */
@RestController
@RequestMapping("/social/system-component")
public class SystemComponentController {

    @Resource
    private ISystemComponentService systemComponentService;

    @Resource
    private MessageSource messageSource;

    /**
     * 获取系统组件列表
     *
     * @param dto 查询条件
     * @return 组件列表
     */
    @PostMapping({"/list"})
    public AjaxResult<List<ComponentPageVo>> list(@RequestBody ComponentListDTO dto) {
        return AjaxResult.success(PropertyUtils.copy(systemComponentService.getSystemComponents(dto), ComponentPageVo.class));
    }

    /**
     * 新增或编辑组件
     *
     * @param updDTO 组件参数
     * @return 组件ID
     */
    @PostMapping("/update")
    public AjaxResult<String> update(@Validated @RequestBody ComponentUpdDTO updDTO) {
        Locale currentLocale = LocaleContextHolder.getLocale();

        switch (updDTO.getEngineType()) {
            case RUNNING_HUB -> {
                if(StrUtil.isBlank(updDTO.getWorkflowId())) {
                    String message = messageSource.getMessage(
                            "error.workflow_id_required",
                            null,
                            "Workflow ID is required",
                            currentLocale
                    );
                    throw new BusinessException(message);
                }
            }
            case COMFYUI -> {
                if(Objects.isNull(updDTO.getComponentJson()) || updDTO.getComponentJson().isEmpty()) {
                    String message = messageSource.getMessage(
                            "error.comfyui_json_invalid",
                            null,
                            "ComfyUI JSON information is invalid",
                            currentLocale
                    );
                    throw new BusinessException(message);
                }
            }
        }
        return AjaxResult.success(SUCCESS, systemComponentService.addOrEditSystemComponent(updDTO));
    }

    /**
     * 组件详情
     *
     * @param componentId 组件ID
     * @return 组件详情
     */
    @GetMapping("/detail/{componentId}")
    public AjaxResult<ComponentDetailVo> get(@PathVariable String componentId) {
        return AjaxResult.success(systemComponentService.detailSystemComponentById(componentId));
    }

    /**
     * 删除组件
     *
     * @param delDto 删除参数
     * @return 删除结果
     */
    @DeleteMapping("/del")
    public AjaxResult del(@RequestBody ComponentDelDTO delDto) {
        return AjaxResult.success(systemComponentService.deleteSystemComponentById(delDto.getComponentId()));
    }
}
