package cn.callfans.mobile.api.enums;

public enum InstallStatusEnum {
    UNLOADED(0, "已卸载"),
    INSTALLED(1, "已安装"),
    INSTALLING(2, "安装中");

    private Integer code;
    private String result;

    InstallStatusEnum(Integer code, String result) {
        this.code = code;
        this.result = result;
    }


    public Integer getCode() {
        return code;
    }

    public void setCode(Integer code) {
        this.code = code;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }
}
