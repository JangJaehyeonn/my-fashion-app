package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.ClothesCategory;

import java.util.Set;

/**
 * FR-50: how an outfit is worn. Each option belongs to one group (at most one option per group) and maps to a fixed
 * English instruction. The AI server keeps the same table (ai-server/app/services/vton_style.py) and receives only the
 * option names, so no user sentence ever reaches the image model. Declaration order is the canonical order used for
 * the wire value, the reuse key and the assembled instruction.
 */
public enum VtonStyleOption {

    TOP_TUCKED_IN(Group.TOP, "Tuck the top into the waistband of the bottom so the waistline is clearly visible."),
    TOP_UNTUCKED(Group.TOP, "Wear the top untucked, hanging loose over the waistband of the bottom."),
    SLEEVES_ROLLED(Group.SLEEVES, "Roll the sleeves up to just below the elbows so the forearms are visible."),
    SLEEVES_LONG(Group.SLEEVES, "Wear the sleeves fully down to the wrists, not rolled up."),
    PANTS_CUFFED(Group.PANTS, "Cuff the hems of the bottom with one or two visible folds above the ankles."),
    PANTS_LONG(Group.PANTS, "Leave the hems of the bottom unfolded at their full length.");

    /** Option groups; each has its own condition on the outfit's kinds of pieces. */
    public enum Group {
        // a top tucked into or out of a bottom needs both
        TOP,
        // sleeves come from a top or an outer
        SLEEVES,
        // hems of a bottom
        PANTS;

        public boolean fits(Set<ClothesCategory> kinds) {
            return switch (this) {
                case TOP -> kinds.contains(ClothesCategory.TOP) && kinds.contains(ClothesCategory.BOTTOM);
                case SLEEVES -> kinds.contains(ClothesCategory.TOP) || kinds.contains(ClothesCategory.OUTER);
                case PANTS -> kinds.contains(ClothesCategory.BOTTOM);
            };
        }
    }

    private final Group group;
    private final String instruction;

    VtonStyleOption(Group group, String instruction) {
        this.group = group;
        this.instruction = instruction;
    }

    public Group group() {
        return group;
    }

    public String instruction() {
        return instruction;
    }
}
