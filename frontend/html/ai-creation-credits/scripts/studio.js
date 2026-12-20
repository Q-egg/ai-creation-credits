import { editorMarkup } from './editor.js';
document.body.insertAdjacentHTML('beforeend', editorMarkup);

import { mountLibrary } from './assets.js';
const app = parent.app;
const { user, photos: images, icon: icons, projects, esc, safeImage } = app;
const $ = (s) => document.querySelector(s),
  all = (s) => Array.from(document.querySelectorAll(s)),
  id = (k) => document.getElementById(k);
const pic = (path, desc = '') => '<img alt="' + esc(desc) + '" src="' + esc(safeImage(path)) + '">';
const newDraft = (text = '', refs = [], ratio = '1:1', count = 1) => ({
  text,
  refs,
  ratio,
  count,
  model: 'Normal',
  quality: '1K',
});
const vault = id('vault'),
  shelfUp = () => document.body.classList.contains('insideAssets');
const words = id('words'),
  shots = [],
  drafts = [],
  freshDrafts = [],
  albums = [];
const ideas = app.content
  .filter((w) => w.style.idea || !w.presentation)
  .sort((a, b) => (a.style.idea?.position ?? 99) - (b.style.idea?.position ?? 99))
  .map((w) => {
    const info = w.style.idea;
    return [
      info?.title || w.title,
      info?.prompt || w.body,
      w.key,
      info?.ratio || '3:4',
      info?.aspect || 1.12,
    ];
  });
const fav = { has: (i) => user.favorites.has(shots[i]?.[3][0]) },
  savedIdeas = { has: (i) => user.favorites.has(ideas[i]?.[2]) };
let task = null,
  active = 0,
  section = 'rec',
  view = 'new',
  projectIndex = 0,
  showFav = false,
  submitting = false,
  library;
const draft = () => (view === 'new' ? freshDrafts[projectIndex] : drafts[active]);
const draftKey = (projectId) => 'zx.draft.' + user.id + '.' + projectId;
function savedDraft(p) {
  let d = null;
  try {
    d = JSON.parse(sessionStorage.getItem(draftKey(p.projectId)));
  } catch {}
  if (
    d &&
    typeof d.text === 'string' &&
    ['Mini', 'Normal', 'High', 'Max'].includes(d.model) &&
    ['1K', '2K'].includes(d.quality) &&
    /^\d{1,2}:\d{1,2}$/.test(d.ratio) &&
    [1, 2, 3, 4].includes(d.count)
  )
    return { ...d, refs: [] };
  if (!vault && p.isDefault && user.id === '20001')
    return newDraft(
      '雨夜，一个人撑伞站在街口等红灯，路面映着霓虹灯的光。拍两张胶片质感的照片。',
      [],
      '1:1',
      2
    );
  return newDraft();
}
function updateAlbums() {
  const old = albums.map((a, i) => ({ ...a, draft: freshDrafts[i] }));
  const lastProject = old[projectIndex]?.projectId;
  albums.length = freshDrafts.length = 0;
  for (const p of [...projects, ...app.archivedProjects]) {
    const prev = old.find((a) => a.projectId === p.projectId);
    albums.push({ ...p, ids: [], last: prev?.last ?? null, date: app.localDay(Date.parse(p.createTime)) });
    freshDrafts.push(prev?.draft || savedDraft(p));
  }
  projectIndex = Math.max(
    0,
    projects.findIndex((p) => p.projectId === lastProject)
  );
}
const recordIndex = new Map();
function syncRecords() {
  const rows = user.jobs.filter(
    (t) => t.keys.length && t.state !== 'busy' && t.keys.some((k) => !app.assetFor(k)?.trash)
  );
  const layout = (t) => app.workFor(t.keys[0])?.style.studio;
  rows.sort((a, b) => (layout(a)?.position ?? -1) - (layout(b)?.position ?? -1));
  for (const p of albums) p.ids = [];
  for (const row of rows) {
    const original = {
      ...newDraft(row.prompt, [], row.ratio, row.count),
      quality: row.quality,
      model: row.model,
    };
    const key = row.id;
    const i = recordIndex.get(key) ?? shots.length;
    recordIndex.set(key, i);
    shots[i] = [
      row.title,
      app.pretty(row.time),
      row.prompt,
      row.keys,
      row.ratio,
      layout(row)?.aspect || 1.08,
      original,
      row.latest,
    ];
    if (!drafts[i]) drafts[i] = { ...original, refs: [] };
    if (row.project >= 0) albums[row.project].ids.push(i);
    if (row.project !== 0) albums[0].ids.push(i);
  }
  for (const p of albums) if (!p.ids.includes(p.last)) p.last = p.ids[0] ?? null;
}
function updateIdentity() {
  $('.original img').src = safeImage(user.avatar);
  if (vault) {
    $('.nick h2').textContent = user.nick;
    id('bio').textContent = user.bio;
    $('#identity img').src = safeImage(user.avatar);
  }
}
window.updateIdentity = updateIdentity;
function points(d) {
  return app.costFor(d) * d.count + 5 * d.refs.length;
}

