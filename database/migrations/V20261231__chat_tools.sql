CREATE TABLE IF NOT EXISTS chat_tool_run (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  message_id BIGINT NOT NULL,
  tool VARCHAR(32) NOT NULL,
  outcome VARCHAR(20) NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY ix_tool_created (created_at), KEY ix_tool_message (message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
