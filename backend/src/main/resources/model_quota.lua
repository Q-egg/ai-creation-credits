-- 用户、阶段模型、全局三档分钟额度一起判断。生图受理时只计次数，实际发往模型时才占并发。
local now = tonumber(redis.call('TIME')[1])
local rate = ARGV[1] ~= 'enter'
local slot = ARGV[1] ~= 'admit'
if slot then
    redis.call('ZREMRANGEBYSCORE', KEYS[4], '-inf', now)
    if redis.call('ZCARD', KEYS[4]) >= tonumber(ARGV[5]) then return 0 end
end
if rate then
    for i=1,3 do
        if tonumber(redis.call('GET', KEYS[i]) or '0') >= tonumber(ARGV[i+1]) then return 0 end
    end
    for i=1,3 do
        if redis.call('INCR', KEYS[i]) == 1 then redis.call('EXPIRE', KEYS[i], 60) end
    end
end
if slot then
    redis.call('ZADD', KEYS[4], now + tonumber(ARGV[7]), ARGV[6])
    redis.call('EXPIRE', KEYS[4], tonumber(ARGV[7]) + 1)
end
return 1
