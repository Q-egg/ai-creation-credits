const app = parent.app;
const { user, icon, esc, publicImage, safeImage, social } = app;
const $ = (selector) => document.querySelector(selector);
const by = (id) => document.getElementById(id);
const viewer = by('work'),
  words = by('words'),
  photo = by('photo');
const like = by('applause'),
  fav = by('save');
const options = ['model', 'ratio', 'quality', 'amount'].map(by);
const edits = new Map();
let current,
  key,
  post,
  order = [],
  page = 0,
  request = 0,
  messageTimer;

const original = () => ({
  words: current.prompt || '',
  refs: [current.key],
  values: [current.model || 'Normal', current.ratio || '3:4', current.quality || '1K', '1 张'],
});
const shown = () => edits.get(current.key);
function say(msg) {
  clearTimeout(messageTimer);
  by('notice').hidden = false;
  by('notice').textContent = msg;
  messageTimer = setTimeout(() => (by('notice').hidden = true), 2400);
}
function menu(on) {
  by('menu').hidden = !on;
  by('more').setAttribute('aria-expanded', String(on));
}
function togglePanel(on) {
  by('toggle').setAttribute('aria-expanded', String(on));
  by('settings').hidden = !on;
  $('.reading').scrollTop = 0;
}
function optionsForGeneration() {
  const {
    words: text,
    refs,
    values: [model, ratio, quality, count],
  } = shown();
  return {
    text,
    refs,
    model,
    ratio,
    quality,
    count: parseInt(count, 10),
    remixImageId: post?.images[page].id,
  };
}
function price() {
  const d = optionsForGeneration(),
    length = [...d.text.trim()].length;
  by('length').textContent = [...words.value].length + ' / 500';
  by('total').textContent = length ? app.costFor(d) * d.count + 5 * d.refs.length : '—';
  by('restore').hidden = words.value === current.prompt;
  by('create').disabled = !length;
  by('compact').innerHTML = shown().values.map(esc).join('<i></i>');
}

function drawRefs() {
  const slot = by('refs'),
    d = shown();
  slot.replaceChildren();
  d.refs.forEach((src, i) => {
    const frame = document.createElement('div'),
      im = document.createElement('img'),
      remove = document.createElement('button');
    frame.className = 'refImg';
    im.src = safeImage(src);
    im.alt = '参考图 ' + (i + 1);
    remove.setAttribute('aria-label', '移除参考图 ' + (i + 1));
    remove.innerHTML = icon.removeReference;
    remove.onclick = () => {
      d.refs.splice(i, 1);
      drawRefs();
    };
    frame.append(im, remove);
    slot.append(frame);
  });
  if (d.refs.length < 3) {
    const add = document.createElement('button');
    add.className = 'newRef';
    add.innerHTML = icon.addReference;
    add.title = '添加参考图';
    add.setAttribute('aria-label', add.title);
    add.onclick = () => by('import').click();
    slot.append(add);
  }
  by('refcount').textContent = d.refs.length + ' / 3';
  price();
}

async function react(kind) {
  if (!app.requireUser()) return;
  try {
    if (post) {
      await social.interact(post, kind);
    } else {
      const active = kind === 'SAVE' ? user.favorites.has(key) : user.reactions.get(key)?.liked;
      await app.reaction(key, kind, !active);
    }
    interact();
  } catch (e) {
    say(e.message);
  }
}
function interact() {
  const state = post || user.reactions.get(key);
  like.hidden = !state;
  like.setAttribute('aria-pressed', String(state?.liked || false));
  like.setAttribute('aria-label', state?.liked ? '取消点赞' : '点赞');
  like.querySelector('span').textContent = state?.likeCount ?? '';
  if (!post) return app.renderSave(fav, key);
  fav.setAttribute('aria-pressed', String(post.saved));
  fav.setAttribute('aria-label', post.saved ? '取消收藏' : '收藏');
  fav.querySelector('span').textContent = post.saveCount || '收藏';
}

