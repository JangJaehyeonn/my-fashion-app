"""FR-36: virtual try-on with a Gemini image model (VTON_ENGINE=gemini)."""

import base64
import logging
from typing import Any

from google import genai
from google.genai import types

from app.core.config import settings
from app.services.vton_style import style_instructions

logger = logging.getLogger("uvicorn.error")

TRYON_PROMPT = (
    "The first image is a full-body photo of a person. The second image is a photo of a garment. "
    "Create one photo of the same person wearing the garment from the second image. "
    "Keep the person's face, body shape, pose and the background exactly as in the first image. "
    "Keep the garment's color, pattern and logos exactly as in the second image. "
    # FR-37: garment photos are often shopping app screenshots; hearts, counters and buttons leaked into results
    "From the second image use only the garment itself. Do not put any app screen elements from it into the result: "
    "no text, prices, icons, buttons, heart icons, numbers or screen borders. "
    "The result is a single photo with the same framing and aspect ratio as the first image. "
    "Return only the edited photo."
)

# FR-45: the second image is an app-made outfit board (several garments laid out flat on white).
OUTFIT_TRYON_PROMPT = (
    "The first image is a full-body photo of a person. The second image is an outfit board: "
    "several garments (for example an outer layer, a top, a bottom and shoes) laid out flat on a white background. "
    "Create one photo of the same person wearing every garment from the outfit board at the same time, "
    "each on the right part of the body. Do not leave out any garment from the board. "
    # FR-47 (issue #151): own photos are often mirror selfies; a second person appeared and the outer was dropped
    "The first image may be a mirror selfie. Draw only the one person seen in the mirror and do not add any new "
    "person. Keep the hand holding the phone, the face and the hair as they are, without cropping or changing them. "
    "Change the clothes on the whole body, not only part of it. "
    "Put the outer layer on top of the top, not instead of it. "
    "Keep the person's face, body shape, pose and the background exactly as in the first image, "
    "and keep the same composition. "
    "Keep each garment's color, pattern and logos exactly as on the board. "
    "Do not put the white board, shadows of the flat lay or any text into the result. "
    "The result is a single photo with the same framing and aspect ratio as the first image. "
    "Return only the edited photo."
)

# FR-47: the first image is the user's FR-46 avatar (studio shot, grey background, light grey tee, shorts, socks).
AVATAR_OUTFIT_TRYON_PROMPT = (
    "The first image is a full-body studio photo of a person on a plain grey background, wearing a light grey "
    "t-shirt, shorts and socks. The second image is an outfit board: several garments (for example an outer layer, "
    "a top, a bottom and shoes) laid out flat on a white background. "
    "Create one photo of the same person wearing every garment from the outfit board at the same time. "
    "Keep the same person, face, body shape and pose, and keep the plain grey background. "
    "Replace the light grey t-shirt, the shorts and the socks entirely with the garments from the outfit board. "
    "Do not leave out any garment from the board. "
    "Put the outer layer on top of the top, worn open at the front. "
    "If the outfit board has no shoes, keep the white socks as they are. "
    "Keep each garment's color, pattern and logos exactly as on the board. "
    "Do not put the white board, shadows of the flat lay or any text into the result. "
    "The result is a single photo with the same framing and aspect ratio as the first image. "
    "Return only the edited photo."
)

VTON_MODE_SINGLE = "single"
VTON_MODE_OUTFIT = "outfit"
VTON_MODES = (VTON_MODE_SINGLE, VTON_MODE_OUTFIT)

# FR-47: who is in the first image. photo = the user's own photo (default), avatar = the FR-46 avatar image.
PERSON_KIND_PHOTO = "photo"
PERSON_KIND_AVATAR = "avatar"
PERSON_KINDS = (PERSON_KIND_PHOTO, PERSON_KIND_AVATAR)

# Smallest output size per model family (model name prefix → ImageConfig.image_size).
# gemini-2.5-flash-image has no size option (fixed 1K), so it gets no image config.
SMALLEST_IMAGE_SIZE: dict[str, str] = {
    "gemini-3.1-flash-image": "512",
    "gemini-3-pro-image": "1K",
}

_client: genai.Client | None = None


class GeminiTryOnError(RuntimeError):
    """Gemini answered without an image (safety block, text-only answer, empty candidates)."""


