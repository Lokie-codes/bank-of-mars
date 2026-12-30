import { Component, type ErrorInfo, type ReactNode } from 'react';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';

interface State {
  hasError: boolean;
  message: string;
}

export class ErrorBoundary extends Component<{ children: ReactNode }, State> {
  state: State = { hasError: false, message: '' };

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message || 'Unexpected rendering error.' };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('UI ErrorBoundary caught error:', error, info);
  }

  render() {
    if (!this.state.hasError) return this.props.children;
    return (
      <div className="flex min-h-screen items-center justify-center bg-surface p-6 text-on-surface">
        <Card className="w-full max-w-md flex flex-col gap-4">
          <span className="font-mono text-mono-sm text-error uppercase">INTERFACE FAULT</span>
          <h1 className="font-headline text-headline-md text-on-surface">
            Unable to render vault view
          </h1>
          <p className="font-body text-body-md text-on-surface-variant">{this.state.message}</p>
          <Button onClick={() => window.location.assign('/')}>Return to Overview</Button>
        </Card>
      </div>
    );
  }
}
