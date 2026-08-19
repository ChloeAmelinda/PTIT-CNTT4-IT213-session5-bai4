-- ============================================================================
-- SQL DDL Schema cho Persistent Chat Memory trong MySQL
-- Bảng lưu trữ lịch sử hội thoại tập trung cho các pods phân tán của Spring AI
-- ============================================================================

CREATE TABLE IF NOT EXISTS chat_memory_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id VARCHAR(100) NOT NULL COMMENT 'ID phiên hội thoại duy nhất của mỗi khách hàng',
    message_type VARCHAR(50) NOT NULL COMMENT 'Loại tin nhắn: USER, ASSISTANT, SYSTEM, TOOL',
    content TEXT NOT NULL COMMENT 'Nội dung chi tiết của tin nhắn',
    metadata TEXT NULL COMMENT 'Dữ liệu siêu thông tin (metadata) lưu dạng JSON',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP COMMENT 'Thời điểm ghi nhận tin nhắn',
    INDEX idx_conversation_created (conversation_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