function author() {
  by('authorName').textContent = post?.nickName || current.author;
  by('authorPic').src = post ? social.avatar(post.icon) : current.avatar;
  by('authorLink').disabled = !post;
  by('followSlot').innerHTML = post ? social.followButton(post) : '';
  const follow = $('[data-follow]');
  if (follow)
    follow.onclick = social.run(async () => {
      const fresh = await social.follow(post);
      if (fresh && !fresh.following && window.isFollowing?.()) closeWork();
    });
  const own = post && social.mine(post.authorId);
  const actions = own
    ? [
        ['edit', '编辑作品'],
        ['visibility', '修改可见范围'],
        ['pin', post.pinOrder ? '取消置顶' : '置顶作品'],
        ['stats', '查看数据'],
        ['share', '分享作品'],
        ['delete', '删除作品'],
      ]
    : [
        ['share', '分享作品'],
        ['dismiss', '不感兴趣'],
      ];
  by('workMenu').innerHTML = post
    ? actions
        .filter(([name]) => name !== 'share' || post.visibility !== 'SELF')
        .map(([name, label]) => `<button data-operation="${name}">${label}</button>`)
        .join('')
    : '';
  by('shareWork').hidden = !post || post.visibility === 'SELF';
  by('shareWork').innerHTML = social.icons.share;
  by('shareWork').onclick = () => operate('share');
}
async function operate(action) {
  menu(false);
  try {
    const close = await social.postAction(action, post);
    if (close) closeWork();
    else if (viewer.open) author();
  } catch (err) {
    say(err.message);
  }
}
by('workMenu').onclick = (e) => {
  const action = e.target.closest('[data-operation]')?.dataset.operation;
  if (action) operate(action);
};
window.workPosition = () => {
  if (!viewer.open || !post) return;
  return { key, order, imageId: post.images[page].id, scroll: $('.reading').scrollTop };
};
by('authorLink').onclick = () => {
  if (post) social.goUser(post.authorId);
};

function drawPicture(reset = false) {
  if (reset || !edits.has(current.key)) edits.set(current.key, original());
  const draft = shown();
  const allow = !post || post.allowRemix;
  const multiple = post && post.images.length > 1;
  const download = by('download');
  download.hidden = !!post && !post.allowDownload && !social.mine(post.authorId);
  if (post) download.removeAttribute('href');
  else download.href = safeImage(key);
  photo.src = safeImage(current.key);
  photo.style.objectPosition = current.focus || '50% 50%';
  photo.alt = by('worktitle').textContent;
  $('.picture').classList.remove('all');
  $('.write').hidden = !!post && !post.showPrompt;
  $('.dock').hidden = !allow;
  $('.refheading').hidden = !allow;
  by('refs').hidden = !allow;
  by('backToOriginal').hidden = !allow;
  words.readOnly = !allow;
  by('remixes').textContent = post ? post.images[page].remixCount + ' 次生成同款' : '';
  options.forEach((el, i) => (el.value = draft.values[i]));
  words.value = draft.words;
  words.scrollTop = 0;
  by('slides').hidden = by('pageIndex').hidden = !multiple;
  by('pageIndex').textContent = post ? page + 1 + ' / ' + post.images.length : '';
  by('lastPhoto').hidden = !multiple || !page;
  by('nextPhoto').hidden = !multiple || page === post.images.length - 1;
  by('slides').innerHTML = multiple
    ? post.images
        .map(
          (_, i) =>
            `<button aria-label="第 ${i + 1} 张" data-slide="${i}" aria-pressed="${page === i}"></button>`
        )
        .join('')
    : '';
  drawRefs();
  menu(false);
  togglePanel(false);
}

async function slide(index, batch = ++request) {
  if (!post || !post.images[index]) return;
  const picture = post.images[index];
  const url = await app.image(social.preview(picture.id, false));
  if (batch !== request) return;
  page = index;
  current = {
    key: url,
    prompt: picture.prompt,
    ratio: picture.aspectRatio,
    quality: picture.quality,
    model: { mini: 'Mini', normal: 'Normal', high: 'High', max: 'Max' }[picture.modelCode] || 'Normal',
  };
  drawPicture();
}

