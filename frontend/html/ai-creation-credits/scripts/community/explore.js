import { esc, I, report } from '../ui.js';
import { user, events } from '../store.js';
import {
  community,
  allPages,
  peoplePath,
  avatar,
  emptyState,
  run,
  personRow,
  bindPeople,
} from './common.js';
import { syncCards, wall } from './cards.js';

export function mountDiscover(doc) {
  const win = doc.defaultView;
  const get = (id) => doc.getElementById(id);
  const input = get('search'),
    main = doc.querySelector('main');
  const tabs = get('channels'),
    filters = doc.querySelector('.topics');
  const tray = get('suggestions'),
    people = get('creators'),
    end = get('moreResults'),
    bottom = get('feedEnd');
  const refresh = get('refreshFeed'),
    back = get('backToTop'),
    notice = get('feedNotice'),
    retry = notice.querySelector('button');
  const pageSize = 20;
  const categories = [
    '推荐',
    '人像写真',
    '风景自然',
    '艺术创意',
    '建筑空间',
    '花卉植物',
    '城市人文',
    '光影氛围',
  ];
  let active = 'DISCOVER',
    query = '',
    category = 0,
    rows = [],
    authors = [];
  let snapshot,
    current = 0,
    running = false,
    next = false,
    version = 0,
    timer,
    noticeTimer,
    size;
  const isSearch = () => active === 'SEARCH' || active === 'PEOPLE';
  const channels = () => (isSearch() ? ['SEARCH', 'PEOPLE'] : ['FOLLOWING', 'DISCOVER']);
  const more = new win.IntersectionObserver(
    (entries) => {
      if (entries.some((e) => e.isIntersecting)) load();
    },
    { rootMargin: '400px' }
  );

  function updateBack() {
    const remaining = doc.documentElement.scrollHeight - win.innerHeight - win.scrollY;
    // 尚可续页时，当前页末尾只是加载点，避免追加作品后按钮闪现又消失。
    const atEnd = !next && remaining <= 10;
    back.hidden = win.scrollY <= 0 || (win.scrollY < win.innerHeight && !atEnd);
  }

  function feedback(message, failed = false) {
    clearTimeout(noticeTimer);
    notice.querySelector('span').textContent = message;
    retry.hidden = !failed;
    notice.hidden = false;
    noticeTimer = setTimeout(() => (notice.hidden = true), failed ? 4300 : 1500);
  }

  function controls() {
    const labels = { SEARCH: '作品', PEOPLE: '用户', FOLLOWING: '关注', DISCOVER: '发现' };
    tabs.innerHTML = channels()
      .map((t) => `<button data-tab="${t}" aria-pressed="${active === t}">${labels[t]}</button>`)
      .join('');
    filters.hidden = active !== 'DISCOVER';
    filters.innerHTML = categories
      .map((label, i) => `<button data-cat="${i}" aria-pressed="${i === category}">${label}</button>`)
      .join('');
    people.hidden = active !== 'FOLLOWING' || !authors.length;
    if (!people.hidden) {
      people.innerHTML = authors
        .map(
          (a) => `<button data-creator="${a.id}" title="${esc(a.nickName)}">
        <span class="${a.hasUpdates ? 'fresh' : ''}"><img alt="" src="${avatar(a.icon)}"></span>${esc(a.nickName)}</button>`
        )
        .join('');
    }
  }

  function paint() {
    size = win.innerWidth;
    if (!rows.length) {
      const following = active === 'FOLLOWING';
      const discover = active === 'DISCOVER' && !category;
      main.className = '';
      main.innerHTML = emptyState(
        following ? I.people : I.loupe,
        following ? '暂时没有新作品' : discover ? '暂无已发布的作品' : '没有找到相关内容',
        following ? '关注喜欢的创作者，在这里看他们的作品。' : discover ? '' : '换个关键词或分类试试',
        following ? '<button id="discover">去发现</button>' : ''
      );
      if (following) get('discover').onclick = () => switchTo('DISCOVER');
    } else if (active === 'PEOPLE') {
      main.className = 'profile-results';
      main.innerHTML = rows
        .map((p) => personRow(p, `造相号 ${p.publicNo}　${p.fans} 粉丝 · ${p.postCount} 篇作品`))
        .join('');
      bindPeople(main, rows);
    } else wall(main, rows);
    end.hidden = !next;
    bottom.hidden = next || !rows.length;
    updateBack();
    if (next) {
      more.unobserve(end);
      more.observe(end);
    }
  }

  async function load(mode = 'more') {
    const first = mode !== 'more';
    const refreshing = mode === 'refresh';
    if (!first && (running || !next)) return;
    if (refreshing && refresh.disabled) return;
    if (first) {
      version++;
      tray.hidden = notice.hidden = true;
      refresh.disabled = true;
      refresh.setAttribute('aria-busy', String(refreshing));
    }
    if (mode === 'reset') {
      current = 0;
      next = false;
      rows = [];
      main.innerHTML = '';
      main.onclick = null;
      end.hidden = bottom.hidden = back.hidden = true;
      controls();
      win.scrollTo(0, 0);
    }
    const batch = version;
    const page = first ? 1 : current + 1;
    const token = first ? crypto.randomUUID() : snapshot;
    running = true;
    try {
      const params = new URLSearchParams({ current: page, size: pageSize });
      if (isSearch()) params.set('keyword', query);
      if (active === 'FOLLOWING') params.set('tab', 'FOLLOWING');
      if (active === 'DISCOVER') {
        if (category) params.set('category', categories[category]);
        params.set('snapshot', token);
        if (!first && rows.length) params.set('after', rows[rows.length - 1].id);
      }
      const [list, updates] = await Promise.all([
        community((active === 'PEOPLE' ? '/public/users?' : '/public/feed?') + params),
        active === 'FOLLOWING' && first ? allPages(peoplePath(user.id, 'UPDATES')) : null,
      ]);
      if (version !== batch) return;
      if (updates) {
        authors = updates;
        controls();
      }
      // 手动刷新成功后才替换列表和游标，失败仍可在原位置继续翻页。
      if (refreshing) {
        const same =
          list.length === Math.min(rows.length, pageSize) && list.every((row, i) => row.id === rows[i].id);
        feedback(same && !isSearch() ? '暂时没有新作品' : '已刷新');
        rows = [];
        win.scrollTo(0, 0);
      }
      snapshot = token;
      next = list.length === pageSize;
      const seen = new Set(rows.map((item) => item.id));
      rows.push(...list.filter((row) => !seen.has(row.id)));
      current = page;
      paint();
    } catch (err) {
      if (batch !== version) return;
      if (refreshing && current) return feedback('刷新失败，已保留原列表', true);
      if (!current)
        main.innerHTML = emptyState(I.refresh, err.message, '', '<button id="retry">重新加载</button>');
      if (get('retry')) get('retry').onclick = () => load('reset');
      else report(err);
    } finally {
      if (batch === version) {
        running = refresh.disabled = false;
        refresh.removeAttribute('aria-busy');
      }
    }
  }

  function switchTo(tab) {
    if (tab === 'FOLLOWING' && !window.app.requireUser()) return;
    active = tab;
    tray.hidden = true;
    if (!isSearch()) {
      input.value = query = '';
      category = 0;
    }
    load('reset');
  }
  tabs.onclick = (e) => {
    const tab = e.target.closest('[data-tab]')?.dataset.tab;
    if (tab === active) load('refresh');
    else if (tab) switchTo(tab);
  };
  filters.onclick = (e) => {
    const cat = e.target.closest('[data-cat]')?.dataset.cat;
    if (cat != null) {
      if (+cat === category) return load('refresh');
      category = +cat;
      load('reset');
    }
  };
  people.onclick = (e) => {
    const id = e.target.closest('[data-creator]')?.dataset.creator;
    if (id) window.app.social.goUser(id);
  };
  end.onclick = () => load();
  refresh.onclick = retry.onclick = () => load('refresh');
  back.onclick = () =>
    win.scrollTo({
      top: 0,
      behavior: win.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
    });
  win.addEventListener('scroll', updateBack, { passive: true });

  const localKey = 'zx.guest.search';
  async function suggestions() {
    const data = await community('/public/search');
    if (input !== doc.activeElement || input.value) return;
    const history = user.id ? data.recent : JSON.parse(localStorage.getItem(localKey) || '[]');
    const terms = (values) =>
      values.map((word) => `<button data-word="${esc(word)}">${esc(word)}</button>`).join('');
    tray.innerHTML =
      (history.length
        ? `<div><strong>搜索历史</strong><button id="forget">${I.clear}清空</button></div>
      <div class="recent-search">${terms(history)}</div>`
        : '') +
      `<strong>热门搜索</strong><div class="trending">${terms(data.trending.length ? data.trending : categories.slice(1))}</div>`;
    tray.hidden = false;
  }
  function search(value, save) {
    clearTimeout(timer);
    input.value = value;
    const term = value.trim();
    const keepPeople = active === 'PEOPLE' && query === term;
    query = term;
    if (!query) return switchTo('DISCOVER');
    if (save) {
      if (user.id) community('/search?keyword=' + encodeURIComponent(query), 'PUT').catch(report);
      else {
        const recent = new Set([query, ...JSON.parse(localStorage.getItem(localKey) || '[]')]);
        localStorage.setItem(localKey, JSON.stringify([...recent].slice(0, 12)));
      }
    }
    switchTo(keepPeople ? 'PEOPLE' : 'SEARCH');
  }
  tray.onclick = run(async (e) => {
    if (e.target.closest('#forget')) {
      if (user.id) await community('/search', 'DELETE');
      else localStorage.removeItem(localKey);
      input.focus();
      return;
    }
    const node = e.target.closest('[data-word]');
    if (node) search(node.dataset.word, true);
  });
  input.onfocus = run(suggestions);
  input.oninput = input.oncompositionend = (e) => {
    tray.hidden = true;
    clearTimeout(timer);
    if (e.isComposing) return;
    timer = setTimeout(() => search(input.value, false), 220);
  };
  input.onkeydown = (e) => {
    if (e.isComposing) return;
    if (e.key === 'Enter') search(input.value, true);
    if (e.key === 'Escape') {
      input.blur();
      search('', false);
    }
  };
  const submit = doc.querySelector('.find b');
  submit.onclick = () => search(input.value, true);
  submit.onkeydown = (e) => {
    if (e.key === 'Enter') submit.click();
  };
  doc.addEventListener('pointerdown', (e) => {
    if (!e.target.closest('.find')) tray.hidden = true;
  });
  win.addEventListener('resize', () => {
    if (rows.length && size !== win.innerWidth) paint();
    else updateBack();
  });
  events.addEventListener('post-reaction', ({ detail: { post, kind } }) => {
    if (kind === 'DISMISS') {
      rows = rows.filter((p) => p.id !== post.id);
      paint();
    } else {
      const item = rows.find((p) => p.id === post.id);
      if (item) Object.assign(item, post);
      syncCards(main, post);
    }
  });
  document.addEventListener('relationship', ({ detail: p }) => {
    if (active === 'FOLLOWING' && !p.following) {
      rows = rows.filter((row) => row.authorId !== p.id);
      authors = authors.filter((a) => a.id !== p.id);
      controls();
      paint();
    }
  });
  win.feedPosition = () => ({
    active,
    query,
    category,
    pages: current,
    scroll: win.scrollY,
    creators: people.scrollLeft,
    topics: filters.scrollLeft,
  });
  win.restoreFeed = async (position) => {
    clearTimeout(timer);
    if (!current || active !== position.active || query !== position.query || category !== position.category) {
      active = position.active;
      input.value = query = position.query;
      category = position.category;
      await load('reset');
    }
    const batch = version;
    while (batch === version && current < position.pages && next && !running) {
      const before = current;
      await load();
      if (current === before) break;
    }
    if (batch !== version) return;
    people.scrollLeft = position.creators;
    filters.scrollLeft = position.topics;
    win.scrollTo(0, position.scroll);
  };
  win.isFollowing = () => active === 'FOLLOWING';
  win.revisitHome = () => (active === 'DISCOVER' ? load('refresh') : switchTo('DISCOVER'));
  let pendingTopic;
  get('topics').onclick = (event) => {
    const tag = event.target.closest('[data-topic]')?.dataset.topic;
    if (!tag) return;
    win.closeWork();
    pendingTopic = tag;
    if (window.app.route.view === 'home') win.activate();
    else window.app.navigate('home');
  };
  win.activate = () => {
    if (!pendingTopic) return load('reset');
    active = 'SEARCH';
    search(pendingTopic, true);
    pendingTopic = '';
  };
}