function estimate() {
  const d = draft(),
    n = [...words.value.trim()].length,
    total = points(d);
  id('length').textContent = [...words.value].length + ' / 500';
  id('cost').hidden = !n;
  id('total').textContent = total;
  id('generate').disabled = !n;
  $('#model b').textContent = d.model;
  id('summary').innerHTML = [d.ratio, d.quality, d.count + ' 张'].join('<i></i>');
  id('addRef').disabled = d.refs.length === 3;
  generationControls();
  if (!vault && view === 'new')
    sessionStorage.setItem(draftKey(albums[projectIndex].projectId), JSON.stringify({ ...d, refs: [] }));
}
function populate() {
  const d = draft();
  words.value = d.text;
  words.scrollTop = 0;
  id('refs').innerHTML = d.refs
    .map(
      (k, i) =>
        '<div class="ref"><button class="openRef" aria-label="查看参考图 ' +
        (i + 1) +
        '">' +
        pic(k, '参考图') +
        '</button><button class="remove" aria-label="移除参考图 ' +
        (i + 1) +
        '">' +
        icons.x +
        '</button></div>'
    )
    .join('');
  estimate();
}
function columnCount() {
  return view === 'new'
    ? innerWidth >= 1480
      ? 5
      : innerWidth >= 1080
        ? 4
        : innerWidth >= 720
          ? 3
          : 2
    : innerWidth >= 720 && innerWidth <= 985
      ? 3
      : 2;
}
function grid() {
  const record = section === 'rec',
    query = $('.query input').value.trim(),
    cols = Array.from({ length: columnCount() }, () => []),
    y = cols.map(() => 0);
  const source = record
    ? albums[projectIndex].ids.map((index) => [shots[index], index])
    : ideas.map((item, i) => [item, i]);
  source.forEach(([entry, i]) => {
    const [title, date, prompt, files, , height] = entry,
      name = esc(title),
      key = record ? files[0] : entry[2],
      saved = record ? fav.has(i) : savedIdeas.has(i);
    if ((showFav && !saved) || (query && !(title + ' ' + (record ? prompt : date)).includes(query))) return;
    const aspect = record ? height : entry[4],
      multi = record && shots[i][6].count > 1;
    const item =
      '<article class="memory" data-idx="' +
      i +
      '"><button class="thumb" style="aspect-ratio:1/' +
      aspect +
      '" title="' +
      (record ? date + '  ' : '') +
      name +
      '">' +
      pic(key, title) +
      (multi ? '<span>' + icons.reference + '</span>' : '') +
      '</button><div class="legend"><button class="name">' +
      name +
      '</button><button class="heart" aria-pressed="' +
      saved +
      '" aria-label="收藏' +
      name +
      '">' +
      icons.like +
      '</button></div></article>';
    const n = y.indexOf(Math.min(...y));
    cols[n].push(item);
    y[n] += aspect + 0.32;
  });
  id('stream').innerHTML = cols.map((col) => '<div class="strip">' + col.join('') + '</div>').join('');
  id('noMatch').hidden = Boolean(cols[0].length);
  id('noMatch').textContent = query
    ? '没有搜到相关作品'
    : showFav
      ? '还没有收藏作品'
      : '这个项目还没有创作记录';
}
function display() {
  const data = shots[active],
    isNew = view === 'new';
  $('.stage').hidden = isNew;
  $('main').classList.toggle('blank', isNew);
  $('#project span').textContent = albums[projectIndex].name;
  id('backWork').hidden = !isNew || albums[projectIndex].last === null;
  if (!isNew) {
    id('publishResult').hidden = task?.index === active || !data[3].some(app.publishable);
    id('lastPrompt').textContent = data[2];
    id('when').textContent = data[1];
    const board = id('previews');
    board.inert = false;
    board.nextElementSibling.inert = false;
    board.removeAttribute('aria-busy');
    board.classList.remove('waiting');
    board.classList.toggle('many', data[3].length > 2);
    board.classList.toggle('single', data[3].length === 1);
    board.innerHTML = data[3]
      .map(
        (k, i) =>
          '<div class="tile"><button class="openPic" aria-label="放大第' +
          (i + 1) +
          '张图片">' +
          pic(k, data[0]) +
          '</button><button class="pin">' +
          icons.reference +
          '用作参考图</button></div>'
      )
      .join('');
    id('star').setAttribute('aria-pressed', String(fav.has(active)));
  }
  populate();
  grid();
  if (task) renderProgress();
}

const pop = id('popup'),
  panel = id('panel'),
  light = id('fullscreen'),
  field = $('.query input'),
  notice = id('notice');
let opener,
  timer,
  photoList = [],
  photoIndex = 0,
  showingRef = false;
function say(msg) {
  clearTimeout(timer);
  notice.textContent = msg;
  notice.hidden = false;
  timer = setTimeout(() => (notice.hidden = true), 2300);
}
function closePop() {
  if (opener) opener.setAttribute('aria-expanded', 'false');
  pop.hidden = true;
  opener = null;
}
function popup(btn, markup, cls = '') {
  if (btn === opener) {
    closePop();
    return false;
  }
  closePop();
  opener = btn;
  btn.setAttribute('aria-expanded', 'true');
  pop.hidden = false;
  pop.className = 'popover ' + cls;
  pop.innerHTML = markup;
  const rect = btn.getBoundingClientRect(),
    size = pop.getBoundingClientRect();
  const x = rect.x + Math.min(0, rect.width / 2 - size.width / 2);
  pop.style.left = Math.max(10, Math.min(innerWidth - size.width - 10, x)) + 'px';
  pop.style.top =
    Math.max(8, innerHeight - rect.bottom > size.height + 14 ? rect.bottom + 9 : rect.y - size.height - 9) +
    'px';
  return true;
}
function modal(title, html) {
  closePop();
  $('.dialog-head h2').textContent = title;
  $('#panel .body').innerHTML = html;
  panel.showModal();
}
function listItem(sym, chosen = false) {
  return (
    '<button class="lineChoice">' +
    (sym ? icons[sym] : '') +
    '<span></span>' +
    (chosen ? icons.check : '') +
    '</button>'
  );
}
function choices(anchor, entries) {
  if (!popup(anchor, entries.map((e) => listItem(e[1], e[3])).join(''), 'listMenu')) return;
  all('.lineChoice').forEach((el, i) => {
    el.querySelector('span').textContent = entries[i][0];
    el.onclick = () => {
      closePop();
      entries[i][2]();
    };
  });
}
document.addEventListener('pointerdown', (e) => {
  if (opener && !pop.contains(e.target) && !opener.contains(e.target)) closePop();
});
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && opener) {
    const previous = opener;
    closePop();
    previous.focus({ preventScroll: true });
    e.preventDefault();
  } else if (e.key === 'Escape' && !panel.open && !light.open && !detail.open && !$('.query').hidden)
    id('endQuery').click();
  if (e.key === 'Enter' && (e.metaKey || e.ctrlKey) && e.target === words) {
    e.preventDefault();
    id('generate').click();
  }
});
id('cancel').onclick = () => panel.close();
panel.onclick = (e) => {
  if (e.target === panel) {
    const r = panel.getBoundingClientRect();
    if (e.clientX < r.x || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) panel.close();
  }
};
function changeTab(next, onlyFav = false) {
  section = next;
  showFav = onlyFav;
  $('#rec').textContent = onlyFav ? '我的收藏' : '创作记录';
  for (const tab of ['rec', 'insp']) id(tab).setAttribute('aria-pressed', String(section === tab));
  field.value = '';
  field.placeholder = section === 'insp' ? '搜索灵感' : '搜索创作记录';
  field.setAttribute('aria-label', field.placeholder);
  $('.query').hidden = true;
  id('flow').scrollTop = 0;
  grid();
  closePop();
}
id('rec').onclick = () => changeTab('rec');
id('insp').onclick = () => changeTab('insp');
id('search').onclick = () => {
  $('.query').hidden = !$('.query').hidden;
  if (!$('.query').hidden) field.focus();
  else {
    field.value = '';
    grid();
  }
};
id('endQuery').onclick = () => {
  $('.query').hidden = true;
  field.value = '';
  grid();
};
field.oninput = () => {
  grid();
  id('flow').scrollTop = 0;
};
function blank() {
  closePop();
  view = 'new';
  display();
  id('flow').scrollTop = 0;
  $('.workspace').scrollTop = 0;
  words.focus({ preventScroll: true });
}
function recall(i) {
  view = 'work';
  active = i;
  albums[projectIndex].last = i;
  closePop();
  display();
  $('.workspace').scrollTop = 0;
  id('flow').scrollTop = 0;
}

