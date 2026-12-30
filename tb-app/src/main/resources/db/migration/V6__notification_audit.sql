-- V6 通知与审计：TBL-23 message, TBL-24 sms_send_log, TBL-25 audit_log
CREATE TABLE `message` (
  `id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `role` VARCHAR(16) NOT NULL,
  `type` VARCHAR(48) NOT NULL,
  `title` VARCHAR(120) NOT NULL,
  `content` VARCHAR(500) NOT NULL,
  `biz_type` VARCHAR(16) NOT NULL,
  `biz_no` VARCHAR(64) NOT NULL,
  `dedup_key` CHAR(64) NOT NULL,
  `read_flag` TINYINT(1) NOT NULL DEFAULT 0,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_message_dedup` (`dedup_key`),
  KEY `idx_message_user` (`user_id`, `read_flag`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sms_send_log` (
  `id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `phone_masked` VARCHAR(20) NOT NULL,
  `template_code` VARCHAR(64) NOT NULL,
  `params` JSON NULL,
  `status` VARCHAR(16) NOT NULL,
  `attempts` INT NOT NULL DEFAULT 0,
  `last_error` VARCHAR(200) NULL,
  `dedup_key` CHAR(64) NOT NULL,
  `biz_no` VARCHAR(64) NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sms_dedup` (`dedup_key`),
  KEY `idx_sms_biz` (`biz_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `audit_log` (
  `id` BIGINT NOT NULL,
  `actor_id` BIGINT NOT NULL,
  `actor_role` VARCHAR(24) NOT NULL,
  `action` VARCHAR(64) NOT NULL,
  `object_type` VARCHAR(32) NOT NULL,
  `object_id` VARCHAR(64) NOT NULL,
  `result` VARCHAR(32) NOT NULL,
  `detail` JSON NULL,
  `trace_id` VARCHAR(64) NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_audit_created` (`created_at`),
  KEY `idx_audit_object` (`object_type`, `object_id`),
  KEY `idx_audit_actor` (`actor_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
