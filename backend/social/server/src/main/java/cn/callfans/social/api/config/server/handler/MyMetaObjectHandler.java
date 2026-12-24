package cn.callfans.social.api.config.server.handler;

import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.utils.SecurityUtils;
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

    private static final String DEFAULT_USER_ID = "1";

    /** 定时任务/异步线程没有 SecurityContext，不能因此打印 ERROR 堆栈；统一回落到 admin(1)。 */
    private static LoginUser currentLoginUser() {
        try {
            return SecurityUtils.getLoginUser();
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public void insertFill(MetaObject metaObject) {
        this.strictInsertFill(metaObject, "createTime", LocalDateTime::now, LocalDateTime.class);
        this.strictInsertFill(metaObject, "updateTime", LocalDateTime::now, LocalDateTime.class);
        LoginUser loginUser = currentLoginUser();
        String userId = loginUser != null && loginUser.getUserId() != null
                ? String.valueOf(loginUser.getUserId()) : DEFAULT_USER_ID;
        this.strictInsertFill(metaObject, "creatorId", String.class, userId);
        this.strictInsertFill(metaObject, "updatorId", String.class, userId);
        if (loginUser != null && loginUser.getDeptId() != null) {
            this.strictInsertFill(metaObject, "deptId", Long.class, loginUser.getDeptId());
        }
        this.strictInsertFill(metaObject, "version", Integer.class, 0);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        this.strictUpdateFill(metaObject, "updateTime", LocalDateTime::now, LocalDateTime.class);
        LoginUser loginUser = currentLoginUser();
        String userId = loginUser != null && loginUser.getUserId() != null
                ? String.valueOf(loginUser.getUserId()) : DEFAULT_USER_ID;
        this.strictUpdateFill(metaObject, "updatorId", String.class, userId);
    }
}
