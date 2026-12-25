/**
 * Architectural SVG + CSS motion scenes for Bank of Mars.
 *
 * Exports:
 *  - `<HeliocentricOrrery />`: Sun–Earth–Mars mission-plate schematic with smooth
 *    GPU-composited geometry switching between `clear2026` and `conj2028`.
 *  - `<AstronautRelay />`: Calm EVA astronaut & Gale Crater horizon relay micro-scene.
 *
 * Style contract: Slate Monograph (`DESIGN.md`). Zero external assets, zero glows,
 * zero drop shadows, pure `transform` & `opacity` motion (`< 0.25 Hz` pulses).
 * Stylesheet: import `'./styles/orbital.css'` (from `src/main.tsx` after `app.css`).
 */

import { useId, useMemo } from 'react';

export type OrbitalScenarioId = 'clear2026' | 'conj2028';

export type OrbitalPhase =
  | 'IDLE'
  | 'QUEUED'
  | 'OUTBOUND'
  | 'MARS_COMMIT'
  | 'RETURN_ACK'
  | 'SETTLED'
  | 'CANCELLED'
  | 'DEAD_LETTER';

export type OrbitalDirection = 'EARTH_TO_MARS' | 'MARS_TO_EARTH' | 'MARS_TO_MARS';

export interface HeliocentricOrreryProps {
  /** Active orbital scenario controlling heliocentric geometry and telemetry. */
  scenarioId: OrbitalScenarioId;
  /** Normalised progress in `0..1` along the active leg (`OUTBOUND`, `RETURN_ACK`, or `DEAD_LETTER` freeze point). */
  progress: number;
  /** Current settlement lifecycle phase driving pulse tint and packet visibility. */
  phase: OrbitalPhase;
  /** Payment corridor direction. Defaults to `'EARTH_TO_MARS'`. */
  direction?: OrbitalDirection;
  /** Optional wrapper class name. */
  className?: string;
}

export interface AstronautRelayProps {
  /** Active orbital scenario controlling Earth-reticle occlusion and beacon hue. */
  scenarioId: OrbitalScenarioId;
  /** Current settlement lifecycle phase controlling beacon state and motion stillness. */
  phase: OrbitalPhase;
  /** Payment corridor direction. Defaults to `'EARTH_TO_MARS'`. */
  direction?: OrbitalDirection;
  /** Optional short caption shown in the bottom plate register. */
  caption?: string;
  /** Optional wrapper class name. */
  className?: string;
}

/* --------------------------------------------------------------------------
 * Orbital plate geometry constants (viewBox 0 0 640 380, 1.00 AU = 90 px)
 * -------------------------------------------------------------------------- */

const SUN_X = 320;
const SUN_Y = 190;
const EARTH_ORBIT_R = 90;
const EARTH_GLOBE_R = 11.5;

const MARS_A = 138; // 1.524 AU scaled
const MARS_E = 0.0934;
const MARS_C = MARS_A * MARS_E; // focal offset = 12.8892 px
const MARS_B = MARS_A * Math.sqrt(1 - MARS_E * MARS_E); // 137.3964 px
const MARS_SEMI_LATUS = MARS_A * (1 - MARS_E * MARS_E); // 136.796 px
const MARS_ELLIPSE_CX = SUN_X - MARS_C; // perihelion at +X (0 deg)
const MARS_GLOBE_R = 9.5;
const CORONA_RADIUS = 34;

interface Point {
  readonly x: number;
  readonly y: number;
}

function clamp01(value: number): number {
  if (!Number.isFinite(value) || value <= 0) return 0;
  if (value >= 1) return 1;
  return value;
}

function degToRad(deg: number): number {
  return (deg * Math.PI) / 180;
}

function getEarthPosition(angleDeg: number): Point {
  const rad = degToRad(angleDeg);
  return {
    x: Number((SUN_X + EARTH_ORBIT_R * Math.cos(rad)).toFixed(2)),
    y: Number((SUN_Y + EARTH_ORBIT_R * Math.sin(rad)).toFixed(2)),
  };
}

function getMarsPosition(trueAnomalyDeg: number): Point {
  const rad = degToRad(trueAnomalyDeg);
  const r = MARS_SEMI_LATUS / (1 + MARS_E * Math.cos(rad));
  return {
    x: Number((SUN_X + r * Math.cos(rad)).toFixed(2)),
    y: Number((SUN_Y + r * Math.sin(rad)).toFixed(2)),
  };
}

// Clear 2026: Earth (-146°) & Mars (-34°) — clean left-to-right line clearing Sun by ~58.5 px.
const CLEAR_EARTH_POS = getEarthPosition(-146);
const CLEAR_MARS_POS = getMarsPosition(-34);

// Conjunction 2028: Earth (180°) — SOL — Mars (0° perihelion) collinear syzygy.
const CONJ_EARTH_POS = getEarthPosition(180);
const CONJ_MARS_POS = getMarsPosition(0);

function getLineGeometry(from: Point, fromR: number, to: Point, toR: number) {
  const dx = to.x - from.x;
  const dy = to.y - from.y;
  const centerDist = Math.hypot(dx, dy);
  const angleDeg = (Math.atan2(dy, dx) * 180) / Math.PI;
  const ux = dx / centerDist;
  const uy = dy / centerDist;
  const startX = from.x + ux * (fromR + 4);
  const startY = from.y + uy * (fromR + 4);
  const length = Math.max(0, centerDist - fromR - toR - 8);
  return { startX, startY, length, angleDeg };
}

