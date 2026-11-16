/**
 * Lemon UI Sound Effects (SFX) Subsystem.
 * Sourced directly from Fruit Family Design System Section 2.10 and Kiwi patterns.
 * Provides tactile audio feedback for key interactions.
 */

export type SoundCategory = 'scroll' | 'enter' | 'back' | 'failed' | 'notification'

const SFX_FILES: Record<SoundCategory, string> = {
  scroll: '/sfx/scroll.mp3',
  enter: '/sfx/enter.mp3',
  back: '/sfx/back.mp3',
  failed: '/sfx/failed.mp3',
  notification: '/sfx/notification.mp3',
}

const VOLUMES: Record<SoundCategory, number> = {
  scroll: 0.20,
  enter: 0.35,
  back: 0.30,
  failed: 0.40,
  notification: 0.40,
}

const audioCache: Partial<Record<SoundCategory, HTMLAudioElement>> = {}
let lastScrollTime = 0
const SCROLL_THROTTLE_MS = 140

let sharedAudioCtx: AudioContext | null = null

function getAudioContext(): AudioContext | null {
  if (typeof window === 'undefined') return null
  if (!sharedAudioCtx) {
    const AudioCtx = window.AudioContext || (window as any).webkitAudioContext
    if (AudioCtx) {
      sharedAudioCtx = new AudioCtx()
    }
  }
  if (sharedAudioCtx && sharedAudioCtx.state === 'suspended') {
    sharedAudioCtx.resume().catch(() => {})
  }
  return sharedAudioCtx
}

/**
 * Gentle Web Audio synthesizer fallback for tactile feedback when MP3s are absent.
 */
function playSynthesizedTick(category: SoundCategory) {
  try {
    const ctx = getAudioContext()
    if (!ctx) return

    const now = ctx.currentTime
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()

    osc.connect(gain)
    gain.connect(ctx.destination)

    if (category === 'enter') {
      osc.type = 'sine'
      osc.frequency.setValueAtTime(880, now)
      osc.frequency.exponentialRampToValueAtTime(440, now + 0.06)
      gain.gain.setValueAtTime(0.04, now)
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.06)
      osc.start(now)
      osc.stop(now + 0.06)
    } else if (category === 'back') {
      osc.type = 'sine'
      osc.frequency.setValueAtTime(440, now)
      osc.frequency.exponentialRampToValueAtTime(220, now + 0.05)
      gain.gain.setValueAtTime(0.03, now)
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.05)
      osc.start(now)
      osc.stop(now + 0.05)
    } else if (category === 'scroll') {
      osc.type = 'triangle'
      osc.frequency.setValueAtTime(320, now)
      gain.gain.setValueAtTime(0.02, now)
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.02)
      osc.start(now)
      osc.stop(now + 0.02)
    } else if (category === 'notification') {
      osc.type = 'sine'
      osc.frequency.setValueAtTime(587.33, now)
      osc.frequency.setValueAtTime(880, now + 0.05)
      gain.gain.setValueAtTime(0.05, now)
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.14)
      osc.start(now)
      osc.stop(now + 0.14)
    } else if (category === 'failed') {
      osc.type = 'sawtooth'
      osc.frequency.setValueAtTime(220, now)
      osc.frequency.setValueAtTime(160, now + 0.05)
      gain.gain.setValueAtTime(0.03, now)
      gain.gain.exponentialRampToValueAtTime(0.001, now + 0.12)
      osc.start(now)
      osc.stop(now + 0.12)
    }
  } catch {
    // Fail silently
  }
}

export function playSound(category: SoundCategory): void {
  if (typeof window === 'undefined') return

  if (category === 'scroll') {
    const now = Date.now()
    if (now - lastScrollTime < SCROLL_THROTTLE_MS) return
    lastScrollTime = now
  }

  try {
    let audio = audioCache[category]
    if (!audio) {
      audio = new Audio(SFX_FILES[category])
      audio.preload = 'auto'
      audio.volume = VOLUMES[category] ?? 0.35
      audioCache[category] = audio
    } else {
      audio.currentTime = 0
    }

    const promise = audio.play()
    if (promise && typeof promise.catch === 'function') {
      promise.catch(() => {
        // Fall back to lightweight Web Audio synthesis if MP3 not found
        playSynthesizedTick(category)
      })
    }
  } catch {
    playSynthesizedTick(category)
  }
}

export const playEnter = () => playSound('enter')
export const playBack = () => playSound('back')
export const playFailed = () => playSound('failed')
export const playNotification = () => playSound('notification')
export const playScroll = () => playSound('scroll')

export const sound = {
  play: (category: SoundCategory) => playSound(category),
}
