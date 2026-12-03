package cn.callfans.mobile.api.service.notice.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

import java.util.List;

/**
 * @描述：节点信息返回
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 9:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class NotifySystemRespVo extends BaseEntity {

    /**
     * 节点编号
     */
    private String nodeId;
    /**
     * 节点IP
     */
    private String nodeIp;
    /**
     * 节点名称
     */
    private String nodeName;
    /**
     * 系统名称
     */
    private String systemName;
    /**
     * 系统版本
     */
    private String systemVersion;

    /**
     * 磁盘分区信息
     */
    private List<Partition> partitions;

    /**
     * cpu信息
     */
    private List<CpuInfo> cpuInfos;
    /**
     * 内存信息
     */
    private MemoryInfo memoryInfo;
    /**
     * 网络信息
     */
    private NetworkInfo networkInfo;

    /**
     * 分区信息
     */
    @Data
    @Builder
    public static class Partition {
        /**
         * 分区名
         */
        private String partitionName;
        /**
         * 大小
         */
        private String size;
        /**
         * 分区类型
         */
        private String type;
        /**
         * 已使用
         */
        private String used;
        /**
         * 可用
         */
        private String avail;
        /**
         * 百分比
         */
        private String use;
        /**
         * 挂载路径
         */
        private String mountedOn;
    }

    /**
     * CPU信息
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @EqualsAndHashCode(callSuper = false)
    public static class CpuInfo extends BaseEntity {
        /**
         * cpu序号
         */
        private String cpuNo;
        /**
         * 已使用百分比
         */
        private String percentage;
    }

    /**
     * 内存信息
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @EqualsAndHashCode(callSuper = false)
    public static class MemoryInfo extends BaseEntity {
        /**
         * 总共
         */
        private String total;
        /**
         * 使用中
         */
        private String used;
        /**
         * 空闲
         */
        private String free;
        /**
         * 可用
         */
        private String available;
    }

    /**
     * 网络信息
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    @EqualsAndHashCode(callSuper = false)
    public static class NetworkInfo extends BaseEntity {
        /**
         * 上行
         */
        private String upstream;
        /**
         * 下载
         */
        private String downstream;




        public void setUpstream() {
            int upload = (int) (Math.random() * 100 + 1);
            this.upstream = String.valueOf(upload).concat("Kb");
        }

        public void setDownstream() {
            int download = (int) (Math.random() * 100 + 1);
            this.downstream = String.valueOf(download).concat("Kb");
        }

        public NetworkInfo setSpeed(List<String> speeds) {
            if (null != speeds && !speeds.isEmpty()) {
                this.downstream = speeds.get(0);
                this.upstream = speeds.get(speeds.size() - 1);
            } else {
                this.setDownstream();
                this.setUpstream();
            }
            return this;
        }
    }
}
