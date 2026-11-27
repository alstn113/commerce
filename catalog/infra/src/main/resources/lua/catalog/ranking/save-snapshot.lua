local lockKey = KEYS[1]
local snapshotKey = KEYS[2]
if redis.call('GET', lockKey) ~= ARGV[1] then
  return 'LOCK_LOST'
end
local existing = redis.call('HGET', snapshotKey, 'builtAt')
if existing and tonumber(existing) > tonumber(ARGV[2]) then
  return 'NEWER_EXISTS'
end
redis.call('DEL', snapshotKey)
redis.call('HSET', snapshotKey, 'builtAt', ARGV[2], 'softUntil', ARGV[3], 'body', ARGV[4])
redis.call('PEXPIRE', snapshotKey, ARGV[5])
return 'SAVED'
