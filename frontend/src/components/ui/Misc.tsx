import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

export function Skeleton({ className }: { className?: string }) {
  return (
    <div
      aria-hidden="true"
      className={cn('rounded-sm bg-surface-container-high border border-outline-variant/40', className)}
    />
  );
}

export interface EmptyStateProps {
  title: string;
  description: string;
  action?: ReactNode;
  className?: string;
}

export function EmptyState({ title, description, action, className }: EmptyStateProps) {
  return (
    <div
      className={cn(
        'flex flex-col items-start gap-3 rounded border border-outline-variant bg-surface-low p-6',
        className,
      )}
    >
      <h3 className="font-title text-title-md text-on-surface">{title}</h3>
      <p className="font-body text-body-md text-on-surface-variant max-w-md">{description}</p>
      {action ? <div className="pt-1">{action}</div> : null}
    </div>
  );
}

export interface TabOption<T extends string> {
  id: T;
  label: string;
  badge?: string;
}

export function Tabs<T extends string>({
  options,
  value,
  onChange,
  ariaLabel,
  className,
}: {
  options: ReadonlyArray<TabOption<T>>;
  value: T;
  onChange: (next: T) => void;
  ariaLabel: string;
  className?: string;
}) {
  return (
    <div
      role="tablist"
      aria-label={ariaLabel}
      className={cn(
        'inline-flex flex-wrap gap-1 rounded-sm border border-outline-variant bg-surface-lowest p-1',
        className,
      )}
    >
      {options.map((opt) => {
        const active = opt.id === value;
        return (
          <button
            key={opt.id}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(opt.id)}
            className={cn(
              'inline-flex items-center gap-2 rounded-sm px-3.5 py-1.5 font-label text-label-sm whitespace-nowrap transition-colors duration-state-change cursor-pointer bom-focus',
              active
                ? 'bg-surface-container text-primary border border-outline-variant'
                : 'border border-transparent text-on-surface-variant hover:text-on-surface hover:bg-surface-low',
            )}
          >
            <span>{opt.label}</span>
            {opt.badge ? (
              <span className="font-mono text-[10px] uppercase tracking-wider text-secondary">
                {opt.badge}
              </span>
            ) : null}
          </button>
        );
      })}
    </div>
  );
}
