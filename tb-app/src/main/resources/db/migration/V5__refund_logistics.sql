-- V5 退款与物流：TBL-21 refund, TBL-22 logistics
CREATE TABLE `refund` (
  `id` BIGINT NOT NULL,
  `refund_no` VARCHAR(32) NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `shop_id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `amount` BIGINT NOT NULL,
  `type` VARCHAR(32) NOT NULL,
  `status` VARCHAR(24) NOT NULL,
  `restock_required` TINYINT(1) NOT NULL,
  `active_key` VARCHAR(32) NULL,
  `previous_status` VARCHAR(24) NOT NULL,
  `reason` VARCHAR(200) NOT NULL,
  `deadline` DATETIME(3) NULL,
  `handled_by` BIGINT NULL,
  `handled_at` DATETIME(3) NULL,
  `reject_reason` VARCHAR(200) NULL,
  `refunded_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refund_no` (`refund_no`),
  UNIQUE KEY `uk_refund_active` (`active_key`),
  KEY `idx_refund_shop_status` (`shop_id`, `status`),
  KEY `idx_refund_status_deadline` (`status`, `deadline`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `logistics` (
  `id` BIGINT NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `shop_id` BIGINT NOT NULL,
  `company` VARCHAR(32) NOT NULL,
  `tracking_no` VARCHAR(64) NOT NULL,
  `shipped_at` DATETIME(3) NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_logistics_order` (`order_id`),
  UNIQUE KEY `uk_logistics_tracking` (`tracking_no`),
  KEY `idx_logistics_shop` (`shop_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
