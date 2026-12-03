package cn.callfans.social.api.config.server.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.vo.app.ApplicationTypeVO;
import cn.callfans.social.api.config.api.vo.app.DynamicFormColumnVO;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@DS(DB.CS)
public interface DynamicFormMapper extends BaseMapper<DynamicForm> {
    /**
     * 查询表结构
     * @return 结果
     */
    List<DynamicFormColumnVO> queryDynamicFormTable();

    /**
     * 查询应用功能
     * @param id 功能id
     * @return 结果
     */
    DynamicForm queryDynamicFormById(@Param("id") String id);

    List<ApplicationTypeVO> listAppType(@Param("applicationIds") List<Long> applicationIds, @Param("applicationStatus") Integer applicationStatus);
}
