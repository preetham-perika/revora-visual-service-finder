import { useEffect, useState } from 'react';
import { Link, useLocation, useParams, useSearchParams } from 'react-router-dom';
import {
  ArrowLeft,
  CalendarCheck2,
  CheckCircle2,
  Clock,
  ExternalLink,
  MapPin,
  ShieldAlert,
  Sparkles,
} from 'lucide-react';
import { createServiceBooking, fetchAnalysisById, fetchServiceBySlug } from '../api/lensApi';

export default function ServiceDetailPage() {
  const { slug } = useParams();
  const [searchParams] = useSearchParams();
  const location = useLocation();

  const analysisId = searchParams.get('analysisId') || location.state?.analysis?.analysisId || '';
  const previewUrl = location.state?.previewUrl || '';

  const [service, setService] = useState(null);
  const [analysis, setAnalysis] = useState(location.state?.analysis || null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  // Booking form state
  const [customerName, setCustomerName] = useState('');
  const [phone, setPhone] = useState('');
  const [locality, setLocality] = useState('');
  const [detectingLocation, setDetectingLocation] = useState(false);
  const [preferredSlot, setPreferredSlot] = useState('Today, 4:00 PM - 6:00 PM');
  const [notes, setNotes] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [booking, setBooking] = useState(null);
  const [bookingError, setBookingError] = useState('');

  const handleDetectLocation = () => {
    if (!navigator.geolocation) {
      setBookingError('Geolocation is not supported in this browser. Please type your area.');
      return;
    }
    setDetectingLocation(true);
    setBookingError('');
    navigator.geolocation.getCurrentPosition(
      async ({ coords }) => {
        try {
          const res = await fetch(
            `https://nominatim.openstreetmap.org/reverse?format=json&lat=${coords.latitude}&lon=${coords.longitude}`
          );
          const data = await res.json();
          const addr = data?.address || {};
          const label = [addr.suburb || addr.neighbourhood || addr.road, addr.city || addr.town || addr.state]
            .filter(Boolean)
            .join(', ');
          setLocality(label || `${coords.latitude.toFixed(4)}, ${coords.longitude.toFixed(4)}`);
        } catch {
          setLocality(`${coords.latitude.toFixed(4)}, ${coords.longitude.toFixed(4)}`);
        } finally {
          setDetectingLocation(false);
        }
      },
      () => {
        setDetectingLocation(false);
        setBookingError('Location access denied. Please enter your locality manually.');
      },
      { timeout: 8000 }
    );
  };

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');

    Promise.all([
      fetchServiceBySlug(slug),
      !analysis && analysisId ? fetchAnalysisById(analysisId).catch(() => null) : Promise.resolve(analysis),
    ])
      .then(([srv, loadedAnalysis]) => {
        if (!active) return;
        setService(srv);
        if (loadedAnalysis) {
          setAnalysis(loadedAnalysis);
          setNotes((prev) => prev || loadedAnalysis.detectedIssue || '');
        }
      })
      .catch((err) => {
        if (active) setError(err.message || 'Service not found');
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [slug, analysisId]);

  const handleBook = async (e) => {
    e.preventDefault();
    setBookingError('');
    setSubmitting(true);
    try {
      const res = await createServiceBooking({
        serviceSlug: slug,
        analysisId,
        detectedIssue: analysis?.detectedIssue || notes,
        customerName,
        phone,
        locality,
        preferredSlot,
        notes,
      });
      setBooking(res);
    } catch (err) {
      setBookingError(err.message || 'Could not submit booking.');
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return (
      <div className="mx-auto max-w-5xl px-4 py-16 text-center text-slate-500">
        Loading Revora service details...
      </div>
    );
  }

  if (error || !service) {
    return (
      <div className="mx-auto max-w-3xl px-4 py-16 text-center space-y-4">
        <p className="text-rose-600 font-medium">{error || 'Service not found.'}</p>
        <Link to="/" className="inline-flex items-center gap-2 text-sm font-semibold text-[#064c45] underline">
          <ArrowLeft className="h-4 w-4" /> Back to Revora Lens
        </Link>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8 space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Link
          to="/"
          className="inline-flex items-center gap-2 text-sm font-semibold text-[#064c45] hover:underline"
        >
          <ArrowLeft className="h-4 w-4" />
          <span>Scan another photo</span>
        </Link>

        <a
          href={service.externalUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-[#064c45]/40"
        >
          <span>Open on therevora.in</span>
          <ExternalLink className="h-3.5 w-3.5" />
        </a>
      </div>

      {/* Lens Diagnosis Banner (shown when redirected from photo scan) */}
      {analysis && (
        <div className="rounded-2xl border border-emerald-200 bg-emerald-50/80 p-5 flex flex-col sm:flex-row gap-4 items-start">
          {previewUrl && (
            <img
              src={previewUrl}
              alt="Scanned problem"
              className="h-24 w-32 shrink-0 rounded-xl object-cover border border-emerald-200"
            />
          )}
          <div className="space-y-1.5 flex-1">
            <div className="flex flex-wrap items-center gap-2">
              <span className="inline-flex items-center gap-1 rounded-full bg-[#064c45] px-2.5 py-0.5 text-xs font-semibold text-white">
                <Sparkles className="h-3 w-3" /> Redirected by Revora Lens
              </span>
              <span className="text-xs font-medium text-emerald-900">
                {Math.round((analysis.confidence || 0.85) * 100)}% visual match • {analysis.severity} priority
              </span>
            </div>
            <h2 className="text-base font-bold text-slate-900">{analysis.detectedIssue}</h2>
            <p className="text-xs text-slate-700">{analysis.recommendedAction}</p>
            {analysis.safetyTip && (
              <p className="inline-flex items-center gap-1.5 text-xs font-medium text-amber-900 bg-amber-100/80 rounded-lg px-2.5 py-1">
                <ShieldAlert className="h-3.5 w-3.5 shrink-0" />
                {analysis.safetyTip}
              </p>
            )}
          </div>
        </div>
      )}

      <div className="grid gap-8 lg:grid-cols-12">
        {/* Left: Service Info */}
        <div className="lg:col-span-7 space-y-6">
          <div className="rounded-2xl border border-slate-200 bg-white p-6 sm:p-8 shadow-xs space-y-5">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <span className="rounded-full bg-[#064c45]/10 px-3 py-1 text-xs font-bold text-[#064c45]">
                THE REVORA • {service.pillar}
              </span>
              <span className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500">
                <Clock className="h-4 w-4 text-[#064c45]" />
                {service.estimatedDuration}
              </span>
            </div>

            <div>
              <h1 className="text-2xl sm:text-3xl font-bold text-slate-900">{service.name}</h1>
              <p className="mt-2 text-slate-600 leading-relaxed">{service.description}</p>
            </div>

            <div className="flex items-baseline gap-2 border-y border-slate-100 py-4">
              <span className="text-sm text-slate-500">Visit starts at</span>
              <span className="text-3xl font-bold text-[#064c45]">₹{service.startingPriceInr}</span>
              <span className="text-xs text-slate-400">• Transparent upfront inspection</span>
            </div>

            <div>
              <h3 className="text-sm font-bold uppercase tracking-wider text-slate-700 mb-3">
                What&apos;s Included
              </h3>
              <ul className="space-y-2.5">
                {service.inclusions?.map((item) => (
                  <li key={item} className="flex items-start gap-2.5 text-sm text-slate-700">
                    <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[#064c45]" />
                    <span>{item}</span>
                  </li>
                ))}
              </ul>
            </div>

            <div>
              <h3 className="text-sm font-bold uppercase tracking-wider text-slate-700 mb-2">
                Common Issues Covered
              </h3>
              <div className="flex flex-wrap gap-2">
                {service.commonIssues?.map((issue) => (
                  <span
                    key={issue}
                    className="rounded-lg bg-slate-100 px-3 py-1.5 text-xs font-medium text-slate-700"
                  >
                    {issue}
                  </span>
                ))}
              </div>
            </div>
          </div>
        </div>

        {/* Right: Instant Hyderabad Booking Card */}
        <div className="lg:col-span-5">
          <div className="rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
            {booking ? (
              <div className="space-y-4 text-center py-4">
                <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-emerald-100 text-[#064c45]">
                  <CalendarCheck2 className="h-6 w-6" />
                </div>
                <h3 className="text-lg font-bold text-slate-900">Booking Request Confirmed</h3>
                <p className="text-xs font-mono bg-slate-100 inline-block px-3 py-1 rounded-full text-slate-700">
                  ID: {booking.bookingId}
                </p>
                <p className="text-sm text-slate-600">{booking.message}</p>
                <div className="rounded-xl bg-slate-50 p-3 text-left text-xs text-slate-700 space-y-1">
                  <div><strong>Service:</strong> {booking.serviceName}</div>
                  <div><strong>Locality:</strong> {booking.locality}</div>
                  <div><strong>Preferred Slot:</strong> {booking.preferredSlot}</div>
                </div>
                <Link
                  to="/"
                  className="mt-2 inline-flex w-full items-center justify-center rounded-xl bg-[#064c45] px-4 py-2.5 text-sm font-semibold text-white hover:bg-[#053a35]"
                >
                  Back to Home
                </Link>
              </div>
            ) : (
              <form onSubmit={handleBook} className="space-y-4">
                <div>
                  <h2 className="text-lg font-bold text-slate-900">Book {service.name}</h2>
                  <p className="text-xs text-slate-500 flex items-center gap-1 mt-0.5">
                    <MapPin className="h-3.5 w-3.5 text-[#064c45]" />
                    Enter your area or auto-detect your current location
                  </p>
                </div>

                {bookingError && (
                  <div className="rounded-xl bg-rose-50 border border-rose-200 p-3 text-xs text-rose-700">
                    {bookingError}
                  </div>
                )}

                <div>
                  <label className="block text-xs font-semibold text-slate-700 mb-1">Full Name</label>
                  <input
                    required
                    value={customerName}
                    onChange={(e) => setCustomerName(e.target.value)}
                    placeholder="e.g. Hruday Preetham"
                    className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-[#064c45] focus:outline-none"
                  />
                </div>

                <div>
                  <label className="block text-xs font-semibold text-slate-700 mb-1">Phone Number</label>
                  <input
                    required
                    value={phone}
                    onChange={(e) => setPhone(e.target.value)}
                    placeholder="+91 98765 43210"
                    className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-[#064c45] focus:outline-none"
                  />
                </div>

                <div>
                  <div className="flex items-center justify-between mb-1">
                    <label className="block text-xs font-semibold text-slate-700">
                      Your Locality / Community
                    </label>
                    <button
                      type="button"
                      onClick={handleDetectLocation}
                      disabled={detectingLocation}
                      className="text-[11px] font-semibold text-[#064c45] hover:underline disabled:opacity-50 cursor-pointer"
                    >
                      {detectingLocation ? 'Detecting...' : 'Use My Location'}
                    </button>
                  </div>
                  <input
                    required
                    value={locality}
                    onChange={(e) => setLocality(e.target.value)}
                    placeholder="Enter your area, apartment, or city..."
                    className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-[#064c45] focus:outline-none"
                  />
                </div>

                <div>
                  <label className="block text-xs font-semibold text-slate-700 mb-1">Preferred Slot</label>
                  <select
                    value={preferredSlot}
                    onChange={(e) => setPreferredSlot(e.target.value)}
                    className="w-full rounded-xl border border-slate-200 px-3.5 py-2.5 text-sm focus:border-[#064c45] focus:outline-none bg-white"
                  >
                    <option>Today, 4:00 PM - 6:00 PM</option>
                    <option>Tomorrow, 9:30 AM - 11:30 AM</option>
                    <option>Tomorrow, 12:00 PM - 2:00 PM</option>
                    <option>Weekend Morning Slot</option>
                  </select>
                </div>

                <div>
                  <label className="block text-xs font-semibold text-slate-700 mb-1">
                    Detected Problem / Notes
                  </label>
                  <textarea
                    rows={2}
                    value={notes}
                    onChange={(e) => setNotes(e.target.value)}
                    placeholder="Brief description of the issue..."
                    className="w-full rounded-xl border border-slate-200 px-3.5 py-2 text-sm focus:border-[#064c45] focus:outline-none"
                  />
                </div>

                <button
                  type="submit"
                  disabled={submitting}
                  className="w-full rounded-xl bg-[#064c45] px-4 py-3 text-sm font-semibold text-white shadow hover:bg-[#053a35] disabled:opacity-60 cursor-pointer"
                >
                  {submitting ? 'Confirming Request...' : `Confirm ${service.name} Visit`}
                </button>
              </form>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
