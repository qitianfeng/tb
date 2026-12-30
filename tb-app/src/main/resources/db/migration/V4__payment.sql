-- V4 支付：TBL-19 payment, TBL-20 payment_notify_log
CREATE TABLE `payment` (
  `id` BIGINT NOT NULL,
  `payment_no` VARCHAR(32) NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `amount` BIGINT NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `channel` VARCHAR(16) NOT NULL,
  `paid_at` DATETIME(3) NULL,
  `closed_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_payment_no` (`payment_no`),
  UNIQUE KEY `uk_payment_order` (`order_id`),
  KEY `idx_payment_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment_notify_log` (
  `id` BIGINT NOT NULL,
  `notify_id` VARCHAR(64) NOT NULL,
  `payment_no` VARCHAR(32) NOT NULL,
  `amount` BIGINT NOT NULL,
  `verify_result` VARCHAR(16) NOT NULL,
  `process_result` VARCHAR(16) NOT NULL,
  `attempts` INT NOT NULL DEFAULT 1,
  `last_error` VARCHAR(200) NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_notify_id` (`notify_id`),
  KEY `idx_notify_payment` (`payment_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
