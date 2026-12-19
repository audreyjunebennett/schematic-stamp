import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import { filterStamps, type Stamp } from "../src/book/stampBook";

const web = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const built = ["public/catalog.json", "public/mc-assets/states.json", "public/mc-assets/atlas.png"].every((f) =>
  fs.existsSync(path.join(web, f)),
);
test.skip(!built, "No built library: run npm run stamp -- import, then npm run stamp -- build");

type Catalog = { stamps: { id: string; category: string; name: string }[] };
const catalog: Catalog = built ? JSON.parse(fs.readFileSync(path.join(web, "public/catalog.json"), "utf8")) : { stamps: [] };
const redstone = catalog.stamps.filter((s) => s.category === "redstone");
const andGate = redstone.find((s) => s.id === "redstone-and-gate") ?? redstone[0];

const count = async (page: Page) => Number((await page.locator("#hud-library-count").innerText()).replace(/\D/g, ""));

/** Fails the test on any page error or console error. */
function watchErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  page.on("console", (m) => {
    if (m.type() === "error" && !/WebSocket|favicon/.test(m.text())) errors.push(m.text());
  });
  return errors;
}

test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    if (!sessionStorage.getItem("e2e-cleared")) {
      localStorage.clear();
      sessionStorage.setItem("e2e-cleared", "1");
    }
  });
});

test("top level lists categories; push into one and back", async ({ page }) => {
  const errors = watchErrors(page);
  await page.goto("/");
  const redstoneRow = page.locator('.hud-cat[data-tab="redstone"]');
  await expect(redstoneRow).toBeVisible();
  await expect(page.locator("#hud-home")).toBeDisabled();
  await expect(page.locator("#hud-search")).toHaveAttribute("placeholder", "Search stamps or blocks");

  await redstoneRow.click();
  await expect(page.locator("#hud-home")).toBeEnabled();
  await expect(page.locator("#hud-library-title")).toHaveText(/Redstone/i);
  await expect(page.locator("#hud-search")).toHaveAttribute("placeholder", /Search Redstone/i);
  expect(await count(page)).toBe(redstone.length);
  await expect(page.locator("#hud-library-grid .hud-thumb").first()).toBeVisible();

  await page.locator("#hud-home").click();
  await expect(page.locator("#hud-home")).toBeDisabled();
  await redstoneRow.click();
  await page.locator("#world").click({ position: { x: 700, y: 450 } });
  await page.keyboard.press("Backspace");
  await expect(page.locator("#hud-home")).toBeDisabled();
  expect(errors).toEqual([]);
});

test("search covers everything at the top and only the open category inside it", async ({ page }) => {
  await page.goto("/");
  const term = "silver";
  const stamps = catalog.stamps as Stamp[];
  const everywhere = filterStamps(stamps, "", term, []).length;
  const inside = filterStamps(stamps, "redstone", term, []).length;
  expect(everywhere).toBeGreaterThan(inside);

  await page.locator("#hud-search").fill(term);
  await expect.poll(() => count(page)).toBe(everywhere);

  await page.locator("#hud-search").fill("");
  await page.locator('.hud-cat[data-tab="redstone"]').click();
  await page.locator("#hud-search").fill(term);
  await expect.poll(() => count(page)).toBe(inside);

  await page.locator("#hud-search").fill("zzzz-no-such-stamp");
  await expect.poll(() => count(page)).toBe(0);
});

test("a stamp opens from the address with its lists and layers", async ({ page }) => {
  const errors = watchErrors(page);
  await page.goto(`/#/redstone/${andGate.id}`);
  await expect(page.locator("#hud-materials")).toBeVisible();
  await expect(page.locator("#hud-materials-title")).toHaveText(andGate.name);
  await expect(page.locator("#hud-materials-list li").first()).toBeVisible();
  await expect(page.locator("#status:not([data-busy])")).toHaveText("", { timeout: 20_000 });
  await expect(page.locator("#hud-slices")).toBeVisible();
  await expect(page.locator("#hud-slice-list .hud-slice").first()).toBeVisible();
  expect(errors).toEqual([]);
});

