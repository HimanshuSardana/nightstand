"use client";

import { useRouter } from "next/navigation";
import {
  BookOpen,
  CheckCircle2,
  FileText,
  LibraryBig,
  Plus,
  type LucideIcon,
} from "lucide-react";

import { motion, useReducedMotion } from "motion/react";

import type { Book, MangaSeries } from "@/lib/api";
import { navRowClass } from "@/components/shell/nav-row";

export type ShelfView = "all" | "progress" | "pdf" | "epub" | "finished" | "manga";

const VIEWS: { id: ShelfView; label: string; icon: LucideIcon }[] = [
  { id: "all", label: "Shelf", icon: LibraryBig },
  { id: "progress", label: "In progress", icon: BookOpen },
  { id: "finished", label: "Finished", icon: CheckCircle2 },
];

function NavRow({
  active,
  onClick,
  icon: Icon,
  label,
  count,
  reduceMotion,
}: {
  active?: boolean;
  onClick: () => void;
  icon: LucideIcon;
  label: string;
  count?: number;
  reduceMotion?: boolean;
}) {
  return (
    <motion.div layout transition={reduceMotion ? { duration: 0 } : { type: "spring", duration: 0.28, bounce: 0 }}>
    <button
      type="button"
      onClick={onClick}
      aria-current={active ? "page" : undefined}
      className={navRowClass(!!active)}
    >
      {active ? (
        <motion.span
          layoutId="sidebar-active-pill"
          aria-hidden
          className="absolute inset-0 rounded-lg bg-black/10 dark:bg-white/10"
          transition={reduceMotion ? { duration: 0 } : { type: "spring", duration: 0.32, bounce: 0 }}
        />
      ) : null}
      <Icon className="relative z-10 size-4 shrink-0" />
      <span className="relative z-10 flex-1 truncate">{label}</span>
      {count !== undefined ? (
        <span className="relative z-10 text-xs tabular-nums text-zinc-600 dark:text-zinc-500">{count}</span>
      ) : null}
    </button>
    </motion.div>
  );
}

export function Sidebar({
  view,
  onView,
  books,
  manga,
  onAddBook,
}: {
  view: ShelfView;
  onView: (view: ShelfView) => void;
  books: Book[];
  manga: MangaSeries[];
  onAddBook: () => void;
}) {
  const router = useRouter();
  const reduceMotion = useReducedMotion();
  const recent = [...books]
    .sort((a, b) => (b.updatedAt ?? "").localeCompare(a.updatedAt ?? ""))
    .slice(0, 3);

  return (
    <aside className="hidden w-60 shrink-0 flex-col gap-5 overflow-y-auto px-4 pt-1 pb-4 lg:flex">
      <motion.nav layout aria-label="Shelf views" className="flex flex-col gap-0.5">
        {VIEWS.map((item) => (
          <NavRow
            key={item.id}
            icon={item.icon}
            label={item.label}
            active={view === item.id}
            onClick={() => onView(item.id)}
            reduceMotion={reduceMotion ?? false}
          />
        ))}
        <NavRow
          icon={BookOpen}
          label="Manga"
          count={manga.length}
          active={view === "manga"}
          onClick={() => onView("manga")}
          reduceMotion={reduceMotion ?? false}
        />
        <NavRow icon={Plus} label="Add a book" onClick={onAddBook} reduceMotion={reduceMotion ?? false} />
      </motion.nav>

      {recent.length ? (
        <div className="flex flex-col gap-1">
          <h2 className="px-2.5 text-[13px] font-medium text-zinc-600 dark:text-zinc-500">Recent</h2>
          {recent.map((book) => (
            <button
              key={book.id}
              type="button"
              onClick={() => router.push(`/book/${book.id}`)}
              className="flex items-center gap-2.5 rounded-lg px-2.5 py-[7px] text-left text-sm text-zinc-400 transition-colors hover:bg-white/5 hover:text-zinc-100 focus-visible:ring-2 focus-visible:ring-black/35 dark:focus-visible:ring-white/40 focus-visible:outline-none motion-reduce:transition-none"
            >
              {book.coverUrl ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img src={book.coverUrl} alt="" className="h-7 w-5 shrink-0 rounded-[3px] object-cover" loading="lazy" />
              ) : (
                <FileText className="size-4 shrink-0" />
              )}
              <span className="truncate">{book.title}</span>
            </button>
          ))}
        </div>
      ) : null}


    </aside>
  );
}
