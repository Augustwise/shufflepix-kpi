package com.shufflepix.common.image;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * An effect shared by the editor and the thumbnail renderer. Implementations are stateless
 * and registered as providers in META-INF/services/com.shufflepix.common.image.PixelEffect.
 */
public interface PixelEffect {
    String code();

    String name();

    default int order() {
        return 1000;
    }

    default List<IntegerParameter> editableParameters() {
        return List.of();
    }

    default Map<String, Object> defaultParameters() {
        List<IntegerParameter> parameters = editableParameters();
        if (parameters.isEmpty()) {
            return Map.of();
        }
        return parameters.stream().collect(Collectors.toUnmodifiableMap(
                IntegerParameter::key, IntegerParameter::defaultValue));
    }

    default Map<String, Object> parametersWithDefaults(Map<String, Object> parameters) {
        Map<String, Object> defaults = defaultParameters();
        if (parameters == null || parameters.isEmpty()) {
            return defaults;
        }
        if (defaults.isEmpty()) {
            return parameters;
        }
        Map<String, Object> resolved = new HashMap<>(defaults);
        resolved.putAll(parameters);
        return resolved;
    }

    /** Canonical parameters stored by the editor with an effect instance. */
    default Map<String, Object> parametersForEditor(Map<String, Object> parameters) {
        validateParameters(parameters);
        return Map.copyOf(parametersWithDefaults(parameters));
    }

    /** Validates request parameters before the server persists them. */
    default void validateParameters(Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return;
        }
        for (IntegerParameter parameter : editableParameters()) {
            if (!parameters.containsKey(parameter.key())) {
                continue;
            }
            Object raw = parameters.get(parameter.key());
            if (!(raw instanceof Number number) || number.doubleValue() != number.intValue()
                    || number.intValue() < parameter.min() || number.intValue() > parameter.max()) {
                throw new IllegalArgumentException("Параметр «" + parameter.key()
                        + "» має бути цілим числом від " + parameter.min() + " до " + parameter.max());
            }
        }
    }

    default String displayName(Map<String, Object> parameters) {
        return name();
    }

    /** Applies the effect in-place to straight (non-premultiplied) ARGB pixels. */
    void apply(int[] argb, int width, int height, Map<String, Object> parameters);

    record IntegerParameter(String key, String labelFormat, int min, int max,
                            int defaultValue, boolean scaleForPreview) {
    }
}
