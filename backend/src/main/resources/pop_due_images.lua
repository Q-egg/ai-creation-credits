-- 只取已经到期的任务号。取出后进程中断由数据库补投。
local ids = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, 50)
if #ids > 0 then redis.call('ZREM', KEYS[1], unpack(ids)) end
return ids
