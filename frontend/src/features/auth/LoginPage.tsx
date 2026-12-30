import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { ChevronDown, ChevronUp } from 'lucide-react';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { FieldShell, Input } from '@/components/ui/Field';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { MarsCrest } from '@/components/layout/MarsCrest';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { BomApiError } from '@/api/errors';
import { IS_DEMO_MODE } from '@/api/demoFlag';
import { useAuth } from './AuthContext';

const loginSchema = z.object({
  email: z.string().email('Enter a valid email address.'),
  password: z.string().min(1, 'Password is required.'),
});

const DEMO_PERSONAS = [
  {
    email: 'aria.vance@gale.mars',
    badge: 'MARS · CUSTOMER',
    summary: 'Gale · 125,000 UNI (Checking & Savings) · USD',
  },
  {
    email: 'elena.rossi@london.earth',
    badge: 'EARTH · CUSTOMER',
    summary: 'London · 12,000 UNI · GBP & USD funding',
  },
  {
    email: 'ops@bankofmars.local',
    badge: 'MARS · OPS',
    summary: 'Olympus · 5,000 UNI · Queue, DLQ & recon ops',
  },
  {
    email: 'admin@bankofmars.local',
    badge: 'ADMIN · AUDITOR',
    summary: 'Gale · 50,000 UNI · Key rotation & audit logs',
  },
] as const;

type LoginFormValues = z.infer<typeof loginSchema>;

