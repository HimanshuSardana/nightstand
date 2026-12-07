"use client";

import { useState } from "react";
import { toast } from "sonner";

import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { deleteBook, type Book } from "@/lib/api";

export function DeleteBookAlert({
  book,
  onOpenChange,
  onDeleted,
}: {
  book: Book | null;
  onOpenChange: (open: boolean) => void;
  onDeleted: (id: string) => void;
}) {
  const [deleting, setDeleting] = useState(false);

  async function remove() {
    if (!book) return;
    setDeleting(true);
    try {
      await deleteBook(book.id);
      onDeleted(book.id);
      toast.success(`Deleted ${book.title}`);
      onOpenChange(false);
    } catch (error) {
      toast.error(error instanceof Error ? error.message : "the book was not deleted");
    } finally {
      setDeleting(false);
    }
  }

  return (
    <AlertDialog open={book !== null} onOpenChange={onOpenChange}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>Delete “{book?.title}”?</AlertDialogTitle>
          <AlertDialogDescription>
            The file, its reading position and its highlights go with it. This cannot be undone.
          </AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel>Cancel</AlertDialogCancel>
          <AlertDialogAction
            className="bg-destructive text-white hover:bg-destructive/90"
            disabled={deleting}
            onClick={(event) => {
              event.preventDefault();
              void remove();
            }}
          >
            {deleting ? "Deleting…" : "Delete"}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
