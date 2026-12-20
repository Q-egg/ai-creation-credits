const app = parent.app;
const { user, api, esc, icon: icons, pad } = app;
const $ = (s) => document.querySelector(s),
  all = (s) => Array.from(document.querySelectorAll(s)),
  id = (k) => document.getElementById(k);
const motion = !matchMedia('(prefers-reduced-motion: reduce)').matches;
const fmt = (n) => n.toLocaleString('en-US');
const src = (k) => app.safeImage(k);
const img = (key, description = '') => '<img alt="' + esc(description) + '" src="' + esc(src(key)) + '">';
const hero = id('hero'),
  story = id('story'),
  sheet = id('sheet'),
  menu = id('menu'),
  input = id('term');
const art = app.library,
  rounds = [],
  events = [];
const membersArt = app.content
  .filter((c) => c.style.asset)
  .sort((a, b) => a.style.asset.position - b.style.asset.position);
const artKey = (i) => membersArt[i]?.key || user.avatar;
let round,
  filter = '全部',
  reverse = false,
  balance = user.balance,
  daySigned = false,
  signDue = false,
  streak = 0;
let menuBtn = null,
  current = null,
  layer = '',
  candidate = null,
  focusItem = null,
  toastUntil = 0,
  boostAt = 0,
  dirty = false;
const now = () => Date.now() / 1000;
const dateEnd = (e) => e.endsAt / 1000;
const expired = (e) => !!e?.endsAt && Date.now() >= e.endsAt;
const stock = (r) => r.left;
const timerText = (n) => {
  n = Math.max(0, Math.ceil(n));
  return pad(Math.floor(n / 3600)) + ':' + pad(Math.floor(n / 60) % 60) + ':' + pad(n % 60);
};
const adjust = (node, txt) => {
  if (node.textContent !== txt) node.textContent = txt;
};
const dateLabel = (ms) => app.localDay(ms).slice(5).split('-').map(Number).join(' 月 ') + ' 日';
const hourLabel = (ms) => app.stamp(new Date(ms).toISOString()).slice(-5);
const period = (e) => (e.endsAt ? dateLabel(e.begin) + ' 至 ' + dateLabel(e.endsAt - 1) : '长期开放');
const lastDate = (e) =>
  e.hour
    ? dateLabel(e.begin) +
      '　' +
      hourLabel(e.begin) +
      ' – ' +
      (hourLabel(e.endsAt) === '00:00' ? '24:00' : hourLabel(e.endsAt))
    : period(e);
const pastDate = (e) => dateLabel(e.endsAt - 1);
const allEvents = () => [...events, ...rounds];
const eventById = (v) => allEvents().find((e) => e.id === v);
const inArchive = () => filter === '已过期';
const validRounds = () => rounds.filter((r) => !expired(r));
const claimTitle = (e) => (e.hour ? e.title + ' · ' + hourLabel(e.begin) + ' 场' : e.title);
function readActivity(data, position) {
  const begin = Date.parse(data.beginTime || data.createTime),
    endsAt = data.endTime ? Date.parse(data.endTime) : null;
  const mode = data.requiresReview ? 2 : data.requiresSubmission ? 1 : 0;
  const stage =
    data.claimStatus === 1
      ? 'done'
      : data.claimStatus === 0
        ? 'funding'
        : data.reviewStatus === 'REJECTED'
          ? 'rejected'
          : data.reviewStatus === 'PENDING'
            ? 'review'
            : data.submittedAssetId
              ? 'eligible'
              : data.joinedAt
                ? 'joined'
                : null;
  const index = art.findIndex((a) => a.assetId === data.submittedAssetId);
  const kind = data.festival ? '节日' : data.type === 1 ? '限时' : '常规';
  return {
    id: data.activityId,
    position,
    title: data.title,
    points: data.grantPoints,
    description: data.description || '',
    mode,
    kind,
    begin,
    endsAt,
    end: endsAt
      ? app
          .localDay(endsAt - 1)
          .slice(5)
          .replace('-', '.')
      : null,
    start: Date.parse(data.createTime),
    hour: data.featured ? +hourLabel(begin).slice(0, 2) : null,
    cover: app.publicImage(data.coverUrl) || 'spring/alpine-dawn',
    left: data.remainingStock,
    total: data.totalStock,
    people: data.participantCount || 0,
    joined: !!data.joinedAt,
    asset: index < 0 ? null : index,
    stage,
    claimId: data.claimId,
    note: data.reviewNote,
  };
}
function state(r) {
  if (expired(r)) return 'ended';
  if (['joining', 'checking', 'funding', 'done'].includes(r.stage)) return r.stage;
  if (!stock(r)) return 'empty';
  return Date.now() < r.begin ? 'early' : 'live';
}
function drawSign() {
  const day = app.today(),
    base = Date.parse(day),
    weekday = (new Date(base).getUTCDay() + 6) % 7;
  const signs = new Set(user.ledger.filter((l) => l.type === 7).map((l) => l.bizId));
  const code = (ms) => new Date(ms).toISOString().slice(0, 10).replaceAll('-', '');
  let recent = streak;
  if (!daySigned) {
    for (let i = 1; i < Number(day.slice(-2)) && signs.has(code(base - i * 86400000)); i++) recent = i;
  }
  id('streak').innerHTML = '本月已连续签到 <b>' + recent + ' 天</b>' + (daySigned ? '，明天再来' : '');
  id('week').innerHTML = Array.from('一二三四五六日', (name, i) => {
    const ms = base + (i - weekday) * 86400000,
      done = signs.has(code(ms)) || (daySigned && i === weekday);
    const d = new Date(ms);
    return (
      '<div class="day ' +
      (i < weekday ? ' past' : '') +
      (done ? ' done' : '') +
      (i === weekday ? ' now' : '') +
      '" aria-label="' +
      (d.getUTCMonth() + 1) +
      ' 月 ' +
      d.getUTCDate() +
      ' 日' +
      (done ? '已签到' : i === weekday ? '今日' : '') +
      '"><span>' +
      (i === weekday ? '今天' : '周' + name) +
      '</span><b>' +
      (done ? icons.check : d.getUTCDate()) +
      '</b></div>'
    );
  }).join('');
  const btn = id('signNow');
  btn.disabled = signDue || daySigned;
  btn.innerHTML = daySigned
    ? icons.check + '今日已签到'
    : signDue
      ? '<span class="loader"></span>签到中'
      : '签到领 5 点';
}
const polling = new Set();
let writing = 0,
  revision = 0;
