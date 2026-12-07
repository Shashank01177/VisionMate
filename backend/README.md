# VisionMate AI backend

This service keeps OPENAI_API_KEY on the server and exposes an image-description endpoint to the Android app.

## Deploy on Render

1. Push this repository to GitHub.
2. In Render, choose New → Blueprint and select this repository.
3. Render reads the root render.yaml and creates visionmate-ai-backend.
4. In the service Environment settings, add OPENAI_API_KEY with a newly generated key. Never put the key in this repository.
5. Deploy and check https://YOUR-SERVICE.onrender.com/health.
6. Set the Android build property VISIONMATE_API_BASE_URL to https://YOUR-SERVICE.onrender.com/ (include the trailing slash).

## Local run

    cd backend
    python -m venv .venv
    pip install -r requirements.txt
    # Set OPENAI_API_KEY in your shell environment.
    uvicorn main:app --reload --port 8000

The endpoint is POST /v1/describe with multipart fields image (JPEG/PNG/WebP, max 8 MB) and optional question.

## Security notes

- The OpenAI key belongs only in the hosting provider's environment-secret store.
- Do not embed the OpenAI key or a permanent backend credential in the APK.
- The endpoint has a small in-process per-IP rate limit and image size/type checks. Before public production use, add durable rate limiting, user authentication/app attestation, monitoring, and spend alerts. The in-memory limit resets when the service restarts and is not a complete abuse-prevention system.
- Camera images are sent to the configured backend and then to OpenAI for analysis. Only send images when the user explicitly requests a description.