function toggleFavorite(i) {
  const key = section === 'insp' ? ideas[i][2] : shots[i][3][0];
  return saveWork(key);
}
async function saveWork(key) {
  try {
    await app.reaction(key, 'SAVE', !user.favorites.has(key));
  } catch (e) {
    say(e.message);
  }
}
window.syncSaved = () => {
  if (detail.open) {
    const key = detailData.files[slide];
    app.renderSave(id('bookmark'), key);
    const heart = sourceButton?.closest('article')?.querySelector('.heart');
    if (heart && slide === 0) {
      const liked = user.favorites.has(key);
      heart.setAttribute('aria-pressed', String(liked));
      heart.title = liked ? '取消收藏' : '收藏作品';
      heart.setAttribute('aria-label', heart.title);
    }
    refreshAlbum = true;
  } else if (shelfUp()) library.sync();
  else grid();
  id('star').setAttribute('aria-pressed', String(fav.has(active)));
};

const detail = id('detail'),
  sheet = $('.spread'),
  plate = id('plate'),
  shade = $('.shade'),
  track = id('flow');
const noMotion = matchMedia('(prefers-reduced-motion: reduce)');
let detailData,
  slide = 0,
  sourceButton,
  phase = '',
  transitions = [],
  backPoint = null;
const ease = 'cubic-bezier(.22,.72,.22,1)';
function tween(node, frames, ms, delay = 0, curve = ease) {
  if (noMotion.matches || !node.animate) return;
  const a = node.animate(frames, { duration: ms, delay, easing: curve, fill: 'both' });
  transitions.push(a);
}
async function play(finish) {
  const list = transitions;
  transitions = [];
  const end = Promise.all(list.map((x) => x.finished.catch(() => {})));
  if (list.length) await end;
  finish();
  list.forEach((x) => x.cancel());
}
function photoFrame(rect, w, h, r) {
  const scale = Math.max(rect.width / w, rect.height / h);
  const dx = (w * scale - rect.width) / 2,
    dy = (h * scale - rect.height) / 2;
  return {
    transform: 'translate3d(' + (rect.left - dx) + 'px,' + (rect.top - dy) + 'px,0) scale(' + scale + ')',
    clipPath:
      'inset(' +
      dy / scale +
      'px ' +
      dx / scale +
      'px round ' +
      r.map((n) => n / scale + 'px').join(' ') +
      ')',
  };
}
const fullCorners = [16, 16, 16, 16];
function openingShape() {
  return innerWidth <= 840 ? [20, 20, 0, 0] : [20, 0, 0, 20];
}
function fly(image, from, to, ms, begin, end, fade = false) {
  if (noMotion.matches || !image.animate || !from.width || !to.width) return null;
  const w = image.naturalWidth || 960,
    h = image.naturalHeight || 720;
  const clone = document.createElement('img');
  clone.src = image.src;
  clone.className = 'movingPrint';
  clone.alt = '';
  Object.assign(clone.style, { width: w + 'px', height: h + 'px', left: '0px', top: '0px' });
  detail.append(clone);
  tween(clone, [photoFrame(from, w, h, begin), photoFrame(to, w, h, end)], ms);
  if (fade) tween(clone, [{ opacity: 1 }, { opacity: 0 }], ms * 0.4, ms * 0.6);
  return clone;
}
function printData(index) {
  if (shelfUp()) return library.assetNote(index);
  if (section === 'rec') {
    const [title, date, text, files, ratio] = shots[index];
    return {
      record: true,
      index,
      title,
      date,
      text,
      files,
      ratio,
      by: albums[projectIndex].name,
      model: shots[index][6]?.model || 'Normal',
      quality: shots[index][6]?.quality || '1K',
    };
  }
  const [title, text, file, ratio] = ideas[index];
  return {
    record: false,
    index,
    title,
    date: '',
    text,
    files: [file],
    ratio,
    by: '灵感推荐',
    model: 'Normal',
    quality: '1K',
  };
}
id('publishOne').onclick = () => app.publish([detailData.files[slide]]);
id('publishResult').onclick = () => app.publish(shots[active][3].filter(app.publishable));
function setPicture(n) {
  const { files, title } = detailData;
  slide = (n + files.length) % files.length;
  id('publishOne').hidden = !detailData.record || !app.publishable(files[slide]);
  app.renderSave(id('bookmark'), files[slide]);
  plate.src = safeImage(files[slide]);
  plate.alt = title + ' 第 ' + (slide + 1) + ' 张';
  id('fraction').textContent = slide + 1 + ' / ' + files.length;
  all('#siblings button').forEach((b, i) => b.setAttribute('aria-pressed', String(slide === i)));
  id('savePhoto').href = plate.src;
  id('savePhoto').download = title + '-' + (slide + 1) + '.webp';
}
function stepPicture(n) {
  if (phase !== 'open' || detailData.files.length === 1 || slide === n) return;
  setPicture(n);
  if (!noMotion.matches)
    plate.animate([{ opacity: 0.65 }, { opacity: 1 }], { duration: 150, easing: 'ease-out' });
}
function openDetails(i, button) {
  if (phase || detail.open) return;
  closePop();
  phase = 'opening';
  sourceButton = button;
  const d = (detailData = printData(i));
  if (shelfUp()) library.updateNote(i);
  else detail.classList.remove('trashed', 'collected');
  const group = d.files.length > 1;
  detail.classList.toggle('landscape', ['16:9', '4:3', '3:2'].includes(d.ratio));
  const fields = {
    where: d.by,
    moment: d.date,
    workName: d.title,
    description: d.text,
    whichRatio: d.ratio,
    whichNumber: d.files.length + ' 张',
    whichQuality: d.quality,
    whichModel: d.model,
    startHere: d.record ? '继续创作' : '做同款',
  };
  Object.entries(fields).forEach(([key, val]) => (id(key).textContent = val));
  $('#copyText').innerHTML = icons.copy + '复制';
  $('.ownerLine img').src = d.record ? $('.original img').src : images[d.files[0]];

  $('.pictureNav').hidden = $('.groupBox').hidden = !group;
  id('siblings').innerHTML = group
    ? d.files.map((k, j) => '<button aria-label="查看第 ' + (j + 1) + ' 张">' + pic(k) + '</button>').join('')
    : '';
  setPicture(0);
  const image = button.querySelector('img'),
    start = image.getBoundingClientRect();
  detail.showModal();
  detail.focus({ preventScroll: true });
  $('.workText').scrollTop = 0;
  const end = plate.getBoundingClientRect();
  const flying = fly(image, start, end, 300, fullCorners, openingShape());
  if (flying) plate.style.visibility = 'hidden';
  tween(shade, [{ opacity: 0 }, { opacity: 1 }], 215);
  tween(
    sheet,
    [
      { opacity: 0, transform: 'translateY(7px) scale(.98)' },
      { opacity: 1, transform: 'none' },
    ],
    190,
    100
  );
  tween($('.pictureNav'), [{ opacity: 0 }, { opacity: 1 }], 110, 215);
  play(() => {
    if (flying) {
      flying.remove();
      plate.style.visibility = '';
    }
    phase = 'open';
  });
}
function snapshot() {
  if (shelfUp()) return library.cloneShelf();
  const main = $('main'),
    r = main.getBoundingClientRect();
  const layer = main.cloneNode(true);
  layer.inert = true;
  layer.setAttribute('aria-hidden', 'true');
  Object.assign(layer.style, {
    position: 'fixed',
    top: r.top + 'px',
    left: r.left + 'px',
    height: r.height + 'px',
    width: r.width + 'px',
    pointerEvents: 'none',
    background: 'white',
    margin: 0,
  });
  layer.classList.add('previousStage');
  const scroll = track.scrollTop,
    inner = $('.workspace').scrollTop;
  return (before) => {
    if (before) detail.insertBefore(layer, shade);
    else document.body.appendChild(layer);
    layer.querySelector('#flow').scrollTop = scroll;
    layer.querySelector('.workspace').scrollTop = inner;
    return layer;
  };
}
function destinationRect(img) {
  const r = img.getBoundingClientRect();
  if (getComputedStyle(img).objectFit !== 'contain') return r;
  const w = plate.naturalWidth,
    h = plate.naturalHeight;
  if (!w || !h) return r;
  const scale = Math.min(r.width / w, r.height / h);
  return {
    width: w * scale,
    height: h * scale,
    left: r.left + (r.width - w * scale) / 2,
    top: r.top + (r.height - h * scale) / 2,
  };
}
function scrollState() {
  return {
    tab: section,
    favorites: showFav,
    query: field.value,
    searchOpen: !$('.query').hidden,
    scroll: track.scrollTop,
    y: window.scrollY,
    project: projectIndex,
    top: words.scrollTop,
  };
}
function restoreScroll(state) {
  if (!state || state.project !== projectIndex) return;
  changeTab(state.tab, state.favorites);
  field.value = state.query;
  $('.query').hidden = !state.searchOpen;
  grid();
  track.scrollTop = state.scroll;
  window.scrollTo(0, state.y);
  words.scrollTop = state.top;
}
function rememberList() {
  if (view === 'new') backPoint = scrollState();
}
function enterEditor(i) {
  if (shelfUp()) {
    projectIndex = library.startStudio(i);
    changeTab('rec');
    recall(i);
    return;
  }
  rememberList();
  recall(i);
  window.scrollTo(0, 0);
}
function returnToList() {
  if (view === 'new') {
    words.focus({ preventScroll: true });
    return;
  }
  const mount = snapshot();
  blank();
  restoreScroll(backPoint);
  backPoint = null;
  const previous = mount(false);
  tween(
    previous,
    [
      { opacity: 1, transform: 'translateY(0)' },
      { opacity: 0, transform: 'translateY(6px)' },
    ],
    195
  );
  play(() => previous.remove());
}
function dismissDetails(mode = 'close') {
  if (phase === 'opening') {
    const running = detail.getAnimations({ subtree: true });
    running.forEach((a) => a.finish());
    return Promise.allSettled(running.map((a) => a.finished)).then(() =>
      requestAnimationFrame(() => {
        if (phase === 'open') dismissDetails(mode);
      })
    );
  }
  if (phase !== 'open') return;
  phase = 'leaving';
  detail.setAttribute('aria-busy', 'true');
  const d = detailData,
    editing = mode === 'edit',
    remix = mode === 'copy';
  const source = sourceButton.querySelector('img'),
    from = plate.getBoundingClientRect();
  let old, targetImage, flight;
  if (editing) {
    const mount = snapshot();
    enterEditor(d.index);
    targetImage = all('.tile img')[slide];
    const to = destinationRect(targetImage);
    old = mount(true);
    flight = fly(plate, from, to, 305, openingShape(), fullCorners);
    if (flight) targetImage.style.visibility = 'hidden';
    tween(old, [{ opacity: 1 }, { opacity: 0 }], 230, 18);
    tween(shade, [{ opacity: 1 }, { opacity: 0 }], 260, 16);
    tween(sheet, [{ opacity: 1 }, { opacity: 0, transform: 'translateY(4px)' }], 165);
  } else {
    const to = source.getBoundingClientRect();
    if (!remix && mode !== 'reference' && to.width && to.bottom > 0 && to.top < innerHeight) {
      flight = fly(plate, from, to, 252, openingShape(), fullCorners, slide !== 0);
    }
    tween(shade, [{ opacity: 1 }, { opacity: 0 }], 225);
    tween(
      sheet,
      [{ opacity: 1 }, { opacity: 0, transform: 'translateY(5px) scale(.985)' }],
      flight ? 162 : 190
    );
  }
  if (flight) plate.style.visibility = 'hidden';
  const restoreFocus = sourceButton;
  play(() => {
    if (flight) flight.remove();
    source.style.visibility = '';
    plate.style.visibility = '';
    if (targetImage) targetImage.style.visibility = '';
    if (old) old.remove();
    detail.removeAttribute('aria-busy');
    phase = '';
    detail.close();
    if (shelfUp()) {
      library.afterNote();
      return;
    }
    if (remix) {
      Object.assign(draft(), newDraft(d.text, [], d.ratio, d.files.length));
      populate();
      words.focus({ preventScroll: true });
      if (innerWidth <= 985 && view === 'work') $('.compose').scrollIntoView({ block: 'nearest' });
      if (!noMotion.matches)
        $('.compose').animate(
          [{ boxShadow: '0 0 0 2px #ff244233' }, { boxShadow: '0 0 0 2px transparent' }],
          { duration: 500 }
        );
    } else if (mode === 'reference') {
      addRefs([d.files[slide]]);
    } else if (!editing && restoreFocus.isConnected) restoreFocus.focus({ preventScroll: true });
    if ((showFav && !(d.record ? fav : savedIdeas).has(d.index)) || refreshAlbum) {
      grid();
      refreshAlbum = false;
    }
  });
}
id('dismiss').onclick = () => dismissDetails();
detail.oncancel = (e) => {
  e.preventDefault();
  dismissDetails();
};
detail.onclick = (e) => {
  if (e.target === shade || e.target === detail) dismissDetails();
};
id('pageLeft').onclick = () => stepPicture(slide - 1);
id('pageRight').onclick = () => stepPicture(slide + 1);
id('siblings').onclick = (e) => {
  const b = e.target.closest('button');
  if (b) stepPicture(all('#siblings button').indexOf(b));
};
detail.onkeydown = (e) => {
  if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
    e.preventDefault();
    stepPicture(slide + (e.key === 'ArrowRight' ? 1 : -1));
  }
};
id('workImage').onclick = () => {
  if (phase === 'open') openPhoto(detailData.files, slide, true);
};
id('startHere').onclick = () => dismissDetails(detailData.record ? 'edit' : 'copy');
id('asReference').onclick = () => dismissDetails('reference');
id('bookmark').onclick = () => saveWork(detailData.files[slide]);
id('savePhoto').onclick = (e) => {
  e.preventDefault();
  app.savePhoto(detailData.files[slide]).catch((e) => say(e.message));
};
id('copyText').onclick = async () => {
  try {
    await navigator.clipboard.writeText(detailData.text);
    id('copyText').innerHTML = icons.check + '已复制';
  } catch {
    const r = document.createRange();
    r.selectNodeContents(id('description'));
    getSelection().removeAllRanges();
    getSelection().addRange(r);
    id('copyText').textContent = '已选中，可复制';
  }
};
id('stream').onclick = (e) => {
  const cell = e.target.closest('article');
  if (!cell) return;
  const i = Number(cell.dataset.idx);
  if (e.target.closest('.heart')) return toggleFavorite(i);
  openDetails(i, cell.querySelector('.thumb'));
};
id('fresh').onclick = () => (vault ? library.backToShelf() : returnToList());
id('backWork').onclick = () => {
  const mount = snapshot();
  enterEditor(albums[projectIndex].last);
  const previous = mount(false);
  tween(previous, [{ opacity: 1 }, { opacity: 0 }], 200);
  play(() => previous.remove());
};

