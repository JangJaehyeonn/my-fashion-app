"""FR-46: avatar candidate request/response. Only fixed codes and numbers are accepted, never free text."""

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

Gender = Literal["MALE", "FEMALE"]
AgeGroup = Literal["20S", "30S", "40S", "50S"]
Build = Literal["SLIM", "LEAN", "AVERAGE", "STOCKY", "HEAVY"]
Shoulder = Literal["NARROW", "NORMAL", "BROAD"]
Belly = Literal["FLAT", "NORMAL", "ROUND"]
Hair = Literal["SHORT", "TWO_BLOCK", "PERM", "LONG", "BUZZ"]
FaceMood = Literal["SOFT", "CHIC", "BRIGHT"]
SkinTone = Literal["LIGHT", "MEDIUM", "DEEP"]


class AvatarRequest(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")

    gender: Gender
    age_group: AgeGroup
    height_cm: int = Field(ge=140, le=210)
    weight_kg: int = Field(ge=35, le=150)
    build: Build
    shoulder: Shoulder = "NORMAL"
    belly: Belly = "NORMAL"
    hair: Hair = "SHORT"
    face_mood: FaceMood = "SOFT"
    skin_tone: SkinTone = "MEDIUM"
    count: int = Field(default=3, ge=1, le=4)


class AvatarResponse(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)

    images_base64: list[str]
