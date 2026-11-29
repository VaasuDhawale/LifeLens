"""Run real-model API verification against a disposable local corpus."""
from contextlib import contextmanager
from io import BytesIO
import argparse
import json
import math
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import time
from uuid import uuid4

import fitz
import httpx
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
API = "/api/v1"


@contextmanager
def running_api(work, env, port):
    start = time.monotonic()
    log = work / "server.log"
    with log.open("w", encoding="utf-8") as output:
        process = subprocess.Popen(
            [sys.executable, "-B", "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
             "--port", str(port), "--no-access-log"],
            cwd=ROOT, env=env, stdout=output, stderr=subprocess.STDOUT,
        )
        try:
            with httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=150, trust_env=False) as client:
                ready = None
                for _ in range(240):
                    if process.poll() is not None:
                        break
                    try:
                        ready = client.get(API + "/health", timeout=1)
                    except httpx.RequestError:
                        ready = None
                    if ready is not None and ready.is_success and ready.json()["status"] == "ok":
                        break
                    time.sleep(0.25)
                if process.poll() is not None or ready is None or not ready.is_success:
                    raise RuntimeError(log.read_text(encoding="utf-8", errors="replace"))
                yield client, time.monotonic() - start
        finally:
            if process.poll() is None:
                if os.name == "nt":
                    # A Windows virtualenv launcher can have a separate Python server child.
                    subprocess.run(["taskkill.exe", "/PID", str(process.pid), "/T", "/F"],
                                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
                else:
                    process.terminate()
            process.wait(timeout=20)


def upload(client, contents, suffix, media):
    response = client.post(API + "/files/upload", files={
        "upload": (uuid4().hex + suffix, contents, media),
    })
    return response.raise_for_status().json()["file"]["path"]


def search(client, query, mode, threshold=0.45, file_types=("document",)):
    response = client.post(API + "/search", json={
        "query": query, "mode": mode, "threshold": threshold, "limit": 12, "file_types": list(file_types),
    })
    return [result["path"] for result in response.raise_for_status().json()["results"]]


def metrics(actual, expected, k=3):
    rank = actual.index(expected) + 1 if expected in actual else None
    hit = bool(rank and rank <= k)
    return {
        "rank": rank,
        f"precision@{k}": round(int(hit) / k, 3),
        f"recall@{k}": int(hit),
        f"nDCG@{k}": round(1 / math.log2(rank + 1), 3) if hit else 0,
    }


def pictures():
    mountain = Image.new("RGB", (416, 288), "#c6e4fb")
    draw = ImageDraw.Draw(mountain)
    draw.ellipse((315, 12, 383, 80), fill="#ffe17f")
    draw.polygon([(0, 232), (120, 36), (242, 222), (310, 74), (416, 231)], fill="#626c87")
    draw.polygon([(88, 88), (120, 36), (158, 92), (141, 85), (120, 102), (100, 87)], fill="white")
    draw.rectangle((0, 230, 416, 288), fill="#326b95")
    cat = Image.new("RGB", (416, 288), "#fff0d2")
    draw = ImageDraw.Draw(cat)
    draw.ellipse((96, 67, 315, 258), fill="#d89242")
    draw.polygon([(110, 133), (119, 18), (184, 92)], fill="#d89242")
    draw.polygon([(218, 91), (288, 20), (303, 136)], fill="#d89242")
    for x in (163, 248):
        draw.ellipse((x - 20, 129, x + 20, 164), fill="#72a337")
        draw.ellipse((x - 4, 129, x + 4, 164), fill="#222222")
    draw.polygon([(190, 176), (222, 176), (205, 194)], fill="#a63a51")
    for side in (-1, 1):
        for y in (188, 204, 220):
            draw.line((205 + side * 30, y, 205 + side * 125, y - 8), fill="#4b3726", width=3)
    car = Image.new("RGB", (416, 288), "#eeeee8")
    draw = ImageDraw.Draw(car)
    draw.rectangle((0, 224, 416, 288), fill="#555552")
    draw.polygon([(32, 187), (70, 152), (133, 147), (192, 103), (282, 103),
                  (329, 153), (379, 164), (396, 208), (32, 208)], fill="#e00025")
    draw.polygon([(158, 148), (200, 113), (278, 113), (310, 148)], fill="#283b4e")
    for x in (118, 320):
        draw.ellipse((x - 32, 173, x + 32, 237), fill="#202126")
        draw.ellipse((x - 14, 191, x + 14, 219), fill="#aaaaad")
    for image, label in ((mountain, "mountain landscape"), (cat, "drawing of a cat"), (car, "red sports car")):
        buffer = BytesIO()
        image.save(buffer, format="PNG")
        yield label, buffer.getvalue()


def run(args):
    with tempfile.TemporaryDirectory(prefix="lifelens-live-") as scratch:
        work = Path(scratch)
        env = {
            **os.environ,
            "INDEX_DIR": str(work / "indexes"),
            "STORAGE_DIR": str(work / "storage"),
            "ENABLE_FILE_WATCHER": "false",
            "ENABLE_OCR": "false",
            "HF_HUB_OFFLINE": "1",
            "PYTHONDONTWRITEBYTECODE": "1",
        }
        if args.text_model:
            env["SBERT_MODEL_NAME"] = args.text_model
        if args.model_cache:
            env["HF_HUB_CACHE"] = str(args.model_cache)
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            port = listener.getsockname()[1]
        report = {}
        with running_api(work, env, port) as (client, duration):
            start = time.monotonic()
            dax = upload(client, b"DAX expressions construct Power BI measures and calculate filtered revenue.", ".txt", "text/plain")
            travel = upload(client, b"Goa trip: weekend holiday in Goa with beach walks, Portuguese heritage and a coastal hotel.", ".txt", "text/plain")
            upload(client, b"DAXON is a made-up term. Algebra homework covers matrix multiplication and eigenvectors.", ".txt", "text/plain")
            mixed = upload(client, "माझी गोव्याची सहल जून महिन्यात आहे. L'école est à München.".encode(), ".txt", "text/plain")
            with fitz.open() as document:
                document.new_page().insert_text((75, 75), "PERSISTENT PDF FIXTURE. Cet atelier explique les graphiques.")
                pdf = upload(client, document.tobytes(), ".pdf", "application/pdf")
            report["startup_seconds"] = round(duration, 2)
            report["five_document_upload_seconds"] = round(time.monotonic() - start, 2)
            assert search(client, "DAX", "exact") == [dax]
            assert mixed in search(client, "माझी", "keyword")
            assert pdf in search(client, "PERSISTENT PDF FIXTURE", "exact")
            start = time.monotonic()
            results = search(client, "Goa trip", "semantic")
            report["warm_semantic_seconds"] = round(time.monotonic() - start, 3)
            report["semantic_goa"] = metrics(results, travel)
            assert results and results[0] == travel, report
            assert search(client, "DAX", "hybrid")[0] == dax
            assert set(search(client, "Goa trip", "semantic", 0.85)).issubset(results)
            if args.text_model:
                translated_queries = {
                    "French": "vacances à la plage dans une ville côtière en Inde",
                    "Spanish": "vacaciones en las playas de una ciudad costera de la India",
                    "German": "Strandurlaub in einer indischen Küstenstadt",
                    "Hindi": "भारत के समुद्र तट पर छुट्टियां और होटल",
                    "Marathi": "भारतातील समुद्रकिनाऱ्यावरील सुट्टी आणि हॉटेल",
                    "Arabic": "عطلة على شاطئ البحر في مدينة ساحلية في الهند",
                    "Chinese": "去印度沿海城市的海滩度假",
                    "Japanese": "インドの海岸の街でビーチ休暇",
                }
                report["cross_language_to_english"] = {
                    language: metrics(search(client, query, "semantic"), travel)
                    for language, query in translated_queries.items()
                }
                assert report["cross_language_to_english"]["French"]["rank"] == 1, report
            assert client.get(API + "/files").raise_for_status().json()["count"] >= 5
            preview = client.get(API + "/files/preview", params={"path": pdf}).raise_for_status()
            assert preview.content.startswith(b"%PDF-")
            download = client.get(API + "/files/preview", params={"path": pdf, "download": "true"}).raise_for_status()
            assert download.headers["content-disposition"].startswith("attachment")
            if not args.text_model:
                images = {label: (upload(client, pixels, ".png", "image/png"), pixels)
                          for label, pixels in pictures()}
                report["visual"] = {}
                for query, (expected, _) in images.items():
                    response = client.get(API + "/search/visual", params={"q": query, "threshold": 0, "limit": 3})
                    results = [row["path"] for row in response.raise_for_status().json()["results"]]
                    report["visual"][query] = metrics(results, expected)
                expected, pixels = images["drawing of a cat"]
                response = client.post(API + "/search/visual/image", files={"upload": ("query.png", pixels, "image/png")},
                                       params={"limit": "3", "threshold": "0"})
                results = [row["path"] for row in response.raise_for_status().json()["results"]]
                report["similar_image"] = metrics(results, expected)
                assert report["similar_image"]["rank"] == 1, report
                vehicle_note = upload(client, b"A red sports car was parked near the track garage.", ".txt", "text/plain")
                combined = search(client, "red sports car", "hybrid", threshold=0.2, file_types=())
                assert vehicle_note in combined and images["red sports car"][0] in combined, combined
                report["combined_retrieval"] = "Returned the relevant document and image."
        timestamps = {path: path.stat().st_mtime_ns
                      for path in (work / "indexes").rglob("*") if path.is_file() and path.suffix != ".lock"}
        assert timestamps
        with running_api(work, env, port) as (client, duration):
            report["restart_seconds"] = round(duration, 2)
            assert search(client, "DAX", "exact") == [dax]
            assert all(path.stat().st_mtime_ns == stamp for path, stamp in timestamps.items())
            client.delete(API + "/files", params={"path": dax}).raise_for_status()
            assert not search(client, "DAX", "exact")
        print(json.dumps(report, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--text-model")
    parser.add_argument("--model-cache", type=Path)
    run(parser.parse_args())
