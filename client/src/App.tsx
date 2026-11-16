import React, { Suspense } from 'react'
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom'
import { ToastProvider } from './components/ui/ToastProvider'
import { ThemeProvider } from './components/ui/ThemeProvider'
import { Header } from './components/layout/Header'
import { DirectionalPageTransition } from './components/layout/DirectionalPageTransition'
import { ErrorBoundary } from './components/ui/ErrorBoundary'

import ActivityView from './pages/ActivityView'
import ShieldView from './pages/ShieldView'

function LoadingFallback() {
  return (
    <div className="flex min-h-[40vh] items-center justify-center">
      <div className="h-5 w-5 animate-spin rounded-full border-2 border-stone-300 dark:border-stone-700 border-t-stone-900 dark:border-t-stone-100" />
    </div>
  )
}

export default function App() {
  return (
    <ThemeProvider>
      <ToastProvider>
        <BrowserRouter>
          <div className="relative min-h-screen bg-[#F8F9F5] dark:bg-[#121310] text-stone-900 dark:text-stone-100 font-sans transition-colors duration-200 overflow-x-hidden">
            {/* Ambient light fields to enable subtle glass refraction */}
            <div className="pointer-events-none fixed top-12 -left-32 h-[500px] w-[500px] rounded-full bg-gradient-to-br from-lemon/[0.05] to-transparent blur-[110px] dark:from-lemon/[0.04]" />
            <div className="pointer-events-none fixed top-1/3 -right-32 h-[480px] w-[480px] rounded-full bg-gradient-to-bl from-lemon/[0.04] to-transparent blur-[110px] dark:from-lemon/[0.03]" />
            <div className="pointer-events-none fixed -bottom-32 left-1/4 h-[500px] w-[500px] rounded-full bg-gradient-to-tr from-stone-400/[0.03] to-transparent blur-[120px] dark:from-stone-600/[0.03]" />

            <div className="relative z-10 pt-16 sm:pt-20">
              <Header />
              <ErrorBoundary>
                <Suspense fallback={<LoadingFallback />}>
                  <DirectionalPageTransition>
                    <Routes>
                      {/* Minimal 2-Tab Architecture: Activity & DNS Shield */}
                      <Route path="/" element={<ActivityView />} />
                      <Route path="/dns" element={<ShieldView />} />

                      {/* Smooth Backward Compatibility Redirects */}
                      <Route path="/activity" element={<Navigate to="/" replace />} />
                      <Route path="/browser" element={<Navigate to="/" replace />} />
                      <Route path="/applications" element={<Navigate to="/" replace />} />
                      <Route path="/desktops" element={<Navigate to="/" replace />} />
                      <Route path="/shield" element={<Navigate to="/dns" replace />} />
                      <Route path="/control" element={<Navigate to="/dns" replace />} />
                      <Route path="/quarantine" element={<Navigate to="/dns" replace />} />
                      <Route path="/settings" element={<Navigate to="/dns" replace />} />
                      <Route path="/enforcement" element={<Navigate to="/dns" replace />} />
                      <Route path="*" element={<Navigate to="/" replace />} />
                    </Routes>
                  </DirectionalPageTransition>
                </Suspense>
              </ErrorBoundary>
            </div>
          </div>
        </BrowserRouter>
      </ToastProvider>
    </ThemeProvider>
  )
}
