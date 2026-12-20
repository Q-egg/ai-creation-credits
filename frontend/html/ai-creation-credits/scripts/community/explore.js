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
    end = get('moreResults');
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
  let current = 0,
    running = false,
    next = false,
    version = 0,
    timer,
    size;
  const isSearch = () => active === 'SEARCH' || active === 'PEOPLE';
  const mode = () => (isSearch() ? ['SEARCH', 'PEOPLE'] : ['FOLLOWING', 'DISCOVER']);
  const more = new win.IntersectionObserver(
    (entries) => {
      if (entries.some((e) => e.isIntersecting) && next && !running) load();
    },
    { rootMargin: '400px' }
  );

  function controls() {
    const labels = { SEARCH: '作品', PEOPLE: '用户', FOLLOWING: '关注', DISCOVER: '发现' };
    tabs.innerHTML = mode()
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
    if (next) {
      more.unobserve(end);
      more.observe(end);
    }
  }

  async function load(reset = false) {
    if (!reset && (running || !next)) return;
    if (reset) {
      version++;
      current = 0;
      next = false;
      rows = [];
      main.innerHTML = '';
      main.onclick = null;
      end.hidden = true;
      controls();
      win.scrollTo(0, 0);
    }
    const batch = version;
    running = true;
    try {
      const params = new URLSearchParams({ current: current + 1, size: 20 });
      if (isSearch()) params.set('keyword', query);
      if (active === 'FOLLOWING') params.set('tab', 'FOLLOWING');
      if (active === 'DISCOVER' && category) params.set('category', categories[category]);
      const [list, updates] = await Promise.all([
        community((active === 'PEOPLE' ? '/public/users?' : '/public/feed?') + params),
        active === 'FOLLOWING' && reset ? allPages(peoplePath(user.id, 'UPDATES')) : null,
      ]);
      if (version !== batch) return;
      if (updates) {
        authors = updates;
        controls();
      }
      next = list.length === 20;
      const seen = new Set(rows.map((item) => item.id));
      rows.push(...list.filter((row) => !seen.has(row.id)));
      current++;
      paint();
    } catch (err) {
      if (batch !== version) return;
      if (!current)
        main.innerHTML = emptyState(I.refresh, err.message, '', '<button id="retry">重新加载</button>');
      if (get('retry')) get('retry').onclick = () => load(true);
      else report(err);
    } finally {
      if (batch === version) running = false;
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
    load(true);
  }
  tabs.onclick = (e) => {
    const tab = e.target.closest('[data-tab]')?.dataset.tab;
    if (tab) switchTo(tab);
  };
  filters.onclick = (e) => {
    const cat = e.target.closest('[data-cat]')?.dataset.cat;
    if (cat != null) {
      category = +cat;
      load(true);
    }
  };
  people.onclick = (e) => {
    const id = e.target.closest('[data-creator]')?.dataset.creator;
    if (id) window.app.social.goUser(id);
  };
  end.onclick = () => load();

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
      await load(true);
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
    if (!pendingTopic) return load(true);
    active = 'SEARCH';
    search(pendingTopic, true);
    pendingTopic = '';
  };
}
