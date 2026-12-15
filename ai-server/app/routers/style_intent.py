import json
import logging

from fastapi import APIRouter, HTTPException

from app.schemas.style_intent import StyleIntentRequest, StyleIntentResponse
from app.services.style_intent_service import select_style_intent

router = APIRouter()
logger = logging.getLogger(__name__)


@router.post("/ai/style-intent", response_model=StyleIntentResponse)
async def style_intent(request: StyleIntentRequest) -> StyleIntentResponse:
    """FR-51: picks wearing option names for a sentence, only from the allowed list. Never logs the sentence."""
    try:
        return await select_style_intent(request)
    except (ValueError, json.JSONDecodeError) as exc:
        # The backend answers with its (empty) rule result on any non-2xx response
        logger.warning("style intent produced unusable output: %s", type(exc).__name__)
        raise HTTPException(status_code=502, detail="AI 응답을 해석하지 못했어요.") from exc
