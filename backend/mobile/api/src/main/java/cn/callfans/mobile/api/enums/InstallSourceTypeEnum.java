package cn.callfans.mobile.api.enums;


public enum InstallSourceTypeEnum {
    OFTEN   ("常用安装"),

    DIRECT  ("直接安装"),

    MINIO   ("线上资源")
    ;

    private String value;

    InstallSourceTypeEnum(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }


    public static InstallSourceTypeEnum convert(String value) {
        if (null != value) {
            for (InstallSourceTypeEnum installTypeEnum : InstallSourceTypeEnum.values()) {
                if (installTypeEnum.name().equals(value)) {
                    return installTypeEnum;
                }
            }
        }
        return null;
    }
}
