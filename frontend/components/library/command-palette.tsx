"use client";

import { useRouter } from "next/navigation";
import { BookOpen, Plus, RefreshCw } from "lucide-react";

import {
  CommandDialog,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
  CommandSeparator,
  CommandShortcut,
} from "@/components/ui/command";
import { readingPercent, type Book } from "@/lib/api";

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

  function run(action: () => void) {
    onOpenChange(false);
    action();
  }

  return (
    <CommandDialog
      open={open}
      onOpenChange={onOpenChange}
      title="Find a book"
      description="Search the shelf, or run a command."
      className="top-[10vh] sm:top-[12vh]"
    >
      <CommandInput placeholder="Search books or type a command…" />
      <CommandList>
        <CommandEmpty>Nothing matches that.</CommandEmpty>
        <CommandGroup heading="Shelf">
          <CommandItem value="add a book upload" onSelect={() => run(onAddBook)}>
            <Plus /> Add a book
          </CommandItem>
          <CommandItem value="refresh reload the shelf" onSelect={() => run(onRefresh)}>
            <RefreshCw /> Refresh the shelf
          </CommandItem>
        </CommandGroup>
        <CommandSeparator />
        <CommandGroup heading="Books">
          {(books ?? []).map((book) => (
            <CommandItem
              key={book.id}
              value={`${book.title} ${book.author}`}
              onSelect={() => run(() => router.push(`/book/${book.id}`))}
            >
              <BookOpen />
              <span className="truncate">{book.title}</span>
              <span className="truncate text-xs text-muted-foreground">{book.author}</span>
              <CommandShortcut>{readingPercent(book)}%</CommandShortcut>
            </CommandItem>
          ))}
        </CommandGroup>
      </CommandList>
    </CommandDialog>
  );
}
