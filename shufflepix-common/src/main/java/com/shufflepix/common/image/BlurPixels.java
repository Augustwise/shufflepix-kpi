package com.shufflepix.common.image;

import com.shufflepix.common.api.Limits;

import java.util.List;
import java.util.Map;

public final class BlurPixels implements PixelEffect {
    public static final String CODE = "BLUR";
    public static final String PARAM_RADIUS = "radius";
    public static final int DEFAULT_RADIUS = 5;
    private static final List<IntegerParameter> PARAMETERS =
            List.of(new IntegerParameter(PARAM_RADIUS, "Радіус: %d пікселів", 1, 50, DEFAULT_RADIUS, true));

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String name() {
        return "Розмиття";
    }

    @Override
    public int order() {
        return 50;
    }

    @Override
    public List<IntegerParameter> editableParameters() {
        return PARAMETERS;
    }

    @Override
    public Map<String, Object> parametersForEditor(Map<String, Object> parameters) {
        Object raw = parameters == null ? DEFAULT_RADIUS : parameters.getOrDefault(PARAM_RADIUS, DEFAULT_RADIUS);
        if (!(raw instanceof Number radius)) {
            throw new IllegalArgumentException("Некоректний радіус розмиття: " + raw);
        }
        if (radius.intValue() < 1) {
            throw new IllegalArgumentException("Радіус розмиття має бути додатним");
        }
        return Map.of(PARAM_RADIUS, radius.intValue());
    }

    @Override
    public void validateParameters(Map<String, Object> parameters) {
        if (parameters == null || !parameters.containsKey(PARAM_RADIUS)) {
            return;
        }
        if (!(parameters.get(PARAM_RADIUS) instanceof Number radius)) {
            throw new IllegalArgumentException("Радіус розмиття має бути додатним цілим числом");
        }
        double value = radius.doubleValue();
        if (!Double.isFinite(value) || value != Math.floor(value) || value < 1 || value > Limits.MAX_CANVAS_SIZE) {
            throw new IllegalArgumentException("Радіус розмиття має бути цілим числом від 1 до " + Limits.MAX_CANVAS_SIZE);
        }
    }

    @Override
    public String displayName(Map<String, Object> parameters) {
        return name() + " (радіус " + radius(parameters) + ")";
    }

    @Override
    public void apply(int[] argb, int width, int height, Map<String, Object> parameters) {
        PixelEffects.blurArgb(argb, width, height, radius(parameters));
    }

    static int radius(Map<String, Object> parameters) {
        Object raw = parameters == null ? null : parameters.get(PARAM_RADIUS);
        return raw instanceof Number radius ? Math.max(1, radius.intValue()) : DEFAULT_RADIUS;
    }
}
