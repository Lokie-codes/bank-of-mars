import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { telemetryApi } from '@/api/endpoints/telemetry';
import { Card } from '@/components/ui/Card';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Skeleton } from '@/components/ui/Misc';
import { MarsCrest } from '@/components/layout/MarsCrest';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { JourneyTimelineView } from '@/features/transfers/TransferJourneyDrawer';

export function SharedTrackPage() {
  const { shareToken = '' } = useParams();

  const query = useQuery({
    queryKey: ['public-track', shareToken],
    queryFn: () => telemetryApi.trackShared(shareToken),
    enabled: Boolean(shareToken),
    refetchInterval: (q) =>
      q.state.data && !['SETTLED', 'CANCELLED', 'FAILED', 'REVERSED'].includes(q.state.data.status)
        ? 15_000
        : false,
    retry: (failureCount, error) => {
      const status = (error as { status?: number })?.status;
      if (status && status >= 400 && status < 500) return false;
      return failureCount < 1;
    },
  });

  return (
    <div className="flex min-h-screen flex-col bg-surface text-on-surface">
      <header className="flex h-14 items-center justify-between border-b border-outline-variant bg-surface-low px-6">
        <Link to="/" className="flex items-center gap-3 bom-focus rounded-sm">
          <MarsCrest className="h-7 w-7" />
          <span className="font-headline text-title-md text-on-surface">Bank of Mars</span>
        </Link>
        <div className="flex items-center gap-4">
          <Link
            to="/status"
            className="font-mono text-mono-sm text-on-surface-variant hover:text-on-surface bom-focus rounded-sm"
          >
            NETWORK STATUS
          </Link>
          <ThemeToggle />
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-2xl flex-1 flex-col gap-6 p-6 sm:p-8">
        <div className="flex flex-col gap-1">
          <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
            Public Capability Tracking
          </span>
          <h1 className="font-headline text-headline-md text-on-surface">
            Interplanetary Settlement Journey
          </h1>
          <p className="font-body text-body-md text-on-surface-variant">
            Read-only transit status. No account numbers or personal identifiers are exposed on this view.
          </p>
        </div>

        <Card>
          {query.isLoading ? (
            <div className="flex flex-col gap-3">
              <Skeleton className="h-24 w-full" />
              <Skeleton className="h-40 w-full" />
            </div>
          ) : query.isError || !query.data ? (
            <AlertBanner tone="error">
              Tracking token was not found or is no longer active.
            </AlertBanner>
          ) : (
            <JourneyTimelineView journey={query.data} />
          )}
        </Card>
      </main>
    </div>
  );
}
