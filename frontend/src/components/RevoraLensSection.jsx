import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowRight,
  Camera,
  CheckCircle2,
  ExternalLink,
  HelpCircle,
  MessageSquare,
  Mic,
  MicOff,
  RotateCcw,
  Send,
  ShieldAlert,
  Sparkles,
  Upload,
} from 'lucide-react';
import { analyzeProblemImage, analyzeProblemText, fetchHealth, sendLensChatMessage } from '../api/lensApi';
import CameraModal from './CameraModal';

const SEVERITY_BADGE = {
  LOW: 'bg-emerald-400/20 text-emerald-100 border-emerald-300/30',
  MEDIUM: 'bg-amber-400/20 text-amber-100 border-amber-300/30',
  HIGH: 'bg-orange-400/25 text-orange-100 border-orange-300/40',
  URGENT: 'bg-rose-500/30 text-rose-100 border-rose-300/50',
};

const STATUS_LABELS = {
  UNRELATED_IMAGE: 'Please Upload a Relevant Photo',
  UNRELATED_INPUT: 'Please Describe a Home Issue',
  BLURRY_IMAGE: 'Clearer Photo Needed',
  MULTIPLE_ISSUES: 'Multiple Issues Detected',
  UNSUPPORTED_SERVICE: 'Service Not Available',
  LOW_CONFIDENCE: 'Need More Details',
  DANGEROUS_ISSUE: 'Urgent Safety Warning',
  AI_FAILURE: 'Service Notice',
};

const MAX_UPLOAD_DIMENSION = 1280;
const SKIP_COMPRESSION_BYTES = 350 * 1024; // 350 KB

async function compressImageIfNeeded(file) {
  if (!file || file.size <= SKIP_COMPRESSION_BYTES || !file.type?.startsWith('image/')) {
    return file;
  }
  try {
    const objectUrl = URL.createObjectURL(file);
    const img = await new Promise((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = reject;
      el.src = objectUrl;
    });
    URL.revokeObjectURL(objectUrl);

    const scale = Math.min(1, MAX_UPLOAD_DIMENSION / Math.max(img.width, img.height));
    const width = Math.max(1, Math.round(img.width * scale));
    const height = Math.max(1, Math.round(img.height * scale));

    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const ctx = canvas.getContext('2d');
    if (!ctx) return file;
    ctx.drawImage(img, 0, 0, width, height);

    const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.85));
    if (!blob || blob.size >= file.size) return file;
    const baseName = (file.name || 'photo').replace(/\.[^.]+$/, '');
    return new File([blob], `${baseName}.jpg`, { type: 'image/jpeg' });
  } catch {
    return file;
  }
}

