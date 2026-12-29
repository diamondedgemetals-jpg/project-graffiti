import React, { useRef, useState } from "react";
import {
  GraffitiAspectRatio,
  GraffitiStyle,
  PipelineStage,
  UpscalerProviderName,
} from "./types";
import { useGraffiti8kGenerator } from "./useGraffiti8kGenerator";
import "./Graffiti8kGenerator.css";

export interface Graffiti8kGeneratorProps {
  apiBaseUrl?: string;
  authToken?: string;
}

const STYLE_OPTIONS: Array<{ id: GraffitiStyle; label: string }> = [
  { id: "wildstyle", label: "Wildstyle" },
  { id: "burner", label: "Burner" },
  { id: "bubble", label: "Bubble" },
  { id: "blockbuster", label: "Blockbuster" },
  { id: "throwup", label: "Throw-up" },
  { id: "tag", label: "Handstyle Tag" },
];

const ASPECT_OPTIONS: GraffitiAspectRatio[] = ["16:9", "4:3", "1:1", "3:4", "9:16"];

const PIPELINE_STEPS: Array<{ key: PipelineStage; label: string }> = [
  { key: "enhancing_prompt", label: "1. Prompt Enhancement" },
  { key: "generating_base", label: "2. Base Render" },
  { key: "upscaling_8k", label: "3. 8K AI Upscale" },
  { key: "complete", label: "4. 8K Ready" },
];

function getStepState(
  stepKey: PipelineStage,
  currentStage: PipelineStage
): "done" | "active" | "pending" {
  const order: PipelineStage[] = [
    "queued",
    "enhancing_prompt",
    "generating_base",
    "upscaling_8k",
    "complete",
  ];
  const stepIdx = order.indexOf(stepKey);
  const currentIdx = order.indexOf(currentStage);
  if (currentIdx === -1) return "pending";
  if (currentStage === "complete" || currentIdx > stepIdx) return "done";
  if (currentIdx === stepIdx) return "active";
  return "pending";
}

