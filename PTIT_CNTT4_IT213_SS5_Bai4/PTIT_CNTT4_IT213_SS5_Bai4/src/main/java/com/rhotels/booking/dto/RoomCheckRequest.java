package com.rhotels.booking.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

public record RoomCheckRequest(
        @JsonProperty(required = true)
        @JsonPropertyDescription("Ngày nhận phòng theo định dạng yyyy-MM-dd.")
        String checkIn,

        @JsonProperty(required = true)
        @JsonPropertyDescription("Ngày trả phòng theo định dạng yyyy-MM-dd.")
        String checkOut,

        @JsonProperty(required = true)
        @JsonPropertyDescription("Hạng phòng (Deluxe, Standard, Suite, Family).")
        String roomType
) {
}
