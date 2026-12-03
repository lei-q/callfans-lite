package cn.callfans.mobile.server.impl.forest.client.constant;

/**
 * @描述：节点常规使用常量
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月28日 16:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class NodeCommandConstant {
    /**
     * 获取根目录磁盘总大小
     */
    public static final String SYSTEM_TOTAL_PARTITIONS_SIZE = "df -h / | grep '^/' | awk '{print $2}'";
    /**
     * 获取根目录磁盘总大小
     */
    public static final String SYSTEM_USE_PARTITIONS_SIZE = "df -h / | grep '^/' | awk '{print $5}'";
    /**
     * 检查节点是否已经安装nfs-client
     */
    public static final String NODE_MOUNT_CLIENT_CHECK = "dpkg -l |grep nfs-common";
    /**
     * 检查磁盘是否已经已经安装nfs-server
     */
    public static final String NODE_MOUNT_SERVER_CHECK = "systemctl status nfs-server.service / | grep 'active (exited)' -wc";//"dpkg -l |grep nfs-kernel-server";
    /**
     * 安装nfs-server
     */
    public static final String INSTALL_NFS_SEVER = "sh nftserver_init.sh ";
    /**
     * 安装nfs-client
     */
    public static final String INSTALL_NFS_CLIENT = "sh nftclient_init.sh ";
    /**
     * 获取系统信息及版本
     */
    public static final String NODE_SYSTEM_INFO = "cat /etc/os-release "; // | grep PRETTY_NAME=
    /**
     * 获取系统实时内存信息
     */
    public static final String MEMORY_INFO = "free -h";
    /**
     * 获取cpu信息
     */
    public static final String CPU_INFO = "top";
    /**
     * 获取硬盘信息
     */
    public static final String PARTITIONS_INFO = "LANG=C df -Th";
    /**
     * 解除挂载
     */
    public static final String UMOUNT_DIR = "umount -lf {mount_path} && echo '# UNCONFIGURED FSTAB FOR BASE SY' > /etc/fstab ";
    /**
     *
     */
    public static final String NETWORK_STATUS = "iftop -t -s 5 > network_speed.txt ";
    /**
     * 备份节点数据
     */
    public static final String BACKUP_NODE_ANDROID = " bash back_android.sh %s";

    /**
     * 删除备份节点数据
     */
    public static final String RM_BACKUP_NODE_ANDROID = "rm -rf %s";
    /**
     * 将备份文件转移到外部
     */
    public static final String CP_FILE_TO_OUT = "cp %s %s";
}
