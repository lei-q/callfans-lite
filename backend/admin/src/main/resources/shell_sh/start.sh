#!/bin/sh

run_cmd() {
	cmd=$1
	eval "$cmd"
	if [ $? -ne 0 ]; then
		echo "$(date +"%Y-%m-%d %H:%M:%S") $cmd error."
		exit 1
	fi
	echo "$(date +"%Y-%m-%d %H:%M:%S") $cmd"
}

main() {
	localhostIp=$1
	localhostPort=$2
	deviceIp=$3
	PID=$(pgrep -f $localhostPort)
	echo "$localhostPort is running, will be kill it"
	kill -9 $PID
	echo "do $localhostIp:$localhostPort ----> $deviceIp:5555 start" >> out.txt
	run_cmd "/opt/arm/venv/bin/python /opt/arm/websocket_start.py $localhostIp:$localhostPort $deviceIp:5555 &" >> out.txt
	sleep 2s
	PID=$(pgrep -f $localhostPort)
	echo "$(date +"%Y-%m-%d %H:%M:%S") do $localhostIp:$localhostPort ----> $deviceIp:5555 --> PID:$PID finish" >> out.txt
}

main "$@"
