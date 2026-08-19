package com.rhotels.booking.dto;

public record RoomCheckResponse(
        boolean isSuccess,
        boolean isAvailable,
        double pricePerNight,
        String message
) {
    public static RoomCheckResponse failure(String message) {
        return new RoomCheckResponse(false, false, 0.0, message);
    }

    public static RoomCheckResponse successAvailable(double price, String message) {
        return new RoomCheckResponse(true, true, price, message);
    }

    public static RoomCheckResponse successUnavailable(String message) {
        return new RoomCheckResponse(true, false, 0.0, message);
    }
}
