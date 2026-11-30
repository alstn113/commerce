local markerKey = KEYS[1]
local temporaryKey = KEYS[2]
if redis.call('GET', markerKey) ~= ARGV[1] then
  return 0
end
for index = 3, #ARGV, 2 do
  redis.call('ZINCRBY', temporaryKey, ARGV[index + 1], ARGV[index])
end
if redis.call('PTTL', temporaryKey) == -1 then
  redis.call('PEXPIRE', temporaryKey, ARGV[2])
end
return 1
