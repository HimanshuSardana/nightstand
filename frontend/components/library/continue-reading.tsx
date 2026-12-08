"use client";

import { useRouter } from "next/navigation";
import { ArrowRight } from "lucide-react";

import { Button } from "@/components/ui/button";
import { readingPercent, type Book } from "@/lib/api";

// The books you are part-way through, as wide rows above the shelf: the one
// thing a reading app should offer before anything else.
export function ContinueReading({ books }: { books: Book[] }) {
  const router = useRouter();
  if (!books.length) return null;

  return (
    <section aria-labelledby="continue-heading" className="flex flex-col gap-3">
      <h2
        id="continue-heading"
        className="text-xs font-medium uppercase tracking-[0.14em] text-muted-foreground"
      >
        Continue reading
      </h2>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {books.map((book) => {
          const percent = readingPercent(book);
          return (
            <Button
              key={book.id}
              variant="outline"
              onClick={() => router.push(`/book/${book.id}`)}
              className="group h-auto items-start justify-start gap-3 rounded-md border-border/80 bg-card p-3 text-left shadow-none transition hover:-translate-y-0.5 hover:bg-card hover:shadow-[0_10px_30px_-18px_rgb(0_0_0/0.4)] motion-reduce:transform-none"
            >
              {book.coverUrl ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  src={book.coverUrl}
                  alt=""
                  className="h-16 w-11 shrink-0 rounded-sm object-cover"
                  loading="lazy"
                />
              ) : (
                <span className="grid h-16 w-11 shrink-0 place-items-center rounded-sm bg-secondary text-[0.6rem] text-muted-foreground">
                  {book.format}
                </span>
              )}
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium">{book.title}</span>
                <span className="mt-0.5 block truncate text-xs text-muted-foreground">
                  {book.author || "Unknown author"}
                </span>
                <span className="mt-2 flex items-center gap-2">
                  <span className="h-[3px] flex-1 overflow-hidden rounded-full bg-border">
                    <span
                      className="block h-full rounded-full bg-foreground/70"
                      style={{ width: `${percent}%` }}
                    />
                  </span>
                  <span className="text-[0.7rem] tabular-nums text-muted-foreground">
                    {percent}%
                  </span>
                  <ArrowRight className="size-3.5 text-muted-foreground transition-transform group-hover:translate-x-0.5 motion-reduce:transform-none" />
                </span>
              </span>
            </Button>
          );
        })}
      </div>
    </section>
  );
}
