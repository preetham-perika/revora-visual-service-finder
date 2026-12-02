import { Link, Route, Routes } from 'react-router-dom';
import HomePage from './pages/HomePage';
import ServiceDetailPage from './pages/ServiceDetailPage';

export default function App() {
  return (
    <div className="min-h-screen flex flex-col bg-[#f8faf9]">
      <header className="sticky top-0 z-30 border-b border-slate-200/80 bg-white/90 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-4 py-3.5 sm:px-6 lg:px-8">
          <Link to="/" className="flex items-center gap-2.5">
            <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-[#064c45] text-sm font-bold text-white">
              R
            </div>
            <div>
              <span className="text-base font-bold tracking-tight text-slate-900">THE REVORA</span>
              <span className="ml-2 hidden rounded-full bg-emerald-50 px-2 py-0.5 text-[11px] font-semibold text-[#064c45] sm:inline-block">
                Hyderabad Home Services
              </span>
            </div>
          </Link>

          <nav className="flex items-center gap-4 text-sm font-medium text-slate-600">
            <Link to="/" className="hover:text-[#064c45]">
              Visual Finder
            </Link>
            <Link to="/services/plumbing" className="hover:text-[#064c45]">
              Plumbing
            </Link>
            <Link to="/services/bathroom-care" className="hover:text-[#064c45]">
              Bathroom Care
            </Link>
          </nav>
        </div>
      </header>

      <main className="flex-1">
        <Routes>
          <Route path="/" element={<HomePage />} />
          <Route path="/services/:slug" element={<ServiceDetailPage />} />
        </Routes>
      </main>

      <footer className="border-t border-slate-200 bg-white py-5 text-center text-xs text-slate-500">
        THE REVORA Home Services (Hyderabad) • Powered by Spring Boot + Gemini Vision Lens
      </footer>
    </div>
  );
}
