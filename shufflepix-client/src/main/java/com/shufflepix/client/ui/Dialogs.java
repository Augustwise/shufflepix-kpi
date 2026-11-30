package com.shufflepix.client.ui;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import java.util.Optional;

public final class Dialogs {
    public enum UnsavedChanges {
        SAVE_TO_SERVER, EXPORT, DISCARD, CANCEL
    }

    private Dialogs() {
    }

    public static void error(Window owner, String message) {
        show(owner, Alert.AlertType.ERROR, "Помилка", message);
    }

    public static void info(Window owner, String message) {
        show(owner, Alert.AlertType.INFORMATION, "ShufflePix", message);
    }

    public static void warning(Window owner, String message) {
        show(owner, Alert.AlertType.WARNING, "Увага", message);
    }

    public static boolean confirm(Window owner, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO);
        alert.initOwner(owner);
        alert.setTitle("Підтвердження");
        alert.setHeaderText(null);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == ButtonType.YES;
    }

    public static UnsavedChanges confirmUnsavedChanges(Window owner) {
        ButtonType save = new ButtonType("Зберегти на сервері", ButtonBar.ButtonData.OK_DONE);
        ButtonType export = new ButtonType("Експортувати у файл", ButtonBar.ButtonData.OTHER);
        ButtonType discard = new ButtonType("Відмовитися від змін", ButtonBar.ButtonData.NO);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Поточний проєкт містить незбережені зміни.", save, export, discard, cancel);
        alert.initOwner(owner);
        alert.setTitle("Незбережені зміни");
        alert.setHeaderText(null);
        ButtonType answer = alert.showAndWait().orElse(cancel);
        if (answer == save) {
            return UnsavedChanges.SAVE_TO_SERVER;
        }
        if (answer == export) {
            return UnsavedChanges.EXPORT;
        }
        if (answer == discard) {
            return UnsavedChanges.DISCARD;
        }
        return UnsavedChanges.CANCEL;
    }

    public static boolean retry(Window owner, String message) {
        ButtonType retry = new ButtonType("Повторити спробу", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.ERROR, message, retry, cancel);
        alert.initOwner(owner);
        alert.setTitle("Помилка з'єднання");
        alert.setHeaderText(null);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == retry;
    }

    private static void show(Window owner, Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type, message, ButtonType.OK);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.showAndWait();
    }
}