export const Graffiti8kGenerator: React.FC<Graffiti8kGeneratorProps> = ({
  apiBaseUrl = "",
  authToken,
}) => {
  const [userPrompt, setUserPrompt] = useState(
    "3D interlocking wildstyle graffiti on Venice Beach surrounded by skateboarders holding spray cans"
  );
  const [letteringText, setLetteringText] = useState("");
  const [style, setStyle] = useState<GraffitiStyle>("wildstyle");
  const [aspectRatio, setAspectRatio] = useState<GraffitiAspectRatio>("16:9");
  const [provider, setProvider] = useState<UpscalerProviderName>("magnific");
  const [showEnhancedPrompt, setShowEnhancedPrompt] = useState(false);

  // 8K Zoom & Pan viewport state
  const [zoom, setZoom] = useState(1);
  const [pan, setPan] = useState({ x: 0, y: 0 });
  const dragRef = useRef<{ active: boolean; startX: number; startY: number; origX: number; origY: number }>({
    active: false,
    startX: 0,
    startY: 0,
    origX: 0,
    origY: 0,
  });

  const {
    stage,
    progress,
    stageMessage,
    enhancedPrompt,
    baseImagePreviewUrl,
    result,
    error,
    isGenerating,
    elapsedSeconds,
    generate,
    cancel,
    reset,
    download8k,
  } = useGraffiti8kGenerator({ apiBaseUrl, authToken });

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!userPrompt.trim() || isGenerating) return;
    setZoom(1);
    setPan({ x: 0, y: 0 });
    await generate({
      user_prompt: userPrompt.trim(),
      graffiti_style: style,
      lettering_text: letteringText.trim() || undefined,
      aspect_ratio: aspectRatio,
      upscaler_provider: provider,
    });
  };

  const adjustZoom = (delta: number) => {
    setZoom((prev) => {
      const next = Math.min(5, Math.max(1, Number((prev + delta).toFixed(2))));
      if (next === 1) setPan({ x: 0, y: 0 });
      return next;
    });
  };

  const handleWheel: React.WheelEventHandler<HTMLDivElement> = (e) => {
    if (!result && !baseImagePreviewUrl) return;
    e.preventDefault();
    adjustZoom(e.deltaY < 0 ? 0.35 : -0.35);
  };

  const handlePointerDown: React.PointerEventHandler<HTMLDivElement> = (e) => {
    if (zoom <= 1) return;
    dragRef.current = {
      active: true,
      startX: e.clientX,
      startY: e.clientY,
      origX: pan.x,
      origY: pan.y,
    };
    e.currentTarget.setPointerCapture(e.pointerId);
  };

  const handlePointerMove: React.PointerEventHandler<HTMLDivElement> = (e) => {
    if (!dragRef.current.active) return;
    setPan({
      x: dragRef.current.origX + (e.clientX - dragRef.current.startX),
      y: dragRef.current.origY + (e.clientY - dragRef.current.startY),
    });
  };

  const handlePointerUp: React.PointerEventHandler<HTMLDivElement> = () => {
    dragRef.current.active = false;
  };

  const previewSrc = result?.imageUrl || baseImagePreviewUrl;

  return (
    <section className="g8k-shell">
      <header className="g8k-header">
        <div>
          <span className="g8k-badge">8K ULTRA HD PIPELINE</span>
          <h2>Custom 8K Graffiti Generator</h2>
        </div>
        {result && (
          <div className="g8k-meta">
            <span>
              {result.estimatedDimensions.width} x {result.estimatedDimensions.height}
            </span>
            <span>{result.provider === "magnific" ? "Magnific 4x" : "CrispEdge 4x"}</span>
          </div>
        )}
      </header>

      <form className="g8k-form" onSubmit={handleSubmit}>
        <label className="g8k-label" htmlFor="g8k-prompt">
          Scene Description
        </label>
        <textarea
          id="g8k-prompt"
          className="g8k-textarea"
          rows={3}
          value={userPrompt}
          onChange={(e) => setUserPrompt(e.target.value)}
          placeholder="Describe your graffiti mural, surface, and surrounding environment..."
          disabled={isGenerating}
        />

        <div className="g8k-row">
          <div className="g8k-field">
            <label className="g8k-label" htmlFor="g8k-lettering">
              Custom Lettering (optional, preserved verbatim)
            </label>
            <input
              id="g8k-lettering"
              type="text"
              className="g8k-input"
              maxLength={48}
              value={letteringText}
              onChange={(e) => setLetteringText(e.target.value)}
              placeholder="e.g. VENICE KINGS"
              disabled={isGenerating}
            />
          </div>

          <div className="g8k-field">
            <label className="g8k-label" htmlFor="g8k-provider">
              8K Upscaler Engine
            </label>
            <select
              id="g8k-provider"
              className="g8k-select"
              value={provider}
              onChange={(e) => setProvider(e.target.value as UpscalerProviderName)}
              disabled={isGenerating}
            >
              <option value="magnific">Magnific AI (4x Precision/Creative)</option>
              <option value="crisp_edge">CrispEdge (Clarity / Real-ESRGAN 4x)</option>
            </select>
          </div>
        </div>

        <div className="g8k-group">
          <span className="g8k-label">Graffiti Style</span>
          <div className="g8k-pills">
            {STYLE_OPTIONS.map((opt) => (
              <button
                key={opt.id}
                type="button"
                className={`g8k-pill ${style === opt.id ? "active" : ""}`}
                onClick={() => setStyle(opt.id)}
                disabled={isGenerating}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>

        <div className="g8k-group">
          <span className="g8k-label">Aspect Ratio</span>
          <div className="g8k-pills">
            {ASPECT_OPTIONS.map((ratio) => (
              <button
                key={ratio}
                type="button"
                className={`g8k-pill ${aspectRatio === ratio ? "active" : ""}`}
                onClick={() => setAspectRatio(ratio)}
                disabled={isGenerating}
              >
                {ratio}
              </button>
            ))}
          </div>
        </div>

        <div className="g8k-actions">
          <button
            type="submit"
            className="g8k-btn-primary"
            disabled={isGenerating || !userPrompt.trim()}
          >
            {isGenerating ? `Generating 8K... (${elapsedSeconds}s)` : "Generate 8K Graffiti"}
          </button>
          {isGenerating && (
            <button type="button" className="g8k-btn-secondary" onClick={cancel}>
              Cancel
            </button>
          )}
          {!isGenerating && (result || error) && (
            <button type="button" className="g8k-btn-secondary" onClick={reset}>
              Reset
            </button>
          )}
        </div>
      </form>

      {stage !== "idle" && (
        <div className="g8k-progress-card">
          <div className="g8k-progress-header">
            <strong>{stageMessage || "Working..."}</strong>
            <span>{progress}%</span>
          </div>
          <div className="g8k-progress-track">
            <div className="g8k-progress-fill" style={{ width: `${progress}%` }} />
          </div>
          <div className="g8k-steps">
            {PIPELINE_STEPS.map((step) => {
              const state = getStepState(step.key, stage);
              return (
                <div key={step.key} className={`g8k-step ${state}`}>
                  {step.label}
                </div>
              );
            })}
          </div>
          {enhancedPrompt && (
            <div className="g8k-enhanced">
              <button
                type="button"
                className="g8k-link"
                onClick={() => setShowEnhancedPrompt((v) => !v)}
              >
                {showEnhancedPrompt ? "Hide enhanced Gemini prompt" : "View enhanced Gemini prompt"}
              </button>
              {showEnhancedPrompt && <p className="g8k-enhanced-text">{enhancedPrompt}</p>}
            </div>
          )}
        </div>
      )}

      {error && (
        <div className="g8k-error" role="alert">
          {error}
        </div>
      )}

      {previewSrc && (
        <div className="g8k-preview-card">
          <div className="g8k-preview-toolbar">
            <div className="g8k-zoom-controls">
              <button type="button" onClick={() => adjustZoom(-0.5)} disabled={zoom <= 1}>
                -
              </button>
              <span>{Math.round(zoom * 100)}%</span>
              <button type="button" onClick={() => adjustZoom(0.5)} disabled={zoom >= 5}>
                +
              </button>
              <button
                type="button"
                onClick={() => {
                  setZoom(1);
                  setPan({ x: 0, y: 0 });
                }}
              >
                Fit
              </button>
              <button type="button" onClick={() => setZoom(3)}>
                Inspect 300%
              </button>
            </div>

            {result ? (
              <button type="button" className="g8k-btn-download" onClick={download8k}>
                Download 8K PNG
              </button>
            ) : (
              <span className="g8k-preview-tag">Base Preview (Upscaling to 8K...)</span>
            )}
          </div>

          <div
            className={`g8k-viewport ${zoom > 1 ? "pannable" : ""}`}
            onWheel={handleWheel}
            onPointerDown={handlePointerDown}
            onPointerMove={handlePointerMove}
            onPointerUp={handlePointerUp}
            onPointerCancel={handlePointerUp}
          >
            <img
              src={previewSrc}
              alt="Generated 8K graffiti mural"
              draggable={false}
              style={{
                transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom})`,
              }}
            />
          </div>
        </div>
      )}
    </section>
  );
};
