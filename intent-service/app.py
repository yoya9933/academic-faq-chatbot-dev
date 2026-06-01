import json
import os
import re
from typing import Any

import httpx
from fastapi import FastAPI
from pydantic import BaseModel, Field

from prompts import INTENT_CLASSIFICATION_PROMPT


OLLAMA_URL = os.getenv("OLLAMA_URL", "http://ollama:11434").rstrip("/")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "deepseek-r1:14b")

app = FastAPI(title="intent-service")


class IntentRequest(BaseModel):
    question: str
    student_id: str | None = None


class IntentEntities(BaseModel):
    has_leave_history: bool = False
    leave_duration: int | None = None
    needs_process: bool = False
    needs_deadline: bool = False
    needs_warning: bool = False


class IntentResponse(BaseModel):
    intent: str = "other"
    entities: IntentEntities = Field(default_factory=IntentEntities)
    explanation: str = "分類服務無法解析模型輸出，已使用 fallback。"


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/classify", response_model=IntentResponse)
async def classify(request: IntentRequest) -> IntentResponse:
    prompt = INTENT_CLASSIFICATION_PROMPT.replace("{question}", request.question)
    payload = {
        "model": OLLAMA_MODEL,
        "prompt": prompt,
        "stream": False,
        "format": "json",
        "options": {
            "temperature": 0,
        },
    }

    try:
        async with httpx.AsyncClient(timeout=60.0) as client:
            response = await client.post(f"{OLLAMA_URL}/api/generate", json=payload)
            response.raise_for_status()
        generated = response.json().get("response", "")
        parsed = parse_intent_json(generated)
        return IntentResponse.model_validate(parsed)
    except Exception:
        return fallback_response()


def parse_intent_json(text: str) -> dict[str, Any]:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned)
        cleaned = re.sub(r"\s*```$", "", cleaned)

    try:
        return json.loads(cleaned)
    except json.JSONDecodeError:
        match = re.search(r"\{.*\}", cleaned, re.DOTALL)
        if not match:
            raise
        return json.loads(match.group(0))


def fallback_response() -> IntentResponse:
    return IntentResponse(
        intent="other",
        entities=IntentEntities(),
        explanation="分類服務無法解析模型輸出，已使用 fallback。",
    )
