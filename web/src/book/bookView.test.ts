import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { bookStep, pageShape } from "./bookView";

describe("book view", () => {
  it("fits whole tiles on a page: wider screens get more columns", () => {
    assert.deepEqual(pageShape("pictures", 900, 700), { columns: 5, rows: 3 });
    assert.deepEqual(pageShape("pictures", 300, 200).columns, 2, "never fewer than two columns");
    assert.deepEqual(pageShape("list", 900, 700), { columns: 2, rows: 6 });
    assert.deepEqual(pageShape("list", 500, 50), { columns: 1, rows: 1 }, "at least one row");
  });

  it("moves by arrows inside the grid and turns pages keeping the place on the page", () => {
    const columns = 4;
    const perPage = 12;
    assert.equal(bookStep(5, 40, "ArrowRight", columns, perPage), 6);
    assert.equal(bookStep(5, 40, "ArrowDown", columns, perPage), 9);
    assert.equal(bookStep(11, 40, "ArrowRight", columns, perPage), 12, "walking off the page goes on to the next");
    assert.equal(bookStep(1, 40, "ArrowUp", columns, perPage), null, "nothing above the first row");
    assert.equal(bookStep(5, 40, "PageDown", columns, perPage), 17);
    assert.equal(bookStep(29, 40, "PageDown", columns, perPage), 39, "the last page may be short");
    assert.equal(bookStep(17, 40, "PageUp", columns, perPage), 5);
    assert.equal(bookStep(3, 40, "PageUp", columns, perPage), 0, "Page Up on the first page goes to its start");
    assert.equal(bookStep(7, 40, "Home", columns, perPage), 0);
    assert.equal(bookStep(7, 40, "End", columns, perPage), 39);
    assert.equal(bookStep(0, 0, "ArrowRight", columns, perPage), null);
    assert.equal(bookStep(0, 40, "x", columns, perPage), null);
  });
});
