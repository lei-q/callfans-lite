package cn.callfans.admin.mobile.controller.admin.operator.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class GetOperatorListResp extends BaseEntity {

    /**
     * 运营商编号
     */
    private String id;
    /**
     *运营商中文名
     */
    private String operatorZhName;
    /**
     *运营商英文名
     */
    private String operatorEnName;
    /**
     *运营商全名
     */
    private String allName;
}
