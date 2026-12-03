package cn.callfans.social.api.config.server.impl;




import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.dto.template.TemplateExecutionRecordPageDTO;
import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.vo.template.TemplateExecNowDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordDetailVO;
import cn.callfans.social.api.config.api.vo.template.TemplateExecutionRecordVO;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.AigcExecDetail;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.server.mapper.TemplateExecutionRecordMapper;
import cn.callfans.social.api.config.api.service.ITemplateExecutionRecordService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.ArrayList;
import java.util.List;

@Service
@DS(DB.CS)

public class TemplateExecutionRecordServiceImpl extends ServiceImpl<TemplateExecutionRecordMapper, TemplateExecutionRecord> implements ITemplateExecutionRecordService {

    @Value("${callfans.profile.flag:uat}")
    private String profileFlag;
    @Resource
    private TemplateLibraryRepository templateLibraryRepository;
    @Resource
    private RedisUtil redisUtil;

    @Resource
    private MessageSource messageSource;

    /**
     * 模板库记录分页查询
     *
     * @param templateExecutionRecordPageDTO 模板库记录分页查询参数
     * @return 结果
     */
    @Override
    public IPage<TemplateExecutionRecordVO> findPage(TemplateExecutionRecordPageDTO templateExecutionRecordPageDTO) {

        // 查询模板库执行记录
        TemplateLibrary templateLibrary = templateLibraryRepository.getById(templateExecutionRecordPageDTO.getTemplateLibraryId());
        if (EmptyUtil.isNullOrEmpty(templateLibrary)) {
            String message = messageSource.getMessage("template.library.not.exists",
                    null, "模板库不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 构建分页对象
        Page<TemplateExecutionRecord> page = new Page<>(templateExecutionRecordPageDTO.getCurrent(), templateExecutionRecordPageDTO.getSize());

        // 分页查询模板库执行记录
        LambdaQueryWrapper<TemplateExecutionRecord> eq = new LambdaQueryWrapper<TemplateExecutionRecord>()
                .eq(TemplateExecutionRecord::getTemplateLibraryId, templateExecutionRecordPageDTO.getTemplateLibraryId())
                .orderByDesc(TemplateExecutionRecord::getStartTime);
        // 分页时排除大字段信息，仅仅在详情时展示
        eq.select(TemplateExecutionRecord.class, info -> !info.getColumn().equals("workflowRequest")
                || !info.getColumn().equals("workflowParam") || !info.getColumn().equals("assembles"));
        IPage<TemplateExecutionRecord> recordPage = this.page(page, eq);

        // 将查询结果转换为 VO 并返回
        List<TemplateExecutionRecordVO> voList = recordPage.getRecords().stream()
                .map(this::convertToVO)
                .toList();

        // 创建新的分页对象并设置分页信息和记录列表
        return new Page<TemplateExecutionRecordVO>(recordPage.getCurrent(), recordPage.getSize(), recordPage.getTotal())
                .setRecords(voList);
    }

    @Override
    public TemplateExecutionRecordDetailVO getDetail(String id) {
        TemplateExecutionRecord detail = getById(id);
        TemplateExecutionRecordDetailVO copy = PropertyUtils.copy(detail, TemplateExecutionRecordDetailVO.class);
        if (CollUtil.isEmpty(detail.getWorkflowRequest())) {
            return copy;
        }
        List<AigcExecDetail> details = new ArrayList<>();
        detail.getWorkflowRequest().forEach(i -> i.keySet().forEach((key) -> {
            String taskKey = profileFlag.concat(":" + RedisKeyUtils.AI_TASK_KEY + detail.getBp().concat(":".concat(String.valueOf(i.get(key)))));
            if (redisUtil.hasKey(taskKey)) {
                details.add(PropertyUtils.copy(redisUtil.get(taskKey), AigcExecDetail.class));
            }
        }));
        copy.setExecDetail(details);
        copy.setActualFinishTime(detail.getActualTime());
        return copy;
    }

    @Override
    public TemplateExecNowDetailVO getNow(String templateId) {
        LambdaQueryWrapper<TemplateExecutionRecord> eq = Wrappers.lambdaQuery(TemplateExecutionRecord.class).eq(TemplateExecutionRecord::getTemplateLibraryId, templateId)
//                .eq(TemplateExecutionRecord::getExecutionStatus, TemplateStatusEnum.IN_EXECUTION)
                .orderByDesc(TemplateExecutionRecord::getStartTime).last("limit 1");
        if (this.exists(eq)) {
            TemplateExecutionRecord one = this.getOne(eq);
            TemplateExecNowDetailVO copy = PropertyUtils.copy(one, TemplateExecNowDetailVO.class);
            List<AigcExecDetail> details = new ArrayList<>();
            copy.setActualFinishTime(one.getActualTime());
            if (CollUtil.isEmpty(one.getWorkflowRequest())) {
                return copy;
            }
            one.getWorkflowRequest().forEach(i -> i.keySet().forEach((key) -> {
                String taskKey = profileFlag.concat(":" + RedisKeyUtils.AI_TASK_KEY + one.getBp().concat(":".concat(String.valueOf(i.get(key)))));
                if (redisUtil.hasKey(taskKey)) {
                    AigcExecDetail execDetail = PropertyUtils.copy(redisUtil.get(taskKey), AigcExecDetail.class);

                    // 对errorMsg进行国际化处理
                    if (execDetail.getErrorMsg() != null) {
                        String errorMsg = (String) execDetail.getErrorMsg();
                        String messageKey;

                        // 根据错误消息内容确定消息键
                        if ("成功".equals(errorMsg) || "SUCCESS".equalsIgnoreCase(errorMsg)) {
                            messageKey = "aigc.task.success"; // 对应 messages 中的成功消息键
                        } else if ("失败".equals(errorMsg) || "FAIL".equalsIgnoreCase(errorMsg) || "FAILURE".equalsIgnoreCase(errorMsg)) {
                            messageKey = "aigc.task.failure"; // 对应 messages 中的失败消息键
                        } else {
                            // 如果不是标准的成功/失败消息，尝试直接国际化
                            messageKey = "aigc.task." + errorMsg.toLowerCase().replace(" ", ".");
                        }

                        // 获取国际化文本
                        String localizedErrorMsg = messageSource.getMessage(
                                messageKey,
                                null,
                                errorMsg, // 如果找不到对应的消息，使用原始文本作为默认值
                                LocaleContextHolder.getLocale()
                        );

                        execDetail.setErrorMsg(localizedErrorMsg);
                    }

                    details.add(execDetail);
                }
            }));
            copy.setExecNowDetail(details);
            return copy;
        }
        return null;
    }

    /**
     * 将 TemplateExecutionRecord 转换为 TemplateExecutionRecordVO
     *
     * @param record 模板库执行记录
     * @return 转换后的 VO 对象
     */
    private TemplateExecutionRecordVO convertToVO(TemplateExecutionRecord record) {
        TemplateExecutionRecordVO vo = new TemplateExecutionRecordVO();
        vo.setId(record.getId().toString());
        vo.setTemplateLibraryId(record.getTemplateLibraryId());
        vo.setStartTime(record.getStartTime());
        vo.setEndTime(record.getEndTime());

        // 国际化状态文本
        String statusText = messageSource.getMessage(
                record.getExecutionStatus().getContent(),
                null,
                record.getExecutionStatus().getContent(),
                LocaleContextHolder.getLocale()
        );
        vo.setExecutionStatus(statusText);

        vo.setFailureReason(record.getFailureReason());
        vo.setBp(record.getBp());
        vo.setActualFinishTime(record.getActualTime());
        return vo;
    }
}