async function load() {
  const request = ++revision;
  const [data, rewards, signs] = user.id
    ? await Promise.all([api('/credits/activities'), api('/user/rewards'), api('/user/sign/count')])
    : [await api('/credits/public/activities'), { signed: false }, 0];
  if (request !== revision || writing) return;
  const old = allEvents();
  events.length = rounds.length = 0;
  for (const row of data) {
    const list = row.featured ? rounds : events;
    const value = readActivity(row, list.length);
    const existing = old.find((e) => e.id === value.id);
    if (existing?.pick != null && value.stage === 'rejected' && existing.stage === 'joined')
      value.stage = 'joined';
    const entry = existing ? Object.assign(existing, value) : value;
    list.push(entry);
    if (entry.stage === 'funding') trackClaim(entry);
  }
  rounds.sort((a, b) => a.begin - b.begin);
  daySigned = rewards.signed;
  streak = signs;
  const valid = validRounds(),
    active =
      valid.find((r) => r === round) ||
      valid.find((r) => state(r) === 'live') ||
      valid.find((r) => r.hour === 20) ||
      valid[0];
  hero.hidden = !active;
  $('.top').classList.toggle('noRounds', !active);
  id('jumpSlots').innerHTML = rounds
    .map((r, i) => `<button data-idx="${i}"><b>${hourLabel(r.begin)}</b><small></small></button>`)
    .join('');
  if (active) setHero(active);
  else {
    round = null;
    guide.close();
  }
  trackEnd();
  drawSign();
  redraw();
}
function showError(err) {
  notify(err.message || '服务暂不可用，请稍后重试');
}
async function checkIn() {
  if (!app.requireUser()) return;
  if (signDue || daySigned) return;
  signDue = true;
  drawSign();
  try {
    await api('/user/sign', 'POST');
    await Promise.all([app.wallet(), load()]);
    animatePoints(5);
    notify('签到成功，已到账 5 点');
  } catch (err) {
    showError(err);
  } finally {
    signDue = false;
    drawSign();
  }
}
async function changeActivity(e, action) {
  if (!app.requireUser()) return;
  if (!e || expired(e) || ['joining', 'sending', 'checking', 'funding', 'done'].includes(e.stage)) return;
  const original = e.stage,
    base = '/credits/activities/' + e.id;
  revision++;
  writing++;
  try {
    if (!e.joined) {
      e.stage = 'joining';
      redraw();
      await api(base + '/participation', 'POST');
      e.joined = true;
    }
    if (action === 'submit') {
      const work = art[e.pick];
      if (!work) throw Error('请重新选择投稿作品');
      e.stage = 'sending';
      redraw();
      await api(base + '/participation/submission', 'PUT', { assetId: work.assetId });
      e.pick = null;
    } else if (action === 'claim') {
      e.stage = 'checking';
      redraw();
      const result = await api(base + '/claims', 'POST');
      e.claimId = result.claimId;
      e.stage = 'funding';
      trackClaim(e);
    } else e.stage = 'joined';
  } catch (err) {
    e.stage = original;
    showError(err);
  } finally {
    writing--;
    redraw();
    await load().catch(showError);
  }
}
function grab() {
  if (!round) return;
  if (state(round) === 'done') return ledger();
  if (state(round) === 'live') return changeActivity(round, 'claim');
}
async function trackClaim(e) {
  const claimId = e.claimId;
  if (!claimId || polling.has(claimId)) return;
  polling.add(claimId);
  try {
    for (let attempt = 0; attempt < 25; attempt++) {
      await new Promise((resolve) => setTimeout(resolve, Math.min(350 + attempt * 150, 3000)));
      const row = await api('/credits/claims/' + claimId);
      if (row.status === 0) continue;
      if (row.status === 1) {
        e.stage = 'done';
        await app.wallet();
        animatePoints(row.grantPoints);
        notify(row.grantPoints + ' 点已到账，当前余额 ' + fmt(balance) + ' 点');
      } else {
        e.stage = e.mode ? 'eligible' : 'joined';
        notify(row.failureReason || '奖励发放失败，请稍后重试');
      }
      await load();
      break;
    }
  } catch (err) {
    showError(err);
  } finally {
    polling.delete(claimId);
  }
}
function progress() {
  if (window.frameElement?.hidden) return;
  updateEnded();
  const t = performance.now();
  if (t >= toastUntil) id('toast').hidden = true;
  if (t >= boostAt) id('collected').hidden = true;
  if (dirty) redraw();
  else refreshRush();
}

