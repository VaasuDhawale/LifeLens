import json
import os
from dataclasses import asdict, dataclass, field
from pathlib import Path
from tempfile import NamedTemporaryFile
from threading import Lock
from typing import Any, Collection, Sequence
from zipfile import BadZipFile

import faiss
import numpy as np
from filelock import FileLock, Timeout


class VectorDBError(RuntimeError):
    """Raised when the FAISS vector database cannot complete an operation."""


@dataclass(frozen=True)
class VectorMetadata:
    file_path: str
    file_type: str
    file_name: str
    extra: dict[str, Any] = field(default_factory=dict)


@dataclass(frozen=True)
class FileEmbedding:
    vector: Sequence[float]
    file_type: str
    metadata: dict[str, Any]


def file_path_key(path: str | Path) -> str:
    """Compare old relative and new absolute paths consistently on this host."""
    return os.path.normcase(os.path.abspath(path))


class FAISSVectorDB:
    """Persist normalized inner-product vectors and metadata as an atomic snapshot."""

    def __init__(
        self,
        index_dir: str | Path = "database/faiss",
        index_name: str = "vectors.faiss",
        metadata_name: str = "vectors_metadata.json",
        normalize_vectors: bool = True,
        auto_save: bool = True,
        *,
        model_id: str | None = None,
        legacy_model_id: str | None = None,
        legacy_dimension: int | None = None,
    ) -> None:
        self.index_dir = Path(index_dir)
        self.index_path = self.index_dir / index_name
        self.metadata_path = self.index_dir / metadata_name
        self.snapshot_path = self.index_path.with_suffix(".snapshot.npz")
        self.writer_lock_path = self.snapshot_path.with_suffix(".lock")
        self.normalize_vectors = normalize_vectors
        self.auto_save = auto_save
        self.model_id = model_id
        self.legacy_model_id = legacy_model_id
        self.legacy_dimension = legacy_dimension

        self._index: faiss.Index | None = None
        self._metadata: list[dict[str, Any]] = []
        self._next_id = 0
        self._active_model_id: str | None = model_id
        self._disk_signature: tuple | None = None
        self._dirty = False
        self._lock = Lock()
        self.reload()

    @property
    def total_vectors(self) -> int:
        with self._lock:
            return int(self._index.ntotal) if self._index is not None else 0

    @property
    def dimension(self) -> int | None:
        with self._lock:
            return int(self._index.d) if self._index is not None else None

    def add_vector(
        self,
        embedding: Sequence[float],
        file_path: str | Path,
        file_type: str,
        file_name: str | None = None,
        metadata: dict[str, Any] | None = None,
    ) -> int:
        vector = self._prepare_vector(embedding)
        record = asdict(self._build_metadata(file_path, file_type, file_name, metadata))
        return self._update(None, [(vector, record)])[0]

    def replace_file(self, file_path: str | Path, embeddings: Sequence[FileEmbedding]) -> list[int]:
        """Replace every vector for a file with one committed change."""
        records = [
            (
                self._prepare_vector(item.vector),
                asdict(self._build_metadata(file_path, item.file_type, None, item.metadata)),
            )
            for item in embeddings
        ]
        return self._update(file_path_key(file_path), records)

    def file_metadata(self, file_path: str | Path) -> list[dict[str, Any]]:
        key = file_path_key(file_path)
        with self._lock:
            return [
                self._result_record(record)
                for record in self._metadata
                if file_path_key(record["file_path"]) == key
            ]

    def reusable_embeddings(self, digest: str, file_type: str, profile: dict) -> list[FileEmbedding]:
        """Copy a matching file's vectors without re-running extraction or an encoder."""
        self.reload()
        with self._lock:
            if self._index is None:
                return []
            matching_path = None
            embeddings = []
            for row, record in enumerate(self._metadata):
                metadata = record["extra"]
                if (
                    record["file_type"] != file_type
                    or metadata.get("sha256") != digest
                    or metadata.get("index_profile") != profile
                ):
                    continue
                key = file_path_key(record["file_path"])
                if matching_path is None:
                    matching_path = key
                if key == matching_path:
                    embeddings.append(FileEmbedding(self._index.reconstruct(row), file_type, dict(metadata)))
            return embeddings

    def remove_file(self, file_path: str | Path) -> bool:
        records = self.file_metadata(file_path)
        if not records:
            self.reload()
            records = self.file_metadata(file_path)
        if not records:
            return False
        self.replace_file(file_path, [])
        return True

    def _update(
        self, path_key: str | None, additions: list[tuple[np.ndarray, dict[str, Any]]],
    ) -> list[int]:
        with self._lock:
            if not self.auto_save:
                return self._update_locked(path_key, additions)
            try:
                self.index_dir.mkdir(parents=True, exist_ok=True)
                with FileLock(self.writer_lock_path, timeout=30):
                    self._reload_if_changed()
                    return self._update_locked(path_key, additions)
            except (OSError, Timeout, RuntimeError) as exc:
                if isinstance(exc, VectorDBError):
                    raise
                raise VectorDBError("Unable to commit changes to the vector index.") from exc

    def _update_locked(
        self, path_key: str | None, additions: list[tuple[np.ndarray, dict[str, Any]]],
    ) -> list[int]:
        removed_rows = [
            row for row, record in enumerate(self._metadata)
            if path_key is not None and file_path_key(record["file_path"]) == path_key
        ]
        if not additions and not removed_rows:
            return []

        index = faiss.clone_index(self._index) if self._index is not None else None
        if index is None:
            index = faiss.IndexFlatIP(additions[0][0].shape[1])
        if any(vector.shape[1] != index.d for vector, _ in additions):
            raise VectorDBError("Embedding dimension does not match the vector index.")

        removed = set(removed_rows)
        metadata = [record for row, record in enumerate(self._metadata) if row not in removed]
        if removed_rows:
            index.remove_ids(np.asarray(removed_rows, dtype=np.int64))

        ids = list(range(self._next_id, self._next_id + len(additions)))
        if additions:
            index.add(np.concatenate([vector for vector, _ in additions]))
            metadata.extend({**record, "vector_id": vector_id} for (_, record), vector_id in zip(additions, ids))
        next_id = self._next_id + len(additions)
        if self.auto_save:
            self._persist(index, metadata, next_id)
        self._index = index
        self._metadata = metadata
        self._next_id = next_id
        self._dirty = not self.auto_save
        return ids

    def search_vector(
        self,
        query_vector: Sequence[float],
        top_k: int = 10,
        file_type: str | Collection[str] | None = None,
        *,
        unique_files: bool = False,
    ) -> list[dict[str, Any]]:
        """Retrieve the best matching vectors while preserving stable result IDs."""
        if top_k < 1:
            raise ValueError("top_k must be at least 1.")
        query = self._prepare_vector(query_vector)
        accepted_types = {file_type} if isinstance(file_type, str) else file_type
        with self._lock:
            if self._index is None or not self._index.ntotal:
                return []
            if query.shape[1] != self._index.d:
                raise VectorDBError("Query vector dimension does not match the vector index.")

            total = self._index.ntotal
            width = min(top_k * 2 if accepted_types or unique_files else top_k, total)
            while True:
                scores, rows = self._index.search(query, width)
                results = []
                seen_paths = set()
                for score, row in zip(scores[0], rows[0]):
                    if row < 0:
                        continue
                    record = self._metadata[int(row)]
                    if accepted_types and record["file_type"] not in accepted_types:
                        continue
                    if unique_files:
                        path_key = file_path_key(record["file_path"])
                        if path_key in seen_paths:
                            continue
                        seen_paths.add(path_key)
                    results.append(self._result_record(record, score=float(score)))
                    if len(results) == top_k:
                        return results
                if width == total:
                    return results
                width = min(width * 2, total)

    def reload(self) -> None:
        """Refresh only when the on-disk index generation has changed."""
        with self._lock:
            if not self._dirty:
                self._reload_if_changed()

    def list_vectors(self) -> list[dict[str, Any]]:
        with self._lock:
            if self._index is None:
                return []
            return [
                self._result_record(record, vector=self._index.reconstruct(row))
                for row, record in enumerate(self._metadata)
            ]

    def list_metadata(self) -> list[dict[str, Any]]:
        with self._lock:
            return [self._result_record(record) for record in self._metadata]

    def save(self) -> None:
        """Commit vectors accumulated with auto_save=False."""
        with self._lock:
            if self._index is None or not self._dirty:
                return
            try:
                self.index_dir.mkdir(parents=True, exist_ok=True)
                with FileLock(self.writer_lock_path, timeout=30):
                    if self._storage_signature() != self._disk_signature:
                        raise VectorDBError("The vector index changed while updates were pending.")
                    self._persist(self._index, self._metadata, self._next_id)
                    self._dirty = False
            except (OSError, Timeout, RuntimeError) as exc:
                if isinstance(exc, VectorDBError):
                    raise
                raise VectorDBError("Unable to save the vector index.") from exc

    def _persist(self, index: faiss.Index, metadata: list[dict[str, Any]], next_id: int) -> None:
        payload = json.dumps(
            {"version": 1, "model_id": self._active_model_id, "next_id": next_id, "records": metadata},
            ensure_ascii=False,
            default=str,
        ).encode("utf-8")
        temporary_path: Path | None = None
        try:
            with NamedTemporaryFile(dir=self.index_dir, prefix=".vectors-", suffix=".tmp", delete=False) as temporary:
                temporary_path = Path(temporary.name)
                np.savez(temporary, index=faiss.serialize_index(index), metadata=np.frombuffer(payload, dtype=np.uint8))
                temporary.flush()
                os.fsync(temporary.fileno())
            os.replace(temporary_path, self.snapshot_path)
            self._disk_signature = self._storage_signature()
        finally:
            if temporary_path is not None:
                temporary_path.unlink(missing_ok=True)

    def _storage_signature(self) -> tuple:
        def signature(path: Path) -> tuple[int, int] | None:
            try:
                stat = path.stat()
                return stat.st_mtime_ns, stat.st_size
            except FileNotFoundError:
                return None

        snapshot = signature(self.snapshot_path)
        if snapshot is not None:
            return ("snapshot", snapshot)
        return ("legacy", signature(self.index_path), signature(self.metadata_path))

    def _reload_if_changed(self) -> None:
        try:
            signature = self._storage_signature()
            if self._disk_signature == signature:
                return

            model_id = self.model_id
            index = None
            records = []
            next_id = 0
            if signature[0] == "snapshot":
                with np.load(self.snapshot_path, allow_pickle=False) as snapshot:
                    payload = json.loads(snapshot["metadata"].tobytes())
                    if not isinstance(payload, dict) or payload.get("version") != 1:
                        raise VectorDBError("Unsupported vector snapshot format.")
                    model_id = payload.get("model_id")
                    self._validate_model_id(model_id)
                    records = payload["records"]
                    next_id = payload["next_id"]
                    index = faiss.deserialize_index(snapshot["index"])
            elif signature[1] is not None or signature[2] is not None:
                if signature[1] is None or signature[2] is None:
                    raise VectorDBError("The legacy vector index and metadata must both be present.")
                self._validate_model_id(self.legacy_model_id)
                index = faiss.deserialize_index(np.frombuffer(self.index_path.read_bytes(), dtype=np.uint8))
                if self.legacy_dimension is not None and index.d != self.legacy_dimension:
                    raise VectorDBError("The legacy vector index dimension is incompatible with the configured model.")
                legacy = json.loads(self.metadata_path.read_text(encoding="utf-8"))
                if not isinstance(legacy, list):
                    raise VectorDBError("Legacy vector metadata must contain a list.")
                records = [dict(record, vector_id=row) for row, record in enumerate(legacy)]
                next_id = len(records)
                model_id = self.legacy_model_id or self.model_id

            self._validate_records(index, records, next_id)
        except VectorDBError:
            raise
        except (OSError, EOFError, KeyError, TypeError, ValueError, RuntimeError, BadZipFile) as exc:
            raise VectorDBError("The vector index or its metadata could not be loaded.") from exc

        self._index = index
        self._metadata = records
        self._next_id = next_id
        self._active_model_id = model_id
        self._disk_signature = signature

    def _validate_model_id(self, model_id: str | None) -> None:
        if self.model_id is not None and model_id != self.model_id:
            raise VectorDBError("The vector index belongs to a different embedding model. Use a separate index directory.")

    @staticmethod
    def _validate_records(index: faiss.Index | None, records: object, next_id: object) -> None:
        if not isinstance(records, list) or not isinstance(next_id, int) or next_id < 0:
            raise VectorDBError("Invalid vector metadata.")
        if index is None:
            return
        if index.metric_type != faiss.METRIC_INNER_PRODUCT or index.ntotal != len(records):
            raise VectorDBError("The vector index metric or record count is incompatible with its metadata.")

        ids = set()
        for record in records:
            if (
                not isinstance(record, dict)
                or not all(isinstance(record.get(key), str) and record[key] for key in ("file_path", "file_name", "file_type"))
                or not isinstance(record.get("extra", {}), dict)
                or not isinstance(record.get("vector_id"), int)
                or not 0 <= record["vector_id"] < next_id
                or record["vector_id"] in ids
            ):
                raise VectorDBError("Invalid vector metadata record.")
            ids.add(record["vector_id"])

    def _prepare_vector(self, embedding: Sequence[float]) -> np.ndarray:
        vector = np.asarray(embedding, dtype=np.float32)
        if vector.ndim != 1 or vector.size == 0 or not np.isfinite(vector).all():
            raise ValueError("Embedding must be a finite, nonempty one-dimensional vector.")
        if self.normalize_vectors:
            norm = np.linalg.norm(vector.astype(np.float64))
            if norm <= 0:
                raise ValueError("Embedding vector norm must be greater than zero.")
            vector = (vector / norm).astype(np.float32)
        return vector.reshape(1, -1)

    @staticmethod
    def _result_record(record: dict[str, Any], **fields: Any) -> dict[str, Any]:
        return {
            "id": record["vector_id"],
            "file_path": record["file_path"],
            "file_type": record["file_type"],
            "file_name": record["file_name"],
            "metadata": dict(record.get("extra", {})),
            **fields,
        }

    @staticmethod
    def _build_metadata(
        file_path: str | Path,
        file_type: str,
        file_name: str | None,
        metadata: dict[str, Any] | None,
    ) -> VectorMetadata:
        if not str(file_path).strip():
            raise ValueError("file_path must not be empty.")
        path = Path(file_path).expanduser()
        resolved_file_name = file_name or path.name
        if not file_type.strip() or not resolved_file_name.strip():
            raise ValueError("file_type and file_name must not be empty.")
        return VectorMetadata(str(path), file_type.strip(), resolved_file_name.strip(), metadata or {})


_default_dbs: dict[Path, FAISSVectorDB] = {}
_default_db_lock = Lock()


def get_default_vector_db(index_dir: str | Path = "database/faiss") -> FAISSVectorDB:
    """Return a reusable vector database instance in the current process."""
    resolved = Path(index_dir).expanduser().resolve()
    with _default_db_lock:
        if resolved not in _default_dbs:
            _default_dbs[resolved] = FAISSVectorDB(index_dir=resolved)
        return _default_dbs[resolved]


def add_vector(
    embedding: Sequence[float],
    file_path: str | Path,
    file_type: str,
    file_name: str | None = None,
    metadata: dict[str, Any] | None = None,
    index_dir: str | Path = "database/faiss",
) -> int:
    return get_default_vector_db(index_dir).add_vector(embedding, file_path, file_type, file_name, metadata)


def search_vector(
    query_vector: Sequence[float],
    top_k: int = 10,
    file_type: str | None = None,
    index_dir: str | Path = "database/faiss",
) -> list[dict[str, Any]]:
    return get_default_vector_db(index_dir).search_vector(query_vector, top_k, file_type)
