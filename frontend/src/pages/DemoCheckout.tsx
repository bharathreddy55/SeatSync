import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { CheckCircle2, Clock, Ticket } from 'lucide-react';
import { demoEvents, getDemoSeats } from '../demo';
import { formatUsdMinor } from '../money';

interface DemoReservation {
  seatIds: number[];
  expiresAt: number;
  confirmed?: boolean;
}

export function DemoCheckout() {
  const { id } = useParams();
  const { state } = useLocation();
  const navigate = useNavigate();
  const reservation = state as DemoReservation | null;
  const event = demoEvents.find(sample => String(sample.id) === id);
  const seatIds = Array.isArray(reservation?.seatIds) ? reservation.seatIds : [];
  const seats = event ? getDemoSeats(event.id).filter(seat =>
    seat.status === 'AVAILABLE' && seatIds.includes(seat.id)) : [];
  const expiresAt = reservation?.expiresAt ?? 0;
  const confirmed = reservation?.confirmed ?? false;
  const [remaining, setRemaining] = useState(() => Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000)));

  useEffect(() => {
    if (confirmed || !expiresAt) return;
    const update = () => setRemaining(Math.max(0, Math.ceil((expiresAt - Date.now()) / 1000)));
    update();
    const interval = window.setInterval(update, 1000);
    return () => window.clearInterval(interval);
  }, [confirmed, expiresAt]);

  const eventPath = event ? `/demo/events/${event.id}` : '/demo';
  if (!event || !Number.isFinite(expiresAt) || expiresAt <= 0
      || seats.length === 0 || seats.length > 5 || seats.length !== seatIds.length) {
    return (
      <div className="mx-auto max-w-lg px-5 py-16">
        <h1 className="mb-4 text-2xl font-bold text-white">Choose seats to start a demo reservation</h1>
        <Link to={eventPath} className="font-semibold text-emerald-300 underline">Browse sample seats</Link>
      </div>
    );
  }

  const total = seats.reduce((sum, seat) => sum + seat.price * 100, 0);
  const countdown = `${Math.floor(remaining / 60)}:${String(remaining % 60).padStart(2, '0')}`;
  const confirm = () => {
    if (Date.now() >= expiresAt) {
      setRemaining(0);
      return;
    }
    navigate('.', { replace: true, state: { seatIds, expiresAt, confirmed: true } });
    window.scrollTo({ top: 0 });
  };

  return (
    <div className="mx-auto grid max-w-5xl gap-6 px-5 py-10 md:grid-cols-2 md:py-16">
      <section className="glass-panel space-y-5 rounded-3xl border border-white/5 p-6 md:p-8">
        <div className="flex items-start gap-3">
          {confirmed ? <CheckCircle2 aria-hidden="true" className="mt-1 size-6 shrink-0 text-emerald-400" />
            : <Clock aria-hidden="true" className="mt-1 size-6 shrink-0 text-emerald-400" />}
          <h1 className="text-2xl font-black text-white">
            {confirmed ? 'Demo reservation confirmed' : 'Guest checkout'}
          </h1>
        </div>
        <p className="text-sm leading-relaxed text-gray-300">
          {confirmed ? 'Your selected seats are grouped under one sample reservation. No tickets or emails were sent.'
            : 'Confirm your sample reservation with a simulated payment. No payment details are needed.'}
        </p>
        {confirmed ? (
          <Link to="/demo" className="inline-flex rounded-xl bg-emerald-400 px-5 py-3 font-bold text-slate-950">
            Browse sample events
          </Link>
        ) : (
          <>
            {remaining > 0 ? (
              <p className="flex items-center justify-between rounded-xl border border-amber-400/20 bg-amber-400/5 p-4 text-amber-300">
                <span>Sample hold expires in</span>
                <span className="font-mono text-lg font-bold">{countdown}</span>
              </p>
            ) : <p role="status" className="text-amber-300">The sample hold expired. Choose your seats again.</p>}
            <div className="flex flex-wrap items-center gap-x-5 gap-y-4">
              <button type="button" onClick={confirm} disabled={remaining <= 0}
                className="rounded-xl bg-emerald-400 px-5 py-3 font-bold text-slate-950 disabled:opacity-40">
                Confirm demo booking
              </button>
              <Link to={eventPath} replace className="font-semibold text-emerald-300 underline">Back to seat map</Link>
            </div>
          </>
        )}
      </section>
      <section className="glass-panel space-y-5 rounded-3xl border border-white/5 p-6 md:p-8">
        <h2 className="flex items-center gap-3 text-xl font-bold text-white">
          <Ticket aria-hidden="true" className="size-5 text-emerald-400" /> Reservation summary
        </h2>
        <dl className="space-y-4 text-sm">
          <div className="flex flex-wrap justify-between gap-2">
            <dt className="text-gray-400">Event</dt><dd className="font-semibold text-white">{event.title}</dd>
          </div>
          <div className="flex justify-between gap-2">
            <dt className="text-gray-400">Seats</dt><dd className="font-semibold text-white">{seats.map(seat => seat.seatNumber).join(', ')}</dd>
          </div>
          {confirmed && (
            <div className="flex justify-between gap-2">
              <dt className="text-gray-400">Reference</dt><dd className="font-mono font-semibold text-white">DEMO-{expiresAt.toString(36).toUpperCase()}</dd>
            </div>
          )}
          <div className="flex justify-between gap-2 border-t border-white/10 pt-4">
            <dt className="font-semibold text-white">Demo total</dt><dd className="text-lg font-bold text-emerald-300">{formatUsdMinor(total)}</dd>
          </div>
        </dl>
      </section>
    </div>
  );
}
