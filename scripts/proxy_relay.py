# -*- coding: utf-8 -*-
"""临时 TCP 转发：设备 → 这台 Mac → 上游代理。

背景：上游代理只接受这台 Mac 上代理软件（TUN）的出口，设备走办公网络直连被丢弃（见 PLAN.md「代理」一节）。
这个程序只做字节转发，不解析、不记录任何内容（不含代理的账号口令）。

边界（都写死或必须显式指定）：
  - 只监听 --listen 指定的那一个地址（不要用 0.0.0.0）；
  - 只接受 --allow 里列出的客户端 IP，其余连接直接关闭；
  - 只转发到 --upstream 这一个地址；
  - 最多 --max-conns 个并发，单个连接空闲 --idle 秒后断开；
  - Ctrl-C / 结束进程即停止；不写任何文件，日志只有「客户端 IP + 连接数」。

用法：
  python3 -I scripts/proxy_relay.py --listen 192.168.9.44:11337 --upstream 69.33.8.80:1337 --allow 172.25.59.3,172.25.55.15
"""
import argparse, asyncio, ipaddress, sys, time


def addr(s):
    h, _, p = s.rpartition(':')
    ipaddress.ip_address(h)
    return h, int(p)


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--listen', required=True)
    ap.add_argument('--upstream', required=True)
    ap.add_argument('--allow', required=True, help='逗号分隔的客户端 IP')
    ap.add_argument('--max-conns', type=int, default=200)
    ap.add_argument('--idle', type=int, default=900)
    a = ap.parse_args()
    lh, lp = addr(a.listen)
    uh, up = addr(a.upstream)
    if lh in ('0.0.0.0', '::'):
        sys.exit('不允许监听 0.0.0.0，请指定具体网卡地址')
    allow = {str(ipaddress.ip_address(x.strip())) for x in a.allow.split(',') if x.strip()}
    live = 0
    stats = {'ok': 0, 'denied': 0, 'upstream_fail': 0}

    async def pipe(r, w):
        try:
            while True:
                d = await asyncio.wait_for(r.read(65536), a.idle)
                if not d:
                    break
                w.write(d)
                await w.drain()
        except Exception:
            pass
        finally:
            try:
                w.close()
            except Exception:
                pass

    async def handle(cr, cw):
        nonlocal live
        peer = cw.get_extra_info('peername')[0]
        if peer not in allow or live >= a.max_conns:
            stats['denied'] += 1
            cw.close()
            return
        live += 1
        try:
            try:
                ur, uw = await asyncio.wait_for(asyncio.open_connection(uh, up), 10)
            except Exception:
                stats['upstream_fail'] += 1
                cw.close()
                return
            stats['ok'] += 1
            await asyncio.gather(pipe(cr, uw), pipe(ur, cw))
        finally:
            live -= 1

    srv = await asyncio.start_server(handle, lh, lp)
    print(f'转发已启动：{lh}:{lp} → {uh}:{up}，只允许 {sorted(allow)}', flush=True)
    last = 0
    async with srv:
        while True:
            await asyncio.sleep(30)
            if time.time() - last >= 300 or stats['denied'] or stats['upstream_fail']:
                print(f'[{time.strftime("%H:%M:%S")}] 当前连接 {live}，累计成功 {stats["ok"]}，拒绝 {stats["denied"]}，上游失败 {stats["upstream_fail"]}', flush=True)
                last = time.time()


if __name__ == '__main__':
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
