package cn.callfans.social.api.config.api.service.feishu;

import cn.callfans.social.api.config.api.dto.feishu.FeishuExportProgressVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuExportRequestDTO;

/**
 * 任务数据导出到飞书多维表格服务。
 */
public interface FeishuExportService {

    /**
     * 启动异步导出任务
     *
     * @param request 导出请求
     * @param userId  当前登录用户 id
     * @return 导出任务 id，供前端轮询进度
     */
    String startExport(FeishuExportRequestDTO request, Long userId);

    /**
     * 查询导出进度
     *
     * @param jobId  导出任务 id
     * @param userId 当前登录用户 id（必须与任务归属一致）
     * @return 导出进度
     */
    FeishuExportProgressVO getProgress(String jobId, Long userId);
}
