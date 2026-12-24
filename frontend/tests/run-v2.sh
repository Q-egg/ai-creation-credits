#!/usr/bin/env bash
# 本机端到端测试，应用、账号、数据库与第三方依赖全部与开发环境隔离。
set -euo pipefail
cd "$(dirname "$0")/../.."
repo="$PWD"
mode="${1:---v2}"
case "$mode" in
  --v2|--community|--demo) ;;
  *) echo "用法: $0 [--v2|--community|--demo]" >&2; exit 2 ;;
esac
tests="$repo/frontend/tests"
scratch=$(mktemp -d /private/tmp/zx-it.XXXXXXXX)
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Dcsp.sentinel.log.dir=$scratch/sentinel"
prefix="zx-v2-test-$$"
web_port=18080
app_port=18081
db_port=23316
redis_port=26389
broker_port=25679
if [[ "$mode" == --demo ]]; then
  prefix=zx-v21-demo
  web_port=18180
  app_port=18181
  db_port=23416
  redis_port=26489
  broker_port=25779
fi
services=()
cleanup() {
  if [[ -n "${app_pid:-}" ]]; then
    kill "$app_pid" 2>/dev/null || true
    wait "$app_pid" 2>/dev/null || true
  fi
  if [[ ${#services[@]} -gt 0 ]]; then
    for instance in "${services[@]}"; do
      if docker container inspect "$instance" >/dev/null 2>&1; then docker stop -t 5 "$instance" >/dev/null || true; fi
    done
  fi
  if [[ "$scratch" == /private/tmp/zx-it.* ]]; then rm -rf -- "$scratch"; fi
}
trap cleanup EXIT
trap 'exit 130' INT TERM
start_service() {
  local name="$prefix-$1"
  shift
  docker run -d --rm --name "$name" "$@" >/dev/null
  services+=("$name")
}
test_sql() {
  docker exec -i "$prefix-db" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot --default-character-set=utf8mb4 -N zx_v2'
}
wait_for_service() {
  local tries=60
  until "$@" >/dev/null 2>&1; do
    tries=$((tries-1))
    if [[ $tries -le 0 ]]; then
      echo "服务启动超时" >&2
      if [[ -f "$scratch/it.log" ]]; then tail -n 20 "$scratch/it.log"; fi
      return 1
    fi
    sleep 1
  done
}
maven="${MVN:-mvn}"
if ! command -v "$maven" >/dev/null; then
  maven="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin/mvn"
fi
export NODE_PATH="${NODE_PATH:-$HOME/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules}"
if [[ "$mode" != --demo ]]; then node -e 'require("playwright")'; fi
# 只在临时目录构建，避免占用开发环境的 target 或读取本机服务配置。
mkdir -p "$scratch/build/backend"
cp backend/pom.xml "$scratch/build/backend/"
rsync -a --exclude='application-dev.y*' backend/src/ "$scratch/build/backend/src/"
ln -s "$repo/frontend" "$scratch/build/frontend"
cd "$scratch/build"
"$maven" -o -f backend/pom.xml clean verify
# 使用和测试相同的 Maven 依赖，不需要安装额外的 Maven 插件。
node - "$scratch" <<'NODE'
const fs=require('node:fs')
const reports='backend/target/surefire-reports/'
const xml=fs.readFileSync(reports+fs.readdirSync(reports).find(x=>x.startsWith('TEST-')),'utf8')
const cp=xml.match(/name="java.class.path" value="([^"]+)"/)[1].split(':').filter(dir=>!dir.endsWith('/test-classes')).join(':')
fs.writeFileSync(process.argv[2]+'/classpath',cp)
NODE
cd "$repo"
start_service db -p "127.0.0.1:$db_port:3306" -e MYSQL_DATABASE=zx_v2 -e MYSQL_ROOT_PASSWORD=zx_v2_test_only mysql:8.4
start_service redis -p "127.0.0.1:$redis_port:6379" redis:8
start_service broker -p "127.0.0.1:$broker_port:5672" -e RABBITMQ_DEFAULT_USER=zx_v2 -e RABBITMQ_DEFAULT_PASS=zx_v2_test_only -e RABBITMQ_DEFAULT_VHOST=zx_v2 rabbitmq:4-management
sed "s/:8081;/:$app_port;/g" frontend/conf/nginx.conf >"$scratch/nginx.conf"
start_service nginx -p "127.0.0.1:$web_port:8080" -v "$repo/frontend/html:/usr/share/nginx/html:ro" -v "$scratch/nginx.conf:/etc/nginx/nginx.conf:ro" nginx:stable-alpine
if [[ "${ZX_SEARCH:-0}" == 1 ]]; then
  start_service search -p 127.0.0.1:19200:9200 -e discovery.type=single-node -e xpack.security.enabled=false \
    -e ES_JAVA_OPTS="-Xms384m -Xmx384m" docker.elastic.co/elasticsearch/elasticsearch:8.17.4
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Dai-creation-credits.search.url=http://127.0.0.1:19200"
  wait_for_service curl -fsS "http://127.0.0.1:19200/_cluster/health?wait_for_status=yellow"
fi
wait_for_service docker exec "$prefix-db" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -uroot -e "SELECT 1" zx_v2'
test_sql <backend/src/main/resources/schema.sql
test_sql <迭代版本/V2.0/本地示例数据.sql
if [[ "$mode" == --v2 ]]; then
# 隔离库只开放主场次，避免 22 点后页面优先选中已开场的夜场。
test_sql <<'SQL'
UPDATE tb_credit_seckill_activity
SET begin_time = UTC_TIMESTAMP() - INTERVAL 2 MINUTE, end_time = UTC_TIMESTAMP() + INTERVAL 1 HOUR
WHERE activity_id = 26102;
UPDATE tb_credit_seckill_activity
SET begin_time = UTC_TIMESTAMP() + INTERVAL 1 HOUR, end_time = UTC_TIMESTAMP() + INTERVAL 3 HOUR
WHERE activity_id = 26103;
UPDATE tb_credit_seckill_activity SET begin_time = UTC_TIMESTAMP() - INTERVAL 1 DAY,
end_time = UTC_TIMESTAMP() + INTERVAL 2 DAY WHERE activity_id IN (26000,25994);
-- 只让排队取消用例留在队列里，避免测试与定时分发线程争先。
CREATE TRIGGER slow_test_dispatch BEFORE INSERT ON tb_image_task FOR EACH ROW
SET NEW.next_dispatch_time = IF(NEW.prompt = 'V2排队撤销校验', UTC_TIMESTAMP() + INTERVAL 45 SECOND, NEW.next_dispatch_time);
SQL
else
  test_sql <迭代版本/V2.1/本地社区示例.sql
  # 在已有作品和关系的库上重复升级。应用启动时会再执行一次。
  test_sql <backend/src/main/resources/schema.sql
fi
wait_for_service docker exec "$prefix-broker" rabbitmq-diagnostics -q check_running
sed -e "s/:23316\//:$db_port\//" -e "s/port: 26389/port: $redis_port/" \
    -e "s/port: 25679/port: $broker_port/" -e "s/port: 18081/port: $app_port/" \
    "$tests/fixtures/isolated.yaml" >"$scratch/application-dev.yaml"
cd "$scratch"
classpath=$(cat classpath)
javac -proc:none -d . -cp "$classpath" "$tests/fixtures/V2IT.java"
java -cp ".:$classpath" V2IT --server.port="$app_port" --server.address=127.0.0.1 --ai-creation-credits.image-generation.dispatch-scan-interval-ms=650 >it.log 2>&1 &
app_pid=$!
wait_for_service curl -fsS "http://127.0.0.1:$web_port/api/content/public"
if [[ "$mode" == --demo ]]; then
  echo "造相社区本机演示 http://127.0.0.1:$web_port/   按 Ctrl+C 或执行 docker stop $prefix-nginx 结束演示"
  docker wait "$prefix-nginx" >/dev/null
  exit 0
elif [[ "$mode" == --community ]]; then
  test_sql <<<"SELECT COUNT(*), COUNT(DISTINCT public_no) FROM tb_user" | grep -qx $'24\t24'
  if [[ "${ZX_SEARCH:-0}" == 1 ]]; then
    index_ready() {
      curl -fsS "http://127.0.0.1:19200/zx-posts-v1/_count" | grep -Eq '"count":[1-9]'
    }
    wait_for_service index_ready
    echo '通过 · Elasticsearch 公开作品索引就绪'
  fi
  node "$tests/v21-visual.cjs"
  node "$tests/v21-browser.cjs"
  node "$tests/v21-api.cjs"
  node "$tests/v21-pins.cjs" 100 prepare
  test_sql <<<"UPDATE tb_membership_period SET end_time=UTC_TIMESTAMP()-INTERVAL 1 MINUTE WHERE order_id=61005"
  node "$tests/v21-pins.cjs" 3
  for plan in light:10 creator:50 pro:100; do
    test_sql <<<"UPDATE tb_membership_period SET plan_code='${plan%:*}', end_time=start_time+INTERVAL 30 DAY WHERE order_id=61005"
    node "$tests/v21-pins.cjs" "${plan#*:}"
  done
else
  node "$tests/v2-integration.cjs"
  test_sql <<'SQL' | grep -qx 1
SELECT EXISTS (SELECT 1 FROM tb_image_thumbnail h JOIN tb_image_file f ON f.object_key=h.object_key
    WHERE f.object_key LIKE 'image/%' AND f.purged=0 AND LEFT(h.jpeg,2)=X'FFD8' AND h.retry_at IS NULL)
    AND NOT EXISTS (SELECT 1 FROM tb_image_cleanup WHERE object_key LIKE 'reference/%');
SQL
  echo "通过 · 生成成品已预存 JPEG 缩略图，参考图上传意向已清除"
  test_sql <<<"SELECT COUNT(*) FROM tb_credit_seckill_activity WHERE activity_id=26102 AND stock<>199" | grep -qx 0
  # 已有模板的库升级两次，确认不重复发布、不借用体验用户的私人资产。
  for pass in 1 2; do
    test_sql <"$repo/迭代版本/V2.1/发布首页示例.sql"
  done
  test_sql <<'SQL' | grep -qx $'15\t15\t15\t2'
SELECT COUNT(*), COUNT(DISTINCT p.author_id), COUNT(DISTINCT i.asset_id), SUM(p.title LIKE '%春天%')
FROM tb_post p JOIN tb_post_image i ON i.post_id=p.id AND i.position=0
JOIN tb_image_file f ON f.id=i.asset_id AND f.user_id=p.author_id
JOIN tb_user u ON u.id=p.author_id AND u.id BETWEEN 31001 AND 31015
JOIN tb_studio_content t ON t.id=p.id AND t.title=p.title
WHERE p.id BETWEEN 22001 AND 22015 AND p.deleted=0 AND p.visibility='PUBLIC'
  AND f.object_key=CONCAT('gallery/',SUBSTRING(t.default_image,7));
SQL
  echo "通过 · 原首页 15 篇示例发布、重复执行和图片归属"
fi
# 每一条流水的可用/冻结余额都应与累计变动相符，且不留下冻结款项。
errors=$(test_sql <<'SQL'
SELECT COUNT(*) FROM (
  SELECT SUM(available_delta) OVER (PARTITION BY user_id ORDER BY id) AS a,
         SUM(frozen_delta) OVER (PARTITION BY user_id ORDER BY id) AS f, available_after, frozen_after
  FROM tb_credit_ledger
) sums WHERE a <> available_after OR f <> frozen_after;
SELECT COUNT(*) FROM tb_credit_account c WHERE frozen_points <> 0
  OR available_points <> (SELECT SUM(available_delta) FROM tb_credit_ledger l WHERE l.user_id=c.user_id);
SELECT COUNT(*) FROM (SELECT user_id, activity_id FROM tb_credit_claim WHERE status=1 GROUP BY user_id, activity_id HAVING COUNT(*) > 1) duplicates;
SELECT COUNT(*) FROM tb_model_call c JOIN tb_image_task t ON c.task_id=t.id
  WHERE c.scope LIKE 'image:%' AND (c.state='RESERVED' OR (t.status=7 AND c.state!='RELEASED')
    OR (t.provider_task_id IS NOT NULL AND c.state!='CONFIRMED'));
SELECT COUNT(*) FROM tb_model_budget b WHERE b.used_calls != (
  SELECT COUNT(*) FROM tb_model_call c WHERE c.scope=b.scope AND c.budget_day=b.budget_day AND c.state!='RELEASED');
SQL
)
if [[ "$errors" != $'0\n0\n0\n0\n0' ]]; then echo "账实核对失败 $errors" >&2; exit 1; fi
echo "账实核对通过"
