package cn.callfans.social.api.config.server.handler;

import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.utils.SecurityUtils;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * @author lay
 */
@Slf4j
@Component
public class MyMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        log.info("start insert fill ....");
        this.strictInsertFill(metaObject, "createTime", LocalDateTime::now, LocalDateTime.class);
        this.strictInsertFill(metaObject, "updateTime", LocalDateTime::now, LocalDateTime.class);
        try {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            this.strictInsertFill(metaObject, "creatorId", String.class, String.valueOf(loginUser.getUserId()));
            this.strictInsertFill(metaObject, "updatorId", String.class, String.valueOf(loginUser.getUserId()));
            this.strictInsertFill(metaObject, "deptId", Long.class, loginUser.getDeptId());
        } catch (Exception e) {
            if (ObjectUtil.isNull(metaObject.getValue("creatorId"))) {
                log.error("默认赋值 admin 用户");
                this.strictInsertFill(metaObject, "creatorId", String.class, "1");
                this.strictInsertFill(metaObject, "updatorId", String.class, "1");
            }
            log.error(e.getMessage());
        }
        this.strictInsertFill(metaObject, "version", Integer.class, 0);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        log.info("start update fill ....");
        this.strictUpdateFill(metaObject, "updateTime", LocalDateTime::now, LocalDateTime.class);
        try {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            this.strictUpdateFill(metaObject, "updatorId", String.class, String.valueOf(loginUser.getUserId()));
        } catch (Exception e) {
            log.error(e.getMessage());
            this.strictUpdateFill(metaObject, "updatorId", String.class, "1");
        }

    }
}