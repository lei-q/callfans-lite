package cn.callfans.mobile.server.impl.arm.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.service.arm.param.PageSelectArmParam;

import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
//import cn.callfans.skeleton.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.callfans.mobile.api.entities.ArmServer;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 *  Mapper 接口
 * </p>
 *
 * @author everyBody
 * @since 2023-12-20
 */
@Mapper
@DS(DB.CS)
public interface ArmServerMapper extends BaseMapper<ArmServer> {

    Integer countUsableMobileNumByArmId(@Param("armId") Long armId);

    default Page<ArmServer> selectPage(PageSelectArmParam param) {
        return selectPage(new Page<>(param.getPageNum(), param.getPageSize()),
                new LambdaQueryWrapper<>(ArmServer.class)
                .like(StrUtil.isNotBlank(param.getAddress()), ArmServer::getAddress, param.getAddress())
                .like(StrUtil.isNotBlank(param.getArmName()), ArmServer::getArmName, param.getArmName())
                .like(StrUtil.isNotBlank(param.getMachineRoom()), ArmServer::getMachineRoom, param.getMachineRoom())
                .like(StrUtil.isNotBlank(param.getManager()), ArmServer::getManager, param.getManager())
                .orderByDesc(ArmServer::getCreateTime)
                .orderByAsc(ArmServer::getArmState)
                .orderByDesc(ArmServer::getId));
    }
}
