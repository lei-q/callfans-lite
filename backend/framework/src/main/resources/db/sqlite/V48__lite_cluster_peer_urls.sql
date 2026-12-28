-- 集群对端保存全部候选地址：主地址不可达时心跳自动切换到可达地址，
-- 避免对端把自己内部的 Docker 网桥/虚拟网卡地址排前面导致被误判离线。
ALTER TABLE lite_cluster_peer ADD COLUMN base_urls TEXT;
