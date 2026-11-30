local unionKey = KEYS[1]
local limit = tonumber(ARGV[1])
local bucketCount = #KEYS - 1
if bucketCount < 1 or not limit or limit < 1 then
  return {}
end

local sources = {}
for index = 2, #KEYS do
  sources[#sources + 1] = KEYS[index]
end
redis.call('ZUNIONSTORE', unionKey, bucketCount, unpack(sources))
redis.call('PEXPIRE', unionKey, 60000)

local head = redis.call('ZRANGE', unionKey, '+inf', '(0', 'BYSCORE', 'REV', 'LIMIT', 0, limit, 'WITHSCORES')
local result = head
if #head / 2 == limit then
  local boundary = head[#head]
  local above = {}
  for index = 1, #head, 2 do
    if tonumber(head[index + 1]) > tonumber(boundary) then
      above[#above + 1] = head[index]
      above[#above + 1] = head[index + 1]
    end
  end
  local needed = limit - #above / 2
  local ties = redis.call('ZRANGE', unionKey, boundary, boundary, 'BYSCORE', 'LIMIT', 0, needed)
  result = above
  for _, member in ipairs(ties) do
    result[#result + 1] = member
    result[#result + 1] = boundary
  end
end
redis.call('UNLINK', unionKey)
return result
