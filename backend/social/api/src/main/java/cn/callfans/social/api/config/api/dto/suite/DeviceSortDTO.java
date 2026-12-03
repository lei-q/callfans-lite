package cn.callfans.social.api.config.api.dto.suite;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class DeviceSortDTO {

    /**
     * 目标分组id
     */
    private String suiteId;

    /**
     * 源分组id（跨组拖拽时传入，为空表示同组排序）
     */
    private String sourceSuiteId;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}
