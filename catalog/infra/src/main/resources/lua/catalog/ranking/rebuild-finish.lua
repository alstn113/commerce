local markerKey = KEYS[1]
local metaKey = KEYS[2]
if redis.call('GET', markerKey) == ARGV[1] then
  redis.call('DEL', markerKey)
end
for index = 3, #KEYS do
  redis.call('UNLINK', KEYS[index])
end
if ARGV[2] ~= '' then
  redis.call('HSET', metaKey, 'readyAt', ARGV[2])
end
return 1