const phaseLabel = {
  early: '即将开抢',
  live: '立即抢点',
  joining: '正在参加',
  checking: '正在抢点',
  funding: '发放中',
  done: '已到账',
  empty: '已抢完',
  ended: '已结束',
};
function setHero(r) {
  round = r;
  hero.dataset.hour = r.hour;
  id('scene').innerHTML = img(r.cover);
  $('#slots span').textContent = pad(r.hour) + ':00 场';
  id('headline').textContent = r.title;
  id('value').textContent = r.points;
  refreshRush();
}
function refreshRush() {
  if (!round) return;
  const r = round,
    s = state(r),
    cta = id('rush'),
    quantity = stock(r),
    moment = now();
  adjust(id('stock'), '剩余 ' + fmt(quantity) + ' 份');
  if (cta.dataset.phase !== s) {
    cta.dataset.phase = s;
    cta.disabled = !['live', 'done'].includes(s);
    cta.className =
      s === 'early' ? 'ready' : s === 'done' ? 'final' : s === 'ended' || s === 'empty' ? 'out' : '';
    cta.innerHTML =
      (s === 'done'
        ? icons.check
        : ['joining', 'checking', 'funding'].includes(s)
          ? '<span class="loader"></span>'
          : '') + phaseLabel[s];
    id('tickText').textContent = {
      early: '距开抢',
      live: '距结束',
      joining: '正在确认参与资格',
      checking: '正在确认剩余名额',
      funding: '已受理，正在发放 ' + r.points + ' 点',
      done: r.points + ' 点已存入余额',
      empty: '看看其他场次',
      ended: '看看其他场次',
    }[s];
    id('clock').hidden = !['live', 'early'].includes(s);
    if (s === 'live' && motion)
      cta.animate([{ transform: 'scale(.98)' }, { transform: 'scale(1.03)' }, { transform: 'scale(1)' }], {
        duration: 320,
      });
  }
  if (s === 'early' || s === 'live')
    adjust(id('clock'), timerText((s === 'early' ? r.begin / 1000 : dateEnd(r)) - moment));
  if (guide.open) syncGuide();
}
const packs = [
  [1, 2, 3],
  [15, 23, 4],
  [20, 14, 0],
  [3, 8, 1],
  [4, 17, 2],
  [11, 7, 1],
  [19, 15, 16],
  [23, 2, 20],
  [12, 3, 5],
  [7, 0, 2],
  [18, 1, 22],
  [9, 15, 11],
];
const members = (e) =>
  '<span class="audience"><span class="faces">' +
  packs[e.position % packs.length].map((i) => img(artKey(i))).join('') +
  '</span>' +
  fmt(e.people) +
  ' 人参与</span>';
const profile = (e) => (e.kind === '节日' ? '节日限定' : e.kind + '活动');
function cardState(e) {
  if (Date.now() < e.begin) return '即将开始';
  if (e.stage === 'done') return '已到账';
  if (e.stage === 'funding') return '发放中';
  if (e.stage === 'checking') return '领取中';
  if (e.stage === 'joining') return '参与中';
  if (e.left === 0) return '已领完';
  return (
    {
      joined: e.mode ? '去投稿' : '领奖励',
      sending: '提交中',
      review: '审核中',
      rejected: '重新投稿',
      eligible: '领奖励',
    }[e.stage] || '去参与'
  );
}