test("builds multiply counts; ticks persist and clear", async ({ page }) => {
  await page.goto(`/#/redstone/${andGate.id}`);
  const firstCount = page.locator("#hud-materials-list li .count").first();
  await expect(firstCount).toBeVisible();
  const one = Number((await firstCount.innerText()).replace(/\D/g, ""));
  const tools = page.locator("#hud-list-tools");
  await expect(tools).toContainText("1 build");

  await tools.locator('[data-builds="1"]').click();
  await expect(tools).toContainText("2 builds");
  await expect(firstCount).toHaveText(new RegExp(`^${one * 2}`));

  const rows = await page.locator("#hud-materials-list li[data-item]").count();
  await page.locator("#hud-materials-list li").first().click();
  await expect(page.locator("#hud-materials-list li").first()).toHaveClass(/done/);
  await expect(tools).toContainText(`1 of ${rows} gathered`);

  await page.reload();
  await expect(page.locator("#hud-list-tools")).toContainText("2 builds");
  await expect(page.locator("#hud-materials-list li").first()).toHaveClass(/done/);

  await page.locator("#hud-list-tools [data-clear]").click();
  await expect(page.locator("#hud-list-tools")).toContainText(`0 of ${rows} gathered`);
  await page.locator('#hud-list-tools [data-builds="-1"]').click();
  await expect(page.locator("#hud-list-tools")).toContainText("1 build");
});

test("settings tab lists blocks to set by hand and ticks them", async ({ page }) => {
  const withSettings = redstone.find((s) => s.id === "redstone-brewer-chest") ?? andGate;
  await page.goto(`/#/redstone/${withSettings.id}`);
  await expect(page.locator("#status:not([data-busy])")).toHaveText("", { timeout: 20_000 });
  await page.locator('[data-list="settings"]').click();
  await expect(page.locator("#hud-settings-list")).toBeVisible();
  const rows = page.locator("#hud-settings-list li[data-setting]");
  await expect(rows.first()).toBeVisible();
  const n = await rows.count();
  await expect(page.locator('[data-list="settings"] .tab-count')).not.toHaveText("");
  await expect(page.locator("#hud-list-tools")).toContainText(`0 of ${n} set`);
  await rows.first().click();
  await expect(page.locator("#hud-list-tools")).toContainText(`1 of ${n} set`);
  await page.locator('[data-list="shopping"]').click();
  await expect(page.locator("#hud-materials-list")).toBeVisible();
  await expect(page.locator("#hud-settings-list")).toBeHidden();
});

test("the 3D view draws the selected stamp", async ({ page }) => {
  const other = redstone.find((s) => s.id === "redstone-brewer-chest") ?? redstone.find((s) => s.id !== andGate.id)!;
  const view = async (id: string) => {
    await page.goto(`/#/redstone/${id}`);
    await page.reload();
    await expect(page.locator("#hud-materials-title")).toHaveText(catalog.stamps.find((s) => s.id === id)!.name);
    await expect(page.locator("#status:not([data-busy])")).toHaveText("", { timeout: 20_000 });
    await page.waitForTimeout(500);
    return page.locator("#world canvas").first().screenshot();
  };
  const a = await view(andGate.id);
  const b = await view(other.id);
  const changed = await page.evaluate(
    async ([x, y]) => {
      const pixels = async (b64: string) => {
        const img = new Image();
        img.src = `data:image/png;base64,${b64}`;
        await img.decode();
        const c = document.createElement("canvas");
        c.width = img.width;
        c.height = img.height;
        const g = c.getContext("2d")!;
        g.drawImage(img, 0, 0);
        return g.getImageData(0, 0, c.width, c.height).data;
      };
      const [p, q] = [await pixels(x), await pixels(y)];
      let differ = 0;
      for (let i = 0; i < p.length; i += 4) if (Math.abs(p[i] - q[i]) + Math.abs(p[i + 1] - q[i + 1]) + Math.abs(p[i + 2] - q[i + 2]) > 30) differ++;
      return differ / (p.length / 4);
    },
    [a.toString("base64"), b.toString("base64")],
  );
  expect(changed).toBeGreaterThan(0.01);
});

test("hotkeys: / searches, 1 folds stamps, Backspace goes back", async ({ page }) => {
  await page.goto("/#/redstone");
  await expect(page.locator("#hud-home")).toBeEnabled();
  await page.locator("#world").click({ position: { x: 700, y: 450 } });
  await page.keyboard.press("/");
  await expect(page.locator("#hud-search")).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(page.locator("#hud-search")).not.toBeFocused();

  await page.keyboard.press("1");
  await expect(page.locator(".hud-library")).toHaveClass(/collapsed/);
  await page.keyboard.press("1");
  await expect(page.locator(".hud-library")).not.toHaveClass(/collapsed/);

  await page.keyboard.press("Backspace");
  await expect(page.locator("#hud-home")).toBeDisabled();
});

