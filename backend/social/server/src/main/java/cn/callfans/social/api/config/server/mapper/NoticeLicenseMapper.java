package cn.callfans.social.api.config.server.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 许可证在 plat_form 库，N5 扫描只读查询；库名不存在时由调用方 catch。
 */
@Mapper
public interface NoticeLicenseMapper {

    @Select("SELECT id, customer_name AS customerName, expiration_time AS expirationTime "
            + "FROM plat_form.license "
            + "WHERE deleted = 0 AND expiration_time IS NOT NULL AND expiration_time <= #{deadline}")
    List<Map<String, Object>> selectExpiring(@Param("deadline") LocalDateTime deadline);
}