const badgeIcon = {
  due: icons.clock,
  holiday: icons.event,
  regular: icons.tickets,
  empty:
    '<svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M8 12h8"/></svg>',
  past: '<svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round"><rect x="3.2" y="5" width="17.6" height="16" rx="3.6"/><path d="M7.5 2.8v4.4m9-4.4v4.4M3.2 10h17.6m-11 3.4 4.4 4.4m0-4.4-4.4 4.4"/></svg>',
};
let nextEnding = Infinity;
function trackEnd() {
  nextEnding = Math.min(
    Infinity,
    ...allEvents()
      .filter((e) => e.endsAt && !expired(e))
      .map((e) => e.endsAt)
  );
}
trackEnd();
function updateEnded() {
  if (Date.now() < nextEnding) return;
  trackEnd();
  hideMenu();
  if (sheet.open && layer === 'picker' && current && expired(current)) closeSheet();
  if (round && expired(round)) {
    const upcoming = validRounds();
    if (guide.open) guide.close();
    if (upcoming.length) setHero(upcoming.find((r) => state(r) === 'live') || upcoming[0]);
    else {
      round = null;
      hero.hidden = true;
      $('.top').classList.add('noRounds');
    }
  }
  dirty = true;
}
function activityLabel(e) {
  let kind = '',
    hint = '';
  if (expired(e)) {
    kind = 'past';
    hint = '已过期';
  } else if (e.left === 0 && !['funding', 'done'].includes(e.stage)) {
    kind = 'empty';
    hint = '已领完';
  } else if (e.kind === '节日') {
    kind = 'holiday';
    hint = '节日限定';
  } else if (e.kind === '常规') {
    kind = 'regular';
    hint = '常规';
  } else if (e.kind === '限时') {
    kind = 'due';
    hint = e.end.replace('.', '/') + ' 截止';
  }
  return {
    hint,
    badge: hint
      ? '<span class="tag" data-kind="' + kind + '">' + badgeIcon[kind] + '<span>' + hint + '</span></span>'
      : '',
  };
}
function gallery() {
  const term = input.value.trim().toLowerCase(),
    past = inArchive();
  id('clearTerm').hidden = !term;
  id('query').hidden = !term;
  const source = past ? allEvents() : events;
  const list = source.filter(
    (e) =>
      expired(e) === past &&
      (past || filter === '全部' || filter === e.kind) &&
      [e.title, e.description || '', e.hour ? '限时秒杀' : profile(e), past ? '已过期' : '']
        .join(' ')
        .toLowerCase()
        .includes(term)
  );
  list.sort((a, b) => (reverse ? 1 : -1) * (past ? a.endsAt - b.endsAt : a.start - b.start));
  $('#query span').textContent = '“' + term + '”  ' + list.length + ' 个活动';
  all('.tabs button').forEach((el) => el.setAttribute('aria-pressed', String(el.dataset.filter === filter)));
  $('#sort span').textContent = past
    ? reverse
      ? '最早结束'
      : '最近结束'
    : reverse
      ? '最早发布'
      : '最新发布';
  id('noResults').hidden = !!list.length;
  id('gallery').classList.toggle('pastRows', past);
  id('gallery').innerHTML = list
    .map((e) => {
      const s = cardState(e),
        { hint, badge } = activityLabel(e);
      const cover =
        '<button class="cover" aria-label="查看' +
        esc(e.title) +
        (hint ? '，' + hint : '') +
        '">' +
        img(e.cover, e.title) +
        badge +
        '</button>';
      const heading =
        '<div class="cardTop"><button class="cardTitle">' +
        esc(e.title) +
        '</button>' +
        (past ? '' : '<span class="cardPoints"><b>+' + e.points + '</b> 点</span>') +
        '</div>';
      const info = past
        ? '<span class="endedOn">' + pastDate(e) + '结束</span><button class="smallAction">查看详情</button>'
        : members(e) +
          '<button class="smallAction ' +
          (s === '领奖励' ? 'redeem' : '') +
          '">' +
          s +
          '</button>';
      return (
        '<article class="event" data-id="' +
        e.id +
        '">' +
        cover +
        heading +
        '<div class="cardInfo">' +
        info +
        '</div></article>'
      );
    })
    .join('');
  id('dot').hidden = !events.some(
    (e) =>
      !expired(e) && (e.stage === 'eligible' || e.stage === 'rejected' || (e.stage === 'joined' && !e.mode))
  );
}
function pastStory(e) {
  const paid = e.stage === 'done',
    pending = ['checking', 'funding'].includes(e.stage);
  const status = paid ? '已到账' : pending ? '发放中' : e.joined ? '已参与' : '未参与';
  id('storyTitle').textContent = e.title;
  id('storyCopy').textContent = e.description || '本场限时抢点活动已结束。';
  $('.facts').innerHTML =
    '<dl>' +
    pair('活动时间', lastDate(e)) +
    (e.hour ? '' : pair('参与人数', fmt(e.people) + ' 人')) +
    pair('活动奖励', e.points + ' 点') +
    pair('我的参与', status) +
    '</dl>';
  $('.steps').innerHTML =
    '<p>活动已结束，不能再报名、投稿或领取奖励。' + (pending ? '已受理的奖励会继续发放。' : '') + '</p>';
  $('.submission').innerHTML = !art[e.asset]
    ? ''
    : '<div class="picked">' +
      img(art[e.asset].key) +
      '<div><b>' +
      esc(art[e.asset].title) +
      '</b><small>我的投稿</small></div></div>';
  id('storyFoot').innerHTML =
    '<span>已过期</span><button class="smallAction" id="pastAction">' +
    (paid || pending ? '奖励记录' : '返回列表') +
    '</button>';
  id('pastAction').onclick = paid || pending ? ledger : closeStory;
}
function hideMenu() {
  if (menuBtn) menuBtn.setAttribute('aria-expanded', 'false');
  menu.hidden = true;
  menuBtn = null;
}
function showMenu(button, rows, kind = '') {
  if (button === menuBtn) return hideMenu();
  hideMenu();
  menu.className = kind;
  menuBtn = button;
  button.setAttribute('aria-expanded', 'true');
  menu.innerHTML = rows
    .map(
      ([title, , chosen, extra]) =>
        '<button aria-pressed="' +
        chosen +
        '">' +
        title +
        (chosen ? icons.check : '') +
        (extra ? '<small>' + extra + '</small>' : '') +
        '</button>'
    )
    .join('');
  menu.hidden = false;
  all('#menu button').forEach(
    (b, i) =>
      (b.onclick = () => {
        hideMenu();
        rows[i][1]();
        button.focus({ preventScroll: true });
      })
  );
  const r = button.getBoundingClientRect(),
    x = kind === 'slots' ? r.left - 14 : r.right - menu.offsetWidth;
  menu.style.left = Math.min(innerWidth - menu.offsetWidth - 10, Math.max(x, 10)) + 'px';
  menu.style.top =
    (r.bottom + menu.offsetHeight + 14 <= innerHeight
      ? r.bottom + 8
      : Math.max(8, r.top - menu.offsetHeight - 8)) + 'px';
}
document.addEventListener('click', (e) => {
  if (menuBtn && !menuBtn.contains(e.target) && !menu.contains(e.target)) hideMenu();
});
window.addEventListener('resize', hideMenu);
window.addEventListener('scroll', hideMenu, { passive: true });
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && menuBtn) {
    e.preventDefault();
    const active = menuBtn;
    hideMenu();
    active.focus({ preventScroll: true });
  }
});
id('sort').onclick = () =>
  showMenu(id('sort'), [
    [
      inArchive() ? '最近结束' : '最新发布',
      () => {
        reverse = false;
        gallery();
      },
      !reverse,
    ],
    [
      inArchive() ? '最早结束' : '最早发布',
      () => {
        reverse = true;
        gallery();
      },
      reverse,
    ],
  ]);
id('slots').onclick = () =>
  showMenu(
    id('slots'),
    validRounds().map((r) => [pad(r.hour) + ':00 场', () => setHero(r), r === round, phaseLabel[state(r)]]),
    'slots'
  );
