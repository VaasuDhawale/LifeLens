from dataclasses import dataclass
from pathlib import Path

from PIL import Image, UnidentifiedImageError
import pytesseract


class OCRExtractionError(RuntimeError):
    """Raised when OCR text extraction cannot complete."""


@dataclass(frozen=True)
class OCRConfig:
    language: str = "eng"
    tesseract_cmd: str | None = None
    pdf_dpi: int = 200
    max_pdf_pages: int = 20
    max_image_pixels: int = 25_000_000
    timeout_seconds: float = 30.0


class OCRService:
    """Extract visible text using locally installed Tesseract language packs."""

    def __init__(self, config: OCRConfig | None = None) -> None:
        self.config = config or OCRConfig()
        if self.config.tesseract_cmd:
            pytesseract.pytesseract.tesseract_cmd = self.config.tesseract_cmd

    def extract_text_from_image(self, image_path: str | Path) -> str:
        try:
            with Image.open(image_path) as image:
                if image.width * image.height > self.config.max_image_pixels:
                    raise OCRExtractionError("Image exceeds the OCR pixel limit.")
                return self._recognize(image.convert("RGB"))
        except OCRExtractionError:
            raise
        except (OSError, UnidentifiedImageError, Image.DecompressionBombError) as exc:
            raise OCRExtractionError("Unable to decode the image for OCR.") from exc

    def extract_text_from_pdf(self, pdf_path: str | Path) -> str:
        """Run OCR over at most the first configured number of pages."""
        return "\n".join(self.extract_pdf_pages(pdf_path, range(self.config.max_pdf_pages)).values()).strip()

    def extract_pdf_pages(self, pdf_path: str | Path, page_numbers: list[int] | range) -> dict[int, str]:
        import fitz

        texts: dict[int, str] = {}
        zoom = self.config.pdf_dpi / 72
        matrix = fitz.Matrix(zoom, zoom)
        try:
            with fitz.open(pdf_path) as document:
                for index in page_numbers[:self.config.max_pdf_pages]:
                    if not 0 <= index < document.page_count:
                        continue
                    page = document.load_page(index)
                    rectangle = page.rect * matrix
                    if rectangle.irect.width * rectangle.irect.height > self.config.max_image_pixels:
                        continue
                    pixels = page.get_pixmap(matrix=matrix, alpha=False, colorspace=fitz.csRGB)
                    image = Image.frombytes("RGB", (pixels.width, pixels.height), pixels.samples)
                    text = self._recognize(image)
                    if text:
                        texts[index] = text
        except OCRExtractionError:
            raise
        except Exception as exc:
            raise OCRExtractionError("Unable to render the PDF for OCR.") from exc
        return texts

    def _recognize(self, image: Image.Image) -> str:
        try:
            return pytesseract.image_to_string(
                image, lang=self.config.language, timeout=self.config.timeout_seconds,
            ).strip()
        except (OSError, RuntimeError, pytesseract.TesseractError) as exc:
            raise OCRExtractionError("Tesseract or a configured OCR language pack is unavailable or timed out.") from exc