id('star').onclick = () => saveWork(shots[active][3][0]);
function openAlbum(i) {
  backPoint = null;
  projectIndex = i;
  changeTab('rec');
  const last = albums[i].last;
  if (last === null) blank();
  else recall(last);
}
function editProject(p = null, after) {
  modal(
    p === null ? '新建项目' : '重命名项目',
    '<form><input id="name" maxlength="15" required placeholder="项目名称" aria-label="项目名称"><p class="projectError"></p><div class="dialogBtns"><button type="submit" class="primary">确定</button></div></form>'
  );
  const input = id('name');
  input.value = p === null ? '' : albums[p].name;
  input.select();
  input.focus();
  $('#panel form').onsubmit = async (e) => {
    e.preventDefault();
    const name = input.value.trim();
    if (!name) return input.focus();
    const submit = e.target.querySelector('button');
    if (submit.disabled) return;
    submit.disabled = true;
    try {
      const project =
        p === null
          ? await app.api('/projects/add?name=' + encodeURIComponent(name), 'POST')
          : await app.api('/projects/' + albums[p].projectId, 'PATCH', { name });
      await app.refresh();
      panel.close();
      const index = projects.findIndex((a) => a.projectId === project.projectId);
      if (after) after(index);
      else if (shelfUp()) library.resetNarrow();
      else if (p === null) {
        openAlbum(index);
        changeTab('insp');
      } else $('#project span').textContent = project.name;
    } catch (err) {
      $('.projectError').textContent = err.message;
    } finally {
      submit.disabled = false;
    }
  };
}
id('project').onclick = () =>
  choices(id('project'), [
    ...albums.flatMap((a, i) =>
      !a.trashed ? [[a.name, 'folder', () => openAlbum(i), i === projectIndex]] : []
    ),
    ['新建项目', 'add', () => editProject()],
    ['重命名当前项目', 'edit', () => editProject(projectIndex)],
  ]);
