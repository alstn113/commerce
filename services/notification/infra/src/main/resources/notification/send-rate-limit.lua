local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000000 + tonumber(time[2])
local cutoff = now - 1000000
local window = KEYS[1]

redis.call('ZREMRANGEBYSCORE', window, '-inf', string.format('%.0f', cutoff))
if redis.call('ZCARD', window) >= tonumber(ARGV[1]) then
    local oldest = redis.call('ZRANGE', window, 0, 0, 'WITHSCORES')
    return math.max(1, math.ceil((tonumber(oldest[2]) - cutoff) / 1000))
end

redis.call('ZADD', window, string.format('%.0f', now), ARGV[2])
redis.call('PEXPIRE', window, 2000)
return 0
