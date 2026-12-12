"""
mDNS / DNS-SD 广播，让局域网里的 Dideo 客户端能自动发现这台服务器。

服务类型：`_dideo._tcp.local.`

**已知限制**：Docker 默认 bridge 网络不转发组播（实测：容器内发送 6 次
mDNS 通告，宿主机 15 秒内收到 0 条）。所以：

  - 裸机 / Python 直跑       → 广播可用，App 开屏能自动列出服务器
  - Docker bridge            → 广播出不去，App 需要手动输入 IP:端口
  - Docker + network_mode:host → 广播可用

广播失败绝不能让服务起不来，所以这里全程 try/except，只打一条日志。
"""
from __future__ import annotations

import logging
import socket
from typing import Optional

log = logging.getLogger(__name__)

SERVICE_TYPE = "_dideo._tcp.local."


def _local_ip() -> Optional[str]:
    """
    取本机在局域网里的 IP。

    不用 gethostbyname(gethostname())：容器里那会拿到 172.x 的 bridge 地址，
    对局域网毫无意义。这里用 UDP「连一下」外部地址来让内核选出默认出口网卡，
    不会真的发包。
    """
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("223.5.5.5", 53))
        return sock.getsockname()[0]
    except OSError:
        return None
    finally:
        sock.close()


class MdnsAdvertiser:
    """把 Dideo 广播成 `_dideo._tcp` 服务。失败时静默降级。"""

    def __init__(self) -> None:
        self._zc = None
        self._info = None

    def start(self, port: int, name: str = "Dideo") -> bool:
        try:
            from zeroconf import ServiceInfo, Zeroconf
        except ImportError:
            log.info("未安装 zeroconf，跳过 mDNS 广播（局域网搜索不可用）")
            return False

        ip = _local_ip()
        if not ip:
            log.warning("取不到本机局域网 IP，跳过 mDNS 广播")
            return False

        hostname = socket.gethostname().split(".")[0]
        instance = f"{name}@{hostname}"
        try:
            self._info = ServiceInfo(
                SERVICE_TYPE,
                f"{instance}.{SERVICE_TYPE}",
                addresses=[socket.inet_aton(ip)],
                port=port,
                properties={
                    b"version": b"0.1",
                    b"path": b"/",
                },
                server=f"{hostname}.local.",
            )
            self._zc = Zeroconf()
            self._zc.register_service(self._info)
            log.info("mDNS 已广播：%s  %s:%s", instance, ip, port)
            return True
        except Exception as exc:  # noqa: BLE001 - 广播失败绝不影响主服务
            # OSError 常常 message 为空，把类型和 repr 一起打出来才有诊断价值
            log.warning(
                "mDNS 广播失败（Docker bridge 网络下属正常，局域网搜索将不可用）："
                "%s: %r",
                type(exc).__name__,
                exc,
            )
            log.debug("mDNS 失败详情", exc_info=True)
            self.stop()
            return False

    def stop(self) -> None:
        if self._zc is not None:
            try:
                if self._info is not None:
                    self._zc.unregister_service(self._info)
                self._zc.close()
            except Exception:  # noqa: BLE001
                pass
            finally:
                self._zc = None
                self._info = None


advertiser = MdnsAdvertiser()
