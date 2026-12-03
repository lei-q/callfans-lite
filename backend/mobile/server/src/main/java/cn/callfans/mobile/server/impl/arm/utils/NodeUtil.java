package cn.callfans.mobile.server.impl.arm.utils;

import cn.hutool.core.util.StrUtil;

/**
 * @描述：节点工具
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月09日 13:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class NodeUtil {

    public static String createConnIp(String nodeIp) {
        if (!StrUtil.isEmpty(nodeIp) && nodeIp.contains(".")) {
            String[] split = nodeIp.split("\\.");
            if (split.length >= 4) {
                String proxyIp ;
                int t = Integer.parseInt(split[3]);
                if (t>=10) proxyIp = "1".concat(String.valueOf(t)); else proxyIp = "10".concat(String.valueOf(t));
                split[3] = String.valueOf(t);
                StringBuilder proxy = new StringBuilder();
                for (int i = 0; i < split.length; i++) {
                    if (i == 0) {
                        proxy.append(split[i]);
                    } else{
                        if (i != 3)proxy.append(".".concat(split[i])) ;else proxy.append(".".concat(proxyIp));
                    }
                }
                return proxy.toString();
            }
        }
        return null;
    }
}
