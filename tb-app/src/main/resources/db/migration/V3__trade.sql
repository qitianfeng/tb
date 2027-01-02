-- V3 交易：TBL-13 cart_item, TBL-14 orders, TBL-15 order_item, TBL-16 order_status_log, TBL-17 address, TBL-18 idempotency_record
CREATE TABLE `cart_item` (
  `id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `sku_id` BIGINT NOT NULL,
  `quantity` INT NOT NULL,
  `selected` TINYINT(1) NOT NULL DEFAULT 1,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cart_user_sku` (`user_id`, `sku_id`),
  KEY `idx_cart_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `orders` (
  `id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `user_id` BIGINT NOT NULL,
  `shop_id` BIGINT NOT NULL,
  `status` VARCHAR(24) NOT NULL,
  `previous_status` VARCHAR(24) NULL,
  `item_amount` BIGINT NOT NULL,
  `shipping_fee` BIGINT NOT NULL,
  `pay_amount` BIGINT NOT NULL,
  `pay_deadline` DATETIME(3) NOT NULL,
  `paid_at` DATETIME(3) NULL,
  `shipped_at` DATETIME(3) NULL,
  `completed_at` DATETIME(3) NULL,
  `cancelled_at` DATETIME(3) NULL,
  `refunded_at` DATETIME(3) NULL,
  `cancel_reason` VARCHAR(64) NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_order_user_created` (`user_id`, `created_at`),
  KEY `idx_order_shop_status` (`shop_id`, `status`),
  KEY `idx_order_status_deadline` (`status`, `pay_deadline`),
  KEY `idx_order_status_shipped` (`status`, `shipped_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `order_item` (
  `id` BIGINT NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `spu_id` BIGINT NOT NULL,
  `sku_id` BIGINT NOT NULL,
  `spu_title` VARCHAR(120) NOT NULL,
  `spec_text` VARCHAR(255) NOT NULL,
  `price` BIGINT NOT NULL,
  `quantity` INT NOT NULL,
  `item_amount` BIGINT NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_order_item_order` (`order_id`),
  KEY `idx_order_item_sku` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `order_status_log` (
  `id` BIGINT NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `from_status` VARCHAR(24) NULL,
  `to_status` VARCHAR(24) NOT NULL,
  `action` VARCHAR(32) NOT NULL,
  `actor_type` VARCHAR(16) NOT NULL,
  `actor_id` BIGINT NOT NULL,
  `remark` VARCHAR(200) NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_order_log_order` (`order_no`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `address` (
  `id` BIGINT NOT NULL,
  `order_id` BIGINT NOT NULL,
  `order_no` VARCHAR(32) NOT NULL,
  `receiver` VARCHAR(50) NOT NULL,
  `phone` VARCHAR(20) NOT NULL,
  `province` VARCHAR(50) NOT NULL,
  `city` VARCHAR(50) NOT NULL,
  `district` VARCHAR(50) NOT NULL,
  `detail` VARCHAR(200) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_address_order` (`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `idempotency_record` (
  `id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `idem_key` VARCHAR(64) NOT NULL,
  `request_digest` CHAR(64) NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `response_snapshot` JSON NULL,
  `expire_at` DATETIME(3) NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idem_user_key` (`user_id`, `idem_key`),
  KEY `idx_idem_expire` (`expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
