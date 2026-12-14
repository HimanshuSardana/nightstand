"use client";

import { useRouter } from "next/navigation";

import type { MangaSeries } from "@/lib/api";
import { mangaChip } from "@/components/library/continue-reading";
import { coverButtonClass } from "@/lib/cover";

export function SeriesCard({ series }: { series: MangaSeries }) {
  const router = useRouter();
  return (
    <article className="group flex flex-col gap-3">
      <button
        type="button"
        onClick={() => router.push(`/manga/${series.id}`)}
        className={coverButtonClass}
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
        <span className="pointer-events-none absolute inset-0 rounded-xl ring-1 ring-inset ring-black/5 dark:ring-white/10" />
        <span className={`absolute bottom-2 left-2 rounded-full px-1.5 py-px text-[11px] font-medium ${mangaChip}`}>
          Manga
        </span>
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
