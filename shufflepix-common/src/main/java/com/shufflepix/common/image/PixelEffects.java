package com.shufflepix.common.image;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

/** Registry and shared ARGB operations for the editor and server thumbnail renderer. */
public final class PixelEffects {
    public static final String CODE_GRAYSCALE = GrayscalePixels.CODE;
    public static final String CODE_INFRARED = InfraredPixels.CODE;
    public static final String CODE_NEGATIVE = NegativePixels.CODE;
    public static final String CODE_SEPIA = SepiaPixels.CODE;
    public static final String CODE_BLUR = BlurPixels.CODE;

    public static final String PARAM_RADIUS = BlurPixels.PARAM_RADIUS;
    public static final int DEFAULT_BLUR_RADIUS = BlurPixels.DEFAULT_RADIUS;
    private static final int BOX_PASSES = 3;

    private static final List<PixelEffect> EFFECTS = ServiceLoader.load(PixelEffect.class, PixelEffect.class.getClassLoader())
            .stream()
            .map(ServiceLoader.Provider::get)
            .sorted(Comparator.comparingInt(PixelEffect::order).thenComparing(PixelEffect::code))
            .toList();
    private static final Map<String, PixelEffect> BY_CODE = indexByCode();

    private PixelEffects() {
    }

    public static List<PixelEffect> registered() {
        return EFFECTS;
    }

    public static Optional<PixelEffect> find(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(BY_CODE.get(code));
    }

    private static Map<String, PixelEffect> indexByCode() {
        Map<String, PixelEffect> effects = new HashMap<>();
        for (PixelEffect effect : EFFECTS) {
            if (effects.putIfAbsent(effect.code(), effect) != null) {
                throw new IllegalStateException("Повторний код ефекту: " + effect.code());
            }
        }
        return Map.copyOf(effects);
    }

    public static int grayscalePixel(int argb) {
        return GrayscalePixels.transform(argb);
    }

    public static int infraredPixel(int argb) {
        return InfraredPixels.transform(argb);
    }

    public static int negativePixel(int argb) {
        return NegativePixels.transform(argb);
    }

    public static int sepiaPixel(int argb) {
        return SepiaPixels.transform(argb);
    }

    /**
     * Applies a registered effect in-place on straight (non-premultiplied) ARGB pixels.
     *
     * @return {@code true} if the effect code was recognized and applied, {@code false} otherwise
     */
    public static boolean apply(int[] argb, int width, int height, String effectCode, Map<String, Object> parameters) {
        if (argb == null || width <= 0 || height <= 0) {
            return false;
        }
        PixelEffect effect = find(effectCode).orElse(null);
        if (effect == null) {
            return false;
        }
        effect.apply(argb, width, height, effect.parametersWithDefaults(parameters));
        return true;
    }

    public static int extractBlurRadius(Map<String, Object> parameters) {
        return BlurPixels.radius(parameters);
    }

