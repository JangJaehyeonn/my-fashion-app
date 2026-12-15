from fastapi import APIRouter, File, Form, HTTPException, UploadFile

from app.schemas.vton import VtonResponse
from app.services.vton_gemini import (
    PERSON_KIND_PHOTO,
    PERSON_KINDS,
    VTON_MODE_OUTFIT,
    VTON_MODE_SINGLE,
    VTON_MODES,
)
from app.services.vton_service import virtual_try_on
from app.services.vton_style import StyleOptionsError, parse_style_options

router = APIRouter()

_ALLOWED_TYPES = {"image/jpeg", "image/png", "image/webp", "image/gif"}
_MAX_SIZE = 10 * 1024 * 1024  # 10MB


@router.post("/ai/vton", response_model=VtonResponse, response_model_by_alias=True)
async def try_on(
    person_image: UploadFile = File(...),
    garment_image: UploadFile = File(...),
    garment_desc: str = Form(""),
    mode: str = Form(VTON_MODE_SINGLE),
    person_kind: str = Form(PERSON_KIND_PHOTO, alias="personKind"),
    style_options_raw: str = Form("", alias="styleOptions"),
) -> VtonResponse:
    if mode not in VTON_MODES:
        raise HTTPException(status_code=400, detail="mode는 single 또는 outfit이어야 합니다.")
    if person_kind not in PERSON_KINDS:
        raise HTTPException(status_code=400, detail="personKind는 photo 또는 avatar여야 합니다.")
    # FR-50: only the fixed option names; a single fitting takes none
    try:
        style_options = parse_style_options(style_options_raw)
    except StyleOptionsError as e:
        raise HTTPException(status_code=400, detail=str(e))
    if style_options and mode != VTON_MODE_OUTFIT:
        raise HTTPException(status_code=400, detail="styleOptions는 코디 피팅(mode=outfit)에서만 쓸 수 있습니다.")
    for image in (person_image, garment_image):
        if image.content_type not in _ALLOWED_TYPES:
            raise HTTPException(status_code=400, detail="지원하지 않는 이미지 형식입니다. (jpeg, png, webp, gif만 허용)")

    person_bytes = await person_image.read()
    garment_bytes = await garment_image.read()
    if len(person_bytes) > _MAX_SIZE or len(garment_bytes) > _MAX_SIZE:
        raise HTTPException(status_code=400, detail="이미지 크기는 10MB 이하여야 합니다.")

    try:
        result_base64 = await virtual_try_on(
            person_bytes, garment_bytes, garment_desc, person_image.content_type, garment_image.content_type, mode,
            person_kind, style_options,
        )
    except Exception as e:
        raise HTTPException(status_code=503, detail=f"가상 피팅 생성에 실패했습니다: {e}")

    return VtonResponse(result_image_base64=result_base64)
