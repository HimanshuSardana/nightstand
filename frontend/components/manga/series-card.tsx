"use client";

import { useRouter } from "next/navigation";

import { Badge } from "@/components/ui/badge";
import type { MangaSeries } from "@/lib/api";

export function SeriesCard({ series }: { series: MangaSeries }) {
  const router = useRouter();
  return (
    <article className="group flex flex-col gap-3">
      <button
        type="button"
        onClick={() => router.push(`/manga/${series.id}`)}
        className="relative aspect-[2/3] w-full overflow-hidden rounded-md border bg-secondary text-left shadow-[0_1px_2px_rgb(0_0_0/0.05)] transition duration-200 ease-out hover:-translate-y-0.5 hover:shadow-[0_10px_30px_-12px_rgb(0_0_0/0.35)] focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none motion-reduce:transform-none motion-reduce:transition-none"
        aria-label={`Open ${series.title}`}
      >
        {series.coverUrl ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img
            src={series.coverUrl}
            alt=""
            className="absolute inset-0 h-full w-full object-cover"
            loading="lazy"
          />
        ) : (
          <span className="absolute inset-0 flex items-center justify-center p-5 text-center text-sm leading-snug text-muted-foreground">
            {series.title}
          </span>
        )}
        <span className="pointer-events-none absolute inset-0 rounded-md ring-1 ring-inset ring-black/5 dark:ring-white/10" />
        <Badge className="absolute right-2 bottom-2" variant="secondary">
          Manga
        </Badge>
      </button>
      <div className="min-w-0">
        <h3 className="truncate text-[0.95rem] font-medium leading-snug tracking-tight">
          <button
            type="button"
            className="text-left hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring/50"
            onClick={() => router.push(`/manga/${series.id}`)}
          >
            {series.title}
          </button>
        </h3>
        <p className="truncate text-sm text-muted-foreground">
          {series.author || series.type || "Unknown author"}
        </p>
        <p className="mt-0.5 text-xs tabular-nums text-muted-foreground">
          {series.chapterCount} {series.chapterCount === 1 ? "chapter" : "chapters"}
          {series.status ? ` · ${series.status}` : ""}
        </p>
      </div>
    </article>
  );
}
