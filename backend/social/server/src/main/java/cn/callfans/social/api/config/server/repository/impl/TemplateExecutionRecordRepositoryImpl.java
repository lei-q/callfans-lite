package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.TemplateExecutionRecordRepository;
import cn.callfans.social.api.config.api.entities.TemplateExecutionRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class TemplateExecutionRecordRepositoryImpl  extends BaseRepositoryImpl<TemplateExecutionRecord> implements TemplateExecutionRecordRepository {
    @Override
    public BaseMapper<TemplateExecutionRecord> getMapper() {
        return buildMapper(TemplateExecutionRecord.class);
    }

    @Override
    public IService<TemplateExecutionRecord> getService() {
        return buildService(TemplateExecutionRecord.class);
    }
}
