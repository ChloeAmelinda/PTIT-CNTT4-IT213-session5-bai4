package com.rhotels.booking.controller;

import com.rhotels.booking.dto.ChatRequest;
import com.rhotels.booking.dto.ChatResponse;
import com.rhotels.booking.service.BookingService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/**
 * REST Controller xử lý hội thoại đặt phòng cho khách sạn R-Hotels.
 * 
 * ĐẶC ĐIỂM:
 * 1. Hỗ trợ Session-Safety theo từng khách hàng thông qua conversationId (UUID).
 * 2. Tự động cấp phát UUID ngẫu nhiên cho lượt chat đầu tiên nếu Client không gửi conversationId.
 * 3. Tích hợp Persistent Chat Memory qua JdbcChatMemory + MessageChatMemoryAdvisor.
 * 4. Tiêm động mốc thời gian hệ thống thực tế (LocalDate.now()) vào System Prompt.
 */
@RestController
@RequestMapping("/api/booking")
public class BookingController {

    private final ChatClient.Builder chatClientBuilder;
    private final ChatMemory chatMemory;
    private final BookingService bookingService;

    // System prompt template kết hợp mốc thời gian hệ thống và quy tắc hội thoại
    private static final String SYSTEM_PROMPT_TEMPLATE = """
            ## VAI TRÒ
            Bạn là trợ lý đặt phòng khách sạn thông minh của R-Hotels.
            Bạn hãy ghi nhớ các thông tin khách hàng đã cung cấp trong các lượt chat trước (như loại phòng, số lượng người, ngày dự kiến)
            để hỗ trợ khách hàng liên tục mà không bắt họ phải lặp lại thông tin.

            ## THỜI GIAN THỰC TẾ
            Hôm nay là: {{current_date}}
            Hãy quy đổi các mốc tương đối như "ngày mai", "tuần sau", "trong 3 ngày" thành định dạng chuẩn yyyy-MM-dd
            dựa trên mốc thời gian hôm nay trước khi gọi tool.

            ## HƯỚNG DẪN GIAO TIẾP
            - Thân thiện, chu đáo, chuẩn mực dịch vụ khách sạn cao cấp.
            - Khi đã có đủ thông tin nhận phòng, trả phòng, loại phòng -> Hãy gọi tool getRoomAvailability để kiểm tra.
            """;

    public BookingController(ChatClient.Builder builder, ChatMemory chatMemory, BookingService bookingService) {
        this.chatClientBuilder = builder;
        this.chatMemory = chatMemory;
        this.bookingService = bookingService;
    }

    /**
     * Endpoint POST nhận tin nhắn và conversationId dạng JSON body (Khuyến nghị cho Production).
     */
    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        String message = (request != null && request.message() != null) ? request.message().trim() : "";
        String conversationId = (request != null) ? request.conversationId() : null;

        return processChat(message, conversationId);
    }

    /**
     * Endpoint GET hỗ trợ kiểm tra nhanh qua trình duyệt hoặc query params.
     */
    @GetMapping("/chat")
    public ChatResponse chatGet(
            @RequestParam(required = false, defaultValue = "") String message,
            @RequestParam(required = false) String conversationId
    ) {
        return processChat(message, conversationId);
    }

    /**
     * Phương thức xử lý hội thoại tập trung với lập trình phòng thủ phiên chat.
     */
    private ChatResponse processChat(String message, String clientConversationId) {
        // =========================================================================
        // 1. PHÒNG THỦ PHIÊN CHAT: Khởi tạo UUID nếu Client không truyền conversationId
        // =========================================================================
        String activeConversationId = clientConversationId;
        if (activeConversationId == null || activeConversationId.trim().isEmpty()) {
            activeConversationId = UUID.randomUUID().toString();
        } else {
            activeConversationId = activeConversationId.trim();
        }

        // =========================================================================
        // 2. TIÊM THỜI GIAN ĐỘNG VÀO SYSTEM PROMPT
        // =========================================================================
        String today = LocalDate.now().toString();
        String dynamicSystemPrompt = SYSTEM_PROMPT_TEMPLATE.replace("{{current_date}}", today);

        // =========================================================================
        // 3. BUILD CHATCLIENT VỚI MESSAGECHATMEMORYADVISOR VÀ JDBCCATMEMORY
        // =========================================================================
        ChatClient chatClient = this.chatClientBuilder
                .defaultSystem(dynamicSystemPrompt)
                .defaultAdvisors(new MessageChatMemoryAdvisor(this.chatMemory))
                .defaultTools(this.bookingService)
                .build();

        // =========================================================================
        // 4. GỌI LLM KÈM CONVERSATION_ID ĐỂ TỰ ĐỘNG ĐỌC/GHI VÀO DATABASE
        // =========================================================================
        final String finalConversationId = activeConversationId;
        String aiReply = chatClient.prompt()
                .user(message)
                .advisors(advisorSpec -> advisorSpec.param(
                        AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY,
                        finalConversationId
                ))
                .call()
                .content();

        // =========================================================================
        // 5. TRẢ VỀ CÂU TRẢ LỜI KÈM CONVERSATION_ID ĐỂ CLIENT DUY TRÌ LƯỢT TIẾP THEO
        // =========================================================================
        return ChatResponse.of(activeConversationId, aiReply);
    }
}
