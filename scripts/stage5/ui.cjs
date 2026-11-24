const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { chromium } = require(process.env.STAGE5_PLAYWRIGHT || "playwright-core");
const baseURL = process.argv[2] || "http://127.0.0.1:18080";
const browserPath = process.env.STAGE5_CHROME ||
  "C:/Program Files/Google/Chrome/Application/chrome.exe";
const output = process.env.STAGE5_OUTPUT || ".verify/stage5/ui";
const routes = ["/resident/meals", "/resident/pets", "/resident/repairs",
  "/resident/bills", "/resident/calendar", "/resident/plans"];

async function login(browser, options) {
  const session = await browser.newContext({ baseURL, ...options });
  const page = await session.newPage();
  await page.goto("/login");
  const legacyIdentity = page.getByRole("button", { name: "选择身份：请选择身份" });
  if (await legacyIdentity.count()) {
    await legacyIdentity.click();
    await page.getByRole("option", { name: "居民／家属", exact: true }).click();
  }
  await page.getByLabel("账号", { exact: true }).fill("resident");
  await page.getByLabel("密码", { exact: true }).fill("DemoPortal!2026");
  await page.getByRole("button", { name: "登录", exact: true }).click();
  await page.waitForURL("**/resident");
  return page;
}

async function open(page, route) {
  const reply = await page.goto(route);
  assert.equal(reply.status(), 200, route);
  const size = await page.evaluate(() => ({
    inner: window.innerWidth, content: document.documentElement.scrollWidth
  }));
  assert.ok(size.content <= size.inner, route + " overflow: " + JSON.stringify(size));
}

async function keyboardTo(page, locator) {
  for (let step = 0; step < 45; step++) {
    if (await locator.evaluate(el => el === document.activeElement)) return;
    await page.keyboard.press("Tab");
  }
  assert.fail("Keyboard could not reach " + await locator.innerText());
}

async function checkButton(page, selector, backgroundOnly = false) {
  const button = page.locator(selector).first();
  await button.hover();
  await page.waitForFunction(sel => {
    const el = document.querySelector(sel);
    return getComputedStyle(el, "::before").opacity === "1";
  }, selector);
  const box = await button.boundingBox();
  await page.mouse.down();
  await page.waitForFunction(({selector, backgroundOnly}) =>
    getComputedStyle(document.querySelector(selector), backgroundOnly ? "::before" : null)
      .transform.startsWith(backgroundOnly ? "matrix(0.94," : "matrix(0.95,"), {selector, backgroundOnly});
  await page.mouse.move(box.x - 4, box.y + box.height + 4);
  await page.mouse.up();
  await page.waitForFunction(sel => {
    const transform = getComputedStyle(document.querySelector(sel)).transform;
    return transform === "none" || transform.startsWith("matrix(1,");
  }, selector);
}

