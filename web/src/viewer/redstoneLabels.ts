/**
 * Numbers over redstone parts, like the power-level resource packs: dust power, repeater delay,
 * and a minus on comparators in subtract mode. Labels face the camera and hide behind blocks.
 */
import * as THREE from "three";
import { baseName, idxXyz } from "../schem/meshBuild";
import type { SchematicVolume } from "../schem/parseSchem";

export type RedstoneLabel = {
  text: string;
  /** Height of the label's centre above the block's floor, in blocks. */
  lift: number;
  color: string;
};

function props(state: string): Record<string, string> {
  const open = state.indexOf("[");
  if (open < 0) return {};
  const out: Record<string, string> = {};
  for (const pair of state.slice(open + 1, -1).split(",")) {
    const [k, v] = pair.split("=");
    if (k) out[k] = v ?? "";
  }
  return out;
}

/** Dust shows its saved power from bright red at 15 down to dark red at 1. */
function powerColor(power: number): string {
  const t = power / 15;
  return `rgb(255, ${Math.round(70 + 120 * (1 - t))}, ${Math.round(60 + 110 * (1 - t))})`;
}

/** What to write over a block, or null for blocks without a number. */
export function redstoneLabel(state: string): RedstoneLabel | null {
  const base = baseName(state);
  const p = props(state);
  if (base === "minecraft:redstone_wire") {
    const power = Number(p.power ?? 0);
    return power > 0 ? { text: String(power), lift: 0.3, color: powerColor(power) } : null;
  }
  if (base === "minecraft:repeater") return { text: p.delay ?? "1", lift: 0.45, color: "#ffe27a" };
  if (base === "minecraft:comparator" && p.mode === "subtract") return { text: "−", lift: 0.45, color: "#ffe27a" };
  return null;
}

const materials = new Map<string, THREE.SpriteMaterial>();

function materialFor(label: RedstoneLabel): THREE.SpriteMaterial {
  const key = `${label.text}|${label.color}`;
  const hit = materials.get(key);
  if (hit) return hit;
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 64;
  const g = canvas.getContext("2d")!;
  g.font = "bold 44px ui-monospace, Consolas, monospace";
  g.textAlign = "center";
  g.textBaseline = "middle";
  g.lineJoin = "round";
  g.lineWidth = 9;
  g.strokeStyle = "rgba(20, 8, 8, 0.92)";
  g.strokeText(label.text, 32, 35);
  g.fillStyle = label.color;
  g.fillText(label.text, 32, 35);
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  const material = new THREE.SpriteMaterial({ map: texture, transparent: true, depthWrite: false });
  materials.set(key, material);
  return material;
}

export type RedstoneLabels = {
  set(
    volume: SchematicVolume | null,
    origin: { center: [number, number, number]; min: [number, number, number] } | null,
    hidden?: (x: number, y: number, z: number) => boolean,
  ): void;
  setEnabled(on: boolean): void;
  enabled(): boolean;
  /** How many labels the loaded schematic has (shown or not). */
  count(): number;
};

export function createRedstoneLabels(scene: THREE.Scene, initiallyOn: boolean): RedstoneLabels {
  const group = new THREE.Group();
  group.name = "redstone-labels";
  group.visible = initiallyOn;
  group.renderOrder = 5;
  scene.add(group);
  let total = 0;

  return {
    set(volume, origin, hidden) {
      group.clear();
      total = 0;
      if (!volume || !origin) return;
      const { width, height, length, blocks, palette } = volume;
      const byState = new Map<number, RedstoneLabel | null>();
      for (let y = 0; y < height; y++) {
        for (let z = 0; z < length; z++) {
          for (let x = 0; x < width; x++) {
            const id = blocks[idxXyz(x, y, z, width, length)];
            let label = byState.get(id);
            if (label === undefined) {
              label = redstoneLabel(palette[id] ?? "minecraft:air");
              byState.set(id, label);
            }
            if (!label) continue;
            total++;
            if (hidden?.(x, y, z)) continue;
            const sprite = new THREE.Sprite(materialFor(label));
            sprite.scale.setScalar(0.5);
            sprite.position.set(x + 0.5 - origin.center[0], y + label.lift - origin.min[1], z + 0.5 - origin.center[2]);
            group.add(sprite);
          }
        }
      }
    },
    setEnabled(on) {
      group.visible = on;
    },
    enabled: () => group.visible,
    count: () => total,
  };
}
