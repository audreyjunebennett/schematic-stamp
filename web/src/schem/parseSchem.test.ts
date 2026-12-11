import assert from "node:assert/strict";
import { gzipSync } from "fflate";
import { describe, it } from "node:test";
import { parseNbt } from "./nbt";
import { decodeBlockData, parseSchematicBytes, parseSchematicNbt, readVarInt } from "./parseSchem";

class NbtWriter {
  private readonly chunks: number[] = [];

  u8(value: number): void {
    this.chunks.push(value & 0xff);
  }

  i16(value: number): void {
    this.chunks.push((value >> 8) & 0xff, value & 0xff);
  }

  i32(value: number): void {
    this.chunks.push((value >> 24) & 0xff, (value >> 16) & 0xff, (value >> 8) & 0xff, value & 0xff);
  }

  str(value: string): void {
    const bytes = new TextEncoder().encode(value);
    this.i16(bytes.length);
    this.chunks.push(...bytes);
  }

  bytes(): Uint8Array {
    return Uint8Array.from(this.chunks);
  }
}

function tinySchemBytes(): Uint8Array {
  const w = new NbtWriter();
  w.u8(10);
  w.str("");
  w.u8(2);
  w.str("Width");
  w.i16(2);
  w.u8(2);
  w.str("Height");
  w.i16(1);
  w.u8(2);
  w.str("Length");
  w.i16(1);
  w.u8(3);
  w.str("PaletteMax");
  w.i32(2);
  w.u8(10);
  w.str("Palette");
  w.u8(3);
  w.str("minecraft:air");
  w.i32(0);
  w.u8(3);
  w.str("minecraft:oak_planks");
  w.i32(1);
  w.u8(0);
  w.u8(7);
  w.str("BlockData");
  w.i32(2);
  w.u8(1);
  w.u8(0);
  w.u8(0);
  return gzipSync(w.bytes());
}

describe("parseSchem", () => {
  it("reads varints", () => {
    assert.deepEqual(readVarInt(Uint8Array.of(0x01), 0), [1, 1]);
    assert.deepEqual(readVarInt(Uint8Array.of(0x80, 0x01), 0), [128, 2]);
  });

  it("decodes block data", () => {
    assert.deepEqual(Array.from(decodeBlockData(Uint8Array.of(1, 0), 2)), [1, 0]);
  });

  it("parses a gzipped sponge schematic", () => {
    const volume = parseSchematicBytes(tinySchemBytes());
    assert.equal(volume.width, 2);
    assert.equal(volume.height, 1);
    assert.equal(volume.length, 1);
    assert.equal(volume.palette[1], "minecraft:oak_planks");
    assert.deepEqual(Array.from(volume.blocks), [1, 0]);
  });

  it("places item frames in the empty cell they hang in", () => {
    const volume = parseSchematicNbt({
      Width: 2,
      Height: 2,
      Length: 1,
      PaletteMax: 3,
      Palette: { "minecraft:air": 0, "minecraft:hopper": 1, "minecraft:light[level=15]": 2 },
      BlockData: Uint8Array.of(1, 0, 2, 0),
      Entities: [
        { Id: "minecraft:item_frame", Pos: [0.5, 1.03, 0.5], Facing: 1, Item: { id: "minecraft:nether_wart", count: 1 } },
        { Id: "minecraft:item_frame", Pos: [0.5, 0.5, 0.5], Facing: 2 },
        { Id: "minecraft:armor_stand", Pos: [1.5, 1, 0.5] },
      ],
    });
    assert.equal(volume.palette[volume.blocks[2]], "minecraft:item_frame[facing=up,item=nether_wart]");
    assert.equal(volume.palette[volume.blocks[0]], "minecraft:hopper");
    assert.equal(volume.palette[volume.blocks[3]], "minecraft:air");
  });

  it("reads an uncompressed nbt compound", () => {
    const w = new NbtWriter();
    w.u8(10);
    w.str("root");
    w.u8(2);
    w.str("Width");
    w.i16(3);
    w.u8(0);
    const root = parseNbt(w.bytes());
    assert.equal(parseSchematicNbt({ ...root, Height: 1, Length: 1, PaletteMax: 1, Palette: { "minecraft:air": 0 }, BlockData: Uint8Array.of(0) }).width, 3);
  });
});
