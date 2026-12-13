import json
import math
import re

from app.core.config import settings
from app.schemas.outfit import (
    ClosetOutfitSuggestion,
    ClosetRecommendRequest,
    ClosetRecommendResponse,
    SituationRecommendRequest,
    SituationRecommendResponse,
    SituationOutfitSuggestion,
    ShoppingSuggestion,
)
from app.services.llm import complete
from app.services.llm import openai_client as client  # noqa: F401  (shared client; embedding_service imports it)

_BODY_TYPE_LABELS = {
    "SLIM": "슬림",
    "NORMAL": "보통",
    "MUSCULAR": "근육질",
    "CHUBBY": "통통",
}

_STYLE_LABELS = {
    "CASUAL": "캐주얼",
    "FORMAL": "포멀",
    "SPORTY": "스포티",
    "STREET": "스트릿",
    "VINTAGE": "빈티지",
    "MINIMAL": "미니멀",
}

_SITUATION_PROMPT_TEMPLATE = """당신은 개인 패션 스타일리스트입니다.
사용자의 체형/취향 정보와 오늘 날씨, 상황을 바탕으로 옷장 없이도 바로 참고할 수 있는
구체적인 코디 조합을 2~3가지 추천해주세요.

현재 날씨:
- 기온: {temperature}°C
- 날씨 상태: {condition}

상황: {situation}

사용자 체형/취향 정보:
- 키: {height}
- 몸무게: {weight}
- 체형: {body_type}
- 선호 스타일: {preferred_style}

다음 JSON 형식으로만 응답해주세요. 다른 텍스트 없이 JSON만 출력하세요:
{{
  "outfits": [
    {{
      "description": "구체적인 아이템 조합 (예: 네이비 슬림핏 셔츠 + 베이지 치노 팬츠 + 로퍼)",
      "reason": "추천 이유 (2~3문장, 한국어)",
      "style_tag": "캐주얼|포멀|스포티|스트릿|빈티지|미니멀 중 하나",
      "shopping_suggestions": [
        {{
          "item": "구체적인 아이템명 (예: 네이비 슬림핏 셔츠)",
          "site": "무신사|지그재그|에이블리|W컨셉 중 그 아이템에 가장 어울리는 한 곳",
          "search_keyword": "그 쇼핑몰 앱/사이트에서 바로 검색하면 좋은 키워드"
        }}
      ]
    }}
  ]
}}

규칙:
- 날씨와 상황에 맞는 아이템으로 구성하세요 (더운 날 두꺼운 아우터 제외, 추운 날 민소매 제외)
- 체형/선호 스타일 정보가 있으면 반영하고, 없으면 무난한 조합으로 추천하세요
- 상의+하의, 또는 아우터를 포함한 구체적인 아이템 조합으로 description을 작성하세요
- shopping_suggestions는 실제 상품 검색 결과가 아니라 사용자가 직접 쇼핑몰에서 검색해볼 수 있도록 돕는 제안이므로, description에 포함된 아이템 중 2~3개만 골라 site와 search_keyword를 구체적으로 제시하세요
- 특별한 이유가 없다면 무신사와 지그재그를 우선적으로 추천하세요"""


def style_text(profile) -> str:
    """프롬프트에 넣을 선호 스타일 문구. 여러 개면 모두 나열하고 골고루 반영하도록 안내한다."""
    if not profile:
        return "정보 없음"
    keys = list(profile.preferred_styles or [])
    if not keys and profile.preferred_style:  # 옛 Spring 요청(단일 값) 호환
        keys = [profile.preferred_style]
    labels = [_STYLE_LABELS[k] for k in keys if k in _STYLE_LABELS]
    if not labels:
        return "정보 없음"
    if len(labels) == 1:
        return labels[0]
    return f"{', '.join(labels)} (여러 스타일을 모두 반영해, 한 가지에 치우치지 않고 골고루 섞어서 추천)"


def display_temperature(value: float) -> int:
    """Whole-degree temperature as the app's weather card shows it (half rounds up, like Kotlin roundToInt)."""
    return math.floor(value + 0.5)


def _parse_json(content: str) -> dict:
    content = content.strip()
    content = re.sub(r"```(?:json)?\n?", "", content).strip()
    return json.loads(content)


async def recommend_outfit_by_situation(request: SituationRecommendRequest) -> SituationRecommendResponse:
    profile = request.body_profile

    prompt = _SITUATION_PROMPT_TEMPLATE.format(
        temperature=display_temperature(request.weather.temperature),
        condition=request.weather.condition,
        situation=request.situation,
        height=f"{profile.height}cm" if profile and profile.height else "정보 없음",
        weight=f"{profile.weight}kg" if profile and profile.weight else "정보 없음",
        body_type=_BODY_TYPE_LABELS.get(profile.body_type, "정보 없음") if profile and profile.body_type else "정보 없음",
        preferred_style=style_text(profile),
    )

    # FR-34: the closet-less outfit suggestion shares the outfit-selection model (AI_MODEL_SELECT)
    content = await complete(settings.ai_model_select, prompt, max_tokens=1000, temperature=0.7)

    data = _parse_json(content)
    outfits = [
        SituationOutfitSuggestion(
            description=item["description"],
            reason=item["reason"],
            style_tag=item["style_tag"],
            shopping_suggestions=[
                ShoppingSuggestion(
                    item=s["item"],
                    site=s["site"],
                    search_keyword=s["search_keyword"],
                )
                for s in item.get("shopping_suggestions", [])
            ],
        )
        for item in data["outfits"]
    ]

    return SituationRecommendResponse(outfits=outfits)


