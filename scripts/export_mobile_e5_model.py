"""Export and validate intfloat/multilingual-e5-small ONNX (FP32 + INT8) for Android."""

import hashlib
import json
import shutil
from pathlib import Path

import numpy as np
import onnxruntime as ort
from onnxruntime.quantization import QuantType, quantize_dynamic
import torch
from transformers import AutoModel, AutoTokenizer

SOURCE_SNAPSHOT = Path(
    r"P:\New project 2\tmp\lifelens-multilingual-models\models--intfloat--multilingual-e5-small\snapshots\614241f622f53c4eeff9890bdc4f31cfecc418b3"
)
OUTPUT_DIR = Path(r"P:\New project 2\tmp\mobile-models\multilingual-e5-small")


class E5OnnxWrapper(torch.nn.Module):
    def __init__(self, model: torch.nn.Module) -> None:
        super().__init__()
        self.model = model

    def forward(self, input_ids: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        return self.model(input_ids=input_ids, attention_mask=attention_mask).last_hidden_state


def mean_pool_and_normalize(last_hidden: np.ndarray, attention_mask: np.ndarray) -> np.ndarray:
    mask = np.expand_dims(attention_mask.astype(np.float32), axis=-1)
    summed = np.sum(last_hidden * mask, axis=1)
    counts = np.clip(np.sum(mask, axis=1), a_min=1e-9, a_max=None)
    pooled = summed / counts
    norms = np.clip(np.linalg.norm(pooled, axis=1, keepdims=True), a_min=1e-12, a_max=None)
    return pooled / norms


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()


def main() -> None:
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    tokenizer = AutoTokenizer.from_pretrained(str(SOURCE_SNAPSHOT), local_files_only=True)
    base_model = AutoModel.from_pretrained(str(SOURCE_SNAPSHOT), local_files_only=True).eval()
    wrapper = E5OnnxWrapper(base_model).eval()

    samples = [
        "query: Goa vacation beaches and forts",
        "passage: Goa trip itinerary with beaches, forts, and seafood.",
        "query: गोव्याची सहल",
        "query: मशीन लर्निंग के नोट्स",
        "passage: Supervised machine learning algorithms and neural networks.",
        "query: aprendizaje automático",
    ]
    encoded = tokenizer(samples, return_tensors="pt", padding=True, truncation=True, max_length=128)

    fp32_path = OUTPUT_DIR / "model_fp32.onnx"
    int8_path = OUTPUT_DIR / "model_int8.onnx"

    torch.onnx.export(
        wrapper,
        (encoded["input_ids"], encoded["attention_mask"]),
        str(fp32_path),
        input_names=["input_ids", "attention_mask"],
        output_names=["last_hidden_state"],
        dynamic_axes={
            "input_ids": {0: "batch", 1: "seq"},
            "attention_mask": {0: "batch", 1: "seq"},
            "last_hidden_state": {0: "batch", 1: "seq"},
        },
        opset_version=14,
        dynamo=False,
    )

    quantize_dynamic(
        model_input=str(fp32_path),
        model_output=str(int8_path),
        weight_type=QuantType.QUInt8,
    )

    shutil.copy2(SOURCE_SNAPSHOT / "tokenizer.json", OUTPUT_DIR / "tokenizer.json")

    with torch.no_grad():
        pt_hidden = wrapper(encoded["input_ids"], encoded["attention_mask"]).numpy()
    pt_emb = mean_pool_and_normalize(pt_hidden, encoded["attention_mask"].numpy())

    sess_fp32 = ort.InferenceSession(str(fp32_path), providers=["CPUExecutionProvider"])
    fp32_hidden = sess_fp32.run(
        None,
        {"input_ids": encoded["input_ids"].numpy(), "attention_mask": encoded["attention_mask"].numpy()},
    )[0]
    fp32_emb = mean_pool_and_normalize(fp32_hidden, encoded["attention_mask"].numpy())

    sess_int8 = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])
    int8_hidden = sess_int8.run(
        None,
        {"input_ids": encoded["input_ids"].numpy(), "attention_mask": encoded["attention_mask"].numpy()},
    )[0]
    int8_emb = mean_pool_and_normalize(int8_hidden, encoded["attention_mask"].numpy())

    fp32_cos = np.sum(pt_emb * fp32_emb, axis=1)
    int8_cos = np.sum(pt_emb * int8_emb, axis=1)

    manifest = {
        "modelId": "intfloat/multilingual-e5-small",
        "modelName": "Multilingual E5 Small",
        "modelRevision": "614241f622f53c4eeff9890bdc4f31cfecc418b3",
        "modality": "text",
        "dimension": 384,
        "maxSeqLength": 512,
        "queryPrefix": "query: ",
        "passagePrefix": "passage: ",
        "pooling": "mean",
        "normalization": "l2",
        "license": "MIT",
        "quantizationFormat": "QUInt8",
        "onnxFile": int8_path.name,
        "onnxSha256": sha256_file(int8_path),
        "onnxSizeBytes": int8_path.stat().st_size,
        "tokenizerFile": "tokenizer.json",
        "tokenizerSha256": sha256_file(OUTPUT_DIR / "tokenizer.json"),
    }
    (OUTPUT_DIR / "model_manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    # Save reference vectors for Kotlin/JVM parity tests
    ref_payload = {
        "texts": samples,
        "input_ids": encoded["input_ids"].tolist(),
        "attention_mask": encoded["attention_mask"].tolist(),
        "pt_embeddings": pt_emb.tolist(),
        "int8_embeddings": int8_emb.tolist(),
    }
    (OUTPUT_DIR / "reference_vectors.json").write_text(json.dumps(ref_payload), encoding="utf-8")

    print(f"FP32_BYTES={fp32_path.stat().st_size}")
    print(f"INT8_BYTES={int8_path.stat().st_size}")
    print(f"FP32_MIN_COSINE={float(np.min(fp32_cos)):.6f}")
    print(f"INT8_MIN_COSINE={float(np.min(int8_cos)):.6f}")
    print(f"INT8_SHA256={manifest['onnxSha256']}")


if __name__ == "__main__":
    main()
