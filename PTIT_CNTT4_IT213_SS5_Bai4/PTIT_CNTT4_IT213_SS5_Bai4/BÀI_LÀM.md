# BÀI 4: Tích hợp — Thiết kế ChatMemory bền vững (Persistent Memory) cho Booking Agent (Mức độ Giỏi)

**Học phần:** Trí tuệ nhân tạo / Ứng dụng AI Agent với Spring AI  
**Thực hiện tại:** `PTIT_CNTT4_IT213_SS5_Bai4`  
**Công nghệ sử dụng:** Java 17, Spring Boot 3.4.1, Spring AI 1.0.0-M5, Spring JDBC, MySQL, Gradle

---

## 📁 CẤU TRÚC DỰ ÁN (GRADLE)

```
PTIT_CNTT4_IT213_SS5_Bai4/
├── build.gradle                                            # Cấu hình dependencies Gradle
├── settings.gradle                                        # Cấu hình tên project
├── BÀI_LÀM.md                                             # Báo cáo kỹ thuật chi tiết (file này)
└── src/
    └── main/
        ├── java/com/rhotels/booking/
        │   ├── BookingAgentApplication.java                # Main Spring Boot
        │   ├── config/
        │   │   ├── DatabaseChatMemoryConfig.java           # Cấu hình bean JdbcChatMemory qua JdbcTemplate
        │   │   └── ChatClientConfig.java                   # Cấu hình ChatClient + MessageChatMemoryAdvisor
        │   ├── dto/
        │   │   ├── ChatRequest.java                        # DTO nhận message + conversationId
        │   │   ├── ChatResponse.java                       # DTO trả về reply + conversationId
        │   │   ├── RoomCheckRequest.java                   # DTO Input Tool
        │   │   └── RoomCheckResponse.java                  # DTO Output Tool
        │   ├── service/
        │   │   └── BookingService.java                     # Tool getRoomAvailability
        │   └── controller/
        │       └── BookingController.java                  # Controller Session-Safety + UUID Fallback
        └── resources/
            ├── schema-mysql.sql                            # DDL tạo bảng chat_memory_messages
            └── application.properties                      # Cấu hình kết nối MySQL và OpenAI
```

---

## 1. GIẢI PHÁP THIẾT KẾ VÀ PHÂN TÁCH PHIÊN CHAT

### 1.1. Bối cảnh sự cố trên Production với `InMemoryChatMemory`

Khi ứng dụng chạy ở môi trường phát triển cục bộ (Local), `InMemoryChatMemory` lưu trữ lịch sử tin nhắn trong `Map<String, List<Message>>` nằm trực tiếp trong bộ nhớ heap RAM của tiến trình JVM đơn lẻ. Mọi thứ hoạt động bình thường vì chỉ có 1 tiến trình xử lý tất cả các request.

Tuy nhiên, khi triển khai lên hạ tầng Production (Kubernetes Cluster với nhiều Pods/Nodes nằm sau Load Balancer):

```
                               ┌─── Pod 1 (RAM 1) ─── "Mất trí nhớ!" 💥
Khách hàng ──> Load Balancer ──┼─── Pod 2 (RAM 2)
                               └─── Pod 3 (RAM 3)
```

1. **Sự cố mất trí nhớ do định tuyến (Routing Anomaly):** 
   - Lượt chat 1: Khách gửi *"Tôi muốn tìm phòng Deluxe"* $\rightarrow$ Load Balancer chuyển đến **Pod 1** (lưu vào RAM Pod 1).
   - Lượt chat 2: Khách gửi *"Từ ngày mai trong 3 ngày nhé"* $\rightarrow$ Load Balancer chuyển đến **Pod 2**.
   - Do RAM Pod 2 hoàn toàn không có lịch sử của Lượt 1, AI ở Pod 2 không biết khách đang muốn đặt phòng loại gì $\rightarrow$ AI hỏi lại từ đầu, gây ức chế cho người dùng.
2. **Sự cố mất trắng dữ liệu khi Pod Restart (Volatile Memory):** 
   - Bất cứ khi nào Kubernetes tiến hành Rolling Update, Scale Down hoặc Pod bị OOM/Restart, toàn bộ RAM bị giải phóng $\rightarrow$ toàn bộ khách hàng đang chat bị mất sạch ngữ cảnh.

---

### 1.2. Kiến trúc giải pháp: Persistent Chat Memory tập trung (MySQL)

Để giải quyết triệt để 2 vấn đề trên, kiến trúc chuyển đổi từ **Stateful Application** sang **Stateless Backend + Externalized Shared State**:

```
[ Khách hàng A ] ──(conversationId = UUID_A)──┐
                                               ├──> [ Load Balancer ]
[ Khách hàng B ] ──(conversationId = UUID_B)──┘           │
                                       ┌──────────────────┼──────────────────┐
                                       ▼                  ▼                  ▼
                                   [ Pod 1 ]          [ Pod 2 ]          [ Pod 3 ]
                                   (Stateless)        (Stateless)        (Stateless)
                                       │                  │                  │
                                       └──────────────────┼──────────────────┘
                                                          ▼
                                            ┌───────────────────────────┐
                                            │     MySQL Database        │
                                            │  (chat_memory_messages)   │
                                            │                           │
                                            │  WHERE conversation_id =? │
                                            └───────────────────────────┘
```

---

### 1.3. Cơ chế phân tách phiên chat an toàn (Session-Safety) và Dynamic UUID

Mỗi phiên hội thoại của một khách hàng được định danh duy nhất bằng một mã `conversationId` (chuỗi chuẩn UUID v4).

#### Logic phòng thủ cấp phát Session ID:
```
Client gửi Request
       │
       ▼
Kiểm tra `conversationId`?
       ├── [Đã có & Hợp lệ] ────> Sử dụng lại `conversationId` cũ
       │
       └── [Null / Trống]   ────> Sinh mã mới: `UUID.randomUUID().toString()`
                                         │
                                         ▼
                             Gán vào Advisor Context
                                         │
                                         ▼
                             Gọi ChatClient & Lưu DB
                                         │
                                         ▼
               Trả về ChatResponse kèm `conversationId` để Client lưu
```

- **Lượt chat đầu tiên:** Client chưa có session ID $\rightarrow$ Backend tự động sinh `UUID.randomUUID().toString()`, gán vào context `AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY` và trả về trong `ChatResponse`.
- **Các lượt chat tiếp theo:** Client gửi kèm `conversationId` đã nhận $\rightarrow$ Backend nạp chính xác lịch sử của phiên đó từ MySQL.
- **Tính cô lập (Isolation):** Mỗi truy vấn SQL đều kèm điều kiện `WHERE conversation_id = ?`, đảm bảo dữ liệu giữa các khách hàng khác nhau không bao giờ bị lẫn lộn (Thread-safe & Session-safe tuyệt đối).

---

## 2. MÃ NGUỒN JAVA CẤU HÌNH VÀ CONTROLLER HOÀN CHỈNH

### 2.1. Script DDL tạo bảng MySQL (`schema-mysql.sql`)

```sql
CREATE TABLE IF NOT EXISTS chat_memory_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id VARCHAR(100) NOT NULL COMMENT 'ID phiên hội thoại duy nhất của mỗi khách hàng',
    message_type VARCHAR(50) NOT NULL COMMENT 'Loại tin nhắn: USER, ASSISTANT, SYSTEM, TOOL',
    content TEXT NOT NULL COMMENT 'Nội dung chi tiết của tin nhắn',
    metadata TEXT NULL COMMENT 'Dữ liệu siêu thông tin (metadata) lưu dạng JSON',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT 'Thời điểm ghi nhận tin nhắn',
    INDEX idx_conversation_created (conversation_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

---

### 2.2. Lớp cấu hình `DatabaseChatMemoryConfig.java`

```java
package com.rhotels.booking.config;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Cấu hình khởi tạo Bean ChatMemory bền vững lưu trữ vào MySQL qua JdbcTemplate.
 */
@Configuration
public class DatabaseChatMemoryConfig {

    @Bean
    public ChatMemory chatMemory(JdbcTemplate jdbcTemplate) {
        return new JdbcChatMemory(jdbcTemplate);
    }

    public static class JdbcChatMemory implements ChatMemory {

        private final JdbcTemplate jdbcTemplate;

        public JdbcChatMemory(JdbcTemplate jdbcTemplate) {
            this.jdbcTemplate = jdbcTemplate;
            initTableIfNotExists();
        }

        private void initTableIfNotExists() {
            String createTableSql = """
                CREATE TABLE IF NOT EXISTS chat_memory_messages (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    conversation_id VARCHAR(100) NOT NULL,
                    message_type VARCHAR(50) NOT NULL,
                    content TEXT NOT NULL,
                    metadata TEXT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    INDEX idx_conversation_created (conversation_id, created_at)
                );
            """;
            try {
                this.jdbcTemplate.execute(createTableSql);
            } catch (Exception ignored) {
            }
        }