_CATEGORY_LABELS = {"TOP": "상의", "BOTTOM": "하의", "OUTER": "아우터", "SHOES": "신발", "ETC": "기타"}

_CLOSET_PROMPT_TEMPLATE = """당신은 개인 패션 스타일리스트입니다.
아래는 사용자가 실제로 가지고 있는 옷 목록입니다. 이 목록에 있는 옷만 사용해서
오늘 날씨와 상황에 맞는 코디 조합을 최대 3가지 추천해주세요.

현재 날씨:
- 기온: {temperature}°C
- 날씨 상태: {condition}

상황: {situation}

사용자 체형/취향 정보:
- 키: {height}
- 몸무게: {weight}
- 체형: {body_type}
- 선호 스타일: {preferred_style}

보유 옷 목록 (코드 | 카테고리 | 색상 | 이름):
{closet}
{candidates}
다음 JSON 형식으로만 응답해주세요. 다른 텍스트 없이 JSON만 출력하세요:
{{
  "outfits": [
    {{
      "items": ["C1", "C4", "C7"],
      "reason": "추천 이유 (2~3문장, 한국어. 색 조합과 날씨/상황 적합성을 근거로)",
      "style_tag": "캐주얼|포멀|스포티|스트릿|빈티지|미니멀 중 하나"
    }}
  ]
}}

규칙:
- items에는 반드시 위 목록의 코드만 쓰세요. 목록에 없는 옷을 지어내지 마세요
- 한 조합에는 가능하면 상의 1개 + 하의 1개를 넣고, 신발이 있으면 신발 1개를 추가하세요
- 날씨가 쌀쌀하면(대략 17°C 이하) 아우터가 있을 때 아우터를 추가하세요
- 같은 카테고리의 옷을 한 조합에 두 개 넣지 마세요
- 조합끼리 최대한 겹치지 않게 구성하되, 옷이 적으면 일부 겹쳐도 됩니다
- 만들 수 있는 조합이 적으면 1~2개만 추천해도 됩니다"""


# FR-28: why the backend rules narrowed the candidates (the rules decide; the model only picks and writes)
_RULE_REASONS = {
    "TEMP_RANGE": "일교차가 커서, 외투를 벗어도 어울리고 상의가 낮 기온에 맞는 조합만 후보로 골랐습니다",
    "RAIN": "비 소식이 있어 젖기 쉬운 스웨이드 소재와 흰색 신발은 후보에서 뺐습니다",
}


def _candidate_section(request: ClosetRecommendRequest, id_to_code: dict[str, str]) -> str:
    """Prompt block listing the rule-made combos as codes, plus the reasons. Empty when there are no candidates."""
    if not request.candidates:
        return ""
    lines = [
        "- " + " + ".join(id_to_code[i] for i in candidate.clothes_ids)
        for candidate in request.candidates
        if candidate.clothes_ids and all(i in id_to_code for i in candidate.clothes_ids)
    ]
    if not lines:
        return ""
    reasons = [f"- {_RULE_REASONS[r]}" for r in request.applied_rules or [] if r in _RULE_REASONS]
    block = "\n후보 조합 (반드시 이 중에서만 고르고, 고른 조합의 코드를 그대로 items에 쓰세요):\n" + "\n".join(lines) + "\n"
    if reasons:
        block += "\n후보를 고른 이유 (추천 이유에 자연스럽게 반영하세요):\n" + "\n".join(reasons) + "\n"
    return block


def _allowed_sets(request: ClosetRecommendRequest) -> list[frozenset[str]]:
    return [frozenset(c.clothes_ids) for c in request.candidates or [] if c.clothes_ids]


async def recommend_outfit_by_closet(request: ClosetRecommendRequest) -> ClosetRecommendResponse:
    profile = request.body_profile

    # UUID를 그대로 넣으면 모델이 옮겨 적다 틀리기 쉬워서 짧은 코드(C1, C2…)로 치환 후 되돌림
    code_to_id = {f"C{i + 1}": item.id for i, item in enumerate(request.clothes)}
    closet_lines = "\n".join(
        f"- C{i + 1} | {_CATEGORY_LABELS.get(item.category, item.category)} | {item.color or '-'} | {item.name or '-'}"
        for i, item in enumerate(request.clothes)
    )

    prompt = _CLOSET_PROMPT_TEMPLATE.format(
        temperature=display_temperature(request.weather.temperature),
        condition=request.weather.condition,
        situation=request.situation,
        height=f"{profile.height}cm" if profile and profile.height else "정보 없음",
        weight=f"{profile.weight}kg" if profile and profile.weight else "정보 없음",
        body_type=_BODY_TYPE_LABELS.get(profile.body_type, "정보 없음") if profile and profile.body_type else "정보 없음",
        preferred_style=style_text(profile),
        closet=closet_lines,
        candidates=_candidate_section(request, {v: k for k, v in code_to_id.items()}),
    )

    content = await complete(settings.ai_model_select, prompt, max_tokens=800, temperature=0.7)

    data = _parse_json(content)
    allowed = _allowed_sets(request)
    outfits = []
    for outfit in data.get("outfits", []):
        # 목록에 없는 코드(환각)는 버리고, 중복 제거
        ids = list(dict.fromkeys(code_to_id[c] for c in outfit.get("items", []) if c in code_to_id))
        if not ids:
            continue
        # FR-28: with rule candidates, an outfit outside them is dropped (the backend falls back to rule picks)
        if allowed and frozenset(ids) not in allowed:
            continue
        outfits.append(
            ClosetOutfitSuggestion(
                clothes_ids=ids,
                reason=outfit.get("reason", ""),
                style_tag=outfit.get("style_tag", ""),
            )
        )

    return ClosetRecommendResponse(outfits=outfits)
