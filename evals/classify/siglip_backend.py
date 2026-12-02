"""FR-34 local backend: Marqo-FashionSigLIP (Apache-2.0) on CPU, zero-shot category + rule-based color.

Imported only with `--live --backend fashion-siglip`. Needs evals/classify/requirements-siglip.txt
(open_clip, CPU torch, Pillow); these are not part of the AI server image.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any

from classify_eval import CATEGORIES, EvalError, Predictor, center_box, dominant_color, pick_category

MODEL_ID = "hf-hub:Marqo/marqo-fashionSigLIP"
MODEL_LABEL = "Marqo/marqo-fashionSigLIP (CPU, 제로샷)"
COLOR_SAMPLE_SIZE = (48, 48)  # center region is shrunk to this many pixels before voting
WHITE = (255, 255, 255, 255)

# Same grouping as the AI server classify prompt (a dress counts as TOP there).
CATEGORY_PROMPTS: dict[str, tuple[str, ...]] = {
    "TOP": ("a t-shirt", "a shirt", "a knit sweater", "a sweatshirt", "a hoodie", "a blouse", "a dress"),
    "BOTTOM": ("pants", "jeans", "slacks", "shorts", "a skirt"),
    "OUTER": ("a jacket", "a coat", "a padded jacket", "a cardigan", "a blazer"),
    "SHOES": ("sneakers", "dress shoes", "loafers", "boots", "sandals"),
    "ETC": ("a bag", "a hat", "an accessory"),
}
INSTALL_HINT = "pip install -r evals/classify/requirements-siglip.txt"


def prompt_list() -> list[tuple[str, str]]:
    return [(category, f"a photo of {text}") for category in CATEGORIES for text in CATEGORY_PROMPTS[category]]


def load_predictor() -> Predictor:
    try:
        import open_clip  # type: ignore[import-not-found]
        import torch  # type: ignore[import-not-found]
        from PIL import Image  # type: ignore[import-not-found]
    except ImportError as e:
        raise EvalError(f"fashion-siglip 의존성이 없습니다. 먼저 설치하세요: {INSTALL_HINT}") from e

    model, _, preprocess = open_clip.create_model_and_transforms(MODEL_ID, device="cpu")
    tokenizer = open_clip.get_tokenizer(MODEL_ID)
    model.eval()
    prompts = prompt_list()
    with torch.no_grad():
        text_features = model.encode_text(tokenizer([text for _, text in prompts]), normalize=True)

    def predict(path: Path) -> dict[str, str]:
        with Image.open(path) as opened:
            rgba = opened.convert("RGBA")
        # Removed backgrounds become white for the model instead of black.
        flat = Image.alpha_composite(Image.new("RGBA", rgba.size, WHITE), rgba).convert("RGB")
        with torch.no_grad():
            image_features = model.encode_image(preprocess(flat).unsqueeze(0), normalize=True)
        similarities: list[Any] = (image_features @ text_features.T)[0].tolist()
        category = pick_category((cat, float(s)) for (cat, _), s in zip(prompts, similarities))
        center = rgba.crop(center_box(*rgba.size)).resize(COLOR_SAMPLE_SIZE, Image.Resampling.NEAREST)
        return {"category": category, "color": dominant_color(center.getdata())}

    return predict
