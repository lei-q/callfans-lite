package cn.callfans.social.api.config.api.service.insertion;

import cn.callfans.social.api.config.api.dto.insertion.ImportDataTaskPageDTO;
import cn.callfans.social.api.config.api.vo.insertion.ImportDataTaskVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletResponse;

public interface ImportDataTaskCoreService {

    /**
     * 分页查询导入任务
     *
     * @param dto 查询参数
     * @return 结果
     */
    Page<ImportDataTaskVO> findImportTaskPage(ImportDataTaskPageDTO dto);

    /**
     * 下载分析报告
     *
     * @param taskId 任务ID
     * @param response 响应
     */
    void downloadAnalysisReport(String taskId, HttpServletResponse response);
}
