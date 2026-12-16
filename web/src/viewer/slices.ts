/** Which way the build is cut into layers: by height (Y), east to west (X) or front to back (Z). */
export type SliceAxis = "y" | "x" | "z";

export const SLICE_AXES: SliceAxis[] = ["y", "x", "z"];

export type SliceState = {
  axis: SliceAxis;
  /** Layer visibility per axis; `true` means the layer is shown. */
  layers: Record<SliceAxis, boolean[]>;
};

const allShown = (count: number) => Array.from({ length: Math.max(0, count) }, () => true);

export function createSliceState(
  size: { width: number; height: number; length: number },
  axis: SliceAxis = "y",
): SliceState {
  return { axis, layers: { y: allShown(size.height), x: allShown(size.width), z: allShown(size.length) } };
}

export function sliceCount(state: SliceState): number {
  return state.layers[state.axis].length;
}

/** Layers in display order: 0 first, counting up, on every axis. */
export function sliceIndices(state: SliceState): number[] {
  return Array.from({ length: sliceCount(state) }, (_, i) => i);
}

export function sliceLabel(axis: SliceAxis, index: number): string {
  return `${axis.toUpperCase()} ${index}`;
}

/** The axis after this one, for the V hotkey: Y, then X, then Z, then back to Y. */
export function nextAxis(axis: SliceAxis): SliceAxis {
  return SLICE_AXES[(SLICE_AXES.indexOf(axis) + 1) % SLICE_AXES.length];
}

export function isSliceVisible(state: SliceState, index: number): boolean {
  return state.layers[state.axis][index] !== false;
}

export function setSliceVisible(state: SliceState, index: number, visible: boolean): boolean {
  const list = state.layers[state.axis];
  if (index < 0 || index >= list.length || list[index] === visible) return false;
  list[index] = visible;
  return true;
}

/** Layers of the current axis that are hidden. */
export function hiddenSlices(state: SliceState): number[] {
  return state.layers[state.axis].flatMap((shown, index) => (shown ? [] : [index]));
}

/**
 * Layer visibility during a drag, like selecting text: layers from `from` to `to` take `value`,
 * and every other layer goes back to how it was when the drag began, so overshoot can be walked back.
 */
export function dragRange(start: readonly boolean[], from: number, to: number, value: boolean): boolean[] {
  const [low, high] = [Math.min(from, to), Math.max(from, to)];
  return start.map((before, index) => (index >= low && index <= high ? value : before));
}

export function voxelHiddenBySlices(state: SliceState, x: number, y: number, z: number): boolean {
  const index = state.axis === "y" ? y : state.axis === "x" ? x : z;
  return state.layers[state.axis][index] === false;
}
