// 用当前的示例账户和桌面确认稿做只读对照。唯一允许的写请求是签发和注销体验会话。
const fs = require('node:fs');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { PNG } = require('pngjs');
const reference = pathToFileURL(path.resolve(__dirname, '../../迭代版本/V2.0/桌面端交互稿.html')).href;
const website = 'http://127.0.0.1:8080/';
const screens = [
  'home',
  'wallet',
  'profile',
  'history',
  'assets',
  'faves',
  'projects',
  'studio',
  'events',
  'login',
];
const sizes = [
  [1024, 768],
  [1280, 720],
  [1366, 768],
  [1440, 900],
  [1540, 962],
  [1710, 1060],
  [1920, 1080],
];
const variable = new Set([
  'profile',
  'editProfile',
  'history',
  'historywork',
  'calendar',
  'events',
  'regular',
  'expired',
  'rules',
]);
const folder = process.argv[2];
const failures = [];

async function ready(page) {
  await Promise.all(
    page.frames().map((f) =>
      f.evaluate(async () => {
        await document.fonts.ready;
        await Promise.all(
          [...document.images]
            .filter((i) => i.getAttribute('src') && !i.complete)
            .map((i) => i.decode().catch(() => {}))
        );
        await Promise.all(
          document
            .getAnimations()
            .filter((a) => a.effect?.getTiming().iterations !== Infinity)
            .map((a) => a.finished.catch(() => {}))
        );
      })
    )
  );
  await page.waitForTimeout(50);
}
async function navigate(page, key) {
  await page.evaluate((k) => (location.hash = k), key);
  if (page.url().startsWith(website)) await page.waitForFunction((k) => window.app?.route.view === k, key);
  await page.waitForTimeout(250);
  await ready(page);
}
async function frame(page) {
  const handle = await page.locator('iframe:visible').first().elementHandle();
  return handle.contentFrame();
}
async function collect(page, url) {
  const images = new Map();
  async function shot(key) {
    await page.mouse.move(715, 1);
    await ready(page);
    images.set(key, await page.screenshot({ animations: 'disabled' }));
  }
  const act = (name, v) =>
    page
      .locator('[data-act="' + name + '"]' + (v == null ? '' : '[data-v="' + v + '"]'))
      .first()
      .click();
  const escape = async () => {
    await page.keyboard.press('Escape');
    await page.waitForTimeout(120);
  };
  await page.goto(url + '#home');
  if (url === website) {
    await page.waitForFunction(() => window.app?.route.view === 'home');
    const snapshot = await page.evaluate(() => [
      app.user.id,
      app.library.length,
      app.trash.length,
      app.projects.length,
      app.user.favorites.size,
      app.user.jobs.length,
      app.user.orders.length,
      app.user.balance,
    ]);
    assert.deepEqual(
      snapshot,
      ['20001', 26, 2, 5, 8, 11, 3, 1280],
      '需要未修改的 V2 示例数据。此检查不会重置数据。'
    );
  }
  await page.waitForTimeout(500);
  for (const key of screens) {
    await navigate(page, key);
    await shot(key);
    if (key === 'home') {
      const home = await frame(page);
      await home.locator('main article, main .feed-empty').first().waitFor();
      if (await home.locator('main article').count()) {
        await home.locator('main article').first().click();
        await home.locator('#work[open]').waitFor();
        await shot('detail');
        await home.locator('.dismiss').click();
      }
    }
  }
  await escape();
  await navigate(page, 'wallet');
  await act('buyTab', 1);
  await shot('premium');
  await act('compare');
  await shot('comparison');
  await escape();
  await navigate(page, 'profile');
  await act('edit');
  await shot('editProfile');
  await escape();
  if (url === website) await navigate(page, 'account');
  for (const [i, name] of ['benefit', 'orders', 'security'].entries()) {
    await act('profileTab', i + 1);
    await shot(name);
  }
  await navigate(page, 'history');
  await page.locator('.story-grid .gallery-pair').first().click();
  await shot('historywork');
  await escape();
  await navigate(page, 'assets');
  const assets = await frame(page);
  await assets.locator('#filterTypes button[data-type="3"]').click();
  await shot('filtered');
  await assets.locator('#chooseDate').click();
  await shot('calendar');
  await escape();
  await assets.locator('#resetFilters').click();
  await assets.locator('#pickMany').click();
  await assets.locator('.asset .surface').first().click();
  await shot('multiple');
  await navigate(page, 'events');
  const events = await frame(page);
  await events.locator('button[data-filter="常规"]').click();
  await shot('regular');
  await events.locator('button[data-filter="已过期"]').click();
  await shot('expired');
  // 实际场次全部过期后，不再有当日秒杀规则弹窗。
  if (await events.locator('#rules').isVisible()) {
    await events.locator('#rules').click();
    await shot('rules');
    await escape();
  }
  await navigate(page, 'login');
  await act('authMode', 1);
  await shot('password');
  return images;
}
function compare(source, actual) {
  const report = [];
  for (const [name, image] of actual) {
    const a = PNG.sync.read(source.get(name)),
      b = PNG.sync.read(image);
    assert.equal(b.width, a.width);
    assert.equal(b.height, a.height);
    let different = 0,
      strong = 0;
    for (let i = 0; i < a.data.length; i += 4) {
      let delta = 0;
      for (let j = i; j < i + 3; j++) delta = Math.max(delta, Math.abs(a.data[j] - b.data[j]));
      if (delta > 0) different++;
      if (delta > 20) strong++;
    }
    report.push({ name, different, strong, dynamic: variable.has(name) });
    // 同一张 WebP 图片的解码与缩放存在轻微的通道舍入差异。
    if (!variable.has(name) && strong > a.width * a.height * 0.0001)
      failures.push(name + ' 与确认稿有 ' + strong + ' 个明显不同的像素');
    if (folder) fs.writeFileSync(path.join(folder, name + '.png'), image);
  }
  console.table(report);
  if (folder) fs.writeFileSync(path.join(folder, '对照结果.json'), JSON.stringify(report, null, 2) + '\n');
}
async function desktop(page) {
  for (const [width, height] of sizes) {
    await page.setViewportSize({ width, height });
    await page.goto(website + '#home');
    for (const key of screens) {
      await navigate(page, key);
      const target = (await page.locator('iframe:visible').count()) ? await frame(page) : page;
      const problems = await target.evaluate(() => {
        const issues = [];
        if (document.documentElement.scrollWidth > innerWidth) issues.push('横向滚动');
        if (
          [...document.images].some(
            (i) => i.getAttribute('src') && !i.naturalWidth && i.getBoundingClientRect().width
          )
        )
          issues.push('图片未加载');
        for (const el of document.querySelectorAll('button,input,.topup,.balance,h1,.topics span')) {
          const rect = el.getBoundingClientRect();
          if (rect.width && (rect.left < -1 || rect.right > innerWidth + 1))
            issues.push('控件超出页面 ' + (el.id || el.className || el.tagName));
        }
        const search = document
          .querySelector('header .find,header .search,header .vaultLookup')
          ?.getBoundingClientRect();
        const account = document.querySelector('header .credit')?.getBoundingClientRect();
        if (search?.width && account?.width && search.right > account.left) issues.push('搜索框遮住点数');
        return issues;
      });
      if (problems.length) failures.push([key, width, height, ...problems].join(' '));
    }
    console.log('检查完成', width + ' × ' + height, screens.length + ' 个页面');
  }
}
async function run() {
  if (folder) fs.mkdirSync(folder, { recursive: true });
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  const open = async () => {
    const page = await browser.newPage({ viewport: { width: 1540, height: 962 }, deviceScaleFactor: 1 });
    page.setDefaultTimeout(9000);
    page.on('pageerror', (err) => failures.push(err.message));
    page.on('response', (res) => {
      if (res.status() >= 400) failures.push(res.status() + ' ' + new URL(res.url()).pathname);
    });
    return page;
  };
  const page = await open();
  try {
    await page.route('**/api/**', (route) => {
      const request = route.request();
      if (
        request.method() === 'GET' ||
        ['/api/user/experience', '/api/user/logout'].includes(new URL(request.url()).pathname)
      )
        return route.continue();
      failures.push('阻止了数据修改 ' + request.url());
      return route.abort();
    });
    const expected = await collect(await open(), reference);
    const actual = await collect(page, website);
    compare(expected, actual);
    await desktop(page);
    assert.deepEqual(failures, []);
  } finally {
    try {
      await page.evaluate(() => (window.app?.user.id ? app.api('/user/logout', 'POST') : undefined));
    } finally {
      await browser.close();
    }
  }
}
run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
