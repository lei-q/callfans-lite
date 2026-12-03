package cn.callfans.mobile.api.enums;

public enum UploadStatusEnum {
    SUCC("成功"),
    FAIL("失败");

    private String value;

    UploadStatusEnum(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }
}
