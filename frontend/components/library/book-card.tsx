"use client";

import { useRouter } from "next/navigation";
import { BookOpen, MoreHorizontal, Pencil, Trash2 } from "lucide-react";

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
    <div className="group flex flex-col gap-3">
      <button
        type="button"
        onClick={() => router.push(`/book/${book.id}`)}
        className="relative aspect-[2/3] w-full overflow-hidden rounded-lg border bg-muted text-left shadow-sm transition hover:shadow-md focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
        aria-label={`Open ${book.title}`}
      >
        {book.coverUrl ? (
          // The cover is served by the api through the same origin.
          // eslint-disable-next-line @next/next/no-img-element
          <img
            src={book.coverUrl}
            alt=""
            className="absolute inset-0 h-full w-full object-cover"
            loading="lazy"
          />
        ) : (
          <span className="absolute inset-0 flex items-center justify-center p-4 text-center text-sm text-muted-foreground">
            {book.title}
          </span>
        )}
        <Badge className="absolute right-2 bottom-2 uppercase" variant="secondary">
          {book.format}
        </Badge>
      </button>

      <div className="flex items-start justify-between gap-1">
        <div className="min-w-0">
          <h2 className="truncate font-medium leading-tight">{book.title}</h2>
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
                className="-mt-1 shrink-0"
                aria-label="Book actions"
              >
                <MoreHorizontal />
              </Button>
            }
          />
          <DropdownMenuContent align="end">
            <DropdownMenuItem onClick={() => router.push(`/book/${book.id}`)}>
              <BookOpen /> Read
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

      <div className="flex items-center gap-2">
        <div
          className="h-1.5 flex-1 overflow-hidden rounded-full bg-muted"
          role="progressbar"
          aria-valuenow={percent}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-label={`${book.title} progress`}
        >
          <div className="h-full rounded-full bg-primary" style={{ width: `${percent}%` }} />
        </div>
        <span className="w-20 shrink-0 text-right text-xs tabular-nums text-muted-foreground">
          {percent > 0 ? `${percent}%` : "Not started"}
        </span>
      </div>
      <p className="-mt-1 text-xs text-muted-foreground">{formatBytes(book.size)}</p>
    </div>
  );
}
