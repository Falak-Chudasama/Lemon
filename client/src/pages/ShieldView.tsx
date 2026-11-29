import React, { useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { api } from '../lib/api'
import { playEnter, playFailed, playNotification } from '../lib/sound'
import { useToast } from '../components/ui/ToastProvider'
import { PageShell } from '../components/layout/PageShell'
import {
  Shield,
  ShieldCheck,
  ShieldAlert,
  Moon,
  Trash2,
  Plus,
  RefreshCw,
  Globe,
  Lock,
  Check,
  Server,
  X,
  Clock,
  Undo2,
  Bug,
  EyeOff,
  Video,
  AlertTriangle,
  Timer,
} from 'lucide-react'

interface UpstreamPreset {
  id: string
  name: string
  hostname: string
  primary_ip: string
  secondary_ip: string
  category: string
  description: string
  overrides_local_toggles?: boolean
  override_note?: string | null
}

export default function ShieldView() {
  const { showToast } = useToast()
  const [loading, setLoading] = useState(true)
  const [status, setStatus] = useState<any>(null)
  const [rules, setRules] = useState<any[]>([])
  const [queries, setQueries] = useState<any[]>([])
  const [upstreamsData, setUpstreamsData] = useState<any>(null)

  // Upstream state
  const [selectedShieldId, setSelectedShieldId] = useState('cloudflare')
  const [customShieldIp, setCustomShieldIp] = useState('')
  const [alwaysOnEnabled, setAlwaysOnEnabled] = useState(false)
  const [selectedAlwaysOnId, setSelectedAlwaysOnId] = useState('cloudflare_security')
  const [customAlwaysOnIp, setCustomAlwaysOnIp] = useState('')
  const [savingUpstream, setSavingUpstream] = useState(false)

  // Toggle states & race guard
  const [togglingDns, setTogglingDns] = useState(false)
  const [updatingFeed, setUpdatingFeed] = useState<string | null>(null)
  const mutationEpochRef = useRef(0)

  // Focus Mode Timer states
  const [focusHours, setFocusHours] = useState<number>(0)
  const [focusMinutes, setFocusMinutes] = useState<number>(30)
  const [startingFocus, setStartingFocus] = useState(false)
  const [focusSecondsLeft, setFocusSecondsLeft] = useState<number>(0)

  // Rule creation state & Passcode verification
  const [newDomain, setNewDomain] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [showPasscodeModal, setShowPasscodeModal] = useState(false)
  const [passcode, setPasscode] = useState('')
  const [pendingDomainToBlock, setPendingDomainToBlock] = useState('')

  // 30-day pending removal state cache
  const [pendingRemovals, setPendingRemovals] = useState<Record<string, { requestId: number; effectiveAt: number }>>(() => {
    try {
      const saved = localStorage.getItem('lemon_pending_removals')
      return saved ? JSON.parse(saved) : {}
    } catch {
      return {}
    }
  })

  function format30DayCountdown(totalSeconds: number): string {
    if (totalSeconds <= 0) return 'Matured (pending purge)'
    const d = Math.floor(totalSeconds / 86400)
    const h = Math.floor((totalSeconds % 86400) / 3600)
    const m = Math.floor((totalSeconds % 3600) / 60)
    const s = Math.floor(totalSeconds % 60)
    if (d > 0) return `${d}d ${h}h ${m}m ${s}s`
    if (h > 0) return `${h}h ${m}m ${s}s`
    if (m > 0) return `${m}m ${s}s`
    return `${s}s`
  }

  function formatFocusCountdown(totalSeconds: number): string {
    const sTotal = Math.max(0, Math.floor(totalSeconds))
    const h = Math.floor(sTotal / 3600)
    const m = Math.floor((sTotal % 3600) / 60)
    const s = sTotal % 60
    return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
  }

  // Lock background body scroll whenever passcode modal is open
  useEffect(() => {
    if (showPasscodeModal) {
      const prevOverflow = document.body.style.overflow
      document.body.style.overflow = 'hidden'
      return () => {
        document.body.style.overflow = prevOverflow
      }
    }
  }, [showPasscodeModal])

  const loadData = async () => {
    const startEpoch = mutationEpochRef.current
    try {
      const [statusRes, rulesRes, queriesRes, upstreamsRes] = await Promise.all([
        api.getDnsStatus().catch(() => null),
        api.getDomainRules().catch(() => []),
        api.getDnsQueries(20).catch(() => []),
        api.getUpstreams().catch(() => null),
      ])

      // Discard stale poll responses if a user toggle/mutation occurred while fetching
      if (startEpoch !== mutationEpochRef.current) {
        return
      }

      if (statusRes) {
        setStatus(statusRes)
        if (statusRes.focus_mode?.active) {
          setFocusSecondsLeft(Math.max(0, Math.ceil(statusRes.focus_mode.seconds_remaining || 0)))
        } else {
          setFocusSecondsLeft(0)
        }
      }
      if (Array.isArray(rulesRes)) setRules(rulesRes)
      if (Array.isArray(queriesRes)) setQueries(queriesRes)
      if (upstreamsRes) {
        setUpstreamsData(upstreamsRes)
        if (upstreamsRes.shield_upstream?.id) {
          setSelectedShieldId(upstreamsRes.shield_upstream.id)
          setCustomShieldIp(upstreamsRes.shield_upstream.custom_val || '')
        }
        if (typeof upstreamsRes.always_on_enabled === 'boolean') {
          setAlwaysOnEnabled(upstreamsRes.always_on_enabled)
        }
        if (upstreamsRes.always_on_upstream?.id) {
          setSelectedAlwaysOnId(upstreamsRes.always_on_upstream.id)
          setCustomAlwaysOnIp(upstreamsRes.always_on_upstream.custom_val || '')
        }
      }
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadData()
    const timer = setInterval(loadData, 4000)
    const tickTimer = setInterval(() => {
      setRules((prev) =>
        prev.map((r) => {
          if (r.pending_removal && r.pending_removal.seconds_remaining > 0) {
            return {
              ...r,
              pending_removal: {
                ...r.pending_removal,
                seconds_remaining: Math.max(0, r.pending_removal.seconds_remaining - 1),
              },
            }
          }
          return r
        })
      )
      setFocusSecondsLeft((prev) => (prev > 0 ? prev - 1 : 0))
    }, 1000)
    return () => {
      clearInterval(timer)
      clearInterval(tickTimer)
    }
  }, [])

  const isDnsOn = Boolean(status?.dns_enabled)
  const isFocusActive = Boolean(status?.focus_mode?.active) && focusSecondsLeft > 0

  const handleStartFocusTimer = async (e?: React.FormEvent) => {
    if (e) e.preventDefault()
    if (startingFocus) return
    const h = Math.max(0, Math.min(168, Number(focusHours) || 0))
    const m = Math.max(0, Math.min(59, Number(focusMinutes) || 0))
    if (h === 0 && m === 0) {
      playFailed()
      showToast('Enter at least 1 minute to start Focus Mode.', 'error')
      return
    }
    setStartingFocus(true)
    mutationEpochRef.current += 1
    playEnter()
    try {
      const res = await api.startFocusTimer(h, m)
      if (res.success) {
        setFocusSecondsLeft(Math.ceil(res.focus_mode?.seconds_remaining || (h * 3600 + m * 60)))
        setStatus((prev: any) => (prev ? { ...prev, dns_enabled: true, focus_mode: res.focus_mode } : prev))
        showToast(res.message || `Focus Mode locked DNS Shield ON for ${h}h ${m}m.`, 'success')
      } else {
        playFailed()
        showToast(res.message || 'Failed to start Focus Mode.', 'error')
      }
      await loadData()
    } catch (err: any) {
      playFailed()
      showToast(err.message || 'Failed to start Focus Mode.', 'error')
    } finally {
      setStartingFocus(false)
    }
  }

  const handleToggleDns = async () => {
    if (togglingDns) return
    if (isDnsOn && isFocusActive) {
      playFailed()
      showToast(`DNS Shield is locked ON by Focus Mode (${formatFocusCountdown(focusSecondsLeft)} remaining).`, 'error')
      return
    }
    setTogglingDns(true)
    mutationEpochRef.current += 1
    playEnter()
    try {
      if (isDnsOn) {
        const res = await api.disableDns()
        if (res.success) {
          setStatus((prev: any) => (prev ? { ...prev, dns_enabled: false } : prev))
          showToast(res.message || 'DNS Shield paused.', 'info')
        } else {
          playFailed()
          showToast(res.message || 'Cannot pause DNS Shield while active policies are enforced.', 'error')
        }
      } else {
        const res = await api.enableDns()
        if (res.success) {
          setStatus((prev: any) => (prev ? { ...prev, dns_enabled: true } : prev))
          showToast(res.message || 'DNS Shield active.', 'success')
        } else {
          playFailed()
          showToast(res.message || 'Failed to enable DNS Shield.', 'error')
        }
      }
      await loadData()
    } catch (e: any) {
      playFailed()
      showToast(e.message || 'Operation failed', 'error')
    } finally {
      setTogglingDns(false)
    }
  }

  const handleToggleFeed = async (
    feedKey: 'block_threats_enabled' | 'block_adult_enabled' | 'block_ads_trackers_enabled' | 'youtube_restricted_enabled'
  ) => {
    if (!status || updatingFeed) return
    const currentVal = Boolean(status[feedKey])
    const nextVal = !currentVal

    mutationEpochRef.current += 1
    // Immediate optimistic update for zero UI lag
    setStatus((prev: any) => ({ ...prev, [feedKey]: nextVal }))
    setUpdatingFeed(feedKey)
    playEnter()

    try {
      const updated = await api.updateSettings({ [feedKey]: nextVal })
      if (updated && typeof updated[feedKey] === 'boolean') {
        setStatus((prev: any) => ({ ...prev, [feedKey]: updated[feedKey] }))
      }
      const labelMap: Record<string, string> = {
        block_threats_enabled: 'Threat Intelligence',
        block_adult_enabled: 'Adult Content Blocking',
        block_ads_trackers_enabled: 'Ads & Trackers Blocking',
        youtube_restricted_enabled: 'YouTube Restricted Mode',
      }
      showToast(`${labelMap[feedKey] || 'Setting'} is now ${nextVal ? 'active' : 'disabled'}.`, 'success')
      await loadData()
    } catch (e: any) {
      // Revert on failure
      setStatus((prev: any) => ({ ...prev, [feedKey]: currentVal }))
      playFailed()
      showToast(e.message || 'Failed to update setting', 'error')
    } finally {
      setUpdatingFeed(null)
    }
  }

  const handleSaveUpstreams = async (
    newShieldId: string,
    newShieldCustom: string,
    newAlwaysOn: boolean,
    newAlwaysOnId: string,
    newAlwaysOnCustom: string
  ) => {
    if (savingUpstream) return
    mutationEpochRef.current += 1
    setSavingUpstream(true)
    playEnter()
    try {
      const res = await api.updateUpstreams({
        shield_upstream_id: newShieldId,
        shield_upstream_custom: newShieldCustom,
        always_on_enabled: newAlwaysOn,
        always_on_upstream_id: newAlwaysOnId,
        always_on_upstream_custom: newAlwaysOnCustom,
      })
      setUpstreamsData(res)
      showToast('Upstream DNS configuration updated.', 'success')
      await loadData()
    } catch (e: any) {
      playFailed()
      showToast(e.message || 'Failed to update upstreams', 'error')
    } finally {
      setSavingUpstream(false)
    }
  }

  const handleInitiateAddRule = (e: React.FormEvent) => {
    e.preventDefault()
    if (!newDomain.trim()) return
    const clean = newDomain.trim().toLowerCase().replace(/^https?:\/\//, '').split('/')[0]
    setPendingDomainToBlock(clean)
    setPasscode('')
    setShowPasscodeModal(true)
  }

  const handleConfirmAddRule = async (e: React.FormEvent) => {
    e.preventDefault()
    if (passcode !== '150805') {
      playFailed()
      showToast('Invalid passcode. Passcode 150805 required.', 'error')
      return
    }

    setSubmitting(true)
    try {
      await api.addDomainRule(pendingDomainToBlock, 'BLOCK', passcode)
      playEnter()
      showToast(`Blocked ${pendingDomainToBlock}.`, 'success')
      setNewDomain('')
      setShowPasscodeModal(false)
      loadData()
    } catch (e: any) {
      playFailed()
      showToast(e.message || 'Failed to add rule', 'error')
    } finally {
      setSubmitting(false)
    }
  }

  const handleDeleteRule = async (rule: any) => {
    try {
      const res = await api.deleteDomainRule(rule.id)
      if (res.queued) {
        playNotification()
        showToast(`Removal of ${rule.domain} queued with mandatory 30-day delay.`, 'warning')
        setPendingRemovals((prev) => {
          const next = {
            ...prev,
            [rule.domain]: {
              requestId: res.request_id || 1,
              effectiveAt: res.effective_at_utc || (Math.floor(Date.now() / 1000) + 2592000),
            },
          }
          try {
            localStorage.setItem('lemon_pending_removals', JSON.stringify(next))
          } catch {}
          return next
        })
      } else {
        playEnter()
        showToast(`Unblocked ${rule.domain}.`, 'success')
      }
      loadData()
    } catch (e: any) {
      playFailed()
      showToast(e.message || 'Failed to remove domain', 'error')
    }
  }

  const handleCancelRemoval = async (requestId: number, domain: string) => {
    try {
      await api.cancelDomainChangeRequest(requestId).catch(() => null)
      setPendingRemovals((prev) => {
        const next = { ...prev }
        delete next[domain]
        try {
          localStorage.setItem('lemon_pending_removals', JSON.stringify(next))
        } catch {}
        return next
      })
      playEnter()
      showToast(`Removal cancelled — ${domain} remains strictly blocked.`, 'info')
      loadData()
    } catch (e: any) {
      playFailed()
      showToast(e.message || 'Failed to cancel removal', 'error')
    }
  }

  const isBlackout = status?.blackout?.active
  const presets: UpstreamPreset[] = upstreamsData?.presets || []
  const shieldUpstream = upstreamsData?.shield_upstream || {
    name: 'Cloudflare Standard',
    hostname: '1.1.1.1',
    primary_ip: '1.1.1.1',
  }
  const alwaysOnUpstream = upstreamsData?.always_on_upstream || {
    name: 'Cloudflare Security',
    hostname: 'security.cloudflare-dns.com',
  }

  return (
    <PageShell
      title="DNS Shield"
      description={
        isDnsOn
          ? `Authoritative resolver listening on 127.0.0.6:53 and [::1]:53. Upstream: ${shieldUpstream.name} (${status?.upstream_primary || shieldUpstream.primary_ip || '1.1.1.1'}).`
          : 'Local RFC 1035 DNS firewall, category filtering, and domain blocker.'
      }
      icon={<Shield className="h-5 w-5 text-stone-800 dark:text-stone-200" />}
      actions={
        <button
          onClick={() => {
            playEnter()
            loadData()
          }}
          disabled={loading}
          aria-label="Refresh shield data"
          title="Refresh"
          className="p-2 rounded-xl glass-card hover:bg-stone-500/10 text-stone-600 dark:text-stone-300 transition btn-interactive"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin text-lemon' : ''}`} />
        </button>
      }
    >
      {/* 1. Master Protection Card with Kinetic Switch & Upstream Status */}
      <div className="glass-panel rounded-2xl p-5 sm:p-6 shadow-soft flex flex-col sm:flex-row sm:items-center justify-between gap-5">
        <div className="flex items-start gap-4">
          <div
            className={`h-11 w-11 rounded-xl flex items-center justify-center shrink-0 shadow-2xs transition-colors duration-300 ${
              isDnsOn
                ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400'
                : 'glass-card text-stone-400'
            }`}
          >
            {isDnsOn ? <ShieldCheck className="h-5 w-5" /> : <ShieldAlert className="h-5 w-5" />}
          </div>
          <div>
            <div className="flex items-center gap-2.5 flex-wrap">
              <h2 className="text-lg sm:text-xl font-extrabold text-stone-900 dark:text-stone-50 font-sans">
                {isDnsOn ? 'DNS Shield Active' : 'DNS Shield Paused'}
              </h2>
              {isDnsOn && (
                <span className="px-2 py-0.5 rounded-full text-[10px] font-mono font-bold tracking-wider bg-emerald-500/10 text-emerald-600 dark:text-emerald-400">
                  Listening on 127.0.0.6
                </span>
              )}
              <span
                className={`px-2.5 py-0.5 rounded-full text-[10px] font-bold uppercase tracking-wider ${
                  isDnsOn
                    ? 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400'
                    : 'bg-stone-500/10 text-stone-500 dark:text-stone-400'
                }`}
              >
                {isDnsOn ? 'Protected' : 'Paused'}
              </span>
              {status?.total_queries !== undefined && (
                <span className="text-[11px] font-mono text-stone-400">
                  {status.total_queries} queries ({status.blocked_queries || 0} blocked)
                </span>
              )}
            </div>
            <p className="text-xs text-stone-500 dark:text-stone-400 mt-1 font-sans">
              {isDnsOn
                ? `Authoritative resolver listening on 127.0.0.6:53 and [::1]:53. Upstream: ${shieldUpstream.name} (${status?.upstream_primary || shieldUpstream.primary_ip || '1.1.1.1'}).`
                : alwaysOnEnabled
                ? `DNS Shield paused. System is protected by ${alwaysOnUpstream.name}.`
                : 'DNS protection is paused (automatic DHCP).'}
            </p>
          </div>
        </div>

        {/* Clean Smooth Kinetic Toggle Switch */}
        <div className="flex items-center gap-3 self-end sm:self-center shrink-0">
          {isFocusActive && isDnsOn && (
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-mono font-bold bg-amber-500/15 text-amber-700 dark:text-amber-300">
              <Lock className="h-3 w-3" />
              LOCKED
            </span>
          )}
          <span className="text-xs font-bold text-stone-500 uppercase tracking-wider font-sans">
            {togglingDns ? 'UPDATING...' : isDnsOn ? 'SHIELD ON' : 'SHIELD OFF'}
          </span>
          <button
            type="button"
            role="switch"
            aria-checked={isDnsOn}
            disabled={togglingDns || status === null || (isDnsOn && isFocusActive)}
            title={isDnsOn && isFocusActive ? 'Locked ON by Focus Mode Timer' : undefined}
            onClick={handleToggleDns}
            className={`relative inline-flex h-7 w-12 shrink-0 rounded-full border-2 border-transparent transition-colors duration-200 ease-in-out focus:outline-none ${
              togglingDns || status === null || (isDnsOn && isFocusActive)
                ? 'opacity-50 cursor-not-allowed'
                : 'cursor-pointer'
            } ${
              isDnsOn ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
            }`}
          >
            <span
              className={`pointer-events-none inline-block h-6 w-6 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition ease-in-out duration-200 ${
                isDnsOn ? 'translate-x-5' : 'translate-x-0'
              }`}
            />
          </button>
        </div>
      </div>

      {/* Focus Mode Timer Card */}
      <div className={`rounded-2xl p-5 sm:p-6 shadow-soft space-y-4 ${isFocusActive ? 'bg-amber-500/10 border border-amber-500/30' : 'glass-card'}`}>
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="flex items-start gap-3">
            <div className={`h-9 w-9 rounded-xl flex items-center justify-center shrink-0 shadow-2xs ${isFocusActive ? 'bg-amber-500/20 text-amber-600 dark:text-amber-400' : 'glass-panel text-amber-500'}`}>
              <Timer className="h-4.5 w-4.5" />
            </div>
            <div>
              <div className="flex items-center gap-2 flex-wrap">
                <h2 className="text-base sm:text-lg font-bold text-stone-900 dark:text-stone-50 font-sans">
                  Focus Mode Timer
                </h2>
                {isFocusActive && (
                  <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[10px] font-mono font-bold uppercase tracking-wider bg-amber-500/20 text-amber-800 dark:text-amber-200">
                    <Lock className="h-3 w-3" />
                    Strictly Locked
                  </span>
                )}
              </div>
              <p className="text-xs text-stone-500 dark:text-stone-400 font-sans mt-0.5">
                {isFocusActive
                  ? 'DNS Shield is strictly locked ON until this countdown reaches zero. It cannot be turned off early.'
                  : 'Turns DNS Shield ON and locks it ON for the selected hours and minutes (cannot be turned off early).'}
              </p>
            </div>
          </div>

          {isFocusActive && (
            <div className="flex items-center gap-2.5 px-4 py-2.5 rounded-xl bg-stone-900 text-white dark:bg-white dark:text-stone-950 font-mono text-lg sm:text-xl font-extrabold tracking-wider shrink-0 self-start sm:self-center shadow-xs">
              <Clock className="h-4.5 w-4.5 animate-pulse" />
              <span>{formatFocusCountdown(focusSecondsLeft)}</span>
            </div>
          )}
        </div>

        {!isFocusActive && (
          <form onSubmit={handleStartFocusTimer} className="flex flex-col sm:flex-row sm:items-end justify-between gap-3 pt-2 border-t border-stone-200/50 dark:border-stone-800/50">
            <div className="flex items-center gap-3 flex-wrap">
              <div className="flex flex-col gap-1">
                <label htmlFor="focus-hours" className="text-[11px] font-bold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                  Hours
                </label>
                <input
                  id="focus-hours"
                  type="number"
                  min={0}
                  max={168}
                  value={focusHours}
                  onChange={(e) => setFocusHours(Math.max(0, Math.min(168, parseInt(e.target.value || '0', 10) || 0)))}
                  className="w-20 px-3 py-2 rounded-xl bg-stone-500/10 border border-black/[0.08] dark:border-white/[0.08] text-sm font-mono font-bold text-stone-900 dark:text-stone-100 focus:outline-none focus:ring-2 focus:ring-stone-900 dark:focus:ring-stone-100"
                />
              </div>
              <div className="flex flex-col gap-1">
                <label htmlFor="focus-minutes" className="text-[11px] font-bold uppercase tracking-wider text-stone-500 dark:text-stone-400">
                  Minutes
                </label>
                <input
                  id="focus-minutes"
                  type="number"
                  min={0}
                  max={59}
                  value={focusMinutes}
                  onChange={(e) => setFocusMinutes(Math.max(0, Math.min(59, parseInt(e.target.value || '0', 10) || 0)))}
                  className="w-20 px-3 py-2 rounded-xl bg-stone-500/10 border border-black/[0.08] dark:border-white/[0.08] text-sm font-mono font-bold text-stone-900 dark:text-stone-100 focus:outline-none focus:ring-2 focus:ring-stone-900 dark:focus:ring-stone-100"
                />
              </div>

              <div className="flex items-center gap-1.5 pt-4">
                {[
                  { label: '25m', h: 0, m: 25 },
                  { label: '1h', h: 1, m: 0 },
                  { label: '2h', h: 2, m: 0 },
                  { label: '4h', h: 4, m: 0 },
                ].map((preset) => (
                  <button
                    key={preset.label}
                    type="button"
                    onClick={() => {
                      setFocusHours(preset.h)
                      setFocusMinutes(preset.m)
                    }}
                    className="px-2.5 py-1.5 rounded-lg glass-panel text-xs font-mono font-semibold text-stone-600 dark:text-stone-300 hover:bg-stone-500/15 transition"
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
            </div>

            <button
              type="submit"
              disabled={startingFocus || status === null || (focusHours === 0 && focusMinutes === 0)}
              className="btn-flat-primary py-2.5 px-5 rounded-xl text-xs sm:text-sm font-bold shrink-0 disabled:opacity-40"
            >
              <Lock className="h-3.5 w-3.5" />
              <span>{startingFocus ? 'Locking Shield...' : 'Start Focus Timer'}</span>
            </button>
          </form>
        )}
      </div>

      {/* Diagnostic / Safety Warnings */}
      {status && status.is_admin === false && (
        <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/20 flex items-center gap-2.5 text-xs sm:text-sm text-amber-800 dark:text-amber-200 font-medium">
          <AlertTriangle className="h-4.5 w-4.5 shrink-0 text-amber-600" />
          <span>
            <strong>Administrator Privileges Required:</strong> Launch Lemon via <span className="font-mono">run_elevated.bat</span> so Windows Wi-Fi DNS routing, browser DoH blocking, and automatic Wi-Fi recovery work reliably.
          </span>
        </div>
      )}

      {status && isDnsOn && status.dns_resolver_listening === false && (
        <div className="p-4 rounded-2xl bg-red-500/10 border border-red-500/20 flex items-center gap-2.5 text-xs sm:text-sm text-red-800 dark:text-red-200 font-medium">
          <AlertTriangle className="h-4.5 w-4.5 shrink-0 text-red-600" />
          <span>
            <strong>DNS Listener Offline:</strong> Port 53 is not bound on 127.0.0.6. Toggle Shield OFF or restart elevated to avoid DNS timeouts.
          </span>
        </div>
      )}

      {status && isDnsOn && status.is_shield_routed === false && (
        <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/20 flex items-center gap-2.5 text-xs sm:text-sm text-amber-800 dark:text-amber-200 font-medium">
          <AlertTriangle className="h-4.5 w-4.5 shrink-0 text-amber-600" />
          <span>
            <strong>Adapter Not Routed:</strong> Active Wi-Fi/Ethernet adapter is not currently pointing to 127.0.0.6. Toggle Shield OFF and ON to rebind.
          </span>
        </div>
      )}

      {shieldUpstream?.overrides_local_toggles && shieldUpstream?.override_note && (
        <div className="p-4 rounded-2xl bg-blue-500/10 border border-blue-500/20 flex items-center gap-2.5 text-xs sm:text-sm text-blue-800 dark:text-blue-200 font-medium">
          <AlertTriangle className="h-4.5 w-4.5 shrink-0 text-blue-600" />
          <span>
            <strong>{shieldUpstream.name}:</strong> {shieldUpstream.override_note} Switch to <span className="font-semibold">Cloudflare Standard</span> if you want Lemon toggles to have full control.
          </span>
        </div>
      )}

      {/* Night Blackout Alert */}
      {isBlackout && (
        <div className="p-4 rounded-2xl bg-amber-500/10 border border-amber-500/20 flex items-center justify-between text-xs sm:text-sm">
          <div className="flex items-center gap-2.5 text-amber-800 dark:text-amber-200 font-medium">
            <Moon className="h-4.5 w-4.5 shrink-0 text-amber-600" />
            <span>
              <strong>Night Blackout Active</strong> ({status.blackout.start} - {status.blackout.end}). DNS protection is strictly locked on.
            </span>
          </div>
        </div>
      )}

      {/* 2. Content Filtering Card */}
      <div className="glass-card rounded-2xl p-5 sm:p-6 shadow-soft space-y-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-3">
            <div className="h-9 w-9 rounded-xl glass-panel flex items-center justify-center text-rose-500 shadow-2xs">
              <ShieldCheck className="h-4.5 w-4.5" />
            </div>
            <div>
              <h2 className="text-base sm:text-lg font-bold text-stone-900 dark:text-stone-50 font-sans">
                Content Filtering
              </h2>
              <p className="text-xs text-stone-500 dark:text-stone-400 font-sans">
                Authoritative local enforcement across threats, adult content, ad tracking, and YouTube Restricted Mode.
              </p>
            </div>
          </div>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 pt-1 border-t border-stone-200/50 dark:border-stone-800/50">

          {/* Card 2: Security Threats */}
          <div className="p-4 rounded-xl glass-panel flex flex-col justify-between space-y-3">
            <div>
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Bug className="h-4 w-4 text-rose-500" />
                  <span className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
                    Threat Intelligence
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={Boolean(status?.block_threats_enabled)}
                  disabled={updatingFeed === 'block_threats_enabled'}
                  onClick={() => handleToggleFeed('block_threats_enabled')}
                  className={`relative inline-flex h-5 w-9 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 focus:outline-none ${
                    status?.block_threats_enabled ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
                  }`}
                >
                  <span
                    className={`pointer-events-none inline-block h-4 w-4 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition duration-200 ${
                      status?.block_threats_enabled ? 'translate-x-4' : 'translate-x-0'
                    }`}
                  />
                </button>
              </div>
              <p className="text-[11px] text-stone-500 dark:text-stone-400 mt-1 leading-snug">
                HaGeZi TIF Mini malware, phishing, and command-and-control blocking.
              </p>
            </div>
            <div className="text-[10px] font-mono text-stone-400 pt-1">
              {status?.threats_count?.toLocaleString() || 0} domains active
            </div>
          </div>

          {/* Card 3: Adult / NSFW Content */}
          <div className="p-4 rounded-xl glass-panel flex flex-col justify-between space-y-3">
            <div>
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <EyeOff className="h-4 w-4 text-purple-500" />
                  <span className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
                    Adult Content & NSFW
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={Boolean(status?.block_adult_enabled)}
                  disabled={updatingFeed === 'block_adult_enabled'}
                  onClick={() => handleToggleFeed('block_adult_enabled')}
                  className={`relative inline-flex h-5 w-9 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 focus:outline-none ${
                    status?.block_adult_enabled ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
                  }`}
                >
                  <span
                    className={`pointer-events-none inline-block h-4 w-4 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition duration-200 ${
                      status?.block_adult_enabled ? 'translate-x-4' : 'translate-x-0'
                    }`}
                  />
                </button>
              </div>
              <p className="text-[11px] text-stone-500 dark:text-stone-400 mt-1 leading-snug">
                HaGeZi NSFW adult domain blocking.
              </p>
            </div>
            <div className="text-[10px] font-mono text-stone-400 pt-1">
              {status?.adult_count?.toLocaleString() || 0} domains active
            </div>
          </div>

          {/* Card 4: Ads & Trackers */}
          <div className="p-4 rounded-xl glass-panel flex flex-col justify-between space-y-3">
            <div>
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Shield className="h-4 w-4 text-blue-500" />
                  <span className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
                    Ads & Trackers
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={Boolean(status?.block_ads_trackers_enabled)}
                  disabled={updatingFeed === 'block_ads_trackers_enabled'}
                  onClick={() => handleToggleFeed('block_ads_trackers_enabled')}
                  className={`relative inline-flex h-5 w-9 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 focus:outline-none ${
                    status?.block_ads_trackers_enabled ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
                  }`}
                >
                  <span
                    className={`pointer-events-none inline-block h-4 w-4 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition duration-200 ${
                      status?.block_ads_trackers_enabled ? 'translate-x-4' : 'translate-x-0'
                    }`}
                  />
                </button>
              </div>
              <p className="text-[11px] text-stone-500 dark:text-stone-400 mt-1 leading-snug">
                HaGeZi Multi PRO Mini tracker and telemetry blocking.
              </p>
            </div>
            <div className="text-[10px] font-mono text-stone-400 pt-1">
              {status?.ads_trackers_count?.toLocaleString() || 0} domains active
            </div>
          </div>

          {/* Card 5: YouTube Restricted Mode (Optional) */}
          <div className="p-4 rounded-xl glass-panel flex flex-col justify-between space-y-3">
            <div>
              <div className="flex items-center justify-between">
                <div className="flex items-center gap-2">
                  <Video className="h-4 w-4 text-red-500" />
                  <span className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
                    YouTube Restricted
                  </span>
                </div>
                <button
                  type="button"
                  role="switch"
                  aria-checked={Boolean(status?.youtube_restricted_enabled)}
                  disabled={updatingFeed === 'youtube_restricted_enabled'}
                  onClick={() => handleToggleFeed('youtube_restricted_enabled')}
                  className={`relative inline-flex h-5 w-9 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 focus:outline-none ${
                    status?.youtube_restricted_enabled ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
                  }`}
                >
                  <span
                    className={`pointer-events-none inline-block h-4 w-4 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition duration-200 ${
                      status?.youtube_restricted_enabled ? 'translate-x-4' : 'translate-x-0'
                    }`}
                  />
                </button>
              </div>
              <p className="text-[11px] text-stone-500 dark:text-stone-400 mt-1 leading-snug">
                Filters mature videos on YouTube (moderate restriction).
              </p>
            </div>
            <div className="text-[10px] font-mono text-stone-400 pt-1">
              {status?.youtube_restricted_enabled ? 'Moderate filter active' : 'Standard YouTube'}
            </div>
          </div>
        </div>
      </div>

      {/* 3. Configurable Upstream DNS Resolvers Card */}
      <div className="glass-card rounded-2xl p-5 sm:p-6 shadow-soft space-y-5">
        <div className="flex items-center gap-3">
          <div className="h-9 w-9 rounded-xl glass-panel flex items-center justify-center text-amber-500 shadow-2xs">
            <Server className="h-4.5 w-4.5" />
          </div>
          <div>
            <h2 className="text-base sm:text-lg font-bold text-stone-900 dark:text-stone-50 font-sans">
              Upstream DNS Resolvers
            </h2>
          </div>
        </div>

        {/* Section A: DNS Shield Upstream (Active when Shield is ON) */}
        <div className="space-y-3 pt-1 border-t border-stone-200/50 dark:border-stone-800/50">
          <div className="flex items-center gap-2">
            <span className="h-2 w-2 rounded-full bg-lemon" />
            <h3 className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
              DNS Shield Upstream (Active when Shield is ON)
            </h3>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2.5">
            {presets.map((preset) => {
              const isSelected = selectedShieldId === preset.id
              return (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => {
                    setSelectedShieldId(preset.id)
                    handleSaveUpstreams(
                      preset.id,
                      customShieldIp,
                      alwaysOnEnabled,
                      selectedAlwaysOnId,
                      customAlwaysOnIp
                    )
                  }}
                  className={`p-3.5 rounded-xl text-left transition flex flex-col justify-between ${
                    isSelected
                      ? 'bg-stone-900 text-white shadow-xs border border-stone-900 dark:bg-white dark:text-stone-950 dark:border-white'
                      : 'glass-panel text-stone-800 dark:text-stone-200 hover:border-stone-400/50'
                  }`}
                >
                  <div>
                    <div className="flex items-center justify-between">
                      <span className={`text-xs sm:text-sm font-bold font-sans ${isSelected ? 'text-white dark:text-stone-950' : 'text-stone-900 dark:text-stone-100'}`}>
                        {preset.name}
                      </span>
                      {isSelected && <Check className="h-4 w-4 text-white dark:text-stone-950" />}
                    </div>
                    <p className={`text-[11px] mt-1 leading-snug ${isSelected ? 'text-stone-300 dark:text-stone-700' : 'text-stone-500 dark:text-stone-400'}`}>
                      {preset.description}
                    </p>
                  </div>
                  <div className={`text-[11px] font-mono mt-2.5 ${isSelected ? 'text-stone-400 dark:text-stone-500 font-semibold' : 'text-stone-400'}`}>
                    {preset.hostname}
                  </div>
                </button>
              )
            })}

            {/* Custom Shield Option */}
            <div
              className={`p-3.5 rounded-xl text-left transition flex flex-col justify-between ${
                selectedShieldId === 'custom'
                  ? 'bg-stone-900 text-white shadow-xs border border-stone-900 dark:bg-white dark:text-stone-950 dark:border-white'
                  : 'glass-panel text-stone-800 dark:text-stone-200'
              }`}
            >
              <div>
                <div className="flex items-center justify-between">
                  <span className={`text-xs sm:text-sm font-bold font-sans ${selectedShieldId === 'custom' ? 'text-white dark:text-stone-950' : 'text-stone-900 dark:text-stone-100'}`}>
                    Custom Upstream
                  </span>
                  {selectedShieldId === 'custom' && <Check className="h-4 w-4 text-white dark:text-stone-950" />}
                </div>
                <input
                  type="text"
                  placeholder="e.g. 1.1.1.1 or dns.quad9.net"
                  value={customShieldIp}
                  onChange={(e) => setCustomShieldIp(e.target.value)}
                  onFocus={() => setSelectedShieldId('custom')}
                  className={`mt-2 w-full px-2.5 py-1.5 rounded-lg text-xs font-mono border focus:outline-none ${
                    selectedShieldId === 'custom'
                      ? 'bg-white/10 text-white dark:bg-stone-100 dark:text-stone-900 border-stone-700 dark:border-stone-300'
                      : 'bg-stone-500/10 text-stone-900 dark:text-stone-100 border-black/[0.08] dark:border-white/[0.08]'
                  }`}
                />
              </div>
              <button
                type="button"
                onClick={() => {
                  setSelectedShieldId('custom')
                  handleSaveUpstreams(
                    'custom',
                    customShieldIp,
                    alwaysOnEnabled,
                    selectedAlwaysOnId,
                    customAlwaysOnIp
                  )
                }}
                className={`mt-2 text-xs font-bold ${
                  selectedShieldId === 'custom' ? 'text-stone-300 dark:text-stone-700 underline' : 'text-stone-400 hover:text-stone-200'
                }`}
              >
                Apply Custom Upstream
              </button>
            </div>
          </div>
        </div>

        {/* Section B: Always-On Baseline Upstream */}
        <div className="space-y-3 pt-3 border-t border-stone-200/50 dark:border-stone-800/50">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2">
              <span className={`h-2 w-2 rounded-full ${alwaysOnEnabled ? 'bg-emerald-500' : 'bg-stone-400'}`} />
              <h3 className="text-xs sm:text-sm font-bold text-stone-900 dark:text-stone-100 font-sans">
                Always-On Baseline Upstream (Active when Shield is OFF)
              </h3>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={alwaysOnEnabled}
              onClick={() => {
                const nextVal = !alwaysOnEnabled
                setAlwaysOnEnabled(nextVal)
                handleSaveUpstreams(
                  selectedShieldId,
                  customShieldIp,
                  nextVal,
                  selectedAlwaysOnId,
                  customAlwaysOnIp
                )
              }}
              className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer rounded-full border-2 border-transparent transition-colors duration-200 ease-in-out focus:outline-none ${
                alwaysOnEnabled ? 'bg-stone-900 dark:bg-white' : 'bg-stone-300 dark:bg-stone-700'
              }`}
            >
              <span
                className={`pointer-events-none inline-block h-5 w-5 rounded-full bg-white dark:bg-stone-900 shadow-sm transform transition ease-in-out duration-200 ${
                  alwaysOnEnabled ? 'translate-x-5' : 'translate-x-0'
                }`}
              />
            </button>
          </div>

          {alwaysOnEnabled && (
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2.5 pt-1">
              {presets.map((preset) => {
                const isSelected = selectedAlwaysOnId === preset.id
                return (
                  <button
                    key={preset.id}
                    type="button"
                    onClick={() => {
                      setSelectedAlwaysOnId(preset.id)
                      handleSaveUpstreams(
                        selectedShieldId,
                        customShieldIp,
                        alwaysOnEnabled,
                        preset.id,
                        customAlwaysOnIp
                      )
                    }}
                    className={`p-3.5 rounded-xl text-left transition flex flex-col justify-between ${
                      isSelected
                        ? 'bg-stone-900 text-white shadow-xs border border-stone-900 dark:bg-white dark:text-stone-950 dark:border-white'
                        : 'glass-panel text-stone-800 dark:text-stone-200 hover:border-stone-400/50'
                    }`}
                  >
                    <div>
                      <div className="flex items-center justify-between">
                        <span className={`text-xs sm:text-sm font-bold font-sans ${isSelected ? 'text-white dark:text-stone-950' : 'text-stone-900 dark:text-stone-100'}`}>
                          {preset.name}
                        </span>
                        {isSelected && <Check className="h-4 w-4 text-white dark:text-stone-950" />}
                      </div>
                      <p className={`text-[11px] mt-1 leading-snug ${isSelected ? 'text-stone-300 dark:text-stone-700' : 'text-stone-500 dark:text-stone-400'}`}>
                        {preset.description}
                      </p>
                    </div>
                    <div className={`text-[11px] font-mono mt-2.5 ${isSelected ? 'text-stone-400 dark:text-stone-500 font-semibold' : 'text-stone-400'}`}>
                      {preset.hostname}
                    </div>
                  </button>
                )
              })}
            </div>
          )}
        </div>
      </div>

      {/* 4. Custom Blocked Domains Section */}
      <div className="glass-card rounded-2xl p-5 sm:p-6 shadow-soft space-y-4">
        <div>
          <h3 className="text-sm sm:text-base font-bold text-stone-900 dark:text-stone-100 font-sans">
            Custom Blocked Domains
          </h3>
        </div>

        {/* Add Domain Form */}
        <form onSubmit={handleInitiateAddRule} className="flex flex-col sm:flex-row gap-2.5">
          <div className="relative flex-1">
            <Globe className="absolute left-3.5 top-1/2 -translate-y-1/2 h-4 w-4 text-stone-400" />
            <input
              type="text"
              value={newDomain}
              onChange={(e) => setNewDomain(e.target.value)}
              placeholder="e.g. reddit.com, twitter.com"
              className="w-full pl-10 pr-3.5 py-2.5 rounded-xl bg-stone-500/5 dark:bg-stone-500/10 border border-black/[0.06] dark:border-white/[0.08] text-xs sm:text-sm text-stone-900 dark:text-stone-100 placeholder:text-stone-400 focus:outline-none focus:ring-2 focus:ring-stone-900 dark:focus:ring-stone-100 transition"
            />
          </div>
          <button
            type="submit"
            disabled={!newDomain.trim()}
            className="btn-flat-primary py-2.5 px-5 rounded-xl text-xs sm:text-sm font-bold shrink-0"
          >
            <Plus className="h-3.5 w-3.5" />
            <span>Block Domain</span>
          </button>
        </form>

        {/* Blocked Domains List with 30-Day Mandatory Delay Countdown */}
        {rules.length === 0 ? (
          <div className="py-8 text-center text-xs text-stone-400 font-sans">
            No custom domains blocked yet. Add a domain above to block it locally.
          </div>
        ) : (
          <div className="space-y-2 pt-1">
            {rules.map((rule) => {
              const serverPending = rule.pending_removal
              const localPending = pendingRemovals[rule.domain]
              const isPendingRemoval = Boolean(serverPending || localPending)
              const requestId = serverPending?.request_id || localPending?.requestId || 1
              const secondsLeft = serverPending
                ? serverPending.seconds_remaining
                : localPending
                ? Math.max(0, localPending.effectiveAt - Math.floor(Date.now() / 1000))
                : 0

              return (
                <div
                  key={rule.id}
                  className={`p-3 rounded-xl flex items-center justify-between gap-3 transition ${
                    isPendingRemoval
                      ? 'bg-amber-500/10 border border-amber-500/30 dark:bg-amber-500/5 dark:border-amber-500/20'
                      : 'glass-panel'
                  }`}
                >
                  <div className="flex items-center gap-2.5 min-w-0">
                    <div
                      className={`h-2 w-2 rounded-full shrink-0 ${
                        isPendingRemoval ? 'bg-amber-500 animate-pulse' : 'bg-red-500'
                      }`}
                    />
                    <div className="flex flex-col min-w-0">
                      <span className="text-xs sm:text-sm font-bold font-mono text-stone-900 dark:text-stone-100 truncate">
                        {rule.domain}
                      </span>
                      {isPendingRemoval && (
                        <div className="flex items-center gap-1.5 mt-0.5">
                          <Clock className="h-3 w-3 text-amber-600 dark:text-amber-400 animate-pulse shrink-0" />
                          <span className="text-[11px] font-mono font-medium text-amber-700 dark:text-amber-300">
                            Removal in {format30DayCountdown(secondsLeft)}
                          </span>
                        </div>
                      )}
                    </div>
                  </div>

                  {isPendingRemoval ? (
                    <button
                      type="button"
                      onClick={() => handleCancelRemoval(requestId, rule.domain)}
                      className="px-3 py-1.5 rounded-lg bg-stone-900 text-white dark:bg-white dark:text-stone-900 text-xs font-bold hover:opacity-90 transition shadow-2xs shrink-0 flex items-center gap-1.5"
                    >
                      <Undo2 className="h-3.5 w-3.5" />
                      <span>Cancel (Keep Domain)</span>
                    </button>
                  ) : (
                    <button
                      type="button"
                      onClick={() => handleDeleteRule(rule)}
                      title="Remove domain"
                      aria-label={`Delete ${rule.domain}`}
                      className="p-1.5 rounded-lg hover:bg-stone-500/10 text-stone-400 hover:text-red-500 transition"
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  )}
                </div>
              )
            })}
          </div>
        )}
      </div>

      {/* Passcode Modal for Adding Domain */}
      {showPasscodeModal &&
        createPortal(
          <div className="fixed inset-0 z-[9999] flex items-center justify-center p-4">
            <div
              className="absolute inset-0 bg-stone-950/50 backdrop-blur-md transition-opacity cursor-pointer"
              onClick={() => setShowPasscodeModal(false)}
            />
            <div className="relative z-10 w-full max-w-sm rounded-[2rem] glass-card p-6 shadow-lift border border-black/[0.08] dark:border-white/[0.08] space-y-5 animate-scale-in">
              <div className="flex items-start justify-between gap-3">
                <div className="flex items-center gap-2.5">
                  <div className="h-9 w-9 rounded-full glass-card flex items-center justify-center text-stone-900 dark:text-stone-100 shadow-2xs shrink-0">
                    <Lock className="h-4.5 w-4.5" />
                  </div>
                  <div>
                    <h3 className="font-heading text-base font-bold text-stone-900 dark:text-stone-100 leading-snug">
                      Authorization Required
                    </h3>
                    <p className="text-xs text-stone-500 dark:text-stone-400 mt-0.5">
                      Enter passcode to block <span className="font-mono font-semibold text-stone-800 dark:text-stone-200">{pendingDomainToBlock}</span>
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setShowPasscodeModal(false)}
                  className="p-1.5 rounded-full text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-500/10 transition"
                  aria-label="Close"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>

              <form id="passcode-form" onSubmit={handleConfirmAddRule} className="space-y-5">
                <div
                  className="relative flex justify-center py-2 cursor-text"
                  onClick={() => {
                    const input = document.getElementById('passcode-hidden-input')
                    input?.focus()
                  }}
                >
                  <input
                    id="passcode-hidden-input"
                    type="password"
                    inputMode="numeric"
                    pattern="[0-9]*"
                    maxLength={6}
                    value={passcode}
                    onChange={(e) => {
                      const val = e.target.value.replace(/\D/g, '').slice(0, 6)
                      setPasscode(val)
                      if (val.length === 6) {
                        setTimeout(() => {
                          const form = document.getElementById('passcode-form') as HTMLFormElement
                          if (form) form.requestSubmit()
                        }, 60)
                      }
                    }}
                    autoFocus
                    className="absolute inset-0 opacity-0 cursor-pointer w-full h-full"
                    autoComplete="off"
                  />
                  <div className="flex items-center gap-2 sm:gap-2.5">
                    {[0, 1, 2, 3, 4, 5].map((i) => {
                      const digit = passcode[i]
                      const isFocused = passcode.length === i
                      return (
                        <div
                          key={i}
                          className={`h-12 w-10 sm:h-13 sm:w-11 rounded-xl flex items-center justify-center font-mono font-bold text-base sm:text-lg transition-all duration-150 select-none ${
                            digit
                              ? 'bg-stone-900 text-white dark:bg-white dark:text-stone-950 shadow-2xs'
                              : isFocused
                              ? 'bg-stone-500/10 ring-2 ring-stone-900 dark:ring-white shadow-xs'
                              : 'bg-stone-500/5 dark:bg-stone-500/15 border border-stone-200 dark:border-stone-800 text-stone-400 dark:text-stone-600'
                          }`}
                        >
                          {digit ? '●' : isFocused ? <span className="animate-pulse font-normal">|</span> : <span className="opacity-30 text-xs">●</span>}
                        </div>
                      )
                    })}
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2.5 pt-1">
                  <button
                    type="button"
                    onClick={() => setShowPasscodeModal(false)}
                    className="px-4 py-2 rounded-full text-xs font-semibold text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100 hover:bg-stone-500/10 transition"
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    disabled={submitting || passcode.length < 6}
                    className="px-5 py-2.5 rounded-full bg-stone-900 text-white dark:bg-white dark:text-stone-950 text-xs font-bold shadow-xs hover:opacity-90 disabled:opacity-40 transition btn-interactive"
                  >
                    {submitting ? 'Verifying...' : 'Confirm'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}
    </PageShell>
  )
}
