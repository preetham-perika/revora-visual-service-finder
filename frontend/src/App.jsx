import { Route, Routes } from 'react-router-dom';
import HomePage from './pages/HomePage';
import ServiceDetailPage from './pages/ServiceDetailPage';

export default function App() {
  return (
    <div className="min-h-screen flex flex-col bg-[#f8faf9]">
      <header className="sticky top-0 z-30 border-b border-slate-200/80 bg-white/90 backdrop-blur-md">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-4 py-3.5 sm:px-6 lg:px-8">
          <a href="https://therevora.in" className="group flex flex-col leading-none">
            <span className="text-lg font-extrabold tracking-tight text-[#064c45] group-hover:opacity-90">
              THE REVORA
            </span>
            <span className="mt-1 text-[10px] font-semibold tracking-[0.2em] text-slate-500">
              FIX · CLEAN · CARE
            </span>
          </a>

          <nav className="flex items-center gap-4 text-sm font-medium text-slate-600">
            <a
              href="/"
              onClick={(e) => {
                e.preventDefault();
                window.location.assign('/');
              }}
              className="hover:text-[#064c45] cursor-pointer"
            >
              Visual Finder
            </a>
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
        © 2026 THE REVORA. All rights reserved.
      </footer>
    </div>
  );
}
