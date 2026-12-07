"use client";

import { Trash2 } from "lucide-react";
import { toast } from "sonner";

import { Button } from "@/components/ui/button";
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet";
import { deleteHighlight, type Highlight } from "@/lib/api";
import { highlightTint } from "@/lib/highlight-tint";

export function HighlightsPanel({
  open,
  onOpenChange,
  highlights,
  onJump,
  onDeleted,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  highlights: Highlight[];
  onJump: (highlight: Highlight) => void;
  onDeleted: (highlight: Highlight) => void;
}) {
  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="w-full gap-0 sm:max-w-sm">
        <SheetHeader>
          <SheetTitle>Highlights</SheetTitle>
          <SheetDescription>
            {highlights.length === 0
              ? "Select text in a book to keep it here."
              : `${highlights.length} saved`}
          </SheetDescription>
        </SheetHeader>

        <ul className="flex-1 divide-y overflow-y-auto px-4">
          {highlights.map((highlight) => (
            <li key={highlight.id} className="flex items-start gap-2 py-3">
              <button
                type="button"
                className="flex flex-1 items-start gap-3 text-left"
                onClick={() => {
                  onOpenChange(false);
                  onJump(highlight);
                }}
              >
                <span
                  className="mt-1.5 size-2.5 shrink-0 rounded-full"
                  style={{ background: highlightTint(highlight.color) }}
                />
                <span className="min-w-0">
                  <span className="line-clamp-2 text-sm">{highlight.text}</span>
                  {highlight.note ? (
                    <span className="mt-1 block line-clamp-2 text-xs text-muted-foreground">
                      {highlight.note}
                    </span>
                  ) : null}
                </span>
              </button>
              <Button
                variant="ghost"
                size="icon"
                aria-label="Delete highlight"
                className="text-muted-foreground"
                onClick={async () => {
                  try {
                    await deleteHighlight(highlight.id);
                    onDeleted(highlight);
                  } catch (error) {
                    toast.error(
                      error instanceof Error ? error.message : "the highlight was not deleted",
                    );
                  }
                }}
              >
                <Trash2 />
              </Button>
            </li>
          ))}
        </ul>
      </SheetContent>
    </Sheet>
  );
}
