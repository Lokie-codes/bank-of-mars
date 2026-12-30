import { useEffect, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Bell, Check } from 'lucide-react';
import { notificationsApi } from '@/api/endpoints/telemetry';
import { formatUtcDateTime } from '@/lib/marsTime';
import { cn } from '@/lib/cn';

export function NotificationsPopover() {
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const queryClient = useQueryClient();

  const { data } = useQuery({
    queryKey: ['notifications'],
    queryFn: () => notificationsApi.list({ limit: 15 }),
    refetchInterval: 30_000,
    retry: 1,
  });

  const markRead = useMutation({
    mutationFn: (id: string) => notificationsApi.markRead(id),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['notifications'] });
    },
  });

  useEffect(() => {
    if (!open) return;
    const onPointerDown = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    window.addEventListener('mousedown', onPointerDown);
    window.addEventListener('keydown', onKeyDown);
    return () => {
      window.removeEventListener('mousedown', onPointerDown);
      window.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  const items = data?.items ?? [];
  const unreadCount = items.filter((n) => !n.readAt).length;

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label={`Notifications (${unreadCount} unread)`}
        aria-expanded={open}
        className="relative inline-flex items-center justify-center rounded-sm border border-outline-variant bg-surface-container p-1.5 text-on-surface hover:bg-surface-container-high transition-colors duration-state-change cursor-pointer bom-focus"
      >
        <Bell className="h-4 w-4" aria-hidden="true" />
        {unreadCount > 0 ? (
          <span className="absolute -right-1 -top-1 flex h-4 min-w-4 items-center justify-center rounded-full bg-primary-container px-1 font-mono text-[10px] text-on-primary-container">
            {unreadCount > 9 ? '9+' : unreadCount}
          </span>
        ) : null}
      </button>

      {open ? (
        <div
          role="dialog"
          aria-label="Recent notifications"
          className="absolute right-0 top-full z-40 mt-2 w-80 max-w-[calc(100vw-2rem)] rounded border border-outline bg-surface-low"
        >
          <div className="flex items-center justify-between border-b border-outline-variant px-4 py-2.5">
            <span className="font-label text-label-sm uppercase tracking-wider text-on-surface">
              Notifications
            </span>
            <span className="font-mono text-mono-sm text-on-surface-variant">
              {unreadCount} unread
            </span>
          </div>
          <div className="max-h-80 overflow-y-auto divide-y divide-outline-variant">
            {items.length === 0 ? (
              <p className="px-4 py-6 font-body text-body-md text-on-surface-variant">
                No settlement notifications yet.
              </p>
            ) : (
              items.map((item) => {
                const isUnread = !item.readAt;
                return (
                  <div
                    key={item.id}
                    className={cn(
                      'flex items-start justify-between gap-3 px-4 py-3',
                      isUnread && 'bg-surface-container/60',
                    )}
                  >
                    <div className="flex flex-col gap-0.5 min-w-0">
                      <span className="font-label text-label-sm text-on-surface truncate">
                        {item.type.replaceAll('_', ' ')}
                      </span>
                      <span className="font-mono text-mono-sm text-on-surface-variant">
                        {formatUtcDateTime(item.createdAt)}
                      </span>
                      {item.transferId ? (
                        <span className="font-mono text-[11px] text-on-surface-variant truncate">
                          TX {item.transferId.slice(0, 8)}
                        </span>
                      ) : null}
                    </div>
                    {isUnread ? (
                      <button
                        type="button"
                        onClick={() => markRead.mutate(item.id)}
                        disabled={markRead.isPending}
                        aria-label="Mark notification read"
                        className="shrink-0 rounded-sm border border-outline-variant bg-surface-container-high p-1 text-on-surface-variant hover:text-on-surface cursor-pointer bom-focus"
                      >
                        <Check className="h-3.5 w-3.5" aria-hidden="true" />
                      </button>
                    ) : null}
                  </div>
                );
              })
            )}
          </div>
        </div>
      ) : null}
    </div>
  );
}
