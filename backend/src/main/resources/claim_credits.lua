-- KEYS: 领取记录 Hash、秒杀库存、待投递 ZSET、已开场活动的规则及已获资格用户 Hash。
-- ARGV: 用户 ID、领取 ID、活动 ID、点数、活动类型、是否启用、初始库存、开始毫秒、结束毫秒、总库存。
local userId = ARGV[1]
-- 快速路径只传前三个参数。规则或资格缺失时由服务层持锁回源，绝不据此放行。
local cached = #ARGV == 3
local warm = userId == ''
local existing = not warm and redis.call('HGET', KEYS[1], userId)
if existing then
    return {'REPEATED', existing}
end
local points, kind = ARGV[4], ARGV[5]
local beginAt, endAt, totalStock = tonumber(ARGV[8]), tonumber(ARGV[9]), tonumber(ARGV[10])
if cached then
    local rule = redis.call('HMGET', KEYS[4], 'points', 'begin', 'end', 'total', userId)
    if not rule[1] or not rule[5] then
        return {'CACHE_MISS'}
    end
    points, kind = rule[1], '1'
    beginAt, endAt, totalStock = tonumber(rule[2]), tonumber(rule[3]), tonumber(rule[4])
elseif ARGV[6] ~= '1' then
    return {'DISABLED'}
end

local time = redis.call('TIME')
local acceptedAt = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local seckill = kind == '1'
local stockKeyExists = false
local initialStock, stock
if seckill then
    initialStock = tonumber(ARGV[7])
    if (not cached and not initialStock) or not beginAt or not endAt then
        return {'NO_CONFIG'}
    end
    if acceptedAt < beginAt then
        return {'NOT_STARTED'}
    end
    if acceptedAt >= endAt then
        return {'ENDED'}
    end

    local currentStock = redis.call('GET', KEYS[2])
    stockKeyExists = currentStock ~= false
    if cached and (not stockKeyExists or not totalStock
            or redis.call('HLEN', KEYS[1]) + tonumber(currentStock) ~= totalStock) then
        -- 库存或历史占位丢失时，需先核实数据库中是否已有本人领取单。
        return {'CACHE_MISS'}
    end
    if stockKeyExists then
        stock = tonumber(currentStock)
    else
        stock = initialStock
        if totalStock then
            -- 库存键单独丢失时按仍占用名额的领取记录恢复，不能直接以数据库库存受理。
            stock = math.max(0, math.min(initialStock, totalStock - redis.call('HLEN', KEYS[1])))
        end
    end
    -- 回源持有活动共享锁。仅缓存已开始、规则已锁定的活动，下架在独占锁内失效。
    if not cached and totalStock and not redis.call('HGET', KEYS[4], 'points') then
        redis.call('HSET', KEYS[4], 'points', points, 'begin', ARGV[8], 'end', ARGV[9], 'total', ARGV[10])
        redis.call('PEXPIREAT', KEYS[4], ARGV[9])
    end
    if not stockKeyExists then
        redis.call('SET', KEYS[2], string.format('%.0f', stock))
    end
    if warm then
        return {'READY'}
    end
    if stock <= 0 then
        return {'SOLD_OUT'}
    end
end

-- Lua 执行错误不会回滚已经写入的命令，先校验待投递键的类型。
local pendingType = redis.call('TYPE', KEYS[3]).ok
if pendingType ~= 'none' and pendingType ~= 'zset' then
    return redis.error_reply('Expected a sorted set for pending credit claims')
end

-- ID 保持字符串，避免 Lua 数字丢失长整型 ID 的精度。
local member = table.concat({ARGV[2], userId, ARGV[3], points, kind, string.format('%.0f', acceptedAt)}, '|')
if seckill then
    redis.call('DECR', KEYS[2])
end
redis.call('HSET', KEYS[1], userId, member)
redis.call('ZADD', KEYS[3], acceptedAt, member)
return {'ACCEPTED', member}
