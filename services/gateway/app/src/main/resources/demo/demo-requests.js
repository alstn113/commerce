export async function sendRequest(method, path, body, { token, headers: extra } = {}) {
  const headers = { ...extra };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  const started = performance.now();
  let status = 0;
  let text = '';
  try {
    const response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
    status = response.status;
    text = await response.text();
  } catch (error) {
    text = String(error);
  }
  let json;
  try {
    json = JSON.parse(text);
  } catch {
    // 빈 응답과 텍스트 응답은 로그에 원문으로 남긴다.
  }
  return { status, text, json, millis: Math.round(performance.now() - started) };
}

function logSection(label, value) {
  const section = document.createElement('section');
  const heading = document.createElement('p');
  heading.textContent = label;
  const content = document.createElement('pre');
  content.textContent = value;
  section.append(heading, content);
  return section;
}

export function addRequestLog({ who, method, path, body, headers, status, millis, text, json, tag }) {
  const now = new Date();
  const badge = document.createElement('span');
  badge.className = `status ${status >= 200 && status < 300 ? 'ok' : status >= 400 && status < 500 ? 'warn' : 'bad'}`;
  badge.textContent = status || '연결 실패';
  const head = document.createElement('summary');
  const stamp = `${now.toTimeString().slice(0, 8)}.${String(now.getMilliseconds()).padStart(3, '0')}`;
  if (tag) head.append(Object.assign(document.createElement('span'), { className: 'tagmark', textContent: tag === 'bot' ? '봇' : '자동' }));
  head.append(`${stamp} [${who}] ${method} ${path} `, badge, ` ${millis}ms`);
  const entry = document.createElement('details');
  entry.className = `entry${tag ? ` ${tag}` : ''}`;
  entry.append(head);
  if (headers && Object.keys(headers).length) entry.append(logSection('헤더', JSON.stringify(headers, null, 2)));
  if (body !== undefined) {
    const loggedBody = body?.password === undefined ? body : { ...body, password: '[숨김]' };
    entry.append(logSection('요청', JSON.stringify(loggedBody, null, 2)));
  }
  let loggedResponse = json;
  if (json?.accessToken !== undefined || json?.refreshToken !== undefined) {
    loggedResponse = { ...json };
    if (Object.hasOwn(json, 'accessToken')) loggedResponse.accessToken = '[숨김]';
    if (Object.hasOwn(json, 'refreshToken')) loggedResponse.refreshToken = '[숨김]';
  }
  entry.append(logSection('응답', json === undefined ? text || '본문 없음' : JSON.stringify(loggedResponse, null, 2)));
  const log = document.getElementById('log');
  const follow = log.scrollHeight - log.scrollTop - log.clientHeight < 48; // 위로 올려 읽는 중이면 따라 내려가지 않는다
  log.append(entry);
  while (log.childElementCount > 600) log.firstElementChild.remove(); // 봇이 오래 돌아도 로그가 끝없이 커지지 않게 한다
  if (follow) log.scrollTop = log.scrollHeight;
  document.getElementById('log-count').textContent = log.childElementCount;
}

export function clearRequestLog() {
  document.getElementById('log').replaceChildren();
  document.getElementById('log-count').textContent = '0';
}
