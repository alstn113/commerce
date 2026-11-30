local snapshotKey = KEYS[1]
local existing = redis.call('HGET', snapshotKey, 'builtAt')
if existing and tonumber(existing) > tonumber(ARGV[1]) then
  return 'NEWER_EXISTS'
end
redis.call('DEL', snapshotKey)
redis.call('HSET', snapshotKey, 'builtAt', ARGV[1], 'softUntil', ARGV[2], 'body', ARGV[3])
redis.call('PEXPIRE', snapshotKey, ARGV[4])
return 'SAVED'