export function LoginPage() {
  const { login, sessionNotice, clearSessionNotice } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/';

  const [submitError, setSubmitError] = useState<BomApiError | null>(null);
  const [lockSeconds, setLockSeconds] = useState<number>(0);
  const [showDemo, setShowDemo] = useState(false);

  const form = useForm<LoginFormValues>({
    resolver: zodResolver(loginSchema),
    defaultValues: {
      email: IS_DEMO_MODE ? 'aria.vance@gale.mars' : '',
      password: IS_DEMO_MODE ? 'MarsDemoPass!2026' : '',
    },
  });
  const selectedEmail = form.watch('email').trim().toLowerCase();

  useEffect(() => {
    if (lockSeconds <= 0) return;
    const id = window.setInterval(() => setLockSeconds((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearInterval(id);
  }, [lockSeconds]);

  async function onSubmit(values: LoginFormValues) {
    setSubmitError(null);
    clearSessionNotice();
    try {
      await login({ email: values.email, password: values.password });
      navigate(from, { replace: true });
    } catch (err) {
      if (err instanceof BomApiError) {
        setSubmitError(err);
        if (err.status === 423 || err.status === 429) {
          setLockSeconds(err.retryAfterSeconds ?? 60);
        }
      } else {
        setSubmitError(new BomApiError({ status: 0, code: 'DEPENDENCY_UNAVAILABLE' }));
      }
    }
  }

  return (
    <div className="flex min-h-dvh flex-col bg-surface text-on-surface">
      <header className="flex min-h-14 items-center justify-between gap-3 border-b border-outline-variant bg-surface-low px-[max(1rem,env(safe-area-inset-left))] pr-[max(1rem,env(safe-area-inset-right))] pt-[max(0.5rem,env(safe-area-inset-top))] pb-2 sm:px-6">
        <div className="flex items-center gap-3">
          <MarsCrest className="h-7 w-7" />
          <span className="font-headline text-title-md text-on-surface">Bank of Mars</span>
        </div>
        <div className="flex items-center gap-4">
          <Link
            to="/status"
            className="font-mono text-mono-sm text-on-surface-variant hover:text-on-surface bom-focus rounded-sm px-1"
          >
            NETWORK STATUS
          </Link>
          <ThemeToggle />
        </div>
      </header>

      <main className="flex flex-1 items-center justify-center p-6">
        <div
          className={
            IS_DEMO_MODE
              ? 'grid w-full max-w-4xl grid-cols-1 gap-6 lg:grid-cols-2 lg:items-stretch'
              : 'w-full max-w-md'
          }
        >
        <Card className="flex w-full flex-col justify-between gap-6">
          <div className="flex flex-col gap-6">
          <div className="flex flex-col gap-1.5">
            <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
              Sovereign Vault Access
            </span>
            <h1 className="font-headline text-headline-md text-on-surface">
              Sign in to Bank of Mars
            </h1>
            <p className="font-body text-body-md text-on-surface-variant">
              Authenticate to manage Martian reserves, instant local transfers, and Earth–Mars settlements.
            </p>
          </div>

          {sessionNotice ? (
            <AlertBanner tone={sessionNotice === 'reuse' ? 'error' : 'warning'}>
              {sessionNotice === 'reuse'
                ? 'Security notice: a rotated session token was reused, so all sessions were revoked.'
                : 'Your session expired. Sign in again to continue.'}
            </AlertBanner>
          ) : null}

          {submitError ? (
            <AlertBanner tone="error" traceId={submitError.traceId}>
              {submitError.userMessage}
              {lockSeconds > 0 ? ` Retry available in ${lockSeconds}s.` : null}
            </AlertBanner>
          ) : null}

          <form onSubmit={form.handleSubmit(onSubmit)} className="flex flex-col gap-4" noValidate>
            <FieldShell
              label="Email address"
              htmlFor="login-email"
              error={form.formState.errors.email?.message}
            >
              <Input
                id="login-email"
                type="email"
                autoComplete="email"
                placeholder="aria.vance@gale.mars"
                {...form.register('email')}
              />
            </FieldShell>

            <FieldShell
              label="Password"
              htmlFor="login-password"
              error={form.formState.errors.password?.message}
            >
              <Input
                id="login-password"
                type="password"
                autoComplete="current-password"
                {...form.register('password')}
              />
            </FieldShell>

            <Button
              type="submit"
              disabled={form.formState.isSubmitting || lockSeconds > 0}
              className="mt-2 w-full"
            >
              {form.formState.isSubmitting
                ? 'Authenticating…'
                : lockSeconds > 0
                  ? `Locked (${lockSeconds}s)`
                  : 'Access Sovereign Vault'}
            </Button>
          </form>

          {import.meta.env.DEV ? (
            <div className="border-t border-outline-variant pt-4">
              <button
                type="button"
                onClick={() => setShowDemo((v) => !v)}
                className="flex w-full items-center justify-between font-mono text-mono-sm text-on-surface-variant hover:text-on-surface cursor-pointer bom-focus rounded-sm"
              >
                <span>DEV DEMO ACCOUNTS</span>
                {showDemo ? <ChevronUp className="h-4 w-4" /> : <ChevronDown className="h-4 w-4" />}
              </button>
              {showDemo ? (
                <div className="mt-3 flex flex-col gap-2 rounded-sm border border-outline-variant bg-surface-container p-3 font-mono text-mono-sm">
                  <button
                    type="button"
                    onClick={() => {
                      form.setValue('email', 'aria.vance@gale.mars', { shouldValidate: true });
                      form.setValue('password', 'MarsDemoPass!2026', { shouldValidate: true });
                    }}
                    className="text-left text-primary hover:underline cursor-pointer bom-focus rounded-sm"
                  >
                    aria.vance@gale.mars (Customer · Gale)
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      form.setValue('email', 'kael.thorne@hellas.mars', { shouldValidate: true });
                      form.setValue('password', 'MarsDemoPass!2026', { shouldValidate: true });
                    }}
                    className="text-left text-primary hover:underline cursor-pointer bom-focus rounded-sm"
                  >
                    kael.thorne@hellas.mars (Customer · Hellas)
                  </button>
                  <span className="text-on-surface-variant">
                    Seeded only when backend runs with demo/dev profile.
                  </span>
                </div>
              ) : null}
            </div>
          ) : null}

          </div>

          <p className="border-t border-outline-variant pt-4 font-body text-body-md text-on-surface-variant">
            New colonist or Earth family sender?{' '}
            <Link to="/register" className="text-primary hover:underline bom-focus rounded-sm">
              Register an account
            </Link>
          </p>
        </Card>

        {IS_DEMO_MODE ? (
          <Card className="flex w-full flex-col gap-5 bg-surface-low">
            <div className="flex flex-col gap-1.5">
              <div className="flex items-center justify-between gap-2">
                <span className="font-label text-label-sm uppercase tracking-wider text-warning">
                  Interactive Static Demo
                </span>
                <span className="rounded-sm border border-outline-variant bg-surface-container px-2 py-0.5 font-mono text-[10px] tracking-wider text-on-surface-variant">
                  IN-BROWSER API
                </span>
              </div>
              <h2 className="font-headline text-title-lg text-on-surface">
                Choose a persona
              </h2>
              <p className="font-body text-body-md text-on-surface-variant">
                Click any account to autofill (any password works). Simulated state resets when you close the tab.
              </p>
            </div>

            <div className="flex flex-col gap-2.5">
              {DEMO_PERSONAS.map((persona) => {
                const active = selectedEmail === persona.email;
                return (
                  <button
                    key={persona.email}
                    type="button"
                    onClick={() => {
                      form.setValue('email', persona.email, { shouldValidate: true });
                      if (!form.getValues('password')) {
                        form.setValue('password', 'MarsDemoPass!2026', { shouldValidate: true });
                      }
                    }}
                    className={`flex w-full cursor-pointer flex-col gap-1 rounded-sm border px-3.5 py-3 text-left transition-colors bom-focus ${
                      active
                        ? 'border-primary bg-surface-high text-on-surface'
                        : 'border-outline-variant bg-surface-container text-on-surface-variant hover:border-outline hover:text-on-surface'
                    }`}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-0.5">
                      <span className="truncate font-mono text-mono-sm text-on-surface">{persona.email}</span>
                      <span className="shrink-0 whitespace-nowrap font-mono text-[10px] tracking-wider text-on-surface-variant">
                        {persona.badge}
                      </span>
                    </div>
                    <span className="font-body text-xs text-on-surface-variant">{persona.summary}</span>
                  </button>
                );
              })}
            </div>
          </Card>
        ) : null}
        </div>
      </main>
    </div>
  );
}
