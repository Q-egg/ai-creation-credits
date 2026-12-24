import { api, user, publishable, albums, events, pretty, savePhoto, showOriginal } from './store.js';
import { quote, generate, costFor } from './generation.js';
import {
  $,
  el,
  I,
  esc,
  pic,
  loadImages,
  button,
  round,
  tabs,
  facts,
  empty,
  toast,
  filter,
  filterMenu,
  openDialog,
  dialog,
  dialogPage,
  close,
  route,
  navigate,
  draw,
  favoriteButton,
  askPrice,
} from './ui.js';

const searchBar = () =>
  `<div class="search"><input id="query" placeholder="搜索提示词、作品或项目" value="${esc(query)}" aria-label="搜索生成记录">${button('search', I.loupe, 'submit', '', 'aria-label="搜索"')}</div>`;

let query = '',
  stateFilter = 0,
  projectFilter = 0,
  oldest = 0,
  openTaskId = 0,
  frame = 0;
const stateNames = ['全部记录', '生成中', '已完成', '未完成'],
  sortNames = ['最新创建', '最早创建'];
const findTask = (id) => user.jobs.find((j) => j.id === String(id));
const stateText = (t) =>
  t.state === 'busy'
    ? t.status === 0
      ? '排队中'
      : t.previewing
        ? '预览中 ' + t.progress + '%'
        : t.receiving ? '正在接收图片' : '云端生成中'
    : t.state === 'partial'
      ? `已完成 ${t.done} / ${t.count} 张`
      : t.state === 'failed'
        ? t.stopped
          ? '已停止'
          : '生成失败'
        : '已完成';