    /**
     * Applies 3-pass separable box blur in-place on straight ARGB pixels using premultiplied
     * alpha internally to avoid dark fringes around transparent regions.
     */
    public static void blurArgb(int[] argb, int width, int height, int radius) {
        if (width <= 0 || height <= 0 || radius < 1) {
            return;
        }
        int length = width * height;
        for (int i = 0; i < length; i++) {
            int p = argb[i];
            int a = (p >>> 24) & 0xFF;
            if (a == 0) {
                argb[i] = 0;
            } else if (a < 255) {
                int r = (((p >>> 16) & 0xFF) * a + 127) / 255;
                int g = (((p >>> 8) & 0xFF) * a + 127) / 255;
                int b = ((p & 0xFF) * a + 127) / 255;
                argb[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }

        int[] tmp = new int[length];
        blurPremultiplied(argb, tmp, width, height, radius);

        for (int i = 0; i < length; i++) {
            int p = argb[i];
            int a = (p >>> 24) & 0xFF;
            if (a == 0) {
                argb[i] = 0;
            } else if (a < 255) {
                int half = a / 2;
                int r = clamp((((p >>> 16) & 0xFF) * 255 + half) / a);
                int g = clamp((((p >>> 8) & 0xFF) * 255 + half) / a);
                int b = clamp(((p & 0xFF) * 255 + half) / a);
                argb[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
    }

    /**
     * Applies 3-pass separable box blur in-place on premultiplied ARGB pixels.
     */
    public static void blurPremultiplied(int[] src, int[] tmp, int width, int height, int radius) {
        if (width <= 0 || height <= 0 || radius < 1) {
            return;
        }
        for (int boxRadius : boxRadii(radius, BOX_PASSES)) {
            if (boxRadius > 0) {
                boxBlurHorizontal(src, tmp, width, height, boxRadius);
                boxBlurVertical(tmp, src, width, height, boxRadius);
            }
        }
    }

    public static int clamp(int value) {
        return value < 0 ? 0 : Math.min(255, value);
    }

    private static int[] boxRadii(double sigma, int passes) {
        double idealWidth = Math.sqrt((12.0 * sigma * sigma / passes) + 1.0);
        int wl = (int) Math.floor(idealWidth);
        if ((wl & 1) == 0) {
            wl--;
        }
        int wu = wl + 2;
        double idealM = (12.0 * sigma * sigma - passes * wl * wl - 4.0 * passes * wl - 3.0 * passes)
                / (-4.0 * wl - 4.0);
        int m = (int) Math.round(idealM);
        int[] radii = new int[passes];
        for (int i = 0; i < passes; i++) {
            int boxWidth = i < m ? wl : wu;
            radii[i] = (boxWidth - 1) / 2;
        }
        return radii;
    }

    private static void boxBlurHorizontal(int[] src, int[] dst, int width, int height, int r) {
        if (width <= 1) {
            System.arraycopy(src, 0, dst, 0, width * height);
            return;
        }
        int div = 2 * r + 1;
        int half = div / 2;
        int lastX = width - 1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            int first = src[row];
            int sumA = (r + 1) * ((first >>> 24) & 0xFF);
            int sumR = (r + 1) * ((first >>> 16) & 0xFF);
            int sumG = (r + 1) * ((first >>> 8) & 0xFF);
            int sumB = (r + 1) * (first & 0xFF);
            for (int i = 1; i <= r; i++) {
                int p = src[row + Math.min(i, lastX)];
                sumA += (p >>> 24) & 0xFF;
                sumR += (p >>> 16) & 0xFF;
                sumG += (p >>> 8) & 0xFF;
                sumB += p & 0xFF;
            }
            for (int x = 0; x < width; x++) {
                dst[row + x] = (((sumA + half) / div) << 24)
                        | (((sumR + half) / div) << 16)
                        | (((sumG + half) / div) << 8)
                        | ((sumB + half) / div);
                int outX = x - r;
                int inX = x + r + 1;
                int outP = src[row + (outX < 0 ? 0 : outX)];
                int inP = src[row + (inX > lastX ? lastX : inX)];
                sumA += ((inP >>> 24) & 0xFF) - ((outP >>> 24) & 0xFF);
                sumR += ((inP >>> 16) & 0xFF) - ((outP >>> 16) & 0xFF);
                sumG += ((inP >>> 8) & 0xFF) - ((outP >>> 8) & 0xFF);
                sumB += (inP & 0xFF) - (outP & 0xFF);
            }
        }
    }

    private static void boxBlurVertical(int[] src, int[] dst, int width, int height, int r) {
        if (height <= 1) {
            System.arraycopy(src, 0, dst, 0, width * height);
            return;
        }
        int div = 2 * r + 1;
        int half = div / 2;
        int lastY = height - 1;
        int[] sumA = new int[width];
        int[] sumR = new int[width];
        int[] sumG = new int[width];
        int[] sumB = new int[width];

        for (int x = 0; x < width; x++) {
            int first = src[x];
            sumA[x] = (r + 1) * ((first >>> 24) & 0xFF);
            sumR[x] = (r + 1) * ((first >>> 16) & 0xFF);
            sumG[x] = (r + 1) * ((first >>> 8) & 0xFF);
            sumB[x] = (r + 1) * (first & 0xFF);
        }
        for (int i = 1; i <= r; i++) {
            int row = Math.min(i, lastY) * width;
            for (int x = 0; x < width; x++) {
                int p = src[row + x];
                sumA[x] += (p >>> 24) & 0xFF;
                sumR[x] += (p >>> 16) & 0xFF;
                sumG[x] += (p >>> 8) & 0xFF;
                sumB[x] += p & 0xFF;
            }
        }
        for (int y = 0; y < height; y++) {
            int dstRow = y * width;
            int outRow = Math.max(0, y - r) * width;
            int inRow = Math.min(lastY, y + r + 1) * width;
            for (int x = 0; x < width; x++) {
                dst[dstRow + x] = (((sumA[x] + half) / div) << 24)
                        | (((sumR[x] + half) / div) << 16)
                        | (((sumG[x] + half) / div) << 8)
                        | ((sumB[x] + half) / div);
                int outP = src[outRow + x];
                int inP = src[inRow + x];
                sumA[x] += ((inP >>> 24) & 0xFF) - ((outP >>> 24) & 0xFF);
                sumR[x] += ((inP >>> 16) & 0xFF) - ((outP >>> 16) & 0xFF);
                sumG[x] += ((inP >>> 8) & 0xFF) - ((outP >>> 8) & 0xFF);
                sumB[x] += (inP & 0xFF) - (outP & 0xFF);
            }
        }
    }
}
