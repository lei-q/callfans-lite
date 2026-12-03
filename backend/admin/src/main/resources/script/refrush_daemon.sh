#!/bin/bash

vimDaemon(){
  # 执行jq指令
  echo "开始修改文件内容..."
  local status=0
  if [ -f temp.json ]; then
    echo "已有线程正在操作"
    return $status
  else
    sudo jq -r '.["insecure-registries"] = ["10.0.0.117:8082"]' "daemon.json" > temp.json && mv temp.json "daemon.json"
    sudo jq -r '.["registry-mirrors"] = ["http://10.0.0.117:8082"]' "daemon.json" > temp.json && mv temp.json "daemon.json"
    #打印修改之后的内容
    echo "修改后："
    json_data=$(cat daemon.json)
    echo "json_data : $json_data"
    status=1
    return $status
  fi
}

reloadDaemon(){
  # 重新加载 daemon 配置
  echo "docker重新加载daemon.json..."
  sudo systemctl daemon-reload

  echo "重启 docker引擎..."
  sudo service docker restart

}

main(){

  sudo chmod 777 /etc/docker/

  cd /etc/docker/

  # 检查是否安装 jq 工具(操作 json 文件)
  if command -v jq >/dev/null 2>&1; then
      echo "jq is installed."
          jq --version
  else
      echo "jq is not installed."
      echo "install jq now..."
      sudo apt-get install -y jq
      echo "jq installed"
  fi

  # 检查是否存在 daemon.json 配置文件
  if [ -f "daemon.json" ]; then
      echo "修改前："
      json_data=$(cat daemon.json)
      echo "json_data : $json_data"
  else
      echo "文件不存在，开始创建..."
      sudo echo "{}" > daemon.json
  fi

  #检查json内容中是否存在对应的 key
  if jq 'has("insecure-registries")' daemon.json | grep -q true && jq 'has("registry-mirrors")' daemon.json | grep -q true; then
    echo "已经初始化了 daemin.json配置"
  else
    echo "开始追加 daemon.json配置."
    vimDaemon
    status=$?

    echo "追加 daemon 的结果，1表示成功，0表示失败：$status"

    if [ "1" = "$status" ]; then
      echo "重新加载配置"
      reloadDaemon
    fi
  fi
}

main "$@"