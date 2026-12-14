package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceFeedbackItem;
import cn.callfans.social.api.config.api.entities.ComplianceFeedback;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * @描述：内容合规用户动作回传服务
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface IComplianceFeedbackService extends IService<ComplianceFeedback> {

    /**
     * 批量保存用户动作，回传开关关闭时直接忽略
     *
     * @param records 动作记录
     */
    void saveRecords(List<ComplianceFeedbackItem> records);

    /**
     * 分页查询，可按类型、动作、类别、模型、内容与时间范围筛选
     *
     * @param current   页码
     * @param size      每页条数
     * @param action    动作，可为空
     * @param category  类别，可为空
     * @param type      AI 能力类型，可为空
     * @param model     模型，模糊匹配，可为空
     * @param keyword   内容关键字（命中片段/建议/最终文本），可为空
     * @param startTime 创建时间起，格式 yyyy-MM-dd HH:mm:ss，可为空
     * @param endTime   创建时间止，格式 yyyy-MM-dd HH:mm:ss，可为空
     * @return 分页结果
     */
    IPage<ComplianceFeedback> pageQuery(long current, long size, String action, String category,
                                        String type, String model, String keyword,
                                        String startTime, String endTime);
}