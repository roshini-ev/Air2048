import { chromium } from 'playwright-core';
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webRoot = path.resolve(__dirname, '..');
const distDir = path.join(webRoot, 'dist');
const CHROME_PATH = 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe';

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.wasm': 'application/wasm',
  '.task': 'application/octet-stream',
  '.svg': 'image/svg+xml',
  '.png': 'image/png'
};

function startStaticServer(mountPrefix = '/') {
  return new Promise((resolve) => {
    const server = http.createServer((req, res) => {
      const reqUrl = new URL(req.url, 'http://127.0.0.1');
      let pathname = reqUrl.pathname;
      if (mountPrefix !== '/') {
        if (!pathname.startsWith(mountPrefix)) {
          res.writeHead(404);
          res.end('Not found');
          return;
        }
        pathname = pathname.slice(mountPrefix.length - 1);
      }
      if (pathname === '/' || pathname === '') pathname = '/index.html';
      const filePath = path.join(distDir, pathname.replace(/^\/+/, ''));
      if (!filePath.startsWith(distDir) || !fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
        res.writeHead(404);
        res.end('Not found');
        return;
      }
      const ext = path.extname(filePath).toLowerCase();
      res.writeHead(200, { 'Content-Type': MIME[ext] || 'application/octet-stream' });
      fs.createReadStream(filePath).pipe(res);
    });
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      resolve({ server, url: `http://127.0.0.1:${addr.port}${mountPrefix}` });
    });
  });
}

