/** Minimal NBT reader for gzipped Sponge schematic files. */

export type NbtValue =
  | number
  | bigint
  | string
  | Uint8Array
  | Int32Array
  | BigInt64Array
  | NbtValue[]
  | NbtCompound;

export type NbtCompound = { [name: string]: NbtValue };

const TAG_END = 0;
const TAG_BYTE = 1;
const TAG_SHORT = 2;
const TAG_INT = 3;
const TAG_LONG = 4;
const TAG_FLOAT = 5;
const TAG_DOUBLE = 6;
const TAG_BYTE_ARRAY = 7;
const TAG_STRING = 8;
const TAG_LIST = 9;
const TAG_COMPOUND = 10;
const TAG_INT_ARRAY = 11;
const TAG_LONG_ARRAY = 12;

class NbtReader {
  private offset = 0;

  constructor(private readonly data: Uint8Array) {}

  private view(): DataView {
    return new DataView(this.data.buffer, this.data.byteOffset, this.data.byteLength);
  }

  u8(): number {
    return this.data[this.offset++];
  }

  i8(): number {
    const value = this.view().getInt8(this.offset);
    this.offset += 1;
    return value;
  }

  i16(): number {
    const value = this.view().getInt16(this.offset);
    this.offset += 2;
    return value;
  }

  i32(): number {
    const value = this.view().getInt32(this.offset);
    this.offset += 4;
    return value;
  }

  i64(): bigint {
    const value = this.view().getBigInt64(this.offset);
    this.offset += 8;
    return value;
  }

  f32(): number {
    const value = this.view().getFloat32(this.offset);
    this.offset += 4;
    return value;
  }

  f64(): number {
    const value = this.view().getFloat64(this.offset);
    this.offset += 8;
    return value;
  }

  string(): string {
    const length = this.i16();
    const bytes = this.data.subarray(this.offset, this.offset + length);
    this.offset += length;
    return new TextDecoder().decode(bytes);
  }

  byteArray(): Uint8Array {
    const length = this.i32();
    const bytes = this.data.subarray(this.offset, this.offset + length);
    this.offset += length;
    return bytes;
  }

  intArray(): Int32Array {
    const length = this.i32();
    const out = new Int32Array(length);
    for (let i = 0; i < length; i++) out[i] = this.i32();
    return out;
  }

  longArray(): BigInt64Array {
    const length = this.i32();
    const out = new BigInt64Array(length);
    for (let i = 0; i < length; i++) out[i] = this.i64();
    return out;
  }

  payload(type: number): NbtValue {
    switch (type) {
      case TAG_BYTE:
        return this.i8();
      case TAG_SHORT:
        return this.i16();
      case TAG_INT:
        return this.i32();
      case TAG_LONG:
        return this.i64();
      case TAG_FLOAT:
        return this.f32();
      case TAG_DOUBLE:
        return this.f64();
      case TAG_BYTE_ARRAY:
        return this.byteArray();
      case TAG_STRING:
        return this.string();
      case TAG_LIST:
        return this.list();
      case TAG_COMPOUND:
        return this.compound();
      case TAG_INT_ARRAY:
        return this.intArray();
      case TAG_LONG_ARRAY:
        return this.longArray();
      default:
        throw new Error(`Unsupported NBT tag ${type}`);
    }
  }

  list(): NbtValue[] {
    const type = this.u8();
    const length = this.i32();
    const out: NbtValue[] = [];
    for (let i = 0; i < length; i++) out.push(this.payload(type));
    return out;
  }

  compound(): NbtCompound {
    const out: NbtCompound = {};
    while (true) {
      const type = this.u8();
      if (type === TAG_END) return out;
      const name = this.string();
      out[name] = this.payload(type);
    }
  }
}

export function parseNbt(bytes: Uint8Array): NbtCompound {
  const reader = new NbtReader(bytes);
  const type = reader.u8();
  if (type !== TAG_COMPOUND) {
    throw new Error("Schematic NBT root must be a compound");
  }
  reader.string();
  return reader.compound();
}

export function asNumber(value: NbtValue | undefined, label: string): number {
  if (typeof value === "number") return value;
  if (typeof value === "bigint") return Number(value);
  throw new Error(`Expected number for ${label}`);
}

export function asCompound(value: NbtValue | undefined, label: string): NbtCompound {
  if (value && typeof value === "object" && !ArrayBuffer.isView(value) && !Array.isArray(value)) {
    return value as NbtCompound;
  }
  throw new Error(`Expected compound for ${label}`);
}

export function asBytes(value: NbtValue | undefined, label: string): Uint8Array {
  if (value instanceof Uint8Array) return value;
  throw new Error(`Expected byte array for ${label}`);
}
