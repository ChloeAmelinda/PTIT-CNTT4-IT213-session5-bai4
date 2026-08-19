package com.rhotels.booking.dto;

import java.time.LocalDateTime;

/**
 * DTO trả kết quả về cho Client.
 *
 * @param conversationId Mã định danh phiên hội thoại (được tạo mới hoặc duy trì từ lượt trước)
 * @param reply          Câu trả lời từ AI Agent
 * @param timestamp      Thời gian phản hồi
 */
public record ChatResponse(
        String conversationId,
        String reply,
        LocalDateTime timestamp
) {
    public static ChatResponse of(String conversationId, String reply) {
        return new ChatResponse(conversationId, reply, LocalDateTime.now());
    }
}
