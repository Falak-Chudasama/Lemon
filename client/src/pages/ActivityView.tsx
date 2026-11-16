import React, { useEffect, useState } from 'react'
import { api } from '../lib/api'
import { playScroll } from '../lib/sound'
import { PageShell } from '../components/layout/PageShell'
import { AppIcon } from '../components/ui/AppIcon'
import {
  Clock,
  Zap,
  Flame,
  ArrowRightLeft,
  AppWindow,
  Globe,
  RefreshCw,
  Activity,
  BarChart2,
  CheckCircle2,
} from 'lucide-react'

function formatDuration(seconds: number): string {
  if (!seconds || seconds <= 0) return '< 1s'
  if (seconds < 60) return `${Math.round(seconds)}s`
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  const s = Math.round(seconds % 60)
  if (h > 0) return s > 0 ? `${h}h ${m}m ${s}s` : `${h}h ${m}`
  return s > 0 ? `${m}m ${s}s` : `${m}m`
}

function formatSummaryDuration(seconds: number): string {
  if (!seconds || seconds <= 0) return '0m'
  if (seconds < 60) return `${Math.round(seconds)}s`
  const h = Math.floor(seconds / 3600)
  const m = Math.floor((seconds % 3600) / 60)
  if (h > 0) return `${h}h ${m}m`
  return `${m}m`
}

