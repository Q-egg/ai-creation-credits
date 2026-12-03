-- 专用空库中的业务基础表。补偿、重放和支付检查表由应用的 schema.sql 创建。
CREATE TABLE IF NOT EXISTS tb_voucher (
    id BIGINT PRIMARY KEY, type INT NOT NULL, status INT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS tb_seckill_voucher (
    voucher_id BIGINT PRIMARY KEY, stock INT NOT NULL,
    begin_time DATETIME NOT NULL, end_time DATETIME NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS tb_voucher_order (
    id BIGINT PRIMARY KEY, voucher_id BIGINT NOT NULL, user_id BIGINT NOT NULL, status INT NOT NULL,
    pay_type INT, create_time DATETIME, pay_time DATETIME, use_time DATETIME,
    refund_time DATETIME, update_time DATETIME
) ENGINE=InnoDB;