        @Override
        public void add(String conversationId, List<Message> messages) {
            if (conversationId == null || messages == null || messages.isEmpty()) {
                return;
            }

            String insertSql = "INSERT INTO chat_memory_messages (conversation_id, message_type, content) VALUES (?, ?, ?)";

            List<Object[]> batchArgs = new ArrayList<>();
            for (Message message : messages) {
                String messageType = message.getMessageType().name();
                String content = message.getText();
                batchArgs.add(new Object[]{conversationId, messageType, content});
            }

            this.jdbcTemplate.batchUpdate(insertSql, batchArgs);
        }

        @Override
        public List<Message> get(String conversationId, int lastN) {
            if (conversationId == null || lastN <= 0) {
                return Collections.emptyList();
            }

            String querySql = """
                SELECT message_type, content 
                FROM (
                    SELECT id, message_type, content, created_at 
                    FROM chat_memory_messages 
                    WHERE conversation_id = ? 
                    ORDER BY id DESC 
                    LIMIT ?
                ) AS recent_msgs 
                ORDER BY id ASC
            """;

            return this.jdbcTemplate.query(querySql, new MessageRowMapper(), conversationId, lastN);
        }

        @Override
        public void clear(String conversationId) {
            if (conversationId != null) {
                String deleteSql = "DELETE FROM chat_memory_messages WHERE conversation_id = ?";
                this.jdbcTemplate.update(deleteSql, conversationId);
            }
        }

        private static class MessageRowMapper implements RowMapper<Message> {
            @Override
            public Message mapRow(ResultSet rs, int rowNum) throws SQLException {
                String messageType = rs.getString("message_type");
                String content = rs.getString("content");

                return switch (messageType.toUpperCase()) {
                    case "USER" -> new UserMessage(content);
                    case "ASSISTANT" -> new AssistantMessage(content);
                    case "SYSTEM" -> new SystemMessage(content);
                    default -> new UserMessage(content);
                };
            }
        }
    }
}
```

---

### 2.3. Lớp cấu hình `ChatClientConfig.java`

```java
package com.rhotels.booking.config;

import com.rhotels.booking.service.BookingService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ChatClientConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder, ChatMemory chatMemory, BookingService bookingService) {
        return builder
                .defaultAdvisors(
                        // Tự động đọc và lưu lịch sử qua JdbcChatMemory
                        new MessageChatMemoryAdvisor(chatMemory)
                )
                .defaultTools(bookingService)
                .build();
    }
}
```

---

### 2.4. DTO `ChatRequest.java` & `ChatResponse.java`

```java
// ChatRequest.java
package com.rhotels.booking.dto;

public record ChatRequest(
        String message,
        String conversationId
) {}

// ChatResponse.java
package com.rhotels.booking.dto;

import java.time.LocalDateTime;

public record ChatResponse(
        String conversationId,
        String reply,
        LocalDateTime timestamp
) {
    public static ChatResponse of(String conversationId, String reply) {
        return new ChatResponse(conversationId, reply, LocalDateTime.now());
    }
}
```

---

### 2.5. REST Controller `BookingController.java` (Session-Safety & Dynamic UUID)

```java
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

@RestController
@RequestMapping("/api/booking")
public class BookingController {

    private final ChatClient.Builder chatClientBuilder;
    private final ChatMemory chatMemory;
    private final BookingService bookingService;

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

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        String message = (request != null && request.message() != null) ? request.message().trim() : "";
        String conversationId = (request != null) ? request.conversationId() : null;

        return processChat(message, conversationId);
    }

    @GetMapping("/chat")
    public ChatResponse chatGet(
            @RequestParam(required = false, defaultValue = "") String message,
            @RequestParam(required = false) String conversationId
    ) {
        return processChat(message, conversationId);
    }

    private ChatResponse processChat(String message, String clientConversationId) {
        // 1. PHÒNG THỦ PHIÊN: Tự tạo UUID nếu là lượt chat đầu tiên (null/rỗng)
        String activeConversationId = clientConversationId;
        if (activeConversationId == null || activeConversationId.trim().isEmpty()) {
            activeConversationId = UUID.randomUUID().toString();
        } else {
            activeConversationId = activeConversationId.trim();
        }

        // 2. TIÊM THỜI GIAN ĐỘNG VÀO PROMPT
        String today = LocalDate.now().toString();
        String dynamicSystemPrompt = SYSTEM_PROMPT_TEMPLATE.replace("{{current_date}}", today);

        // 3. KHỞI TẠO CHATCLIENT VỚI PERSISTENT CHAT MEMORY
        ChatClient chatClient = this.chatClientBuilder
                .defaultSystem(dynamicSystemPrompt)
                .defaultAdvisors(new MessageChatMemoryAdvisor(this.chatMemory))
                .defaultTools(this.bookingService)
                .build();

        // 4. GỌI LLM KÈM CONVERSATION_ID KEY ĐỂ ADVISOR NẠP/LƯU VÀO DB
        final String finalConversationId = activeConversationId;
        String aiReply = chatClient.prompt()
                .user(message)
                .advisors(advisorSpec -> advisorSpec.param(
                        AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY,
                        finalConversationId
                ))
                .call()
                .content();

        // 5. TRẢ VỀ CÂU TRẢ LỜI VÀ CONVERSATION_ID CHO CLIENT
        return ChatResponse.of(activeConversationId, aiReply);
    }
}
```

---

## 3. THUYẾT MINH KIẾN TRÚC ĐỒNG BỘ DỮ LIỆU

### 3.1. Vòng đời đọc/ghi dữ liệu của `MessageChatMemoryAdvisor`

Khi có một lượt chat gửi tới bất kỳ Pod nào, `MessageChatMemoryAdvisor` hoạt động như một Interceptor (AOP) theo quy trình 4 giai đoạn nghiêm ngặt:

```
[ Client Request (msg, conversationId) ]
                   │
                   ▼
