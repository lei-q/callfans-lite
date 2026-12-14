package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Set;

/**
 * 通知归属解析所需的最小查询，只读业务表，不修改业务数据。
 */
@Mapper
@DS(DB.CS)
public interface NoticeOwnerMapper {

    @Select("""
            <script>
            SELECT CAST(a.id AS CHAR) FROM social_account a
            WHERE a.deleted = 0 AND a.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND (a.creator_id = #{userId} OR EXISTS (
              SELECT 1 FROM social_user_account r
              WHERE r.account_id = a.id AND r.user_id = #{userId} AND r.deleted = 0
            ))
            </script>
            """)
    List<String> selectVisibleAccounts(@Param("userId") String userId, @Param("ids") Set<String> ids);

    @Select("""
            <script>
            SELECT CAST(d.id AS CHAR) FROM mobile_device d
            WHERE d.deleted = 0 AND d.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND EXISTS (SELECT 1 FROM mobile_device_org r WHERE r.device_id = d.id AND r.user_id = #{userId})
            </script>
            """)
    List<String> selectVisibleDevices(@Param("userId") String userId, @Param("ids") Set<String> ids);

    @Select("""
            <script>
            SELECT CAST(p.id AS CHAR) FROM social_mobile_network p
            WHERE p.deleted = 0 AND p.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND (p.creator_id = #{userId} OR EXISTS (
              SELECT 1 FROM social_user_network r
              WHERE r.network_id = p.id AND r.user_id = #{userId} AND r.deleted = 0
            ))
            </script>
            """)
    List<String> selectVisibleProxies(@Param("userId") String userId, @Param("ids") Set<String> ids);

    @Select("SELECT creator_id FROM social_account WHERE id = #{id} AND deleted = 0 LIMIT 1")
    String selectAccountOwner(@Param("id") String id);

    @Select("SELECT creator_id FROM social_system_task WHERE id = #{id} AND deleted = 0 LIMIT 1")
    String selectTaskOwner(@Param("id") String id);

    @Select("SELECT creator_id FROM social_system_task WHERE plan_id = #{id} AND deleted = 0 LIMIT 1")
    String selectPlanOwner(@Param("id") String id);

    @Select("SELECT creator_id FROM mobile_device WHERE id = #{id} AND deleted = 0 LIMIT 1")
    String selectDeviceOwner(@Param("id") String id);

    @Select("SELECT DISTINCT user_id FROM social_user_account "
            + "WHERE account_id = #{id} AND deleted = 0")
    List<String> selectAccountUsers(@Param("id") String id);

    @Select("SELECT s.creator_id FROM social_account_suite_org o "
            + "JOIN social_mobile_suite s ON s.id = o.suite_id AND s.deleted = 0 "
            + "WHERE o.account_id = #{id} LIMIT 1")
    String selectAccountSuiteOwner(@Param("id") String id);

    @Select("SELECT d.creator_id FROM social_account a "
            + "JOIN mobile_device d ON d.id = a.device_id AND d.deleted = 0 "
            + "WHERE a.id = #{id} AND a.deleted = 0 LIMIT 1")
    String selectAccountDeviceOwner(@Param("id") String id);
}