function formatPhaseLabel(phase: OrbitalPhase): string {
  switch (phase) {
    case 'IDLE':
      return 'STANDBY';
    case 'QUEUED':
      return 'QUEUED';
    case 'OUTBOUND':
      return 'OUTBOUND';
    case 'MARS_COMMIT':
      return 'MARS COMMIT';
    case 'RETURN_ACK':
      return 'RETURN ACK';
    case 'SETTLED':
      return 'SETTLED';
    case 'CANCELLED':
      return 'CANCELLED';
    case 'DEAD_LETTER':
      return 'DEAD LETTER';
  }
}

function getPhaseTone(
  phase: OrbitalPhase,
  isMoratorium: boolean,
  isM2M: boolean,
): 'earth' | 'mars' | 'ochre' | 'crimson' | 'ink' | 'muted' {
  if (phase === 'DEAD_LETTER') return 'crimson';
  if (isM2M) return 'mars';
  if (isMoratorium) return 'ochre';
  switch (phase) {
    case 'OUTBOUND':
      return 'earth';
    case 'MARS_COMMIT':
    case 'RETURN_ACK':
      return 'mars';
    case 'SETTLED':
      return 'ink';
    case 'QUEUED':
    case 'IDLE':
    case 'CANCELLED':
      return 'muted';
  }
}

/* --------------------------------------------------------------------------
 * Component 1: <HeliocentricOrrery />
 * -------------------------------------------------------------------------- */

