#!/bin/bash

init_nft_server() {
  if [ -d $nfs_server ]; then
      echo "挂载点已存在，跳过创建"
  else
      # sudo apt purge -y nfs-kernel-server=1:1.3.4-2.1ubuntu5.5 # 进行卸载
      # 1.安装 NFS 服务器软件
      sudo apt update
      sudo apt install -y nfs-kernel-server=1:1.3.4-2.1ubuntu5.5
      # 2.创建共享目录并设置权限
      sudo mkdir -p $nfs_server
      sudo chown nobody:nogroup $nfs_server
      sudo chmod 777 $nfs_server
      # 3.编辑 /etc/exports 文件，添加共享设置 在文件中添加内容
      sudo echo "$nfs_server *(rw,sync,root_squash,no_subtree_check)" >> /etc/exports
      sudo systemctl enable nfs-kernel-server >/dev/null 2>&1
  fi
  # 5.重新加载共享配置并启动nfs 服务器
  sudo exportfs -ra
  sudo systemctl restart nfs-kernel-server
  exit 0
}

main() {
    nfs_server=$1
    init_nft_server $nfs_server
}

main "$@"