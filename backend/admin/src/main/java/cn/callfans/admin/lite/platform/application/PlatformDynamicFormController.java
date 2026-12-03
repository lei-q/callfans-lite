package cn.callfans.admin.lite.platform.application;

import cn.callfans.admin.social.controller.admin.application.DynamicFormController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormPageDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Platform「应用管理」里脚本/动态表单配置：路径与 platform 的 {@code /dynamic/form/**} 一致，复用本机动态表单服务。 */
@RestController
@RequestMapping("/platform/dynamic/form")
public class PlatformDynamicFormController {
    private final DynamicFormController forms;

    public PlatformDynamicFormController(DynamicFormController forms) {
        this.forms = forms;
    }

    @PutMapping
    public AjaxResult<?> save(@RequestBody DynamicFormDTO dto) {
        return forms.saveDynamicForm(dto);
    }

    @PostMapping("/page")
    public AjaxResult<?> page(@RequestBody DynamicFormPageDTO dto) {
        return forms.queryDynamicForm(dto);
    }

    @PostMapping("/column")
    public AjaxResult<?> column(@RequestBody DynamicFormPageDTO dto) {
        return forms.queryDynamicFormColumn(dto);
    }

    @PostMapping("/column/table")
    public AjaxResult<?> columnTable() {
        return forms.queryDynamicFormTable();
    }

    @GetMapping("/{id}")
    public AjaxResult<?> detail(@PathVariable String id) {
        return forms.queryDynamicFormById(id);
    }
}
