import React, { useEffect, useRef, useState } from 'react'
import { Link, NavLink, useLocation } from 'react-router-dom'
import { useTheme } from '../ui/ThemeProvider'
import { playEnter } from '../../lib/sound'
import { useKeyboardNav, normalizeNavPath } from '../../hooks/useKeyboardNav'
import {
  Sun,
  Moon,
  Activity,
  Shield,
} from 'lucide-react'

const NAV_ITEMS = [
  { path: '/', label: 'Activity', icon: Activity },
  { path: '/dns', label: 'DNS Shield', icon: Shield },
]

export function Header() {
  const location = useLocation()
  const { theme, toggleTheme } = useTheme()
  useKeyboardNav()

  const navContainerRef = useRef<HTMLDivElement>(null)
  const itemRefs = useRef<Record<string, HTMLAnchorElement | null>>({})
  const [pillStyle, setPillStyle] = useState<{
    left: number
    top: number
    width: number
    height: number
    opacity: number
  }>({ left: 0, top: 0, width: 0, height: 0, opacity: 0 })
  const [isReady, setIsReady] = useState(false)

  const updatePill = () => {
    const canonicalPath = normalizeNavPath(location.pathname)
    const activeItem = NAV_ITEMS.find((item) => canonicalPath === item.path)

    if (activeItem && itemRefs.current[activeItem.path] && navContainerRef.current) {
      const navRect = navContainerRef.current.getBoundingClientRect()
      const elRect = itemRefs.current[activeItem.path]!.getBoundingClientRect()

      setPillStyle({
        left: Math.round(elRect.left - navRect.left),
        top: Math.round(elRect.top - navRect.top),
        width: Math.round(elRect.width),
        height: Math.round(elRect.height),
        opacity: 1,
      })
    } else {
      setPillStyle((prev) => ({ ...prev, opacity: 0 }))
    }
  }

  useEffect(() => {
    updatePill()
    const timer = setTimeout(() => {
      updatePill()
      setIsReady(true)
    }, 40)
    window.addEventListener('resize', updatePill)
    return () => {
      clearTimeout(timer)
      window.removeEventListener('resize', updatePill)
    }
  }, [location.pathname])

  const handleNavClick = () => {
    playEnter()
  }

  const handleThemeClick = () => {
    playEnter()
    toggleTheme()
  }

  const canonicalPath = normalizeNavPath(location.pathname)

  return (
    <>
      {/* Desktop Floating Navigation Capsule - Kiwi Thickness, Perfectly Centered, Non-wrapping */}
      <header className="fixed top-4 inset-x-0 z-50 flex justify-center pointer-events-none px-4 hidden sm:flex">
        <div className="glass-capsule pointer-events-auto rounded-full px-4 sm:px-5 py-2 sm:py-2.5 inline-flex items-center gap-2.5 sm:gap-4 flex-nowrap shrink-0 whitespace-nowrap shadow-floating transition-colors duration-200">
          {/* Brand Wordmark & Logo */}
          <Link
            to="/"
            onClick={handleNavClick}
            className="flex items-center gap-2.5 pl-1 pr-1 group focus-ring rounded-full shrink-0 flex-nowrap select-none"
          >
            <div className="flex h-9 w-9 items-center justify-center rounded-full glass-card p-1 shadow-2xs group-hover:scale-105 transition-transform duration-200 shrink-0">
              <img
                src="/lemon-icon.png"
                alt="Lemon"
                className="h-7 w-7 object-contain"
              />
            </div>
            <span className="font-display font-extrabold text-base tracking-tight text-stone-900 dark:text-white shrink-0 whitespace-nowrap">
              Lemon
            </span>
          </Link>

          {/* Minimal 2 Nav Links with Kiwi Magnetic Sliding Pill */}
          <nav
            ref={navContainerRef}
            className="relative flex items-center gap-1 sm:gap-1.5 flex-nowrap shrink-0 whitespace-nowrap"
            aria-label="Primary Navigation"
          >
            {/* Dynamic Sliding Active Indicator Pill (Black in Light Mode, White in Dark Mode) */}
            <div
              className={`absolute top-0 left-0 rounded-full bg-stone-900 dark:bg-white shadow-2xs pointer-events-none ${
                isReady ? 'transition-all duration-300 ease-[cubic-bezier(0.2,0.8,0.2,1)]' : ''
              }`}
              style={{
                transform: `translate3d(${pillStyle.left}px, ${pillStyle.top}px, 0)`,
                width: `${pillStyle.width}px`,
                height: `${pillStyle.height}px`,
                opacity: pillStyle.opacity,
                willChange: 'transform, width',
              }}
              aria-hidden="true"
            />

            {NAV_ITEMS.map((item) => {
              const Icon = item.icon
              const isActive = canonicalPath === item.path

              return (
                <NavLink
                  key={item.path}
                  to={item.path}
                  ref={(el) => {
                    itemRefs.current[item.path] = el
                  }}
                  onClick={handleNavClick}
                  className={`relative z-10 inline-flex items-center gap-1.5 rounded-full px-3 sm:px-4 py-1.5 sm:py-2 text-xs sm:text-sm font-semibold flex-nowrap whitespace-nowrap shrink-0 select-none transition-colors duration-200 ${
                    isActive
                      ? 'text-white dark:text-stone-950 font-bold'
                      : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100'
                  }`}
                >
                  <Icon className="h-4 w-4 shrink-0" />
                  <span className="whitespace-nowrap inline-block">{item.label}</span>
                </NavLink>
              )
            })}
          </nav>

          {/* Right Theme Toggle (Accent Colored Moon & Sun, matching Kiwi) */}
          <div className="flex items-center gap-1.5 shrink-0 flex-nowrap">
            <div className="mx-0.5 h-5 w-px bg-stone-300/60 dark:bg-stone-700/60" aria-hidden="true" />
            <button
              onClick={handleThemeClick}
              type="button"
              aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
              title={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
              className="flex h-9 w-9 items-center justify-center rounded-full hover:bg-stone-500/10 transition-colors btn-interactive shrink-0"
            >
              {theme === 'dark' ? (
                <Sun className="h-4.5 w-4.5 text-lemon hover:rotate-45 transition-transform duration-200" />
              ) : (
                <Moon className="h-4.5 w-4.5 text-amber-500 hover:-rotate-12 transition-transform duration-200" />
              )}
            </button>
          </div>
        </div>
      </header>

      {/* Mobile Top Header Bar */}
      <header className="fixed top-0 inset-x-0 z-50 flex items-center justify-between glass-panel px-4 py-2.5 transition-colors duration-200 sm:hidden">
        <Link to="/" onClick={handleNavClick} className="flex items-center gap-2 shrink-0">
          <img src="/lemon-icon.png" alt="Lemon" className="h-6 w-6 object-contain" />
          <span className="font-display font-extrabold text-base tracking-tight text-stone-900 dark:text-stone-100">
            Lemon
          </span>
        </Link>

        {/* 3 Pill Tabs on Mobile */}
        <nav className="flex items-center gap-1 shrink-0" aria-label="Mobile Navigation">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon
            const isActive = canonicalPath === item.path
            return (
              <Link
                key={item.path}
                to={item.path}
                onClick={handleNavClick}
                className={`flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold whitespace-nowrap shrink-0 transition-colors ${
                  isActive
                    ? 'bg-stone-900 text-white dark:bg-white dark:text-stone-950 font-bold shadow-2xs'
                    : 'text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100'
                }`}
              >
                <Icon className="h-3 w-3 shrink-0" />
                <span className="whitespace-nowrap">{item.label}</span>
              </Link>
            )
          })}
        </nav>

        <button
          onClick={handleThemeClick}
          type="button"
          aria-label={theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode'}
          className="p-1.5 rounded-full text-stone-600 dark:text-stone-300 hover:bg-stone-500/10 transition-colors shrink-0"
        >
          {theme === 'dark' ? (
            <Sun className="h-4 w-4 text-lemon" />
          ) : (
            <Moon className="h-4 w-4 text-amber-500" />
          )}
        </button>
      </header>
    </>
  )
}
