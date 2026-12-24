// 使用两个独立 Chromium 身份操作界面，后端由测试脚本隔离。
const { chromium } = require('playwright');
const { strict: assert } = require('node:assert');
const path = require('node:path');
const fs = require('node:fs');
const host = 'http://127.0.0.1:18080/';
const shots = process.env.ZX_SHOTS;
const issues = [];
const timeout = 10000;
const frame = (p, name = 'home') => p.frameLocator('iframe[src="' + name + '.html"]');
const nav = (p, name) => p.locator('.shortcuts [data-act="' + name + '"]').click();
const box = (p, title) => p.getByRole('dialog', { name: title, exact: true });
const close = async (panel) => panel.locator('[data-dismiss]').first().click();
const seen = async (p, selector) => p.locator(selector).first().waitFor({ state: 'visible' });
const hidden = async (p, selector) => p.locator(selector).first().waitFor({ state: 'hidden' });
const sleep = (p, duration = 240) => p.waitForTimeout(duration);

async function photo(page, name) {
  if (!shots) return;
  await page.locator('#nudge.show').waitFor({ state: 'hidden' });
  await sleep(page, 350);
  await page.screenshot({ path: path.join(shots, name + '.jpg'), quality: 92, animations: 'disabled' });
}
async function session(browser, userNumber, route) {
  const context = await browser.newContext({
    viewport: { width: 1540, height: 962 },
    locale: 'zh-CN',
    timezoneId: 'Asia/Shanghai',
  });
  context.setDefaultTimeout(timeout);
  const page = await context.newPage();
  page.on('pageerror', (e) => issues.push(e.stack));
  page.on('console', (m) => {
    if (m.type() === 'error') issues.push(m.text());
  });
  page.on('response', (r) => {
    if (r.status() >= 400) issues.push(r.status() + ' ' + r.url());
  });
  page.on('request', (r) => {
    if (!/^(data:|blob:)/.test(r.url()) && !r.url().startsWith(host)) issues.push('外部请求 ' + r.url());
  });
  if (userNumber === 'guest') {
    await page.addInitScript(() => sessionStorage.setItem('ai-creation-credits.v2.token.logout', '1'));
  } else if (userNumber) {
    const response = await page.request.post(host + 'api/user/login', {
      data: {
        phone: '1398800' + String(userNumber).padStart(4, '0'),
        password: 'zaoxiang',
      },
    });
    const { data: token } = await response.json();
    assert.ok(token);
    await page.addInitScript((value) => sessionStorage.setItem('ai-creation-credits.v2.token', value), token);
  }
  await page.goto(host + '#' + route);
  await page.waitForFunction(() => window.app?.route.view);
  return page;
}

async function checkFeedActions(browser) {
  const page = await session(browser, 'guest', 'home');
  const home = frame(page);
  await seen(home, 'main article');
  const doc = page.frames().find((f) => f.url().endsWith('/home.html'));
  const feed = '**/api/community/public/feed?*';
  const calls = [];
  page.on('request', (req) => {
    const url = new URL(req.url());
    if (url.pathname === '/api/community/public/feed') calls.push(url.searchParams);
  });
  const cards = () => home.locator('main article').evaluateAll((items) => items.map((el) => el.dataset.work));
  const position = () => doc.evaluate(() => window.feedPosition());
  const refresh = home.locator('#refreshFeed');
  const top = home.locator('#backToTop');
  assert.ok(await top.isHidden());
  while (await home.locator('#moreResults').isVisible()) {
    const before = (await position()).pages;
    await doc.evaluate(() => scrollTo(0, document.documentElement.scrollHeight));
    await doc.waitForFunction((n) => window.feedPosition().pages > n, before);
  }
  await doc.evaluate(() => scrollTo(0, document.documentElement.scrollHeight));
  await seen(home, '#feedEnd');
  await seen(home, '#backToTop');
  const original = await cards();
  assert.ok(original.length > 20 && new Set(original).size === original.length);
  const count = calls.length;
  await photo(page, '首页-底部');
  await top.click();
  await doc.waitForFunction(() => scrollY === 0);
  assert.deepEqual(await cards(), original);
  assert.equal(calls.length, count);
  assert.ok(await top.isHidden());

  // 模拟一次业务失败。重试仍请求真实后端，不能丢掉原来的分页或滚动位置。
  await doc.evaluate(() => scrollTo(0, innerHeight + 20));
  const before = await position();
  await page.route(feed, (route) => route.fulfill({ json: { success: false, errorMsg: '暂时不可用' } }), { times: 1 });
  await refresh.evaluate((node) => {
    node.click();
    node.click();
  });
  await seen(home, '#feedNotice button');
  assert.equal(calls.length, count + 1);
  assert.deepEqual(await position(), before);
  assert.deepEqual(await cards(), original);
  await home.locator('#feedNotice button').click();
  await doc.waitForFunction(() => window.feedPosition().pages === 1 && scrollY === 0);
  assert.equal(calls.at(-1).get('current'), '1');
  assert.ok(!calls.at(-1).has('after') && calls.at(-1).get('snapshot') !== calls[0].get('snapshot'));
  assert.equal((await cards()).length, 20);

  await home.locator('[data-cat="2"]').click();
  await seen(home, 'main article');
  await nav(page, 'home');
  await seen(home, '#feedNotice');
  assert.equal(calls.at(-1).get('category'), '风景自然');
  assert.equal((await position()).category, 2);
  await page.context().close();
  console.log('通过 · 首页滚动翻页、回顶保序、刷新防重、失败重试、新快照及保留分类');
}

