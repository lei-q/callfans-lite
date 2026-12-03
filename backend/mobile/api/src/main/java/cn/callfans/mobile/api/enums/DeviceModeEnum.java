package cn.callfans.mobile.api.enums;

public enum DeviceModeEnum {

    HUAWEI("HUAWEI", "OPPO"),
    OPPO("OPPO", "OPPO"),
    OTHER("other", "其他"),
        ;

    private String name;

    private String value;

    DeviceModeEnum(String name, String value) {
        this.name = name;
        this.value = value;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
