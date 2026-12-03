#!/bin/bash
set -x
current_ip=$1
params=("$@")
echo $current_ip
echo "======================="
k=1
for ip in "${params[@]}"; do
  if [ $current_ip == $ip ]; then
      continue
  fi
  localhost_port=1556$k
  PID=$(pgrep -f $localhost_port)
  if [ "$PID"x != ""x ]; then
      echo "$localhost_port on running : $PID"
      kill -9 $PID
  fi
  eval "python3 websocket_start.py $current_ip:$localhost_port $ip:5555 &" >> restart_node.txt
  let k++
  sleep 1s
  PID=$(pgrep -f $localhost_port)
  echo "$(date +"%Y-%m-%d %H:%M:%S") do $current_ip:$localhost_port ----> $ip:5555 --> PID:$PID finish" >> restart_node.txt
done
