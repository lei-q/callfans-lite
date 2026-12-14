package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceFeedbackItem;
import cn.callfans.social.api.config.api.entities.ComplianceFeedback;
import cn.callfans.social.api.config.api.service.IComplianceFeedbackService;
import cn.callfans.social.api.config.server.mapper.ComplianceFeedbackMapper;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * @描述：内容合规用户动作回传服务实现
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)
public class ComplianceFeedbackServiceImpl
        extends ServiceImpl<ComplianceFeedbackMapper, ComplianceFeedback>
        implements IComplianceFeedbackService {

    private static final int WORD_MAX = 200;

    private static final int TEXT_MAX = 500;

    private static final int PLATFORM_MAX = 64;

    private static final int MODEL_MAX = 64;

    /**
     * 企业级回传开关，关闭后不落库
     */
    @Value("${compliance.feedback.enabled:true}")
    private boolean enabled;

    @Override
    public void saveRecords(List<ComplianceFeedbackItem> records) {
        if (!enabled || records == null || records.isEmpty()) {
            return;
        }
        List<ComplianceFeedback> entities = new ArrayList<>(records.size());
        for (ComplianceFeedbackItem item : records) {
            if (item == null || StrUtil.isBlank(item.getWord())) {
                continue;
            }
            ComplianceFeedback entity = new ComplianceFeedback();
            entity.setType(cut(StrUtil.blankToDefault(item.getType(), "AI_REVIEW"), 32));
            entity.setWord(cut(item.getWord(), WORD_MAX));
            entity.setCategory(cut(item.getCategory(), 32));
            entity.setLevel(cut(item.getLevel(), 16));
            entity.setSource(cut(item.getSource(), 16));
            entity.setDomain(cut(item.getDomain(), 16));
            entity.setModel(cut(item.getModel(), MODEL_MAX));
            entity.setPlatform(cut(item.getPlatform(), PLATFORM_MAX));
            entity.setAction(cut(item.getAction(), 16));
            entity.setSuggestion(cut(item.getSuggestion(), TEXT_MAX));
            entity.setFinalText(cut(item.getFinalText(), TEXT_MAX));
            entity.setLexiconVersion(cut(item.getLexiconVersion(), 32));
            entity.setReviewId(cut(item.getReviewId(), 64));
            entity.setEntry(cut(item.getEntry(), 32));
            entities.add(entity);
        }
        if (!entities.isEmpty()) {
            saveBatch(entities);
        }
    }

    @Override
    public IPage<ComplianceFeedback> pageQuery(long current, long size, String action, String category,
                                               String type, String model, String keyword,
                                               String startTime, String endTime) {
        long pageNum = current < 1 ? 1 : current;
        long pageSize = size < 1 ? 20 : Math.min(size, 200);
        LambdaQueryWrapper<ComplianceFeedback> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StrUtil.isNotBlank(action), ComplianceFeedback::getAction, action)
                .eq(StrUtil.isNotBlank(category), ComplianceFeedback::getCategory, category)
                .eq(StrUtil.isNotBlank(type), ComplianceFeedback::getType, type)
                .like(StrUtil.isNotBlank(model), ComplianceFeedback::getModel, model)
                .and(StrUtil.isNotBlank(keyword), w -> w
                        .like(ComplianceFeedback::getWord, keyword)
                        .or().like(ComplianceFeedback::getSuggestion, keyword)
                        .or().like(ComplianceFeedback::getFinalText, keyword))
                .ge(StrUtil.isNotBlank(startTime), ComplianceFeedback::getCreateTime, startTime)
                .le(StrUtil.isNotBlank(endTime), ComplianceFeedback::getCreateTime, endTime)
                .orderByDesc(ComplianceFeedback::getCreateTime);
        return page(new Page<>(pageNum, pageSize), wrapper);
    }

    private String cut(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}