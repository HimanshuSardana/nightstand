"use client";

import { useEffect, useState, type ComponentProps, type KeyboardEvent, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { BookOpen, Monitor, Moon, Plus, RefreshCw, Sun } from "lucide-react";
import { useTheme } from "@/components/theme-provider";
import { AnimatePresence, motion, useReducedMotion } from "motion/react";

import {
  CommandDialog,
  CommandInput,
  CommandItem,
  CommandList,
  CommandShortcut,
} from "@/components/ui/command";
import { readingPercent, type Book } from "@/lib/api";
import { cn } from "@/lib/utils";
import { animateThemeSwitch } from "@/lib/theme-transition";

/* One flat list of rows (headings included) under a single AnimatePresence:
   typing filters rows out through exit, survivors FLIP up via layout.
   Selection is ours (cmdk's own picks the first row in the DOM, which during
   popLayout exit is a fading ghost), so highlight and keys are manual. */
function AnimatedRow({
  delay = 0,
  onHover,
  children,
}: {
  delay?: number;
  onHover?: () => void;
  children: ReactNode;
}) {
  const reduceMotion = useReducedMotion();
  return (
    <motion.div
      layout
      onMouseEnter={onHover}
      initial={reduceMotion ? false : { opacity: 0, y: 6, scale: 0.98 }}
      animate={{ opacity: 1, y: 0, scale: 1 }}
      exit={{ opacity: 0, y: -4, scale: 0.98 }}
      transition={{
        duration: reduceMotion ? 0 : 0.18,
        delay: reduceMotion ? 0 : delay,
        ease: [0.23, 1, 0.32, 1],
        layout: { duration: reduceMotion ? 0 : 0.22, ease: [0.32, 0.72, 0, 1] },
      }}
    >
      {children}
    </motion.div>
  );
}

function AnimatedItem({
  delay = 0,
  selected = false,
  onHover,
  children,
  ...itemProps
}: { delay?: number; selected?: boolean; onHover?: () => void } & ComponentProps<
  typeof CommandItem
>) {
  return (
    <AnimatedRow delay={delay} onHover={onHover}>
      <CommandItem
        {...itemProps}
        className={cn(selected && "bg-muted text-foreground")}
      >
        {children}
      </CommandItem>
    </AnimatedRow>
  );
}

function GroupHeading({ children }: { children: ReactNode }) {
  return (
    <div className="px-2 pt-2.5 pb-1.5 text-xs font-medium text-muted-foreground">
      {children}
    </div>
  );
}

const THEMES = [
  { value: "light", label: "Light", icon: Sun },
  { value: "dark", label: "Dark", icon: Moon },
  { value: "system", label: "System", icon: Monitor },
] as const;

function matches(text: string, needle: string) {
  if (!needle) return true;
  const haystack = text.toLowerCase();
  return needle.split(/\s+/).every((word) => haystack.includes(word));
}

type Entry = { id: string; text: string; run: () => void };

export function CommandPalette({
  open,
  onOpenChange,
  books,
  onAddBook,
  onRefresh,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  books: Book[] | null;
  onAddBook: () => void;
  onRefresh: () => void;
}) {
  const router = useRouter();
  const { theme, setTheme } = useTheme();
  const [query, setQuery] = useState("");
  const [selectedId, setSelectedId] = useState<string>("add a book upload");

  function run(action: () => void) {
    onOpenChange(false);
    action();
  }

  const allEntries: Entry[] = [
    { id: "add a book upload", text: "add a book upload", run: () => run(onAddBook) },
    { id: "refresh reload the shelf", text: "refresh reload the shelf", run: () => run(onRefresh) },
    ...THEMES.map((option) => ({
      id: `theme-${option.value}`,
      text: `theme appearance ${option.label}`,
      run: () => {
        onOpenChange(false);
        animateThemeSwitch(window.innerWidth / 2, window.innerHeight * 0.18, () =>
          setTheme(option.value),
        );
      },
    })),
    ...(books ?? []).map((book) => ({
      id: book.id,
      text: `${book.title} ${book.author}`,
      run: () => run(() => router.push(`/book/${book.id}`)),
    })),
  ];

  const needle = query.trim().toLowerCase();
  const visible = allEntries.filter((entry) => matches(entry.text, needle));
  const shelfCommands = allEntries
    .slice(0, 2)
    .filter((entry) => matches(entry.text, needle));
  const themeCommands = THEMES.filter((option) =>
    matches(`theme appearance ${option.label}`, needle),
  );
  const bookCommands = (books ?? []).filter((book) =>
    matches(`${book.title} ${book.author}`, needle),
  );

  // Clear the search every time the palette opens, however it was opened.
  useEffect(() => {
    if (open) {
      /* eslint-disable react-hooks/set-state-in-effect -- reset palette state on open */
      setQuery("");
      setSelectedId("add a book upload");
      /* eslint-enable react-hooks/set-state-in-effect */
    }
  }, [open]);

  function handleValueChange(next: string) {
    setQuery(next);
    const n = next.trim().toLowerCase();
    setSelectedId(allEntries.find((entry) => matches(entry.text, n))?.id ?? "");
  }

  function handleKeyDown(event: KeyboardEvent) {
    if (event.nativeEvent.isComposing) return;
    const index = visible.findIndex((entry) => entry.id === selectedId);
    const move = (next: number) => {
      const clamped = Math.max(0, Math.min(visible.length - 1, next));
      setSelectedId(visible[clamped]?.id ?? "");
    };
    switch (event.key) {
      case "ArrowDown":
        event.preventDefault();
        event.stopPropagation();
        move(index < 0 ? 0 : index + 1);
        break;
      case "ArrowUp":
        event.preventDefault();
        event.stopPropagation();
        move(index < 0 ? 0 : index - 1);
        break;
      case "Home":
        event.preventDefault();
        event.stopPropagation();
        move(0);
        break;
      case "End":
        event.preventDefault();
        event.stopPropagation();
        move(visible.length - 1);
        break;
      case "Enter": {
        const entry = visible[index];
        if (entry) {
          event.preventDefault();
          event.stopPropagation();
          entry.run();
        }
        break;
      }
      default:
        break;
    }
  }

  return (
    <CommandDialog
      open={open}
      onOpenChange={onOpenChange}
      title="Find a book"
      description="Search the shelf, or run a command."
      className="top-[10vh] sm:top-[12vh]"
      shouldFilter={false}
    >
      <div className="flex min-h-0 flex-1 flex-col" onKeyDownCapture={handleKeyDown}>
      <CommandInput
        placeholder="Search books or type a command…"
        value={query}
        onValueChange={handleValueChange}
      />
      <CommandList
        className="px-1 pb-1 [&_[data-selected='true']]:bg-transparent!"
      >
        <AnimatePresence mode="popLayout">
          {shelfCommands.length > 0 ? (
            <AnimatedRow key="heading-shelf">
              <GroupHeading>Shelf</GroupHeading>
            </AnimatedRow>
          ) : null}
          {shelfCommands.map((command, index) => (
            <AnimatedItem
              key={command.id}
              value={command.text}
              delay={index * 0.03}
              selected={command.id === selectedId}
              onHover={() => setSelectedId(command.id)}
              onSelect={() => command.run()}
            >
              {command.id.includes("refresh") ? <RefreshCw /> : <Plus />} {command.id.includes("refresh") ? "Refresh the shelf" : "Add a book"}
            </AnimatedItem>
          ))}
          {themeCommands.length > 0 ? (
            <AnimatedRow key="heading-appearance" delay={0.05}>
              <GroupHeading>Appearance</GroupHeading>
            </AnimatedRow>
          ) : null}
          {themeCommands.map((option, index) => (
            <AnimatedItem
              key={option.value}
              value={`theme appearance ${option.label}`}
              data-checked={theme === option.value}
              delay={0.06 + index * 0.03}
              selected={`theme-${option.value}` === selectedId}
              onHover={() => setSelectedId(`theme-${option.value}`)}
              onSelect={() =>
                allEntries.find((entry) => entry.id === `theme-${option.value}`)?.run()
              }
            >
              <option.icon />
              {option.label} theme
            </AnimatedItem>
          ))}
          {bookCommands.length > 0 ? (
            <AnimatedRow key="heading-books" delay={0.1}>
              <GroupHeading>Books</GroupHeading>
            </AnimatedRow>
          ) : null}
          {bookCommands.map((book, index) => (
            <AnimatedItem
              key={book.id}
              value={`${book.title} ${book.author}`}
              delay={Math.min(0.12 + index * 0.02, 0.3)}
              selected={book.id === selectedId}
              onHover={() => setSelectedId(book.id)}
              onSelect={() => run(() => router.push(`/book/${book.id}`))}
            >
              <BookOpen />
              <span className="truncate">{book.title}</span>
              <span className="truncate text-xs text-muted-foreground">{book.author}</span>
              <CommandShortcut>{readingPercent(book)}%</CommandShortcut>
            </AnimatedItem>
          ))}
        </AnimatePresence>
        {query && visible.length === 0 ? (
          <p className="py-6 text-center text-sm">Nothing matches that.</p>
        ) : null}
      </CommandList>
      </div>
    </CommandDialog>
  );
}
