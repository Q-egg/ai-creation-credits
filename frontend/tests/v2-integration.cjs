// 只对 run-v2.sh 创建的隔离站点执行。不会调用开发环境的图片服务。
const fs = require('node:fs'),
  path = require('node:path'),
  assert = require('node:assert/strict');
const { chromium } = require('playwright');
const W = path.resolve(__dirname, '../html/ai-creation-credits');
const host = 'http://127.0.0.1:18080/';
const get = (f) => fs.readFileSync(f, 'utf8');
async function validateTarget() {
  const r = await fetch(host + 'api/user/experience', { method: 'POST' });
  const { data } = await r.json();
  const marker = await fetch(host + 'api/v2-test', { headers: { authorization: data } });
  assert.equal(marker.status, 200, '必须通过隔离后端运行测试');
  assert.equal((await marker.json()).mode, 'zx-v2-test');
}
const admin = async (path, method = 'GET', body, session = '') => {
  const r = await fetch(host + 'api/' + path, {
    method,
    headers: { 'Content-Type': 'application/json', authorization: session },
    body: body && JSON.stringify(body),
  });
  if (path.includes('/image?')) {
    assert.equal(r.status, 200);
    assert.ok(Number(r.headers.get('content-length')) > 0);
    return;
  }
  const data = await r.json();
  assert.equal(data.success, true, path + ' ' + data.errorMsg);
  return data.data;
};

