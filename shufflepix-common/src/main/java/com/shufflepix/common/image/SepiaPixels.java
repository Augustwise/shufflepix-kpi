package com.shufflepix.common.image;

import java.util.Map;

public final class SepiaPixels extends PointEffect {
    public static final String CODE = "SEPIA";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String name() {
        return "Сепія";
    }

    @Override
    public int order() {
        return 40;
    }

    @Override
    public Map<String, Object> parametersForEditor(Map<String, Object> parameters) {
        return Map.of();
    }

    @Override
    protected int transform(int argb, Map<String, Object> parameters) {
        return transform(argb);
    }

    static int transform(int argb) {
        int a = argb & 0xFF000000;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        int nr = PixelEffects.clamp((int) Math.round(0.393 * r + 0.769 * g + 0.189 * b));
        int ng = PixelEffects.clamp((int) Math.round(0.349 * r + 0.686 * g + 0.168 * b));
        int nb = PixelEffects.clamp((int) Math.round(0.272 * r + 0.534 * g + 0.131 * b));
        return a | (nr << 16) | (ng << 8) | nb;
    }
}
