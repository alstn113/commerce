local existingVersion = redis.call('HGET', KEYS[1], 'version')
if existingVersion then
  local newerVersion = tonumber(existingVersion) > tonumber(ARGV[1])
  local sameVersionNewerObservation = tonumber(existingVersion) == tonumber(ARGV[1])
      and tonumber(redis.call('HGET', KEYS[1], 'observedAt')) >= tonumber(ARGV[2])
  if newerVersion or sameVersionNewerObservation then
    return 'NEWER_EXISTS'
  end
end
redis.call('DEL', KEYS[1])
redis.call('HSET', KEYS[1], 'version', ARGV[1], 'observedAt', ARGV[2], 'softUntil', ARGV[3], 'body', ARGV[4])
redis.call('PEXPIRE', KEYS[1], ARGV[5])
return 'SAVED'
