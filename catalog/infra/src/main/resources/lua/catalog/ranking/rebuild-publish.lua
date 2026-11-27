local lockKey = KEYS[1]
local markerKey = KEYS[2]
local metaKey = KEYS[3]
local FIRST_PAIR = 4
local FIRST_LIFETIME = 4
if redis.call('GET', lockKey) ~= ARGV[1] or redis.call('GET', markerKey) ~= ARGV[2] then
  return 'REJECTED'
end
for index = FIRST_PAIR, #KEYS, 2 do
  local temporaryKey = KEYS[index]
  local bucketKey = KEYS[index + 1]
  if redis.call('EXISTS', temporaryKey) == 1 then
    redis.call('PEXPIRE', temporaryKey, ARGV[FIRST_LIFETIME + (index - FIRST_PAIR) / 2])
    redis.call('RENAME', temporaryKey, bucketKey)
  else
    redis.call('UNLINK', bucketKey)
  end
end
redis.call('DEL', markerKey)
redis.call('HSET', metaKey, 'readyAt', ARGV[3])
return 'PUBLISHED'
