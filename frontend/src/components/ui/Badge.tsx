import type { HTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export type BadgeTone = 'neutral' | 'success' | 'warning' | 'error' | 'primary' | 'secondary';

const TONE_CLASSES: Record<BadgeTone, string> = {
  neutral: 'bg-surface-container-high text-on-surface-variant border-outline-variant',
  success: 'bg-secondary-container text-on-secondary-container border-transparent',
  warning: 'bg-surface-container-high text-warning-text border-outline-variant',
  error: 'bg-error-container text-on-error-container border-error',
  primary: 'bg-surface-container-high text-primary border-outline-variant',
  secondary: 'bg-surface-container text-secondary border-outline-variant',
};

export interface BadgeProps extends HTMLAttributes<HTMLSpanElement> {
  tone?: BadgeTone;
}

export function Badge({ tone = 'neutral', className, ...props }: BadgeProps) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 rounded-sm border px-2 py-0.5 font-mono text-mono-sm uppercase whitespace-nowrap',
        TONE_CLASSES[tone],
        className,
      )}
      {...props}
    />
  );
}
