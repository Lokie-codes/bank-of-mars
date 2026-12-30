import type { HTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface CardProps extends HTMLAttributes<HTMLDivElement> {
  tone?: 'low' | 'default' | 'high' | 'highest';
}

const TONE_CLASSES: Record<NonNullable<CardProps['tone']>, string> = {
  low: 'bg-surface-low border-outline-variant',
  default: 'bg-surface-container border-outline-variant',
  high: 'bg-surface-container-high border-outline-variant',
  highest: 'bg-surface-container-highest border-outline',
};

export function Card({ tone = 'low', className, ...props }: CardProps) {
  return (
    <div
      className={cn('rounded border p-6', TONE_CLASSES[tone], className)}
      {...props}
    />
  );
}