const stateCode = (t) => (t.state === 'busy' ? 1 : t.state === 'ok' ? 2 : 3);
function historyPage() {
  const projectNames = ['全部项目', ...albums.map((s) => esc(s))];
  if (projectFilter >= projectNames.length) projectFilter = 0;
  return `<nav class="task-navigation">${button('assets', I.back + '我的资产')}<button aria-pressed="true">生成记录</button>${button('projects', '项目')}</nav><div class="history"><div class="history-bar row">${tabs('state', stateNames, stateFilter)}<div class="flex filters">${filter('projectFilter', projectNames[projectFilter], 'folder')}<i class="divider"></i>${filter('oldest', sortNames[oldest], 'orderTime')}</div></div><div id="stories">${groups()}</div></div>`;
}
function groups() {
  const matches = user.jobs
    .filter(
      (t) =>
        (!stateFilter || stateCode(t) === stateFilter) &&
        (!projectFilter || projectFilter === t.project + 1) &&
        [t.title, t.prompt, albums[t.project], t.model]
          .join(' ')
          .toLowerCase()
          .includes(query.toLowerCase().trim())
    )
    .sort((a, b) => b.created.localeCompare(a.created));
  if (!matches.length)
    return empty(
      'clock',
      query
        ? '没有找到相关作品'
        : stateFilter === 1
          ? '当前没有正在生成的图片'
          : user.jobs.length
            ? '暂无匹配的记录'
            : '还没有创作记录',
      user.jobs.length ? button('clearFilters', '查看全部记录', 'pill') : button('studio', '开始创作', 'pill')
    );
  if (oldest) matches.reverse();
  const byDay = new Map();
  for (const t of matches) {
    let day = t.day;
    if (!byDay.has(day)) byDay.set(day, []);
    byDay.get(day).push(t);
  }
  return [...byDay]
    .map(
      ([day, rows]) =>
        `<section class="day"><h2>${pretty(day.slice(5))}${['今天', '昨天'].includes(pretty(day.slice(5))) ? `<small>${+day.slice(5, 7)} 月 ${+day.slice(-2)} 日</small>` : ''}</h2><div class="story-grid">${rows.map(storyCard).join('')}</div></section>`
    )
    .join('');
}
function storyCard(t) {
  const busy = t.state === 'busy',
    ok = t.state === 'ok',
    failed = t.state === 'failed';
  const saved =
    t.keys.length && !busy && user.favorites.has(t.keys[0])
      ? '<span class="saved-badge" aria-hidden="true">' + I.like + '</span>'
      : '';
  const tag = ok
    ? ''
    : `<span class="tag" data-progress="${t.id}">${I[busy ? 'clock' : 'multi']}${stateText(t)}</span>`;
  const cover =
    !t.keys.length && !failed && !busy
      ? I.image + '作品已删除'
      : failed
        ? I.image + (t.stopped ? '已停止，点数已退回' : '生成失败，点数已退回')
        : (t.keys
            .slice(0, busy ? 2 : Math.min(2, t.done))
            .map((k) => pic(k, t.title))
            .join('') || I.image) +
          saved +
          tag +
          (busy ? `<i class="progress" style="width:${t.progress}%"></i>` : '');
  const info = `${t.time.slice(-5)} · ${esc(albums[t.project] || '原项目')} · ${t.count} 张`;
  const cta = busy
    ? button('detail', '查看进度', 'pill', t.id)
    : ok
      ? button('recreate', '再次创作', 'pill', t.id)
      : button('retry', failed ? '重试' : `补 ${t.count - t.done} 张`, 'pill redo', t.id);
  return `<article>${button('detail', cover, 'gallery-pair ' + (busy && !t.keys.length ? 'waiting' : failed ? 'failed' : ''), t.id, `aria-label="查看${esc(t.title)}详情"`)}
 <div class="story-info">${button('detail', `<strong class="clip">${esc(t.title)}</strong><small class="clip">${info}</small>`, 'story-text', t.id)}${cta}</div></article>`;
}
function renderStories() {
  if (route.view === 'history') {
    el('stories').innerHTML = groups();
    loadImages(el('stories'));
  }
}
function clearFilters() {
  query = '';
  projectFilter = stateFilter = oldest = 0;
}
function detail(id, editing = false, i = 0) {
  const t = findTask(id);
  if (!t) return toast('作品已不存在');
  i = Math.min(i, Math.max(0, t.keys.length - 1));
  openTaskId = t.id;
  frame = i;
  const busy = t.state === 'busy',
    failed = t.state === 'failed',
    retry = ['partial', 'failed'].includes(t.state),
    doneKeys = t.keys.slice(0, t.done);
  const thumb =
    doneKeys.length > 1 && !editing
      ? `<div class="thumbrow">${doneKeys.map((k, j) => button('frame', pic(k, `第 ${j + 1} 张`), '', j, `aria-pressed="${j === i}"`)).join('')}</div>`
      : '';
  const heading = `<div><h2 id="modalTitle">${editing ? '再次创作' : esc(t.title)}</h2><span class="dim">${esc(albums[t.project] || '原项目')} · ${pretty(t.time)}</span></div>`;
  const prompt = `<section><h4>提示词</h4><p>${esc(t.prompt)}</p></section>`;
  const options = (name, k, list, selected) =>
    `<label>${name}<select id="${k}">${list.map((v) => `<option value="${v}" ${v === selected ? 'selected' : ''}>${v}${k === 'cnt' ? ' 张' : ''}</option>`).join('')}</select></label>`;
  const models = [
    'Mini',
    'Normal',
    ...(user.member >= 0 ? ['High'] : []),
    ...(user.member === 2 ? ['Max'] : []),
  ];
  const editor = `<label><h4>提示词</h4><textarea id="words" maxlength="500" placeholder="描述你想要的画面">${esc(t.prompt)}</textarea></label>
 <div class="edit-options">${options('模型', 'model', models, t.model)}${options('比例', 'ratio', ['1:1', '3:4', '4:3', '16:9', '9:16', '3:2', '2:3', '21:9'], t.ratio)}${options('画质', 'quality', user.member >= 1 ? ['1K', '2K'] : ['1K'], t.quality)}${options('数量', 'cnt', [1, 2, 3, 4], t.count)}</div>
 <div class="dim">提交时按最新报价冻结点数，未生成的部分将退回。</div>`;
  const details = facts([
    ['任务状态', `<span data-progress="${t.id}">${stateText(t)}</span>`],
    ['生成参数', `${t.model} · ${t.ratio} · ${t.quality} · ${t.count} 张`],
    [busy ? '预计消耗' : '实际消耗', `${busy ? t.frozen : t.spent} 点`],
  ]);
  const actions = editing
    ? `<span id="editingPrice" class="dim"></span>` + button('run', '生成图片', 'solid', t.id)
    : busy
      ? (t.status === 0 ? button('cancelTask', '停止生成', 'line', t.latest) : '') +
        button('close', '后台生成', 'black grow')
      : (t.keys[i] ? favoriteButton(t.keys[i]) + round('download', 'download', '下载图片', t.id) : '') +
        (retry ? button('retry', failed ? '重试' : '补 ' + (t.count - t.done) + ' 张', 'pill', t.id) : '') +
        (publishable(t.keys[i]) ? button('publishHistory', '发布', 'line', t.keys[i]) : '') +
        button('recreate', '再次创作', 'solid', t.id);
  openDialog(
    editing ? 'editor' : 'detail',
    `<div class="work">${round('close', 'x', '关闭', '', 'float-close')}
 <div class="poster ${busy && !t.keys[i] ? 'waiting' : ''}">${t.keys[i] ? pic(t.keys[i], t.title) : empty('image', busy ? '正在生成' : failed ? esc(t.stopped ? '已停止，未扣点' : t.reason || '生成失败，未扣点') : '原图已删除')}${busy ? `<span class="progress-state" data-progress="${t.id}">${stateText(t)}</span><i class="progress" style="width:${t.progress}%"></i>` : ''}</div>
 <div class="inspector">${heading}${editing ? editor : thumb + prompt + details}<footer>${actions}</footer></div></div>`,
    'viewer'
  );
  if (t.keys[i]) showOriginal($('#pop .poster img'), t.keys[i]);
  if (editing) updatePrice();
}
const readDraft = () => ({
  prompt: el('words').value.trim(),
  model: el('model').value,
  ratio: el('ratio').value,
  quality: el('quality').value,
  count: +el('cnt').value,
});
function updatePrice() {
  const d = readDraft();
  el('editingPrice').textContent =
    '预计 ' +
    (d.prompt ? d.count * costFor(d) + (findTask(openTaskId)?.referenceFileIds?.length || 0) * 5 : 0) +
    ' 点';
  $('[data-act="run"]').disabled = !d.prompt;
}

