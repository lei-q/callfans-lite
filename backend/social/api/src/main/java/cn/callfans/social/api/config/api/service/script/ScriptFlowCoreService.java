package cn.callfans.social.api.config.api.service.script;

import cn.callfans.social.api.config.api.dto.script.ScriptFlowAddDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowDelDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowPageDTO;
import cn.callfans.social.api.config.api.dto.script.ScriptFlowUpdateDTO;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowInfoVO;
import cn.callfans.social.api.config.api.vo.script.ScriptFlowVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.multipart.MultipartFile;

public interface ScriptFlowCoreService {
    /**
     * 分页脚本流程
     *
     * @param scriptFlowPageDTO 查询参数
     * @return 分页结果
     */
    Page<ScriptFlowVO> findPage(ScriptFlowPageDTO scriptFlowPageDTO);

    /**
     * 脚本详情
     *
     * @param id 脚本id
     * @return 脚本详情
     */
    ScriptFlowInfoVO detail(String id);

    /**
     * 删除脚本
     *
     * @param dto 删除参数
     */
    void delete(ScriptFlowDelDTO dto);

    /**
     * 上传文件
     *
     * @param file 文件
     * @return 文件路径
     */
    String uploadFile(MultipartFile file);

    /**
     * 新增脚本
     *
     * @param dto 新增参数
     */
    void add(ScriptFlowAddDTO dto);

    /**
     * 编辑脚本
     *
     * @param dto 编辑参数
     */
    void edit(ScriptFlowUpdateDTO dto);

    /**
     * 下载脚本文件
     *
     * @param response 响应
     */
    void downloadFile(HttpServletResponse response,String id);
}