async function runTests() {
  const targetUrl = process.env.E2E_TARGET_URL;
  let server = null;
  let url = targetUrl;
  if (!url) {
    const started = await startStaticServer(process.env.E2E_MOUNT_PREFIX || '/');
    server = started.server;
    url = started.url;
  }
  const gpuErrors = [];

  // Browser 1: Desktop + Mobile + Camera Denied
  const browser = await chromium.launch({
    executablePath: CHROME_PATH,
    headless: true,
    args: ['--no-sandbox']
  });

  try {
    // 1. Desktop test
    const desktopCtx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const page = await desktopCtx.newPage();
    const consoleErrors = [];
    const failedResponses = [];
    page.on('pageerror', (err) => consoleErrors.push(err.message));
    page.on('console', (msg) => {
      if (msg.type() === 'error') consoleErrors.push(msg.text());
    });
    page.on('response', (res) => {
      if (res.status() >= 400) failedResponses.push(`${res.status()} ${res.url()}`);
    });

    await page.goto(url, { waitUntil: 'networkidle' });
    assert.equal(await page.locator('.brand-title').textContent(), 'Air 2048');
    const initialTiles = await page.locator('#tile-layer .tile').count();
    assert.equal(initialTiles, 2, 'Initial board should have 2 tiles');

    const overflowDesktop = await page.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth
    );
    assert.equal(overflowDesktop, false, 'Desktop should have no horizontal overflow');

    // Keyboard moves + Undo + Restart
    for (const key of ['ArrowLeft', 'ArrowDown', 'ArrowRight', 'ArrowUp', 'ArrowLeft']) {
      await page.keyboard.press(key);
    }
    const tilesAfterKeys = await page.locator('#tile-layer .tile').count();
    assert.ok(tilesAfterKeys >= 2, 'Tiles should be rendered after keyboard moves');
    const undoDisabled = await page.locator('#undo-btn').isDisabled();
    assert.equal(undoDisabled, false, 'Undo button should enable after valid moves');

    await page.keyboard.press('z');
    await page.keyboard.press('r');
    assert.equal(await page.locator('#tile-layer .tile').count(), 2, 'Restart resets to 2 tiles');
    assert.equal(await page.locator('#score-value').textContent(), '0', 'Restart resets score to 0');

    // Mode switch to Pinch & Drag
    await page.locator('#mode-pinch-btn').click();
    assert.ok(
      await page.locator('#board-container').evaluate((n) => n.classList.contains('board-container-custom'))
    );
    await page.locator('#mode-swipe-btn').click();

    assert.deepEqual(failedResponses, []);
    assert.deepEqual(consoleErrors, []);
    await desktopCtx.close();

    // 2. Mobile Portrait (390x844) + Touch Swipe + Camera Denied fallback
    const mobileCtx = await browser.newContext({
      viewport: { width: 390, height: 844 },
      hasTouch: true,
      isMobile: true,
      permissions: [] // camera NOT granted
    });
    const mPage = await mobileCtx.newPage();
    await mPage.addInitScript(() => {
      if (navigator.mediaDevices) {
        navigator.mediaDevices.getUserMedia = async () => {
          const err = new Error('Permission denied');
          err.name = 'NotAllowedError';
          throw err;
        };
      }
    });
    await mPage.goto(url, { waitUntil: 'networkidle' });

    const overflowMobile = await mPage.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth
    );
    assert.equal(overflowMobile, false, 'Mobile portrait should have no horizontal overflow');

    // Touch swipe on board
    const box = await mPage.locator('#board-grid').boundingBox();
    assert.ok(box && box.width > 240, 'Board should fit comfortably on mobile');
    await mPage.mouse.move(box.x + box.width * 0.7, box.y + box.height * 0.5);
    await mPage.mouse.down();
    await mPage.mouse.move(box.x + box.width * 0.2, box.y + box.height * 0.5, { steps: 6 });
    await mPage.mouse.up();
    assert.equal(await mPage.evaluate(() => window.scrollY), 0, 'Swiping board must not scroll page');

    // Camera denied graceful fallback
    await mPage.locator('#camera-toggle-btn').click();
    await mPage.waitForFunction(
      () => document.getElementById('camera-badge')?.textContent === 'Denied',
      null,
      { timeout: 10000 }
    );
    // Game still responds after denied camera
    await mPage.keyboard.press('ArrowDown');
    await mPage.keyboard.press('ArrowRight');
    assert.equal(await mPage.locator('#undo-btn').isDisabled(), false, 'Game works with camera denied');

    // Mobile landscape check
    await mPage.setViewportSize({ width: 844, height: 390 });
    const overflowLandscape = await mPage.evaluate(
      () => document.documentElement.scrollWidth > window.innerWidth
    );
    assert.equal(overflowLandscape, false, 'Mobile landscape should have no horizontal overflow');
    await mobileCtx.close();

    // 3. Synthetic Camera + Real MediaPipe HandLandmarker asset loading test
    const camBrowser = await chromium.launch({
      executablePath: CHROME_PATH,
      headless: true,
      args: [
        '--no-sandbox',
        '--use-fake-ui-for-media-stream',
        '--use-fake-device-for-media-stream'
      ]
    });
    try {
      const camCtx = await camBrowser.newContext({ viewport: { width: 1024, height: 768 } });
      const cPage = await camCtx.newPage();
      const camFails = [];
      cPage.on('response', (res) => {
        if (res.status() >= 400) camFails.push(`${res.status()} ${res.url()}`);
      });
      await cPage.goto(url, { waitUntil: 'networkidle' });
      await cPage.locator('#camera-toggle-btn').click();
      await cPage.waitForFunction(
        () => {
          const t = document.getElementById('camera-badge')?.textContent;
          return t === 'Ready' || t === 'Unavailable';
        },
        null,
        { timeout: 60000 }
      );
      const badge = await cPage.locator('#camera-badge').textContent();
      console.log('Fake webcam + MediaPipe badge:', badge);
      assert.equal(badge, 'Ready', 'MediaPipe HandLandmarker + fake webcam should reach Ready');
      assert.deepEqual(camFails, []);

      // Stop camera cleanly
      await cPage.locator('#camera-toggle-btn').click();
      await cPage.waitForFunction(
        () => document.getElementById('camera-badge')?.textContent === 'Off',
        null,
        { timeout: 10000 }
      );
      await camCtx.close();
    } finally {
      await camBrowser.close();
    }

    console.log('ALL BROWSER E2E TESTS PASSED!');
  } finally {
    await browser.close();
    if (server) server.close();
  }
}

runTests().catch((err) => {
  console.error(err);
  process.exit(1);
});
