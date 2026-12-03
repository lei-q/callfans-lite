package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.util.Date;

/**
 * <p>
 *  AppInstallRecord对象
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-06
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_install_record")
public class InstallRecord extends BaseDO {

    private static final long serialVersionUID = 1L;

   /**记录编号*/
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

   /**设备编号*/
    private Long deviceId;

   /**应用名称*/
    private String appName;

   /**安装包名称*/
    private String packageName;

   /**安装包版本号*/
    private String appVersion;

   /**安装包编号*/
    private Long appId;

   /**应用安装状态（0：已卸载，1：已安装，2：安装中）*/
    private Integer installResult;

   /**ADB返回信息*/
    private String adbMsg;

   /**安装方式（often:常用，direct:直接安装）*/
    private String installType;

   /**安装时间*/
    private Date installTime;

   /**卸载时间*/
    private Date unloadTime;

}
