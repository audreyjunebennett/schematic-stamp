/**
 * Loads grid thumbnails a few at a time, only while they are on screen.
 *
 * Native lazy loading starts hundreds of requests at once when a big grid
 * scrolls; over HTTP/1.1 (6 connections per host) that queues the schematic
 * the user just clicked behind them. Capping in-flight thumbnails keeps
 * connections free, and tiles scrolled away before they start are dropped.
 */
export type ThumbLoader = {
  /** Start watching every img[data-src] under root (call after the grid is rebuilt). */
  watch: (root: ParentNode) => void;
  inFlight: () => number;
  queued: () => number;
};

export function createThumbLoader(maxInFlight = 3, rootMargin = "120px"): ThumbLoader {
  const queue = new Set<HTMLImageElement>();
  let active = 0;
  let generation = 0;

  function pump(): void {
    while (active < maxInFlight && queue.size) {
      const img = queue.values().next().value as HTMLImageElement;
      queue.delete(img);
      const src = img.dataset.src;
      if (!src || !img.isConnected) continue;
      delete img.dataset.src;
      observer.unobserve(img);
      active++;
      const gen = generation;
      const done = () => {
        img.removeEventListener("load", done);
        img.removeEventListener("error", done);
        // A grid rebuild resets the counter; ignore completions from the old grid.
        if (gen === generation) active = Math.max(0, active - 1);
        pump();
      };
      img.addEventListener("load", done);
      img.addEventListener("error", done);
      img.src = src;
    }
  }

  const observer = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        const img = entry.target as HTMLImageElement;
        if (entry.isIntersecting) queue.add(img);
        else queue.delete(img);
      }
      pump();
    },
    { rootMargin },
  );

  return {
    watch(root) {
      generation++;
      active = 0;
      queue.clear();
      observer.disconnect();
      root.querySelectorAll<HTMLImageElement>("img[data-src]").forEach((img) => observer.observe(img));
    },
    inFlight: () => active,
    queued: () => queue.size,
  };
}