let retryQuote;
async function retryJob(id) {
  const t = findTask(id);
  if (!t || t.state === 'busy') return;
  retryQuote = await quote(t, 'RETRY', t.latest);
  const price = retryQuote.price;
  dialog(
    'retry',
    t.done ? '补齐剩余图片' : '重试生成',
    `<p>${esc(t.title)}</p>` +
      facts([
        ['本次生成', price.imageCount + ' 张'],
        ['预计消耗', price.costPoints + ' 点'],
      ]) +
      '<div class="dialog-note">仅生成缺少的图片，已完成的作品会保留。</div>',
    button('close', '取消', 'pill') + button('retryNow', '确认生成', 'solid', id)
  );
}
async function runJob(id, retry = false) {
  const t = findTask(id);
  if (!t || t.state === 'busy') return;
  let draft = t,
    quoted = retry ? retryQuote : null;
  if (!retry) {
    draft = { ...readDraft(), projectId: t.projectId, referenceFileIds: t.referenceFileIds };
    if (
      draft.prompt === t.prompt &&
      draft.count === t.count &&
      draft.ratio === t.ratio &&
      draft.model === t.model &&
      draft.quality === t.quality
    )
      quoted = await quote(t, 'REGENERATE', t.latest);
  }
  const estimate = retry
    ? quoted.price.costPoints
    : costFor(draft) * draft.count + (draft.referenceFileIds?.length || 0) * 5;
  const result = await generate(draft, estimate, quoted, askPrice);
  if (!result) return;
  clearFilters();
  navigate('history');
  detail(result.messageTaskId);
}
function showUpdate({ detail: task }) {
  const running = user.jobs.find((t) => t.latest === task.taskId);
  if (!running) return;
  if (task.status <= 1) {
    running.status = task.status;
    running.receiving = task.stage === 'receiving';
    running.progress = 0;
  }
  renderStories();
  if (dialogPage === 'detail' && openTaskId === running.id) detail(openTaskId);
}
events.addEventListener('preview', ({ detail: update }) => {
  const job = user.jobs.find((t) => t.latest === update.taskId);
  if (!job || job.state !== 'busy') return;
  let redraw = !job.previewing;
  job.status = 1;
  job.previewing = true;
  job.progress = update.progress;
  for (const tile of update.tiles) {
    if (tile.percent !== 100 || job.keys.includes(tile.key)) continue;
    job.keys.push(tile.key);
    job.done = job.keys.length;
    redraw = true;
  }
  if (redraw) {
    renderStories();
    if (dialogPage === 'detail' && openTaskId === job.id) detail(job.id, false, frame);
  }
  for (const node of document.querySelectorAll('[data-progress="' + job.id + '"]')) {
    const text = stateText(job);
    const label = node.lastChild;
    if (label?.nodeType === Node.TEXT_NODE && label.data !== text) label.data = text;
    const progress = node.nextElementSibling;
    if (progress?.classList.contains('progress')) progress.style.width = job.progress + '%';
  }
});
events.addEventListener('progress', showUpdate);
events.addEventListener('settled', showUpdate);
function search(value) {
  query = value;
  renderStories();
}
const historyActions = {
  search() {
    el('query').focus();
    renderStories();
  },
  state(v) {
    stateFilter = +v;
    draw();
  },
  projectFilter: (v, node) =>
    filterMenu(node, 'setProject', ['全部项目', ...albums.map((s) => esc(s))], projectFilter),
  oldest: (v, node) => filterMenu(node, 'setSort', sortNames, oldest),
  setProject(v) {
    projectFilter = +v;
    draw();
  },
  setSort(v) {
    oldest = +v;
    draw();
  },
  clearFilters() {
    clearFilters();
    draw();
  },
  detail(v, node, e) {
    const i = e.target.tagName === 'IMG' ? [...node.children].indexOf(e.target) : 0;
    detail(v, false, Math.max(i, 0));
  },
  publishHistory(key) {
    close();
    window.app.publish([key]);
  },
  frame: (v) => detail(openTaskId, false, +v),
  download: () => savePhoto(findTask(openTaskId).keys[frame]),
  recreate: (id) => detail(id, true, id === openTaskId ? frame : 0),
  retry: retryJob,
  retryNow: (id) => runJob(id, true),
  run: (id) => runJob(id),
  async cancelTask(id) {
    await api('/image-tasks/' + id + '/cancel', 'POST');
    close();
    toast('任务已停止，冻结点数已退回');
  },
};

export { historyPage, historyActions, searchBar, search, renderStories, detail, updatePrice };
