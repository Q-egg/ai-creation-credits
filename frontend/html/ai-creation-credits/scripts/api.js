// 所有业务编号都保留为字符串。Redis 分配的任务与订单编号会超出 Number 的安全范围。
const key = 'ai-creation-credits.v2.token',
  signedOut = key + '.logout';
const current = () => sessionStorage.getItem(key);
const pending = new Map();
const objects = new Map();
function session(token) {
  if (token) {
    sessionStorage.setItem(key, token);
    sessionStorage.removeItem(signedOut);
  } else {
    sessionStorage.removeItem(key);
    sessionStorage.setItem(signedOut, '1');
  }
}
function expired(old) {
  if (!old || current() !== old) return;
  session(null);
  location.replace('#login');
  location.reload();
}
async function request(path, { method = 'GET', body, signal, stream = false } = {}, binary = false) {
  if (!path.startsWith('/') || path.startsWith('//')) throw Error('请求路径无效');
  const token = current(),
    headers = token ? { authorization: token } : {};
  if (stream) headers.Accept = 'text/event-stream';
  if (body != null && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch('/api' + path, {
      method,
      body,
      headers,
      signal: signal || AbortSignal.timeout(35000),
      cache: 'no-store',
    });
  } catch (error) {
    if (error.name === 'AbortError') throw error;
    throw Error('暂时无法连接服务，请稍后重试');
  }
  if (response.status === 401) {
    expired(token);
    throw Error('登录已失效，请重新登录');
  }
  if (response.status === 403) throw Error('暂无操作权限');
  if (response.status === 404) throw Error('请求的内容已不存在');
  if (!response.ok) throw Error('服务暂时不可用，请稍后重试');
  if (token !== current()) throw Error('账号已切换');
  if (stream && response.headers.get('content-type')?.includes('text/event-stream')) return response.body;
  if (binary && !response.headers.get('content-type')?.includes('json')) return response.blob();
  const result = await response.json();
  if (!result.success) throw Error(result.errorMsg || '操作未完成，请稍后重试');
  return result;
}
async function api(path, method = 'GET', body) {
  return (await request(path, { method, body })).data;
}
// fetch 可沿用登录令牌。服务端每条 SSE 消息只发送一行 JSON，注释行用于心跳。
async function taskEvents(id, onUpdate) {
  const controller = new AbortController(), token = current();
  let timer;
  const keepAlive = () => {
    clearTimeout(timer);
    timer = setTimeout(() => controller.abort(), 35000);
  };
  try {
    keepAlive();
    const body = await request('/image-tasks/' + id + '/events', { stream: true, signal: controller.signal });
    const reader = body.getReader(), decoder = new TextDecoder();
    let pending = '';
    const images = [];
    while (true) {
      const { value, done } = await reader.read();
      if (done || token !== current()) throw Error('任务连接已关闭');
      const lines = (pending + decoder.decode(value, { stream: true })).split(/\r?\n/);
      pending = lines.pop();
      for (const line of lines) {
        if (!line.startsWith('data:')) continue;
        const { data, success } = JSON.parse(line.slice(5));
        if (!success || data?.taskId !== id) throw Error('进度数据异常');
        // 心跳只能证明连接还在，不能替代任务进度。长时间没有业务事件时改查详情。
        keepAlive();
        if (data.assetId && data.imageUrl) {
          images.push(data);
          // 后续预览和资产列表共享鉴权图片缓存，避免重复下载。
          image(data.imageUrl).catch(() => {});
          continue;
        }
        if (data.status >= 2) return { ...data, images };
        onUpdate(data);
      }
    }
  } finally {
    clearTimeout(timer);
    controller.abort();
  }
}
// 只接收刷新信号。重连后由业务接口重新拉取用户当前有权看到的消息。
async function inboxEvents(onRefresh, signal) {
  const stream = await request('/community/inbox/events', { stream: true, signal });
  const reader = stream.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = '';
  while (!signal.aborted) {
    const { value, done } = await reader.read();
    if (done) break;
    const lines = (buffer + value).split(/\r?\n/);
    buffer = lines.pop();
    if (lines.some((line) => /^data: *(ready|refresh)$/.test(line))) onRefresh();
  }
}
async function list(path) {
  const items = [];
  for (let page = 1; ; page++) {
    const result = await request(path + (path.includes('?') ? '&' : '?') + 'size=50&current=' + page);
    const rows = result.data || [];
    items.push(...rows);
    if (!rows.length || items.length >= result.total || rows.length < 50) break;
  }
  return items;
}
// 首访使用本机已明确启用的体验账号。退出后必须由用户主动选择登录。
async function startSession() {
  // 移除旧版的登录标识和草稿，V2 只读带账号和项目编号的新键。
  sessionStorage.removeItem('ai-creation-credits.token');
  sessionStorage.removeItem('ai-creation-credits:draft-owner');
  for (const k of Object.keys(sessionStorage))
    if (k.startsWith('ai-creation-credits:current-project:')) sessionStorage.removeItem(k);
  for (const k of Object.keys(localStorage))
    if (k.startsWith('ai-creation-credits:draft:')) localStorage.removeItem(k);
  if (!current() && !sessionStorage.getItem(signedOut) && location.hash !== '#login') {
    try {
      session(await api('/user/experience', 'POST'));
    } catch (e) {
      if (!e.message.includes('体验')) throw e;
    }
  }
  return current() ? api('/user/me') : null;
}
async function logout() {
  if (current()) await api('/user/logout', 'POST');
  session(null);
  for (const k of Object.keys(sessionStorage))
    if (k.startsWith('zx.draft.') || k.startsWith('zx.submit.')) sessionStorage.removeItem(k);
}
async function upload(file) {
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 10 * 1024 * 1024)
    throw Error('请选择 10 MB 以内的 JPG、PNG 或 WebP 图片');
  const form = new FormData();
  form.append('file', file, 'reference.' + file.type.split('/')[1]);
  return api('/image-files', 'POST', form);
}
async function image(path) {
  if (!path.startsWith('/api/')) return path;
  if (objects.has(path)) return objects.get(path);
  if (pending.has(path)) return pending.get(path);
  const job = request(path.slice(4), {}, true)
    .then((blob) => {
      if (!blob.type.startsWith('image/')) throw Error('图片无法读取');
      const url = URL.createObjectURL(blob);
      objects.set(path, url);
      return url;
    })
    .finally(() => pending.delete(path));
  pending.set(path, job);
  return job;
}
function forgetImage(path) {
  for (const url of [path, path + '?thumb=true']) {
    if (objects.has(url)) {
      URL.revokeObjectURL(objects.get(url));
      objects.delete(url);
    }
  }
}
async function download(path, name, body) {
  const blob = await request(path, body ? { method: 'POST', body } : {}, true);
  const url = URL.createObjectURL(blob);
  saveAs(url, name + (body ? '.zip' : '.' + (blob.type.split('/')[1] || 'png')));
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}
function saveAs(url, name) {
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
}
const requestId = () => crypto.randomUUID();

export {
  api,
  inboxEvents,
  taskEvents,
  list,
  session,
  logout,
  startSession,
  upload,
  image,
  download,
  saveAs,
  forgetImage,
  requestId,
};
