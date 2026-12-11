import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  aabbEdges,
  blockAabb,
  blockShapeEdges,
  expandAabb,
  scaleEdgesFromCenter,
  UNIT_CUBE,
  voxelWorldOrigin,
} from "./blockBounds";

const slabQuads = [
  {
    verts: [
      [0, 0, 0],
      [1, 0, 0],
      [1, 0.5, 0],
      [0, 0.5, 0],
    ],
  },
  {
    verts: [
      [0, 0, 1],
      [1, 0, 1],
      [1, 0.5, 1],
      [0, 0.5, 1],
    ],
  },
];

const cubeFace = {
  verts: [
    [0, 0, 0],
    [1, 0, 0],
    [1, 1, 0],
    [0, 1, 0],
  ],
};

describe("blockAabb", () => {
  it("falls back to a unit cube when there are no verts", () => {
    assert.deepEqual(blockAabb([]), UNIT_CUBE);
  });

  it("fits the visual verts of a slab", () => {
    assert.deepEqual(blockAabb(slabQuads), {
      min: [0, 0, 0],
      max: [1, 0.5, 1],
    });
  });
});

describe("blockShapeEdges", () => {
  it("emits one unique edge when two quads share a side", () => {
    const other = {
      verts: [
        [1, 0, 0],
        [0, 0, 0],
        [0, 0, 1],
        [1, 0, 1],
      ],
    };
    const edges = blockShapeEdges([cubeFace, other]);
    assert.equal(edges.length % 6, 0);
    assert.equal(edges.length / 6, 7);
  });

  it("skips degenerate quads", () => {
    assert.deepEqual(blockShapeEdges([{ verts: [[0, 0, 0]] }]), []);
  });
});

describe("aabbEdges", () => {
  it("emits twelve box edges", () => {
    assert.equal(aabbEdges(UNIT_CUBE).length / 6, 12);
  });
});

describe("expandAabb", () => {
  it("pads every side", () => {
    assert.deepEqual(expandAabb(UNIT_CUBE, 0.1), {
      min: [-0.1, -0.1, -0.1],
      max: [1.1, 1.1, 1.1],
    });
  });
});

describe("voxelWorldOrigin", () => {
  it("undoes the schematic mesh translation", () => {
    assert.deepEqual(
      voxelWorldOrigin(3, 2, 5, { center: [4, 1, 6], min: [0, 1, 0] }),
      [-1, 1, -1],
    );
  });
});

describe("scaleEdgesFromCenter", () => {
  it("pushes verts away from the AABB center", () => {
    const scaled = scaleEdgesFromCenter([0, 0, 0, 1, 0, 0], UNIT_CUBE, 2);
    assert.deepEqual(scaled, [-0.5, -0.5, -0.5, 1.5, -0.5, -0.5]);
  });
});
