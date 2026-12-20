-- KEYS: 领取记录 Hash、秒杀库存、待投递 ZSET。
-- ARGV: 用户 ID、待投递记录、是否到账、是否秒杀。
-- 只回补当前失败记录占用的名额，重复送达或迟到消息不会重复回补。
if ARGV[3] == '0' and redis.call('HGET', KEYS[1], ARGV[1]) == ARGV[2] then
    if ARGV[4] == '1' and redis.call('EXISTS', KEYS[2]) == 1 then
        redis.call('INCR', KEYS[2])
    end
    redis.call('HDEL', KEYS[1], ARGV[1])
end
return redis.call('ZREM', KEYS[3], ARGV[2])