id('model').onclick = () =>
  choices(
    id('model'),
    ['Mini', 'Normal', 'High', 'Max'].map((name) => [
      name,
      null,
      () => {
        draft().model = name;
        estimate();
      },
      name === draft().model,
    ])
  );
const params = [
  ['画面比例', 'ratio', ['1:1', '4:3', '3:4', '16:9', '9:16', '3:2', '2:3', '21:9']],
  ['画质', 'quality', ['1K', '2K']],
  ['张数', 'count', [1, 2, 3, 4]],
];
id('settings').onclick = () => {
  const d = draft();
  const content = params
    .map(
      ([name, key, values]) =>
        '<div class="optionLabel">' +
        name +
        '</div><div class="choices ' +
        key +
        '">' +
        values
          .map((v, i) => {
            let shape = '';
            if (key === 'ratio') {
              const [x, y] = v.split(':').map(Number),
                largest = Math.max(x, y);
              shape =
                '<i style="width:' + (18 * x) / largest + 'px;height:' + (18 * y) / largest + 'px"></i>';
            }
            return (
              '<button data-field="' +
              key +
              '" data-idx="' +
              i +
              '" aria-pressed="' +
              (v === d[key]) +
              '">' +
              shape +
              v +
              (key === 'count' ? ' 张' : key === 'quality' ? (i ? ' 超清' : ' 高清') : '') +
              '</button>'
            );
          })
          .join('') +
        '</div>'
    )
    .join('');
  if (
    !popup(
      id('settings'),
      '<div class="optTop"><strong>生成参数</strong><button id="done">完成</button></div>' + content,
      'settings'
    )
  )
    return;
  id('done').onclick = closePop;
  all('#popup [data-field]').forEach(
    (item) =>
      (item.onclick = () => {
        const name = item.dataset.field,
          v = params.find((m) => m[1] === name)[2][Number(item.dataset.idx)];
        d[name] = v;
        all('[data-field="' + name + '"]').forEach((s) => s.setAttribute('aria-pressed', String(s === item)));
        estimate();
      })
  );
};
words.oninput = () => {
  const content = Array.from(words.value);
  if (content.length > 500) {
    words.value = content.slice(0, 500).join('');
    say('提示词最多 500 字');
  }
  draft().text = words.value;
  estimate();
};
function addRefs(list) {
  const d = draft();
  const incoming = list.filter((r) => !d.refs.includes(r));
  if (!incoming.length) return say('这张图已经在参考图里了');
  if (incoming.length + d.refs.length > 3) return say('最多添加 3 张参考图');
  d.refs.push(...incoming);
  populate();
  words.focus();
}
function pickFromAlbum() {
  const pool = app.library.map((a) => a.key);
  if (!pool.length) return say('还没有作品，请先上传本地图片');
  modal(
    '从作品中选择',
    '<div class="assetList">' +
      pool.map((k, i) => '<button aria-label="选择参考图 ' + (i + 1) + '">' + pic(k) + '</button>').join('') +
      '</div>'
  );
  all('.assetList button').forEach(
    (b, i) =>
      (b.onclick = () => {
        panel.close();
        addRefs([pool[i]]);
      })
  );
}
id('addRef').onclick = () =>
  choices(id('addRef'), [
    ['从作品中选择', 'photos', pickFromAlbum],
    ['从本地上传', 'picPlus', () => id('file').click()],
  ]);
