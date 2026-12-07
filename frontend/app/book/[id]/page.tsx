"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import Link from "next/link";

import { Reader } from "@/components/reader/reader";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { getBook, type Book } from "@/lib/api";

export default function BookPage() {
  const { id } = useParams<{ id: string }>();
  const [book, setBook] = useState<Book | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  useEffect(() => {
    if (!id) return;
    getBook(id)
      .then(setBook)
      .catch((error: unknown) =>
        setFailure(error instanceof Error ? error.message : "the book could not be loaded"),
      );
  }, [id]);

  if (failure) {
    return (
      <div className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">
        <p className="text-lg font-medium">This book could not be opened</p>
        <p className="text-sm text-muted-foreground">{failure}</p>
        <Button variant="outline" render={<Link href="/" />}>
          Back to the shelf
        </Button>
      </div>
    );
  }

  if (!book) {
    return (
      <div className="flex flex-1 flex-col gap-4 p-6">
        <Skeleton className="h-8 w-64" />
        <Skeleton className="h-[70vh] w-full" />
      </div>
    );
  }

  return <Reader key={book.id} book={book} />;
}