async function run() {
  const endpoint = new URL(baseURL);
  assert.ok(endpoint.hostname === "127.0.0.1" && ["8080", "18080", "18081"].includes(endpoint.port));
  fs.mkdirSync(output, { recursive: true });
  const browser = await chromium.launch({ executablePath: browserPath, headless: true });
  try {
    const desktop = await login(browser, { viewport: {width: 1440, height: 900} });
    for (const route of routes) {
      await desktop.locator(`nav[aria-label="居民导航"] a[href="${route}"]`).click();
      await desktop.waitForURL("**" + route);
      assert.equal(await desktop.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
      assert.equal(await desktop.locator('nav[aria-label="居民导航"] a[aria-current="page"]')
        .getAttribute("href"), route);
    }
    await open(desktop, "/resident");
    assert.equal(await desktop.locator('nav[aria-label="居民导航"] a[href="/resident/households"]').count(), 0);
    await desktop.locator('header a[href="/resident/profile"]').click();
    await desktop.getByRole("link", {name: "家庭档案与授权", exact: true}).click();
    await desktop.waitForURL("**/resident/households");

    const pages = [
      ["/resident/square", "样例话题"],
      ["/resident/square/topics/book-swap", "周六旧书交换"],
      ["/resident/square/topics/garden-walk", "小花园步道观察"],
      ["/resident/square/topics/repair-tools", "共享工具角"],
      ["/resident/square/topics/autumn-table", "植物换盆交流"],
      ["/resident/square/mine", "我的社区"],
      ["/resident/square/events", "全部活动"],
      ["/resident/square/wishlist", "提交建议"]
    ];
    for (const [route, text] of pages) {
      await open(desktop, route);
      assert.match(await desktop.locator("main").innerText(), new RegExp(text));
    }
    await open(desktop, "/resident/square/topics/book-swap");
    assert.match(new URL(desktop.url()).pathname, /\/topics\/post-\d+$/);
    const like = desktop.locator("#original [data-square-like] button[aria-pressed]");
    assert.equal(await like.count(), 1);
    assert.match((await like.innerText()).trim(), /^\d+$/);
    assert.match(await like.getAttribute("aria-label"), /点赞，总赞数 \d+/);
    assert.equal(await desktop.locator("[data-square-reply]").count() > 0, true);
    assert.equal(await desktop.locator('[data-reply-sort] [aria-current="page"]').innerText(), "最新");
    assert.equal(await desktop.locator('form[action$="/best"]').count(), 0);
    await open(desktop, "/resident/square/mine");
    const subtabOrigin = await desktop.evaluate(() => performance.timeOrigin);
    await desktop.locator("[data-square-subtabs]").getByRole("link", {name: "收到的回复"}).click();
    await desktop.waitForURL("**/mine?tab=replies");
    assert.equal(await desktop.evaluate(() => performance.timeOrigin), subtabOrigin);
    assert.equal(await desktop.locator("[data-square-subtabs] [aria-current=page]").innerText(), "收到的回复");
    await open(desktop, "/resident/square");
    assert.equal(await desktop.locator('input[type="search"][name="tag"]').count(), 1);
    const bounds = await desktop.evaluate(() => {
      const nav = document.querySelector("details.resident-menu").getBoundingClientRect();
      const main = document.querySelector("main").getBoundingClientRect();
      const right = [...document.querySelectorAll("aside")].map(el => el.getBoundingClientRect())
        .find(box => box.left >= main.right && box.width > 0);
      return {nav: nav.width, main: main.width, right: right?.width, rightOfMain: (right?.left || 0) > main.left};
    });
    assert.ok(bounds.nav > 0 && bounds.main > bounds.nav && bounds.right > 0 && bounds.rightOfMain);
    await desktop.screenshot({path: path.join(output, "desktop-square.png")});
    const service = desktop.locator('nav[aria-label="居民导航"] a[href="/resident/meals"]');
    await checkButton(desktop, 'nav[aria-label="居民导航"] a[href="/resident/meals"]', true);
    const documentStart = await desktop.evaluate(() => performance.timeOrigin);
    await desktop.getByRole("link", {name: "热门", exact: true}).click();
    await desktop.waitForURL(url => url.searchParams.get("sort") === "popular");
    assert.equal(await desktop.evaluate(() => performance.timeOrigin), documentStart);
    assert.equal(await desktop.locator('[data-square-slider] [aria-current="page"]').innerText(), "热门");
    await checkButton(desktop, "form[data-square-filter] button[type=submit]");
    await open(desktop, "/resident/square/topics/book-swap");
    const desktopReturn = desktop.locator("main a.back-link").first();
    assert.equal(await desktopReturn.evaluate(el => getComputedStyle(el).textDecorationLine), "none");
    await checkButton(desktop, "main a.back-link");
    await open(desktop, "/resident/square");
    await keyboardTo(desktop, service);
    assert.ok(await service.evaluate(el => el.matches(":focus-visible")));
    await desktop.keyboard.press("Enter");
    await desktop.waitForURL("**/resident/meals");

    const mobile = await login(browser, {viewport: {width: 390, height: 840}, reducedMotion: "reduce"});
    assert.equal(await mobile.evaluate(() => matchMedia("(prefers-reduced-motion: reduce)").matches), true);
    await open(mobile, "/resident/square/topics/book-swap");
    const summary = mobile.locator(".resident-menu summary");
    if ((await mobile.locator(".resident-menu").getAttribute("open")) === null) await summary.click();
    assert.equal(await mobile.locator(".resident-menu nav").isVisible(), true);
    const returnLink = mobile.locator("main a.back-link").first();
    assert.equal(await returnLink.evaluate(el => getComputedStyle(el).textDecorationLine), "none");
    await returnLink.hover();
    assert.equal(await returnLink.evaluate(el => getComputedStyle(el, "::before").transform), "none");
    for (const route of ["/resident/profile", ...routes, "/resident/square"]) {
      await open(mobile, route);
    }
    await mobile.screenshot({path: path.join(output, "narrow-square.png")});
    await open(mobile, "/resident/calendar?month=2024-02");
    const emptyMonth = await mobile.locator(".calendar-grid").evaluate(grid => ({
      columns: getComputedStyle(grid).gridTemplateColumns.split(" ").length,
      days: [...grid.querySelectorAll(".calendar-day[id]")].filter(day => day.getClientRects().length).length
    }));
    assert.deepEqual(emptyMonth, {columns: 7, days: 29});
    const result = { browser: browser.version(), url: baseURL, viewport: [1440, 390],
      reducedMotion: "Chrome context simulation", sections: routes, squareRoutes: pages.map(row => row[0]),
      keyboard: "Tab to service link, focus-visible, Enter navigation",
      hoverAndPress: "Chrome computed CSS for primary button, return and left navigation", bounds };
    fs.writeFileSync(path.join(output, "result.json"), JSON.stringify(result, null, 2) + "\n");
    console.log("PASS real Chromium pages and keyboard, simulated reduced motion", JSON.stringify(result));
  } finally {
    await browser.close();
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