export default function ActivityView() {
  const [loading, setLoading] = useState(true)
  const [activeTab, setActiveTab] = useState<'apps' | 'browser'>('apps')
  const [summary, setSummary] = useState<any>(null)
  const [apps, setApps] = useState<any[]>([])
  const [browserSites, setBrowserSites] = useState<any[]>([])
  const [totalBrowserSecs, setTotalBrowserSecs] = useState<number>(0)
  const [visibleAppCount, setVisibleAppCount] = useState<number>(8)
  const [visibleBrowserCount, setVisibleBrowserCount] = useState<number>(8)
  const [hoveredHour, setHoveredHour] = useState<{ hour: number; seconds: number } | null>(null)

  const loadData = async () => {
    try {
      const [todayRes, appsRes, browserRes] = await Promise.all([
        api.getToday().catch(() => null),
        api.getApplications().catch(() => null),
        api.getBrowserActivity().catch(() => null),
      ])

      setSummary(todayRes)

      if (appsRes?.applications && appsRes.applications.length > 0) {
        setApps(appsRes.applications)
      } else if (todayRes?.top_apps && todayRes.top_apps.length > 0) {
        setApps(todayRes.top_apps)
      } else {
        setApps([])
      }

      if (browserRes?.sites && Array.isArray(browserRes.sites)) {
        setBrowserSites(browserRes.sites)
        setTotalBrowserSecs(browserRes.total_browser_seconds || 0)
      } else {
        setBrowserSites([])
      }
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadData()
    const timer = setInterval(loadData, 10000)
    return () => clearInterval(timer)
  }, [])

  const handleTabChange = (tab: 'apps' | 'browser') => {
    playScroll()
    setActiveTab(tab)
  }

  // Calculate 24-hour distribution stats
  const hourlyData: { hour: number; active_seconds: number }[] =
    summary?.hourly_distribution && summary.hourly_distribution.length === 24
      ? summary.hourly_distribution
      : Array.from({ length: 24 }, (_, i) => ({ hour: i, active_seconds: 0 }))

  const maxHourlySeconds = Math.max(
    ...hourlyData.map((d) => d.active_seconds),
    3600 // baseline at least 1 hour for scaling
  )

  const currentHour = new Date().getHours()
  const totalActive = summary?.total_active_seconds || 0
  const productiveSecs = summary?.productive_seconds || 0
  const focusRatio = totalActive > 0 ? Math.round((productiveSecs / totalActive) * 100) : 0

  return (
    <PageShell
      title="Activity Intelligence"
      description="Local-first screen time, productive focus rhythm, and foreground window tracking."
      icon={<Activity className="h-5 w-5 text-stone-800 dark:text-stone-200" />}
      actions={
        <button
          onClick={() => {
            playScroll()
            loadData()
          }}
          type="button"
          aria-label="Refresh telemetry data"
          title="Refresh telemetry"
          className="p-2 rounded-xl glass-card text-stone-500 hover:text-stone-900 dark:hover:text-stone-100 transition shadow-2xs btn-interactive"
        >
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin text-lemon' : ''}`} />
        </button>
      }
    >
      {/* 1. Balanced Compact Metric Cards Strip */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5 sm:gap-4">
        {/* Screen Time Card */}
        <div className="glass-panel rounded-2xl p-4 sm:p-5 shadow-soft flex flex-col justify-between min-h-[125px]">
          <div>
            <div className="flex items-center justify-between mb-2">
              <div className="h-9 w-9 rounded-xl glass-card flex items-center justify-center text-amber-500 shadow-2xs">
                <Clock className="h-4.5 w-4.5" />
              </div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-stone-400 dark:text-stone-500 font-sans">
                Foreground
              </span>
            </div>
            <div className="text-2xl sm:text-3xl font-extrabold tracking-tight text-stone-900 dark:text-stone-50 font-sans">
              {formatSummaryDuration(totalActive)}
            </div>
          </div>
          <div className="text-xs text-stone-500 dark:text-stone-400 mt-1 font-sans">
            Total desktop focus
          </div>
        </div>

        {/* Focus Time Card */}
        <div className="glass-panel rounded-2xl p-4 sm:p-5 shadow-soft flex flex-col justify-between min-h-[125px]">
          <div>
            <div className="flex items-center justify-between mb-2">
              <div className="h-9 w-9 rounded-xl glass-card flex items-center justify-center text-emerald-500 shadow-2xs">
                <Zap className="h-4.5 w-4.5" />
              </div>
              <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 font-sans">
                {focusRatio}% Ratio
              </span>
            </div>
            <div className="text-2xl sm:text-3xl font-extrabold tracking-tight text-emerald-600 dark:text-emerald-400 font-sans">
              {formatSummaryDuration(productiveSecs)}
            </div>
          </div>
          <div className="text-xs text-stone-500 dark:text-stone-400 mt-1 font-sans">
            Productive workspace
          </div>
        </div>

        {/* Longest Focus Card */}
        <div className="glass-panel rounded-2xl p-4 sm:p-5 shadow-soft flex flex-col justify-between min-h-[125px]">
          <div>
            <div className="flex items-center justify-between mb-2">
              <div className="h-9 w-9 rounded-xl glass-card flex items-center justify-center text-amber-600 dark:text-amber-400 shadow-2xs">
                <Flame className="h-4.5 w-4.5" />
              </div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-stone-400 dark:text-stone-500 font-sans">
                Streak
              </span>
            </div>
            <div className="text-2xl sm:text-3xl font-extrabold tracking-tight text-stone-900 dark:text-stone-50 font-sans">
              {formatSummaryDuration(summary?.longest_focus_seconds || 0)}
            </div>
          </div>
          <div className="text-xs text-stone-500 dark:text-stone-400 mt-1 font-sans">
            Longest continuous session
          </div>
        </div>

        {/* Context Switches Card */}
        <div className="glass-panel rounded-2xl p-4 sm:p-5 shadow-soft flex flex-col justify-between min-h-[125px]">
          <div>
            <div className="flex items-center justify-between mb-2">
              <div className="h-9 w-9 rounded-xl glass-card flex items-center justify-center text-stone-500 dark:text-stone-400 shadow-2xs">
                <ArrowRightLeft className="h-4.5 w-4.5" />
              </div>
              <span className="text-[10px] font-bold uppercase tracking-wider text-stone-400 dark:text-stone-500 font-sans">
                Shifts
              </span>
            </div>
            <div className="text-2xl sm:text-3xl font-extrabold tracking-tight text-stone-900 dark:text-stone-50 font-sans">
              {summary?.context_switches || 0}
            </div>
          </div>
          <div className="text-xs text-stone-500 dark:text-stone-400 mt-1 font-sans">
            App switches today
          </div>
        </div>
      </div>

      {/* 2. 24-Hour Activity Rhythm Timeline Bar Chart */}
      <div className="glass-panel rounded-2xl p-5 sm:p-6 shadow-soft space-y-3.5">
        <div className="flex items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="h-9 w-9 rounded-xl glass-card flex items-center justify-center text-amber-500 shadow-2xs shrink-0">
              <BarChart2 className="h-4.5 w-4.5" />
            </div>
            <div>
              <h2 className="text-base sm:text-lg font-bold text-stone-900 dark:text-stone-100 font-sans">
                24-Hour Focus Rhythm
              </h2>
            </div>
          </div>

          {hoveredHour && (
            <div className="text-right shrink-0">
              <span className="text-xs sm:text-sm font-bold font-mono text-stone-900 dark:text-stone-100">
                {String(hoveredHour.hour).padStart(2, '0')}:00 – {formatDuration(hoveredHour.seconds)}
              </span>
            </div>
          )}
        </div>

        {/* 24 Hourly Bar Columns */}
        <div className="pt-2 pb-1">
          <div className="h-20 sm:h-24 flex items-end gap-1 sm:gap-1.5">
            {hourlyData.map(({ hour, active_seconds }) => {
              const heightPct = Math.min(
                100,
                Math.round((active_seconds / maxHourlySeconds) * 100)
              )
              const isNow = hour === currentHour
              const hasActivity = active_seconds > 0

              return (
                <div
                  key={hour}
                  onMouseEnter={() => setHoveredHour({ hour, seconds: active_seconds })}
                  onMouseLeave={() => setHoveredHour(null)}
                  className="relative flex-1 h-full flex flex-col justify-end items-center group cursor-pointer"
                >
                  {/* Tooltip on hover */}
                  <div className="opacity-0 group-hover:opacity-100 pointer-events-none absolute -top-8 px-2 py-1 rounded-md text-[11px] font-mono bg-stone-900 text-white dark:bg-stone-100 dark:text-stone-900 shadow-md whitespace-nowrap transition-opacity z-20">
                    {String(hour).padStart(2, '0')}:00 • {formatDuration(active_seconds)}
                  </div>

                  {/* Bar Column Track */}
                  <div className="w-full max-w-[14px] h-full rounded-md bg-stone-500/10 dark:bg-stone-500/15 overflow-hidden flex items-end justify-center">
                    <div
                      style={{
                        height: hasActivity ? `${Math.max(8, heightPct)}%` : '0%',
                      }}
                      className={`w-full rounded-md transition-all duration-300 ${
                        isNow
                          ? 'bg-lemon'
                          : 'bg-amber-300 dark:bg-amber-400/80 hover:bg-lemon'
                      }`}
                    />
                  </div>

                  {/* Current hour marker dot */}
                  <div className="h-2 flex items-center justify-center mt-1">
                    {isNow && <span className="h-1.5 w-1.5 rounded-full bg-lemon" />}
                  </div>
                </div>
              )
            })}
          </div>

          {/* Time Axis Labels */}
          <div className="flex justify-between text-[10px] sm:text-[11px] font-mono text-stone-400 dark:text-stone-500 pt-1.5 border-t border-stone-200/50 dark:border-stone-800/50">
            <span>12 AM</span>
            <span>4 AM</span>
            <span>8 AM</span>
            <span>12 PM</span>
            <span>4 PM</span>
            <span>8 PM</span>
            <span>11 PM</span>
          </div>
        </div>
      </div>

      {/* 3. Segmented Switcher & Application / Browser Lists */}
      <div className="space-y-3.5">
        <div className="flex items-center justify-between">
          <div className="glass-card p-1 rounded-full inline-flex gap-1 shadow-2xs">
            <button
              type="button"
              onClick={() => handleTabChange('apps')}
              className={`flex items-center gap-1.5 px-4 sm:px-5 py-2 rounded-full text-xs sm:text-sm font-bold transition-all duration-200 ${
                activeTab === 'apps'
                  ? 'bg-stone-900 text-white dark:bg-stone-100 dark:text-stone-900 shadow-xs'
                  : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100'
              }`}
            >
              <AppWindow className="h-3.5 w-3.5" />
              <span>Applications ({apps.length})</span>
            </button>

            <button
              type="button"
              onClick={() => handleTabChange('browser')}
              className={`flex items-center gap-1.5 px-4 sm:px-5 py-2 rounded-full text-xs sm:text-sm font-bold transition-all duration-200 ${
                activeTab === 'browser'
                  ? 'bg-stone-900 text-white dark:bg-stone-100 dark:text-stone-900 shadow-xs'
                  : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100'
              }`}
            >
              <Globe className="h-3.5 w-3.5" />
              <span>Browser ({browserSites.length})</span>
            </button>
          </div>
        </div>

        {/* Tab 1: Applications Panel (with Real App Icons & Lazy Loading) */}
        {activeTab === 'apps' && (
          <div className="glass-card rounded-2xl p-5 sm:p-6 shadow-soft space-y-3">
            {apps.length === 0 ? (
              <div className="py-12 text-center space-y-2.5">
                <div className="inline-flex items-center justify-center h-10 w-10 rounded-xl glass-card text-emerald-500 shadow-2xs">
                  <CheckCircle2 className="h-5 w-5" />
                </div>
                <div className="text-sm font-bold text-stone-800 dark:text-stone-200 font-sans">
                  Windows Activity Collector Active
                </div>
                <p className="max-w-md mx-auto text-xs text-stone-500 dark:text-stone-400 font-sans leading-relaxed">
                  Foreground applications will appear automatically as you work.
                </p>
              </div>
            ) : (
              <div className="divide-y divide-stone-200/50 dark:divide-stone-800/50">
                {apps.slice(0, visibleAppCount).map((app, idx) => {
                  const pct = totalActive > 0
                    ? Math.min(100, Math.round((app.duration_seconds / totalActive) * 100))
                    : 0

                  return (
                    <div
                      key={idx}
                      className="py-3 first:pt-0 last:pb-0 flex items-center justify-between gap-3.5 group"
                    >
                      <div className="flex items-center gap-3 min-w-0 flex-1">
                        <span className="text-xs font-mono text-stone-400 w-5 text-right shrink-0">
                          {idx + 1}
                        </span>
                        {/* App Icon Container */}
                        <div className="h-9 w-9 rounded-xl glass-panel flex items-center justify-center p-1.5 shrink-0 shadow-2xs">
                          <AppIcon name={app.app_name} size={24} />
                        </div>
                        <div className="min-w-0 flex-1">
                          <div className="text-sm sm:text-base font-bold text-stone-900 dark:text-stone-100 truncate font-sans">
                            {app.app_name}
                          </div>
                          <div className="flex items-center gap-1.5 text-xs text-stone-500 dark:text-stone-400 mt-0.5">
                            <span>{app.category || 'General'}</span>
                            <span>•</span>
                            <span>{app.sessions} session{app.sessions !== 1 ? 's' : ''}</span>
                          </div>

                          {/* Proportion Progress Bar */}
                          <div className="w-full max-w-xs sm:max-w-sm h-1.5 rounded-full bg-stone-500/10 dark:bg-stone-500/20 overflow-hidden mt-1.5">
                            <div
                              style={{ width: `${Math.max(3, pct)}%` }}
                              className="h-full rounded-full bg-lemon transition-all duration-500"
                            />
                          </div>
                        </div>
                      </div>

                      <div className="text-right shrink-0">
                        <div className="text-sm sm:text-base font-extrabold font-mono text-stone-900 dark:text-stone-100">
                          {formatDuration(app.duration_seconds)}
                        </div>
                        <div className="text-[11px] font-mono text-stone-400 dark:text-stone-500 mt-0.5">
                          {pct}% of today
                        </div>
                      </div>
                    </div>
                  )
                })}

                {/* Lazy Load Button */}
                {apps.length > visibleAppCount && (
                  <div className="pt-3 text-center">
                    <button
                      type="button"
                      onClick={() => setVisibleAppCount((prev) => prev + 10)}
                      className="px-4 py-1.5 rounded-full glass-card hover:bg-stone-500/10 text-xs font-bold text-stone-600 dark:text-stone-300 transition shadow-2xs"
                    >
                      Show More ({apps.length - visibleAppCount} remaining)
                    </button>
                  </div>
                )}
              </div>
            )}
          </div>
        )}

        {/* Tab 2: Browser Panel (Exact Same Layout as Applications, with Common Tabs and Links) */}
        {activeTab === 'browser' && (
          <div className="glass-card rounded-2xl p-5 sm:p-6 shadow-soft space-y-3">
            {browserSites.length === 0 ? (
              <div className="py-12 text-center space-y-2.5">
                <div className="inline-flex items-center justify-center h-10 w-10 rounded-xl glass-card text-stone-400 shadow-2xs">
                  <Globe className="h-5 w-5" />
                </div>
                <div className="text-sm font-bold text-stone-800 dark:text-stone-200 font-sans">
                  No Browser Activity Yet
                </div>
                <p className="max-w-md mx-auto text-xs text-stone-500 dark:text-stone-400 font-sans">
                  Websites, tabs, and visited links will automatically appear here as you browse.
                </p>
              </div>
            ) : (
              <div className="divide-y divide-stone-200/50 dark:divide-stone-800/50">
                {browserSites.slice(0, visibleBrowserCount).map((site, idx) => {
                  const pct = site.percentage ?? (totalBrowserSecs > 0
                    ? Math.min(100, Math.round((site.duration_seconds / totalBrowserSecs) * 100))
                    : 0)

                  return (
                    <div
                      key={idx}
                      className="py-3 first:pt-0 last:pb-0 flex items-center justify-between gap-3.5 group"
                    >
                      <div className="flex items-center gap-3 min-w-0 flex-1">
                        <span className="text-xs font-mono text-stone-400 w-5 text-right shrink-0">
                          {idx + 1}
                        </span>
                        <div className="min-w-0 flex-1">
                          <div className="text-sm sm:text-base font-bold text-stone-900 dark:text-stone-100 truncate font-sans">
                            {site.site_name}
                          </div>
                          <div className="flex items-center gap-1.5 text-xs text-stone-500 dark:text-stone-400 mt-0.5">
                            <span className="font-mono text-stone-600 dark:text-stone-300">{site.domain}</span>
                            <span>•</span>
                            <span>{site.sessions} session{site.sessions !== 1 ? 's' : ''}</span>
                          </div>

                          {/* Common Tabs / Links info */}
                          {site.common_tabs && site.common_tabs.length > 0 && (
                            <div className="text-[11px] text-stone-400 dark:text-stone-500 truncate mt-0.5 font-mono">
                              Common: {site.common_tabs.slice(0, 2).join(' / ')}
                            </div>
                          )}

                          {/* Proportion Progress Bar */}
                          <div className="w-full max-w-xs sm:max-w-sm h-1.5 rounded-full bg-stone-500/10 dark:bg-stone-500/20 overflow-hidden mt-1.5">
                            <div
                              style={{ width: `${Math.max(3, pct)}%` }}
                              className="h-full rounded-full bg-lemon transition-all duration-500"
                            />
                          </div>
                        </div>
                      </div>

                      <div className="text-right shrink-0">
                        <div className="text-sm sm:text-base font-extrabold font-mono text-stone-900 dark:text-stone-100">
                          {formatDuration(site.duration_seconds)}
                        </div>
                        <div className="text-[11px] font-mono text-stone-400 dark:text-stone-500 mt-0.5">
                          {pct}% of web
                        </div>
                      </div>
                    </div>
                  )
                })}

                {/* Lazy Load Button */}
                {browserSites.length > visibleBrowserCount && (
                  <div className="pt-3 text-center">
                    <button
                      type="button"
                      onClick={() => setVisibleBrowserCount((prev) => prev + 10)}
                      className="px-4 py-1.5 rounded-full glass-card hover:bg-stone-500/10 text-xs font-bold text-stone-600 dark:text-stone-300 transition shadow-2xs"
                    >
                      Show More ({browserSites.length - visibleBrowserCount} remaining)
                    </button>
                  </div>
                )}
              </div>
            )}
          </div>
        )}
      </div>
    </PageShell>
  )
}
