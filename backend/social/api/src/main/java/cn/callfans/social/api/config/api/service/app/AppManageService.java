package cn.callfans.social.api.config.api.service.app;

import cn.callfans.social.api.config.api.entities.ApplicationManagement;

public interface AppManageService {
    ApplicationManagement getById(String appId);
}
