from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """全部来自环境变量，前缀 PVS_。见 docs/01-architecture.md §6。"""

    model_config = SettingsConfigDict(
        env_prefix="PVS_",
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # 逗号分隔的扫描根，容器内是 /videos，本机开发是 ../videos
    video_roots: str = "../videos"
    data_dir: Path = Path("../data")

    app_password: str = ""
    media_workers: int = 1
    scan_on_start: bool = True
    # mDNS 通告的端口。容器里实际监听 8000，但对外可能是映射后的端口，
    # 所以单独给一个可覆盖项，默认与 PVS_PORT 一致。
    advertise_port: int = 2400
    log_level: str = "info"

    cover_long_edge: int = 720
    cover_quality: int = 75
    cover_time_percent: float = 0.12
    cover_time_max: float = 30.0

    history_keep: int = 5000
    dedupe_ratio: float = 0.35
    dedupe_min: int = 20
    dedupe_max: int = 500

    # 静态前端产物（生产镜像里是 ./static）
    static_dir: Path | None = None

    def root_status(self) -> list[tuple[str, Path | None, str]]:
        """
        逐项检查 PVS_VIDEO_ROOTS，返回 (原始配置, 解析后的路径, 状态)。

        状态取值：
          ok      目录存在且可用
          missing 路径不存在 —— 通常是忘了 -v 挂载
          not_dir 存在但不是一个目录（比如挂到了单个文件上）

        单独暴露这个方法是为了让启动日志能说清楚**哪一个**目录出了**什么**问题，
        而不是笼统地报一句"没有可用的视频根目录"。
        """
        result: list[tuple[str, Path | None, str]] = []
        for part in self.video_roots.split(","):
            part = part.strip()
            if not part:
                continue
            path = Path(part).expanduser()
            try:
                resolved = path.resolve(strict=True)
            except OSError:
                result.append((part, None, "missing"))
                continue
            result.append((part, resolved, "ok" if resolved.is_dir() else "not_dir"))
        return result

    @property
    def roots(self) -> list[Path]:
        return [p for _, p, state in self.root_status() if state == "ok" and p is not None]

    @property
    def db_dir(self) -> Path:
        return self.data_dir / "db"

    @property
    def db_path(self) -> Path:
        return self.db_dir / "pvs.sqlite3"

    @property
    def covers_dir(self) -> Path:
        return self.data_dir / "covers"

    @property
    def cache_dir(self) -> Path:
        return self.data_dir / "cache"

    @property
    def logs_dir(self) -> Path:
        return self.data_dir / "logs"

    @property
    def config_dir(self) -> Path:
        return self.data_dir / "config"

    @property
    def secret_key_path(self) -> Path:
        return self.config_dir / "secret.key"

    def ensure_dirs(self) -> None:
        for p in (
            self.db_dir,
            self.covers_dir,
            self.cache_dir / "transcodes",
            self.logs_dir,
            self.config_dir,
        ):
            p.mkdir(parents=True, exist_ok=True)


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()
