import argparse
import sys
from pathlib import Path


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Index local files into FAISS using CLIP and Sentence-BERT."
    )
    parser.add_argument(
        "folder",
        nargs="?",
        default="test_data",
        help="Folder to scan. Defaults to test_data/.",
    )
    parser.add_argument(
        "--index-dir",
        default=None,
        help="Directory for FAISS indexes. Defaults to the application INDEX_DIR.",
    )
    parser.add_argument(
        "--no-recursive",
        action="store_true",
        help="Scan only the top level of the folder.",
    )
    parser.add_argument(
        "--ocr",
        action="store_true",
        help="Also OCR images and scanned PDFs into the text index.",
    )
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    folder = Path(args.folder).expanduser()

    if not folder.exists() or not folder.is_dir():
        print(f"Folder not found: {folder}", file=sys.stderr)
        return 1

    try:
        from app.config import get_settings
        from app.dependencies import get_image_embedding_service, get_ocr_service, get_text_embedding_service
        from services.indexing import FileIndexingConfig, FileIndexingService
        from services.vector_db import FAISSVectorDB
    except ImportError as exc:
        print(
            "Missing indexing dependency. Run `pip install -r requirements.txt` first.",
            file=sys.stderr,
        )
        print(f"Import error: {exc}", file=sys.stderr)
        return 1

    settings = get_settings()
    index_dir = Path(args.index_dir or settings.index_dir).expanduser()
    image_model = get_image_embedding_service()
    text_model = get_text_embedding_service()
    indexer = FileIndexingService(
        config=FileIndexingConfig(
            index_dir=index_dir,
            scan_directories=(folder,),
            recursive=not args.no_recursive,
            enable_ocr=args.ocr,
        ),
        image_embedding_service=image_model,
        text_embedding_service=text_model,
        ocr_service=get_ocr_service(),
        image_vector_db=FAISSVectorDB(
            index_dir=index_dir / "images", model_id=image_model.model_id,
            legacy_model_id="openclip:ViT-B-32:laion2b_s34b_b79k", legacy_dimension=512,
        ),
        text_vector_db=FAISSVectorDB(
            index_dir=index_dir / "text", model_id=text_model.model_id,
            legacy_model_id="sbert:sentence-transformers/all-MiniLM-L6-v2", legacy_dimension=384,
        ),
    )

    print(f"Scanning: {folder}")
    print(f"FAISS index output: {index_dir}")

    summary = indexer.index_directories(
        [folder],
        recursive=not args.no_recursive,
    )

    print()
    print("Indexing complete")
    print(f"Scanned files: {summary.scanned_files}")
    print(f"Indexed files: {summary.indexed_files}")
    print(f"Skipped files: {summary.skipped_files}")
    print(f"Failed files: {summary.failed_files}")

    if summary.results:
        print()
        print("Files")
        for result in summary.results:
            status = "indexed" if result.indexed else "unchanged" if result.unchanged else "skipped"
            file_type = result.file_type.value if result.file_type else "unsupported"
            print(f"- {status}: {result.path} ({file_type})")
            if result.error:
                print(f"  reason: {result.error}")

    return 0 if summary.failed_files == 0 else 2


if __name__ == "__main__":
    raise SystemExit(main())
