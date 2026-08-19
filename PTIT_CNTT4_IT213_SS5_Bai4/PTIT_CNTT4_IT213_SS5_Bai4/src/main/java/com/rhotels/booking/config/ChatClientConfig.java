package com.rhotels.booking.config;

import com.rhotels.booking.service.BookingService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình ChatClient kết hợp MessageChatMemoryAdvisor liên kết trực tiếp với JdbcChatMemory.
 */
@Configuration
public class ChatClientConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder, ChatMemory chatMemory, BookingService bookingService) {
        return builder
                .defaultAdvisors(
                        // Advisor tự động lưu và khôi phục lịch sử chat từ ChatMemory theo conversationId
                        new MessageChatMemoryAdvisor(chatMemory)
                )
                .defaultTools(bookingService)
                .build();
    }
}