export default function RevoraLensSection({ onRedirectTriggered }) {
  const navigate = useNavigate();
  const fileInputRef = useRef(null);

  const [selectedFile, setSelectedFile] = useState(null);
  const [previewUrl, setPreviewUrl] = useState('');
  const [hint, setHint] = useState('');
  const [dragActive, setDragActive] = useState(false);
  const [cameraOpen, setCameraOpen] = useState(false);

  // Voice input state (Web Speech API)
  const recognitionRef = useRef(null);
  const [listening, setListening] = useState(false);
  const [voiceError, setVoiceError] = useState('');
  const speechSupported =
    typeof window !== 'undefined' && Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);

  const [analyzing, setAnalyzing] = useState(false);
  const [error, setError] = useState('');
  const [analysis, setAnalysis] = useState(null);
  const [backendOnline, setBackendOnline] = useState(true);

  const checkServiceHealth = async () => {
    const status = await fetchHealth();
    setBackendOnline(Boolean(status?.up));
  };

  useEffect(() => {
    checkServiceHealth();
  }, []);

  // Google Lens auto-redirect countdown state (only for MATCHED non-dangerous results)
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
      if (recognitionRef.current) {
        try {
          recognitionRef.current.stop();
        } catch {
          // ignore cleanup errors
        }
      }
    };
  }, [previewUrl]);

  useEffect(() => {
    if (!analysis || analysis.status !== 'MATCHED' || analysis.dangerous || redirectPaused || countdown === null) {
      return undefined;
    }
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
    const fallbackPath = result.analysisId
      ? `/services/${result.matchedService.slug}?analysisId=${encodeURIComponent(result.analysisId)}`
      : `/services/${result.matchedService.slug}`;
    navigate(result.redirectTarget?.internalPath || fallbackPath, {
      state: { analysis: result, previewUrl },
    });
  };

  const applyAnalysisOutcome = (result) => {
    if (result?.backendDown) {
      setBackendOnline(false);
    } else {
      setBackendOnline(true);
    }
    setAnalysis(result);
    if (result.status === 'LOW_CONFIDENCE') {
      setChatOpen(true);
      setRedirectPaused(true);
      setChatMessages([
        {
          role: 'assistant',
          text: result.customerMessage,
          questions: result.clarifyingQuestions || [],
        },
      ]);
    } else if (
      result.status === 'MATCHED' &&
      !result.dangerous &&
      result.redirectTarget?.autoRedirectSeconds > 0
    ) {
      setCountdown(result.redirectTarget.autoRedirectSeconds);
    }
  };

  const handleTextAnalyze = async (textOverride) => {
    const query = (textOverride ?? hint).trim();
    if (!query || analyzing) return;

    setError('');
    setVoiceError('');
    setAnalysis(null);
    setChatMessages([]);
    setRedirectPaused(false);
    setCountdown(null);
    setChatOpen(false);

    if (selectedFile) {
      await handleFileChosen(selectedFile, query);
      return;
    }

    setAnalyzing(true);
    try {
      const result = await analyzeProblemText(query);
      if (result.status === 'MATCHED' && !result.dangerous && result.matchedService) {
        setAnalysis(result);
        setTimeout(() => executeRedirect(result), 450);
        return;
      }
      applyAnalysisOutcome(result);
    } catch (err) {
      setError(err.message || 'Unable to analyze your description. Please try again.');
    } finally {
      setAnalyzing(false);
    }
  };

  const toggleVoiceInput = () => {
    setVoiceError('');
    if (!speechSupported) {
      setVoiceError('Microphone speech recognition is not supported in this browser. Type your issue or upload a photo.');
      return;
    }

    if (listening && recognitionRef.current) {
      recognitionRef.current.stop();
      setListening(false);
      return;
    }

    const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    const recognition = new SpeechRecognition();
    recognition.lang = 'en-IN';
    recognition.interimResults = false;
    recognition.maxAlternatives = 1;

    recognition.onstart = () => setListening(true);
    recognition.onend = () => setListening(false);
    recognition.onerror = (event) => {
      setListening(false);
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed') {
        setVoiceError('Microphone permission denied. Type your issue or upload a photo instead.');
      } else if (event.error === 'no-speech') {
        setVoiceError("We couldn't hear anything clearly. Tap the mic and speak again.");
      } else {
        setVoiceError('Could not capture voice note. Type your issue or upload a photo.');
      }
    };
    recognition.onresult = (event) => {
      const transcript = event.results?.[0]?.[0]?.transcript?.trim() || '';
      if (transcript) {
        setHint(transcript);
        handleTextAnalyze(transcript);
      }
    };

    recognitionRef.current = recognition;
    recognition.start();
  };

  const handleFileChosen = async (file, customHint = hint) => {
    if (!file) return;
    setError('');
    setVoiceError('');
    setAnalysis(null);
    setChatMessages([]);
    setRedirectPaused(false);
    setCountdown(null);
    setChatOpen(false);

    if (previewUrl) URL.revokeObjectURL(previewUrl);
    const nextPreview = URL.createObjectURL(file);
    setSelectedFile(file);
    setPreviewUrl(nextPreview);

    setAnalyzing(true);
    try {
      const optimizedFile = await compressImageIfNeeded(file);
      const result = await analyzeProblemImage(optimizedFile, customHint);
      applyAnalysisOutcome(result);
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
    setVoiceError('');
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
        {
          role: 'assistant',
          text: 'Could not reach Revora assistant right now. Please browse our services below.',
        },
      ]);
    } finally {
      setChatLoading(false);
    }
  };

  const openLiveServices = () => {
    window.open('https://therevora.in', '_blank', 'noopener,noreferrer');
  };

  return (
    <section className="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
      <div className="relative overflow-hidden rounded-[28px] bg-[#064c45] text-white shadow-xl">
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

            {!backendOnline && (
              <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-amber-300/40 bg-amber-500/15 px-3.5 py-2.5 text-xs text-amber-100">
                <div className="flex items-center gap-2">
                  <AlertTriangle className="h-4 w-4 shrink-0 text-amber-200" />
                  <span>
                    This visual finder is temporarily under maintenance. Please try again shortly or browse services on THE REVORA.
                  </span>
                </div>
                <button
                  type="button"
                  onClick={checkServiceHealth}
                  className="rounded-lg bg-white/15 px-2.5 py-1 font-semibold text-white hover:bg-white/25 cursor-pointer"
                >
                  Retry
                </button>
              </div>
            )}

            <form
              onSubmit={(e) => {
                e.preventDefault();
                handleTextAnalyze();
              }}
              className="max-w-md space-y-1.5"
            >
              <div className="flex items-center gap-2">
                <div className="relative flex-1">
                  <input
                    type="text"
                    value={hint}
                    onChange={(e) => setHint(e.target.value)}
                    placeholder={
                      listening
                        ? 'Listening... speak your home issue'
                        : 'Speak or type issue (e.g., leaking kitchen pipe)...'
                    }
                    className="w-full rounded-xl border border-white/20 bg-white/10 py-2.5 pl-4 pr-11 text-sm text-white placeholder:text-emerald-100/60 focus:border-white/50 focus:outline-none focus:ring-2 focus:ring-white/20"
                  />
                  {speechSupported && (
                    <button
                      type="button"
                      onClick={toggleVoiceInput}
                      disabled={analyzing}
                      title={listening ? 'Stop voice input' : 'Speak your home issue'}
                      aria-label={listening ? 'Stop voice input' : 'Speak your home issue'}
                      className={`absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 transition cursor-pointer ${
                        listening
                          ? 'bg-rose-500 text-white animate-pulse'
                          : 'text-emerald-100/80 hover:bg-white/15 hover:text-white'
                      }`}
                    >
                      {listening ? <MicOff className="h-4 w-4" /> : <Mic className="h-4 w-4" />}
                    </button>
                  )}
                </div>
                {hint.trim() && (
                  <button
                    type="submit"
                    disabled={analyzing}
                    className="inline-flex items-center gap-1.5 rounded-xl border border-white/25 bg-white/15 px-3.5 py-2.5 text-xs font-semibold text-white hover:bg-white/25 disabled:opacity-60 cursor-pointer"
                  >
                    {analyzing && !previewUrl ? (
                      <>
                        <Sparkles className="h-3.5 w-3.5 animate-spin" />
                        <span>Finding...</span>
                      </>
                    ) : (
                      <span>Find</span>
                    )}
                  </button>
                )}
              </div>
              {voiceError && (
                <p className="text-xs text-amber-200">{voiceError}</p>
              )}
              {!previewUrl && analysis && analysis.status === 'MATCHED' && analysis.matchedService && (
                <div className="flex items-center gap-2 rounded-xl bg-white/15 px-3.5 py-2 text-xs text-emerald-100">
                  <Sparkles className="h-3.5 w-3.5 animate-pulse text-emerald-300" />
                  <span>
                    Matched <strong>{analysis.matchedService.name}</strong> — redirecting...
                  </span>
                </div>
              )}
              {!previewUrl && error && (
                <div className="rounded-xl border border-rose-300/40 bg-rose-500/20 px-3.5 py-2.5 text-xs text-rose-100">
                  {error}
                </div>
              )}
              {!previewUrl && analysis && !analyzing && analysis.status !== 'MATCHED' && (
                <div className="rounded-xl border border-amber-300/40 bg-black/25 px-3.5 py-2.5 text-xs space-y-1.5">
                  <div className="font-semibold text-amber-200">
                    {STATUS_LABELS[analysis.status] || 'Service Notice'}
                  </div>
                  <p className="text-white/95">{analysis.customerMessage}</p>
                  {analysis.status === 'DANGEROUS_ISSUE' && analysis.matchedService && (
                    <button
                      type="button"
                      onClick={() => executeRedirect(analysis)}
                      className="mt-1 inline-flex items-center gap-1 rounded-lg bg-white px-2.5 py-1 text-[11px] font-semibold text-rose-900 cursor-pointer"
                    >
                      <span>Request Urgent {analysis.matchedService.name}</span>
                      <ArrowRight className="h-3 w-3" />
                    </button>
                  )}
                  {(analysis.status === 'UNSUPPORTED_SERVICE' || analysis.status === 'AI_FAILURE') && (
                    <button
                      type="button"
                      onClick={openLiveServices}
                      className="mt-1 inline-flex items-center gap-1 rounded-lg bg-white/15 px-2.5 py-1 text-[11px] font-semibold text-white hover:bg-white/25 cursor-pointer"
                    >
                      <span>Browse Services</span>
                      <ExternalLink className="h-3 w-3" />
                    </button>
                  )}
                </div>
              )}
            </form>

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

              {(selectedFile || analysis) && (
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
          </div>

          {/* Right Column: Always show Upload Photo dropzone until a photo is selected */}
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

                  {analysis && !analyzing && analysis.status === 'MATCHED' && (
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

                {/* Non-matched or safety-gated scenarios */}
                {analysis && !analyzing && analysis.status !== 'MATCHED' && (
                  <div className="space-y-3">
                    {analysis.status === 'DANGEROUS_ISSUE' && (
                      <div className="rounded-xl border border-rose-300/60 bg-rose-600/30 p-3.5 space-y-2">
                        <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-rose-100">
                          <ShieldAlert className="h-4 w-4 text-rose-200" />
                          <span>Potentially Dangerous Issue</span>
                        </div>
                        <p className="text-sm font-semibold text-white">{analysis.customerMessage}</p>
                        {analysis.visualSummary && (
                          <p className="text-xs text-rose-100/90">{analysis.visualSummary}</p>
                        )}
                        {analysis.recommendedAction && (
                          <p className="rounded-lg bg-black/25 px-3 py-2 text-xs font-medium text-rose-50">
                            {analysis.recommendedAction}
                          </p>
                        )}
                        {analysis.matchedService && (
                          <button
                            type="button"
                            onClick={() => executeRedirect(analysis)}
                            className="mt-1 inline-flex items-center gap-1.5 rounded-lg bg-white px-3.5 py-2 text-xs font-semibold text-rose-900 hover:bg-rose-50 cursor-pointer"
                          >
                            <span>Request Urgent {analysis.matchedService.name}</span>
                            <ArrowRight className="h-3.5 w-3.5" />
                          </button>
                        )}
                      </div>
                    )}

                    {(analysis.status === 'UNRELATED_IMAGE' ||
                      analysis.status === 'UNRELATED_INPUT' ||
                      analysis.status === 'BLURRY_IMAGE' ||
                      analysis.status === 'MULTIPLE_ISSUES' ||
                      analysis.status === 'UNSUPPORTED_SERVICE') && (
                      <div className="rounded-xl border border-amber-300/40 bg-amber-500/15 p-3.5 space-y-2.5">
                        <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-amber-200">
                          <AlertTriangle className="h-4 w-4" />
                          <span>{STATUS_LABELS[analysis.status] || 'Please Check Your Photo'}</span>
                        </div>
                        <p className="text-sm font-medium text-white">{analysis.customerMessage}</p>
                        {analysis.detectedIssues?.length > 0 && (
                          <ul className="list-disc pl-5 text-xs text-amber-100/90 space-y-0.5">
                            {analysis.detectedIssues.map((issue, idx) => (
                              <li key={idx}>{issue}</li>
                            ))}
                          </ul>
                        )}
                        <div className="flex flex-wrap gap-2 pt-1">
                          <button
                            type="button"
                            onClick={() => fileInputRef.current?.click()}
                            className="rounded-lg bg-white px-3 py-1.5 text-xs font-semibold text-[#064c45] hover:bg-emerald-50 cursor-pointer"
                          >
                            Upload Another Photo
                          </button>
                          {analysis.status === 'UNSUPPORTED_SERVICE' && (
                            <button
                              type="button"
                              onClick={openLiveServices}
                              className="rounded-lg border border-white/25 bg-white/10 px-3 py-1.5 text-xs font-semibold text-white hover:bg-white/20 cursor-pointer"
                            >
                              Browse Services
                            </button>
                          )}
                        </div>
                      </div>
                    )}

                    {analysis.status === 'LOW_CONFIDENCE' && (
                      <div className="rounded-xl border border-emerald-300/40 bg-white/10 p-3.5 space-y-2.5">
                        <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-emerald-200">
                          <HelpCircle className="h-4 w-4" />
                          <span>Need More Details</span>
                        </div>
                        <p className="text-sm font-medium text-white">{analysis.customerMessage}</p>
                        {analysis.clarifyingQuestions?.length > 0 && (
                          <ul className="space-y-1 text-xs text-emerald-100/90">
                            {analysis.clarifyingQuestions.map((q, idx) => (
                              <li key={idx}>• {q}</li>
                            ))}
                          </ul>
                        )}
                      </div>
                    )}

                    {analysis.status === 'AI_FAILURE' && (
                      <div className="rounded-xl border border-rose-300/40 bg-rose-500/20 p-3.5 space-y-2.5">
                        <div className="flex items-center gap-2 text-xs font-bold uppercase tracking-wider text-rose-100">
                          <AlertTriangle className="h-4 w-4" />
                          <span>{STATUS_LABELS.AI_FAILURE}</span>
                        </div>
                        <p className="text-sm font-medium text-white">{analysis.customerMessage}</p>
                        <div className="flex flex-wrap gap-2 pt-1">
                          <button
                            type="button"
                            onClick={() =>
                              selectedFile
                                ? handleFileChosen(selectedFile)
                                : handleTextAnalyze(hint)
                            }
                            className="rounded-lg bg-white px-3 py-1.5 text-xs font-semibold text-[#064c45] hover:bg-emerald-50 cursor-pointer"
                          >
                            Try Again
                          </button>
                          <button
                            type="button"
                            onClick={openLiveServices}
                            className="rounded-lg border border-white/25 bg-white/10 px-3 py-1.5 text-xs font-semibold text-white hover:bg-white/20 cursor-pointer"
                          >
                            Browse Services
                          </button>
                        </div>
                      </div>
                    )}
                  </div>
                )}

                {/* Successful MATCHED result */}
                {analysis && !analyzing && analysis.status === 'MATCHED' && analysis.matchedService && (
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
                          <span className="text-[11px] text-emerald-100/60">Gemini Vision</span>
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
            <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-sm font-semibold">
                <MessageSquare className="h-4 w-4 text-emerald-300" />
                <span>
                  {analysis.status === 'LOW_CONFIDENCE'
                    ? 'Revora Assistant — Answer to Identify Your Service'
                    : 'Revora Assistant — Clarify or Ask About Pricing'}
                </span>
              </div>
              <div className="flex flex-wrap gap-1.5">
                {(analysis.status === 'LOW_CONFIDENCE'
                  ? ['Water is leaking from a pipe', 'Switchboard or wiring issue', 'Bathroom hard-water stains']
                  : ['What is included?', 'How much does it start at?', 'Is this urgent?']
                ).map((q) => (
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
                      {msg.questions?.length > 0 && (
                        <ul className="mt-1.5 space-y-1 text-xs text-emerald-200/90">
                          {msg.questions.map((q, qIdx) => (
                            <li key={qIdx}>• {q}</li>
                          ))}
                        </ul>
                      )}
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
                placeholder="Describe the issue briefly so we can match the right REVORA service..."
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
