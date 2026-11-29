from __future__ import annotations

import asyncio
from dataclasses import dataclass
from pathlib import Path
from threading import Lock
from typing import TYPE_CHECKING, Callable, Protocol

from PIL import Image, UnidentifiedImageError

if TYPE_CHECKING:
    import torch


class ImageEmbeddingError(RuntimeError):
    """Raised when an image cannot be converted into an embedding."""


class InvalidImageError(ImageEmbeddingError):
    """Raised when an input image cannot be safely decoded."""


class TextTokenizer(Protocol):
    def __call__(self, texts: list[str]) -> torch.Tensor:
        """Tokenize text for CLIP."""


@dataclass(frozen=True)
class CLIPImageEmbeddingConfig:
    """Configuration for CLIP image embeddings."""

    model_name: str = "ViT-B-32"
    pretrained: str = "laion2b_s34b_b79k"
    device: str | None = None
    normalize: bool = True
    allow_download: bool = False


class CLIPImageEmbeddingService:
    """Reusable CLIP image embedding service.

    The CLIP model is loaded lazily on first use so application startup stays
    light and tests can import the service without requiring model weights.
    """

    def __init__(self, config: CLIPImageEmbeddingConfig | None = None) -> None:
        self.config = config or CLIPImageEmbeddingConfig()
        self._device: torch.device | None = None
        self._model: torch.nn.Module | None = None
        self._preprocess: Callable[[Image.Image], torch.Tensor] | None = None
        self._tokenizer: TextTokenizer | None = None
        self._load_lock = Lock()

    @property
    def device(self) -> torch.device:
        if self._device is None:
            import torch

            self._device = torch.device(
                self.config.device or ("cuda" if torch.cuda.is_available() else "cpu")
            )
        return self._device

    @property
    def model_id(self) -> str:
        return f"openclip:{self.config.model_name}:{self.config.pretrained}"

    def embed_image(self, image_path: str | Path) -> list[float]:
        """Convert an image file into a normalized CLIP embedding vector."""
        path = self._validate_image_path(image_path)
        try:
            with Image.open(path) as image:
                if image.width * image.height > 40_000_000:
                    raise InvalidImageError("The image exceeds the 40 megapixel limit.")
                rgb = image.convert("RGB")
        except UnidentifiedImageError as exc:
            raise InvalidImageError("Unsupported or corrupted image file.") from exc
        except Image.DecompressionBombError as exc:
            raise InvalidImageError("The image exceeds the 40 megapixel limit.") from exc
        except OSError as exc:
            raise InvalidImageError("Unable to read the image file.") from exc

        model, preprocess = self._get_model()
        try:
            import torch

            image_tensor = preprocess(rgb).unsqueeze(0).to(self.device)
            with torch.inference_mode():
                embedding = model.encode_image(image_tensor)
                if self.config.normalize:
                    embedding = embedding / embedding.norm(dim=-1, keepdim=True).clamp(min=1e-12)
        except Exception as exc:
            raise ImageEmbeddingError("Unable to encode the image with the configured model.") from exc

        return embedding.squeeze(0).detach().cpu().float().tolist()

    async def embed_image_async(self, image_path: str | Path) -> list[float]:
        """Async-friendly wrapper for background indexing or API handlers."""
        return await asyncio.to_thread(self.embed_image, image_path)

    def embed_text(self, text: str) -> list[float]:
        """Convert natural language text into a CLIP query embedding."""
        query = text.strip()
        if not query:
            raise ValueError("Text query must not be empty.")

        try:
            import torch

            model, tokenizer = self._get_text_model()
            tokens = tokenizer([query]).to(self.device)
            with torch.inference_mode():
                embedding = model.encode_text(tokens)
                if self.config.normalize:
                    embedding = embedding / embedding.norm(dim=-1, keepdim=True).clamp(min=1e-12)
        except ImageEmbeddingError:
            raise
        except Exception as exc:
            raise ImageEmbeddingError("Unable to encode the description with the configured image model.") from exc

        return embedding.squeeze(0).detach().cpu().float().tolist()

    async def embed_text_async(self, text: str) -> list[float]:
        """Async-friendly CLIP text embedding wrapper."""
        return await asyncio.to_thread(self.embed_text, text)

    def _get_model(self) -> tuple[torch.nn.Module, Callable[[Image.Image], torch.Tensor]]:
        if self._model is None or self._preprocess is None:
            with self._load_lock:
                if self._model is None or self._preprocess is None:
                    try:
                        import open_clip

                        pretrained, preprocess_settings = self._resolve_pretrained()
                        model, _, preprocess = open_clip.create_model_and_transforms(
                            self.config.model_name,
                            pretrained=pretrained,
                            **preprocess_settings,
                        )
                        model.to(self.device)
                        model.eval()
                    except Exception as exc:
                        raise ImageEmbeddingError("Unable to load the CLIP image model.") from exc
                    self._model = model
                    self._preprocess = preprocess

        assert self._model is not None
        assert self._preprocess is not None
        return self._model, self._preprocess

    def _resolve_pretrained(self) -> tuple[str, dict]:
        if self.config.allow_download or Path(self.config.pretrained).is_file():
            return self.config.pretrained, {}
        if self.config.model_name.startswith("local-dir:"):
            return "", {}

        from huggingface_hub import try_to_load_from_cache
        from open_clip import get_pretrained_cfg

        config = get_pretrained_cfg(self.config.model_name, self.config.pretrained)
        hub = config.get("hf_hub", "")
        if not hub:
            raise ImageEmbeddingError("The configured image checkpoint is unavailable locally.")
        repo, filename = hub.rsplit("/", 1)
        names = ([filename.removesuffix(".bin") + ".safetensors", filename] if filename else
                 ["open_clip_model.safetensors", "open_clip_pytorch_model.bin"])
        for name in names:
            cached = try_to_load_from_cache(repo, name)
            if isinstance(cached, str):
                return cached, {
                    f"image_{key}": config[key]
                    for key in ("mean", "std", "interpolation", "resize_mode")
                    if config.get(key) is not None
                }

        raise ImageEmbeddingError("The configured image checkpoint is unavailable locally.")

    def _get_text_model(self) -> tuple[torch.nn.Module, TextTokenizer]:
        model, _ = self._get_model()
        if self._tokenizer is None:
            with self._load_lock:
                if self._tokenizer is None:
                    from open_clip import get_tokenizer

                    self._tokenizer = get_tokenizer(self.config.model_name)

        assert self._tokenizer is not None
        return model, self._tokenizer

    @staticmethod
    def _validate_image_path(image_path: str | Path) -> Path:
        path = Path(image_path).expanduser()
        if not path.exists():
            raise FileNotFoundError(f"Image file does not exist: {path}")
        if not path.is_file():
            raise ValueError(f"Image path must point to a file: {path}")
        return path
