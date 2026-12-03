package cn.callfans.mobile.server.impl.arm.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.service.arm.dto.PageSelectNodeDTO;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.service.arm.param.SelectPageNodeParam;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;


/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Mapper
@DS(DB.CS)
public interface ArmNodesMapper extends BaseMapper<ArmNodes> {

    Long exitNodeId(@Param("armId") String armId, @Param("nodeId") String nodeId);

    Page<PageSelectNodeDTO> selectPage(@Param("page") IPage<PageSelectNodeDTO> page, @Param("con") SelectPageNodeParam param);
}
