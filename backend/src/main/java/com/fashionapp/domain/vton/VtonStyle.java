package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * FR-50: the chosen wearing options of an outfit fitting (styleOptions form field, comma-joined option names). Only
 * the six {@link VtonStyleOption} names are accepted — never a free sentence. Kept as an {@link EnumSet} so the same
 * options in any order give the same wire value, reuse key part and instruction.
 */
public final class VtonStyle {

    public static final VtonStyle NONE = new VtonStyle(EnumSet.noneOf(VtonStyleOption.class));

    private final EnumSet<VtonStyleOption> options;

    private VtonStyle(EnumSet<VtonStyleOption> options) {
        this.options = options;
    }

    /**
     * @return {@link #NONE} for a missing or blank value; 400 VTON_OUTFIT_INVALID for an unknown name or both options
     * of one group (e.g. TOP_TUCKED_IN with TOP_UNTUCKED)
     */
    public static VtonStyle parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return NONE;
        }
        EnumSet<VtonStyleOption> parsed = EnumSet.noneOf(VtonStyleOption.class);
        for (String token : raw.split(",")) {
            String name = token.trim();
            if (!name.isEmpty()) {
                parsed.add(optionOf(name));
            }
        }
        long groups = parsed.stream().map(VtonStyleOption::group).distinct().count();
        if (groups != parsed.size()) {
            throw invalid();
        }
        return new VtonStyle(parsed);
    }

    public static VtonStyle of(VtonStyleOption... options) {
        EnumSet<VtonStyleOption> set = EnumSet.noneOf(VtonStyleOption.class);
        set.addAll(Arrays.asList(options));
        return parse(wireValueOf(set));
    }

    private static VtonStyleOption optionOf(String name) {
        try {
            return VtonStyleOption.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    /** 400 VTON_OUTFIT_INVALID when an option's group does not fit the outfit's kinds of pieces. */
    public void checkFits(Set<ClothesCategory> kinds) {
        if (options.stream().anyMatch(option -> !option.group().fits(kinds))) {
            throw invalid();
        }
    }

    public boolean isEmpty() {
        return options.isEmpty();
    }

    public int size() {
        return options.size();
    }

    public List<VtonStyleOption> options() {
        return List.copyOf(options);
    }

    /** "TOP_TUCKED_IN,SLEEVES_ROLLED" in canonical order — what the AI server receives and the reuse key holds. */
    public String wireValue() {
        return wireValueOf(options);
    }

    /** The fixed instructions of the chosen options in canonical order, joined by spaces ("" when none). */
    public String instructions() {
        return options.stream().map(VtonStyleOption::instruction).collect(Collectors.joining(" "));
    }

    private static String wireValueOf(Set<VtonStyleOption> options) {
        return options.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    private static CustomException invalid() {
        return new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
    }
}