export function HeliocentricOrrery({
  scenarioId,
  progress,
  phase,
  direction = 'EARTH_TO_MARS',
  className,
}: HeliocentricOrreryProps) {
  const uid = useId();
  const earthClipId = `${uid}-earth-clip`;
  const marsClipId = `${uid}-mars-clip`;
  const safeProgress = clamp01(progress);
  const isM2M = direction === 'MARS_TO_MARS';
  const isM2E = direction === 'MARS_TO_EARTH';
  const isConj = scenarioId === 'conj2028';
  const isMoratorium = isConj && !isM2M;
  const isDeadLetter = phase === 'DEAD_LETTER';
  const isStill = isDeadLetter;

  const earthPos = isConj ? CONJ_EARTH_POS : CLEAR_EARTH_POS;
  const marsPos = isConj ? CONJ_MARS_POS : CLEAR_MARS_POS;

  // Clear-link beam always runs from origin planet limb to remote planet limb.
  const clearBeam = useMemo(() => {
    const origin = isM2E ? CLEAR_MARS_POS : CLEAR_EARTH_POS;
    const originR = isM2E ? MARS_GLOBE_R : EARTH_GLOBE_R;
    const dest = isM2E ? CLEAR_EARTH_POS : CLEAR_MARS_POS;
    const destR = isM2E ? EARTH_GLOBE_R : MARS_GLOBE_R;
    return getLineGeometry(origin, originR, dest, destR);
  }, [isM2E]);

  const outboundScale = useMemo(() => {
    if (isM2M || isMoratorium || phase === 'IDLE' || phase === 'QUEUED' || phase === 'CANCELLED') {
      return 0;
    }
    if (phase === 'OUTBOUND') return safeProgress;
    return 1;
  }, [isM2M, isMoratorium, phase, safeProgress]);

  const returnScale = useMemo(() => {
    if (
      isM2M ||
      isMoratorium ||
      phase === 'IDLE' ||
      phase === 'QUEUED' ||
      phase === 'OUTBOUND' ||
      phase === 'MARS_COMMIT' ||
      phase === 'CANCELLED'
    ) {
      return 0;
    }
    if (phase === 'RETURN_ACK') return safeProgress;
    if (phase === 'DEAD_LETTER') {
      return safeProgress > 0 && safeProgress < 1 ? safeProgress : 0.48;
    }
    return 1;
  }, [isM2M, isMoratorium, phase, safeProgress]);

  // Packet position along the clear line-of-sight beam (`0` = origin limb, `length` = remote limb).
  const packetState = useMemo(() => {
    if (isM2M || isMoratorium) {
      return { visible: false, dist: 0, kind: 'outbound' as const };
    }
    switch (phase) {
      case 'OUTBOUND':
        return { visible: true, dist: clearBeam.length * safeProgress, kind: 'outbound' as const };
      case 'MARS_COMMIT':
        return { visible: true, dist: clearBeam.length, kind: 'return' as const };
      case 'RETURN_ACK':
        return {
          visible: true,
          dist: clearBeam.length * (1 - safeProgress),
          kind: 'return' as const,
        };
      case 'DEAD_LETTER': {
        const dlqFraction =
          safeProgress > 0.12 && safeProgress < 0.88 ? safeProgress : 0.52;
        return {
          visible: true,
          dist: clearBeam.length * dlqFraction,
          kind: 'error' as const,
        };
      }
      case 'QUEUED':
        return { visible: true, dist: 0, kind: 'queued' as const };
      case 'IDLE':
      case 'SETTLED':
      case 'CANCELLED':
        return { visible: false, dist: 0, kind: 'outbound' as const };
    }
  }, [clearBeam.length, isM2M, isMoratorium, phase, safeProgress]);

  const tone = getPhaseTone(phase, isMoratorium, isM2M);
  const phaseLabel = formatPhaseLabel(phase);

  // Conjunction halted link coordinates (stops cleanly outside r=34 solar-corona ring).
  const conjOriginX = isM2E ? CONJ_MARS_POS.x - MARS_GLOBE_R - 4 : CONJ_EARTH_POS.x + EARTH_GLOBE_R + 4;
  const conjStopX = isM2E ? SUN_X + CORONA_RADIUS + 8 : SUN_X - CORONA_RADIUS - 8;
  const conjPacketX = isM2E ? conjStopX + 8 : conjStopX - 8;
  const conjOccludedStartX = isM2E ? SUN_X - CORONA_RADIUS - 4 : SUN_X + CORONA_RADIUS + 4;
  const conjOccludedEndX = isM2E ? CONJ_EARTH_POS.x + EARTH_GLOBE_R + 4 : CONJ_MARS_POS.x - MARS_GLOBE_R - 4;

  const ariaDescription = useMemo(() => {
    const scenarioText = isConj
      ? 'Solar conjunction 2028 alignment: Earth, Sun, and Mars collinear at 0.8 degrees SEP, approximately 370 million kilometres apart.'
      : 'Clear 2026 geometry: Earth and Mars with clear line of sight at 48.2 degrees SEP, 146.46 million kilometres apart, 8 minutes 9 seconds one-way light time.';

    if (isM2M) {
      return `Heliocentric orrery. Local Mars-to-Mars settlement executing inside Mars core ledger in under 200 milliseconds; unaffected by Earth link state. Phase: ${phaseLabel}.`;
    }
    if (isDeadLetter) {
      return `Heliocentric orrery. ${scenarioText} Transfer halted in DEAD_LETTER state mid-void with crimson marker awaiting operator retry.`;
    }
    if (isMoratorium) {
      return `Heliocentric orrery. ${scenarioText} Solar-corona occlusion zone active; uplink paused because SEP is below 2 degrees.`;
    }
    const pct = Math.round(safeProgress * 100);
    return `Heliocentric orrery. ${scenarioText} Direction: ${direction.replace(/_/g, ' ')}. Phase: ${phaseLabel} (${pct}% along active leg).`;
  }, [direction, isConj, isDeadLetter, isM2M, isMoratorium, phaseLabel, safeProgress]);

  const wrapperClass = [
    'orbital-plate',
    'orrery-plate',
    isStill ? 'is-still' : '',
    isMoratorium ? 'is-moratorium' : '',
    className ?? '',
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <figure className={wrapperClass}>
      <div className="orbital-plate-head mono">
        <span className="orbital-plate-title">HELIOCENTRIC ECLIPTIC · J2000</span>
        <span className={`orbital-status-tag is-${tone}`}>
          <span className="orbital-status-glyph" aria-hidden="true" />
          <span>{isM2M ? 'M2M LOCAL' : isMoratorium ? 'MORATORIUM' : phaseLabel}</span>
        </span>
      </div>

      <div className="orrery-canvas">
        <svg
          className="orrery-svg"
          viewBox="0 0 640 380"
          role="img"
          aria-label={ariaDescription}
          fill="none"
        >
          <defs>
            <clipPath id={earthClipId}>
              <circle cx="0" cy="0" r={EARTH_GLOBE_R} />
            </clipPath>
            <clipPath id={marsClipId}>
              <circle cx="0" cy="0" r={MARS_GLOBE_R} />
            </clipPath>
          </defs>

          {/* Outer mission-plate registration brackets */}
          <g className="orrery-reg-marks" aria-hidden="true">
            <path d="M16 28V16H28" />
            <path d="M624 28V16H612" />
            <path d="M16 352V364H28" />
            <path d="M624 352V364H612" />
          </g>

          {/* Ecliptic crosshair datum centred on SOL */}
          <g className="orrery-datum-grid" aria-hidden="true">
            <line x1="64" y1={SUN_Y} x2="576" y2={SUN_Y} />
            <line x1={SUN_X} y1="26" x2={SUN_X} y2="354" />
            {/* Fine vernal / solstice azimuth ticks */}
            <circle cx={SUN_X} cy={SUN_Y} r="174" className="orrery-outer-compass" />
            <line x1={SUN_X - 179} y1={SUN_Y} x2={SUN_X - 169} y2={SUN_Y} />
            <line x1={SUN_X + 169} y1={SUN_Y} x2={SUN_X + 179} y2={SUN_Y} />
            <line x1={SUN_X} y1={SUN_Y - 179} x2={SUN_X} y2={SUN_Y - 169} />
            <line x1={SUN_X} y1={SUN_Y + 169} x2={SUN_X} y2={SUN_Y + 179} />
          </g>

          {/* Mars eccentric orbit (1.52 AU, e = 0.0934) */}
          <ellipse
            cx={MARS_ELLIPSE_CX}
            cy={SUN_Y}
            rx={MARS_A}
            ry={MARS_B}
            className="orrery-orbit orrery-orbit-mars"
          />

          {/* Line of apsides subtle ticks (perihelion 1.38 AU / aphelion 1.67 AU) */}
          <g className="orrery-apsis-ticks" aria-hidden="true">
            <line x1={MARS_ELLIPSE_CX + MARS_A} y1={SUN_Y - 5} x2={MARS_ELLIPSE_CX + MARS_A} y2={SUN_Y + 5} />
            <line x1={MARS_ELLIPSE_CX - MARS_A} y1={SUN_Y - 5} x2={MARS_ELLIPSE_CX - MARS_A} y2={SUN_Y + 5} />
            <text x={MARS_ELLIPSE_CX - MARS_A - 8} y={SUN_Y - 9} textAnchor="end" className="orrery-svg-meta">
              1.67 AU
            </text>
            <text x={MARS_ELLIPSE_CX + MARS_A + 18} y={SUN_Y - 9} textAnchor="start" className="orrery-svg-meta">
              1.38 AU
            </text>
          </g>

          {/* Earth circular orbit (1.00 AU) */}
          <circle
            cx={SUN_X}
            cy={SUN_Y}
            r={EARTH_ORBIT_R}
            className="orrery-orbit orrery-orbit-earth"
          />

          {/* Orbit callout annotations */}
          <text
            x={SUN_X}
            y={SUN_Y + EARTH_ORBIT_R + 16}
            textAnchor="middle"
            className="orrery-svg-orbit-label orrery-is-earth"
          >
            1.00 AU
          </text>
          <text
            x={MARS_ELLIPSE_CX}
            y={SUN_Y + MARS_B + 16}
            textAnchor="middle"
            className="orrery-svg-orbit-label orrery-is-mars"
          >
            1.52 AU · e=0.0934
          </text>

          {/* CLEAR 2026 line-of-sight beam (rotated along chord for pure GPU scaleX rails) */}
          <g
            className={`orrery-link-layer${!isConj && !isM2M ? ' is-visible' : ''}`}
            aria-hidden="true"
          >
            <g
              transform={`translate(${clearBeam.startX.toFixed(2)} ${clearBeam.startY.toFixed(2)}) rotate(${clearBeam.angleDeg.toFixed(3)})`}
            >
              {/* Quiet baseline chord */}
              <line
                x1="0"
                y1="0"
                x2={clearBeam.length}
                y2="0"
                className="orrery-beam-base"
              />

              {/* Outbound cerulean light progress (pure GPU scaleX) */}
              <line
                x1="0"
                y1="0"
                x2={clearBeam.length}
                y2="0"
                className="orrery-beam-outbound"
                style={{ transform: `scaleX(${outboundScale})` }}
              />

              {/* Return iron-oxide ACK progress anchored at remote limb (pure GPU scaleX) */}
              <g transform={`translate(${clearBeam.length} 0) rotate(180)`}>
                <line
                  x1="0"
                  y1="0"
                  x2={clearBeam.length}
                  y2="0"
                  className="orrery-beam-return"
                  style={{ transform: `scaleX(${returnScale})` }}
                />
              </g>

              {/* Travelling light pulse or motionless DEAD_LETTER X */}
              {packetState.visible && (
                <g
                  className="orrery-packet-carrier"
                  style={{ transform: `translate3d(${packetState.dist.toFixed(2)}px, 0, 0)` }}
                >
                  {packetState.kind === 'error' ? (
                    <g className="orrery-dlq-mark">
                      <circle cx="0" cy="0" r="8" className="orrery-dlq-plate" />
                      <path d="M-3.5 -3.5L3.5 3.5M3.5 -3.5L-3.5 3.5" className="orrery-dlq-x" />
                    </g>
                  ) : packetState.kind === 'queued' ? (
                    <rect x="-4" y="-4" width="8" height="8" className="orrery-queued-mark" />
                  ) : (
                    <g>
                      <circle
                        cx="0"
                        cy="0"
                        r="8"
                        className={`orrery-packet-ring is-${packetState.kind}`}
                      />
                      <circle
                        cx="0"
                        cy="0"
                        r="3.2"
                        className={`orrery-packet-core is-${packetState.kind}`}
                      />
                    </g>
                  )}
                </g>
              )}
            </g>

            {/* Clear sightline metric tag tucked cleanly above the chord */}
            <g transform="translate(335 106)">
              <rect x="-74" y="-10" width="148" height="16" fill="#111418" />
              <text x="0" y="2" textAnchor="middle" className="orrery-svg-meta orrery-is-alabaster">
                {isDeadLetter ? 'ACK LOST · MID-VOID' : 'CLEAR LOS · 8m 09s OWLT'}
              </text>
            </g>
          </g>

          {/* CONJUNCTION 2028 solar-corona occlusion zone & halted signal */}
          <g
            className={`orrery-link-layer${isMoratorium ? ' is-visible' : ''}`}
            aria-hidden="true"
          >
            {/* Dashed corona occlusion boundary breathing gently via opacity only */}
            <g className="orrery-corona-zone" transform={`translate(${SUN_X} ${SUN_Y})`}>
              <circle cx="0" cy="0" r={CORONA_RADIUS} className="orrery-corona-fill" />
              <circle cx="0" cy="0" r={CORONA_RADIUS} className="orrery-corona-ring" />
              <circle cx="0" cy="0" r={CORONA_RADIUS + 6} className="orrery-corona-outer-tick" />
            </g>

            {/* Unobstructed partial leg stopping cleanly before the corona */}
            <line
              x1={conjOriginX}
              y1={SUN_Y}
              x2={conjStopX}
              y2={SUN_Y}
              className="orrery-conj-halt-line"
            />
            {/* Perpendicular stop gate */}
            <line
              x1={conjStopX}
              y1={SUN_Y - 7}
              x2={conjStopX}
              y2={SUN_Y + 7}
              className="orrery-conj-gate"
            />
            {/* Occluded behind-Sun shadow line */}
            <line
              x1={conjOccludedStartX}
              y1={SUN_Y}
              x2={conjOccludedEndX}
              y2={SUN_Y}
              className="orrery-conj-occluded-line"
            />

            {/* Halted packet before corona (or motionless crimson X in DEAD_LETTER) */}
            {isDeadLetter ? (
              <g transform={`translate(${conjPacketX} ${SUN_Y})`}>
                <circle cx="0" cy="0" r="8" className="orrery-dlq-plate" />
                <path d="M-3.5 -3.5L3.5 3.5M3.5 -3.5L-3.5 3.5" className="orrery-dlq-x" />
              </g>
            ) : (
              <g className="orrery-conj-halted-packet" transform={`translate(${conjPacketX} ${SUN_Y})`}>
                <circle cx="0" cy="0" r="6" className="orrery-conj-pulse-ring" />
                <polygon
                  points={isM2E ? '-3.5,0 3,-3.5 3,3.5' : '3.5,0 -3,-3.5 -3,3.5'}
                  className="orrery-conj-arrow"
                />
              </g>
            )}

            {/* Required crisp occlusion readout */}
            <g transform={`translate(${SUN_X} ${SUN_Y + 62})`}>
              <rect x="-86" y="-10" width="172" height="18" fill="#111418" />
              <text x="0" y="3" textAnchor="middle" className="orrery-svg-meta orrery-is-ochre">
                SEP &lt; 2° · Uplink paused
              </text>
            </g>
          </g>

          {/* SUN (SOL) — restrained concentric aperture rings rotating glacially */}
          <g transform={`translate(${SUN_X} ${SUN_Y})`} aria-hidden="true">
            <g className="orrery-sun-outer-ring">
              <circle cx="0" cy="0" r="25" className="orrery-sun-aperture-outer" />
              <line x1="-29" y1="0" x2="-22" y2="0" className="orrery-sun-tick" />
              <line x1="22" y1="0" x2="29" y2="0" className="orrery-sun-tick" />
              <line x1="0" y1="-29" x2="0" y2="-22" className="orrery-sun-tick" />
              <line x1="0" y1="22" x2="0" y2="29" className="orrery-sun-tick" />
            </g>
            <g className="orrery-sun-inner-ring">
              <circle cx="0" cy="0" r="18.5" className="orrery-sun-aperture-inner" />
            </g>
            <circle cx="0" cy="0" r="12" className="orrery-sun-core" />
            <circle cx="0" cy="0" r="12" className="orrery-sun-limb" />
            <path d="M-5 -7A8.5 8.5 0 0 1 6 -5" className="orrery-sun-spec" />
            <text
              x="0"
              y={isMoratorium ? -45 : 41}
              textAnchor="middle"
              className="orrery-svg-body-label orrery-is-ochre"
            >
              SOL
            </text>
          </g>

          {/* EARTH globe + orbiting Moon */}
          <g
            className="orrery-planet-node"
            style={{ transform: `translate3d(${earthPos.x}px, ${earthPos.y}px, 0)` }}
            aria-hidden="true"
          >
            {/* Orbit knockout + hairline locator ring */}
            <circle cx="0" cy="0" r={EARTH_GLOBE_R + 3.5} className="orrery-planet-halo-earth" />
            <circle cx="0" cy="0" r={EARTH_GLOBE_R + 1} fill="#111418" />

            {/* Subtle orbiting Moon on exact concentric bounding box for bulletproof cross-browser rotation */}
            <g className="orrery-moon-group">
              <circle cx="0" cy="0" r="24" fill="none" stroke="none" />
              <circle cx="0" cy="0" r="20.5" className="orrery-sub-orbit-earth" />
              <circle cx="20.5" cy="0" r="1.9" className="orrery-moon-dot" />
            </g>

            {/* Layered architectural globe with terminator shadow arc & alabaster limb */}
            <g clipPath={`url(#${earthClipId})`}>
              <circle cx="0" cy="0" r={EARTH_GLOBE_R} fill="#5DA3CF" />
              <path d="M-12 -2C-4 -5 5 -1 12 -4V12H-12Z" fill="#4689B5" opacity="0.55" />
              {/* Night-side terminator away from Sun (+X) */}
              <ellipse cx="-6.5" cy="0" rx="8.5" ry="13" fill="#111418" opacity="0.58" />
              {/* Technical meridian wireframe */}
              <ellipse cx="1" cy="0" rx="5" ry="12" fill="none" stroke="#F4F5F7" strokeWidth="0.6" opacity="0.28" />
              <line x1="-12" y1="0" x2="12" y2="0" stroke="#F4F5F7" strokeWidth="0.55" opacity="0.24" />
            </g>
            {/* Crisp alabaster horizon limb */}
            <circle cx="0" cy="0" r={EARTH_GLOBE_R} className="orrery-earth-limb" />
            <path d="M2 -10.5A11 11 0 0 1 10.5 2" className="orrery-limb-lit" />

            <g transform="translate(0 35)">
              <rect x="-24" y="-9" width="48" height="13" fill="#111418" />
              <text x="0" y="1" textAnchor="middle" className="orrery-svg-body-label orrery-is-earth">
                EARTH
              </text>
            </g>
          </g>

          {/* MARS globe + orbiting Phobos + optional local M2M ring */}
          <g
            className="orrery-planet-node"
            style={{ transform: `translate3d(${marsPos.x}px, ${marsPos.y}px, 0)` }}
            aria-hidden="true"
          >
            {isM2M && (
              <g className="orrery-m2m-local-group">
                <circle cx="0" cy="0" r="24" fill="none" stroke="none" />
                <circle cx="0" cy="0" r="16" className="orrery-m2m-ring-static" />
                <circle cx="0" cy="0" r="16" className="orrery-m2m-ring-pulse" />
              </g>
            )}

            <circle cx="0" cy="0" r={MARS_GLOBE_R + 3.5} className="orrery-planet-halo-mars" />
            <circle cx="0" cy="0" r={MARS_GLOBE_R + 1} fill="#111418" />

            {/* Orbiting Phobos dot */}
            <g className="orrery-phobos-group">
              <circle cx="0" cy="0" r="20" fill="none" stroke="none" />
              <circle cx="0" cy="0" r="16.5" className="orrery-sub-orbit-mars" />
              <circle cx="16.5" cy="0" r="1.45" className="orrery-phobos-dot" />
            </g>

            {/* Layered architectural Mars globe */}
            <g clipPath={`url(#${marsClipId})`}>
              <circle cx="0" cy="0" r={MARS_GLOBE_R} fill="#D47152" />
              <path d="M-10 1C-2 -2 4 3 10 0V10H-10Z" fill="#9E4E37" opacity="0.45" />
              {/* Subtle north polar cap */}
              <ellipse cx="0" cy="-8.2" rx="4.2" ry="1.8" fill="#F4F5F7" opacity="0.58" />
              {/* Night-side terminator facing outward from Sun */}
              <ellipse cx="6" cy="-1" rx="6.8" ry="11" fill="#111418" opacity="0.52" />
              <ellipse cx="-0.5" cy="0" rx="4" ry="10" fill="none" stroke="#F4F5F7" strokeWidth="0.55" opacity="0.22" />
            </g>
            <circle cx="0" cy="0" r={MARS_GLOBE_R} className="orrery-mars-limb" />
            <path d="M-8.5 -2A9 9 0 0 1 -2 -8.5" className="orrery-limb-lit-mars" />

            <g transform="translate(0 35)">
              <rect x="-20" y="-9" width="40" height="13" fill="#111418" />
              <text x="0" y="1" textAnchor="middle" className="orrery-svg-body-label orrery-is-mars">
                MARS
              </text>
            </g>

            {isM2M && (
              <g transform="translate(0 -32)">
                <rect x="-64" y="-9" width="128" height="14" fill="#111418" />
                <text x="0" y="2" textAnchor="middle" className="orrery-svg-meta orrery-is-mars">
                  LOCAL M2M · &lt; 200 ms
                </text>
              </g>
            )}
          </g>
        </svg>
      </div>

      <figcaption className="orrery-telemetry mono">
        <div className="orrery-telemetry-cell">
          <span className="orrery-tel-label">ELONGATION</span>
          <strong className={isMoratorium ? 'is-ochre' : undefined}>
            {isM2M ? 'LOCAL' : isConj ? 'SEP 0.8°' : 'SEP 48.2°'}
          </strong>
        </div>
        <div className="orrery-telemetry-cell">
          <span className="orrery-tel-label">RANGE</span>
          <strong>{isM2M ? '0.00 AU' : isConj ? '~370M km' : '146.46M km'}</strong>
        </div>
        <div className="orrery-telemetry-cell">
          <span className="orrery-tel-label">LIGHT-TIME</span>
          <strong className={isDeadLetter ? 'is-crimson' : isMoratorium ? 'is-ochre' : isM2M ? 'is-mars' : undefined}>
            {isM2M
              ? '< 200 ms ACID'
              : isDeadLetter
                ? 'HALTED (DLQ)'
                : isConj
                  ? 'Uplink paused'
                  : '8m 09s OWLT'}
          </strong>
        </div>
      </figcaption>
    </figure>
  );
}

