"""FR-46: avatar candidates with a Gemini image model (AVATAR_GEMINI_MODEL, key GEMINI_API_KEY).

The prompt is assembled only from fixed English phrases picked by code values; the user never writes any of it.
"""

import asyncio
import base64
import logging

from google import genai
from google.genai import types

from app.core.config import settings
from app.schemas.avatar import AvatarRequest
from app.services.vton_gemini import extract_image

logger = logging.getLogger("uvicorn.error")

GENDER_PHRASES: dict[str, str] = {"MALE": "man", "FEMALE": "woman"}
AGE_PHRASES: dict[str, str] = {"20S": "in their 20s", "30S": "in their 30s", "40S": "in their 40s",
                               "50S": "in their 50s"}
BUILD_PHRASES: dict[str, str] = {
    "SLIM": "slim, narrow shoulders, thin arms and legs",
    "LEAN": "lean average build",
    "AVERAGE": "solid average build",
    "STOCKY": "stocky build, broad torso",
    "HEAVY": "heavy build, wide torso, round belly",
}
SHOULDER_PHRASES: dict[str, str] = {"NARROW": "narrow shoulders", "NORMAL": "average shoulders",
                                    "BROAD": "broad shoulders"}
BELLY_PHRASES: dict[str, str] = {"FLAT": "flat stomach", "NORMAL": "average waist",
                                 "ROUND": "slightly round belly"}
HAIR_PHRASES: dict[str, str] = {
    "SHORT": "short hair",
    "TWO_BLOCK": "two-block haircut",
    "PERM": "permed wavy hair",
    "LONG": "long straight hair",
    "BUZZ": "buzz cut",
}
FACE_MOOD_PHRASES: dict[str, str] = {"SOFT": "soft, gentle face", "CHIC": "chic, cool face",
                                     "BRIGHT": "bright, cheerful face"}
SKIN_TONE_PHRASES: dict[str, str] = {"LIGHT": "light skin tone", "MEDIUM": "medium skin tone",
                                     "DEEP": "deep tan skin tone"}

POSE_AND_OUTFIT = (
    "Standing straight and facing the camera, full body from head to feet, "
    "arms held slightly away from the body, both feet visible. "
    "Wearing a fitted light gray short-sleeve T-shirt, gray shorts and white socks, barefoot with no shoes. "
    "Plain solid light gray background. Portrait photo, 4:5 aspect ratio. "
    "Exactly one person in the image, no text, no logos."
)

ASPECT_RATIO = "4:5"

_client: genai.Client | None = None


class AvatarKeyMissingError(RuntimeError):
    """GEMINI_API_KEY is not set."""


class AvatarGenerationError(RuntimeError):
    """Every requested image failed."""


def _get_client() -> genai.Client:
    global _client
    if _client is None:
        _client = genai.Client(api_key=settings.gemini_api_key)
    return _client


def build_prompt(req: AvatarRequest) -> str:
    """Fixed sentences in a fixed order: same request → same prompt."""
    return (
        f"A photorealistic full-body photo of one Korean adult {GENDER_PHRASES[req.gender]} "
        f"{AGE_PHRASES[req.age_group]}, {req.height_cm} cm tall and weighing {req.weight_kg} kg, "
        f"{BUILD_PHRASES[req.build]}, {SHOULDER_PHRASES[req.shoulder]}, {BELLY_PHRASES[req.belly]}, "
        f"{HAIR_PHRASES[req.hair]}, {FACE_MOOD_PHRASES[req.face_mood]}, {SKIN_TONE_PHRASES[req.skin_tone]}. "
        f"{POSE_AND_OUTFIT}"
    )


def build_config() -> types.GenerateContentConfig:
    return types.GenerateContentConfig(
        response_modalities=["IMAGE"], image_config=types.ImageConfig(aspect_ratio=ASPECT_RATIO)
    )


async def _generate_one(prompt: str, model: str) -> bytes:
    response = await _get_client().aio.models.generate_content(
        model=model, contents=[prompt], config=build_config()
    )
    return extract_image(response)


async def generate_avatars(req: AvatarRequest) -> list[str]:
    """count images in parallel; failed ones are dropped. Raises when the key is missing or all failed."""
    if not (settings.gemini_api_key or "").strip():
        raise AvatarKeyMissingError("GEMINI_API_KEY가 없습니다")
    model = settings.avatar_gemini_model
    prompt = build_prompt(req)
    results = await asyncio.gather(*(_generate_one(prompt, model) for _ in range(req.count)),
                                   return_exceptions=True)
    images: list[str] = []
    for result in results:
        if isinstance(result, BaseException):
            logger.warning("Gemini 아바타 1장 실패 (model=%s): %s", model, type(result).__name__)
            continue
        images.append(base64.b64encode(result).decode("utf-8"))
    if not images:
        raise AvatarGenerationError("아바타를 한 장도 만들지 못했습니다")
    return images
