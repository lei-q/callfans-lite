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
        targetIp=$2
        loop_num=$3
        if [ ! $loop_num ]; then
                echo "loop num must not null"
        else
                for k in $( seq 1 $loop_num )
                do

                        echo "let's do it $localhostIp:1556$k ---> $targetIp:110$k start" >> restart_node.txt
                        localhostPort=1556$k
                        targetPort=110$k
                        PID=$(pgrep -f $targetPort)
                        if [ "$PID"x != ""x ]; then
                                echo "$targetPort on running : $PID"
                                kill -9 $PID
                        fi
                        run_cmd "/opt/arm/venv/bin/python /opt/arm/websocket_start.py $localhostIp:$localhostPort $targetIp:$targetPort &" >> restart_node.txt
                        sleep 1s
                        PID=$(pgrep -f $targetPort)
                        echo "$(date +"%Y-%m-%d %H:%M:%S") do $localhostIp:$localhostPort ----> $targetIp:$targetPort --> PID:$PID finish" >> restart_node.txt
                done
        fi
}


main "$@"

