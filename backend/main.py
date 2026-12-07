import base64
import os
import time
from collections import defaultdict, deque
from io import BytesIO

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from openai import OpenAI
from PIL import Image, UnidentifiedImageError

app = FastAPI(title="VisionMate AI backend", version="1.0.0")
MODEL = os.getenv("OPENAI_MODEL", "gpt-6.2-sol")
MAX_IMAGE_BYTES = 8 * 1024 * 1024
RATE_LIMIT_REQUESTS = 10
RATE_LIMIT_WINDOW_SECONDS = 60
requests_by_ip = defaultdict(deque)


def check_rate_limit(ip: str) -> None:
    now = time.monotonic()
    recent = requests_by_ip[ip]
    while recent and now - recent[0] > RATE_LIMIT_WINDOW_SECONDS:
        recent.popleft()
    if len(recent) >= RATE_LIMIT_REQUESTS:
        raise HTTPException(status_code=429, detail="Too many image requests. Please wait a minute.")
    recent.append(now)


@app.get("/health")
def health():
    return {"status": "ok", "service": "visionmate-ai"}


@app.post("/v1/describe")
async def describe_scene(
    request: Request,
    image: UploadFile = File(...),
    question: str = Form("Describe the scene clearly and briefly."),
):
    if not os.getenv("OPENAI_API_KEY"):
        raise HTTPException(status_code=503, detail="The AI service is not configured yet.")
    check_rate_limit(request.client.host if request.client else "unknown")
    if image.content_type not in {"image/jpeg", "image/png", "image/webp"}:
        raise HTTPException(status_code=415, detail="Please send a JPEG, PNG, or WebP image.")

    raw = await image.read(MAX_IMAGE_BYTES + 1)
    if not raw or len(raw) > MAX_IMAGE_BYTES:
        raise HTTPException(status_code=413, detail="Image must be smaller than 8 MB.")
    try:
        with Image.open(BytesIO(raw)) as picture:
            picture.verify()
        with Image.open(BytesIO(raw)) as picture:
            picture = picture.convert("RGB")
            picture.thumbnail((1280, 1280))
            output = BytesIO()
            picture.save(output, format="JPEG", quality=82, optimize=True)
            jpeg = output.getvalue()
    except (UnidentifiedImageError, OSError, ValueError):
        raise HTTPException(status_code=400, detail="The uploaded image could not be read.")

    data_url = "data:image/jpeg;base64," + base64.b64encode(jpeg).decode("ascii")
    prompt = (
        "You are VisionMate, an assistive visual description assistant. "
        "Describe only what is visibly supported by the image. Use concise, natural spoken language. "
        "Prioritize nearby objects, people, signs, doors, and potentially relevant scene details. "
        "Never claim that a path is safe, estimate exact distances, or infer unseen hazards. "
        "If visibility is poor or uncertain, say so clearly. Keep the response under 90 words.\n\n"
        f"User question: {question[:500]}"
    )
    try:
        client = OpenAI()
        response = client.responses.create(
            model=MODEL,
            input=[{"role": "user", "content": [
                {"type": "input_text", "text": prompt},
                {"type": "input_image", "image_url": data_url, "detail": "auto"},
            ]}],
            max_output_tokens=180,
        )
        description = (response.output_text or "").strip()
        if not description:
            raise HTTPException(status_code=502, detail="The AI returned an empty description.")
        return {"description": description, "model": MODEL}
    except HTTPException:
        raise
    except Exception:
        raise HTTPException(status_code=502, detail="The AI service could not analyse this image. Please try again.")
