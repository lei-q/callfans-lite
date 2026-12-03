package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 配置版本表（rx_config_version）
 * 用于 ETag / If-None-Match 协商：客户端带上 If-None-Match: v{configVersion}，
 * 若服务端 version 未变更则返回 304。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_config_version")
public class RxConfigVersionDO extends BaseDO {

    /** 配置项 key，单表单 key=global */
    @TableId(value = "config_key", type = IdType.INPUT)
    private String configKey;

    /** 当前配置版本号（单调递增） */
    private Integer configVersion;

    /** 完整配置 JSON 快照 */
    private String configJson;

    /** schema 版本 */
    private Integer schemaVersion;

    /** 是否必须升级 */
    private Boolean upgradeRequired;

    /** 最低兼容 App 版本 */
    private String minAppVersion;

    /** 是否开启 AES 加密 */
    private Boolean aesEnabled;

    /** 敏感词词典版本号 */
    private Integer sensitiveDictVersion;

    /** 最近一次更新时间 */
    private LocalDateTime updatedAt;
}
