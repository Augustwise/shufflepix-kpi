package com.shufflepix.client.ui;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Window;

import java.util.Optional;

public final class Dialogs {
    public enum UnsavedChanges {
        SAVE_TO_SERVER, EXPORT, DISCARD, CANCEL
    }

    static final ButtonType YES = new ButtonType("Так", ButtonBar.ButtonData.YES);
    static final ButtonType NO = new ButtonType("Ні", ButtonBar.ButtonData.NO);
    static final ButtonType OK = new ButtonType("Гаразд", ButtonBar.ButtonData.OK_DONE);
    static final ButtonType CANCEL = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);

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
        Alert alert = confirmAlert(owner, message);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == YES;
    }

    public static Optional<String> promptText(Window owner,
                                              String title,
                                              String contentText,
                                              String initialValue,
                                              String confirmLabel) {
        return textInputDialog(owner, title, contentText, initialValue, confirmLabel).showAndWait();
    }

    public static TextInputDialog textInputDialog(Window owner,
                                                  String title,
                                                  String contentText,
                                                  String initialValue,
                                                  String confirmLabel) {
        TextInputDialog dialog = new TextInputDialog(initialValue);
        dialog.initOwner(owner);
        dialog.setTitle(title);
        dialog.setHeaderText(null);
        dialog.setContentText(contentText);
        ButtonType confirm = new ButtonType(confirmLabel, ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(confirm, CANCEL);
        return dialog;
    }

    static TextInputDialog projectSaveDialog(Window owner, String initialValue) {
        TextInputDialog dialog = textInputDialog(owner, "Зберегти проєкт", "Назва проєкту:", initialValue, "Зберегти");
        dialog.setHeaderText("Шари збережуться, і ви зможете продовжити редагування пізніше.");
        return dialog;
    }

    public static UnsavedChanges confirmUnsavedChanges(Window owner) {
        ButtonType save = new ButtonType("Зберегти проєкт", ButtonBar.ButtonData.OK_DONE);
        ButtonType export = new ButtonType("Експортувати зображення…", ButtonBar.ButtonData.OTHER);
        ButtonType discard = new ButtonType("Відмовитися від змін", ButtonBar.ButtonData.NO);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Поточний проєкт містить незбережені зміни.", save, export, discard, CANCEL);
        alert.initOwner(owner);
        alert.setTitle("Незбережені зміни");
        alert.setHeaderText(null);
        ButtonType answer = alert.showAndWait().orElse(CANCEL);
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
        Alert alert = new Alert(Alert.AlertType.ERROR, message, retry, CANCEL);
        alert.initOwner(owner);
        alert.setTitle("Помилка з'єднання");
        alert.setHeaderText(null);
        Optional<ButtonType> answer = alert.showAndWait();
        return answer.isPresent() && answer.get() == retry;
    }

    static Alert confirmAlert(Window owner, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, YES, NO);
        alert.initOwner(owner);
        alert.setTitle("Підтвердження");
        alert.setHeaderText(null);
        return alert;
    }

    static Alert messageAlert(Window owner, Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type, message, OK);
        alert.initOwner(owner);
        alert.setTitle(title);
        alert.setHeaderText(null);
        return alert;
    }

    private static void show(Window owner, Alert.AlertType type, String title, String message) {
        messageAlert(owner, type, title, message).showAndWait();
    }
}
