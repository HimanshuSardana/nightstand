import { cn } from "@/lib/utils";

export function navRowClass(active: boolean) {
  return cn(
    "relative isolate flex w-full items-center gap-2.5 rounded-lg px-2.5 py-[7px] text-left text-sm transition-colors focus-visible:ring-2 focus-visible:ring-black/35 focus-visible:outline-none motion-reduce:transition-none dark:focus-visible:ring-white/40",
    active
      ? "font-medium text-foreground dark:text-white"
      : "text-zinc-600 hover:bg-black/5 hover:text-zinc-900 dark:text-zinc-400 dark:hover:bg-white/5 dark:hover:text-zinc-100",
  );
}
