//package cn.callfans.mobile.server.config.handler.dbhandler;
//
//import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
//import cn.callfans.mobile.api.dataobject.BaseDB;
//import org.apache.ibatis.reflection.MetaObject;
//import org.springframework.stereotype.Component;
//
//import java.time.LocalDateTime;
//import java.util.Objects;
//
//import static cn.callfans.commons.utils.SecurityUtils.getLoginUser;
//
///**
// * @描述： 通用参数填充实现类 如果没有显式的对通用参数进行赋值，这里会对通用参数进行填充、赋值
// * @創建人： Harman/Kardon
// * @創建時間： 2024年07月26日 11:03
// * @Copyright (c) SH-GUYUAN-版權所有
// */
//@Component(value = "mobileMetaObjectHandler")
//public class DefaultDBFieldHandler implements MetaObjectHandler {
//
//    @Override
//    public void insertFill(MetaObject metaObject) {
//        if (Objects.nonNull(metaObject) && metaObject.getOriginalObject() instanceof BaseDB baseDO) {
//
//            LocalDateTime current = LocalDateTime.now();
//            // 创建时间为空，则以当前时间为插入时间
//            if (Objects.isNull(baseDO.getCreateTime())) {
//                baseDO.setCreateTime(current);
//            }
//            // 更新时间为空，则以当前时间为更新时间
//            if (Objects.isNull(baseDO.getUpdateTime())) {
//                baseDO.setUpdateTime(current);
//            }
//
//            Long userId = getLoginUser().getUserId();
//            // 当前登录用户不为空，创建人为空，则当前登录用户为创建人
//            if (Objects.nonNull(userId) && Objects.isNull(baseDO.getCreator())) {
//                baseDO.setCreator(userId.toString());
//            }
//            // 当前登录用户不为空，更新人为空，则当前登录用户为更新人
//            if (Objects.nonNull(userId) && Objects.isNull(baseDO.getUpdater())) {
//                baseDO.setUpdater(userId.toString());
//            }
//        } else if (Objects.nonNull(metaObject)) {
//            Long userId = getLoginUser().getUserId();
//            if (null == userId) userId = 1L;
//            this.strictInsertFill(metaObject, "createTime", LocalDateTime::now, LocalDateTime.class);
//            this.strictInsertFill(metaObject, "updateTime", LocalDateTime::now, LocalDateTime.class);
//            this.strictInsertFill(metaObject, "creator", String.class, String.valueOf(userId));
//            this.strictUpdateFill(metaObject, "updater", String.class, String.valueOf(userId));
//        }
//    }
//
//    @Override
//    public void updateFill(MetaObject metaObject) {
//
//        // 更新时间为空，则以当前时间为更新时间
//        Object modifyTime = getFieldValByName("updateTime", metaObject);
//        if (Objects.isNull(modifyTime)) {
//            setFieldValByName("updateTime", LocalDateTime.now(), metaObject);
//        }
//
//        // 当前登录用户不为空，更新人为空，则当前登录用户为更新人
//        Object modifier = getFieldValByName("updater", metaObject);
//        Long userId = getLoginUser().getUserId();
//        if (Objects.nonNull(userId) && Objects.isNull(modifier)) {
//            setFieldValByName("updater", userId.toString(), metaObject);
//        }
//    }
//}