type Snapshot = { viewingId: string; volume: [number, number, number] | null; slices: { axis: string; count: number; hidden: number[] } };
const snapshot = (page: Page) =>
  page.evaluate(() => (window as unknown as { __stampDebug: { snapshot(): Snapshot } }).__stampDebug.snapshot());

async function openLoaded(page: Page, path: string): Promise<void> {
  await page.goto(path);
  await expect(page.locator("#status:not([data-busy])")).toHaveText("", { timeout: 20_000 });
  await expect(page.locator("#hud-slice-list .hud-slice").first()).toBeVisible();
}

test("layers: numbered squares per axis; click, drag a range, walk it back, All", async ({ page }) => {
  const errors = watchErrors(page);
  const tall = redstone.find((s) => s.id === "redstone-brewing-tower") ?? andGate;
  await openLoaded(page, `/#/redstone/${tall.id}`);
  const [width, height, length] = (await snapshot(page)).volume!;
  const squares = page.locator("#hud-slice-list .hud-slice");
  const square = (i: number) => page.locator(`#hud-slice-list .hud-slice[data-index="${i}"]`);

  await expect(squares).toHaveCount(height);
  await expect(square(0)).toHaveText("0");
  await expect(page.locator("#hud-slice-all")).toBeDisabled();

  await square(0).click();
  await expect(square(0)).toHaveClass(/hidden/);
  expect((await snapshot(page)).slices.hidden).toEqual([0]);
  await page.locator("#hud-slice-all").click();
  expect((await snapshot(page)).slices.hidden).toEqual([]);

  await page.locator('.hud-slice-axis-btn[data-axis="x"]').click();
  await expect(squares).toHaveCount(width);
  await page.locator('.hud-slice-axis-btn[data-axis="z"]').click();
  await expect(squares).toHaveCount(length);
  await page.locator("#world").click({ position: { x: 700, y: 450 } });
  await page.keyboard.press("v");
  expect((await snapshot(page)).slices.axis).toBe("y");

  // Drag from the first square to the last, then back to square 1: only 0 and 1 stay hidden.
  const last = height - 1;
  expect(last).toBeGreaterThan(1);
  const centre = async (i: number) => {
    const box = (await square(i).boundingBox())!;
    return [box.x + box.width / 2, box.y + box.height / 2] as const;
  };
  await page.mouse.move(...(await centre(0)));
  await page.mouse.down();
  await page.mouse.move(...(await centre(last)), { steps: 4 });
  expect((await snapshot(page)).slices.hidden).toEqual(Array.from({ length: height }, (_, i) => i));
  await page.mouse.move(...(await centre(1)), { steps: 4 });
  await page.mouse.up();
  expect((await snapshot(page)).slices.hidden).toEqual([0, 1]);
  expect(errors).toEqual([]);
});

