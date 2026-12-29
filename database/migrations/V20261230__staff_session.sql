CREATE TABLE IF NOT EXISTS staff_session (
 device CHAR(36) PRIMARY KEY, staff_id BIGINT UNSIGNED NOT NULL, expires_at DATETIME NOT NULL,
 KEY ix_staff_session (staff_id, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
