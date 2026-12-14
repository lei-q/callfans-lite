package cn.callfans.mobile.server.impl.notice.mapper;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.NoticeRecipientDO;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
@DS(DB.CS)
public interface NoticeRecipientMapper extends BaseMapper<NoticeRecipientDO> {
    @Select("""
            SELECT COALESCE(r.visible_biz_ids, n.biz_ids)
            FROM mobile_notice n JOIN mobile_notice_recipient r ON r.notice_id = n.id
            WHERE n.merged_into_id = #{batchId} AND r.user_id = #{userId} AND r.ignored_flag = 0
            """)
    List<String> selectMergedVisibleBizIds(@Param("batchId") Long batchId, @Param("userId") String userId);
}
