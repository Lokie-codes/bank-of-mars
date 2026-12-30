import { useEffect, useId, type ReactNode } from 'react';
import { X } from 'lucide-react';
import { cn } from '@/lib/cn';

export interface DrawerProps {
  open: boolean;
  onClose: () => void;
  title: string;
  subtitle?: string;
  side?: 'left' | 'right';
  widthClass?: string;
  children: ReactNode;
}

export function Drawer({
  open,
  onClose,
  title,
  subtitle,
  side = 'right',
  widthClass = 'max-w-lg',
  children,
}: DrawerProps) {
  const titleId = useId();

  useEffect(() => {
    if (!open) return;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => {
      document.body.style.overflow = prevOverflow;
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      className={cn(
        'fixed inset-0 z-50 flex bg-[#0F0E0D]/80',
        side === 'right' ? 'justify-end' : 'justify-start',
      )}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className={cn(
          'flex h-full w-full flex-col bg-surface-low text-on-surface',
          side === 'right' ? 'border-l border-outline' : 'border-r border-outline',
          widthClass,
        )}
      >
        <div className="flex items-start justify-between gap-4 border-b border-outline-variant px-6 py-4 shrink-0">
          <div className="flex flex-col gap-0.5 min-w-0">
            <h2 id={titleId} className="font-headline text-title-md text-on-surface truncate">
              {title}
            </h2>
            {subtitle ? (
              <p className="font-mono text-mono-sm text-on-surface-variant truncate">{subtitle}</p>
            ) : null}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close panel"
            className="rounded-sm border border-transparent p-1.5 text-on-surface-variant hover:bg-surface-container hover:text-on-surface transition-colors duration-state-change cursor-pointer bom-focus"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
        <div className="flex-1 overflow-y-auto p-6">{children}</div>
      </div>
    </div>
  );
}
