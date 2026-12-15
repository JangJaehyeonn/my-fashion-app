package com.fashionapp.domain.event;

/** FR-14 core user actions stored in {@code events.type} (plain string column, no DB check constraint). */
public enum EventType {
    SIGNUP,
    CLOTHES_ADDED,
    OUTFIT_RECOMMENDED,
    WEAR_LOGGED,
    PURCHASE_CHECKED,
    PURCHASE_DECIDED,
    VTON_USED,
    APP_OPENED,
    // FR-32 sample closet created / removed (props: piece and wear counts only)
    SAMPLE_CLOSET_ADDED,
    SAMPLE_CLOSET_REMOVED,
    // FR-33 the app opened the share sheet for a purchase check result card (props: verdict, plus only)
    RESULT_SHARED,
    // FR-43 the app made an outfit share card (props: kind, ratio, recordedDays only)
    SHARE_CARD_CREATED,
    // FR-46 avatar candidates made (props: count only) / avatar chosen (no props) — never height, weight or build
    AVATAR_CANDIDATES_CREATED,
    AVATAR_SELECTED,
    // FR-51 a sentence was turned into wearing options (props: matched only) — never the sentence
    STYLE_INTENT_USED
}
