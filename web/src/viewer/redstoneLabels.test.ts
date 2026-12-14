import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { redstoneLabel } from "./redstoneLabels";

describe("redstone numbers", () => {
  it("shows dust power only when the dust is powered", () => {
    assert.equal(redstoneLabel("minecraft:redstone_wire[east=side,north=none,power=0,south=none,west=side]"), null);
    assert.equal(redstoneLabel("minecraft:redstone_wire[east=side,north=none,power=13,south=none,west=side]")?.text, "13");
  });

  it("shows every repeater's delay and a minus on subtracting comparators", () => {
    assert.equal(redstoneLabel("minecraft:repeater[delay=3,facing=north,locked=false,powered=false]")?.text, "3");
    assert.equal(redstoneLabel("minecraft:comparator[facing=north,mode=subtract,powered=false]")?.text, "−");
    assert.equal(redstoneLabel("minecraft:comparator[facing=north,mode=compare,powered=false]"), null);
    assert.equal(redstoneLabel("minecraft:stone"), null);
  });
});
