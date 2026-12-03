package cn.callfans.admin.social.controller.admin.script;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowAddDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowDelDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowPageDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowUpdateDTO;
import cn.callfans.social.api.config.api.service.script.ScriptFlowCoreService;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowInfoVO;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * 脚本流程前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/script/flow")
public class ScriptFlowController {

    @Resource
    private ScriptFlowCoreService scriptFlowCoreService;


    /**
     * 分页脚本流程
     *
     * @param scriptFlowPageDTO 分页参数
     * @return 分页结果
     */
    @RequestMapping("/page")
    public AjaxResult<Page<ScriptFlowVO>> findPage(@RequestBody ScriptFlowPageDTO scriptFlowPageDTO) {
        Page<ScriptFlowVO> page = scriptFlowCoreService.findPage(scriptFlowPageDTO);
        return AjaxResult.success(page);
    }


    /**
     * 获取脚本流程详情
     *
     * @param id 脚本流程id
     * @return 脚本流程详情
     */
    @GetMapping("/detail/{id}")
    public AjaxResult<ScriptFlowInfoVO> detail(@PathVariable("id") String id) {
        ScriptFlowInfoVO ScriptFlowInfoVO = scriptFlowCoreService.detail(id);
        return AjaxResult.success(ScriptFlowInfoVO);
    }

    /**
     * 删除脚本流程
     *
     * @param dto 删除参数
     * @return 删除结果
     */
    @DeleteMapping("/delete")
    public AjaxResult<?> delete(@RequestBody ScriptFlowDelDTO dto) {
        scriptFlowCoreService.delete(dto);
        return AjaxResult.success();
    }

    /**
     * 上传脚本文件
     *
     * @param file 文件
     * @return 结果
     */
    @PostMapping("/upload")
    public AjaxResult<String> uploadFile(@RequestParam("file") MultipartFile file) {
        String result = scriptFlowCoreService.uploadFile(file);
        return AjaxResult.success(result);
    }

    /**
     * 新增脚本流程
     *
     * @param dto 新增参数
     * @return 新增结果
     */
    @PostMapping("/add")
    public AjaxResult<?> add(@RequestBody ScriptFlowAddDTO dto) {
        scriptFlowCoreService.add(dto);
        return AjaxResult.success();
    }

    /**
     * 编辑脚本流程
     *
     * @param dto 编辑参数
     * @return 编辑结果
     */
    @PostMapping("/edit")
    public AjaxResult<?> edit(@RequestBody ScriptFlowUpdateDTO dto) {
        scriptFlowCoreService.edit(dto);
        return AjaxResult.success();
    }

    /**
     * 下载脚本文件
     *
     * @param response 响应
     * @param id 脚本流程ID
     */
    @GetMapping("/download/{id}")
    public void download(HttpServletResponse response,@PathVariable("id") String id) {
        scriptFlowCoreService.downloadFile(response,id);
    }
}
