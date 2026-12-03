package cn.callfans.mobile.server.impl.forest.client.vo;

import cn.callfans.commons.annotation.Mapping;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 设备信息
 * @author lay
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DeviceVo {

    /**
     * 宿主机 IP
     */
    private String ip;
    /**
     * 是否挂载
     */
    private String isMount;
    /**
     * 挂载路径
     */
    private String mountLike;

    /**
     * 容器 id 、设备 id 、百度盒子容器编号
     */
    @Mapping(field = "CONTAINER ID", index = 1, next = "IMAGE")
    private String containerId;

    /**
     * 镜像、型号
     */
    @Mapping(field = "IMAGE", index = 2, next = "COMMAND")
    private String image;

    /**
     * 命令、指令
     */
    @Mapping(field = "COMMAND", index = 3, next = "CREATED")
    private String command;

    /**
     * 创建时间
     */
    @Mapping(field = "CREATED", index = 4, next = "STATUS")
    private String created;

    /**
     * 状态
     */
    @Mapping(field = "STATUS", index = 5, next = "PORTS")
    private String status;

    /**
     * 端口映射信息
     */
    @Mapping(field = "PORTS", index = 6, next = "NAMES")
    private String ports;

    /**
     * 命名
     */
    @Mapping(field = "NAMES", index = 7)
    private String names;

    /**
     * 分辨率
     */
    private String wm = "1080x1920";

   /**
     * 设备独立Ip地址*/
    private String deviceIp;

   /**
     * 设备MAC地址*/
    private String deviceMac;
    /**
     * 云手机编号
     */
    private Integer conIdx;
    /**
     * aibox-视频流端口
     */
    private Integer wsPort;
}
