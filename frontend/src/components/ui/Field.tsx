import { forwardRef, type InputHTMLAttributes, type SelectHTMLAttributes, type TextareaHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface FieldShellProps {
  label: string;
  htmlFor: string;
  hint?: string;
  error?: string;
  className?: string;
  children: React.ReactNode;
}

export function FieldShell({ label, htmlFor, hint, error, className, children }: FieldShellProps) {
  return (
    <div className={cn('flex flex-col gap-2', className)}>
      <label htmlFor={htmlFor} className="font-label text-label-lg text-on-surface">
        {label}
      </label>
      {children}
      {error ? (
        <p role="alert" className="font-body text-body-md text-error">
          {error}
        </p>
      ) : hint ? (
        <p className="font-body text-body-md text-on-surface-variant">{hint}</p>
      ) : null}
    </div>
  );
}

const INPUT_BASE =
  'w-full rounded-sm border border-outline-variant bg-surface-lowest px-3.5 py-2.5 text-on-surface placeholder:text-on-surface-variant/60 transition-colors duration-state-change focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary disabled:opacity-60 disabled:cursor-not-allowed';

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  mono?: boolean;
  readOnlyTone?: boolean;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(function Input(
  { mono = false, readOnlyTone = false, className, ...props },
  ref,
) {
  return (
    <input
      ref={ref}
      className={cn(
        INPUT_BASE,
        mono && 'font-mono text-mono-md tabular-nums',
        !mono && 'font-body text-body-md',
        readOnlyTone && 'bg-surface-container text-secondary',
        className,
      )}
      {...props}
    />
  );
});

export const Select = forwardRef<HTMLSelectElement, SelectHTMLAttributes<HTMLSelectElement>>(function Select(
  { className, ...props },
  ref,
) {
  return (
    <select
      ref={ref}
      className={cn(INPUT_BASE, 'font-body text-body-md cursor-pointer', className)}
      {...props}
    />
  );
});

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaHTMLAttributes<HTMLTextAreaElement>>(
  function Textarea({ className, ...props }, ref) {
    return (
      <textarea
        ref={ref}
        className={cn(INPUT_BASE, 'font-body text-body-md resize-y min-h-[88px]', className)}
        {...props}
      />
    );
  },
);