all('[data-filter]').forEach(
  (b) =>
    (b.onclick = () => {
      filter = b.dataset.filter;
      gallery();
    })
);
input.oninput = gallery;
input.onkeydown = (e) => {
  if (e.key === 'Enter') {
    input.blur();
    $('.browse').scrollIntoView({ block: 'start' });
  }
};
id('search').onclick = () => {
  if (input.value.trim()) $('.browse').scrollIntoView({ block: 'start' });
  else input.focus();
};
id('clearTerm').onclick = id('allAgain').onclick = () => {
  input.value = '';
  gallery();
  input.focus({ preventScroll: true });
};
id('showAll').onclick = () => {
  input.value = '';
  filter = '全部';
  gallery();
};

$('.stamp').innerHTML = app.shortcut.replaceAll('brand', 'official');
const balanceNumber = $('.balance strong');
function notify(text) {
  const inside = sheet.open ? sheet : story.open ? story : guide.open ? guide : document.body;
  const box = id('toast');
  inside.append(box);
  box.hidden = false;
  box.textContent = text;
  toastUntil = performance.now() + 2550;
  if (motion)
    box.animate(
      [
        { opacity: 0.2, transform: 'translate(-50%, 6px)' },
        { opacity: 1, transform: 'translate(-50%, 0)' },
      ],
      { duration: 145 }
    );
}
function animatePoints(n) {
  const v = id('collected'),
    r = balanceNumber.getBoundingClientRect();
  v.textContent = '+' + n;
  v.style.top = r.bottom + 3 + 'px';
  v.style.left = r.left + r.width / 2 + 'px';
  v.hidden = false;
  boostAt = performance.now() + 2150;
  if (motion)
    v.animate(
      [
        { opacity: 0, transform: 'translate(-50%,7px)' },
        { opacity: 1, transform: 'translate(-50%,0)' },
      ],
      { duration: 245 }
    );
}
function redraw() {
  dirty = false;
  refreshRush();
  gallery();
  if (story.open && current) renderStory();
  if (sheet.open && layer === 'earn') ledger();
  if (sheet.open && layer === 'mine') mine();
  if (menuBtn === id('slots'))
    all('#menu small').forEach((b, i) => adjust(b, phaseLabel[state(validRounds()[i])]));
}
function popSheet(kind, title, contents, footer = '') {
  hideMenu();
  const appearing = !sheet.open;
  layer = kind;
  sheet.dataset.view = kind;
  id('sheetTitle').textContent = title;
  id('sheetBody').innerHTML = contents;
  id('sheetFoot').innerHTML = footer;
  id('sheetFoot').hidden = !footer;
  if (appearing) {
    id('sheetBody').scrollTop = 0;
    sheet.showModal();
    sheet.focus({ preventScroll: true });
    if (motion)
      sheet.animate(
        [
          { transform: 'scale(.98) translateY(7px)', opacity: 0.25 },
          { transform: 'none', opacity: 1 },
        ],
        { duration: 175, easing: 'ease-out' }
      );
  }
}
function closeSheet() {
  if (id('toast').parentNode === sheet) (story.open ? story : document.body).append(id('toast'));
  sheet.close();
  layer = '';
}
id('hideSheet').onclick = closeSheet;
sheet.addEventListener('cancel', (e) => {
  e.preventDefault();
  closeSheet();
});
sheet.onclick = (e) => {
  if (e.target === sheet) {
    const r = sheet.getBoundingClientRect();
    if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) closeSheet();
  }
};
const pair = (title, body, nodeId = '') =>
  '<div class="fact"><dt>' +
  title +
  '</dt><dd' +
  (nodeId ? ' id="' + nodeId + '"' : '') +
  '>' +
  body +
  '</dd></div>';

const guide = id('eventGuide');
const slotTitle = (s) =>
  ({
    early: '待开抢',
    live: '抢点中',
    joining: '参与中',
    checking: '确认中',
    funding: '发放中',
    done: '已到账',
    empty: '已抢完',
    ended: '已结束',
  })[s];
