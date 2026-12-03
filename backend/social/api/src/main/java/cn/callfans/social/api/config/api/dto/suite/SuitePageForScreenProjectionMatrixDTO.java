package cn.callfans.social.api.config.api.dto.suite;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SuitePageForScreenProjectionMatrixDTO extends Page<MobileSuite> {
    /**
     * 分组名称
     */
    private String suiteName;
    /**
     * 设备地址
     */
    private String deviceIp;
    /**
     * 设备状态
     */
    private List<String> deviceStatuses = new ArrayList<>();
    /**
     * 分组编号
     */
    private String suiteId;
    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 节点IP
     */
    private String server;

    @Override
    public MobileSuite toEntity() {
        return super.convert2entity(this, MobileSuite.class);
    }
}
