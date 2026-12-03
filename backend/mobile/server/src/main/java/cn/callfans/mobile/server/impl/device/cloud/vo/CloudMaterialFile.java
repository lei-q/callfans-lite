package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 要推进云机的素材文件。
 * <p>
 * 文件已经在本地下载好了（云机够不着我们自己的对象存储，只能由后端先取回来），
 * 这里描述的是「本地这份文件要以什么名字、什么时间落到云机的什么位置」。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudMaterialFile {

    /**
     * 本地临时文件的路径
     */
    private String localPath;

    /**
     * 落到云机里的文件名（不含目录）
     */
    private String fileName;

    /**
     * 落到云机后的文件修改时间
     * <p>
     * 素材要按发布顺序排列，所以每个文件的时间依次递增几秒；
     * 云机里的文件时间由脚本接口设置，与本地文件的属性无关。
     */
    private LocalDateTime fileTime;
}
