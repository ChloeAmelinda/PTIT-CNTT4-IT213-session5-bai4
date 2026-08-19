package com.rhotels.booking.config;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lớp cấu hình DatabaseChatMemoryConfig khởi tạo bean ChatMemory bền vững (Persistent Chat Memory)
 * lưu trữ toàn bộ lịch sử hội thoại vào cơ sở dữ liệu (MySQL) thông qua JdbcTemplate.
 *
 * Thay thế hoàn toàn cho InMemoryChatMemory, cho phép hệ thống duy trì trí nhớ của AI
 * ngay cả khi chạy trên nhiều Kubernetes Pods phân tán hoặc khi Pod bị restart.
 */
@Configuration
public class DatabaseChatMemoryConfig {

    @Bean
    public ChatMemory chatMemory(JdbcTemplate jdbcTemplate) {
        return new JdbcChatMemory(jdbcTemplate);
    }

    /**
     * Triển khai ChatMemory bền vững sử dụng JdbcTemplate kết nối tới cơ sở dữ liệu quan hệ.
     */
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
            } catch (Exception e) {
                // Log warning or ignore if table already created by migration scripts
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

            // Truy vấn lấy N tin nhắn gần nhất theo thứ tự thời gian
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

        /**
         * RowMapper chuyển đổi từ ResultSet của Database thành đối tượng Message của Spring AI.
         */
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
