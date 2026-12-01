package com.shufflepix.common.image;

import java.util.Map;

public final class NegativePixels extends PointEffect {
    public static final String CODE = "NEGATIVE";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String name() {
        return "Негатив";
    }

    @Override
    public int order() {
        return 30;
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
        return a | ((255 - r) << 16) | ((255 - g) << 8) | (255 - b);
    }
}
