package com.rhotels.booking.dto;

/**
 * DTO nhận dữ liệu gửi lên từ Client.
 *
 * @param message        Câu hỏi hoặc yêu cầu của khách hàng
 * @param conversationId Mã định danh phiên hội thoại (UUID). Có thể null/rỗng ở lượt chat đầu tiên.
 */
public record ChatRequest(
        String message,
        String conversationId
) {
}