function guideRound(r) {
  if (r !== round) setHero(r);
  const was = id('passPhoto').dataset.round;
  id('passPhoto').src = src(r.cover);
  id('passPhoto').dataset.round = r.id;
  id('passTitle').textContent = r.title;
  id('passTime').textContent = lastDate(r);
  id('eachValue').textContent = String(r.points);
  id('spaceTotal').textContent = ' / ' + r.total + ' 份';
  id('passStock').max = r.total;
  id('passStock').setAttribute('aria-label', '本场剩余名额，共 ' + r.total + ' 份');
  id('jumpSlots')
    .querySelectorAll('button')
    .forEach((node, i) => node.setAttribute('aria-pressed', String(r === rounds[i])));
  if (motion && was && was !== r.id)
    id('passPhoto').animate([{ opacity: 0.55 }, { opacity: 1 }], { duration: 215, easing: 'ease-out' });
  syncGuide();
}
function syncGuide() {
  const r = round,
    s = state(r),
    left = stock(r),
    go = id('ruleRush');
  adjust(id('remaining'), String(left));
  if (id('passStock').value !== left) id('passStock').value = left;
  for (const b of id('jumpSlots').children) {
    const item = rounds[+b.dataset.idx];
    b.hidden = expired(item);
    adjust(b.querySelector('small'), slotTitle(state(item)));
  }
  const label = {
    early: '距开抢',
    live: '距结束',
    joining: '正在参加活动',
    checking: '正在确认名额',
    funding: '名额已预留',
    done: '已到账 ' + r.points + ' 点',
    empty: '本场已抢完',
    ended: '本场已结束',
  }[s];
  const soon =
    rounds.find((a) => state(a) === 'live' && a !== r) || rounds.find((a) => state(a) === 'early' && a !== r);
  const time = s === 'early' || s === 'live';
  id('ruleClock').hidden = !time;
  adjust(id('rulePhase'), label);
  if (time) adjust(id('ruleClock'), timerText((s === 'early' ? r.begin / 1000 : dateEnd(r)) - now()));
  let more =
    {
      joining: '正在核对参与资格',
      checking: '请稍候，无需重复点击',
      funding: '正在发放 ' + r.points + ' 点',
      done: '当前余额 ' + fmt(balance) + ' 点',
      empty: '可查看其他场次',
      ended: '可查看其他场次',
    }[s] || '';
  if ((s === 'ended' || s === 'empty') && soon) more = '可切换至 ' + soon.hour + ':00 场';
  id('ruleStatus').hidden = time;
  adjust(id('ruleStatus'), more);
  go.disabled = !['live', 'done', 'empty', 'ended'].includes(s);
  const next = s === 'ended' || s === 'empty';
  const action = s === 'done' ? '查看奖励记录' : next ? (soon ? '切换场次' : '知道了') : phaseLabel[s];
  if (go.dataset.phase !== s || go.dataset.label !== action) {
    go.dataset.phase = s;
    go.dataset.label = action;
    go.innerHTML =
      (['joining', 'checking', 'funding'].includes(s) ? '<span class="loader"></span>' : '') + action;
  }
  go.onclick = () => {
    if (next) {
      if (soon) guideRound(soon);
      else guide.close();
      return;
    }
    if (state(round) === 'done') {
      ledger();
      return;
    }
    grab();
  };
}
function showRules() {
  if (!round) return;
  hideMenu();
  id('guideScroll').scrollTop = 0;
  for (const item of all('#eventGuide details')) item.open = false;
  guideRound(round);
  if (!guide.open) guide.showModal();
  guide.focus({ preventScroll: true });
  id('guideScroll').scrollTop = 0;
  if (motion)
    guide.animate(
      [
        { opacity: 0, transform: 'translateY(6px) scale(.986)' },
        { opacity: 1, transform: 'none' },
      ],
      { duration: 185, easing: 'ease-out' }
    );
}
id('guideClose').onclick = () => guide.close();
guide.onclick = (e) => {
  if (e.target !== guide) return;
  const r = guide.getBoundingClientRect();
  if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) guide.close();
};
id('jumpSlots').onclick = (e) => {
  const b = e.target.closest('[data-idx]');
  if (b && !expired(rounds[+b.dataset.idx])) guideRound(rounds[+b.dataset.idx]);
};
id('ruleRecords').onclick = () => ledger();
for (const q of all('#eventGuide details')) {
  q.addEventListener('toggle', () => {
    if (!q.open) return;
    const rail = id('guideScroll');
    for (const item of all('#eventGuide details')) if (item !== q) item.open = false;
    const amount = q.getBoundingClientRect().bottom - rail.getBoundingClientRect().bottom + 15;
    if (amount > 0) rail.scrollBy({ top: amount, behavior: motion ? 'smooth' : 'instant' });
  });
}

