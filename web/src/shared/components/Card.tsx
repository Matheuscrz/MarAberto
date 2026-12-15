import type { ReactNode } from "react";

export function Card({
  children,
  className = "",
}: {
  children: ReactNode;
  className?: string;
}) {
  return (
    <section
      className={`rounded-2xl border border-ocean-900/10 bg-white p-5 shadow-sm ${className}`}
    >
      {children}
    </section>
  );
}

export function PageHeader({
  title,
  subtitle,
  actions,
}: {
  title: string;
  subtitle?: string;
  actions?: ReactNode;
}) {
  return (
    <div className="mb-4 flex flex-wrap items-start justify-between gap-2">
      <div>
        <h1 className="text-2xl font-semibold text-ocean-950">{title}</h1>
        {subtitle ? (
          <p className="mt-1 max-w-2xl text-sm text-ocean-700">{subtitle}</p>
        ) : null}
      </div>
      {actions}
    </div>
  );
}
