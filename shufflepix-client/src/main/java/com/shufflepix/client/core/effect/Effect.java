package com.shufflepix.client.core.effect;

import com.shufflepix.client.core.image.LayerImage;
import com.shufflepix.common.image.PixelEffect;
import com.shufflepix.common.image.PixelEffects;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import java.util.Map;
import java.util.function.IntUnaryOperator;

public abstract class Effect implements LayerImage {
    protected final LayerImage source;
    private Image cachedInput;
    private Image cachedOutput;

    protected Effect(LayerImage source) {
        this.source = source;
    }

    public static Effect create(String code, LayerImage source, Map<String, Object> parameters) {
        PixelEffect effect = PixelEffects.find(code)
                .orElseThrow(() -> new IllegalArgumentException("Невідомий ефект: " + code));
        return new RegisteredEffect(source, effect, effect.parametersForEditor(parameters));
    }

    public abstract String getCode();

    public abstract String getDisplayName();

    public Map<String, Object> getParameters() {
        return Map.of();
    }

    public abstract Effect wrap(LayerImage newSource);

    protected abstract Image apply(Image input);

    @Override
    public Image getImage() {
        Image input = source.getImage();
        if (cachedOutput == null || cachedInput != input) {
            cachedOutput = apply(input);
            cachedInput = input;
        }
        return cachedOutput;
    }

    @Override
    public int getWidth() {
        return source.getWidth();
    }

    @Override
    public int getHeight() {
        return source.getHeight();
    }

    protected static WritableImage transformPixels(Image input, IntUnaryOperator transform) {
        int width = (int) input.getWidth();
        int height = (int) input.getHeight();
        WritableImage result = new WritableImage(width, height);
        if (width <= 0 || height <= 0) {
            return result;
        }
        int[] pixels = new int[width * height];
        input.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        for (int i = 0; i < pixels.length; i++) {
            int argb = pixels[i];
            if ((argb >>> 24) == 0) {
                continue;
            }
            pixels[i] = transform.applyAsInt(argb);
        }
        result.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        return result;
    }

    private static final class RegisteredEffect extends Effect {
        private final PixelEffect effect;
        private final Map<String, Object> parameters;

        private RegisteredEffect(LayerImage source, PixelEffect effect, Map<String, Object> parameters) {
            super(source);
            this.effect = effect;
            this.parameters = parameters;
        }

        @Override
        public String getCode() {
            return effect.code();
        }

        @Override
        public String getDisplayName() {
            return effect.displayName(parameters);
        }

        @Override
        public Map<String, Object> getParameters() {
            return parameters;
        }

        @Override
        public Effect wrap(LayerImage newSource) {
            return new RegisteredEffect(newSource, effect, parameters);
        }

        @Override
        protected Image apply(Image input) {
            int width = (int) input.getWidth();
            int height = (int) input.getHeight();
            int[] pixels = new int[width * height];
            var format = PixelFormat.getIntArgbInstance();
            input.getPixelReader().getPixels(0, 0, width, height, format, pixels, 0, width);
            effect.apply(pixels, width, height, parameters);
            WritableImage result = new WritableImage(width, height);
            result.getPixelWriter().setPixels(0, 0, width, height, format, pixels, 0, width);
            return result;
        }
    }
}