/* --------------------------------------------------------------------------
 * Component 2: <AstronautRelay />
 * -------------------------------------------------------------------------- */

export function AstronautRelay({
  scenarioId,
  phase,
  direction = 'EARTH_TO_MARS',
  caption,
  className,
}: AstronautRelayProps) {
  const isM2M = direction === 'MARS_TO_MARS';
  const isConj = scenarioId === 'conj2028';
  const isMoratorium = isConj && !isM2M;
  const isDeadLetter = phase === 'DEAD_LETTER';
  const isMarsActive = phase === 'MARS_COMMIT' || isM2M;

  const beaconMode = isDeadLetter
    ? 'crimson'
    : isMarsActive
      ? 'mars'
      : isMoratorium
        ? 'ochre'
        : phase === 'OUTBOUND'
          ? 'earth'
          : phase === 'RETURN_ACK'
            ? 'mars'
            : phase === 'SETTLED'
              ? 'ink'
              : 'earth';

  const statusTagText = isDeadLetter
    ? 'DEAD LETTER'
    : isM2M
      ? 'M2M LOCAL'
      : phase === 'MARS_COMMIT'
        ? 'MARS COMMIT'
        : isMoratorium
          ? 'CONJUNCTION'
          : phase === 'RETURN_ACK'
            ? 'ACK UPLINK'
            : phase === 'OUTBOUND'
              ? 'INBOUND RX'
              : phase === 'SETTLED'
                ? 'NOMINAL'
                : 'RELAY IDLE';

  const resolvedCaption =
    caption ??
    (isDeadLetter
      ? 'ACK path halted · Manual four-eyes retry\u00A0required.'
      : isM2M
        ? 'Gale Crater core ledger settling locally (<\u00A0200\u00A0ms).'
        : phase === 'MARS_COMMIT'
          ? 'Mars core commit irrevocable · Preparing signed\u00A0ACK.'
          : isMoratorium
            ? 'Solar plasma blocks Earth uplink · Local core\u00A0UP.'
            : phase === 'RETURN_ACK'
              ? 'Signed acknowledgement radiating toward\u00A0Earth.'
              : phase === 'OUTBOUND'
                ? 'Listening for incoming Earth-originated\u00A0frame.'
                : 'Gale Crater station listening · Local core\u00A0nominal.');

  const ariaDescription = `EVA astronaut relay scene above Gale Crater horizon. ${resolvedCaption} Distant Earth reticle is ${isMoratorium ? 'occluded by solar conjunction' : 'visible in the upper-left sky'}.`;

  const wrapperClass = [
    'orbital-plate',
    'astro-plate',
    `is-beacon-${beaconMode}`,
    isDeadLetter ? 'is-still' : '',
    isMoratorium ? 'is-moratorium' : '',
    isMarsActive ? 'is-mars-active' : '',
    className ?? '',
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <figure className={wrapperClass}>
      <div className="orbital-plate-head mono">
        <span className="orbital-plate-title">GALE CRATER · 4.5°S 137.4°E</span>
        <span className={`orbital-status-tag is-${beaconMode}`}>
          <span className="orbital-status-glyph" aria-hidden="true" />
          <span>{statusTagText}</span>
        </span>
      </div>

      <div className="astro-canvas">
        <svg
          className="astro-svg"
          viewBox="0 0 360 220"
          role="img"
          aria-label={ariaDescription}
          fill="none"
        >
          {/* Matte horizon dust tint — restrained flat wash, no neon glow */}
          <rect x="0" y="138" width="360" height="82" fill="#D47152" opacity="0.03" />

          {/* Corner plate registration hairlines */}
          <g className="orrery-reg-marks" aria-hidden="true">
            <path d="M12 22V12H22" />
            <path d="M348 22V12H338" />
            <path d="M12 198V208H22" />
            <path d="M348 198V208H338" />
          </g>

          {/* Subtle celestial azimuth arc & zenith ticks */}
          <g className="astro-sky-grid" aria-hidden="true">
            <path d="M48 164A138 138 0 0 1 312 164" />
            <line x1="180" y1="22" x2="180" y2="30" />
            <line x1="90" y1="54" x2="95" y2="59" />
            <line x1="270" y1="54" x2="265" y2="59" />
          </g>

          {/* Distant tiny Earth dot in the Martian sky + technical reticle */}
          <g transform="translate(76 54)" aria-hidden="true">
            <circle cx="0" cy="0" r="14" fill="none" stroke="none" />
            <circle
              cx="0"
              cy="0"
              r="7.5"
              className={`astro-earth-reticle${isMoratorium ? ' is-occluded' : ''}`}
            />
            <line x1="-11" y1="0" x2="-8" y2="0" className="astro-reticle-tick" />
            <line x1="8" y1="0" x2="11" y2="0" className="astro-reticle-tick" />
            <line x1="0" y1="-11" x2="0" y2="-8" className="astro-reticle-tick" />
            <line x1="0" y1="8" x2="0" y2="11" className="astro-reticle-tick" />
            <circle
              cx="0"
              cy="0"
              r="2.6"
              className={`astro-earth-dot${isMoratorium ? ' is-occluded' : ''}`}
            />
            {isMoratorium && (
              <path d="M-8 -8L8 8" className="astro-earth-occult-slash" />
            )}
            <text
              x={isMoratorium ? 0 : 16}
              y={isMoratorium ? -18 : 4}
              textAnchor={isMoratorium ? 'middle' : 'start'}
              className="astro-svg-label"
            >
              {isMoratorium ? 'SOL / EARTH' : 'EARTH'}
            </text>
          </g>

          {/* Subtle radio-sightline dashed rule from Gale relay dish feed horn toward Earth */}
          <line
            x1="270"
            y1="128"
            x2="86"
            y2="58"
            className={`astro-uplink-axis${isMoratorium ? ' is-occluded' : ''}`}
            aria-hidden="true"
          />

          {/* Distant Mount Sharp (Aeolis Mons) ridge profile */}
          <path
            d="M0 166L44 156L84 148L118 153L156 138L192 128L220 135L256 146L296 151L332 144L360 150V220H0Z"
            className="astro-ridge-far"
            aria-hidden="true"
          />

          {/* Gale Crater near rim horizon line */}
          <path
            d="M0 174L38 170L76 173L116 167L160 169L202 164L244 166L282 161L322 165L360 162V220H0Z"
            className="astro-ridge-near"
            aria-hidden="true"
          />
          <line x1="16" y1="194" x2="344" y2="194" className="astro-datum-line" aria-hidden="true" />
          <g className="astro-datum-ticks" aria-hidden="true">
            <line x1="60" y1="191" x2="60" y2="197" />
            <line x1="120" y1="191" x2="120" y2="197" />
            <line x1="180" y1="189" x2="180" y2="199" />
            <line x1="240" y1="191" x2="240" y2="197" />
            <line x1="300" y1="191" x2="300" y2="197" />
          </g>

          {/* Crater relay mast + parabolic dish oriented toward Earth */}
          <g className="astro-relay-mast" aria-hidden="true">
            {/* Tripod base */}
            <path d="M278 138V163M278 151L267 164M278 151L290 164" className="astro-mast-line" />
            {/* Small junction box / tether socket */}
            <rect x="274" y="154" width="8" height="7" fill="#181C22" stroke="#C4CCD6" strokeWidth="1.1" />
            {/* Parabolic dish angled toward upper-left Earth reticle */}
            <g transform="translate(275 130) rotate(-69)">
              <path d="M-12 0Q0 10 12 0" className="astro-dish-arc" />
              <line x1="0" y1="4" x2="0" y2="-4" className="astro-mast-line" />
              <circle cx="0" cy="-5" r="1.6" className="astro-dish-feed" />
            </g>
            {/* Slow expanding telemetry wave arc oriented along Earth boresight */}
            <g transform="translate(270 128) rotate(-159)">
              <path d="M6 -9A11 11 0 0 1 6 9" className="astro-dish-pulse-arc" />
            </g>
          </g>

          {/* Curved umbilical tether anchored to relay mast socket (274, 158) and suit waist port (166, 112) */}
          <g className="astro-tether-group" aria-hidden="true">
            <path
              d="M166 112C194 148 234 168 274 158"
              className="astro-tether-shadow"
            />
            <path
              d="M166 112C194 148 234 168 274 158"
              className="astro-tether-line"
            />
          </g>

          {/* EVA Astronaut — restrained architectural line-art drifting smoothly in low-g */}
          <g className="astro-float-group" aria-hidden="true">
            <g transform="translate(154 68)">
              {/* Ground shadow indicator dot on crater floor (stays crisp & quiet) */}

              {/* Slim whip comms antenna behind backpack */}
              <line x1="-14" y1="12" x2="-14" y2="-16" className="astro-suit-line-dim" />
              <circle cx="-14" cy="-17" r="1.5" className="astro-beacon-dot" />

              {/* Slow helmet / backpack beacon pulse ring (< 0.25 Hz) */}
              <g className="astro-beacon-pulse-wrap" transform="translate(-14 -17)">
                <circle cx="0" cy="0" r="11" fill="none" stroke="none" />
                <circle cx="0" cy="0" r="4.5" className="astro-beacon-ring" />
              </g>

              {/* PLSS life-support backpack */}
              <path
                d="M-19 10H-7V46H-19L-22 43V13Z"
                className="astro-suit-fill-raised"
              />
              <line x1="-17" y1="17" x2="-10" y2="17" className="astro-suit-detail" />
              <line x1="-17" y1="22" x2="-10" y2="22" className="astro-suit-detail" />
              <line x1="-17" y1="27" x2="-10" y2="27" className="astro-suit-detail" />
              <circle cx="-14" cy="36" r="2.2" className="astro-suit-detail-ring" />

              {/* Left rear arm */}
              <path
                d="M-7 22L-15 36L-11 42"
                className="astro-suit-limb"
              />

              {/* Legs in calm low-0.38g hovering stance */}
              <path d="M-2 46L-6 66L-13 80L-6 82" className="astro-suit-limb-thick" />
              <path d="M6 46L11 64L8 79L16 80" className="astro-suit-limb-thick" />
              {/* Boot cuff ticks */}
              <line x1="-11" y1="74" x2="-5" y2="76" className="astro-suit-detail" />
              <line x1="7" y1="74" x2="14" y2="75" className="astro-suit-detail" />

              {/* Torso shell */}
              <path
                d="M-8 16C-8 13 -5 12 0 12H8C12 12 14 14 14 18V45L10 49H-5L-8 45Z"
                className="astro-suit-fill"
              />
              {/* Chest display & control module (DCM) */}
              <rect x="2" y="21" width="9" height="10" className="astro-dcm-box" />
              <line x1="4" y1="24" x2="9" y2="24" className="astro-dcm-rule" />
              <circle cx="5" cy="28" r="1.1" className="astro-beacon-dot" />
              <circle cx="8.5" cy="28" r="1.1" className="astro-suit-detail-dot" />

              {/* Waist tether coupling socket matching path anchor (154+12, 68+44) = (166, 112) */}
              <circle cx="12" cy="44" r="2.1" className="astro-suit-detail-ring" />

              {/* Raised right forearm pointing calmly toward horizon / relay */}
              <path
                d="M11 20L24 27L29 21"
                className="astro-suit-limb"
              />
              <circle cx="29.5" cy="20" r="2.2" className="astro-suit-fill" />

              {/* Collar neck ring */}
              <ellipse cx="3" cy="12" rx="8.5" ry="2.6" className="astro-collar-ring" />

              {/* Helmet dome */}
              <circle cx="3" cy="1" r="11.5" className="astro-suit-fill" />

              {/* Recessed curved visor */}
              <path
                d="M2 -7C9.5 -7 14 -2.5 14 2.5C14 7 9.5 10 2 10C-1 10 -2.5 6.8 -2.5 1.5C-2.5 -3.8 -1 -7 2 -7Z"
                className="astro-visor-base"
              />

              {/* Crisp Earth cerulean reflection glint on visor (ochre during conjunction) */}
              <path d="M5 -4.2A6.2 6.2 0 0 1 11.2 1.4" className="astro-visor-glint" />
              <circle cx="9.6" cy="-1.6" r="1.1" className="astro-visor-dot" />

              {/* Shoulder joint hairline */}
              <circle cx="11" cy="19" r="2.4" className="astro-suit-detail-ring" />
            </g>
          </g>

          {/* Subtle horizontal shadow cue beneath hovering astronaut on near ridge */}
          <ellipse cx="157" cy="172" rx="18" ry="2.2" className="astro-ground-shadow" aria-hidden="true" />
        </svg>
      </div>

      <figcaption className="astro-caption mono">{resolvedCaption}</figcaption>
    </figure>
  );
}