┌───────────────────────────────────────────────────────────┐
│ Giai đoạn 1: PRE-PROCESSING (Nạp lịch sử)                  │
│ 1. Trích xuất conversationId từ advisor parameters        │
│ 2. Gọi chatMemory.get(conversationId, lastN)              │
│ 3. MySQL thực thi SELECT N tin nhắn gần nhất              │
│ 4. Chèn danh sách tin nhắn lịch sử vào trước Prompt mới  │
└───────────────────────────────────────────────────────────┘
                   │
                   ▼
┌───────────────────────────────────────────────────────────┐
│ Giai đoạn 2: LLM INFERENCE (Xử lý ngữ cảnh)               │
│ - Mô hình OpenAI nhận toàn bộ ngữ cảnh quá khứ            │
│ - Thực thi Tool Calling nếu cần                           │
│ - Sinh câu trả lời hoàn chỉnh                             │
└───────────────────────────────────────────────────────────┘
                   │
                   ▼
┌───────────────────────────────────────────────────────────┐
│ Giai đoạn 3: POST-PROCESSING (Lưu trữ bền vững)           │
│ 1. Trích xuất UserMessage mới và AssistantMessage vừa sinh│
│ 2. Gọi chatMemory.add(conversationId, List.of(user, asst))│
│ 3. JdbcTemplate thực thi INSERT vào bảng MySQL             │
└───────────────────────────────────────────────────────────┘
                   │
                   ▼
[ Trả về ChatResponse(conversationId, reply) ]
```

---

### 3.2. Vì sao giải pháp này giúp hệ thống hoạt động ổn định khi Scale-Out?

| Đặc tính kiến trúc | Trước khi áp dụng (`InMemoryChatMemory`) | Sau khi áp dụng (`JdbcChatMemory` + MySQL) |
|---|---|---|
| **Trạng thái của Backend Pods** | **Stateful** (gắn chặt với RAM của Pod) | **Stateless** (Pods không lưu bất kỳ state nào) |
| **Định tuyến qua Load Balancer** | Bắt buộc phải cấu hình *Sticky Sessions* (IP Hash), nếu Pod chết khách bị mất session | **Tự do phân tán** (Round-Robin, Least Connections), bất kỳ Pod nào cũng phục vụ được |
| **Khả năng Scale-Out (K8s HPA)** | Khó scale tự động vì dữ liệu bị phân mảnh trên từng Pod | **Scale từ 2 lên 100 Pods tức thì** mà không sợ mất trí nhớ hội thoại |
| **Khả năng chịu lỗi (Resilience)** | Pod bị restart $\rightarrow$ Xóa sạch toàn bộ lịch sử trò chuyện | **Zero Data Loss** — Pod restart, Pod mới lập tức đọc lại từ MySQL |
| **Bảo mật & Phân tách phiên** | Nguy cơ xung đột bộ nhớ nếu quản lý Map thủ công | **ACID Database** — Mỗi session được cô lập bởi khóa `conversation_id` |

### Kết luận
Giải pháp chuyển đổi sang **`JdbcChatMemory` kết hợp `MessageChatMemoryAdvisor` và UUID Session Management** là mẫu thiết kế chuẩn công nghiệp (Production-grade Architecture) cho các hệ thống AI Agent phân tán, giải quyết triệt để bài toán "mất trí nhớ" và đảm bảo độ sẵn sàng cao (High Availability) cho R-Hotels.
