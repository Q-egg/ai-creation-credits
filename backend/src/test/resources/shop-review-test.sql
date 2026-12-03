DROP TABLE IF EXISTS tb_shop_review;
DROP TABLE IF EXISTS tb_shop;
DROP TABLE IF EXISTS tb_user;
CREATE TABLE tb_shop (
    id BIGINT PRIMARY KEY, name VARCHAR(128), type_id BIGINT, images VARCHAR(1024),
    area VARCHAR(128), address VARCHAR(255), x DOUBLE, y DOUBLE, avg_price BIGINT,
    sold INT, comments INT, score INT, open_hours VARCHAR(32), create_time TIMESTAMP, update_time TIMESTAMP
);
CREATE TABLE tb_shop_review (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, shop_id BIGINT NOT NULL, user_id BIGINT NOT NULL,
    score INT NOT NULL, content VARCHAR NOT NULL, create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);
CREATE TABLE tb_user (id BIGINT PRIMARY KEY, nick_name VARCHAR(64), icon VARCHAR(256));
INSERT INTO tb_shop (id, score, comments) VALUES (1, 45, 7);
INSERT INTO tb_user VALUES (17, '小林', '');
