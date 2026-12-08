"use client";

import { useRouter } from "next/navigation";
import { Bookmark, BookOpen, Focus, ListTree, PanelLeft } from "lucide-react";

import {
  CommandDialog,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
  CommandSeparator,
  CommandShortcut,
} from "@/components/ui/command";
import { useSidebar } from "@/components/ui/sidebar";
import { highlightTint } from "@/lib/highlight-tint";
import type { Highlight } from "@/lib/api";
import type { TocEntry } from "@/components/reader/types";

export function ReaderPalette({
  open,
  onOpenChange,
  toc,
  highlights,
  onJumpChapter,
  onJumpHighlight,
  onShowHighlights,
  onToggleFocus,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  toc: TocEntry[];
  highlights: Highlight[];
  onJumpChapter: (entry: TocEntry) => void;
  onJumpHighlight: (highlight: Highlight) => void;
  onShowHighlights: () => void;
  onToggleFocus: () => void;
}) {
  const router = useRouter();
  const { toggleSidebar } = useSidebar();

  function run(action: () => void) {
    onOpenChange(false);
    action();
  }

  return (
    <CommandDialog
      open={open}
      onOpenChange={onOpenChange}
      title="Go somewhere"
      description="Jump to a chapter or a highlight, or run a command."
      className="top-[10vh] sm:top-[12vh]"
    >
      <CommandInput placeholder="Jump to a chapter or highlight…" />
      <CommandList>
        <CommandEmpty>Nothing in this book matches that.</CommandEmpty>

        <CommandGroup heading="Contents">
          {toc.slice(0, 400).map((entry) => (
            <CommandItem
              key={entry.key}
              value={`${entry.title} ${entry.page ?? ""}`}
              onSelect={() => run(() => onJumpChapter(entry))}
              style={{ paddingLeft: `${8 + Math.min(entry.depth, 6) * 14}px` }}
            >
              <ListTree />
              <span className="truncate">{entry.title}</span>
              {entry.page ? <CommandShortcut>p. {entry.page}</CommandShortcut> : null}
            </CommandItem>
          ))}
        </CommandGroup>

        {highlights.length > 0 ? (
          <>
            <CommandSeparator />
            <CommandGroup heading="Highlights">
              {highlights.map((highlight) => (
                <CommandItem
                  key={highlight.id}
                  value={highlight.text}
                  onSelect={() => run(() => onJumpHighlight(highlight))}
                >
                  <span
                    className="size-2.5 shrink-0 rounded-full"
                    style={{ background: highlightTint(highlight.color) }}
                  />
                  <span className="truncate">{highlight.text}</span>
                  {highlight.note ? (
                    <span className="truncate text-xs text-muted-foreground">{highlight.note}</span>
                  ) : null}
                </CommandItem>
              ))}
            </CommandGroup>
          </>
        ) : null}

        <CommandSeparator />
        <CommandGroup heading="This book">
          <CommandItem value="contents sidebar toggle" onSelect={() => run(toggleSidebar)}>
            <PanelLeft /> Toggle contents
          </CommandItem>
          <CommandItem value="highlights panel list" onSelect={() => run(onShowHighlights)}>
            <Bookmark /> Highlights
          </CommandItem>
          <CommandItem value="focus mode reading" onSelect={() => run(onToggleFocus)}>
            <Focus /> Focus mode
          </CommandItem>
          <CommandItem value="back shelf library" onSelect={() => run(() => router.push("/"))}>
            <BookOpen /> Back to the shelf
          </CommandItem>
        </CommandGroup>
      </CommandList>
    </CommandDialog>
  );
}