id('file').onchange = () => {
  const files = Array.from(id('file').files);
  id('file').value = '';
  if (!files.length) return;
  if (files.length + draft().refs.length > 3) return say('最多添加 3 张参考图');
  if (files.some((f) => !['image/png', 'image/webp', 'image/jpeg'].includes(f.type) || f.size > 10485760))
    return say('请选择 10 MB 以内的 JPG、PNG 或 WebP 图片');
  addRefs(files.map((f) => URL.createObjectURL(f)));
};
id('refs').onclick = (e) => {
  const it = e.target.closest('.ref');
  if (!it) return;
  const i = all('.ref').indexOf(it);
  if (e.target.closest('.remove')) {
    draft().refs.splice(i, 1);
    populate();
  } else openPhoto(draft().refs, i, true);
};
id('previews').onclick = (e) => {
  const it = e.target.closest('.tile');
  if (!it) return;
  const i = all('.tile').indexOf(it),
    arr = shots[active][3];
  if (e.target.closest('.pin')) addRefs([arr[i]]);
  else {
    const visible = Array.from(id('previews').querySelectorAll('.tile'));
    const ready = visible.filter((tile) => !tile.classList.contains('drawing'));
    if (ready.includes(it)) openPhoto(ready.map((tile) => arr[visible.indexOf(tile)]), ready.indexOf(it));
  }
};
function showPhoto(i) {
  photoIndex = (photoList.length + i) % photoList.length;
  id('fullPic').src = images[photoList[photoIndex]] || photoList[photoIndex];
  id('prev').hidden = id('next').hidden = photoList.length < 2;
  $('.fullTools span').textContent = photoIndex + 1 + ' / ' + photoList.length;
  id('pickFull').hidden = showingRef;
  id('downloadFull').hidden = showingRef;
}
function openPhoto(list, i, isRef = false) {
  photoList = list;
  showingRef = isRef;
  showPhoto(i);
  light.showModal();
}
function download(i) {
  app.savePhoto(shots[active][3][i]).catch((e) => say(e.message));
}
id('closeFull').onclick = () => light.close();
light.onclick = (e) => {
  if (e.target === light) light.close();
};
light.onkeydown = (e) => {
  if (e.key === 'ArrowLeft') showPhoto(photoIndex - 1);
  if (e.key === 'ArrowRight') showPhoto(photoIndex + 1);
};
id('next').onclick = () => showPhoto(photoIndex + 1);
id('prev').onclick = () => showPhoto(photoIndex - 1);
id('pickFull').onclick = () => {
  light.close();
  addRefs([photoList[photoIndex]]);
};
id('downloadFull').onclick = () => app.savePhoto(photoList[photoIndex]).catch((e) => say(e.message));
id('get').onclick = () =>
  shots[active][3].length === 1
    ? download(0)
    : choices(
        id('get'),
        shots[active][3].map((k, i) => ['下载第 ' + (i + 1) + ' 张', 'download', () => download(i)])
      );
