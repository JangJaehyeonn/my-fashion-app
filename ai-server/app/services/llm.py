"""FR-35: one text-generation call for every AI task, whatever the provider.

Task code (classify, outfit select, reason sentences, diagnosis) passes prompts and an optional image and gets the
response text back. A model name starting with 'claude-' goes to the Anthropic Messages API; anything else goes to
OpenAI as before. Provider errors propagate unchanged, so an Anthropic failure ends the request the same way an
OpenAI failure does and the backend falls back to its rule-based behaviour.
"""

from __future__ import annotations

import base64
from typing import Any, Literal

from openai import AsyncOpenAI

from app.core.config import is_claude_model, settings

ImageDetail = Literal["low", "high", "auto"]

# Shared OpenAI client (chat tasks and /ai/embed). Services re-export it as `client`.
openai_client = AsyncOpenAI(api_key=settings.openai_api_key)

_anthropic_client: Any = None

# Current Claude models think by default (adaptive) and thinking tokens count toward max_tokens, so a short task
# can spend its whole budget thinking and return no text. These tasks need no reasoning, so thinking is turned off:
# Haiku accepts "disabled", Sonnet only "between_tools" (no up-front thinking). Other Claude models keep adaptive
# thinking but get extra output room so the answer still fits.
_THINKING_OFF: dict[str, dict[str, str]] = {"haiku": {"type": "disabled"}, "sonnet": {"type": "between_tools"}}
THINKING_HEADROOM_TOKENS = 4096


def anthropic_thinking(model: str, max_tokens: int) -> tuple[dict[str, str] | None, int]:
    """Returns (thinking setting or None for the model default, max_tokens to send)."""
    for family, setting in _THINKING_OFF.items():
        if family in model:
            return setting, max_tokens
    return None, max_tokens + THINKING_HEADROOM_TOKENS


def anthropic_client() -> Any:
    """Created on first use only, so the SDK client never exists when no claude- model is configured."""
    global _anthropic_client
    if _anthropic_client is None:
        from anthropic import AsyncAnthropic

        _anthropic_client = AsyncAnthropic(api_key=settings.anthropic_api_key)
    return _anthropic_client


async def complete(
    model: str,
    user: str,
    *,
    system: str | None = None,
    image: bytes | None = None,
    image_mime: str = "image/jpeg",
    max_tokens: int,
    temperature: float | None = None,
    json_mode: bool = False,
    image_detail: ImageDetail | None = None,
) -> str:
    """Returns the model's text. Raises ValueError when the model returned no text."""
    if is_claude_model(model):
        return await _complete_anthropic(model, user, system, image, image_mime, max_tokens)
    return await _complete_openai(
        model, user, system, image, image_mime, max_tokens, temperature, json_mode, image_detail
    )


async def _complete_openai(
    model: str,
    user: str,
    system: str | None,
    image: bytes | None,
    image_mime: str,
    max_tokens: int,
    temperature: float | None,
    json_mode: bool,
    image_detail: ImageDetail | None,
) -> str:
    content: str | list[dict[str, Any]] = user
    if image is not None:
        image_url: dict[str, Any] = {"url": f"data:{image_mime};base64,{_b64(image)}"}
        if image_detail is not None:
            image_url["detail"] = image_detail
        content = [{"type": "text", "text": user}, {"type": "image_url", "image_url": image_url}]
    messages: list[dict[str, Any]] = [{"role": "system", "content": system}] if system else []
    messages.append({"role": "user", "content": content})

    kwargs: dict[str, Any] = {"model": model, "messages": messages, "max_tokens": max_tokens}
    if temperature is not None:
        kwargs["temperature"] = temperature
    if json_mode:
        kwargs["response_format"] = {"type": "json_object"}

    response = await openai_client.chat.completions.create(**kwargs)
    choice = response.choices[0]
    if not choice.message.content:
        raise ValueError(f"OpenAI returned empty content (finish_reason={getattr(choice, 'finish_reason', None)})")
    return choice.message.content


async def _complete_anthropic(
    model: str, user: str, system: str | None, image: bytes | None, image_mime: str, max_tokens: int
) -> str:
    content: list[dict[str, Any]] = []
    if image is not None:
        content.append({"type": "image", "source": {"type": "base64", "media_type": image_mime, "data": _b64(image)}})
    content.append({"type": "text", "text": user})

    thinking, budget = anthropic_thinking(model, max_tokens)
    kwargs: dict[str, Any] = {
        "model": model,
        "max_tokens": budget,
        "messages": [{"role": "user", "content": content}],
    }
    if system:
        kwargs["system"] = system
    if thinking is not None:
        kwargs["extra_body"] = {"thinking": thinking}

    response = await anthropic_client().messages.create(**kwargs)
    text = "".join(block.text for block in response.content if getattr(block, "type", None) == "text")
    if not text.strip():
        raise ValueError(f"Anthropic returned empty content (stop_reason={response.stop_reason})")
    return text


def _b64(data: bytes) -> str:
    return base64.b64encode(data).decode("utf-8")
