import React, { useState, useEffect } from 'react';
import { Link, useParams, useNavigate } from 'react-router-dom';
import api, { getErrorMessage } from '../api';
import { formatUsdMinor } from '../money';
import { CreditCard, AlertCircle, Clock, Ticket } from 'lucide-react';

interface Booking {
  id: number;
  userId: number;
  eventId: number;
  seatId: number;
  status: string;
  expiresAt: string | null;
  priceMinor: number | null;
  currency: string | null;
}

interface ReservedSeat {
  seatNumber: string;
}

interface Reservation {
  id: number;
  bookings: Booking[];
}

interface PaymentResult {
  status: 'PENDING' | 'SUCCESS' | 'FAILED';
}

export const Checkout: React.FC = () => {
  const { bookingId } = useParams<{ bookingId: string }>();
  const navigate = useNavigate();

  const [bookings, setBookings] = useState<Booking[]>([]);
  const [reservationId, setReservationId] = useState<number | null>(null);
  const [eventTitle, setEventTitle] = useState('');
  const [seats, setSeats] = useState<ReservedSeat[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [action, setAction] = useState<'pay' | 'cancel' | null>(null);
  const [idempotencyKey, setIdempotencyKey] = useState('');
  const canAct = !loading && action === null && bookings.length > 0 &&
    bookings.length === seats.length && bookings.every(booking => booking.status === 'PENDING');
  const totalMinor = bookings.reduce((total, booking) => total + (booking.priceMinor ?? 0), 0);
  const hasQuote = Number.isSafeInteger(totalMinor) && totalMinor > 0 &&
    bookings.every(({ priceMinor, currency }) =>
      currency === 'USD' && priceMinor !== null && Number.isSafeInteger(priceMinor) && priceMinor > 0);
  
  // Timer state
  const [timeLeft, setTimeLeft] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const options = { signal: controller.signal };
    const key = Array.from(crypto.getRandomValues(new Uint8Array(16)),
      byte => byte.toString(16).padStart(2, '0')).join('');
    setIdempotencyKey(key);
    setLoading(true);
    setError('');
    setBookings([]);
    setReservationId(null);
    setSeats([]);
    setEventTitle('');
    setTimeLeft(0);

    async function loadReservation() {
      try {
        if (!bookingId || !/^[1-9]\d*$/.test(bookingId)) {
          setError('Open My Bookings to continue an existing reservation.');
          return;
        }

        const { data: reservation } = await api.get<Reservation>(`/api/bookings/reservations/${bookingId}`, options);
        const reservedBookings = reservation.bookings;
        const eventId = reservedBookings[0].eventId;

        const [reservedSeats, event] = await Promise.all([
          Promise.all(reservedBookings.map(async booking =>
            (await api.get<ReservedSeat>(`/api/seats/${booking.seatId}`, options)).data
          )),
          api.get<{ title: string }>(`/api/events/${eventId}`, options),
        ]);

        if (controller.signal.aborted) return;
        setBookings(reservedBookings);
        setReservationId(reservation.id);
        setSeats(reservedSeats);
        setEventTitle(event.data.title);
        if (reservedBookings.some(booking => booking.status === 'PAYMENT_PENDING')) {
          setError('A payment is being confirmed. You can follow its progress in My Bookings.');
        } else if (reservedBookings.some(booking => booking.status === 'EXPIRED')) {
          setError('Your reservation has expired. Open the event to select your seats again.');
        } else if (reservedBookings.some(booking => booking.status !== 'PENDING')) {
          setError('This reservation is no longer pending. Check My Bookings for its status.');
        } else if (reservedBookings.some(booking => booking.currency !== 'USD' || !booking.priceMinor)) {
          setError('This reservation has no saved price. Cancel it and reserve your seats again.');
        }
      } catch {
        if (!controller.signal.aborted) setError('Failed to load reservation details.');
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    }

    void loadReservation();
    return () => controller.abort();
  }, [bookingId]);

  useEffect(() => {
    if (bookings.length === 0) return;

    const expiryTimeMs = Math.min(...bookings.map(({ expiresAt }) =>
      expiresAt ? Date.parse(expiresAt) : 0
    ));
    
    const updateTimer = () => {
      const now = Date.now();
      const remaining = Math.ceil((expiryTimeMs - now) / 1000);
      setTimeLeft(Number.isFinite(remaining) ? Math.max(0, Math.min(300, remaining)) : 0);
    };

    updateTimer();
    const interval = setInterval(updateTimer, 1000);
    return () => clearInterval(interval);
  }, [bookings]);

  const handlePayment = async () => {
    if (!canAct || !hasQuote || reservationId === null) return;
    if (timeLeft <= 0) {
      setError('Cannot complete payment. Seat hold has expired.');
      return;
    }

    setAction('pay');
    setError('');

    try {
      const { data: payment } = await api.post<PaymentResult>(
        '/api/payments',
        { bookingId: reservationId },
        { headers: { 'Idempotency-Key': `${idempotencyKey}-${reservationId}` } },
      );
      if (payment.status === 'FAILED') {
        setError('The reservation could not be confirmed. Check its status in My Bookings.');
        return;
      }
      navigate('/bookings', { state: { bookingSuccess: payment.status === 'SUCCESS' } });
    } catch (err) {
      setError(getErrorMessage(err, 'Demo payment failed.'));
    } finally {
      setAction(null);
    }
  };

  const handleCancelReservation = async () => {
    if (!canAct || reservationId === null) return;
    setAction('cancel');
    setError('');
    try {
      await api.put(`/api/bookings/${reservationId}/cancel`);
      navigate(`/events/${bookings[0].eventId}`);
    } catch (err) {
      setError(getErrorMessage(err, 'The reservation could not be cancelled.'));
    } finally {
      setAction(null);
    }
  };

  const formatTime = (seconds: number) => {
    const mins = Math.floor(seconds / 60);
    const secs = seconds % 60;
    return `${mins}:${secs < 10 ? '0' : ''}${secs}`;
  };

  const getTimerPercentage = () => {
    return (timeLeft / 300) * 100;
  };

  const getTimerColorClass = () => {
    if (timeLeft > 120) return 'bg-emerald-500';
    if (timeLeft > 60) return 'bg-amber-500';
    return 'bg-rose-500';
  };

  if (loading) {
    return (
      <div className="flex flex-col justify-center items-center py-40 gap-4">
        <div className="animate-spin rounded-full h-12 w-12 border-t-2 border-b-2 border-emerald-400"></div>
        <p className="text-gray-500 text-sm font-semibold tracking-wider uppercase animate-pulse">Verifying Seat Lock Status...</p>
      </div>
    );
  }

  return (
    <div className="container mx-auto px-8 py-12 max-w-5xl">
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-10 items-start">
        
        {/* Checkout Billing Form */}
        <div className="lg:col-span-7 glass-panel p-8 rounded-3xl shadow-2xl border border-white/5 space-y-8">
          <div className="flex items-center gap-3 border-b border-white/5 pb-4">
            <CreditCard className="h-6 w-6 text-emerald-400" />
            <h2 className="text-2xl font-black text-white uppercase tracking-wider">Demo Checkout</h2>
          </div>

          {error && (
            <div role="alert" className="bg-rose-500/10 border border-rose-500/20 text-rose-300 p-4 rounded-xl flex items-center gap-3 shadow-md">
              <AlertCircle className="h-5.5 w-5.5 shrink-0 text-rose-400" />
              <div className="space-y-1 text-xs">
                <p className="font-bold leading-relaxed">{error}</p>
                <Link to="/bookings" className="underline">Open My Bookings</Link>
                {bookings.some(booking => booking.status === 'EXPIRED') && (
                  <Link to={`/events/${bookings[0].eventId}`} className="ml-3 underline">Open event</Link>
                )}
              </div>
            </div>
          )}

          <p className="rounded-xl border border-emerald-400/20 bg-emerald-500/5 p-4 text-sm text-gray-300">
            This checkout simulates a payment and confirms your reservation. No card details are needed.
          </p>

          {canAct && timeLeft <= 0 && (
            <p className="text-sm text-amber-300" role="status">
              Your seat hold has expired. Return to the event to select your seats again.
              {' '}<Link to={`/events/${bookings[0].eventId}`} className="underline">Open event</Link>
            </p>
          )}

          <div className="space-y-4">
            <button
              type="button"
              onClick={handlePayment}
              disabled={!canAct || !hasQuote || timeLeft <= 0}
              className="glow-btn w-full bg-gradient-to-r from-emerald-500 to-teal-500 text-slate-950 font-black py-4 rounded-xl text-xs uppercase tracking-widest cursor-pointer disabled:opacity-40 disabled:cursor-not-allowed border border-emerald-400/20"
            >
              {action === 'pay' ? 'Confirming…' : 'Confirm demo booking'}
            </button>

            <button
              type="button"
              onClick={handleCancelReservation}
              disabled={!canAct}
              className="w-full bg-transparent hover:bg-white/5 text-rose-400 border border-rose-500/30 hover:border-rose-500/50 font-bold py-3.5 rounded-xl text-xs uppercase tracking-widest cursor-pointer mt-2 transition-all duration-200"
            >
              {action === 'cancel' ? 'Cancelling…' : 'Cancel reservation'}
            </button>
          </div>
        </div>

        {/* Order Details & Hold Timer Sidebox */}
        <div className="lg:col-span-5 space-y-8">
          
          {/* Reservation Hold Countdown widget */}
          {timeLeft > 0 && bookings.every(booking => booking.status === 'PENDING') && (
            <div className="glass-panel p-6 rounded-3xl border border-white/5 shadow-xl space-y-4">
              <div className="flex items-center justify-between text-xs font-bold uppercase tracking-wider text-amber-300">
                <div className="flex items-center gap-2">
                  <Clock className="h-4.5 w-4.5 animate-pulse" />
                  <span>Hold expires in</span>
                </div>
                <span className="text-lg font-black font-mono tracking-widest">{formatTime(timeLeft)}</span>
              </div>
              <div className="w-full bg-white/5 h-2 rounded-full overflow-hidden">
                <div 
                  className={`h-full transition-all duration-1000 ${getTimerColorClass()}`}
                  style={{ width: `${getTimerPercentage()}%` }}
                />
              </div>
            </div>
          )}

          {/* Order Details summary box */}
          <div className="glass-panel p-8 rounded-3xl border border-white/5 shadow-xl space-y-5">
            <h3 className="text-lg font-bold text-white border-b border-white/5 pb-3.5 uppercase tracking-wider flex items-center gap-2">
              <Ticket className="h-5 w-5 text-emerald-400" /> Order Summary
            </h3>
            <div className="space-y-3.5 text-xs font-semibold text-gray-300">
              <div className="flex justify-between">
                <span className="text-gray-500">Event</span>
                <span className="text-white font-black truncate max-w-[200px]">{eventTitle}</span>
              </div>
              <div className="flex justify-between">
                <span className="text-gray-500">Reserved seats</span>
                <span className="text-emerald-400 font-black truncate max-w-[220px]">
                  {seats.map(seat => `Seat ${seat.seatNumber}`).join(', ')}
                </span>
              </div>
              <div className="flex justify-between">
                <span className="text-gray-500">Reservation reference</span>
                <span className="text-white font-mono font-bold truncate max-w-[220px]">
                  {reservationId === null ? 'Unavailable' : `#SNC-00${reservationId}`}
                </span>
              </div>
              <div className="border-t border-white/5 pt-4 flex justify-between items-center text-sm font-extrabold text-white">
                <span className="uppercase tracking-wider">Demo total</span>
                <span className="text-xl font-black text-emerald-400">
                  {hasQuote ? formatUsdMinor(totalMinor) : 'Unavailable'}
                </span>
              </div>
            </div>
          </div>
        </div>

      </div>
    </div>
  );
};
