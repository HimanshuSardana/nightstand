"use client";

import { useEffect, useState } from "react";
import { toast } from "sonner";

import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Textarea } from "@/components/ui/textarea";
import {
  HIGHLIGHT_COLORS,
  deleteHighlight,
  updateHighlight,
  type Highlight,
  type HighlightColor,
} from "@/lib/api";
import { highlightTint } from "@/lib/highlight-tint";
import { cn } from "@/lib/utils";

export function HighlightSheet({
  highlight,
  onOpenChange,
  onChanged,
  onDeleted,
}: {
  highlight: Highlight | null;
  onOpenChange: (open: boolean) => void;
  onChanged: (highlight: Highlight) => void;
  onDeleted: (highlight: Highlight) => void;
}) {
  const [note, setNote] = useState("");
  const [color, setColor] = useState<HighlightColor>("yellow");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!highlight) return;
    setNote(highlight.note);
    setColor(highlight.color);
  }, [highlight]);

  async function pick(next: HighlightColor) {
    if (!highlight || next === color) return;
    setColor(next);
    try {
      const updated = await updateHighlight(highlight.id, { color: next });
      onChanged(updated);
    } catch (error) {
      setColor(color);
      toast.error(error instanceof Error ? error.message : "the colour was not saved");
    }
  }

  async function done() {
    if (!highlight) return;
    const value = note.trim();
    if (value === highlight.note) {
      onOpenChange(false);
      return;
    }
    setBusy(true);
    try {
      const updated = await updateHighlight(highlight.id, { note: value });
      onChanged(updated);
      onOpenChange(false);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the note was not saved");
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!highlight) return;
    try {
      await deleteHighlight(highlight.id);
      onDeleted(highlight);
      onOpenChange(false);
      toast.success("Highlight deleted");
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the highlight was not deleted");
    }
  }

  return (
    <Dialog open={highlight !== null} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Highlight</DialogTitle>
          <DialogDescription className="line-clamp-3">“{highlight?.text}”</DialogDescription>
        </DialogHeader>

        <div className="flex gap-2" role="radiogroup" aria-label="Highlight colour">
          {HIGHLIGHT_COLORS.map((option) => (
            <button
              key={option}
              type="button"
              role="radio"
              aria-checked={option === color}
              aria-label={option}
              onClick={() => void pick(option)}
              className={cn(
                "size-7 rounded-full border transition-[background-color,border-color,transform] duration-150 active:scale-90 motion-reduce:transition-none",
                option === color && "ring-2 ring-ring ring-offset-2 ring-offset-background",
              )}
              style={{ background: highlightTint(option) }}
            />
          ))}
        </div>

        <Textarea
          aria-label="Note"
          placeholder="Add a note (optional)"
          rows={3}
          value={note}
          onChange={(event) => setNote(event.target.value)}
        />

        <DialogFooter className="justify-between sm:justify-between">
          <Button variant="ghost" className="text-destructive" onClick={() => void remove()}>
            Delete
          </Button>
          <Button onClick={() => void done()} disabled={busy}>
            {busy ? "Saving…" : "Done"}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
