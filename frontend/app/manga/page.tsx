"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ArrowLeft, BookOpen, Check, Loader2 } from "lucide-react";
import { toast } from "sonner";

import { SeriesCard } from "@/components/manga/series-card";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/skeleton";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import {
  followSeries,
  listMangaSeries,
  mangaLatest,
  mangaPopular,
  mangaSearch,
  type MangaBrowseItem,
  type MangaSeries,
} from "@/lib/api";

export default function MangaPage() {
  return (
    <div className="mx-auto flex w-full max-w-6xl flex-col gap-8 px-6 py-8">
      <header className="flex items-center gap-2">
        <Button variant="ghost" size="icon" aria-label="Back to the shelf" render={<Link href="/" />}>
          <ArrowLeft />
        </Button>
        <div>
          <h1 className="text-xl font-semibold tracking-tight">Manga</h1>
          <p className="text-sm text-muted-foreground">
            Follow a series from Weeb Central; chapters stream through this server.
          </p>
        </div>
      </header>

      <Tabs defaultValue="following" className="gap-6">
        <TabsList>
          <TabsTrigger value="following">
            <BookOpen /> Following
          </TabsTrigger>
          <TabsTrigger value="popular">Popular</TabsTrigger>
          <TabsTrigger value="latest">Latest</TabsTrigger>
          <TabsTrigger value="search">Search</TabsTrigger>
        </TabsList>

        <TabsContent value="following">
          <FollowingPanel />
        </TabsContent>
        <TabsContent value="popular">
          <BrowsePanel kind="popular" />
        </TabsContent>
        <TabsContent value="latest">
          <BrowsePanel kind="latest" />
        </TabsContent>
        <TabsContent value="search">
          <MangaSearchPanel />
        </TabsContent>
      </Tabs>
    </div>
  );
}

function FollowingPanel() {
  const [series, setSeries] = useState<MangaSeries[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      setSeries(await listMangaSeries());
      setFailure(null);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "your manga shelf could not be read");
    }
  }, []);

  useEffect(() => {
    /* eslint-disable react-hooks/set-state-in-effect -- initial fetch on mount */
    void load();
    /* eslint-enable react-hooks/set-state-in-effect */
  }, [load]);

  if (failure) {
    return (
      <div className="flex flex-col items-center gap-3 rounded-md border border-dashed py-16 text-center">
        <p className="text-sm text-muted-foreground">{failure}</p>
        <Button variant="outline" onClick={() => void load()}>
          Try again
        </Button>
      </div>
    );
  }

  if (series === null) {
    return (
      <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
        {Array.from({ length: 5 }).map((_, i) => (
          <div key={i} className="flex flex-col gap-3">
            <Skeleton className="aspect-[2/3] w-full rounded-md" />
            <Skeleton className="h-3 w-2/3" />
          </div>
        ))}
      </div>
    );
  }

  if (series.length === 0) {
    return (
      <div className="flex flex-col items-center gap-3 rounded-md border border-dashed py-16 text-center">
        <p className="max-w-sm text-balance text-lg font-medium">No manga followed yet</p>
        <p className="max-w-sm text-sm text-muted-foreground">
          Popular and Latest browse Weeb Central. Opening a series and pressing Follow keeps it here,
          with covers and your place in each chapter.
        </p>
      </div>
    );
  }

  return (
    <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
      {series.map((item) => (
        <SeriesCard key={item.id} series={item} />
      ))}
    </div>
  );
}

