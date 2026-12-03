package cn.callfans.mobile.server.impl.forest.client.constant;

public class AndroidDockerCommandConstant {

    /**
     * 获取容器网络信息配置
     */
    public static final String COMMAND_DEVICE_NETWORK_INFO_3588 = " docker inspect %s -f='{{json .NetworkSettings.Networks.android_macvlan}}'";

    /**
     * 获取容器网络信息配置
     */
    public static final String COMMAND_DEVICE_NETWORK_INFO_3399 = " docker inspect %s -f='{{json .NetworkSettings.Networks.android10_macvlan}}'";
}
