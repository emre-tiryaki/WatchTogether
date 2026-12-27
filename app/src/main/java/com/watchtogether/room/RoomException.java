package com.watchtogether.room;

import org.springframework.http.HttpStatus;

public class RoomException extends RuntimeException {

    private final HttpStatus status;

    private RoomException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    static RoomException roomNotFound() {
        return new RoomException(HttpStatus.NOT_FOUND, "Bu kodla bir oda bulunamadı. Kodu kontrol et.");
    }

    static RoomException notAMember() {
        return new RoomException(HttpStatus.UNAUTHORIZED, "Bu odanın üyesi değilsin. Önce odaya katıl.");
    }

    static RoomException hostOnly() {
        return new RoomException(HttpStatus.FORBIDDEN, "Filtreleri yalnızca odayı kuran kişi değiştirebilir.");
    }

    static RoomException nicknameTaken() {
        return new RoomException(HttpStatus.CONFLICT, "Bu takma ad odada kullanılıyor. Başka bir ad seç.");
    }

    static RoomException movieNotInRoom() {
        return new RoomException(HttpStatus.NOT_FOUND, "Bu film odanın listesinde yok.");
    }

    static RoomException alreadyWatched() {
        return new RoomException(HttpStatus.CONFLICT, "Grup bu filmi izledi, artık oylanamaz.");
    }

    static RoomException noMoviesFound() {
        return new RoomException(HttpStatus.UNPROCESSABLE_CONTENT,
                "Bu filtrelere uyan film bulunamadı. Filtreleri gevşet.");
    }
}
