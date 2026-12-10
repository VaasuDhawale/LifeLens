from ipaddress import ip_address
from urllib.parse import urlsplit

from starlette.datastructures import Headers, MutableHeaders
from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Message, Receive, Scope, Send


from app.cross_device import is_private_or_loopback_ip


class LocalHTTPPolicy:
    """Restrict personal-library API access and bound incoming request bodies."""

    def __init__(
        self,
        app: ASGIApp,
        allowed_origins: list[str],
        api_prefix: str,
        max_upload_bytes: int,
        enable_remote_access: bool = False,
    ) -> None:
        self.app = app
        self.allowed_origins = frozenset(allowed_origins)
        self.api_prefix = api_prefix
        self.enable_remote_access = enable_remote_access
        self.upload_paths = {
            f"{api_prefix}/files/upload",
            f"{api_prefix}/search/visual/image",
            f"{api_prefix}/remote/search/similar",
        }
        self.max_upload_body_bytes = max_upload_bytes + 1024 * 1024

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return

        headers = Headers(scope=scope)
        rejection = self._rejection(scope, headers)

        async def send_with_headers(message: Message) -> None:
            if message["type"] == "http.response.start":
                response_headers = MutableHeaders(scope=message)
                response_headers.setdefault("x-content-type-options", "nosniff")
                response_headers.setdefault("x-frame-options", "SAMEORIGIN")
                response_headers.setdefault("referrer-policy", "no-referrer")
                response_headers.setdefault("cache-control", "no-store")
            await send(message)

        if rejection is not None:
            await rejection(scope, receive, send_with_headers)
            return
        await self.app(scope, receive, send_with_headers)

    def _rejection(self, scope: Scope, headers: Headers) -> JSONResponse | None:
        path = scope["path"].rstrip("/")
        is_remote_route = self.enable_remote_access and path.startswith(f"{self.api_prefix}/remote")
        if is_remote_route:
            peer = scope.get("client")
            if peer is None or not is_private_or_loopback_ip(peer[0]):
                return JSONResponse({"detail": "Remote access is restricted to private local networks."}, 403)
        elif not _is_loopback_request(scope, headers):
            return JSONResponse({"detail": "The API only accepts localhost connections."}, 403)
        origin = headers.get("origin")
        if origin is not None and origin not in self.allowed_origins:
            return JSONResponse({"detail": "This browser origin is not allowed."}, 403)
        if (
            origin is None
            and headers.get("sec-fetch-site") == "cross-site"
            and scope["method"] not in {"GET", "HEAD", "OPTIONS"}
        ):
            return JSONResponse({"detail": "This browser origin is not allowed."}, 403)
        if scope["method"] in {"POST", "PUT", "PATCH"}:
            if headers.get("transfer-encoding"):
                return JSONResponse({"detail": "Transfer-Encoding is not supported; provide Content-Length."}, 411)
            limit = (
                self.max_upload_body_bytes
                if path in self.upload_paths
                else 64 * 1024
            )
            length = headers.get("content-length", "")
            if not length.isascii() or not length.isdecimal() or len(length) > 18:
                return JSONResponse({"detail": "A valid Content-Length is required."}, 411)
            if int(length) > limit:
                return JSONResponse({"detail": "The request body exceeds its size limit."}, 413)
        return None


def _has_proxy_headers(headers: Headers) -> bool:
    for h in ("x-forwarded-for", "x-forwarded-host", "x-forwarded-proto", "forwarded", "x-real-ip"):
        if headers.get(h):
            return True
    return False


def _is_loopback_request(scope: Scope, headers: Headers) -> bool:
    try:
        if _has_proxy_headers(headers):
            return False
        host = urlsplit(f"//{headers.get('host', '')}")
        peer = scope.get("client")
        return (
            host.hostname in {"localhost", "127.0.0.1", "::1"}
            and not (host.path or host.query or host.fragment or host.username or host.password)
            and peer is not None
            and ip_address(peer[0]).is_loopback
        )
    except ValueError:
        return False
