import { makeCollapsible } from "./collapsible";
import { setupDragToToggle } from "./dragToToggle";
import {
  createSliceState,
  isSliceVisible,
  setSliceVisible,
  sliceIndices,
  sliceLabel,
  type SliceAxis,
  type SliceState,
} from "./slices";

export type SlicesPanelHandle = {
  setVolume: (volume: { height: number; length: number } | null) => void;
  state: () => SliceState | null;
  /** Switch between vertical (Y) and horizontal (Z) layers. */
  toggleAxis: () => void;
  /** Show every layer again. */
  showAll: () => void;
  dispose: () => void;
};

export function mountSlicesPanel(parent: HTMLElement, onChange: () => void): SlicesPanelHandle {
  let state: SliceState | null = null;
  let size: { height: number; length: number } | null = null;

  const group = document.createElement("div");
  group.innerHTML = `
    <aside class="hud-slices" id="hud-slices" hidden aria-label="Layers">
      <h2>Layers</h2>
      <div class="hud-slice-axis" role="group" aria-label="Slice direction">
        <button type="button" class="hud-slice-axis-btn active" data-axis="vertical" aria-pressed="true" title="Layers by height (V switches)">Vertical</button>
        <button type="button" class="hud-slice-axis-btn" data-axis="horizontal" aria-pressed="false" title="Layers front to back (V switches)">Horizontal</button>
      </div>
      <div class="hud-slice-scroll">
        <div class="hud-slice-list" id="hud-slice-list" role="group" aria-label="Slice layers"></div>
      </div>
    </aside>
  `;
  const panel = group.querySelector<HTMLElement>("#hud-slices")!;
  const list = group.querySelector<HTMLElement>("#hud-slice-list")!;
  parent.append(panel);
  makeCollapsible(panel, panel.querySelector<HTMLElement>(":scope > h2")!, "slices", "layers");

  function syncAxisButtons(): void {
    const axis = state?.axis ?? "vertical";
    panel.querySelectorAll<HTMLButtonElement>(".hud-slice-axis-btn").forEach((btn) => {
      const active = btn.dataset.axis === axis;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
  }

  /**
   * Relabel the buttons already there and only add or drop the difference, so switching stamps or
   * axis changes the list in place instead of emptying it and making the column jump.
   */
  function renderList(): void {
    const current = state;
    if (!current) {
      list.replaceChildren();
      return;
    }
    const axis = current.axis;
    list.dataset.axis = axis;
    const indices = sliceIndices(current);
    while (list.childElementCount > indices.length) list.lastElementChild!.remove();
    while (list.childElementCount < indices.length) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "hud-slice";
      list.append(btn);
    }
    indices.forEach((index, position) => {
      const btn = list.children[position] as HTMLButtonElement;
      const visible = isSliceVisible(current, index);
      const text = sliceLabel(axis, index);
      btn.dataset.index = String(index);
      btn.classList.toggle("hidden", !visible);
      btn.setAttribute("aria-pressed", String(visible));
      if (btn.textContent !== text) btn.textContent = text;
    });
  }

  function syncSliceButtons(): void {
    const current = state;
    if (!current) return;
    list.querySelectorAll<HTMLButtonElement>(".hud-slice").forEach((btn) => {
      const index = Number(btn.dataset.index);
      const visible = isSliceVisible(current, index);
      btn.classList.toggle("hidden", !visible);
      btn.setAttribute("aria-pressed", visible ? "true" : "false");
    });
  }

  function setAxis(axis: SliceAxis): void {
    if (!state || state.axis === axis) return;
    state.axis = axis;
    syncAxisButtons();
    renderList();
    onChange();
  }

  function applyVisible(index: number, visible: boolean): void {
    if (!state || !setSliceVisible(state, index, visible)) return;
    syncSliceButtons();
    onChange();
  }

  panel.querySelectorAll<HTMLButtonElement>(".hud-slice-axis-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const axis = btn.dataset.axis;
      if (axis === "vertical" || axis === "horizontal") setAxis(axis);
    });
  });

  list.addEventListener("click", (event) => {
    const btn = (event.target as HTMLElement | null)?.closest<HTMLButtonElement>(".hud-slice");
    if (!btn || !state) return;
    const index = Number(btn.dataset.index);
    if (!Number.isInteger(index)) return;
    applyVisible(index, !isSliceVisible(state, index));
  });

  const stopDrag = setupDragToToggle(list, {
    itemSelector: ".hud-slice",
    getKey: (el) => el.dataset.index ?? null,
    getValue: (key) => (state ? isSliceVisible(state, Number(key)) : true),
    setValue: (key, value) => applyVisible(Number(key), value),
  });

  return {
    setVolume(volume) {
      size = volume;
      if (!volume || volume.height <= 0 || volume.length <= 0) {
        state = null;
        panel.hidden = true;
        renderList();
        return;
      }
      const axis = state?.axis ?? "vertical";
      state = createSliceState(volume.height, volume.length, axis);
      panel.hidden = false;
      syncAxisButtons();
      renderList();
    },
    state: () => state,
    toggleAxis() {
      if (state) setAxis(state.axis === "vertical" ? "horizontal" : "vertical");
    },
    showAll() {
      if (!state || !size) return;
      state = createSliceState(size.height, size.length, state.axis);
      syncSliceButtons();
      onChange();
    },
    dispose() {
      stopDrag();
      panel.remove();
    },
  };
}
