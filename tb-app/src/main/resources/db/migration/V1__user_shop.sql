-- V1 用户与店铺：TBL-01 user, TBL-02 user_role, TBL-03 shop, TBL-04 shop_audit_log
CREATE TABLE `user` (
  `id` BIGINT NOT NULL,
  `phone` VARCHAR(20) NOT NULL,
  `password_hash` VARCHAR(100) NOT NULL,
  `nickname` VARCHAR(20) NOT NULL,
  `status` VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_role` (
  `id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `role` VARCHAR(24) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_role` (`user_id`, `role`),
  KEY `idx_user_role` (`role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `shop` (
  `id` BIGINT NOT NULL,
  `owner_id` BIGINT NOT NULL,
  `shop_name` VARCHAR(30) NOT NULL,
  `main_category_id` BIGINT NOT NULL,
  `contact_name` VARCHAR(20) NOT NULL,
  `contact_phone` VARCHAR(20) NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `shipping_fee` BIGINT NOT NULL DEFAULT 0,
  `reject_reason` VARCHAR(200) NULL,
  `audited_at` DATETIME(3) NULL,
  `auditor_id` BIGINT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_owner` (`owner_id`),
  UNIQUE KEY `uk_shop_name` (`shop_name`),
  KEY `idx_shop_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `shop_audit_log` (
  `id` BIGINT NOT NULL,
  `shop_id` BIGINT NOT NULL,
  `auditor_id` BIGINT NOT NULL,
  `approved` TINYINT(1) NOT NULL,
  `reason` VARCHAR(200) NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_shop_audit_shop` (`shop_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