def _get_client() -> genai.Client:
    global _client
    if _client is None:
        _client = genai.Client(api_key=settings.gemini_api_key)
    return _client


def smallest_image_size(model: str) -> str | None:
    for prefix, size in SMALLEST_IMAGE_SIZE.items():
        if model.startswith(prefix):
            return size
    return None


def build_config(model: str) -> types.GenerateContentConfig:
    size = smallest_image_size(model)
    image_config = types.ImageConfig(image_size=size) if size else None
    return types.GenerateContentConfig(response_modalities=["IMAGE"], image_config=image_config)


def build_prompt(
    mode: str = VTON_MODE_SINGLE,
    garment_desc: str = "",
    person_kind: str = PERSON_KIND_PHOTO,
    style_options: list[str] | None = None,
) -> str:
    """Single keeps the FR-36/37 prompt as is. Outfit names the pieces the server listed so none is dropped.

    FR-47: an avatar gets the studio prompt; an own-photo outfit gets the mirror-selfie aware board prompt.
    FR-50: chosen wearing options add their fixed instructions from the vton_style table at the end.
    """
    if person_kind == PERSON_KIND_AVATAR:
        base = AVATAR_OUTFIT_TRYON_PROMPT
    elif mode == VTON_MODE_OUTFIT:
        base = OUTFIT_TRYON_PROMPT
    else:
        return TRYON_PROMPT
    desc = garment_desc.strip()
    prompt = f"{base} The outfit board contains: {desc}." if desc else base
    style = style_instructions(style_options or [])
    return f"{prompt} {style}" if style else prompt


def model_for(mode: str = VTON_MODE_SINGLE, person_kind: str = PERSON_KIND_PHOTO) -> str:
    """FR-47: photo + outfit → VTON_PHOTO_MODEL; avatar and single fittings → VTON_GEMINI_MODEL."""
    if person_kind == PERSON_KIND_PHOTO and mode == VTON_MODE_OUTFIT:
        return settings.vton_photo_model
    return settings.vton_gemini_model


def build_contents(
    person: bytes,
    person_mime: str,
    garment: bytes,
    garment_mime: str,
    mode: str = VTON_MODE_SINGLE,
    garment_desc: str = "",
    person_kind: str = PERSON_KIND_PHOTO,
    style_options: list[str] | None = None,
) -> list[Any]:
    return [
        build_prompt(mode, garment_desc, person_kind, style_options),
        types.Part.from_bytes(data=person, mime_type=person_mime),
        types.Part.from_bytes(data=garment, mime_type=garment_mime),
    ]


def extract_image(response: types.GenerateContentResponse) -> bytes:
    """First inline image of the first candidate; anything else is a failure."""
    feedback = response.prompt_feedback
    if feedback is not None and feedback.block_reason is not None:
        raise GeminiTryOnError(f"Gemini가 요청을 차단했습니다 (block_reason={feedback.block_reason})")
    candidates = response.candidates or []
    if not candidates:
        raise GeminiTryOnError("Gemini 응답에 결과가 없습니다")
    candidate = candidates[0]
    parts = candidate.content.parts if candidate.content and candidate.content.parts else []
    for part in parts:
        if part.inline_data is not None and part.inline_data.data:
            return part.inline_data.data
    raise GeminiTryOnError(f"Gemini 응답에 이미지가 없습니다 (finish_reason={candidate.finish_reason})")


async def gemini_try_on(
    person: bytes,
    person_mime: str,
    garment: bytes,
    garment_mime: str,
    mode: str = VTON_MODE_SINGLE,
    garment_desc: str = "",
    person_kind: str = PERSON_KIND_PHOTO,
    style_options: list[str] | None = None,
) -> str:
    model = model_for(mode, person_kind)
    try:
        response = await _get_client().aio.models.generate_content(
            model=model,
            contents=build_contents(
                person, person_mime, garment, garment_mime, mode, garment_desc, person_kind, style_options
            ),
            config=build_config(model),
        )
        image = extract_image(response)
    except Exception:
        logger.exception("Gemini 가상 피팅 실패 (model=%s, mode=%s, person_kind=%s)", model, mode, person_kind)
        raise
    return base64.b64encode(image).decode("utf-8")
