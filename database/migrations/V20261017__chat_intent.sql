CREATE TABLE `chat_rollout` (
  revision bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
  mode varchar(10) NOT NULL,
  percentage int NOT NULL,
  testers varchar(1000) NOT NULL,
  staff_id bigint NOT NULL,
  created_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `chat_inference` (
  message_id bigint NOT NULL PRIMARY KEY,
  user_id bigint NOT NULL,
  session_version bigint NOT NULL,
  revision bigint NOT NULL,
  outcome varchar(24) NOT NULL,
  attempts int NOT NULL DEFAULT 0,
  intent varchar(16) DEFAULT NULL,
  model varchar(48) DEFAULT NULL,
  elapsed_ms int DEFAULT NULL,
  created_at datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  KEY idx_pending (outcome,updated_at),
  KEY idx_user_time (user_id,created_at),
  KEY idx_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
