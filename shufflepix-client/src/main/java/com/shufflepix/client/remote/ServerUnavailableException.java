package com.shufflepix.client.remote;

public class ServerUnavailableException extends RuntimeException {
    public ServerUnavailableException(Throwable cause) {
        super("Не вдалося під’єднатися до сховища проєктів. Перевірте з’єднання та спробуйте ще раз.", cause);
    }
}