test("share: the button in the bottom row picks the stamp on view; Cancel and Esc leave", async ({ page }) => {
  const errors = watchErrors(page);
  await openLoaded(page, `/#/redstone/${andGate.id}`);
  const toggle = page.locator("#hud-library-foot #hud-share-toggle");
  await expect(toggle).toBeVisible();
  await expect(toggle).toHaveAttribute("aria-label", "Share stamps");
  await expect(page.locator(".hud-nav #hud-share-toggle")).toHaveCount(0);

  // The bar easing open must not redraw the cards every frame: that restarts their turn and flashes them.
  await page.evaluate(() => {
    const w = window as unknown as { __redraws: number; __widths: Set<string> };
    w.__redraws = 0;
    w.__widths = new Set();
    const grid = document.querySelector("#hud-library-grid")!;
    new MutationObserver((list) => {
      if (list.some((m) => m.removedNodes.length > 4)) w.__redraws++;
    }).observe(grid, { childList: true });
    const t0 = performance.now();
    const tick = () => {
      w.__widths.add(getComputedStyle(grid).gridTemplateColumns.split(" ")[0]);
      if (performance.now() - t0 < 700) requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  });
  await toggle.click();
  await expect(page.locator("#hud-share-bar")).toBeVisible();
  await expect(page.locator("#hud-library-foot")).toBeHidden();
  await expect(page.locator("#hud-share-count")).toHaveText("1 picked");
  await page.waitForTimeout(800);
  const opening = await page.evaluate(() => {
    const w = window as unknown as { __redraws: number; __widths: Set<string> };
    return { redraws: w.__redraws, widths: [...w.__widths].map((px) => Math.round(parseFloat(px))) };
  });
  expect(opening.redraws).toBeLessThanOrEqual(1);
  expect(new Set(opening.widths).size, `card widths while opening: ${opening.widths}`).toBe(1);
  const viewed = page.locator(`#hud-library-grid .hud-thumb[data-id="${andGate.id}"]`);
  await expect(viewed).toHaveClass(/picked/);
  await expect(viewed).toBeInViewport();
  await expect(viewed.locator(".face.back img")).toHaveCount(1);
  await expect(viewed.locator(".lic")).not.toHaveText("");
  await expect(page.locator("#hud-share-go")).toBeEnabled();

  // Picking another stamp adds to the pack and leaves the 3D view alone.
  await page.locator("#hud-library-grid .hud-thumb[data-id]:not(.picked)").first().click();
  await expect(page.locator("#hud-share-count")).toHaveText("2 picked");
  expect((await snapshot(page)).viewingId).toBe(andGate.id);

  await page.locator("#hud-share-clear").click();
  await expect(page.locator("#hud-share-bar")).toBeHidden();
  await expect(page.locator("#hud-library-foot")).toBeVisible();
  await expect(page.locator(".hud-library")).not.toHaveClass(/sharing/);

  await toggle.click();
  await expect(page.locator("#hud-share-bar")).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(page.locator("#hud-share-bar")).toBeHidden();
  await expect(page.locator("#hud-library-foot")).toBeVisible();
  expect(errors).toEqual([]);
});

test("a link pasted into an open tab opens that stamp", async ({ page }) => {
  const errors = watchErrors(page);
  const other = catalog.stamps.find((s) => s.category !== "redstone")!;
  await openLoaded(page, `/#/redstone/${andGate.id}`);
  await page.evaluate((hash) => (location.hash = hash), `#/${other.category}/${other.id}`);
  // Stamps outside Redstone have no circuit file; the viewer asks for it and gets a 404.
  const missingCircuit = /status of 404/;
  await expect(page.locator("#hud-materials-title")).toHaveText(other.name);
  await expect.poll(async () => (await snapshot(page)).viewingId, { timeout: 20_000 }).toBe(other.id);
  await expect(page.locator(`#hud-library-grid .hud-thumb[data-id="${other.id}"]`)).toHaveClass(/selected/);
  expect(errors.filter((e) => !missingCircuit.test(e))).toEqual([]);
});

test("block search: suggestions under the search box filter by block; chips come off", async ({ page }) => {
  test.skip(!fs.existsSync(path.join(web, "public/blocks.json")), "No blocks.json: run npm run generate-guides");
  const errors = watchErrors(page);
  await openLoaded(page, `/#/redstone/${andGate.id}`);
  const all = await count(page);
  await page.locator("#hud-search").fill("observ");
  const suggestion = page.locator('#hud-block-filter [data-block="minecraft:observer"]');
  // The block index (a few MB) loads on the first search; a cold dev server takes a moment.
  await expect(suggestion).toBeVisible({ timeout: 20_000 });
  const expected = Number(await suggestion.locator("small").innerText());
  await suggestion.click();
  await expect(page.locator("#hud-search")).toHaveValue("");
  await expect(page.locator('#hud-block-filter [data-unblock="minecraft:observer"]')).toBeVisible();
  await expect(page.locator("#hud-library-count")).toHaveText(`${expected} found`);
  expect(expected).toBeGreaterThan(0);
  expect(expected).toBeLessThan(all);

  // The filter stays when the page is opened again.
  await page.reload();
  await expect(page.locator('#hud-block-filter [data-unblock="minecraft:observer"]')).toBeVisible();
  await expect(page.locator("#hud-library-count")).toHaveText(`${expected} found`);

  await page.locator('#hud-block-filter [data-unblock="minecraft:observer"]').click();
  await expect(page.locator("#hud-block-filter")).toBeHidden();
  expect(await count(page)).toBe(all);
  expect(errors).toEqual([]);
});

test("collections: C puts the open stamp in a new one; it opens from the list; rename and delete", async ({ page }) => {
  const errors = watchErrors(page);
  await openLoaded(page, `/#/redstone/${andGate.id}`);
  await page.locator("#world").click({ position: { x: 700, y: 450 } });
  await page.keyboard.press("c");
  const menu = page.locator(".collect-menu");
  await expect(menu).toBeVisible();
  await menu.locator(".collect-new input").fill("Gates to try");
  await menu.locator(".collect-new input").press("Enter");
  await expect(menu.locator('[data-col="gates-to-try"]')).toBeChecked();
  await menu.locator(".collect-new input").fill("gates TO try");
  await menu.locator(".collect-new input").press("Enter");
  await expect(menu.locator(".collect-error")).toHaveText("You already have one called that");
  await page.keyboard.press("Escape");
  await expect(menu).toHaveCount(0);
  await expect(page.locator("#hud-collect")).toHaveClass(/active/);
  await expect(page.locator("#hud-in-collections")).toContainText("Gates to try");

  await page.locator("#hud-home").click();
  const row = page.locator('.hud-cat[data-tab="c:gates-to-try"]');
  await expect(row).toContainText("1");
  await row.click();
  await expect(page.locator("#hud-library-title")).toHaveText("Gates to try");
  await expect(page.locator("#hud-library-grid .hud-thumb")).toHaveCount(1);

  await page.locator("[data-col-rename]").click();
  await page.locator("#hud-place-tools input").fill("Logic gates");
  await page.locator("#hud-place-tools input").press("Enter");
  await expect(page.locator("#hud-library-title")).toHaveText("Logic gates");

  await page.reload();
  await expect(page.locator("#hud-library-title")).toHaveText("Logic gates");
  await page.locator("[data-col-delete]").click();
  await page.locator("[data-col-delete-yes]").click();
  await expect(page.locator("#hud-home")).toBeDisabled();
  await expect(page.locator('.hud-cat[data-tab^="c:"]')).toHaveCount(0);
  expect(errors).toEqual([]);
});

test("book: O opens full screen on the open stamp; arrows, pages, Enter opens it in 3D, Esc goes back", async ({ page }) => {
  const errors = watchErrors(page);
  await openLoaded(page, `/#/redstone/${andGate.id}`);
  await page.locator("#world").click({ position: { x: 700, y: 450 } });
  await page.keyboard.press("o");
  const book = page.locator(".book-view");
  await expect(book).toBeVisible();
  await expect(book.locator(".book-place")).toHaveValue("redstone");
  await expect(book.locator(".book-tile.focus")).toHaveAttribute("title", andGate.name);
  await expect(book.locator(".book-facing h2")).toHaveText(andGate.name);
  await expect(book.locator(".book-page-no")).toContainText(`${redstone.length} stamps`);

  // The camera keys wait while the book is open: D moves nothing, arrows move the focus.
  const before = await book.locator(".book-tile.focus").getAttribute("data-index");
  await page.keyboard.press("ArrowRight");
  const after = await book.locator(".book-tile.focus").getAttribute("data-index");
  expect(Number(after)).toBe(Number(before) + 1);
  const next = await book.locator(".book-facing h2").innerText();
  expect(next).not.toBe(andGate.name);

  const perPage = await book.locator(".book-grid > [data-index]").count();
  if (redstone.length > perPage) {
    await page.keyboard.press("PageDown");
    await expect(book.locator(".book-page-no")).toContainText("Page 2");
    await page.keyboard.press("PageUp");
    await expect(book.locator(".book-page-no")).toContainText("Page 1");
  }

  await page.keyboard.press("b");
  await expect(book.locator(".book-grid")).toHaveClass(/as-list/);
  await page.keyboard.press("b");

  await page.keyboard.press("Enter");
  await expect(book).toHaveCount(0);
  await expect.poll(async () => (await snapshot(page)).viewingId).not.toBe(andGate.id);
  await expect(page.locator("#hud-materials-title")).toHaveText(next);

  await page.keyboard.press("o");
  await expect(book).toBeVisible();
  await page.keyboard.press("Escape");
  await expect(book).toHaveCount(0);
  expect(errors).toEqual([]);
});
