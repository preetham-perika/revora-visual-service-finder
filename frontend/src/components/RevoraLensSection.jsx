import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ArrowRight,
  Camera,
  CheckCircle2,
  ExternalLink,
  MessageSquare,
  RotateCcw,
  Send,
  ShieldAlert,
  Sparkles,
  Upload,
} from 'lucide-react';
import { analyzeProblemImage, sendLensChatMessage } from '../api/lensApi';
import CameraModal from './CameraModal';

const SEVERITY_BADGE = {
  LOW: 'bg-emerald-400/20 text-emerald-100 border-emerald-300/30',
  MEDIUM: 'bg-amber-400/20 text-amber-100 border-amber-300/30',
  HIGH: 'bg-orange-400/25 text-orange-100 border-orange-300/40',
  URGENT: 'bg-rose-500/30 text-rose-100 border-rose-300/50',
};

export default function RevoraLensSection({ onRedirectTriggered }) {
  const navigate = useNavigate();
  const fileInputRef = useRef(null);

  const [selectedFile, setSelectedFile] = useState(null);
  const [previewUrl, setPreviewUrl] = useState('');
  const [hint, setHint] = useState('');
  const [dragActive, setDragActive] = useState(false);
  const [cameraOpen, setCameraOpen] = useState(false);

  const [analyzing, setAnalyzing] = useState(false);
  const [error, setError] = useState('');
  const [analysis, setAnalysis] = useState(null);

  // Google Lens auto-redirect countdown state
  const [countdown, setCountdown] = useState(null);
  const [redirectPaused, setRedirectPaused] = useState(false);
  const [redirectMode, setRedirectMode] = useState('internal'); // 'internal' | 'external'

  // Follow-up assistant state
  const [chatOpen, setChatOpen] = useState(false);
  const [chatInput, setChatInput] = useState('');
  const [chatLoading, setChatLoading] = useState(false);
  const [chatMessages, setChatMessages] = useState([]);

  useEffect(() => {
    return () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl);
    };
  }, [previewUrl]);

  useEffect(() => {
    if (!analysis || redirectPaused || countdown === null) return undefined;
    if (countdown <= 0) {
      executeRedirect(analysis);
      return undefined;
    }
    const timer = setTimeout(() => setCountdown((c) => (c !== null ? c - 1 : null)), 1000);
    return () => clearTimeout(timer);
  }, [analysis, countdown, redirectPaused, redirectMode]);

  const executeRedirect = (result) => {
    if (!result?.matchedService) return;
    if (onRedirectTriggered) {
      onRedirectTriggered(result);
    }
    if (redirectMode === 'external' && result.redirectTarget?.externalUrl) {
      window.open(result.redirectTarget.externalUrl, '_blank', 'noopener,noreferrer');
      setRedirectPaused(true);
      setCountdown(null);
      return;
    }
    navigate(result.redirectTarget?.internalPath || `/services/${result.matchedService.slug}`, {
      state: { analysis: result, previewUrl },
    });
  };

  const handleFileChosen = async (file, customHint = hint) => {
    if (!file) return;
    setError('');
    setAnalysis(null);
    setChatMessages([]);
    setRedirectPaused(false);
    setCountdown(null);

    if (previewUrl) URL.revokeObjectURL(previewUrl);
    const nextPreview = URL.createObjectURL(file);
    setSelectedFile(file);
    setPreviewUrl(nextPreview);

    setAnalyzing(true);
    try {
      const result = await analyzeProblemImage(file, customHint);
      setAnalysis(result);
      if (result.needsClarification) {
        setChatOpen(true);
        setRedirectPaused(true);
        setChatMessages([
          {
            role: 'assistant',
            text: result.clarifyingQuestion || 'Could you share a quick note about what is happening in the photo?',
          },
        ]);
      } else if (result.redirectTarget?.autoRedirectSeconds > 0) {
        setCountdown(result.redirectTarget.autoRedirectSeconds);
      }
    } catch (err) {
      setError(err.message || 'Unable to analyze image. Please try again.');
    } finally {
      setAnalyzing(false);
    }
  };

  const handleDrop = (e) => {
    e.preventDefault();
    setDragActive(false);
    const file = e.dataTransfer?.files?.[0];
    if (file) handleFileChosen(file);
  };

  const handleReset = () => {
    if (previewUrl) URL.revokeObjectURL(previewUrl);
    setSelectedFile(null);
    setPreviewUrl('');
    setHint('');
    setError('');
    setAnalysis(null);
    setCountdown(null);
    setRedirectPaused(false);
    setChatOpen(false);
    setChatMessages([]);
  };

  const handleSendChat = async (textOverride) => {
    const query = (textOverride ?? chatInput).trim();
    if (!query || chatLoading) return;

    setRedirectPaused(true);
    setCountdown(null);
    setChatMessages((prev) => [...prev, { role: 'user', text: query }]);
    if (!textOverride) setChatInput('');
    setChatLoading(true);

    try {
      const reply = await sendLensChatMessage({
        analysisId: analysis?.analysisId,
        currentServiceSlug: analysis?.matchedService?.slug,
        message: query,
      });
      setChatMessages((prev) => [
        ...prev,
        {
          role: 'assistant',
          text: reply.reply,
          serviceSlug: reply.suggestedServiceSlug,
          serviceName: reply.suggestedServiceName,
          redirectPath: reply.redirectPath,
        },
      ]);
    } catch (err) {
      setChatMessages((prev) => [
        ...prev,
        { role: 'assistant', text: 'Could not reach Revora assistant right now. Please select the matched service button above.' },
      ]);
    } finally {
      setChatLoading(false);
    }
  };

  return (
    <section className="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
      {/* Main Revora Teal Card matching uploaded design */}
      <div className="relative overflow-hidden rounded-[28px] bg-[#064c45] text-white shadow-xl">
        {/* Decorative background circles matching reference */}
        <div className="pointer-events-none absolute -right-14 -top-16 h-72 w-72 rounded-full bg-white/[0.06]" />
        <div className="pointer-events-none absolute -bottom-24 right-8 h-64 w-64 rounded-full bg-[#4f6f46]/45" />

        <div className="relative z-10 grid gap-8 p-7 sm:p-10 lg:grid-cols-12 lg:items-center">
          {/* Left Column */}
          <div className="lg:col-span-6 space-y-5">
            <div className="inline-flex items-center gap-2 rounded-full bg-white/15 px-3.5 py-1.5 text-xs font-medium tracking-wide text-emerald-50 backdrop-blur-sm">
              <Sparkles className="h-3.5 w-3.5 text-emerald-200" />
              <span>Find the Right Service</span>
            </div>

            <div className="space-y-3">
              <h2 className="text-3xl font-bold tracking-tight sm:text-4xl leading-tight">
                Not sure which service you need?
              </h2>
              <p className="max-w-lg text-base text-emerald-50/85 leading-relaxed">
                Upload a photo of the problem and we&apos;ll help you find the right service.
              </p>
            </div>

            {/* Optional quick context input */}
            <div className="max-w-md">
              <input
                type="text"
                value={hint}
                onChange={(e) => setHint(e.target.value)}
                placeholder="Optional note (e.g., leaking kitchen pipe, burnt switch)..."
                className="w-full rounded-xl border border-white/20 bg-white/10 px-4 py-2.5 text-sm text-white placeholder:text-emerald-100/60 focus:border-white/50 focus:outline-none focus:ring-2 focus:ring-white/20"
              />
            </div>

            {/* Primary CTA Buttons matching reference */}
            <div className="flex flex-wrap items-center gap-3 pt-1">
              <input
                ref={fileInputRef}
                type="file"
                accept="image/jpeg,image/png,image/webp,image/heic"
                className="hidden"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) handleFileChosen(file);
                  e.target.value = '';
                }}
              />

              <button
                type="button"
                onClick={() => fileInputRef.current?.click()}
                disabled={analyzing}
                className="inline-flex items-center gap-2.5 rounded-xl bg-white px-5 py-3 text-sm font-semibold text-[#064c45] shadow-md transition hover:bg-emerald-50 active:scale-[0.99] disabled:opacity-60 cursor-pointer"
              >
                <Upload className="h-4 w-4" />
                <span>Upload a Photo</span>
              </button>

              <button
                type="button"
                onClick={() => setCameraOpen(true)}
                disabled={analyzing}
                className="inline-flex items-center gap-2.5 rounded-xl border border-white/25 bg-white/10 px-5 py-3 text-sm font-semibold text-white backdrop-blur-sm transition hover:bg-white/20 active:scale-[0.99] disabled:opacity-60 cursor-pointer"
              >
                <Camera className="h-4 w-4" />
                <span>Take a Photo</span>
              </button>

              {selectedFile && (
                <button
                  type="button"
                  onClick={handleReset}
                  className="inline-flex items-center gap-1.5 rounded-xl px-3 py-2.5 text-xs font-medium text-emerald-100/80 hover:bg-white/10 hover:text-white cursor-pointer"
                >
                  <RotateCcw className="h-3.5 w-3.5" />
                  <span>Reset</span>
                </button>
              )}
            </div>

            {/* Redirect target toggle */}
            <div className="flex flex-wrap items-center gap-3 text-xs text-emerald-100/75">
              <span>Redirect destination:</span>
              <button
                type="button"
                onClick={() => setRedirectMode('internal')}
                className={`rounded-full px-2.5 py-0.5 transition cursor-pointer ${
                  redirectMode === 'internal'
                    ? 'bg-white text-[#064c45] font-semibold'
                    : 'bg-white/10 text-emerald-100 hover:bg-white/20'
                }`}
              >
                Live Service Page
              </button>
              <button
                type="button"
                onClick={() => setRedirectMode('external')}
                className={`rounded-full px-2.5 py-0.5 transition cursor-pointer ${
                  redirectMode === 'external'
                    ? 'bg-white text-[#064c45] font-semibold'
                    : 'bg-white/10 text-emerald-100 hover:bg-white/20'
                }`}
              >
                therevora.in
              </button>
            </div>
          </div>

          {/* Right Column: Dashed Dropzone / Google Lens Scanner / Match Result */}
          <div className="lg:col-span-6">
            {!previewUrl ? (
              <div
                onDragOver={(e) => {
                  e.preventDefault();
                  setDragActive(true);
                }}
                onDragLeave={() => setDragActive(false)}
                onDrop={handleDrop}
                onClick={() => fileInputRef.current?.click()}
                role="button"
                tabIndex={0}
                onKeyDown={(e) => e.key === 'Enter' && fileInputRef.current?.click()}
                className={`flex min-h-[210px] cursor-pointer flex-col items-center justify-center rounded-2xl border-2 border-dashed p-8 text-center transition ${
                  dragActive
                    ? 'border-emerald-200 bg-white/15 scale-[1.01]'
                    : 'border-white/25 bg-white/[0.04] hover:border-white/45 hover:bg-white/[0.08]'
                }`}
              >
                <div className="mb-3 rounded-xl bg-white/10 p-3 text-emerald-100">
                  <Camera className="h-8 w-8 stroke-[1.75]" />
                </div>
                <p className="max-w-xs text-sm leading-relaxed text-emerald-50/85">
                  No photo selected yet. Try a leaking pipe, a stain, or a broken fixture.
                </p>
                <span className="mt-2 text-xs text-emerald-200/70">
                  Drag &amp; drop or click to browse (JPG, PNG, WEBP up to 10 MB)
                </span>
              </div>
            ) : (
              <div className="rounded-2xl border border-white/20 bg-black/25 p-4 backdrop-blur-md space-y-4">
                <div className="relative overflow-hidden rounded-xl bg-slate-950/60">
                  <img
                    src={previewUrl}
                    alt="Uploaded home issue"
                    className="h-48 w-full object-cover"
                  />

                  {/* Google Lens style scanning overlay */}
                  {analyzing && (
                    <div className="absolute inset-0 bg-[#053530]/60 backdrop-blur-[1px]">
                      <div className="lens-scan-line absolute left-3 right-3 h-0.5 bg-gradient-to-r from-transparent via-emerald-300 to-transparent shadow-[0_0_16px_3px_rgba(110,231,183,0.9)]" />
                      <div className="absolute inset-4 rounded-lg border border-emerald-300/40" />
                      <div className="absolute bottom-3 left-3 right-3 flex items-center justify-between rounded-lg bg-black/60 px-3 py-1.5 text-xs text-emerald-100">
                        <span className="flex items-center gap-2">
                          <Sparkles className="h-3.5 w-3.5 animate-pulse text-emerald-300" />
                          Revora Lens is analyzing your photo...
                        </span>
                        <span>Vision AI</span>
                      </div>
                    </div>
                  )}

                  {/* Confidence pill when done */}
                  {analysis && !analyzing && (
                    <div className="absolute top-2.5 right-2.5 flex items-center gap-1.5 rounded-full bg-black/65 px-3 py-1 text-xs font-medium text-emerald-200 backdrop-blur-sm">
                      <CheckCircle2 className="h-3.5 w-3.5 text-emerald-400" />
                      <span>{Math.round(analysis.confidence * 100)}% match</span>
                    </div>
                  )}
                </div>

                {error && (
                  <div className="rounded-xl border border-rose-300/40 bg-rose-500/20 p-3 text-sm text-rose-100">
                    {error}
                  </div>
                )}

                {analysis && !analyzing && (
                  <div className="space-y-3">
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="rounded-full bg-emerald-300/20 px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wider text-emerald-200">
                            {analysis.matchedService.pillar}
                          </span>
                          <span
                            className={`rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${
                              SEVERITY_BADGE[analysis.severity] || SEVERITY_BADGE.MEDIUM
                            }`}
                          >
                            {analysis.severity} PRIORITY
                          </span>
                          <span className="text-[11px] text-emerald-100/60">
                            {analysis.analysisMode === 'GEMINI_VISION' ? 'Gemini Vision' : 'Smart Local Match'}
                          </span>
                        </div>
                        <h3 className="mt-1.5 text-lg font-bold text-white">
                          {analysis.matchedService.name}
                        </h3>
                        <p className="text-xs text-emerald-100/85">{analysis.detectedIssue}</p>
                      </div>

                      <div className="text-right">
                        <span className="text-xs text-emerald-100/70">Starts at</span>
                        <div className="text-lg font-bold text-white">
                          ₹{analysis.matchedService.startingPriceInr}
                        </div>
                      </div>
                    </div>

                    {analysis.safetyTip && (
                      <div className="flex items-start gap-2 rounded-xl bg-white/10 p-2.5 text-xs text-emerald-50/90">
                        <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0 text-amber-300" />
                        <span>{analysis.safetyTip}</span>
                      </div>
                    )}

                    {/* Live Auto-Redirect Banner */}
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl bg-white p-3 text-[#064c45]">
                      <div className="text-xs font-medium">
                        {countdown !== null && !redirectPaused ? (
                          <span>
                            Redirecting to <strong>{analysis.matchedService.name}</strong> in{' '}
                            <span className="inline-block min-w-[1ch] font-bold">{countdown}s</span>...
                          </span>
                        ) : (
                          <span>
                            Recommended: <strong>{analysis.matchedService.name}</strong>
                          </span>
                        )}
                      </div>
                      <div className="flex items-center gap-2">
                        {countdown !== null && !redirectPaused && (
                          <button
                            type="button"
                            onClick={() => {
                              setRedirectPaused(true);
                              setCountdown(null);
                            }}
                            className="rounded-lg border border-[#064c45]/25 px-2.5 py-1.5 text-xs font-semibold text-[#064c45] hover:bg-emerald-50 cursor-pointer"
                          >
                            Stay Here
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => executeRedirect(analysis)}
                          className="inline-flex items-center gap-1.5 rounded-lg bg-[#064c45] px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-[#053a35] cursor-pointer"
                        >
                          <span>Go to Service</span>
                          {redirectMode === 'external' ? (
                            <ExternalLink className="h-3.5 w-3.5" />
                          ) : (
                            <ArrowRight className="h-3.5 w-3.5" />
                          )}
                        </button>
                      </div>
                    </div>

                    {/* Alternative matches & assistant toggle */}
                    <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
                      <div className="flex flex-wrap items-center gap-1.5 text-xs">
                        {analysis.alternativeServices?.length > 0 && (
                          <span className="text-emerald-100/70">Or try:</span>
                        )}
                        {analysis.alternativeServices?.map((alt) => (
                          <button
                            key={alt.slug}
                            type="button"
                            onClick={() => {
                              setRedirectPaused(true);
                              navigate(`/services/${alt.slug}?analysisId=${analysis.analysisId}`, {
                                state: { analysis, previewUrl },
                              });
                            }}
                            className="rounded-full border border-white/20 bg-white/10 px-2.5 py-0.5 text-emerald-50 hover:bg-white/20 cursor-pointer"
                          >
                            {alt.name}
                          </button>
                        ))}
                      </div>

                      <button
                        type="button"
                        onClick={() => {
                          setRedirectPaused(true);
                          setChatOpen((v) => !v);
                        }}
                        className="inline-flex items-center gap-1.5 text-xs font-medium text-emerald-200 hover:text-white cursor-pointer"
                      >
                        <MessageSquare className="h-3.5 w-3.5" />
                        <span>{chatOpen ? 'Hide Assistant' : 'Ask Revora Assistant'}</span>
                      </button>
                    </div>
                  </div>
                )}
              </div>
            )}
          </div>
        </div>

        {/* Inline Follow-Up Assistant Drawer */}
        {chatOpen && analysis && (
          <div className="relative z-10 border-t border-white/15 bg-[#053b35] px-7 py-5 sm:px-10">
            <div className="mb-3 flex items-center justify-between">
              <div className="flex items-center gap-2 text-sm font-semibold">
                <MessageSquare className="h-4 w-4 text-emerald-300" />
                <span>Revora Assistant — Clarify or Ask About Pricing</span>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {[
                  'What is included?',
                  'How much does it start at?',
                  'Is this urgent?',
                ].map((q) => (
                  <button
                    key={q}
                    type="button"
                    onClick={() => handleSendChat(q)}
                    className="rounded-full border border-white/20 bg-white/10 px-3 py-1 text-xs text-emerald-100 hover:bg-white/20 cursor-pointer"
                  >
                    {q}
                  </button>
                ))}
              </div>
            </div>

            {chatMessages.length > 0 && (
              <div className="mb-3 max-h-48 space-y-2 overflow-y-auto pr-1">
                {chatMessages.map((msg, idx) => (
                  <div
                    key={idx}
                    className={`flex ${msg.role === 'user' ? 'justify-end' : 'justify-start'}`}
                  >
                    <div
                      className={`max-w-xl rounded-xl px-3.5 py-2 text-sm ${
                        msg.role === 'user'
                          ? 'bg-white text-[#064c45] font-medium'
                          : 'bg-white/10 text-emerald-50 border border-white/15'
                      }`}
                    >
                      <p>{msg.text}</p>
                      {msg.redirectPath && (
                        <button
                          type="button"
                          onClick={() =>
                            navigate(`${msg.redirectPath}?analysisId=${analysis.analysisId}`, {
                              state: { analysis, previewUrl },
                            })
                          }
                          className="mt-2 inline-flex items-center gap-1 text-xs font-semibold text-emerald-200 underline hover:text-white cursor-pointer"
                        >
                          Open {msg.serviceName} <ArrowRight className="h-3 w-3" />
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}

            <form
              onSubmit={(e) => {
                e.preventDefault();
                handleSendChat();
              }}
              className="flex gap-2"
            >
              <input
                type="text"
                value={chatInput}
                onChange={(e) => setChatInput(e.target.value)}
                placeholder="Ask about this issue, spare parts, or service plans in Hyderabad..."
                className="flex-1 rounded-xl border border-white/20 bg-white/10 px-4 py-2.5 text-sm text-white placeholder:text-emerald-100/60 focus:border-white/50 focus:outline-none"
              />
              <button
                type="submit"
                disabled={chatLoading || !chatInput.trim()}
                className="inline-flex items-center gap-1.5 rounded-xl bg-white px-4 py-2.5 text-sm font-semibold text-[#064c45] hover:bg-emerald-50 disabled:opacity-50 cursor-pointer"
              >
                <Send className="h-4 w-4" />
                <span>Send</span>
              </button>
            </form>
          </div>
        )}
      </div>

      <CameraModal
        open={cameraOpen}
        onClose={() => setCameraOpen(false)}
        onCapture={(file) => handleFileChosen(file)}
      />
    </section>
  );
}
