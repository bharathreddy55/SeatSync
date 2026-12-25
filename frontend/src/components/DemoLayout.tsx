import { Link, Outlet } from 'react-router-dom';
import { FlaskConical } from 'lucide-react';

export function DemoLayout() {
  return (
    <>
      <aside className="border-b border-emerald-400/15 bg-emerald-500/5 px-4 py-3 text-sm text-gray-300">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-x-6 gap-y-2">
          <div className="flex items-center gap-3">
            <FlaskConical aria-hidden="true" className="size-5 shrink-0 text-emerald-400" />
            <p><strong className="text-emerald-300">Guest demo.</strong> Sample events, seats, and simulated checkout. No account required.</p>
          </div>
          <Link to="/demo" className="font-semibold text-emerald-300 underline underline-offset-4">Sample events</Link>
        </div>
      </aside>
      <Outlet />
    </>
  );
}
