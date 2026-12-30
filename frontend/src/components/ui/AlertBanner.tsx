import { useState, type ReactNode } from 'react';
import { AlertTriangle, Check, Copy, Info, OctagonAlert } from 'lucide-react';
import { cn } from '@/lib/cn';

export type AlertTone = 'info' | 'warning' | 'error' | 'success';

const TONE_STYLES: Record<AlertTone, string> = {
  info: 'bg-surface-container border-outline-variant text-on-surface',
  warning: 'bg-surface-container border-warning text-on-surface',
  error: 'bg-error-container/25 border-error text-on-surface',
  success: 'bg-secondary-container/40 border-success text-on-surface',
};

const ICON_COLOR: Record<AlertTone, string> = {
  info: 'text-secondary',
  warning: 'text-warning-text',
  error: 'text-error',
  success: 'text-success-text',
};

export interface AlertBannerProps {
  tone?: AlertTone;
  title?: string;
  children: ReactNode;
  traceId?: string;
  action?: ReactNode;
  className?: string;
}

export function AlertBanner({
  tone = 'info',
  title,
  children,
  traceId,
  action,
  className,
}: AlertBannerProps) {
  const [copied, setCopied] = useState(false);

  const Icon = tone === 'error' ? OctagonAlert : tone === 'warning' ? AlertTriangle : Info;

  async function copyTrace() {
    if (!traceId) return;
    try {
      await navigator.clipboard.writeText(traceId);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard failure
    }
  }

  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={cn(
        'flex flex-wrap items-start justify-between gap-4 rounded border px-4 py-3',
        TONE_STYLES[tone],
        className,
      )}
    >
      <div className="flex items-start gap-3 min-w-0 flex-1">
        <Icon className={cn('h-4 w-4 mt-0.5 shrink-0', ICON_COLOR[tone])} aria-hidden="true" />
        <div className="flex flex-col gap-1 min-w-0">
          {title ? <p className="font-label text-label-lg text-on-surface">{title}</p> : null}
          <div className="font-body text-body-md text-on-surface-variant">{children}</div>
          {traceId ? (
            <button
              type="button"
              onClick={copyTrace}
              className="mt-1 inline-flex w-fit items-center gap-1.5 rounded-sm border border-outline-variant bg-surface-container-high px-2 py-0.5 font-mono text-mono-sm text-on-surface-variant hover:text-on-surface cursor-pointer bom-focus"
            >
              {copied ? <Check className="h-3 w-3 text-success-text" /> : <Copy className="h-3 w-3" />}
              <span>Trace: {traceId}</span>
            </button>
          ) : null}
        </div>
      </div>
      {action ? <div className="shrink-0">{action}</div> : null}
    </div>
  );
}
