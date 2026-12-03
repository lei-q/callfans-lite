package cn.callfans.mobile.api.enums;

import lombok.Getter;

@Getter
public enum OperateEnum_ARM {
    CPU             ("?queen&lscpu", "获取cpu信息"),
    NODE            ("?getnodes", "获取节点信息"),
    RESTART         ("?resetnode&%s", "重启节点"),
    POWER_ON        ("?powernode&%s&on", "节点开机"),
    SHUTDOWN        ("?powernode&%s&off", "节点关机"),
    ;

    private String instruct;

    private String value;

    OperateEnum_ARM(String instruct, String value) {
        this.instruct = instruct;
        this.value = value;
    }

    public static OperateEnum_ARM convert(String name) {
        for (OperateEnum_ARM value : OperateEnum_ARM.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }
}