function BrowsePanel({ kind }: { kind: "popular" | "latest" }) {
  const router = useRouter();
  const [items, setItems] = useState<MangaBrowseItem[]>([]);
  const [page, setPage] = useState(1);
  const [hasNext, setHasNext] = useState(false);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<string | null>(null);
  const [following, setFollowing] = useState<string | null>(null);
  const [followed, setFollowed] = useState<Record<string, MangaSeries>>({});

  const load = useCallback(
    async (next: number, append: boolean) => {
      setLoading(true);
      setFailure(null);
      try {
        const answer = kind === "popular" ? await mangaPopular(next) : await mangaLatest(next);
        setItems((current) => (append ? [...current, ...answer.items] : answer.items));
        setPage(next);
        setHasNext(answer.hasNext);
      } catch (error) {
        setFailure(error instanceof Error ? error.message : "Weeb Central could not be reached");
      } finally {
        setLoading(false);
      }
    },
    [kind],
  );

  useEffect(() => {
    /* eslint-disable react-hooks/set-state-in-effect -- initial fetch on mount */
    void load(1, false);
    /* eslint-enable react-hooks/set-state-in-effect */
  }, [load]);

  async function follow(item: MangaBrowseItem) {
    setFollowing(item.id);
    try {
      const series = await followSeries(item.id);
      setFollowed((current) => ({ ...current, [item.id]: series }));
      toast.success(`Following ${series.title}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the series was not followed");
    } finally {
      setFollowing(null);
    }
  }

  if (loading && items.length === 0) {
    return (
      <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
        {Array.from({ length: 10 }).map((_, i) => (
          <div key={i} className="flex flex-col gap-3">
            <Skeleton className="aspect-[2/3] w-full rounded-md" />
            <Skeleton className="h-3 w-2/3" />
          </div>
        ))}
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-6">
      {failure ? (
        <p className="rounded-md border border-dashed px-3 py-2 text-sm text-muted-foreground">
          {failure}
        </p>
      ) : null}
      <BrowseGrid
        items={items}
        followed={followed}
        following={following}
        onFollow={(item) => void follow(item)}
        onOpen={(seriesId) => router.push(`/manga/${seriesId}`)}
      />
      {hasNext ? (
        <Button
          variant="outline"
          className="self-center"
          onClick={() => void load(page + 1, true)}
          disabled={loading}
        >
          {loading ? "Loading…" : "More results"}
        </Button>
      ) : null}
    </div>
  );
}

function MangaSearchPanel() {
  const router = useRouter();
  const [query, setQuery] = useState("");
  const [items, setItems] = useState<MangaBrowseItem[]>([]);
  const [page, setPage] = useState(1);
  const [hasNext, setHasNext] = useState(false);
  const [searching, setSearching] = useState(false);
  const [searched, setSearched] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [following, setFollowing] = useState<string | null>(null);
  const [followed, setFollowed] = useState<Record<string, MangaSeries>>({});

  async function run(next = 1, append = false) {
    const trimmed = query.trim();
    if (trimmed.length < 2) {
      toast.error("Search for at least two characters");
      return;
    }
    setSearching(true);
    setFailure(null);
    try {
      const answer = await mangaSearch(trimmed, next);
      setItems((current) => (append ? [...current, ...answer.items] : answer.items));
      setPage(next);
      setHasNext(answer.hasNext);
      setSearched(true);
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "Weeb Central could not be searched");
    } finally {
      setSearching(false);
    }
  }

  async function follow(item: MangaBrowseItem) {
    setFollowing(item.id);
    try {
      const series = await followSeries(item.id);
      setFollowed((current) => ({ ...current, [item.id]: series }));
      toast.success(`Following ${series.title}`);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the series was not followed");
    } finally {
      setFollowing(null);
    }
  }

  return (
    <div className="flex flex-col gap-6">
      <form
        className="flex gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          void run(1, false);
        }}
      >
        <Input
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="Search manga on Weeb Central"
          aria-label="Search manga"
          className="flex-1"
          autoFocus
        />
        <Button type="submit" disabled={searching}>
          {searching ? <Loader2 className="animate-spin" /> : null}
          Search
        </Button>
      </form>

      {failure ? (
        <p className="rounded-md border border-dashed px-3 py-2 text-sm text-muted-foreground">
          {failure}
        </p>
      ) : null}

      {searched && !searching && items.length === 0 && !failure ? (
        <p className="rounded-md border border-dashed px-3 py-10 text-center text-sm text-muted-foreground">
          Nothing found for “{query.trim()}”.
        </p>
      ) : null}

      <BrowseGrid
        items={items}
        followed={followed}
        following={following}
        onFollow={(item) => void follow(item)}
        onOpen={(seriesId) => router.push(`/manga/${seriesId}`)}
      />

      {hasNext ? (
        <Button
          variant="outline"
          className="self-center"
          onClick={() => void run(page + 1, true)}
          disabled={searching}
        >
          {searching ? "Loading…" : "More results"}
        </Button>
      ) : null}

      <p className="text-center text-xs text-muted-foreground">
        Results come from Weeb Central (the Keiyoushi Mihon extension&apos;s source), fetched by this server.
      </p>
    </div>
  );
}

function BrowseGrid({
  items,
  followed,
  following,
  onFollow,
  onOpen,
}: {
  items: MangaBrowseItem[];
  followed: Record<string, MangaSeries>;
  following: string | null;
  onFollow: (item: MangaBrowseItem) => void;
  onOpen: (seriesId: string) => void;
}) {
  if (items.length === 0) return null;
  return (
    <div className="grid grid-cols-2 gap-x-6 gap-y-10 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-5">
      {items.map((item) => {
        const series = followed[item.id];
        return (
          <article key={item.id} className="group flex flex-col gap-3">
            <button
              type="button"
              onClick={() => onOpen(series?.id ?? item.id)}
              className="relative aspect-[2/3] w-full overflow-hidden rounded-md border bg-secondary text-left shadow-[0_1px_2px_rgb(0_0_0/0.05)] transition duration-200 ease-out hover:-translate-y-0.5 hover:shadow-[0_10px_30px_-12px_rgb(0_0_0/0.35)] focus-visible:ring-3 focus-visible:ring-ring/50 focus-visible:outline-none motion-reduce:transform-none motion-reduce:transition-none"
              aria-label={`Open ${item.title}`}
            >
              {item.thumbnailUrl ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  src={item.thumbnailUrl}
                  alt=""
                  className="absolute inset-0 h-full w-full object-cover"
                  loading="lazy"
                />
              ) : (
                <span className="absolute inset-0 flex items-center justify-center p-5 text-center text-sm leading-snug text-muted-foreground">
                  {item.title}
                </span>
              )}
              <span className="pointer-events-none absolute inset-0 rounded-md ring-1 ring-inset ring-black/5 dark:ring-white/10" />
              <Badge className="absolute right-2 bottom-2" variant="secondary">
                Manga
              </Badge>
            </button>
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <h3 className="truncate text-[0.95rem] font-medium leading-snug tracking-tight">
                  {item.title}
                </h3>
                <p className="truncate text-sm text-muted-foreground">{item.type || "Weeb Central"}</p>
              </div>
              {series ? (
                <Button variant="outline" size="sm" onClick={() => onOpen(series.id)}>
                  <Check /> Following
                </Button>
              ) : (
                <Button
                  size="sm"
                  onClick={() => onFollow(item)}
                  disabled={following === item.id}
                  aria-label={`Follow ${item.title}`}
                >
                  {following === item.id ? <Loader2 className="animate-spin" /> : null}
                  {following === item.id ? "Adding…" : "Follow"}
                </Button>
              )}
            </div>
          </article>
        );
      })}
    </div>
  );
}
