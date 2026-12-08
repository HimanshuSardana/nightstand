"use client";

import { useRouter } from "next/navigation";
import { ArrowRight, MoreHorizontal, Pencil, Trash2 } from "lucide-react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { formatBytes, readingPercent, type Book } from "@/lib/api";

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
        className="relative aspect-[2/3] w-full overflow-hidden rounded-md border bg-secondary text-left shadow-[0_1px_2px_rgb(0_0_0/0.05)] transition duration-200 ease-out hover:-translate-y-0.5 hover:shadow-[0_10px_30px_-12px_rgb(0_0_0/0.35)] focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none motion-reduce:transform-none motion-reduce:transition-none"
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
        <span className="pointer-events-none absolute inset-0 rounded-md ring-1 ring-inset ring-black/5 dark:ring-white/10" />
        <Badge
          className="absolute right-2 bottom-2 uppercase tracking-wide"
          variant="secondary"
        >
          {book.format}
        </Badge>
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
            className="h-full rounded-full bg-foreground/70 transition-[width] duration-500 motion-reduce:transition-none"
            style={{ width: `${percent}%` }}
          />
        </div>
        <span className="shrink-0 text-xs tabular-nums text-muted-foreground">
          {percent > 0 ? `${percent}%` : formatBytes(book.size)}
        </span>
      </div>
    </article>
  );
}
