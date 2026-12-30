-- V2 类目与商品：TBL-05 category, TBL-06/07 attribute, TBL-08~11 spu/sku, TBL-12 stock_flow
CREATE TABLE `category` (
  `id` BIGINT NOT NULL,
  `parent_id` BIGINT NULL,
  `code` VARCHAR(32) NOT NULL,
  `name` VARCHAR(30) NOT NULL,
  `level` TINYINT NOT NULL,
  `sort` INT NOT NULL DEFAULT 0,
  `status` VARCHAR(16) NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_category_code` (`code`),
  KEY `idx_category_parent` (`parent_id`),
  KEY `idx_category_status` (`status`, `level`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `category_attribute` (
  `id` BIGINT NOT NULL,
  `category_id` BIGINT NOT NULL,
  `name` VARCHAR(30) NOT NULL,
  `type` VARCHAR(16) NOT NULL,
  `required` TINYINT(1) NOT NULL DEFAULT 0,
  `spec` TINYINT(1) NOT NULL DEFAULT 0,
  `sort` INT NOT NULL DEFAULT 0,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_attr_name` (`category_id`, `name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `category_attribute_option` (
  `id` BIGINT NOT NULL,
  `attribute_id` BIGINT NOT NULL,
  `value` VARCHAR(50) NOT NULL,
  `sort` INT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_attr_option` (`attribute_id`, `value`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `spu` (
  `id` BIGINT NOT NULL,
  `shop_id` BIGINT NOT NULL,
  `category_id` BIGINT NOT NULL,
  `title` VARCHAR(120) NOT NULL,
  `images` JSON NOT NULL,
  `status` VARCHAR(16) NOT NULL,
  `sold_count` INT NOT NULL DEFAULT 0,
  `on_sale_at` DATETIME(3) NULL,
  `off_sale_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_spu_shop_status` (`shop_id`, `status`),
  KEY `idx_spu_category_status` (`category_id`, `status`),
  KEY `idx_spu_status_sold` (`status`, `sold_count`),
  KEY `idx_spu_status_onsale` (`status`, `on_sale_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `spu_attribute_value` (
  `id` BIGINT NOT NULL,
  `spu_id` BIGINT NOT NULL,
  `attribute_id` BIGINT NOT NULL,
  `attribute_name` VARCHAR(30) NOT NULL,
  `value_text` VARCHAR(200) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_spu_attr` (`spu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sku` (
  `id` BIGINT NOT NULL,
  `spu_id` BIGINT NOT NULL,
  `spec_signature` VARCHAR(255) NOT NULL,
  `price` BIGINT NOT NULL,
  `stock` INT NOT NULL DEFAULT 0,
  `locked` INT NOT NULL DEFAULT 0,
  `sold` INT NOT NULL DEFAULT 0,
  `created_at` DATETIME(3) NOT NULL,
  `updated_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sku_spec` (`spu_id`, `spec_signature`),
  KEY `idx_sku_spu` (`spu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sku_spec` (
  `id` BIGINT NOT NULL,
  `sku_id` BIGINT NOT NULL,
  `attribute_id` BIGINT NOT NULL,
  `spec_value` VARCHAR(50) NOT NULL,
  `sort` INT NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_sku_spec_sku` (`sku_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `stock_flow` (
  `id` BIGINT NOT NULL,
  `sku_id` BIGINT NOT NULL,
  `change_type` VARCHAR(16) NOT NULL,
  `change_qty` INT NOT NULL,
  `before_stock` INT NOT NULL,
  `after_stock` INT NOT NULL,
  `before_locked` INT NOT NULL,
  `after_locked` INT NOT NULL,
  `before_sold` INT NOT NULL,
  `after_sold` INT NOT NULL,
  `source_type` VARCHAR(16) NOT NULL,
  `source_no` VARCHAR(32) NOT NULL,
  `reason` VARCHAR(64) NOT NULL,
  `created_at` DATETIME(3) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_stock_source` (`source_no`, `sku_id`, `change_type`),
  KEY `idx_stock_sku_created` (`sku_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
