package cn.callfans.mobile.server.impl.notify.mapper;


import cn.callfans.mobile.api.entities.SystemNotify;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 云手机消息通知表 Mapper 接口
 * </p>
 *
 * @author zhuyakang
 * @since 2024-04-22
 */
@Mapper

public interface SystemNotifyMapper extends BaseMapper<SystemNotify> {

    /**
     * 一键清除：按用户物理删除全部通知。
     * <p>
     * 实体继承的 BaseProfile 带 {@code @TableLogic} 逻辑删除字段，
     * BaseMapper.delete 只会 UPDATE deleted=1；这里自定义 SQL 执行真正的 DELETE。
     *
     * @param userId 被通知人 userId（notify_user）
     * @return 删除条数
     */
    @Delete("DELETE FROM mobile_system_notify WHERE notify_user = #{userId}")
    int physicalDeleteByUser(@Param("userId") String userId);

}
