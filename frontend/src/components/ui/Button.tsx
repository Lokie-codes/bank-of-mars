import type { ButtonHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export type ButtonVariant = 'primary' | 'secondary' | 'destructive' | 'ghost';
export type ButtonSize = 'sm' | 'md';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
}

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary:
    'bg-primary text-on-primary dark:bg-primary-container dark:text-on-primary-container border border-transparent hover:opacity-90 disabled:opacity-45',
  secondary:
    'bg-surface-container-high text-on-surface border border-outline-variant hover:bg-surface-container-highest disabled:opacity-45',
  destructive:
    'bg-error-container text-on-error-container border border-error hover:opacity-90 disabled:opacity-45',
  ghost:
    'bg-transparent text-on-surface-variant border border-transparent hover:bg-surface-container hover:text-on-surface disabled:opacity-45',
};

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'px-3 py-1.5 text-label-sm',
  md: 'px-5 py-2.5 text-label-lg',
};

export function Button({
  variant = 'primary',
  size = 'md',
  type = 'button',
  className,
  ...props
}: ButtonProps) {
  return (
    <button
      type={type}
      className={cn(
        'inline-flex items-center justify-center gap-2 rounded-sm font-label whitespace-nowrap transition-colors duration-state-change ease-out cursor-pointer disabled:cursor-not-allowed bom-focus',
        VARIANT_CLASSES[variant],
        SIZE_CLASSES[size],
        className,
      )}
      {...props}
    />
  );
}
