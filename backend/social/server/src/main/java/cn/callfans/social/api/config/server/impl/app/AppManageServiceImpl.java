package cn.callfans.social.api.config.server.impl.app;

import cn.callfans.social.api.config.api.repository.ApplicationRepository;
import cn.callfans.social.api.config.api.service.app.AppManageService;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AppManageServiceImpl implements AppManageService {
    @Resource
    private ApplicationRepository applicationRepository;
    @Override
    public ApplicationManagement getById(String appId) {
        return applicationRepository.getById(appId);
    }
}