const routes = new Set();
async function scenario(browser, title, steps) {
  const p = await browser.newPage({ viewport: { width: 1540, height: 962 } });
  const issues = [];
  p.setDefaultTimeout(10000);
  p.on('pageerror', (e) => issues.push(e.message));
  p.on('console', (msg) => {
    if (msg.type() === 'error') issues.push(msg.text());
  });
  p.on('request', (r) => {
    if (!r.url().startsWith(host) && !/^(data|blob):/.test(r.url())) issues.push('外部请求 ' + r.url());
  });
  p.on('response', (r) => {
    const url = new URL(r.url());
    if (r.status() >= 400) issues.push(r.status() + ' ' + url.pathname);
    if (url.pathname.startsWith('/api/'))
      routes.add(r.request().method() + ' ' + url.pathname.replace(/\d+/g, ':id'));
  });
  const page = p,
    wait = (ms) => page.waitForTimeout(ms),
    q = (s) => p.locator(s).first();
  const click = (s) => q(s).click(),
    act = (a, v) => click('[data-act="' + a + '"]' + (v == null ? '' : '[data-v="' + v + '"]'));
  const go = async (key) => {
    const shelf = {
      history: '#taskHistory', faves: '[data-area="saved"]', projects: '.sections [data-area="projects"]',
    }[key];
    await click('.shortcuts a[data-act="' + (shelf ? 'assets' : key) + '"]');
    if (shelf) await page.frameLocator('iframe[src="assets.html"]').locator(shelf).click();
    const target = shelf && key !== 'history' ? 'assets' : key;
    await page.waitForFunction((dest) => window.app?.route.view === dest, target);
    await wait(150);
  };
  const byFrame = (key) => p.frames().find((f) => f.url().endsWith('/' + key + '.html'));
  const dclick = (a, v) => click('#pop [data-act="' + a + '"]' + (v != null ? '[data-v="' + v + '"]' : ''));
  const waitUser = async (check) => page.waitForFunction(check);
  const settle = () => wait(170);
  async function initial(name = 'home') {
    await page.goto(host + '#' + name);
    await page.waitForFunction((key) => window.app?.user.id && window.app.route.view === key, name);
    await settle();
  }
  const balance = () => page.evaluate(() => window.app.user.balance);
  try {
    await steps({ page, wait, $: q, go, act, click, byFrame, dclick, waitUser, settle, initial, balance });
    assert.deepEqual(issues, []);
    console.log('通过', title);
  } catch (error) {
    console.error('失败', title, issues);
    throw error;
  } finally {
    await page.close();
  }
}
async function run() {
  await validateTarget();
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  try {
    await scenario(
      browser,
      '游客看作品和活动、体验账号重置密码',
      async ({ page, go, dclick, byFrame, waitUser, $ }) => {
        await page.goto(host + '#login');
        await waitUser(() => window.app?.route.view === 'login' && !app.user.id);
        await dclick('close');
        await waitUser(() => window.app?.route.view === 'home');
        const home = page.frameLocator('iframe[src="home.html"]');
        const search = home.locator('#search');
        await home.getByText('暂无已发布的作品').waitFor();
        await search.fill('春天');
        await search.press('Enter');
        await home.locator('[data-tab=SEARCH][aria-pressed=true]').waitFor();
        await home.getByText('没有找到相关内容').waitFor();
        assert.equal(await home.locator('main article').count(), 0);

        // 只在隔离库发布测试资产，确认首页、搜索和详情引用同一篇作品。
        const token = await admin('user/experience', 'POST');
        const id = await admin('community/posts', 'POST', {
          title: '春天的江南小镇',
          category: '城市人文',
          visibility: 'PUBLIC',
          images: [{ assetId: '24040', prompt: '江南小镇的樱花' }],
        }, token);
        try {
          const post = home.locator('[data-work="p' + id + '"]');
          await search.press('Escape');
          await post.waitFor();
          assert.equal(await home.locator('main article').count(), 1);
          await search.fill('春天');
          await search.press('Enter');
          await home.locator('[data-tab=SEARCH][aria-pressed=true]').waitFor();
          await post.locator('.tile-title').click();
          await home.locator('#work[open]').waitFor();
          assert.equal(await home.locator('#worktitle').innerText(), '春天的江南小镇');
          await home.locator('#save').click();
          await waitUser(() => window.app?.route.view === 'login' && !app.user.id);
          await dclick('close');
          await waitUser(() => app.route.view === 'home');
          await home.locator('.dismiss').click();
        } finally {
          await admin('community/posts/' + id, 'DELETE', null, token);
        }
        await search.press('Escape');
        await home.getByText('暂无已发布的作品').waitFor();
        assert.equal(await home.locator('main article').count(), 0);
        await go('events');
        const f = byFrame('events');
        const term = f.locator('#term');
        await term.fill('冬天');
        assert.equal(await term.evaluate((el) => getComputedStyle(el).outlineStyle), 'none');
        await f.locator('#clearTerm').click();
        console.log('通过 · 空社区、首次发布、搜索、撤下作品和活动搜索框焦点');
        await f.locator('#signNow').click();
        await waitUser(() => app.route.view === 'login' && !app.user.id);
        await dclick('authMode', 1);
        await dclick('authMode', 2);
        await $('#phone').fill('13800000000');
        const sent = page.waitForResponse((r) => r.url().includes('/user/code'));
        await dclick('getCode');
        assert.equal((await (await sent).json()).success, true);
        await $('#sms').fill([...get('it.log').matchAll(/验证码为：(\d{6})/g)].pop()[1]);
        await $('#pass').fill('zx-it-new-password');
        await $('#confirmPass').fill('zx-it-new-password');
        await dclick('loginNow');
        await page.getByText('密码已重置，请重新登录', { exact: true }).waitFor();
        await $('#pass').fill('zx-it-new-password');
        await dclick('loginNow');
        await waitUser(() => window.app?.route.view === 'profile' && app.user.id === '20001');
      }
    );

    await scenario(browser, '模板、项目封面和鉴权原图一致性', async ({ page, initial }) => {
      await initial();
      const count = await page.evaluate(async () => {
        const covers = await app.api('/assets/covers');
        const ideas = await app.api('/content/public/inspirations');
        if (covers.length !== 5 || ideas.length !== 4) throw Error('项目或灵感数量不正确');
        const token = sessionStorage.getItem('ai-creation-credits.v2.token');
        const read = async (path) => {
          const r = await fetch(path, { headers: { authorization: token } });
          if (r.status !== 200 || !r.headers.get('content-type').startsWith('image/')) throw Error(path);
          return new Uint8Array(await r.arrayBuffer());
        };
        const files = [...app.library, ...app.trash].filter((a) => a.contentId);
        for (const row of files) {
          const image = await read(app.photos[row.key]);
          const same = async (p) => {
            const actual = await read(p);
            if (!actual.length || actual.length !== image.length || !actual.every((x, i) => x === image[i]))
              throw Error('图片不一致 ' + p);
          };
          await same(row.imageUrl);
          if (row.assetId === '24000') {
            await same('/api/image-tasks/' + row.taskId + '/image');
            await same('/api/image-tasks/' + row.taskId + '/download');
          }
        }
        return files.length;
      });
      assert.equal(count, 28);
    });

    await scenario(
      browser,
      '管理端灵感上下架独立于首页发布，原图和收藏保持可用',
      async ({ page, initial, byFrame, waitUser, go }) => {
        const ticket = await admin('auth/console/tickets', 'POST', {
          account: 'admin',
          password: 'zx_V2_IT_isolated',
        });
        const adminToken = await admin('auth/console/session', 'POST', { ticket });
        const picture = fs.readFileSync(path.resolve(W, 'imgs/spring/alpine-dawn.webp'));
        const entry = {
          title: '冬日雪峰，联调作品',
          category: '风景自然',
          kind: 'TEMPLATE',
          body: '清晨的山脉，云和山谷',
          sortOrder: 0,
          enabled: true,
        };
        const id = await admin(
          'content',
          'POST',
          { ...entry, coverImage: picture.toString('base64') },
          adminToken
        );
        try {
          const response = page.waitForResponse((r) =>
            r.url().endsWith('/content/public/images/content/' + id)
          );
          await initial();
          await byFrame('home').getByText('暂无已发布的作品').waitFor();
          assert.equal(await byFrame('home').locator('article[data-work^=c]').count(), 0);
          await go('profile');
          await page.evaluate((key) => app.openWork(key), 'c' + id);
          assert.ok((await (await response).body()).equals(picture));
          const home = byFrame('home');
          assert.equal(await home.locator('#worktitle').innerText(), entry.title);
          assert.equal((await home.locator('#save').innerText()).trim(), '收藏');
          await home.locator('#save').click();
          await waitUser(() => app.user.favorites.size === 9);
          assert.equal((await home.locator('#save').innerText()).trim(), '1');
          await admin('content/' + id, 'PUT', { ...entry, title: '雪峰，早晨六点' }, adminToken);
          await page.reload();
          await page.waitForFunction((v) => window.app?.workFor('c' + v)?.title === '雪峰，早晨六点', id);
          await page.locator('[data-section=HISTORY]').click();
          await page.locator('[data-history=SAVE]').click();
          await page.locator('#profileList [data-work="c' + id + '"]').getByText('雪峰，早晨六点').waitFor();
          await go('home');
          await byFrame('home').getByText('暂无已发布的作品').waitFor();
        } finally {
          await admin('content/' + id, 'DELETE', null, adminToken);
          await admin('auth/console/session', 'DELETE', null, adminToken);
        }
        await page.reload();
        await waitUser(() => window.app?.route.view === 'home');
        assert.equal(
          await page.evaluate((k) => app.workFor(k) === undefined && !app.user.favorites.has(k), 'c' + id),
          true
        );
        assert.equal(await page.evaluate(() => app.user.favorites.size), 8);
      }
    );

    await scenario(
      browser,
      '验证码注册、设密登录、两账号收藏计数',
      async ({ page, $, go, act, click, byFrame, dclick, waitUser, initial, balance }) => {
        await initial('home');
        await click('#switcher');
        await click('#popup [data-act="login"]');
        const phone = '13800009991';
        const codeRequest = page.waitForResponse((r) => r.url().includes('/user/code'));
        await $('#phone').fill(phone);
        await dclick('getCode');
        assert.equal((await (await codeRequest).json()).success, true);
        const code = [...get('it.log').matchAll(/验证码为：(\d{6})/g)].pop()[1];
        await $('#sms').fill(code);
        await dclick('loginNow');
        await page.waitForFunction(() => window.app?.route.view === 'profile' && app.user.id !== '20001');

        const createdNumber = await page.evaluate(() => app.user.publicNo);
        assert.match(createdNumber, /^\d{9}$/);
        assert.equal(await balance(), 100);
        // 新注册用户和未登录用户都不能订阅示例账号的任务。
        const otherStream = host + 'api/image-tasks/24000/events';
        const authorization = await page.evaluate(() => sessionStorage.getItem('ai-creation-credits.v2.token'));
        assert.equal((await page.request.get(otherStream)).status(), 401);
        assert.equal((await page.request.get(otherStream, { headers: { authorization } })).status(), 404);
        await act('profileMenu');
        await click('#popup [data-act="account"]');
        await act('profileTab', 3);
        await act('accountPass');
        await $('#pass').fill('v2-test-sign-in');
        await $('#confirmPass').fill('v2-test-sign-in');
        await dclick('loginNow');
        await waitUser(() => app.user.hasPassword);
        await go('profile');
        await page.evaluate(() => app.openWork('c22007'));
        const home = byFrame('home');
        assert.equal((await home.locator('#save').innerText()).trim(), '1');
        await home.locator('#save').click();
        await waitUser(() => app.user.favorites.size === 1);
        assert.equal((await home.locator('#save').innerText()).trim(), '2');
        await home.locator('.dismiss').click();
        await go('faves');
        const gallery = byFrame('assets');
        await gallery.locator('.asset').first().waitFor();

        await gallery.locator('.heart:visible').first().click();
        await waitUser(() => app.user.favorites.size === 0);
        await go('studio');
        await byFrame('studio').locator('#insp').click();
        assert.equal(await byFrame('studio').locator('.memory').count(), 12);
        await go('profile');
        await act('profileMenu');
        await click('#popup [data-act="logout"]');
        await page.waitForFunction(() => window.app?.route.view === 'login' && !app.user.id);
        await dclick('authMode', 1);
        await $('#phone').fill(phone);
        await $('#pass').fill('v2-test-sign-in');
        await dclick('loginNow');
        await page.waitForFunction(() => window.app?.route.view === 'profile' && app.user.id !== '20001');
        assert.equal(await page.evaluate(() => app.user.publicNo), createdNumber);

        await click('#switcher');
        await click('#popup [data-act="login"]');
        await dclick('demoLogin');
        await page.waitForFunction(() => window.app?.route.view === 'profile' && app.user.id === '20001');
        assert.equal(await balance(), 1280);
      }
    );

    await scenario(
      browser,
      '历史模板详情、收藏持久化、返回时保留创作草稿',
      async ({ page, wait, go, act, byFrame, waitUser, initial }) => {
        await initial('profile');
        await page.locator('[data-section=HISTORY]').click();
        await page.locator('[data-history=SAVE]').click();
        await page.locator('#profileList [data-work=c22007] .tile-title').click();
        const home = page.frameLocator('iframe[src="home.html"]');
        await home.locator('#work[open]').waitFor();
        const save = home.locator('#save'),
          heart = home.locator('#applause');
        assert.equal(await heart.innerText(), '491');
        assert.equal((await save.innerText()).trim(), '1');
        await save.click();
        await waitUser(() => app.user.favorites.size === 7);

        await heart.click();
        await waitUser(() => app.user.reactions.get('c22007').likeCount === 490);
        await page.reload();
        await page.locator('[data-section=HISTORY]').waitFor();
        assert.equal(await page.evaluate(() => app.user.favorites.size), 7);
        await page.evaluate(() => app.openWork('c22007'));
        const first = byFrame('home');
        await first.locator('#work[open]').waitFor();
        assert.equal((await first.locator('#save').innerText()).trim(), '收藏');
        assert.equal((await first.locator('#applause').innerText()).trim(), '490');
        await first.locator('#applause').click();
        await first.locator('#save').click();
        await waitUser(
          () => app.user.favorites.size === 8 && app.user.reactions.get('c22007').likeCount === 491
        );
        await first.locator('.dismiss').click();
        await go('faves');
        const assets = byFrame('assets');
        await assets.locator('.asset .surface').first().click();
        await wait(400);

        await assets.locator('#bookmark').click();
        await waitUser(() => app.user.favorites.size === 7);
        await assets.locator('#bookmark').click();
        await waitUser(() => app.user.favorites.size === 8);
        await assets.locator('#startHere').click();
        await wait(460);

        await assets.locator('#fresh').click();
        await wait(250);

        await go('studio');
        const studio = byFrame('studio');
        await studio.locator('.memory .thumb').first().click();
        await wait(380);

        await studio.locator('#pageRight').click();
        await wait(250);

        await studio.locator('#startHere').click();
        await wait(400);
        await studio.locator('#words').fill('测试充值退出保留创作草稿');
        await studio.locator('.topup').click();
        await act('exitWallet');
        assert.equal(await studio.locator('#words').inputValue(), '测试充值退出保留创作草稿');
        await studio.locator('#fresh').click();
        await wait(285);
        await studio.locator('#insp').click();
        await studio.locator('.memory .thumb').first().click();
        await wait(380);
        await studio.locator('#startHere').click();
        await wait(320);
        assert.match(await studio.locator('#words').inputValue(), /深蓝夜空/);
      }
    );

    await scenario(
      browser,
      '充值、退款、升档及个人资料',
      async ({ page, $, act, click, dclick, waitUser, initial, balance }) => {
        await initial('wallet');
        const start = await balance();
        await act('customSwitch');
        await $('#custom').fill('333');
        await act('checkout');
        await $('#pop #timer').waitFor();

        await dclick('cancelOrder');
        await waitUser(() => app.user.orders[0].status === 2);
        await act('checkout');
        await dclick('pay');
        await waitUser(() => app.user.orders[0].status === 1);
        await $('#pop.receipt-done').waitFor();
        assert.equal(await balance(), start + 333);
        await dclick('orders');
        await click('.transaction');
        await dclick('askRefund');
        await dclick('refund');
        await waitUser(() => app.user.orders[0].status === 4);
        assert.equal(await balance(), start);

        await act('wallet');
        await act('buyTab', 1);
        await act('choosePlan', 0);
        await act('checkout');
        await dclick('pay');
        await $('#pop.receipt-done').waitFor();
        await dclick('close');
        assert.equal(await balance(), start + 4000);
        // 续费只预约下一期，未开始的订单退款不应扣回当前点数。
        await act('choosePlan', 0);
        await act('checkout');
        await dclick('pay');
        await $('#pop.receipt-done').waitFor();
        assert.match(await $('#pop').innerText(), /生效/);
        assert.equal(await balance(), start + 4000);
        await dclick('orders');
        await click('.transaction');
        await dclick('askRefund');
        await dclick('refund');
        await waitUser(() => app.user.orders[0].status === 4);
        assert.equal(await balance(), start + 4000);
        await act('wallet');
        await act('buyTab', 1);
        await act('choosePlan', 1);
        await act('checkout');

        await dclick('pay');
        await $('#pop.receipt-done').waitFor();
        await dclick('orders');
        assert.equal(await balance(), start + 10000);
        await click('.transaction');
        await dclick('askRefund');
        await dclick('refund');
        await waitUser(() => app.user.member === 0);
        await page.locator('.transaction').nth(2).click();
        await dclick('askRefund');
        await dclick('refund');
        await waitUser(() => app.user.member === -1);
        assert.equal(await balance(), start);

        await click('.shortcuts [data-act="profile"]');
        await act('edit');
        await $('#nick').fill('V2联调·<b>昵称</b>');
        await $('#city').fill('杭州·西湖');
        await $('#bio').fill('下午四点的光');
        await $('#birthday').fill('2000-01-01');
        await $('#gender').selectOption('女');
        await dclick('save');
        await waitUser(() => app.user.city === '杭州·西湖');
        await act('cover');
        await dclick('useCover', 'alpine');
        await waitUser(() => app.user.cover === 'alpine');
        await page.reload();
        await waitUser(() => window.app?.user.cover === 'alpine');

        await act('cover');
        await dclick('useCover', 'spring/alpine-dawn');
        await waitUser(() => app.user.cover === 'spring/alpine-dawn');
        await act('edit');
        await $('#nick').fill('林间有风');
        await $('#city').fill('杭州');
        await $('#bio').fill('喜欢散步、旧相机，和下午四点的光。');
        await $('#birthday').fill('');
        await $('#gender').selectOption({ index: 0 });
        await dclick('save');
        await waitUser(() => app.user.nick === '林间有风');
      }
    );

    await scenario(
      browser,
      '资产筛选、项目管理、批量操作、回收和 ZIP',
      async ({ page, wait, go, act, byFrame, waitUser, initial }) => {
        await initial('assets');
        const f = byFrame('assets'),
          s = (selector) => f.locator(selector).first(),
          press = (selector) => s(selector).click();
        const count = await f.locator('#wall .asset').count();
        await press('#filterTypes button[data-type="3"]');
        assert.ok((await f.locator('#wall .asset').count()) >= 4);
        await press('#chooseDate');
        // 项目示例图的拍摄月不随测试机日期改变。
        const [year, month] = (await s('.monthName b').textContent()).match(/\d+/g).map(Number);
        const distance = 12 * (year - 2026) + month - 12;
        for (let i = 0; i < distance; i++) await press('#earlier');
        await press('[data-date="2026-12-16"]');
        await press('[data-date="2026-12-19"]');
        await press('#useDates');
        assert.equal(await f.locator('#wall .asset').count(), 2);
        await press('#layoutChoices [data-style="rows"]');
        await s('#lookup').fill('窗边');
        await press('#resetFilters');
        assert.equal(await s('#lookup').inputValue(), '窗边');
        await press('.topup');
        await act('exitWallet');
        assert.equal(await s('#lookup').inputValue(), '窗边');
        await press('#clearLookup');
        await go('projects');
        await press('#newFolder');
        await s('#name').fill('V2临时项目');
        await press('form .primary');
        await waitUser(() => app.projects.some((p) => p.name === 'V2临时项目'));

        await go('assets');
        const a = s('.asset:has-text("一小枝春天")'),
          b = s('.asset:has-text("山脊上的第一束光")');
        const pick = async () => {
          await press('#pickMany');
          await a.locator('.surface').click();
          await b.locator('.surface').click();
        };
        const orig = await page.evaluate(() => app.user.favorites.size);
        await pick();
        const zip = page.waitForEvent('download');
        await press('[data-do="save"]');
        const got = await zip;
        assert.ok(fs.statSync(await got.path()).size > 1000);

        await press('[data-do="like"]');
        await page.waitForFunction((x) => app.user.favorites.size === x + 2, orig);
        await pick();
        await press('[data-do="like"]');
        await page.waitForFunction((x) => app.user.favorites.size === x, orig);
        await pick();
        await press('[data-do="folder"]');
        await f.locator('.chooseList button').filter({ hasText: 'V2临时项目' }).click();
        await waitUser(() => app.library.filter((r) => r.extra.length > 0).length === 2);
        await go('projects');
        await f.locator('.dirName').filter({ hasText: 'V2临时项目' }).click();
        assert.equal(await f.locator('#wall .asset').count(), 2);
        await press('#pickMany');
        await press('#selectAll');
        await press('[data-do="detach"]');
        await waitUser(() => app.library.filter((r) => r.extra.length > 0).length === 0);

        await press('#toProjects');
        const card = f.locator('.dir:has-text("V2临时项目")');
        await card.locator('[data-pmenu]').click();
        await f.locator('.lineChoice').filter({ hasText: '重命名' }).click();
        await s('#name').fill('V2项目改名');
        await press('form .primary');
        await waitUser(() => app.projects.some((p) => p.name === 'V2项目改名'));
        const renamed = f.locator('.dir:has-text("V2项目改名")');
        await renamed.locator('[data-pmenu]').click();
        await f.locator('.lineChoice').filter({ hasText: '移入回收站' }).click();
        await press('#confirm');
        await waitUser(() => app.archivedProjects.length === 1);
        await press('button[data-area="bin"]');
        await renamed.locator('.mosaic').click();
        await f.locator('.chooseList button').filter({ hasText: '彻底删除项目' }).click();
        await press('#confirm');
        await waitUser(() => app.archivedProjects.length === 0);
        await press('.sections [data-area="all"]');
        await a.locator('.surface').click();
        await wait(350);
        await press('#changeTag');
        await f.locator('.chooseList button').filter({ hasText: '建筑空间' }).click();
        await waitUser(() => app.library.find((a) => a.title === '一小枝春天').category === '建筑空间');
        await press('#changeTag');
        await f.locator('.chooseList button').filter({ hasText: '花卉植物' }).click();
        await waitUser(() => app.library.find((a) => a.title === '一小枝春天').category === '花卉植物');
        await press('#deleteOne');
        await press('#confirm');
        await wait(440);
        assert.equal(await f.locator('#wall .asset').count(), count - 1);
        await press('.sections [data-area="bin"]');
        await a.locator('.heart').click();
        await waitUser(() => app.trash.length === 2);
      }
    );

    await scenario(
      browser,
      '签到、活动投稿、领取和幂等',
      async ({ page, wait, byFrame, waitUser, initial, balance }) => {
        await initial('events');
        const f = byFrame('events'),
          $$ = (s) => f.locator(s).first(),
          evclick = (s) => $$(s).click();
        const start = await balance();
        await evclick('#signNow');
        await waitUser(() => app.user.ledger[0].type === 7);
        assert.equal(await balance(), start + 5);
        await page.evaluate(() => app.api('/user/sign', 'POST'));
        await page.evaluate(() => app.wallet());
        assert.equal(await balance(), start + 5);

        await evclick('[data-id="25998"] .cover');
        await evclick('#doEvent');
        await f.getByText('选择作品', { exact: true }).click();
        await evclick('#choices button');
        await evclick('#select');
        await evclick('#doEvent');
        await f.locator('#story').getByText('领取奖励', { exact: true }).click();
        await f.waitForFunction(
          () => document.querySelector('#doEvent')?.textContent === '奖励记录',
          undefined,
          { timeout: 12000 }
        );
        await wait(300);

        assert.equal(await balance(), start + 35);
        await page.evaluate(() => app.api('/credits/activities/25998/claims', 'POST'));
        await page.evaluate(() => app.wallet());
        assert.equal(await balance(), start + 35);
        await evclick('#dismiss');
        await wait(270);
        await evclick('[data-id="26000"] .cover');
        await evclick('#doEvent');
        await f.getByText('选择作品', { exact: true }).click();
        await evclick('#choices button');
        await evclick('#select');
        await evclick('#doEvent');
        await f.waitForFunction(() => document.querySelector('#doEvent')?.textContent === '审核中');
        await evclick('#dismiss');
        await wait(260);
        await evclick('[data-id="25994"] .smallAction');
        await evclick('#doEvent');
        await f.getByText('领取奖励', { exact: true }).click();
        await waitUser(() => app.user.balance === 1335);
        await wait(400);
        await evclick('#doEvent');

        await evclick('#hideSheet');
        await evclick('#dismiss');
        await wait(280);
        await evclick('#joined');
      }
    );

    await scenario(
      browser,
      '秒杀、重复领取以及管理端驳回和复审',
      async ({ page, byFrame, initial, balance }) => {
        const ticket = await admin('auth/console/tickets', 'POST', {
          account: 'admin',
          password: 'zx_V2_IT_isolated',
        });
        const adminToken = await admin('auth/console/session', 'POST', { ticket });
        const submissionPath = 'admin/submissions/26000/20001';
        await initial('events');
        const f = byFrame('events'),
          pick = (s) => f.locator(s).first().click();
        await f.locator('.event').first().waitFor();
        const start = await balance();

        await pick('#rules');
        await pick('#ruleRush');
        await page.waitForFunction((before) => window.app.user.balance === before + 88, start);
        await pick('#guideClose');

        const repeat = await page.evaluate(
          async () =>
            await Promise.all(
              Array.from({ length: 8 }, () => app.api('/credits/activities/26102/claims', 'POST'))
            )
        );
        assert.equal(new Set(repeat.map((x) => x.claimId)).size, 1);

        await pick('[data-id="26000"] .cover');
        await f.waitForFunction(() => document.querySelector('#doEvent')?.textContent === '审核中');
        await admin(submissionPath + '/image?version=1', 'GET', null, adminToken);
        await admin(
          submissionPath + '/review',
          'PUT',
          { version: 1, approved: false, reason: '请换一张窗边人像' },
          adminToken
        );
        await f.evaluate(() => window.activate());
        await f.locator('#story').getByText('重新投稿', { exact: true }).click();
        await f.locator('#choices button').filter({ hasText: '窗边' }).first().click();
        await pick('#select');
        await pick('#doEvent');
        await f.waitForFunction(() => document.querySelector('#doEvent')?.textContent === '审核中');
        await admin(submissionPath + '/image?version=2', 'GET', null, adminToken);
        await admin(submissionPath + '/review', 'PUT', { version: 2, approved: true }, adminToken);
        await f.evaluate(() => window.activate());
        await f.locator('#story').getByText('领取奖励', { exact: true }).click();
        await page.waitForFunction((before) => window.app.user.balance === before + 138, start);

        await admin('auth/console/session', 'DELETE', null, adminToken);
      }
    );

    await scenario(
      browser,
      '生图、下载、重新生成、补图及同款',
      async ({ page, wait, go, click, byFrame, dclick, waitUser, initial, balance }) => {
        await initial('studio');
        const f = byFrame('studio'),
          s = (selector) => f.locator(selector).first(),
          press = (selector) => s(selector).click();
        const before = await balance();
        const subscription = page.waitForResponse(r => r.url().endsWith('/events'));
        const listPreview = page.waitForResponse(r => r.url().endsWith('/image?thumb=true'), { timeout: 30000 });
        await press('#generate');
        await s('#previews.waiting').waitFor();
        const stream = await subscription;
        assert.match(stream.headers()['content-type'], /text\/event-stream/);
        // 同一账号的第二个订阅独立核对原始数据，浏览器会在收到终态后主动关闭自己的流。
        const authorization = await page.evaluate(() => sessionStorage.getItem('ai-creation-credits.v2.token'));
        const events = await page.request.get(stream.url(), { headers: { authorization } });
        const data = (await events.text()).split(/\r?\n/).filter(line => line.startsWith('data:'))
          .map(line => JSON.parse(line.slice(5)).data);
        const saved = data.filter(row => row.assetId);
        assert.equal(saved.length, 2);
        assert.equal(new Set(saved.map(row => row.assetId)).size, 2);
        assert.ok(saved.every(row => row.imageUrl === '/api/assets/' + row.assetId + '/image'));
        assert.ok(data.every(row => row.userId === undefined && row.providerTaskId === undefined));
        assert.equal(data.at(-1).stage, 'settled');
        assert.equal(data.at(-1).percent, 100);
        assert.deepEqual(data.filter(row => row.stage === 'receiving').map(row => row.percent), [0, 50, 99]);
        await f.waitForFunction(() => Number(document.querySelector('.meter')?.getAttribute('aria-valuenow')) > 22);
        const percentages = (await f.locator('#previews .meter span').allTextContents()).map(v => parseInt(v));
        assert.ok(percentages[0] > percentages[1] && percentages[1] > 0);
        await f.waitForFunction(() => document.querySelectorAll('#previews .tile:not(.drawing)').length === 1);
        assert.equal(await f.locator('#previews .tile.drawing').count(), 1);
        await press('#previews .openPic');
        await s('#fullscreen[open]').waitFor();
        assert.ok(await s('#fullPic').evaluate(el => el.naturalWidth > 0 && el.src.startsWith('blob:')));
        await press('#closeFull');
        await f.waitForFunction(
          () => !document.querySelector('#previews').classList.contains('waiting'),
          undefined,
          { timeout: 24000 }
        );
        await wait(350);

        assert.equal(await balance(), before - 76);
        const listResponse = await listPreview;
        assert.equal(listResponse.headers()['content-type'], 'image/jpeg');
        assert.ok(saved.some(row => listResponse.url().endsWith(row.imageUrl + '?thumb=true')));
        const dimensions = await page.evaluate(async path => {
          const blob = await (await fetch(await app.image(path))).blob();
          const bitmap = await createImageBitmap(blob);
          return Math.max(bitmap.width, bitmap.height);
        }, saved[0].imageUrl + '?thumb=true');
        assert.ok(dimensions > 0 && dimensions <= 560);
        const denied = await page.request.get(listResponse.url());
        assert.equal(denied.status(), 401);
        assert.equal(await f.locator('#previews .tile').count(), 2);
        await press('#get');
        const dl = page.waitForEvent('download');
        await f.locator('.lineChoice').first().click();
        const got = await dl;
        assert.ok(fs.statSync(await got.path()).size > 1000);

        // 模拟 SSE 连接提前中断，后续通过查询接口拿到结果，不能重复生成或扣点。
        const closeStream = route => route.fulfill({
          status: 200, contentType: 'text/event-stream', body: ': disconnected\n\n'
        });
        await page.route('**/image-tasks/*/events', closeStream);
        const fallback = page.waitForResponse(r =>
          r.request().method() === 'GET' && /\/api\/image-tasks\/\d+$/.test(new URL(r.url()).pathname)
        );
        // 让第一张成品等到另一张完全显现后才解码，验证加载时间不会消耗本地预览进度。
        await page.evaluate(() => {
          const decode = HTMLImageElement.prototype.decode;
          HTMLImageElement.prototype.decode = async function () {
            if (this.src.startsWith('blob:')) {
              HTMLImageElement.prototype.decode = decode;
              await new Promise(resolve => { window.startDecode = resolve; });
            }
            return decode.call(this);
          };
        });
        await press('#again');
        await fallback;
        await page.unroute('**/image-tasks/*/events', closeStream);
        await s('#previews.waiting').waitFor();
        const slowTile = s('#previews .tile.drawing');
        await s('#previews.waiting .tile:not(.drawing)').waitFor({ timeout: 20000 });
        assert.equal(await slowTile.locator('.veil p').textContent(), '图片加载中');
        assert.equal(await slowTile.locator('.meter').getAttribute('aria-valuenow'), null);
        await page.evaluate(() => {
          window.startDecode();
          delete window.startDecode;
        });
        await slowTile.locator('.meter[aria-valuenow="0"]').waitFor();
        const preview = () => slowTile.locator('img').evaluate(img => ({
          src: img.src,
          blur: parseFloat(getComputedStyle(img).filter.slice(5)),
        }));
        const firstFrame = await preview();
        assert.match(firstFrame.src, /^blob:/);
        assert.equal(firstFrame.blur, 38);
        await f.waitForFunction(() => Number(document.querySelector('.meter')?.getAttribute('aria-valuenow')) >= 82);
        const laterFrame = await preview();
        assert.equal(laterFrame.src, firstFrame.src);
        assert.ok(laterFrame.blur > 0 && laterFrame.blur < 10);
        await f.waitForFunction(
          () => !document.querySelector('#previews').classList.contains('waiting'),
          undefined,
          { timeout: 24000 }
        );
        await wait(250);
        assert.equal(await balance(), before - 152);
        await go('history');
        await click('.story-grid [data-act="retry"]');
        await dclick('retryNow');
        await waitUser(() => app.user.jobs.some((t) => t.state === 'busy'));
        await page.waitForFunction(() => !app.user.jobs.some((t) => t.state === 'busy'), undefined, {
          timeout: 25000,
        });
        await wait(300);

        await dclick('close');
        await go('profile');
        await page.evaluate(() => app.openWork('c22001'));
        const home = byFrame('home');
        await home.locator('#create').click();
        await s('#previews.waiting').waitFor({ timeout: 9050 });
        await f.waitForFunction(
          () => !document.querySelector('#previews').classList.contains('waiting'),
          undefined,
          { timeout: 24000 }
        );
        await wait(450);

        assert.equal(await balance(), before - 152 - 38 - 43);
      }
    );

    await scenario(browser, '上传参考图及按次结算', async ({ page, wait, byFrame, initial, balance }) => {
      await initial('studio');
      const f = byFrame('studio'),
        find = (s) => f.locator(s).first(),
        press = (s) => find(s).click();
      await find('#words').fill('V2附件测试，夜景的车流');
      await press('#settings');
      await press('[data-field=count][data-idx="0"]');
      await press('#done');
      await find('#file').setInputFiles(path.resolve(W, 'imgs/spring/alpine-dawn.webp'));
      await wait(180);

      const start = await balance();
      const upload = page.waitForResponse(
        (r) => r.url().endsWith('/api/image-files') && r.request().method() === 'POST'
      );
      await press('#generate');
      await wait(680);
      const response = await (await upload).json();
      assert.ok(response.success, response.errorMsg);
      const bytes = await page.evaluate(async (path) => {
        const url = await app.image(path);
        return (await (await fetch(url)).blob()).size;
      }, response.data.imageUrl);
      assert.equal(bytes, fs.statSync(path.resolve(W, 'imgs/spring/alpine-dawn.webp')).size);

      await page.waitForFunction((before) => app.user.balance < before && app.user.frozen === 0, start, {
        timeout: 21000,
      });
      assert.equal(await balance(), start - 35);
    });

    await scenario(browser, '失败和部分生成的点数退回', async ({ page, wait, byFrame, initial, balance }) => {
      await initial('studio');
      const f = byFrame('studio');
      const before = await balance();
      for (const [text, status, cost] of [
        ['V2失败校验', 'failed', 0],
        ['V2部分校验', 'partial', 30],
      ]) {
        await f.locator('main:not([inert]) #words').fill(text);
        await f.locator('main:not([inert]) #generate').click();
        await page.waitForFunction(
          ([text, status]) =>
            app.user.jobs.some((t) => t.prompt === text && t.state === status) && app.user.frozen === 0,
          [text, status],
          { timeout: 25000 }
        );
        assert.equal(await balance(), before - cost);
        await wait(300);
      }
    });

    await scenario(
      browser,
      '停止排队中的任务、重复停止只退一次',
      async ({ page, initial, waitUser, byFrame, balance }) => {
        await initial('studio');
        const before = await balance();
        const f = byFrame('studio');
        const prompt = 'V2排队撤销校验';
        await f.locator('#words').fill(prompt);
        await f.locator('#generate').click();
        await f.getByText('停止生成', { exact: true }).first().waitFor();
        const snapshot = await page.evaluate(
          (text) => ({
            frozen: app.user.frozen,
            task: app.user.jobs.find((row) => row.prompt === text),
          }),
          prompt
        );
        assert.equal(snapshot.task.status, 0);
        assert.equal(snapshot.frozen, 60);
        assert.equal(await balance(), before - 60);
        await f.locator('main:not([inert]) #generate').click();
        await waitUser(() => app.user.jobs.some((t) => t.stopped) && app.user.frozen === 0);
        await page.evaluate(async (id) => {
          await app.api('/image-tasks/' + id + '/cancel', 'POST');
          await app.wallet();
        }, snapshot.task.latest);
        assert.equal(await balance(), before);
      }
    );
    console.log([...routes].sort().join('\n'));
    console.log('已访问的接口数', routes.size);
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
