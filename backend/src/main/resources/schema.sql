-- 空库也可直接启动，不依赖旧的本地数据库快照。
CREATE TABLE IF NOT EXISTS tb_credit_account (
  id bigint unsigned NOT NULL AUTO_INCREMENT,
  user_id bigint unsigned NOT NULL,
  available_points bigint unsigned NOT NULL DEFAULT '0',
  frozen_points bigint unsigned NOT NULL DEFAULT '0',
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_credit_account_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_credit_activity (
  id bigint unsigned NOT NULL AUTO_INCREMENT,
  title varchar(80) NOT NULL,
  grant_points int unsigned NOT NULL,
  type tinyint unsigned NOT NULL DEFAULT '0',
  status tinyint unsigned NOT NULL DEFAULT '0',
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  description varchar(240) DEFAULT NULL,
  requires_submission tinyint(1) NOT NULL DEFAULT '0',
  festival tinyint(1) NOT NULL DEFAULT '0',
  cover_image mediumblob,
  cover_format varchar(4) DEFAULT NULL,
  requires_review tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (id),
  CONSTRAINT ck_credit_activity_grant CHECK ((grant_points > 0)),
  CONSTRAINT ck_credit_activity_status CHECK ((status in (0,1))),
  CONSTRAINT ck_credit_activity_type CHECK ((type in (0,1)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_credit_seckill_activity (
  id bigint unsigned NOT NULL AUTO_INCREMENT,
  activity_id bigint unsigned NOT NULL,
  total_stock int unsigned NOT NULL,
  stock int unsigned NOT NULL,
  begin_time datetime(3) NOT NULL,
  end_time datetime(3) NOT NULL,
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_credit_seckill_activity_activity_id (activity_id),
  CONSTRAINT ck_credit_seckill_activity_stock CHECK (((total_stock > 0) and (stock <= total_stock))),
  CONSTRAINT ck_credit_seckill_activity_time CHECK ((begin_time < end_time))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_credit_claim (
  id bigint unsigned NOT NULL,
  activity_id bigint unsigned NOT NULL,
  user_id bigint unsigned NOT NULL,
  grant_points int unsigned NOT NULL,
  status tinyint unsigned NOT NULL DEFAULT '0',
  accept_time datetime(3) NOT NULL,
  grant_time datetime(3) DEFAULT NULL,
  failure_reason varchar(255) DEFAULT NULL,
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_credit_claim_user_id (user_id),
  CONSTRAINT ck_credit_claim_grant CHECK ((grant_points > 0)),
  CONSTRAINT ck_credit_claim_grant_time CHECK ((((status = 1) and (grant_time is not null)) or ((status <> 1) and (grant_time is null)))),
  CONSTRAINT ck_credit_claim_status CHECK ((status in (0,1,2)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_credit_ledger (
  id bigint unsigned NOT NULL AUTO_INCREMENT,
  user_id bigint unsigned NOT NULL,
  biz_id bigint unsigned NOT NULL,
  type tinyint unsigned NOT NULL,
  available_delta bigint NOT NULL,
  frozen_delta bigint NOT NULL,
  available_after bigint unsigned NOT NULL,
  frozen_after bigint unsigned NOT NULL,
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_reward (user_id,type,((case when (type = 7) then biz_id when (type in (8,9)) then 0 end))),
  KEY idx_credit_ledger_user_id (user_id),
  CONSTRAINT ck_credit_ledger_delta_v16 CHECK ((((type in (1,5,7,8,9)) and (available_delta > 0) and (frozen_delta = 0)) or ((type = 2) and (available_delta < 0) and ((available_delta + frozen_delta) = 0)) or ((type = 3) and (available_delta = 0) and (frozen_delta < 0)) or ((type = 4) and (available_delta > 0) and ((available_delta + frozen_delta) = 0)) or ((type = 6) and (available_delta < 0) and (frozen_delta = 0)) or ((type = 10) and (available_delta <> 0) and (frozen_delta = 0))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_image_task (
  id bigint unsigned NOT NULL,
  user_id bigint unsigned NOT NULL,
  project_id bigint unsigned NOT NULL,
  request_id varchar(64) NOT NULL,
  estimate_id varchar(64) DEFAULT NULL,
  root_task_id bigint unsigned DEFAULT NULL,
  retry_source_task_id bigint unsigned DEFAULT NULL,
  model_code varchar(64) NOT NULL,
  prompt varchar(500) NOT NULL,
  cost_points int unsigned NOT NULL,
  complexity_level tinyint unsigned DEFAULT NULL,
  status tinyint unsigned NOT NULL DEFAULT '0',
  provider_task_id varchar(128) DEFAULT NULL,
  result_ref varchar(1024) DEFAULT NULL,
  failure_reason varchar(255) DEFAULT NULL,
  deleted tinyint(1) NOT NULL DEFAULT '0',
  finish_time datetime(3) DEFAULT NULL,
  create_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_time datetime(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  provider_model_name varchar(128) DEFAULT NULL,
  next_dispatch_time datetime(3) DEFAULT NULL,
  aspect_ratio varchar(5) CHARACTER SET ascii NOT NULL DEFAULT '1:1',
  quality varchar(2) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT '1K',
  image_count tinyint unsigned NOT NULL DEFAULT '1',
  reference_points int unsigned NOT NULL DEFAULT '0',
  request_project_id bigint unsigned DEFAULT NULL,
  PRIMARY KEY (id),
  KEY idx_image_task_user_id (user_id),
  KEY idx_image_task_dispatch (status,next_dispatch_time,create_time),
  KEY idx_image_task_root (root_task_id,create_time,id),
  CONSTRAINT ck_image_task_cost CHECK ((cost_points > 0)),
  CONSTRAINT ck_image_task_count CHECK ((image_count between 1 and 4)),
  CONSTRAINT ck_image_task_lifecycle_v13 CHECK ((((status in (0,1,5)) and (finish_time is null)) or ((status in (2,3,4,6)) and (finish_time is not null)))),
  CONSTRAINT ck_image_task_price CHECK (((cost_points > reference_points) and (((cost_points - reference_points) % image_count) = 0))),
  CONSTRAINT ck_image_task_quality CHECK ((quality in ('1K','2K'))),
  CONSTRAINT ck_image_task_ratio CHECK ((aspect_ratio in ('1:1','4:3','3:4','16:9','9:16','3:2','2:3','21:9'))),
  CONSTRAINT ck_image_task_result_v13 CHECK (((status not in (2,6)) or ((result_ref is not null) and (char_length(result_ref) > 0)))),
  CONSTRAINT ck_image_task_status_v13 CHECK (((status in (0,1,2,3,4,5,6)) and ((status <> 6) or (image_count > 1))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 用户与资料表独立建表，保留已有账号以及个人资料接口的返回字段。
CREATE TABLE IF NOT EXISTS tb_user (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    phone VARCHAR(11) NOT NULL,
    password VARCHAR(128) DEFAULT '',
    nick_name VARCHAR(32) DEFAULT '',
    icon VARCHAR(255) DEFAULT '',
    session_version BIGINT UNSIGNED NOT NULL DEFAULT 0,
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS tb_user_info (
    user_id BIGINT UNSIGNED NOT NULL,
    city VARCHAR(64) DEFAULT '',
    introduce VARCHAR(128) DEFAULT NULL,
    fans INT UNSIGNED DEFAULT 0,
    followee INT UNSIGNED DEFAULT 0,
    gender TINYINT UNSIGNED DEFAULT NULL,
    birthday DATE DEFAULT NULL,
    credits INT UNSIGNED DEFAULT 0,
    level TINYINT UNSIGNED DEFAULT 0,
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE IF NOT EXISTS tb_project (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '项目 ID',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '项目所有者 ID',
    name VARCHAR(60) NOT NULL COMMENT '项目名称',
    is_default TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否为默认项目，0 否，1 是',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后更新时间',
    PRIMARY KEY (id),
    KEY idx_project_user_create_time (user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='创作项目';

CREATE TABLE IF NOT EXISTS tb_payment_timeout (
    business VARCHAR(80) NOT NULL,
    order_id BIGINT NOT NULL,
    accepted_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    deliver_at BIGINT NOT NULL,
    retry_at DATETIME(3) NULL,
    PRIMARY KEY (business, order_id),
    KEY idx_payment_timeout_retry (retry_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 保留完成记录用于按来源、订单及超时轮次去重。retry_at 为 NULL 时无需后台处理。
CREATE TABLE IF NOT EXISTS tb_order_dead_letter (
    replay_id VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    source_queue VARCHAR(255) NOT NULL,
    body LONGBLOB NOT NULL,
    state VARCHAR(12) NOT NULL,
    retry_at DATETIME(3) NULL,
    PRIMARY KEY (replay_id),
    KEY idx_order_dead_letter_retry (retry_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 记录重试来源，用于识别同一请求的网络重发。历史任务的来源保持 NULL。
SET @image_retry_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_image_task')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND column_name='retry_source_task_id'),
    'ALTER TABLE tb_image_task ADD COLUMN retry_source_task_id BIGINT UNSIGNED NULL AFTER root_task_id', 'DO 0');
PREPARE image_retry_stmt FROM @image_retry_ddl;
EXECUTE image_retry_stmt;
DEALLOCATE PREPARE image_retry_stmt;

-- 兼容旧版被替换的成品，deleted=1 不再展示。V1.3 重新生成保留原任务和图片。
SET @image_deleted_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_image_task')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND column_name='deleted'),
    'ALTER TABLE tb_image_task ADD COLUMN deleted TINYINT(1) NOT NULL DEFAULT 0 AFTER failure_reason', 'DO 0');
PREPARE image_deleted_stmt FROM @image_deleted_ddl;
EXECUTE image_deleted_stmt;
DEALLOCATE PREPARE image_deleted_stmt;

SET @image_execution_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_image_task')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND column_name='next_dispatch_time'),
    'ALTER TABLE tb_image_task ADD COLUMN provider_model_name VARCHAR(128) NULL, ADD COLUMN next_dispatch_time DATETIME(3) NULL, ADD KEY idx_image_task_dispatch (status, next_dispatch_time, create_time)', 'DO 0');
PREPARE image_execution_stmt FROM @image_execution_ddl;
EXECUTE image_execution_stmt;
DEALLOCATE PREPARE image_execution_stmt;

-- V1.3 一次受理对应一条任务。旧任务沿用 1:1、1K、单张、零参考图费和原 cost_points。
-- 5 仍为结算中，6 为部分成功。result_ref 保留首张成品的对象键，供旧版单图预览。
SET @old_image_checks = (
    SELECT GROUP_CONCAT(CONCAT('DROP CHECK ', constraint_name, ', ') SEPARATOR '')
    FROM information_schema.table_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'tb_image_task' AND constraint_type = 'CHECK'
      AND constraint_name IN ('ck_image_task_status', 'ck_image_task_lifecycle', 'ck_image_task_result')
);
SET @image_v13_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_image_task')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
                    AND table_name='tb_image_task' AND column_name='image_count'),
    CONCAT('ALTER TABLE tb_image_task ', COALESCE(@old_image_checks, ''),
    'ADD COLUMN aspect_ratio VARCHAR(5) CHARACTER SET ascii NOT NULL DEFAULT ''1:1'' COMMENT ''输出宽高比'',
     ADD COLUMN quality VARCHAR(2) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT ''1K'' COMMENT ''画质档位'',
     ADD COLUMN image_count TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT ''本次请求张数，补图时只计缺少的张数'',
     ADD COLUMN reference_points INT UNSIGNED NOT NULL DEFAULT 0 COMMENT ''本次报价包含的参考图总费用'',
     ADD KEY idx_image_task_root (root_task_id, create_time, id),
     ADD CONSTRAINT ck_image_task_ratio CHECK (aspect_ratio IN (''1:1'', ''4:3'', ''3:4'', ''16:9'', ''9:16'', ''3:2'', ''2:3'', ''21:9'')),
     ADD CONSTRAINT ck_image_task_quality CHECK (quality IN (''1K'', ''2K'')),
     ADD CONSTRAINT ck_image_task_count CHECK (image_count BETWEEN 1 AND 4),
     ADD CONSTRAINT ck_image_task_price CHECK (cost_points > reference_points
         AND MOD(cost_points - reference_points, image_count) = 0),
     ADD CONSTRAINT ck_image_task_status_v13 CHECK (status IN (0, 1, 2, 3, 4, 5, 6) AND (status <> 6 OR image_count > 1)),
     ADD CONSTRAINT ck_image_task_lifecycle_v13 CHECK (
         (status IN (0, 1, 5) AND finish_time IS NULL) OR (status IN (2, 3, 4, 6) AND finish_time IS NOT NULL)),
     ADD CONSTRAINT ck_image_task_result_v13 CHECK (
         status NOT IN (2, 6) OR (result_ref IS NOT NULL AND CHAR_LENGTH(result_ref) > 0))'),
    'DO 0');
PREPARE stmt FROM @image_v13_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @credit_activity_description = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_credit_activity')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_credit_activity' AND column_name='description'),
    'ALTER TABLE tb_credit_activity ADD COLUMN description VARCHAR(240) NULL', 'DO 0');
PREPARE stmt FROM @credit_activity_description;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @credit_activity_submission = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_credit_activity')
    AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='tb_credit_activity' AND column_name='requires_submission'),
    'ALTER TABLE tb_credit_activity ADD COLUMN requires_submission TINYINT(1) NOT NULL DEFAULT 0', 'DO 0');
PREPARE stmt FROM @credit_activity_submission;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS tb_credit_activity_participation (
    activity_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    joined_at DATETIME(3) NOT NULL,
    submitted_task_id BIGINT UNSIGNED NULL,
    submitted_at DATETIME(3) NULL,
    PRIMARY KEY (activity_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @image_project_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name = 'tb_image_task'
    )
    AND NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'tb_image_task'
          AND column_name = 'project_id'
    ),
    'ALTER TABLE tb_image_task ADD COLUMN project_id BIGINT UNSIGNED NULL AFTER user_id',
    'DO 0'
);

PREPARE stmt FROM @image_project_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @migrate_projects = EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'tb_image_task'
      AND column_name = 'project_id'
      AND is_nullable = 'YES'
);

-- 老库按账号补齐默认项目，只迁移尚未分组的任务。
START TRANSACTION;
SET @default_projects = IF(@migrate_projects,
    'INSERT INTO tb_project (user_id, name, is_default, create_time, update_time)
     SELECT DISTINCT t.user_id, ''默认项目'', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
     FROM tb_image_task t
     LEFT JOIN tb_project p ON p.user_id = t.user_id AND p.is_default = 1
     WHERE t.project_id IS NULL AND p.id IS NULL', 'DO 0');
PREPARE stmt FROM @default_projects;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @assign_projects = IF(@migrate_projects,
    'UPDATE tb_image_task t JOIN tb_project p ON p.user_id = t.user_id AND p.is_default = 1
     SET t.project_id = p.id WHERE t.project_id IS NULL', 'DO 0');
PREPARE stmt FROM @assign_projects;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
COMMIT;

SET @project_not_null_ddl = IF(@migrate_projects,
    'ALTER TABLE tb_image_task MODIFY COLUMN project_id BIGINT UNSIGNED NOT NULL COMMENT ''所属项目 ID''',
    'DO 0'
);

PREPARE stmt FROM @project_not_null_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


CREATE TABLE IF NOT EXISTS tb_recharge_order (
    id BIGINT UNSIGNED NOT NULL COMMENT '订单ID',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
    request_id VARBINARY(64) NOT NULL COMMENT '客户端请求ID',
    type VARCHAR(20) NOT NULL COMMENT 'MEMBERSHIP会员，POINTS普通充值',
    plan_code VARCHAR(20) DEFAULT NULL COMMENT '会员套餐编码',
    upgrade_period_id BIGINT UNSIGNED NULL COMMENT '升档所属周期订单ID',
    previous_plan_code VARCHAR(20) NULL COMMENT '升档前的套餐',
    title VARCHAR(50) NOT NULL COMMENT '下单时的商品名称',
    amount_fen INT UNSIGNED NOT NULL COMMENT '支付金额，单位分',
    points INT UNSIGNED NOT NULL COMMENT '订单对应点数',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '订单状态',
    pay_deadline DATETIME(3) NOT NULL COMMENT '支付截止时间',
    paid_at DATETIME(3) DEFAULT NULL COMMENT '支付时间',
    refunded_at DATETIME(3) DEFAULT NULL COMMENT '退款时间',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_request (user_id, request_id),
    KEY idx_user_create (user_id, create_time, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员及点数充值订单';

CREATE TABLE IF NOT EXISTS tb_membership_period (
    order_id BIGINT UNSIGNED NOT NULL COMMENT '关联充值订单ID',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '用户ID',
    plan_code VARCHAR(20) NOT NULL COMMENT '会员套餐编码',
    start_time DATETIME(3) NOT NULL COMMENT '计划生效时间',
    end_time DATETIME(3) NOT NULL COMMENT '周期结束时间',
    activated_at DATETIME(3) DEFAULT NULL COMMENT '实际生效及发点时间',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (order_id),
    KEY idx_user_period (user_id, start_time, end_time),
    KEY idx_activation (activated_at, start_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会员周期表';

-- 按字节区分请求 ID 的大小写和末尾空格，与生图的幂等规则一致。
SET @request_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
            AND table_name='tb_recharge_order' AND column_name='request_id' AND data_type='varchar'),
    'ALTER TABLE tb_recharge_order MODIFY request_id VARBINARY(64) NOT NULL COMMENT ''客户端请求ID''', 'DO 0');
PREPARE stmt FROM @request_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 已有订单表补齐升档快照。普通充值和整月订单均为 NULL。
SET @upgrade_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
            AND table_name='tb_recharge_order' AND column_name='upgrade_period_id'),
    'DO 0', 'ALTER TABLE tb_recharge_order ADD COLUMN upgrade_period_id BIGINT UNSIGNED NULL,
             ADD COLUMN previous_plan_code VARCHAR(20) NULL');
PREPARE stmt FROM @upgrade_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 新增报价编号
SET @estimate_ddl = IF(
    NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'tb_image_task'
          AND column_name = 'estimate_id'
    ),
    'ALTER TABLE tb_image_task ADD COLUMN estimate_id VARCHAR(64) NULL AFTER request_id',
    'DO 0'
);

PREPARE stmt FROM @estimate_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 新增复杂度等级
SET @complexity_ddl = IF(
    NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'tb_image_task'
          AND column_name = 'complexity_level'
    ),
    'ALTER TABLE tb_image_task ADD COLUMN complexity_level TINYINT UNSIGNED NULL AFTER cost_points',
    'DO 0'
);

PREPARE stmt FROM @complexity_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


-- 扩展点数流水约束，支持充值到账和退款扣回
SET @ledger_ddl = IF(
        EXISTS (
            SELECT 1 FROM information_schema.table_constraints
            WHERE constraint_schema = DATABASE()
              AND table_name = 'tb_credit_ledger'
              AND constraint_name = 'ck_credit_ledger_delta'
        ),
        'ALTER TABLE tb_credit_ledger
            DROP CHECK ck_credit_ledger_delta,
            ADD CONSTRAINT ck_credit_ledger_delta_v12 CHECK (
                (type IN (1, 5) AND available_delta > 0 AND frozen_delta = 0)
                OR (type = 2 AND available_delta < 0 AND available_delta + frozen_delta = 0)
                OR (type = 3 AND available_delta = 0 AND frozen_delta < 0)
                OR (type = 4 AND available_delta > 0 AND available_delta + frozen_delta = 0)
                OR (type = 6 AND available_delta < 0 AND frozen_delta = 0)
            )',
        'DO 0'
                  );

PREPARE stmt FROM @ledger_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- V1.3 仅生成成品有 task_id，上传素材不进入资产列表。output_no 为本次成功成品的顺序。
CREATE TABLE IF NOT EXISTS tb_image_file (
    id BIGINT UNSIGNED NOT NULL COMMENT '图片 ID，首张成品沿用任务 ID',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '上传者或生成任务所有者',
    task_id BIGINT UNSIGNED NULL COMMENT '产出该图的任务，上传素材为 NULL',
    output_no TINYINT UNSIGNED NULL COMMENT '任务内成品序号 1 至 4，上传素材为 NULL',
    object_key VARCHAR(1024) NOT NULL COMMENT '私有 OSS 对象键',
    expires_at DATETIME(3) NULL COMMENT '未使用上传素材的清理时间，任务引用后置空',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_image_file_output (task_id, output_no),
    KEY idx_image_file_user_time (user_id, create_time, id),
    KEY idx_image_file_expiry (expires_at, id),
    CONSTRAINT ck_image_file_source CHECK (
        (task_id IS NULL AND output_no IS NULL)
        OR (task_id IS NOT NULL AND output_no IS NOT NULL AND output_no BETWEEN 1 AND 4
            AND expires_at IS NULL AND (output_no <> 1 OR id = task_id))
    ),
    CONSTRAINT ck_image_file_key CHECK (CHAR_LENGTH(object_key) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='上传素材与生成成品';

-- 主键同时限制每个任务最多三个参考位置，同一图片可供多个任务复用。
CREATE TABLE IF NOT EXISTS tb_image_task_reference (
    task_id BIGINT UNSIGNED NOT NULL COMMENT '使用该参考图的任务',
    reference_no TINYINT UNSIGNED NOT NULL COMMENT '提示词中图一至图三的顺序',
    file_id BIGINT UNSIGNED NOT NULL COMMENT '本人的上传素材或成品 ID',
    PRIMARY KEY (task_id, reference_no),
    KEY idx_image_reference_file (file_id),
    CONSTRAINT ck_image_reference_no CHECK (reference_no BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='生图任务的有序参考图';

-- 投稿同时保留任务和具体图片，兼容旧版只提交任务 ID 的写入。
SET @submission_image_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
            AND table_name='tb_credit_activity_participation' AND column_name='submitted_image_id'),
    'DO 0', 'ALTER TABLE tb_credit_activity_participation
        ADD COLUMN submitted_image_id BIGINT UNSIGNED NULL COMMENT ''所选成品 ID'' AFTER submitted_task_id,
        ADD CONSTRAINT ck_activity_submission_image CHECK (submitted_image_id IS NULL OR submitted_task_id IS NOT NULL)');
PREPARE stmt FROM @submission_image_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 旧成品 ID 与原资产 ID 一致。只补缺失记录，保留原图路径和资产时间，不恢复旧版已删除的图片。
START TRANSACTION;
INSERT INTO tb_image_file (id, user_id, task_id, output_no, object_key, create_time)
SELECT t.id, t.user_id, t.id, 1, t.result_ref, t.create_time
FROM tb_image_task t
LEFT JOIN tb_image_file f ON f.id = t.id
WHERE t.status = 2 AND t.deleted = 0 AND t.image_count = 1 AND t.result_ref IS NOT NULL AND t.result_ref <> ''
  AND f.id IS NULL;

UPDATE tb_credit_activity_participation p
JOIN tb_image_task t ON t.id = p.submitted_task_id AND t.user_id = p.user_id
JOIN tb_image_file f ON f.task_id = t.id AND f.output_no = 1 AND f.user_id = p.user_id
SET p.submitted_image_id = f.id
WHERE p.submitted_image_id IS NULL AND t.image_count = 1 AND t.status = 2 AND t.deleted = 0;
COMMIT;

-- V1.4 项目与单张成品独立回收，不修改任务、成品顺序与账务。
CREATE TABLE IF NOT EXISTS tb_project_asset (
    project_id BIGINT UNSIGNED NOT NULL,
    asset_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (project_id, asset_id),
    KEY idx_project_asset_image (asset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作品额外加入的项目';

SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_project' AND column_name = 'starred'),
    'DO 0', 'ALTER TABLE tb_project ADD COLUMN starred TINYINT(1) NOT NULL DEFAULT 0, ADD COLUMN group_name VARCHAR(15) NULL, ADD COLUMN opened_at DATETIME(3) NULL, ADD COLUMN trashed TINYINT(1) NOT NULL DEFAULT 0');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_file' AND column_name = 'favorite'),
    'DO 0', 'ALTER TABLE tb_image_file ADD COLUMN favorite TINYINT(1) NOT NULL DEFAULT 0, ADD COLUMN trashed TINYINT(1) NOT NULL DEFAULT 0, ADD COLUMN category VARCHAR(16) NULL');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_credit_activity' AND column_name = 'festival'),
    'DO 0', 'ALTER TABLE tb_credit_activity ADD COLUMN festival TINYINT(1) NOT NULL DEFAULT 0');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 7 签到按北京时间日期去重，8 注册和 9 首次成功各限一次。其余流水沿用原约束。
SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.table_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'tb_credit_ledger'
      AND constraint_name = 'ck_credit_ledger_delta_v12'),
    'ALTER TABLE tb_credit_ledger DROP CHECK ck_credit_ledger_delta_v12,
     ADD CONSTRAINT ck_credit_ledger_delta_v14 CHECK (
         (type IN (1, 5, 7, 8, 9) AND available_delta > 0 AND frozen_delta = 0)
         OR (type = 2 AND available_delta < 0 AND available_delta + frozen_delta = 0)
         OR (type = 3 AND available_delta = 0 AND frozen_delta < 0)
         OR (type = 4 AND available_delta > 0 AND available_delta + frozen_delta = 0)
         OR (type = 6 AND available_delta < 0 AND frozen_delta = 0)
     ),
     ADD UNIQUE KEY uk_user_reward (user_id, type, (CASE WHEN type = 7 THEN biz_id WHEN type IN (8, 9) THEN 0 END))',
    'DO 0');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 成品序号保留用于历史与补图计数。彻底删除后立即禁止访问，后台重试清理 OSS。
SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_file' AND column_name = 'purged'),
    'DO 0', 'ALTER TABLE tb_image_file ADD COLUMN purged TINYINT(1) NOT NULL DEFAULT 0,
     ADD COLUMN purge_due DATETIME(3) NULL, ADD KEY idx_image_purge_due (purge_due)');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 项目彻底删除后任务迁到默认项目，仍按提交时的项目识别原请求重发。
SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_task' AND column_name = 'request_project_id'),
    'DO 0', 'ALTER TABLE tb_image_task ADD COLUMN request_project_id BIGINT UNSIGNED NULL');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 密码和会话版本在同一条 UPDATE 中修改，版本 0 兼容升级前签发的登录令牌。
SET @v14 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_user' AND column_name = 'session_version'),
    'DO 0', 'ALTER TABLE tb_user ADD COLUMN session_version BIGINT UNSIGNED NOT NULL DEFAULT 0');
PREPARE stmt FROM @v14;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- V1.5 运营图片与所属记录一同写入。列表只读取格式，原图按需读取。
SET @activity_cover = IF(EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='tb_credit_activity' AND column_name='cover_image'),
    'DO 0', 'ALTER TABLE tb_credit_activity ADD COLUMN cover_image MEDIUMBLOB NULL, ADD COLUMN cover_format VARCHAR(4) NULL');
PREPARE stmt FROM @activity_cover;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS tb_studio_content (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    kind VARCHAR(12) NOT NULL,
    title VARCHAR(80) NOT NULL,
    body VARCHAR(4000) NOT NULL,
    category VARCHAR(16) NULL,
    activity_id BIGINT UNSIGNED NULL,
    default_image VARCHAR(128) NULL,
    cover_image MEDIUMBLOB NULL,
    cover_format VARCHAR(4) NULL,
    sort_order INT UNSIGNED NOT NULL DEFAULT 0,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_content_order (kind, sort_order, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- V1.6 管理端。旧活动默认投稿后直接领点，只有开启人工审核的活动需要通过后领取。
SET @v16 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_user' AND column_name = 'banned'),
    'DO 0', 'ALTER TABLE tb_user ADD COLUMN banned TINYINT(1) NOT NULL DEFAULT 0');
PREPARE stmt FROM @v16;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v16 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_credit_activity' AND column_name = 'requires_review'),
    'DO 0', 'ALTER TABLE tb_credit_activity ADD COLUMN requires_review TINYINT(1) NOT NULL DEFAULT 0');
PREPARE stmt FROM @v16;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v16 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_credit_activity_participation' AND column_name = 'review_status'),
    'DO 0', 'ALTER TABLE tb_credit_activity_participation ADD COLUMN review_status VARCHAR(10) NULL, ADD COLUMN review_note VARCHAR(200) NULL, ADD COLUMN reviewed_at DATETIME(3) NULL, ADD COLUMN submission_version INT UNSIGNED NOT NULL DEFAULT 0');
PREPARE stmt FROM @v16;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v16 = IF(EXISTS (SELECT 1 FROM information_schema.table_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'tb_credit_ledger'
      AND constraint_name = 'ck_credit_ledger_delta_v14'),
    'ALTER TABLE tb_credit_ledger DROP CHECK ck_credit_ledger_delta_v14,
     ADD CONSTRAINT ck_credit_ledger_delta_v16 CHECK (
         (type IN (1, 5, 7, 8, 9) AND available_delta > 0 AND frozen_delta = 0)
         OR (type = 2 AND available_delta < 0 AND available_delta + frozen_delta = 0)
         OR (type = 3 AND available_delta = 0 AND frozen_delta < 0)
         OR (type = 4 AND available_delta > 0 AND available_delta + frozen_delta = 0)
         OR (type = 6 AND available_delta < 0 AND frozen_delta = 0)
         OR (type = 10 AND available_delta <> 0 AND frozen_delta = 0)
     )', 'DO 0');
PREPARE stmt FROM @v16;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS tb_membership_plan (
    plan_code VARCHAR(20) NOT NULL PRIMARY KEY,
    name VARCHAR(24) NOT NULL,
    monthly_fee_fen INT NOT NULL,
    gift_points INT NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    CONSTRAINT ck_plan_price CHECK (monthly_fee_fen > 0 AND gift_points > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO tb_membership_plan(plan_code, name, monthly_fee_fen, gift_points) VALUES
    ('light','轻享会员',2900,4000), ('creator','创作会员',5900,10000), ('pro','专业会员',12900,23000)
ON DUPLICATE KEY UPDATE plan_code = plan_code;

CREATE TABLE IF NOT EXISTS tb_console_account (
    account VARCHAR(32) NOT NULL PRIMARY KEY,
    password_hash VARCHAR(128) NULL,
    session_version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO tb_console_account(account) VALUES ('admin') ON DUPLICATE KEY UPDATE account = account;

CREATE TABLE IF NOT EXISTS tb_admin_log (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    actor VARCHAR(48) NOT NULL,
    action VARCHAR(32) NOT NULL,
    target VARCHAR(80) NOT NULL,
    detail VARCHAR(512) NOT NULL,
    request_id VARBINARY(64) NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_admin_request(request_id),
    KEY idx_admin_log_time(create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 秒杀恢复按状态和主键翻页，库存回源按活动统计待发放单。
SET @claim_indexes = IF(
    EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='tb_credit_claim')
    AND NOT EXISTS (SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
        AND table_name='tb_credit_claim' AND index_name='idx_claim_status_id'),
    'ALTER TABLE tb_credit_claim ADD INDEX idx_claim_status_id (status, id),
        ADD INDEX idx_claim_activity_status (activity_id, status, user_id)', 'DO 0');
PREPARE stmt FROM @claim_indexes;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- V2.0 个人封面、作品名称、图片归属与活动展示。
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_user_info' AND column_name = 'cover'),
    'DO 0', 'ALTER TABLE tb_user_info ADD COLUMN cover VARCHAR(128) NULL');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_task' AND column_name = 'title'),
    'DO 0', 'ALTER TABLE tb_image_task ADD COLUMN title VARCHAR(80) NULL,
    ADD COLUMN imported TINYINT(1) NOT NULL DEFAULT 0');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_file' AND column_name = 'content_id'),
    'DO 0', 'ALTER TABLE tb_image_file ADD COLUMN title VARCHAR(80) NULL,
    ADD COLUMN content_id BIGINT UNSIGNED NULL,
    ADD UNIQUE KEY uk_owner_content (user_id, content_id)');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_credit_activity' AND column_name = 'default_image'),
    'DO 0', 'ALTER TABLE tb_credit_activity ADD COLUMN default_image VARCHAR(128) NULL,
    ADD COLUMN featured TINYINT(1) NOT NULL DEFAULT 0,
    ADD COLUMN prior_participants INT UNSIGNED NOT NULL DEFAULT 0');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_studio_content' AND column_name = 'presentation'),
    'DO 0', 'ALTER TABLE tb_studio_content ADD COLUMN presentation JSON NULL,
    ADD COLUMN prior_likes INT UNSIGNED NOT NULL DEFAULT 0');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 一条记录表示一个账号对一件公开作品的一次有效点赞或收藏，取消时删除对应记录。
CREATE TABLE IF NOT EXISTS tb_content_reaction (
    content_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    kind VARCHAR(8) NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (content_id, user_id, kind),
    KEY idx_reaction_user (user_id, kind),
    CONSTRAINT ck_reaction_kind CHECK (kind IN ('LIKE', 'SAVE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 排队撤销是终态。消费者已接手的任务不允许走撤销路径。
SET @v20 = IF(EXISTS (
    SELECT 1 FROM information_schema.table_constraints
    WHERE constraint_schema = DATABASE() AND table_name = 'tb_image_task'
          AND constraint_name = 'ck_image_task_status_v13'),
    'ALTER TABLE tb_image_task DROP CHECK ck_image_task_status_v13, DROP CHECK ck_image_task_lifecycle_v13,
        ADD CONSTRAINT ck_image_task_status_v20 CHECK (
            status IN (0,1,2,3,4,5,6,7) AND (status <> 6 OR image_count > 1)),
        ADD CONSTRAINT ck_image_task_lifecycle_v20 CHECK (
            (status IN (0,1,5) AND finish_time IS NULL) OR
            (status IN (2,3,4,6,7) AND finish_time IS NOT NULL))',
    'DO 0');
PREPARE stmt FROM @v20;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- V2.1 社区。旧账号和后续新账号通过同一分配器补齐公开号码，内部关联始终使用 user_id。
SET @v21 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_user' AND column_name = 'public_no'),
    'DO 0', 'ALTER TABLE tb_user ADD COLUMN public_no INT UNSIGNED NULL,
    ADD UNIQUE KEY uk_user_public_no (public_no),
    ADD CONSTRAINT ck_user_public_no CHECK (public_no BETWEEN 100000000 AND 999999999)');
PREPARE stmt FROM @v21;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @v21 = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'tb_image_file' AND column_name = 'favorite_at'),
    'DO 0', 'ALTER TABLE tb_image_file ADD COLUMN favorite_at DATETIME(3) NULL');
PREPARE stmt FROM @v21;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 一行只表示一个方向。seen_at 是我查看作者更新的时间，notified 表示作者已读关注通知。
CREATE TABLE IF NOT EXISTS tb_follow (
    user_id BIGINT UNSIGNED NOT NULL,
    author_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    seen_at DATETIME(3) NULL,
    notified BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (user_id, author_id),
    KEY idx_fans (author_id, notified, created_at),
    CONSTRAINT ck_follow_other CHECK (user_id <> author_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_user_block (
    user_id BIGINT UNSIGNED NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id, target_id),
    KEY idx_block_target (target_id, user_id),
    CONSTRAINT ck_block_other CHECK (user_id <> target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_user_privacy (
    user_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('FOLLOWING','FANS','LIKE','SAVE') NOT NULL,
    visibility ENUM('PUBLIC','FRIENDS','SELF','EXCEPT') NOT NULL,
    PRIMARY KEY (user_id, kind)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_privacy_exclude (
    user_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('FOLLOWING','FANS','LIKE','SAVE') NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (user_id, kind, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 发布作品与运营模板使用独立的权限和生命周期。置顶只保存顺序，展示限额按作者当前套餐计算。
CREATE TABLE IF NOT EXISTS tb_post (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    author_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(20) NOT NULL,
    body VARCHAR(1000) NOT NULL DEFAULT '',
    topics VARCHAR(400) NOT NULL DEFAULT '',
    category VARCHAR(16) NOT NULL,
    visibility ENUM('PUBLIC','FRIENDS','SELF','EXCEPT') NOT NULL DEFAULT 'PUBLIC',
    show_prompt BOOLEAN NOT NULL DEFAULT TRUE,
    allow_remix BOOLEAN NOT NULL DEFAULT TRUE,
    allow_download BOOLEAN NOT NULL DEFAULT FALSE,
    pin_order INT UNSIGNED NULL,
    published_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    edited_at DATETIME(3) NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    KEY idx_post_author (author_id, deleted, published_at, id),
    KEY idx_post_feed (deleted, category, published_at, id),
    KEY idx_post_pins (author_id, deleted, pin_order),
    CONSTRAINT ck_post_remix CHECK (show_prompt OR NOT allow_remix)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 图片编号在同一篇内不随排序改变。同一份原始资产可以关联多篇，发布用词逐图保存。
CREATE TABLE IF NOT EXISTS tb_post_image (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    post_id BIGINT UNSIGNED NOT NULL,
    asset_id BIGINT UNSIGNED NOT NULL,
    position TINYINT UNSIGNED NOT NULL,
    display_prompt VARCHAR(500) NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uk_post_asset (post_id, asset_id),
    KEY idx_asset_posts (asset_id, post_id),
    CONSTRAINT ck_post_position CHECK (position BETWEEN 0 AND 9)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_post_exclude (
    post_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (post_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_post_draft (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    document JSON NOT NULL,
    revision INT UNSIGNED NOT NULL DEFAULT 1,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_draft_owner (user_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_post_reaction (
    user_id BIGINT UNSIGNED NOT NULL,
    post_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('LIKE','SAVE','DISMISS') NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    notified BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (user_id, post_id, kind),
    KEY idx_post_reaction (post_id, kind, notified),
    KEY idx_user_reaction (user_id, kind, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_post_view (
    post_id BIGINT UNSIGNED NOT NULL,
    viewer VARCHAR(40) CHARACTER SET ascii NOT NULL,
    view_day DATE NOT NULL,
    PRIMARY KEY (post_id, viewer, view_day),
    KEY idx_viewer (viewer, view_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 关联首次发起同款的任务组。只有该组第一次产出图片才记为成功。
CREATE TABLE IF NOT EXISTS tb_post_remix (
    task_id BIGINT UNSIGNED NOT NULL,
    image_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    completed_at DATETIME(3) NULL,
    PRIMARY KEY (task_id),
    KEY idx_remix_image (image_id, completed_at, user_id),
    KEY idx_remix_user (user_id, completed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_search_history (
    user_id BIGINT UNSIGNED NOT NULL,
    term VARCHAR(80) NOT NULL,
    searched_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, term),
    KEY idx_recent_search (searched_at, term)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 每人维护自己的会话状态。删除会话和清空只影响一侧，不能抹去发送资格的判断依据。
CREATE TABLE IF NOT EXISTS tb_chat_member (
    user_id BIGINT UNSIGNED NOT NULL,
    peer_id BIGINT UNSIGNED NOT NULL,
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    muted BOOLEAN NOT NULL DEFAULT FALSE,
    hidden BOOLEAN NOT NULL DEFAULT FALSE,
    read_through BIGINT UNSIGNED NOT NULL DEFAULT 0,
    cleared_through BIGINT UNSIGNED NOT NULL DEFAULT 0,
    last_id BIGINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (user_id, peer_id),
    KEY idx_inbox (user_id, hidden, pinned, last_id),
    CONSTRAINT ck_chat_other CHECK (user_id <> peer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_chat_message (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    sender_id BIGINT UNSIGNED NOT NULL,
    recipient_id BIGINT UNSIGNED NOT NULL,
    kind ENUM('TEXT','EMOJI','PHOTO','ASSET','POST') NOT NULL,
    body VARCHAR(2000) NULL,
    post_id BIGINT UNSIGNED NULL,
    picture MEDIUMBLOB NULL,
    sent_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    recalled BOOLEAN NOT NULL DEFAULT FALSE,
    sender_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    recipient_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (id),
    KEY idx_chat_pair (sender_id, recipient_id, id),
    KEY idx_chat_received (recipient_id, sender_id, id),
    KEY idx_shared_post (post_id),
    CONSTRAINT ck_message_other CHECK (sender_id <> recipient_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 生图调度。0 排队，1 改写/提交/查询，5 接收成品。租约只限制本次执行者。
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND column_name='work_version'),
    'DO 0', 'ALTER TABLE tb_image_task
      ADD COLUMN work_version BIGINT NOT NULL DEFAULT 0,
      ADD COLUMN lease_until DATETIME(3) NULL,
      ADD COLUMN recovery_until DATETIME(3) NULL,
      ADD COLUMN submitted_at DATETIME(3) NULL,
      ADD COLUMN poll_failures INT UNSIGNED NOT NULL DEFAULT 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 旧版运行中却没有任务号的请求可能已付费，不能自动再次提交。
UPDATE tb_image_task SET submitted_at = create_time
WHERE status = 1 AND work_version = 0 AND submitted_at IS NULL;
UPDATE tb_image_task SET recovery_until = COALESCE(next_dispatch_time, CURRENT_TIMESTAMP(3))
WHERE status = 5 AND recovery_until IS NULL;

CREATE TABLE IF NOT EXISTS tb_image_transfer (
    task_id BIGINT UNSIGNED NOT NULL,
    source_no TINYINT UNSIGNED NOT NULL COMMENT '供应商返回的原始顺序',
    file_id BIGINT UNSIGNED NOT NULL COMMENT '转存对象的固定编号',
    status TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '0待下载 1待确认上传 2已保存 3到期未交付',
    object_key VARCHAR(1024) NULL,
    content_hash CHAR(64) CHARACTER SET ascii NULL,
    attempts INT UNSIGNED NOT NULL DEFAULT 0,
    next_retry_time DATETIME(3) NULL,
    failure_reason VARCHAR(255) NULL,
    PRIMARY KEY (task_id, source_no),
    UNIQUE KEY uk_transfer_file (file_id),
    CONSTRAINT ck_transfer_source CHECK (source_no BETWEEN 1 AND 4),
    CONSTRAINT ck_transfer_status CHECK (status BETWEEN 0 AND 3),
    CONSTRAINT ck_transfer_object CHECK (status NOT IN (1,2) OR (object_key IS NOT NULL AND content_hash IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 首个成功的供应商序号可能不是 1。只在首图改用任务 ID 时保留对象原编号。
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tb_image_file' AND column_name='storage_id'),
    'DO 0', 'ALTER TABLE tb_image_file ADD COLUMN storage_id BIGINT UNSIGNED NULL,
      ADD CONSTRAINT ck_storage_alias CHECK (storage_id IS NULL OR (task_id IS NOT NULL AND id=task_id AND output_no=1))');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 旧库重复数据保留原编号、金额、时间。每组最小 ID 占用唯一键，其余仅标记为历史冲突。
-- 新记录默认参与防重，对账仍读取全部记录，不能把历史冲突当成正常重发。
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND column_name='request_guard'),
    'DO 0', 'ALTER TABLE tb_image_task ADD COLUMN request_guard TINYINT NULL DEFAULT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @need_request_key = NOT EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND index_name='uk_image_request');
SET @ddl = IF(@need_request_key, 'UPDATE tb_image_task t JOIN (
    SELECT user_id, CAST(request_id AS BINARY) AS rid, MIN(id) AS first_id
    FROM tb_image_task GROUP BY user_id, CAST(request_id AS BINARY) HAVING COUNT(*)>1
) d ON d.user_id=t.user_id AND d.rid=CAST(t.request_id AS BINARY)
SET t.request_guard=NULL, t.update_time=t.update_time WHERE t.id!=d.first_id', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF(@need_request_key, 'ALTER TABLE tb_image_task ADD UNIQUE KEY uk_image_request
    (user_id, (CAST(request_id AS BINARY)), request_guard)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tb_credit_ledger' AND column_name='image_guard'),
    'DO 0', 'ALTER TABLE tb_credit_ledger ADD COLUMN image_guard TINYINT NULL DEFAULT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @need_ledger_key = NOT EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='tb_credit_ledger' AND index_name='uk_image_ledger');
SET @ddl = IF(@need_ledger_key, 'UPDATE tb_credit_ledger l JOIN (
    SELECT biz_id, type, MIN(id) AS first_id FROM tb_credit_ledger
    WHERE type IN (2,3,4) GROUP BY biz_id,type HAVING COUNT(*)>1
) d ON d.biz_id=l.biz_id AND d.type=l.type
SET l.image_guard=NULL, l.update_time=l.update_time WHERE l.id!=d.first_id', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
SET @ddl = IF(@need_ledger_key, 'ALTER TABLE tb_credit_ledger ADD UNIQUE KEY uk_image_ledger
    (type, (CASE WHEN type IN (2,3,4) THEN biz_id END), image_guard)', 'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS tb_image_reconciliation (
    user_id BIGINT UNSIGNED NOT NULL,
    task_id BIGINT UNSIGNED NOT NULL COMMENT '0 表示账户差异',
    issue VARCHAR(32) NOT NULL,
    task_status TINYINT NULL,
    expected BIGINT NOT NULL,
    actual BIGINT NOT NULL,
    difference BIGINT GENERATED ALWAYS AS (actual - expected) STORED,
    checked_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, task_id, issue)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='当前需人工核查的生图与账户差异';

-- 每次上游调用按 UTC 自然日预留一次。未知结果仍占用预算，不能因 Redis 丢失而重复放行。
CREATE TABLE IF NOT EXISTS tb_model_budget (
    budget_day DATE NOT NULL,
    scope VARCHAR(160) NOT NULL,
    used_calls INT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (budget_day,scope)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS tb_model_call (
    call_id VARCHAR(48) CHARACTER SET ascii NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    task_id BIGINT UNSIGNED NULL,
    scope VARCHAR(160) NOT NULL,
    budget_day DATE NOT NULL,
    state ENUM('RESERVED','UNKNOWN','CONFIRMED','RELEASED') NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (call_id),
    KEY idx_model_task (task_id),
    KEY idx_model_review (state,budget_day,scope)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 作品内容或作者昵称变化后，索引版本落后的作品由检索服务异步更新。
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='tb_post' AND column_name='search_version'),
    'DO 0', 'ALTER TABLE tb_post ADD COLUMN search_version BIGINT NOT NULL DEFAULT 1,
        ADD COLUMN indexed_version BIGINT NOT NULL DEFAULT 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 列表派生图按对象键复用，不随资产列表或任务详情读出。空记录是有期限的生成占位。
CREATE TABLE IF NOT EXISTS tb_image_thumbnail (
    object_key VARCHAR(160) COLLATE utf8mb4_bin NOT NULL,
    jpeg MEDIUMBLOB NULL,
    retry_at DATETIME(3) NULL,
    PRIMARY KEY (object_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='tb_image_file' AND index_name='idx_image_object'),
    'DO 0', 'ALTER TABLE tb_image_file ADD INDEX idx_image_object (object_key(160), purged)');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 仅保留待复核的对象。source 为上传回执标记或转存来源，etag 用于桶清查发现的历史对象。
CREATE TABLE IF NOT EXISTS tb_image_cleanup (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    bucket VARCHAR(128) NOT NULL,
    object_key VARCHAR(160) NOT NULL,
    source VARCHAR(64) NULL,
    content_hash CHAR(64) NULL,
    etag VARCHAR(128) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    due_at DATETIME(3) NOT NULL,
    attempts INT UNSIGNED NOT NULL DEFAULT 0,
    UNIQUE KEY uk_cleanup_object (bucket, object_key),
    KEY idx_cleanup_due (bucket, due_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

-- 按对象键复核时，避免逐个对象扫描全部任务和单图记录。
SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='tb_image_task' AND index_name='idx_task_result_ref'),
    'DO 0', 'ALTER TABLE tb_image_task ADD INDEX idx_task_result_ref (result_ref(160))');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(EXISTS (SELECT 1 FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='tb_image_transfer' AND index_name='idx_transfer_object'),
    'DO 0', 'ALTER TABLE tb_image_transfer ADD INDEX idx_transfer_object (object_key(160))');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
