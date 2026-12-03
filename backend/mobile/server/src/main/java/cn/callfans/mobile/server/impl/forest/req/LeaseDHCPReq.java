package cn.callfans.mobile.server.impl.forest.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;
import java.util.Map;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 21:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Accessors(chain = true)
public class LeaseDHCPReq extends BaseEntity {
    /**
     * 执行指令
     */
    private String command;
    /**
     * 服务
     */
    private List<String> service;
    /**
     * 入参
     */
    private Map<String, Object> arguments;

}
