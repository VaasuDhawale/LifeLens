import stat
from pathlib import Path

from fastapi import HTTPException

from app.config import Settings, project_path


def request_path(value: str | Path) -> Path:
    """Build a local absolute path without resolving caller-controlled links."""
    raw = str(value)
    if not raw.strip() or raw.startswith(("\\", "//")) or any(ord(char) < 32 for char in raw):
        raise HTTPException(422, "Enter a valid local path.")
    try:
        path = Path(raw).expanduser()
    except RuntimeError as exc:
        raise HTTPException(422, "Enter a valid local path.") from exc

    parts = path.parts[1:] if path.anchor else path.parts
    if ".." in parts:
        raise HTTPException(403, "The path must remain within the local library.")
    if (path.anchor and not path.is_absolute()) or any(":" in part for part in parts):
        raise HTTPException(422, "Enter a valid local path.")
    return project_path(path)


def check_no_links(path: Path) -> None:
    """Reject symbolic links and Windows reparse points before opening a file."""
    for component in (*reversed(path.parents), path):
        try:
            info = component.lstat()
        except FileNotFoundError:
            return
        except OSError as exc:
            raise HTTPException(403, "The path is not accessible.") from exc
        if stat.S_ISLNK(info.st_mode) or getattr(info, "st_file_attributes", 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT:
            raise HTTPException(403, "Linked paths are unavailable through the local API.")


def upload_directory(settings: Settings) -> Path:
    return request_path(project_path(settings.storage_dir) / "uploads")


def permitted_index_path(
    value: str | Path, settings: Settings, scan_directories: tuple[Path, ...]
) -> Path:
    path = request_path(value)
    roots = (
        request_path("test_data"),
        upload_directory(settings),
        *(request_path(root) for root in scan_directories),
        *(request_path(root) for root in settings.index_allowed_roots),
    )
    if not any(path.is_relative_to(root) for root in roots):
        raise HTTPException(403, "Choose a file or folder in a configured indexing directory.")
    check_no_links(path)
    return path