window.openWork = async (next, sequence = [next], restore) => {
  const batch = ++request;
  const data = next.startsWith('p') ? await social.community('/public/posts/' + next.slice(1)) : null;
  if (batch !== request) return;
  post = data;
  key = next;
  order = sequence;
  page = 0;
  let title, description, tags, date;
  if (post) {
    edits.clear();
    title = post.title;
    description = post.body;
    tags = post.topics;
    date = post.editedAt ? '编辑于 ' + social.shortDate(post.editedAt) : social.shortDate(post.publishedAt);
    const index = restore ? post.images.findIndex((image) => image.id === restore.imageId) : 0;
    await slide(Math.max(0, index), batch);
    if (batch !== request) return;
  } else {
    const item = app.workFor(key);
    if (!item) throw Error('该作品暂不可见');
    const home = item.style.home || {};
    current = {
      key,
      prompt: item.body,
      author: home.author || '造相',
      avatar: publicImage(home.avatar) || safeImage('redesign/snow-lake'),
      focus: home.focus,
    };
    title = item.title;
    description = home.intro || item.body;
    tags = home.tags || item.category;
    date = home.date || '';
    drawPicture();
  }
  by('worktitle').textContent = title;
  photo.alt = title;
  by('description').textContent = description || '';
  by('description').hidden = !description;
  by('topics').innerHTML = (tags || '')
    .split(' ')
    .filter(Boolean)
    .map((tag) => {
      const label = '#' + esc(tag);
      return post && [...tag].length <= 80 ? `<button data-topic="${esc(tag)}">${label}</button>` : label;
    })
    .join('  ');
  by('topics').hidden = !tags;
  $('#work time').textContent = date;
  by('notice').hidden = true;
  $('.prev').hidden = $('.next').hidden = order.length < 2;
  author();
  interact();
  if (!viewer.open) viewer.showModal();
  viewer.focus({ preventScroll: true });
  if (restore) $('.reading').scrollTop = restore.scroll;
  if (restore?.share && post.visibility !== 'SELF') await social.share(post, restore.share);
};
const nudge = (delta) => {
  if (order.length > 1)
    window
      .openWork(order[(order.indexOf(key) + delta + order.length) % order.length], order)
      .catch((err) => say(err.message));
};
const change = (i) => slide(i).catch((err) => say(err.message));
by('lastPhoto').innerHTML = icon.back;
by('nextPhoto').innerHTML = icon.forward;
by('lastPhoto').onclick = () => change(page - 1);
by('nextPhoto').onclick = () => change(page + 1);
by('slides').onclick = (e) => {
  if (e.target.dataset.slide) change(+e.target.dataset.slide);
};
$('.dismiss').onclick = closeWork;
$('.prev').onclick = () => nudge(-1);
$('.next').onclick = () => nudge(1);
$('.picture').onclick = () => $('.picture').classList.toggle('all');
by('toggle').onclick = () => togglePanel(by('settings').hidden);
by('more').onclick = () => menu(by('menu').hidden);
by('fitPic').onclick = () => {
  $('.picture').click();
  menu(false);
};
by('backToOriginal').onclick = () => drawPicture(true);
by('returnHome').onclick = () => {
  closeWork();
  app.navigate('home');
};
viewer.onclick = (e) => {
  if (!e.target.closest('.creator')) menu(false);
  if (e.target === viewer) closeWork();
};
// 原生 close 事件异步触发，不能让上一条链接的关闭操作取消下一次详情加载。
function closeWork() {
  request++;
  if (!viewer.open) return;
  viewer.close();
  if (post) edits.clear();
  app.workClosed();
}
window.closeWork = closeWork;
viewer.oncancel = (e) => {
  e.preventDefault();
  closeWork();
};
viewer.onkeydown = (e) => {
  if (e.key === 'Escape') {
    if (!by('menu').hidden) {
      e.preventDefault();
      menu(false);
    } else if (!by('settings').hidden) {
      e.preventDefault();
      togglePanel(false);
    } else if ($('.picture').classList.contains('all')) {
      e.preventDefault();
      $('.picture').classList.remove('all');
    }
  }
  if (e.target.closest('textarea,select,input')) return;
  if (!['ArrowRight', 'ArrowLeft'].includes(e.key)) return;
  const delta = e.key === 'ArrowRight' ? 1 : -1;
  if (post?.images.length > 1) change(page + delta);
  else nudge(delta);
};
options.forEach(
  (field, i) =>
    (field.onchange = () => {
      shown().values[i] = field.value;
      price();
    })
);
words.oninput = () => {
  shown().words = words.value;
  price();
};
by('restore').onclick = () => {
  words.value = shown().words = current.prompt;
  price();
};
by('import').onchange = () => {
  const d = shown(),
    files = Array.from(by('import').files);
  by('import').value = '';
  if (files.length + d.refs.length > 3) return say('最多添加 3 张参考图');
  if (files.some((f) => !['image/png', 'image/webp', 'image/jpeg'].includes(f.type) || f.size > 10485760))
    return say('请选用 10 MB 以内的 JPG、PNG 或 WebP 图片');
  d.refs.push(...files.map((f) => URL.createObjectURL(f)));
  drawRefs();
};
like.onclick = () => react('LIKE');
fav.onclick = () => react('SAVE');
by('copy').onclick = async () => {
  try {
    await navigator.clipboard.writeText(words.value);
    say('已复制提示词');
  } catch {
    words.select();
    say('已选中提示词，可手动复制');
  }
};
by('download').onclick = (e) => {
  e.preventDefault();
  const job = post
    ? app.download('/community/public/images/' + post.images[page].id + '/download', post.title)
    : app.savePhoto(current.key);
  job.catch((err) => say(err.message));
};
by('create').onclick = () => {
  if (!app.requireUser() || (post && !post.allowRemix)) return;
  const args = optionsForGeneration();
  closeWork();
  app.createFrom({ ...args, submit: true });
};
social.mountDiscover(document);
window.syncSaved = () => {
  if (viewer.open) interact();
};
