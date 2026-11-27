local lockKey = KEYS[1]
local markerKey = KEYS[2]
local temporaryKey = KEYS[3]
local bucketKey = KEYS[4]
if redis.call('GET', lockKey) ~= ARGV[1] or redis.call('GET', markerKey) ~= ARGV[2] then
  return 'REJECTED'
end
if redis.call('EXISTS', temporaryKey) == 1 then
  redis.call('PEXPIRE', temporaryKey, ARGV[3])
  redis.call('RENAME', temporaryKey, bucketKey)
  return 'REPLACED'
end
redis.call('UNLINK', bucketKey)
return 'CLEARED'
