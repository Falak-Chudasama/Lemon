import { useEffect } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { playScroll, playEnter } from '../lib/sound'
import { useTheme } from '../components/ui/ThemeProvider'

export const NAV_PAGES = [
  '/',
  '/dns',
] as const

export type NavPage = (typeof NAV_PAGES)[number]

/**
 * Normalizes route pathnames to their canonical minimal navbar item path.
 */
export function normalizeNavPath(pathname: string): string {
  if (!pathname || pathname === '' || pathname === '/') return '/'
  if (['/activity', '/browser', '/applications', '/desktops', '/dashboard'].includes(pathname)) {
    return '/'
  }
  if (['/quarantine', '/settings', '/enforcement', '/lock', '/control'].includes(pathname)) {
    return '/dns'
  }
  if (pathname === '/shield') {
    return '/dns'
  }
  return pathname
}

/**
 * Global keyboard navigation hook for Lemon Desktop.
 * Inspired by Kiwi & Fruit Family Design System Section 4.3.
 *
 * Supports:
 * - Ctrl + ArrowRight / Ctrl + ArrowLeft (cycling tabs)
 * - Number keys 1, 2 (direct tab jumps)
 * - 't' to toggle light/dark theme
 *
 * Avoids firing when typing inside an input, textarea, or contentEditable.
 */
export function useKeyboardNav() {
  const location = useLocation()
  const navigate = useNavigate()
  const { toggleTheme } = useTheme()

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      // Don't intercept if user is actively editing text inside an input, textarea, or select
      const target = e.target as HTMLElement | null
      if (
        target &&
        (target.tagName === 'INPUT' ||
          target.tagName === 'TEXTAREA' ||
          target.tagName === 'SELECT' ||
          target.isContentEditable)
      ) {
        return
      }

      // Check number keys 1, 2 for direct tab jump (without modifier keys)
      if (!e.ctrlKey && !e.metaKey && !e.altKey) {
        if (e.key === '1') {
          e.preventDefault()
          playEnter()
          navigate('/')
          return
        }
        if (e.key === '2') {
          e.preventDefault()
          playEnter()
          navigate('/dns')
          return
        }
        if (e.key.toLowerCase() === 't') {
          e.preventDefault()
          playEnter()
          toggleTheme()
          return
        }
      }

      // Must hold a Ctrl key or Meta key for arrow navigation
      if (!e.ctrlKey && !e.metaKey) return
      if (e.shiftKey || e.altKey) return

      const isRight = e.key === 'ArrowRight' || e.code === 'ArrowRight'
      const isLeft = e.key === 'ArrowLeft' || e.code === 'ArrowLeft'

      if (!isRight && !isLeft) return

      e.preventDefault()

      const currentPath = normalizeNavPath(location.pathname)
      const currentIndex = NAV_PAGES.indexOf(currentPath as any)

      let nextIndex = 0

      if (isRight) {
        if (currentIndex === -1) {
          nextIndex = 0
        } else {
          nextIndex = (currentIndex + 1) % NAV_PAGES.length
        }
      } else if (isLeft) {
        if (currentIndex === -1) {
          nextIndex = NAV_PAGES.length - 1
        } else {
          nextIndex = (currentIndex - 1 + NAV_PAGES.length) % NAV_PAGES.length
        }
      }

      playScroll()
      navigate(NAV_PAGES[nextIndex])
    }

    window.addEventListener('keydown', handleKeyDown)
    return () => window.removeEventListener('keydown', handleKeyDown)
  }, [location.pathname, navigate, toggleTheme])
}
