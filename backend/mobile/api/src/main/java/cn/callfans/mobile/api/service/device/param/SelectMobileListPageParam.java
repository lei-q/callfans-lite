package cn.callfans.mobile.api.service.device.param;

import cn.hutool.core.net.Ipv4Util;
import cn.hutool.core.util.StrUtil;
import cn.callfans.commons.core.page.PageDomain;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class SelectMobileListPageParam extends PageDomain {
    private static final long serialVersionUID = -4073631839592003040L;

    /**查询设备状态列表 OFFLINE :离线 / ONLINE :在线 */
    private List<String> deviceStates;

    /**
     * 节点地址
     */
    private String nodeIp;
    /**
     * 序号(模糊):只匹配 device_aliases(别名);
     * 不再匹配 device_idx(组合序号)/ device_no(一代序号)/ con_idx(卡面编号),
     * 避免内嵌裸编号误命中无关设备。
     */
    private String deviceIdx;

    /**设备Ip地址*/
    private String deviceIp;

    /**代理Ip地址*/
    private String proxyIp;

    /**设备端口*/
    private String proxyPort;

    /**用户编号*/
    private String userId;
    /**
     * 查询关联的用户编号
     */
    private List<String> orgUserIds;

    /**是否展示全部， ture:展示全部,false:展示用户下设备*/
    private Boolean isShowAll = false;

    /**手机品牌列", notes = "手机品牌目前仅支持其他-other*/
    private List<String> deviceCategories;

    /**查询安卓版本列表*/
    private List<String> androidVersions;

    /**流程名称*/
    private String processName;

    /**ARM服务器ID*/
    private String armId;

    /**节点ID*/
    private String nodeId;

    /**镜像ID*/
    private String imgId;

    /**设备端口*/
    private String devicePort;
    /**
     * 设备id
     */
    private List<String> deviceIds;
    /**
     * 芯片类型
     */
    private String armChip;

    /**
     * 远程调用查询条件
     */
    private List<String> dubboArmChips;
    /**
     * IP段，支持X.X.X.X-X.X.X.X或X.X.X.X/X
     */
    private String ipRange;

    private List<String> ips;
    /**
     * 设备别名
     */
    private String deviceAliases;

    /**
     * 设备筛选
     */
    private String screening;

    /**
     * 设备搜索
     */
    private String search;

    /**
     * 设备关联状态
     */
    private String relationStatus;

    /**
     * 排序字段
     */
    private String sortType;

    /**
     * 所属服务器(节点 IP 多选,模糊搜索):与 {@code MobilePageDTO.server} 对齐,
     * XML 通过 foreach 命中任一 IP(OR);前端可传单值或数组。
     */
    private List<String> server;

    /**
     * 开始 时间
     */
    private String startTime;

    /**
     * 结束 时间
     */
    private String endTime;


    /**
     * 所属芯片
     */
    private String chip;


    /**
     * rom版
     */
    private String systemVersion;

    /**
     * 手机品牌
     */
    private String brand;

    /**
     * 手机型号
     */
    private String deviceMode;

    /**
     * 运营商
     */
    private String netOperator;

    /**
     * 手机号码
     */
    private String phoneNumber;

    /**
     * 设备版本
     */
    private String deviceArea;

    /**
     * 备注
     */
    private String remark;

    /**
     * 关联账号
     */
    private String appAccount;

    /**
     * 关联代理
     */
    private String networkIp;

    /**
     * 手机设备ip
     */
    private String mobileDeviceIp;

    /**
     * 条件
     */
    private String condition;

    /**
     * 设备锁id集合
     */
    private List<String> lockIds;

    public void setIpRange(String ipRange) {
        if (StrUtil.isNotBlank(ipRange) && ipRange.contains("-")) {
            if (ipRange.split("-").length == 2) {
                this.ipRange = ipRange.split("-")[0].concat("/32");
            } else if (ipRange.split("-").length == 3) {
                this.ipRange = ipRange;
            }
            this.ips = Ipv4Util.list(ipRange, Boolean.TRUE);
        }
    }
}
