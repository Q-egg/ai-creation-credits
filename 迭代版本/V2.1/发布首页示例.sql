-- 仅适用于已执行 V2.1 schema.sql 的本地 V2.0 示例库。
-- 固定映射沿用本地社区示例的 15 位署名作者。仅新增记录，绝不改挂原账号的任务或资产。
-- 由 mysql 批处理执行，遇到唯一键冲突即中止并回滚。已发布或已撤下的编号不再导入。
SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TEMPORARY TABLE home_examples (
    post_id BIGINT PRIMARY KEY, author_id BIGINT UNIQUE, public_no INT, author_name VARCHAR(32),
    title VARCHAR(20), file_key VARCHAR(128), city VARCHAR(64), intro VARCHAR(128),
    cover VARCHAR(128), age_minutes INT
);
INSERT INTO home_examples VALUES
(22001, 31001, 471962847, '阿晴的相册', '窗边人像，试了下老相机的颜色', 'recent-templates/window-portrait.webp',
 '厦门', '慢慢拍照，慢慢生活。', '/imgs/recent-templates/future-library.webp', 1229),
(22002, 31002, 417094637, '橘子汽水', '春天一定要去趟江南', 'spring/canal-blossom.webp',
 '苏州', '沿着河岸，找一找水里的春天。', '/imgs/community/lightroom.webp', 1923),
(22003, 31003, 380354338, '一碗小米粥', '林间萤火', 'redesign/forest-fireflies.webp',
 '成都', '用画笔讲一些小故事。', '/imgs/community/roof.webp', 2759),
(22004, 31004, 397747712, '木森', '早上六点，湖面的雾还没散', 'spring/mist-lake.webp',
 '大理', '住在山脚下，看云来来去去。', '/imgs/spring/spring-panorama.webp', 4640),
(22005, 31005, 564055114, '陈屿', '下雨的夜晚，适合拍一部电影', 'recent-templates/neon-umbrella.webp',
 '上海', '拍雨，拍光，拍下电影散场后的街道。', '/imgs/redesign/summer-coast.webp', 216),
(22006, 31006, 448553350, 'Kiki', '一张纸能折出什么', 'redesign/home-hero.webp',
 '杭州', '纸、铅笔和没有标准答案的练习。', '/imgs/community/blue-coast.webp', 4806),
(22007, 31007, 204179371, '小满画画', '想把这个夏天画下来', 'redesign/summer-coast.webp',
 '青岛', '对所有蓝色心动。', '/imgs/community/ginkgo.webp', 3435),
(22008, 31008, 190828715, '山有木', '凭记忆画了小时候住过的那条街', 'redesign/jiangnan-ink.webp',
 '重庆', '记录正在消失的老街。', '/imgs/recent-templates/cloud-castle.webp', 4441),
(22009, 31009, 304649539, '有一只猫', '四月的人像练习', 'spring/blossom-portrait.webp',
 '南京', '人像与自然光练习册。', '/imgs/spring/mist-lake.webp', 3770),
(22010, 31010, 483179039, '一间工作室', '好想在这样的图书馆自习', 'recent-templates/future-library.webp',
 '北京', '用建筑讲故事。', '/imgs/recent-templates/desert-dancer.webp', 2591),
(22011, 31011, 453243739, '小周同学', '一小枝春天', 'spring/cherry-sprig.webp',
 '广州', '春天的相册，四季都在更新。', '/imgs/community/coffee.webp', 4267),
(22012, 31012, 306575646, '千山', '山月', 'spring/moonlit-ridge.webp',
 '昆明', '去远一点的山里。', '/imgs/recent-templates/salt-arch.webp', 3956),
(22013, 31013, 109971021, '野生小鹿', '红裙子在沙漠里拍也太好看了', 'recent-templates/desert-dancer.webp',
 '敦煌', '喜欢风和所有热烈的颜色。', '/imgs/recent-templates/window-portrait.webp', 4110),
(22014, 31014, 393259004, '林子里', '想在这间小木屋住到秋天结束', 'recent-templates/autumn-cabin.webp',
 '林芝', '住在林子里的人。', '/imgs/recent-templates/future-library.webp', 3273),
(22015, 31015, 727487112, '迟暮', '穿过云层的列车', 'recent-templates/sky-traffic.webp',
 '杭州', '城市之间的旅人。', '/imgs/community/lightroom.webp', 3624);

START TRANSACTION;
CREATE TEMPORARY TABLE home_to_publish AS
SELECT e.*, t.category, t.body AS prompt,
       t.presentation->>'$.home.avatar' AS avatar,
       t.presentation->>'$.home.intro' AS description,
       t.presentation->>'$.home.tags' AS topics,
       COALESCE(t.presentation->>'$.asset.ratio', '3:4') AS ratio,
       e.author_id * 1000 + (e.post_id - 22000) AS asset_id,
       TIMESTAMPADD(MINUTE, -e.age_minutes, UTC_TIMESTAMP(3)) AS published_at
FROM home_examples e JOIN tb_studio_content t ON t.id = e.post_id
WHERE t.kind = 'TEMPLATE' AND t.enabled = 1 AND t.deleted = 0 AND t.cover_image IS NULL
  AND BINARY t.title = BINARY e.title AND BINARY t.default_image = BINARY CONCAT('/imgs/', e.file_key)
  AND BINARY (t.presentation->>'$.home.author') = BINARY e.author_name
  AND NOT EXISTS (SELECT 1 FROM tb_post p WHERE p.id = e.post_id);

-- 本地展示账号不继承体验用户的登录凭据、点数、会员或互动记录。
INSERT INTO tb_user(id, phone, nick_name, icon, public_no)
SELECT author_id, CONCAT('1398800', LPAD(author_id - 31000, 4, '0')), author_name, avatar, public_no
FROM home_to_publish;
INSERT INTO tb_user_info(user_id, city, introduce, cover)
SELECT author_id, city, intro, cover FROM home_to_publish;
INSERT INTO tb_project(id, user_id, name, is_default)
SELECT author_id + 1000, author_id, '日常灵感', 1 FROM home_to_publish;
INSERT INTO tb_credit_account(user_id) SELECT author_id FROM home_to_publish;

INSERT INTO tb_image_task(id, user_id, project_id, request_id, model_code, prompt, aspect_ratio, quality,
                          image_count, cost_points, status, result_ref, title, imported, create_time, finish_time)
SELECT asset_id, author_id, author_id + 1000, CONCAT('home-example-', post_id), 'normal', prompt, ratio, '1K',
       1, 30, 2, CONCAT('gallery/', file_key), title, 1, published_at, published_at
FROM home_to_publish;
INSERT INTO tb_image_file(id, user_id, task_id, output_no, object_key, category, title, create_time)
SELECT asset_id, author_id, asset_id, 1, CONCAT('gallery/', file_key), category, title, published_at
FROM home_to_publish;
INSERT INTO tb_post(id, author_id, title, body, topics, category, visibility, published_at)
SELECT post_id, author_id, title, description, topics, category, 'PUBLIC', published_at
FROM home_to_publish;
INSERT INTO tb_post_image(post_id, asset_id, position, display_prompt)
SELECT post_id, asset_id, 0, prompt FROM home_to_publish;
COMMIT;

DROP TEMPORARY TABLE home_to_publish, home_examples;
