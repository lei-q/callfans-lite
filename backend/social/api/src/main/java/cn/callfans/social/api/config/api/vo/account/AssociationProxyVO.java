package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

@Data
public class AssociationProxyVO {

    /**
     * 代理id
     */
    private String proxyId;
    /**
     * 所属地区
     */
    private String area;

    /**
     * ip
     */
    private String ip;


    /**
     * 颜色
     */
    private String color;

    /**
     * 剩余天数
     */
    private String surplusDays;

    /**
     * 天数颜色
     */
    private String surplusDaysColor;

    /**
     * 绑定数量
     */
    private String bandingCount;

}