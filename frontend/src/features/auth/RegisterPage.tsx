import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Button } from '@/components/ui/Button';
import { Card } from '@/components/ui/Card';
import { FieldShell, Input, Select } from '@/components/ui/Field';
import { AlertBanner } from '@/components/ui/AlertBanner';
import { Tabs } from '@/components/ui/Misc';
import { MarsCrest } from '@/components/layout/MarsCrest';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { BomApiError } from '@/api/errors';
import { useAuth } from './AuthContext';

const registerSchema = z.object({
  email: z.string().email('Enter a valid email address.'),
  password: z.string().min(12, 'Password must be at least 12 characters.'),
  phoneE164: z
    .string()
    .trim()
    .optional()
    .refine((v) => !v || /^\+[1-9]\d{6,14}$/.test(v), 'Use E.164 format (e.g. +14155550100).'),
  residence: z.enum(['MARS', 'EARTH']),
  colonyCode: z.enum(['GALE', 'HELLAS', 'OLYMPUS']).optional(),
  earthTimezone: z.string().optional(),
});

type RegisterFormValues = z.infer<typeof registerSchema>;

export function RegisterPage() {
  const { register: registerUser } = useAuth();
  const [confirmation, setConfirmation] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<BomApiError | null>(null);

  const form = useForm<RegisterFormValues>({
    resolver: zodResolver(registerSchema),
    defaultValues: {
      email: '',
      password: '',
      phoneE164: '',
      residence: 'MARS',
      colonyCode: 'GALE',
      earthTimezone: 'UTC',
    },
  });

  const residence = form.watch('residence');

  async function onSubmit(values: RegisterFormValues) {
    setSubmitError(null);
    setConfirmation(null);
    try {
      const res = await registerUser({
        email: values.email,
        password: values.password,
        phoneE164: values.phoneE164 || undefined,
        residence: values.residence,
        colonyCode: values.residence === 'MARS' ? values.colonyCode : undefined,
        earthTimezone: values.residence === 'EARTH' ? values.earthTimezone : undefined,
      });
      setConfirmation(res.message);
      form.reset({ residence: values.residence, colonyCode: 'GALE', earthTimezone: 'UTC' });
    } catch (err) {
      if (err instanceof BomApiError) {
        setSubmitError(err);
      } else {
        setSubmitError(new BomApiError({ status: 0, code: 'DEPENDENCY_UNAVAILABLE' }));
      }
    }
  }

  return (
    <div className="flex min-h-screen flex-col bg-surface text-on-surface">
      <header className="flex h-14 items-center justify-between border-b border-outline-variant bg-surface-low px-6">
        <div className="flex items-center gap-3">
          <MarsCrest className="h-7 w-7" />
          <span className="font-headline text-title-md text-on-surface">Bank of Mars</span>
        </div>
        <div className="flex items-center gap-4">
          <Link
            to="/login"
            className="font-mono text-mono-sm text-on-surface-variant hover:text-on-surface bom-focus rounded-sm px-1"
          >
            SIGN IN
          </Link>
          <ThemeToggle />
        </div>
      </header>

      <main className="flex flex-1 items-center justify-center p-6">
        <Card className="w-full max-w-md flex flex-col gap-6">
          <div className="flex flex-col gap-1.5">
            <span className="font-label text-label-sm uppercase tracking-wider text-on-surface-variant">
              Residency Onboarding
            </span>
            <h1 className="font-headline text-headline-md text-on-surface">Open a vault profile</h1>
            <p className="font-body text-body-md text-on-surface-variant">
              For privacy, registration returns a uniform confirmation regardless of existing account status.
            </p>
          </div>

          {confirmation ? (
            <AlertBanner tone="success" title="Registration accepted">
              {confirmation}
            </AlertBanner>
          ) : null}

          {submitError ? (
            <AlertBanner tone="error" traceId={submitError.traceId}>
              {submitError.userMessage}
            </AlertBanner>
          ) : null}

          <form onSubmit={form.handleSubmit(onSubmit)} className="flex flex-col gap-4" noValidate>
            <div className="flex flex-col gap-2">
              <span className="font-label text-label-lg text-on-surface">Primary residence</span>
              <Tabs
                ariaLabel="Residence planet"
                value={residence}
                onChange={(next) => form.setValue('residence', next)}
                options={[
                  { id: 'MARS', label: 'Mars Colony' },
                  { id: 'EARTH', label: 'Earth Family' },
                ]}
              />
            </div>

            <FieldShell
              label="Email address"
              htmlFor="reg-email"
              error={form.formState.errors.email?.message}
            >
              <Input id="reg-email" type="email" autoComplete="email" {...form.register('email')} />
            </FieldShell>

            <FieldShell
              label="Password"
              htmlFor="reg-password"
              hint="Minimum 12 characters."
              error={form.formState.errors.password?.message}
            >
              <Input
                id="reg-password"
                type="password"
                autoComplete="new-password"
                {...form.register('password')}
              />
            </FieldShell>

            <FieldShell
              label="Phone (optional, E.164)"
              htmlFor="reg-phone"
              error={form.formState.errors.phoneE164?.message}
            >
              <Input
                id="reg-phone"
                type="tel"
                placeholder="+14155550100"
                mono
                {...form.register('phoneE164')}
              />
            </FieldShell>

            {residence === 'MARS' ? (
              <FieldShell label="Colony code" htmlFor="reg-colony">
                <Select id="reg-colony" {...form.register('colonyCode')}>
                  <option value="GALE">Gale Crater (GALE)</option>
                  <option value="HELLAS">Hellas Basin (HELLAS)</option>
                  <option value="OLYMPUS">Olympus Mons (OLYMPUS)</option>
                </Select>
              </FieldShell>
            ) : (
              <FieldShell label="Earth timezone" htmlFor="reg-tz">
                <Input id="reg-tz" mono placeholder="Europe/Zurich" {...form.register('earthTimezone')} />
              </FieldShell>
            )}

            <Button type="submit" disabled={form.formState.isSubmitting} className="mt-2 w-full">
              {form.formState.isSubmitting ? 'Submitting…' : 'Submit Registration'}
            </Button>
          </form>

          <p className="border-t border-outline-variant pt-4 font-body text-body-md text-on-surface-variant">
            Already have vault credentials?{' '}
            <Link to="/login" className="text-primary hover:underline bom-focus rounded-sm">
              Sign in
            </Link>
          </p>
        </Card>
      </main>
    </div>
  );
}
