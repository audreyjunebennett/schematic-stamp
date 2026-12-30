import assert from "node:assert/strict";
import { test } from "node:test";
import { facesAway, hasPicture, wholeBlock } from "./blockPicture";

test("a door or tall plant is drawn whole from either half, other blocks alone", () => {
  const door = (half: string) => `minecraft:oak_door[facing=north,half=${half},open=false]`;
  for (const half of ["lower", "upper"]) assert.deepEqual(wholeBlock(door(half)), [door("lower"), door("upper")]);
  const stairs = "minecraft:oak_stairs[facing=north,half=top]";
  assert.deepEqual(wholeBlock(stairs), [stairs]);
});

test("a block is seen from its front, and stairs from their steps", () => {
  assert.equal(facesAway("minecraft:furnace[facing=north,lit=false]"), true);
  assert.equal(facesAway("minecraft:furnace[facing=east,lit=false]"), false);
  assert.equal(facesAway("minecraft:oak_stairs[facing=east,half=bottom]"), true);
  assert.equal(facesAway("minecraft:oak_stairs[facing=north,half=bottom]"), false);
  assert.equal(facesAway("minecraft:stone"), false);
});

test("what the view draws plainly keeps the game's icon", () => {
  for (const state of ["red_bed[part=head]", "oak_sign[rotation=0]", "oak_wall_sign", "redstone_wire[power=0]", "bell"]) assert.equal(hasPicture(`minecraft:${state}`), false);
  for (const state of ["purple_wool", "bedrock", "tripwire_hook", "redstone_lamp[lit=true]"]) assert.equal(hasPicture(`minecraft:${state}`), true);
});
