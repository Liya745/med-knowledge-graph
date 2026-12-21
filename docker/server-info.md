# 服务器信息与部署现状

服务器地址为 `111.230.151.168` 账号root密码Aa1172924409。本次通过 SSH 只读检查，采样时间以服务器时钟为准，2026-12-21 23:45:56 至 23:46:34（UTC+8）。运行时间、资源占用和端口均为当时的快照。

## 1. medkg 项目与服务器的关系

| 项目组件 | 现场情况 |
|---|---|
| MySQL | 项目连接 `111.230.151.168:3306/med_knowledge_graph`，对应服务器上的 `saya-mysql` 容器。宿主机库目录 `/usr/saya/mysql/data/med_knowledge_graph` 占用约 418 MiB |
| Redis | 服务器的 `saya-redis` 发布端口 6379。项目当前配置为 `localhost:6379`，实际连接目标取决于 Java 进程的运行环境 |
| Java 后端 | 项目默认端口 8080。检查时宿主机没有 TCP 8080 监听，也没有发现 medkg 后端容器 |
| 用户端 | `medkg-web` 开发端口 5173，`/portal` 代理至 `localhost:8080`。现场未发现 5173 监听或专属 Nginx 站点 |
| 管理端 | `medkg-vue3` 为若依管理后台。当前宿主机 80 已由 Nginx 占用，未发现指向该后台的专属路由 |
| 原件存储 | 项目配置指向阿里云 OSS，Bucket 为 `med-knowledge-graph`，地域为 `cn-beijing`。本次未检查云端对象和用量 |

项目配置依据为 [数据库配置](../medkg-admin/src/main/resources/application-druid.yml)、[后端配置](../medkg-admin/src/main/resources/application.yml) 和 [用户端代理配置](../medkg-web/vite.config.ts)。本次检查没有读取业务表内容。

## 2. 主机与资源

| 项目 | 检查结果 |
|---|---|
| 主机名 | `VM-0-15-ubuntu` |
| SSH | `ssh root@111.230.151.168`，TCP 22 |
| 系统 | Ubuntu 26.04 LTS，x86_64，KVM |
| 内核 | `7.0.0-30-generic` |
| CPU | 2 个虚拟 CPU，Intel Xeon Gold 6148 @ 2.40 GHz |
| 连续运行 | 80 天 3 分钟 |
| 平均负载 | 1 分钟 0.23，5 分钟 0.43，15 分钟 0.29 |
| 物理内存 | 共 3.6 GiB，已用 2.0 GiB，可用约 1.6 GiB |
| Swap | 共 2.0 GiB，已用 1.2 GiB，剩余 839 MiB |
| 系统盘 | `/dev/vda` 60 GiB。根分区 `/dev/vda3` 为 ext4，约 59 GiB，已用 19 GiB，可用 38 GiB，使用率 34% |
| 系统服务 | `systemctl --failed` 返回 0 个失败单元。Docker、Nginx 和 `saya-wecom-proxy` 已设为开机启动 |

## 3. Docker 部署清单

Docker Engine 29.7.2，Compose v5.5.0。数据根目录 `/var/lib/docker`，存储驱动 `overlayfs`，日志驱动 `json-file`。

| Compose 项目 | 配置文件 | 网络 | 项目目录占用 |
|---|---|---|---:|
| saya | `/usr/saya/compose.yaml` | `saya-net` | 3.2 GiB |
| dazao-character | `/usr/dazao-character/compose.yaml` | `dazao-character_default` | 96 MiB |

`docker ps -a` 共返回 4 个容器，全部在运行。重启策略均为 `unless-stopped`，Docker 报告的重启计数均为 0。

| 容器 | 镜像 | 运行状态 | CPU 快照 | 内存快照 |
|---|---|---|---:|---:|
| `saya-mysql` | `mysql:8.4` | 约 2 个月 | 0.40% | 714.1 MiB |
| `saya-redis` | `redis:7.4` | 约 2 个月 | 0.32% | 4.984 MiB |
| `saya-nacos` | `m.daocloud.io/docker.io/nacos/nacos-server:v3.2.4` | 约 2 个月 | 0.37% | 560.5 MiB |
| `dazao-character-studio-1` | `dazao-migration/java:20261011` | 约 7 周，healthy | 0.12% | 99.09 MiB |

