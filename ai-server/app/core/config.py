from typing import Any

from pydantic import ValidationInfo, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

# FR-34: per-task model defaults. These are the models the code used before the settings existed.
DEFAULT_MODEL_CLASSIFY = "gpt-4o-mini"
DEFAULT_MODEL_SELECT = "gpt-4o-mini"
DEFAULT_MODEL_REASON = "gpt-4o-mini"
DEFAULT_MODEL_DIAGNOSIS = "gpt-4o"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8")

    openai_api_key: str
    weather_api_key: str
    # 공개 Space라 토큰 없이도 호출 가능 — 누락돼도 AI 서버 전체가 기동 실패하지 않도록 선택값으로 둠
    hf_api_token: str | None = None
    hf_vton_space_id: str = "yisol/IDM-VTON"

    # FR-34: model name per task (AI_MODEL_CLASSIFY, AI_MODEL_SELECT, AI_MODEL_REASON, AI_MODEL_DIAGNOSIS)
    ai_model_classify: str = DEFAULT_MODEL_CLASSIFY
    ai_model_select: str = DEFAULT_MODEL_SELECT
    ai_model_reason: str = DEFAULT_MODEL_REASON
    ai_model_diagnosis: str = DEFAULT_MODEL_DIAGNOSIS

    @field_validator("ai_model_classify", "ai_model_select", "ai_model_reason", "ai_model_diagnosis", mode="before")
    @classmethod
    def blank_model_uses_default(cls, value: Any, info: ValidationInfo) -> Any:
        """An empty AI_MODEL_* (e.g. left blank in .env) means 'not set', not a model named ''."""
        if value is None or (isinstance(value, str) and not value.strip()):
            return cls.model_fields[info.field_name].default
        return value.strip() if isinstance(value, str) else value


settings = Settings()
