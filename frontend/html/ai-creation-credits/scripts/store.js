import { api, list, image, startSession, download, saveAs, forgetImage } from './api.js';

import { photos } from './visuals.js';
const pad = (n) => String(n).padStart(2, '0');
const localDay = (ms) => new Date(ms + 8 * 3600000).toISOString().slice(0, 10);
const stamp = (value) =>
  value ? new Date(Date.parse(value) + 8 * 3600000).toISOString().slice(5, 16).replace('T', ' ') : '';
const today = () => localDay(Date.now());
function pretty(value) {
  const short = value.slice(0, 5);
  if (short === today().slice(5)) return '今天' + value.slice(5);
  if (short === localDay(Date.now() - 86400000).slice(5)) return '昨天' + value.slice(5);
  return value.replace(/^0?(\d+)-0?(\d+)/, '$1 月 $2 日');
}
const models = { mini: 'Mini', fast: 'Mini', normal: 'Normal', high: 'High', advanced: 'High', max: 'Max' };
const cats = ['风景自然', '花卉植物', '人像写真', '建筑空间', '城市人文', '光影氛围', '艺术创意'];
const orderStates = ['PENDING', 'PAID', 'CANCELLED', 'CLOSED', 'REFUNDED'];
const plans = [],
  albums = [],
  projects = [],
  archivedProjects = [],
  content = [],
  guides = [],
  library = [],
  trash = [];
const user = {
  id: null,
  nick: '',
  avatar: 'redesign/snow-lake',
  cover: 'spring/alpine-dawn',
  favorites: new Set(),
  reactions: new Map(),
  balance: 0,
  member: -1,
  orders: [],
  ledger: [],
  jobs: [],
};
const assetMap = new Map(),
  workMap = new Map();
const events = new EventTarget();
const changed = (type) => events.dispatchEvent(new Event(type));
const replace = (array, values) => array.splice(0, array.length, ...values);
const label = (text, len = 16) => {
  const start = String(text || '')
    .trim()
    .split(/[，。；\n]/)[0];
  return Array.from(start || text || '未命名作品')
    .slice(0, len)
    .join('');
};
const assetKey = (a) => (a.contentId ? 'c' + a.contentId : 'a' + a.assetId);
const assetFor = (k) => assetMap.get(k);
function publishable(key) {
  const asset = assetFor(key);
  return !!asset && !asset.trash;
}
const workFor = (k) => workMap.get(k);
const builtIn = new Map(Object.entries(photos).map(([key, url]) => [url, key]));
const mediaKey = (path) => builtIn.get(path) || publicImage(path) || 'spring/alpine-dawn';
const publicImage = (path) =>
  /^\/(?:imgs\/[\w/-]+\.(?:webp|jpg|png)|api\/content\/public\/images\/(?:activity|content)\/\d+)$/.test(
    path || ''
  )
    ? path
    : '';
