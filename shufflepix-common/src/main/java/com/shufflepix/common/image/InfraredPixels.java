package com.shufflepix.common.image;

import java.util.Map;

public final class InfraredPixels extends PointEffect {
    public static final String CODE = "INFRARED";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String name() {
        return "Інфрачервоний";
    }

    @Override
    public int order() {
        return 20;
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
        int ir = PixelEffects.clamp((int) Math.round(0.50 * r + 1.40 * g - 0.90 * b));
        return a | (ir << 16) | (ir << 8) | ir;
    }
}
