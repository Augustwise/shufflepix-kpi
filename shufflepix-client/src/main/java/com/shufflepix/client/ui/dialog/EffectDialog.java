package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.core.effect.Effect;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.ui.CanvasView;
import com.shufflepix.common.image.PixelEffect;
import com.shufflepix.common.image.PixelEffect.IntegerParameter;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

public class EffectDialog<T> extends Dialog<T> {
    private static final int MAX_PREVIEW_WIDTH = 360;
    private static final int MAX_PREVIEW_HEIGHT = 240;

    private Map<String, Object> lastPreviewParameters;

    public EffectDialog(Window owner, PixelEffect effect, Image sourceImage,
                        Function<Map<String, Object>, T> resultMapper) {
        initOwner(owner);
        setTitle(effect.name());

        Map<IntegerParameter, Slider> sliders = new LinkedHashMap<>();
        for (IntegerParameter parameter : effect.editableParameters()) {
            Slider slider = new Slider(parameter.min(), parameter.max(), parameter.defaultValue());
            slider.setShowTickLabels(true);
            slider.setMajorTickUnit(Math.ceil((parameter.max() - (double) parameter.min() + 1) / 5));
            sliders.put(parameter, slider);
        }

        VBox content = new VBox(8);
        if (sourceImage != null && sourceImage.getWidth() > 0 && sourceImage.getHeight() > 0) {
            double scale = Math.min(1.0, Math.min(
                    MAX_PREVIEW_WIDTH / sourceImage.getWidth(),
                    MAX_PREVIEW_HEIGHT / sourceImage.getHeight()));
            RasterImage previewSource = scaleForPreview(sourceImage, scale);

            ImageView previewView = new ImageView();
            previewView.setPreserveRatio(true);
            StackPane previewFrame = new StackPane(previewView);
            previewFrame.setAlignment(Pos.CENTER);
            previewFrame.setPrefSize(previewSource.getWidth(), previewSource.getHeight());
            previewFrame.setMaxSize(previewSource.getWidth(), previewSource.getHeight());
            previewFrame.setBackground(new Background(new BackgroundFill(CanvasView.CHECKERBOARD, null, null)));
            previewFrame.setStyle("-fx-border-color: #b0b0b0; -fx-border-width: 1px;");

            StackPane previewContainer = new StackPane(previewFrame);
            previewContainer.setAlignment(Pos.CENTER);
            content.getChildren().add(previewContainer);

            Runnable updatePreview = () -> {
                Map<String, Object> parameters = readParameters(sliders, scale);
                if (!parameters.equals(lastPreviewParameters)) {
                    previewView.setImage(Effect.create(effect.code(), previewSource, parameters).getImage());
                    lastPreviewParameters = parameters;
                }
            };
            sliders.values().forEach(slider ->
                    slider.valueProperty().addListener((obs, oldValue, newValue) -> updatePreview.run()));
            updatePreview.run();
        }

        sliders.forEach((parameter, slider) -> {
            Label value = new Label();
            value.textProperty().bind(Bindings.createStringBinding(
                    () -> parameter.labelFormat().formatted(Math.round(slider.getValue())), slider.valueProperty()));
            content.getChildren().addAll(value, slider);
        });
        getDialogPane().setContent(content);

        ButtonType ok = new ButtonType("Застосувати", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(ok, cancel);
        setResultConverter(button -> button == ok ? resultMapper.apply(readParameters(sliders, 1.0)) : null);
    }

    private static Map<String, Object> readParameters(Map<IntegerParameter, Slider> sliders, double scale) {
        Map<String, Object> parameters = new HashMap<>();
        sliders.forEach((parameter, slider) -> {
            int value = (int) Math.round(slider.getValue());
            if (parameter.scaleForPreview()) {
                value = Math.clamp(Math.round(value * scale), parameter.min(), parameter.max());
            }
            parameters.put(parameter.key(), value);
        });
        return parameters;
    }

    private static RasterImage scaleForPreview(Image source, double scale) {
        int srcW = (int) source.getWidth();
        int srcH = (int) source.getHeight();
        if (scale >= 1.0) {
            return RasterImage.of(source);
        }
        int dstW = Math.max(1, (int) Math.round(srcW * scale));
        int dstH = Math.max(1, (int) Math.round(srcH * scale));

        int[] src = new int[srcW * srcH];
        source.getPixelReader().getPixels(0, 0, srcW, srcH, PixelFormat.getIntArgbPreInstance(), src, 0, srcW);
        int[] dst = new int[dstW * dstH];

        double xRatio = (double) srcW / dstW;
        double yRatio = (double) srcH / dstH;
        for (int y = 0; y < dstH; y++) {
            double sy = (y + 0.5) * yRatio - 0.5;
            int y0 = Math.max(0, Math.min(srcH - 1, (int) Math.floor(sy)));
            int y1 = Math.min(srcH - 1, y0 + 1);
            double fy = Math.max(0.0, sy - y0);
            int row0 = y0 * srcW;
            int row1 = y1 * srcW;
            for (int x = 0; x < dstW; x++) {
                double sx = (x + 0.5) * xRatio - 0.5;
                int x0 = Math.max(0, Math.min(srcW - 1, (int) Math.floor(sx)));
                int x1 = Math.min(srcW - 1, x0 + 1);
                double fx = Math.max(0.0, sx - x0);

                int p00 = src[row0 + x0];
                int p10 = src[row0 + x1];
                int p01 = src[row1 + x0];
                int p11 = src[row1 + x1];

                int a = bilerp((p00 >>> 24) & 0xFF, (p10 >>> 24) & 0xFF, (p01 >>> 24) & 0xFF, (p11 >>> 24) & 0xFF, fx, fy);
                int r = bilerp((p00 >>> 16) & 0xFF, (p10 >>> 16) & 0xFF, (p01 >>> 16) & 0xFF, (p11 >>> 16) & 0xFF, fx, fy);
                int g = bilerp((p00 >>> 8) & 0xFF, (p10 >>> 8) & 0xFF, (p01 >>> 8) & 0xFF, (p11 >>> 8) & 0xFF, fx, fy);
                int b = bilerp(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, fx, fy);
                dst[y * dstW + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }

        WritableImage out = new WritableImage(dstW, dstH);
        out.getPixelWriter().setPixels(0, 0, dstW, dstH, PixelFormat.getIntArgbPreInstance(), dst, 0, dstW);
        return new RasterImage(out);
    }

    private static int bilerp(int c00, int c10, int c01, int c11, double fx, double fy) {
        double top = c00 + (c10 - c00) * fx;
        double bottom = c01 + (c11 - c01) * fx;
        return (int) Math.round(top + (bottom - top) * fy);
    }
}
