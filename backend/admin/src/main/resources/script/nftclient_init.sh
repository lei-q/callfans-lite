#!/bin/bash

init_nft_client() {
   # 存在问题，3588/3399 节点ubuntu系统可能已经安装低版本 nfs-common，需要重新安装高版本，
   # 可以使用
  sudo apt purge -y nfs-common # 进行卸载
  # 6.在客户端安进行挂载
   # - 安装 NFS 客户端软件
  sudo apt update
  sudo apt install -y nfs-common=1:1.3.4-2.1ubuntu5.5
   # - 创建挂载点
  if [ -d $local_mount_path ]; then
    echo "挂载点已存在，跳过创建"
    # - 手动挂载共享目录
    sudo mount $mount_server $local_mount_path
  else
    sudo mkdir -p $local_mount_path
    # - 手动挂载共享目录
    sudo mount $mount_server $local_mount_path
    # - 验证挂载并查看挂载状态
    # df -Th
    # 7. 使挂载在系统重启时自动生效，编辑/etc/fstab 文件并添加一行
    echo "$mount_server $local_mount_path nfs defaults 0 0" >> /etc/fstab
  fi
  # 8. 重新挂载 /etc/fstab 中的条目已验证配置
  sudo mount -a
  exit 0
}

main() {
	mount_server=$1
	local_mount_path=$2
	init_nft_client $mount_server $local_mount_path
}

main "$@"