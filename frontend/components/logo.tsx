import { cn } from "@/lib/utils";

// The shelf owl. Two marks, one per theme, swapped by the `dark` class on <html>
// keeps on <html>.
export function Logo({ className }: { className?: string }) {
  return (
    <span
      className={cn(
        "relative inline-flex shrink-0 overflow-hidden rounded-md ring-1 ring-inset ring-black/5 dark:ring-white/10",
        className,
      )}
    >
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src="/logo-light.png"
        alt="nightstand"
        className="h-full w-full object-cover dark:hidden"
      />
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img
        src="/logo-dark.png"
        alt=""
        aria-hidden
        className="hidden h-full w-full object-cover dark:block"
      />
    </span>
  );
}
