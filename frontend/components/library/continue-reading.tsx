"use client";

import { useRouter } from "next/navigation";
import { Check } from "lucide-react";

import { readingPercent, type Book } from "@/lib/api";
import { cn } from "@/lib/utils";

const RING_COLOURS = ["#f59e0b", "#ef4444", "#3b82f6", "#10b981", "#f97316", "#14b8a6"];

function ringColour(title: string): string {
  let hash = 0;
  for (const ch of title) hash = (hash * 31 + ch.charCodeAt(0)) >>> 0;
  return RING_COLOURS[hash % RING_COLOURS.length];
}

export const mangaChip =
  "bg-amber-100 text-amber-800 dark:bg-amber-400/15 dark:text-amber-200";

export function formatChip(format: Book["format"]) {
  return format === "pdf"
    ? "bg-rose-100 text-rose-700 dark:bg-rose-400/15 dark:text-rose-300"
    : "bg-emerald-100 text-emerald-800 dark:bg-emerald-400/15 dark:text-emerald-300";
}

function ProgressRing({ percent, colour }: { percent: number; colour: string }) {
  const r = 8;
  const c = 2 * Math.PI * r;
  return (
    <svg viewBox="0 0 22 22" className="size-[22px] shrink-0" aria-hidden>
      <circle cx="11" cy="11" r={r} fill="none" strokeWidth="2.5" className="stroke-border" />
      <circle
        cx="11"
        cy="11"
        r={r}
        fill="none"
        stroke={colour}
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeDasharray={c}
        strokeDashoffset={c * (1 - percent / 100)}
        transform="rotate(-90 11 11)"
      />
    </svg>
  );
}

function dayLabel(iso?: string): string {
  if (!iso) return "";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "";
  return date.toLocaleDateString("en-GB", { weekday: "short", day: "numeric", month: "short" });
}

function AgendaRow({ book, done }: { book: Book; done?: boolean }) {
  const router = useRouter();
  const percent = readingPercent(book);
  return (
    <button
      type="button"
      onClick={() => router.push(`/book/${book.id}`)}
      className="group flex w-full items-start gap-3 rounded-lg px-2 py-2 text-left transition-colors hover:bg-muted/60 focus-visible:ring-2 focus-visible:ring-ring/60 focus-visible:outline-none motion-reduce:transition-none"
      aria-label={`Open ${book.title}`}
    >
      {done ? (
        <span className="mt-0.5 grid size-[22px] shrink-0 place-items-center rounded-full bg-foreground text-background">
          <Check className="size-3" strokeWidth={3} />
        </span>
      ) : (
        <span className="mt-0.5">
          <ProgressRing percent={percent} colour={ringColour(book.title)} />
        </span>
      )}
      <span className="min-w-0 flex-1">
        <span
          className={cn(
            "block truncate text-[15px] font-medium tracking-tight",
            done && "text-muted-foreground line-through decoration-muted-foreground/50",
          )}
        >
          {book.title}
        </span>
        <span className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-[13px] text-muted-foreground">
          <span>
            {dayLabel(book.progress.updatedAt)}
            {book.progress.updatedAt ? " · " : ""}
            {done ? "Finished" : `${percent}% read`}
          </span>
          <span
            className={cn(
              "inline-flex rounded-full px-1.5 py-px text-[11px] font-medium",
              formatChip(book.format),
            )}
          >
            {book.format.toUpperCase()}
          </span>
          {book.author ? <span className="truncate">{book.author}</span> : null}
        </span>
      </span>
    </button>
  );
}

/* The in-progress books as the day's list, finished ones struck through below:
   open one and you are back on its page. */
export function ReadingAgenda({ books, finished }: { books: Book[]; finished: Book[] }) {
  if (!books.length && !finished.length) return null;
  return (
    <section aria-labelledby="agenda-heading" className="flex flex-col gap-1">
      <h2 id="agenda-heading" className="px-2 text-[13px] font-medium text-muted-foreground">
        {books.length ? "Continue reading" : "Finished"}
      </h2>
      {books.map((book) => (
        <AgendaRow key={book.id} book={book} />
      ))}
      {finished.length ? (
        <div className="mt-3 flex flex-col gap-1">
          <h3 className="px-2 text-[13px] font-medium text-muted-foreground">Finished</h3>
          {finished.map((book) => (
            <AgendaRow key={book.id} book={book} done />
          ))}
        </div>
      ) : null}
    </section>
  );
}
