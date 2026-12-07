import type { RefObject } from "react";

import type { Book, Highlight } from "@/lib/api";

// What a reader hands its shell: where the reader is, and what can be asked of
// it from the header (jumping to a mark, opening the contents).
export type ReaderControls = {
  jump?: (highlight: Highlight) => void;
  contents?: () => void;
  previous?: () => void;
  next?: () => void;
};

export type ViewerProps = {
  book: Book;
  highlights: Highlight[];
  // Bumped by the shell whenever a mark changes, so the viewer can redraw.
  version: number;
  onProgress: (location: Record<string, unknown>, percent: number) => void;
  onSelected: (anchor: Record<string, unknown>, text: string) => void;
  onPick: (highlight: Highlight) => void;
  controls: RefObject<ReaderControls>;
};
