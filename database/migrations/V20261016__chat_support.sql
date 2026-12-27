-- Apply once to an existing database with writers paused. No table drops.
SET NAMES utf8mb4;
CREATE TABLE `chat_attachment` (
  id char(36) NOT NULL PRIMARY KEY,
  user_id bigint NOT NULL,
  staff_id bigint DEFAULT NULL,
  mime varchar(24) NOT NULL,
  payload mediumblob NOT NULL,
  message_id bigint DEFAULT NULL,
  created_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_pending (message_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `chat_session` (
  user_id bigint NOT NULL PRIMARY KEY,
  state varchar(20) NOT NULL DEFAULT 'AI_ACTIVE',
  version bigint NOT NULL DEFAULT 0,
  staff_id bigint DEFAULT NULL,
  queued_at datetime DEFAULT NULL,
  reason varchar(128) DEFAULT NULL,
  order_no varchar(48) DEFAULT NULL,
  recommendations text DEFAULT NULL,
  last_id bigint DEFAULT NULL,
  updated_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_queue (state,queued_at),
  KEY idx_staff (staff_id,state),
  KEY idx_last (last_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `chat_event` (
  id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id bigint NOT NULL,
  version bigint NOT NULL,
  action varchar(24) NOT NULL,
  operator_id bigint DEFAULT NULL,
  target_id bigint DEFAULT NULL,
  created_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uq_transition (user_id,version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE `support_faq` (
  id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
  question varchar(120) NOT NULL,
  aliases varchar(255) NOT NULL DEFAULT '',
  answer varchar(1000) NOT NULL,
  source varchar(150) NOT NULL,
  status varchar(16) NOT NULL DEFAULT 'DRAFT',
  version int NOT NULL DEFAULT 1,
  author_id bigint NOT NULL,
  reviewer_id bigint DEFAULT NULL,
  valid_until date DEFAULT NULL,
  updated_at datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_public (status,valid_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE `chat_message`
  ADD actor_kind varchar(12) DEFAULT NULL,
  ADD client_id varchar(80) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL,
  ADD staff_id bigint DEFAULT NULL,
  ADD cards text DEFAULT NULL,
  ADD request_hash char(64) DEFAULT NULL,
  ADD session_version bigint DEFAULT NULL,
  ADD UNIQUE KEY uq_client (user_id,sender_type,client_id),
  ADD KEY idx_chat_cursor (user_id,id);

ALTER TABLE `message`
  ADD chat_message_id bigint DEFAULT NULL,
  ADD UNIQUE KEY uq_chat_notification (chat_message_id);

INSERT INTO chat_session (user_id, last_id, state, queued_at, reason)
SELECT user_id, MAX(id), IF(SUM(sender_type=0 AND is_read=0)>0,'QUEUED','CLOSED'),
       MIN(IF(sender_type=0 AND is_read=0,created_at,NULL)), '历史咨询'
FROM chat_message GROUP BY user_id;
