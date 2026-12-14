from typing import Any

from pydantic import ValidationInfo, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

# FR-34: per-task model defaults. These are the models the code used before the settings existed.
DEFAULT_MODEL_CLASSIFY = "gpt-4o-mini"
DEFAULT_MODEL_SELECT = "gpt-4o-mini"
DEFAULT_MODEL_REASON = "gpt-4o-mini"
DEFAULT_MODEL_DIAGNOSIS = "gpt-4o"

# FR-35: provider is chosen by model name prefix
CLAUDE_MODEL_PREFIX = "claude-"
MODEL_ENV_NAMES: dict[str, str] = {
    "ai_model_classify": "AI_MODEL_CLASSIFY",
    "ai_model_select": "AI_MODEL_SELECT",
    "ai_model_reason": "AI_MODEL_REASON",
    "ai_model_diagnosis": "AI_MODEL_DIAGNOSIS",
}

# FR-36: virtual try-on engine (VTON_ENGINE). idm = HF Space IDM-VTON (the behaviour before the setting existed).
VTON_ENGINE_IDM = "idm"
VTON_ENGINE_GEMINI = "gemini"
VTON_ENGINES = (VTON_ENGINE_IDM, VTON_ENGINE_GEMINI)
DEFAULT_VTON_GEMINI_MODEL = "gemini-2.5-flash-image"
DEFAULT_AVATAR_GEMINI_MODEL = "gemini-2.5-flash-image"
# FR-47: own-photo outfit fittings. In the 2026-12-14 comparison only 3-pro dressed a mirror selfie in every piece.
DEFAULT_VTON_PHOTO_MODEL = "gemini-3-pro-image"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8")

    openai_api_key: str
    weather_api_key: str
    # 공개 Space라 토큰 없이도 호출 가능 — 누락돼도 AI 서버 전체가 기동 실패하지 않도록 선택값으로 둠
    hf_api_token: str | None = None
    hf_vton_space_id: str = "yisol/IDM-VTON"
    # FR-35: only needed when an AI_MODEL_* names a claude- model
    anthropic_api_key: str | None = None

    # FR-34: model name per task (AI_MODEL_CLASSIFY, AI_MODEL_SELECT, AI_MODEL_REASON, AI_MODEL_DIAGNOSIS)
    ai_model_classify: str = DEFAULT_MODEL_CLASSIFY
    ai_model_select: str = DEFAULT_MODEL_SELECT
    ai_model_reason: str = DEFAULT_MODEL_REASON
    ai_model_diagnosis: str = DEFAULT_MODEL_DIAGNOSIS

    # FR-36: try-on engine and Gemini image model. GEMINI_API_KEY is only needed when VTON_ENGINE=gemini.
    vton_engine: str = VTON_ENGINE_IDM
    vton_gemini_model: str = DEFAULT_VTON_GEMINI_MODEL
    # FR-47: own-photo outfit fittings (VTON_PHOTO_MODEL); avatar and single fittings keep VTON_GEMINI_MODEL
    vton_photo_model: str = DEFAULT_VTON_PHOTO_MODEL
    gemini_api_key: str | None = None
    # FR-46: avatar image model (AVATAR_GEMINI_MODEL). Uses GEMINI_API_KEY; without it /ai/avatar answers 503.
    avatar_gemini_model: str = DEFAULT_AVATAR_GEMINI_MODEL

    @field_validator("ai_model_classify", "ai_model_select", "ai_model_reason", "ai_model_diagnosis",
                     "vton_engine", "vton_gemini_model", "vton_photo_model", "avatar_gemini_model",
                     mode="before")
    @classmethod
    def blank_model_uses_default(cls, value: Any, info: ValidationInfo) -> Any:
        """An empty AI_MODEL_* (e.g. left blank in .env) means 'not set', not a model named ''."""
        if value is None or (isinstance(value, str) and not value.strip()):
            return cls.model_fields[info.field_name].default
        return value.strip() if isinstance(value, str) else value

    @model_validator(mode="after")
    def claude_models_need_anthropic_key(self) -> "Settings":
        """FR-35: stop at startup when a claude- model is configured without ANTHROPIC_API_KEY."""
        if self.claude_model_env_names() and not (self.anthropic_api_key or "").strip():
            names = ", ".join(self.claude_model_env_names())
            raise ValueError(
                f"환경 변수 ANTHROPIC_API_KEY가 없습니다. {names}에 Claude 모델을 설정했다면 "
                "ANTHROPIC_API_KEY를 넣거나 해당 변수를 OpenAI 모델로 바꿔 주세요."
            )
        return self

    @model_validator(mode="after")
    def gemini_engine_needs_gemini_key(self) -> "Settings":
        """FR-36: stop at startup on an unknown VTON_ENGINE or VTON_ENGINE=gemini without GEMINI_API_KEY."""
        self.vton_engine = self.vton_engine.lower()
        if self.vton_engine not in VTON_ENGINES:
            raise ValueError(
                f"환경 변수 VTON_ENGINE 값 '{self.vton_engine}'을(를) 알 수 없습니다. "
                f"{' 또는 '.join(VTON_ENGINES)} 중 하나로 넣거나 비워 두세요 (기본 {VTON_ENGINE_IDM})."
            )
        if self.vton_engine == VTON_ENGINE_GEMINI and not (self.gemini_api_key or "").strip():
            raise ValueError(
                "환경 변수 GEMINI_API_KEY가 없습니다. VTON_ENGINE=gemini이면 GEMINI_API_KEY를 넣거나 "
                "VTON_ENGINE을 비워 IDM-VTON을 쓰세요."
            )
        return self

    def claude_model_env_names(self) -> list[str]:
        """AI_MODEL_* variables whose model goes to Anthropic."""
        return [env for field, env in MODEL_ENV_NAMES.items() if is_claude_model(getattr(self, field))]


def is_claude_model(model: str) -> bool:
    """FR-35: model names starting with 'claude-' go to Anthropic; everything else goes to OpenAI."""
    return model.startswith(CLAUDE_MODEL_PREFIX)


settings = Settings()
