"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import Link from "next/link";

import { Reader } from "@/components/reader/reader";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { getBook, type Book } from "@/lib/api";
import { AppShell } from "@/components/shell/app-shell";
import { AppNav } from "@/components/shell/app-nav";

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
      <AppShell sidebar={<AppNav />} mainLabel="Book">
        <div className="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center">
          <p className="text-lg font-medium">This book could not be opened</p>
          <p className="text-sm text-muted-foreground">{failure}</p>
          <Button nativeButton={false} variant="outline" render={<Link href="/" />}>
            Back to the shelf
          </Button>
        </div>
      </AppShell>
    );
  }

  if (!book) {
    return (
      <AppShell sidebar={<AppNav />} mainLabel="Book">
        <div className="flex flex-1 flex-col gap-4">
          <Skeleton className="h-8 w-64" />
          <Skeleton className="h-[70vh] w-full" />
        </div>
      </AppShell>
    );
  }

  return <Reader key={book.id} book={book} />;
}
