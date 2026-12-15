"""FR-51 입는 방식 말 입력 → 옵션 선택 요청/응답."""

from __future__ import annotations

from pydantic import BaseModel, Field

MAX_TEXT_LENGTH = 60


class StyleIntentRequest(BaseModel):
    # The user's sentence. Used for this one call only — never logged or stored.
    text: str = Field(min_length=1, max_length=MAX_TEXT_LENGTH)
    # Option names the model may pick from (the backend sends the six FR-50 names)
    allowed: list[str] = Field(default_factory=list, max_length=10)

    def __repr__(self) -> str:
        return f"StyleIntentRequest(allowed={self.allowed!r})"

    __str__ = __repr__


class StyleIntentResponse(BaseModel):
    options: list[str]