const safeImage = (k) => photos[k] || publicImage(k) || (/^(blob:)/.test(k) ? k : '');
// 列表只取缩略图。详情先显示现有预览，切图后丢弃迟到的原图响应。
function showOriginal(node, key) {
  const preview = safeImage(key);
  node.src = preview;
  const path = assetFor(key)?.imageUrl || (/^a\d+$/.test(key) && '/api/assets/' + key.slice(1) + '/image');
  if (!path || workMap.has(key)) return;
  image(path)
    .then((url) => {
      if (node.isConnected && node.getAttribute('src') === preview) node.src = url;
    })
    .catch(() => {});
}
async function loadContent() {
  const data = await api('/content/public');
  replace(
    guides,
    data.filter((c) => c.kind === 'GUIDE')
  );
  replace(
    content,
    data.filter((c) => c.kind === 'TEMPLATE' && publicImage(c.imageUrl))
  );
  workMap.clear();
  for (const row of content) {
    row.key = 'c' + row.id;
    row.style = row.presentation ? JSON.parse(row.presentation) : {};
    workMap.set(row.key, row);
    photos[row.key] = row.imageUrl;
  }
}
async function profile(account) {
  const data = account || (await api('/user/me'));
  const info = (await api('/user/info/' + data.id)) || {};
  Object.assign(user, {
    id: String(data.id),
    publicNo: data.publicNo,
    nick: data.nickName,
    avatar: data.icon ? mediaKey(data.icon) : 'spring/alpine-dawn',
    cover: mediaKey(info.cover),
    maskedPhone: data.maskedPhone,
    hasPassword: data.hasPassword,
    city: info.city || '',
    bio: info.introduce || '',
    birthday: info.birthday || '',
    gender: info.gender == null ? '' : info.gender ? '女' : '男',
  });
}
function mapOrder(o) {
  const index = plans.findIndex((p) => p.code === o.planCode);
  const deferred = !!o.planCode && o.status === 'PAID' && !o.activatedAt;
  const plan = index < 0 ? null : index;
  const upgrade = o.upgrade;
  const mode = !o.planCode
    ? 'plain'
    : upgrade
      ? 'upgrade'
      : (deferred || o.status === 'PENDING') && user.member >= 0
        ? user.member === plan
          ? 'renew'
          : plan < user.member
            ? 'lower'
            : 'upgrade'
        : 'open';
  return {
    id: o.orderId,
    time: stamp(o.createTime),
    title: o.title,
    plan,
    mode,
    status: orderStates.indexOf(o.status),
    deadline: Date.parse(o.payDeadline),
    paidTime: stamp(o.paidAt),
    points: o.points,
    fee: o.amountFen,
    refunded: stamp(o.refundedAt),
    deferred,
    start: o.activatedAt || o.scheduledAt ? new Date(o.activatedAt || o.scheduledAt) : null,
  };
}
function ledgerItem(l) {
  const task = l.type === 3 ? user.jobs.find((t) => t.taskIds.includes(l.bizId)) : null;
  const order = l.type === 5 || l.type === 6 ? user.orders.find((o) => o.id === l.bizId) : null;
  const title =
    {
      1: '活动奖励',
      3: '图像创作',
      5: order?.title || '点数充值',
      6: '退款扣回',
      7: '每日签到',
      8: '注册赠点',
      9: '首次生图',
      10: '点数调整',
    }[l.type] || '余额变动';
  return {
    type: l.type,
    bizId: l.bizId,
    title,
    name: l.activityTitle || task?.title,
    task: task?.id,
    order: order?.id,
    img: task?.keys[0],
    points: l.availableDelta + l.frozenDelta,
    after: l.availableAfter + l.frozenAfter,
    time: stamp(l.createTime),
    ic: { 5: 'money', 6: 'restore', 7: 'calendar', 3: 'image' }[l.type] || 'event',
  };
}
let walletVersion = 0;
async function wallet() {
  const version = ++walletVersion;
  const [membership, balance, orders, ledger, offers] = await Promise.all([
    api('/memberships/me'),
    api('/credits/balance'),
    list('/recharges'),
    list('/credits/ledger'),
    api('/memberships/plans'),
  ]);
  if (version !== walletVersion) return;
  replace(
    plans,
    offers.map((p) => ({
      code: p.planCode,
      name: p.name,
      points: p.giftPoints,
      fee: p.monthlyFeeFen,
      enabled: p.enabled,
      pinLimit: p.pinLimit,
    }))
  );
  Object.assign(user, {
    member: plans.findIndex((p) => p.code === membership.planCode),
    membership,
    expiry: membership.expiresAt ? new Date(membership.expiresAt) : null,
    balance: balance.availablePoints,
    frozen: balance.frozenPoints,
  });
  user.orders = orders.map(mapOrder);
  user.ledger = ledger.map(ledgerItem);
  changed('balance');
}
async function balance() {
  const b = await api('/credits/balance');
  Object.assign(user, { balance: b.availablePoints, frozen: b.frozenPoints });
  changed('balance');
}
async function loadProjects() {
  const data = await api('/projects');
  replace(
    projects,
    data.filter((p) => !p.trashed)
  );
  replace(
    archivedProjects,
    data.filter((p) => p.trashed)
  );
  replace(
    albums,
    projects.map((p) => p.name)
  );
}
function asAsset(a, trashed) {
  const key = assetKey(a);
  const card = workMap.get(key)?.style.asset;
  const project = projects.findIndex((p) => p.projectId === a.projectId);
  const extra = (a.extraProjectIds || '')
    .split(',')
    .map((v) => projects.findIndex((p) => p.projectId === v))
    .filter((v) => v !== -1);
  const row = {
    ...a,
    key,
    trash: trashed,
    project,
    extra,
    when: stamp(a.createTime),
    day: localDay(Date.parse(a.createTime)),
    title: a.title || label(a.prompt),
    prompt: card?.prompt || a.prompt,
    ratio: card?.ratio || a.aspectRatio,
    aspect: card?.aspect || ratioHeight(a.aspectRatio),
  };
  return row;
}
const ratioHeight = (ratio) => {
  const [w, h] = ratio.split(':').map(Number);
  return Math.min(1.5, Math.max(0.76, h / w));
};
function buildJobs(rows) {
  const byId = new Map([...assetMap.values()].map((a) => [a.assetId, a.key]));
  user.jobs = rows.map((row) => {
    const { messageStatus: status, images } = row;
    const keys = images.filter((i) => !i.deleted).map((i) => byId.get(i.assetId) || 'a' + i.assetId);
    const busy = status <= 1;
    const state = busy ? 'busy' : status === 6 ? 'partial' : status === 2 ? 'ok' : 'failed';
    return {
      id: row.messageTaskId,
      latest: row.taskId,
      taskIds: [row.messageTaskId, row.taskId, ...images.map((i) => i.taskId)],
      project: projects.findIndex((p) => p.projectId === row.projectId),
      projectId: row.projectId,
      title: row.title || label(row.prompt),
      prompt: row.prompt,
      keys,
      time: stamp(row.createTime),
      created: row.createTime,
      day: localDay(Date.parse(row.createTime)),
      model: models[row.modelCode] || 'Normal',
      quality: row.quality,
      ratio: row.aspectRatio,
      count: row.targetCount,
      done: keys.length,
      state,
      status,
      stopped: row.status === 7,
      progress: 0,
      spent: row.messageDeductedPoints,
      frozen: busy ? row.costPoints : 0,
      reason: row.failureReason,
      referenceFileIds: row.referenceFileIds,
    };
  });
}
let libraryVersion = 0;
async function works() {
  const version = ++libraryVersion;
  const [live, removed, history, reactions] = await Promise.all([
    list('/assets'),
    list('/assets?trashed=true'),
    list('/image-tasks'),
    api('/content/public/reactions'),
  ]);
  if (version !== libraryVersion) return;
  const all = [...live, ...removed];
  const images = [...all, ...history.flatMap((job) => job.images.filter((i) => !i.deleted))];
  const privateFiles = new Map(images.filter((a) => !a.contentId).map((a) => [a.assetId, a.imageUrl]));
  for (const a of all) if (a.contentId && workMap.has(assetKey(a))) privateFiles.delete(a.assetId);
  const loaded = await Promise.all(
    Array.from(privateFiles, async ([id, url]) => ['a' + id, await image(url + '?thumb=true').catch(() => null)])
  );
  if (version !== libraryVersion) return;
  for (const [key, url] of loaded) if (url) photos[key] = url;
  for (const row of all)
    if (row.contentId && !workMap.has(assetKey(row))) photos[assetKey(row)] = photos['a' + row.assetId];
  user.reactions = new Map(reactions.map((row) => ['c' + row.contentId, row]));
  user.favorites = new Set(reactions.filter((r) => r.saved).map((r) => 'c' + r.contentId));
  replace(
    library,
    live.map((a) => asAsset(a, false))
  );
  replace(
    trash,
    removed.map((a) => asAsset(a, true))
  );
  assetMap.clear();
  for (const a of [...library, ...trash]) {
    assetMap.set(a.key, a);
    if (!a.trash && a.favorite && !user.reactions.has(a.key)) user.favorites.add(a.key);
  }
  buildJobs(history);
  changed('works');
}
async function refresh() {
  await loadProjects();
  await works();
  await wallet();
}
const saveCount = (k) => user.reactions.get(k)?.saveCount ?? Number(user.favorites.has(k));
const savedLabel = (k) => String(saveCount(k) || '收藏');
const writing = new Map();
async function reaction(k, kind, active) {
  const lock = k + kind;
  if (writing.has(lock)) return writing.get(lock);
  const job = (async () => {
    const asset = assetFor(k);
    if (workMap.has(k)) {
      const result = await api(
        '/content/' + workMap.get(k).id + '/reactions?kind=' + kind + '&active=' + active,
        'PUT'
      );
      user.reactions.set(k, result);
    } else {
      if (!asset || asset.trash || kind !== 'SAVE') throw Error('该作品暂不可操作');
      await api('/assets/batch', 'POST', {
        assetIds: [asset.assetId],
        action: active ? 'FAVORITE' : 'UNFAVORITE',
      });
    }
    if (kind === 'SAVE') {
      if (active) user.favorites.add(k);
      else user.favorites.delete(k);
      if (asset) {
        asset.favorite = active;
        asset.favoriteAt = active ? new Date().toISOString() : null;
      }
    }
    changed('reactions');
  })().finally(() => writing.delete(lock));
  writing.set(lock, job);
  return job;
}
async function savePhoto(k) {
  const a = assetFor(k),
    work = workFor(k);
  const name = a?.title || work?.title || '造相';
  if (a) return download('/assets/' + a.assetId + '/download', name);
  // 首张预览已可放大时，整组作品可能尚未刷新到资产列表。
  if (/^a\d+$/.test(k) && photos[k]) return download('/assets/' + k.slice(1) + '/download', name);
  const url = safeImage(k);
  if (url) saveAs(url, name + '.' + (url.endsWith('.png') ? 'png' : 'webp'));
}
async function initialize() {
  const me = await startSession();
  await loadContent();
  if (!me) {
    const reactions = await api('/content/public/reactions');
    user.reactions = new Map(reactions.map((row) => ['c' + row.contentId, row]));
    return;
  }
  await Promise.all([profile(me), refresh()]);
}

export {
  api,
  mapOrder,
  projects,
  archivedProjects,
  albums,
  plans,
  user,
  content,
  guides,
  library,
  trash,
  cats,
  events,
  safeImage,
  showOriginal,
  publicImage,
  workFor,
  assetFor,
  publishable,
  localDay,
  today,
  pad,
  stamp,
  pretty,
  label,
  initialize,
  profile,
  wallet,
  refresh,
  balance,
  works,
  reaction,
  savedLabel,
  savePhoto,
  forgetImage,
};
