"""Export and quantize laion/CLIP-ViT-B-32-laion2B-s34B-b79K for Android ONNX Runtime.

Produces vision_fp32.onnx, vision_int8.onnx, text_fp32.onnx, text_int8.onnx,
tokenizer.json, preprocessor_config.json, visual_model_manifest.json, and
visual_reference_vectors.json in tmp/mobile-models/clip-vit-b32-laion2b.
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

import numpy as np
import onnx
import onnxruntime as ort
import torch
import torch.nn as nn
from onnxruntime.quantization import QuantType, quantize_dynamic
from onnxruntime.transformers import float16
from PIL import Image, ImageDraw
from transformers import CLIPModel, CLIPProcessor, CLIPTokenizerFast

MODEL_ID = "laion/CLIP-ViT-B-32-laion2B-s34B-b79K"
MODEL_REVISION = "1a25a446712ba5ee05982a381eed697ef9b435cf"
OUT_DIR = Path(r"P:\New project 2\tmp\mobile-models\clip-vit-b32-laion2b")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(1024 * 1024):
            h.update(chunk)
    return h.hexdigest()


def cosine_sim(a: np.ndarray, b: np.ndarray) -> float:
    denom = float(np.linalg.norm(a) * np.linalg.norm(b))
    return float(np.dot(a, b) / denom) if denom > 0 else 0.0


class VisionEncoderWrapper(nn.Module):
    def __init__(self, clip_model: CLIPModel) -> None:
        super().__init__()
        self.vision_model = clip_model.vision_model
        self.visual_projection = clip_model.visual_projection

    def forward(self, pixel_values: torch.Tensor) -> torch.Tensor:
        out = self.vision_model(pixel_values=pixel_values)
        pooled = out.pooler_output
        proj = self.visual_projection(pooled)
        return proj / proj.norm(dim=-1, keepdim=True)


class TextEncoderWrapper(nn.Module):
    def __init__(self, clip_model: CLIPModel) -> None:
        super().__init__()
        self.text_model = clip_model.text_model
        self.text_projection = clip_model.text_projection

    def forward(self, input_ids: torch.Tensor, attention_mask: torch.Tensor) -> torch.Tensor:
        out = self.text_model(input_ids=input_ids, attention_mask=attention_mask)
        pooled = out.pooler_output
        proj = self.text_projection(pooled)
        return proj / proj.norm(dim=-1, keepdim=True)


def make_test_images() -> list[tuple[str, Image.Image]]:
    img_red = Image.new("RGB", (256, 256), (20, 20, 30))
    d = ImageDraw.Draw(img_red)
    d.rectangle([40, 110, 216, 175], fill=(215, 25, 25))
    d.ellipse([60, 160, 100, 200], fill=(15, 15, 15))
    d.ellipse([156, 160, 196, 200], fill=(15, 15, 15))

    img_mountain = Image.new("RGB", (256, 256), (135, 195, 240))
    d2 = ImageDraw.Draw(img_mountain)
    d2.polygon([(10, 230), (105, 80), (200, 230)], fill=(90, 95, 110))
    d2.polygon([(95, 230), (175, 105), (250, 230)], fill=(70, 75, 90))
    d2.polygon([(80, 120), (105, 80), (130, 120)], fill=(245, 248, 252))

    img_sketch = Image.new("RGB", (256, 256), (245, 242, 235))
    d3 = ImageDraw.Draw(img_sketch)
    for y in range(40, 220, 14):
        d3.line([(30, y), (220, y + 8)], fill=(45, 45, 45), width=2)
    d3.rectangle([25, 30, 230, 225], outline=(30, 30, 30), width=3)

    return [
        ("red_car_synthetic", img_red),
        ("mountain_synthetic", img_mountain),
        ("pencil_sketch_synthetic", img_sketch),
    ]


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    print(f"Loading {MODEL_ID} from local cache / HF...")
    model = CLIPModel.from_pretrained(MODEL_ID, revision=MODEL_REVISION)
    processor = CLIPProcessor.from_pretrained(MODEL_ID, revision=MODEL_REVISION)
    tokenizer = CLIPTokenizerFast.from_pretrained(MODEL_ID, revision=MODEL_REVISION)
    model.eval()

    # Save tokenizer.json and preprocessor_config.json
    tok_path = OUT_DIR / "tokenizer.json"
    tokenizer.backend_tokenizer.save(str(tok_path))

    preproc_cfg = {
        "modelId": MODEL_ID,
        "imageSize": 224,
        "resizeMode": "shortest_edge_center_crop",
        "interpolation": "bicubic",
        "imageMean": [0.48145466, 0.4578275, 0.40821073],
        "imageStd": [0.26862954, 0.26130258, 0.27577711],
        "tensorLayout": "NCHW",
        "rescaleFactor": 1.0 / 255.0,
    }
    preproc_path = OUT_DIR / "preprocessor_config.json"
    preproc_path.write_text(json.dumps(preproc_cfg, indent=2), encoding="utf-8")

    vision_wrapper = VisionEncoderWrapper(model).eval()
    text_wrapper = TextEncoderWrapper(model).eval()

    dummy_pixels = torch.randn(1, 3, 224, 224, dtype=torch.float32)
    dummy_ids = torch.ones(1, 77, dtype=torch.int64)
    dummy_mask = torch.ones(1, 77, dtype=torch.int64)

    vision_fp32 = OUT_DIR / "vision_fp32.onnx"
    text_fp32 = OUT_DIR / "text_fp32.onnx"

    print("Exporting vision_fp32.onnx...")
    torch.onnx.export(
        vision_wrapper,
        (dummy_pixels,),
        str(vision_fp32),
        input_names=["pixel_values"],
        output_names=["image_embeds"],
        dynamic_axes={"pixel_values": {0: "batch"}, "image_embeds": {0: "batch"}},
        opset_version=17,
        dynamo=False,
    )

    print("Exporting text_fp32.onnx...")
    torch.onnx.export(
        text_wrapper,
        (dummy_ids, dummy_mask),
        str(text_fp32),
        input_names=["input_ids", "attention_mask"],
        output_names=["text_embeds"],
        dynamic_axes={
            "input_ids": {0: "batch", 1: "seq"},
            "attention_mask": {0: "batch", 1: "seq"},
            "text_embeds": {0: "batch"},
        },
        opset_version=17,
        dynamo=False,
    )

    onnx.checker.check_model(str(vision_fp32))
    onnx.checker.check_model(str(text_fp32))

    vision_int8 = OUT_DIR / "vision_int8.onnx"
    text_int8 = OUT_DIR / "text_int8.onnx"
    vision_fp16 = OUT_DIR / "vision_fp16.onnx"
    text_fp16 = OUT_DIR / "text_fp16.onnx"

    print("Quantizing vision_int8.onnx and text_int8.onnx (QInt8)...")
    quantize_dynamic(str(vision_fp32), str(vision_int8), weight_type=QuantType.QInt8)
    quantize_dynamic(str(text_fp32), str(text_int8), weight_type=QuantType.QInt8)

    print("Converting vision_fp16.onnx and text_fp16.onnx (FP16)...")
    onnx.save(float16.convert_float_to_float16(onnx.load(str(vision_fp32)), keep_io_types=True), str(vision_fp16))
    onnx.save(float16.convert_float_to_float16(onnx.load(str(text_fp32)), keep_io_types=True), str(text_fp16))

    # Verify numerical parity vs PyTorch
    sess_v_fp32 = ort.InferenceSession(str(vision_fp32), providers=["CPUExecutionProvider"])
    sess_v_fp16 = ort.InferenceSession(str(vision_fp16), providers=["CPUExecutionProvider"])
    sess_v_int8 = ort.InferenceSession(str(vision_int8), providers=["CPUExecutionProvider"])
    sess_t_fp32 = ort.InferenceSession(str(text_fp32), providers=["CPUExecutionProvider"])
    sess_t_fp16 = ort.InferenceSession(str(text_fp16), providers=["CPUExecutionProvider"])
    sess_t_int8 = ort.InferenceSession(str(text_int8), providers=["CPUExecutionProvider"])

    test_images = make_test_images()
    ref_images = []
    v_fp32_cos, v_fp16_cos, v_int8_cos = [], [], []

    for name, img in test_images:
        inputs = processor(images=img, return_tensors="pt")
        pix = inputs["pixel_values"]
        with torch.no_grad():
            pt_vec = vision_wrapper(pix).numpy()[0]
        fp32_vec = sess_v_fp32.run(None, {"pixel_values": pix.numpy()})[0][0]
        fp16_vec = sess_v_fp16.run(None, {"pixel_values": pix.numpy()})[0][0]
        int8_vec = sess_v_int8.run(None, {"pixel_values": pix.numpy()})[0][0]
        v_fp32_cos.append(cosine_sim(pt_vec, fp32_vec))
        v_fp16_cos.append(cosine_sim(pt_vec, fp16_vec))
        v_int8_cos.append(cosine_sim(pt_vec, int8_vec))
        ref_images.append({
            "name": name,
            "pytorch_vector": pt_vec.tolist(),
            "fp16_vector": fp16_vec.tolist(),
        })

    queries = [
        "a red sports car",
        "mountain landscape",
        "pencil drawing",
        "anime illustration",
        "handwritten notes",
    ]
    ref_texts = []
    t_fp32_cos, t_fp16_cos, t_int8_cos = [], [], []
    for q in queries:
        enc = tokenizer(q, padding="max_length", truncation=True, max_length=77, return_tensors="pt")
        with torch.no_grad():
            pt_vec = text_wrapper(enc["input_ids"], enc["attention_mask"]).numpy()[0]
        fp32_vec = sess_t_fp32.run(
            None,
            {"input_ids": enc["input_ids"].numpy(), "attention_mask": enc["attention_mask"].numpy()},
        )[0][0]
        fp16_vec = sess_t_fp16.run(
            None,
            {"input_ids": enc["input_ids"].numpy(), "attention_mask": enc["attention_mask"].numpy()},
        )[0][0]
        int8_vec = sess_t_int8.run(
            None,
            {"input_ids": enc["input_ids"].numpy(), "attention_mask": enc["attention_mask"].numpy()},
        )[0][0]
        t_fp32_cos.append(cosine_sim(pt_vec, fp32_vec))
        t_fp16_cos.append(cosine_sim(pt_vec, fp16_vec))
        t_int8_cos.append(cosine_sim(pt_vec, int8_vec))
        ref_texts.append({
            "query": q,
            "input_ids": enc["input_ids"][0].tolist(),
            "attention_mask": enc["attention_mask"][0].tolist(),
            "pytorch_vector": pt_vec.tolist(),
            "fp16_vector": fp16_vec.tolist(),
        })

    ref_path = OUT_DIR / "visual_reference_vectors.json"
    ref_path.write_text(json.dumps({"images": ref_images, "texts": ref_texts}), encoding="utf-8")

    manifest = {
        "modelId": MODEL_ID,
        "modelName": "CLIP ViT-B/32 (LAION-2B)",
        "modelRevision": MODEL_REVISION,
        "modality": "visual",
        "dimension": 512,
        "maxSeqLength": 77,
        "imageSize": 224,
        "normalization": "l2",
        "license": "MIT",
        "quantizationFormat": "FP16",
        "visionOnnxFile": "vision_fp16.onnx",
        "visionOnnxSha256": sha256_file(vision_fp16),
        "visionOnnxSizeBytes": vision_fp16.stat().st_size,
        "textOnnxFile": "text_fp16.onnx",
        "textOnnxSha256": sha256_file(text_fp16),
        "textOnnxSizeBytes": text_fp16.stat().st_size,
        "tokenizerFile": "tokenizer.json",
        "tokenizerSha256": sha256_file(tok_path),
        "preprocessorFile": "preprocessor_config.json",
        "preprocessorSha256": sha256_file(preproc_path),
    }
    manifest_path = OUT_DIR / "visual_model_manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    print(f"VISION_FP32_BYTES={vision_fp32.stat().st_size} VISION_FP16_BYTES={vision_fp16.stat().st_size} VISION_INT8_BYTES={vision_int8.stat().st_size}")
    print(f"TEXT_FP32_BYTES={text_fp32.stat().st_size} TEXT_FP16_BYTES={text_fp16.stat().st_size} TEXT_INT8_BYTES={text_int8.stat().st_size}")
    print(f"VISION_FP32_MIN_COS={min(v_fp32_cos):.6f} VISION_FP16_MIN_COS={min(v_fp16_cos):.6f} VISION_INT8_MIN_COS={min(v_int8_cos):.6f}")
    print(f"TEXT_FP32_MIN_COS={min(t_fp32_cos):.6f} TEXT_FP16_MIN_COS={min(t_fp16_cos):.6f} TEXT_INT8_MIN_COS={min(t_int8_cos):.6f}")
    print(f"VISION_FP16_SHA256={manifest['visionOnnxSha256']}")
    print(f"TEXT_FP16_SHA256={manifest['textOnnxSha256']}")


if __name__ == "__main__":
    main()
