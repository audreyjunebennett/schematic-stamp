import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  createSliceState,
  isSliceVisible,
  setSliceVisible,
  sliceCount,
  sliceIndices,
  sliceLabel,
  voxelHiddenBySlices,
} from "./slices";

describe("slices", () => {
  it("defaults to vertical with every layer visible", () => {
    const state = createSliceState(3, 5);
    assert.equal(state.axis, "vertical");
    assert.equal(sliceCount(state), 3);
    assert.deepEqual(state.vertical, [true, true, true]);
    assert.deepEqual(state.horizontal, [true, true, true, true, true]);
  });

  it("lists vertical slices from the top", () => {
    const state = createSliceState(3, 2);
    assert.deepEqual(sliceIndices(state), [2, 1, 0]);
    state.axis = "horizontal";
    assert.deepEqual(sliceIndices(state), [0, 1]);
  });

  it("labels slices with schematic coordinates", () => {
    assert.equal(sliceLabel("vertical", 4), "Y 4");
    assert.equal(sliceLabel("horizontal", 0), "Z 0");
  });

  it("toggles only the active axis when hiding a voxel", () => {
    const state = createSliceState(2, 2);
    assert.equal(setSliceVisible(state, 1, false), true);
    assert.equal(isSliceVisible(state, 1), false);
    assert.equal(voxelHiddenBySlices(state, 0, 1, 0), true);
    assert.equal(voxelHiddenBySlices(state, 0, 0, 1), false);
    state.axis = "horizontal";
    assert.equal(voxelHiddenBySlices(state, 0, 1, 0), false);
    setSliceVisible(state, 0, false);
    assert.equal(voxelHiddenBySlices(state, 0, 1, 0), true);
  });

  it("ignores out-of-range toggles", () => {
    const state = createSliceState(1, 1);
    assert.equal(setSliceVisible(state, 4, false), false);
    assert.equal(setSliceVisible(state, 0, true), false);
  });
});
