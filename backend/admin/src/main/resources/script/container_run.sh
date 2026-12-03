#!/bin/bash

ANDROID_IP=192.168.10.11
NETWORK_NAME=macvlan
NETWORK_TYPE=docker0
CONTAINER_NO=0

run_cmd() {
    cmd=$1
    eval "$cmd"
    if [ $? -ne 0 ]; then
        echo "$(date +"%Y-%m-%d %H:%M:%S") $cmd error."
        exit 1
    fi
    echo $?
}


 creat_macvlan_network(){
	# 查找当前使用的网卡名称
	PARENT=$(ifconfig -a | grep RUNNING | grep -v lo | grep -v veth | grep -v docker | awk -F: '{print $1}')
	SUB_NET=$(ifconfig -a|grep inet|grep -v 127.0.0.1 | grep -v 172.17.0|grep -v inet6|awk '{print $2}' | awk -F"." '{print $1"."$2"."$3".0/24"}')

	# 物理机网卡设置为混杂模式
	run_cmd "ip link set $PARENT promisc on"
	run_cmd "docker network create -d macvlan --subnet=$SUB_NET -o macvlan_mode=bridge -o parent=$PARENT $NETWORK_NAME"
 }


docker_run() {
	CONTAINER_NAME=$1
	DATA_DIR=$2
	DOCKER_IMAGE=$3

	CONTAINER_ID=$(docker ps |grep $CONTAINER_NAME | awk '{print $1}')
	if [ "$CONTAINER_ID"x != ""x ]; then
		echo "container name $CONTAINER_NAME is exist: $CONTAINER_ID, I will delete it!"
		docker rm -f $CONTAINER_ID
		rm -rf $DATA_DIR
	fi

		run_cmd " docker run -itd --restart=always --name=$CONTAINER_NAME --hostname=$CONTAINER_NAME --privileged \
		-v $DATA_DIR:/data \
		  --network=android_macvlan \
    		 --ip=$ANDROID_IP $DOCKER_IMAGE"
}


main() {
	#set -o errexit\
	ANDROID_IP=$3
	CONTAINER_NO=$2
	DOCKER_IMAGE=$1
	CONTAINER_NAME="con"_$CONTAINER_NO
	DATA_DIR="/data/android_data/data_$CONTAINER_NO"
	run_cmd "rm -rf $DATA_DIR"
	run_cmd "mkdir -p $DATA_DIR"

	docker_run $CONTAINER_NAME $DATA_DIR $DOCKER_IMAGE
}

main "$@"