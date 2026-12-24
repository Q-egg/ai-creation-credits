import { api, image, requestId, taskEvents, upload } from './api.js';

import { photos } from './visuals.js';
import { user, balance, works, wallet, safeImage, assetFor, events } from './store.js';
// 初始展示沿用按长度估算的价格。提交一定使用 /estimate 的有效报价。
function costFor(d) {
  const length = Array.from((d.prompt ?? d.text).trim()).length;
  const base = { Mini: 20, Normal: 30, High: 50, Max: 100 }[d.model];
  return Math.ceil(
    base *
      (length <= 30 ? 1 : length <= 100 ? 1.25 : length <= 200 ? 1.5 : 2) *
      (d.quality === '2K' ? 1.5 : 1)
  );
}
const references = new Map();
async function referenceId(key) {
  const asset = assetFor(key);
  if (asset && !asset.contentId) return asset.assetId;
  if (references.has(key)) {
    const cached = references.get(key);
    if (Date.parse(cached.expiresAt) > Date.now() + 10000) return cached.fileId;
  }
  const uri = safeImage(key);
  if (!uri) throw Error('参考图已失效，请重新添加');
  const response = await fetch(uri);
  if (!response.ok) throw Error('参考图读取失败');
  const result = await upload(await response.blob());
  references.set(key, result);
  return result.fileId;
}
async function quote(draft, action = 'CREATE', sourceTaskId) {
  let options,
    route = '/image-tasks';
  if (action === 'CREATE') {
    const refs = draft.refs || [];
    const referenceFileIds = refs.length
      ? await Promise.all(refs.map(referenceId))
      : draft.referenceFileIds || [];
    options = {
      prompt: (draft.prompt ?? draft.text).trim(),
      modelCode: draft.model.toLowerCase(),
      aspectRatio: draft.ratio,
      quality: draft.quality,
      imageCount: draft.count,
      remixImageId: draft.remixImageId,
      referenceFileIds,
    };
  } else {
    options = { action, sourceTaskId };
    route += '/' + sourceTaskId + '/' + action.toLowerCase();
  }
  const price = await api('/image-tasks/estimate', 'POST', options);
  const body = action === 'CREATE' ? { ...options, projectId: draft.projectId } : {};
  return { route, body, price };
}
const monitor = new Map();
const nap = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
function signal(name, detail) {
  events.dispatchEvent(new CustomEvent(name, { detail }));
}
// SSE 只同步真实任务进展。流中断时用既有的只读查询兜底，不再发起生成。
async function waitForResult(id, update) {
  try {
    return await taskEvents(id, update);
  } catch {
    let retries = 0, reconnected = false;
    while (true) {
      try {
        const task = await api('/image-tasks/' + id);
        if (task.status >= 2) return task;
        update(task);
        retries = 0;
        if (!reconnected) {
          reconnected = true;
          try {
            return await taskEvents(id, update);
          } catch {
            // 重连仍中断则继续轮询同一任务。
          }
        }
      } catch (error) {
        if (++retries > 4) throw error;
      }
      await nap(Math.min(10000, 900 * 2 ** retries));
    }
  }
}

async function revealTile(tile, index, state, reduced) {
  try {
    const src = await image(tile.file.imageUrl);
    const pic = new Image();
    pic.src = src;
    await pic.decode();
    photos[tile.key] = src;
    tile.ready = true;
  } catch {
    tile.unavailable = true;
  }

  // 先让创作页显示这张成品的模糊首帧。下载和解码时间不计入 V2.0 的显现动画。
  signal('preview', state);
  if (!tile.ready) return;
  const start = performance.now();
  const begin = 730 + 335 * index, end = 4400 + 1100 * index;
  while (tile.percent < 100) {
    if (!reduced) {
      if (document.hidden) await nap(100);
      else await new Promise((resolve) => requestAnimationFrame(resolve));
    }
    const p = reduced ? 1 : Math.min(1, Math.max(0, (performance.now() - start - begin) / (end - begin)));
    const percent = Math.floor(100 * (0.28 * p + 0.72 * (1 - (1 - p) ** 1.5)));
    if (percent === tile.percent) continue;
    tile.fraction = p;
    tile.percent = percent;
    state.progress = Math.floor(state.tiles.reduce((total, item) => total + item.percent, 0) / state.tiles.length);
    signal('preview', state);
  }
}

async function showPreviews(result, state) {
  const files = result.images.filter((file) => !file.deleted && file.imageUrl);
  if (!files.length) return;
  const tiles = files.map((file) => ({ file, key: 'a' + file.assetId, percent: 0, fraction: 0 }));
  state.tiles = tiles;
  state.stage = 'preview';
  state.status = 1;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  signal('preview', state);
  await Promise.all(tiles.map((tile, i) => revealTile(tile, i, state, reduced)));
}

function currentProgress(id) {
  return monitor.get(id);
}

async function watch(id) {
  if (monitor.has(id)) return;
  const state = { taskId: id, status: -1, stage: '', progress: 0 };
  monitor.set(id, state);
  try {
    const result = await waitForResult(id, (update) => {
      const stage = update.stage || (update.status === 0 ? 'queued' : 'generating');
      if (update.version != null && update.version <= (state.version ?? -1)) return;
      state.version = update.version;
      if (state.stage === stage && state.processed === update.processed) return;
      Object.assign(state, { stage, status: update.status, processed: update.processed });
      signal('progress', state);
    });
    if (result.status === 2 || result.status === 6) {
      await Promise.allSettled([balance(), showPreviews(result, state)]);
    }
    // 刷新作品或账单失败时只重读数据，不重播预览，也不重复提交。
    for (let attempt = 0; ; attempt++) {
      try {
        await works();
        await wallet();
        break;
      } catch (error) {
        if (attempt >= 3) throw error;
        await nap(900 * 2 ** attempt);
      }
    }
    signal('settled', result);
  } catch (e) {
    signal('pollError', { id, message: e.message });
  } finally {
    monitor.delete(id);
  }
}
function resume() {
  for (const job of user.jobs) if (job.state === 'busy') watch(job.latest);
}
let submitting = false;
async function generate(draft, expected, prequoted, accept) {
  if (submitting) throw Error('任务正在提交，请稍候');
  submitting = true;
  try {
    const { price, route, body } = prequoted || (await quote(draft));
    if (price.availablePoints < price.costPoints)
      throw Error('点数不足，本次需要 ' + price.costPoints + ' 点，可用 ' + price.availablePoints + ' 点');
    if (price.costPoints !== expected && !(await accept(price.costPoints))) return null;
    const cacheKey = 'zx.submit.' + user.id;
    const previous = JSON.parse(sessionStorage.getItem(cacheKey) || 'null');
    const signature = JSON.stringify([route, body, price.estimateId]);
    const id = previous?.signature === signature ? previous.id : requestId();
    sessionStorage.setItem(cacheKey, JSON.stringify({ signature, id }));
    const accepted = await api(route, 'POST', { ...body, estimateId: price.estimateId, requestId: id });
    sessionStorage.removeItem(cacheKey);
    signal('accepted', accepted);
    await Promise.allSettled([works(), balance()]);
    watch(accepted.taskId);
    return accepted;
  } finally {
    submitting = false;
  }
}

export { generate, quote, costFor, resume, currentProgress };
