"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { ArrowLeft, Check, Loader2, Play, RefreshCw, Trash2 } from "lucide-react";
import { toast } from "sonner";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import {
  continueChapter,
  deleteMangaSeries,
  getMangaSeries,
  listChapters,
  setChapterRead,
  setFollowing,
  type MangaChapter,
  type MangaSeries,
} from "@/lib/api";
import { cn } from "@/lib/utils";
import { AppShell } from "@/components/shell/app-shell";
import { AppNav } from "@/components/shell/app-nav";

export default function SeriesPage() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const [series, setSeries] = useState<MangaSeries | null>(null);
  const [chapters, setChapters] = useState<MangaChapter[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(
    async (refresh: boolean) => {
      if (!id) return;
      try {
        const [s, chs] = await Promise.all([
          getMangaSeries(id, refresh),
          listChapters(id, refresh),
        ]);
        setSeries(s);
        setChapters(chs);
        setFailure(null);
      } catch (error) {
        setFailure(error instanceof Error ? error.message : "the series could not be loaded");
      }
    },
    [id],
  );

  useEffect(() => {
    /* eslint-disable react-hooks/set-state-in-effect -- initial fetch on mount */
    void load(false);
    /* eslint-enable react-hooks/set-state-in-effect */
  }, [load]);

  async function toggleFollow() {
    if (!series) return;
    setBusy(true);
    try {
      const updated = await setFollowing(series.id, !series.following);
      setSeries(updated);
      toast.success(updated.following ? `Following ${updated.title}` : `Unfollowed ${updated.title}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "that did not save");
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!series) return;
    if (!window.confirm(`Remove ${series.title} and its reading progress?`)) return;
    setBusy(true);
    try {
      await deleteMangaSeries(series.id);
      router.push("/manga");
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the series was not removed");
      setBusy(false);
    }
  }

  async function toggleRead(chapter: MangaChapter) {
    try {
      const updated = await setChapterRead(chapter.id, !chapter.read);
      setChapters((current) => current.map((c) => (c.id === updated.id ? updated : c)));
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "that did not save");
    }
  }

  async function startReading() {
    if (!series) return;
    try {
      const chapter = await continueChapter(series.id);
      router.push(`/manga/read/${chapter.id}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "no chapter to read yet");
    }
  }

  if (failure) {
    return (
      <AppShell sidebar={<AppNav />} mainLabel="Manga">
        <div className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">
          <p className="text-lg font-medium">This series could not be opened</p>
          <p className="text-sm text-muted-foreground">{failure}</p>
          <Button nativeButton={false} variant="outline" render={<Link href="/manga" />}>
            Back to manga
          </Button>
        </div>
      </AppShell>
    );
  }

  if (!series) {
    return (
      <AppShell sidebar={<AppNav />} mainLabel="Manga">
      <div className="flex w-full flex-col gap-6">
        <Skeleton className="h-64 w-full rounded-md" />
        <Skeleton className="h-8 w-64" />
        <Skeleton className="h-40 w-full" />
      </div>
      </AppShell>
    );
  }

  const tags = [...(series.genres ?? []), ...(series.otherNames ?? [])];

  return (
    <AppShell sidebar={<AppNav />} mainLabel={series.title}>
    <div className="flex w-full flex-col gap-8">
      <header className="flex items-center gap-2">
        <Button nativeButton={false} variant="ghost" size="icon" aria-label="Back to manga" render={<Link href="/manga" />}>
          <ArrowLeft />
        </Button>
        <p className="text-sm text-muted-foreground">Manga</p>
      </header>

      <div className="flex flex-col gap-6 sm:flex-row">
        <div className="relative aspect-[2/3] w-44 shrink-0 overflow-hidden rounded-xl border bg-secondary">
          {series.coverUrl ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={series.coverUrl} alt="" className="absolute inset-0 h-full w-full object-cover" />
          ) : (
            <span className="absolute inset-0 flex items-center justify-center p-4 text-center text-sm text-muted-foreground">
              {series.title}
            </span>
          )}
        </div>
        <div className="flex min-w-0 flex-1 flex-col gap-3">
          <div>
            <h1 className="text-2xl font-semibold tracking-tight">{series.title}</h1>
            <p className="mt-1 text-sm text-muted-foreground">
              {[series.author, series.type, series.status, series.views ? `${series.views} views` : ""]
                .filter(Boolean)
                .join(" · ") || "Unknown author"}
            </p>
          </div>
          {series.description ? (
            <p className="max-w-2xl whitespace-pre-line text-sm leading-relaxed text-foreground/80">
              {series.description}
            </p>
          ) : null}
          {tags.length > 0 ? (
            <div className="flex flex-wrap gap-1.5">
              {tags.slice(0, 20).map((tag) => (
                <Badge key={tag} variant="secondary">
                  {tag}
                </Badge>
              ))}
            </div>
          ) : null}
          <div className="mt-1 flex flex-wrap items-center gap-2">
            <Button onClick={() => void startReading()}>
              <Play /> Continue reading
            </Button>
            <Button variant="outline" onClick={() => void toggleFollow()} disabled={busy}>
              {series.following ? <Check /> : null}
              {series.following ? "Following" : "Follow"}
            </Button>
            <Button
              variant="outline"
              onClick={() => void load(true)}
              disabled={busy}
              aria-label="Refresh from Weeb Central"
            >
              <RefreshCw /> Refresh
            </Button>
            <Button
              variant="ghost"
              onClick={() => void remove()}
              disabled={busy}
              className="text-destructive hover:text-destructive"
              aria-label={`Remove ${series.title}`}
            >
              <Trash2 /> Remove
            </Button>
          </div>
          <p className="text-xs text-muted-foreground">
            {series.chapterCount} chapters · via Weeb Central
          </p>
        </div>
      </div>

      <section aria-labelledby="chapters-heading" className="flex flex-col gap-3">
        <h2
          id="chapters-heading"
          className="text-xs font-medium uppercase tracking-[0.14em] text-muted-foreground"
        >
          Chapters
        </h2>
        {chapters.length === 0 ? (
          <p className="rounded-md border border-dashed px-3 py-10 text-center text-sm text-muted-foreground">
            No chapters yet. Refresh to fetch them from Weeb Central.
          </p>
        ) : (
          <ul className="divide-y rounded-xl border">
            {chapters.map((chapter) => (
              <li key={chapter.id} className="flex items-center gap-3 px-3 py-2.5">
                <button
                  type="button"
                  onClick={() => toggleRead(chapter).catch(() => undefined)}
                  aria-label={chapter.read ? `Mark ${chapter.title} unread` : `Mark ${chapter.title} read`}
                  className={cn(
                    "grid size-6 shrink-0 place-items-center rounded-full border transition-colors",
                    chapter.read
                      ? "border-foreground/60 bg-foreground text-background"
                      : "border-border text-transparent hover:border-foreground/40 hover:text-foreground/40",
                  )}
                >
                  <Check className="size-3.5" />
                </button>
                <button
                  type="button"
                  onClick={() => router.push(`/manga/read/${chapter.id}`)}
                  className="min-w-0 flex-1 text-left"
                >
                  <span className={cn("block truncate text-sm", chapter.read && "text-muted-foreground line-through")}>
                    {chapter.title || `Chapter ${chapter.number}`}
                  </span>
                  <span className="block truncate text-xs text-muted-foreground">
                    {[
                      chapter.scanlator,
                      chapter.lastPageRead >= 0 ? `page ${chapter.lastPageRead + 1}` : "",
                      chapter.dateUpload
                        ? new Date(chapter.dateUpload).toLocaleDateString(undefined, {
                            year: "numeric",
                            month: "short",
                            day: "numeric",
                          })
                        : "",
                    ]
                      .filter(Boolean)
                      .join(" · ") || `Chapter ${chapter.number}`}
                  </span>
                </button>
                {busy ? <Loader2 className="size-4 animate-spin text-muted-foreground" /> : null}
              </li>
            ))}
          </ul>
        )}
      </section>

      {series.relations && series.relations.length > 0 ? (
        <section aria-labelledby="related-heading" className="flex flex-col gap-3">
          <h2
            id="related-heading"
            className="text-xs font-medium uppercase tracking-[0.14em] text-muted-foreground"
          >
            Related
          </h2>
          <ul className="flex flex-col gap-1.5">
            {series.relations.map((rel) => (
              <li key={`${rel.seriesId}-${rel.type}`} className="text-sm text-muted-foreground">
                <span className="font-medium text-foreground">{rel.type}:</span> {rel.title}
              </li>
            ))}
          </ul>
        </section>
      ) : null}
    </div>
    </AppShell>
  );
}
