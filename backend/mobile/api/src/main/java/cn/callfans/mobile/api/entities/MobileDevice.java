package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;
import lombok.experimental.Accessors;
import org.springframework.util.StringUtils;

/**
 * <p>
 *   设备信息实体类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = false)
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
@TableName("mobile_device")
public class MobileDevice extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**主键*/
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**设备编号*/
    private String deviceCode;

    /** 设备来源（LOCAL_USB / LOCAL_LAN / LOCAL_ARM / CLOUD_PHONE / CLUSTER_SHARED 等） */
    private String assetSource;

    /**设备型号*/
    private String deviceMode;

    /**设备名称*/
    private String deviceName;

    /**设备类别*/
    private String deviceCategory;

    /**厂商*/
    private String manufacturer;

    /**设备状态*/
    private String deviceStatus;

    /**分辨率*/
    private String resolutionRatio;

    /**
     * 所属服务器ID
     */
    private Long armId;
    /**节点编号*/
    private Long nodeId;

    /**节点IP*/
    private String nodeIp;

    /**设备宿主机Ip地址*/
    private String deviceIp;
    /**
     * 电量
     */
    private  String battery;
    /**
     * 运营商
     */
    private String netOperator;
    /**链接Ip地址*/
    private String connIp;
    /**代理ADB链接IP*/
    private String proxyIp;
    /**代理ADB链接端口*/
    private String proxyPort;

    /**设备MAC地址*/
    private String deviceMac;

    /**
     * 新录入未开机的设备没有 deviceIp，setter 统一兜底为空字符串，
     * 避免下游业务（如 checkDeviceLock、Redis key 拼接、数据库 NOT NULL 约束）出现 NPE / 异常。
     */
    public void setDeviceIp(String deviceIp) {
        this.deviceIp = deviceIp == null ? "" : deviceIp;
    }

    /**
     * deviceMac 同 deviceIp 一致，未录入时默认空字符串。
     */
    public void setDeviceMac(String deviceMac) {
        this.deviceMac = deviceMac == null ? "" : deviceMac;
    }

    /**端口号*/
    private String devicePort;

    /**链接端口号*/
    private String connPort;

    /**系统版本*/
    private String systemVersion;

    /**true：已部署 false：未部署*/
    private Boolean deployed;

    /**镜像序列码*/
    private Integer conIdx;

    /**设备序号-组合*/
    private String deviceIdx;

    /**
     * 设备别名
     */
    private String deviceAliases;
    /**
     * 设备序号
     */
    private String deviceNo;

    /**imei*/
    private String imei;

    /**imsi*/
    private String imsi;

    /**基带*/
    private String baseBand;

    /**品牌*/
    private String brand;

    /**品牌主机*/
    private String deviceHost;

    /**型号*/
    private String model;

    /**集成电路卡识别码*/
    private String iccid;

    /**序号*/
    private String sn;

    /**序列号*/
    private String serialNumber;

    /**代理版本*/
    private String agentVersion;

    /**镜像版本*/
    private String systemImageSrc;

    /**镜像Id主键*/
    private String imageId;

    /**手机号码 xxx-xxxx-xxxx*/
    private String phoneNumber;

    /**标签*/
    private String tags;

    /**
     * 是否真机
     */
    private String isRealPhone;

    /**
     * 是否真机（兼容历史数据两种写法：Lite 写 "1"，平台/MySQL 侧写 "true"）。
     * 任务派发（SystemTaskServiceImpl）与幂等路径以前只认 "true"，导致 Lite 真机/共享设备被判成普通设备、
     * phones_run 退化成 ip:5555，集群任务无法路由到共享设备归属节点。
     */
    public boolean isRealPhoneFlag() {
        if (isRealPhone == null) return false;
        String v = isRealPhone.trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    /**
     * aiBox 视频端口
     */
    private String wsPort;

    /**
     * 备注
     */
    private String remark;
    /**
     * 路由IP
     * <p>
     * updateStrategy = ALWAYS：允许 null 值更新到 DB，用于取消专线时清除 route_ip
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String routeIp;

//    /**
//     * 创建时间
//     */
//    @TableField(fill = FieldFill.INSERT)
//    private LocalDateTime createTime;
//    /**
//     * 最后更新时间
//     */
//    @TableField(fill = FieldFill.INSERT_UPDATE)
//    private LocalDateTime updateTime;
//    /**
//     * 创建者，目前使用 SysUser 的 id 编号
//     *
//     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
//     */
//    @TableField(fill = FieldFill.INSERT, jdbcType = JdbcType.VARCHAR)
//    private String creator;
//    /**
//     * 更新者，目前使用 SysUser 的 id 编号
//     *
//     * 使用 String 类型的原因是，未来可能会存在非数值的情况，留好拓展性。
//     */
//    @TableField(fill = FieldFill.INSERT_UPDATE, jdbcType = JdbcType.VARCHAR)
//    private String updater;
//
//    /**
//     * 是否删除
//     */
//    @TableLogic
//    private Boolean isDeleted;

    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 关联状态
     */
    private String relationStatus;

    /**
     * 风险状态(未使用\无风险\低风险\高风险\已禁用)
     */
    private String riskStatus;

    /**
     * 是否绑定账号
     */
    private String isBindAccount;

    public void setResolutionRatio(String resolutionRatio) {
        if (!StringUtils.isEmpty(resolutionRatio) && resolutionRatio.contains(":")) {
            this.resolutionRatio = resolutionRatio.split(":")[1].trim();
        } else {
            this.resolutionRatio = resolutionRatio;
        }
    }

    /**
     * 清除设备信息
     * <p>
     * 重置成功后把身份信息置空（空字符串，不再用 "-" 占位），前端直接显示为空。
     * 用空字符串而不是 null，是因为 updateById 默认 NOT_NULL 策略会跳过 null 字段，
     * 导致这些列根本不会被更新。
     */
    public void clean() {
        this.imei = "";
        this.imsi = "";
        this.baseBand = "";
        this.brand = "";
        this.serialNumber = "";
        this.iccid = "";
        this.sn = "";
        // deviceMac 是设备物理网卡地址，重置后不会变化，故不清除
        this.phoneNumber = "";
        this.model = "";
        this.deviceMode = "";
        this.deviceName = "";
        this.deviceCategory = "";
        this.manufacturer = "";
        this.netOperator = "";
        this.deployed = false;
    }

}
