package cn.callfans.social.api.config.api.vo.material.library;

import lombok.Data;

@Data
public class materialTotalVO {
    /**
     * 总素材数
     */
    private String totalFileNum;

    /**
     * 总素材大小
     */
    private String totalFileSize;

    /**
     * 总文件夹数
     */
    private String totalFolderNum;
}
