package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 运营商
 * </p>
 *
 * @author zhuyakang
 * @since 2026-03-18
 */
@Getter
@Setter
@TableName("mobile_mobile_operator")
public class MobileOperator extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 运营商编号
     */
      @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 运营商中文名称
     */
    private String operatorZhName;

    /**
     * 运营商英文名称
     */
    private String operatorEnName;

    /**
     * 是否是海外运营商（0：国内 1：国外）
     */
    private Integer isOverseas;

    /**
     * 国家代码
     */
    private String countryCode;

    /**
     * # 手机号前缀
     */
    private String phonePrefix;

    /**
     * ICCID 发行商 ID
     */
    private String issuerId;

    /**
     * 手机号总长度
     */
    private String phoneLength;

    /**
     * MCC 码
     */
    private String mcc;

    /**
     * MNC 码（移动网络代码）
     */
    private String mnc;

//    /**
//     * 是否删除
//     */
//    @TableLogic
//    private Boolean isDeleted;

    /**
     * 时区
     */
    private String areaCodeZone;

}
