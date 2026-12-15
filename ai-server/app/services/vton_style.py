"""FR-50: wearing options of an outfit fitting → fixed English instructions.

The backend sends only option names (styleOptions, comma-joined). The same table lives in the backend
(VtonStyleOption.java) for validation and the reuse key; here it turns names into the prompt text, so no user
sentence ever reaches the image model.
"""

# Canonical order (top, sleeves, pants) — the assembled text is the same for any order of the same options.
STYLE_INSTRUCTIONS: dict[str, str] = {
    "TOP_TUCKED_IN": "Tuck the top into the waistband of the bottom so the waistline is clearly visible.",
    "TOP_UNTUCKED": "Wear the top untucked, hanging loose over the waistband of the bottom.",
    "SLEEVES_ROLLED": "Roll the sleeves up to just below the elbows so the forearms are visible.",
    "SLEEVES_LONG": "Wear the sleeves fully down to the wrists, not rolled up.",
    "PANTS_CUFFED": "Cuff the hems of the bottom with one or two visible folds above the ankles.",
    "PANTS_LONG": "Leave the hems of the bottom unfolded at their full length.",
}

# Options of one group exclude each other.
STYLE_GROUPS: dict[str, str] = {
    "TOP_TUCKED_IN": "TOP",
    "TOP_UNTUCKED": "TOP",
    "SLEEVES_ROLLED": "SLEEVES",
    "SLEEVES_LONG": "SLEEVES",
    "PANTS_CUFFED": "PANTS",
    "PANTS_LONG": "PANTS",
}

STYLE_PREFIX = "Wear the outfit this way:"


class StyleOptionsError(ValueError):
    """An unknown option name or both options of one group."""


def parse_style_options(raw: str) -> list[str]:
    """Comma-joined names → distinct names in canonical order. Blank → []."""
    names = {token.strip() for token in (raw or "").split(",") if token.strip()}
    unknown = names - STYLE_INSTRUCTIONS.keys()
    if unknown:
        raise StyleOptionsError("styleOptions에 허용되지 않는 값이 있습니다.")
    groups = [STYLE_GROUPS[name] for name in names]
    if len(set(groups)) != len(groups):
        raise StyleOptionsError("styleOptions에서 같은 묶음의 옵션은 하나만 고를 수 있습니다.")
    return [name for name in STYLE_INSTRUCTIONS if name in names]


def style_instructions(options: list[str]) -> str:
    """Fixed instructions of [options] in canonical order; "" when none."""
    chosen = [STYLE_INSTRUCTIONS[name] for name in STYLE_INSTRUCTIONS if name in options]
    if not chosen:
        return ""
    return " ".join([STYLE_PREFIX, *chosen])
