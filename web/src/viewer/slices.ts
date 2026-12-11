export type SliceAxis = "vertical" | "horizontal";

export type SliceState = {
  axis: SliceAxis;
  /** Y-layer visibility. `true` means the slice is shown. */
  vertical: boolean[];
  /** Z-layer visibility. `true` means the slice is shown. */
  horizontal: boolean[];
};

export function createSliceState(height: number, length: number, axis: SliceAxis = "vertical"): SliceState {
  return {
    axis,
    vertical: Array.from({ length: Math.max(0, height) }, () => true),
    horizontal: Array.from({ length: Math.max(0, length) }, () => true),
  };
}

export function sliceCount(state: SliceState): number {
  return state.axis === "vertical" ? state.vertical.length : state.horizontal.length;
}

/** Display order: vertical lists top (max Y) first; horizontal lists Z=0 first. */
export function sliceIndices(state: SliceState): number[] {
  const count = sliceCount(state);
  if (state.axis === "vertical") {
    return Array.from({ length: count }, (_, i) => count - 1 - i);
  }
  return Array.from({ length: count }, (_, i) => i);
}

export function sliceLabel(axis: SliceAxis, index: number): string {
  return axis === "vertical" ? `Y ${index}` : `Z ${index}`;
}

export function isSliceVisible(state: SliceState, index: number): boolean {
  const list = state.axis === "vertical" ? state.vertical : state.horizontal;
  return list[index] !== false;
}

export function setSliceVisible(state: SliceState, index: number, visible: boolean): boolean {
  const list = state.axis === "vertical" ? state.vertical : state.horizontal;
  if (index < 0 || index >= list.length || list[index] === visible) return false;
  list[index] = visible;
  return true;
}

export function voxelHiddenBySlices(state: SliceState, _x: number, y: number, z: number): boolean {
  if (state.axis === "vertical") return state.vertical[y] === false;
  return state.horizontal[z] === false;
}
