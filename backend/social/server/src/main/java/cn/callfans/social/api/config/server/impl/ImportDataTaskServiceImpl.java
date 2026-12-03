package cn.callfans.social.api.config.server.impl;


import cn.callfans.social.api.config.api.entities.ImportDataTask;
import cn.callfans.social.api.config.api.service.IImportDataTaskService;
import cn.callfans.social.api.config.server.mapper.ImportDataTaskMapper;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class ImportDataTaskServiceImpl extends ServiceImpl<ImportDataTaskMapper, ImportDataTask> implements IImportDataTaskService {
}
