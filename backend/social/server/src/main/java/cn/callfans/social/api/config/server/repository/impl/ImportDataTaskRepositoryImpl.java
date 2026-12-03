package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.social.api.config.api.entities.ImportDataTask;
import cn.callfans.social.api.config.api.repository.ImportDataTaskRepository;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)
public class ImportDataTaskRepositoryImpl extends BaseRepositoryImpl<ImportDataTask> implements ImportDataTaskRepository {
    @Override
    public BaseMapper<ImportDataTask> getMapper() {
        return buildMapper(ImportDataTask.class);
    }

    @Override
    public IService<ImportDataTask> getService() {
        return buildService(ImportDataTask.class);
    }
}
