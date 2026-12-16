import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  createSliceState,
  hiddenSlices,
  isSliceVisible,
  nextAxis,
  setSliceVisible,
  sliceCount,
  sliceIndices,
  sliceLabel,
  voxelHiddenBySlices,
} from "./slices";

const size = (width: number, height: number, length: number) => ({ width, height, length });

describe("slices", () => {
  it("defaults to Y with every layer on every axis visible", () => {
    const state = createSliceState(size(4, 3, 5));
    assert.equal(state.axis, "y");
    assert.equal(sliceCount(state), 3);
    assert.deepEqual(state.layers, { y: [true, true, true], x: [true, true, true, true], z: [true, true, true, true, true] });
  });

  it("lists layers from 0 up on every axis", () => {
    const state = createSliceState(size(2, 3, 1));
    assert.deepEqual(sliceIndices(state), [0, 1, 2]);
    state.axis = "x";
    assert.deepEqual(sliceIndices(state), [0, 1]);
  });

  it("labels layers with schematic coordinates and cycles Y, X, Z", () => {
    assert.equal(sliceLabel("y", 4), "Y 4");
    assert.equal(sliceLabel("z", 0), "Z 0");
    assert.deepEqual([nextAxis("y"), nextAxis("x"), nextAxis("z")], ["x", "z", "y"]);
  });

  it("hides voxels by the active axis only", () => {
    const state = createSliceState(size(2, 2, 2));
    assert.equal(setSliceVisible(state, 1, false), true);
    assert.equal(isSliceVisible(state, 1), false);
    assert.deepEqual(hiddenSlices(state), [1]);
    assert.equal(voxelHiddenBySlices(state, 0, 1, 0), true);
    assert.equal(voxelHiddenBySlices(state, 1, 0, 1), false);
    state.axis = "x";
    assert.equal(voxelHiddenBySlices(state, 0, 1, 0), false);
    setSliceVisible(state, 1, false);
    assert.equal(voxelHiddenBySlices(state, 1, 0, 0), true);
    state.axis = "z";
    setSliceVisible(state, 0, false);
    assert.equal(voxelHiddenBySlices(state, 1, 1, 0), true);
    assert.equal(voxelHiddenBySlices(state, 1, 1, 1), false);
  });

  it("ignores out-of-range toggles", () => {
    const state = createSliceState(size(1, 1, 1));
    assert.equal(setSliceVisible(state, 4, false), false);
    assert.equal(setSliceVisible(state, 0, true), false);
  });
});
