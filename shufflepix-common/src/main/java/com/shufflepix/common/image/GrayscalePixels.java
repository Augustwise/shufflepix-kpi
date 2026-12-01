package com.shufflepix.common.image;

import java.util.Map;

public final class GrayscalePixels extends PointEffect {
    public static final String CODE = "GRAYSCALE";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String name() {
        return "Чорно-білий";
    }

    @Override
    public int order() {
        return 10;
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
        int gray = (77 * r + 150 * g + 29 * b + 128) >>> 8;
        return a | (gray << 16) | (gray << 8) | gray;
    }
}
