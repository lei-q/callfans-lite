package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.TemplateLibraryRepository;
import cn.callfans.social.api.config.api.entities.TemplateLibrary;
import cn.callfans.social.api.config.server.mapper.TemplateLibraryMapper;
import cn.callfans.social.api.config.server.producer.AigcTaskProducer;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.List;

@Service
@DS(DB.CS)

public class TemplateLibraryRepositoryImpl extends BaseRepositoryImpl<TemplateLibrary> implements TemplateLibraryRepository {

    @Resource
    private TemplateLibraryMapper templateLibraryMapper;

    @Resource
    private AigcTaskProducer aigcTaskProducer;

    @Override
    public List<TemplateLibrary> selectProductTemplate() {
        return templateLibraryMapper.selectProductTemplate();
    }

    @Override
    public void sendStartMsg(String startCacheKey) {
        aigcTaskProducer.sendStartMessage(startCacheKey);
    }

    @Override
    public void sendSyncMsg(String startCacheKey, String componentId) throws InterruptedException {
        aigcTaskProducer.sendSyncMessage(startCacheKey, componentId);
    }

    @Override
    public void cancelTask(String cancelCacheKey) {
        aigcTaskProducer.sendCancelMessage(cancelCacheKey);
    }

    @Override
    public BaseMapper<TemplateLibrary> getMapper() {
        return buildMapper(TemplateLibrary.class);
    }

    @Override
    public IService<TemplateLibrary> getService() {
        return buildService(TemplateLibrary.class);
    }
}