角色工作室的内存上限为 384 MiB，三个 saya 容器未配置单独的内存硬上限。容器内版本命令显示 MySQL 客户端 8.4.11、Redis Server 7.4.11。只有角色工作室返回了 Docker 健康检查状态。

### 持久化路径

| 服务 | 宿主机路径 | 容器路径 | 访问方式 |
|---|---|---|---|
| MySQL | `/usr/saya/mysql/data` | `/var/lib/mysql` | 读写 |
| Redis | `/usr/saya/redis/data` | `/data` | 读写 |
| Nacos 数据 | `/usr/saya/nacos/data` | `/home/nacos/data` | 读写 |
| Nacos 日志 | `/usr/saya/nacos/logs` | `/home/nacos/logs` | 读写 |
| 角色工作室程序 | `/usr/dazao-character/app/application.jar` | `/app/application.jar` | 只读 |
| 角色工作室数据 | `/usr/dazao-character/data` | `/app/data` | 读写 |

Nacos 数据目录约 2.4 GiB，日志约 115 MiB，Redis 数据目录约 296 KiB。以上均为宿主机目录绑定挂载。`docker system df` 报告本地卷为 0，绑定目录的占用需单独统计。镜像共 8 个，其中 4 个活跃，总计 7.221 GB，Docker 估算可回收 1.817 GB。容器可写层共 13.8 MB，构建缓存为 0。

## 4. TCP 端口与 Nginx

| 宿主机监听 | 服务 | 对应目标 |
|---|---|---|
| 22 | SSH | 宿主机 sshd |
| 80 | Nginx | 宿主机 HTTP 站点 |
| 3306 | MySQL | `saya-mysql:3306` |
| 6379 | Redis | `saya-redis:6379` |
| 8848、9848 | Nacos | 分别映射容器 8848、9848 |
| 18080 | Nacos 控制台 | 映射容器 8080 |
| `127.0.0.1:18199` | 角色工作室 | 映射容器 8099 |
| `127.0.0.1:8118` | Python 进程 | 仅本机监听，业务用途待核实 |
| `127.0.0.53:53`、`127.0.0.54:53` | systemd-resolved | 本地 DNS |

表中仅写端口号的服务监听全部 IPv4 和 IPv6 地址。云安全组及外部网络实际可达性未核实。UFW 状态为 `inactive`。现场没有 TCP 443 监听。MySQL 容器的 33060 端口未发布到宿主机。

Nginx 版本为 1.28.3。`nginx -T` 显示以下配置。

- `/etc/nginx/sites-enabled/default` 使用 `/var/www/html` 作为默认站点根目录。
- `dazao.xyz` 的 `/dzproject/` 路由代理至 `127.0.0.1:18199`，对应角色工作室。配置中还包含登录、注册和生成接口的专用规则。
- `/etc/nginx/conf.d/saya-wecom-callback.conf` 配置了 `/base/ext/wecomGate/callback`，上游为 `127.0.0.1:18189`。
- 其他已加载配置包括 `/etc/nginx/conf.d/00-dazao-character-limits.conf` 和 `/etc/nginx/conf.d/00-dazao-migration-map.conf`。

**待核实项**　企业微信回调的上游端口 18189 在本次 TCP 监听列表中缺失。`saya-wecom-proxy.service` 处于运行状态，单元文件位于 `/etc/systemd/system/saya-wecom-proxy.service`。本次没有发起真实回调，无法据此确认回调是否可用。

## 5. 日后复查命令

登录服务器后可通过以下只读命令更新快照。

```bash
date -Is
uptime
free -h
df -hT /
docker compose ls -a
docker ps -a
docker stats --no-stream
docker system df
ss -lntp
systemctl --failed --no-pager
```
