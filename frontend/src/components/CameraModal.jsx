import { useEffect, useRef, useState } from 'react';
import { AlertTriangle, Camera, RefreshCw, Upload, X } from 'lucide-react';

export default function CameraModal({ open, onClose, onCapture }) {
  const videoRef = useRef(null);
  const streamRef = useRef(null);
  const nativeCameraInputRef = useRef(null);

  const [error, setError] = useState('');
  const [ready, setReady] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!open) return undefined;

    let active = true;
    setError('');
    setReady(false);

    async function acquireStream() {
      if (!navigator.mediaDevices?.getUserMedia) {
        throw new Error('LIVE_CAMERA_UNAVAILABLE');
      }
      if (navigator.mediaDevices.enumerateDevices) {
        const devices = await navigator.mediaDevices.enumerateDevices();
        const hasVideoInput = devices.some((d) => d.kind === 'videoinput');
        if (!hasVideoInput) {
          throw new Error('NO_CAMERA_DEVICE');
        }
      }
      try {
        return await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { ideal: 'environment' } },
          audio: false,
        });
      } catch (err) {
        if (err?.name === 'OverconstrainedError' || err?.name === 'ConstraintNotSatisfiedError') {
          return navigator.mediaDevices.getUserMedia({ video: true, audio: false });
        }
        throw err;
      }
    }

    async function startCamera() {
      try {
        const stream = await acquireStream();
        if (!active) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        streamRef.current = stream;
        const video = videoRef.current;
        if (video) {
          video.srcObject = stream;
          video.onloadedmetadata = async () => {
            try {
              await video.play();
              if (active) setReady(true);
            } catch {
              if (active) {
                setError(
                  'Unable to start live camera preview on this device. Please check your camera settings or upload a photo instead.'
                );
              }
            }
          };
        }
      } catch (err) {
        if (!active) return;
        if (err?.message === 'LIVE_CAMERA_UNAVAILABLE') {
          setError(
            "The device or browser you're currently using does not support live camera access. Please check your browser/camera settings or upload a photo instead."
          );
        } else if (err?.name === 'NotAllowedError' || err?.name === 'PermissionDeniedError') {
          setError(
            'Camera permission is currently blocked. Please allow camera access in your browser or device settings and click Retry, or upload a photo instead.'
          );
        } else if (err?.name === 'NotReadableError' || err?.name === 'TrackStartError') {
          setError(
            'Your camera is currently in use by another app or blocked by system privacy settings. Please check your camera settings and try again.'
          );
        } else {
          setError(
            "The device you're currently using does not have an available camera. Please check your camera settings or upload a photo instead."
          );
        }
      }
    }

    startCamera();

    return () => {
      active = false;
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
        streamRef.current = null;
      }
    };
  }, [open, attempt]);

  if (!open) return null;

  const handleSnap = () => {
    const video = videoRef.current;
    if (!video || !ready) return;

    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth || 1280;
    canvas.height = video.videoHeight || 720;
    const ctx = canvas.getContext('2d');
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);

    canvas.toBlob(
      (blob) => {
        if (!blob) return;
        const file = new File([blob], `revora-capture-${Date.now()}.jpg`, { type: 'image/jpeg' });
        onCapture(file);
        onClose();
      },
      'image/jpeg',
      0.92
    );
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/75 p-4 backdrop-blur-sm">
      <div className="w-full max-w-lg overflow-hidden rounded-2xl bg-[#074d46] text-white shadow-2xl border border-white/15">
        <div className="flex items-center justify-between border-b border-white/10 px-5 py-3.5">
          <div className="flex items-center gap-2 font-semibold">
            <Camera className="h-5 w-5 text-emerald-300" />
            <span>Revora Lens — Take a Photo</span>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1.5 text-white/75 hover:bg-white/10 hover:text-white cursor-pointer"
            aria-label="Close camera"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="relative aspect-video bg-black flex items-center justify-center">
          <input
            ref={nativeCameraInputRef}
            type="file"
            accept="image/*"
            capture="environment"
            className="hidden"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) {
                onCapture(file);
                onClose();
              }
              e.target.value = '';
            }}
          />

          {error ? (
            <div className="px-6 text-center space-y-4">
              <div className="mx-auto flex h-10 w-10 items-center justify-center rounded-full bg-amber-400/20 text-amber-200">
                <AlertTriangle className="h-5 w-5" />
              </div>
              <p className="text-sm leading-relaxed text-amber-100">{error}</p>
              <div className="flex flex-wrap justify-center gap-2">
                <button
                  type="button"
                  onClick={() => nativeCameraInputRef.current?.click()}
                  className="inline-flex items-center gap-2 rounded-xl bg-white px-4 py-2 text-xs font-semibold text-[#074d46] hover:bg-emerald-50 cursor-pointer"
                >
                  <Upload className="h-4 w-4" />
                  <span>Open Device Camera / Photo</span>
                </button>
                <button
                  type="button"
                  onClick={() => setAttempt((a) => a + 1)}
                  className="inline-flex items-center gap-1.5 rounded-xl border border-white/25 px-3.5 py-2 text-xs font-medium text-white hover:bg-white/10 cursor-pointer"
                >
                  <RefreshCw className="h-3.5 w-3.5" />
                  <span>Retry Camera</span>
                </button>
              </div>
            </div>
          ) : (
            <>
              <video ref={videoRef} playsInline muted className="h-full w-full object-cover" />
              <div className="pointer-events-none absolute inset-6 rounded-xl border-2 border-dashed border-emerald-300/60" />
            </>
          )}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2 px-5 py-4 bg-[#053a35]">
          <span className="text-xs text-emerald-100/80">
            Point at the leaking pipe, stain, or broken fixture
          </span>
          <div className="flex gap-2">
            <button
              type="button"
              onClick={onClose}
              className="rounded-xl border border-white/20 px-4 py-2 text-sm font-medium hover:bg-white/10 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="button"
              disabled={!ready || Boolean(error)}
              onClick={handleSnap}
              className="inline-flex items-center gap-2 rounded-xl bg-white px-4 py-2 text-sm font-semibold text-[#074d46] shadow hover:bg-emerald-50 disabled:opacity-50 cursor-pointer"
            >
              {ready ? <Camera className="h-4 w-4" /> : <RefreshCw className="h-4 w-4 animate-spin" />}
              Capture &amp; Analyze
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
