import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, CheckCircle2, Home, Sparkles, Wrench } from 'lucide-react';
import RevoraLensSection from '../components/RevoraLensSection';
import { fetchServices } from '../api/lensApi';

export default function HomePage() {
  const [services, setServices] = useState([]);
  const [pillarFilter, setPillarFilter] = useState('ALL');

  useEffect(() => {
    fetchServices()
      .then(setServices)
      .catch(() => setServices([]));
  }, []);

  const filteredServices =
    pillarFilter === 'ALL'
      ? services
      : services.filter((s) => s.pillar === pillarFilter);

  return (
    <div>
      {/* Top Right Home Navigation -> routes to live therevora.in home page */}
      <div className="mx-auto max-w-6xl px-4 pt-6 pb-0 sm:px-6 lg:px-8 flex justify-end">
        <a
          href="https://therevora.in"
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 shadow-xs hover:border-[#064c45]/40 hover:text-[#064c45]"
        >
          <Home className="h-4 w-4" />
          <span>Home</span>
        </a>
      </div>

      {/* Main Visual Lens Widget (Exact design from screenshot) */}
      <RevoraLensSection />

      {/* Live Service Directory (Target pages for redirection) */}
      <section id="revora-catalog" className="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
        <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-xl font-bold text-slate-900">THE REVORA Service Catalog</h2>
            <p className="text-sm text-slate-600">
              Every uploaded photo routes directly to the matching Fix, Clean, or Care page.
            </p>
          </div>
          <div className="flex gap-2">
            {['ALL', 'FIX', 'CLEAN', 'CARE'].map((pillar) => (
              <button
                key={pillar}
                type="button"
                onClick={() => setPillarFilter(pillar)}
                className={`rounded-full px-3.5 py-1.5 text-xs font-semibold transition cursor-pointer ${
                  pillarFilter === pillar
                    ? 'bg-[#064c45] text-white'
                    : 'bg-white text-slate-600 border border-slate-200 hover:border-[#064c45]/40'
                }`}
              >
                {pillar}
              </button>
            ))}
          </div>
        </div>

        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {filteredServices.map((srv) => (
            <Link
              key={srv.id}
              to={srv.redirectPath}
              className="group flex flex-col justify-between rounded-2xl border border-slate-200 bg-white p-5 shadow-xs transition hover:-translate-y-0.5 hover:border-[#064c45]/40 hover:shadow-md"
            >
              <div>
                <div className="flex items-center justify-between">
                  <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-0.5 text-[11px] font-semibold text-[#064c45]">
                    {srv.pillar === 'FIX' && <Wrench className="h-3 w-3" />}
                    {srv.pillar === 'CLEAN' && <Sparkles className="h-3 w-3" />}
                    {srv.pillar === 'CARE' && <CheckCircle2 className="h-3 w-3" />}
                    {srv.pillar}
                  </span>
                  <span className="text-sm font-bold text-[#064c45]">From ₹{srv.startingPriceInr}</span>
                </div>
                <h3 className="mt-3 text-base font-bold text-slate-900 group-hover:text-[#064c45]">
                  {srv.name}
                </h3>
                <p className="mt-1 text-xs text-slate-600 leading-relaxed">{srv.tagline}</p>
              </div>

              <div className="mt-4 flex items-center justify-between border-t border-slate-100 pt-3 text-xs font-medium text-[#064c45]">
                <span>{srv.estimatedDuration}</span>
                <span className="inline-flex items-center gap-1 group-hover:translate-x-0.5 transition">
                  Open Service <ArrowRight className="h-3.5 w-3.5" />
                </span>
              </div>
            </Link>
          ))}
        </div>
      </section>
    </div>
  );
}