function signInfo() {
  popSheet(
    'sign',
    '签到规则',
    '<p class="copy">每天首次签到领 5 点，按北京时间零点更新。当天重复签到不会重复发放。</p><p class="copy">连续签到天数按自然月统计。漏签后重新计算连续天数，已获得的点数会保留。</p><p class="asideNote">注册赠送 100 点，首次生成作品另得 20 点。这两项奖励自动到账，可在奖励记录中查看。</p>',
    '<button id="fromSign" class="solid">' + (daySigned ? '查看奖励记录' : '签到领 5 点') + '</button>'
  );
  id('fromSign').onclick = () => {
    if (daySigned) return ledger();
    closeSheet();
    checkIn();
  };
}
function ledger() {
  if (!app.requireUser()) return;
  const pending = allEvents()
    .filter((e) => e.stage === 'funding' && !user.ledger.some((l) => l.type === 1 && l.bizId === e.claimId))
    .map((e) => ({ title: claimTitle(e), points: e.points, when: '已受理', paid: false }));
  const history = user.ledger
    .filter((l) => [1, 7, 8, 9].includes(l.type))
    .map((l) => ({ title: l.name || l.title, points: l.points, when: l.time, paid: true }));
  const rewards = [...pending, ...history];
  const y = id('sheetBody').scrollTop;
  popSheet(
    'earn',
    '奖励记录',
    '<div class="ledgerHead"><span>当前余额</span><strong>' +
      fmt(balance) +
      ' <small>点</small></strong></div><div class="ledgerRows">' +
      rewards
        .map(
          (rec) =>
            '<div class="ledgerRow"><div><b>' +
            esc(rec.title) +
            '</b><small>' +
            rec.when +
            '</small></div><div><b class="' +
            (rec.paid ? 'paid' : '') +
            '">+' +
            rec.points +
            ' 点</b><small>' +
            (rec.paid ? '已到账' : '发放中') +
            '</small></div></div>'
        )
        .join('') +
      '</div>'
  );
  id('sheetBody').scrollTop = y;
}
function mine() {
  if (!app.requireUser()) return;
  const r = [...rounds, ...events].filter((e) => e.stage && (!expired(e) || e.joined));
  popSheet(
    'mine',
    '我的参与',
    r.length
      ? r
          .map((e) => {
            const st = expired(e) ? '已过期' : e.hour ? phaseLabel[state(e)] : cardState(e);
            return (
              '<button class="entry" data-entry="' +
              e.id +
              '">' +
              img(e.cover) +
              '<div><b>' +
              esc(claimTitle(e)) +
              '</b><small>' +
              e.points +
              ' 点' +
              (expired(e) && e.stage === 'done' ? '，已到账' : '') +
              '</small></div><span class="' +
              (['领奖励', '去投稿', '重新投稿'].includes(st) ? 'emphasis' : '') +
              '">' +
              st +
              '</span>' +
              icons.forward +
              '</button>'
            );
          })
          .join('')
      : '<div class="unused"><b>还没有参与活动</b><p>参加感兴趣的活动后，可以在这里跟进投稿和领奖。</p><button class="plain" id="discover">去看看</button></div>'
  );
  if (!r.length) {
    id('discover').onclick = () => {
      closeSheet();
      $('.browse').scrollIntoView({ block: 'start' });
    };
    return;
  }
  all('.entry').forEach(
    (b, i) =>
      (b.onclick = () => {
        const item = r[i];
        closeSheet();
        if (expired(item)) return openStory(item.id, null);
        if (item.hour) {
          setHero(item);
          window.scrollTo(0, 0);
          if (item.stage === 'done') ledger();
          return;
        }
        openStory(item.id, null);
      })
  );
}
function chooseArt(e) {
  if (expired(e)) return renderStory();
  candidate = e.stage === 'rejected' ? null : (e.pick ?? null);
  const ordered = art.map((a, i) => i);
  if (!ordered.length) {
    popSheet(
      'empty',
      '选择投稿作品',
      '<div class="unused"><b>还没有可投稿的作品</b><p>去创作一张符合活动主题的图片吧。</p><button id="firstImage" class="plain">去创作</button></div>'
    );
    id('firstImage').onclick = () => {
      closeSheet();
      story.close();
      app.navigate('studio');
    };
    return;
  }
  const hint =
    e.mode === 2
      ? '请选择符合主题的作品，审核通过后可领取奖励。'
      : '从我的资产里选择一张作品，提交前可以更换。';
  popSheet(
    'picker',
    '选择投稿作品',
    '<div class="chooserIntro">' +
      hint +
      '</div><div id="choices">' +
      ordered
        .map((i) => {
          const a = art[i];
          return (
            '<button data-art="' +
            i +
            '" aria-pressed="' +
            (candidate === i) +
            '"><div class="thumb">' +
            img(a.key) +
            '<span>' +
            icons.check +
            '</span></div><b>' +
            esc(a.title) +
            '</b></button>'
          );
        })
        .join('') +
      '</div>',
    '<small id="choiceCount"></small><button id="select" class="solid">确认选择</button>'
  );
  function highlight() {
    all('#choices button').forEach((b) =>
      b.setAttribute('aria-pressed', String(Number(b.dataset.art) === candidate))
    );
    id('choiceCount').textContent = candidate === null ? '未选择' : '已选 1 张';
    id('select').disabled = candidate === null;
  }
  highlight();
  id('choices').onclick = (event) => {
    const item = event.target.closest('[data-art]');
    if (item) {
      candidate = +item.dataset.art;
      highlight();
    }
  };
  id('select').onclick = () => {
    if (expired(current)) {
      closeSheet();
      renderStory();
      return;
    }
    if (candidate === null) return;
    if (current.stage === 'rejected') {
      current.stage = 'joined';
      current.asset = null;
    }
    current.pick = candidate;
    closeSheet();
    redraw();
    $('.reading').scrollTop = $('.reading').scrollHeight;
  };
}
function renderStory() {
  if (expired(current)) return pastStory(current);
  const e = current,
    s = e.stage || 'open',
    busy = ['joining', 'sending', 'review', 'checking', 'funding'].includes(s);
  const early = Date.now() < e.begin;
  const sold = e.left === 0 && !['funding', 'done'].includes(s);
  id('storyTitle').textContent = e.title;
  id('storyCopy').textContent = e.description;
  $('.facts').innerHTML =
    '<dl>' +
    pair('活动时间', period(e)) +
    pair('参与人数', fmt(e.people) + ' 人') +
    (e.left != null ? pair('剩余名额', e.left + ' 份') : '') +
    pair('活动奖励', '<strong>' + e.points + ' 点</strong>') +
    '</dl>';
  const msg = sold
    ? '本期名额已领完。'
    : {
        open:
          e.mode === 2
            ? '参加后提交一张作品，审核通过后手动领奖。'
            : e.mode
              ? '参加后提交一张作品，无需审核即可领奖。'
              : '参加后即可领取奖励，无需投稿。',
        joining: '正在确认参与资格…',
        joined: e.mode
          ? e.pick != null
            ? '已选好作品，确认后提交。'
            : '选择一张自己的作品参加活动。'
          : '已参加活动，可领取奖励。',
        sending: '正在提交作品…',
        review: '作品审核中，通过后可领取奖励。',
        rejected: esc(e.note || '未通过审核，请选择符合主题的作品重新投稿。'),
        eligible: e.mode === 2 ? '审核通过，可以领奖了。' : '投稿成功，可以领奖了。',
        checking: '正在确认领取资格。',
        funding: '领取已受理，点数发放中。',
        done: '奖励已到账，当前余额 ' + fmt(balance) + ' 点。',
      }[s];
  $('.steps').innerHTML = '<p class="' + (s === 'rejected' ? 'danger' : '') + '">' + msg + '</p>';
  const picked = e.pick != null && s === 'joined' ? e.pick : e.asset;
  $('.submission').innerHTML = !art[picked]
    ? ''
    : '<div class="picked">' +
      img(art[picked].key) +
      '<div><b>' +
      esc(art[picked].title) +
      '</b><small>' +
      esc(art[picked].category) +
      '</small></div>' +
      (s === 'joined' ? '<button id="replaceChoice">更换</button>' : '') +
      '</div>';
  if (id('replaceChoice')) id('replaceChoice').onclick = () => chooseArt(current);
  const text = early
    ? '即将开始'
    : sold
      ? '已领完'
      : {
          open: '立即参与',
          joining: '参与中',
          joined: !e.mode ? '领取奖励' : e.pick != null ? '提交作品' : '选择作品',
          sending: '提交中',
          review: '审核中',
          rejected: '重新投稿',
          eligible: '领取奖励',
          checking: '领取中',
          funding: '发放中',
          done: '奖励记录',
        }[s];
  id('storyFoot').innerHTML =
    '<span>' +
    (s === 'done' ? '已到账' : '每人限领一次') +
    '</span><button class="actionMain" id="doEvent" ' +
    (early || sold || busy ? 'disabled' : '') +
    '>' +
    (busy ? '<span class="loader"></span>' : '') +
    text +
    '</button>';
  id('doEvent').onclick = () => {
    if (expired(e)) return renderStory();
    if (early || busy || sold || (e.stage && e.stage !== s)) return;
    if (s === 'open') return changeActivity(e, 'join');
    if (s === 'joined' && e.mode) {
      if (e.pick == null) return chooseArt(e);
      return changeActivity(e, 'submit');
    }
    if (s === 'rejected') {
      chooseArt(e);
      return;
    }
    if (s === 'done') return ledger();
    changeActivity(e, 'claim');
  };
}
function animateCover(start, end, closing = false) {
  const el = new Image();
  el.className = 'travel';
  el.src = src(current.cover);
  Object.assign(el.style, { top: '0px', left: '0px' });
  story.append(el);
  const box = (r, round) => ({
    width: r.width + 'px',
    height: r.height + 'px',
    transform: 'translate(' + r.left + 'px,' + r.top + 'px)',
    borderRadius: round,
  });
  const frames = [box(start, '16px'), box(end, '20px 0 0 20px')];
  const flight = el.animate(closing ? frames.reverse() : frames, {
    duration: closing ? 210 : 260,
    easing: 'cubic-bezier(.22,.72,.22,1)',
    fill: 'both',
  });
  id('poster').style.visibility = 'hidden';
  flight.onfinish = () => {
    el.remove();
    id('poster').style.visibility = '';
  };
  return flight;
}
function openStory(index, origin) {
  if (story.open) return;
  current = eventById(index);
  focusItem = origin;
  id('poster').src = src(current.cover);
  id('poster').alt = current.title;
  renderStory();
  story.showModal();
  story.focus({ preventScroll: true });
  $('.reading').scrollTop = 0;
  if (!motion) return;
  const start = origin?.getBoundingClientRect(),
    end = $('.bigCover').getBoundingClientRect();
  $('.backdrop').animate([{ opacity: 0 }, { opacity: 1 }], { duration: 185 });
  $('.note').animate(
    [
      { opacity: 0, transform: 'scale(.97) translateY(5px)' },
      { opacity: 1, transform: 'none' },
    ],
    { duration: 170, delay: start ? 80 : 0, fill: 'backwards', easing: 'ease-out' }
  );
  if (start && innerWidth > 740) animateCover(start, end);
}
let leaving = false;
async function closeStory() {
  if (leaving || !story.open) return;
  leaving = true;
  const back = focusItem ? $('.event[data-id="' + current.id + '"] .cover') : null;
  if (motion && !$('.travel')) {
    $('.note').inert = true;
    const rect = back?.getBoundingClientRect(),
      end = $('.bigCover').getBoundingClientRect();
    const allAnims = [];
    if (rect && innerWidth > 740 && rect.bottom > 0 && rect.y < innerHeight)
      allAnims.push(animateCover(rect, end, true));
    allAnims.push(
      $('.backdrop').animate([{ opacity: 1 }, { opacity: 0 }], { duration: 190, fill: 'both' }),
      $('.note').animate([{ opacity: 1 }, { opacity: 0, transform: 'scale(.985)' }], {
        duration: 140,
        fill: 'both',
      })
    );
    await Promise.allSettled(allAnims.map((a) => a.finished));
    allAnims.forEach((a) => a.cancel());
    $('.note').inert = false;
  }
  all('.travel').forEach((el) => el.remove());
  id('poster').style.visibility = '';
  if (id('toast').parentNode === story) document.body.append(id('toast'));
  story.close();
  current = null;
  leaving = false;
  if (back) back.focus({ preventScroll: true });
}
story.oncancel = (e) => {
  e.preventDefault();
  closeStory();
};
id('dismiss').onclick = closeStory;
story.onclick = (e) => {
  if (e.target === $('.backdrop') || e.target === story) closeStory();
};
id('gallery').onclick = (e) => {
  const c = e.target.closest('[data-id]');
  if (c && e.target.closest('button')) openStory(c.dataset.id, c.querySelector('.cover'));
};
id('signNow').onclick = checkIn;
id('signHelp').onclick = signInfo;
id('rush').onclick = grab;
id('rules').onclick = showRules;
id('joined').onclick = mine;
id('rewards').onclick = ledger;
window.showBalance = (v) => {
  balance = v;
  balanceNumber.textContent = fmt(balance);
};
const balanceAction = $('.balance');
balanceAction.setAttribute('role', 'button');
balanceAction.tabIndex = 0;
balanceAction.title = '奖励记录';
balanceAction.onclick = ledger;

balanceAction.onkeydown = (e) => {
  if (e.key === 'Enter' || e.key === ' ') {
    e.preventDefault();
    ledger();
  }
};
window.showBalance(user.balance);
window.refreshWorks = () => {
  if (current) current.pick = null;
};
let started = false;
window.activate = () => {
  if (started) load().catch(showError);
};
load()
  .then(() => (started = true))
  .catch(showError);
setInterval(progress, 250);
setInterval(() => {
  if (!window.frameElement.hidden && !writing && !document.hidden && layer !== 'picker') {
    load().catch(showError);
  }
}, 15000);
