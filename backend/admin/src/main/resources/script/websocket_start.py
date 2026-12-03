import sys
import websockify


def start_server(listen_host, listen_port, target_host, target_port):
    proxy = websockify.WebSocketProxy(listen_host=listen_host,
                                      listen_port=listen_port,
                                      target_host=target_host,
                                      target_port=target_port,
                                      daemon=False
                                      )

    proxy.start_server()


if __name__ == '__main__':
    args = sys.argv
    if len(args) != 3:
        print("输入参数错误!")

    local_config = args[1]
    phone_config = args[2]

    try:
        listen_info = local_config.split(":")
        target_info = phone_config.split(":")
        listen_host = listen_info[0]
        listen_port = listen_info[1]
        target_host = target_info[0]
        target_port = target_info[1]
    except:
        print("输入参数错误!")
    start_server(listen_host, listen_port, target_host, target_port)
