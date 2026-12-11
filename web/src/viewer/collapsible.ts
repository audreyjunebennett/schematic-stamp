const STORAGE_PREFIX = "stamp-book:collapsed:";

function stored(key: string): boolean {
  try {
    return localStorage.getItem(STORAGE_PREFIX + key) === "1";
  } catch {
    return false;
  }
}

function remember(key: string, collapsed: boolean): void {
  try {
    if (collapsed) localStorage.setItem(STORAGE_PREFIX + key, "1");
    else localStorage.removeItem(STORAGE_PREFIX + key);
  } catch {
    /* storage unavailable: the panel still folds for this visit */
  }
}

/**
 * Lets a HUD panel fold down to its heading. A fold button goes into `head` (a direct child of `panel`
 * that stays visible); everything else in the panel hides while folded. The state survives reloads.
 */
export function makeCollapsible(panel: HTMLElement, head: HTMLElement, key: string, name: string): void {
  panel.classList.add("collapsible");
  head.classList.add("collapsible-head");
  const button = document.createElement("button");
  button.type = "button";
  button.className = "panel-fold";

  function apply(collapsed: boolean): void {
    panel.classList.toggle("collapsed", collapsed);
    button.textContent = collapsed ? "▸" : "▾";
    button.setAttribute("aria-expanded", String(!collapsed));
    button.setAttribute("aria-label", `${collapsed ? "Expand" : "Collapse"} ${name}`);
    button.title = collapsed ? `Show ${name}` : `Hide ${name}`;
  }

  button.addEventListener("click", (event) => {
    event.stopPropagation();
    const collapsed = !panel.classList.contains("collapsed");
    apply(collapsed);
    remember(key, collapsed);
  });
  head.append(button);
  apply(stored(key));
}
