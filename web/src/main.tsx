import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@fontsource-variable/host-grotesk/wght.css';
import '@fontsource/source-code-pro/latin-400.css';
import '@fontsource/source-code-pro/latin-500.css';
import '@fontsource/source-code-pro/latin-600.css';
import './styles/tokens.css';
import './styles/app.css';
import './styles/orbital.css';
import './styles/pass-layout.css';
import './styles/pass-colorize.css';
import './styles/pass-typeset.css';
import './styles/pass-adapt.css';
import { App } from './App';

const rootEl = document.getElementById('root');
if (!rootEl) {
  throw new Error('Root element #root not found.');
}

createRoot(rootEl).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
