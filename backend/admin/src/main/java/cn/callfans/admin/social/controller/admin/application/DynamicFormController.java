package cn.callfans.admin.social.controller.admin.application;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormDTO;
import cn.callfans.social.api.config.api.dto.appllication.DynamicFormPageDTO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormAddVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormColumnVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormVO;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.hutool.json.JSONObject;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 动态表单前端控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/dynamic/form")
public class DynamicFormController {
    @Resource
    private IDynamicFormService dynamicFormService;

    /**
     * 新增动态表单
     *
     * @param dynamicFormDTO 保存条件
     * @return 结果
     */
    @PutMapping
    public AjaxResult<DynamicFormAddVO> saveDynamicForm(@RequestBody DynamicFormDTO dynamicFormDTO) {
        DynamicFormAddVO dynamicFormAddVO = dynamicFormService.saveDynamicForm(dynamicFormDTO);
        return AjaxResult.success(null, dynamicFormAddVO);
    }

    /**
     * 分页查询动态表单
     *
     * @param dynamicFormPageDTO 查询条件
     * @return 结果
     */
//    @DataScope
    @PostMapping("/page")
    public AjaxResult<Page<JSONObject>> queryDynamicForm(@RequestBody DynamicFormPageDTO dynamicFormPageDTO) {
        Page<JSONObject> dynamicFormVOPage = dynamicFormService.queryDynamicForm(dynamicFormPageDTO);
        return AjaxResult.success(dynamicFormVOPage);
    }

    /**
     * 查询动态表单列
     *
     * @param dynamicFormPageDTO 查询条件
     * @return 结果
     */
    @PostMapping("/column")
    public AjaxResult<List<Map<String, Object>>> queryDynamicFormColumn(@RequestBody DynamicFormPageDTO dynamicFormPageDTO) {
        List<Map<String, Object>> dynamicFormColumnVO = dynamicFormService.queryDynamicFormColumn(dynamicFormPageDTO);
        return AjaxResult.success(dynamicFormColumnVO);
    }

    /**
     * 查询动态表单动态列表
     *
     * @return 动态表单列配置列表
     */
    @PostMapping("/column/table")
    public AjaxResult<List<DynamicFormColumnVO>> queryDynamicFormTable() {
        List<DynamicFormColumnVO> dynamicFormColumnVO = dynamicFormService.queryDynamicFormTable();
        return AjaxResult.success(dynamicFormColumnVO);
    }

    /**
     * 根据id查询动态表单
     *
     * @param id id
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<DynamicFormVO> queryDynamicFormById(@PathVariable("id") String id) {
        DynamicFormVO dynamicFormVO = dynamicFormService.queryDynamicFormById(id);
        return AjaxResult.success(dynamicFormVO);
    }
}
