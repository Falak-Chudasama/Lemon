import React from 'react'

export function DirectionalPageTransition({ children }: { children: React.ReactNode }) {
  return (
    <main className="max-w-5xl mx-auto px-4 pb-16 pt-6 animate-scale-in">
      {children}
    </main>
  )
}