function originalDraft() {
  const s = shots[active];
  if (s[6]) return { ...s[6], refs: s[6].refs.slice() };
  return newDraft(s[2], [], s[4], s[3].length);
}
id('reuse').onclick = () => {
  drafts[active] = originalDraft();
  populate();
  words.focus();
};
id('more').onclick = () =>
  choices(id('more'), [
    ['查看原图', 'expand', () => openPhoto(shots[active][3], 0)],
    [
      '复制提示词',
      'copy',
      async () => {
        try {
          await navigator.clipboard.writeText(shots[active][2]);
          say('已复制提示词');
        } catch {
          const rng = document.createRange();
          rng.selectNodeContents(id('lastPrompt'));
          getSelection().removeAllRanges();
          getSelection().addRange(rng);
          say('已选中提示词，可以手动复制');
        }
      },
    ],
  ]);

let refreshAlbum = false;

function generationControls() {
  const button = id('generate'),
    busy = !!task,
    here = busy && view === 'work' && active === task.index;
  const stopping = here && task.status === 0;
  button.classList.toggle('cancelJob', stopping);
  button.textContent = submitting
    ? '正在提交…'
    : stopping
      ? '停止生成'
      : here
        ? '后台生成'
        : busy
          ? '查看进度'
          : '生成图片';
  button.disabled = submitting || (!busy && !words.value.trim());
  id('cost').hidden = busy || !words.value.trim();
  id('again').disabled = busy || submitting;
}
function renderProgress() {
  if (!task || view !== 'work' || active !== task.index) return;
  const board = id('previews');
  const state = app.currentProgress(task.id);
  const tiles = state?.tiles;
  const done = tiles?.filter((tile) => tile.percent === 100).length || 0;
  const queued = task.status === 0;
  const receiving = state?.stage === 'receiving';
  const text = tiles
    ? '预览中 · 已完成 ' + done + ' / ' + task.count + ' 张'
    : receiving
      ? '云端已完成 · 正在接收图片'
      : (queued ? '已进入队列' : '云端生成中') + ' · 共 ' + task.count + ' 张';
  if (id('when').textContent !== text) id('when').textContent = text;
  if (!board.classList.contains('waiting')) {
    board.classList.add('waiting');
    board.setAttribute('aria-busy', 'true');
    board.nextElementSibling.inert = true;
    board.querySelectorAll('.tile').forEach((tile, i) => {
      tile.inert = true;
      tile.classList.add('drawing');
      tile.insertAdjacentHTML(
        'beforeend',
        '<div class="veil"><div class="meter cloud" role="progressbar" aria-label="第 ' +
          (i + 1) +
          ' 张预览进度"><svg viewBox="0 0 72 72"><circle cx="36" cy="36" r="33"/><circle class="fill" pathLength="100" cx="36" cy="36" r="33"/></svg><span>···</span></div><p></p></div>'
      );
    });
  }
  board.querySelectorAll('.tile').forEach((tile, i) => {
    if (!tile.classList.contains('drawing')) return;
    const frame = tiles?.[i];
    const meter = tile.querySelector('.meter'), caption = tile.querySelector('.veil p');
    if (tiles && (!frame || frame.unavailable)) {
      meter.hidden = true;
      caption.textContent = frame ? '预览加载失败' : '本张未生成';
      return;
    }
    if (!frame?.ready) {
      const label = frame ? '图片加载中' : queued ? '排队中' : receiving ? '接收图片' : '云端生成中';
      if (caption.textContent !== label) caption.textContent = label;
      return;
    }
    if (shots[active][3][i] !== frame.key) {
      shots[active][3][i] = frame.key;
      tile.querySelector('img').src = safeImage(frame.key);
    }
    const { fraction: p, percent: val } = frame;
    if (p >= 1) {
      tile.classList.remove('drawing');
      tile.inert = false;
      tile.querySelector('.veil').remove();
      tile.style.removeProperty('--soft');
      tile.style.removeProperty('--tint');
      if (!noMotion.matches) tile.animate([{ opacity: 0.76 }, { opacity: 1 }], { duration: 220 });
      return;
    }
    const label = p < 0.62 ? '正在绘制' : p < 0.93 ? '细化画面' : '即将完成';
    if (caption.textContent !== label) caption.textContent = label;
    if (meter.getAttribute('aria-valuenow') !== String(val)) {
      meter.classList.remove('cloud');
      meter.setAttribute('aria-valuenow', val);
      meter.querySelector('.fill').style.strokeDashoffset = 100 - val;
      meter.querySelector('span').textContent = val + '%';
      tile.style.setProperty('--soft', (2 + 36 * (1 - p) ** 1.55) + 'px');
      tile.style.setProperty('--tint', (0.3 + 0.26 * (1 - p)).toFixed(2));
    }
  });
}
function showTask(job, copy) {
  const index = shots.length;
  const { title, count, prompt, ratio } = job;
  const background =
    copy.refs[0] || app.library.find((a) => a.taskId === job.latest)?.key || 'recent-templates/neon-umbrella';
  shots.push([title, '', prompt, Array(count).fill(background), ratio, 1, copy]);
  drafts.push(copy);
  const mount = snapshot();
  task = { index, id: job.latest, project: job.project, count, status: job.status };
  projectIndex = job.project < 0 ? 0 : job.project;
  enterEditor(index);
  const old = mount(false);
  tween(old, [{ opacity: 1 }, { opacity: 0 }], 210);
  play(() => old.remove());
  generationControls();
}
async function startJob(input, regenerate = false) {
  if (submitting || task || !input.text.trim()) return;
  closePop();
  const d = { ...input, refs: input.refs.slice(), projectId: albums[projectIndex].projectId };
  submitting = true;
  generationControls();
  try {
    const prior = regenerate ? shots[active][7] : null;
    const quote = prior ? await app.quote(d, 'REGENERATE', prior) : null;
    const result = await app.generate(d, points(d), quote, app.askPrice);
    if (!result) return;
    const job = user.jobs.find((t) => t.latest === result.taskId);
    if (!job) {
      say('任务已受理，请到我的资产查看生成记录');
      return;
    }
    if (job.state === 'busy' || job.keys.length) showTask(job, d);
    else say(job.reason || '生成失败，点数已退回');
  } catch (e) {
    say(e.message);
    if (e.message.includes('会员') || e.message.includes('点数不足')) {
      modal(
        '暂时无法生成',
        '<p class="confirmText">' +
          esc(e.message) +
          '</p><div class="dialogBtns"><button id="toWallet" class="primary">前往充值中心</button></div>'
      );
      id('toWallet').onclick = () => {
        panel.close();
        app.navigate('wallet', e.message.includes('会员') ? 1 : 0);
      };
    }
  } finally {
    submitting = false;
    generationControls();
  }
}
function openResult(job) {
  const i = library ? library.indexOf(job.keys[0]) : recordIndex.get(job.id);
  if (i == null) return;
  projectIndex = Math.max(0, job.project);
  if (vault) {
    shots[i][3] = job.keys;
    shots[i][7] = job.latest;
  }
  recall(i);
  if (job.state === 'partial') say('已生成 ' + job.done + ' 张，可在我的资产的生成记录中补齐');
}
app.events.addEventListener('progress', ({ detail: record }) => {
  if (task?.id === record.taskId && record.status <= 1) {
    task.status = record.status;
    generationControls();
    renderProgress();
  }
});
app.events.addEventListener('preview', ({ detail: record }) => {
  if (task?.id !== record.taskId) return;
  if (task.status === 0) {
    task.status = 1;
    generationControls();
  }
  renderProgress();
});
app.events.addEventListener('settled', ({ detail: record }) => {
  if (task?.id !== record.taskId) return;
  const here = !shelfUp() && view === 'work' && task.index === active;
  task = null;
  const job = user.jobs.find((row) => row.latest === record.taskId);
  if (here) {
    if (job?.keys.length) openResult(job);
    else {
      freshDrafts[projectIndex] = drafts[active];
      blank();
      say(job?.stopped ? '任务已停止，点数已退回' : job?.reason || '生成失败，点数已退回');
    }
  }
  generationControls();
});
app.events.addEventListener('pollError', ({ detail }) => {
  if (task?.id !== detail.id) return;
  task = null;
  blank();
  say('查询暂时中断，请到我的资产查看生成记录');
});
id('generate').onclick = () => {
  if (submitting) return;
  if (!task) {
    const running = user.jobs.find((row) => row.state === 'busy');
    if (running) {
      showTask(running, {
        ...newDraft(running.prompt, [], running.ratio, running.count),
        quality: running.quality,
        model: running.model,
      });
      return;
    }
    return startJob(draft());
  }
  if (view === 'work' && active === task.index) {
    if (task.status === 0) {
      const btn = id('generate');
      btn.disabled = true;
      app.api('/image-tasks/' + task.id + '/cancel', 'POST').catch((err) => {
        say(err.message);
        generationControls();
      });
    } else returnToList();
    return;
  }
  projectIndex = task.project;
  enterEditor(task.index);
};
id('again').onclick = () => startJob(originalDraft(), true);
window.createFrom = ({
  text,
  refs = [],
  ratio = '1:1',
  quality = '1K',
  model = 'Normal',
  count = 1,
  submit = false,
  remixImageId,
}) => {
  freshDrafts[projectIndex] = { text, refs, ratio, quality, model, count, remixImageId };
  blank();
  if (submit) startJob(draft());
};
window.onresize = () => {
  closePop();
  if (columnCount() !== all('.strip').length) grid();
};
window.refreshWorks = () => {
  updateAlbums();
  if (vault) library.sync();
  else syncRecords();
  if (!shelfUp()) {
    if (!albums[projectIndex]) projectIndex = 0;
    $('#project span').textContent = albums[projectIndex].name;
    if (!detail.open) grid();
    else refreshAlbum = true;
  }
};
updateAlbums();
updateIdentity();
if (vault)
  library = mountLibrary({
    $,
    all,
    id,
    app,
    albums,
    shots,
    drafts,
    fav,
    pic,
    newDraft,
    shelfUp,
    detail,
    light,
    panel,
    pop,
    modal,
    popup,
    choices,
    say,
    closePop,
    editProject,
    openDetails,
    dismissDetails,
    snapshot,
    tween,
    play,
    shade,
    noMotion,
    saveWork,
    get detailData() {
      return detailData;
    },
    get opener() {
      return opener;
    },
  });
else syncRecords();
display();
