-- 임시 버킷 키를 스크립트 안에서 만들어 클러스터 슬롯을 보장하지 못함. 단일 노드 전제(RankingRedisGuard가 클러스터·센티넬을 기동 때 거절)
local bucketKey = KEYS[1]
local dedupKey = KEYS[2]
local markerKey = KEYS[3]
local nowMillis = tonumber(ARGV[1])
local bucket = tonumber(ARGV[2])
local bucketMillis = tonumber(ARGV[3])
local windowBuckets = tonumber(ARGV[4])
local direction = tonumber(ARGV[5])
local temporaryPrefix = ARGV[6]
local leaseMillis = tonumber(ARGV[7])
local FIRST_ITEM = 8

if not (nowMillis and bucket and bucketMillis and windowBuckets and direction and leaseMillis) then
  return 'INVALID_ARGUMENT'
end
if #ARGV < FIRST_ITEM + 1 or (#ARGV - FIRST_ITEM + 1) % 2 ~= 0 then
  return 'INVALID_ARGUMENT'
end
for index = FIRST_ITEM, #ARGV, 2 do
  local quantity = tonumber(ARGV[index + 1])
  if not quantity or quantity < 1 or quantity ~= math.floor(quantity) then
    return 'INVALID_ARGUMENT'
  end
end

local current = math.floor(nowMillis / bucketMillis)
if bucket > current then
  return 'FUTURE_BUCKET'
end
if bucket <= current - windowBuckets then
  return 'EXPIRED_BUCKET'
end

local function holds(key, expectedType)
  local keyType = redis.call('TYPE', key)['ok']
  return keyType == 'none' or keyType == expectedType
end

if not (holds(bucketKey, 'zset') and holds(dedupKey, 'string') and holds(markerKey, 'string')) then
  return 'WRONG_TYPE'
end
local runId = redis.call('GET', markerKey)
local temporaryKey = nil
if runId then
  temporaryKey = temporaryPrefix .. runId .. ':' .. bucket
  if not holds(temporaryKey, 'zset') then
    return 'WRONG_TYPE'
  end
end
if redis.call('EXISTS', dedupKey) == 1 then
  return 'DUPLICATE'
end

for index = FIRST_ITEM, #ARGV, 2 do
  local delta = tonumber(ARGV[index + 1]) * direction
  redis.call('ZINCRBY', bucketKey, delta, ARGV[index])
  if temporaryKey then
    redis.call('ZINCRBY', temporaryKey, delta, ARGV[index])
  end
end
local ttlMillis = (bucket + windowBuckets + 1) * bucketMillis - nowMillis
redis.call('PEXPIRE', bucketKey, ttlMillis)
if temporaryKey and redis.call('PTTL', temporaryKey) == -1 then
  redis.call('PEXPIRE', temporaryKey, leaseMillis)
end
redis.call('SET', dedupKey, '1', 'PX', ttlMillis)
return 'APPLIED'
