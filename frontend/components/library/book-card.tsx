"use client";

import { useRouter } from "next/navigation";
import { ArrowRight, MoreHorizontal, Pencil, Trash2 } from "lucide-react";

import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { formatBytes, readingPercent, type Book } from "@/lib/api";
import { formatChip } from "@/components/library/continue-reading";
import { coverButtonClass } from "@/lib/cover";

export function BookCard({
  book,
  onEdit,
  onDelete,
}: {
  book: Book;
  onEdit: () => void;
  onDelete: () => void;
}) {
  const router = useRouter();
  const percent = readingPercent(book);

  return (
    <article className="group flex flex-col gap-3">
      <button
        type="button"
        onClick={() => router.push(`/book/${book.id}`)}
        className={coverButtonClass}
        aria-label={`Open ${book.title}`}
      >
        {book.coverUrl ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img
            src={book.coverUrl}
            alt=""
            className="absolute inset-0 h-full w-full object-cover"
            loading="lazy"
          />
        ) : (
          <span className="absolute inset-0 flex items-center justify-center p-5 text-center text-sm leading-snug text-muted-foreground">
            {book.title}
          </span>
        )}
        <span className="pointer-events-none absolute inset-0 rounded-xl ring-1 ring-inset ring-black/5 dark:ring-white/10" />
        <span
          className={`absolute bottom-2 left-2 rounded-full px-1.5 py-px text-[11px] font-medium ${formatChip(book.format)}`}
        >
          {book.format.toUpperCase()}
        </span>
      </button>

      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <h3 className="truncate text-[0.95rem] font-medium leading-snug tracking-tight">
            <button
              type="button"
              className="text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring/50"
              onClick={() => router.push(`/book/${book.id}`)}
            >
              {book.title}
            </button>
          </h3>
          <p className="truncate text-sm text-muted-foreground">
            {book.author || "Unknown author"}
          </p>
        </div>
        <DropdownMenu>
          <DropdownMenuTrigger
            render={
              <Button
                variant="ghost"
                size="icon"
                className="-mt-1 -mr-2 shrink-0 text-muted-foreground"
                aria-label={`Actions for ${book.title}`}
              >
                <MoreHorizontal />
              </Button>
            }
          />
          <DropdownMenuContent align="end">
            <DropdownMenuItem onClick={() => router.push(`/book/${book.id}`)}>
              <ArrowRight /> Continue
            </DropdownMenuItem>
            <DropdownMenuItem onClick={onEdit}>
              <Pencil /> Edit details
            </DropdownMenuItem>
            <DropdownMenuItem variant="destructive" onClick={onDelete}>
              <Trash2 /> Delete
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>

      <div className="flex items-center gap-3">
        <div
          className="h-[3px] flex-1 overflow-hidden rounded-full bg-border"
          role="progressbar"
          aria-valuenow={percent}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-label={`${book.title} progress`}
        >
          <div
            className="h-full w-full origin-left rounded-full bg-foreground/70 transition-transform duration-200 ease-out motion-reduce:transition-none"
            style={{ transform: `scaleX(${percent / 100})` }}
          />
        </div>
        <span className="shrink-0 text-xs tabular-nums text-muted-foreground">
          {percent > 0 ? `${percent}%` : formatBytes(book.size)}
        </span>
      </div>
    </article>
  );
}