async function run() {
  const token = (await (await fetch(host + 'api/user/experience', { method: 'POST' })).json()).data;
  const marker = await fetch(host + 'api/v2-test', { headers: { authorization: token } });
  assert.equal((await marker.json()).mode, 'zx-v2-test');
  if (shots) fs.mkdirSync(shots, { recursive: true });
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  try {
    await checkFeedActions(browser);
    const a = await session(browser, 0, 'home');
    const home = frame(a);
    await seen(home, 'main [data-work^="p"]');
    assert.deepEqual(await a.locator('.shortcuts .rail-word').allTextContents(), [
      '首页',
      '图像创作',
      '我的资产',
      '热门活动',
      '消息',
      '我',
    ]);
    assert.deepEqual(await home.locator('.topics button').allTextContents(), [
      '推荐',
      '人像写真',
      '风景自然',
      '艺术创意',
      '建筑空间',
      '花卉植物',
      '城市人文',
      '光影氛围',
    ]);
    await home.locator('img[data-src][src]').first().waitFor();
    await sleep(a, 990);
    await photo(a, '01-发现');
    const back = a.locator('[data-act=profileBack]');
    const feedAuthor = home.locator('main .tile-who:enabled').nth(3);
    await feedAuthor.scrollIntoViewIfNeeded();
    const feedY = () => home.locator('main').evaluate((el) => el.ownerDocument.defaultView.scrollY);
    const beforeVisit = await feedY();
    assert.ok(beforeVisit > 0);
    await feedAuthor.click();
    await seen(a, '#publicNo');
    await back.click();
    await seen(home, '[data-tab=DISCOVER][aria-pressed=true]');
    assert.equal(await feedY(), beforeVisit);
    await home.locator('[data-tab=FOLLOWING]').click();
    await seen(home, '#creators [data-creator]');
    await seen(home, 'main article');
    await photo(a, '02-关注');
    await home.locator('[data-tab=DISCOVER]').click();
    await home.locator('#search').focus();
    await seen(home, '#suggestions .trending');
    await home.locator('#search').fill('陈屿');
    await home.locator('#search').press('Enter');
    await home.locator('[data-tab=PEOPLE]').click();
    await seen(home, '[data-person="31005"]');
    await photo(a, '03-用户搜索');
    await home.locator('[data-person="31005"]').click();
    await seen(a, '.member-page [data-work="p22005"]');
    assert.match(await a.locator('#publicNo').textContent(), /\d{9}/);
    await photo(a, '04-作者主页');
    await a.goBack();
    await seen(home, '[data-tab=PEOPLE][aria-pressed=true]');
    assert.equal(await home.locator('#search').inputValue(), '陈屿');
    const search = home.locator('#search');
    await search.fill('春天');
    await search.press('Enter');
    await seen(home, '[data-tab=SEARCH][aria-pressed=true]');
    await seen(home, '[data-work="p22002"]');
    await seen(home, '[data-work="p22011"]');
    assert.equal(await home.locator('[data-work^="c"]').count(), 0);
    assert.equal(await search.evaluate((el) => getComputedStyle(el).outlineStyle), 'none');
    await search.fill('冬天');
    await home.locator('.find b').click();
    await seen(home, '[data-work="p22027"]');
    await search.fill('陈屿');
    await search.press('Enter');
    await home.locator('[data-tab=PEOPLE]').click();
    console.log('通过 · 切换关键词默认搜索作品，回车和搜索按钮均能找到社区作品');
    await home.locator('[data-person="31005"]').click();
    await seen(a, '.member-page [data-work="p22005"]');
    const follow = a.locator('.personal-actions [data-follow]');
    assert.equal(await follow.innerText(), '已关注');
    await follow.click();
    await box(a, '不再关注该作者？').getByText('取消', { exact: true }).click();
    assert.equal(await follow.innerText(), '已关注');
    await follow.click();
    await box(a, '不再关注该作者？').getByText('不再关注', { exact: true }).click();
    await seen(a, '[data-follow][aria-pressed=false]');
    await follow.click();
    await seen(a, '[data-follow][aria-pressed=true]');
    await a.locator('.member-page [data-work="p22005"] .tile-cover').click();
    await seen(home, '#work[open]');
    assert.equal(await home.locator('#worktitle').innerText(), '下雨的夜晚，适合拍一部电影');
    await photo(a, '05-多图详情');
    const words = await home.locator('#words').inputValue();
    await home.locator('#slides [data-slide="1"]').click();
    await seen(home, '#slides [data-slide="1"][aria-pressed=true]');
    assert.notEqual(await home.locator('#words').inputValue(), words);
    // 从同一个作者主页打开多图笔记，再点作者头像，前后两个主页 URL 相同。
    const secondPrompt = await home.locator('#words').inputValue();
    await home.locator('#authorLink').click();
    await a.getByRole('button', { name: '返回笔记' }).click();
    await seen(home, '#work[open] [data-slide="1"][aria-pressed=true]');
    assert.equal(await home.locator('#words').inputValue(), secondPrompt);
    assert.equal(await home.locator('.next').isVisible(), true);
    assert.match(await home.locator('#remixes').innerText(), /次生成同款/);
    await home.locator('#shareWork').click();
    await seen(a, '.share-post [data-share]');
    await a.locator('.share-post input').fill('陈屿');
    await a.locator('.share-post [data-person="31005"]').click();
    await seen(a, '#publicNo');
    await back.click();
    await seen(a, '.share-post [data-person="31005"]');
    assert.equal(await a.locator('.share-post input').inputValue(), '陈屿');
    await close(box(a, '分享作品'));
    await seen(home, '#work[open] [data-slide="1"][aria-pressed=true]');
    await home.locator('#save').click();
    await seen(home, '#save[aria-pressed=true]');
    await home.locator('#save').click();
    await seen(home, '#save[aria-pressed=false]');
    await home.locator('.dismiss').click();
    await hidden(a, 'iframe.detail-host');
    console.log('通过 · 导航、发现、关注、搜索、作者主页和多图状态');
    await nav(a, 'profile');
    await seen(a, '.draft-entry');
    await photo(a, '06-我的主页');
    await a.locator('[data-people=FOLLOWING]').click();
    await seen(a, '.person-list [data-person]');
    await box(a, '关注列表').locator('input').fill('陈屿');
    await a.locator('.person-list [data-person="31005"]').click();
    await seen(a, '#sendDirect');
    await back.click();
    await seen(a, '.person-list [data-person="31005"]');
    assert.equal(await box(a, '关注列表').locator('input').inputValue(), '陈屿');
    await close(box(a, '关注列表'));
    await a.locator('[data-section=HISTORY]').click();
    await a.locator('[data-history=SAVE]').click();
    await seen(a, '#profileList [data-work="p22016"]');
    assert.equal(await a.locator('#profileList .day').count(), 0);
    await photo(a, '07-收藏');
    await a.locator('[data-work="p22016"] .tile-who').click();
    await seen(a, '#sendDirect');
    await back.click();
    await seen(a, '[data-history=SAVE][aria-pressed=true]');
    await seen(a, '#profileList [data-work="p22016"]');
    console.log('通过 · 返回信息流滚动位置、用户搜索、作品分享、关注列表和个人收藏');
    await a.locator('[data-section=PROFILE]').click();
    await a.locator('[data-act=profileMenu]').click();
    await a.locator('#popup [data-act=privacy]').click();
    await a.locator('[data-list=FANS]').click();
    await a.locator('[data-scope=EXCEPT]').click();
    await a.locator('.candidate input').first().check();
    await photo(a, '08-隐私名单');
    await a.locator('.exclusions .solid').click();
    await seen(a, '[data-list=FANS]:has-text("自定义不可见")');
    await a.locator('[data-list=FANS]').click();
    await a.locator('[data-scope=PUBLIC]').click();
    await seen(a, '[data-list=FANS]:has-text("公开可见")');
    await close(box(a, '隐私设置'));
    await a.locator('#pinManage').click();
    await a.locator('[data-down]').first().click();
    await photo(a, '09-管理置顶');
    await a.locator('.pin-box .solid').click();
    await hidden(a, '.pin-box');
    await seen(a, '#profileList .tile-status');
    await a.locator('.draft-entry').click();
    await seen(a, '.draft-list [data-draft]');
    await photo(a, '10-草稿箱');
    await close(box(a, '草稿箱'));
    console.log('通过 · 我的主页、历史、名单、置顶和草稿箱');

    await nav(a, 'assets');
    const assets = frame(a, 'assets');
    await a.locator('iframe[src="assets.html"]').evaluate((el) => el.ready);
    await assets.locator('.sections [data-area="projects"]').click();
    await seen(assets, '.sections [data-area="projects"][aria-pressed=true]');
    await nav(a, 'home');
    await seen(a, 'iframe[src="home.html"]:visible');
    await a.goBack();
    await seen(assets, '.sections [data-area="projects"][aria-pressed=true]');
    await assets.locator('.sections [data-area="all"]').click();
    await assets.locator('#taskHistory').click();
    await seen(a, '.story-grid');
    await a.locator('.story-grid .gallery-pair').first().click();
    await seen(a, '[data-act=publishHistory]');
    await a.locator('[data-act=publishHistory]').click();
    await seen(a, '.publisher');
    await a.locator('#postTitle').fill('窗边练习与雨夜');
    await a.locator('#postBody').fill('把两次生成的照片放在一起。');
    await a.locator('#postCategory').selectOption('人像写真');
    await a.locator('#postTopics').fill('自然光 雨夜');
    await a.locator('#addAsset').click();
    await a.locator('[data-pick="24030"]').click();
    await a.locator('.asset-select .solid').click();
    await seen(a, '[data-page="1"][aria-pressed=true]');
    await a.locator('#postPrompt').fill('玻璃上的水滴，霓虹灯');
    await a.locator('#makeCover').click();
    assert.equal(await a.locator('#postPrompt').inputValue(), '玻璃上的水滴，霓虹灯');
    await a.locator('#showPrompt').uncheck();
    assert.ok(await a.locator('#allowRemix').isDisabled());
    await a.locator('#showPrompt').check();
    await a.locator('#allowRemix').check();
    await a.locator('#postScope').click();
    await a.locator('[data-scope=EXCEPT]').click();
    await seen(a, '.exclusions[open]');
    assert.ok(await a.locator('.publisher[open]').isVisible());
    await a.locator('.exclusions .pill').click();
    await seen(a, '[data-scope=PUBLIC][aria-pressed=true]');
    await a.locator('[data-scope=FRIENDS]').click();
    await seen(a, '.save-state:has-text("草稿已保存")');
    await a.locator('.compose-fields').evaluate((el) => (el.scrollTop = 0));
    await photo(a, '11-发布');
    await close(box(a, '发布作品'));
    await nav(a, 'profile');
    await a.locator('.draft-entry').click();
    await a.locator('[data-draft]:has-text("窗边练习与雨夜")').click();
    assert.equal(await a.locator('#postPrompt').inputValue(), '玻璃上的水滴，霓虹灯');
    assert.match(await a.locator('#postScope').textContent(), /共同好友/);
    const create = a.waitForResponse(
      (r) => r.url().endsWith('community/posts') && r.request().method() === 'POST'
    );
    await a.locator('#publishNow').click();
    const created = await (await create).json();
    assert.equal(created.success, true, created.errorMsg);
    const post = a.locator('[data-work="p' + created.data + '"]');
    await post.locator('.tile-title').click();
    await home.locator('#more').click();
    await home.locator('[data-operation=stats]').click();
    await seen(a, '.analytics');
    await photo(a, '12-作品数据');
    await close(box(a, '作品数据'));
    await home.locator('#more').click();
    await home.locator('[data-operation=edit]').click();
    await a.locator('#postTitle').fill('修改标题，原图还在');
    assert.equal(await a.locator('#addAsset').count(), 0);
    await a.locator('#publishNow').click();
    await seen(a, '.tile-title:has-text("修改标题，原图还在")');
    await post.locator('.tile-title').click();
    await home.locator('#more').click();
    await home.locator('[data-operation=delete]').click();
    await a.locator('.ask-action .solid').click();
    await post.waitFor({ state: 'detached' });
    await hidden(a, 'iframe.detail-host');
    await nav(a, 'assets');
    await assets.locator('.asset:has-text("雨夜街头")').hover();
    await assets.locator('.asset:has-text("雨夜街头") .quick').click();
    await assets.getByText('发布作品', { exact: true }).click();
    await seen(a, '.publisher');
    await a.locator('#postTitle').fill('返回键保存未完成的草稿');
    await a.goBack();
    await hidden(a, '.publisher');
    assert.equal(new URL(a.url()).hash, '#assets');
    const previousDraft = await a.evaluate(async () => {
      const rows = await app.social.community('/drafts');
      return rows.find((d) => d.content.title === '返回键保存未完成的草稿');
    });
    assert.ok(previousDraft);
    await a.evaluate((id) => app.social.community('/drafts', 'DELETE', [id]), previousDraft.id);
    await assets.locator('.asset:has-text("雨夜街头")').hover();
    await assets.locator('.asset:has-text("雨夜街头") .quick').click();
    await assets.getByText('移入回收站', { exact: true }).first().click();
    await assets.locator('#confirm').click();
    await seen(a, '.related-list');
    await close(box(a, '暂时无法删除'));
    console.log('通过 · 从生成记录和资产发起发布、跨任务选图、自动保存、权限、编辑、数据、删除和资产保护');

    await nav(a, 'messages');
    const chen = '[data-thread="31005"]';
    await seen(a, chen);
    await hidden(a, '#chatPanel');
    assert.equal(await a.locator('#top .credit').count(), 0);
    assert.equal(await a.locator(chen + ' small').innerText(), '下雨的夜晚，适合拍一部电影');
    await photo(a, '13-消息列表');
    await a.locator('[data-thread=REACTION]').click();
    await seen(a, '#noticeList [data-notice]');
    await photo(a, '14-赞和收藏');
    const liked = a.locator('#noticeList .person-row').filter({ hasText: '点赞了你的作品' }).first();
    const saved = a.locator('#noticeList .person-row').filter({ hasText: '收藏了你的作品' }).first();
    // 行中央是文案与缩略图之间的空白区域。
    for (const [row, target] of [
      [liked, liked],
      [saved, saved.locator('strong')],
      [liked, liked.locator('small')],
      [saved, saved.locator('[data-notice] img')],
    ]) {
      const title = await row.locator('[data-notice] img').getAttribute('alt');
      await target.click();
      await seen(home, '#work[open]');
      assert.equal(await home.locator('#worktitle').innerText(), title);
      await home.locator('.dismiss').click();
      await hidden(a, 'iframe.detail-host');
      await seen(a, '[data-thread=REACTION][aria-pressed=true]');
    }
    const actor = liked.locator('[data-person]');
    const actorId = await actor.getAttribute('data-person');
    await actor.click();
    await seen(a, '.member-page #publicNo');
    assert.equal(new URL(a.url()).hash, '#user/' + actorId);
    // 消息 → 互动用户 → 粉丝列表 → 另一个主页，两次返回不能共用同一份位置。
    await a.locator('[data-people=FANS]').click();
    const fan = box(a, '粉丝列表').locator('[data-person]:not([data-person="20001"])').first();
    const fanId = await fan.getAttribute('data-person');
    await fan.click();
    await seen(a, '#publicNo');
    assert.equal(new URL(a.url()).hash, '#user/' + fanId);
    await back.click();
    await fan.waitFor();
    assert.equal(new URL(a.url()).hash, '#user/' + actorId);
    await close(box(a, '粉丝列表'));
    await back.click();
    await seen(a, '[data-thread=REACTION][aria-pressed=true]');
    await seen(a, '#noticeList [data-notice]');
    const list = a.locator('#noticeList');
    await list.locator('[data-load]').click();
    const deep = list.locator('[data-person]').nth(31);
    await deep.scrollIntoViewIfNeeded();
    const scroll = await list.evaluate((el) => el.scrollTop);
    assert.ok(scroll > 0);
    await deep.click();
    await seen(a, '#publicNo');
    await a.goBack();
    await deep.waitFor();
    assert.equal(await list.evaluate((el) => el.scrollTop), scroll);
    console.log('通过 · 赞和收藏仅头像进入互动用户主页，空白、昵称、文案和缩略图打开对应作品');
    await a.locator('[data-thread=FOLLOW]').click();
    await seen(a, '#noticeList [data-follow]');
    await hidden(a, '#chatPanel');
    await photo(a, '15-新增关注');
    const follower = list.locator('[data-person]').first();
    const followerName = await follower.locator('strong').innerText();
    await a.locator('#contactQuery').fill(followerName);
    await follower.click();
    await seen(a, '#publicNo');
    await back.click();
    await seen(a, '[data-thread=FOLLOW][aria-pressed=true]');
    await seen(a, '#noticeList [data-follow]');
    assert.equal(await a.locator('#contactQuery').inputValue(), followerName);
    await nav(a, 'home');
    await seen(a, 'iframe[src="home.html"]:visible');
    await a.goBack();
    await seen(a, '[data-thread=FOLLOW][aria-pressed=true]');
    await seen(a, '#noticeList [data-follow]');
    assert.equal(await a.locator('#contactQuery').inputValue(), followerName);
    console.log('通过 · 多级主页逐级返回、赞和收藏翻页位置、新增关注搜索、首页后退');
    await a.locator('[data-thread=PRIVATE]').click();
    const offset = await a.locator('#contacts').evaluate((el) => {
      el.scrollTop = el.scrollHeight;
      return el.scrollTop;
    });
    assert.ok(offset > 0);
    // 延迟会话请求，确保返回不依赖服务端响应，也不会在列表上自动打开旧对话。
    const slow = '**/api/community/chats/31012?size=30';
    let release;
    const hold = new Promise((resolve) => (release = resolve));
    await a.route(slow, async (request) => {
      await hold;
      await request.continue();
    });
    const responseReady = a.waitForResponse((r) => r.url().endsWith('/chats/31012?size=30'));
    await a.locator('[data-thread="31012"]').click();
    await seen(a, '#backToList');
    assert.equal(await a.locator('#writeMessage').count(), 0);
    await a.locator('#backToList').click();
    release();
    await responseReady;
    await a.unroute(slow);
    await hidden(a, '#chatPanel');
    assert.equal(await a.locator('#contacts').evaluate((el) => el.scrollTop), offset);
    await a.locator('#contactQuery').fill('陈屿');
    await a.locator(chen).click();
    await seen(a, '#contacts');
    await seen(a, '#writeMessage');
    await a.locator('#writeMessage').fill('未发送的草稿');
    await a.locator('#peerName').click();
    await seen(a, '#publicNo');
    await back.click();
    await seen(a, '#writeMessage');
    assert.equal(await a.locator('#peerName').innerText(), '陈屿');
    assert.equal(await a.locator('#writeMessage').inputValue(), '未发送的草稿');
    await a.locator('#backToList').click();
    await hidden(a, '#chatPanel');
    assert.equal(await a.locator('#contactQuery').inputValue(), '陈屿');
    await a.locator('#clearContacts').click();
    await a.locator(chen).click();
    await seen(a, '#writeMessage');
    assert.equal(await a.locator('#writeMessage').inputValue(), '未发送的草稿');
    await a.locator('#writeMessage').fill('');
    assert.equal(await a.locator('.shared-post .post-by').innerText(), '陈屿');
    assert.equal(await a.locator('.shared-post .post-count').innerText(), '3');
    await photo(a, '13-消息');
    console.log('通过 · 列表默认收起、独立通知、分栏对话、慢请求返回和滚动位置、搜索和草稿恢复、作品摘要与卡片');
    const b = await session(browser, 5, 'messages/20001');
    await seen(b, '#writeMessage');
    await a.locator('#writeMessage').fill('浏览器实时联调');
    await a.locator('#sendMessage').click();
    await seen(b, '[data-message]:has-text("浏览器实时联调")');
    await a.locator('[data-message]:has-text("浏览器实时联调")').click({ button: 'right' });
    await a.locator('#popup').getByText('撤回', { exact: true }).click();
    await seen(b, '.message-recall');
    await a.locator('[data-edit]').last().click();
    assert.equal(await a.locator('#writeMessage').inputValue(), '浏览器实时联调');
    await a.locator('#chatMenu').click();
    assert.doesNotMatch(await a.locator('#popup').innerText(), /拉黑/);
    await a.locator('#popup').getByText('消息免打扰', { exact: true }).click();
    await seen(a, '[data-chat="31005"] [title=消息免打扰]');
    await b.locator('#chatTools [title=我的资产]').click();
    await b.locator('[data-pick]').first().click();
    await b.locator('.asset-select .solid').click();
    await seen(a, '.chat-line:not(.outgoing) .chat-photo img[src]');
    await a.locator('[data-chat="31005"]').click({ button: 'right' });
    await a.locator('#popup').getByText('删除对话并清空聊天记录', { exact: true }).click();
    await box(a, '清空聊天记录？').getByText('取消', { exact: true }).click();
    await a.locator('[data-chat="31005"]').click({ button: 'right' });
    await a.locator('#popup').getByText('删除对话', { exact: true }).click();
    await hidden(a, '[data-chat="31005"]');
    await hidden(a, '#chatPanel');
    await b.locator('#writeMessage').fill('再发一条');
    await b.locator('#writeMessage').press('Enter');
    await seen(a, chen + ' .unread.quiet');
    assert.equal(await a.locator('#chatPanel').isVisible(), false);
    await a.locator(chen).click();
    await hidden(a, chen + ' .unread');
    await seen(a, '.message-recall');
    await seen(a, '.message-text:has-text("再发一条")');
    await a.locator('#chatMenu').click();
    await a.locator('#popup').getByText('清空聊天记录', { exact: true }).click();
    await box(a, '清空聊天记录？').getByText('清空', { exact: true }).click();
    await hidden(a, '#threadMessages [data-message]');
    await seen(a, '[data-chat="31005"]');
    await seen(b, '.message-text:has-text("再发一条")');
    console.log('通过 · 双账号实时消息、撤回再编辑、免打扰、资产图片、删除对话、消息恢复和单侧清空');
    const getPost = () => a.evaluate(() => app.social.community('/public/posts/22005'));
    const before = await getPost();
    await a.goto(host + '#post/22005');
    await seen(home, '#work[open]');
    await home.locator('#slides [data-slide="1"]').click();
    await seen(home, '#slides [data-slide="1"][aria-pressed=true]');
    const submit = a.waitForResponse(
      (r) => r.url().endsWith('/api/image-tasks') && r.request().method() === 'POST'
    );
    await home.locator('#create').click();
    const response = await submit;
    assert.equal(response.request().postDataJSON().remixImageId, before.images[1].id);
    assert.equal(response.request().postDataJSON().referenceFileIds.length, 1);
    const result = await response.json();
    assert.equal(result.success, true, result.errorMsg);
    const studio = frame(a, 'studio');
    await studio.locator('main:not([inert]) #publishResult').waitFor({ state: 'visible', timeout: 30000 });
    const after = await getPost();
    assert.equal(after.remixCount, before.remixCount + 1);
    assert.deepEqual(
      after.images.map((image, i) => image.remixCount - before.images[i].remixCount),
      [0, 1, 0]
    );
    await studio.locator('main:not([inert]) #publishResult').click();
    await seen(a, '.publisher');
    assert.equal(await a.locator('#postPrompt').inputValue(), before.images[1].prompt);
    await a.locator('#postTitle').fill('沿着雨走');
    await a.locator('#postCategory').selectOption('城市人文');
    const publication = a.waitForResponse(
      (r) => r.url().endsWith('/community/posts') && r.request().method() === 'POST'
    );
    await a.locator('#publishNow').click();
    const published = await (await publication).json();
    assert.equal(published.success, true, published.errorMsg);
    const cover = a.locator('[data-work="p' + published.data + '"] .tile-cover');
    await cover.click();
    console.log('通过 · 详情第 2 张图片生成同款、真实参考图上传、逐图结算、发布新结果');
    await home.locator('#shareWork').click();
    const shareBtn = a.locator('.share-post [data-share="31005"]');
    await shareBtn.click();
    await seen(a, '.share-post [data-share="31005"]:disabled');
    const shared = '[data-open-post="' + published.data + '"]';
    await seen(b, shared + ' .post-cover[src]');
    await close(box(a, '分享作品'));
    // 让原有的作品卡片进入第二页，再检查该页能否收到权限变更。
    await a.evaluate(async () => {
      for (let i = 1; i <= 31; i++)
        await app.social.community('/chats/31005', 'POST', { kind: 'TEXT', text: '翻页联调' + i });
    });
    await seen(b, '.message-text:has-text("翻页联调31")');
    await hidden(b, shared);
    await b.locator('#loadPast').click();
    await seen(b, shared);
    const scope = async (target) => {
      await home.locator('#more').click();
      await home.locator('[data-operation=visibility]').click();
      await a.locator('[data-scope=' + target + ']').click();
      await hidden(a, '[data-scope]');
      await a.locator('#publishNow').click();
      await hidden(a, '.publisher');
    };
    await scope('SELF');
    await seen(a, '[data-work="p' + published.data + '"] .tile-status svg');
    await hidden(b, shared);
    await seen(b, '#threadMessages .unavailable-post');
    await cover.click();
    await scope('PUBLIC');
    await seen(b, shared);
    await cover.click();
    await home.locator('#more').click();
    await home.locator('[data-operation=delete]').click();
    await a.locator('.ask-action .solid').click();
    await hidden(b, shared);
    await seen(b, '#threadMessages .unavailable-post');
    console.log('通过 · 站内分享、改为仅自己可见、重新公开和删除时，接收方卡片实时更新');
    await a.goto(host + '#user/31005');
    await a.locator('#profileMore').click();
    await a.locator('#popup [data-act=blockUser]').click();
    await box(a, '确认拉黑该用户？').getByText('拉黑', { exact: true }).click();
    await seen(a, '#unblock');
    await seen(b, '#writeMessage:disabled');
    assert.equal(await a.locator('.member-page [data-work]').count(), 0);
    await nav(a, 'profile');
    await a.locator('[data-act=profileMenu]').click();
    await a.locator('#popup [data-act=privacy]').click();
    await a.locator('#blockedUsers').click();
    await a.locator('[data-free="31005"]').click();
    await hidden(a, '[data-free="31005"]');
    await seen(b, '#writeMessage:enabled');
    await close(box(a, '黑名单'));
    await close(box(a, '隐私设置'));
    await a.goto(host + '#user/31005');
    await seen(a, '.personal-actions [data-follow][aria-pressed=false]');
    console.log('通过 · 主页拉黑，已打开的私信禁止发送，黑名单解除后不自动恢复关注');
    const visitor = await session(browser, 'guest', 'user/31017');
    const guestHome = frame(visitor);
    await visitor.locator('#top [aria-label="返回"]').click();
    await seen(guestHome, 'main [data-work^="p"]');
    await visitor.goto(host + '#post/22015');
    await seen(guestHome, '#work[open]');
    for (const selector of ['#words', '#copy', '#download', '#create']) await hidden(guestHome, selector);
    assert.equal(await guestHome.locator('#words').inputValue(), '');
    const visit = async (id) => {
      await guestHome.locator('.dismiss').click();
      await hidden(guestHome, '#work[open]');
      await visitor.goto(host + '#post/' + id);
      await seen(guestHome, '#work[open]');
    };
    await visit(22009);
    await seen(guestHome, '#copy');
    assert.equal(await guestHome.locator('#words').isEditable(), false);
    await hidden(guestHome, '#download');
    await hidden(guestHome, '#create');
    await visit(22032);
    await hidden(guestHome, '#words');
    await hidden(guestHome, '#create');
    await seen(guestHome, '#download');
    await visit(22005);
    await seen(guestHome, '#create');
    await guestHome.locator('#authorLink').click();
    await seen(visitor, '#top [aria-label="返回笔记"]');
    await visitor.reload();
    await visitor.getByRole('button', { name: '返回笔记' }).click();
    await seen(guestHome, '#work[open]');
    await seen(guestHome, 'main [data-work^="p"]');
    await guestHome.locator('[data-topic="雨夜"]').click();
    await seen(guestHome, '[data-tab=SEARCH][aria-pressed=true]');
    await seen(guestHome, '[data-work="p22005"]');
    assert.equal(await guestHome.locator('#search').inputValue(), '雨夜');
    await guestHome.locator('[data-work="p22005"] .tile-title').click();
    await guestHome.locator('#authorLink').click();
    await seen(visitor, '.member-page .identity');
    await visitor.getByRole('button', { name: '返回笔记' }).click();
    await seen(guestHome, '#work[open]');
    assert.equal(await guestHome.locator('#worktitle').innerText(), '下雨的夜晚，适合拍一部电影');
    assert.equal(await guestHome.locator('#search').inputValue(), '雨夜');
    await guestHome.locator('#authorLink').click();
    await visitor.locator('[data-section=HISTORY]').click();
    await seen(visitor, '#pop.auth');
    console.log('通过 · 游客作品分享链接、主页与登录拦截');
    assert.deepEqual(issues, []);
  } catch (err) {
    console.error('浏览器异常', issues);
    if (shots)
      for (const [i, ctx] of browser.contexts().entries()) {
        await ctx.pages()[0]?.screenshot({ path: path.join(shots, 'failed-' + i + '.png') });
      }
    throw err;
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
