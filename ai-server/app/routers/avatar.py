from fastapi import APIRouter, HTTPException

from app.schemas.avatar import AvatarRequest, AvatarResponse
from app.services.avatar_service import AvatarGenerationError, AvatarKeyMissingError, generate_avatars

router = APIRouter()


@router.post("/ai/avatar", response_model=AvatarResponse, response_model_by_alias=True)
async def create_avatars(request: AvatarRequest) -> AvatarResponse:
    try:
        images = await generate_avatars(request)
    except AvatarKeyMissingError:
        raise HTTPException(status_code=503, detail="아바타 생성 키가 설정되지 않았습니다.")
    except AvatarGenerationError:
        raise HTTPException(status_code=502, detail="아바타를 만들지 못했습니다.")
    return AvatarResponse(images_base64=images)
