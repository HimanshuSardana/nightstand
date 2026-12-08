import type { RefObject } from "react";

import type { Book, Highlight } from "@/lib/api";

// A row of the book's own contents: a PDF's outline entries, an EPUB's spine
// navigation. `page` is set for PDFs, `href` for EPUBs.
export type TocEntry = {
  key: string;
  title: string;
  depth: number;
  page?: number;
  href?: string;
};

// What a reader hands its shell: where the reader is, and what can be asked of
// it from the header or the sidebar.
export type ReaderControls = {
  jump?: (highlight: Highlight) => void;
  jumpTo?: (entry: TocEntry) => void;
  previous?: () => void;
  next?: () => void;
  zoomIn?: () => void;
  zoomOut?: () => void;
  zoomFit?: () => void;
};

export type ViewerProps = {
  book: Book;
  highlights: Highlight[];
  // Bumped by the shell whenever a mark changes, so the viewer can redraw.
  version: number;
  onProgress: (location: Record<string, unknown>, percent: number) => void;
  onSelected: (anchor: Record<string, unknown>, text: string) => void;
  onPick: (highlight: Highlight) => void;
  onContents: (entries: TocEntry[]) => void;
  // Keys pressed inside a rendered book (an EPUB lives in an iframe, where the
  // page's own listener never hears them).
  onKey: (key: string) => void;
  controls: RefObject<ReaderControls>;
};
