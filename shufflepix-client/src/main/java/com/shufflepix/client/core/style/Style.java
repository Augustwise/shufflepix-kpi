package com.shufflepix.client.core.style;

import java.util.Objects;

public record Style(
        Color strokeColor,
        Color fillColor,
        double lineWidth,
        String fontFamily,
        double fontSize
) {
    public Style {
        Objects.requireNonNull(strokeColor, "strokeColor");
        Objects.requireNonNull(fontFamily, "fontFamily");
    }

    public boolean isFilled() {
        return fillColor != null;
    }
}
